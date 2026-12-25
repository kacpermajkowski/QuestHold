package app.questhold

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.ZoneId

class QuestDetailsTest {
    @Test fun buttonsKeepTheirWordsWhole() {
        val quest=listOf(CardAction("Edytuj",side=true){},CardAction("Przenieś",side=true){},CardAction("Wykonaj",main=true){})
        fun rows(width:Float,scale:Float)=buttonRows(quest,width,scale).map { it.size }
        assertEquals(listOf(3),rows(400f,1f))
        assertEquals(listOf(2,1),rows(268f,1f))
        assertEquals(listOf(1,1,1),rows(228f,2f))
        assertEquals(listOf(1),buttonRows(quest.takeLast(1),228f,2f).map { it.size })
        assertTrue(buttonRows(emptyList(),268f,1f).isEmpty())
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
