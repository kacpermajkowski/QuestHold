package app.questhold

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class OutboxTest {
    private fun send(job:String,h:String)=JSONObject().put("kind","chat").put("h",h).put("job",job)
        .put("command","send").put("data",JSONObject().put("body","cipher").put("role","private"))

    @Test fun retryAfterRestartPreservesJobAndCipher() {
        val store=JSONObject()
        val item=send("one","hold")
        assertTrue(Outbox(store).reject(item))
        val restored=JSONObject(store.toString())
        val box=Outbox(restored)
        assertTrue(box.items().single().failed)
        box.resolve("one",true)
        box.resolve("one",true)
        assertEquals(Outgoing("one","hold","private",false,false),box.items().single())
        assertEquals("cipher",restored.rows("pendingOps").single().getJSONObject("data").getString("body"))
    }

    @Test fun discardAndMembershipLoss() {
        val box=Outbox(JSONObject())
        assertFalse(box.reject(send("other","a").put("command","pin")))
        box.reject(send("one","a"))
        box.reject(send("two","b").put("command","edit"))
        box.retain(setOf("b"))
        assertTrue(box.items().single().edit)
        box.resolve("two",false)
        assertTrue(box.items().isEmpty())
    }

    private fun edit(job:String,h:String,entry:String)=JSONObject().put("kind","game").put("h",h).put("job",job)
        .put("command",if(entry=="")"new" else "edit").put("data",JSONObject().put("body","cipher"))
    private fun Outbox.queue(item:JSONObject,entry:String)=keep(item,JSONObject().put("kind","quest").put("entry",entry)
        .put("args",JSONObject()).put("clear",JSONObject().put("title","Text")))

    @Test fun rejectedEditsKeepTheirContentUntilAccessEnds() {
        val store=JSONObject()
        val box=Outbox(store)
        val items=mapOf("open" to edit("1","a","open"),"lost" to edit("2","a","lost"),"" to edit("3","a",""),"other" to edit("4","b","other"))
        items.forEach { (entry,item) -> box.queue(item,entry) }
        assertFalse(items.getValue("open").toString().contains("Text"))
        assertEquals(0,box.retainEditable("a",emptySet()))
        items.values.forEach { assertTrue(box.reject(it,"quest changed")) }
        assertFalse(box.reject(edit("5","a","unknown"),"quest changed"))
        val restored=Outbox(JSONObject(store.toString()))
        assertEquals(1,restored.retainEditable("a",setOf("open")))
        assertEquals(listOf("1","3","4"),restored.edits().map { it.job })
        assertTrue(restored.edits().all { it.failed && it.conflict && it.title=="Text" })
        assertEquals(1,restored.retain(setOf("a")))
        assertTrue(restored.forget("1"))
        assertFalse(restored.forget("1"))
        assertEquals("3",restored.edits().single().job)
    }
}
