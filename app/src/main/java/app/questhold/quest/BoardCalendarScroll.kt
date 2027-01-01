package app.questhold

import androidx.compose.animation.core.*
import androidx.compose.animation.rememberSplineBasedDecay
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.*
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

// Scrolls the calendar and the quests under it as one content. Up, the calendar leaves first. Down, it comes back last.
internal class UnderScroll(private val decay:DecayAnimationSpec<Float>,private val slowest:Float):NestedScrollConnection {
    var height by mutableIntStateOf(0)
    var shift by mutableFloatStateOf(0f)
        private set
    // The quests on screen.
    var list:ScrollableState?=null
    // A finger on the calendar also scrolls the quests.
    val calendar=ScrollableState { by -> both(by) { list?.dispatchRawDelta(it) ?: 0f } }

    private fun move(by:Float):Float {
        val top=-height.toFloat()
        val before=shift.coerceIn(top,0f)
        shift=(before+by).coerceIn(top,0f)
        return shift-before
    }
    // Lists count forward, so against the finger.
    private fun both(by:Float,quests:(Float)->Float):Float {
        if(by<0) { val used=move(by);return if(used==by)used else used-quests(used-by) }
        val used=-quests(-by)
        return if(used==by)used else used+move(by-used)
    }
    override fun onPreScroll(available:Offset,source:NestedScrollSource)=if(available.y<0)Offset(0f,move(available.y)) else Offset.Zero
    override fun onPostScroll(consumed:Offset,available:Offset,source:NestedScrollSource)=if(available.y>0)Offset(0f,move(available.y)) else Offset.Zero
    // A list ends its own fling as soon as it cannot scroll itself, so the glide of both runs here.
    // A finger that rested before letting go has no speed left, and one that barely moved must not slide either.
    override suspend fun onPreFling(available:Velocity):Velocity {
        if(available.y==0f)return Velocity.Zero
        if(abs(available.y)<slowest)return Velocity(0f,available.y)
        var left=available.y
        suspend fun glide(quests:(Float)->Float) {
            var last=0f
            AnimationState(0f,available.y).animateDecay(decay) {
                val by=value-last
                last=value
                left=velocity
                if(abs(by-both(by,quests))>.5f)cancelAnimation()
            }
        }
        // Both count as scrolling, so a touch on either stops the glide. It also runs with system animations off, as in every list.
        withContext(FullMotion) { calendar.scroll {
            val quests=list
            if(quests==null)glide { 0f } else quests.scroll { glide(::scrollBy) }
        } }
        // The rest stretches the edge of the list.
        return Velocity(0f,available.y-left)
    }
}

private object FullMotion:MotionDurationScale { override val scaleFactor=1f }

// The calendar leaves the screen while the quests under it scroll. The list gives its state to UnderScroll.
@Composable
internal fun UnderCalendar(calendar:@Composable ()->Unit,list:@Composable ColumnScope.(UnderScroll)->Unit) {
    val decay=rememberSplineBasedDecay<Float>()
    val context=LocalContext.current
    val scroll=remember(decay) { UnderScroll(decay,android.view.ViewConfiguration.get(context).scaledMinimumFlingVelocity.toFloat()) }
    Column(Modifier.fillMaxSize().nestedScroll(scroll)) {
        Box(Modifier.scrollable(scroll.calendar,Orientation.Vertical).clipToBounds().layout { measurable,limits ->
            // With an open legend the calendar can be higher than the screen, and then it scrolls.
            val content=measurable.measure(limits.copy(maxHeight=Constraints.Infinity))
            scroll.height=content.height
            val top=scroll.shift.roundToInt().coerceAtLeast(-content.height)
            layout(content.width,(content.height+top).coerceAtMost(limits.maxHeight)){content.place(0,top)}
        }){calendar()}
        list(scroll)
    }
}
