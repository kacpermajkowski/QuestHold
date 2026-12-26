package app.questhold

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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*

// An open quest belongs to You and Everyone even when you created it. One you assigned to yourself is under By you, You and Everyone.
internal fun Entry.inQuestFilter(person:String,me:String,byYou:Boolean):Boolean {
    if(recipient.isBlank())return !byYou && (person==me || person.isEmpty())
    if(row.value("creator")==me)return byYou || (recipient==me && (person==me || person.isEmpty()))
    return !byYou && (person.isEmpty() || recipient==person)
}

// Quests of one person that are due today, and how many are overdue.
internal class PersonLoad(val done:Int,val open:Int,val late:Int)
internal fun personLoad(entries:List<Entry>,person:String,scene:BoardScene):PersonLoad {
    val own=entries.filter { it.recipient==person && it.inQuestFilter(person,scene.me,false) }
    val today=own.filter { it.row.value("deadline").let { due -> due.isNotBlank() && instant(due).atZone(scene.zone).toLocalDate()==scene.today } }
    val late=own.count { scene.late(it) }
    return PersonLoad(today.count { it.completed },today.count { !it.closed && !scene.late(it) },late)
}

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

// Only people and Anyone are drop targets. "chosen" is null when the board shows something else than the quests of a person.
// "create" is what a double tap on a person or Everyone does, offered to screen readers as an action.
@Composable
internal fun PeopleBar(scene:BoardScene,entries:List<Entry>,chosen:String?,moving:Entry?,over:String?,scroll:ScrollState,targets:DropTargets,
                       create:((String)->Unit)?=null,choose:(String)->Unit) {
    val c=MaterialTheme.colorScheme
    fun t(p:String,e:String)=if(scene.pl)p else e
    val ids=remember(scene.people,scene.me){listOf("")+scene.people.keys.sortedBy { it!=scene.me }}
    Row(Modifier.fillMaxWidth().horizontalScroll(scroll).padding(start=10.dp,top=4.dp,end=10.dp,bottom=6.dp)) {
        for(id in ids) key(id) {
            val load=remember(entries,scene,id){personLoad(entries,id,scene)}
            val target="p:$id"
            val hit=over==target
            val on=moving==null && id==chosen
            val name=if(id=="" && moving==null)t("Wszyscy","Everyone") else scene.you(id)
            Box(Modifier.drop(targets,target)) {
              Box(Modifier.clip(RoundedCornerShape(22.dp)).clickable(role=if(moving==null)Role.Tab else Role.Button){choose(id)}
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
                Box(Modifier.size(54.dp).alpha(if(moving?.recipient==id).4f else 1f).frame(part,c.track,c.primary,if(hit)c.primary else if(on)c.onSurface else null),contentAlignment=Alignment.Center) {
                    PersonMark(scene,id,personShape(41),DpSize(41.dp,41.dp),18f,deep=true)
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
