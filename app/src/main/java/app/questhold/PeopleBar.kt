package app.questhold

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
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*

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

// The frame around a person fills with what they finished today. The chosen one has a plain bright frame instead.
private fun Modifier.frame(part:Float?,track:Color,fill:Color,edge:Color?)=drawBehind {
    if(part==null && edge==null)return@drawBehind
    val line=3.dp.toPx()
    val radius=18.dp.toPx()-line/2
    val (w,h)=size
    val box=Rect(line/2,line/2,w-line/2,h-line/2)
    if(edge!=null)return@drawBehind drawRoundRect(edge,box.topLeft,box.size,CornerRadius(radius),Stroke(line))
    // Starts in the middle of the top, like every other ring.
    val path=Path().apply {
        fun corner(x:Float,y:Float,from:Float)=arcTo(Rect(x,y,x+2*radius,y+2*radius),from,90f,false)
        moveTo(w/2,box.top)
        corner(box.right-2*radius,box.top,-90f);corner(box.right-2*radius,box.bottom-2*radius,0f)
        corner(box.left,box.bottom-2*radius,90f);corner(box.left,box.top,180f)
        close()
    }
    drawPath(path,track,style=Stroke(line))
    if(part!=null && part>0f) {
        val measure=PathMeasure().apply { setPath(path,false) }
        val piece=Path()
        measure.getSegment(0f,measure.length*part,piece,true)
        drawPath(piece,fill,style=Stroke(line,cap=StrokeCap.Round))
    }
}

// Only people and Anyone are drop targets. Without "everyone" the bar has no Everyone, but a dragged quest can still be dropped on Anyone.
// The chosen tile, or the one under a dragged quest, is wider and shows its name.
// While dragging, names take between 56 and 112 dp. The difference is smaller than a tile (62 dp), so when one closes and the next
// opens, the finger is still on the next one.
// "create" is what a double tap on a person or Everyone does, offered to screen readers as an action.
@Composable
internal fun PeopleBar(scene:BoardScene,entries:List<Entry>,chosen:String,everyone:Boolean,moving:Entry?,over:String?,scroll:ScrollState,targets:DropTargets,
                       create:((String)->Unit)?=null,choose:(String)->Unit) {
    val c=MaterialTheme.colorScheme
    fun t(p:String,e:String)=if(scene.pl)p else e
    val anyone=everyone || moving!=null
    val ids=remember(scene.people,scene.me,anyone){(if(anyone)listOf("") else emptyList())+scene.people.keys.sortedBy { it!=scene.me }}
    // The tiles move when another one opens, so a second quick tap in the same place counts for the person tapped first.
    val pick by rememberUpdatedState(choose)
    val dragging by rememberUpdatedState(moving!=null)
    val tap=remember { LastTap() }
    fun tapped(id:String){tap.id=id.takeIf { moving==null };tap.time=android.os.SystemClock.uptimeMillis();choose(id)}
    val again=Modifier.pointerInput(Unit) {
        awaitEachGesture {
            val down=awaitFirstDown(false,PointerEventPass.Initial)
            val id=tap.id
            val second=id!=null && !dragging && down.uptimeMillis-tap.time<=viewConfiguration.doubleTapTimeoutMillis && (down.position-tap.at).getDistance()<24.dp.toPx()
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
            val load=remember(entries,scene,id){personLoad(entries,id,scene)}
            val target="p:$id"
            val hit=over==target
            val on=moving==null && id==chosen
            val name=if(id=="" && moving==null)t("Wszyscy","Everyone") else scene.you(id)
            val view=remember { BringIntoViewRequester() }
            // One frame later the tile has its full width.
            LaunchedEffect(on) { if(on) { withFrameNanos {};view.bringIntoView() } }
            Box(Modifier.bringIntoViewRequester(view).drop(targets,target)) {
              Box(Modifier.clip(RoundedCornerShape(22.dp)).clickable(role=if(moving==null)Role.Tab else Role.Button){tapped(id)}
                .clearAndSetSemantics {
                    contentDescription=(if(moving!=null)t("Przekaż: ","Give to ") else t("Pokaż: ","Show: "))+name
                    val facts=listOfNotNull(if(load.done+load.open>0)t("Dzisiaj ${load.done} z ${load.done+load.open}","${load.done} of ${load.done+load.open} done today") else null,
                        if(load.late>0)t("Zaległe: ${load.late}","${load.late} overdue") else null)
                    if(facts.isNotEmpty())stateDescription=facts.joinToString(", ")
                    role=if(moving==null)Role.Tab else Role.Button
                    if(moving==null)selected=on
                    onClick { choose(id);true }
                    if(create!=null && moving==null)
                        customActions=listOf(CustomAccessibilityAction(if(id.isEmpty())t("Nowe zadanie bez przypisanej osoby","New quest with nobody assigned") else t("Nowe zadanie: ","New quest for ")+name){create(id);true})
                }.padding(4.dp)) {
                val today=load.done+load.open
                val part=if(moving==null && today+load.late>0)load.done/(today+load.late).toFloat() else null
                Row(Modifier.height(54.dp).alpha(if(moving?.recipient==id).4f else 1f).frame(part,c.track,c.primary,if(hit)c.primary else if(on)c.onSurface else null).padding(horizontal=6.5.dp),verticalAlignment=Alignment.CenterVertically) {
                    PersonMark(scene,id,personShape(41),DpSize(41.dp,41.dp),18f,deep=true)
                    if(on || hit)Text(name,Modifier.padding(start=9.dp,end=8.dp).widthIn(if(hit)56.dp else 0.dp,if(hit)112.dp else 150.dp),
                        color=c.onSurface,fontSize=17.sp,fontWeight=FontWeight.Bold,maxLines=1,overflow=TextOverflow.Ellipsis)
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
