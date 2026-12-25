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
    private fun quest(person:String="ann",due:String="2026-12-24T18:00:00Z",penalty:String="",state:String="active",edit:JSONObject.()->Unit={}):Entry {
        val row=JSONObject().put("id","q$person$due$state").put("kind","quest").put("state",state).put("giver","me").put("creator","me")
            .put("recipient",person).put("visibility","all").put("deadline",due).put("created","2026-12-20T12:00:00Z")
            .put("config",JSONObject().put("penalty",penalty.isNotEmpty())).put("data",JSONObject().put("signature","s"))
        return Entry(row.apply(edit),JSONObject().put("title","Clean").put("penalty",penalty),ByteArray(1))
    }
    private fun JSONObject.overdue()=put("overdue",true).put("overdue_at","2026-12-23T18:00:00Z")
    private fun JSONObject.alarms(vararg rules:JSONObject){getJSONObject("config").put("alarms",JSONArray(rules.toList()))}
    private fun EntryDraft.problem(quest:Entry)=check(quest,"me",audience).moveProblem()

    @Test fun handingOverKeepsEverythingButThePerson() {
        val quest=quest(penalty="Dishes") { alarms(JSONObject().put("id","a").put("type","cycle").put("only",true)) }
        val given=quest.handedTo("bob","me")
        assertEquals("bob",given.target)
        assertEquals(quest.row.value("deadline"),given.deadline)
        assertEquals("Dishes",given.penalty)
        assertEquals(1,given.alarms.size)
        assertNull(given.problem(quest))
        val free=quest.handedTo("","me")
        assertTrue(free.alarms.isEmpty())
        assertEquals(MoveProblem.PENALTY_PERSON,free.problem(quest))
    }

    @Test fun movingKeepsTheTimeAndDropsWhatNeedsADay() {
        val quest=quest { alarms(JSONObject().put("id","b").put("type","before"),JSONObject().put("id","c").put("type","cycle"));getJSONObject("config").put("autoFail",true) }
        val later=quest.movedTo(today.plusDays(3),"me",now,ZoneOffset.UTC)
        assertEquals("2026-12-27T18:00:00Z",later.deadline)
        assertTrue(later.fail)
        assertEquals(2,later.alarms.size)
        val free=quest.movedTo(null,"me",now,ZoneOffset.UTC)
        assertEquals("",free.deadline)
        assertFalse(free.fail)
        assertEquals(listOf("c"),free.alarms.map { it.value("id") })
        assertNull(free.problem(quest))
        val risky=quest(penalty="Dishes")
        assertEquals(MoveProblem.PENALTY_DAY,risky.movedTo(null,"me",now,ZoneOffset.UTC).problem(risky))
    }

    @Test fun aPassedOrMissingTimeMeansTheEndOfTheDay() {
        val zone=ZoneId.of("Europe/Warsaw")
        assertEquals("2026-12-24T22:59:00Z",dueOn(today,null,now,zone))
        assertEquals("2026-12-24T22:59:00Z",dueOn(today,LocalTime.of(9,0),now,zone))
        assertEquals("2026-12-24T17:00:00Z",dueOn(today,LocalTime.of(18,0),now,zone))
        assertEquals("2026-12-25T08:00:00Z",dueOn(today.plusDays(1),LocalTime.of(9,0),now,zone))
    }

    @Test fun aGivenPenaltyStaysOnlyForALaterRepetition() {
        fun missed(edit:JSONObject.()->Unit={}):Entry=quest(due="2026-12-23T18:00:00Z",penalty="Dishes") { overdue();edit() }
        val once=missed()
        val weekly=missed { getJSONObject("config").put("unit","week").put("every","1").put("schedule","fixed") }
        val renewed=missed { getJSONObject("config").put("unit","week").put("every","1").put("schedule","fixed");put("renewed",true) }
        assertEquals("",once.handedTo("bob","me").penalty)
        assertEquals("Dishes",weekly.handedTo("bob","me").penalty)
        assertEquals("",renewed.handedTo("bob","me").penalty)
        assertEquals("Dishes",once.movedTo(today,"me",now,ZoneOffset.UTC).penalty)
        // The server refuses a penalty without a person or day, also when it was already given.
        for(draft in listOf(weekly.handedTo("","me"),weekly.movedTo(null,"me",now,ZoneOffset.UTC))) {
            assertEquals("",draft.penalty)
            assertNull(draft.problem(weekly))
        }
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
        val scene=BoardScene(false,"me",true,true,audience.people,audience.roles,EntryLinks(entries),Instant.parse("2126-12-24T12:00:00Z"),ZoneOffset.UTC,emptyMap())
        fun load(person:String,all:List<Entry> =entries)=personLoad(all,person,scene).let { listOf(it.done,it.open,it.late) }
        assertEquals(listOf(1,1,2),load("ann"))
        assertEquals(listOf(0,1,0),load("bob"))
        assertEquals(listOf(0,1,0),load(""))
        assertEquals(listOf(0,0,0),load("me"))
        // A quest you created for someone else is only under By you, one for yourself also under You and Everyone.
        assertEquals(listOf(0,0,0),load("ann",listOf(quest(due="2126-12-24T18:00:00Z"))))
        val own=quest("me","2126-12-24T18:00:00Z")
        assertEquals(listOf(0,1,0),load("me",listOf(own)))
        assertTrue(own.inQuestFilter("me","me",true))
        assertTrue(own.inQuestFilter("","me",false))
        assertFalse(own.inQuestFilter("ann","me",false))
        assertFalse(quest("ann").inQuestFilter("","me",false))
    }
}
