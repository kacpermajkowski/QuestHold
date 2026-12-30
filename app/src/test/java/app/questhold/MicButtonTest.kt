// Actual microphone capture needs audio hardware. The fixture supplies recording state.
package app.questhold

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
class MicButtonTest {
    @get:Rule val compose=createEmptyComposeRule()
    private val picked=mutableListOf<String>()

    private fun button(records:Boolean=true,check:(SemanticsNodeInteraction)->Unit) {
        val activity=Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            activity.get().setContent {
                MaterialTheme { Box(Modifier.padding(top=200.dp)) { MicButton(false,if(records)({ picked+="record" }) else null) { picked+="dictate" } } }
            }
            check(compose.onNodeWithContentDescription("Voice"))
        } finally { activity.pause().stop().destroy() }
    }
    private fun SemanticsNodeInteraction.slide(vararg steps:Int) {
        performTouchInput { down(center) }
        for(step in steps) {
            performTouchInput { moveBy(Offset(0f,step.dp.toPx())) }
            compose.waitForIdle()
            assertEquals(emptyList<String>(),picked)
        }
    }
    private fun choices(open:Boolean)=compose.onAllNodesWithText("Dictate",useUnmergedTree=true).assertCountEquals(if(open)1 else 0)

    @Test fun onlyThePlaceOfReleaseCounts()=button { mic ->
        mic.slide(-60,120)
        mic.performTouchInput { up() }
        compose.runOnIdle { assertEquals(listOf("record"),picked) }
        picked.clear()
        mic.slide(60,-120)
        mic.performTouchInput { up() }
        compose.runOnIdle { assertEquals(listOf("dictate"),picked) }
    }

    @Test fun releaseInTheMiddleChoosesNothing()=button { mic ->
        mic.slide(-60,60)
        choices(true)
        mic.performTouchInput { up() }
        choices(false)
        mic.performTouchInput { click() }
        choices(true)
        assertEquals(emptyList<String>(),picked)
    }

    @Test fun cancelledGestureChoosesNothing()=button { mic ->
        mic.slide(-60)
        mic.performTouchInput { cancel() }
        choices(false)
        assertEquals(emptyList<String>(),picked)
    }

    @Test fun withoutRecordingDownChoosesNothing()=button(false) { mic ->
        mic.slide(60)
        mic.performTouchInput { up() }
        choices(false)
        assertEquals(emptyList<String>(),picked)
    }
}
