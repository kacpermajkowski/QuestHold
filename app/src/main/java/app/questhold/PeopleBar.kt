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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
    val own=entries.filter { it.kind=="quest" && it.recipient==person && it.inQuestFilter(person,scene.me,false) }
    val today=own.filter { it.row.value("deadline").let { due -> due.isNotBlank() && instant(due).atZone(scene.zone).toLocalDate()==scene.today } }
    val late=own.count { scene.late(it) }
    return PersonLoad(today.count { it.completed },today.count { !it.closed && !scene.late(it) },late)
}

private fun Modifier.selectionRing(on:Boolean,color:Color)=drawBehind {
    if(on) {
        val out=3.5.dp.toPx()
        drawRoundRect(color,Offset(-out,-out),Size(size.width+2*out,size.height+2*out),CornerRadius(12.dp.toPx()+out),Stroke(3.dp.toPx()))
    }
}

// Only people and Anyone are drop targets. By you is a quest filter.
// "create" is what a double tap on a person or Everyone does, offered to screen readers as an action.
@Composable
internal fun PeopleBar(scene:BoardScene,entries:List<Entry>,chosen:String,moving:Entry?,over:String?,scroll:ScrollState,targets:DropTargets,
                       byYou:Boolean=false,showCreated:(()->Unit)?=null,create:((String)->Unit)?=null,choose:(String)->Unit) {
    val c=MaterialTheme.colorScheme
    fun t(p:String,e:String)=if(scene.pl)p else e
    val ids=remember(scene.people,scene.me){listOf("")+scene.people.keys.sortedBy { it!=scene.me }}
    val shape=RoundedCornerShape(12.dp)
    Row(Modifier.fillMaxWidth().horizontalScroll(scroll).padding(start=4.dp,top=7.dp,end=4.dp)) {
        if(showCreated!=null && moving==null) {
            Column(Modifier.widthIn(min=57.dp).clickable(role=Role.Tab,onClick=showCreated)
                .clearAndSetSemantics {
                    contentDescription=t("Zadania utworzone przez Ciebie","Quests you made")
                    role=Role.Tab
                    selected=byYou
                    onClick { showCreated();true }
                }.padding(bottom=4.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(2.dp)) {
                Box(Modifier.size(40.dp).selectionRing(byYou,c.primary).background(c.primaryContainer,shape),contentAlignment=Alignment.Center) {
                    Glyph("squarePen",21,c.primary)
                }
                Text(t("Od Ciebie","By you"),fontSize=12.sp,lineHeight=16.sp,maxLines=1,
                    color=if(byYou)c.primary else c.onSurface,fontWeight=if(byYou)FontWeight.Bold else FontWeight.Medium)
            }
            Box(Modifier.align(Alignment.CenterVertically).padding(horizontal=5.dp).size(2.dp,46.dp).background(c.outline,shape))
        }
        for(id in ids) key(id) {
            val load=remember(entries,scene,id){personLoad(entries,id,scene)}
            val target="p:$id"
            val hit=over==target
            val on=moving==null && !byYou && id==chosen
            val name=if(id=="" && moving==null)t("Wszyscy","Everyone") else scene.you(id)
            Column(Modifier.width(57.dp).drop(targets,target).clickable(role=if(moving==null)Role.Tab else Role.Button){choose(id)}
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
                }.padding(bottom=4.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(2.dp)) {
                Box(Modifier.selectionRing(hit || on,c.primary)) {
                    PersonMark(scene,id,shape,DpSize(40.dp,40.dp),17f,Modifier.alpha(if(moving?.recipient==id).4f else 1f).border(1.dp,Color(0x24172C27),shape),deep=true)
                    if(load.late>0 && moving==null)Box(Modifier.align(Alignment.TopEnd).offset(6.dp,(-6).dp).defaultMinSize(20.dp,20.dp)
                        .background(c.surface,CircleShape).padding(2.dp).background(c.error,CircleShape).padding(horizontal=4.dp),contentAlignment=Alignment.Center) {
                        Text(load.late.toString(),color=c.surface,fontWeight=FontWeight.Bold,fontSize=fixedText(12f),lineHeight=fixedText(16f))
                    }
                }
                Text(name,(if(hit)Modifier.background(c.primary,CircleShape).padding(horizontal=7.dp) else Modifier),fontSize=12.sp,lineHeight=16.sp,
                    maxLines=1,overflow=TextOverflow.Ellipsis,color=if(hit)c.onPrimary else if(on)c.primary else c.onSurface,fontWeight=if(hit || on)FontWeight.Bold else FontWeight.Medium)
            }
        }
    }
}
