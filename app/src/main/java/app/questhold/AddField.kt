package app.questhold

import android.animation.ValueAnimator
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private val addShape=RoundedCornerShape(28.dp)

@Composable
private fun Plus(modifier:Modifier=Modifier)=
    Box(modifier.size(56.dp,44.dp).background(MaterialTheme.colorScheme.primary,RoundedCornerShape(22.dp)),contentAlignment=Alignment.Center) {
        Glyph("plus",24,MaterialTheme.colorScheme.onPrimary,true)
    }

// Looks like a text field that waits for typing. A tap opens the form of a quest, and "open" gets the place of the plus.
@Composable
internal fun AddField(hint:String,label:String,modifier:Modifier=Modifier,enabled:Boolean=true,open:(Offset)->Unit) {
    val c=MaterialTheme.colorScheme
    val plus=remember { arrayOfNulls<LayoutCoordinates>(1) }
    Row(modifier.clip(addShape).background(c.surfaceContainer).border(1.5.dp,c.outline,addShape)
        .clickable(enabled=enabled,role=Role.Button){open(plus[0]?.takeIf { it.isAttached }?.positionInRoot() ?: Offset.Zero)}
        .semantics { contentDescription=label }.heightIn(min=56.dp).padding(start=6.dp,top=6.dp,end=16.dp,bottom=6.dp),verticalAlignment=Alignment.CenterVertically) {
        Plus(Modifier.onGloballyPositioned { plus[0]=it })
        Spacer(Modifier.width(12.dp))
        // The caret stands beside the first line, also when large text takes two.
        Row(Modifier.weight(1f),horizontalArrangement=Arrangement.spacedBy(3.dp)) {
            Caret()
            Text(hint,color=c.onSurfaceVariant,fontSize=17.sp,lineHeight=21.sp)
        }
    }
}

// Blinks as in a real field, and stays lit when the system animations are off. Frames stop in the background, and the blinking with them.
@Composable
private fun Caret() {
    var lit by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) { while(true) { delay(500);withFrameNanos {};lit=!lit || !ValueAnimator.areAnimatorsEnabled() } }
    // Read only by the layer, so a blink redraws nothing else.
    Box(Modifier.graphicsLayer { alpha=if(lit)1f else 0f }.size(2.dp,with(LocalDensity.current){17.sp.toDp()}*21/17).background(MaterialTheme.colorScheme.primary))
}

// The plus on its way from the field to the Save button of the form, both places in the window.
internal class Glide(val from:Offset) { var save by mutableStateOf<Rect?>(null) }
internal fun glideFrom(place:Offset)=if(ValueAnimator.areAnimatorsEnabled())Glide(place) else null

// Drawn over the form, which already works underneath. At the end it melts into Save.
@Composable
internal fun GlidingPlus(glide:Glide,done:()->Unit) {
    val way=remember(glide) { Animatable(0f) }
    val shown=remember(glide) { Animatable(1f) }
    val finish by rememberUpdatedState(done)
    LaunchedEffect(glide) {
        way.animateTo(1f,tween(240,easing=FastOutSlowInEasing))
        shown.animateTo(0f,tween(120))
        finish()
    }
    Plus(Modifier.layout { measurable,space ->
        val plus=measurable.measure(Constraints())
        layout(space.maxWidth,space.maxHeight) {
            val origin=coordinates?.positionInRoot() ?: return@layout
            // Save moves up with the keyboard, so its place is read in every frame.
            val end=glide.save?.let { Offset(it.right-plus.width-5.dp.toPx(),it.center.y-plus.height/2f) } ?: glide.from
            val at=lerp(glide.from,end,way.value)-origin
            // Long forms keep Save below the edge.
            val lowest=(space.maxHeight-plus.height-6.dp.toPx()).coerceAtLeast(0f)
            plus.placeWithLayer(at.x.roundToInt(),at.y.coerceAtMost(lowest).roundToInt()) { alpha=shown.value }
        }
    })
}
