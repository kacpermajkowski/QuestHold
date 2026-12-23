package app.questhold

import org.junit.Assert.*
import org.junit.Test
import java.time.ZoneOffset

class QuestDueLabelTest {
    private val zone=ZoneOffset.ofHours(1)
    private val due="2026-12-14T06:15:00Z"
    private fun label(section:Int,year:Int,pl:Boolean)=questDueLabel(due,section,year,pl,zone)

    @Test fun keepOnlyUnambiguousDateParts() {
        for(section in 1..2) assertEquals("07:15",label(section,2026,true))
        for(section in listOf(0,3)) assertEquals("14.12 · 07:15",label(section,2026,true))
        assertEquals("14 Dec · 07:15",label(3,2026,false))
        assertEquals("14.12.2026 07:15",label(0,2027,true))
        assertEquals("14 Dec 2026 07:15",label(0,2027,false))
        assertEquals("",questDueLabel("",4,2026,true))
    }

    @Test fun durationsUseTheLargestUnits() {
        assertEquals("45 min",durationLabel(45))
        assertEquals("1 h 30 min",durationLabel(90))
        assertEquals("2 d",durationLabel(2880))
        assertEquals("1 d 1 h 1 min",durationLabel(1501))
    }
}
