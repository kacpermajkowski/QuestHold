package app.questhold

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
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
    BoxWithConstraints(Modifier.fillMaxWidth().padding(start=8.dp,top=12.dp,end=8.dp,bottom=2.dp)) {
        val width=max(66.dp,maxWidth/ids.size)
        Row(Modifier.horizontalScroll(scroll)) {
            for(id in ids) key(id) {
                val load=remember(entries,scene,id){personLoad(entries,id,scene)}
                val target="p:$id"
                val hit=over==target
                val enabled=moving!=null || usable(id)
                val name=scene.you(id)
                val color=scene.color(id).let { if(it==null)Color(if(boardColors().dark)0xFF93A69E else 0xFF5A6B64) else if(boardColors().dark)it.soft else it.deep }
                Column(Modifier.width(width).drop(targets,target).clickable(enabled=enabled,role=Role.Button){choose(id)}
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
                    }.padding(bottom=4.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.padding(top=4.dp).size(52.dp).scale(if(hit)1.1f else 1f).drawBehind {
                        val line=3.5.dp.toPx()
                        val inset=Offset(line/2,line/2)
                        val area=Size(size.width-line,size.height-line)
                        val total=load.done+load.open
                        if(total==0)drawArc(c.outlineVariant,0f,360f,false,inset,area,style=Stroke(line))
                        else {
                            val gap=if(total>1)14f else 0f
                            val part=360f/total
                            for(i in 0 until total)drawArc(if(i<load.done)color else color.copy(alpha=.33f),-90+i*part+gap/2,part-gap,false,inset,area,style=Stroke(line))
                        }
                        if(hit)drawCircle(c.primary,size.width/2+2.dp.toPx(),style=Stroke(4.dp.toPx()))
                    },contentAlignment=Alignment.Center) {
                        PersonMark(scene,id,CircleShape,DpSize(39.dp,39.dp),16f,Modifier.alpha(if(moving?.recipient==id).4f else 1f),deep=true)
                        if(load.late>0 && moving==null)Box(Modifier.align(Alignment.TopEnd).offset(5.dp,(-4).dp).defaultMinSize(20.dp,20.dp)
                            .background(c.surface,CircleShape).padding(2.dp).background(c.error,CircleShape).padding(horizontal=4.dp),contentAlignment=Alignment.Center) {
                            Text(load.late.toString(),color=c.surface,fontWeight=FontWeight.Bold,fontSize=fixedText(12f),lineHeight=fixedText(16f))
                        }
                        if(moving==null && enabled)Box(Modifier.align(Alignment.BottomEnd).offset(5.dp,5.dp).size(23.dp).background(c.surface,CircleShape).padding(2.dp)
                            .background(boardColors().high,CircleShape),contentAlignment=Alignment.Center){Glyph("plus",12,c.onSurface,true)}
                    }
                    Text(name,Modifier.padding(horizontal=2.dp),fontSize=13.sp,lineHeight=18.sp,maxLines=1,overflow=TextOverflow.Ellipsis,
                        color=if(hit)c.primary else c.onSurfaceVariant,fontWeight=if(hit)FontWeight.Bold else FontWeight.Medium)
                }
            }
        }
    }
}
