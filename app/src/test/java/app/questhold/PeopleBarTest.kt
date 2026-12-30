// Contact photos and font rendering require a UI. These checks use tile positions and labels.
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

    private fun scene(pl:Boolean)=BoardScene(pl,"me",false,mapOf("me" to "Kacper","ola" to "Ola"),emptyMap(),Instant.parse("2026-01-15T12:00:00Z"),ZoneOffset.UTC,emptyMap())

    @Test fun everyTileSaysWhatItStandsFor() {
        fun all(pl:Boolean)=BarUse.values().flatMap { use -> listOf("me","ola","").filter { it.isNotEmpty() || use!=BarUse.FROM }
            .map { id -> scene(pl).barLabel(id,use).run { "$word / $name / $spoken" } } }
        assertEquals(listOf(
            "For / You / Show quests for you","For / Ola / Show quests for Ola","For / Everyone / Show quests for everyone",
            "From / You / Show quests from you","From / Ola / Show quests from Ola",
            "For / You / Give to you","For / Ola / Give to Ola","For / Anyone / Give to anyone"),all(false))
        assertEquals(listOf(
            "Dla / Ciebie / Pokaż zadania dla Ciebie","Dla / Ola / Pokaż zadania dla: Ola","Dla / Wszystkich / Pokaż zadania dla wszystkich",
            "Od / Ciebie / Pokaż zadania od Ciebie","Od / Ola / Pokaż zadania od: Ola",
            "Dla / Ciebie / Przekaż sobie","Dla / Ola / Przekaż: Ola","Dla / Kogokolwiek / Przekaż komukolwiek"),all(true))
        assertEquals(listOf("New quest for you","New quest for Ola","New quest for anyone"),listOf("me","ola","").map(scene(false)::newQuestLabel))
        assertEquals(listOf("Nowe zadanie dla Ciebie","Nowe zadanie dla: Ola","Nowe zadanie dla kogokolwiek"),listOf("me","ola","").map(scene(true)::newQuestLabel))
    }

    // When the tile under a dragged quest closes and the next one opens, the finger must still be on the next one.
    @Test fun openTilesDifferByLessThanATileWhileDragging() {
        for(font in listOf(1f,2f)) {
            org.robolectric.RuntimeEnvironment.setFontScale(font)
            val scene=BoardScene(true,"me",false,mapOf("me" to "Kacper","ola" to "Ola","al" to "Aleksandra Wiśniewska-Nowakowska"),emptyMap(),Instant.parse("2026-01-15T12:00:00Z"),ZoneOffset.UTC,emptyMap())
            val quest=Entry(org.json.JSONObject().put("id","q").put("state","active").put("giver","me").put("config",org.json.JSONObject()),org.json.JSONObject().put("title","Milk"),null)
            var over by mutableStateOf<String?>(null)
            val targets=DropTargets()
            val activity=Robolectric.buildActivity(ComponentActivity::class.java).setup()
            try {
                activity.get().setContent { MaterialTheme { PeopleBar(scene,emptyList(),"me",true,quest,over,rememberScrollState(),targets) {} } }
                fun width(id:String):Float {
                    compose.waitForIdle()
                    return compose.onNodeWithContentDescription(scene.barLabel(id,BarUse.MOVE).spoken).getUnclippedBoundsInRoot().let { (it.right-it.left).value }
                }
                val ids=listOf("","me","ola","al")
                val closed=width("")
                val open=ids.map { over="p:$it";width(it) }
                assertTrue("$open beside $closed",open.max()-open.min()<closed && open.min()>closed)
            } finally { activity.pause().stop().destroy() }
        }
    }

    // Everyone gives way to the person bit by bit, and comes back the same way.
    @Test fun selectionGlidesFromEveryoneToThePersonAndBack() {
        val scene=scene(false)
        var everyone by mutableStateOf(true)
        val targets=DropTargets()
        val activity=Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            activity.get().setContent { MaterialTheme { PeopleBar(scene,emptyList(),if(everyone)"" else "me",everyone,null,null,rememberScrollState(),targets) {} } }
            fun you()=compose.onNodeWithContentDescription(if(everyone)"Show quests for you" else "Show quests from you").getUnclippedBoundsInRoot()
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
