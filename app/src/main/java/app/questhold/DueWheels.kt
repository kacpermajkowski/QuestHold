package app.questhold

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign

private val easeOut=Easing { x -> 1-(1-x)*(1-x)*(1-x) }
private val STEP=40.dp
private const val NEAR=.62f

// Wheels that can move each other. Before one is touched, the others finish their turn at once.
internal class WheelGroup {
    internal val wheels=mutableListOf<WheelState>()
    fun settle(except:WheelState?=null)=wheels.toList().forEach { if(it!==except)it.settle() }
}

internal class WheelState(start:Int) {
    var at by mutableFloatStateOf(start.toFloat())
    // Turned by the finger or still rolling from it.
    var busy by mutableStateOf(false)
    var range=start..start
    var loops=false
    var pick:(Int)->Unit={}
    private var goal:Int?=null
    private var job:Job?=null
    private var last=start
    private var raw=0f
    // A looping wheel has no ends and starts again after its last value.
    fun value(place:Int)=if(loops)Math.floorMod(place,range.last+1) else place
    private fun limit(place:Int)=if(loops)place else place.coerceIn(range)
    private fun choose(place:Int,always:Boolean=false) {
        val next=value(limit(place))
        if(always || next!=last){ last=next;pick(next) }
    }
    private fun move(place:Float) { at=place;choose(place.roundToInt()) }
    fun grab() { job?.cancel();goal=null;busy=true;raw=at;last=value(limit(at.roundToInt())) }
    fun drag(steps:Float) {
        raw+=steps
        // The ends give way a little.
        move(if(loops)raw else if(raw<range.first)range.first+(raw-range.first)*.3f else if(raw>range.last)range.last+(raw-range.last)*.3f else raw)
    }
    fun settle() {
        job?.cancel()
        goal?.let { at=it.toFloat() }
        goal=null
        if(busy){ busy=false;at=limit(at.roundToInt()).toFloat();choose(at.roundToInt(),true) }
    }
    fun roll(scope:CoroutineScope,place:Int,quiet:Boolean=false) {
        val end=limit(place)
        job?.cancel()
        goal=end
        busy=!quiet
        val from=at
        job=scope.launch {
            animate(0f,1f,animationSpec=tween(minOf(900,240+(abs(end-from)*45).toInt()),easing=easeOut)) { x,_ ->
                val next=from+(end-from)*x
                if(quiet)at=next else move(next)
            }
            at=end.toFloat()
            goal=null
            if(!quiet){ busy=false;choose(end,true) }
        }
    }
    // Follows the other wheels. The same text further along is no visible change, and a long way becomes a short turn.
    fun follow(scope:CoroutineScope,chosen:Int,text:(Int)->String) {
        val now=at.roundToInt()
        val size=range.last+1
        val end=if(loops)chosen+size*((at-chosen)/size).roundToInt() else chosen
        if(goal==end || goal==null && at==end.toFloat())return
        job?.cancel()
        goal=null
        if(text(value(now))==text(chosen)){ at=end.toFloat();return }
        if(abs(at-end)>4)at=end+sign(at-end)*2
        roll(scope,end,true)
    }
}

@Composable
internal fun Wheel(group:WheelGroup,label:String,chosen:Int,range:IntRange,loops:Boolean,far:Int,text:(Int)->String,modifier:Modifier,size:Float=24f,pick:(Int)->Unit) {
    val c=MaterialTheme.colorScheme
    val view=LocalView.current
    val scope=rememberCoroutineScope()
    val wheel=remember { WheelState(chosen) }
    val step=with(LocalDensity.current){STEP.toPx()}
    val latest by rememberUpdatedState(pick)
    wheel.range=range
    wheel.loops=loops
    wheel.pick={ view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);latest(it) }
    DisposableEffect(group,wheel) {
        group.wheels+=wheel
        onDispose { group.wheels-=wheel;wheel.settle() }
    }
    LaunchedEffect(chosen,wheel.busy,loops,range) { if(!wheel.busy)wheel.follow(scope,chosen,text) }
    val center by remember { derivedStateOf { wheel.at.roundToInt() } }
    Box(modifier.height(116.dp).graphicsLayer { compositingStrategy=CompositingStrategy.Offscreen;clip=true }
        .drawWithContent {
            drawContent()
            drawRect(Brush.verticalGradient(0f to Color.Transparent,.34f to Color.Black,.66f to Color.Black,1f to Color.Transparent),blendMode=BlendMode.DstIn)
        }
        .clearAndSetSemantics {
            contentDescription=label
            stateDescription=text(chosen)
            progressBarRangeInfo=ProgressBarRangeInfo(chosen.toFloat(),range.first.toFloat()..range.last.toFloat(),maxOf(0,range.last-range.first-1))
            setProgress { value -> group.settle();latest(value.roundToInt().coerceIn(range));true }
        }
        .draggable(rememberDraggableState { wheel.drag(-it/step) },Orientation.Vertical,startDragImmediately=wheel.busy,
            onDragStarted={ group.settle(wheel);wheel.grab() },
            onDragStopped={ speed -> wheel.roll(scope,(wheel.at+(-speed/step*.22f).coerceIn(-far.toFloat(),far.toFloat())).roundToInt()) })
        .pointerInput(wheel) { detectTapGestures { place ->
            group.settle(wheel)
            wheel.grab()
            wheel.roll(scope,wheel.at.roundToInt()+((place.y-this.size.height/2f)/step).roundToInt())
        } },contentAlignment=Alignment.Center) {
        for(n in -2..2) {
            val place=center+n
            if(loops || place in range)Text(text(wheel.value(place)),Modifier.wrapContentWidth(unbounded=true).graphicsLayer {
                val away=place-wheel.at
                val far=minOf(1f,abs(away))
                translationY=away*step
                scaleX=1-.28f*far
                scaleY=scaleX
                alpha=1-NEAR*far
            },color=c.onSurface,fontSize=fixedText(size),lineHeight=fixedText(size*1.2f),fontWeight=if(n==0)FontWeight.Bold else FontWeight.Normal,maxLines=1,softWrap=false)
        }
    }
}

// The chosen values stand together on one rounded band.
private fun Modifier.band(color:Color)=drawBehind {
    val high=46.dp.toPx()
    drawRoundRect(color,Offset(0f,(size.height-high)/2),androidx.compose.ui.geometry.Size(size.width,high),androidx.compose.ui.geometry.CornerRadius(high/2))
}

@Composable
internal fun Divide(modifier:Modifier=Modifier)=Box(modifier.width(1.dp).height(64.dp).background(MaterialTheme.colorScheme.outlineVariant))

// Off it asks, with a dashed edge. On it states what will happen.
@Composable
private fun AskButton(symbol:String,label:String,on:Boolean,enabled:Boolean,modifier:Modifier,click:()->Unit) {
    val c=MaterialTheme.colorScheme
    Row(modifier.alpha(if(enabled)1f else .4f).heightIn(min=46.dp).clip(CircleShape)
        .then(if(on)Modifier.background(boardColors().high) else Modifier.dashed(c.outline.copy(alpha=.6f),23.dp,2.dp))
        .clickable(enabled=enabled,role=Role.Button,onClick=click).semantics { selected=on }.padding(horizontal=8.dp,vertical=6.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp,Alignment.CenterHorizontally)) {
        Glyph(symbol,18,if(on)c.primary else c.onSurfaceVariant,true)
        Text(label,fontSize=14.sp,lineHeight=18.sp,fontWeight=FontWeight.SemiBold,color=if(on)c.onSurface else c.onSurfaceVariant)
    }
}

// The date wheels move each other: after 31 December comes the next year. The hour and the minutes turn on their own.
// The hour always goes around, and one that has passed today rolls on to the soonest left.
@Composable
internal fun EntryDraft.DueTray(scene:BoardScene,group:WheelGroup,repeats:Boolean,openRepeat:()->Unit) {
    val pl=scene.pl
    fun t(p:String,e:String)=if(pl)p else e
    val now=scene.now.atZone(scene.zone)
    val clock=now.toLocalDateTime()
    val today=clock.toLocalDate()
    val shown=dueShown(now)
    val day=shown.toLocalDate()
    val set=deadline.isNotEmpty()
    val first=minOf(firstDay(clock),day)
    val last=maxOf(LocalDate.of(today.year+10,12,31),day)
    LaunchedEffect(Unit) { wantedDay=0 }
    // An older deadline may end between the stops.
    val exact=remember { dueAt(scene.zone)?.minute }
    val stops=remember(exact) { (minuteStops+listOfNotNull(exact)).distinct().sorted() }
    val tight=day<=today && shown.hour<=clock.hour
    val minute=stops.indexOfLast { it<=shown.minute }.coerceAtLeast(0)
    val minutes=minOf(stops.indexOfFirst { it>clock.minute }.let { if(it<0)stops.lastIndex else it },minute)..stops.lastIndex
    val large=largeText()
    val high=boardColors().high
    @Composable fun date(modifier:Modifier)=Row(modifier.band(high).padding(horizontal=5.dp),verticalAlignment=Alignment.CenterVertically) {
        Wheel(group,t("Dzień","Day"),day.toEpochDay().toInt(),first.toEpochDay().toInt()..last.toEpochDay().toInt(),false,12,
            { LocalDate.ofEpochDay(it.toLong()).dayOfMonth.toString() },Modifier.weight(48f)){ setDueDay(LocalDate.ofEpochDay(it.toLong()),now) }
        Wheel(group,t("Miesiąc","Month"),monthIndex(day),monthIndex(first)..monthIndex(last),false,5,{ monthName(it,pl) },Modifier.weight(58f)){ setDueMonth(it,now) }
        Wheel(group,t("Rok","Year"),day.year,first.year..last.year,false,3,Int::toString,Modifier.weight(68f)){ setDueYear(it,now) }
    }
    @Composable fun time(modifier:Modifier)=Row(modifier.band(high).padding(horizontal=5.dp),verticalAlignment=Alignment.CenterVertically) {
        Wheel(group,t("Godzina","Hour"),shown.hour,0..23,true,6,{ "%02d".format(it) },Modifier.weight(1f)){ setDueHour(it,now) }
        Text(":",Modifier.padding(bottom=4.dp),fontSize=fixedText(22f),fontWeight=FontWeight.SemiBold)
        Wheel(group,t("Minuty","Minutes"),minute,if(tight)minutes else 0..stops.lastIndex,!tight,6,{ "%02d".format(stops[it]) },Modifier.weight(1f)){ setDueMinute(stops[it],now) }
    }
    val dim=Modifier.fillMaxWidth().alpha(if(set)1f else .45f)
    if(large)Column(dim,horizontalAlignment=Alignment.CenterHorizontally){date(Modifier.fillMaxWidth());time(Modifier.width(150.dp))}
    else Row(dim,verticalAlignment=Alignment.CenterVertically) {
        date(Modifier.weight(174f))
        Spacer(Modifier.width(8.dp))
        time(Modifier.weight(114f))
    }
    @Composable fun buttons(modifier:Modifier) {
        if(repeats || unit.isNotEmpty())AskButton("repeat",if(unit.isEmpty())t("Powtarzać?","Repeat?") else ruleLabel(unit,every.toIntOrNull() ?: 0,pl),unit.isNotEmpty(),true,modifier,openRepeat)
        AskButton("deadline",if(fail)t("Porażka po terminie","Fails when late") else t("Porażka po terminie?","Fail when late?"),fail && set,set,modifier){fail=!fail}
    }
    if(large)Column(Modifier.padding(top=8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){buttons(Modifier.fillMaxWidth())}
    else Row(Modifier.padding(top=8.dp).height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(8.dp)){buttons(Modifier.weight(1f).fillMaxHeight())}
}

private val repeatUnits=listOf("hour","day","week","month","year")

@Composable
internal fun EntryDraft.RepeatTray(scene:BoardScene,group:WheelGroup,current:Entry?) {
    val c=MaterialTheme.colorScheme
    val pl=scene.pl
    fun t(p:String,e:String)=if(pl)p else e
    val now=scene.now.atZone(scene.zone)
    val on=unit.isNotEmpty()
    val kind=unit.ifEmpty { "week" }
    val limit=repeatLimits.getValue(kind)
    val count=if(on)(every.toIntOrNull() ?: 1).coerceIn(1,limit) else 1
    LaunchedEffect(Unit) { wantedEvery=count }
    val large=largeText()
    @Composable fun wheels(modifier:Modifier)=Row(modifier.alpha(if(on)1f else .45f),verticalAlignment=Alignment.CenterVertically) {
        Text(t("Co","Every"),fontSize=fixedText(16f),color=c.onSurfaceVariant)
        Row(Modifier.padding(start=8.dp).band(boardColors().high).padding(horizontal=6.dp),verticalAlignment=Alignment.CenterVertically) {
        Wheel(group,t("Ile","How many"),count,1..limit,false,8,Int::toString,Modifier.weight(46f)){ wantedEvery=it;setRepeat(kind,it,now) }
        // The number returns when a longer unit had no room for it.
        Wheel(group,t("Jednostka","Unit"),repeatUnits.indexOf(kind),0..repeatUnits.lastIndex,false,2,{ amountWord(repeatUnits[it],count,pl) },Modifier.weight(92f),if(pl)17.5f else 20f){
            setRepeat(repeatUnits[it],maxOf(1,wantedEvery),now) }
        }
    }
    @Composable fun days(modifier:Modifier)=Box(modifier.heightIn(min=118.dp),contentAlignment=Alignment.CenterStart) {
        if(on)ComingPath(scene,current) else Text(t("Nie powtarza się","Does not repeat"),Modifier.align(Alignment.Center),fontSize=15.sp,color=c.onSurfaceVariant)
    }
    if(large)Column{wheels(Modifier.fillMaxWidth());days(Modifier.fillMaxWidth())}
    else Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        wheels(Modifier.weight(181f))
        Spacer(Modifier.width(13.dp))
        days(Modifier.weight(137f))
    }
    Column(Modifier.fillMaxWidth().alpha(if(on)1f else .4f)) {
        Text(t("Liczone od","Counts from"),Modifier.padding(start=2.dp,top=2.dp,bottom=6.dp),fontSize=14.sp,lineHeight=18.sp,fontWeight=FontWeight.Medium,color=c.onSurfaceVariant)
        @Composable fun card(value:String,symbol:String,label:String,modifier:Modifier) {
            val chosen=schedule==value
            val shape=CircleShape
            Row(modifier.heightIn(min=50.dp).clip(shape).background(if(chosen)boardColors().high else Color.Transparent)
                .border(if(chosen)RING else 1.5.dp,if(chosen)c.primary else c.outlineVariant,shape).selectable(chosen,enabled=on,role=Role.RadioButton){schedule=value}
                .padding(horizontal=8.dp,vertical=6.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp,Alignment.CenterHorizontally)) {
                Glyph(symbol,19,if(chosen)c.primary else c.onSurfaceVariant,true)
                Text(label,fontSize=13.5.sp,lineHeight=17.sp,fontWeight=FontWeight.SemiBold,color=if(chosen)c.onSurface else c.onSurfaceVariant)
            }
        }
        @Composable fun cards(modifier:Modifier) {
            card("fixed","calendar",t("Kiedy mija termin","When it is due"),modifier)
            card("after","closed",t("Kiedy je zamknięto","When it is closed"),modifier)
        }
        if(large)Column(Modifier.selectableGroup(),verticalArrangement=Arrangement.spacedBy(8.dp)){cards(Modifier.fillMaxWidth())}
        else Row(Modifier.selectableGroup().height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(8.dp)){cards(Modifier.weight(1f).fillMaxHeight())}
    }
}

// The coming days as dots. Counted from closing they have no dates yet, so the first says how long after.
@Composable
private fun EntryDraft.ComingPath(scene:BoardScene,current:Entry?) {
    val c=MaterialTheme.colorScheme
    val pl=scene.pl
    val after=schedule=="after"
    val count=every.toIntOrNull() ?: 1
    val days=if(after)listOf(amountLabel(unit,count,pl)+"\n"+(if(pl)"po zamknięciu" else "after closed"),if(pl)"i tak dalej" else "and so on")
        else coming(current,scene.zone).map { val at=it.atZone(scene.zone).toLocalDateTime()
            shortDay(at.toLocalDate(),scene.today,pl)+if(unit=="hour")", "+clockText(at) else "" }
    Column {
        Text(if(pl)"Pierwsza powtórka" else "First repeat",fontSize=13.sp,lineHeight=17.sp,fontWeight=FontWeight.SemiBold,color=c.primary)
        days.forEachIndexed { index,label ->
            val first=index==0
            // A dotted line leads from the heading to the first day, then the days follow each other.
            Row(Modifier.drawBehind {
                val x=8.dp.toPx()
                val y=(if(first)29.dp else 14.dp).toPx()
                val gap=(if(first)11.dp else 9.dp).toPx()
                val tone=if(first)c.primary else c.outline
                if(first)drawLine(c.primary,Offset(x,4.dp.toPx()),Offset(x,y-gap),2.5.dp.toPx(),StrokeCap.Round,PathEffect.dashPathEffect(floatArrayOf(.1f,5.dp.toPx())))
                else drawLine(c.outlineVariant,Offset(x,0f),Offset(x,y-gap),2.dp.toPx())
                if(index<days.lastIndex)drawLine(c.outlineVariant,Offset(x,y+gap),Offset(x,size.height),2.dp.toPx())
                drawCircle(tone,(if(first)6.5.dp else 5.dp).toPx(),Offset(x,y),style=Stroke((if(first)3.5.dp else 2.5.dp).toPx()))
            }.padding(start=25.dp,top=if(first)20.dp else 5.dp,bottom=5.dp)) {
                Text(label,fontSize=14.sp,lineHeight=18.sp,fontWeight=if(first)FontWeight.SemiBold else FontWeight.Medium,color=if(first)c.onSurface else c.onSurfaceVariant,
                    maxLines=2,overflow=TextOverflow.Ellipsis)
            }
        }
    }
}
