package app.questhold

import androidx.compose.animation.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.launch
import org.json.JSONObject
import kotlin.math.roundToInt

internal enum class RemindView { LIST, EDIT }

private class SpanLook(val symbol:String,val ink:Color,val band:Color)
@Composable
private fun RemindSpan.look():SpanLook {
    val c=MaterialTheme.colorScheme
    val dark=boardColors().dark
    return when(this) {
        RemindSpan.DAYS -> if(dark)SpanLook("calendar",Color(0xFF9DC3F5),Color(0xFF2E3444)) else SpanLook("calendar",Color(0xFF1C64AE),Color(0xFFE6F1FB))
        RemindSpan.HOURS -> SpanLook("clock",c.primary,c.primaryContainer)
        RemindSpan.MINUTES -> if(dark)SpanLook("timer",Color(0xFFCFE08F),Color(0xFF3A3C30)) else SpanLook("timer",Color(0xFF5F6A12),Color(0xFFF1F4DA))
    }
}
private fun RemindSpan.label(pl:Boolean)=when(this) {
    RemindSpan.MINUTES -> if(pl)"Minuty" else "Minutes"
    RemindSpan.HOURS -> if(pl)"Godziny" else "Hours"
    RemindSpan.DAYS -> if(pl)"Dni" else "Days"
}

// The earliest first.
private fun EntryDraft.remindersInOrder()=alarms.sortedByDescending { it.optInt("min") }
private fun JSONObject.sentence(pl:Boolean)=timeBefore(optInt("min"),pl)+if(pl)" przed" else " before"
private fun String.capital()=replaceFirstChar { it.titlecase() }

private const val REMIND="remind"
internal fun EntryDraft.openReminder(rule:JSONObject?) {
    val open=tray==REMIND
    if(open && remindView==RemindView.EDIT && reminding===rule){ tray="";return }
    remindBack=open && remindView==RemindView.LIST
    reminding=rule
    remindView=RemindView.EDIT
    tray=REMIND
}
internal fun EntryDraft.openReminders() {
    if(tray==REMIND && remindView==RemindView.LIST){ tray="";return }
    remindView=RemindView.LIST;reminding=null
    tray=REMIND
}
// Back inside the tray. False when there is nothing to go back to.
internal fun EntryDraft.reminderBack():Boolean {
    if(!canGoBack())return false
    remindView=RemindView.LIST;reminding=null
    return true
}
internal fun EntryDraft.canGoBack()=remindView==RemindView.EDIT && remindBack
internal fun EntryDraft.reminderTitle(pl:Boolean)=when {
    remindView==RemindView.LIST -> if(pl)"Przypomnienia" else "Reminders"
    reminding==null -> if(remindBack || alarms.isNotEmpty())(if(pl)"Nowe przypomnienie" else "New reminder") else if(pl)"Kiedy przypomnieć?" else "When to remind?"
    remindBack -> if(pl)"Przypomnienie" else "Reminder"
    else -> if(pl)"Kiedy przypomnieć?" else "When to remind?"
}

@Composable
private fun CardLine(symbol:String,text:String,filled:Boolean,open:Boolean,modifier:Modifier=Modifier.fillMaxWidth(),detail:String="",label:String=text,click:()->Unit) {
    val c=MaterialTheme.colorScheme
    val round=if(detail.isEmpty())23.dp else 27.dp
    val shape=RoundedCornerShape(round)
    Row(modifier.heightIn(min=if(detail.isEmpty())46.dp else 54.dp).clip(shape)
        .clickable(role=Role.Button,onClick=click).semantics { contentDescription=label }
        .then(if(open)Modifier.ringed(true,if(filled)boardColors().high else Color.Transparent,round).padding(horizontal=17.dp-RING-GAP) else (if(filled)Modifier.background(boardColors().high) else Modifier.dashed(c.outline.copy(alpha=.6f),round,2.dp)).padding(horizontal=17.dp,vertical=6.dp)),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        Glyph(symbol,19,if(filled)c.primary else c.onSurfaceVariant,true)
        Column(Modifier.weight(1f)) {
            Text(text,fontSize=15.sp,lineHeight=20.sp,fontWeight=FontWeight.SemiBold,color=if(filled)c.onSurface else c.onSurfaceVariant,maxLines=2,overflow=TextOverflow.Ellipsis)
            if(detail.isNotEmpty())Text(detail,fontSize=13.sp,lineHeight=17.sp,color=c.onSurfaceVariant,maxLines=1,overflow=TextOverflow.Ellipsis)
        }
    }
}

// Before the first reminder the card offers to add one. Then one line sums them up, with a button for the next.
@Composable
internal fun EntryDraft.ReminderRows(scene:BoardScene,editable:Boolean) {
    val pl=scene.pl
    fun t(p:String,e:String)=if(pl)p else e
    val open=tray==REMIND
    val rows=remindersInOrder()
    if(rows.isEmpty()) {
        if(editable)CardLine("bell",t("Dodaj przypomnienie","Add a reminder"),false,open) {
            openReminder(null)
            // Something is chosen from the start, and the tray opens to change it.
            if(tray==REMIND)firstReminder(scene.now.atZone(scene.zone))
        }
        return
    }
    val detail=rows.joinToString(", ") { timeBefore(it.optInt("min"),pl,true) }+t(" przed"," before")
    Row(Modifier.height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        CardLine("bell",t("Przypomnienia: ${rows.size}",if(rows.size==1)"1 reminder" else "${rows.size} reminders"),true,open,Modifier.weight(1f),detail){ openReminders() }
        if(editable && (tray.isEmpty() || open))Box(Modifier.width(54.dp).fillMaxHeight().clip(CircleShape).background(boardColors().high)
            .clickable(role=Role.Button){ openReminder(null) }.semantics { contentDescription=t("Dodaj przypomnienie","Add a reminder") },contentAlignment=Alignment.Center) {
            Glyph("plus",19,MaterialTheme.colorScheme.primary,true)
        }
    }
}

@Composable
internal fun EntryDraft.RemindTray(vm:AccountModel,h:String,scene:BoardScene,editable:Boolean) {
    val pl=scene.pl
    val c=MaterialTheme.colorScheme
    fun t(p:String,e:String)=if(pl)p else e
    NotificationPrompt(pl)
    if(!holdSends(vm.groups,h,NoticeType.REMINDER))Text(t("Ten Hold nie wysyła teraz przypomnień.","This Hold doesn’t send reminders right now."),Modifier.padding(bottom=8.dp),fontSize=13.sp,lineHeight=18.sp,color=c.onSurfaceVariant)
    when(remindView) {
        RemindView.LIST -> ReminderList(scene,editable)
        RemindView.EDIT -> ReminderTime(scene)
    }
}

@Composable
private fun EntryDraft.arrival(minutes:Int,scene:BoardScene):String {
    val due=dueShown(scene.now.atZone(scene.zone)).atZone(scene.zone).toInstant()
    val at=due.minusSeconds(minutes*60L)
    return if(at<=scene.now)scene.t("Ta pora już minęła","Already passed") else dueText(at.atZone(scene.zone).toLocalDateTime(),scene.today,scene.pl)
}

// The path to the deadline: the reminders on one line that ends with it.
@Composable
private fun EntryDraft.ReminderList(scene:BoardScene,editable:Boolean) {
    val c=MaterialTheme.colorScheme
    val pl=scene.pl
    val line=c.outlineVariant
    fun t(p:String,e:String)=if(pl)p else e
    val rows=remindersInOrder()
    @Composable fun row(rule:JSONObject) {
        val look=RemindSpan.of(rule.optInt("min")).look()
        Row(Modifier.fillMaxWidth().heightIn(min=52.dp).drawBehind { val x=20.dp.toPx();drawLine(line,Offset(x,size.height/2+18.dp.toPx()),Offset(x,size.height+8.dp.toPx()),2.5.dp.toPx()) },
            verticalAlignment=Alignment.CenterVertically) {
            Row(Modifier.weight(1f).clip(CircleShape).clickable(enabled=editable,role=Role.Button){ openReminder(rule) }.padding(start=2.dp,top=4.dp,bottom=4.dp),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(36.dp).border(RING,look.ink,CircleShape),contentAlignment=Alignment.Center){Glyph(look.symbol,17,look.ink,true)}
                Column(Modifier.weight(1f)) {
                    Text(rule.sentence(pl).capital(),fontSize=15.sp,lineHeight=20.sp,fontWeight=FontWeight.SemiBold)
                    if(deadline.isEmpty())FieldProblem(t("Wybierz termin","Choose a deadline"))
                    else Text(arrival(rule.optInt("min"),scene),fontSize=13.sp,lineHeight=17.sp,color=c.onSurfaceVariant)
                }
            }
            IconButton(onClick={dropReminder(rule);if(alarms.isEmpty())tray=""},modifier=Modifier.semantics { contentDescription=t("Usuń: ","Remove: ")+rule.sentence(pl) }){Glyph("close",15,c.onSurfaceVariant,true)}
        }
    }
    for(rule in rows)row(rule)
    if(rows.isNotEmpty() && deadline.isNotEmpty())Row(Modifier.fillMaxWidth().heightIn(min=52.dp).padding(start=2.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(36.dp).background(boardColors().high,CircleShape),contentAlignment=Alignment.Center){Glyph("deadline",16,c.onSurface,true)}
        Text(t("Termin: ","Due ")+dueText(dueShown(scene.now.atZone(scene.zone)),scene.today,pl),fontSize=14.sp,lineHeight=19.sp,fontWeight=FontWeight.SemiBold,color=c.onSurfaceVariant)
    }
    if(editable)Box(Modifier.padding(top=8.dp)){CardLine("plus",t("Dodaj przypomnienie","Add a reminder"),false,false){ openReminder(null) }}
}

// Minutes, hours or days first, then the exact number.
@Composable
private fun EntryDraft.ReminderTime(scene:BoardScene) {
    val c=MaterialTheme.colorScheme
    val board=boardColors()
    val pl=scene.pl
    fun t(p:String,e:String)=if(pl)p else e
    val now=scene.now.atZone(scene.zone)
    val room=reminderRoom(now)
    if(room<1) {
        Text(t("Termin jest za blisko, aby o nim przypomnieć.","The deadline is too close for a reminder."),Modifier.padding(vertical=8.dp),fontSize=14.sp,lineHeight=19.sp,color=c.onSurfaceVariant)
        return
    }
    val chosen=reminding?.optInt("min")
    val span=if(chosen!=null)RemindSpan.of(chosen) else if(RemindSpan.HOURS.largest(room)>0)RemindSpan.HOURS else RemindSpan.MINUTES
    val look=span.look()
    val spans=RemindSpan.values().filter { it.largest(room)>0 }
    // Large names would break inside the word, so they stand under each other.
    val stacked=largeText() || narrowScreen() && LocalDensity.current.fontScale>1.1f
    if(spans.size>1)ChoiceTrack(stacked) { place ->
        for(one in spans) {
            val on=chosen!=null && one==span
            val own=one.look()
            val fill by animateColorAsState(if(on)board.high else Color.Transparent,tween(260),label="span")
            Row(place.heightIn(min=44.dp).clip(CircleShape).background(fill)
                .clickable(role=Role.Button){ if(!on)putReminder(one.suggest(room,alarms.filter { it!==reminding }.map { it.optInt("min") }.toSet()),now) }
                .semantics { selected=on }.padding(horizontal=2.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp,Alignment.CenterHorizontally)) {
                Glyph(own.symbol,18,own.ink,true)
                Text(one.label(pl),fontSize=14.5.sp,lineHeight=18.sp,fontWeight=FontWeight.SemiBold,color=if(on)c.onSurface else c.onSurfaceVariant)
            }
        }
    }
    Row(Modifier.fillMaxWidth().padding(vertical=10.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        @Composable fun step(symbol:String,label:String,by:Int) {
            val next=chosen?.let { (span.place(it,room)+by).takeIf { place -> place in span.low()..span.high(room) } }
            Box(Modifier.size(48.dp).alpha(if(next==null).35f else 1f).clip(CircleShape).background(board.high)
                .clickable(enabled=next!=null,role=Role.Button){ putReminder(span.at(next!!),now) }.semantics { contentDescription=label },contentAlignment=Alignment.Center){Glyph(symbol,19,c.onSurface,true)}
        }
        step("minus",t("Później","Closer to the deadline"),-1)
        Column(Modifier.weight(1f).semantics(mergeDescendants=true) { liveRegion=LiveRegionMode.Polite },horizontalAlignment=Alignment.CenterHorizontally) {
            Text(chosen?.let { timeBefore(it,pl)+t(" przed"," before") } ?: t("Jeszcze nie wybrano","No reminder yet"),fontSize=23.sp,lineHeight=30.sp,fontWeight=FontWeight.Bold,textAlign=TextAlign.Center)
            Text(chosen?.let { arrival(it,scene) } ?: if(spans.size>1)t("Wybierz minuty, godziny lub dni","Choose minutes, hours or days") else t("Przesuń suwak","Move the slider"),
                fontSize=if(chosen==null)13.sp else 14.sp,lineHeight=19.sp,fontWeight=if(chosen==null)FontWeight.Normal else FontWeight.SemiBold,color=if(chosen==null)c.onSurfaceVariant else look.ink,textAlign=TextAlign.Center)
        }
        step("plus",t("Wcześniej","Earlier"),1)
    }
    SpanSlider(span,chosen,room,pl,chosen!=null || spans.size==1){ putReminder(it,now) }
}

// While dragging the scale stays, so the thumb never jumps. Letting go on a value of a neighbor glides over to its range.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SpanSlider(span:RemindSpan,chosen:Int?,room:Int,pl:Boolean,enabled:Boolean,change:(Int)->Unit) {
    val c=MaterialTheme.colorScheme
    val scope=rememberCoroutineScope()
    var held by remember { mutableStateOf(false) }
    var scale by remember { mutableStateOf(span) }
    LaunchedEffect(span,held) { if(!held)scale=span }
    val goal=scale.part(scale.place(chosen ?: scale.minutes,room),room)
    val thumb=remember { Animatable(goal) }
    var glided by remember { mutableStateOf(scale) }
    LaunchedEffect(goal,scale,held) { if(!held) {
        val time=if(glided==scale)200 else 420
        glided=scale
        thumb.animateTo(goal,tween(time,easing=LinearOutSlowInEasing))
    } }
    val ink by animateColorAsState(span.look().ink,tween(250),label="ink")
    Column(Modifier.fillMaxWidth().alpha(if(enabled)1f else .35f)) {
        Slider(thumb.value,{ part ->
            held=true
            val place=(scale.low()+part*(scale.high(room)-scale.low())).roundToInt()
            scope.launch { thumb.snapTo(scale.part(place,room)) }
            change(scale.at(place))
        },Modifier.fillMaxWidth().semantics {
            contentDescription=if(pl)"Ile przed terminem" else "Time before the deadline"
            stateDescription=chosen?.let { timeBefore(it,pl) }.orEmpty()
        },enabled,onValueChangeFinished={held=false},
            thumb={ Box(Modifier.size(26.dp).background(c.surfaceContainer,CircleShape).border(5.dp,ink,CircleShape)) },
            track={ Box(Modifier.fillMaxWidth().height(8.dp).background(c.surface,CircleShape)) {
                Box(Modifier.fillMaxWidth(thumb.value.coerceIn(0f,1f)).fillMaxHeight().background(ink,CircleShape))
            } })
        AnimatedContent(scale,Modifier.fillMaxWidth().clipToBounds(),transitionSpec={
            val side=if(targetState>initialState)1 else -1
            (slideInHorizontally(tween(420)) { it*side }+fadeIn(tween(420))) togetherWith (slideOutHorizontally(tween(420)) { -it*side }+fadeOut(tween(420)))
        },label="scale") { shown ->
            val ticks=shown.ticks(room)
            Layout({
                for(place in ticks) {
                    val time=shown.at(place)
                    val near=RemindSpan.of(time)
                    // The values of the neighbors carry their unit and color.
                    Box(Modifier.sizeIn(minWidth=24.dp,minHeight=32.dp).clickable(enabled=enabled,role=Role.Button){change(time)}.semantics { contentDescription=timeBefore(time,pl) },contentAlignment=Alignment.Center) {
                        Text(if(near==shown)place.toString() else timeBefore(time,pl,true),fontSize=12.sp,lineHeight=16.sp,maxLines=1,softWrap=false,
                            fontWeight=if(near==shown)FontWeight.Medium else FontWeight.SemiBold,color=if(near==shown)c.onSurfaceVariant else near.look().ink)
                    }
                }
            },Modifier.fillMaxWidth()) { items,limits ->
                val placed=items.map { it.measure(limits.copy(minWidth=0,minHeight=0)) }
                val inset=11.dp.toPx()
                layout(limits.maxWidth,placed.maxOfOrNull { it.height } ?: 0) {
                    placed.forEachIndexed { index,item ->
                        val x=inset+(limits.maxWidth-2*inset)*shown.part(ticks[index],room)-item.width/2f
                        item.place(x.roundToInt().coerceIn(0,maxOf(0,limits.maxWidth-item.width)),0)
                    }
                }
            }
        }
    }
}
