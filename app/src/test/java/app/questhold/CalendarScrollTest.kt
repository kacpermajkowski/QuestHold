// Refresh network failures are outside this scroll fixture, which uses a local list.
package app.questhold

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
class CalendarScrollTest {
    @get:Rule val compose=createEmptyComposeRule()
    private val state=LazyListState()
    private var refreshes=0

    private fun screen(rows:Int,test:()->Unit) {
        val activity=Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            activity.get().setContent { MaterialTheme { PullToRefresh(false,{ refreshes++ },Modifier.fillMaxSize().testTag("board")) {
                UnderCalendar({ Box(Modifier.fillMaxWidth().height(250.dp).testTag("calendar")) }) {
                    it.list=state
                    LazyColumn(Modifier.fillMaxSize().testTag("list"),state) { items(rows) { row -> Text("Row $row",Modifier.height(48.dp)) } }
                }
            } } }
            compose.waitForIdle()
            test()
        } finally { activity.pause().stop().destroy() }
    }
    private fun top()=compose.onNodeWithTag("list").getUnclippedBoundsInRoot().top.value
    private fun scrolled()=state.firstVisibleItemIndex*1000+state.firstVisibleItemScrollOffset
    // Moves by dp from a place on the board, at an even speed, and rests before letting go.
    private fun drag(from:Float,by:Float,millis:Long,rest:Long=0) {
        compose.onNodeWithTag("board").performTouchInput {
            down(Offset(centerX,from.dp.toPx()))
            val steps=(millis/8).toInt()
            repeat(steps) { moveBy(Offset(0f,by.dp.toPx()/steps),8) }
            if(rest>0)advanceEventTime(rest)
            up()
        }
        compose.waitForIdle()
    }

    @Test fun aFlingOnTheCalendarGoesOnIntoTheQuests()=screen(60) {
        drag(200f,-120f,64)
        assertEquals(0f,top(),1f)
        assertTrue(scrolled()>0)
    }

    @Test fun aFlingOnFewQuestsTakesTheCalendarAwayAndBack()=screen(2) {
        drag(300f,-100f,64)
        assertEquals(0f,top(),1f)
        drag(100f,100f,64)
        assertEquals(250f,top(),1f)
        assertEquals(0,refreshes)
    }

    @Test fun aFlingBackToTheTopBringsTheCalendarWithoutARefresh()=screen(60) {
        drag(300f,-120f,64)
        assertEquals(0f,top(),1f)
        assertTrue(scrolled()>0)
        drag(100f,250f,48)
        assertEquals(250f,top(),1f)
        assertEquals(0,scrolled())
        assertEquals(0,refreshes)
    }

    @Test fun aTouchStopsTheGlide()=screen(60) {
        compose.mainClock.autoAdvance=false
        compose.onNodeWithTag("board").performTouchInput {
            down(Offset(centerX,300.dp.toPx()))
            repeat(8) { moveBy(Offset(0f,-15.dp.toPx()),8) }
            up()
        }
        compose.mainClock.advanceTimeBy(300)
        val moving=scrolled()
        compose.mainClock.advanceTimeBy(50)
        assertTrue(scrolled()>moving)
        compose.onNodeWithTag("board").performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(50)
        val held=scrolled()
        compose.mainClock.advanceTimeBy(500)
        assertEquals(held,scrolled())
        compose.onNodeWithTag("board").performTouchInput { up() }
        compose.mainClock.autoAdvance=true
    }

    @Test fun aFingerThatStopsBeforeLettingGoLeavesItInPlace()=screen(60) {
        drag(300f,-100f,64,120)
        // The first part of the way only starts the scroll.
        assertTrue(top() in 145f..175f)
        drag(100f,60f,64,120)
        assertTrue(top() in 185f..235f)
    }

    @Test fun oneDragGoesFromTheCalendarIntoTheQuests()=screen(60) {
        drag(240f,-235f,400,120)
        drag(5f,-4f,40,120)
        val before=top()
        assertTrue(before in 10f..40f)
        drag(300f,-100f,300,120)
        assertEquals(0f,top(),1f)
        assertTrue(scrolled()>0)
    }
}
