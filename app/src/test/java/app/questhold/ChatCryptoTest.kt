// Hardware key storage needs Android Keystore. These tests use in-memory devices.
package app.questhold

import org.json.JSONObject
import org.signal.libsignal.protocol.IdentityKeyPair
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class ChatCryptoTest {
    @Test fun cachedQuestKeysGoOnlyToMissingDevicesAndSharingHasABudget() {
        val sender=Client()
        val reader=Client()
        val newcomer=Client()
        val directory=JSONObject().put("devices",org.json.JSONArray().put(newcomer.directory).put(reader.directory))
        val rows=org.json.JSONArray()
        val previous=(1..10).map { index ->
            val payload=sender.crypto.encrypt("h","entry","q$index","""{"title":"Title $index"}""","",listOf(reader.directory))
            payload.put("source",sender.id).put("key",sender.public).put("origin",sender.id).put("originKey",sender.public)
                .put("packet",payload.getJSONObject("packets").getString(reader.id))
            val row=JSONObject().put("id","q$index").put("state","active").put("config",JSONObject())
                .put("missing",org.json.JSONArray().put(newcomer.id)).put("data",payload)
            if(index==2)row.put("revision","revision")
            rows.put(row)
            val (key,body)=reader.crypto.open("h",payload)
            Entry(row,JSONObject(body.getString("text")),key)
        }
        val shares=mutableListOf<String>()
        fun channel(saved:Boolean)=Channel("h",reader.crypto,"reader",{ _,_,_,_ -> error("submit") },saved) { name,op,args ->
            when(name to op) {
                "game" to "list" -> JSONObject().put("entries",rows)
                "chat" to "list" -> { assertFalse(saved);directory }
                "game" to "share","events" to "share" -> {
                    shares.add("$name/"+args.value("id"))
                    val packets=args.getJSONObject("packets")
                    assertEquals(setOf(newcomer.id),packets.keys().asSequence().toSet())
                    val envelope=Transfer(newcomer.id,newcomer.pair,newcomer.saved)
                        .receive(reader.id,packets.getString(newcomer.id),reader.public)
                    assertArrayEquals(previous[shares.lastIndex].secret,envelope.bytes("key"))
                    JSONObject()
                }
                else -> error(op)
            }
        }
        assertEquals(previous.map { it.title },channel(true).entries(emptyList()).map { it.title })
        assertTrue(shares.isEmpty())
        assertEquals(previous.map { it.title },channel(false).entries(previous).map { it.title })
        assertEquals((1..8).map { if(it==2)"events/revision" else "game/q$it" },shares)
    }
    @Test fun retiredQuestRevisionIsSharedOnlyWithCurrentMissingDevices() {
        val source=Client()
        val reader=Client()
        val newcomer=Client()
        val directory=JSONObject().put("epoch","one").put("devices",org.json.JSONArray().put(newcomer.directory))
        val data=source.crypto.encrypt("h","entry","q","""{"title":"秘密"}""","",listOf(reader.directory))
        data.put("source",source.id).put("key",source.public).put("origin",source.id).put("originKey",source.public)
            .put("packet",data.getJSONObject("packets").getString(reader.id))
        val row=JSONObject().put("revision","r").put("data",data)
            .put("missing",org.json.JSONArray().put("revoked").put(newcomer.id))
        val history=org.json.JSONArray().put(row.with("missing" to org.json.JSONArray().put("revoked")))
            .put(row.with("data" to data.with("packet" to "!"))).put(row)
        val calls=mutableListOf<String>()
        val channel=Channel("h",reader.crypto,"reader",{ _,_,_,_ -> error("write") }) { name,op,args ->
            calls.add("$name/$op")
            when(name to op) {
                "history" to "pending" -> JSONObject().put("items",org.json.JSONArray())
                "events" to "list" -> JSONObject().put("history",history)
                "events" to "share" -> {
                    assertEquals("r",args.getString("id"))
                    val packets=args.getJSONObject("packets")
                    assertEquals(setOf(newcomer.id),packets.keys().asSequence().toSet())
                    val opened=data.with("origin" to reader.id,"originKey" to reader.public,"packet" to packets.getString(newcomer.id))
                    assertEquals("秘密",JSONObject(newcomer.crypto.open("h",opened).second.getString("text")).value("title"))
                    JSONObject()
                }
                else -> error(op)
            }
        }
        assertFalse(HistoryTransfer().step(channel,directory))
        assertEquals(listOf("history/pending","events/list","events/share"),calls)
    }

    @Test fun aLostPacketReportRetriesAfterDisconnectionAndStopsAfterAcknowledgement() {
        val reader=Client()
        val row=JSONObject().put("id","m").put("access",true).put("packet","qh2.invalid")
            .put("signature","s").put("receipts",org.json.JSONArray().put(JSONObject().put("id","me")))
        var lost=0
        val channel=Channel("h",reader.crypto,"me",{ _,_,_,_ -> error("submit") }) { _,op,args ->
            when(op) {
                "list" -> JSONObject().put("items",org.json.JSONArray().put(row))
                "lost" -> {
                    assertEquals("m",args.value("id"))
                    assertEquals("s",args.value("signature"))
                    if(++lost==1)throw java.io.IOException()
                    JSONObject()
                }
                else -> error(op)
            }
        }
        repeat(3) {
            val letter=channel.inbox(emptyList(),10).single()
            assertNull(letter.payload)
            assertNull(letter.readVersion("me"))
        }
        assertEquals(2,lost)
    }

    @Test fun invalidMessagesNeverSubmitOrChangeTheDraftAndAnAttachmentCanStandAlone() {
        val sender=Client()
        val reader=Client()
        val group=JSONObject().put("keeper","host").put("epoch","v")
            .put("devices",org.json.JSONArray().put(reader.directory.put("owner","member")))
        val submissions=mutableListOf<JSONObject>()
        val channel=Channel("h",sender.crypto,"sender",{ kind,action,args,_ ->
            assertEquals("chat" to "send",kind to action)
            submissions.add(args)
            JSONObject()
        }) { _,_,_ -> group }
        val note=JSONObject().put("text","\t\n\u2003")
        assertThrows(IllegalStateException::class.java) { channel.send("m",false,note) }
        val long="🌍".repeat(3000)+"a"
        note.put("text",long)
        assertThrows(IllegalArgumentException::class.java) { channel.send("m",false,note) }
        assertEquals(long,note.value("text"))
        note.put("text","hello").put("role","unavailable")
        assertThrows(IllegalArgumentException::class.java) { channel.send("m",false,note) }
        assertTrue(submissions.isEmpty())
        val file=JSONObject().put("name","żółw.mp3").put("id","attachment")
        note.put("text","").put("role","").put("file",file)
        channel.send("m",false,note)
        val sent=submissions.single()
        assertEquals("attachment",sent.getString("fileId"))
        assertFalse(sent.toString().contains("żółw.mp3"))
        val msg=sent.with("source" to sender.id,"key" to sender.public,"origin" to sender.id,"originKey" to sender.public,
            "packet" to sent.getJSONObject("packets").getString(reader.id))
        val body=reader.crypto.open("h",msg).second
        assertEquals("",body.getString("text"))
        assertEquals("żółw.mp3",body.getJSONObject("file").getString("name"))
    }

    @Test fun changingTheHistoryEpochDropsBothMessageAndRevisionCursors() {
        val reader=Client()
        val directory=JSONObject().put("epoch","one")
        val calls=mutableListOf<String>()
        val channel=Channel("h",reader.crypto,"reader",{ _,_,_,_ -> error("write") }) { name,op,args ->
            calls.add("$name/$op")
            when(name) {
                "history" -> {
                    val epoch=directory.getString("epoch")
                    assertEquals(epoch,args.getString("epoch"))
                    if(epoch=="one" && !args.has("after")) {
                        val items=org.json.JSONArray()
                        repeat(12) { items.put(JSONObject().put("id","m$it").put("sent","time")) }
                        JSONObject().put("items",items)
                    } else {
                        if(epoch=="one") {
                            assertEquals("m11",args.getString("afterId"))
                            assertEquals("time",args.getString("after"))
                        } else assertFalse(args.has("after") || args.has("afterId"))
                        JSONObject()
                    }
                }
                "events" -> {
                    assertTrue(args.getBoolean("pending"))
                    assertFalse(args.has("before") || args.has("beforeId"))
                    JSONObject().put("more",directory.value("epoch")=="one")
                        .put("cursor",JSONObject().put("before","older").put("beforeId","rev"))
                }
                else -> error(op)
            }
        }
        val transfer=HistoryTransfer()
        assertTrue(transfer.step(channel,directory))
        assertTrue(transfer.step(channel,directory))
        directory.put("epoch","two")
        assertFalse(transfer.step(channel,directory))
        assertFalse(transfer.due(directory))
        assertEquals(listOf("history/pending","history/pending","events/list","history/pending","events/list"),calls)
    }

    private class Client {
        val id=UUID.randomUUID().toString()
        val pair=IdentityKeyPair.generate()
        val public=pair.publicKey.serialize().b64()
        val saved=Transfer(id,pair).snapshot()
        val crypto=ChatCrypto(id,pair,saved)
        val directory=JSONObject().put("id",id).put("key",public).put("bundle",crypto.bundle)
    }
    @Test fun rotatesSenderKeysAndRestrictsHistory() {
        val sender=Client()
        val reader=Client()
        reader.directory.put("senderKeys",true)
        val other=Client()
        fun message(role:String,epoch:String,extra:Boolean=false):ByteArray {
            val targets=mutableListOf(reader.directory)
            if(extra) targets.add(other.directory)
            val msg=sender.crypto.encrypt("hold",role,UUID.randomUUID().toString(),"secret","",targets,epoch=epoch)
            val packet=msg.getJSONObject("packets").getString(reader.id)
            msg.put("source",sender.id).put("key",sender.public).put("packet",packet)
                .put("origin",sender.id).put("originKey",sender.public)
            val (key,body)=reader.crypto.open("hold",msg)
            assertEquals("secret",body.getString("text"))
            if(extra) {
                val oldPacket=msg.getJSONObject("packets").getString(other.id)
                val legacy=Transfer(other.id,other.pair,other.saved).receive(sender.id,oldPacket,sender.public)
                assertArrayEquals(key,legacy.bytes("key"))
            }
            val history=reader.crypto.wrap(listOf(other.directory),key,msg.getString("signature"))
            val shared=Transfer(other.id,other.pair,other.saved).receive(reader.id,history.getString(other.id),reader.public)
            assertFalse(shared.has("senderKey"))
            return Transfer(reader.id,reader.pair,reader.saved).receive(sender.id,packet,sender.public).bytes("senderKey")
        }
        val first=message("a","one")
        assertArrayEquals(first,message("a","one"))
        assertFalse(first.contentEquals(message("b","one")))
        val next=message("a","two")
        assertFalse(first.contentEquals(next))
        assertFalse(next.contentEquals(message("a","two",true)))
        sender.crypto.forgetHold("hold")
        assertFalse(first.contentEquals(message("a","one")))
    }

    @Test fun sessionSurvivesRestartAndReorderedMessages() {
        val a=Client()
        val b=Client()
        for(peer in listOf(a,b)) peer.directory.put("senderKeys",true).put("ratchet",true)
        fun send(from:Client,to:Client,text:String):JSONObject {
            val msg=from.crypto.encrypt("group","role",UUID.randomUUID().toString(),text,"",listOf(to.directory),epoch="v1")
            return msg.put("source",from.id).put("origin",from.id).put("originKey",from.public)
                .put("key",from.public).put("packet",msg.getJSONObject("packets").getString(to.id))
        }
        val first=send(a,b,"one")
        val second=send(a,b,"two")
        assertEquals("two",b.crypto.open("group",second).second.getString("text"))
        assertEquals("one",b.crypto.open("group",first).second.getString("text"))
        val reply=send(b,a,"reply")
        assertTrue(reply.getString("packet").startsWith("qh2.v1.s."))
        assertEquals("reply",a.crypto.open("group",reply).second.getString("text"))
        val restart=ChatCrypto(b.id,b.pair,JSONObject(b.saved.toString()))
        assertEquals("one",restart.open("group",first).second.getString("text"))
        assertEquals("three",restart.open("group",send(a,b,"three")).second.getString("text"))
    }

    // A lost its session and opened another. B reads the newest message first, as chat does.
    @Test fun replyUsesTheNewestSessionAfterReadingOlderMessages() {
        val a=Client()
        val b=Client()
        for(peer in listOf(a,b)) peer.directory.put("senderKeys",true).put("ratchet",true)
        fun send(from:Client,to:Client,text:String):JSONObject {
            val msg=from.crypto.encrypt("group","",UUID.randomUUID().toString(),text,"",listOf(to.directory),epoch="v1")
            return msg.put("source",from.id).put("origin",from.id).put("originKey",from.public)
                .put("key",from.public).put("packet",msg.getJSONObject("packets").getString(to.id))
        }
        val old=send(a,b,"old").put("sent","2026-12-14T05:56:09.600986+00:00")
        a.crypto.retainSessions("group",null)
        val fresh=send(a,b,"new").put("sent","2026-12-23T14:08:38.826622+00:00")
        assertEquals("new",b.crypto.open("group",fresh).second.getString("text"))
        assertEquals("old",b.crypto.open("group",old).second.getString("text"))
        assertEquals("reply",a.crypto.open("group",send(b,a,"reply")).second.getString("text"))
        // A renewed session still reads what was sent on the previous one.
        val late=send(a,b,"late")
        b.crypto.renewSessions("group","",setOf(a.id))
        val next=send(b,a,"next")
        assertTrue(next.getString("packet").startsWith("qh2.v1.p."))
        assertEquals("next",a.crypto.open("group",next).second.getString("text"))
        assertEquals("late",b.crypto.open("group",late).second.getString("text"))
    }

    @Test fun unicodeMessageAtTheLimitKeepsReplyAndFileInsideTheEnvelope() {
        val sender=Client()
        val reader=Client()
        val text="🦊ą界".repeat(1500)
        val file=JSONObject().put("name","żółw.jpg").put("id","picture")
        val targets=listOf(reader.directory)
        val msg=sender.crypto.encrypt("h","team","m",text,"parent",targets,file)
        assertFalse(msg.toString().contains("żółw") || msg.toString().contains("🦊"))
        msg.put("source",sender.id).put("key",sender.public).put("origin",sender.id).put("originKey",sender.public)
            .put("packet",msg.getJSONObject("packets").getString(reader.id))
        val body=reader.crypto.open("h",msg).second
        assertEquals(text,body.getString("text"))
        assertEquals("parent",body.getString("reply"))
        assertEquals("żółw.jpg",body.getJSONObject("file").getString("name"))
        assertThrows(IllegalArgumentException::class.java) { sender.crypto.encrypt("h","","m",text+"a","",targets) }
        assertThrows(IllegalArgumentException::class.java) { sender.crypto.encrypt("h","","m","hello","",emptyList()) }
        assertThrows(IllegalStateException::class.java) { sender.crypto.encrypt("h","","m"," \n\t","",targets) }
        assertThrows(IllegalArgumentException::class.java) { reader.crypto.open("other",msg) }
        for(field in listOf("role","id","source","body","packet")) {
            assertThrows(field,IllegalArgumentException::class.java) { reader.crypto.open("h",msg.with(field to "invalid!")) }
        }
        assertEquals(text,reader.crypto.open("h",msg).second.getString("text"))
    }

    @Test fun faceRoundTripIsBoundToThePersonAndRevision() {
        val sender=Client()
        val reader=Client()
        val (face,key)=sender.crypto.sealFace("person","photo",listOf(reader.directory))
        val row=face.with("person" to "person","source" to sender.id,"key" to sender.public,
            "origin" to sender.id,"originKey" to sender.public,"packet" to face.getJSONObject("packets").getString(reader.id))
        for(field in listOf("id","person","source","body")) {
            assertThrows(field,IllegalArgumentException::class.java) { reader.crypto.openFace(row.with(field to "other")) }
        }
        val (opened,image)=reader.crypto.openFace(row)
        assertArrayEquals(key,opened)
        assertEquals("photo",image)
    }

    @Test fun privateQuestExcludesTheDelegatedCreatorAndEncryptsForEveryGiverDevice() {
        val creator=Client()
        val owners=listOf("creator","keeper","giver","giver","worker","member","other")
        val devices=owners.map { owner ->
            Client().directory.put("owner",owner).put("roles",org.json.JSONArray(if(owner=="member")listOf("r") else emptyList<String>()))
        }
        val group=JSONObject().put("keeper","keeper").put("devices",org.json.JSONArray(devices))
        var expected=emptySet<String>()
        val channel=Channel("h",creator.crypto,"creator",{ kind,op,args,copy ->
            assertEquals("game",kind)
            assertEquals("edit",op)
            val payload=args.getJSONObject("payload")
            assertEquals("previous",payload.getString("baseSignature"))
            assertEquals(expected,payload.getJSONObject("packets").keys().asSequence().toSet())
            assertFalse(args.toString().contains("秘密"))
            assertEquals("秘密",copy.getJSONObject("clear").getString("title"))
            assertFalse(copy.getJSONObject("args").has("payload"))
            JSONObject().put("job","saved")
        }) { name,op,_ ->
            assertEquals("chat" to "list",name to op)
            group
        }
        for(scope in listOf("private","role","all")) {
            expected=devices.filter { scope=="all" || it.value("owner") in setOf("keeper","giver","worker") ||
                scope=="role" && it.value("owner")=="member" }.map { it.getString("id") }.toSet()
            val args=JSONObject().put("visibility",scope).put("giver","giver").put("recipient","worker").put("role","r")
            val result=channel.storeEntry(args,JSONObject().put("title","秘密"),"q","previous")
            assertEquals("saved",result.job)
            assertTrue(result.signature.isNotEmpty())
        }
    }

    @Test fun historySkipsUnreadableRowsAndRetriesTheSameBatchBeforeAdvancing() {
        val source=Client()
        val reader=Client()
        val newcomer=Client()
        val directory=JSONObject().put("epoch","one").put("devices",org.json.JSONArray().put(newcomer.directory))
        val good=source.crypto.encrypt("h","","m","hello","",listOf(reader.directory))
        good.put("source",source.id).put("key",source.public).put("origin",source.id).put("originKey",source.public)
            .put("packet",good.getJSONObject("packets").getString(reader.id))
            .put("targets",org.json.JSONArray().put(newcomer.id))
        val bad=good.with("id" to "broken","packet" to "!")
        val page=JSONObject().put("items",org.json.JSONArray().put(bad).put(good))
        val calls=mutableListOf<String>()
        var fail=true
        val channel=Channel("h",reader.crypto,"reader",{ _,_,_,_ -> error("write") }) { name,op,args ->
            calls.add(op)
            when(name to op) {
                "history" to "pending" -> {
                    assertEquals(directory.value("epoch"),args.value("epoch"))
                    assertFalse(args.has("after"))
                    page
                }
                "history" to "share" -> {
                    val shared=args.rows("items").single()
                    assertEquals("m",shared.value("id"))
                    assertEquals(good.value("signature"),shared.value("signature"))
                    val packet=shared.getJSONObject("packets").getString(newcomer.id)
                    val received=good.with("origin" to reader.id,"originKey" to reader.public,"packet" to packet)
                    assertEquals("hello",newcomer.crypto.open("h",received).second.getString("text"))
                    if(fail) throw java.io.IOException()
                    JSONObject()
                }
                "events" to "list" -> {
                    assertTrue(args.getBoolean("pending"))
                    JSONObject()
                }
                else -> error(op)
            }
        }
        val transfer=HistoryTransfer()
        assertThrows(java.io.IOException::class.java) { transfer.step(channel,directory) }
        fail=false
        assertFalse(transfer.step(channel,directory))
        assertFalse(transfer.step(channel,directory))
        assertEquals(listOf("pending","share","pending","share","list"),calls)
        directory.put("epoch","two")
        assertTrue(transfer.due(directory))
        assertFalse(transfer.step(channel,directory))
        assertEquals(listOf("pending","share","list"),calls.drop(5))
    }

    @Test fun encryptedHistory() {
        val a=Client(); val b=Client(); val c=Client()
        val m=a.crypto.encrypt("g","r","id","Tekst 🔒","",listOf(a.directory,b.directory))
        val packets=m.getJSONObject("packets")
        assertFalse(m.toString().contains("Tekst"))
        m.put("source",a.id).put("key",a.public).put("origin",a.id).put("originKey",a.public)
        m.put("packet",packets.getString(a.id))
        assertEquals("Tekst 🔒",a.crypto.open("g",m).second.getString("text"))
        m.put("packet",packets.getString(b.id))
        assertThrows(Exception::class.java){ c.crypto.open("g",m) }
        val (key,text)=b.crypto.open("g",m)
        assertEquals("Tekst 🔒",text.getString("text"))
        val shared=b.crypto.wrap(listOf(c.directory),key,m.getString("signature"))
        m.put("origin",b.id).put("originKey",b.public).put("packet",shared.getString(c.id))
        assertEquals("Tekst 🔒",c.crypto.open("g",m).second.getString("text"))
        assertThrows(Exception::class.java){ c.crypto.open("other",m) }
        m.put("role","other")
        assertThrows(Exception::class.java){ c.crypto.open("g",m) }
    }
}
