// Real font fallback varies by device. These checks use controlled widths and labels.
package app.questhold

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.ZoneId

class QuestDetailsTest {
    @Test fun pillsKeepTheirWordsWhole() {
        val quest=listOf(CardAction("Edytuj",side=true){},CardAction("Przenieś",side=true){},CardAction("Wycofaj się",side=true){})
        fun rows(width:Float,scale:Float)=pillRows(quest,width,scale,70f).map { it.size }
        assertEquals(listOf(3),rows(320f,1f))
        assertEquals(listOf(2,1),rows(280f,1f))
        assertEquals(listOf(1,1,1),rows(280f,2f))
        assertTrue(pillRows(emptyList(),268f,1f).isEmpty())
    }

    @Test fun recurrenceRespectsPolishFormsAndCalendarZone() {
        val cfg=JSONObject().put("zone","Europe/Warsaw").put("schedule","after")
        fun label(unit:String,n:Int,pl:Boolean=true)=cfg.put("unit",unit).put("every",n)
            .repeatLabel(pl,ZoneId.of("Europe/Warsaw")).substringBefore(" · ")
        assertEquals("Co godzinę",label("hour",1))
        assertEquals("Co 12 godzin",label("hour",12))
        assertEquals("Co 22 godziny",label("hour",22))
        assertEquals("Co 3 tygodnie",label("week",3))
        assertEquals("Co 5 miesięcy",label("month",5))
        assertEquals("Yearly",label("year",1,false))
        assertEquals("Every 2 days",label("day",2,false))
        assertEquals("Every 2 days · after closing · Europe/Warsaw",cfg.repeatLabel(false,ZoneId.of("UTC")))
    }
}
