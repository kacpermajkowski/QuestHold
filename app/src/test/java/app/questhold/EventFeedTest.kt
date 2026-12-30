// Line wrapping and truncation need font metrics. This suite checks the underlying events.
package app.questhold

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class EventFeedTest {
    private fun revision(old:Boolean):Entry {
        val row=JSONObject("""{
            "state":"active","id":"q","created":"2026-12-01T10:00:00Z",
            "config":{}
        }""")
        if(old) row.put("revision","old").put("retired","2026-12-01T10:30:00Z")
        else row.put("revision_since","2026-12-01T10:30:00Z")
        val label=if(old)"old" else "new"
        return Entry(row,JSONObject().put("title",label),null)
    }

    @Test fun onlyTheFirstRevisionSaysThatTheQuestWasCreated() {
        val result=EventFeed(listOf(revision(true),revision(false))).letters(null,emptyMap(),false)
        assertEquals("Quest added · old",result.single().text)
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

    private val names=mapOf("a" to "Ola","b" to "Marek","c" to "Kacper")
    private fun quest(vararg changes:Pair<String,Any?>)=revision(true).let { Entry(it.row.with("creator" to "c","recipient" to "a",
        "deadline" to "2026-12-01T16:00:00Z",*changes),it.clear,null) }
    private fun lines(vararg entries:Entry)=EventFeed(entries.toList()).letters(null,names,false)
    private fun Letter.state()=payload!!.getJSONObject("event").getString("state")
    private fun Letter.facts()=eventFacts(names,false,java.time.LocalDate.of(2026,12,1),java.time.ZoneOffset.UTC).map { it.label+": "+it.value }
    private val missed="overdue_at" to "2026-12-01T16:00:00Z"

    @Test fun anOverdueLineStaysAfterTheQuestIsClosed() {
        val late=lines(quest(missed,"state" to "late","changed" to "2026-12-01T16:11:00Z","completed_by" to "a","done_by" to "c"))
        assertEquals(listOf("new","overdue","late"),late.map { it.state() })
        assertEquals("16:00",late[1].eventHour(false,java.time.ZoneOffset.UTC))
        assertEquals("16:11 · late",late[2].eventHour(false,java.time.ZoneOffset.UTC))
        assertEquals("17:11 · po terminie",late[2].eventHour(true,java.time.ZoneId.of("Europe/Warsaw")))
        assertEquals("Ola",late[1].payload!!.getJSONObject("event").getString("name"))
    }

    @Test fun aQuestThatFailedAtItsDeadlineHasNoOverdueLine() {
        assertEquals(listOf("new","failed"),lines(quest(missed,"state" to "failed","changed" to "2026-12-01T17:00:00+01:00")).map { it.state() })
        assertEquals(listOf("new","overdue","failed"),lines(quest(missed,"state" to "failed","changed" to "2026-12-01T17:43:00Z")).map { it.state() })
    }

    @Test fun anEditedQuestIsOverdueOnce() {
        val old=quest(missed)
        val edited=Entry(quest(missed,"revision" to null,"revision_since" to "2026-12-01T17:00:00Z").row,JSONObject().put("title","new"),null)
        val overdue=lines(edited,old).filter { it.state()=="overdue" }
        assertEquals("old",overdue.single().payload!!.getJSONObject("event").getString("title"))
    }

    @Test fun detailsListOnlyWhatIsKnown() {
        val late=lines(quest(missed,"state" to "late","changed" to "2026-12-01T16:11:00Z","completed_by" to "a","done_by" to "c"))
        assertEquals(listOf("When: Today, 10:00","Added by: Kacper","For: Ola","Deadline: Today, 16:00"),late[0].facts())
        assertEquals(listOf("Deadline: Today, 16:00","For: Ola","Added by: Kacper"),late[1].facts())
        assertEquals(listOf("When: Today, 16:11","Deadline: Today, 16:00","Late by: 11 min","Done by: Ola","Marked by: Kacper"),late[2].facts())
        val done=lines(quest("state" to "done","changed" to "2026-12-01T15:27:00Z","deadline" to null,"completed_by" to "a","done_by" to "a"))
        assertEquals(listOf("When: Today, 15:27","Done by: Ola"),done.last().facts())
        val cancelled=lines(quest("state" to "cancelled","changed" to "2026-12-01T15:00:00Z","recipient" to null))
        assertEquals(listOf("When: Today, 15:00","Deadline: Today, 16:00","Added by: Kacper"),cancelled.last().facts())
    }

    @Test fun aDeadlineMovedAfterItWasMissedDoesNotHideTheDelay() {
        val late=lines(quest(missed,"deadline" to "2026-12-02T16:00:00Z","state" to "late","changed" to "2026-12-01T18:00:00Z","completed_by" to "a","done_by" to "a"))
        assertEquals(listOf("When: Today, 18:00","Deadline: Today, 16:00","Late by: 2 h","Done by: Ola"),late.last().facts())
    }

    @Test fun pendingKeyDoesNotExposeContent() {
        val locked=revision(true).copy(clear=null)
        val feed=EventFeed(listOf(locked)).letters(null,emptyMap(),false)
        assertEquals(1,feed.size)
        assertTrue(feed.all { it.payload==null && it.raw.getBoolean("access") })
        assertTrue(feed.single().eventFacts(names,false,java.time.LocalDate.of(2026,12,1)).isEmpty())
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
