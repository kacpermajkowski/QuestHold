// Multi-touch and device-specific gesture thresholds need real touch hardware.
package app.questhold

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
class BoardMonthTest {
    @get:Rule val compose=createEmptyComposeRule()

    @Test fun verticalDragsScrollAndHorizontalSwipesAndArrowsChangeMonth() {
        val scene=BoardScene(false,"",false,emptyMap(),emptyMap(),
            Instant.parse("2026-01-15T12:00:00Z"),ZoneOffset.UTC,emptyMap())
        var day by mutableStateOf(scene.today)
        val targets=DropTargets()
        val activity=Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            activity.get().setContent {
                MaterialTheme {
                    Column(Modifier.fillMaxSize()) {
                        MonthBar(scene,day,{ day=day.withDayOfMonth(1).plusMonths(it.toLong()) }){ day=scene.today }
                        UnderCalendar({
                            MonthCalendar(scene,day,{day},{null},targets,null,false,Modifier.testTag("calendar")){day=it}
                        }) {
                            Text("Quest list",Modifier.weight(1f).padding(4.dp))
                        }
                    }
                }
            }
            // The legend starts closed and stays open while the month changes.
            val legend=compose.onNodeWithContentDescription("Calendar legend")
            compose.onNodeWithText("Overdue").assertDoesNotExist()
            legend.performClick()
            compose.onNodeWithContentDescription("Next month").performClick()
            compose.onNodeWithText("Overdue").assertIsDisplayed()
            compose.onNodeWithContentDescription("Previous month").performClick()
            legend.performClick()
            compose.onNodeWithText("Overdue").assertDoesNotExist()
            compose.onNodeWithText("Today").performClick()

            val calendar=compose.onNodeWithTag("calendar")
            calendar.performTouchInput { swipeLeft() }
            compose.onNodeWithText("February").assertIsDisplayed()
            compose.onNodeWithContentDescription("Next month").performClick().performClick()
            compose.onNodeWithText("April").assertIsDisplayed()
            compose.onNodeWithContentDescription("Previous month").performClick()
            compose.onNodeWithText("March").assertIsDisplayed()
            compose.onNodeWithContentDescription("Sunday, 1 March 2026",substring=true).assertIsDisplayed()

            // March 2026 starts on a Sunday, and the days around it stay empty.
            for(other in listOf("28 February","1 April"))compose.onAllNodes(hasContentDescription(other,substring=true) and hasAnyAncestor(hasTestTag("calendar")))
                .fetchSemanticsNodes().let { nodes -> assertTrue(nodes.none { it.boundsInRoot.width>0 }) }

            val list=compose.onNodeWithText("Quest list")
            val before=list.getUnclippedBoundsInRoot().top
            calendar.performTouchInput { swipe(center,center+Offset(-width*.18f,-height*.35f),400) }
            assertTrue(list.getUnclippedBoundsInRoot().top<before)
            compose.onNodeWithText("March").assertIsDisplayed()
        } finally {
            activity.pause().stop().destroy()
        }
    }
}
