// Scripted RPC replies isolate interrupted paging. RepositoryJourneyTest covers real relay and session behavior.
package app.questhold

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.signal.libsignal.protocol.IdentityKeyPair
import java.io.IOException
import java.util.UUID

class ChannelPagingTest {
    private val time="2026-03-16T08:00:00Z"
    private fun channel(read:(JSONObject)->JSONObject):Channel {
        val pair=IdentityKeyPair.generate()
        val id=UUID.randomUUID().toString()
        val crypto=ChatCrypto(id,pair,Transfer(id,pair).snapshot())
        return Channel("house",crypto,"me",{ _,_,_,_ -> error("Unexpected submission") }) { _,op,args ->
            assertEquals("list",op)
            read(args)
        }
    }

    private fun page(n:Int,more:Boolean=true)=JSONObject().apply {
        put("tag","events")
        put("live",JSONObject().put("tag","live"))
        put("hidden",JSONArray().put(JSONObject().put("id","hidden$n")))
        put("more",more)
        put("cursor",JSONObject().put("before",time).put("beforeId","row$n"))
    }

    @Test fun historyAdvancesByTwoExtraPagesAndResumesWithoutDuplicates() {
        val calls=mutableListOf<String>()
        val source=channel { args ->
            val cursor=args.value("beforeId")
            calls.add(cursor)
            assertEquals(if(cursor.isEmpty())50 else 200,args.getInt("size"))
            if(cursor.isEmpty()) page(1) else {
                assertEquals(time,args.getString("before"))
                val n=cursor.removePrefix("row").toInt()+1
                page(n,n<4)
            }
        }
        val partial=source.timeline(EventFeed(),pages=10)
        assertEquals(3,partial.pages)
        assertEquals(listOf("","row1","row2"),calls)
        val full=source.timeline(partial,pages=10)
        assertEquals(4,full.pages)
        assertNull(full.cursor)
        assertEquals((1..4).map { "hidden$it" },full.hidden.map { it.value("id") })
        assertSame(full,source.timeline(full,pages=10))
        assertEquals(listOf("","row1","row2","","row3",""),calls)
    }

    @Test fun aFailedRefreshNeverMixesDifferentHistoryVersions() {
        val previous=EventFeed(version="old",pages=2,cursor=ChatCursor(time,"old"))
        val source=channel { if(it.has("before"))throw IOException() else page(1) }
        assertSame(previous,source.timeline(previous))
        val partial=source.timeline(EventFeed(),pages=2)
        assertEquals("events/live",partial.version)
        assertEquals(1,partial.pages)
        assertEquals(ChatCursor(time,"row1"),partial.cursor)
    }

    @Test fun olderChatMustHaveItemsAndTheExpectedEpoch() {
        val cursor=ChatCursor(time,"last")
        val response=JSONObject()
        val source=channel {
            assertEquals("last",it.getString("beforeId"))
            assertEquals(time,it.getString("before"))
            assertEquals(4,it.getInt("limit"))
            response
        }
        fun read()=source.inbox(emptyList(),4,cursor,"expected")
        assertThrows(IOException::class.java) { read() }
        response.put("items",JSONArray()).put("epoch","changed")
        assertThrows(IllegalStateException::class.java) { read() }
        response.put("epoch","expected")
        assertTrue(read().isEmpty())
    }

    @Test fun lostAccessHidesCachedTextEvenWhenTheSignatureIsUnchanged() {
        val row=JSONObject("""{"id":"a","signature":"v1","role":"r","access":false}""")
        val old=Letter(row,JSONObject().put("text","Private"),byteArrayOf(1))
        val source=channel { JSONObject().put("items",JSONArray().put(row))
            .put("epoch","new").put("defaultRole","r") }
        val current=source.inbox(listOf(old),1).single()
        assertNull(current.payload)
        assertNull(current.key)
        assertEquals("",current.role)
        assertFalse(row.has("defaultAudience"))
        assertFalse(row.has("epoch"))
    }
}
