package app.questhold

import java.time.Instant
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ReminderTimelineTest {
    @Test fun addingRuleLaterDoesNotBackfillAndEditsPreserveIdentity() {
        val row=JSONObject("""{
            "id":"quest","kind":"quest","state":"active",
            "created":"2026-01-01T10:00:00Z","deadline":"2026-01-02T10:00:00Z",
            "config":{"alarms":[{"type":"cycle","min":15,"id":"a","started":"2026-01-01T11:00:00Z"}]}
        }""")
        val entry=Entry(row,JSONObject("""{"reminderText":{"a":"Remember"}}"""),null)
        val rule=entry.cfg.rows("alarms").single()
        val reminders=entry.chatReminders("member",20,Instant.parse("2026-01-01T11:02:00Z"))
        assertEquals("a/0",reminders.single().id)
        val key=entry.reminderKey(rule,0)
        row.put("deadline","2026-01-03T10:00:00Z")
        assertEquals(key,entry.reminderKey(rule,1))
        rule.put("type","before")
        val before=entry.reminderKey(rule,1)
        row.put("deadline","2026-01-04T10:00:00Z")
        assertNotEquals(before,entry.reminderKey(rule,1))
    }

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
