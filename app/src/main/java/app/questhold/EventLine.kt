package app.questhold

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate

private val frameRadius=18.dp
private val rowSide=14.dp
private val rowSpacing=10.dp

// The part of the frame around one row. Below a row that is not the last one it also covers the gap to the next row.
private fun Modifier.framed(edges:EventEdges,color:Color,gap:Dp,titleStart:Dp)=drawBehind {
    val line=1.dp.toPx()
    val radius=frameRadius.toPx()
    val end=size.height+if(edges.last)0f else gap.toPx()
    // An open side is drawn outside the clip.
    val top=if(edges.first)line/2 else -2*radius
    val bottom=if(edges.last)end-line/2 else end+2*radius
    clipRect(bottom=end) {
        drawRoundRect(color,Offset(line/2,top),Size(size.width-line,bottom-top),CornerRadius(radius),Stroke(line))
    }
    // Between two rows, in the middle of the gap, from the title to the picture.
    if(!edges.last) {
        val y=size.height+gap.toPx()/2
        drawLine(color,Offset(titleStart.toPx(),y),Offset(size.width-rowSide.toPx(),y),line)
    }
}

private fun eventSymbol(state:String)=when(state) {
    "new" -> "plus"
    "overdue" -> "clock"
    "done","late" -> "check"
    "failed" -> "close"
    else -> "withdrawn"
}
// The colors of the calendar. Added and cancelled quests have none.
@Composable
private fun eventColor(state:String,plain:Color):Color {
    val (done,failed,overdue)=ringColors()
    return when(state) { "done","late" -> done;"failed" -> failed;"overdue" -> overdue;else -> plain }
}

// What happened to a quest, as a row of a checklist: a symbol, the title with the hour it happened, and the person.
// Rows that follow each other share one frame, but each stays its own item of the chat, so places in the list do not change.
@Composable
internal fun EventLine(m:Letter,edges:EventEdges,gap:Dp,pl:Boolean,open:()->Unit) {
    val event=m.payload?.optJSONObject("event") ?: return
    val c=MaterialTheme.colorScheme
    val large=largeText()
    val state=event.value("state")
    val person=event.value("person")
    val name=event.value("name")
    val top=if(edges.first)5.dp else 0.dp
    val bottom=if(edges.last)5.dp else 0.dp
    val side=if(large)0.dp else 38.dp
    val symbol=if(large)22 else 16
    val hour=m.eventHour(pl)
    Box(Modifier.fillMaxWidth().padding(side,top,side,bottom).guide(Tip.EVENT).framed(edges,c.surfaceContainerHighest,gap,rowSide+symbol.dp+rowSpacing)
        .clip(RoundedCornerShape(if(edges.first)frameRadius else 0.dp,if(edges.first)frameRadius else 0.dp,
            if(edges.last)frameRadius else 0.dp,if(edges.last)frameRadius else 0.dp))
        .clickable(onClick=open).heightIn(min=48.dp),contentAlignment=Alignment.CenterStart) {
        // Screen readers get the whole sentence with the full date.
        Row(Modifier.fillMaxWidth().clearAndSetSemantics { text=AnnotatedString(m.text+"\n"+hour) }.padding(rowSide,top+7.dp,rowSide,bottom+7.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(rowSpacing)) {
            Glyph(eventSymbol(state),symbol,eventColor(state,c.onSurfaceVariant),true)
            // A cancelled quest is crossed out, so color is not all that tells it from a failed one.
            Column(Modifier.weight(1f)) {
                Text(event.value("title"),fontSize=14.sp,lineHeight=19.sp,color=if(state=="new" || state=="overdue")c.onSurface else c.onSurfaceVariant,
                    textDecoration=if(state=="cancelled")TextDecoration.LineThrough else null,maxLines=if(large)2 else 1,overflow=TextOverflow.Ellipsis)
                Text(hour,fontSize=12.sp,lineHeight=16.sp,color=c.onSurfaceVariant)
            }
            if(name.isNotBlank()) Face(person,name,if(large)28 else 20)
        }
    }
}

// What is known about one event, and the way to its quest while it exists.
@Composable
internal fun EventSheet(m:Letter,names:Map<String,String>,pl:Boolean,close:()->Unit,open:()->Unit) {
    val event=m.payload?.optJSONObject("event") ?: return
    val c=MaterialTheme.colorScheme
    val large=largeText()
    val state=event.value("state")
    val tint=eventColor(state,c.onSurface)
    val deleted=m.raw.optBoolean("removed")
    Sheet(close) {
        Column(Modifier.fillMaxWidth().padding(horizontal=8.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                Glyph(eventSymbol(state),24,tint,true)
                Text(eventLabel(state,pl),fontSize=16.sp,lineHeight=21.sp,color=tint,fontWeight=FontWeight.Bold)
            }
            Text(event.value("title"),Modifier.padding(top=8.dp,bottom=12.dp),fontSize=22.sp,lineHeight=28.sp,fontWeight=FontWeight.Bold)
            for(fact in m.eventFacts(names,pl,LocalDate.now())) {
                @Composable fun value(modifier:Modifier=Modifier)=Row(modifier,verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.spacedBy(8.dp,if(large)Alignment.Start else Alignment.End)) {
                    if(fact.person.isNotEmpty()) Box(Modifier.clearAndSetSemantics {}) { Face(fact.person,fact.value,if(large)32 else 24) }
                    Text(fact.value,Modifier.weight(1f,false),fontSize=16.sp,lineHeight=21.sp,color=if(fact.alert)c.error else c.onSurface,
                        fontWeight=FontWeight.SemiBold,textAlign=if(large)TextAlign.Start else TextAlign.End)
                }
                @Composable fun label()=Text(fact.label,fontSize=15.sp,lineHeight=20.sp,color=c.onSurfaceVariant)
                // Large text has no room for both side by side.
                if(large) Column(Modifier.fillMaxWidth().padding(vertical=6.dp).semantics(mergeDescendants=true) {}) { label();value() }
                else Row(Modifier.fillMaxWidth().heightIn(min=36.dp).semantics(mergeDescendants=true) {},verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.spacedBy(12.dp)) { label();value(Modifier.weight(1f)) }
            }
            Spacer(Modifier.height(18.dp))
            if(deleted) Text(if(pl)"To zadanie zostało usunięte" else "This quest has been deleted",
                Modifier.align(Alignment.CenterHorizontally).padding(bottom=8.dp),fontSize=14.sp,lineHeight=19.sp,color=c.onSurfaceVariant,textAlign=TextAlign.Center)
            WideButton(if(pl)"Otwórz zadanie" else "Open quest",!deleted,click=open)
            Spacer(Modifier.height(8.dp))
        }
    }
}
