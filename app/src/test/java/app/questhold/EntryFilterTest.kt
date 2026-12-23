package app.questhold

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class EntryFilterTest {
    private fun entry(kind:String,state:String)=Entry(JSONObject()
        .put("id","id").put("kind",kind).put("state",state).put("config",JSONObject())
        .put("giver","giver").put("recipient","recipient").put("requested",true),null,null)

    @Test fun redemptionAndPersonalHistoryFollowTheParties() {
        val active=entry("reward","active")
        assertTrue(active.matchesFilter("requested","giver"))
        assertFalse(active.matchesFilter("requested","recipient"))
        assertTrue(active.matchesFilter("redeemable","recipient"))
        assertFalse(active.matchesFilter("redeemable","viewer"))
        assertFalse(entry("reward","review").matchesFilter("requested","giver"))
        for(state in listOf("redeemed","expired")) {
            val closed=entry("reward",state)
            assertTrue(closed.matchesFilter("history","recipient"))
            assertFalse(closed.matchesFilter("history","viewer"))
            assertFalse(closed.matchesFilter("redeemable","recipient"))
        }
    }

    @Test fun aCompletedQuestIsArchivedAfterAnHourAndCanBeUndoneForADay() {
        val quest=entry("quest","done").apply { row.put("changed","2026-12-23T12:00:00+00:00").put("creator","creator").put("done_by","keeper") }
        fun after(minutes:Long)=instant("2026-12-23T12:00:00+00:00").plusSeconds(minutes*60)
        for((minutes,recent) in listOf(59L to true,60L to false)) {
            assertEquals(recent,quest.justCompleted(after(minutes)))
            assertEquals(recent,quest.matchesFilter("active","giver",recent))
            assertEquals(!recent,quest.matchesFilter("archive","giver",recent))
        }
        assertFalse(entry("quest","cancelled").justCompleted(after(0)))
        for(person in listOf("creator","keeper")) {
            assertTrue(quest.canUndo(person,after(1439)))
            assertFalse(quest.canUndo(person,after(1440)))
        }
        for(person in listOf("giver","recipient","viewer"))assertFalse(quest.canUndo(person,after(0)))
    }

    @Test fun separatesPendingRunningAndExecutedPenalties() {
        assertTrue(entry("penalty","active").matchesFilter("pending","recipient"))
        assertFalse(entry("penalty","review").matchesFilter("running","recipient"))
        assertTrue(entry("penalty","running").matchesFilter("running","recipient"))
        assertFalse(entry("penalty","running").matchesFilter("running","giver"))
        assertTrue(entry("penalty","executed").matchesFilter("history","recipient"))
    }
}
