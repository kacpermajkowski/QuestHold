package app.questhold

import android.animation.ValueAnimator
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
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
    private fun show(content:@Composable ()->Unit,check:()->Unit) {
        val activity=Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            activity.get().setContent { MaterialTheme { content() } }
            check()
        } finally { activity.pause().stop().destroy() }
    }

    // The caret blinks without end, which must not keep the screen from becoming idle.
    @Test fun tapGivesThePlaceOfThePlusOnTheLeft() {
        var from:Offset?=null
        show({ AddField("What needs doing?","New quest for you",Modifier.fillMaxWidth()){from=it} }) {
            compose.waitForIdle()
            compose.mainClock.advanceTimeBy(5000)
            compose.onNodeWithContentDescription("New quest for you").performClick()
            compose.runOnIdle { assertTrue("$from",from!!.x>0 && from!!.x<20) }
        }
    }

    @Test fun plusFinishesItsWayAndLeaves() {
        var glide by mutableStateOf<Glide?>(Glide(Offset(6f,300f)).apply { save=Rect(16f,200f,300f,254f) })
        compose.mainClock.autoAdvance=false
        show({ Box(Modifier.size(320.dp,400.dp)) { glide?.let { GlidingPlus(it){glide=null} } } }) {
            compose.mainClock.advanceTimeBy(100)
            assertNotNull(glide)
            compose.mainClock.advanceTimeBy(500)
            assertNull(glide)
        }
    }

    @Test fun nothingGlidesWithoutSystemAnimations() {
        val scale=ValueAnimator::class.java.getMethod("setDurationScale",Float::class.javaPrimitiveType)
        try {
            scale.invoke(null,0f)
            assertNull(glideFrom(Offset.Zero))
        } finally { scale.invoke(null,1f) }
        assertNotNull(glideFrom(Offset.Zero))
    }
}
