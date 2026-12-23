package app.questhold

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.*
import kotlinx.coroutines.*
import org.json.JSONObject
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalFoundationApi::class,ExperimentalLayoutApi::class)
@Composable
fun ChatView(vm:AccountModel,g:JSONObject,pl:Boolean,search:Boolean,closeSearch:()->Unit) {
    fun t(p:String,e:String)=if(pl)p else e
    val ctx=LocalContext.current
    val lifecycle=(ctx as MainActivity).lifecycle
    val prefs=ctx.getSharedPreferences("routing",0)
    val h=g.getString("id")
    val me=vm.groups.value("me")
    val access=remember(g,me) { ChatAccess(g,me) }
    val keeper=access.keeper
    fun can(key:String)=!vm.outdated && access.can(key)
    val roles=access.roles
    val defaultRole=access.defaultRole
    val eligible=access.eligible
    fun label(id:String)=if(id.isEmpty() || id==defaultRole)t("Cały Hold","Entire Hold") else roles.find{it.value("id")==id}?.value("title") ?: t("Usunięta rola","Deleted role")
    val composer=remember { vm.composer(h) { ChatComposer(prefs.getString(h,"").orEmpty().takeUnless { it==defaultRole }.orEmpty()) } }
    var opened by remember { mutableStateOf(emptySet<String>()) }
    val start=remember { vm.shown(h) }
    var fetched by remember { mutableStateOf(start?.letters.orEmpty().take(composer.depth)) }
    var window by remember { mutableStateOf<ChatCursor?>(null) }
    val myName=g.rows("members").find { it.value("person")==me }?.value("nickname").orEmpty()
    val changes=vm.changes.filter { it.hold==h && it.kind=="chat" }
    val letters=remember(fetched,changes,window,myName) { fetched.with(changes,me,myName,defaultRole,window==null) }
    var events by remember { mutableStateOf(start?.events ?: EventFeed()) }
    var eventPages by remember { mutableIntStateOf(1) }
    var removedEvent by remember { mutableStateOf("") }
    var typing by remember { mutableStateOf("") }
    var lastTyped by remember { mutableLongStateOf(0L) }
    var limit by remember { mutableIntStateOf(composer.depth) }
    // True until the server answers. Older saved content can already be on screen.
    var loading by remember { mutableStateOf(true) }
    var known by remember { mutableStateOf(start?.letters!=null) }
    var error by remember { mutableStateOf("") }
    var pickingSticker by remember { mutableStateOf(false) }
    val uploading=composer.upload.busy
    val voice=composer.voice
    val recording=voice.phase!=VoiceRecorder.Phase.IDLE
    val dictation=remember { Dictation() }
    fun warn(text:String)=android.widget.Toast.makeText(ctx,text,android.widget.Toast.LENGTH_LONG).show()
    fun listen(record:Boolean) {
        vm.voices.stop()
        if(record) { if(!voice.start(ctx)) warn(t("Nie udało się nagrać.","Recording failed.")) }
        else dictation.start(ctx,pl,{composer.draft}) { composer.draft=it;lastTyped=android.os.SystemClock.elapsedRealtime() }
    }
    var wantsRecording by remember { mutableStateOf(true) }
    val microphone=androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) {
        if(it) listen(wantsRecording) else warn(t("Zezwól na mikrofon w ustawieniach aplikacji.","Allow the microphone in the app settings."))
    }
    fun speak(record:Boolean) { wantsRecording=record;microphone.launch(android.Manifest.permission.RECORD_AUDIO) }
    var unsynced by remember { mutableStateOf(false) }
    if(pickingSticker && can("attach") && can("send")) {
        StickerPicker(pl,{pickingSticker=false}) {
            composer.pick(it)
            pickingSticker=false
        }
    }
    var selected by remember { mutableStateOf("") }
    var actions by remember { mutableStateOf(false) }
    val picker=remember { AudiencePicker() }
    var audienceKnown by remember { mutableStateOf(prefs.getBoolean("audienceKnown",false)) }
    val audiences=remember(g,me,pl) {
        eligible.map { id ->
            val people=g.rows("members").filter { id in it.strings("roles") }.map { if(it.value("person")==me)t("Ty","You") else it.value("nickname") }
            // The Keeper can open messages for roles they are not in.
            val reader=if(keeper || g.rows("members").any { it.value("person")==g.value("keeper") && id in it.strings("roles") }) "" else "Keeper"
            Audience(id,label(id),listOf(people.joinToString(),reader).filter { it.isNotEmpty() }.joinToString(" + ").ifEmpty { t("Na razie nikt","No one yet") },
                androidx.compose.ui.graphics.Color(roles.first { it.value("id")==id }.optInt("color") or 0xff000000.toInt()))
        }+Audience("",label(""),t("Wszyscy członkowie","All members"),null)
    }
    fun address(id:String) { composer.audience=id;prefs.edit().putString(h,id).apply() }
    // The hint is no longer needed after the panel was open once. It keeps its place until then.
    if(picker.open && eligible.isNotEmpty()) DisposableEffect(Unit) { onDispose { audienceKnown=true;prefs.edit().putBoolean("audienceKnown",true).apply() } }
    var query by remember { mutableStateOf("") }
    var pinsOnly by remember { mutableStateOf(false) }
    var jumpTo by remember { mutableStateOf(composer.place) }
    // The person did not ask for this jump, so a message deleted meanwhile is not an error.
    var returning by remember { mutableStateOf(composer.place.isNotEmpty()) }
    val filter=HistoryFilter(query,pinsOnly,pl)
    var refresh by remember { mutableIntStateOf(0) }
    val list=rememberLazyListState()
    fun keepPlace() {
        if(jumpTo.isNotEmpty() || letters.isEmpty()) return
        val top=list.layoutInfo.visibleItemsInfo.firstOrNull()
        composer.leaveAt(if(window!=null || HistoryFilter(query,pinsOnly,pl).active || list.firstVisibleItemIndex==0) "" else top?.key?.toString().orEmpty(),limit)
    }
    val history=rememberHistorySearch(vm,h,lifecycle,filter,fetched,limit,keeper,opened,refresh+vm.answered)
    LaunchedEffect(history) {
        if(!filter.active) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            snapshotFlow {
                val visible=list.layoutInfo.visibleItemsInfo.map { it.key.toString() }.toSet()
                history.hits.mapNotNull { it.id.takeIf(visible::contains) }.toSet()
            }.collect { ids ->
                if(ids.isNotEmpty()) try { vm.channel(h) { history.markVisible(this,ids) } }
                catch(e:CancellationException) { throw e }
                catch(_:Exception) { unsynced=true }
            }
        }
    }
    fun changeWindow(cursor:ChatCursor?,destination:String="") {
        window=cursor
        limit=if(cursor==null) CHAT_WINDOW else HISTORY_PAGE
        fetched=emptyList()
        loading=true;known=false
        query=""
        pinsOnly=false
        jumpTo=destination;returning=false
        refresh++
    }
    val scope=rememberCoroutineScope()
    val colors=MaterialTheme.colorScheme
    val full=Modifier.fillMaxWidth()
    val current=letters.find {it.id==selected && it.payload!=null}
    val writing=composer.state(letters,access,opened)
    val target=writing.target
    // The polling loop outlives audience changes.
    val typingTarget by rememberUpdatedState(writing.typingTarget)
    fun act(op:String,item:Letter,args:JSONObject=JSONObject(),before:Channel.()->Unit={}) {
        selected="";error=""
        vm.change(LocalChange(h,"chat",op,item.id,args,title=item.summary(pl).take(60)),{before();action(op,item.id,args).getString("job")})
    }
    DisposableEffect(lifecycle) {
        Sync.openChat=h
        ctx.getSystemService(android.app.NotificationManager::class.java).cancel(h,24)
        val observer=LifecycleEventObserver { _,event->
            if(event==Lifecycle.Event.ON_RESUME) {
                Sync.openChat=h
                ctx.getSystemService(android.app.NotificationManager::class.java).cancel(h,24)
                // Access changed in the background.
                if(vm.shown(h)?.letters==null) { fetched=emptyList();events=EventFeed();known=false }
            }
            if(event==Lifecycle.Event.ON_PAUSE) {
                Sync.openChat=null
                voice.pause();dictation.release();vm.voices.pause()
                keepPlace()
                loading=true
                opened=emptySet(); selected="";fetched=fetched.locked(keeper);removedEvent=""
                composer.pause()
            }
        }
        lifecycle.addObserver(observer)
        onDispose { voice.pause();dictation.release();vm.voices.stop();keepPlace();lifecycle.removeObserver(observer); if(Sync.openChat==h) Sync.openChat=null }
    }
    LaunchedEffect(Unit) {
        val saved=vm.shown(h) { it.takeIf { shown -> shown.letters!=null } }
        if(loading && !known && window==null) { fetched=saved.letters.orEmpty().take(limit);events=saved.events;known=true }
    }
    LaunchedEffect(refresh,vm.answered,limit,opened,window,eventPages,filter.active) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while(isActive) {
                val previous=fetched
                val cursor=window
                val readable=opened+listOfNotNull(defaultRole)
                var complete=true
                try {
                    val priorEvents=events
                    vm.fetch(h,"chat",{
                        val mail=inbox(previous,limit,readable,cursor)
                        val recent=android.os.SystemClock.elapsedRealtime()-lastTyped<2700
                        typingTarget?.takeIf { recent }?.let { role -> runCatching {rpc("sync","typing",JSONObject().put("role",role.ifBlank{null}))} }
                        val names=rpc("sync","presence",JSONObject()).strings("names").joinToString()
                        // Search covers all events. Otherwise load only those next to the visible messages.
                        val since=if(filter.active) java.time.Instant.EPOCH else mail.lastOrNull()?.sentAt
                        val feed=timeline(priorEvents,since,eventPages)
                        complete=feed.covers(since) || feed.pages==priorEvents.pages
                        if(cursor==null) vm.keepChat(h,mail,feed)
                        Triple(mail,feed,names)
                    }) { (mail,feed,names) ->
                        fetched=mail
                        events=feed
                        typing=names
                    }
                    loading=false;known=true
                    unsynced=false
                } catch(e:CancellationException){throw e}
                catch(_:Exception){loading=false;unsynced=true}
                delay(if(!complete) 150 else if(vm.relay)1600 else 6000)
            }
        }
    }
    Column(Modifier.fillMaxSize().padding(horizontal=10.dp)) {
        LaunchedEffect(search) { if(!search){query="";pinsOnly=false} }
        LaunchedEffect(filter) {
            if(filter.active && window!=null) {
                window=null;limit=CHAT_WINDOW;fetched=emptyList();loading=true;known=false;jumpTo=""
            }
            if(filter.active) list.scrollToItem(0)
        }
        androidx.activity.compose.BackHandler(enabled=search){closeSearch()}
        if(search) Row(full.padding(vertical=4.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            SearchField(query,t("Szukaj w rozmowie","Find in chat"),pl,Modifier.weight(1f)){query=it}
            FilterChip(selected=pinsOnly,onClick={pinsOnly=!pinsOnly},
                label={Text(t("Przypięte","Pinned"))})
        }
        if(window!=null) TextButton(onClick={changeWindow(null)}) { Text(t("Wróć do najnowszych","Back to latest")) }
        if(error.isNotBlank()) Text(error,full.clickable(onClickLabel=t("Zamknij i odśwież","Dismiss and refresh")){error="";refresh++},color=colors.error,fontSize=13.sp)
        if(unsynced && !vm.offline) TextButton(onClick={refresh++}) { Text(t("Czat się nie synchronizuje · Ponów","Chat is not syncing · Retry"),fontSize=13.sp) }
        if(loading && !known || history.busy) LinearProgressIndicator(full)
        if(history.failed) TextButton(onClick={history.attempt++}) {
            Text(t("Nie pobrano starszych wiadomości · Ponów","Couldn’t load older messages · Retry"))
        }
        val system=remember(events,me,defaultRole,g,pl,limit) {
            val names=g.rows("members").associate { it.value("person") to it.value("nickname") }
            events.letters(me,defaultRole,names,pl,limit)
        }
        system.firstOrNull { it.id==removedEvent && access.shows(it.role,opened) }?.let { record ->
            AlertDialog(onDismissRequest={removedEvent=""},
                title={Text(t("Wpis został usunięty","Entry deleted"))},
                text={Text(localTime(record.raw.value("sent"),pl)+"\n"+record.text,Modifier.verticalScroll(rememberScrollState()))},
                confirmButton={TextButton(onClick={removedEvent=""}){ Text("OK") }})
        }
        val cutoff=window?.let { OffsetDateTime.parse(it.sent).toInstant() }
        // Events older than the loaded messages or revisions would leave gaps. "Older" continues from there.
        val horizon=if(filter.active) null else listOfNotNull(
            fetched.lastOrNull()?.takeIf { fetched.size>=limit }?.sentAt,events.horizon).maxOrNull()
        val shown=(letters+system.filter { horizon==null || it.sentAt>horizon }).filter {
            filter.accepts(it,keeper,opened) && (cutoff==null || it.sentAt<=cutoff)
        }
            .sortedByDescending { it.sentAt }
        // Saved content can already contain the message. Only the server can tell that it is gone.
        val present=jumpTo.isNotEmpty() && shown.any { it.id==jumpTo }
        LaunchedEffect(jumpTo,query,loading,present) {
            if(jumpTo.isNotEmpty() && query.isBlank() && (present || !loading)) {
                val index=shown.indexOfFirst { it.id==jumpTo }
                if(index>=0) list.scrollToItem(index)
                else if(!returning) error=t("Wiadomość niedostępna","Message unavailable")
                jumpTo="";returning=false
            }
        }
        // The list keeps its place when items arrive below it. Follow them from the bottom, and always after sending.
        val newest=shown.firstOrNull()
        var followed by remember { mutableStateOf("") }
        LaunchedEffect(newest?.id) {
            val before=followed
            followed=newest?.id.orEmpty()
            if(newest==null || jumpTo.isNotEmpty() || filter.active) return@LaunchedEffect
            val sending=newest.raw.optBoolean("pending")
            if(sending || before.isNotEmpty() && list.layoutInfo.visibleItemsInfo.firstOrNull()?.key==before) list.scrollToItem(0)
        }
        val pins=shown.withIndex().filter { (_,m) ->
            m.raw.optBoolean("pin") && m.payload!=null && access.shows(m.role,opened)
        }
        var showPins by remember(h,query,pins.map { it.value.id }) { mutableStateOf(false) }
        val rendered by rememberUpdatedState(shown)
        val obscured by rememberUpdatedState(showPins || pickingSticker || removedEvent.isNotBlank())
        LaunchedEffect(h,me,keeper,lifecycle) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                val sent=mutableMapOf<String,String>()
                fun displayed():Map<String,String> = buildMap {
                    if(loading || jumpTo.isNotEmpty() || obscured)return@buildMap
                    for(item in list.layoutInfo.visibleItemsInfo) {
                        val letter=rendered.getOrNull(item.index) ?: continue
                        if(item.key!=letter.id || (selected.isNotEmpty() && selected!=letter.id))continue
                        val signature=letter.readVersion(me,keeper,opened) ?: continue
                        put(letter.id,signature)
                    }
                }
                snapshotFlow { displayed() }.collect { visible ->
                    if(visible.isEmpty())return@collect
                    delay(150)
                    val reads=displayed().filter { (id,sig) -> visible[id]==sig && sent[id]!=sig }
                    if(reads.isEmpty())return@collect
                    try {
                        vm.channel(h){sendReceipts("read",reads)}
                        sent.putAll(reads)
                    } catch(e:CancellationException){throw e}
                    catch(_:Exception){unsynced=true}
                }
            }
        }
        pins.firstOrNull()?.takeUnless { filter.active }?.let { first ->
            Row(full.heightIn(min=48.dp).clickable {
                if(pins.size==1) scope.launch { list.scrollToItem(first.index) }
                else showPins=true
            },verticalAlignment=Alignment.CenterVertically) {
                Text("📌 "+first.value.summary(pl),Modifier.weight(1f),maxLines=1,
                    overflow=TextOverflow.Ellipsis,fontSize=13.sp)
                if(pins.size>1) Text(pins.size.toString()+t(" przypiętych"," pinned"),color=colors.primary)
            }
        }
        if(showPins) AlertDialog(
            onDismissRequest={showPins=false},
            title={Text(t("Przypięte wiadomości","Pinned messages"))},
            text={
                LazyColumn(Modifier.heightIn(max=360.dp)) {
                    items(pins,key={it.value.id}) { (index,message) ->
                        Text(message.summary(pl),Modifier.fillMaxWidth().heightIn(min=48.dp).clickable {
                            showPins=false
                            scope.launch { list.scrollToItem(index) }
                        }.padding(vertical=12.dp),maxLines=2,overflow=TextOverflow.Ellipsis)
                    }
                }
            },
            confirmButton={TextButton(onClick={showPins=false}) { Text(t("Zamknij","Close")) }}
        )
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if(!loading && shown.isEmpty() && history.hits.isEmpty() && !history.busy && !history.failed) Text(if(!filter.active)t("Napisz pierwszą wiadomość","Start the conversation") else t("Brak wyników","No matches"),
                Modifier.align(Alignment.Center),color=colors.onSurfaceVariant)
            val zone=ZoneId.systemDefault()
            val today=java.time.LocalDate.now(zone)
            val dateStyle=remember(pl){DateTimeFormatter.ofPattern("d MMM yyyy",if(pl)java.util.Locale.forLanguageTag("pl") else java.util.Locale.ENGLISH)}
            val clockStyle=remember{DateTimeFormatter.ofPattern("HH:mm")}
            LazyColumn(state=list,reverseLayout=true,contentPadding=PaddingValues(bottom=8.dp),verticalArrangement=Arrangement.spacedBy(4.dp),modifier=Modifier.fillMaxSize()) {
                itemsIndexed(shown,key={_,letter->letter.id}) { index,m ->
                    val own=m.author==me
                    val unlocked=m.payload!=null && access.shows(m.role,opened)
                    val older=shown.getOrNull(index+1)
                    val sent=OffsetDateTime.parse(m.raw.getString("sent")).atZoneSameInstant(zone)
                    val preceding=older?.let { OffsetDateTime.parse(it.raw.getString("sent")).atZoneSameInstant(zone) }
                    val day=sent.toLocalDate()
                    val newDay=day!=preceding?.toLocalDate()
                    if(newDay) {
                        val date=when(day) {
                            today -> t("Dzisiaj","Today")
                            today.minusDays(1) -> t("Wczoraj","Yesterday")
                            else -> day.format(dateStyle)
                        }
                        Row(full.padding(vertical=8.dp),verticalAlignment=Alignment.CenterVertically,
                            horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                            HorizontalDivider(Modifier.weight(1f),color=colors.outlineVariant)
                            Text(date,fontSize=12.sp,lineHeight=16.sp,color=colors.onSurfaceVariant)
                            HorizontalDivider(Modifier.weight(1f),color=colors.outlineVariant)
                        }
                    }
                    if(m.raw.optBoolean("system") && unlocked) {
                        Text(m.text,Modifier.fillMaxWidth().clickable {
                            if(m.raw.optBoolean("removed")) removedEvent=m.id
                            else vm.openEntry(h,m.raw.getString("kind"),m.raw.getString("entry"))
                        }.padding(vertical=10.dp,horizontal=6.dp),color=colors.primary,fontSize=13.sp,lineHeight=17.sp,
                            maxLines=4,overflow=TextOverflow.Ellipsis,
                            textAlign=androidx.compose.ui.text.style.TextAlign.Center)
                        return@itemsIndexed
                    }
                    var taps by remember { mutableIntStateOf(0) }
                    var last by remember { mutableLongStateOf(0L) }
                    val grouped=unlocked && older!=null && older.payload!=null && older.author==m.author &&
                        older.role==m.role && !older.raw.optBoolean("system") &&
                        !newDay && java.time.Duration.between(preceding,sent).seconds<300
                    Row(full.padding(top=if(grouped)0.dp else 8.dp),horizontalArrangement=if(own && unlocked)Arrangement.End else Arrangement.Start) {
                        if(!own && unlocked) {
                            if(!grouped) Face(m.author,m.raw.value("name")) else Spacer(Modifier.width(30.dp))
                            Spacer(Modifier.width(8.dp))
                        }
                        Surface(shape=RoundedCornerShape(if(own)14.dp else 4.dp,if(own)4.dp else 14.dp,14.dp,14.dp),
                            color=if(own && unlocked)colors.surfaceVariant else colors.surfaceContainer,
                            modifier=Modifier.widthIn(max=282.dp).heightIn(min=48.dp).semantics {
                                // Screen readers cannot tap three times. The action names the role, so it is never accidental.
                                if(!unlocked && keeper && m.role.isNotBlank() && m.role !in opened) customActions=listOf(
                                    CustomAccessibilityAction(t("Odsłoń wiadomości roli ","Show messages for ")+label(m.role)) {opened=opened+m.role;true})
                            }.combinedClickable(onLongClickLabel=if(unlocked)t("Opcje wiadomości","Message options") else null,
                                onClickLabel=if(unlocked)t("Pokaż, kto wyświetlił","Show who has seen this") else null,onClick={
                                if(unlocked){selected=m.id;actions=false}
                                else if(keeper && m.role.isNotBlank()) {
                                    val now=android.os.SystemClock.elapsedRealtime()
                                    taps=if(now-last<650)taps+1 else 1
                                    last=now
                                    if(taps>=3){opened=opened+m.role;taps=0}
                                }
                            },onLongClick={if(unlocked){selected=m.id;actions=true}})) {
                            Column(Modifier.padding(horizontal=12.dp,vertical=7.dp),verticalArrangement=Arrangement.Center) {
                                if(!unlocked) {
                                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                                    Glyph("lock",16,colors.onSurfaceVariant)
                                    Text(when {
                                        !m.raw.optBoolean("access") -> t("Wymagana rola: ","Requires ")+label(m.role)
                                        keeper && m.role.isNotBlank() && m.role !in opened -> label(m.role)+t(" · stuknij 3 razy"," · tap 3 times")
                                        else -> t("Oczekiwanie na klucz. Prześle go urządzenie osoby z dostępem, gdy połączy się z siecią.",
                                            "Waiting for a key. A device with access will send it when it comes online.")
                                    },fontSize=13.sp,color=colors.onSurfaceVariant)
                                    }
                                } else {
                                    val parent=letters.find { it.id==m.payload?.value("reply") && it.payload!=null && it.role==m.role }
                                    if(!grouped && (!own || m.role.isNotBlank())) Text(m.raw.value("name")+if(m.role.isBlank())"" else " · "+label(m.role),color=colors.primary,fontSize=12.sp,lineHeight=16.sp,fontWeight=FontWeight.Bold)
                                    if(parent!=null) Text("↳ "+parent.summary(pl),Modifier.clickable(
                                        onClickLabel=t("Przejdź do wiadomości","Jump to message")
                                    ) { query=""; pinsOnly=false; jumpTo=parent.id }.padding(vertical=6.dp),
                                        maxLines=1,overflow=TextOverflow.Ellipsis,color=colors.onSurfaceVariant,fontSize=13.sp)
                                    m.payload?.optJSONObject("file")?.let {if(it.isVoice())VoiceMessage(vm.voices,h,it,pl){selected=m.id;actions=true} else OpenFile(vm,h,pl,it)}
                                    m.sticker?.Art(pl,Modifier.size(124.dp))
                                    if(m.caption!="") Text(linkedText(m.caption),fontSize=15.sp,lineHeight=21.sp)
                                    val count=m.receipts.filter {it.value("id")!=m.author}
                                    val emojis=m.receipts.map { it.value("emoji") }.filter { it.isNotBlank() }
                                        .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }
                                        .joinToString(" ",limit=4,truncated="…") { (emoji,n) -> if(n==1) emoji else "$emoji$n" }
                                    val time=sent.format(clockStyle)
                                    if(emojis.isNotBlank())Text(emojis,fontSize=13.sp,lineHeight=18.sp)
                                    val read=count.count {it.optBoolean("seen")}
                                    val inspected=m.receipts.any {it.optBoolean("keeper")}
                                    val edited=if(m.raw.optBoolean("edited"))t("Edytowano · ","Edited · ") else ""
                                    val pending=m.raw.optBoolean("pending")
                                    val details=edited+time+
                                        (if(pending)t(", wysyłanie",", sending") else if(own)t(", dostarczono: ",", delivered: ")+count.size+t(", odczytano: ",", read: ")+read else "")+
                                        (if(inspected)t(", odczytane przez Keepera",", read by Keeper") else "")
                                    Row(Modifier.align(Alignment.End).clearAndSetSemantics {contentDescription=details},
                                        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                                        Text(edited+time,fontSize=11.sp,lineHeight=16.sp,color=colors.onSurfaceVariant)
                                        if(pending)Glyph("clock",12,colors.onSurfaceVariant)
                                        else if(own)Text("✓${count.size}  ✓✓$read",fontSize=11.sp,lineHeight=16.sp,
                                            color=if(read>0)colors.primary else colors.onSurfaceVariant)
                                        if(inspected)Glyph("shield",15,colors.primary,true)
                                    }
                                }
                            }
                        }
                    }
                }
                if(filter.active) {
                    items(history.hits,key={it.id}) { hit ->
                        Column(full.clickable { changeWindow(hit.before,hit.id) }.padding(vertical=8.dp)) {
                            Text((if(hit.pinned)"📌 " else "")+hit.author+" · "+localTime(hit.sent,pl),
                                fontSize=12.sp,color=colors.primary)
                            Text(hit.preview,maxLines=3,overflow=TextOverflow.Ellipsis)
                        }
                    }
                    if(history.more) item { TextButton(onClick={history.attempt++}) { Text(t("Więcej wyników","More results")) } }
                } else if(fetched.size>=limit || events.cursor!=null) item {TextButton(onClick={
                    if(fetched.size>=limit) limit+=CHAT_WINDOW else eventPages=events.pages+1
                }) { Text(t("Starsze","Older")) }}
            }
        }
        HorizontalDivider(color=colors.outlineVariant)
        // Messages still waiting are in the conversation, marked with a clock.
        val outgoing=vm.outgoing.filter { it.hold==h && it.failed }
        if(outgoing.isNotEmpty()) {
            var expanded by remember(h) { mutableStateOf(false) }
            TextButton(onClick={expanded=true}) { Text(t("Nie wysłano","Not sent")+" (${outgoing.size})",color=colors.error) }
            if(expanded) AlertDialog(onDismissRequest={expanded=false},
                title={Text(t("Niewysłane wiadomości","Unsent messages"))},
                text={LazyColumn(Modifier.heightIn(max=360.dp)) {
                    items(outgoing,key={it.job}) { item ->
                        Column(Modifier.padding(vertical=6.dp)) {
                            val content=item.content
                            Text((if(item.edit)t("Edycja","Edit") else t("Wiadomość","Message"))+" · "+label(item.role),fontSize=13.sp,color=colors.onSurfaceVariant)
                            content?.value("text")?.takeIf { it.isNotBlank() }?.let { Text(it,maxLines=4,overflow=TextOverflow.Ellipsis) }
                            content?.optJSONObject("file")?.let { Text((if(it.isVoice())"" else "📎 ")+fileTitle(it,pl),maxLines=1,overflow=TextOverflow.Ellipsis) }
                            Sticker.find(content?.value("sticker"))?.let { Text(it.label(pl)) }
                            Text(problemText(item.reason,pl),color=colors.error,fontSize=13.sp,lineHeight=18.sp)
                            FlowRow {
                                TextButton(enabled=!vm.busy,onClick={vm.resolveSend(item.job,true)}) { Text(t("Ponów","Retry")) }
                                // Returns the text to the composer, unless something else is already there.
                                if(content!=null && !item.edit) TextButton(enabled=!vm.busy && composer.edit.isEmpty() && composer.store(h)==null,onClick={
                                    composer.restore(content.put("audience",item.role).put("replyRole",item.role))
                                    expanded=false
                                    vm.resolveSend(item.job,false)
                                }) { Text(t("Popraw","Edit")) }
                                TextButton(enabled=!vm.busy,onClick={vm.resolveSend(item.job,false)}) { Text(t("Odrzuć","Discard")) }
                            }
                        }
                    }
                }},
                confirmButton={TextButton(onClick={expanded=false}) { Text(t("Zamknij","Close")) }})
        }
        if(can("send") && typing.isNotBlank()) Text(typing+t(" pisze…"," is typing…"),Modifier.padding(horizontal=6.dp,vertical=3.dp),
            fontSize=12.sp,lineHeight=16.sp,maxLines=1,overflow=TextOverflow.Ellipsis,color=colors.onSurfaceVariant)
        if(composer.edit.isNotEmpty() || composer.reply!=null) Row(full.background(colors.surfaceContainer,RoundedCornerShape(12.dp)),
            verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(start=12.dp,top=6.dp,bottom=6.dp)) {
                Text(if(composer.edit.isNotEmpty())t("Edycja","Editing") else writing.quoted?.raw?.value("name") ?: t("Odpowiedź","Reply"),
                    fontSize=12.sp,lineHeight=16.sp,fontWeight=FontWeight.SemiBold,color=colors.primary,
                    maxLines=1,overflow=TextOverflow.Ellipsis)
                if(composer.reply!=null)Text(writing.quoted?.summary(pl) ?: t("Wiadomość niedostępna","Message unavailable"),
                    maxLines=1,overflow=TextOverflow.Ellipsis,fontSize=14.sp,lineHeight=18.sp)
            }
            IconButton(onClick={composer.cancelContext()}) {Icon(Icons.Default.Close,t("Anuluj","Cancel"))}
        }
        if(!writing.valid && can("send") && !loading) Text(
            if(composer.reply!=null || composer.edit.isNotEmpty()) t("Nie można wysłać do tej grupy.","Cannot send to this audience.")
            else t("Wybierz dostępnych odbiorców.","Select an available audience."),
            fontSize=13.sp,lineHeight=17.sp,color=colors.error)
        composer.sticker?.let { art ->
            Row(verticalAlignment=Alignment.CenterVertically) {
                art.Art(pl,Modifier.size(64.dp))
                Text(art.label(pl),fontSize=13.sp)
                IconButton(onClick={composer.pick(null)}) {
                    Icon(Icons.Default.Close,t("Usuń naklejkę","Remove sticker"))
                }
            }
        }
        composer.file?.let { f ->
            Row(full,verticalAlignment=Alignment.CenterVertically) {
                Text((if(f.isVoice())"" else "📎 ")+fileTitle(f,pl),Modifier.weight(1f),fontSize=14.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                IconButton(onClick={composer.attach(null)}){Icon(Icons.Default.Close,t("Usuń załącznik","Remove attachment"))}
            }
        }
        if(can("send") && can("attach")) FailedUploadRow(vm,h,pl,composer.upload){composer.attach(it)}
        for(note in composer.unsent) UnsentVoice(note,pl,{composer.unsent.remove(note);vm.sendVoice(h,note)}) {
            composer.unsent.remove(note)
            note.recording.file.delete()
        }
        val hint=when(dictation.problem) {
            DictationProblem.MISSING -> t("Ten telefon nie ma rozpoznawania mowy.","This phone has no speech recognition.")
            DictationProblem.LANGUAGE -> t("Dodaj język polski w ustawieniach rozpoznawania mowy telefonu.","Add English in the phone’s speech recognition settings.")
            DictationProblem.OFFLINE -> t("Dyktowanie wymaga teraz połączenia.","Dictation needs a connection right now.")
            DictationProblem.FAILED -> t("Nie udało się dyktować. Spróbuj ponownie.","Dictation failed. Try again.")
            null -> if(dictation.active && dictation.service) t("Mowę rozpoznaje usługa telefonu. Dźwięk może trafić do internetu.",
                "Your phone’s speech service is listening. It may send audio online.") else ""
        }
        if(hint.isNotEmpty())Text(hint,Modifier.padding(horizontal=6.dp,vertical=3.dp),fontSize=12.sp,lineHeight=16.sp,
            color=if(dictation.problem==null)colors.onSurfaceVariant else colors.error)
        fun afterSending() {
            dictation.release()
            error="";composer.clear();vm.storeDrafts();query="";pinsOnly=false
            if(window!=null) changeWindow(null)
        }
        val fixed=composer.edit.isNotEmpty() || composer.reply!=null
        val limited=target.isNotEmpty() && target!=defaultRole
        val choosable=!fixed
        LaunchedEffect(fixed,composer.draft) { picker.open=false }
        @Composable fun tag() {
            if(limited) AudienceTag(label(target),audiences.find { it.id==target }?.color,writing.valid,fixed,pl,{picker.open=true}) {address("")}
        }
        @Composable fun panel() { if(!fixed)AudiencePanel(picker,audiences,if(limited)target else "",when {
            eligible.isNotEmpty() -> ""
            roles.none { it.value("id")!=defaultRole } && can("createRole") -> t("Dodaj rolę w zakładce Hold, aby pisać tylko do wybranych osób.","Add a role in the Hold tab to write only to some people.")
            roles.none { it.value("id")!=defaultRole } -> t("Ten Hold nie ma jeszcze ról.","This Hold has no roles yet.")
            else -> t("Nie możesz pisać do żadnej roli osobno.","You can’t write to a single role.")
        },pl,::address) }
        @Composable fun sender(name:String,symbol:String,ready:Boolean,send:()->Unit) =
            SendButton(picker,pl,name,t("Odbiorcy: ","Audience: ")+label(target),symbol,ready,choosable,!fixed && !writing.valid,{
                if(composer.edit.isNotEmpty())warn(t("Edycja nie zmienia odbiorców.","Editing does not change the audience."))
                else if(fixed)warn(t("Odpowiedź zobaczą ci sami odbiorcy.","A reply goes to the same audience."))
            },::address,send)
        if(choosable && eligible.isNotEmpty() && !audienceKnown && !limited && composer.draft.isNotBlank() && !dictation.active)
            Text(t("Przytrzymaj „Wyślij”, aby wybrać odbiorców.","Hold Send to choose who sees it."),Modifier.align(Alignment.End).alpha(if(picker.open)0f else 1f).padding(horizontal=6.dp,vertical=3.dp),
                fontSize=12.sp,lineHeight=16.sp,color=colors.onSurfaceVariant)
        if(!can("send")) Text(if(vm.outdated)t("Zaktualizuj aplikację, aby pisać.","Update the app to send messages.") else t("Tylko odczyt","Read only"),Modifier.padding(12.dp))
        else if(recording) {
            tag()
            RecordingBar(voice,pl) {
                Box {
                    sender(t("Zakończ i wyślij","Finish and send"),"send",writing.valid && can("attach")) {
                        val result=voice.finish()
                        if(result==null) warn(t("Nagranie jest za krótkie.","The recording is too short."))
                        else {
                            vm.sendVoice(h,VoiceNote(result,target,composer.reply?.id.orEmpty()))
                            afterSending()
                        }
                    }
                    panel()
                }
            }
        }
        else Row(full.padding(vertical=6.dp),verticalAlignment=Alignment.Bottom) {
            if(can("attach") && composer.edit.isBlank() && !dictation.active)
                AddFile(vm,h,pl,composer.upload,chat=true){composer.attach(it)}
            val placeholder=if(dictation.active)t("Mów…","Speak…") else t("Wiadomość","Message")
            // Text that arrives from elsewhere, such as dictation, moves the cursor to its end.
            var typed by remember { mutableStateOf(TextFieldValue(composer.draft)) }
            val field=if(typed.text==composer.draft)typed else TextFieldValue(composer.draft,TextRange(composer.draft.length))
            Column(Modifier.weight(1f).background(colors.surfaceContainer,RoundedCornerShape(22.dp))) {
              tag()
              Row(verticalAlignment=Alignment.Bottom) {
                BasicTextField(field,{
                    if(it.text.length<=MESSAGE_LIMIT) {
                        if(it.text!=composer.draft) {composer.draft=it.text;dictation.problem=null;lastTyped=android.os.SystemClock.elapsedRealtime()}
                        typed=it
                    }
                },
                    Modifier.weight(1f).heightIn(min=48.dp).semantics{contentDescription=placeholder},
                    maxLines=5,cursorBrush=SolidColor(colors.primary),
                    textStyle=MaterialTheme.typography.bodyLarge.copy(color=colors.onSurface,fontSize=16.sp,lineHeight=22.sp),
                    decorationBox={field ->
                        Box(Modifier.padding(start=14.dp,end=6.dp,top=10.dp,bottom=10.dp),contentAlignment=Alignment.CenterStart) {
                            if(composer.draft.isEmpty())Text(placeholder,color=colors.onSurfaceVariant,maxLines=1,
                                overflow=TextOverflow.Ellipsis,fontSize=16.sp,lineHeight=22.sp)
                            field()
                        }
                    })
                if(can("attach") && !uploading && composer.edit.isBlank() && !dictation.active)
                    IconButton(onClick={pickingSticker=true},modifier=Modifier.semantics { contentDescription=t("Naklejki","Stickers") }) {
                        Glyph("smile",22,colors.onSurfaceVariant)
                    }
              }
            }
            val message=writing.message
            val ready=message!=null && !uploading
            val untouched=composer.draft.isBlank() && composer.file==null && composer.sticker==null && composer.edit.isEmpty()
            Box {
                if(dictation.active) StopDictation(dictation,pl)
                else if(untouched && writing.valid && !uploading)
                    MicButton(pl,if(can("attach")) {{speak(true)}} else null) {speak(false)}
                else sender(if(composer.edit.isEmpty())t("Wyślij","Send") else t("Zapisz","Save"),if(composer.edit.isEmpty())"send" else "check",ready) {
                    if(message!=null) {
                        vm.sendMessage(h,message)
                        afterSending()
                    }
                }
                panel()
            }
        }
    }
    if(current!=null) {
        val id=current.id
        val own=current.author==me
        val others=current.receipts
        var findReader by remember(id,actions) { mutableStateOf("") }
        val receipts=remember(current,findReader) { current.receiptGroups(findReader) }
        val total=if(actions)others.size else others.count { it.optBoolean("seen") }
        @Composable fun person(row:JSONObject) {
            Row(full.padding(vertical=6.dp),verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(row.value("name")+if(row.value("id")==me)t(" (Ty)"," (you)") else "",fontWeight=FontWeight.Medium)
                    val tags=listOfNotNull(
                        if(row.optBoolean("keeper")) "Keeper" else null,
                        if(row.value("id")==current.author)t("Nadawca","Sender") else null
                    )
                    if(tags.isNotEmpty())Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                        if(row.optBoolean("keeper"))Glyph("shield",15,colors.primary,true)
                        Text(tags.joinToString(" · "),color=colors.primary,fontSize=12.sp,lineHeight=16.sp)
                    }
                }
                if(row.value("emoji").isNotBlank())Text(row.value("emoji"),fontSize=18.sp)
            }
        }
        Dialog(onDismissRequest={selected=""},properties=DialogProperties(usePlatformDefaultWidth=false)) {
          BoxWithConstraints(Modifier.padding(16.dp).imePadding()) {
          Surface(Modifier.widthIn(max=480.dp).fillMaxWidth().heightIn(max=maxHeight*0.88f),
              shape=RoundedCornerShape(20.dp),color=colors.surface) {
            Column(Modifier.padding(horizontal=16.dp,vertical=8.dp)) {
              Row(full,verticalAlignment=Alignment.CenterVertically) {
                  Text(if(actions)t("Wiadomość","Message") else t("Wyświetlili","Seen by"),Modifier.weight(1f),
                      fontSize=19.sp,lineHeight=24.sp,fontWeight=FontWeight.Bold)
                  IconButton(onClick={selected=""}){Icon(Icons.Default.Close,t("Zamknij","Close"))}
              }
              LazyColumn(full.weight(1f,fill=false)) {
                if(actions) item("actions") { Column {
                    if(can("react") && can("send")) {
                        val mine=others.firstOrNull { it.value("id")==me }?.value("emoji")
                        var expanded by remember(id) { mutableStateOf(false) }
                        val choices=listOf("👍","❤️","😂","🎉","😮","😢","🔥","👏","🙏","👀",
                            "✅","💪","🤔","😍","😅","👎","💯","🚀","🥳","😡")
                        val quick=(listOfNotNull(mine?.takeIf { it in choices })+choices).distinct()
                        FlowRow(full,horizontalArrangement=Arrangement.SpaceEvenly,maxItemsInEachRow=5) {
                                for(emoji in quick.take(if(expanded) choices.size else 4)) {
                                    val active=mine==emoji
                                    IconButton(onClick={
                                        val read=current.readVersion(me,keeper,opened)
                                        act("react",current,JSONObject().put("emoji",if(active) "" else emoji)) {
                                            if(read!=null) sendReceipts("read",mapOf(id to read))
                                        }
                                    },modifier=Modifier.background(if(active) colors.primaryContainer else colors.surface,
                                        RoundedCornerShape(16.dp)).semantics { this.selected=active }) {
                                        Text(emoji,fontSize=20.sp)
                                    }
                                }
                        }
                        TextButton(onClick={expanded=!expanded}) {
                            Text(if(expanded)t("Zwiń","Show less") else t("Więcej reakcji","More reactions"))
                        }
                    }
                    if(current.caption.isNotBlank()) {
                        var allText by remember(id){mutableStateOf(false)}
                        var clipped by remember(current.caption){mutableStateOf(false)}
                        androidx.compose.foundation.text.selection.SelectionContainer {
                            Text(current.caption,full.padding(vertical=6.dp),fontSize=14.sp,lineHeight=19.sp,
                                maxLines=if(allText)Int.MAX_VALUE else 3,overflow=TextOverflow.Ellipsis,
                                onTextLayout={if(!allText)clipped=it.hasVisualOverflow})
                        }
                        if(clipped || allText)TextButton(onClick={allText=!allText}) {
                            Text(if(allText)t("Zwiń","Show less") else t("Pokaż całość","Show full message"))
                        }
                    }
                    FlowRow(full,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                    if(can("send") && access.canSendTo(current.role))
                        Action(t("Odpowiedz","Reply"),weight=Weight.TONE){composer.replyTo(current);selected=""}
                    if(own && can("send") && can("editMessage")) Action(t("Edytuj","Edit"),enabled=!uploading && !recording,weight=Weight.PLAIN){composer.edit(current);selected=""}
                    if(can("pin")) Action(if(current.raw.optBoolean("pin"))t("Odepnij","Unpin") else t("Przypnij","Pin"),weight=Weight.PLAIN){act("pin",current,JSONObject().put("on",!current.raw.optBoolean("pin")))}
                    if(can(if(own)"removeMessage" else "moderate")) {
                        var sure by remember { mutableStateOf(false) }
                        Action(if(sure)t("Potwierdź usunięcie","Confirm deletion") else t("Usuń","Delete"),weight=Weight.PLAIN,danger=true){if(sure)act("delete",current) else sure=true}
                    }
                    }
                    HorizontalDivider(color=colors.outlineVariant)
                } }
                if(total>8 || findReader.isNotBlank())item("search") {
                    OutlinedTextField(findReader,{findReader=it},full,singleLine=true,label={Text(t("Szukaj osoby","Find member"))})
                }
                if(receipts.seen.isNotEmpty()) {
                    item("read"){SectionLabel("✓✓ "+t("Odczytano","Read")+" · "+receipts.seen.size)}
                    items(receipts.seen,key={it.value("id")}) {person(it)}
                }
                if(actions && receipts.deliveredOnly.isNotEmpty()) {
                    item("delivered"){SectionLabel("✓ "+t("Dostarczono, nie odczytano","Delivered, unread")+" · "+receipts.deliveredOnly.size)}
                    items(receipts.deliveredOnly,key={it.value("id")}) {person(it)}
                }
                if(receipts.seen.isEmpty() && (!actions || receipts.deliveredOnly.isEmpty()))item("empty") {
                    Text(when {
                        findReader.isNotBlank() -> t("Brak wyników","No matches")
                        actions -> t("Brak potwierdzeń dostarczenia","No delivery receipts yet")
                        else -> t("Brak potwierdzeń odczytu","No read receipts yet")
                    },color=colors.onSurfaceVariant)
                }
              }
            }
          }
          }
        }
    }
}
