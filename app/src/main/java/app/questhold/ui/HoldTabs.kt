package app.questhold

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// "board" holds the quests. The empty name is the Hold itself.
internal val sections = listOf("board","chat","")

// The keyboard slides over this instead of pushing it up, so what stands above moves only once the keyboard reaches it.
// "gap" of its empty top stays above the keyboard.
@Composable
internal fun Modifier.underKeyboard(gap:Dp):Modifier {
    val lift=WindowInsets.ime.exclude(WindowInsets.systemBars.union(WindowInsets.displayCutout))
    return clipToBounds().layout { measurable,constraints ->
        val content=measurable.measure(constraints)
        val height=(content.height-lift.getBottom(this)).coerceIn(minOf(gap.roundToPx(),content.height),content.height)
        layout(content.width,height) { content.place(0,0) }
    }
}

@Composable
internal fun HoldTabs(vm:AccountModel,pl:Boolean,modifier:Modifier=Modifier) {
    val c=MaterialTheme.colorScheme
    val labels=if(pl) listOf("Tablica","Czat","Dom") else listOf("Board","Chat","House")
    val symbols=listOf("task","chat","people")
    Row(modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=6.dp).background(c.surfaceContainer,cardShape).padding(4.dp)) {
        sections.forEachIndexed { index,section ->
            val selected=vm.detail==section
            val ink=if(selected)c.primary else c.onSurfaceVariant
            Column(Modifier.weight(1f).clip(menuShape).background(if(selected)c.raised else Color.Transparent)
                .selectable(selected,role=Role.Tab) { vm.detail=section;vm.notice="";vm.error=false }.heightIn(min=50.dp).padding(vertical=4.dp),
                horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(1.dp,Alignment.CenterVertically)) {
                Glyph(symbols[index],21,ink,true)
                Text(labels[index],color=if(selected)c.onSurface else ink,fontSize=12.sp,lineHeight=16.sp,maxLines=1,overflow=TextOverflow.Ellipsis,
                    fontWeight=if(selected)FontWeight.Bold else FontWeight.Normal)
            }
        }
    }
}
