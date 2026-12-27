package app.questhold

import android.animation.ValueAnimator
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.first
import kotlin.math.roundToInt

internal const val TITLE_LIMIT=100
internal fun titleText(typed:String)=typed.replace("\n"," ").take(TITLE_LIMIT)

private val addShape=RoundedCornerShape(28.dp)
private val plusWidth=68.dp
private val textStart=74.dp
private val textEnd=20.dp

// The name of a new quest. The plus always opens the form, as Done does. A tap anywhere else starts typing and sends the plus to the right end.
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AddField(value:String,hint:String,label:String,openLabel:String,modifier:Modifier=Modifier,enabled:Boolean=true,change:(String)->Unit,open:()->Unit) {
    val c=MaterialTheme.colorScheme
    val manager=LocalFocusManager.current
    val source=remember { MutableInteractionSource() }
    val typing by source.collectIsFocusedAsState()
    val right=typing || value.isNotEmpty()
    val way=animateFloatAsState(if(right)1f else 0f,if(ValueAnimator.areAnimatorsEnabled())tween(200) else snap(),label="plus")
    BackHandler(typing) { manager.clearFocus() }
    // Back hides the keyboard before the app hears of it.
    val keyboard=WindowInsets.imeAnimationTarget
    val density=LocalDensity.current
    LaunchedEffect(typing) {
        if(typing) {
            snapshotFlow { keyboard.getBottom(density)>0 }.dropWhile { !it }.first { !it }
            manager.clearFocus()
        }
    }
    val style=MaterialTheme.typography.bodyLarge.copy(color=c.onSurface,fontSize=17.sp,lineHeight=21.sp)
    BasicTextField(value,{ change(titleText(it)) },modifier.padding(bottom=if(typing)6.dp else 0.dp).semantics { contentDescription=label },
        textStyle=style,maxLines=3,cursorBrush=SolidColor(c.primary),interactionSource=source,
        keyboardOptions=KeyboardOptions(capitalization=KeyboardCapitalization.Sentences,imeAction=ImeAction.Done),
        keyboardActions=KeyboardActions(onDone={ if(enabled)open() }),decorationBox={ field ->
            Box(Modifier.fillMaxWidth().clip(addShape).background(c.surfaceContainer).border(1.5.dp,c.outline,addShape).heightIn(min=56.dp),
                contentAlignment=Alignment.CenterStart) {
                // The text keeps its width on the way, so its lines never break anew.
                Box(Modifier.offset { IntOffset(((textEnd-textStart)*way.value).roundToPx(),0) }.fillMaxWidth().padding(start=textStart,top=8.dp,end=textEnd,bottom=8.dp)) {
                    if(value.isEmpty())Hint(hint,!typing,style.copy(color=c.onSurfaceVariant))
                    field()
                }
                Box(Modifier.matchParentSize()) {
                    // It takes its taps while disabled too, or they would start typing.
                    val button=Modifier.clickable(role=Role.Button) { if(enabled)open() }.semantics { contentDescription=openLabel;if(!enabled)disabled() }
                    Box(Modifier.align { size,space,_ -> IntOffset(((space.width-size.width)*way.value).roundToInt(),(space.height-size.height)/2) }
                        .size(plusWidth,56.dp).clip(addShape).then(button).padding(6.dp).background(c.primary,RoundedCornerShape(22.dp)),contentAlignment=Alignment.Center) {
                        Glyph("plus",24,c.onPrimary,true)
                    }
                }
            }
        })
}

// The caret stands where the field draws its own once it is being typed in: at the start of the first letter, as tall as the line.
@Composable
private fun Hint(text:String,caret:Boolean,style:TextStyle) {
    val ink=MaterialTheme.colorScheme.primary
    // Measured without letters, like the field while it is empty.
    val measurer=rememberTextMeasurer()
    val line=remember(measurer,style) { measurer.measure("",style).getCursorRect(0) }
    var lit by remember { mutableStateOf(true) }
    // Frames stop in the background, and the blinking with them. It stays lit when the system animations are off.
    LaunchedEffect(caret) { lit=true;while(caret) { delay(500);withFrameNanos {};lit=!lit || !ValueAnimator.areAnimatorsEnabled() } }
    Text(text,Modifier.drawWithContent {
        drawContent()
        if(caret && lit)drawRect(ink,line.topLeft,Size(2.dp.toPx(),line.height))
    },style=style,maxLines=2,overflow=TextOverflow.Ellipsis)
}

// A touch here ends typing and still does what it would do anyway.
@Composable
internal fun Modifier.endsTyping():Modifier {
    val manager=LocalFocusManager.current
    return pointerInput(manager) { awaitEachGesture { awaitFirstDown(false,PointerEventPass.Initial);manager.clearFocus() } }
}
