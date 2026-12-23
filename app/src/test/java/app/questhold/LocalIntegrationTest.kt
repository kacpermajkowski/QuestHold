package app.questhold

import org.json.JSONObject
import org.junit.Test
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.signal.libsignal.protocol.IdentityKeyPair
import java.net.HttpURLConnection
import java.net.URL

class LocalIntegrationTest {
    private class Client(val name:String) {
        private fun post(path:String,body:JSONObject,token:String=""):JSONObject {
            val port=System.getProperty("questhold.test.port","17841").toInt()
            val conn=URL("http://127.0.0.1:$port/"+path).openConnection() as HttpURLConnection
            conn.requestMethod="POST"
            conn.doOutput=true
            conn.readTimeout=16000
            conn.setRequestProperty("Content-Type","application/json")
            if(token!="")conn.setRequestProperty("Authorization","Bearer "+token)
            conn.outputStream.use{it.write(body.toString().toByteArray())}
            if(conn.responseCode!=200)error(conn.errorStream.bufferedReader().readText())
            return JSONObject(conn.inputStream.bufferedReader().readText())
        }
        val auth=post("auth/v1/signup",JSONObject())
        val dev=auth.getJSONObject("user").getString("id")
        fun rpc(name:String,op:String,args:JSONObject)=post("rest/v1/rpc/qh_"+name,JSONObject().put("op",op).put("args",args),auth.getString("access_token"))
        val pair=IdentityKeyPair.generate()
        val owner=rpc("device","register",JSONObject().put("label",name).put("key",pair.publicKey.serialize().b64())).getString("owner")
        val crypto=ChatCrypto(dev,pair,Transfer(dev,pair).snapshot())
        init {rpc("chat","publish",JSONObject().put("bundle",crypto.bundle))}
        fun hold(op:String,args:JSONObject)=rpc("hold",op,args.put("nick",name))
        fun channel(h:String)=Channel(h,crypto,owner){n,o,a->rpc(n,o,a.put("h",h))}
    }
    @Test fun keeperDeliveryInspectionAndEditedReceiptsAreDistinct() {
        assumeTrue(System.getenv("QH_INTEGRATION")=="1")
        val keeper=Client("Keeper")
        val member=Client("Member")
        val h=keeper.hold("create",JSONObject().put("title","Receipts")).value("selected")
        try {
            val code=keeper.hold("invite",JSONObject().put("h",h).put("uses",1).put("review",false)).value("code")
            member.hold("join",JSONObject().put("code",code))
            val role=keeper.hold("createRole",JSONObject().put("h",h).put("title","Crew").put("color",1))
                .rows("holds").single().rows("roles").first { it.value("title")=="Crew" }.value("id")
            keeper.hold("assign",JSONObject().put("h",h).put("role",role).put("person",member.owner).put("enabled",true))
            val viewer=keeper.channel(h)
            val author=member.channel(h)
            author.send(role,"initial","","")
            val locked=viewer.inbox(emptyList(),10,emptySet(),emptySet()).single()
            assertNull(locked.payload)
            assertNull(locked.readVersion(keeper.owner,true,emptySet()))
            fun receipt()=author.directory().rows("items").single().rows("receipts").single { it.value("id")==keeper.owner }
            assertFalse(receipt().getBoolean("seen"))
            assertFalse(receipt().getBoolean("keeper"))
            val open=setOf(role)
            val viewed=viewer.inbox(listOf(locked),10,open,setOf(locked.id)).single()
            assertFalse(receipt().getBoolean("seen"))
            assertNull(viewed.readVersion(keeper.owner,true,emptySet()))
            val original=viewed.readVersion(keeper.owner,true,open)!!
            viewer.acknowledgeReads(mapOf(viewed.id to original))
            viewer.action("react",viewed.id,JSONObject().put("emoji","👍"))
            assertTrue(receipt().getBoolean("keeper"))
            assertEquals("👍",receipt().value("emoji"))
            author.send(role,"revision","",viewed.id)
            val updated=viewer.inbox(listOf(viewed),10,open,setOf(viewed.id)).single()
            assertEquals("revision",updated.text)
            viewer.acknowledgeReads(mapOf(viewed.id to original))
            assertFalse(receipt().getBoolean("seen"))
            assertFalse(receipt().getBoolean("keeper"))
            viewer.acknowledgeReads(mapOf(updated.id to updated.readVersion(keeper.owner,true,open)!!))
            assertTrue(receipt().getBoolean("seen"))
            assertTrue(receipt().getBoolean("keeper"))
        } finally { keeper.hold("delete",JSONObject().put("h",h)) }
    }

    @Test fun attachmentsRequireTheirCurrentParent() {
        assumeTrue(System.getenv("QH_INTEGRATION")=="1")
        val a=Client("Keeper")
        val b=Client("Member")
        val c=Client("Other")
        val h=a.hold("create",JSONObject().put("title","Files")).getString("selected")
        try {
            val code=a.hold("invite",JSONObject().put("h",h).put("uses",2).put("review",false)).getString("code")
            for(user in listOf(b,c)) user.hold("join",JSONObject().put("code",code))
            val sender=a.channel(h)
            val recipient=b.channel(h)
            val other=c.channel(h)
            val cipher="encrypted".repeat(12)
            fun upload():JSONObject {
                val id=java.util.UUID.randomUUID().toString()
                sender.rpc("blob","put",JSONObject().put("id",id).put("cipher",cipher))
                return JSONObject().put("id",id).put("name","file")
            }
            fun Channel.read(file:JSONObject)=rpc("blob","get",file).getString("cipher")
            val chatFile=upload()
            assertThrows(IllegalStateException::class.java){recipient.read(chatFile)}
            sender.send("","File","","",chatFile)
            assertEquals(cipher,recipient.read(chatFile))
            val sent=recipient.inbox(emptyList(),10,emptySet(),emptySet()).single()
            sender.send("","Removed file","",sent.id)
            assertThrows(IllegalStateException::class.java){recipient.read(chatFile)}
            val old=upload()
            val directory=sender.directory()
            val oldMessage=a.crypto.encrypt(h,"",java.util.UUID.randomUUID().toString(),"Legacy","",
                a.crypto.recipients(directory,""),old,directory.value("epoch"))
            sender.action("send",args=oldMessage)
            assertThrows(IllegalStateException::class.java){recipient.read(old)}
            sender.inbox(emptyList(),10,emptySet(),emptySet())
            assertEquals(cipher,recipient.read(old))

            val photo=upload()
            val audio=upload()
            val unused=upload()
            val rule=JSONObject().put("id","sound").put("type","cycle").put("min",15).put("sound","custom")
            val config=JSONObject().put("notify",true).put("sound",true).put("alarms",org.json.JSONArray().put(rule))
            val data=JSONObject().put("kind","quest").put("visibility","private").put("recipient",b.owner)
                .put("giver",a.owner).put("config",config)
            val clear=JSONObject().put("title","Private quest").put("audio",unused)
                .put("sounds",JSONObject().put("sound",audio).put("obsolete",unused))
            clear.putDescription(listOf(Bubble(file=photo)))
            sender.storeEntry(data,clear,"")
            val entry=recipient.entries(emptyList()).single()
            for(file in listOf(photo,audio)) {
                assertEquals(cipher,recipient.read(file))
                assertThrows(IllegalStateException::class.java){other.read(file)}
            }
            assertThrows(IllegalStateException::class.java){recipient.read(unused)}
            sender.storeEntry(data.put("recipient",c.owner),clear,entry.id)
            assertThrows(IllegalStateException::class.java){recipient.read(photo)}
            assertEquals(cipher,other.read(audio))
            sender.game("remove",entry.id)
            assertThrows(IllegalStateException::class.java){other.read(audio)}
        } finally { a.hold("delete",JSONObject().put("h",h)) }
    }

    @Test fun timelineSurvivesEditsDeletionAndRoleChanges() {
        assumeTrue(System.getenv("QH_INTEGRATION")=="1")
        val a=Client("Keeper")
        val b=Client("Member")
        val h=a.hold("create",JSONObject().put("title","History")).getString("selected")
        try {
            val code=a.hold("invite",JSONObject().put("h",h).put("uses",1).put("review",false)).getString("code")
            b.hold("join",JSONObject().put("code",code))
            val role=a.hold("createRole",JSONObject().put("h",h).put("title","Crew").put("color",1))
                .rows("holds").single().rows("roles").first { it.value("title")=="Crew" }.value("id")
            fun assign(enabled:Boolean) {
                a.hold("assign",JSONObject().put("h",h).put("role",role).put("person",b.owner).put("enabled",enabled))
            }
            val author=a.channel(h)
            val viewer=b.channel(h)
            val transfer=HistoryTransfer()
            repeat(13) { author.send(role,"Earlier $it","","") }
            assertFalse(transfer.step(author,author.directory()))
            assertFalse(transfer.due(author.directory()))
            assign(true)
            val granted=author.directory()
            assertTrue(transfer.due(granted))
            assertTrue(transfer.step(author,granted))
            assertFalse(transfer.step(author,granted))
            val received=viewer.inbox(emptyList(),20,emptySet(),emptySet())
            assertEquals((0..12).map { "Earlier $it" }.toSet(),received.map { it.text }.toSet())
            assertTrue(author.directory(20).rows("items").all { msg ->
                msg.rows("receipts").none { it.optBoolean("seen") }
            })
            assign(false)
            assertTrue(viewer.inbox(received,20,emptySet(),emptySet()).all { it.payload==null })
            assertThrows(IllegalStateException::class.java) {
                author.rpc("history","pending",JSONObject().put("epoch",granted.value("epoch")))
            }
            fun post(title:String,id:String="",restricted:Boolean=true) {
                val args=JSONObject().put("giver",a.owner).put("kind","quest").put("config",JSONObject())
                    .put("visibility",if(restricted)"role" else "all")
                if(restricted) args.put("role",role)
                author.storeEntry(args,JSONObject().put("title",title),id)
            }
            fun Channel.feed()=timeline(EventFeed()).letters(me,null,emptyMap(),false,20)
            post("Original")
            val id=author.entries(emptyList()).single().id
            post("Updated",id)
            assertEquals("Quest created · Original",author.feed().single().text)
            author.game("complete",id)
            author.game("remove",id)
            assertTrue(author.entries(emptyList()).isEmpty())
            assertEquals(setOf("Quest created · Original","Completed · Updated"),author.feed().map { it.text }.toSet())
            val hidden=viewer.timeline(EventFeed())
            assertTrue(hidden.entries.isEmpty())
            assertEquals(2,hidden.hidden.size)
            assertTrue(hidden.hidden.all { it.keys().asSequence().toSet()==setOf("id","role","sent") && it.value("role")==role })
            assign(true)
            author.feed()
            val recovered=viewer.feed()
            assertEquals(2,recovered.size)
            assertTrue(recovered.all { it.raw.getBoolean("removed") })
            assign(false)
            assertTrue(viewer.timeline(EventFeed()).entries.isEmpty())
            post("Once public",restricted=false)
            val publicId=author.entries(emptyList()).single().id
            post("Narrowed",publicId)
            assertTrue(viewer.timeline(EventFeed()).entries.isEmpty())
            author.game("remove",publicId)
            assertTrue(viewer.timeline(EventFeed()).entries.isEmpty())
        } finally { a.hold("delete",JSONObject().put("h",h)) }
    }

    @Test fun encryptedJourney(){
        assumeTrue(System.getenv("QH_INTEGRATION")=="1")
        val a=Client("A")
        val b=Client("B")
        val h=a.hold("create",JSONObject().put("title","Integration")).getString("selected")
        try {
            val code=a.hold("invite",JSONObject().put("h",h).put("uses",1).put("review",false)).getString("code")
            b.hold("join",JSONObject().put("code",code))
            val first=a.channel(h)
            val second=b.channel(h)
            first.send("","secret 🔒","","")
            assertEquals("secret 🔒",second.inbox(emptyList(),10,emptySet(),emptySet()).single().text)
            first.send("","newer","","")
            val newest=second.inbox(emptyList(),1,emptySet(),emptySet()).single()
            val cursor=ChatCursor(newest.raw)
            val epoch=newest.raw.getString("epoch")
            val older=second.inbox(emptyList(),1,emptySet(),emptySet(),cursor,epoch).single()
            assertEquals("secret 🔒",older.text)
            assertFalse(older.receipts.any { it.value("id")==b.owner && it.optBoolean("seen") })
            first.action("pin",older.id)
            kotlinx.coroutines.runBlocking {
                val search=HistorySearch()
                search.scan(cursor,HistoryFilter("secret",true,false),false,emptySet()) { before ->
                    second.inbox(emptyList(),HISTORY_PAGE,emptySet(),emptySet(),before,epoch)
                }
                assertEquals(older.id,search.hits.single().id)
                search.markVisible(second,setOf(older.id))
            }
            val read=first.inbox(emptyList(),5,emptySet(),emptySet()).first { it.id==older.id }
            assertTrue(read.receipts.any { it.value("id")==b.owner && it.optBoolean("seen") })
            first.storeEntry(JSONObject().put("giver",a.owner).put("kind","quest").put("visibility","all")
                .put("config",JSONObject().put("reward",true)),JSONObject().put("title","task").put("reward","prize"),"")
            val task=second.entries(emptyList()).single()
            assertEquals("task",task.title)
            second.game("complete",task.id)
            val entries=first.entries(emptyList())
            val prize=entries.first {it.kind=="reward"}
            val links=EntryLinks(entries)
            val archived=links.source(prize)!!
            assertEquals(task.id,archived.id)
            assertTrue(archived.closed)
            assertEquals(prize.id,links.outcome(archived,"reward")?.id)
            assertEquals("prize",prize.title)
            first.game("start",prize.id)
            second.game("contest",prize.id)
            second.game("start",prize.id)
            assertEquals("redeemed",first.entries(emptyList()).first {it.kind=="reward"}.state)
        } finally { a.hold("delete",JSONObject().put("h",h)) }
    }
}
