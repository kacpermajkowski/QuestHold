package app.questhold

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

internal enum class BoardMode(val key:String) { ALL("all"),DAY("day"),MONTH("month") }

// Width of the widest text in bold on one line.
@Composable
private fun widest(texts:List<String>,size:TextUnit):Dp {
    val measurer=rememberTextMeasurer()
    val density=LocalDensity.current
    val style=LocalTextStyle.current.copy(fontSize=size,fontWeight=FontWeight.Bold)
    return remember(texts,style,density,measurer) {
        with(density){(texts.maxOfOrNull { measurer.measure(it,style,softWrap=false,maxLines=1).size.width } ?: 0).toDp()+1.dp}
    }
}
@Composable
internal fun QuestStrip(scene:BoardScene,mode:BoardMode,day:LocalDate,step:(Int)->Unit,today:()->Unit,change:(BoardMode)->Unit) {
    val c=MaterialTheme.colorScheme
    val locale=if(scene.pl)Locale.forLanguageTag("pl") else Locale.ENGLISH
    val label=when(mode) {
        BoardMode.ALL -> scene.t("Wszystkie zadania","All quests")
        BoardMode.DAY -> day.format(DateTimeFormatter.ofPattern("EEE d MMM",locale)).replace(".","")
        BoardMode.MONTH -> day.format(DateTimeFormatter.ofPattern("LLLL yyyy",locale))
    }.replaceFirstChar { it.titlecase(locale) }
    val arrows=mode!=BoardMode.ALL
    val away=arrows && day!=scene.today
    val back=scene.t("Dziś","Today")
    @Composable fun arrow(by:Int) {
        val name=when {
            mode==BoardMode.DAY -> if(by<0)scene.t("Poprzedni dzień","Previous day") else scene.t("Następny dzień","Next day")
            else -> if(by<0)scene.t("Poprzedni miesiąc","Previous month") else scene.t("Następny miesiąc","Next month")
        }
        Box(Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)).clickable(role=Role.Button){step(by)}.semantics { contentDescription=name },
            contentAlignment=Alignment.Center) {
            Box(Modifier.rotate(if(by<0)180f else 0f)){Glyph("right",20,c.surface,true)}
        }
    }
    @Composable fun todayButton()=Box(Modifier.heightIn(min=48.dp).clip(RoundedCornerShape(12.dp)).clickable(role=Role.Button,onClick=today)
        .padding(horizontal=6.dp),contentAlignment=Alignment.Center) {
        Text(back,color=c.surface,fontSize=14.sp,lineHeight=20.sp,fontWeight=FontWeight.SemiBold,textDecoration=TextDecoration.Underline,maxLines=1,softWrap=false)
    }
    BoxWithConstraints(Modifier.fillMaxWidth().background(c.primary)) {
        val text=widest(listOf(label),16.sp)
        val name=widest(listOf(modeName(scene,mode)),14.sp)
        // What is left for the label beside a button with only its icon and arrow.
        val free=maxWidth-(if(arrows)96.dp else 16.dp)-68.dp-(if(away)widest(listOf(back),14.sp)+12.dp else 0.dp)
        // When it gets tight, first the icon goes, then the name, and at last Today moves below the label.
        val icon=text+name+7.dp<=free
        val named=icon || text+name<=free+18.dp
        val below=away && !named && text>free
        Row(Modifier.fillMaxWidth().heightIn(min=52.dp).padding(end=8.dp),verticalAlignment=Alignment.CenterVertically) {
            Row(Modifier.weight(1f),verticalAlignment=Alignment.CenterVertically) {
                if(arrows)arrow(-1) else Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f,fill=false),horizontalAlignment=Alignment.CenterHorizontally) {
                    Text(label,Modifier.semantics { heading();if(arrows)liveRegion=LiveRegionMode.Polite },color=c.surface,fontSize=16.sp,lineHeight=21.sp,
                        fontWeight=FontWeight.Bold,textAlign=if(arrows)TextAlign.Center else TextAlign.Start,maxLines=2,overflow=TextOverflow.Ellipsis)
                    if(below)todayButton()
                }
                if(arrows)arrow(1)
                if(away && !below)todayButton()
            }
            ModeButton(scene,mode,icon || !named,named,change)
        }
    }
}

private fun modeName(scene:BoardScene,mode:BoardMode)=when(mode) {
    BoardMode.ALL -> scene.t("Wszystko","All")
    BoardMode.DAY -> scene.t("Dzień","Day")
    BoardMode.MONTH -> scene.t("Miesiąc","Month")
}

@Composable
private fun ModeButton(scene:BoardScene,mode:BoardMode,icon:Boolean,named:Boolean,change:(BoardMode)->Unit) {
    val c=MaterialTheme.colorScheme
    val ink=c.primary
    var open by remember { mutableStateOf(false) }
    Box {
        Row(Modifier.minimumInteractiveComponentSize().heightIn(min=44.dp).clip(RoundedCornerShape(12.dp)).background(c.surface)
            .clickable(role=Role.DropdownList){open=true}
            .semantics { contentDescription=scene.t("Widok: ","View: ")+modeName(scene,mode) }.padding(start=10.dp,end=9.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)) {
            if(icon)CalendarGlyph(18,ink)
            if(named)Text(modeName(scene,mode),Modifier.clearAndSetSemantics {},color=ink,fontSize=14.sp,lineHeight=20.sp,fontWeight=FontWeight.Bold,maxLines=1,softWrap=false)
            Glyph("down",15,ink,true)
        }
        DropdownMenu(open,{open=false}) {
            for(item in BoardMode.values()) {
                val on=item==mode
                DropdownMenuItem(text={
                    Column(Modifier.padding(vertical=6.dp)) {
                        Text(modeName(scene,item),fontSize=15.sp,lineHeight=20.sp,fontWeight=FontWeight.Bold)
                        Text(when(item) {
                            BoardMode.ALL -> scene.t("Od najpilniejszych","Soonest first")
                            BoardMode.DAY -> scene.t("Jeden dzień naraz","One day at a time")
                            BoardMode.MONTH -> scene.t("Kalendarz z postępem","Calendar with progress")
                        },fontSize=13.sp,lineHeight=18.sp,color=c.onSurfaceVariant)
                    }
                },onClick={open=false;if(!on)change(item)},modifier=Modifier.semantics { role=Role.RadioButton;selected=on },
                    trailingIcon={if(on)Glyph("check",18,c.primary,true)})
            }
        }
    }
}

@Composable
private fun CalendarGlyph(size:Int,tint:Color) {
    Canvas(Modifier.size(size.dp)) {
        val unit=this.size.width/24f
        val line=1.9f*unit
        fun stroke(x1:Float,y1:Float,x2:Float,y2:Float)=drawLine(tint,Offset(x1*unit,y1*unit),Offset(x2*unit,y2*unit),line,StrokeCap.Round)
        drawRect(tint,Offset(4*unit,5*unit),Size(16*unit,15*unit),style=Stroke(line,join=StrokeJoin.Round))
        stroke(4f,10f,20f,10f)
        stroke(8f,3f,8f,7f)
        stroke(16f,3f,16f,7f)
    }
}
