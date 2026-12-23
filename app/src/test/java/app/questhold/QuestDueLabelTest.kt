package app.questhold

import org.junit.Assert.*
import org.junit.Test
import java.time.ZoneOffset

class QuestDueLabelTest {
    private val zone=ZoneOffset.ofHours(1)
    private val due="2026-12-14T06:15:00Z"
    private fun label(section:EntrySection,year:Int,pl:Boolean)=questDueLabel(due,section,year,pl,zone)

    @Test fun keepOnlyUnambiguousDateParts() {
        for(section in listOf(EntrySection.TODAY,EntrySection.TOMORROW)) assertEquals("07:15",label(section,2026,true))
        for(section in listOf(EntrySection.OVERDUE,EntrySection.LATER)) assertEquals("14.12 · 07:15",label(section,2026,true))
        assertEquals("14 Dec · 07:15",label(EntrySection.LATER,2026,false))
        assertEquals("14.12.2026 07:15",label(EntrySection.OVERDUE,2027,true))
        assertEquals("14 Dec 2026 07:15",label(EntrySection.OVERDUE,2027,false))
        assertEquals("",questDueLabel("",EntrySection.UNDATED,2026,true))
    }

    @Test fun durationsUseTheLargestUnits() {
        assertEquals("45 min",durationLabel(45))
        assertEquals("1 h 30 min",durationLabel(90))
        assertEquals("2 d",durationLabel(2880))
        assertEquals("1 d 1 h 1 min",durationLabel(1501))
    }
}
