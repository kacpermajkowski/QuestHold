package app.questhold

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import kotlin.math.roundToInt

// "board" holds quests, rewards and penalties. The empty name is the Hold itself.
internal val sections = listOf("board","chat","")

@Composable
internal fun SearchField(value:String,hint:String,pl:Boolean,modifier:Modifier=Modifier,change:(String)->Unit) {
    val c=MaterialTheme.colorScheme
    val focus=remember { FocusRequester() }
    val manager=LocalFocusManager.current
    Row(modifier.background(c.surfaceContainer,RoundedCornerShape(14.dp)).padding(start=12.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        Glyph("search",18,c.onSurfaceVariant)
        BasicTextField(value,change,Modifier.weight(1f).heightIn(min=48.dp).focusRequester(focus)
            .semantics{contentDescription=hint},singleLine=true,cursorBrush=SolidColor(c.primary),
            textStyle=MaterialTheme.typography.bodyLarge.copy(color=c.onSurface),
            keyboardOptions=KeyboardOptions(imeAction=ImeAction.Search),
            keyboardActions=KeyboardActions(onSearch={manager.clearFocus()}),
            decorationBox={field ->
                Box(Modifier.padding(vertical=8.dp),contentAlignment=Alignment.CenterStart) {
                    if(value.isEmpty()) Text(hint,color=c.onSurfaceVariant,maxLines=1,overflow=TextOverflow.Ellipsis)
                    field()
                }
            })
        if(value.isNotEmpty())IconButton(onClick={change("");focus.requestFocus()},
            modifier=Modifier.semantics{contentDescription=if(pl)"Wyczyść" else "Clear"}){Glyph("close",18)}
        else Spacer(Modifier.width(4.dp))
    }
    LaunchedEffect(Unit){focus.requestFocus()}
}

internal fun holdColors(dark:Boolean): ColorScheme {
    val ink = Color(if(dark) 0xFFEFF5F1 else 0xFF172C27)
    val paper = Color(if(dark) 0xFF151E1C else 0xFFFFFFFF)
    val accent = Color(if(dark) 0xFF8DDCC1 else 0xFF106453)
    // Dialogs, menus and switches take the raised tones. Unset ones fall back to Material purple.
    val raised = Color(if(dark) 0xFF202E29 else 0xFFF3F6F4)
    val soft = Color(if(dark) 0xFF204339 else 0xFFE3F2EB)
    return (if(dark) darkColorScheme() else lightColorScheme()).copy(
        primary=accent, onPrimary=paper, secondary=accent, onSecondary=paper,
        primaryContainer=soft, onPrimaryContainer=ink, secondaryContainer=soft, onSecondaryContainer=ink,
        surface=paper, background=paper, onSurface=ink, onBackground=ink,
        surfaceVariant=soft, onSurfaceVariant=Color(if(dark) 0xFFB0C2BA else 0xFF54665F),
        surfaceContainer=raised, surfaceContainerLow=raised, surfaceContainerHigh=if(dark)raised else paper,
        surfaceContainerHighest=if(dark)Color(0xFF2A3A34) else raised, surfaceTint=accent,
        outline=Color(if(dark) 0xFF93A69E else 0xFF778B82),
        outlineVariant=Color(if(dark) 0xFF30413A else 0xFFE4E9E6),
        error=Color(if(dark) 0xFFFFAB9D else 0xFFA23629)
    )
}

// Line height follows the font size, so small text stays tight at every system text size.
internal val holdType = Typography().run {
    fun TextStyle.even(ratio:Float=1.375f)=copy(lineHeight=ratio.em,letterSpacing=0.sp)
    copy(bodyLarge=bodyLarge.even(),bodyMedium=bodyMedium.even(),bodySmall=bodySmall.even(),
        titleMedium=titleMedium.even(),headlineSmall=headlineSmall.copy(fontSize=19.sp,fontWeight=FontWeight.Bold).even(1.3f),
        labelLarge=labelLarge.even(),labelMedium=labelMedium.even())
}
internal val holdShapes=Shapes(extraSmall=RoundedCornerShape(10.dp),small=RoundedCornerShape(10.dp),medium=RoundedCornerShape(12.dp),
    extraLarge=RoundedCornerShape(22.dp))

// Side-by-side layouts stop fitting on a phone above this text size.
@Composable internal fun largeText()=LocalDensity.current.fontScale>1.3f

private val outlines = mapOf(
    "squarePen" to "M12 4H5a2 2 0 0 0-2 2v13a2 2 0 0 0 2 2h13a2 2 0 0 0 2-2v-7M17 3a2.8 2.8 0 0 1 4 4l-9 9-5 1 1-5zM15 5l4 4",
    "hand" to "M8 13V5.5a1.5 1.5 0 0 1 3 0V12M11 5.5v-2a1.5 1.5 0 1 1 3 0V12M14 5.5a1.5 1.5 0 0 1 3 0V12M17 7.5a1.5 1.5 0 0 1 3 0V16a6 6 0 0 1-6 6h-2c-2.1-.3-4-1.4-5-3l-2.7-5.2a1.7 1.7 0 0 1 2.8-2L8 13.5",
    "flag" to "M5 21V4q4-3 8 0t7 0v10q-3 3-7 0t-8 0",
    "task" to "M20 12v6a3 3 0 0 1-3 3H6a3 3 0 0 1-3-3V7a3 3 0 0 1 3-3h9M8 11l4 4L21 5",
    "chat" to "M21 11a9 8.5 0 0 1-9 8.5 11 11 0 0 1-4-.8L3 21l1.5-5A9 8.5 0 1 1 21 11ZM8 10h8m-8 4h5",
    "info" to "M12 2a10 10 0 1 0 0 20 10 10 0 1 0 0-20ZM12 11v6M12 7v.5",
    "instant" to "M14 2 4 14h7l-1 8 10-12h-7z",
    "gift" to "M3 8h18v5H3zM5 13v8h14v-8M12 8v13M12 8C1 8 6-4 12 8c6-12 11 0 0 0",
    "time" to "M5 3h14M5 21h14M7 3v3q0 3 5 6-5 3-5 6v3m10-18v3q0 3-5 6 5 3 5 6v3M9 17h6",
    "people" to "M2 20v-1a6 5 0 0 1 6-5h2a6 5 0 0 1 6 5v1M9 3a4 4 0 1 1 0 8 4 4 0 1 1 0-8Zm7 1a4 4 0 0 1 0 7m2 3q4 1 4 6",
    "down" to "m6 9 6 6 6-6",
    "up" to "m6 15 6-6 6 6",
    "right" to "m9 6 6 6-6 6",
    "left" to "m15 6-6 6 6 6",
    "calendar" to "M6.500 5.500h11a2.500 2.500 0 0 1 2.500 2.500v9.500a2.500 2.500 0 0 1-2.500 2.500h-11a2.500 2.500 0 0 1-2.500-2.500V8a2.500 2.500 0 0 1 2.500-2.500ZM4 10.500h16M8.500 3v4M15.500 3v4",
    "timer" to "M12 6.500a7 7 0 1 0 0 14 7 7 0 1 0 0-14ZM12 10v3.500M10 3h4M18 6.500l1.500 1.500",
    "closed" to "M12 3a9 9 0 1 0 0 18 9 9 0 1 0 0-18ZM8 12.500l2.700 2.700L16 9.800",
    "failed" to "M12 3a9 9 0 1 0 0 18 9 9 0 1 0 0-18ZM9 9l6 6M15 9l-6 6",
    "deadline" to "M6 21V4M6 5h11l-2.500 4L17 13H6",
    "clip" to "m20 11-8.500 8.500a5 5 0 0 1-7-7L13 4a3.400 3.400 0 0 1 4.800 4.800l-8.300 8.300a1.700 1.700 0 0 1-2.400-2.400L14.500 7.500",
    "plus" to "M12 4v16M4 12h16",
    "minus" to "M4 12h16",
    "close" to "M5 5l14 14M19 5 5 19",
    "check" to "m4 12 5 5 11-11",
    "filter" to "M3 7h3m5 0h10M3 17h10m5 0h3M8.5 4.5a2.5 2.5 0 1 0 0 5 2.5 2.5 0 1 0 0-5ZM15.5 14.5a2.5 2.5 0 1 0 0 5 2.5 2.5 0 1 0 0-5Z",
    "clockDone" to "M11.74 19.47A8.5 8.5 0 1 1 19.47 11.74M11 6.2v4.8l2.8 1.8M14.4 18.3l2.5 2.5 4.8-5",
    "clockClosed" to "M11.74 19.47A8.5 8.5 0 1 1 19.47 11.74M11 6.2v4.8l2.8 1.8M15.6 15.6l5.6 5.6M21.2 15.6l-5.6 5.6",
    "clock" to "M12 3a9 9 0 1 0 0 18 9 9 0 1 0 0-18ZM12 7v5l3 2",
    "search" to "M10 3a7 7 0 1 0 0 14 7 7 0 1 0 0-14Zm5 12 6 6",
    "share" to "M12 15V3M8 7l4-4 4 4M5 12v8h14v-8",
    "copy" to "M9 9h11v11H9zM5 15H4V4h11v1",
    "qr" to "M4 4h6v6H4zM14 4h6v6h-6zM4 14h6v6H4zM14 14h2v2h-2zM18 18h2v2h-2zM20 14v1M14 20v-1",
    "door" to "M6 21V3h12v18M3 21h18M14.500 12v1",
    "link" to "M10 14a4 4 0 0 0 6 0l3-3a4 4 0 0 0-6-6l-1 1M14 10a4 4 0 0 0-6 0l-3 3a4 4 0 0 0 6 6l1-1",
    "warn" to "M12 4 22 20H2zM12 10v4M12 17v.4",
    "lock" to "M5 10h14v11H5zM8 10V7a4 4 0 0 1 8 0v3M12 15v2",
    "send" to "m3 3 18 9-18 9 3-9zM6 12h15",
    "smile" to "M12 2a10 10 0 1 1 0 20 10 10 0 0 1 0-20ZM8.5 9v1m7-1v1M8 14q4 5 8 0",
    "shield" to "m12 2 8 3v6q0 6-8 11-8-5-8-11V5zM9 11l2 2 4-4",
    "sun" to "M12 7a5 5 0 1 0 0 10 5 5 0 1 0 0-10ZM12 2v1m0 18v1M2 12h1m18 0h1M5 5l1 1m12 12 1 1M5 19l1-1M18 6l1-1",
    "moon" to "M20 15A9 9 0 0 1 9 3a9 9 0 1 0 11 12Z",
    "mail" to "M3 5h18v14H3zM3 5l9 8 9-8",
    "mic" to "M12 3a3 3 0 0 0-3 3v5a3 3 0 0 0 6 0V6a3 3 0 0 0-3-3ZM5 11a7 7 0 0 0 14 0M12 18v3",
    "text" to "M5 7V4h14v3M12 4v16M9 20h6",
    "wave" to "M4 10v4M8 7v10M12 4v16M16 7v10M20 10v4",
    "play" to "M8 5l11 7-11 7z",
    "pause" to "M8 5v14M16 5v14",
    "bin" to "M4 7h16M9 7V4h6v3M6 7l1 13h10l1-13M10 11v5M14 11v5",
    "stop" to "M7 7h10v10H7z",
    "torch" to "M8 3h8v4l-2 3v11h-4V10L8 7zM8 7h8M12 13v2",
    "phone" to "M6 2h12v20H6ZM11 18h2",
    "bell" to "M6 9a6 6 0 0 1 12 0c0 6 2 6.500 2 8H4c0-1.500 2-2 2-8ZM10 20.500q2 1.500 4 0",
    "repeat" to "m15 2 4 4-4 4M19 6H8q-5 0-5 6m6 10-4-4 4-4m-4 4h11q5 0 5-6"
)

@Composable
internal fun Glyph(name:String, size:Int=21, tint:Color=LocalContentColor.current, bold:Boolean=false) {
    val path=remember(name){PathParser().parsePathString(outlines.getValue(name)).toPath()}
    Canvas(Modifier.size(size.dp)) {
        scale(this.size.width / 24f, pivot=androidx.compose.ui.geometry.Offset.Zero) {
            drawPath(path,tint,style=Stroke(if(bold)2.2f else 1.7f,cap=StrokeCap.Round,join=StrokeJoin.Round))
        }
    }
}

// Fill marks the main action, tone the other useful ones and plain the rare or destructive ones.
internal enum class Weight { FILL, TONE, PLAIN }

@Composable
internal fun Action(label:String, symbol:String?=null, enabled:Boolean=true, weight:Weight=Weight.FILL, danger:Boolean=false,
                    modifier:Modifier=Modifier, click:()->Unit) {
    val c=MaterialTheme.colorScheme
    val fill=when {
        weight==Weight.PLAIN -> Color.Transparent
        !enabled -> c.surfaceContainer
        weight==Weight.TONE -> c.surfaceVariant
        danger -> c.error
        else -> c.primary
    }
    val ink=when {
        !enabled -> c.onSurfaceVariant
        weight==Weight.FILL -> c.onPrimary
        danger -> c.error
        else -> c.primary
    }
    Box(modifier.heightIn(min=48.dp).clip(RoundedCornerShape(10.dp))
        .clickable(enabled=enabled,role=Role.Button,onClick=click),contentAlignment=Alignment.Center,propagateMinConstraints=false) {
        Row(Modifier.background(fill,RoundedCornerShape(10.dp)).heightIn(min=36.dp)
            .padding(horizontal=if(weight==Weight.PLAIN)8.dp else 12.dp,vertical=6.dp),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            if(symbol!=null) Glyph(symbol,17,ink,true)
            Text(label,color=ink,fontWeight=FontWeight.SemiBold,fontSize=14.sp,textAlign=TextAlign.Center)
        }
    }
}

// The one full-width button that finishes a form.
@Composable
internal fun WideButton(label:String,enabled:Boolean=true,modifier:Modifier=Modifier.fillMaxWidth(),outline:Boolean=false,click:()->Unit) {
    val shape=RoundedCornerShape(10.dp)
    val size=modifier.heightIn(min=48.dp)
    val text:@Composable RowScope.()->Unit={Text(label,textAlign=TextAlign.Center)}
    if(outline)OutlinedButton(click,size,enabled,shape,content=text) else Button(click,size,enabled,shape,content=text)
}

@Composable
internal fun Toggle(label:String,checked:Boolean,enabled:Boolean=true,change:(Boolean)->Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min=48.dp).toggleable(checked,enabled=enabled,role=Role.Switch,onValueChange=change),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        Text(label,Modifier.weight(1f),fontSize=15.sp)
        Switch(checked,null,enabled=enabled)
    }
}

// A row that opens more of the same form underneath.
@Composable
internal fun Expander(symbol:String,label:String,meta:String,open:Boolean,enabled:Boolean=true,click:()->Unit) {
    val c=MaterialTheme.colorScheme
    HorizontalDivider(color=c.outlineVariant)
    Row(Modifier.fillMaxWidth().heightIn(min=56.dp).clickable(enabled=enabled,role=Role.Button,onClick=click).padding(vertical=6.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        Glyph(symbol,20,c.primary)
        Column(Modifier.weight(1f)) {
            Text(label,fontSize=15.sp,fontWeight=FontWeight.SemiBold)
            if(meta.isNotEmpty())Text(meta,fontSize=13.sp,color=c.onSurfaceVariant)
        }
        Glyph(if(open)"up" else "down",16,c.onSurfaceVariant)
    }
}

// Splits stored minutes into the largest unit that shows them exactly.
internal const val HOUR=60L
internal const val DAY=1440L
internal fun durationUnit(minutes:String,chosen:Long):Long {
    val total=minutes.toLongOrNull() ?: return chosen
    return if(total%chosen==0L)chosen else 1L
}
internal fun naturalUnit(minutes:String):Long {
    val total=minutes.toLongOrNull()?.takeIf { it>0 } ?: return 1L
    return if(total%DAY==0L)DAY else if(total%HOUR==0L)HOUR else 1L
}
internal fun durationMinutes(amount:String,unit:Long):String? {
    val digits=amount.filter(Char::isDigit).take(6)
    if(digits.isEmpty()) return ""
    return (digits.toLong()*unit).takeIf { it<=999999 }?.toString()
}

@Composable
internal fun DurationField(label:String,minutes:String,pl:Boolean,modifier:Modifier=Modifier.fillMaxWidth(),hint:String="",change:(String)->Unit) {
    var chosen by remember { mutableLongStateOf(naturalUnit(minutes)) }
    var open by remember { mutableStateOf(false) }
    val unit=durationUnit(minutes,chosen)
    val names=linkedMapOf(1L to "min",HOUR to if(pl)"godz." else "hours",DAY to if(pl)"dni" else "days")
    val amount=minutes.toLongOrNull()?.let { (it/unit).toString() }.orEmpty()
    OutlinedTextField(amount,{ typed -> durationMinutes(typed,unit)?.let(change) },modifier,singleLine=true,label={Text(label)},
        keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number,imeAction=ImeAction.Done),
        supportingText=if(hint.isEmpty())null else ({Text(hint)}),
        trailingIcon={
            Box {
                Row(Modifier.heightIn(min=48.dp).clickable(role=Role.Button,onClickLabel=if(pl)"Zmień jednostkę" else "Change unit"){open=true}
                    .padding(horizontal=12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                    Text(names.getValue(unit),color=MaterialTheme.colorScheme.primary,fontWeight=FontWeight.SemiBold,fontSize=14.sp)
                    Glyph("down",14,MaterialTheme.colorScheme.primary)
                }
                DropdownMenu(open,{open=false}) {
                    names.forEach { (size,name) ->
                        DropdownMenuItem(text={Text(name)},trailingIcon={if(size==unit)Glyph("check",18,MaterialTheme.colorScheme.primary)},onClick={
                            open=false
                            durationMinutes(amount,size)?.let { chosen=size;change(it) }
                        })
                    }
                }
            }
        })
}

internal const val ENDLESS="∞"
internal fun amountText(typed:String,most:Int)=typed.filter(Char::isDigit).take(4).let { if((it.toIntOrNull() ?: 0)>most)most.toString() else it }

// Chooses from 1 to "most". The last place, after the largest number, means no limit. "endless" is its spoken name.
@Composable
internal fun AmountSlider(label:String,value:String,most:Int,endless:String,modifier:Modifier=Modifier,change:(String)->Unit) {
    fun text(place:Float)=place.roundToInt().let { if(it>most)ENDLESS else it.toString() }
    var place by remember { mutableFloatStateOf(1f) }
    // The thumb follows the finger, and the number when one is typed.
    val shown=when(value) {
        text(place) -> place
        ENDLESS -> most+1f
        else -> (value.toIntOrNull() ?: 1).coerceIn(1,most).toFloat()
    }
    Slider(shown,{place=it;change(text(it))},modifier.semantics { contentDescription=label;stateDescription=if(value==ENDLESS)endless else value },
        valueRange=1f..most+1f)
}

// Text inside a fixed shape keeps its size, otherwise large system text spills out.
@Composable
internal fun fixedText(size:Float)=with(LocalDensity.current){size.dp.toSp()}

@Composable
internal fun Initials(name:String,size:Int=30) {
    val c=MaterialTheme.colorScheme
    val letters=name.trim().split(" ").filter{it.isNotBlank()}.take(2).joinToString(""){it.take(1)}.uppercase()
    Box(Modifier.size(size.dp).background(c.surfaceVariant,CircleShape),contentAlignment=Alignment.Center) {
        Text(letters,color=c.primary,fontWeight=FontWeight.Bold,fontSize=fixedText(size*0.37f),maxLines=1)
    }
}

@Composable
internal fun SectionLabel(label:String) {
    Text(label,Modifier.fillMaxWidth().padding(top=12.dp,bottom=4.dp),fontWeight=FontWeight.SemiBold,
        fontSize=13.sp,lineHeight=18.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
}

// Optional filters or choices. The outline sets them apart from the views. Place them in a row that can wrap.
@Composable
internal fun Chips(options:Map<String,String>,selected:String,enabled:(String)->Boolean={true},choose:(String)->Unit) {
    val c=MaterialTheme.colorScheme
    val shape=RoundedCornerShape(10.dp)
    options.forEach { (key,label) ->
        val on=key==selected
        val usable=enabled(key)
        Box(Modifier.sizeIn(minWidth=48.dp,minHeight=48.dp).clip(shape).toggleable(on,enabled=usable,role=Role.Checkbox){choose(key)},
            contentAlignment=Alignment.Center) {
            Text(label,Modifier.background(if(on)c.surfaceVariant else Color.Transparent,shape)
                .border(1.dp,if(on)c.primary else c.outlineVariant,shape).padding(horizontal=9.dp,vertical=6.dp),
                fontSize=14.sp,fontWeight=if(on)FontWeight.SemiBold else FontWeight.Medium,maxLines=1,
                color=if(on)c.primary else if(usable)c.onSurface else c.onSurfaceVariant)
        }
    }
}

@Composable
internal fun MenuRow(symbol:String,label:String,meta:String="",click:()->Unit) {
    val c=MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().heightIn(min=56.dp).clickable(role=Role.Button,onClick=click).padding(vertical=6.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        Glyph(symbol,tint=c.primary)
        Column(Modifier.weight(1f)) {
            Text(label,fontWeight=FontWeight.Medium,fontSize=16.sp,lineHeight=22.sp)
            if(meta.isNotEmpty()) Text(meta,color=c.onSurfaceVariant,fontSize=13.sp,lineHeight=18.sp)
        }
        Glyph("right",16,c.onSurfaceVariant)
    }
    HorizontalDivider(color=c.outlineVariant)
}

@Composable
internal fun HoldTabs(vm:AccountModel,pl:Boolean) {
    val c=MaterialTheme.colorScheme
    val labels=if(pl) listOf("Tablica","Czat","Hold") else listOf("Board","Chat","Hold")
    val symbols=listOf("task","chat","people")
    HorizontalDivider(color=c.outlineVariant)
    Row(Modifier.fillMaxWidth()) {
        sections.forEachIndexed { index,section ->
            val selected=vm.detail==section
            val ink=if(selected)c.primary else c.onSurfaceVariant
            Column(Modifier.weight(1f).selectable(selected,role=Role.Tab) { vm.detail=section;vm.notice="";vm.error=false },
                horizontalAlignment=Alignment.CenterHorizontally) {
                Box(Modifier.width(28.dp).height(3.dp).background(if(selected)ink else Color.Transparent))
                Column(Modifier.heightIn(min=49.dp).padding(vertical=4.dp),horizontalAlignment=Alignment.CenterHorizontally,
                    verticalArrangement=Arrangement.spacedBy(1.dp,Alignment.CenterVertically)) {
                    Glyph(symbols[index],21,ink,selected)
                    Text(labels[index],color=ink,fontSize=12.sp,lineHeight=16.sp,maxLines=1,overflow=TextOverflow.Ellipsis,
                        fontWeight=if(selected)FontWeight.Bold else FontWeight.Normal)
                }
            }
        }
    }
}
