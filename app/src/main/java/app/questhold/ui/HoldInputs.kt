package app.questhold

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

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

// A text without a frame, as if written on the card.
@Composable
internal fun PlainField(value:String,hint:String,label:String,size:Int,modifier:Modifier=Modifier,bold:Boolean=false,single:Boolean=false,
                       hintColor:Color=MaterialTheme.colorScheme.onSurfaceVariant,most:Int=6,
                       options:KeyboardOptions=KeyboardOptions(capitalization=KeyboardCapitalization.Sentences),actions:KeyboardActions=KeyboardActions.Default,change:(String)->Unit) {
    val c=MaterialTheme.colorScheme
    val style=MaterialTheme.typography.bodyLarge.copy(color=c.onSurface,fontSize=size.sp,fontWeight=if(bold)FontWeight.Bold else FontWeight.Normal)
    // Typing continues at the end of a text that is already there.
    var typed by remember { mutableStateOf(TextFieldValue(value,TextRange(value.length))) }
    BasicTextField(if(typed.text==value)typed else typed.copy(text=value),{ typed=it;change(it.text) },modifier.semantics { contentDescription=label },textStyle=style,singleLine=single,maxLines=if(single)1 else most,cursorBrush=SolidColor(c.primary),
        keyboardOptions=options,keyboardActions=actions,decorationBox={ field ->
            Box(Modifier.padding(vertical=6.dp),contentAlignment=Alignment.CenterStart) {
                if(value.isEmpty())Text(hint,style=style.copy(color=hintColor),maxLines=if(single)1 else 2,overflow=TextOverflow.Ellipsis)
                field()
            }
        })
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
