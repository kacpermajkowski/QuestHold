package app.questhold

import org.json.JSONObject
import org.signal.libsignal.protocol.IdentityKeyPair
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class ChatCryptoTest {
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

    @Test fun encryptedStickerSupportsCaptionsAndOlderReaders() {
        val sender=Client()
        val reader=Client()
        for(caption in listOf("","Well done")) {
            val msg=sender.crypto.encrypt("g","r","id",caption,"parent",listOf(reader.directory),sticker="cheer")
            assertFalse(msg.has("sticker"))
            msg.put("source",sender.id).put("key",sender.public).put("origin",sender.id).put("originKey",sender.public)
            msg.put("packet",msg.getJSONObject("packets").getString(reader.id))
            val (key,body)=reader.crypto.open("g",msg)
            val letter=Letter(msg,body,key)
            assertEquals(Sticker.CHEER,letter.sticker)
            assertEquals(caption,letter.caption)
            assertEquals("parent",body.getString("reply"))
            assertEquals(caption.ifEmpty { "Brawo" },letter.summary(true))
            assertTrue(body.getString("text").isNotBlank())
        }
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
