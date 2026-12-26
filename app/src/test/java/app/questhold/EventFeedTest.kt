package app.questhold

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class EventFeedTest {
    private fun revision(old:Boolean):Entry {
        val row=JSONObject("""{
            "state":"active","id":"q","created":"2026-12-01T10:00:00Z",
            "overdue":true,"overdue_at":"2026-12-01T10:10:00Z",
            "config":{}
        }""")
        if(old) row.put("revision","old").put("retired","2026-12-01T10:30:00Z")
        else row.put("revision_since","2026-12-01T10:30:00Z")
        val label=if(old)"old" else "new"
        return Entry(row,JSONObject().put("title",label),null)
    }

    @Test fun onlyTheFirstRevisionSaysThatTheQuestWasCreated() {
        val result=EventFeed(listOf(revision(true),revision(false))).letters(null,emptyMap(),false)
        assertEquals("Quest created · old",result.single().text)
        assertFalse(result.any { it.raw.getBoolean("removed") })
    }

    @Test fun aDeletedQuestIsMarked() {
        val result=EventFeed(listOf(revision(true))).letters(null,emptyMap(),false)
        assertTrue(result.single().raw.getBoolean("removed"))
    }

    @Test fun pendingKeyDoesNotExposeContent() {
        val locked=revision(true).copy(clear=null)
        val feed=EventFeed(listOf(locked)).letters(null,emptyMap(),false)
        assertEquals(1,feed.size)
        assertTrue(feed.all { it.payload==null && it.raw.getBoolean("access") })
    }
}
