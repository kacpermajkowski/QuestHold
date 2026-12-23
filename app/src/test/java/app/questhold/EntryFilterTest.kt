package app.questhold

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class EntryFilterTest {
    private fun entry(kind:String,state:String)=Entry(JSONObject()
        .put("id","id").put("kind",kind).put("state",state).put("config",JSONObject())
        .put("giver","giver").put("recipient","recipient").put("requested",true),null,null)

    @Test fun everyKindSharesTheSameViews() {
        for((kind,states) in mapOf("quest" to ("active" to "failed"),"reward" to ("review" to "redeemed"),"penalty" to ("running" to "executed"))) {
            val open=entry(kind,states.first)
            assertTrue(open.matchesFilter("active","viewer"))
            assertTrue(open.matchesFilter("mine","recipient") && !open.matchesFilter("mine","giver"))
            assertTrue(open.matchesFilter("given","giver") && !open.matchesFilter("given","recipient"))
            assertFalse(open.matchesFilter("archive","recipient"))
            val closed=entry(kind,states.second)
            assertTrue(closed.matchesFilter("archive","viewer"))
            for(mode in listOf("active","mine","given"))assertFalse(closed.matchesFilter(mode,"recipient") || closed.matchesFilter(mode,"giver"))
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
}
