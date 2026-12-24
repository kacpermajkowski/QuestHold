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

// Quests of one person that are due today, and how many are overdue.
internal class PersonLoad(val done:Int,val open:Int,val late:Int)
internal fun personLoad(entries:List<Entry>,person:String,scene:BoardScene):PersonLoad {
    val own=entries.filter { it.kind=="quest" && it.recipient==person }
    val today=own.filter { it.row.value("deadline").let { due -> due.isNotBlank() && instant(due).atZone(scene.zone).toLocalDate()==scene.today } }
    val late=own.count { scene.late(it) }
    return PersonLoad(today.count { it.completed },today.count { !it.closed && !scene.late(it) },late)
}

// Anyone first, then this person and the others. A tap starts a new entry or hands over the one being moved.
@Composable
internal fun PeopleBar(scene:BoardScene,entries:List<Entry>,kind:String?,moving:Entry?,over:String?,scroll:ScrollState,targets:DropTargets,
                       usable:(String)->Boolean,choose:(String)->Unit) {
    val c=MaterialTheme.colorScheme
    fun t(p:String,e:String)=if(scene.pl)p else e
    val ids=remember(scene.people,scene.me){listOf("")+scene.people.keys.sortedBy { it!=scene.me }}
    val shape=RoundedCornerShape(12.dp)
    Row(Modifier.fillMaxWidth().horizontalScroll(scroll).padding(start=4.dp,top=7.dp,end=4.dp)) {
        for(id in ids) key(id) {
            val load=remember(entries,scene,id){personLoad(entries,id,scene)}
            val target="p:$id"
            val hit=over==target
            val enabled=moving!=null || usable(id)
            val name=scene.you(id)
            Column(Modifier.width(57.dp).drop(targets,target).clickable(enabled=enabled,role=Role.Button){choose(id)}
                .clearAndSetSemantics {
                    contentDescription=when {
                        moving!=null -> t("Przekaż: ","Give to ")
                        kind=="reward" -> t("Nowa nagroda: ","New reward for ")
                        kind=="penalty" -> t("Nowa kara: ","New penalty for ")
                        else -> t("Nowe zadanie: ","New quest for ")
                    }+name
                    val facts=listOfNotNull(if(load.done+load.open>0)t("Dzisiaj ${load.done} z ${load.done+load.open}","${load.done} of ${load.done+load.open} done today") else null,
                        if(load.late>0)t("Zaległe: ${load.late}","${load.late} overdue") else null)
                    if(facts.isNotEmpty())stateDescription=facts.joinToString(", ")
                    role=Role.Button
                    if(enabled)onClick { choose(id);true } else disabled()
                }.padding(bottom=4.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(2.dp)) {
                Box(Modifier.drawBehind {
                    // Around the square, with a gap, so that it does not cover the picture.
                    val out=3.5.dp.toPx()
                    if(hit)drawRoundRect(c.primary,Offset(-out,-out),Size(size.width+2*out,size.height+2*out),CornerRadius(12.dp.toPx()+out),Stroke(3.dp.toPx()))
                }) {
                    PersonMark(scene,id,shape,DpSize(40.dp,40.dp),17f,Modifier.alpha(if(moving?.recipient==id).4f else 1f).border(1.dp,Color(0x24172C27),shape),deep=true)
                    if(load.late>0 && moving==null)Box(Modifier.align(Alignment.TopEnd).offset(6.dp,(-6).dp).defaultMinSize(20.dp,20.dp)
                        .background(c.surface,CircleShape).padding(2.dp).background(c.error,CircleShape).padding(horizontal=4.dp),contentAlignment=Alignment.Center) {
                        Text(load.late.toString(),color=c.surface,fontWeight=FontWeight.Bold,fontSize=fixedText(12f),lineHeight=fixedText(16f))
                    }
                }
                Text(name,(if(hit)Modifier.background(c.primary,CircleShape).padding(horizontal=7.dp) else Modifier),fontSize=12.sp,lineHeight=16.sp,
                    maxLines=1,overflow=TextOverflow.Ellipsis,color=if(hit)c.onPrimary else c.onSurface,fontWeight=if(hit)FontWeight.Bold else FontWeight.Medium)
            }
        }
    }
}
