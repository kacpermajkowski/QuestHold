// Server acceptance is outside this form fixture and is tested through the repository.
package app.questhold

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
class EntryEditorTest {
    @get:Rule val compose=createEmptyComposeRule()
    private val now=Instant.parse("2026-12-25T12:00:00Z")
    private val draft=EntryDraft(DraftKey("me","h"),null)
    private fun json(vararg pairs:Pair<String,Any?>)=JSONObject().also { for((k,v) in pairs)it.put(k,v) }
    private fun form(qualifiers:String="w360dp-h800dp-xhdpi",font:Float=1f,pl:Boolean=false,draft:EntryDraft=this.draft,denied:Set<String> = emptySet(),block:()->Unit) {
        RuntimeEnvironment.setQualifiers(qualifiers)
        RuntimeEnvironment.setFontScale(font)
        val group=json("id" to "h","keeper" to "me","members" to JSONArray(listOf("me" to "Kacper","ola" to "Ola","tom" to "Tom").map { (id,name) ->
            json("person" to id,"nickname" to name,"status" to "active","roles" to JSONArray(if(id=="ola")listOf("kids") else emptyList<String>())) }),
            "roles" to JSONArray(listOf(json("id" to "d","title" to "Default","priority" to 0),json("id" to "kids","title" to "Kids","priority" to 1,"color" to 0xF2C14E))))
        val audience=EntryAudience(group)
        val scene=BoardScene(pl,"me",true,audience.people,audience.roles,now,ZoneOffset.UTC,emptyMap())
        val vm=AccountModel(RuntimeEnvironment.getApplication())
        val activity=Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            activity.get().setContent { MaterialTheme(colorScheme=holdColors,typography=holdType) {
                EntryEditor(vm,group,scene,draft,null,audience,true,{ it !in denied },{},{},{ _,_ -> },{ _,_,_ -> })
            } }
            compose.waitForIdle()
            block()
        } finally { activity.pause().stop().destroy() }
    }
    private fun node(label:String)=compose.onNode((hasText(label) or hasContentDescription(label)) and hasClickAction())
    private fun tap(label:String) { node(label).performClick();compose.waitForIdle() }
    private fun wheel(label:String)=compose.onNode(hasContentDescription(label) and SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))
    private fun shown(label:String)=wheel(label).fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription)
    private fun turn(label:String,rows:Int) {
        // Slow at the end, so the wheel stops where the finger does.
        wheel(label).performTouchInput { val step=40.dp.toPx();down(center);repeat(20){moveBy(Offset(0f,-(rows*step+rows.compareTo(0)*viewConfiguration.touchSlop)/20),40)};advanceEventTime(400);moveBy(Offset.Zero);up() }
        compose.waitForIdle()
    }

    @Test fun wheelsTurnTogetherButTheHourAlone()=form {
        tap("When")
        assertEquals("",draft.deadline)
        turn("Day",7)
        assertEquals(listOf("1","Jan","2027","23","59"),listOf("Day","Month","Year","Hour","Minutes").map(::shown))
        turn("Month",-1)
        assertEquals(listOf("25","Dec","2026"),listOf("Day","Month","Year").map(::shown))
        turn("Year",1)
        turn("Hour",1)
        // The 1st had passed this December, so it returns with the next year.
        assertEquals("2027-12-01",draft.deadline.take(10))
        assertEquals("00",shown("Hour"))
        tap("Fail when late?")
        assertTrue(draft.fail)
        tap("Remove deadline")
        assertEquals("" to false,draft.deadline to draft.fail)
        // A tap on the shown value chooses it.
        wheel("Day").performTouchInput { click(center) };compose.waitForIdle()
        assertEquals("2026-12-25T18:00:00Z",draft.deadline)
    }

    @Test fun repeatSaysWhenItReturns()=form {
        tap("When");tap("Repeat?")
        compose.onNodeWithText("Does not repeat").assertExists()
        wheel("How many").performTouchInput { click(center) };compose.waitForIdle()
        assertEquals("week" to "1",draft.unit to draft.every)
        for(text in listOf("First repeat","Fri 1 Jan","Fri 8 Jan","Fri 15 Jan"))compose.onNodeWithText(text).assertExists()
        turn("Unit",1)
        assertEquals("month",draft.unit)
        tap("When it is closed")
        assertEquals("after",draft.schedule)
        compose.onNodeWithText("1 month\nafter closed").assertExists()
        compose.onNodeWithText("and so on").assertExists()
        tap("Stop repeating")
        assertEquals("",draft.unit)
        tap("Back to the deadline")
        node("Repeat?").assertExists()
    }

    @Test fun remindersGrowIntoAList()=form {
        draft.preset { setDueDay(LocalDate.parse("2027-01-01"),now.atZone(ZoneOffset.UTC)) }
        tap("Add a reminder")
        assertEquals(listOf(60),draft.alarms.map { it.optInt("min") })
        node("Hours").assertIsSelected()
        node("1 reminder").assertExists()
        compose.onNodeWithText("Fri 1 Jan, 22:59").assertExists()
        tap("Earlier")
        assertEquals(listOf(120),draft.alarms.map { it.optInt("min") })
        // The end of the slider leads into days.
        compose.onNodeWithContentDescription("Time before the deadline").performSemanticsAction(SemanticsActions.SetProgress){ it(1f) };compose.waitForIdle()
        assertEquals(listOf(1440),draft.alarms.map { it.optInt("min") })
        node("Days").assertIsSelected()
        for(span in listOf("Hours","Minutes")){ tap("Add a reminder");tap(span);tap("Hide choices") }
        assertEquals(setOf(1440,60,10),draft.alarms.map { it.optInt("min") }.toSet())
        tap("3 reminders")
        compose.onNodeWithText("Due Fri 1 Jan, 23:59").assertExists()
        tap("Remove: 1 hour before")
        tap("Hide choices")
        node("2 reminders").assertExists()
        compose.onNodeWithText("1 day, 10 min before").assertExists()
    }

    @Test fun aRoleLimitsWhoCanBeChosen()=form {
        tap("Seen by: Everyone");tap("Role")
        assertTrue(compose.onAllNodesWithText("Default").fetchSemanticsNodes().isEmpty())
        tap("Kids")
        assertEquals("role" to "kids",draft.visibility to draft.role)
        tap("Who: Anyone")
        node("Ola").assertExists()
        assertTrue(compose.onAllNodesWithText("Tom").fetchSemanticsNodes().isEmpty())
        tap("You can only pick people from")
        tap("Private")
        assertEquals("private",draft.visibility)
        // The choices stayed open with all the people back.
        tap("Tom")
        assertEquals("tom",draft.target)
    }

    @Test fun aPrivateQuestShowsWhoElseSeesIt()=form {
        compose.runOnIdle { draft.visibility="private";draft.target="ola" }
        tap("Seen by: You and Ola")
        node("You and Ola").assertIsSelected()
        tap("You and Ola")
        compose.runOnIdle { draft.target="tom" }
        node("Seen by: You and Tom").assertExists()
        compose.runOnIdle { draft.target="me" }
        node("Seen by: Private").assertExists()
    }

    @Test fun saveSaysWhatIsMissingAndLeadsThere()=form {
        tap("Needs a name")
        assertTrue(draft.tried)
        compose.onNodeWithContentDescription("Title").assertIsFocused().performTextInput("Clean")
        node("Save").assertExists()
        compose.runOnIdle { draft.visibility="private" }
        tap("A private quest needs a person")
        tap("Ola")
        compose.runOnIdle { draft.alarms=listOf(json("id" to "a","type" to "before","min" to 60)) }
        tap("A reminder needs a deadline")
        wheel("Day").assertExists()
    }

    @Test fun missingRightsHideTheirChoices()=form(denied=setOf("visibility","giver","repeat","notify")) {
        for(text in listOf("Seen by","Posting as","Add a reminder"))assertTrue(text,compose.onAllNodesWithText(text).fetchSemanticsNodes().isEmpty())
        tap("When")
        assertTrue(compose.onAllNodesWithText("Repeat?").fetchSemanticsNodes().isEmpty())
    }

    @Test fun everyTrayFitsNarrowScreensAndLargeText() {
        for((size,font) in listOf("w320dp-h640dp-xhdpi" to 1f,"w320dp-h640dp-xhdpi" to 2f,"w360dp-h800dp-xhdpi" to 1f)) {
            val full=EntryDraft(DraftKey("me","h"),null).apply {
                title="Wynieść śmieci";target="ola"
                setDueDay(LocalDate.parse("2028-09-30"),now.atZone(ZoneOffset.UTC));setRepeat("month",11,now.atZone(ZoneOffset.UTC));fail=true
                for(min in listOf(1440,60,10)){ reminding=null;putReminder(min,now.atZone(ZoneOffset.UTC)) }
            }
            form(size,font,true,full) {
                val wide=compose.onRoot().getUnclippedBoundsInRoot().right
                for((tray,view) in listOf("who" to 0,"when" to 0,"repeat" to 0,"remind" to 0,"remind" to 1)) {
                    compose.runOnIdle { full.remindView=RemindView.values()[view];full.reminding=if(view==1)full.alarms.first() else null;full.tray=tray }
                    compose.waitForIdle()
                    for(item in compose.onAllNodes(hasClickAction()).fetchSemanticsNodes()) {
                        val place=item.boundsInRoot
                        assertTrue("$size $font $tray $place: ${item.config.getOrNull(SemanticsProperties.ContentDescription)} ${item.config.getOrNull(SemanticsProperties.Text)}",
                            place.width==0f || place.left>=0 && place.right<=wide.value*2+1 && place.width>=20)
                    }
                }
            }
        }
    }
}
