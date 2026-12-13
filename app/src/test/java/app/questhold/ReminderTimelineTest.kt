package app.questhold

import java.time.Instant
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ReminderTimelineTest {
    @Test fun limitsHistoryToRecipientAndStopsAtClosure() {
        val row=JSONObject("""{
            "id":"quest","kind":"quest","state":"done","recipient":"member",
            "created":"2026-01-01T10:00:00+00:00","changed":"2026-01-01T11:01:00Z",
            "config":{"alarms":[{"type":"cycle","min":15,"only":true,"id":"a"}]}
        }""")
        val entry=Entry(row,JSONObject("""{"reminderText":{"a":"Remember"}}"""),null)
        val now=Instant.parse("2026-01-02T00:00:00Z")
        assertTrue(entry.chatReminders("other",2,now).isEmpty())
        val reminders=entry.chatReminders("member",2,now)
        assertEquals(listOf("a/4","a/3"),reminders.map { it.id })
        assertEquals(Instant.parse("2026-01-01T11:00:00Z"),reminders.first().time)
    }
}
