package app.questhold

import android.app.Application
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.questhold.account.AccountDrafts
import app.questhold.account.QuestChanges
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.Locale

class AccountModel(private val app:Application):AndroidViewModel(app) {
    private lateinit var repo:DeviceRepository
    private var stored by mutableStateOf<Snapshot?>(null)
    // A language and look just chosen, until they are saved.
    private var picked by mutableStateOf<String?>(null)
    var state:Snapshot?
        get()=picked?.let { stored?.copy(lang=it) } ?: stored
        set(value) { stored=value }
    var busy by mutableStateOf(false)
    // The saved content is already on screen, so the first refresh needs no loading bar.
    var quiet by mutableStateOf(false)
        private set
    var error by mutableStateOf(false)
    var qr by mutableStateOf<Invitation?>(null)
    var finishingLink by mutableStateOf(false)
        private set
    internal val intro=Introduction(app.getSharedPreferences("ui",0))
    internal val guides=Guides(app.getSharedPreferences("ui",0))
    // Without notifications the app stays covered.
    internal var notified by mutableStateOf(notificationsOn())
        private set
    private fun notificationsOn()=app.getSystemService(android.app.NotificationManager::class.java).areNotificationsEnabled()
    internal fun checkNotifications() {
        val on=notificationsOn()
        if(on==notified)return
        notified=on
        if(on) { intro.notified();if(state?.linked==true)Sync.run(app) }
    }
    internal val firstHouse get()=online && groups.rows("holds").isEmpty() && incoming.isEmpty()
    // Null while linking has its own screen, and when the app itself is on screen.
    internal val introCard get()=state?.let { if(qr!=null || finishingLink || revoked)null
        else introCard(intro.step,it.name.isNotBlank(),notified,intro.refused,android.os.Build.VERSION.SDK_INT>=33) }
    // Saves only what has changed, so a profile from before stays as it is.
    internal fun introduce(name:String,avatar:String) {
        val now=state ?: return
        if(now.name.isNotBlank() && name.trim()==now.name && avatar==now.avatar) { photo=null;intro.named() }
        else save(name,avatar,intro::named)
    }
    internal fun introNext() { intro.next(firstHouse);openInvite() }
    internal fun introSkip() { intro.skip(firstHouse);openInvite() }
    // Leaves the last card for the form to create or join a House.
    internal fun introOpen(page:String) {
        intro.finish()
        error=false;notice="";active="";detail=page
    }
    private fun openInvite() { if(intro.step==IntroStep.DONE && incoming.isNotEmpty()) { active="";detail="join" } }
    private var nextPairCheck=0L
    var confirm by mutableStateOf<Invitation?>(null)
    var notice by mutableStateOf("")
    var photo by mutableStateOf<String?>(null)
    val online get() = repo.enabled
    val relay get() = repo.relay
    // The profile is a panel over the open screen, not a place of its own.
    var panel by mutableStateOf(false)
        private set
    internal var panelPage by mutableStateOf(PanelPage.TILES)
        private set
    var typedName by mutableStateOf("")
    var saving by mutableStateOf(false)
        private set
    internal val unsaved get()=panel && panelPage==PanelPage.NAME && !saving &&
        state?.let { typedName.trim()!=it.name || (photo ?: it.avatar)!=it.avatar }==true
    internal fun openPanel(page:PanelPage=PanelPage.TILES) {
        if(page==PanelPage.NAME) { typedName=state?.name.orEmpty();photo=null }
        panelPage=page
        panel=true
        error=false;notice=""
    }
    internal val feedback by lazy { Feedback(app) }
    // Returns once the report has arrived. The logs leave the phone only here.
    internal suspend fun sendReport(report:Report) {
        val lang=state?.lang.orEmpty().ifEmpty { Locale.getDefault().language }
        val body=withContext(Dispatchers.IO) { reportBody(report,state?.name.orEmpty(),lang,Diagnostics.read()) }
        io.withLock { withContext(Dispatchers.IO) { repo.sendReport(body) } }
    }
    fun closePanel() { panel=false;error=false;notice="" }
    private val accountDrafts = AccountDrafts()
    internal val drafts get() = accountDrafts.quests
    private val questChanges = QuestChanges(drafts, ::closeDraft, ::change)
    // Recordings left by a process that ended early.
    init { app.cacheDir.listFiles()?.filter { it.name.startsWith("voice-") }?.forEach { it.delete() } }
    internal fun composer(h:String,create:()->ChatComposer)=accountDrafts.composer(h,create)
    internal fun closeDraft(draft:EntryDraft) {
        drafts.close(draft)
        storeDrafts()
    }
    internal fun keepDraft(draft:EntryDraft) {
        drafts.keep(draft)
        storeDrafts()
    }
    internal fun resumeDraft(item:KeptDraft) {
        drafts.resume(item,repo.savedEdits)
        storeDrafts()
    }
    internal fun discardDraft(item:KeptDraft) {
        drafts.discard(item)
        storeDrafts()
    }
    internal fun limitDrafts(h:String,editable:Set<String>) {
        if(drafts.limit(groups.value("me"),h,editable))storeDrafts()
    }
    // Drafts contain private text, so they go only into the encrypted vault.
    internal fun storeDrafts() {
        if(!::repo.isInitialized) return
        val items=accountDrafts.snapshot()
        viewModelScope.launch(NonCancellable) {
            try { io.withLock { withContext(Dispatchers.IO) { repo.saveDrafts(items) } } }
            catch(e:CancellationException) { throw e }
            catch(_:Exception) { /* The draft is still in memory. */ }
        }
    }
    private var currentGroups by mutableStateOf(JSONObject())
    // The House with Host mode on. Never saved, so a restart turns it off.
    private var hostIn by mutableStateOf("")
    internal fun switchHost() { hostIn=if(hostIn==active)"" else active }
    // The Houses with the rights to show now. "groups" always has the Keeper's full rights.
    internal val houses by derivedStateOf { groups.rows("holds").map { it.inMode(groups.value("me"),it.value("id")==hostIn) } }
    var groups:JSONObject
        get()=currentGroups
        private set(value){
            currentGroups=value
            val ids=value.rows("holds").map { it.value("id") }.toSet()
            accountDrafts.retain(value,ids)
            if(value.rows("holds").none { it.value("id")==hostIn && it.keptBy(value.value("me")) })hostIn=""
            changes.removeAll { it.hold !in ids }
        }
    internal fun saveDraft(draft: EntryDraft, command: EntryCommand, current: Entry? = null): String? =
        questChanges.save(draft, command, current)

    internal fun revise(item: Entry, command: EntryCommand, id: String = item.id) =
        questChanges.revise(item.row.value("h").ifBlank { active }, item, command, id)

    internal fun restore(h: String, id: String, title: String, before: List<Entry>) =
        questChanges.restore(h, id, title, before)
    // The person's own picture changes at once, before the server has it.
    // "state" is set after the repository exists. Asking the repository first can crash the first frame.
    internal val faces get()=state?.let { repo.faces+(groups.value("me") to it.avatar)-"" }.orEmpty()
    internal val changes=mutableStateListOf<LocalChange>()
    // Grows when everything sent so far has an answer, so open lists refresh once.
    var answered by mutableIntStateOf(0)
        private set
    internal var refusal by mutableStateOf<Rejection?>(null)
    // Shows the result immediately and sends it in the background, also after leaving the screen.
    internal fun change(item:LocalChange,send:Channel.()->String,refused:((Exception)->Unit)?=null,accepted:()->Unit={}) {
        refusal=null
        changes.add(item)
        viewModelScope.launch(NonCancellable) {
            try {
                channel(item.hold){item.job=send()}
                accepted()
            } catch(e:Exception) {
                Diagnostics.failure(Trace.CHANGE,e)
                changes.remove(item)
                if(refused!=null) refused(e)
                else refusal=Rejection(item.hold,item.kind,item.command,e.reason,item.title)
            }
            if(changes.none { it.sending }) {
                answered++
                Sync.run(getApplication())
            }
        }
    }
    internal fun sendMessage(h:String,message:ChatMessage) {
        val item=LocalChange(h,"chat",if(message.edit.isEmpty())"send" else "edit",
            message.edit.ifEmpty { java.util.UUID.randomUUID().toString() },content=message.note)
        change(item,{send(item.id,message.edit.isNotEmpty(),message.note).getString("job")},{ keepUnsent(item,it) })
    }
    internal val voices by lazy { VoicePlayer(this,app,viewModelScope) }
    // The message appears at once. The recording is uploaded first, then the message that points to it.
    internal fun sendVoice(h:String,note:VoiceNote) {
        val message=ChatMessage(note.role,"",note.reply,"",note.meta)
        val item=LocalChange(h,"chat","send",java.util.UUID.randomUUID().toString(),content=message.note)
        var uploaded:JSONObject?=null
        change(item,{
            val file=note.described(upload(getApplication(),android.net.Uri.fromFile(note.recording.file)))
            uploaded=file
            send(item.id,false,message.note.put("file",file)).getString("job")
        },{ problem ->
            val file=uploaded
            if(file==null) {
                note.problem=uploadProblem(problem)
                accountDrafts.openComposer(h)?.unsent?.add(note) ?: note.recording.file.delete()
            } else {
                note.recording.file.delete()
                keepUnsent(LocalChange(h,"chat","send",item.id,content=message.note.put("file",file)),problem)
            }
        }) { note.recording.file.delete() }
    }
    private fun keepUnsent(item:LocalChange,problem:Exception) {
        viewModelScope.launch(NonCancellable) {
            io.withLock { withContext(Dispatchers.IO) { repo.keepUnsent(item,problem.reason) } }
            counts()
        }
    }
    override fun onCleared() {
        voices.stop()
        accountDrafts.release()
    }
    // Applies a new list and drops the local changes it already includes in one step, so nothing flickers back.
    internal suspend fun <T> fetch(h:String,kind:String,read:Channel.()->T,apply:(T)->Unit) {
        var included=emptyList<LocalChange>()
        val result=channel(h) {
            val queued=repo.queuedJobs
            val done=changes.filter { it.hold==h && it.kind==kind && !it.sending && it.job !in queued }
            val before=repo.refreshes
            read().also { if(repo.refreshes!=before) included=done }
        }
        apply(result)
        changes.removeAll(included)
        questChanges.retainPendingRevisions(changes)
    }
    // What a screen can show before the server answers. Reading it never waits for the lock.
    internal fun shown(h:String)=if(::repo.isInitialized) repo.shown[h] else null
    // Waits for a part that is still being opened after a restart.
    internal suspend fun <T:Any> shown(h:String,part:(Shown)->T?):T=snapshotFlow { shown(h)?.let(part) }.filterNotNull().first()
    // Call these only while reading, under the lock.
    internal fun keepChat(h:String,letters:List<Letter>,events:EventFeed)=repo.keepChat(h,letters,events)
    internal fun quests(channel:Channel,previous:List<Entry>)=Sync.quests(getApplication(),repo,channel,previous)
    internal fun upload(h:String,slot:UploadSlot,uri:android.net.Uri,photo:Boolean,onFile:(JSONObject)->Unit) {
        if(slot.busy) return
        slot.busy=true
        slot.retrying()
        viewModelScope.launch {
            try {
                val app=getApplication<Application>()
                onFile(channel(h){upload(app,uri,photo)})
            } catch(e:CancellationException){throw e}
            catch(e:Exception){Diagnostics.failure(Trace.UPLOAD,e);slot.fail(FailedUpload(uri,photo,uploadProblem(e)))}
            finally {slot.busy=false}
        }
    }
    private var openHold by mutableStateOf("")
    var active:String
        get()=openHold
        set(value) {
            openHold=value
            // The list of Houses is no other House.
            if(value.isNotEmpty() && value!=hostIn)hostIn=""
        }
    var detail by mutableStateOf("")
    private val io = Sync.lock
    var pendingCount by mutableIntStateOf(0)
    internal var outgoing by mutableStateOf(emptyList<Outgoing>())
    internal var savedEdits by mutableStateOf(emptyList<SavedEdit>())
    fun discardEdit(job:String)=task { repo.discardEdit(job) }
    fun resolveSend(job:String,retry:Boolean)=task { repo.resolveSend(job,retry) }
    var rejected by mutableIntStateOf(0)
    internal var rejections by mutableStateOf(emptyList<Rejection>())
    internal var waitingEntries by mutableStateOf(emptyMap<String,String>())
    var revoked by mutableStateOf(false)
    // The server requires a newer app. Saved content stays readable.
    var outdated by mutableStateOf(false)
        private set
    private fun counts() {
        outdated=repo.outdated
        if(outdated) offline=true
        pendingCount=repo.queued;rejected=repo.rejected
        outgoing=repo.outgoing
        savedEdits=repo.savedEdits
        rejections=repo.rejections
        waitingEntries=repo.waitingEntries
        // Also restores queued changes after a restart.
        if(pendingCount>0) changes.addAll(repo.queuedChanges.filter { queued -> changes.none { it.job==queued.job } })
        if(repo.revoked && !revoked) {
            revoked=true; panel=false; groups=JSONObject(); active="";detail=""
            viewModelScope.launch(Dispatchers.IO){ Reminders.retain(getApplication(),emptySet()) }
        }
    }
    fun dismissConflict()=task {repo.acknowledge();counts()}
    suspend fun <T> channel(h:String,block:Channel.()->T):T = io.withLock {
        try {withContext(Dispatchers.IO) { repo.channel(h).block() }} finally { counts() }
    }
    var offline by mutableStateOf(false)
    private var nextAlertSync=0L
    private var nextDeviceCheck=0L
    suspend fun pollLocal() {
        if(!busy && (qr!=null || finishingLink)) {
            if(android.os.SystemClock.elapsedRealtime()>=nextPairCheck || qr?.secondsLeft()==0L) collect()
            return
        }
        if(busy || state?.linked!=true || revoked) return
        val deviceCheck=android.os.SystemClock.elapsedRealtime()>=nextDeviceCheck
        if(!deviceCheck && !relay && pendingCount==0 && !offline) return
        read(deviceCheck)
    }
    // Houses, members, roles, invitations and devices, straight from the server. Returns after the answer or a failure.
    suspend fun reload() = viewModelScope.launch { read(true) }.join()
    private suspend fun read(deviceCheck:Boolean) {
        try {
            io.withLock {
                val fresh = withContext(Dispatchers.IO) {
                    if(deviceCheck) {
                        nextDeviceCheck=android.os.SystemClock.elapsedRealtime()+30000
                        repo.sync()
                    }
                    repo.holds("list",JSONObject())
                }
                counts()
                if (!busy) {
                    groups = fresh
                    state = repo.snapshot()
                    if(android.os.SystemClock.elapsedRealtime()>nextAlertSync) {
                        nextAlertSync=android.os.SystemClock.elapsedRealtime()+15000
                        Sync.run(getApplication(),fresh.rows("holds").map { it.value("id") })
                    }
                    offline = false
                    if(active.isNotBlank() && fresh.rows("holds").none {it.optString("id")==active}) {
                        active=""; detail=""
                    }
                }
            }
        } catch(e:CancellationException) { throw e }
        catch(e:Exception) { Diagnostics.failure(Trace.UPDATE,e);counts();offline=true }
    }
    fun back() {
        error=false; notice=""
        when {
            detail.startsWith("role:") || detail=="createRole" -> detail="roles"
            detail=="invite" -> detail="invites" // Closes the form for a new link.
            detail in sections -> {active="";detail=""}
            detail.isNotEmpty() -> detail=""
            else -> active=""
        }
    }
    data class EntryTarget(val hold:String,val id:String)
    var entryTarget by mutableStateOf<EntryTarget?>(null)
    fun openBoard(hold:String) {
        active=hold
        detail="board"
        if(!unsaved) panel=false
        entryTarget=null
    }
    fun openEntry(hold:String,id:String) {
        openBoard(hold)
        entryTarget=EntryTarget(hold,id)
    }
    var incoming by mutableStateOf("")
    var lastInvite by mutableStateOf("")
    suspend fun previewInvite(code:String):JSONObject=io.withLock {
        withContext(Dispatchers.IO) { repo.previewInvite(code) }
    }
    fun link(intent:android.content.Intent) {
        intent.getStringExtra("hold")?.takeIf{it.matches(Regex("[0-9a-f-]{36}"))}?.let {
            val quest=intent.getStringExtra("quest")
            val page=intent.getStringExtra("page")?.takeIf { page -> page in sections || page=="members" }
            if(quest!=null && quest.matches(Regex("[0-9a-f-]{36}"))) openEntry(it,quest)
            else if(!intent.getBooleanExtra("chat",false) && page==null) openBoard(it)
            else {
                entryTarget=null
                active=it
                detail=if(intent.getBooleanExtra("chat",false))"chat" else page.orEmpty()
                if(!unsaved) panel=false
            }
        }
        val uri=intent.data ?: return
        if(uri.scheme=="questhold" && uri.host=="join" && uri.lastPathSegment?.matches(Regex("[a-f0-9]{32}"))==true) {
            incoming=uri.toString()
            if(intro.step!=IntroStep.DONE)intro.invite=incoming
            active=""; detail="join"; if(!unsaved) panel=false
        }
    }
    fun hold(op:String,args:JSONObject=JSONObject(),h:String=active) {
        val command=HoldCommand(op,args,Place(h,detail),groups)
        task {
            val result=try { repo.holds(op,command.args) }
                catch(e:java.io.IOException) {
                    // Nothing was saved. A failed refresh is already shown as offline.
                    if(op!="list") notice=e.reason
                    throw e
                }
                catch(e:IllegalStateException) {
                    if(e.message=="changed") groups=repo.holds("list",JSONObject())
                    throw e
                }
            if(result.optBoolean("queued")) {
                notice="queued"
                offline=true
            } else {
                groups=result
                offline=false
            }
            if(op=="invite") lastInvite=result.getString("code")
            if(op=="join" && InviteLink.code(incoming)==command.args.value("code")) incoming=""
            command.destination(result,Place(active,detail))?.let { active=it.hold;detail=it.detail }
            if(result.optBoolean("pending")) notice="pending"
        }
    }
    init {
        intro.invite.takeIf { it.isNotEmpty() }?.let { incoming=it;detail="join" }
        load()
    }
    fun load() = task {
        quiet = true
        repo = Sync.repository(getApplication())
        counts()
        // Recordings that never became attachments.
        getApplication<Application>().cacheDir.listFiles { file -> file.name.startsWith("voice-") }?.forEach { it.delete() }
        accountDrafts.restore(repo.drafts,repo.savedEdits)
        groups = repo.cachedHolds()
        val saved = groups.rows("holds").map { it.value("id") }
        quiet = saved.isNotEmpty()
        state = repo.snapshot()
        getApplication<Application>().rememberLanguage(repo.snapshot().lang)
        qr=repo.resumePairing()
        finishingLink=repo.pending()
        if(finishingLink) {
            completeLink()
            return@task
        }
        state = repo.snapshot()
        if(repo.enabled && repo.snapshot().name.isNotBlank()) {
            saved.sortedByDescending { it==active }.forEach(repo::openSaved)
            repo.sync()
            groups = repo.holds("list",JSONObject())
            Sync.start(getApplication())
        }
    }
    fun task(block:suspend () -> Unit) {
        if(busy) return
        busy = true
        error = false
        notice = ""
        viewModelScope.launch {
            try {
                io.withLock { withContext(Dispatchers.IO) { block() } }
                state = repo.snapshot()
            } catch(e:CancellationException) { throw e }
            catch(e:java.io.IOException) {Diagnostics.failure(Trace.ACTION,e);offline=true;error=state?.linked!=true}
            catch(e:Exception) { Diagnostics.failure(Trace.ACTION,e);error = true; notice=e.message.orEmpty() }
            finally { if(::repo.isInitialized) counts(); busy = false; quiet = false }
        }
    }
    fun save(name:String, avatar:String, saved:()->Unit={}) {
        if(busy) return
        saving = true
        task {
            try {
                repo.profile(name,avatar)
                state = repo.snapshot()
                if(panelPage==PanelPage.NAME) panelPage = PanelPage.TILES
                photo = null
                saved()
            } finally { saving = false }
            if(online) {
                repo.sync()
                groups = repo.holds("list",JSONObject())
                Sync.start(getApplication())
            }
        }
    }
    // The Keeper’s choices on their way to the server, so a switch moves at once.
    private val noticeEdits=mutableStateMapOf<String,Boolean>()
    internal fun noticeEdit(h:String,type:String)=noticeEdits["$h/$type"]
    internal fun setNotice(h:String,type:String,on:Boolean) {
        val key="$h/$type"
        noticeEdits[key]=on
        error=false;notice=""
        viewModelScope.launch(NonCancellable) {
            try {
                groups=io.withLock { withContext(Dispatchers.IO) { repo.setNotice(h,type,on) } }
                Sync.run(getApplication())
            } catch(e:CancellationException) { throw e }
            catch(e:Exception) { notice=e.reason;error=e !is java.io.IOException }
            finally { if(noticeEdits[key]==on) noticeEdits.remove(key);counts() }
        }
    }
    // Shows at once, also while something else is being sent.
    fun prefs(lang:String) {
        picked=lang
        error=false;notice=""
        viewModelScope.launch(NonCancellable) {
            try {
                io.withLock {
                    withContext(Dispatchers.IO) {
                        repo.preferences(lang)
                        getApplication<Application>().rememberLanguage(lang)
                    }
                    stored=repo.snapshot()
                }
            } catch(e:CancellationException) { throw e }
            catch(_:Exception) { error=true }
            finally { if(picked==lang) picked=null }
        }
    }
    fun start() = task {
        qr=repo.begin()
        offline=false
        nextPairCheck=android.os.SystemClock.elapsedRealtime()+5000
    }
    fun cancelLink()=task {
        repo.cancelPairing()
        qr=null
    }
    fun scan(value:String) {
        openPanel(PanelPage.DEVICES)
        task { confirm = repo.inspect(value) }
    }
    fun approve(data:Invitation) = task { repo.grant(data); confirm = null; notice = "approved" }
    fun refresh() = task { repo.sync() }
    fun remove(device:Device) = task { repo.revoke(device.id) }
    fun collect() = task { completeLink() }
    private fun completeLink() {
        nextPairCheck=android.os.SystemClock.elapsedRealtime()+7000
        val linked=try {
            repo.collect().also {
                offline=false
                // Before the linking screen closes, so nobody is asked for a profile they already have.
                if(it) { photo=null;state=repo.snapshot();intro.named() }
            }
        } catch(e:PairingExpired) {
            qr=null
            notice="expiredLink"
            return
        } finally {
            finishingLink=repo.pending()
            if(finishingLink) qr=null
        }
        if(linked) {
            qr = null
            repo.sync()
            groups=repo.holds("list",JSONObject())
            Sync.start(getApplication())
        } else notice = "waiting"
    }
    fun avatar(uri:android.net.Uri) = task {
        val src = ImageDecoder.createSource(getApplication<Application>().contentResolver,uri)
        val image = ImageDecoder.decodeBitmap(src) { decoder,info,_ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val size = info.size
            decoder.setTargetSampleSize((maxOf(size.width,size.height)/320).coerceAtLeast(1))
        }
        photo = ByteArrayOutputStream().use { image.compress(Bitmap.CompressFormat.JPEG,85,it); it.toByteArray().b64() }
    }
}
