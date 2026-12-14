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
