package app.questhold

import android.app.Application
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.activity.viewModels
import com.google.zxing.BarcodeFormat
import com.journeyapps.barcodescanner.BarcodeEncoder
import kotlinx.coroutines.*
import java.io.ByteArrayOutputStream
import java.util.Locale
import org.json.JSONObject
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle

class MainActivity : ComponentActivity() {
    private val vm: AccountModel by viewModels()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if(savedInstanceState==null) vm.link(intent)
        // Always light symbols on the system bars. "auto" keeps the system's shade behind the navigation buttons.
        val shade=android.graphics.Color.argb(0x80,0x1b,0x1b,0x1b)
        enableEdgeToEdge(SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),SystemBarStyle.auto(shade,shade) { true })
        setContent { QuestHold(vm) }
        lifecycleScope.run {
            launch {
                repeatOnLifecycle(Lifecycle.State.RESUMED) {
                    withContext(Dispatchers.IO) {
                        applicationContext.clearFilePreviews()
                        Reminders.resumeBlocked(applicationContext)
                    }
                    while (isActive) {
                        delay(3500)
                        vm.checkNotifications()
                        vm.pollLocal()
                    }
                }
            }
        }
    }
    override fun onStart() {
        super.onStart()
        Diagnostics.note(Trace.OPENED)
    }
    // Also after the permission dialog and the settings of the phone.
    override fun onResume() {
        super.onResume()
        vm.checkNotifications()
    }
    override fun onStop() {
        super.onStop()
        Diagnostics.note(Trace.LEFT)
        vm.storeDrafts()
    }
    override fun onNewIntent(intent:android.content.Intent) {
        super.onNewIntent(intent)
        vm.link(intent)
    }
}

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
    internal val drafts=EntryDrafts()
    private val composers=mutableMapOf<String,ChatComposer>()
    // Recordings left by a process that ended early.
    init { app.cacheDir.listFiles()?.filter { it.name.startsWith("voice-") }?.forEach { it.delete() } }
    internal fun composer(h:String,create:()->ChatComposer)=composers.getOrPut(h,create)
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
        val items=drafts.unsaved()+composers.mapNotNull { (h,composer) -> composer.store(h) }
        viewModelScope.launch(NonCancellable) {
            try { io.withLock { withContext(Dispatchers.IO) { repo.saveDrafts(items) } } }
            catch(e:CancellationException) { throw e }
            catch(_:Exception) { /* The draft is still in memory. */ }
        }
    }
    private fun restoreDrafts() {
        val items=repo.drafts
        drafts.restore(items,repo.savedEdits)
        items.filter { it.value("kind")=="chat" }.forEach { item -> composer(item.value("h")) { ChatComposer("").apply { restore(item) } } }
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
            drafts.retain(value)
            val ids=value.rows("holds").map { it.value("id") }.toSet()
            composers.filterKeys { it !in ids }.values.forEach(ChatComposer::release)
            composers.keys.retainAll(ids)
            if(value.rows("holds").none { it.value("id")==hostIn && it.keptBy(value.value("me")) })hostIn=""
            changes.removeAll { it.hold !in ids }
        }
    // Returns the ID of the entry, or null when nothing was sent.
    internal fun saveDraft(draft:EntryDraft,command:EntryCommand,current:Entry?=null):String? {
        if(drafts[draft.key]!==draft || draft.submitting)return null
        draft.submitting=true
        draft.failure=null
        val id=if(draft.entryId.isBlank() || current?.upcoming?.isNotEmpty()==true)java.util.UUID.randomUUID().toString() else draft.entryId
        if(draft.entryId.isNotBlank())command.args.put("scope","future")
        current?.let { command.args.nameDay(it) }
        // The form closes at once. It returns with the reason if the server refuses.
        change(LocalChange(draft.key.hold,"game",if(draft.entryId.isBlank())"new" else "edit",id,command.args,command.clear),
            {storeEntry(command.args,command.clear,draft.entryId,draft.original,draft.saved?.job,id).also { signatures[id]=it.signature }.job},
            {draft.failure=it;draft.submitting=false}) {closeDraft(draft);draft.submitting=false}
        return id
    }
    // Versions sent from here that no list includes yet. The next edit of the same entry builds on them.
    private val signatures=java.util.concurrent.ConcurrentHashMap<String,String>()
    // Changes a quest without its form.
    // An upcoming day gets a row with the new "id".
    internal fun revise(item:Entry,command:EntryCommand,id:String=item.id) {
        val h=item.row.value("h").ifBlank { active }
        change(LocalChange(h,"game","edit",id,command.args,command.clear,item.title),{
            val base=signatures[id] ?: item.row.optJSONObject("data")?.value("signature")?.ifEmpty { null }
            storeEntry(command.args,command.clear,item.id,base,ref=id).also { signatures[id]=it.signature }.job
        })
    }
    // Takes back the last edit of a repeating quest. The server kept all its days as they were, and "before" has them here.
    internal fun restore(h:String,id:String,title:String,before:List<Entry>)=
        change(LocalChange(h,"game","restore",id,title=title,before=before),{
            signatures.remove(id)
            game("restore",id,JSONObject(),title).getString("job")
        })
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
                composers[h]?.unsent?.add(note) ?: note.recording.file.delete()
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
        composers.values.forEach(ChatComposer::release)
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
        signatures.keys.retainAll(changes.filter { it.command in setOf("new","edit") }.map { it.id }.toSet())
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
        restoreDrafts()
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

@Composable
fun QuestHold(vm:AccountModel) {
    val profile = vm.state
    val pl = (profile?.lang.orEmpty().ifEmpty { Locale.getDefault().language }) == "pl"
    fun t(p:String,e:String) = if(pl) p else e
    val colors = holdColors
    val scan = rememberLauncherForActivityResult(ScanCode(pl)) { it?.let(vm::scan) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { it?.let(vm::avatar) }
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    var asking by remember { mutableStateOf<Confirmation?>(null) }
    fun leavePanel(leave:()->Unit) {
        if(vm.unsaved) asking=Confirmation(t("Odrzucić zmiany?","Discard changes?"),yes=t("Odrzuć","Discard"),danger=true,action=leave)
        else leave()
    }
    val intro = vm.introCard
    LaunchedEffect(vm.active,vm.detail,vm.panel,intro!=null) { Diagnostics.note(if(intro!=null)Trace.INTRO else screenTrace(vm.active,vm.detail,vm.panel)) }
    val invitation = vm.qr
    BackHandler(enabled = invitation != null && !vm.busy) { vm.cancelLink() }
    // Outside a Hold the first one decides, so the own color stays the same for people with one Hold.
    val people=remember(vm.groups,vm.active) { peopleColors(vm.groups.rows("holds").run { find { it.value("id")==vm.active } ?: firstOrNull() }?.let { EntryAudience(it).people.keys }.orEmpty()) }
    CompositionLocalProvider(LocalFaces provides vm.faces,LocalPeople provides people,LocalGuides provides vm.guides) { MaterialTheme(colorScheme=colors,shapes=holdShapes,typography=holdType) {
        Surface(color=colors.background,modifier=Modifier.fillMaxSize().guideTouch(vm.guides)) {
            val scroll = rememberScrollState()
            val ready = profile!=null && profile.name.isNotBlank() && invitation==null && intro==null
            GuideHost(vm.guides,pl,!ready || vm.outdated || vm.entryTarget!=null || vm.feedback.page!=null || vm.confirm!=null || asking!=null,vm.busy && !vm.quiet) { (it==GuidePlace.PROFILE)==vm.panel }
            val showBack=ready && vm.online && (vm.active.isNotEmpty() || vm.detail.isNotEmpty())
            BackHandler(enabled=showBack) { vm.back() }
            LaunchedEffect(vm.active,vm.detail,profile?.name) { scroll.scrollTo(0) }
            val chosen=vm.houses.find {it.value("id")==vm.active}
            val root=ready && chosen!=null && vm.detail in sections
            var search by remember(vm.active,vm.detail){mutableStateOf(false)}
            var editingEntry by remember(vm.active,vm.detail){mutableStateOf(false)}
            val emojis=remember(vm.active,vm.detail){EmojiPanelState()}
            val states=androidx.compose.runtime.saveable.rememberSaveableStateHolder()
            // Under the open panel nothing can be tapped or read aloud.
            val covered=if(vm.panel)Modifier.clearAndSetSemantics {} else Modifier
            if(profile!=null && intro!=null)Box(Modifier.safeDrawingPadding().imePadding()) {
                IntroCards(vm,profile,pl,intro) { picker.launch("image/*") }
            // The first cards follow the opened profile at once, without the empty app before them.
            } else if(profile!=null || vm.error || vm.intro.step==IntroStep.DONE && vm.notified)Column(Modifier.safeDrawingPadding().imePadding()) {
                if(vm.revoked){
                    Text(t("To urządzenie zostało odłączone. Aby połączyć je ponownie, wyczyść dane aplikacji i zeskanuj nowy kod QR.",
                        "This device has been unlinked. Clear app data and scan a new QR code to link again."),Modifier.padding(22.dp))
                    return@Column
                }
                if(!editingEntry)Row(Modifier.then(if(vm.detail=="board")Modifier.endsTyping() else Modifier).fillMaxWidth().padding(horizontal=6.dp).heightIn(min=50.dp),verticalAlignment=Alignment.CenterVertically) {
                  Box(Modifier.weight(1f)) {
                   Row(Modifier.fillMaxWidth().then(covered),verticalAlignment=Alignment.CenterVertically) {
                    @Composable fun hostSwitch() {
                        if(chosen?.keptBy(vm.groups.value("me"))!=true) return
                        val on=chosen.hosting(vm.groups.value("me"))
                        Box(Modifier.guide(Tip.HOST)) { RoundIcon("shield",t("Tryb Gospodarza","Host mode"),fill=if(on)colors.primary else colors.surfaceContainerHighest,
                            ink=if(on)colors.onPrimary else colors.onSurface,on=on,click=vm::switchHost) }
                    }
                    if(root) {
                        var switch by remember { mutableStateOf(false) }
                        Box(Modifier.weight(1f)) {
                            Row(Modifier.heightIn(min=50.dp).clip(rowShape).clickable{switch=true}.padding(start=8.dp,end=12.dp),
                                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                HoldIcon(chosen!!.value("icon"))
                                Text(chosen.value("title"),Modifier.weight(1f,false),maxLines=1,overflow=TextOverflow.Ellipsis,fontWeight=FontWeight.Bold)
                                Glyph("down",16)
                            }
                            HoldMenu(switch,{switch=false}) {
                                vm.groups.rows("holds").forEach { group ->
                                    DropdownMenuItem(text={ Text(group.value("title"),maxLines=2,overflow=TextOverflow.Ellipsis) },
                                        leadingIcon={HoldIcon(group.value("icon"),28)},
                                        trailingIcon={if(group.value("id")==vm.active)ChosenMark()},
                                        onClick={switch=false;vm.active=group.value("id");vm.notice="";vm.error=false})
                                }
                                HorizontalDivider()
                                DropdownMenuItem(text={Text(t("Wszystkie Domy","All Houses"))},onClick={switch=false;vm.back()})
                                DropdownMenuItem(text={Text(t("Odśwież","Refresh"))},onClick={switch=false;vm.hold("list")})
                            }
                        }
                        hostSwitch()
                        if(vm.detail.isNotBlank() && !editingEntry) RoundIcon(if(search)"close" else "search",
                            if(search)t("Zamknij wyszukiwanie","Close search") else t("Szukaj","Search"),if(search)17 else 19){search=!search}
                    } else {
                    if(showBack) RoundIcon("left",t("Wstecz","Back"),click=vm::back) else Image(androidx.compose.ui.res.painterResource(R.drawable.mark),null,Modifier.padding(horizontal=7.dp).size(30.dp))
                    val selected=chosen
                    if(ready && vm.online && selected!=null) {
                        Spacer(Modifier.width(4.dp))
                        HoldIcon(selected.value("icon"),30)
                        Spacer(Modifier.width(8.dp))
                    }
                    val label=if(ready && selected!=null) selected.optString("title") else "Ganek"
                    Text(label,Modifier.weight(1f),fontWeight=FontWeight.Bold,fontSize=17.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                    if(ready && vm.online)hostSwitch()
                    }
                    if(profile!=null && !ready) {
                        Action(if(pl) "English" else "Polski",enabled=!vm.busy,weight=Weight.TONE){vm.prefs(if(pl) "en" else "pl")}
                    } else if(profile!=null && vm.online && !root) RoundIcon("refresh",t("Odśwież","Refresh"),18,!vm.busy){vm.hold("list")}
                   }
                   if(vm.panel) Box(Modifier.matchParentSize().tapOutside { leavePanel { vm.closePanel() } })
                  }
                  // Only the picture shows the press. A round button would cut its corners.
                  if(profile!=null && ready) {
                      val press=remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                      Box(Modifier.size(48.dp).clickable(press,null,role=Role.Button) {
                          if(vm.panel) leavePanel { vm.closePanel() }
                          else { focus.clearFocus();vm.openPanel() }
                      }.semantics { contentDescription=if(vm.panel)t("Zamknij","Close") else t("Profil","Profile") },contentAlignment=Alignment.Center) {
                          Box(Modifier.size(36.dp).clip(if(vm.panel)CircleShape else personShape(36)).indication(press,ripple())) {
                              if(vm.panel) Disc(36,colors.primaryContainer) {Glyph("close",17,colors.quiet,true)}
                              else Avatar(profile.name,profile.avatar,36,personColor(vm.groups.value("me")))
                          }
                      }
                  }
                }
                if(vm.busy && !vm.quiet) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
                else Spacer(Modifier.height(2.dp))
                if(vm.outdated) Banner(colors.primaryContainer,Modifier.padding(horizontal=12.dp,vertical=4.dp)) { Column {
                    Detail(t("Zaktualizuj Ganek","Update Ganek"),color=colors.onPrimaryContainer,strong=true)
                    Note(t("Ta wersja jest za stara, więc wysyłanie i odświeżanie wstrzymano. Możesz przeglądać zapisane dane.",
                        "This version is too old, so sending and refreshing are paused. You can still browse saved content."),
                        color=colors.onPrimaryContainer)
                } }
                val connection=listOfNotNull(if(vm.offline && !vm.outdated)t("Offline · ostatnie zapisane dane","Offline · cached data") else null,
                    if(vm.pendingCount>0)t("Oczekujące zmiany: ","Pending changes: ")+vm.pendingCount else null)
                if(connection.isNotEmpty()) Note(connection.joinToString(" · "),Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=4.dp).background(colors.surfaceContainer,fieldShape)
                    .padding(horizontal=16.dp,vertical=8.dp))
              Box(Modifier.weight(1f).fillMaxWidth()) {
               Column(Modifier.fillMaxSize().then(covered)) {
                Column(Modifier.weight(1f)) {
                if(vm.rejected>0) RejectedChanges(vm,pl)
                vm.refusal?.let { item ->
                    Banner(colors.errorContainer,Modifier.padding(horizontal=12.dp,vertical=4.dp),{vm.refusal=null},t("Zamknij","Close")) {
                        Column(Modifier.weight(1f)) {
                            Detail(t("Cofnięto","Undone")+" · "+listOf(commandLabel(item.kind,item.command,pl),item.title).filter { it.isNotBlank() }.joinToString(" · "),color=colors.onErrorContainer,strong=true)
                            Note(problemText(item.reason,pl),color=colors.onErrorContainer)
                        }
                        Glyph("close",18,colors.onErrorContainer)
                    }
                }
                val elsewhere=vm.savedEdits.filter { it.failed && (it.hold!=vm.active || vm.detail!="board") }
                if(ready && !editingEntry && elsewhere.isNotEmpty()) Action(t("Niezapisane zmiany do sprawdzenia: ","Unsaved edits to review: ")+elsewhere.size,weight=Weight.TONE,danger=true,
                    modifier=Modifier.padding(horizontal=12.dp)) { vm.openBoard(elsewhere.first().hold) }
                if(ready && vm.detail=="board") {
                    val group=chosen
                    if(group!=null) states.SaveableStateProvider(vm.active+vm.detail){
                        EntryView(vm,group,pl,search,{search=false}){editingEntry=it}
                    }
                    return@Column
                }
                if(ready && vm.detail=="chat") {
                    val group=chosen
                    if(group!=null) key(vm.active){ ChatView(vm,group,pl,emojis,search){search=false} }
                    return@Column
                }
                if(ready && vm.online && vm.detail in setOf("invites","invite")) {
                    if(chosen!=null) Invites(vm,chosen,pl)
                    return@Column
                }
                // Not on forms.
                val live=ready && vm.online && !vm.finishingLink && (vm.detail in setOf("","members","roles","notices") || vm.detail.startsWith("role:"))
                PullToRefresh(pl,vm::reload,enabled=live) {
                Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal=12.dp,vertical=6.dp),
                    horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(8.dp)) {
                if(vm.error && !vm.panel && !vm.finishingLink && invitation==null) {
                    Text(if(profile==null) t("Nie udało się otworzyć profilu. Jeśli trwało parowanie, sprawdź połączenie.","Cannot open profile. If linking was in progress, check your connection.")
                        else problemText(vm.notice,pl),color=colors.error)
                    if(profile==null) Action(t("Spróbuj ponownie","Retry"),click=vm::load)
                }
                if(!vm.panel) when(vm.notice) {
                    "queued" -> Detail(t("Zapisano na tym urządzeniu. Zmiana zostanie wysłana po odzyskaniu sieci.",
                        "Saved on this device. The change will be sent when you’re back online."),color=LocalContentColor.current)
                    "update" -> Detail(t("Nie zapisano. Najpierw zaktualizuj aplikację.","Not saved. Update the app first."),color=colors.error)
                    "offline" -> Detail(t("Nie zapisano. Ta zmiana wymaga połączenia.","Not saved. This change needs a connection."),color=colors.error)
                }
                if(profile == null) return@Column
                if(vm.finishingLink) {
                    Heading(t("Kończenie łączenia","Finishing device link"))
                    Text(t("Zatwierdzono. Połączenie zostanie wznowione po odzyskaniu sieci.",
                        "Approved. Linking will resume when you’re connected."))
                    Action(t("Ponów teraz","Retry now"),enabled=!vm.busy,weight=Weight.TONE,click=vm::collect)
                    return@Column
                }
                if(invitation != null) {
                    var left by remember(invitation){mutableLongStateOf(invitation.secondsLeft())}
                    LaunchedEffect(invitation) {
                        while(left>0) {
                            delay(1000)
                            left=invitation.secondsLeft()
                        }
                    }
                    Heading(t("Połącz urządzenie","Link device"))
                    if(left>0) {
                        Text(t("Na połączonym telefonie wybierz „Dodaj urządzenie”. Zeskanuj kod i porównaj znaki na obu ekranach.",
                            "Select “Add device” on a linked phone. Scan the QR code and compare both displays."))
                        val bitmap = remember(invitation) { BarcodeEncoder().encodeBitmap(invitation.qr,BarcodeFormat.QR_CODE,640,640) }
                        Image(bitmap.asImageBitmap(),"QR",Modifier.size(244.dp).clip(rowShape))
                        Text(invitation.code,letterSpacing=3.sp,fontWeight=FontWeight.Bold,fontSize=24.sp)
                        val status=if(vm.error || vm.offline)t("Ponawianie połączenia","Reconnecting") else t("Czekam na zatwierdzenie","Awaiting approval")
                        Text(status+" · %d:%02d".format(left/60,left%60))
                        if(vm.error) Action(t("Ponów teraz","Retry now"),enabled=!vm.busy,weight=Weight.TONE,click=vm::collect)
                    } else Text(t("Kod wygasł.","Code expired."))
                    Action(t("Nowy kod","New code"),enabled=!vm.busy,weight=Weight.TONE,click=vm::start)
                    Action(t("Anuluj","Cancel"),enabled=!vm.busy,weight=Weight.PLAIN,click=vm::cancelLink)
                    return@Column
                }
                if(vm.online) {
                    Holds(vm,pl)
                    return@Column
                }
                ServerNote(vm,pl)
                }
                }
                }
              if(root && !editingEntry && !emojis.open) HoldTabs(vm,pl,Modifier.underKeyboard(if(vm.detail=="board")6.dp else 0.dp))
               }
               if(profile!=null && ready) ProfilePanel(vm,profile,pl,editingEntry,{picker.launch("image/*")},{scan.launch(ScanKind.DEVICE)}) { leavePanel(it) }
               if(FEEDBACK && profile!=null && ready) FeedbackLayer(vm,profile,pl,root)
              }
            }
        }
        var prompted by rememberSaveable { mutableStateOf(false) }
        if(vm.outdated && !prompted && profile!=null && intro==null) AlertDialog(onDismissRequest={prompted=true},title={Text(t("Zaktualizuj Ganek","Update Ganek"))},
            text={Text(t("Serwer wymaga nowszej wersji aplikacji. Do czasu aktualizacji możesz przeglądać zapisane dane, ale nic nie zostanie wysłane ani odświeżone.",
                "The server needs a newer version of the app. Until you update, you can browse saved content, but nothing is sent or refreshed."))},
            confirmButton={MainAnswer("OK"){prompted=true}})
        vm.confirm?.let { data ->
            AlertDialog(onDismissRequest={vm.confirm=null},title={Text(data.label)},
                text={Text(t("Potwierdź tylko wtedy, gdy oba urządzenia pokazują ten sam kod.",
                    "Confirm only if both devices show the same code.")+"\n\n"+data.code)},
                confirmButton={ MainAnswer(t("Połącz","Link"),!vm.busy){vm.approve(data)} },
                dismissButton={OtherAnswer(t("Anuluj","Cancel")){vm.confirm=null}})
        }
        ConfirmDialog(asking,pl) { asking=null }
    } }
}

@Composable fun Heading(title:String,action:@Composable ()->Unit={}) {
    // Very large text moves the action below instead of breaking the title inside a word.
    FlowRow(Modifier.fillMaxWidth().heightIn(min=48.dp),horizontalArrangement=Arrangement.SpaceBetween,itemVerticalAlignment=Alignment.CenterVertically) {
        Text(title,Modifier.padding(end=8.dp),fontSize=25.sp,lineHeight=32.sp,fontWeight=FontWeight.Bold,letterSpacing=(-0.5).sp)
        Row(verticalAlignment=Alignment.CenterVertically) { action() }
    }
}
@Composable fun Panel(content:@Composable ColumnScope.()->Unit) {
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer,cardShape).padding(horizontal=18.dp,vertical=16.dp),
        verticalArrangement=Arrangement.spacedBy(6.dp),content=content)
}
