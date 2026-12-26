package app.questhold

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Decides whether a drag may refresh. Only a drag that nothing else used can: once anything scrolls under the finger,
// that finger can no longer refresh, also after the content reaches its top.
internal class PullRule(val limit:Float) {
    var pulled by mutableFloatStateOf(0f)
        private set
    var refreshing by mutableStateOf(false)
        private set
    var enabled=true
        set(value) { field=value;if(!value)stop() }
    // Forms open inside the content.
    var pauses=0
        set(value) { field=value;if(value>0)stop() }
    private var free=false
    // The speed of a finger that pulled must not scroll the content afterwards.
    private var spent=false
    private fun stop() { free=false;pulled=0f }
    fun press() {
        pulled=0f
        spent=false
        free=enabled && pauses==0 && !refreshing
    }
    // Before the content scrolls: going back up first takes the pull back. Returns what it used.
    fun before(by:Float):Float {
        if(pulled<=0f || by>=0f)return 0f
        val used=by.coerceAtLeast(-pulled)
        pulled+=used
        return used
    }
    // After the content scrolled by "used" and left "rest".
    fun after(used:Float,rest:Float):Float {
        if(used!=0f)stop()
        if(!free || rest<=0f)return 0f
        pulled+=rest
        spent=true
        return rest
    }
    // True when a refresh starts.
    fun lift():Boolean {
        val go=free && pulled>=limit
        stop()
        if(go)refreshing=true
        return go
    }
    fun swallows()=spent.also { spent=false }
    fun done() { refreshing=false }
}

private val LocalPull=staticCompositionLocalOf<PullRule?> { null }

// No refresh while the caller, such as an open form, is on screen.
@Composable
internal fun PausePull() {
    val rule=LocalPull.current ?: return
    DisposableEffect(rule) { rule.pauses++;onDispose { rule.pauses-- } }
}

// Swipe down at the top of the content to refresh. The content must scroll vertically and fill the area, also when it is short.
// The sign stays until "refresh" returns, so it must also return after a failure.
@Composable
internal fun PullToRefresh(pl:Boolean,refresh:suspend ()->Unit,modifier:Modifier=Modifier.fillMaxSize(),enabled:Boolean=true,content:@Composable BoxScope.()->Unit) {
    val density=LocalDensity.current
    val rule=remember(density) { PullRule(with(density) { 120.dp.toPx() }) }
    SideEffect { if(rule.enabled!=enabled)rule.enabled=enabled }
    val run by rememberUpdatedState(refresh)
    val scope=rememberCoroutineScope()
    val scroll=remember(rule) { object:NestedScrollConnection {
        override fun onPreScroll(available:Offset,source:NestedScrollSource)=
            if(source==NestedScrollSource.UserInput)Offset(0f,rule.before(available.y)) else Offset.Zero
        override fun onPostScroll(consumed:Offset,available:Offset,source:NestedScrollSource)=
            if(source==NestedScrollSource.UserInput)Offset(0f,rule.after(consumed.y,available.y)) else Offset.Zero
        override suspend fun onPreFling(available:Velocity)=if(rule.swallows())available else Velocity.Zero
    } }
    Box(modifier.clipToBounds().pointerInput(rule) {
        awaitEachGesture {
            awaitFirstDown(false,PointerEventPass.Initial)
            rule.press()
            do { val event=awaitPointerEvent(PointerEventPass.Initial) } while(event.changes.any { it.pressed })
            // An answer that comes at once would only flash.
            if(rule.lift())scope.launch { try { coroutineScope { launch { delay(600) };run() } } finally { rule.done() } }
        }
    }.nestedScroll(scroll)) {
        CompositionLocalProvider(LocalPull provides rule) { content() }
        PullSign(rule,pl,Modifier.align(Alignment.TopCenter))
    }
}

@Composable
private fun PullSign(rule:PullRule,pl:Boolean,modifier:Modifier) {
    val c=MaterialTheme.colorScheme
    val view=LocalView.current
    val part=rule.pulled/rule.limit
    val ready=part>=1f
    LaunchedEffect(ready) { if(ready)view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }
    // Past the point where letting go refreshes, it follows the finger only a little.
    val aim=if(rule.refreshing)1f else if(ready)(1f+(part-1f)*.25f).coerceAtMost(1.4f) else part
    val shown by animateFloatAsState(aim,if(rule.pulled>0f)snap() else spring(stiffness=Spring.StiffnessMediumLow),label="pull")
    if(shown<=0f)return
    val turn=if(!rule.refreshing)null else rememberInfiniteTransition(label="refresh")
        .animateFloat(0f,360f,infiniteRepeatable(tween(900,easing=LinearEasing)),label="turn")
    val ink=if(ready || rule.refreshing)c.primary else c.primary.copy(alpha=.55f)
    Box(modifier.graphicsLayer { translationY=-48.dp.toPx()+60.dp.toPx()*shown }.shadow(6.dp,CircleShape)
        .clearAndSetSemantics {
            if(rule.refreshing) { contentDescription=if(pl)"Odświeżanie" else "Refreshing";liveRegion=LiveRegionMode.Polite }
        }) {
        Disc(44,c.raised) {
            Box(Modifier.size(22.dp).drawBehind {
                drawArc(ink,-90f+(turn?.value ?: (90f*shown)),280f*shown.coerceIn(0f,1f),false,Offset.Zero,Size(size.width,size.height),style=Stroke(3.dp.toPx(),cap=StrokeCap.Round))
            })
        }
    }
}
