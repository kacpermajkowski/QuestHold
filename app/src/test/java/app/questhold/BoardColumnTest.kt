// Dragging cards between columns needs the board UI. These tests classify entries by date.
package app.questhold

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

class BoardColumnTest {
    private fun quest(state:String="active")=Entry(JSONObject().put("id","id").put("state",state).put("config",JSONObject()),JSONObject(),null)
    private val noon=instant("2026-12-23T12:00:00Z")
    private val today=LocalDate.parse("2026-12-23")
    private fun Entry.place(now:Instant=noon)=column(today,ZoneOffset.UTC,now)

    @Test fun columnsGoByDay() {
        fun due(day:Int,state:String="active")=quest(state).apply { row.put("deadline","2026-12-${day}T12:00:00+00:00") }
        assertEquals(BoardColumn.OVERDUE,due(22).place())
        assertEquals(BoardColumn.TODAY,due(22,"done").place())
        assertEquals(BoardColumn.TODAY,due(23).place(noon.minusSeconds(60)))
        assertEquals(BoardColumn.OVERDUE,due(23).place())
        assertEquals(BoardColumn.TOMORROW,due(24).place())
        assertEquals(BoardColumn.LATER,due(25).place())
        assertEquals(BoardColumn.UNDATED,quest().place())
        val missed=due(23).apply { row.put("overdue",true).put("overdue_at","2026-12-23T12:00:00+00:00") }
        assertEquals(BoardColumn.OVERDUE,missed.place())
        missed.row.put("deadline","2026-12-24T12:00:00+00:00")
        assertEquals(BoardColumn.TOMORROW,missed.place())
        assertEquals("The new day passed as well",BoardColumn.OVERDUE,missed.place(noon.plusSeconds(86400)))
        missed.row.put("deadline","")
        assertEquals(BoardColumn.UNDATED,missed.place())
    }
}
