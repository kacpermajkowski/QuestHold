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
}
