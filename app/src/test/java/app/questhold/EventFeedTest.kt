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
        assertEquals(listOf("new","old","a","Ola"),listOf("state","title","person","name").map(new::getString))
        assertEquals(listOf("done","old","b","Marek"),listOf("state","title","person","name").map(end::getString))
    }

    @Test fun pendingKeyDoesNotExposeContent() {
        val locked=revision(true).copy(clear=null)
        val feed=EventFeed(listOf(locked)).letters(null,emptyMap(),false)
        assertEquals(1,feed.size)
        assertTrue(feed.all { it.payload==null && it.raw.getBoolean("access") })
    }

    @Test fun eventsOfOneDayShareAFrameUntilSomethingElseComesBetween() {
        fun letter(id:String,sent:String,system:Boolean=true,open:Boolean=true)=
            Letter(JSONObject().put("id",id).put("sent",sent).put("system",system),if(open)JSONObject() else null,null)
        val list=listOf(
            letter("g","2026-12-03T10:00:00Z"),
            letter("locked","2026-12-03T09:30:00Z",open=false),
            letter("f","2026-12-03T09:00:00Z"),
            letter("message","2026-12-03T08:00:00Z",system=false),
            letter("e","2026-12-03T07:00:00Z"),
            letter("d","2026-12-03T06:00:00Z"),
            // Already the third of December in Warsaw.
            letter("c","2026-12-02T23:30:00Z"),
            letter("b","2026-12-02T22:30:00Z"))
        val edges=list.withIndex().filter { it.value.raw.getBoolean("system") && it.value.payload!=null }
            .associate { (i,m) -> m.id to list.eventEdges(i,java.time.ZoneId.of("Europe/Warsaw")) }
        assertEquals(mapOf("g" to EventEdges(true,true),"f" to EventEdges(true,true),
            "e" to EventEdges(false,true),"d" to EventEdges(false,false),"c" to EventEdges(true,false),"b" to EventEdges(true,true)),edges)
    }
}
