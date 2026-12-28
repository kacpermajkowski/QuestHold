package app.questhold

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import kotlin.math.abs

private val PILL_WIDTH=52.dp
private val PILL_HEIGHT=176.dp

// Touching the button opens it both ways. Letting go below records, above dictates. Until then the finger moves freely.
// A tap leaves it open, so both choices also work without dragging.
@Composable
internal fun MicButton(pl:Boolean,record:(()->Unit)?,dictate:()->Unit) {
    fun t(p:String,e:String)=if(pl)p else e
    val view=LocalView.current
    val density=LocalDensity.current
    val limit=with(density) { 40.dp.toPx() }
    var open by remember { mutableStateOf(false) }
    var drag by remember { mutableFloatStateOf(0f) }
    val grow by animateFloatAsState(if(open)1f else 0f,tween(110),label="mic")
    val down by rememberUpdatedState(record)
    val up by rememberUpdatedState(dictate)
    fun choose(action:()->Unit) {
        open=false
        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        action()
    }
    Box(Modifier.size(48.dp).pointerInput(Unit) {
        awaitEachGesture {
            val first=awaitFirstDown()
            first.consume()
            open=true
            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            var side=0
            var moved=false
            try {
                while(true) {
                    val change=awaitPointerEvent().changes.firstOrNull { it.id==first.id }
                    // A gesture taken away by the system ends with a consumed release.
                    if(change==null || change.isConsumed) { open=false;break }
                    change.consume()
                    drag=change.position.y-first.position.y
                    if(abs(drag)>viewConfiguration.touchSlop) moved=true
                    val now=if(drag<-limit) -1 else if(drag>limit && down!=null) 1 else 0
                    if(!change.pressed) {
                        val chosen=if(now<0) up else if(now>0) down else null
                        if(chosen!=null) choose(chosen) else if(moved) open=false
                        break
                    }
                    if(now!=side) { side=now;view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }
                }
            } finally { drag=0f }
        }
    }.semantics {
        role=Role.Button
        contentDescription=t("Głos","Voice")
        onClick(t("Pokaż nagrywanie i dyktowanie","Show recording and dictation")) { open=true;true }
        customActions=listOfNotNull(
            down?.let { start -> CustomAccessibilityAction(t("Nagraj wiadomość","Record a message")) { choose(start);true } },
            CustomAccessibilityAction(t("Dyktuj","Dictate")) { choose(up);true })
    },contentAlignment=Alignment.Center) {
        Disc(38,MaterialTheme.colorScheme.surfaceContainerHighest) { Glyph("mic",20,bold=true) }
    }
    if(!open && grow==0f) return
    PauseGuides()
    val shift=with(density) { ((PILL_WIDTH-48.dp)/2).roundToPx() }
    Popup(remember(shift) { object:PopupPositionProvider {
        // Centred on the button. It may cover the tabs and the keyboard below.
        override fun calculatePosition(anchorBounds:IntRect,windowSize:IntSize,layoutDirection:LayoutDirection,popupContentSize:IntSize)=
            IntOffset(anchorBounds.right+shift-popupContentSize.width,anchorBounds.center.y-popupContentSize.height/2)
    } },onDismissRequest={open=false},properties=PopupProperties(focusable=false,clippingEnabled=false)) {
        val c=MaterialTheme.colorScheme
        Box(Modifier.height(PILL_HEIGHT).clickable(remember { MutableInteractionSource() },null) { open=false },contentAlignment=Alignment.CenterEnd) {
            Box(Modifier.width(PILL_WIDTH).height(48.dp+(PILL_HEIGHT-48.dp)*grow).shadow(6.dp,CircleShape).background(c.surfaceVariant,CircleShape),
                contentAlignment=Alignment.Center) { Glyph("mic",20,c.onSurface,true) }
            @Composable fun choice(label:String,symbol:String,reach:Float,place:Alignment,action:()->Unit) {
                Row(Modifier.align(place).alpha(grow).height(PILL_WIDTH).clickable(remember { MutableInteractionSource() },null,role=Role.Button) { choose(action) }
                    .semantics(mergeDescendants=true) {},verticalAlignment=Alignment.CenterVertically) {
                    Text(label,Modifier.padding(end=8.dp).background(c.inverseSurface,RoundedCornerShape(16.dp)).padding(horizontal=12.dp,vertical=6.dp),
                        color=c.inverseOnSurface,fontSize=14.sp,fontWeight=FontWeight.Medium,maxLines=1)
                    Box(Modifier.width(PILL_WIDTH),contentAlignment=Alignment.Center) {
                        val near=(reach/limit).coerceIn(0f,1f)
                        Disc(42,c.primary.copy(alpha=near)) {
                            Glyph(symbol,21,if(near>.5f)c.onPrimary else c.quiet,true)
                        }
                    }
                }
            }
            choice(t("Dyktuj","Dictate"),"text",-drag,Alignment.TopEnd,dictate)
            if(record!=null) choice(t("Nagraj","Record"),"wave",drag,Alignment.BottomEnd,record)
        }
    }
}
