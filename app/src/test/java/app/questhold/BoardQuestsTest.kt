// Dragging and rendered progress controls are exercised in ScreenTest.
package app.questhold

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset

class BoardQuestsTest {
    private val now = Instant.parse("2026-12-23T12:00:00Z")
    private val scene = BoardScene(false, "me", false, mapOf("ada" to "Ada"), emptyMap(), now, ZoneOffset.UTC, emptyMap())
    private val today = scene.today
    private fun time(day: Int, hour: Int) = today.plusDays(day.toLong()).atTime(hour, 0).toInstant(ZoneOffset.UTC).toString()

    private fun entry(id: String, due: String = "", state: String = "active", created: String = time(-4, 12),
                      changed: String = time(0, 10), giver: String = "me", recipient: String = "me",
                      config: JSONObject = JSONObject()) = Entry(
        JSONObject().put("id", id).put("state", state).put("deadline", due).put("created", created)
            .put("changed", changed).put("giver", giver).put("recipient", recipient).put("config", config),
        JSONObject().put("title", "Routine " + id), null,
    )

    private fun project(entries: List<Entry>, person: String = "", given: Boolean = false) =
        BoardQuests(scene, entries, Upcoming(entries, scene.zone), person, given)

    @Test fun todayOrdersOverdueBeforeActiveAndAlreadyClosedAfterBoth() {
        val entries = listOf(entry("closed", time(0, 8), "done"), entry("lateCreated", time(0, 15), created = time(-1, 15)),
            entry("overdue", time(-1, 10)), entry("earlyCreated", time(0, 15)), entry("undated"),
            entry("later", time(4, 10)), entry("tomorrow", time(1, 10)))
        val groups = project(entries).groups(emptyMap())
        assertEquals(listOf(today, today.plusDays(1), today.plusDays(4), null), groups.map { it.day })
        assertEquals(listOf("overdue", "earlyCreated", "lateCreated", "closed"), groups.first().items.map { it.id })
        assertEquals(listOf(true, false, false, false), groups.map { it.ring })
    }

    @Test fun closingRetainsPriorColumnWhileCancelledEntriesStayOutOfCalendar() {
        val retained = entry("retained", time(-1, 10), "done")
        val archived = entry("archived", time(-1, 9), "done")
        val cancelled = entry("cancelled", time(-1, 11), "cancelled")
        val p = project(listOf(retained, archived, cancelled))
        assertTrue(p.groups(emptyMap()).single().items.isEmpty())
        assertEquals(listOf("retained"), p.groups(mapOf("retained" to BoardColumn.OVERDUE)).first().items.map { it.id })
        assertEquals(listOf("archived", "retained"), p.calendarDay(today.minusDays(1)).items.map { it.id })
        assertEquals(2, p.counts(today.minusDays(1))!!.done)
        assertNull(p.counts(today))
        assertEquals(listOf("retained", "archived", "cancelled"), p.archive().map { it.id })
    }

    @Test fun upcomingOccurrencesAppearOnCalendarButOnlyThroughTomorrowOnBoard() {
        val repeating = entry("series", time(0, 16), config = JSONObject().put("unit", "day")
            .put("every", 1).put("schedule", "fixed").put("zone", "UTC"))
        val p = project(listOf(repeating))
        assertEquals(listOf(today, today.plusDays(1)), p.groups(emptyMap()).map { it.day })
        assertEquals(listOf("series"), p.calendarDay(today).items.map { it.id })
        val next = p.calendarDay(today.plusDays(3)).items.single()
        assertEquals("series", next.upcoming)
        assertEquals(1, p.counts(today.plusDays(3))!!.total)
    }

    @Test fun recipientAndGivenFiltersAreSharedBySearchCalendarAndArchive() {
        val rows = listOf(entry("open", time(0, 14), recipient = ""), entry("ada", time(0, 15), recipient = "ada"),
            entry("mine", time(0, 16), giver = "ada"), entry("old", time(0, 8), "done", changed = time(0, 8)),
            entry("new", time(0, 9), "done", changed = time(0, 9)))
        val personal = project(rows, "me")
        assertEquals(listOf("open", "mine", "new", "old"), personal.search("routine").map { it.id })
        val given = project(rows, "me", true)
        assertEquals(listOf("ada", "new", "old"), given.search("routine").map { it.id })
        assertEquals(listOf("old", "new", "ada"), given.calendarDay(today).items.map { it.id })
        assertEquals(listOf("old", "new"), given.archive().map { it.id })
        assertEquals(listOf("ada"), project(rows, "ada").search("Ada").map { it.id })
    }
}
