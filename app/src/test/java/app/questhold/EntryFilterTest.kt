// The visible board layout needs a Compose host. These checks use entries alone.
package app.questhold

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class EntryFilterTest {
    private fun entry(state:String)=Entry(JSONObject()
        .put("id","id").put("state",state).put("config",JSONObject())
        .put("giver","giver").put("recipient","recipient"),null,null)

    @Test fun aCompletedQuestCanBeUndoneForADay() {
        val quest=entry("done").apply { row.put("changed","2026-12-23T12:00:00+00:00").put("creator","creator").put("done_by","keeper") }
        fun after(minutes:Long)=instant("2026-12-23T12:00:00+00:00").plusSeconds(minutes*60)
        for(person in listOf("creator","keeper")) {
            assertTrue(quest.canUndo(person,after(1439)))
            assertFalse(quest.canUndo(person,after(1440)))
        }
        for(person in listOf("giver","recipient","viewer"))assertFalse(quest.canUndo(person,after(0)))
        // The Keeper can, but no longer than others.
        assertTrue(quest.canUndo("viewer",after(1439),true))
        assertFalse(quest.canUndo("viewer",after(1440),true))
    }
}
