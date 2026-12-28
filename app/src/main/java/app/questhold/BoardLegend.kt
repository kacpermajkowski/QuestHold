package app.questhold

import androidx.compose.animation.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// The question mark that opens and closes the legend. It is filled while the legend is open.
@Composable
internal fun LegendButton(scene:BoardScene,open:Boolean,click:()->Unit) {
    val c=MaterialTheme.colorScheme
    Box(Modifier.guide(Tip.LEGEND).size(48.dp).clip(CircleShape).clickable(role=Role.Button,onClick=click).semantics {
        contentDescription=scene.t("Legenda kalendarza","Calendar legend")
        stateDescription=if(open)scene.t("Otwarta","Open") else scene.t("Zamknięta","Closed")
    },contentAlignment=Alignment.Center) {
        Box(Modifier.size(26.dp).then(if(open)Modifier.background(c.onSurface,CircleShape) else Modifier.border(2.dp,c.quiet,CircleShape)),contentAlignment=Alignment.Center) {
            Text("?",Modifier.clearAndSetSemantics {},color=if(open)c.surface else c.quiet,fontSize=fixedText(15f),lineHeight=fixedText(17f),fontWeight=FontWeight.Bold)
        }
    }
}

// What the colors and shapes of the calendar mean. It folds out under the name of the month.
@Composable
internal fun ColumnScope.CalendarLegend(scene:BoardScene,open:Boolean)=AnimatedVisibility(open,enter=expandVertically()+fadeIn(),exit=shrinkVertically()+fadeOut()) {
    val c=MaterialTheme.colorScheme
    Column(Modifier.padding(start=12.dp,end=12.dp,top=if(largeText())6.dp else 0.dp,bottom=10.dp).fillMaxWidth().background(c.surfaceContainer,RoundedCornerShape(24.dp))
        .padding(start=18.dp,end=18.dp,top=12.dp,bottom=9.dp)) {
        Text(scene.t("Legenda","Legend"),Modifier.padding(bottom=4.dp).semantics { heading() },color=c.onSurfaceVariant,fontSize=14.sp,lineHeight=19.sp,fontWeight=FontWeight.Bold)
        RingLegend(scene::t,dayMarkers=true)
    }
}

@Composable
internal fun RingLegend(t:(String,String)->String,dayMarkers:Boolean=false) {
    val c=MaterialTheme.colorScheme
    val colors=ringColors()
    @Composable fun line(word:String,mark:DrawScope.()->Unit)=Row(Modifier.padding(vertical=5.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)) {
        Canvas(Modifier.size(22.dp),mark)
        Text(word,color=c.onSurface,fontSize=15.sp,lineHeight=20.sp)
    }
    // In the order of the ring.
    val states=listOf(t("Zrobione","Done"),t("Nieudane","Failed"),t("Zaległe","Overdue"),t("Do zrobienia","To do"))
    @Composable fun state(index:Int)=line(states[index]) { drawRing(listOf(1f),listOf(colors[index]),4.dp,8.dp) }
    val split=if(dayMarkers)3 else 2
    @Composable fun first() { for(index in 0 until split)state(index) }
    @Composable fun second() {
        for(index in split until states.size)state(index)
        if(dayMarkers) {
            line(t("Dzisiaj","Today")) { drawRing(colors.map { 1f },colors,3.5.dp,8.5.dp,3.dp) }
            line(t("Wybrany dzień","Chosen day")) { drawCircle(c.chosenDay,8.dp.toPx()) }
        }
    }
    if(largeText()) { first();second() }
    // The Calendar legend's second column has the longer words.
    else Row { Column(Modifier.weight(1f)){first()};Column(Modifier.weight(if(dayMarkers && narrowScreen())1.2f else 1f)){second()} }
}
