package app.questhold

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

// "Given" holds the quests you assigned.
internal enum class BoardTab(val symbol:String,private val pl:String,private val en:String) {
    QUESTS("task","Zadania","Quests"),
    CALENDAR("calendar","Kalendarz","Calendar"),
    GIVEN("send","Zlecone","Given"),
    ARCHIVE("archive","Archiwum","Archive");
    fun label(polish:Boolean)=if(polish)pl else en
}

// Only the open tab shows its name.
@Composable
internal fun BoardTabs(scene:BoardScene,open:BoardTab,choose:(BoardTab)->Unit) {
    val c=MaterialTheme.colorScheme
    val large=largeText()
    // The name has to fit next to three symbols.
    val size=fixedText(16f*LocalDensity.current.fontScale.coerceAtMost(if(narrowScreen())1.4f else 1.6f))
    Row(Modifier.fillMaxWidth().padding(horizontal=12.dp).background(c.surfaceContainer,RoundedCornerShape(28.dp)).padding(4.dp)) {
        for(tab in BoardTab.values()) {
            val on=tab==open
            Row((if(on && large)Modifier else Modifier.weight(if(on)2.3f else 1f)).clip(RoundedCornerShape(24.dp))
                .background(if(on)c.raised else Color.Transparent)
                .selectable(on,role=Role.Tab){choose(tab)}.semantics { contentDescription=tab.label(scene.pl) }.height(48.dp).padding(horizontal=if(on && large)16.dp else 0.dp),
                horizontalArrangement=Arrangement.spacedBy(8.dp,Alignment.CenterHorizontally),verticalAlignment=Alignment.CenterVertically) {
                val ink=if(on)c.quiet else c.onSurfaceVariant
                if(!on || !large) { if(tab==BoardTab.ARCHIVE)ArchiveGlyph(21,ink) else Glyph(tab.symbol,21,ink,true) }
                if(on)Text(tab.label(scene.pl),Modifier.clearAndSetSemantics {},color=ink,fontSize=size,fontWeight=FontWeight.Bold,maxLines=1,softWrap=false,overflow=TextOverflow.Ellipsis)
            }
        }
    }
}

private const val archiveBox="M4 4.500h16V9H4zM5.500 9v10.500h13V9M10 13h4"
@Composable
private fun ArchiveGlyph(size:Int,tint:Color) {
    val path=remember { PathParser().parsePathString(archiveBox).toPath() }
    Canvas(Modifier.size(size.dp)) {
        scale(this.size.width/24f,pivot=Offset.Zero) { drawPath(path,tint,style=Stroke(2.2f,cap=StrokeCap.Round,join=StrokeJoin.Round)) }
    }
}

// A small button with a word, and an arrow when it opens a menu.
@Composable
internal fun PillButton(label:String,menu:Boolean=false,click:()->Unit) {
    val c=MaterialTheme.colorScheme
    Box(Modifier.heightIn(min=48.dp).clip(CircleShape).clickable(role=if(menu)Role.DropdownList else Role.Button,onClick=click),contentAlignment=Alignment.Center) {
        Row(Modifier.background(c.raised,CircleShape).padding(horizontal=14.dp,vertical=8.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Text(label,color=c.quiet,fontSize=15.sp,lineHeight=20.sp,fontWeight=FontWeight.Bold,maxLines=1)
            if(menu)Glyph("down",16,c.quiet,true)
        }
    }
}

// The month above the calendar, with its legend. Today brings back the current day.
@Composable
internal fun MonthBar(scene:BoardScene,day:LocalDate,step:(Int)->Unit,targets:DropTargets?=null,over:String?=null,today:()->Unit) {
    val c=MaterialTheme.colorScheme
    if(targets!=null)DisposableEffect(targets) { onDispose { for(by in listOf(-1,1))targets.forget(DropTargets.MONTH+by) } }
    // A dragged quest held over an arrow turns the month.
    @Composable fun arrow(symbol:String,label:String,by:Int) {
        val hit=over==DropTargets.MONTH+by
        Box(if(targets==null)Modifier else Modifier.drop(targets,DropTargets.MONTH+by)) {
            RoundIcon(symbol,label,22,fill=if(hit)c.primary else Color.Transparent,ink=if(hit)c.onPrimary else c.quiet){step(by)}
        }
    }
    val locale=if(scene.pl)Locale.forLanguageTag("pl") else Locale.ENGLISH
    fun written(pattern:String)=day.format(DateTimeFormatter.ofPattern(pattern,locale)).replaceFirstChar { it.titlecase(locale) }
    val otherYear=day.year!=scene.today.year
    // Large text and the smallest phones give the name a whole row above the buttons.
    val apart=largeText() || narrowScreen()
    var legend by rememberSaveable { mutableStateOf(false) }
    @Composable fun name(modifier:Modifier)=Column(modifier.semantics(mergeDescendants=true) { heading();liveRegion=LiveRegionMode.Polite }) {
        if(apart)FitText(written(if(otherYear)"LLLL yyyy" else "LLLL"),if(largeText())19.sp else 24.sp,fixedText(15f),1.3.em,FontWeight.Bold)
        else {
            val month=written("LLLL")
            // With the year under it, the name still fits the height of the buttons.
            FitText(month,if(otherYear)fixedText(20f) else 22.sp,fixedText(15f),1.3.em,FontWeight.Bold)
            if(otherYear)Text(day.year.toString(),color=c.onSurfaceVariant,fontSize=fixedText(14f),lineHeight=fixedText(18f),maxLines=1)
        }
    }
    // Keeps its place while today is chosen, so that nothing moves when it appears.
    @Composable fun back() {
        val shown=day!=scene.today
        Box(Modifier.layout { measurable,constraints ->
            val button=measurable.measure(constraints)
            layout(button.width,button.height) { if(shown)button.place(0,0) }
        }) { PillButton(scene.t("Dziś","Today"),click=today) }
    }
    @Composable fun buttons() {
        LegendButton(scene,legend){legend=!legend}
        arrow("left",scene.t("Poprzedni miesiąc","Previous month"),-1)
        arrow("right",scene.t("Następny miesiąc","Next month"),1)
    }
    Column(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(start=20.dp,end=8.dp)) {
            if(apart)name(Modifier.fillMaxWidth().padding(top=6.dp))
            Row(verticalAlignment=Alignment.CenterVertically) {
                if(apart) { back();Spacer(Modifier.weight(1f)) } else name(Modifier.weight(1f).padding(end=8.dp))
                if(!apart)back()
                buttons()
            }
        }
        CalendarLegend(scene,legend)
    }
}
