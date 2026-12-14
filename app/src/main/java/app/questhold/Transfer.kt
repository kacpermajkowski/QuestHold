package app.questhold

import org.json.JSONObject
import org.signal.libsignal.protocol.*
import org.signal.libsignal.protocol.ecc.*
import org.signal.libsignal.protocol.kem.*
import org.signal.libsignal.protocol.state.*
import org.signal.libsignal.protocol.state.impl.InMemorySignalProtocolStore
import org.signal.libsignal.protocol.message.PreKeySignalMessage
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

fun ByteArray.b64(): String = Base64.getUrlEncoder().withoutPadding().encodeToString(this)
fun String.bytes64(): ByteArray = Base64.getUrlDecoder().decode(this)
fun JSONObject.bytes(key: String) = getString(key).bytes64()
fun fingerprint(value: String) = MessageDigest.getInstance("SHA-256").digest(value.toByteArray()).b64()
fun randomKey() = ByteArray(32).also { SecureRandom().nextBytes(it) }

object Box {
    fun seal(key: SecretKey, data: ByteArray, context: String): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        cipher.updateAAD(context.toByteArray())
        return cipher.iv + cipher.doFinal(data)
    }

    fun open(key: SecretKey, data: ByteArray, context: String): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, data, 0, 12))
        cipher.updateAAD(context.toByteArray())
        return cipher.doFinal(data, 12, data.size - 12)
    }
}

internal fun preKeyBundle(obj:JSONObject)=PreKeyBundle(obj.getInt("reg"),1,-1,null,1,ECPublicKey(obj.bytes("ec")),
    obj.bytes("a"),IdentityKey(obj.bytes("identity")),1,KEMPublicKey(obj.bytes("pq")),obj.bytes("b"))

// One-time Signal sessions for transferring secrets. Never reuse this transient store for chat.
class Transfer(private val device: String, private val identity: IdentityKeyPair, private val saved:JSONObject?=null) {
    private val reg = saved?.getInt("reg") ?: (SecureRandom().nextInt(16380) + 1)
    private val store = InMemorySignalProtocolStore(identity, reg)
    private var consumed = false
    val bundle: String by lazy {
        if(saved!=null) {
            store.storeSignedPreKey(1,SignedPreKeyRecord(saved.bytes("signed")))
            store.storeKyberPreKey(1,KyberPreKeyRecord(saved.bytes("kyber")))
            return@lazy saved.getString("bundle")
        }
        val ec = ECKeyPair.generate()
        val pq = KEMKeyPair.generate(KEMKeyType.KYBER_1024)
        val a = identity.privateKey.calculateSignature(ec.publicKey.serialize())
        val b = identity.privateKey.calculateSignature(pq.publicKey.serialize())
        val now = System.currentTimeMillis()
        store.storeSignedPreKey(1, SignedPreKeyRecord(1, now, ec, a))
        store.storeKyberPreKey(1, KyberPreKeyRecord(1, now, pq, b))
        JSONObject().put("device",device).put("reg",reg)
            .put("identity",identity.publicKey.serialize().b64())
            .put("ec",ec.publicKey.serialize().b64()).put("a",a.b64())
            .put("pq",pq.publicKey.serialize().b64()).put("b",b.b64()).toString()
    }

    fun snapshot():JSONObject = JSONObject().put("bundle",bundle).put("reg",reg)
        .put("signed",store.loadSignedPreKey(1).serialize().b64())
        .put("kyber",store.loadKyberPreKey(1).serialize().b64())

    fun send(raw: String, expectedHash: String, payload: JSONObject): String {
        require(fingerprint(raw) == expectedHash)
        val obj = JSONObject(raw)
        val address = SignalProtocolAddress(UUID.fromString(obj.getString("device")).toString(),1)
        val preKeys = preKeyBundle(obj)
        SessionBuilder(store,address).process(preKeys)
        val content = JSONObject().put("recipient",expectedHash).put("payload",payload)
        return SessionCipher(store,address).encrypt(content.toString().toByteArray()).serialize().b64()
    }

    @Synchronized fun receive(sender: String, ciphertext: String, expectedIdentity:String?=null): JSONObject {
        check(!consumed)
        val hash=fingerprint(bundle)
        val address = SignalProtocolAddress(UUID.fromString(sender).toString(),1)
        val message=PreKeySignalMessage(ciphertext.bytes64())
        require(expectedIdentity==null || expectedIdentity==message.identityKey.serialize().b64())
        val data = SessionCipher(store,address).decrypt(message)
        val obj = JSONObject(String(data,Charsets.UTF_8))
        require(obj.getString("recipient") == hash)
        consumed = true
        return obj.getJSONObject("payload")
    }
}

// Prototype for versioned role keys. Distribution of history requires a checked membership.
class RoleKeys(val scope: String) {
    private val keys = mutableMapOf<Int,ByteArray>()
    fun rotate(): Int {
        val version = (keys.keys.maxOrNull() ?: 0) + 1
        keys[version] = randomKey()
        return version
    }
    fun export() = JSONObject().put("scope",scope).put("keys",JSONObject().also { out ->
        keys.forEach { (version,key) -> out.put(version.toString(),key.b64()) }
    })
    fun restore(data: JSONObject) {
        require(data.getString("scope") == scope)
        val source = data.getJSONObject("keys")
        source.keys().forEach { keys[it.toInt()] = source.bytes(it) }
    }
    fun encrypt(id: String, version: Int, data: ByteArray) =
        Box.seal(SecretKeySpec(keys.getValue(version),"AES"),data,"$scope/$version/$id")
    fun decrypt(id: String, version: Int, data: ByteArray) =
        Box.open(SecretKeySpec(keys.getValue(version),"AES"),data,"$scope/$version/$id")
    fun clear() { keys.values.forEach { it.fill(0) }; keys.clear() }
}
