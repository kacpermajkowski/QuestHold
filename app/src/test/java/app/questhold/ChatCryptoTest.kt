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
