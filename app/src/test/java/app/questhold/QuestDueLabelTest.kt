// Text clipping needs a rendered card. This suite checks the formatted strings.
package app.questhold

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class QuestDueLabelTest {
    private val zone=ZoneOffset.ofHours(1)
    private val due="2026-12-14T06:15:00Z"
    private fun label(today:String,pl:Boolean,timeOnly:Boolean=false)=dueLabel(due,LocalDate.parse(today),pl,zone,timeOnly)

    @Test fun keepOnlyUnambiguousDateParts() {
        assertEquals("07:15",label("2026-12-14",true,true))
        assertEquals("Dzisiaj, 07:15",label("2026-12-14",true))
        assertEquals("Yesterday, 07:15",label("2026-12-15",false))
        assertEquals("Tomorrow, 07:15",label("2026-12-13",false))
        assertEquals("Mon 14, 07:15",label("2026-12-10",false))
        assertEquals("14 Dec, 07:15",label("2026-12-01",false))
        assertEquals("14 Dec 2026, 07:15",label("2027-01-20",false))
        assertEquals("",dueLabel("",LocalDate.parse("2026-12-14"),true,zone))
    }

    @Test fun theEndOfADayShowsNoTime() {
        val end=LocalDate.parse("2026-12-14").atTime(ANY_TIME).toInstant(zone).toString()
        assertEquals("Today",dueLabel(end,LocalDate.parse("2026-12-14"),false,zone))
        assertEquals("",dueLabel(end,LocalDate.parse("2026-12-14"),false,zone,true))
    }

    @Test fun durationsUseTheLargestUnits() {
        assertEquals("45 min",durationLabel(45))
        assertEquals("1 h 30 min",durationLabel(90))
        assertEquals("2 d",durationLabel(2880))
        assertEquals("1 d 1 h 1 min",durationLabel(1501))
    }
}
