package app.questhold

import org.json.JSONObject
import org.signal.libsignal.protocol.*
import org.signal.libsignal.protocol.message.PreKeySignalMessage
import org.signal.libsignal.protocol.message.SignalMessage
import org.signal.libsignal.protocol.state.KyberPreKeyRecord
import org.signal.libsignal.protocol.state.SessionRecord
import org.signal.libsignal.protocol.state.SignedPreKeyRecord
import org.signal.libsignal.protocol.state.impl.InMemorySignalProtocolStore

// Each operation uses a temporary store. Commit the ratchet and the verified
// history key together so a restart never consumes the only decryptable copy.
internal class SignalSessions(
    private val identity:IdentityKeyPair,
    private val keys:JSONObject,
    private val save:()->Unit
) {
    private val state=keys.optJSONObject("sessions") ?: JSONObject().also { keys.put("sessions",it) }

    private fun scope(h:String,role:String):JSONObject {
        val hold=state.optJSONObject(h) ?: JSONObject().also { state.put(h,it) }
        return hold.optJSONObject(role) ?: JSONObject().also { hold.put(role,it) }
    }

    fun retain(h:String,roles:Set<String>?) {
        val hold=state.optJSONObject(h) ?: return
        if(roles==null) state.remove(h)
        else hold.keys().asSequence().filter { it !in roles }.toList().forEach { hold.remove(it) }
    }

    private inner class Peer(val data:JSONObject,id:String,val publicKey:String,epoch:String) {
        val address=SignalProtocolAddress(id,1)
        val index="peer/$epoch/$id"
        val store=InMemorySignalProtocolStore(identity,keys.getInt("reg"))
        val cipher=SessionCipher(store,address)
        init {
            store.storeSignedPreKey(1,SignedPreKeyRecord(keys.bytes("signed")))
            store.storeKyberPreKey(1,KyberPreKeyRecord(keys.bytes("kyber")))
            val remote=IdentityKey(publicKey.bytes64())
            store.saveIdentity(address,remote)
            if(data.has(index)) {
                val record=SessionRecord(data.bytes(index))
                val known=if(record.hasSenderChain()) record.remoteIdentityKey else IdentityKey(data.bytes("identity/$index"))
                require(known==remote)
                store.storeSession(address,record)
            }
        }
        fun commit() {
            data.put(index,store.loadSession(address).serialize().b64())
            save()
        }
        // Reading an old message can bring back a session the other device no longer has.
        // Keep its key, but leave replies on the session of the newest message.
        fun received(msg:JSONObject) {
            val sent=msg.value("sent")
            val newest=data.value("at/$index")
            if(sent.isNotEmpty() && newest.isNotEmpty() && instant(sent)<instant(newest) && !msg.optBoolean("edited")) return save()
            if(sent.isNotEmpty() && (newest.isEmpty() || instant(sent)>instant(newest))) data.put("at/$index",sent)
            commit()
        }
    }

    fun send(h:String,role:String,target:JSONObject,content:JSONObject):String {
        val epoch=content.getString("epoch")
        val peer=Peer(scope(h,role),target.getString("id"),target.getString("key"),epoch)
        if(peer.store.loadSession(peer.address)?.hasSenderChain()!=true) {
            SessionBuilder(peer.store,peer.address).process(preKeyBundle(JSONObject(target.getString("bundle"))))
        }
        val message=peer.cipher.encrypt(content.toString().toByteArray())
        val type=if(message is PreKeySignalMessage) "p" else "s"
        peer.commit()
        return "qh2.$epoch.$type."+message.serialize().b64()
    }

    // The next message opens a new session. The old one can still read messages on their way.
    fun renew(h:String,role:String,devices:Set<String>) {
        val data=state.optJSONObject(h)?.optJSONObject(role) ?: return
        val current=data.keys().asSequence().filter { it.startsWith("peer/") && it.substringAfterLast('/') in devices }.toList()
        for(index in current) {
            val record=SessionRecord(data.bytes(index))
            if(!record.hasSenderChain()) continue
            data.put("identity/$index",record.remoteIdentityKey.serialize().b64())
            record.archiveCurrentState()
            data.put(index,record.serialize().b64())
            save()
        }
    }

    fun receive(h:String,msg:JSONObject,verify:(JSONObject)->ByteArray):ByteArray {
        val packet=msg.getString("packet")
        val parts=packet.split('.',limit=4)
        require(parts.size==4 && parts[0]=="qh2")
        val data=scope(h,msg.value("role"))
        val origin=msg.getString("origin")
        val publicKey=msg.getString("originKey")
        val cached="key/"+fingerprint("$origin/$publicKey/$packet/"+msg.getString("signature"))
        if(data.has(cached)) return data.bytes(cached)
        val peer=Peer(data,origin,publicKey,parts[1])
        val raw=parts[3].bytes64()
        val clear=when(parts[2]) {
            "p" -> {
                val pre=PreKeySignalMessage(raw)
                require(pre.identityKey.serialize().b64()==publicKey)
                peer.cipher.decrypt(pre)
            }
            "s" -> peer.cipher.decrypt(SignalMessage(raw))
            else -> error("Unknown Signal message")
        }
        val content=JSONObject(String(clear,Charsets.UTF_8))
        require(content.getString("epoch")==parts[1])
        val key=verify(content)
        data.put(cached,key.b64())
        peer.received(msg)
        return key
    }
}
