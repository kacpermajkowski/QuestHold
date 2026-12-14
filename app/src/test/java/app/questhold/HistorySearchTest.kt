package app.questhold

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class HistorySearchTest {
    private fun letter(i:Int,role:String="",text:String="plain",pin:Boolean=false):Letter {
        val row=JSONObject().put("sent","2026-12-01T10:00:00Z").put("id","m$i")
            .put("role",role).put("pin",pin).put("signature","s$i")
        return Letter(row,JSONObject().put("text",text),null)
    }

    @Test fun scansAcrossNonmatchingPageAndKeepsSourceCursor()=kotlinx.coroutines.runBlocking {
        val search=HistorySearch()
        val cursors=mutableListOf<String>()
        search.scan(ChatCursor(letter(0).raw),HistoryFilter("coffee",false,false),false,emptySet()) {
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
        assertFalse(filter.accepts(private,true,emptySet()))
        assertTrue(filter.accepts(private,true,setOf("team")))
        assertFalse(filter.accepts(private.copy(payload=null),false,emptySet()))
        assertFalse(filter.accepts(letter(2),false,emptySet()))
    }

    @Test fun previewShowsMatchedTextOrAttachmentName() {
        val filter=HistoryFilter("coffee",false,false)
        val long=letter(1,text="words ".repeat(120)+"Coffee")
        assertTrue(filter.preview(long).contains("Coffee"))
        val attachment=letter(2,text="Receipt")
        attachment.payload!!.put("file",JSONObject().put("name","coffee.jpg"))
        assertTrue(filter.accepts(attachment,false,emptySet()))
        assertEquals("coffee.jpg",filter.preview(attachment))
    }

    @Test fun retryResumesFromLastSuccessfulPage()=kotlinx.coroutines.runBlocking {
        val search=HistorySearch()
        val start=ChatCursor(letter(0).raw)
        val filter=HistoryFilter("match",false,false)
        search.scan(start,filter,false,emptySet()) {
            if(it!=start) throw java.io.IOException()
            (1..HISTORY_PAGE).map { i->letter(i,text=if(i==1)"match" else "other") }
        }
        assertTrue(search.failed)
        search.scan(start,filter,false,emptySet()) {
            assertEquals("m100",it.id)
            listOf(letter(101,text="match"))
        }
        assertEquals(listOf("m1","m101"),search.hits.map { it.id })
        assertFalse(search.failed)
    }
}
