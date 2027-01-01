// Live RPC failures are simulated so page boundaries and retry order are deterministic.
package app.questhold

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class HistorySearchTest {
    @Test fun overlapAtAPageBoundaryCannotDuplicateAnExistingResult()=kotlinx.coroutines.runBlocking {
        val search=HistorySearch()
        val start=ChatCursor(letter(0).raw)
        val filter=HistoryFilter("plain",false,false)
        search.scan(start,filter) { (1..HISTORY_PAGE).map { letter(it) } }
        search.scan(start,filter) {
            assertEquals("m$HISTORY_PAGE",it.id)
            listOf(letter(HISTORY_PAGE),letter(HISTORY_PAGE+1),letter(HISTORY_PAGE+1))
        }
        assertEquals((1..HISTORY_PAGE+1).map { "m$it" },search.hits.map { it.id })
        assertFalse(search.more || search.failed || search.busy)
    }

    @Test fun previewBoundariesNeverSplitSupplementaryCharacters() {
        val filter=HistoryFilter("tea",false,false)
        val cutAtStart="🌱"+"a".repeat(37)+"tea"
        val cutAtEnd="tea"+"b".repeat(296)+"🌱"
        for(text in listOf(cutAtStart,cutAtEnd)) {
            val preview=filter.preview(letter(1,text=text))
            assertTrue(preview.contains("tea"))
            assertTrue(preview.removePrefix("…").length<=300)
            assertEquals(preview,String(preview.toByteArray(Charsets.UTF_8),Charsets.UTF_8))
        }
        val exact="tea"+"b".repeat(295)+"🌱"
        assertEquals(exact,filter.preview(letter(2,text=exact)))
    }

    private fun letter(i:Int,role:String="",text:String="plain",pin:Boolean=false):Letter {
        val row=JSONObject().put("sent","2026-12-01T10:00:00Z").put("id","m$i")
            .put("role",role).put("pin",pin).put("signature","s$i")
        return Letter(row,JSONObject().put("text",text),null)
    }

    @Test fun scansAcrossNonmatchingPageAndKeepsSourceCursor()=kotlinx.coroutines.runBlocking {
        val search=HistorySearch()
        val cursors=mutableListOf<String>()
        search.scan(ChatCursor(letter(0).raw),HistoryFilter("coffee",false,false)) {
            cursors.add(it.id)
            if(it.id=="m0") (1..HISTORY_PAGE).map { i->letter(i) }
            else listOf(letter(101,text="Coffee!"),letter(102))
        }
        assertEquals(listOf("m0","m100"),cursors)
        val hit=search.hits.single()
        assertEquals("m101",hit.id)
        assertEquals("m100",hit.before.id)
        assertFalse(search.more)
    }

    @Test fun hiddenAndUnpinnedAreExcluded() {
        val filter=HistoryFilter("",true,false)
        val private=letter(1,"team",pin=true)
        assertTrue(filter.accepts(private))
        assertFalse(filter.accepts(private.copy(payload=null)))
        assertFalse(filter.accepts(letter(2)))
    }

    @Test fun previewShowsMatchedTextOrAttachmentName() {
        val filter=HistoryFilter("coffee",false,false)
        val long=letter(1,text="words ".repeat(120)+"Coffee")
        assertTrue(filter.preview(long).contains("Coffee"))
        val attachment=letter(2,text="Receipt")
        attachment.payload!!.put("file",JSONObject().put("name","coffee.jpg"))
        assertTrue(filter.accepts(attachment))
        assertEquals("coffee.jpg",filter.preview(attachment))
    }

    @Test fun retryResumesFromLastSuccessfulPage()=kotlinx.coroutines.runBlocking {
        val search=HistorySearch()
        val start=ChatCursor(letter(0).raw)
        val filter=HistoryFilter("match",false,false)
        search.scan(start,filter) {
            if(it!=start) throw java.io.IOException()
            (1..HISTORY_PAGE).map { i->letter(i,text=if(i==1)"match" else "other") }
        }
        assertTrue(search.failed)
        search.scan(start,filter) {
            assertEquals("m100",it.id)
            listOf(letter(101,text="match"))
        }
        assertEquals(listOf("m1","m101"),search.hits.map { it.id })
        assertFalse(search.failed)
    }

    @Test fun fullPagePausesAndRepeatedCursorStopsWithoutDuplicatingHits()=kotlinx.coroutines.runBlocking {
        val search=HistorySearch()
        val filter=HistoryFilter("plain",false,false)
        val start=ChatCursor(letter(0).raw)
        search.scan(start,filter) { (1..HISTORY_PAGE).map { letter(it) } }
        assertTrue(search.more)
        assertFalse(search.busy)
        search.scan(start,filter) {
            assertEquals("m$HISTORY_PAGE",it.id)
            listOf(letter(HISTORY_PAGE))
        }
        assertTrue(search.failed)
        assertFalse(search.busy)
        assertEquals(HISTORY_PAGE,search.hits.size)
        search.scan(start,filter) { emptyList() }
        assertFalse(search.failed)
        assertFalse(search.more)
    }

    @Test fun overlappingScansCannotReplaceAnInFlightPage()=kotlinx.coroutines.runBlocking {
        val search=HistorySearch()
        val start=ChatCursor(letter(0).raw)
        val filter=HistoryFilter("ŁÓDŹ",false,true)
        search.scan(start,filter) {
            assertTrue(search.busy)
            search.scan(start,filter) { error("duplicate request") }
            assertTrue(search.busy)
            listOf(letter(1,text="Łódź"),letter(2,text="Gdańsk"))
        }
        assertEquals("m1",search.hits.single().id)
        assertFalse(search.busy || search.failed || search.more)
    }

    @Test fun cancellationReleasesSearchWithoutPromptingForRetry()=kotlinx.coroutines.runBlocking {
        val search=HistorySearch()
        val start=ChatCursor(letter(0).raw)
        try {
            search.scan(start,HistoryFilter("a",false,false)) { throw kotlinx.coroutines.CancellationException() }
            fail("Search swallowed cancellation")
        } catch (_:kotlinx.coroutines.CancellationException) {
            assertFalse(search.busy)
            assertFalse(search.failed)
            assertTrue(search.hits.isEmpty())
        }
    }

    @Test fun cancellingAfterOnePageKeepsHitsAndResumesAtTheLastCommittedCursor()=kotlinx.coroutines.runBlocking {
        val search=HistorySearch()
        val filter=HistoryFilter("  cOfFeE ",true,false)
        val start=ChatCursor(letter(0).raw)
        try {
            search.scan(start,filter) { before ->
                if(before!=start)throw kotlinx.coroutines.CancellationException()
                (1..HISTORY_PAGE).map { letter(it,text="Coffee",pin=it==1) }
            }
            fail("Cancellation swallowed")
        } catch (_:kotlinx.coroutines.CancellationException) {
            assertFalse(search.busy)
            assertFalse(search.failed)
            assertEquals("m1",search.hits.single().id)
        }
        search.scan(start,filter) { before ->
            assertEquals("m$HISTORY_PAGE",before.id)
            listOf(letter(101,text="coffee",pin=true).copy(payload=null),
                letter(102,text="Coffee"),letter(103,text="Tea",pin=true),letter(104,text="Iced COFFEE",pin=true))
        }
        assertEquals(listOf("m1","m104"),search.hits.map { it.id })
        assertEquals("m$HISTORY_PAGE",search.hits.last().before.id)
        assertFalse(search.more)
    }
}
