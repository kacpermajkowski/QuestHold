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
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val frameRadius=18.dp

// The part of the frame around one row. Below a row that is not the last one it also covers the gap to the next row.
private fun Modifier.framed(edges:EventEdges,color:Color,gap:Dp)=drawBehind {
    val line=1.dp.toPx()
    val radius=frameRadius.toPx()
    val end=size.height+if(edges.last)0f else gap.toPx()
    // An open side is drawn outside the clip.
    val top=if(edges.first)line/2 else -2*radius
    val bottom=if(edges.last)end-line/2 else end+2*radius
    clipRect(bottom=end) {
        drawRoundRect(color,Offset(line/2,top),Size(size.width-line,bottom-top),CornerRadius(radius),Stroke(line))
    }
}

// What happened to a quest, as a row of a checklist: a symbol, the title and the person. Rows that follow each other share
// one frame, but each stays its own item of the chat, so places in the list do not change.
@Composable
internal fun EventLine(m:Letter,edges:EventEdges,gap:Dp,open:()->Unit) {
    val event=m.payload?.optJSONObject("event") ?: return
    val c=MaterialTheme.colorScheme
    val large=largeText()
    val state=event.value("state")
    val person=event.value("person")
    val name=event.value("name")
    val top=if(edges.first)5.dp else 0.dp
    val bottom=if(edges.last)5.dp else 0.dp
    val side=if(large)0.dp else 38.dp
    Box(Modifier.fillMaxWidth().padding(side,top,side,bottom).framed(edges,c.surfaceContainerHighest,gap)
        .clip(RoundedCornerShape(if(edges.first)frameRadius else 0.dp,if(edges.first)frameRadius else 0.dp,
            if(edges.last)frameRadius else 0.dp,if(edges.last)frameRadius else 0.dp))
        .clickable(onClick=open).heightIn(min=if(edges.first && edges.last)48.dp else 37.dp+top+bottom),contentAlignment=Alignment.CenterStart) {
        // Screen readers get the whole sentence with the full date.
        Row(Modifier.fillMaxWidth().clearAndSetSemantics { text=AnnotatedString(m.text) }.padding(14.dp,top,14.dp,bottom),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            Glyph(when(state) { "new"->"plus";"done"->"check";"late"->"clockDone";else->"close" },if(large)22 else 16,when(state) {
                "done","late" -> (if(c.dark)personColor(person)?.soft else null) ?: c.onSurface
                "failed" -> c.error
                else -> c.onSurfaceVariant
            },true)
            // A cancelled quest is crossed out, so color is not all that tells it from a failed one.
            Text(event.value("title"),Modifier.weight(1f),fontSize=14.sp,lineHeight=19.sp,color=if(state=="new")c.onSurface else c.onSurfaceVariant,
                textDecoration=if(state=="cancelled")TextDecoration.LineThrough else null,maxLines=if(large)2 else 1,overflow=TextOverflow.Ellipsis)
            if(name.isNotBlank()) Face(person,name,if(large)28 else 20)
        }
    }
}
