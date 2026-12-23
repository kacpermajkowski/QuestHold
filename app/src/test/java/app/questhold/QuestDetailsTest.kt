package app.questhold

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.ZoneId

class QuestDetailsTest {
    private fun quest(state:String,overdue:Boolean=false,visible:Boolean=true):Entry {
        val row=JSONObject().put("id","q").put("kind","quest").put("state",state)
            .put("deadline","2026-03-01T10:00Z").put("overdue",overdue).put("config",JSONObject())
        val clear=JSONObject().put("reward","Coffee").put("penalty","Dishes")
        return Entry(row,clear.takeIf { visible },null)
    }

    @Test fun noPromisesAfterCancellationOrMissedDeadlines() {
        val active=quest("active")
        assertEquals("For on-time completion",active.unissuedLabel("reward",false))
        assertEquals("If overdue",active.unissuedLabel("penalty",false))
        for(state in listOf("active","failed","late")) {
            val late=quest(state,true)
            assertEquals("Reward lost",late.unissuedLabel("reward",false))
            assertEquals("",late.unissuedLabel("penalty",true))
        }
        for(state in listOf("done","failed","cancelled"))
            for(kind in listOf("reward","penalty")) assertEquals("",quest(state).unissuedLabel(kind,false))
        assertEquals("",quest("active",visible=false).unissuedLabel("reward",true))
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
