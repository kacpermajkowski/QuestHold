package app.questhold

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class EntryFilterTest {
    private fun entry(kind:String,state:String)=Entry(JSONObject()
        .put("id","id").put("kind",kind).put("state",state).put("config",JSONObject())
        .put("giver","giver").put("recipient","recipient").put("requested",true),null,null)

    @Test fun everyKindSharesTheSameViews() {
        for((kind,state) in mapOf("quest" to "active","reward" to "review","penalty" to "running")) {
            val item=entry(kind,state)
            assertTrue(item.inView("all","viewer"))
            assertTrue(item.inView("mine","recipient") && !item.inView("mine","giver"))
            assertTrue(item.inView("given","giver") && !item.inView("given","recipient"))
        }
    }

    @Test fun aCompletedQuestCanBeUndoneForADay() {
        val quest=entry("quest","done").apply { row.put("changed","2026-12-23T12:00:00+00:00").put("creator","creator").put("done_by","keeper") }
        fun after(minutes:Long)=instant("2026-12-23T12:00:00+00:00").plusSeconds(minutes*60)
        for(person in listOf("creator","keeper")) {
            assertTrue(quest.canUndo(person,after(1439)))
            assertFalse(quest.canUndo(person,after(1440)))
        }
        for(person in listOf("giver","recipient","viewer"))assertFalse(quest.canUndo(person,after(0)))
    }
}
