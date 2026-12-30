// Checks client calendar and form calculations. Server renewal needs the SQL series suite.
package app.questhold

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import java.time.*

private fun series(unit:String,due:String,zone:String="UTC",schedule:String="fixed"):Entry {
    val rule=JSONObject().put("unit",unit).put("every",1).put("zone",zone).put("schedule",schedule)
    return Entry(JSONObject().put("id","q").put("state","active").put("deadline",due).put("created",due)
        .put("config",rule).put("giver","me"),JSONObject().put("title","Tea"),null)
}

@RunWith(Parameterized::class)
class ScheduleBoundaryTest(private val unit:String,private val zone:String,private val start:String,
                           private val first:String,private val second:String) {
    companion object {
        @JvmStatic @Parameterized.Parameters(name="{0} from {2} in {1}")
        fun cases()=listOf(
            arrayOf("month","UTC","2024-01-31T12:00Z","2024-02-29T12:00Z","2024-03-31T12:00Z"),
            arrayOf("month","UTC","2100-01-31T12:00Z","2100-02-28T12:00Z","2100-03-31T12:00Z"),
            arrayOf("year","UTC","2024-02-29T23:59Z","2025-02-28T23:59Z","2026-02-28T23:59Z"),
            arrayOf("day","Europe/Warsaw","2024-03-30T01:30Z","2024-03-31T01:30Z","2024-04-01T00:30Z"),
            arrayOf("day","Europe/Warsaw","2024-10-26T08:00Z","2024-10-27T09:00Z","2024-10-28T09:00Z"),
            arrayOf("week","America/New_York","2024-03-03T14:00Z","2024-03-10T13:00Z","2024-03-17T13:00Z"),
            arrayOf("day","Australia/Lord_Howe","2024-10-05T00:00Z","2024-10-05T23:30Z","2024-10-06T23:30Z"),
            arrayOf("day","Australia/Lord_Howe","2024-04-06T00:00Z","2024-04-07T00:30Z","2024-04-08T00:30Z"),
            arrayOf("month","Asia/Kathmandu","2023-12-30T18:30Z","2024-01-30T18:30Z","2024-02-28T18:30Z"),
            arrayOf("week","Pacific/Auckland","2024-09-21T20:00Z","2024-09-28T19:00Z","2024-10-05T19:00Z"),
            arrayOf("year","UTC","2096-02-29T00:00Z","2097-02-28T00:00Z","2098-02-28T00:00Z"),
            arrayOf("hour","Europe/Warsaw","2024-10-26T23:30Z","2024-10-27T00:30Z","2024-10-27T01:30Z")
        )
    }

    @Test fun previewCalendarAndOccurrenceCommandsAgreeEvenAcrossTheDateLine() {
        val original=series(unit,start,zone)
        val expected=listOf(first,second).map(::instant)
        for(view in listOf("Pacific/Kiritimati","Pacific/Pago_Pago",zone)) {
            val display=ZoneId.of(view)
            val draft=EntryDraft(DraftKey("me","h"),original)
            val calendar=Upcoming(listOf(original),display)
            assertEquals(expected,draft.coming(original,display,2))
            assertEquals(expected,calendar.dates("q",instant(start).plusNanos(1),2))
            expected.forEachIndexed { index,due ->
                val day=due.atZone(display).toLocalDate()
                val occurrence=calendar.on(day).single { instant(it.slot)==due }
                assertEquals(day,occurrence.day(display))
                assertEquals(occurrence.id,calendar.find(occurrence.id)?.id)
                val args=JSONObject().apply { nameDay(occurrence) }
                assertEquals("q",args.getString("source"))
                assertEquals(index+1,args.getInt("step"))
                assertEquals(due,instant(args.getString("occurrence")))
            }
        }
    }
}

class OccurrenceBoundaryTest {
    private val zone=ZoneId.of("Europe/Warsaw")

    @Test fun repeatedAndSkippedClockHoursGiveDistinctHourlyQuests() {
        for((date,count) in mapOf("2024-03-31" to 23,"2024-10-27" to 25)) {
            val day=LocalDate.parse(date)
            val start=day.atStartOfDay(zone).toInstant()
            val list=Upcoming(listOf(series("hour",start.minusSeconds(3600).toString(),zone.id)),zone).on(day)
            assertEquals(count,list.map { it.id }.distinct().size)
            assertEquals((0 until count).map { start.plusSeconds(3600L*it) },list.map { instant(it.slot) })
        }
    }

    @Test fun yearlySeriesReturnsToLeapDayAfterThreeShortYears() {
        val original=series("year","2024-02-29T10:00Z")
        val upcoming=Upcoming(listOf(original),zone)
        assertTrue(upcoming.on(LocalDate.parse("2028-02-28")).isEmpty())
        assertEquals(4,upcoming.on(LocalDate.parse("2028-02-29")).single().row.getInt("series_index"))
    }

    @Test fun noPredictedDaysForLockedOrCompletionBasedQuestsOrAtAnExclusiveEnd() {
        val base=series("day","2024-02-28T15:00Z")
        val tomorrow=LocalDate.parse("2024-02-29")
        for(entry in listOf(base.copy(clear=null),series("day",base.slot,schedule="after"),
            base.copy(row=base.row.with("series_end" to "2024-02-29T15:00Z")))) {
            val calendar=Upcoming(listOf(entry),zone)
            assertTrue(calendar.on(tomorrow).isEmpty())
            assertFalse(calendar.goesOn(entry))
            assertTrue(calendar.dates(entry.root,instant(base.slot).plusSeconds(1)).isEmpty())
        }
    }
}
