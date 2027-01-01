// Scripted pages and cached messages isolate retries and access changes. RepositoryJourneyTest covers the relay.
package app.questhold

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.signal.libsignal.protocol.IdentityKeyPair
import java.io.IOException
import java.util.UUID

class ChannelPagingTest {
    @Test fun hiddenEventsAtTheCursorRemainUnreadableEvenAtTheExactTimeBoundary() {
        val hidden=JSONObject().put("id","hidden").put("sent",time).put("role","team")
        val feed=EventFeed(hidden=listOf(hidden),cursor=ChatCursor(time,"last"))
        assertFalse(feed.covers(instant(time)))
        assertFalse(feed.covers(instant(time).minusNanos(1)))
        assertTrue(feed.covers(instant(time).plusNanos(1)))
        val letter=feed.letters(null,emptyMap(),false).single()
        assertEquals("team",letter.role)
        assertTrue(letter.raw.getBoolean("system"))
        assertFalse(letter.raw.getBoolean("access"))
        assertNull(letter.payload)
        assertNull(letter.readVersion("me"))
        assertFalse(HistoryFilter("team",false,false).accepts(letter))
        assertEquals("09:00",letter.eventHour(false,java.time.ZoneId.of("Europe/Warsaw")))
        assertFalse(hidden.has("system"))
    }

    @Test fun extendingALargeWindowChecksEveryPageBeforeAcknowledgingAnything() {
        val first=JSONArray()
        repeat(500) { first.put(JSONObject().put("id","m$it").put("sent",time)) }
        first.getJSONObject(0).put("access",true).put("packet","p").put("signature","v")
        val old=Letter(first.getJSONObject(0),JSONObject().put("text","private"),byteArrayOf(1))
        var epoch="new"
        val receipts=mutableListOf<JSONObject>()
        val source=channel({ receipts.add(it) }) { args ->
            if(!args.has("before")) JSONObject().put("epoch","old").put("items",first)
            else {
                assertEquals(2,args.getInt("limit"))
                assertEquals("m499",args.getString("beforeId"))
                assertEquals(time,args.getString("before"))
                JSONObject().put("epoch",epoch).put("items",JSONArray().put(JSONObject().put("id","last")))
            }
        }
        assertThrows(IllegalStateException::class.java) { source.inbox(listOf(old),502,expectedEpoch="old") }
        assertTrue(receipts.isEmpty())
        assertFalse(old.raw.has("epoch"))
        epoch="old"
        val result=source.inbox(listOf(old),502,expectedEpoch="old")
        assertEquals(501,result.size)
        assertEquals("last",result.last().id)
        assertEquals("private",result.first().text)
        assertEquals("v",receipts.single().getJSONObject("versions").getString("m0"))
    }

    @Test fun aMalformedOlderPageIsNotTreatedAsTheEndOfHistory() {
        val cursor=ChatCursor(time,"last")
        for(items in listOf(JSONObject.NULL,JSONObject(),"not a list")) {
            val source=channel { JSONObject().put("items",items) }
            assertThrows(IOException::class.java) { source.inbox(emptyList(),10,cursor) }
        }
    }

    private val time="2026-03-16T08:00:00Z"
    private fun channel(receipts:(JSONObject)->Unit={ error("Unexpected receipt") },read:(JSONObject)->JSONObject):Channel {
        val pair=IdentityKeyPair.generate()
        val id=UUID.randomUUID().toString()
        val crypto=ChatCrypto(id,pair,Transfer(id,pair).snapshot())
        return Channel("house",crypto,"me",{ _,_,_,_ -> error("Unexpected submission") }) { _,op,args ->
            when(op) {
                "list" -> read(args)
                "receipts" -> { receipts(args);JSONObject() }
                else -> error(op)
            }
        }
    }

    private fun page(n:Int,more:Boolean=true)=JSONObject().apply {
        put("tag","events")
        put("live",JSONObject().put("tag","live"))
        put("hidden",JSONArray().put(JSONObject().put("id","hidden$n")))
        put("more",more)
        put("cursor",JSONObject().put("before",time).put("beforeId","row$n"))
    }

    @Test fun aQuestCacheHitRequiresBothTheOriginalSignatureAndContinuedAccess() {
        fun row(id:String,packet:String?,signature:String="old")=JSONObject()
            .put("id",id).put("state","active").put("config",JSONObject())
            .put("data",JSONObject().put("signature",signature).put("packet",packet))
        val previous=listOf("kept","removed","changed").map {
            Entry(row(it,"packet"),JSONObject().put("title","private $it"),byteArrayOf(1))
        }
        val entries=JSONArray().put(row("kept","packet").put("recipient","new"))
            .put(row("removed",null)).put(row("changed","invalid","new"))
        val current=channel { JSONObject().put("entries",entries) }.entries(previous)
        assertEquals("new",current.first().recipient)
        assertEquals("private kept",current.first().title)
        assertArrayEquals(previous.first().secret,current.first().secret)
        for(item in current.drop(1)) {
            assertNull(item.clear)
            assertNull(item.secret)
            assertFalse(item.matchesSearch("private",emptyMap()))
        }
        assertTrue(previous.all { it.clear!=null && it.secret!=null })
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
        val row=JSONObject("""{"id":"a","signature":"v1","role":"r","access":false,"packet":"available"}""")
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

    @Test fun matchingCacheNeedsBothPermissionAndAPacketForEachMessage() {
        val rows=JSONArray()
        val previous=mutableListOf<Letter>()
        for(access in listOf(false,true)) for(packet in listOf("","available")) {
            val id="$access/$packet"
            val row=JSONObject().put("id",id).put("signature","same").put("access",access)
                .put("packet",packet).put("receipts",JSONArray().put(JSONObject().put("id","me")))
            rows.put(row)
            previous.add(Letter(row,JSONObject().put("text",id),byteArrayOf(1)))
        }
        val messages=channel { JSONObject().put("items",rows) }.inbox(previous.reversed(),4)
        assertEquals(previous.map { it.id },messages.map { it.id })
        assertEquals(listOf("true/available"),messages.mapNotNull { it.payload?.getString("text") })
        assertEquals(listOf("true/available"),messages.filter { it.key!=null }.map { it.id })
    }

    @Test fun aLiveOnlyVersionChangeReplacesAllOldPagesEvenWhenHistoryShrinks() {
        val old=EventFeed(hidden=listOf(JSONObject().put("id","private")),version="events/old",pages=3,
            cursor=ChatCursor(time,"old"))
        val source=channel { args ->
            assertFalse(args.has("before"))
            page(1,false)
        }
        val refreshed=source.timeline(old,pages=4)
        assertEquals("events/live",refreshed.version)
        assertEquals(1,refreshed.pages)
        assertNull(refreshed.cursor)
        assertEquals("hidden1",refreshed.hidden.single().getString("id"))
    }

    @Test fun aFailedExtensionKeepsTheCompletedPageAndRetriesFromItsCursor() {
        val calls=mutableListOf<String>()
        val source=channel {
            val id=it.value("beforeId")
            calls.add(id)
            when(id) {
                "" -> page(1)
                "row1" -> page(2)
                "row2" -> if(calls.size==3)throw IOException() else page(3,false)
                else -> error(id)
            }
        }
        val partial=source.timeline(EventFeed(),pages=3)
        assertEquals(ChatCursor(time,"row2"),partial.cursor)
        val complete=source.timeline(partial,pages=3)
        assertEquals(listOf("","row1","row2","","row2"),calls)
        assertEquals(listOf("hidden1","hidden2","hidden3"),complete.hidden.map { it.value("id") })
        assertNull(complete.cursor)
    }

    @Test fun onlyVisibleReadableSearchHitsAreAcknowledgedAndFailedReceiptsCanRetry()=kotlinx.coroutines.runBlocking {
        val attempts=mutableListOf<List<String>>()
        val source=channel(receipts={ args ->
            val states=args.getJSONObject("states")
            val ids=states.keys().asSequence().sorted().toList()
            attempts.add(ids)
            val versions=args.getJSONObject("versions")
            assertEquals(ids,versions.keys().asSequence().sorted().toList())
            for(id in ids) {
                assertEquals("read",states.getString(id))
                assertEquals("version-$id",versions.getString(id))
            }
            if(attempts.size==1)throw IOException()
        }) { error("Unexpected list") }
        val search=HistorySearch()
        search.scan(ChatCursor(time,"start"),HistoryFilter("hello",false,false)) {
            listOf("a","b","hidden","offscreen","unsigned").map { id ->
                val row=JSONObject().put("sent",time).put("id",id)
                if(id!="unsigned")row.put("signature","version-$id")
                Letter(row,if(id=="hidden")null else JSONObject().put("text","Hello"),null)
            }
        }
        val visible=setOf("a","b","hidden","unsigned","unknown")
        assertThrows(IOException::class.java) { search.markVisible(source,visible) }
        search.markVisible(source,visible)
        search.markVisible(source,visible)
        search.markVisible(source,visible+"offscreen")
        assertEquals(listOf(listOf("a","b"),listOf("a","b"),listOf("offscreen")),attempts)
    }
}
