package app.questhold

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate

// What happened to a quest, as a line of the chat without a bubble: a symbol in the column of the pictures, the title,
// and under it what happened and to whom. A finished quest has the color of the person who did it.
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EventLine(m:Letter,pl:Boolean,open:()->Unit) {
    val event=m.payload?.optJSONObject("event") ?: return
    val c=MaterialTheme.colorScheme
    val state=event.value("state")
    val person=event.value("person")
    val name=event.value("name")
    val due=dueLabel(event.value("due"),LocalDate.now(),pl)
    val done=if(state=="done" || state=="late")personColor(person) else null
    // Screen readers get the whole sentence with the full date.
    Box(Modifier.fillMaxWidth().clip(fieldShape).clickable(onClick=open).heightIn(min=48.dp),contentAlignment=Alignment.CenterStart) {
        Row(Modifier.fillMaxWidth().clearAndSetSemantics { text=AnnotatedString(m.text) }.padding(top=3.dp,bottom=3.dp,end=12.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Disc(30,done?.soft ?: c.surfaceContainerHighest) {
                Glyph(when(state) { "new"->"plus";"done"->"check";"late"->"clockDone";else->"close" },16,when {
                    done!=null -> darkInk
                    state=="failed" -> c.error
                    else -> c.onSurfaceVariant
                },true)
            }
            Column(Modifier.weight(1f)) {
                Text(event.value("title"),fontSize=15.sp,lineHeight=20.sp,fontWeight=FontWeight.SemiBold,color=c.onSurface,
                    maxLines=if(largeText())3 else 2,overflow=TextOverflow.Ellipsis)
                FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),itemVerticalAlignment=Alignment.CenterVertically) {
                    Note(event.value("label"),color=if(state=="failed")c.error else c.onSurfaceVariant)
                    if(name.isNotBlank()) Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                        // The arrow tells the person who got the quest from one who did it.
                        if(state=="new") Glyph("right",12,c.onSurfaceVariant,true)
                        Face(person,name,18)
                        Note(name,Modifier.weight(1f,false),c.onSurface,lines=1)
                    }
                    // The sign tells the deadline from the time of the event.
                    if(due.isNotBlank()) Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                        Glyph("calendar",13,c.onSurfaceVariant,true)
                        Note(due,Modifier.weight(1f,false))
                    }
                }
            }
        }
    }
}
