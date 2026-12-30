// Server conflicts require a relay and are exercised separately in RepositoryJourneyTest.
package app.questhold

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.*

class QuestMovesTest {
    private val now=Instant.parse("2026-12-24T12:00:00Z")
    private val today=LocalDate.parse("2026-12-24")
    private val audience=EntryAudience(JSONObject().put("keeper","me").put("members",JSONArray(listOf("me","ann","bob").map {
        JSONObject().put("person",it).put("nickname",it).put("status","active").put("roles",JSONArray(if(it=="ann")listOf("team") else emptyList<String>()))
    })).put("roles",JSONArray().put(JSONObject().put("id","team").put("title","Team").put("priority",1))))
    private fun quest(person:String="ann",due:String="2026-12-24T18:00:00Z",state:String="active",edit:JSONObject.()->Unit={}):Entry {
        val row=JSONObject().put("id","q$person$due$state").put("state",state).put("giver","me").put("creator","me")
            .put("recipient",person).put("visibility","all").put("deadline",due).put("created","2026-12-20T12:00:00Z")
            .put("config",JSONObject()).put("data",JSONObject().put("signature","s"))
        return Entry(row.apply(edit),JSONObject().put("title","Clean"),ByteArray(1))
    }
    private fun JSONObject.alarms(vararg rules:JSONObject){getJSONObject("config").put("alarms",JSONArray(rules.toList()))}
    private fun EntryDraft.problem(quest:Entry)=check(quest,audience).moveProblem()

    @Test fun handingOverKeepsEverythingButThePerson() {
        val quest=quest { alarms(JSONObject().put("id","a").put("type","before").put("min",60)) }
        val given=quest.handedTo("bob","me")
        assertEquals("bob",given.target)
        assertEquals(quest.row.value("deadline"),given.deadline)
        assertEquals(1,given.alarms.size)
        assertNull(given.problem(quest))
        val free=quest.handedTo("","me")
        assertEquals(1,free.alarms.size)
        assertNull(free.problem(quest))
    }

    @Test fun movingKeepsTheTimeAndDropsWhatNeedsADay() {
        val quest=quest { alarms(JSONObject().put("id","b").put("type","before").put("min",60));getJSONObject("config").put("autoFail",true) }
        val later=quest.movedTo(today.plusDays(3),"me",now,ZoneOffset.UTC)
        assertEquals("2026-12-27T18:00:00Z",later.deadline)
        assertTrue(later.fail)
        assertEquals(1,later.alarms.size)
        val free=quest.movedTo(null,"me",now,ZoneOffset.UTC)
        assertEquals("",free.deadline)
        assertFalse(free.fail)
        assertTrue(free.alarms.isEmpty())
        assertNull(free.problem(quest))
    }

    @Test fun aPassedOrMissingTimeMeansTheEndOfTheDay() {
        val zone=ZoneId.of("Europe/Warsaw")
        assertEquals("2026-12-24T22:59:00Z",dueOn(today,null,now,zone))
        assertEquals("2026-12-24T22:59:00Z",dueOn(today,LocalTime.of(9,0),now,zone))
        assertEquals("2026-12-24T17:00:00Z",dueOn(today,LocalTime.of(18,0),now,zone))
        assertEquals("2026-12-25T08:00:00Z",dueOn(today.plusDays(1),LocalTime.of(9,0),now,zone))
    }

    @Test fun refusedMovesSayWhy() {
        val private=quest { put("visibility","private") }
        assertEquals(MoveProblem.PRIVATE_PERSON,private.handedTo("","me").problem(private))
        val scoped=quest { put("visibility","role").put("audience","team") }
        assertEquals(MoveProblem.ROLE,scoped.handedTo("bob","me").problem(scoped))
        assertNull(scoped.handedTo("me","me").problem(scoped))
        val locked=quest().let { it.copy(clear=null) }
        assertEquals(MoveProblem.OTHER,locked.handedTo("bob","me").problem(locked))
    }

    @Test fun peopleKeepDistinctColorsInAnyOrder() {
        val people=listOf("ann","bob","cid","dan","eve")
        val places=colorPlaces(people,5)
        assertEquals(5,places.values.toSet().size)
        assertEquals(places,colorPlaces(people.reversed(),5))
        assertTrue(colorPlaces(people+"fay",5).values.all { it in 0..4 })
    }

    @Test fun ringCountsTodayAndBadgeCountsOverdue() {
        // The board compares deadlines with the real clock, so this day must stay in the future.
        fun given(person:String="ann",due:String="2126-12-24T18:00:00Z",state:String="active",edit:JSONObject.()->Unit={})=
            quest(person,due,state=state) { put("creator","cid");edit() }
        val entries=listOf(given(),given(state="done"),given(due="2126-12-25T18:00:00Z"),given(due="2026-12-23T18:00:00Z"),
            given(due="2126-12-24T09:00:00Z") { put("overdue",true).put("overdue_at","2126-12-24T09:00:00Z") },given("bob"),given(""))
        val scene=BoardScene(false,"me",true,audience.people,audience.roles,Instant.parse("2126-12-24T12:00:00Z"),ZoneOffset.UTC,emptyMap())
        fun load(person:String,all:List<Entry> =entries)=personLoad(all,person,scene).let { listOf(it.done,it.open,it.late) }
        assertEquals(listOf(1,1,2),load("ann"))
        assertEquals(listOf(0,1,0),load("bob"))
        assertEquals(listOf(0,1,0),load(""))
        assertEquals(listOf(0,0,0),load("me"))
        // A quest you gave someone counts for them like any other.
        assertEquals(listOf(0,1,0),load("ann",listOf(quest(due="2126-12-24T18:00:00Z"))))
        val own=quest("me","2126-12-24T18:00:00Z")
        assertEquals(listOf(0,1,0),load("me",listOf(own)))
    }

    @Test fun calendarCountsFailedApartFromOverdue() {
        val scene=BoardScene(false,"me",true,audience.people,audience.roles,Instant.parse("2126-12-24T12:00:00Z"),ZoneOffset.UTC,emptyMap())
        fun count(vararg items:Entry)=dayCount(items.toList(),scene).let { listOf(it.done,it.failed,it.overdue,it.total,it.mine) }
        val past="2026-12-23T18:00:00Z"
        val ahead="2126-12-24T18:00:00Z"
        assertEquals(listOf(1,1,1,3,0),count(quest(due=past,state="done"),quest(due=past,state="failed"),quest("me",past)))
        assertEquals(listOf(1,1,0,4,1),count(quest(due=ahead,state="done"),quest(due=ahead,state="failed"),quest("me",ahead),quest("ann",ahead)))
    }

    @Test fun filtersFollowTheGiverAndTheAssignedPerson() {
        fun Entry.places()=listOf("me","ann","bob","").filter { inQuestFilter(it,"me",false) }+
            if(inQuestFilter("me","me",true))listOf("given") else emptyList()
        assertEquals(listOf("me","","given"),quest("me").places())
        assertEquals(listOf("ann","","given"),quest("ann").places())
        assertEquals(listOf("me",""),quest("").places())
        // You posted it as someone else, so it is not from you.
        val posted=quest("ann") { put("giver","bob") }
        assertEquals(listOf("ann",""),posted.places())
        // Given shows the assigned quests of the chosen giver, never the open ones.
        assertEquals(listOf("bob"),listOf("me","ann","bob").filter { posted.inQuestFilter(it,"me",true) })
        // Someone else posted it as you.
        assertEquals(listOf("ann","","given"),quest("ann") { put("creator","bob") }.places())
    }

    @Test fun restoringAnUndatedOccurrenceRecoversTheSeriesRulesAndKeepsItsOriginalHour() {
        val lead=quest {
            getJSONObject("config").put("autoFail",true)
            alarms(JSONObject().put("id","a").put("type","before").put("min",30))
        }
        val detached=quest(due="") { put("series_slot","2026-12-23T09:00:00Z") }
        val moved=detached.movedLater(today,lead,"me",now,ZoneOffset.UTC)
        assertEquals("2026-12-24T23:59:00Z",moved.draft.deadline)
        assertEquals("2026-12-24T09:00:00Z",moved.start)
        assertTrue(moved.draft.fail)
        assertEquals(30,moved.draft.alarms.single().getInt("min"))
        val tomorrow=detached.movedLater(today.plusDays(1),null,"me",now,ZoneOffset.UTC)
        assertEquals("2026-12-25T09:00:00Z",tomorrow.draft.deadline)
        assertEquals("",tomorrow.start)
        assertTrue(tomorrow.draft.alarms.isEmpty())
    }

    @Test fun aSeriesMoveKeepsLocalTimeAcrossBothClockChanges() {
        val zone=ZoneId.of("Europe/Warsaw")
        fun move(slot:String,day:String):String {
            val occurrence=quest(due="") { put("series_slot",slot) }
            val moved=occurrence.movedLater(LocalDate.parse(day),null,"me",now,zone)
            assertEquals("",moved.start)
            return moved.draft.deadline
        }
        // 09:00 locally on the Saturday and Sunday of each clock change.
        assertEquals("2027-03-28T07:00:00Z",move("2027-03-27T08:00:00Z","2027-03-28"))
        assertEquals("2027-10-31T08:00:00Z",move("2027-10-30T07:00:00Z","2027-10-31"))
    }

    @Test fun atTheExactMoveTimeOnlyThisDayFallsBackToEndOfDay() {
        val detached=quest(due="") { put("series_slot","2026-12-23T12:00:00Z") }
        val exact=detached.movedLater(today,null,"me",now,ZoneOffset.UTC)
        assertEquals("2026-12-24T23:59:00Z",exact.draft.deadline)
        assertEquals(now.toString(),exact.start)
        val earlier=detached.movedLater(today,null,"me",now.minusMillis(1),ZoneOffset.UTC)
        assertEquals(now.toString(),earlier.draft.deadline)
        assertEquals("",earlier.start)
    }
}
