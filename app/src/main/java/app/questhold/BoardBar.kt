package app.questhold

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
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

@Composable
internal fun sectionInk(kind:String):Color {
    val c=MaterialTheme.colorScheme
    return when(kind){"reward"->boardColors().gold;"penalty"->c.error;else->c.primary}
}
@Composable
internal fun sectionTint(kind:String):Color=
    if(kind=="reward" || kind=="penalty")boardColors().band(kind=="reward") else MaterialTheme.colorScheme.primaryContainer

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
// The size at which a text of this width fits into the room.
@Composable
private fun shrink(size:TextUnit,width:Dp,room:Dp):TextUnit=
    if(width<=room)size else with(LocalDensity.current){(size.toPx()*(room/width).coerceAtLeast(.4f)).toSp()}

// Folder tabs. The open one continues in the strip below.
@Composable
internal fun SectionTabs(scene:BoardScene,kind:String,counts:Map<String,Int>,choose:(String)->Unit) {
    val c=MaterialTheme.colorScheme
    val tabs=listOf(Triple("quest",scene.t("Zadania","Quests"),"task"),Triple("reward",scene.t("Nagrody","Rewards"),"gift"),
        Triple("penalty",scene.t("Kary","Penalties"),"warn"))
    val shape=RoundedCornerShape(topStart=16.dp,topEnd=16.dp)
    BoxWithConstraints(Modifier.fillMaxWidth().padding(start=8.dp,top=4.dp,end=8.dp)) {
        val room=(maxWidth-10.dp)/3-8.dp
        val text=widest(tabs.map { "${it.second} ${counts[it.first] ?: 0}" },14.sp)+3.dp
        val icons=!largeText() && text+22.dp<=room
        val size=shrink(14.sp,text,room)
        Row(Modifier.fillMaxWidth().selectableGroup(),horizontalArrangement=Arrangement.spacedBy(5.dp)) {
            for((key,label,symbol) in tabs) {
                val open=key==kind
                val ink=if(open)c.surface else sectionInk(key)
                Row(Modifier.weight(1f).heightIn(min=48.dp).clip(shape).background(if(open)sectionInk(key) else sectionTint(key))
                    .selectable(open,role=Role.Tab){choose(key)}.padding(horizontal=4.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp,Alignment.CenterHorizontally)) {
                    if(icons)Glyph(symbol,17,ink)
                    Text(label,color=ink,fontSize=size,lineHeight=1.4.em,fontWeight=FontWeight.Bold,maxLines=1,softWrap=false)
                    Text((counts[key] ?: 0).toString(),color=ink,fontSize=size,lineHeight=1.4.em,fontWeight=FontWeight.Medium,maxLines=1,softWrap=false)
                }
            }
        }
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
    BoxWithConstraints(Modifier.fillMaxWidth().background(sectionInk("quest"))) {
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
    val ink=sectionInk("quest")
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

@Composable
internal fun OutcomeStrip(scene:BoardScene,kind:String,everyone:Boolean,side:String,counts:Map<String,Int>,choose:(String)->Unit) {
    val c=MaterialTheme.colorScheme
    val ink=sectionInk(kind)
    BoxWithConstraints(Modifier.fillMaxWidth().background(ink).heightIn(min=52.dp).padding(horizontal=8.dp,vertical=4.dp),contentAlignment=Alignment.CenterStart) {
        if(everyone) {
            Text(if(kind=="penalty")scene.t("Wszystkie kary","All penalties") else scene.t("Wszystkie nagrody","All rewards"),
                Modifier.padding(horizontal=8.dp).semantics { heading() },color=c.surface,fontSize=16.sp,lineHeight=21.sp,fontWeight=FontWeight.Bold)
        } else {
            val sides=listOf("any" to scene.t("Wszystkie","All"),"to" to scene.t("Otrzymane","Received"),"from" to scene.t("Przyznane","Given"))
            // The count may move to a second line, but a word stays whole.
            val size=shrink(14.sp,widest(sides.map { it.second },14.sp),(maxWidth-8.dp)/3-8.dp)
            Row(Modifier.fillMaxWidth().selectableGroup(),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                for((key,label) in sides) {
                    val on=key==side
                    Box(Modifier.weight(1f).heightIn(min=44.dp).clip(RoundedCornerShape(12.dp)).background(if(on)c.surface else Color.Transparent)
                        .selectable(on,role=Role.RadioButton){choose(key)}.padding(horizontal=4.dp,vertical=2.dp),contentAlignment=Alignment.Center) {
                        Text("$label ${counts[key] ?: 0}",color=if(on)ink else c.surface,fontSize=size,lineHeight=1.35.em,fontWeight=FontWeight.SemiBold,
                            textAlign=TextAlign.Center,maxLines=2)
                    }
                }
            }
        }
    }
}
