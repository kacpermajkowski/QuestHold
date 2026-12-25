package app.questhold

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class EventFeedTest {
    private val now=java.time.Instant.parse("2026-12-01T11:00:00Z")
    private fun revision(old:Boolean):Entry {
        val row=JSONObject("""{
            "state":"active","id":"q","created":"2026-12-01T10:00:00Z",
            "overdue":true,"overdue_at":"2026-12-01T10:10:00Z",
            "config":{"alarms":[{"type":"cycle","id":"cycle","min":15}]}
        }""")
        if(old) row.put("revision","old").put("retired","2026-12-01T10:30:00Z")
        else row.put("revision_since","2026-12-01T10:30:00Z")
        val label=if(old)"old" else "new"
        return Entry(row,JSONObject().put("title",label)
            .put("reminderText",JSONObject().put("cycle",label+" reminder")),null)
    }

    @Test fun revisionBoundariesPartitionReminders() {
        val result=EventFeed(listOf(revision(true),revision(false))).letters("member",null,emptyMap(),false,10,now)
        assertEquals(6,result.size)
        assertEquals(result.size,result.map { it.id }.distinct().size)
        assertEquals(2,result.count { it.text.startsWith("old reminder") })
        assertEquals(3,result.count { it.text.startsWith("new reminder") })
        assertEquals("Quest created · old",result.single { it.text.startsWith("Quest created") }.text)
        assertFalse(result.any { it.raw.getBoolean("removed") })
    }

    @Test fun deletionStopsFurtherReminderGeneration() {
        val result=EventFeed(listOf(revision(true))).letters("member",null,emptyMap(),false,10,now)
        assertEquals(3,result.size)
        assertTrue(result.all { it.raw.getBoolean("removed") })
    }

    @Test fun pendingKeyDoesNotExposeContentOrReminderText() {
        val locked=revision(true).copy(clear=null)
        val feed=EventFeed(listOf(locked)).letters("member",null,emptyMap(),false,10,now)
        assertEquals(1,feed.size)
        assertTrue(feed.all { it.payload==null && it.raw.getBoolean("access") })
    }
}
