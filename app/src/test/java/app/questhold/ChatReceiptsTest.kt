package app.questhold

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ChatReceiptsTest {
    private fun letter()=Letter(JSONObject("""{
        "id":"a","signature":"revision","access":true,"author":"sender",
        "receipts":[{"id":"b","name":"Beta","seen":true},
                    {"id":"a","name":"Anna","seen":false},
                    {"id":"k","name":"Zoë","seen":true,"keeper":true}]
    }"""),JSONObject(),null)

    @Test fun separateReadAndDeliveryAndPrioritizeKeeper() {
        val message=letter()
        val all=message.receiptGroups("")
        assertEquals(listOf("k","b"),all.seen.map { it.value("id") })
        assertEquals("a",all.deliveredOnly.single().value("id"))
        assertEquals("k",message.receiptGroups(" ZOË ").seen.single().value("id"))
        assertTrue(message.receiptGroups("unknown").seen.isEmpty())
    }

    @Test fun onlyUnreadVisibleRevisionsCanBeAcknowledged() {
        val message=letter()
        assertNull(message.readVersion("b",false,emptySet()))
        assertEquals("revision",message.readVersion("a",false,emptySet()))
        assertNull(message.copy(payload=null).readVersion("a",false,emptySet()))
        message.raw.put("access",false)
        assertNull(message.readVersion("a",false,emptySet()))
    }

    @Test fun replyRequiresAnAccessibleOriginalInTheSameAudience() {
        val original=letter()
        val scoped=original.copy(raw=original.raw.put("role","Team"))
        val reply=ReplyTarget(scoped.id,scoped.role)
        assertNull(reply.source(emptyList(),false,emptySet()))
        assertNull(reply.source(listOf(letter()),false,emptySet()))
        assertNull(reply.source(listOf(scoped.copy(payload=null)),false,emptySet()))
        assertNull(reply.source(listOf(scoped),true,emptySet()))
        assertSame(scoped,reply.source(listOf(scoped),true,setOf("Team")))
        assertSame(scoped,reply.source(listOf(scoped),false,emptySet()))
    }
}
