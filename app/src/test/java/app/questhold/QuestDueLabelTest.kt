package app.questhold

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class QuestDueLabelTest {
    @Test fun keepOnlyUnambiguousDateParts() {
        val date="14.12.2026 07:15"
        for(section in 1..2) assertEquals("07:15",questDueLabel(date,section,2026))
        for(section in listOf(0,3)) assertEquals("14.12 · 07:15",questDueLabel(date,section,2026))
        assertEquals(date,questDueLabel(date,0,2027))
        assertEquals("",questDueLabel("",4,2026))
    }
}
