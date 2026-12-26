package app.questhold

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import org.junit.Assert.*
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
class PeopleBarTest {
    @get:Rule val compose=createEmptyComposeRule()

    // Everyone gives way to the person bit by bit, and comes back the same way.
    @Test fun selectionGlidesFromEveryoneToThePersonAndBack() {
        val scene=BoardScene(false,"me",false,mapOf("me" to "Kacper","ola" to "Ola"),emptyMap(),Instant.parse("2026-01-15T12:00:00Z"),ZoneOffset.UTC,emptyMap())
        var everyone by mutableStateOf(true)
        val targets=DropTargets()
        val activity=Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            activity.get().setContent { MaterialTheme { PeopleBar(scene,emptyList(),if(everyone)"" else "me",everyone,null,null,rememberScrollState(),targets) {} } }
            fun you()=compose.onNodeWithContentDescription("Show: You").getUnclippedBoundsInRoot()
            compose.waitForIdle()
            val before=you()
            compose.mainClock.autoAdvance=false
            fun places(on:Boolean):List<androidx.compose.ui.unit.DpRect> {
                everyone=on
                androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
                return List(24) { compose.mainClock.advanceTimeByFrame();you() }
            }
            val there=places(false)
            val back=places(true)
            assertTrue(there.last().left<before.left && there.last().right-there.last().left>before.right-before.left)
            assertEquals(before,back.last())
            for(way in listOf(there,back)) {
                assertTrue(way.map { it.left }.distinct().size>5)
                assertTrue(way.map { it.right-it.left }.distinct().size>5)
                val steps=way.zipWithNext { a,b -> kotlin.math.abs((a.left-b.left).value) }
                assertTrue("jump of ${steps.max()}",steps.max()<20f)
            }
        } finally { compose.mainClock.autoAdvance=true;activity.pause().stop().destroy() }
    }
}
