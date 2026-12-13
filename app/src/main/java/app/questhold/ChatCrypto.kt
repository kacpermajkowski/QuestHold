package app.questhold

import org.json.JSONObject
import org.signal.libsignal.protocol.IdentityKeyPair
import org.signal.libsignal.protocol.ecc.ECPublicKey
import javax.crypto.spec.SecretKeySpec

internal fun JSONObject.value(key:String)=if(isNull(key)) "" else getString(key)
internal fun JSONObject.strings(key:String):Set<String> {
    val array=optJSONArray(key) ?: return emptySet()
    return (0 until array.length()).map { array.getString(it) }.toSet()
}

// A new content key for every message revision. Signal pre-key messages carry only
// the key and its binding to the signed ciphertext, never chat text.
class ChatCrypto(private val device:String,private val identity:IdentityKeyPair,private val privateKeys:JSONObject) {
    val bundle:String get()=privateKeys.getString("bundle")
    private fun context(h:String, role:String, id:String, sender:String)="qh-chat-v1/$h/$role/$id/$sender"

    fun recipients(directory:JSONObject,role:String):List<JSONObject> = directory.rows("devices").filter {
        role.isBlank() || it.getString("owner")==directory.getString("keeper") || role in it.strings("roles")
    }
    fun wrap(targets:List<JSONObject>,key:ByteArray,signature:String):JSONObject {
        val packets=JSONObject()
        for(target in targets) {
            val raw=target.getString("bundle")
            val info=JSONObject(raw)
            require(info.getString("device")==target.getString("id") && info.getString("identity")==target.getString("key"))
            val content=JSONObject().put("key",key.b64()).put("signature",signature)
            packets.put(target.getString("id"),Transfer(device,identity).send(raw,fingerprint(raw),content))
        }
        return packets
    }
    fun encrypt(h:String,role:String,id:String,text:String,reply:String,targets:List<JSONObject>,file:JSONObject?=null):JSONObject {
        require(targets.isNotEmpty() && (text.isNotBlank() || file!=null) && text.length<=6000)
        val key=randomKey()
        val binding=context(h,role,id,device)
        val content=JSONObject().put("text",text).put("reply",reply).put("file",file)
        val body=Box.seal(SecretKeySpec(key,"AES"),content.toString().toByteArray(),binding).b64()
        val signature=identity.privateKey.calculateSignature("$binding/$body".toByteArray()).b64()
        return JSONObject().put("id",id).put("role",role.ifEmpty { null }).put("body",body)
            .put("signature",signature).put("packets",wrap(targets,key,signature))
    }
    fun open(h:String,msg:JSONObject):Pair<ByteArray,JSONObject> {
        val binding=context(h,msg.value("role"),msg.getString("id"),msg.getString("source"))
        val signed=binding+"/"+msg.getString("body")
        require(ECPublicKey(msg.bytes("key")).verifySignature(signed.toByteArray(),msg.bytes("signature")))
        val received=Transfer(device,identity,privateKeys).receive(msg.getString("origin"),msg.getString("packet"),msg.getString("originKey"))
        require(received.getString("signature")==msg.getString("signature"))
        val key=received.bytes("key")
        return key to JSONObject(String(Box.open(SecretKeySpec(key,"AES"),msg.bytes("body"),binding),Charsets.UTF_8))
    }
}
