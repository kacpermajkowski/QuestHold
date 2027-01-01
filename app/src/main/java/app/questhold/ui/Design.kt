package app.questhold

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.*
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*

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
