package app.questhold

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.layout
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalConfiguration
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
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import kotlin.math.roundToInt

// "board" holds the quests. The empty name is the Hold itself.
internal val sections = listOf("board","chat","")

@Composable
internal fun SearchField(value:String,hint:String,pl:Boolean,modifier:Modifier=Modifier,
                         fill:Color=MaterialTheme.colorScheme.surfaceContainer,change:(String)->Unit) {
    val c=MaterialTheme.colorScheme
    val focus=remember { FocusRequester() }
    val manager=LocalFocusManager.current
    Row(modifier.background(fill,rowShape).padding(start=16.dp),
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

// The app is always dark, whatever the system theme.
internal val holdColors=run {
    val ink=Color(0xFFF7F2F5)
    val paper=Color(0xFF120E12)
    val accent=Color(0xFFFFE2B2)
    val onAccent=Color(0xFF2E1E10)
    // Dialogs, menus and switches take the raised tones. Unset ones fall back to Material purple.
    val raised=Color(0xFF211B20)
    val soft=Color(0xFF4A3F42)
    darkColorScheme().copy(
        primary=accent,onPrimary=onAccent,secondary=accent,onSecondary=onAccent,
        primaryContainer=soft,onPrimaryContainer=ink,secondaryContainer=soft,onSecondaryContainer=ink,
        surface=paper,background=paper,onSurface=ink,onBackground=ink,
        surfaceVariant=soft,onSurfaceVariant=Color(0xFFBFB5BD),
        surfaceContainer=raised,surfaceContainerLow=raised,surfaceContainerHigh=raised,
        surfaceContainerHighest=Color(0xFF352D34),surfaceTint=accent,
        outline=Color(0xFFA0959D),outlineVariant=Color(0xFF4C424A),
        error=Color(0xFFFF9472),onError=onAccent,errorContainer=Color(0xFF4A2F2B),onErrorContainer=ink,
        inverseSurface=ink,inverseOnSurface=paper)
}
// Cream belongs to the main action and to what is chosen. Other controls are plain.
internal val ColorScheme.quiet get()=onSurface
// The fill of fields, of what is chosen on a track and behind symbols, then of menus. Small headings are subtle.
internal val ColorScheme.raised get()=surfaceContainerHighest
internal val ColorScheme.floating get()=surfaceContainerHighest
internal val ColorScheme.subtle get()=onSurfaceVariant

// Line height follows the font size, so small text stays tight at every system text size.
// Noto Sans, under the license in assets/licenses.
internal val holdFont=FontFamily(Font(R.font.noto_sans_regular,FontWeight.Normal),Font(R.font.noto_sans_regular,FontWeight.Medium),
    Font(R.font.noto_sans_bold,FontWeight.SemiBold),Font(R.font.noto_sans_bold,FontWeight.Bold))
internal val holdType = Typography().run {
    fun TextStyle.even(ratio:Float=1.375f)=copy(fontFamily=holdFont,lineHeight=ratio.em,letterSpacing=0.sp)
    copy(bodyLarge=bodyLarge.even(),bodyMedium=bodyMedium.even(),bodySmall=bodySmall.even(),
        titleMedium=titleMedium.even(),headlineSmall=headlineSmall.copy(fontSize=19.sp,fontWeight=FontWeight.Bold).even(1.3f),
        titleLarge=titleLarge.even(),titleSmall=titleSmall.even(),labelLarge=labelLarge.even(),labelMedium=labelMedium.even(),labelSmall=labelSmall.even())
}
// A chosen thing stands in a bright ring, with a gap between them.
internal val RING=2.5.dp
internal val GAP=3.dp
// The roundings of the app, from a whole card down to a field.
internal val cardShape=RoundedCornerShape(30.dp)
internal val menuShape=RoundedCornerShape(26.dp)
internal val rowShape=RoundedCornerShape(24.dp)
internal val boxShape=RoundedCornerShape(22.dp)
internal val fieldShape=RoundedCornerShape(20.dp)
@Composable
internal fun Modifier.ringed(on:Boolean,fill:Color,radius:Dp)=if(!on)background(fill,RoundedCornerShape(radius))
    else border(RING,MaterialTheme.colorScheme.primary,RoundedCornerShape(radius)).padding(RING+GAP).background(fill,RoundedCornerShape(radius-RING-GAP))
// The small text beside or under something, and the smallest one.
@Composable
internal fun Note(text:String,modifier:Modifier=Modifier,color:Color=MaterialTheme.colorScheme.onSurfaceVariant,strong:Boolean=false,
                  lines:Int=Int.MAX_VALUE,align:TextAlign?=null)=Small(text,modifier,color,strong,lines,align,13,18)
@Composable
internal fun Caption(text:String,modifier:Modifier=Modifier,color:Color=MaterialTheme.colorScheme.onSurfaceVariant,strong:Boolean=false,
                     lines:Int=Int.MAX_VALUE,align:TextAlign?=null)=Small(text,modifier,color,strong,lines,align,12,16)
// A sentence that explains, one step larger.
@Composable
internal fun Detail(text:String,modifier:Modifier=Modifier,color:Color=MaterialTheme.colorScheme.onSurfaceVariant,strong:Boolean=false,
                    lines:Int=Int.MAX_VALUE,align:TextAlign?=null)=Small(text,modifier,color,strong,lines,align,14,19)
@Composable
private fun Small(text:String,modifier:Modifier,color:Color,strong:Boolean,lines:Int,align:TextAlign?,size:Int,line:Int)=
    Text(text,modifier,color=color,fontSize=size.sp,lineHeight=line.sp,fontWeight=if(strong)FontWeight.SemiBold else FontWeight.Normal,textAlign=align,
        maxLines=lines,overflow=TextOverflow.Ellipsis)
// The heading of a panel, a sheet or a card.
@Composable
internal fun Title(text:String,modifier:Modifier=Modifier,color:Color=Color.Unspecified,lines:Int=Int.MAX_VALUE,align:TextAlign?=null)=
    Text(text,modifier,color=color,fontSize=19.sp,lineHeight=25.sp,fontWeight=FontWeight.Bold,textAlign=align,maxLines=lines,overflow=TextOverflow.Ellipsis)
// The name in a row, above its note.
@Composable
internal fun RowName(text:String,modifier:Modifier=Modifier,color:Color=Color.Unspecified,lines:Int=Int.MAX_VALUE)=
    Text(text,modifier,color=color,fontSize=16.sp,lineHeight=22.sp,fontWeight=FontWeight.SemiBold,maxLines=lines,overflow=TextOverflow.Ellipsis)

// A filled circle: the color of a role, or the ground of a symbol.
@Composable
internal fun Dot(color:Color,size:Int)=Box(Modifier.size(size.dp).background(color,CircleShape))
@Composable
internal fun Disc(size:Int,fill:Color,modifier:Modifier=Modifier,content:@Composable ()->Unit)=
    Box(modifier.size(size.dp).background(fill,CircleShape),contentAlignment=Alignment.Center){content()}
// The pencil in the corner of a picture that a tap changes.
@Composable
internal fun BoxScope.EditMark(size:Int)=MaterialTheme.colorScheme.run {
    Box(Modifier.align(Alignment.BottomEnd).background(primary,CircleShape).padding((size/3).dp)){Glyph("squarePen",size,onPrimary,true)}
}
// A line of text on a pill.
@Composable
internal fun Pill(text:String,fill:Color,ink:Color,modifier:Modifier=Modifier,mark:(@Composable ()->Unit)?=null)=
    Row(modifier.background(fill,CircleShape).padding(horizontal=10.dp,vertical=3.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        mark?.invoke()
        Note(text,Modifier.widthIn(max=150.dp),ink,true,1)
    }
// A filled message across the page.
@Composable
internal fun Banner(fill:Color,modifier:Modifier=Modifier,click:(()->Unit)?=null,label:String?=null,content:@Composable RowScope.()->Unit)=
    Row(modifier.fillMaxWidth().clip(rowShape).background(fill).then(if(click==null)Modifier else Modifier.clickable(onClickLabel=label,onClick=click))
        .padding(horizontal=16.dp,vertical=12.dp).semantics { liveRegion=LiveRegionMode.Polite },
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp),content=content)
// A filled round button of the full tapping size.
@Composable
internal fun SolidIcon(symbol:String,label:String,fill:Color,ink:Color,enabled:Boolean=true,modifier:Modifier=Modifier,click:()->Unit)=
    Box(modifier.size(48.dp).clip(CircleShape).background(fill).clickable(enabled=enabled,role=Role.Button,onClick=click)
        .semantics { contentDescription=label },contentAlignment=Alignment.Center){Glyph(symbol,20,ink,true)}

// A small round control. The area to tap is larger.
@Composable
internal fun RoundIcon(symbol:String,label:String,size:Int=19,enabled:Boolean=true,fill:Color=MaterialTheme.colorScheme.surfaceContainerHighest,
                       ink:Color=MaterialTheme.colorScheme.onSurface,on:Boolean?=null,click:()->Unit)=
    Box(Modifier.size(48.dp).clip(CircleShape).clickable(enabled=enabled,role=if(on==null)Role.Button else Role.Switch,onClick=click)
        .semantics { contentDescription=label;if(on!=null)toggleableState=ToggleableState(on) },contentAlignment=Alignment.Center) {
        Disc(38,fill){Glyph(symbol,size,ink.copy(alpha=if(enabled)1f else .4f),true)}
    }

// A choice of a few things stands on one dark track. Stacked, each has its own line. The content gives every choice the modifier it gets.
@Composable
internal fun ChoiceTrack(stacked:Boolean=false,fill:Color=MaterialTheme.colorScheme.surface,content:@Composable (Modifier)->Unit) {
    val track=Modifier.fillMaxWidth().background(fill,menuShape).padding(4.dp)
    if(stacked)Column(track){content(Modifier.fillMaxWidth())}
    else Row(track.height(IntrinsicSize.Min)){content(Modifier.weight(1f).fillMaxHeight())}
}

// A filled field. A bright edge marks the one being typed in.
@Composable
internal fun HoldField(value:String,change:(String)->Unit,modifier:Modifier=Modifier,enabled:Boolean=true,singleLine:Boolean=false,
                       maxLines:Int=if(singleLine)1 else Int.MAX_VALUE,minLines:Int=1,fill:Color=MaterialTheme.colorScheme.raised,
                       keyboardOptions:KeyboardOptions=KeyboardOptions.Default,keyboardActions:KeyboardActions=KeyboardActions.Default,
                       prefix:(@Composable ()->Unit)?=null,supportingText:(@Composable ()->Unit)?=null,label:@Composable ()->Unit) {
    val c=MaterialTheme.colorScheme
    val source=remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val shape=fieldShape
    // The note under the field stays outside its edge.
    Column(modifier) {
        TextField(value,change,Modifier.fillMaxWidth().then(if(focused)Modifier.border(RING,c.primary,shape) else Modifier),enabled=enabled,label=label,prefix=prefix,
            keyboardOptions=keyboardOptions,keyboardActions=keyboardActions,singleLine=singleLine,maxLines=maxLines,minLines=minLines,interactionSource=source,shape=shape,
            colors=TextFieldDefaults.colors(focusedContainerColor=fill,unfocusedContainerColor=fill,disabledContainerColor=fill,
                focusedIndicatorColor=Color.Transparent,unfocusedIndicatorColor=Color.Transparent,disabledIndicatorColor=Color.Transparent,
                focusedLabelColor=c.onSurfaceVariant,unfocusedLabelColor=c.onSurfaceVariant))
        if(supportingText!=null)Box(Modifier.padding(start=16.dp,top=4.dp)) {
            CompositionLocalProvider(LocalContentColor provides c.onSurfaceVariant,LocalTextStyle provides MaterialTheme.typography.bodySmall.copy(fontSize=13.sp),content=supportingText)
        }
    }
}

@Composable
internal fun HoldSwitch(checked:Boolean,enabled:Boolean) {
    val c=MaterialTheme.colorScheme
    Switch(checked,null,enabled=enabled,colors=SwitchDefaults.colors(
        uncheckedTrackColor=c.outlineVariant,uncheckedBorderColor=Color.Transparent,uncheckedThumbColor=c.onSurfaceVariant))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HoldSlider(value:Float,change:(Float)->Unit,modifier:Modifier=Modifier,range:ClosedFloatingPointRange<Float> =0f..1f,done:(()->Unit)?=null) {
    val c=MaterialTheme.colorScheme
    val part=((value-range.start)/(range.endInclusive-range.start)).coerceIn(0f,1f)
    Slider(value,change,modifier,onValueChangeFinished=done,valueRange=range,
        thumb={ SliderThumb(c.primary,c.surface) },track={ SliderTrack(part,c.primary,c.outlineVariant) })
}
@Composable
internal fun SliderThumb(ink:Color,hole:Color)=Box(Modifier.size(26.dp).background(hole,CircleShape).border(5.dp,ink,CircleShape))
@Composable
internal fun SliderTrack(part:Float,ink:Color,fill:Color)=Box(Modifier.fillMaxWidth().height(8.dp).background(fill,CircleShape)) {
    Box(Modifier.fillMaxWidth(part).fillMaxHeight().background(ink,CircleShape))
}

// The answers of a dialog: one main, the others plain.
@Composable
internal fun MainAnswer(label:String,enabled:Boolean=true,danger:Boolean=false,click:()->Unit)=
    Action(label,enabled=enabled,danger=danger,click=click)
@Composable
internal fun OtherAnswer(label:String,enabled:Boolean=true,danger:Boolean=false,click:()->Unit)=
    Action(label,enabled=enabled,weight=Weight.PLAIN,danger=danger,click=click)

// The check of the chosen row in a menu.
@Composable
internal fun ChosenMark()=Disc(22,MaterialTheme.colorScheme.primary) {
    Glyph("check",13,MaterialTheme.colorScheme.onPrimary,true)
}

@Composable
internal fun HoldMenu(open:Boolean,close:()->Unit,modifier:Modifier=Modifier,offset:DpOffset=DpOffset(0.dp,0.dp),content:@Composable ColumnScope.()->Unit) {
    val c=MaterialTheme.colorScheme
    DropdownMenu(open,close,modifier,offset,shape=menuShape,containerColor=c.floating,content=content)
}
// A panel from the bottom. One with its own list scrolls that list instead.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Sheet(close:()->Unit,scrolls:Boolean=true,content:@Composable ColumnScope.()->Unit) {
    ModalBottomSheet(close,sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true)) {
        Column(Modifier.fillMaxWidth().imePadding().then(if(scrolls)Modifier.verticalScroll(rememberScrollState()) else Modifier)
            .padding(horizontal=16.dp).padding(bottom=16.dp),verticalArrangement=Arrangement.spacedBy(12.dp),content=content)
    }
}
internal val holdShapes=Shapes(extraSmall=fieldShape,small=fieldShape,medium=boxShape,extraLarge=cardShape)

// Side-by-side layouts stop fitting on a phone above this text size.
@Composable internal fun largeText()=LocalDensity.current.fontScale>1.3f
// The smallest phones.
@Composable internal fun narrowScreen()=LocalConfiguration.current.screenWidthDp<350

private val outlines = mapOf(
    "bug" to "M8.500 8V7a3.500 3.500 0 0 1 7 0v1M7 8h10v6a5 5 0 0 1-10 0ZM12 12v7M3 13h4M17 13h4M4 6.500l3 3M20 6.500l-3 3M4.500 20l3.200-3M19.500 20l-3.200-3",
    "bulb" to "M9.500 18h5M10.500 21.500h3M12 2.500a6.500 6.500 0 0 0-3.900 11.700q1.400 1.100 1.400 3.300h5q0-2.200 1.400-3.300A6.500 6.500 0 0 0 12 2.500Z",
    "squarePen" to "M12 4H5a2 2 0 0 0-2 2v13a2 2 0 0 0 2 2h13a2 2 0 0 0 2-2v-7M17 3a2.8 2.8 0 0 1 4 4l-9 9-5 1 1-5zM15 5l4 4",
    "hand" to "M8 13V5.5a1.5 1.5 0 0 1 3 0V12M11 5.5v-2a1.5 1.5 0 1 1 3 0V12M14 5.5a1.5 1.5 0 0 1 3 0V12M17 7.5a1.5 1.5 0 0 1 3 0V16a6 6 0 0 1-6 6h-2c-2.1-.3-4-1.4-5-3l-2.7-5.2a1.7 1.7 0 0 1 2.8-2L8 13.5",
    "flag" to "M5 21V4q4-3 8 0t7 0v10q-3 3-7 0t-8 0",
    "task" to "M20 12v6a3 3 0 0 1-3 3H6a3 3 0 0 1-3-3V7a3 3 0 0 1 3-3h9M8 11l4 4L21 5",
    "chat" to "M21 11a9 8.5 0 0 1-9 8.5 11 11 0 0 1-4-.8L3 21l1.5-5A9 8.5 0 1 1 21 11ZM8 10h8m-8 4h5",
    "info" to "M12 2a10 10 0 1 0 0 20 10 10 0 1 0 0-20ZM12 11v6M12 7v.5",
    "instant" to "M14 2 4 14h7l-1 8 10-12h-7z",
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
    "refresh" to "M19.9 11A8 8 0 1 0 17.7 17.7M20 4v7h-7",
    "more" to "M12 5v.1M12 12v.1M12 19v.1",
    "photo" to "M6 4h12a3 3 0 0 1 3 3v10a3 3 0 0 1-3 3H6a3 3 0 0 1-3-3V7a3 3 0 0 1 3-3ZM8.5 8a1.5 1.5 0 1 0 0 3 1.5 1.5 0 1 0 0-3ZM3.500 18l5-4.500 3 2.500 4.500-4.500 5 4.500",
    "video" to "M5.500 6h8a2.500 2.500 0 0 1 2.500 2.500v7a2.500 2.500 0 0 1-2.500 2.500h-8A2.500 2.500 0 0 1 3 15.500v-7A2.500 2.500 0 0 1 5.500 6ZM16 10.500l5-3v9l-5-3",
    "file" to "M13 3H7a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2V9ZM13 3v6h6M9 13h6M9 17h4",
    "plus" to "M12 4v16M4 12h16",
    "minus" to "M4 12h16",
    "close" to "M5 5l14 14M19 5 5 19",
    "check" to "m4 12 5 5 11-11",
    "filter" to "M3 7h3m5 0h10M3 17h10m5 0h3M8.5 4.5a2.5 2.5 0 1 0 0 5 2.5 2.5 0 1 0 0-5ZM15.5 14.5a2.5 2.5 0 1 0 0 5 2.5 2.5 0 1 0 0-5Z",
    "withdrawn" to "M9 14 4 9l5-5M4 9h10.5a5.5 5.5 0 0 1 0 11H9",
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
    "keyboard" to "M4 5h16a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2ZM6 9h.01M10 9h.01M14 9h.01M18 9h.01M6 12h.01M10 12h.01M14 12h.01M18 12h.01M8 15.500h8",
    "backspace" to "M9 5h11a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H9l-7-7zM12 9l6 6M18 9l-6 6",
    "shield" to "m12 2 8 3v6q0 6-8 11-8-5-8-11V5zM9 11l2 2 4-4",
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
        !enabled -> c.surfaceContainerHighest
        weight==Weight.TONE -> c.surfaceVariant
        danger -> c.error
        else -> c.primary
    }
    val ink=when {
        !enabled -> c.onSurfaceVariant
        weight==Weight.FILL -> c.onPrimary
        danger -> c.error
        else -> c.quiet
    }
    Box(modifier.heightIn(min=48.dp).clip(rowShape)
        .clickable(enabled=enabled,role=Role.Button,onClick=click),contentAlignment=Alignment.Center,propagateMinConstraints=false) {
        Row(Modifier.background(fill,rowShape).heightIn(min=40.dp)
            .padding(horizontal=if(weight==Weight.PLAIN)12.dp else 16.dp,vertical=6.dp),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            if(symbol!=null) Glyph(symbol,17,ink,true)
            Text(label,color=ink,fontWeight=FontWeight.Bold,fontSize=15.sp,lineHeight=20.sp,textAlign=TextAlign.Center)
        }
    }
}

// The one full-width button that finishes a form. "outline" is the quieter one next to it.
@Composable
internal fun WideButton(label:String,enabled:Boolean=true,modifier:Modifier=Modifier.fillMaxWidth(),outline:Boolean=false,symbol:String?=null,click:()->Unit) {
    val c=MaterialTheme.colorScheme
    Button(click,modifier.heightIn(min=54.dp),enabled,RoundedCornerShape(27.dp),ButtonDefaults.buttonColors(
        containerColor=if(outline)c.surfaceVariant else c.primary,contentColor=if(outline)c.quiet else c.onPrimary,
        disabledContainerColor=c.surfaceContainerHighest,disabledContentColor=c.onSurfaceVariant.copy(alpha=.7f)),contentPadding=PaddingValues(horizontal=16.dp,vertical=8.dp)) {
        if(symbol!=null) { Glyph(symbol,18,bold=true);Spacer(Modifier.width(8.dp)) }
        Text(label,fontSize=16.sp,lineHeight=21.sp,fontWeight=FontWeight.Bold,textAlign=TextAlign.Center)
    }
}

@Composable
internal fun Toggle(label:String,checked:Boolean,enabled:Boolean=true,note:String="",modifier:Modifier=Modifier,change:(Boolean)->Unit) {
    val c=MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().heightIn(min=48.dp).toggleable(checked,enabled=enabled,role=Role.Switch,onValueChange=change).then(modifier),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f).padding(vertical=6.dp)) {
            Text(label,fontSize=16.sp,lineHeight=22.sp,color=if(enabled)c.onSurface else c.onSurfaceVariant)
            if(note.isNotEmpty())Note(note)
        }
        HoldSwitch(checked,enabled)
    }
}

// Splits stored minutes into the largest unit that shows them exactly.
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
    HoldSlider(shown,{place=it;change(text(it))},modifier.semantics { contentDescription=label;stateDescription=if(value==ENDLESS)endless else value },1f..most+1f)
}

// Text inside a fixed shape keeps its size, otherwise large system text spills out.
@Composable
internal fun fixedText(size:Float)=with(LocalDensity.current){size.dp.toSp()}

// One line that gets smaller, down to "least", before it loses its end.
@Composable
internal fun FitText(text:String,size:TextUnit,least:TextUnit,line:TextUnit,weight:FontWeight,color:Color=LocalContentColor.current)=
    androidx.compose.foundation.text.BasicText(text,style=LocalTextStyle.current.copy(color=color,fontSize=size,lineHeight=line,fontWeight=weight),maxLines=1,softWrap=false,overflow=TextOverflow.Ellipsis,
        autoSize=if(least.value<size.value)androidx.compose.foundation.text.TextAutoSize.StepBased(least,size,.5.sp) else null)

@Composable
internal fun Initials(name:String,size:Int=30,color:Color?=null) {
    val c=MaterialTheme.colorScheme
    Box(Modifier.size(size.dp).background(color ?: c.surfaceVariant,personShape(size)),contentAlignment=Alignment.Center) {
        Text(name.initial(),color=if(color!=null)darkInk else c.quiet,fontWeight=FontWeight.Bold,fontSize=fixedText(size*0.44f),
            lineHeight=fixedText(size*0.57f),maxLines=1)
    }
}
// People are rounded squares, so they never look like a control or a role.
internal fun personShape(size:Int)=RoundedCornerShape((size*.31f).dp)

@Composable
internal fun SectionLabel(label:String) {
    Note(label,Modifier.fillMaxWidth().padding(top=12.dp,bottom=4.dp),strong=true)
}

@Composable
internal fun MenuRow(symbol:String,label:String,meta:String="",click:()->Unit) {
    val c=MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(vertical=4.dp).clip(cardShape).background(c.surfaceContainer)
        .clickable(role=Role.Button,onClick=click).heightIn(min=60.dp).padding(start=10.dp,top=6.dp,end=18.dp,bottom=6.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        Disc(40,c.raised){Glyph(symbol,20,c.quiet,true)}
        Column(Modifier.weight(1f)) {
            RowName(label)
            if(meta.isNotEmpty()) Note(meta)
        }
        Glyph("right",16,c.onSurfaceVariant,true)
    }
}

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

@Composable fun Heading(title:String,action:@Composable ()->Unit={}) {
    // Very large text moves the action below instead of breaking the title inside a word.
    FlowRow(Modifier.fillMaxWidth().heightIn(min=48.dp),horizontalArrangement=Arrangement.SpaceBetween,itemVerticalAlignment=Alignment.CenterVertically) {
        Text(title,Modifier.padding(end=8.dp),fontSize=25.sp,lineHeight=32.sp,fontWeight=FontWeight.Bold,letterSpacing=(-0.5).sp)
        Row(verticalAlignment=Alignment.CenterVertically) { action() }
    }
}
@Composable fun Panel(content:@Composable ColumnScope.()->Unit) {
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer,cardShape).padding(horizontal=18.dp,vertical=16.dp),
        verticalArrangement=Arrangement.spacedBy(6.dp),content=content)
}
