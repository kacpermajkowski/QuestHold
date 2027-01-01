// Physical pairing by QR needs a camera. These checks begin with the transfer data.
package app.questhold

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.signal.libsignal.protocol.IdentityKeyPair
import java.util.UUID

class TransferTest {
    @Test fun restoredPairingSurvivesInvalidTransportAndAnUnexpectedSender() {
        val identity=IdentityKeyPair.generate()
        val receiver=Transfer(b,identity)
        val snapshot=receiver.snapshot().toString()
        val sender=JSONObject(from.bundle).getString("identity")
        val content=JSONObject().put("name","Żaneta 🧶").put("rooms",org.json.JSONArray())
        val envelope=from.send(receiver.bundle,fingerprint(receiver.bundle),content)
        val restored=Transfer(b,identity,JSONObject(snapshot))
        assertEquals(receiver.bundle,restored.bundle)
        assertThrows(IllegalArgumentException::class.java) { restored.receive(a,"%%%",sender) }
        assertThrows(IllegalArgumentException::class.java) { restored.receive(a,envelope,"wrong") }
        val accepted=restored.receive(a,envelope,sender)
        assertEquals("Żaneta 🧶",accepted.getString("name"))
        assertEquals(0,accepted.getJSONArray("rooms").length())
        assertThrows(IllegalStateException::class.java) { restored.receive(a,envelope,sender) }
    }
    @Test fun vaultPayloadsRoundTripAndCannotBeOpenedUnderAnotherContext() {
        val key=javax.crypto.spec.SecretKeySpec(ByteArray(32) { it.toByte() },"AES")
        for(bytes in listOf(byteArrayOf(),"👩‍🚀 łódź".toByteArray(),ByteArray(65536) { it.toByte() })) {
            val sealed=Box.seal(key,bytes,"phone")
            assertArrayEquals(bytes,Box.open(key,sealed,"phone"))
            assertThrows(javax.crypto.AEADBadTagException::class.java) {
                Box.open(key,sealed,"other")
            }
            assertThrows(javax.crypto.AEADBadTagException::class.java) {
                Box.open(key,sealed.copyOf(sealed.size-1),"phone")
            }
        }
        assertThrows(IllegalArgumentException::class.java) { Box.open(key,ByteArray(11),"phone") }
    }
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
    @Test fun contentIsBoundToItsAddress() {
        val key = randomKey()
        val content = "Nagroda".toByteArray()
        val data = Box.seal(javax.crypto.spec.SecretKeySpec(key,"AES"),content,"quest/1")
        val received = to.receive(a,send(JSONObject().put("key",key.b64())))
        val secret = javax.crypto.spec.SecretKeySpec(received.bytes("key"),"AES")
        assertArrayEquals(content,Box.open(secret,data,"quest/1"))
        assertThrows(Exception::class.java) { Box.open(secret,data,"quest/2") }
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
