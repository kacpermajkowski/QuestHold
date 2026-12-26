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

    @Test fun aLineNamesWhoGotTheQuestAndWhoDidIt() {
        val entry=revision(true)
        entry.row.put("state","done").put("changed","2026-12-01T12:00:00Z").put("deadline","2026-12-02T10:00:00Z")
            .put("recipient","a").put("completed_by","b")
        val done=Entry(entry.row,entry.clear,null)
        val (new,end)=EventFeed(listOf(done)).letters(null,mapOf("a" to "Ola","b" to "Marek"),false).map { it.payload!!.getJSONObject("event") }
        assertEquals(listOf("new","old","Created","a","Ola","2026-12-02T10:00:00Z"),listOf("state","title","label","person","name","due").map(new::getString))
        assertEquals(listOf("done","old","Completed","b","Marek",""),listOf("state","title","label","person","name","due").map(end::getString))
    }

    @Test fun pendingKeyDoesNotExposeContent() {
        val locked=revision(true).copy(clear=null)
        val feed=EventFeed(listOf(locked)).letters(null,emptyMap(),false)
        assertEquals(1,feed.size)
        assertTrue(feed.all { it.payload==null && it.raw.getBoolean("access") })
    }
}
