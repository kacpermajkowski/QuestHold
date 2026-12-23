package app.questhold

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.signal.libsignal.protocol.IdentityKeyPair
import java.util.UUID

class TransferTest {
    private val a = UUID.randomUUID().toString()
    private val b = UUID.randomUUID().toString()
    private val from = Transfer(a,IdentityKeyPair.generate())
    private val to = Transfer(b,IdentityKeyPair.generate())
    private fun send(obj: JSONObject) = from.send(to.bundle, fingerprint(to.bundle), obj)

    @Test fun envelopeCannotBeReceivedTwice() {
        val envelope = send(JSONObject().put("name","Zoë"))
        assertEquals("Zoë",to.receive(a,envelope).getString("name"))
        assertThrows(IllegalStateException::class.java) { to.receive(a,envelope) }
    }
    @Test fun rewardBeforeRecipientKnown() {
        val key = randomKey()
        val content = "Nagroda".toByteArray()
        val data = Box.seal(javax.crypto.spec.SecretKeySpec(key,"AES"),content,"reward/1")
        val received = to.receive(a,send(JSONObject().put("key",key.b64())))
        val secret = javax.crypto.spec.SecretKeySpec(received.bytes("key"),"AES")
        assertArrayEquals(content,Box.open(secret,data,"reward/1"))
        assertThrows(Exception::class.java) { Box.open(secret,data,"reward/2") }
    }
    @Test fun rejectReplacedBundle() {
        assertThrows(IllegalArgumentException::class.java) { from.send(to.bundle,"bad",JSONObject()) }
    }
    @Test fun rejectWrongDevice() {
        val other = Transfer(b,IdentityKeyPair.generate())
        other.bundle
        val envelope = send(JSONObject())
        assertThrows(Exception::class.java) { other.receive(a,envelope) }
    }
}
