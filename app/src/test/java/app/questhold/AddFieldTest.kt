// System keyboard animations depend on the installed IME and are outside the Compose test clock.
package app.questhold

import android.animation.ValueAnimator
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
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
class AddFieldTest {
    @get:Rule val compose=createEmptyComposeRule()
    private var text by mutableStateOf("")
    private var enabled by mutableStateOf(true)
    private val opened=mutableListOf<String>()
    // As on a phone. Without touch, clearing the focus gives it back to the first field.
    @org.junit.Before fun touch()=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
    private fun show(check:(ComponentActivity)->Unit) {
        val activity=Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            activity.get().setContent { MaterialTheme { Column(Modifier.width(320.dp)) {
                Box(Modifier.size(320.dp,100.dp).endsTyping())
                AddField(text,"What needs doing?","New quest","Open the form",Modifier.fillMaxWidth(),enabled,{text=it}){opened+=text}
            } } }
            // The caret blinks without end, which must not keep the screen from becoming idle.
            compose.waitForIdle()
            check(activity.get())
        } finally { activity.pause().stop().destroy() }
    }
    private val field get()=compose.onNodeWithContentDescription("New quest")
    private val plus get()=compose.onNodeWithContentDescription("Open the form")

    @Test fun tapOnlyStartsTyping()=show {
        plus.assertLeftPositionInRootIsEqualTo(0.dp)
        field.performTouchInput { click(Offset(90.dp.toPx(),centerY)) }
        field.assertIsFocused()
        assertTrue(opened.isEmpty())
        plus.assertLeftPositionInRootIsEqualTo((320-68).dp)
    }

    @Test fun plusOnTheLeftOpensAtOnceAndStays()=show {
        plus.performClick()
        enabled=false
        compose.waitForIdle()
        plus.assertIsNotEnabled().performClick()
        assertEquals(listOf(""),opened)
        field.assertIsNotFocused()
        plus.assertLeftPositionInRootIsEqualTo(0.dp)
    }

    @Test fun plusOnTheRightOpensWithTheText()=show {
        field.performClick()
        plus.performClick()
        field.performTextInput("Buy\nmilk")
        plus.performClick()
        field.performImeAction()
        assertEquals(listOf("","Buy milk","Buy milk"),opened)
        enabled=false
        compose.waitForIdle()
        plus.performClick()
        field.performImeAction()
        assertEquals(3,opened.size)
    }

    @Test fun backAndTapsElsewhereEndTyping()=show { activity ->
        field.performClick()
        compose.waitForIdle()
        activity.runOnUiThread { activity.onBackPressedDispatcher.onBackPressed() }
        field.assertIsNotFocused()
        plus.assertLeftPositionInRootIsEqualTo(0.dp)
        field.performTextInput("x".repeat(150))
        assertEquals(100,text.length)
        field.assertIsFocused()
        compose.onRoot().performTouchInput { click(Offset(20f,20f)) }
        field.assertIsNotFocused()
        plus.assertExists()
        assertFalse(activity.isFinishing)
    }

    @Test fun nothingGlidesWithoutSystemAnimations() {
        val scale=ValueAnimator::class.java.getMethod("setDurationScale",Float::class.javaPrimitiveType)
        fun way(frames:Int):Float {
            var left=0f
            show {
                compose.mainClock.autoAdvance=false
                field.performClick()
                repeat(frames) { compose.mainClock.advanceTimeByFrame() }
                left=plus.fetchSemanticsNode().positionInRoot.x
                compose.mainClock.autoAdvance=true
            }
            return left
        }
        val end=way(60)
        assertTrue(way(5)<end)
        try {
            scale.invoke(null,0f)
            assertEquals(end,way(5))
        } finally { scale.invoke(null,1f) }
    }
}
