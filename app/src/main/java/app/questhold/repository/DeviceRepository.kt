package app.questhold

import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject
import org.signal.libsignal.protocol.IdentityKeyPair
import java.net.URL
import java.util.UUID
import java.net.HttpURLConnection
import java.io.IOException
import org.json.JSONArray

data class Device(val id:String,val name:String,val seen:String)
data class Snapshot(val name:String, val avatar:String, val lang:String,
                    val id:String, val devices:List<Device>, val linked:Boolean)
data class Invitation(val qr:String,val label:String = "",val expiresAt:Long=0) {
    val code get() = fingerprint(qr).take(8).chunked(4).joinToString(" ")
    fun secondsLeft(now:Long=System.currentTimeMillis()):Long=((expiresAt-now+999)/1000).coerceIn(0L,300L)
}
class PairingExpired:IllegalStateException("Pairing expired")
// The request never reached the application. Queued work must survive this.
class SessionExpired:IllegalStateException("Session expired")
// The server no longer accepts this version. Behaves like a lost connection, so saved content stays readable and queued work waits.
class UpdateRequired:IOException("Update required")
class DeviceRepository(private val vault: StateStore, deviceName:String=Build.MODEL,
    hardware:String=Build.HARDWARE, version:Int=BuildConfig.VERSION_CODE,
    openConnection:(URL)->HttpURLConnection={ it.openConnection() as HttpURLConnection },
    private val now:()->Long=System::currentTimeMillis,
    private val connected:()->Boolean={true}) {
    private val local = vault.read()
    private val model = deviceName.limitText(80).ifBlank { "Android" }
    private val identity by lazy {
        if (local.has("identity")) IdentityKeyPair(local.bytes("identity"))
        else IdentityKeyPair.generate().also { local.put("identity",it.serialize().b64()); save() }
    }
    private val id get() = local.optString("id")
    private fun save() = vault.save(local)
    private val cachedLists = RepositoryLists(local, ::save, ::call, ::dropLostEdits)
    private val queue = RepositoryOutbox(local, ::save, ::authenticate, ::call, ::seal) { outdated }
    private var candidate: Pair<Invitation,String>? = null
    val relay = BuildConfig.DEBUG && BuildConfig.SUPABASE_URL.isBlank() &&
        hardware in setOf("ranchu","goldfish")
    val enabled = relay || (BuildConfig.SUPABASE_URL.startsWith("https://") && BuildConfig.SUPABASE_PUBLISHABLE_KEY.isNotBlank())
    private val endpoint = if(relay) "http://127.0.0.1:"+(System.getProperty("questhold.test.port") ?: "17841").toInt()
        else BuildConfig.SUPABASE_URL.trimEnd('/')

    private val http = RepositoryHttp(endpoint, version, openConnection, connected, local, ::save)

    fun snapshot(): Snapshot {
        val items = local.optJSONArray("devices")
        return Snapshot(local.optString("name"),local.optString("avatar"),local.optString("lang"),
            id, if(items == null) listOf(Device(id,model,"")) else
            List(items.length()) {
                val row = items.getJSONObject(it)
                Device(row.getString("device"),row.getString("label"),row.getString("seen"))
            },local.has("owner"))
    }
    fun preferences(lang:String) {
        local.put("lang",lang)
        save()
    }
    fun profile(name:String, avatar:String) {
        check(!pending())
        require(name.trim().length in 1..40)
        local.remove("pairing")
        identity
        if(avatar!=local.optString("avatar")) local.put("faceDirty",true)
        local.put("name",name.trim()).put("avatar",avatar).put("profileDirty",true)
        if (!local.has("profileKey")) local.put("profileKey",randomKey().b64())
        save()
    }
    val outdated get() = http.outdated

    private fun authenticate() {
        check(enabled)
        require(local.optString("endpoint",endpoint)==endpoint)
        local.put("endpoint",endpoint)
        if(local.optLong("until") < now() + 60000) {
            val session = if(local.has("refresh")) http.post("/auth/v1/token?grant_type=refresh_token",
                JSONObject().put("refresh_token",local.getString("refresh")))
                else http.post("/auth/v1/signup",JSONObject().put("data",JSONObject()))
            val nextId = session.getJSONObject("user").getString("id")
            require(id.isBlank() || id == nextId)
            // Validate the whole response before replacing any part of the saved session.
            val access=session.getString("access_token")
            val refresh=session.getString("refresh_token")
            val seconds=session.getLong("expires_in")
            val current=now()
            require(nextId.isNotBlank() && access.isNotBlank() && refresh.isNotBlank())
            require(seconds in 1..(Long.MAX_VALUE-current)/1000)
            val until=current+seconds*1000
            local.put("id",nextId).put("access",access).put("refresh",refresh).put("until",until)
            save()
        }
    }
    private fun rpc(op:String, args:JSONObject = JSONObject()):JSONObject {
        authenticate()
        return http.post("/rest/v1/rpc/qh_device",JSONObject().put("op",op).put("args",args),local.getString("access"))
    }
    // Last-seen times change on every check. They alone do not justify rewriting the vault.
    private fun roster()=local.value("owner") to local.rows("devices").map { device ->
        device.keys().asSequence().filter { it!="seen" }.associateWith { device.get(it).toString() }
    }.toSet()
    private fun update(response:JSONObject,always:Boolean=true,accepted:JSONObject?=null) {
        // Validate every field used by snapshot before committing a roster or consuming a pending pairing.
        val owner=response.getString("owner")
        val devices=response.getJSONArray("devices")
        for(i in 0 until devices.length()) {
            val row=devices.getJSONObject(i)
            row.getString("device")
            row.getString("label")
            row.getString("seen")
        }
        val before=roster()
        if(accepted!=null) {
            val name=accepted.getString("name")
            val key=accepted.getString("profileKey")
            local.put("name",name).put("profileKey",key).remove("pending")
        }
        local.put("owner",owner).put("devices",devices)
        if(always || roster()!=before) save()
    }
    fun sync() {
        check(local.has("name"))
        try {
            update(if(local.has("owner")) rpc("list") else rpc("register",
                JSONObject().put("key",identity.publicKey.serialize().b64()).put("label",model)),always=false)
        } catch(e:IllegalStateException) {
            if(e.message=="Device revoked") {
                local.keys().asSequence().filter{it.startsWith("cached:") || it in setOf("holds","devices","pendingOps","failedChat","edits","notes","rejections","drafts","noticed","signal","profileKey","faces","face","faceDirty")}.toList()
                    .forEach {local.remove(it)}
                local.put("revoked",true)
                shown.clear()
                faces=emptyMap()
                cachedLists.clear()
                save()
                vault.invalidateFiles(true)
            }
            throw e
        }
        syncProfile()
    }
    val revoked get()=local.optBoolean("revoked")
    private var profileCheck=0L
    private fun syncProfile() {
        val revision=local.value("profileRev")
        val args=JSONObject().put("rev",revision)
        val op=when {
            local.optBoolean("profileDirty") -> "put"
            revision.isBlank() -> "init"
            else -> "get"
        }
        val key=javax.crypto.spec.SecretKeySpec(local.bytes("profileKey"),"AES")
        val binding="qh-profile-v1/"+local.getString("owner")
        if(op!="get") {
            val clear=JSONObject().put("name",local.getString("name")).put("avatar",local.optString("avatar"))
            args.put("envelope",Box.seal(key,clear.toString().toByteArray(),binding).b64())
        }
        val response=call("profile",op,args)
        if(!response.isNull("envelope")) {
            val profile=JSONObject(String(Box.open(key,response.bytes("envelope"),binding),Charsets.UTF_8))
            val name=profile.getString("name")
            val avatar=profile.getString("avatar")
            val rev=response.getString("rev")
            local.put("name",name).put("avatar",avatar).put("profileRev",rev).remove("profileDirty")
            save()
        }
        profileCheck=now()
    }
    fun revoke(device:String) = update(rpc("revoke",JSONObject().put("device",device)))
    private var published=local.optBoolean("publishedRatchet")
    private val chat by lazy {
        val keys=local.optJSONObject("signal") ?: Transfer(id,identity).snapshot().also {local.put("signal",it);save()}
        ChatCrypto(id,identity,keys,::save)
    }
    fun call(name:String,op:String,args:JSONObject):JSONObject {
        authenticate()
        val path=if(name=="blob" && !relay) "/functions/v1/media" else "/rest/v1/rpc/qh_"+name
        return http.post(path,JSONObject().put("op",op).put("args",args),local.getString("access"))
    }
    // Reports are readable and have a function of their own. The local server takes them without the picture.
    internal fun sendReport(body:JSONObject) {
        check(!revoked)
        fun send() {
            authenticate()
            if(relay) http.post("/rest/v1/rpc/qh_report",JSONObject().put("op","send").put("args",JSONObject(body.toString()).put("picture",false)),local.getString("access"))
            else http.post("/functions/v1/report",body,local.getString("access"))
        }
        try { send() } catch(_:SessionExpired) { send() }
    }
    fun publish() {
        if(!published && local.has("owner")) {
            call("chat","publish",JSONObject().put("bundle",chat.bundle).put("senderKeys",true).put("ratchet",true))
            published=true
            local.put("publishedRatchet",true)
            save()
        }
    }
    fun registerPush(token:String) {
        authenticate()
        http.post("/rest/v1/rpc/qh_register_push",JSONObject().put("token",token),local.getString("access"))
    }
    // Events since the last call. Without a Hold, news about Holds this person lost. The place is saved first,
    // so an event is shown at most once on each device.
    internal fun notices(h:String=""):List<JSONObject> {
        val places=local.optJSONObject("noticed") ?: JSONObject()
        val args=JSONObject()
        if(h.isNotBlank()) args.put("h",h)
        if(places.has(h)) args.put("after",places.getLong(h))
        val answer=call("notify","list",args)
        // Validate the batch before advancing the cursor, or a retry would miss it.
        val items=answer.getJSONArray("items")
        val news=List(items.length()) { items.getJSONObject(it) }
        if(!places.has(h) || places.getLong(h)!=answer.getLong("latest")) {
            local.put("noticed",places.put(h,answer.getLong("latest")))
            save()
        }
        return news
    }
    internal fun setNotice(h:String,type:String,on:Boolean):JSONObject {
        check(!revoked)
        call("notify","send",JSONObject().put("h",h).put("type",type).put("on",on))
        return holds("list",JSONObject())
    }
    fun channel(h:String):Channel {
        check(!revoked){"Device revoked"}
        publish()
        return Channel(h,chat,local.getString("owner"),{ name,op,args,copy->offlineCall(h,name,op,args.put("h",h),copy) }) { name,op,args->
            offlineCall(h,name,op,args.put("h",h))
        }
    }
    val queued get() = queue.queued
    internal val outgoing get()=Outbox(local).items()
    fun resolveSend(job:String,retry:Boolean) {
        check(!revoked)
        Outbox(local).resolve(job,retry)
        save()
        if(retry) queue.flush()
    }
    internal val savedEdits get()=Outbox(local).edits()
    fun discardEdit(job:String) {
        val box=Outbox(local)
        if(box.edits().any { it.job==job && it.failed } && box.forget(job)) save()
    }
    internal val waitingEntries get()=Outbox(local).waitingEntries()
    internal val queuedChanges get()=Outbox(local).changes()
    internal val queuedJobs get()=local.rows("pendingOps").map { it.value("job") }.toSet()
    internal val refreshes get() = cachedLists.refreshes
    internal val questLists get() = cachedLists.questLists
    // Keeps a message the server refused, so it can be corrected or sent again.
    internal fun keepUnsent(change:LocalChange,reason:String) {
        val note=change.content ?: return
        val item=JSONObject().put("job",UUID.randomUUID().toString()).put("kind","chat").put("h",change.hold).put("command",change.command)
            .put("data",JSONObject().put("id",change.id).put("role",note.value("role")))
        Outbox(local).keep(item,note)
        Outbox(local).reject(item,reason)
        save()
    }
    // Versions before 0.8.26 stored only a number.
    val rejected get()=local.optInt("rejected")+rejections.size
    internal val rejections get()=Outbox(local).rejections()
    fun acknowledge(){local.remove("rejected");local.remove("rejections");save()}
    private fun seal(item:JSONObject) {
        val h=item.getString("h")
        val note=checkNotNull(Outbox(local).note(item.getString("job")))
        item.put("data",channel(h).compose(item.getJSONObject("data").getString("id"),note).put("h",h))
    }
    private fun offlineCall(h:String,name:String,op:String,args:JSONObject,copy:JSONObject?=null):JSONObject {
        val write=(name=="game" && op !in listOf("list","share")) ||
            (name=="chat" && op in setOf("send","edit","delete","pin","react"))
        if (write) return queue.submit(h, name, op, args, copy)
        val list=op=="list" && !args.has("before") && !args.has("pending") && (name=="chat" || name=="game" || name=="events")
        try {
            return if(list) cachedLists.refresh(h,name,args) else call(name,op,args)
        } catch(e:IOException) {
            if(list) return cachedLists.saved(h,name) ?: throw e
            if(name=="chat" && op=="list" && args.has("before"))return JSONObject()
            if(name=="chat" && op=="receipts" && args.has("versions"))queue.queueReceipts(h,args)
            if(op in setOf("share","receipts","presence","typing","requests"))return JSONObject()
            throw e
        }
    }
    private fun dropLostEdits(h:String,data:JSONObject) {
        val me=local.getString("owner")
        val keeper=(cachedHolds().rows("holds").find { it.value("id")==h } ?: return).keptBy(me)
        // Only the giver and the Keeper edit a quest.
        val editable=data.rows("entries").filter { keeper || it.value("giver")==me }.flatMap { listOf(it.value("id"),it.value("series")) }.toSet()
        val lost=Outbox(local).retainEditable(h,editable)
        val discarded=dropDrafts { hold,entry -> hold==h && entry.isNotBlank() && entry.substringBefore('@') !in editable }
        if(lost==0 && !discarded) return
        repeat(lost) { Outbox(local).report(h,"game","edit","no rows") }
        save()
    }
    // Unfinished forms and messages, so they survive the system closing the app.
    internal val drafts get()=local.rows("drafts")
    internal fun saveDrafts(items:List<JSONObject>) {
        if(revoked) return
        val next=JSONArray(items)
        if(next.toString()==(local.optJSONArray("drafts") ?: JSONArray()).toString()) return
        local.put("drafts",next)
        save()
    }
    private fun dropDrafts(match:(String,String)->Boolean):Boolean {
        val kept=drafts.filterNot { match(it.value("h"),it.value("entry")) }
        if(kept.size==drafts.size) return false
        local.put("drafts",JSONArray(kept))
        return true
    }
    // Written under the lock and only while access is unchanged. Screens read it without the lock.
    internal val shown=mutableStateMapOf<String,Shown>()
    // Holds whose saved files must be checked again.
    internal val accessChanged=mutableSetOf<String>()
    internal fun keepEntries(h:String,entries:List<Entry>) { shown[h]=(shown[h] ?: Shown()).copy(entries=entries) }
    internal fun keepChat(h:String,letters:List<Letter>,events:EventFeed) {
        shown[h]=(shown[h] ?: Shown()).copy(letters=letters,events=events)
    }
    // Decrypts the lists saved on this device after a restart. Sends nothing.
    internal fun openSaved(h:String) {
        if(revoked || !local.has("owner") || listOf("chat","game").none { local.has("cached:$h:$it") }) return
        val saved=Channel(h,chat,local.getString("owner"),{ _,_,_,_->throw IOException("Offline") },saved=true) { name,op,_->
            when(op) {
                "list" -> cachedLists.saved(h,name) ?: throw IOException("Not saved")
                "receipts" -> JSONObject()
                else -> throw IOException("Offline")
            }
        }
        fun <T> read(block:()->T):T?=try { block() } catch(_:Exception) { null }
        if(shown[h]?.entries==null) read { saved.entries(emptyList()) }?.let { keepEntries(h,it) }
        if(shown[h]?.letters==null) read { saved.inbox(emptyList(),CHAT_WINDOW) }?.let { letters ->
            keepChat(h,letters,read { saved.timeline(EventFeed(shown[h]?.entries.orEmpty())) } ?: EventFeed())
        }
    }
    // Pictures of the people in the shared Holds, by person. The server has only their ciphertext.
    internal var faces by mutableStateOf(savedFaces())
        private set
    private fun savedFaces():Map<String,String> {
        val saved=local.optJSONObject("faces") ?: return emptyMap()
        return saved.keys().asSequence().associateWith { saved.getJSONObject(it).value("image") }.filterValues { it.isNotEmpty() }
    }
    private var faceRetry=0L
    // Pictures never block the Holds. A failed attempt waits a minute.
    private fun syncFaces(board:JSONObject) {
        val current=board.optJSONObject("faces") ?: return
        val now=now()
        if(now<faceRetry) return
        val me=board.value("me")
        try {
            receiveFaces(current,me)
            shareFace(me,current.value(me),board.optInt("faceWaiting"))
        } catch(_:Exception) { faceRetry=now+60000 }
    }
    private fun receiveFaces(current:JSONObject,me:String) {
        val saved=local.optJSONObject("faces") ?: JSONObject()
        val people=current.keys().asSequence().filter { it!=me }.toList()
        val gone=saved.keys().asSequence().filter { it !in people }.toList()
        val missing=people.filter { saved.optJSONObject(it)?.value("id")!=current.getString(it) }
        if(gone.isEmpty() && missing.isEmpty()) return
        gone.forEach { saved.remove(it) }
        for(batch in missing.chunked(20)) for(row in faceRows(batch)) {
            // One that does not open is remembered without a picture, so it is not downloaded again.
            val image=try { chat.openFace(row).second } catch(_:Exception) { "" }
            saved.put(row.getString("person"),JSONObject().put("id",row.getString("id")).put("image",image))
        }
        local.put("faces",saved)
        save()
        faces=savedFaces()
    }
    private fun faceRows(people:List<String>)=call("faces","get",JSONObject().put("people",JSONArray(people))).rows("items")
    private fun shareFace(me:String,current:String,waiting:Int) {
        if(!local.optBoolean("faceDirty") && current.isEmpty() && local.optString("avatar").isNotEmpty()) syncProfile()
        val avatar=local.optString("avatar")
        val dirty=local.optBoolean("faceDirty")
        if(avatar.isEmpty()) {
            if(!dirty) return
            call("faces","clear",JSONObject())
            local.remove("faceDirty")
            local.remove("face")
            save()
        } else if(dirty || current.isEmpty()) {
            val (face,key)=chat.sealFace(me,sharedFace(avatar),call("faces","targets",JSONObject().put("all",true)).rows("devices"))
            call("faces","put",face)
            local.put("face",JSONObject().put("id",face.getString("id")).put("signature",face.getString("signature")).put("key",key.b64()))
                .remove("faceDirty")
            save()
        } else if(waiting>0) {
            val known=local.optJSONObject("face")?.takeIf { it.value("id")==current } ?: faceRows(listOf(me)).single().let { row ->
                JSONObject().put("id",row.getString("id")).put("signature",row.getString("signature")).put("key",chat.openFace(row).first.b64())
            }
            val targets=call("faces","targets",JSONObject()).rows("devices")
            call("faces","share",JSONObject().put("id",known.getString("id"))
                .put("packets",chat.wrap(targets,known.bytes("key"),known.getString("signature"))))
        }
    }
    fun cachedHolds():JSONObject = local.optJSONObject("holds") ?: JSONObject()
    // A preview has no membership snapshot. Never pass it through the cache and outbox reconciliation below.
    fun previewInvite(code:String):JSONObject {
        require(code.matches(Regex("[a-f0-9]{32}")))
        check(!revoked)
        if(!local.has("owner")) sync()
        authenticate()
        return http.post("/rest/v1/rpc/qh_board",JSONObject().put("op","preview")
            .put("args",JSONObject().put("code",code)),local.getString("access"))
    }
    // These changes can wait for a connection. The server rechecks access and the replaced values.
    private val deferrable=setOf("settings","leave","kick","ban","unban","cancel","approve","reject","rules","editRole","deleteRole","assign")
    fun holds(op:String,args:JSONObject):JSONObject {
        require(op!="preview")
        check(!revoked){"Device revoked"}
        if(op !in deferrable) return requestHolds(op,args)
        val item=JSONObject().put("job",UUID.randomUUID().toString()).put("kind","hold").put("h",args.getString("h"))
            .put("command",op).put("data",args.put("nick",local.getString("name")))
        try {
            queue.flush()
            call("sync","commit",item)
        } catch(_:IOException) {
            if(outdated) throw UpdateRequired()
            queue.enqueue(item)
            return JSONObject().put("queued",true)
        }
        // The change is saved even if the refresh fails.
        return try { requestHolds("list",JSONObject()) } catch(_:IOException) { cachedHolds() }
    }
    private fun requestHolds(op:String,args:JSONObject):JSONObject {
        if(!local.has("owner")) sync()
        publish()
        authenticate()
        queue.flush()
        if(local.optBoolean("profileDirty") || now()-profileCheck>12000) syncProfile()
        val previous=cachedHolds()
        args.put("nick",local.getString("name"))
        if(op=="list") args.put("tag",previous.value("tag"))
        val answer=http.post("/rest/v1/rpc/qh_board",JSONObject().put("op",op).put("args",args),local.getString("access"))
        val response=if(answer.optBoolean("unchanged")) previous else answer
        // A missing list is not a revocation of every House.
        response.getJSONArray("holds")
        val permitted=response.rows("holds").map { it.getString("id") }.toSet()
        syncFaces(response)
        val lost=Outbox(local).retain(permitted)
        val discarded=dropDrafts { h,_ -> h !in permitted }
        repeat(lost) { Outbox(local).report("","game","edit","not a member") }
        previous.rows("holds").forEach { old->
            val h=old.value("id")
            val updated=response.rows("holds").find{it.value("id")==h}
            // After rejoining, notifications start again without the events in between.
            if(h !in permitted) local.optJSONObject("noticed")?.remove(h)
            if(h !in permitted || old.optJSONArray("roles")?.toString()!=updated?.optJSONArray("roles")?.toString() ||
                old.optJSONArray("members")?.toString()!=updated?.optJSONArray("members")?.toString() || old.value("keeper")!=updated?.value("keeper")) {
                chat.forgetHold(h)
                shown.remove(h)
                accessChanged.add(h)
                cachedLists.forget(h)
                val me=response.value("me")
                if(updated==null) chat.retainSessions(h,null)
                else if(updated.value("keeper")!=me) {
                    val mine=updated.rows("members").firstOrNull { it.value("person")==me }
                    chat.retainSessions(h,mine?.strings("roles").orEmpty()+"")
                }
                local.remove("cached:$h:chat")
                local.remove("cached:$h:game")
                local.remove("cached:$h:events")
                vault.invalidateFiles(false)
            }
        }
        if(op=="list" && lost==0 && !discarded && (previous===response || previous.toString()==response.toString())) return previous
        local.put("holds",response)
        save()
        return response
    }
    fun begin(): Invitation {
        check(!local.has("name") && !pending())
        if(id.isBlank()) authenticate()
        val transfer = Transfer(id,identity)
        val expiry=now()+300000L
        val ticket = rpc("start",JSONObject().put("bundle",transfer.bundle).put("label",model)).getString("ticket")
        val invite = Invitation("qh1:$ticket:${randomKey().b64()}:${fingerprint(transfer.bundle)}",expiresAt=expiry)
        local.put("pairing",JSONObject().put("qr",invite.qr).put("expires",expiry).put("transfer",transfer.snapshot()))
        save()
        return invite
    }
    fun resumePairing(now:Long=this.now()):Invitation? {
        val session=local.optJSONObject("pairing") ?: return null
        val expiry=session.getLong("expires")
        if(expiry<=now || expiry-now>300000L || local.has("name")) {
            local.remove("pairing")
            save()
            return null
        }
        return Invitation(session.getString("qr"),expiresAt=expiry)
    }
    fun cancelPairing() {
        val session=local.remove("pairing") as? JSONObject ?: return
        save()
        // The private transfer keys are already gone. Offline tickets expire on the server.
        if(!connected())return
        val args=JSONObject().put("ticket",session.getString("qr").split(':')[1])
        try {
            authenticate()
            http.post("/rest/v1/rpc/qh_cancel_pairing",JSONObject().put("op","cancel").put("args",args),local.getString("access"))
        } catch(_:IOException) { }
          catch(_:IllegalStateException) { }
    }
    private fun pairingRpc(op:String,args:JSONObject):JSONObject {
        try { return rpc(op,args) }
        catch(e:IllegalStateException) {
            if(e.message !in setOf("query returned no rows","Sender revoked")) throw e
            local.remove("pending")
            local.remove("pairing")
            save()
            throw PairingExpired()
        }
    }
    fun inspect(qr:String):Invitation {
        require(qr.matches(Regex("qh1:[0-9a-f-]{36}:[A-Za-z0-9_-]{43}:[A-Za-z0-9_-]{43}")))
        val ticket = UUID.fromString(qr.split(':')[1]).toString()
        val result = rpc("inspect",JSONObject().put("ticket",ticket))
        val bundle = result.getString("bundle")
        require(fingerprint(bundle) == qr.substringAfterLast(':'))
        val invitation = Invitation(qr,result.getString("label"))
        candidate = invitation to bundle
        return invitation
    }
    fun grant(invitation:Invitation) {
        val (expected,bundle) = checkNotNull(candidate)
        require(expected == invitation)
        val payload = JSONObject().put("name",local.getString("name")).put("owner",local.getString("owner"))
            .put("profileKey",local.getString("profileKey"))
            .put("proof",invitation.qr.split(':')[2])
        val envelope = Transfer(id,identity).send(bundle,invitation.qr.substringAfterLast(':'),payload)
        update(rpc("grant",JSONObject().put("ticket",invitation.qr.split(':')[1]).put("envelope",envelope)))
        candidate = null
    }
    fun collect():Boolean {
        if (local.has("pending")) return finishPairing()
        val invite=resumePairing() ?: throw PairingExpired()
        val ticket = invite.qr.split(':')[1]
        val args = JSONObject().put("ticket",ticket)
        val response = pairingRpc("poll",args)
        if(response.isNull("envelope")) return false
        val transfer=Transfer(id,identity,local.getJSONObject("pairing").getJSONObject("transfer"))
        val profile = transfer.receive(response.getString("sender"),response.getString("envelope"))
        // Only a device that saw the QR knows this value. Never send it to the relay in plaintext.
        require(profile.getString("proof") == invite.qr.split(':')[2])
        profile.remove("proof")
        local.remove("pairing")
        local.put("pending",profile.put("ticket",ticket))
        save()
        return finishPairing()
    }
    fun pending() = local.has("pending")
    fun finishPairing():Boolean {
        val profile = local.getJSONObject("pending")
        val result = pairingRpc("accept",JSONObject().put("ticket",profile.getString("ticket")))
        require(profile.getString("owner") == result.getString("owner"))
        update(result,accepted=profile)
        return true
    }
}
