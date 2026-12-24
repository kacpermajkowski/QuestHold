package app.questhold

import android.app.Application
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle

class MainActivity : ComponentActivity() {
    private val vm: AccountModel by viewModels()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if(savedInstanceState==null) vm.link(intent)
        enableEdgeToEdge()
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
                        vm.pollLocal()
                    }
                }
            }
        }
    }
    override fun onStop() {
        super.onStop()
        vm.storeDrafts()
    }
    override fun onNewIntent(intent:android.content.Intent) {
        super.onNewIntent(intent)
        vm.link(intent)
    }
}

class AccountModel(private val app:Application):AndroidViewModel(app) {
    private lateinit var repo:DeviceRepository
    var state by mutableStateOf<Snapshot?>(null)
    var busy by mutableStateOf(false)
    // The saved content is already on screen, so the first refresh needs no loading bar.
    var quiet by mutableStateOf(false)
        private set
    var error by mutableStateOf(false)
    var qr by mutableStateOf<Invitation?>(null)
    var finishingLink by mutableStateOf(false)
        private set
    private var nextPairCheck=0L
    var confirm by mutableStateOf<Invitation?>(null)
    var editing by mutableStateOf(false)
    var notice by mutableStateOf("")
    var photo by mutableStateOf<String?>(null)
    val online get() = repo.enabled
    val relay get() = repo.relay
    var home by mutableStateOf(true)
    internal val drafts=EntryDrafts()
    private val composers=mutableMapOf<String,ChatComposer>()
    // Recordings left by a process that ended early.
    init { app.cacheDir.listFiles()?.filter { it.name.startsWith("voice-") }?.forEach { it.delete() } }
    internal fun composer(h:String,create:()->ChatComposer)=composers.getOrPut(h,create)
    internal fun closeDraft(draft:EntryDraft) {
        drafts.close(draft)
        storeDrafts()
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
    var groups:JSONObject
        get()=currentGroups
        private set(value){
            currentGroups=value
            drafts.retain(value)
            val ids=value.rows("holds").map { it.value("id") }.toSet()
            composers.filterKeys { it !in ids }.values.forEach(ChatComposer::release)
            composers.keys.retainAll(ids)
            changes.removeAll { it.hold !in ids }
        }
    // Returns the ID of the entry, or null when nothing was sent.
    internal fun saveDraft(draft:EntryDraft,command:EntryCommand):String? {
        if(drafts[draft.key]!==draft || draft.submitting)return null
        draft.submitting=true
        draft.failure=null
        val id=draft.entryId.ifBlank { java.util.UUID.randomUUID().toString() }
        // The form closes at once. It returns with the reason if the server refuses.
        change(LocalChange(draft.key.hold,"game",if(draft.entryId.isBlank())"new" else "edit",id,command.args,command.clear,former=former(draft.key.hold,id,command.args)),
            {storeEntry(command.args,command.clear,draft.entryId,draft.original,draft.saved?.job,id).also { signatures[id]=it.signature }.job},
            {draft.failure=it;draft.submitting=false}) {closeDraft(draft);draft.submitting=false}
        return id
    }
    // Versions sent from here that no list includes yet. The next edit of the same entry builds on them.
    private val signatures=java.util.concurrent.ConcurrentHashMap<String,String>()
    // Penalties taken back from here, so undoing shows them again before the server answers.
    private val withdrawn=mutableMapOf<String,Entry>()
    private fun former(h:String,quest:String,args:JSONObject):Entry? {
        val target=args.value("recipient")
        if(withdrawn[quest]?.recipient==target) return withdrawn.remove(quest).takeIf { args.optBoolean("restore") }
        shown(h)?.entries?.find { it.kind=="penalty" && it.row.value("parent")==quest && it.recipient!=target }?.let { withdrawn[quest]=it }
        return null
    }
    // Changes a quest without its form. "restore" also returns the penalty taken back a moment ago.
    internal fun revise(item:Entry,command:EntryCommand,restore:Boolean=false) {
        if(restore) command.args.put("restore",true)
        val h=item.row.value("h").ifBlank { active }
        change(LocalChange(h,"game","edit",item.id,command.args,command.clear,item.title,former=former(h,item.id,command.args)),{
            val base=signatures[item.id] ?: item.row.optJSONObject("data")?.value("signature")?.ifEmpty { null }
            storeEntry(command.args,command.clear,item.id,base).also { signatures[item.id]=it.signature }.job
        })
    }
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
        val message=ChatMessage(note.role,"",note.reply,"",note.meta,null)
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
    internal fun keepEntries(h:String,entries:List<Entry>)=repo.keepEntries(h,entries)
    internal fun upload(h:String,slot:UploadSlot,uri:android.net.Uri,photo:Boolean,onFile:(JSONObject)->Unit) {
        if(slot.busy) return
        slot.busy=true
        slot.retrying()
        viewModelScope.launch {
            try {
                val app=getApplication<Application>()
                onFile(channel(h){upload(app,uri,photo)})
            } catch(e:CancellationException){throw e}
            catch(e:Exception){slot.fail(FailedUpload(uri,photo,uploadProblem(e)))}
            finally {slot.busy=false}
        }
    }
    var active by mutableStateOf("")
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
            revoked=true; groups=JSONObject(); active="";detail=""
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
        if(!deviceCheck && ((!relay && pendingCount==0 && !offline) || !home || editing)) return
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
        catch(_:Exception) { counts();offline=true }
    }
    fun back() {
        error=false; notice=""
        when {
            !home -> home=true
            detail.startsWith("role:") || detail=="createRole" -> detail="roles"
            detail=="invite" -> detail="invites" // Closes the form for a new link.
            detail in sections -> {active="";detail="";entryKind=""}
            detail.isNotEmpty() -> detail=""
            else -> active=""
        }
    }
    data class EntryTarget(val hold:String,val id:String)
    var entryTarget by mutableStateOf<EntryTarget?>(null)
    // The only kind of entry the board shows, or empty for all of them.
    var entryKind by mutableStateOf("")
    fun openBoard(hold:String,kind:String="") {
        active=hold
        detail="board"
        home=true
        entryKind=kind
        entryTarget=null
    }
    fun openEntry(hold:String,kind:String,id:String) {
        openBoard(hold,entryKind.takeIf { it==kind }.orEmpty())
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
            val page=intent.getStringExtra("page")?.takeIf { page -> page in sections || page in entryKinds || page=="members" }
            val entry=intent.getStringExtra("entry")?.takeIf { id -> id.matches(Regex("[0-9a-f-]{36}")) }
            if(quest!=null && quest.matches(Regex("[0-9a-f-]{36}"))) openEntry(it,"quest",quest)
            else if(entry!=null && page in entryKinds) openEntry(it,page!!,entry)
            else if(!intent.getBooleanExtra("chat",false) && (page==null || page in entryKinds)) openBoard(it,page.orEmpty())
            else {
                entryTarget=null
                active=it
                detail=if(intent.getBooleanExtra("chat",false))"chat" else page.orEmpty()
                home=true
            }
        }
        val uri=intent.data ?: return
        if(uri.scheme=="questhold" && uri.host=="join" && uri.lastPathSegment?.matches(Regex("[a-f0-9]{32}"))==true) {
            incoming=uri.toString()
            active=""; detail="join"; home=true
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
    init { load() }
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
            catch(e:java.io.IOException) {offline=true;error=state?.linked!=true}
            catch(e:Exception) { error = true; notice=e.message.orEmpty() }
            finally { if(::repo.isInitialized) counts(); busy = false; quiet = false }
        }
    }
    fun save(name:String, avatar:String) = task {
        repo.profile(name,avatar)
        state = repo.snapshot()
        editing = false
        photo = null
        if(online) {
            repo.sync()
            groups = repo.holds("list",JSONObject())
            Sync.start(getApplication())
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
    fun prefs(lang:String, theme:Int) = task {
        repo.preferences(lang,theme)
        getApplication<Application>().rememberLanguage(lang)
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
    fun scan(value:String) = task { confirm = repo.inspect(value) }
    fun approve(data:Invitation) = task { repo.grant(data); confirm = null; notice = "approved" }
    fun refresh() = task { repo.sync() }
    fun remove(device:Device) = task { repo.revoke(device.id) }
    fun collect() = task { completeLink() }
    private fun completeLink() {
        nextPairCheck=android.os.SystemClock.elapsedRealtime()+7000
        val linked=try {
            repo.collect().also { offline=false }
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
            state=repo.snapshot()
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
    val dark = when(profile?.theme) { 1 -> false; 2 -> true; else -> isSystemInDarkTheme() }
    val view = androidx.compose.ui.platform.LocalView.current
    SideEffect {
        val window = (view.context as? android.app.Activity)?.window
        if(window!=null) androidx.core.view.WindowCompat.getInsetsController(window,view).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
    val colors = holdColors(dark)
    val scan = rememberLauncherForActivityResult(ScanCode(pl)) { it?.let(vm::scan) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { it?.let(vm::avatar) }
    var revoke by remember { mutableStateOf<Device?>(null) }
    val invitation = vm.qr
    BackHandler(enabled = (invitation != null || vm.editing) && !vm.busy) {
        if(invitation!=null) vm.cancelLink()
        vm.editing = false; vm.photo = null; vm.notice = ""; vm.error = false
    }
    CompositionLocalProvider(LocalFaces provides vm.faces) { MaterialTheme(colorScheme=colors,shapes=holdShapes,typography=holdType) {
        Surface(color=colors.background,modifier=Modifier.fillMaxSize()) {
            val scroll = rememberScrollState()
            val ready = profile!=null && profile.name.isNotBlank() && !vm.editing && invitation==null
            val showBack=ready && vm.online && (!vm.home || vm.active.isNotEmpty() || vm.detail.isNotEmpty())
            BackHandler(enabled=showBack) { vm.back() }
            LaunchedEffect(vm.active,vm.detail,vm.home,vm.editing,profile?.name) { scroll.scrollTo(0) }
            val chosen=vm.groups.rows("holds").find {it.value("id")==vm.active}
            val root=ready && vm.home && chosen!=null && vm.detail in sections
            var search by remember(vm.active,vm.detail,vm.home){mutableStateOf(false)}
            var editingEntry by remember(vm.active,vm.detail,vm.home){mutableStateOf(false)}
            val states=androidx.compose.runtime.saveable.rememberSaveableStateHolder()
            Column(Modifier.safeDrawingPadding().imePadding()) {
              Column(Modifier.weight(1f)) {
                if(vm.revoked){
                    Text(t("To urządzenie zostało odłączone. Aby połączyć je ponownie, wyczyść dane aplikacji i zeskanuj nowy kod QR.",
                        "This device has been unlinked. Clear app data and scan a new QR code to link again."),Modifier.padding(22.dp))
                    return@Column
                }
                if(!editingEntry)Row(Modifier.fillMaxWidth().padding(horizontal=8.dp).heightIn(min=56.dp),verticalAlignment=Alignment.CenterVertically) {
                    if(root) {
                        var switch by remember { mutableStateOf(false) }
                        Box(Modifier.weight(1f)) {
                            Row(Modifier.heightIn(min=56.dp).clickable{switch=true}.padding(start=8.dp),
                                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                HoldIcon(chosen!!.value("icon"))
                                Text(chosen.value("title"),Modifier.weight(1f,false),maxLines=1,overflow=TextOverflow.Ellipsis,fontWeight=FontWeight.Bold)
                                Glyph("down",16)
                            }
                            DropdownMenu(switch,{switch=false}) {
                                vm.groups.rows("holds").forEach { group ->
                                    DropdownMenuItem(text={ Text(group.value("title"),maxLines=2,overflow=TextOverflow.Ellipsis) },
                                        leadingIcon={HoldIcon(group.value("icon"),28)},
                                        trailingIcon={if(group.value("id")==vm.active)Glyph("check",18,colors.primary)},
                                        onClick={switch=false;vm.active=group.value("id");vm.notice="";vm.error=false})
                                }
                                HorizontalDivider()
                                DropdownMenuItem(text={Text(t("Wszystkie Holdy","All Holds"))},onClick={switch=false;vm.back()})
                                DropdownMenuItem(text={Text(t("Odśwież","Refresh"))},onClick={switch=false;vm.hold("list")})
                            }
                        }
                        if(vm.detail.isNotBlank() && !editingEntry) IconButton(onClick={search=!search}){
                            Icon(if(search)Icons.Default.Close else Icons.Default.Search,
                                if(search)t("Zamknij wyszukiwanie","Close search") else t("Szukaj","Search"))
                        }
                    } else {
                    if(showBack) IconButton(onClick=vm::back) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack,t("Wstecz","Back"))
                    } else Image(androidx.compose.ui.res.painterResource(R.drawable.mark),null,Modifier.padding(horizontal=7.dp).size(30.dp))
                    val selected=vm.groups.rows("holds").find {it.optString("id")==vm.active}
                    if(ready && vm.home && vm.online && selected!=null) {
                        HoldIcon(selected.value("icon"),30)
                        Spacer(Modifier.width(8.dp))
                    }
                    val label=when {
                        !ready -> "QuestHold"
                        !vm.home || !vm.online -> t("Profil","Profile")
                        selected!=null -> selected.optString("title")
                        else -> "QuestHold"
                    }
                    Text(label,Modifier.weight(1f),fontWeight=FontWeight.Bold,fontSize=19.sp,letterSpacing=(-0.5).sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                    }
                    if(profile!=null && !ready) {
                        TextButton(onClick={vm.prefs(if(pl) "en" else "pl",profile.theme)},enabled=!vm.busy) {
                            Text(if(pl) "English" else "Polski")
                        }
                    } else if(profile!=null && vm.home && vm.online) {
                        if(!root) IconButton(onClick={vm.hold("list")},enabled=!vm.busy) {
                            Icon(Icons.Default.Refresh,t("Odśwież","Refresh"),Modifier.size(21.dp))
                        }
                        IconButton(onClick={vm.home=false;vm.error=false;vm.notice=""}) {
                            Box(Modifier.semantics {contentDescription=t("Profil","Profile")}) {Avatar(profile.name,profile.avatar,34)}
                        }
                    }
                }
                if(vm.busy && !vm.quiet) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
                else HorizontalDivider(color=colors.outlineVariant)
                if(vm.outdated) Column(Modifier.fillMaxWidth().background(colors.primaryContainer)
                    .padding(horizontal=16.dp,vertical=10.dp).semantics { liveRegion=LiveRegionMode.Polite }) {
                    Text(t("Zaktualizuj QuestHold","Update QuestHold"),fontSize=14.sp,fontWeight=FontWeight.SemiBold,color=colors.onPrimaryContainer)
                    Text(t("Ta wersja jest za stara, więc wysyłanie i odświeżanie wstrzymano. Możesz przeglądać zapisane dane.",
                        "This version is too old, so sending and refreshing are paused. You can still browse saved content."),
                        fontSize=13.sp,lineHeight=18.sp,color=colors.onPrimaryContainer)
                }
                val connection=listOfNotNull(if(vm.offline && !vm.outdated)t("Offline · ostatnie zapisane dane","Offline · cached data") else null,
                    if(vm.pendingCount>0)t("Oczekujące zmiany: ","Pending changes: ")+vm.pendingCount else null)
                if(connection.isNotEmpty()) Text(connection.joinToString(" · "),Modifier.fillMaxWidth().background(colors.surfaceContainer)
                    .padding(horizontal=16.dp,vertical=6.dp),fontSize=13.sp,color=colors.onSurfaceVariant)
                if(vm.rejected>0) RejectedChanges(vm,pl)
                vm.refusal?.let { item ->
                    Row(Modifier.fillMaxWidth().background(colors.errorContainer).clickable(onClickLabel=t("Zamknij","Close")){vm.refusal=null}
                        .padding(horizontal=16.dp,vertical=10.dp).semantics { liveRegion=LiveRegionMode.Polite },
                        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(t("Cofnięto","Undone")+" · "+listOf(commandLabel(item.kind,item.command,pl),item.title).filter { it.isNotBlank() }.joinToString(" · "),
                                fontSize=14.sp,fontWeight=FontWeight.SemiBold,color=colors.onErrorContainer)
                            Text(problemText(item.reason,pl),fontSize=13.sp,lineHeight=18.sp,color=colors.onErrorContainer)
                        }
                        Glyph("close",18,colors.onErrorContainer)
                    }
                }
                val elsewhere=vm.savedEdits.filter { it.failed && (!vm.home || it.hold!=vm.active || vm.detail!="board" && vm.detail!="outcomes") }
                if(ready && !editingEntry && elsewhere.isNotEmpty()) TextButton(onClick={
                    vm.openBoard(elsewhere.first().hold)
                }) {
                    Text(t("Niezapisane zmiany do sprawdzenia: ","Unsaved edits to review: ")+elsewhere.size,color=colors.error)
                }
                if(ready && vm.home && (vm.detail=="board" || vm.detail=="outcomes")) {
                    val group=vm.groups.rows("holds").find{it.value("id")==vm.active}
                    if(group!=null) states.SaveableStateProvider(vm.active+vm.detail){
                        EntryView(vm,group,pl,search,{search=false}){editingEntry=it}
                    }
                    return@Column
                }
                if(ready && vm.home && vm.detail=="chat") {
                    val group=vm.groups.rows("holds").find{it.value("id")==vm.active}
                    if(group!=null) key(vm.active){ ChatView(vm,group,pl,search){search=false} }
                    return@Column
                }
                if(ready && vm.home && vm.online && vm.detail in setOf("invites","invite")) {
                    if(chosen!=null) Invites(vm,chosen,pl)
                    return@Column
                }
                Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(horizontal=16.dp,vertical=8.dp),
                    horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(8.dp)) {
                if(vm.error && !vm.finishingLink && invitation==null) {
                    Text(if(profile==null) t("Nie udało się otworzyć profilu. Jeśli trwało parowanie, sprawdź połączenie.","Cannot open profile. If linking was in progress, check your connection.")
                        else if(profile.name.isNotBlank() && vm.home) problemText(vm.notice,pl)
                        else t("Operacja nie powiodła się. Sprawdź połączenie lub wygeneruj nowy kod, jeśli poprzedni wygasł.",
                            "Operation failed. Check your connection or generate a new code if the previous one expired."),color=colors.error)
                    if(profile==null) TextButton(onClick=vm::load) { Text(t("Spróbuj ponownie","Retry")) }
                }
                if(vm.home) when(vm.notice) {
                    "queued" -> Text(t("Zapisano na tym urządzeniu. Zmiana zostanie wysłana po odzyskaniu sieci.",
                        "Saved on this device. The change will be sent when you’re back online."),fontSize=14.sp)
                    "update" -> Text(t("Nie zapisano. Najpierw zaktualizuj aplikację.","Not saved. Update the app first."),
                        color=colors.error,fontSize=14.sp)
                    "offline" -> Text(t("Nie zapisano. Ta zmiana wymaga połączenia.","Not saved. This change needs a connection."),
                        color=colors.error,fontSize=14.sp)
                }
                if(profile == null) return@Column
                if(profile.name.isNotBlank() && (vm.detail=="notices" || !vm.home)) NotificationPrompt(pl)
                if(vm.finishingLink) {
                    Heading(t("Kończenie łączenia","Finishing device link"))
                    Text(t("Zatwierdzono. Połączenie zostanie wznowione po odzyskaniu sieci.",
                        "Approved. Linking will resume when you’re connected."))
                    TextButton(onClick=vm::collect,enabled=!vm.busy){Text(t("Ponów teraz","Retry now"))}
                    return@Column
                }
                if(vm.notice=="expiredLink") {
                    Text(t("Kod jest już nieważny.","The code is no longer valid."))
                    WideButton(t("Nowy kod","New code"),!vm.busy,click=vm::start)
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
                        Image(bitmap.asImageBitmap(),"QR",Modifier.size(244.dp))
                        Text(invitation.code,letterSpacing=3.sp,fontWeight=FontWeight.Bold,fontSize=24.sp)
                        val status=if(vm.error || vm.offline)t("Ponawianie połączenia","Reconnecting") else t("Czekam na zatwierdzenie","Awaiting approval")
                        Text(status+" · %d:%02d".format(left/60,left%60))
                        if(vm.error) TextButton(onClick=vm::collect,enabled=!vm.busy){Text(t("Ponów teraz","Retry now"))}
                    } else Text(t("Kod wygasł.","Code expired."))
                    TextButton(onClick=vm::start,enabled=!vm.busy) { Text(t("Nowy kod","New code")) }
                    TextButton(onClick=vm::cancelLink,enabled=!vm.busy) { Text(t("Anuluj","Cancel")) }
                    return@Column
                }
                val new = profile.name.isEmpty()
                if(!new && !vm.editing && vm.online) {
                    if(vm.home) {
                        Holds(vm,pl)
                        return@Column
                    }
                }
                if(new || vm.editing) {
                    var name by rememberSaveable(profile.name) { mutableStateOf(profile.name) }
                    val avatar = vm.photo ?: profile.avatar
                    Heading(if(new) t("Witaj w QuestHold","Welcome to QuestHold") else t("Edytuj profil","Edit profile"))
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.clip(CircleShape).clickable(onClickLabel=t("Zmień zdjęcie","Change photo")){picker.launch("image/*")}) {
                            Avatar(name,avatar,62)
                            Icon(Icons.Default.Edit,null,Modifier.align(Alignment.BottomEnd).background(colors.primary,CircleShape).padding(4.dp).size(16.dp),tint=colors.onPrimary)
                        }
                        OutlinedTextField(name,{ if(it.length<=40) name=it },Modifier.weight(1f),singleLine=true,
                            keyboardOptions=KeyboardOptions(imeAction=ImeAction.Done),
                            keyboardActions=KeyboardActions(onDone={if(name.isNotBlank()) vm.save(name,avatar)}),
                            label={ Text(t("Pseudonim","Display name")) })
                    }
                    if(avatar.isNotEmpty()) TextButton(onClick={vm.photo=""}) { Text(t("Usuń zdjęcie","Remove photo")) }
                    if(new) Panel {
                        Text(t("Bez hasła","No password"),fontWeight=FontWeight.Bold)
                        Text(t("Utrata wszystkich połączonych urządzeń oznacza utratę dostępu do profilu.",
                            "If you lose all linked devices, you lose access to this profile."))
                    }
                    WideButton(if(new) t("Utwórz profil","Create profile") else t("Zapisz","Save"),name.isNotBlank() && !vm.busy){vm.save(name,avatar)}
                    if(!new) TextButton(onClick={vm.editing=false; vm.photo=null}) { Text(t("Anuluj","Cancel")) }
                    else if(vm.online) WideButton(t("Mam już profil","I already have a profile"),!vm.busy,outline=true,click=vm::start)
                } else {
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable{vm.editing=true}.padding(6.dp),
                        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                        Avatar(profile.name,profile.avatar,54)
                        Text(profile.name,Modifier.weight(1f),fontSize=20.sp,fontWeight=FontWeight.Bold)
                        Icon(Icons.Default.Edit,t("Edytuj profil","Edit profile"),Modifier.size(20.dp))
                    }
                    Panel {
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            Text(t("Urządzenia","Devices")+" · "+profile.devices.size,fontWeight=FontWeight.Bold,
                                fontSize=18.sp,modifier=Modifier.weight(1f))
                            if(vm.online) IconButton(onClick=vm::refresh,enabled=!vm.busy) {
                                Icon(Icons.Default.Refresh,t("Odśwież","Refresh"))
                            }
                        }
                        profile.devices.forEach { device ->
                            Row(verticalAlignment=Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(device.name,fontWeight=FontWeight.Medium)
                                    val seen = if(device.id==profile.id) t("To urządzenie","This device")
                                        else localTime(device.seen,pl)
                                    Text(seen,fontSize=13.sp,color=colors.onSurfaceVariant)
                                }
                                if(device.id!=profile.id) TextButton(onClick={revoke=device}) { Text(t("Odłącz","Unlink")) }
                            }
                        }
                        if(vm.online && profile.devices.size==1) Text(t("To jedyne urządzenie z dostępem do profilu. Połącz drugie, aby go nie stracić.",
                            "This is the only device with access to your profile. Link another so you don’t lose it."),fontSize=13.sp,lineHeight=18.sp)
                        if(profile.linked) WideButton(t("Dodaj urządzenie","Add device"),!vm.busy,outline=true) {
                            scan.launch(ScanKind.DEVICE)
                        }
                        if(vm.notice=="approved") Text(t("Dokończ łączenie na drugim urządzeniu, potem odśwież listę.",
                            "Finish linking on the other device, then refresh."))
                    }
                    Panel {
                        Text(t("Język","Language"),fontWeight=FontWeight.Bold,fontSize=18.sp)
                        FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            for((code,title) in listOf("pl" to "Polski","en" to "English"))
                                FilterChip(pl==(code=="pl"),{vm.prefs(code,profile.theme)},{Text(title)},enabled=!vm.busy)
                        }
                    }
                    Panel {
                        Text(t("Wygląd","Appearance"),fontWeight=FontWeight.Bold,fontSize=18.sp)
                        FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            listOf(t("System","System"),t("Jasny","Light"),t("Ciemny","Dark")).forEachIndexed { index,title ->
                                FilterChip(profile.theme==index,{vm.prefs(profile.lang,index)},{Text(title)})
                            }
                        }
                    }
                }
                if(!vm.online) Text(t("Wersja lokalna · Bez połączenia z Supabase. Parowanie jest niedostępne.",
                    "Local build · Supabase is not configured. Pairing is unavailable."),fontSize=13.sp,color=colors.onSurfaceVariant)
                else if(vm.relay) Text(t("Serwer testowy na komputerze","Local test server"),fontSize=13.sp,color=colors.onSurfaceVariant)
            }
              }
              if(root && !editingEntry && WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current)==0) HoldTabs(vm,pl)
            }
        }
        var prompted by rememberSaveable { mutableStateOf(false) }
        if(vm.outdated && !prompted) AlertDialog(onDismissRequest={prompted=true},title={Text(t("Zaktualizuj QuestHold","Update QuestHold"))},
            text={Text(t("Serwer wymaga nowszej wersji aplikacji. Do czasu aktualizacji możesz przeglądać zapisane dane, ale nic nie zostanie wysłane ani odświeżone.",
                "The server needs a newer version of the app. Until you update, you can browse saved content, but nothing is sent or refreshed."))},
            confirmButton={TextButton(onClick={prompted=true}) { Text("OK") }})
        vm.confirm?.let { data ->
            AlertDialog(onDismissRequest={vm.confirm=null},title={Text(data.label)},
                text={Text(t("Potwierdź tylko wtedy, gdy oba urządzenia pokazują ten sam kod.",
                    "Confirm only if both devices show the same code.")+"\n\n"+data.code)},
                confirmButton={ TextButton(onClick={vm.approve(data)},enabled=!vm.busy) {Text(t("Połącz","Link"))} },
                dismissButton={TextButton(onClick={vm.confirm=null}) { Text(t("Anuluj","Cancel")) }})
        }
        revoke?.let { device ->
            AlertDialog(onDismissRequest={revoke=null},title={Text(t("Odłączyć urządzenie?","Unlink device?"))},
                text={Text(device.name+"\n\n"+t("Urządzenie straci dostęp do profilu i Holdów. Ponowne połączenie wymaga innego połączonego urządzenia.",
                    "This device will lose access to your profile and Holds. Linking it again requires another linked device.")+
                    if(profile!=null && profile.devices.size<=2) "\n\n"+t("To urządzenie zostanie jedynym. Jeśli je utracisz lub wyczyścisz dane aplikacji, stracisz profil na zawsze.",
                        "This phone will be your only device. If you lose it or clear the app’s data, your profile is lost for good.") else "")},
                confirmButton={TextButton(onClick={vm.remove(device);revoke=null}) {Text(t("Odłącz","Unlink"))}},
                dismissButton={TextButton(onClick={revoke=null}) { Text(t("Anuluj","Cancel")) }})
        }
    } }
}

@Composable fun Heading(title:String,action:@Composable ()->Unit={}) {
    Row(Modifier.fillMaxWidth().heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically) {
        Text(title,Modifier.weight(1f),fontSize=25.sp,lineHeight=32.sp,fontWeight=FontWeight.Bold,letterSpacing=(-0.5).sp)
        action()
    }
}
@Composable fun Panel(content:@Composable ColumnScope.()->Unit) {
    Column(Modifier.fillMaxWidth()) {
        HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant)
        Column(Modifier.padding(vertical=8.dp),verticalArrangement=Arrangement.spacedBy(4.dp),content=content)
    }
}
