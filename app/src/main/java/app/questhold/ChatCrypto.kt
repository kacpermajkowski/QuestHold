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
class ChatCrypto(private val device:String,private val identity:IdentityKeyPair,private val privateKeys:JSONObject,save:()->Unit={}) {
    private val sessions=SignalSessions(identity,privateKeys,save)
    fun retainSessions(h:String,roles:Set<String>?)=sessions.retain(h,roles)
    val bundle:String get()=privateKeys.getString("bundle")
    private fun context(h:String, role:String, id:String, sender:String)="qh-chat-v1/$h/$role/$id/$sender"

    fun recipients(directory:JSONObject,role:String):List<JSONObject> = directory.rows("devices").filter {
        role.isBlank() || it.getString("owner")==directory.getString("keeper") || role in it.strings("roles")
    }
    private data class SenderKey(val generation:String,val bytes:ByteArray)
    private val roleKeys=mutableMapOf<Pair<String,String>,SenderKey>()

    @Synchronized private fun senderKey(h:String,role:String,epoch:String,targets:List<JSONObject>):ByteArray {
        val scope=h to role
        val roster=targets.map { it.getString("id")+"/"+it.getString("key") }.sorted()
        val generation=fingerprint(epoch+"/"+roster.joinToString("/"))
        val existing=roleKeys[scope]
        if(existing?.generation==generation) return existing.bytes.copyOf()
        existing?.bytes?.fill(0)
        val fresh=SenderKey(generation,randomKey())
        roleKeys[scope]=fresh
        return fresh.bytes.copyOf()
    }

    @Synchronized fun forgetHold(h:String) {
        for(scope in roleKeys.keys.filter { it.first==h }) roleKeys.remove(scope)?.bytes?.fill(0)
    }

    fun wrap(targets:List<JSONObject>,key:ByteArray,signature:String):JSONObject =
        envelopes(targets,JSONObject().put("key",key.b64()).put("signature",signature))

    private fun envelopes(targets:List<JSONObject>,content:JSONObject,h:String="",role:String=""):JSONObject {
        val packets=JSONObject()
        for(target in targets) {
            val raw=target.getString("bundle")
            val info=JSONObject(raw)
            require(info.getString("device")==target.getString("id") && info.getString("identity")==target.getString("key"))

            val peer=target.getString("id")
            val packet=if(h.isNotEmpty() && peer!=device && target.optBoolean("ratchet"))
                sessions.send(h,role,target,content)
            else Transfer(device,identity).send(raw,fingerprint(raw),content)
            packets.put(peer,packet)
        }
        return packets
    }
    fun encrypt(h:String,role:String,id:String,text:String,reply:String,targets:List<JSONObject>,file:JSONObject?=null,
                epoch:String="",sticker:String?=null):JSONObject {
        val art=Sticker.find(sticker)
        require(sticker==null || art!=null && file==null)
        require(targets.isNotEmpty() && (text.isNotBlank() || file!=null || art!=null) && text.length<=6000)
        val key=randomKey()
        val binding=context(h,role,id,device)
        val fallback=if(art!=null && text.isBlank()) "[Sticker · "+art.en+"]" else text
        val content=JSONObject().put("text",fallback).put("reply",reply).put("file",file)
        if(art!=null) content.put("sticker",art.code).put("caption",text)
        val body=Box.seal(SecretKeySpec(key,"AES"),content.toString().toByteArray(),binding).b64()
        val signature=identity.privateKey.calculateSignature("$binding/$body".toByteArray()).b64()
        val message=JSONObject().put("id",id).put("role",role.ifEmpty { null }).put("body",body)
            .put("signature",signature)
        if(epoch.isBlank()) return message.put("packets",wrap(targets,key,signature))
        val sender=senderKey(h,role,epoch,targets)
        try {
            val sealed=Box.seal(SecretKeySpec(sender,"AES"),key,"$binding/$epoch/$signature")
            val packet=JSONObject().put("signature",signature).put("epoch",epoch)
                .put("senderKey",sender.b64()).put("sealed",sealed.b64())
            val (modern,legacy)=targets.partition { it.optBoolean("senderKeys") }
            val packets=envelopes(modern,packet,h,role)
            val compatible=wrap(legacy,key,signature)
            compatible.keys().forEach { id -> packets.put(id,compatible.getString(id)) }
            return message.put("epoch",epoch).put("packets",packets)
        } finally {
            sender.fill(0)
        }
    }
    internal fun historyKey(h:String,msg:JSONObject):ByteArray {
        val binding=context(h,msg.value("role"),msg.getString("id"),msg.getString("source"))
        val signed=binding+"/"+msg.getString("body")
        require(ECPublicKey(msg.bytes("key")).verifySignature(signed.toByteArray(),msg.bytes("signature")))
        fun unwrap(received:JSONObject):ByteArray {
            require(received.getString("signature")==msg.getString("signature"))
            if(!received.has("sealed")) return received.bytes("key")
            val epoch=received.getString("epoch")
            return Box.open(SecretKeySpec(received.bytes("senderKey"),"AES"),received.bytes("sealed"),
                "$binding/$epoch/"+msg.getString("signature"))
        }
        val packet=msg.getString("packet")
        return if(packet.startsWith("qh2.")) sessions.receive(h,msg,::unwrap)
            else unwrap(Transfer(device,identity,privateKeys).receive(msg.getString("origin"),packet,msg.getString("originKey")))
    }

    fun open(h:String,msg:JSONObject):Pair<ByteArray,JSONObject> {
        val key=historyKey(h,msg)
        val binding=context(h,msg.value("role"),msg.getString("id"),msg.getString("source"))
        return key to JSONObject(String(Box.open(SecretKeySpec(key,"AES"),msg.bytes("body"),binding),Charsets.UTF_8))
    }
}
