package app.questhold

import android.animation.ValueAnimator
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.time.*

private fun sampleQuest(id:String,title:String,recipient:String,due:Instant,done:Boolean=false)=Entry(JSONObject().put("id",id).put("state",if(done)"done" else "active")
    .put("giver","me").put("creator","me").put("recipient",recipient).put("deadline",due.toString()).put("created",Instant.EPOCH.toString())
    .put("changed",(if(done)due else Instant.EPOCH).toString()).put("config",JSONObject()),JSONObject().put("title",title),null)

private const val PLANTS="plants"
private const val SHOP="shop"
private const val ADD="add"
private const val OLA="p:ola"

// How long the result stays before the next card.
internal const val INTRO_RESULT=1300L

// The real rows and bars with sample quests that exist only here. Everything is dimmed except what to touch, and a layer above them takes the
// gesture, so nothing else reacts. For a screen reader the whole board is one button that does the same.
@Composable
internal fun PracticeCard(card:IntroCard,profile:Snapshot,pl:Boolean,steps:IntroSteps,next:()->Unit,skip:()->Unit) {
    fun t(p:String,e:String)=if(pl)p else e
    val title=when(card) {
        IntroCard.FINISH -> t("Dotknij kółka, aby ukończyć zadanie","Tap the circle to finish a quest")
        IntroCard.GIVE -> t("Przytrzymaj zadanie i przeciągnij na osobę","Hold a quest and drag it to a person")
        else -> t("Dotknij +, aby dodać zadanie","Tap + to add a quest")
    }
    val least=if(largeText())520.dp else 440.dp
    Column(Modifier.fillMaxSize().semantics { paneTitle=title }) {
        IntroBar(steps,pl,t("Pomiń","Skip"),skip)
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val room=constraints.maxHeight
            // The board takes what the title leaves. On a low screen it keeps its height and the card scrolls.
            Layout({
                IntroTitle(title,Modifier.padding(start=20.dp,end=20.dp,top=8.dp,bottom=20.dp))
                CompositionLocalProvider(LocalFaces provides mapOf("me" to profile.avatar)) { PracticeBoard(card,profile.name,pl,next) }
            },Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) { (words,board),limits ->
                val top=words.measure(limits.copy(minWidth=0,minHeight=0))
                val height=maxOf(room-top.height,least.roundToPx())
                val below=board.measure(Constraints.fixed(limits.maxWidth,height))
                layout(limits.maxWidth,top.height+height) { top.place(0,0);below.place(0,top.height) }
            }
        }
    }
}

@Composable
private fun PracticeBoard(card:IntroCard,name:String,pl:Boolean,next:()->Unit) {
    fun t(p:String,e:String)=if(pl)p else e
    val c=MaterialTheme.colorScheme
    val view=LocalView.current
    val density=LocalDensity.current
    val large=largeText()
    val giving=card==IntroCard.GIVE
    val zone=ZoneId.systemDefault()
    // A day ahead, so none of the sample quests is overdue.
    val day=remember { LocalDate.now().plusDays(1) }
    fun at(hour:Int)=day.atTime(hour,0).atZone(zone).toInstant()
    val scene=remember(pl,name) { BoardScene(pl,"me",true,linkedMapOf("me" to name,"ola" to "Ola","marek" to "Marek"),emptyMap(),at(10),zone,emptyMap()) }
    // Null until the gesture is done. Then the person who got the quest, or just a mark that it worked.
    var done by remember { mutableStateOf<String?>(null) }
    val proceed by rememberUpdatedState(next)
    LaunchedEffect(done) { if(done!=null) { delay(INTRO_RESULT);proceed() } }
    val quests=remember(pl,done) { listOfNotNull(
        if(card==IntroCard.ADD && done!=null)sampleQuest("new",t("Zadzwonić do babci","Call grandma"),"me",at(12)) else null,
        sampleQuest(PLANTS,t("Podlać kwiaty","Water the plants"),"me",at(18),card==IntroCard.FINISH && done!=null),
        sampleQuest(SHOP,t("Zrobić zakupy","Do the shopping"),if(giving)done ?: "me" else "me",at(20)),
        if(large)null else sampleQuest("rubbish",t("Wynieść śmieci","Take out the rubbish"),"marek",at(21))) }
    val carried=quests.first { it.id==SHOP }
    val targets=remember { DropTargets() }
    var board by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val spots=remember { mutableStateMapOf<String,Rect>() }
    fun Modifier.spot(key:String)=onGloballyPositioned { here -> board?.takeIf { it.isAttached }?.let { spots[key]=it.localBoundingBoxOf(here) } }
    var tile by remember { mutableStateOf<Rect?>(null) }
    if(giving)targets.placed={ if(it==OLA)tile=targets.box(OLA) }

    // Where the finger holds the quest.
    var held by remember { mutableStateOf<Offset?>(null) }
    // The gesture is shown again and again until the person starts it.
    val shown=remember { Animatable(Offset.Zero,Offset.VectorConverter) }
    var showing by remember { mutableStateOf(false) }
    var landed by remember { mutableStateOf(false) }
    if(giving)LaunchedEffect(held==null && done==null,tile!=null && spots[SHOP]!=null) {
        showing=false;landed=false
        if(held!=null || done!=null || !ValueAnimator.areAnimatorsEnabled())return@LaunchedEffect
        while(true) {
            delay(700)
            val from=spots[SHOP] ?: return@LaunchedEffect
            val to=tile ?: return@LaunchedEffect
            shown.snapTo(from.center)
            showing=true
            delay(350)
            shown.animateTo(with(density) { Offset(to.left+25.dp.toPx(),to.bottom+2.dp.toPx()) },tween(1100))
            landed=true
            delay(1600)
            showing=false;landed=false
        }
    }
    val lifted=held!=null || showing
    val over=held?.let(targets::at)?.takeIf { it.startsWith("p:") } ?: if(landed)OLA else null

    val shape=RoundedCornerShape(topStart=34.dp,topEnd=34.dp)
    BoxWithConstraints(Modifier.padding(horizontal=6.dp).clip(shape).border(2.dp,c.track,shape).onGloballyPositioned { board=it;targets.board=it;tile=targets.box(OLA) }) {
        // The days to drop on take too much room on lower screens, and this card is about people.
        val days=giving && done==null && !large && maxHeight>=610.dp
        Column(Modifier.fillMaxWidth().wrapContentHeight(Alignment.Top,true).padding(top=8.dp).clearAndSetSemantics {}) {
            PeopleBar(scene,quests,"me",true,if(giving && done==null)carried else null,over,rememberScrollState(),targets) {}
            BoardTabs(scene,BoardTab.QUESTS) {}
            Column(Modifier.padding(start=6.dp,top=8.dp,end=6.dp)) {
                SampleHeading(scene,quests)
                for(quest in quests)key(quest.id) { Box(Modifier.spot(quest.id)) {
                    BoardCard(scene,quest,CardLook(day,fresh=quest.id=="new" || giving && done!=null && quest.id==SHOP),Modifier.alpha(if(lifted && quest.id==SHOP)0f else 1f),{},{}) {}
                } }
            }
        }
        Column(Modifier.align(Alignment.BottomCenter).background(c.surface).clearAndSetSemantics {}) {
            if(days)MovePanel(scene,carried,null,targets,Modifier,{}) {}
            else if(!giving)Box(Modifier.padding(start=12.dp,top=6.dp,end=12.dp).spot(ADD)) {
                AddField("",t("Co jest do zrobienia?","What needs doing?"),"","",Modifier.fillMaxWidth(),true,{}) {}
            }
            SampleTabs(pl)
        }
        Spotlight(card,spots,tile,lifted,landed,done!=null)
        if(lifted)key(showing) { CarriedCard(scene,carried) { held ?: shown.value.takeIf { showing } } }
        if(showing)Canvas(Modifier.matchParentSize()) {
            drawCircle(Color.White.copy(alpha=.35f),16.dp.toPx(),shown.value)
            drawCircle(Color.White,16.dp.toPx(),shown.value,style=Stroke(2.5.dp.toPx()))
        }
        val label=when(card) {
            IntroCard.FINISH -> t("Wykonaj · Podlać kwiaty","Complete · Water the plants")
            IntroCard.GIVE -> t("Przekaż: Ola · Zrobić zakupy","Give to Ola · Do the shopping")
            else -> t("Dodaj zadanie","Add a quest")
        }
        val result=when(card) {
            IntroCard.FINISH -> t("Gotowe","Done")
            IntroCard.GIVE -> t("Przekazano: ","Given to ")+scene.name(done.orEmpty())
            else -> t("Dodano: Zadzwonić do babci","Added: Call grandma")
        }
        fun finish(person:String) { if(done==null) { view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);done=person } }
        Box(Modifier.matchParentSize().clearAndSetSemantics {
            if(done==null) { contentDescription=label;role=Role.Button;onClick(label) { finish("ola");true } }
            else { contentDescription=result;liveRegion=LiveRegionMode.Polite }
        }.pointerInput(Unit) {
            if(!giving)detectTapGestures { point ->
                val hit=if(card==IntroCard.FINISH)spots[PLANTS]?.let { (point-it.ring(this)).getDistance()<=34.dp.toPx() } else spots[ADD]?.plus(this)?.contains(point)
                if(hit==true)finish("ola")
            } else detectDragGesturesAfterLongPress(onDragStart={ point ->
                if(done==null && spots[SHOP]?.contains(point)==true) { view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);held=point }
            },onDragEnd={
                val person=held?.let(targets::at)?.takeIf { it.startsWith("p:") }?.drop(2)
                held=null
                if(person!=null && person!="me")finish(person)
            },onDragCancel={ held=null }) { change,_ -> if(held!=null) { change.consume();held=change.position } }
        })
    }
}

// The circle of a row, and the plus of the field.
private fun Rect.ring(density:Density)=with(density) { Offset(left+30.dp.toPx(),center.y) }
private fun Rect.plus(density:Density)=with(density) { Rect(left,top,left+68.dp.toPx(),bottom).inflate(5.dp.toPx()) }

@Composable
private fun SampleHeading(scene:BoardScene,quests:List<Entry>) {
    val done=quests.count { it.closed }
    Row(Modifier.fillMaxWidth().padding(start=9.dp,top=4.dp,end=14.dp,bottom=4.dp),verticalAlignment=Alignment.CenterVertically) {
        ProgressDiamond(DayCount(done,0,0,quests.size-done)) { Text("$done/${quests.size}",fontSize=fixedText(17f),fontWeight=FontWeight.Bold,maxLines=1) }
        Text(scene.t("Dzisiaj","Today"),Modifier.padding(start=11.dp),fontSize=if(largeText())20.sp else 25.sp,fontWeight=FontWeight.Bold)
    }
}

// Dims the board around what to touch and marks it. It goes away to show the result.
@Composable
private fun BoxScope.Spotlight(card:IntroCard,spots:Map<String,Rect>,tile:Rect?,lifted:Boolean,landed:Boolean,done:Boolean) {
    val c=MaterialTheme.colorScheme
    val strength by animateFloatAsState(if(done)0f else 1f,tween(200),label="spotlight")
    Canvas(Modifier.matchParentSize().graphicsLayer { alpha=strength }) {
        val holes=Path()
        fun hole(at:Rect,radius:Dp)=holes.addRoundRect(RoundRect(at,CornerRadius(radius.toPx())))
        val row=spots[PLANTS]
        val add=spots[ADD]
        val slot=spots[SHOP]
        when(card) {
            IntroCard.FINISH -> row?.let { hole(it,24.dp) }
            IntroCard.ADD -> add?.let { hole(it,28.dp) }
            else -> { tile?.let { hole(it,22.dp) };if(!lifted)slot?.let { hole(it,24.dp) } }
        }
        val all=Path().apply { addRect(size.toRect()) }
        drawPath(Path.combine(PathOperation.Difference,all,holes),c.surface.copy(alpha=.72f))
        val line=3.dp.toPx()
        when(card) {
            IntroCard.FINISH -> row?.ring(this)?.let {
                drawCircle(c.primary.copy(alpha=.22f),29.dp.toPx(),it)
                drawCircle(c.primary,29.dp.toPx(),it,style=Stroke(line))
            }
            IntroCard.ADD -> add?.plus(this)?.let { drawRoundRect(c.primary,it.topLeft,it.size,CornerRadius(32.dp.toPx()),Stroke(line)) }
            else -> if(slot!=null && tile!=null) {
                val dash=PathEffect.dashPathEffect(floatArrayOf(7.dp.toPx(),7.dp.toPx()))
                val place=if(lifted)slot.deflate(4.dp.toPx()) else slot
                drawRoundRect(c.primary,place.topLeft,place.size,CornerRadius(20.dp.toPx()),Stroke(2.dp.toPx(),pathEffect=dash))
                // The way up, beside the words of the other quests. The carried card covers its end.
                val x=size.width*.78f
                if(landed)drawLine(c.primary,Offset(x,place.top),Offset(x,tile.bottom+70.dp.toPx()),line,pathEffect=dash)
            }
        }
    }
}

// The tabs of HoldTabs, which needs the whole app.
@Composable
private fun SampleTabs(pl:Boolean) {
    val c=MaterialTheme.colorScheme
    val labels=if(pl)listOf("Tablica","Czat","Dom") else listOf("Board","Chat","House")
    Row(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=6.dp).background(c.surfaceContainer,cardShape).padding(4.dp)) {
        listOf("task","chat","people").forEachIndexed { index,symbol ->
            val on=index==0
            val ink=if(on)c.primary else c.onSurfaceVariant
            Column(Modifier.weight(1f).clip(menuShape).background(if(on)c.raised else Color.Transparent).heightIn(min=50.dp).padding(vertical=4.dp),
                horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(1.dp,Alignment.CenterVertically)) {
                Glyph(symbol,21,ink,true)
                Text(labels[index],color=if(on)c.onSurface else ink,fontSize=12.sp,lineHeight=16.sp,maxLines=1,fontWeight=if(on)FontWeight.Bold else FontWeight.Normal)
            }
        }
    }
}
