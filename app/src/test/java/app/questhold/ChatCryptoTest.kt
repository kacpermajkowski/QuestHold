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
