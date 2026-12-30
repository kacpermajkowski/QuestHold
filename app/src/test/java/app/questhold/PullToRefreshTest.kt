// Live refresh latency is simulated to make drag and completion timing reproducible.
package app.questhold

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
class PullToRefreshTest {
    @get:Rule val compose=createEmptyComposeRule()

    @Test fun onlyADragThatNothingElseUsedRefreshes() {
        val rule=PullRule(100f)
        // Without a finger, such as with a mouse wheel.
        assertEquals(0f,rule.after(0f,200f));assertFalse(rule.lift())
        rule.press();rule.after(0f,99f);assertFalse(rule.lift())
        // The list scrolled to its top first, so the rest of the same drag does nothing.
        rule.press();rule.after(30f,0f);assertEquals(0f,rule.after(0f,200f));assertFalse(rule.lift())
        // Going back up takes the pull back before the list scrolls.
        rule.press();rule.after(0f,150f);assertEquals(-100f,rule.before(-100f));assertFalse(rule.lift())
        // A quest move or a form that starts under the finger ends the pull.
        rule.press();rule.after(0f,150f);rule.enabled=false;assertFalse(rule.lift())
        rule.press();rule.after(0f,150f);assertFalse(rule.lift())
        rule.enabled=true
        rule.pauses++;rule.press();rule.after(0f,150f);assertFalse(rule.lift());rule.pauses--
        rule.press();assertEquals(150f,rule.after(0f,150f));assertTrue(rule.lift())
        assertTrue(rule.refreshing)
        // One refresh at a time.
        rule.press();rule.after(0f,150f);assertFalse(rule.lift())
        rule.done();assertFalse(rule.refreshing)
    }

    private fun screen(content:@Composable (suspend ()->Unit)->Unit,refresh:suspend ()->Unit,test:()->Unit) {
        val activity=Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            activity.get().setContent { MaterialTheme { content(refresh) } }
            compose.waitForIdle()
            test()
        } finally { activity.pause().stop().destroy() }
    }
    private fun pull(tag:String)=compose.onNodeWithTag(tag).performTouchInput { swipe(Offset(centerX,10f),Offset(centerX,10f+220.dp.toPx()),300) }

    @Test fun aListRefreshesFromItsTopAndTheSignWaitsForTheAnswer() {
        var count=0
        val answer=CompletableDeferred<Unit>()
        val state=LazyListState()
        var rows by mutableIntStateOf(60)
        screen({ refresh -> PullToRefresh(false,refresh) {
            LazyColumn(Modifier.fillMaxSize().testTag("list"),state) { items(rows) { Text("Row $it",Modifier.height(48.dp)) } }
        } },{ count++;answer.await() }) {
            val list=compose.onNodeWithTag("list")
            // A drag from a scrolled place reaches the top and goes on.
            compose.runOnIdle { state.dispatchRawDelta(100f) }
            pull("list")
            compose.runOnIdle { assertEquals(0,state.firstVisibleItemScrollOffset+state.firstVisibleItemIndex);assertEquals(0,count) }
            // A fling that reaches the top.
            compose.runOnIdle { state.dispatchRawDelta(1500f) }
            list.performTouchInput { swipe(Offset(centerX,10f),Offset(centerX,10f+150.dp.toPx()),40) }
            compose.runOnIdle { assertEquals(0,state.firstVisibleItemIndex);assertEquals(0,count) }
            list.performTouchInput { swipeLeft() }
            compose.runOnIdle { assertEquals(0,count) }
            // An empty list can be pulled too.
            rows=0
            pull("list")
            compose.runOnIdle { assertEquals(1,count) }
            compose.mainClock.advanceTimeBy(5000)
            compose.onNodeWithContentDescription("Refreshing").assertExists()
            answer.complete(Unit)
            compose.mainClock.advanceTimeBy(2000)
            compose.onNodeWithContentDescription("Refreshing").assertDoesNotExist()
        }
    }

    @Test fun theCalendarComesBackBeforeARefresh() {
        var count=0
        screen({ refresh -> PullToRefresh(false,refresh) { UnderCalendar({ Box(Modifier.fillMaxWidth().height(150.dp).testTag("calendar")) }) {
            LazyColumn(Modifier.fillMaxSize().testTag("list")) { items(3) { Text("Row $it",Modifier.height(48.dp)) } }
        } } },{ count++ }) {
            val list=compose.onNodeWithTag("list")
            val top=list.getUnclippedBoundsInRoot().top
            list.performTouchInput { swipe(Offset(centerX,200.dp.toPx()),Offset(centerX,10f),600) }
            assertTrue(list.getUnclippedBoundsInRoot().top<top)
            pull("list")
            assertEquals(top,list.getUnclippedBoundsInRoot().top)
            assertEquals(0,count)
            pull("list")
            compose.runOnIdle { assertEquals(1,count) }
            compose.mainClock.advanceTimeBy(2000)
            pull("calendar")
            compose.runOnIdle { assertEquals(2,count) }
        }
    }
}
