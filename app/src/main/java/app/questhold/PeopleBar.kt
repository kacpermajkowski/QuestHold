package app.questhold

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlin.math.roundToInt

// What a tap on the people bar does: show the quests for someone, show those from someone in Given, or give away the dragged quest.
internal enum class BarUse { FOR, FROM, MOVE }
// The two lines on an open tile, and the same for a screen reader.
internal data class BarLabel(val word:String,val name:String,val spoken:String)
// Everyone means all quests. Anyone means open to whoever takes it. Polish names are not inflected, so aloud they follow a colon.
internal fun BoardScene.barLabel(id:String,use:BarUse):BarLabel {
    val name=if(id.isEmpty())"" else name(id)
    fun label(pl:String,en:String,plName:String,enName:String,plSpoken:String,enSpoken:String)=BarLabel(t(pl,en),t(plName,enName),t(plSpoken,enSpoken))
    return when(use) {
        BarUse.FOR -> when(id) {
            "" -> label("Dla","For","Wszystkich","Everyone","Pokaż zadania dla wszystkich","Show quests for everyone")
            me -> label("Dla","For","Ciebie","You","Pokaż zadania dla Ciebie","Show quests for you")
            else -> label("Dla","For",name,name,"Pokaż zadania dla: $name","Show quests for $name")
        }
        // Given has no Everyone.
        BarUse.FROM -> if(id==me)label("Od","From","Ciebie","You","Pokaż zadania od Ciebie","Show quests from you")
            else label("Od","From",name,name,"Pokaż zadania od: $name","Show quests from $name")
        BarUse.MOVE -> when(id) {
            "" -> label("Dla","For","Kogokolwiek","Anyone","Przekaż komukolwiek","Give to anyone")
            me -> label("Dla","For","Ciebie","You","Przekaż sobie","Give to you")
            else -> label("Dla","For",name,name,"Przekaż: $name","Give to $name")
        }
    }
}
internal fun BoardScene.newQuestLabel(id:String)=when(id) {
    "" -> t("Nowe zadanie dla kogokolwiek","New quest for anyone")
    me -> t("Nowe zadanie dla Ciebie","New quest for you")
    else -> t("Nowe zadanie dla: ","New quest for ")+name(id)
}

// Given has the assigned quests that are from this person, even when someone else posted them. Elsewhere Everyone has every quest,
// a person those assigned to them whoever gave them, and You also the open ones.
internal fun Entry.inQuestFilter(person:String,me:String,byYou:Boolean)=
    if(byYou)recipient.isNotBlank() && giver==person
    else person.isEmpty() || recipient==person || person==me && recipient.isBlank()

// Quests of one person that are due today, and how many are overdue.
internal class PersonLoad(val done:Int,val open:Int,val late:Int)
internal fun personLoad(entries:List<Entry>,person:String,scene:BoardScene):PersonLoad {
    val own=entries.filter { it.recipient==person }
    val today=own.filter { it.row.value("deadline").let { due -> due.isNotBlank() && instant(due).atZone(scene.zone).toLocalDate()==scene.today } }
    val late=own.count { scene.late(it) }
    return PersonLoad(today.count { it.completed },today.count { !it.closed && !scene.late(it) },late)
}

private class LastTap { var id:String?=null;var time=0L;var at=Offset.Zero }

// The frame around a person fills with what they finished today. The chosen one has a plain bright frame instead, and "chosen" fades between them.
private fun Modifier.frame(part:Float?,track:Color,fill:Color,edge:Color,chosen:()->Float)=drawBehind {
    val bright=chosen()
    if(part==null && bright==0f)return@drawBehind
    val line=3.dp.toPx()
    val radius=18.dp.toPx()-line/2
    val (w,h)=size
    val box=Rect(line/2,line/2,w-line/2,h-line/2)
    if(bright>0f)drawRoundRect(edge,box.topLeft,box.size,CornerRadius(radius),Stroke(line),alpha=bright)
    if(part==null || bright==1f)return@drawBehind
    // Starts in the middle of the top, like every other ring.
    val path=Path().apply {
        fun corner(x:Float,y:Float,from:Float)=arcTo(Rect(x,y,x+2*radius,y+2*radius),from,90f,false)
        moveTo(w/2,box.top)
        corner(box.right-2*radius,box.top,-90f);corner(box.right-2*radius,box.bottom-2*radius,0f)
        corner(box.left,box.bottom-2*radius,90f);corner(box.left,box.top,180f)
        close()
    }
    drawPath(path,track,1f-bright,Stroke(line))
    if(part>0f) {
        val measure=PathMeasure().apply { setPath(path,false) }
        val piece=Path()
        measure.getSegment(0f,measure.length*part,piece,true)
        drawPath(piece,fill,1f-bright,Stroke(line,cap=StrokeCap.Round))
    }
}

// Takes only this part of its width, cut off on the right and as faint as it is narrow.
private fun Modifier.squeeze(part:()->Float)=graphicsLayer { val p=part();alpha=p;clip=p<1f }.layout { content,limits ->
    val whole=content.measure(limits)
    layout((whole.width*part()).roundToInt(),whole.height){whole.place(0,0)}
}

// Only people and Anyone are drop targets. Without "everyone" the bar has no Everyone, but a dragged quest can still be dropped on Anyone.
// The chosen tile, or the one under a dragged quest, is wider and says For or From above its name.
// While dragging, names take between 56 and 112 dp. The difference is smaller than a tile (62 dp), so when one closes and the next
// opens, the finger is still on the next one.
// Outside dragging, a name, the bright frame and the tile of Everyone open and close in the same time, so the other tiles glide. Dragging does it at once.
// "create" is what a double tap on a person or Everyone does, offered to screen readers as an action.
@Composable
internal fun PeopleBar(scene:BoardScene,entries:List<Entry>,chosen:String,everyone:Boolean,moving:Entry?,over:String?,scroll:ScrollState,targets:DropTargets,
                       create:((String)->Unit)?=null,choose:(String)->Unit) {
    val c=MaterialTheme.colorScheme
    fun t(p:String,e:String)=if(scene.pl)p else e
    val use=if(moving!=null)BarUse.MOVE else if(everyone)BarUse.FOR else BarUse.FROM
    // Two lines have to fit in the height of a tile.
    val zoom=LocalDensity.current.fontScale.coerceAtMost(1.25f)
    val anyone=everyone || moving!=null
    val glide:AnimationSpec<Float> = if(moving!=null)snap() else tween(240)
    val room=animateFloatAsState(if(anyone)1f else 0f,glide,label="everyone")
    val leaving by remember { derivedStateOf { room.value>0f } }
    val ids=remember(scene.people,scene.me,anyone || leaving){(if(anyone || leaving)listOf("") else emptyList())+scene.people.keys.sortedBy { it!=scene.me }}
    // The tiles move when another one opens, so a second quick tap in the same place counts for the person tapped first.
    val pick by rememberUpdatedState(choose)
    val dragging by rememberUpdatedState(moving!=null)
    val offered by rememberUpdatedState(anyone)
    val tap=remember { LastTap() }
    fun tapped(id:String){tap.id=id.takeIf { moving==null };tap.time=android.os.SystemClock.uptimeMillis();choose(id)}
    val again=Modifier.pointerInput(Unit) {
        awaitEachGesture {
            val down=awaitFirstDown(false,PointerEventPass.Initial)
            val id=tap.id
            val second=id!=null && (id.isNotEmpty() || offered) && !dragging && down.uptimeMillis-tap.time<=viewConfiguration.doubleTapTimeoutMillis && (down.position-tap.at).getDistance()<24.dp.toPx()
            tap.id=null
            tap.at=down.position
            if(second) {
                down.consume()
                waitForUpOrCancellation(PointerEventPass.Initial)?.let { it.consume();pick(id!!) }
            }
        }
    }
    Row(Modifier.fillMaxWidth().then(again).horizontalScroll(scroll).padding(start=10.dp,top=4.dp,end=10.dp,bottom=6.dp)) {
        for(id in ids) key(id) {
            // A tile that is leaving is only a picture: no taps, no drops, nothing for screen readers.
            val there=id.isNotEmpty() || anyone
            fun width()=if(id.isEmpty() && moving==null)room.value else 1f
            val load=remember(entries,scene,id){personLoad(entries,id,scene)}
            val target="p:$id"
            val hit=over==target
            val on=moving==null && id==chosen
            val kept=remember { arrayOf<BarLabel?>(null) }
            if(there)kept[0]=scene.barLabel(id,use)
            val label=kept[0] ?: scene.barLabel(id,BarUse.FOR)
            val open=animateFloatAsState(if(on || hit)1f else 0f,glide,label="name")
            val named by remember { derivedStateOf { open.value>0f } }
            val view=remember { BringIntoViewRequester() }
            // The frame that closes keeps the color it had.
            val edge=remember { arrayOf(c.onSurface) }
            if(on || hit)edge[0]=if(hit)c.primary else c.onSurface
            // Follows the tile while it grows, or while Everyone pushes it aside. A new width is laid out one frame later.
            LaunchedEffect(on,anyone) {
                while(on) {
                    val grown=open.value==1f && room.value==(if(anyone)1f else 0f)
                    withFrameNanos {}
                    view.bringIntoView()
                    if(grown)break
                }
            }
            // The tile under a dragged quest grows to the right, so it moves in from the edge and stays under the finger.
            LaunchedEffect(hit){if(hit) { withFrameNanos {};view.bringIntoView() }}
            if(there)DisposableEffect(targets,target) { onDispose { targets.forget(target) } }
            Box(Modifier.bringIntoViewRequester(view).then(if(there)Modifier.drop(targets,target) else Modifier).squeeze(::width)) {
              Box(Modifier.clip(RoundedCornerShape(22.dp)).clickable(there,role=if(moving==null)Role.Tab else Role.Button){tapped(id)}
                .clearAndSetSemantics {
                    if(!there)return@clearAndSetSemantics
                    contentDescription=label.spoken
                    val facts=listOfNotNull(if(load.done+load.open>0)t("Dzisiaj ${load.done} z ${load.done+load.open}","${load.done} of ${load.done+load.open} done today") else null,
                        if(load.late>0)t("Zaległe: ${load.late}","${load.late} overdue") else null)
                    if(facts.isNotEmpty())stateDescription=facts.joinToString(", ")
                    role=if(moving==null)Role.Tab else Role.Button
                    if(moving==null)selected=on
                    onClick { choose(id);true }
                    if(create!=null && moving==null)
                        customActions=listOf(CustomAccessibilityAction(scene.newQuestLabel(id)){create(id);true})
                }.padding(4.dp)) {
                val today=load.done+load.open
                val part=if(moving==null && today+load.late>0)load.done/(today+load.late).toFloat() else null
                Row(Modifier.height(54.dp).alpha(if(moving?.recipient==id).4f else 1f).frame(part,c.track,c.primary,edge[0]) { open.value }.padding(horizontal=6.5.dp),verticalAlignment=Alignment.CenterVertically) {
                    PersonMark(scene,id,personShape(41),DpSize(41.dp,41.dp),18f,deep=true)
                    if(on || hit || moving==null && named)Column(Modifier.squeeze { if(moving!=null)1f else open.value }.padding(start=9.dp,end=8.dp).widthIn(if(hit)56.dp else 0.dp,if(hit)112.dp else 150.dp)) {
                        // For and From fade into each other when the tab changes, and the tile glides to the new width.
                        AnimatedContent(label.word,transitionSpec={ (fadeIn(tween(240)) togetherWith fadeOut(tween(240))).using(SizeTransform(false){ _,_ -> tween(240) }) },label="word") {
                            Text(it,color=c.onSurfaceVariant,fontSize=fixedText(13*zoom),lineHeight=fixedText(15*zoom),maxLines=1,softWrap=false)
                        }
                        // A long name gets smaller down to the normal size, and only then loses its end.
                        FitText(label.name,fixedText(17*zoom),fixedText(17*zoom.coerceAtMost(1f)),fixedText(20*zoom),FontWeight.Bold,c.onSurface)
                    }
                }
              }
                if(load.late>0 && moving==null)Box(Modifier.align(Alignment.TopEnd).offset((-1).dp,1.dp).clearAndSetSemantics {}.defaultMinSize(20.dp,20.dp)
                    .background(c.surface,CircleShape).padding(2.dp).background(c.error,CircleShape).padding(horizontal=4.dp),contentAlignment=Alignment.Center) {
                    Text(load.late.toString(),color=c.onError,fontWeight=FontWeight.Bold,fontSize=fixedText(12f),lineHeight=fixedText(16f))
                }
            }
        }
    }
}
