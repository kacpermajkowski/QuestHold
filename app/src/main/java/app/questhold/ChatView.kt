package app.questhold

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.lifecycle.*
import kotlinx.coroutines.*
import org.json.JSONObject
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ChatView(vm:AccountModel,g:JSONObject,pl:Boolean,search:Boolean) {
    fun t(p:String,e:String)=if(pl)p else e
    val ctx=LocalContext.current
    val lifecycle=(ctx as MainActivity).lifecycle
    val prefs=ctx.getSharedPreferences("routing",0)
    val h=g.getString("id")
    val me=vm.groups.value("me")
    val keeper=me==g.value("keeper")
    fun can(key:String)=g.getJSONObject("rights").optInt(key,-1)>=0
    val roles=g.rows("roles")
    val mine=g.rows("members").find {it.value("person")==me}?.strings("roles").orEmpty()
    val defaultRole=roles.find { it.optInt("priority")==0 }?.value("id")
    val eligible=roles.filter {it.optInt("priority")>0 && can("sendRole") && (keeper || it.optBoolean("outside") || it.value("id") in mine)}
    fun label(id:String)=if(id.isEmpty() || id==defaultRole)t("Wszyscy · Default","Everyone · Default") else roles.find{it.value("id")==id}?.value("title") ?: t("Usunięta rola","Deleted role")
    var audience by remember { mutableStateOf(prefs.getString(h,"").orEmpty().takeUnless { it==defaultRole }.orEmpty()) }
    var opened by remember { mutableStateOf(emptySet<String>()) }
    var letters by remember { mutableStateOf(emptyList<Letter>()) }
    var events by remember { mutableStateOf(emptyList<Entry>()) }
    var typing by remember { mutableStateOf("") }
    var lastTyped by remember { mutableLongStateOf(0L) }
    var limit by remember { mutableIntStateOf(60) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf("") }
    var file by remember { mutableStateOf<JSONObject?>(null) }
    var sticker by remember { mutableStateOf<Sticker?>(null) }
    var pickingSticker by remember { mutableStateOf(false) }
    var uploading by remember { mutableStateOf(false) }
    if(pickingSticker && can("attach") && can("send")) {
        StickerPicker(pl,{pickingSticker=false}) {
            sticker=it
            file=null
            pickingSticker=false
        }
    }
    var edit by remember { mutableStateOf("") }
    var reply by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf("") }
    var actions by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var pinsOnly by remember { mutableStateOf(false) }
    var window by remember { mutableStateOf<ChatCursor?>(null) }
    var jumpTo by remember { mutableStateOf("") }
    val filter=HistoryFilter(query,pinsOnly,pl)
    var refresh by remember { mutableIntStateOf(0) }
    val list=rememberLazyListState()
    val history=rememberHistorySearch(vm,h,lifecycle,filter,letters,limit,keeper,opened,refresh)
    LaunchedEffect(history) {
        if(!filter.active) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            snapshotFlow {
                val visible=list.layoutInfo.visibleItemsInfo.map { it.key.toString() }.toSet()
                history.hits.mapNotNull { it.id.takeIf(visible::contains) }.toSet()
            }.collect { ids ->
                if(ids.isNotEmpty()) try { vm.channel(h) { history.markVisible(this,ids) } }
                catch(e:CancellationException) { throw e }
                catch(_:Exception) { error=t("Brak synchronizacji czatu","Chat unavailable") }
            }
        }
    }
    fun changeWindow(cursor:ChatCursor?,destination:String="") {
        window=cursor
        limit=if(cursor==null) 60 else HISTORY_PAGE
        letters=emptyList()
        loading=true
        query=""
        pinsOnly=false
        jumpTo=destination
        refresh++
    }
    val scope=rememberCoroutineScope()
    val colors=MaterialTheme.colorScheme
    val full=Modifier.fillMaxWidth()
    val current=letters.find {it.id==selected && it.payload!=null}
    val editing=letters.find {it.id==edit}
    val target=editing?.raw?.value("role") ?: audience
    val valid=(target.isBlank() || target==defaultRole || eligible.any {it.value("id")==target}) && (edit.isEmpty() || editing?.payload!=null)
    fun act(block:Channel.()->Unit,success:()->Unit={}) {
        if(working) return
        working=true
        scope.launch {
            try {
                vm.channel(h,block)
                success()
                selected=""
                error=""
                refresh++
            } catch(e:CancellationException){throw e}
            catch(_:Exception){error=t("Operacja nie powiodła się. Sprawdź dostęp i połączenie.","Failed. Check permissions and connection.")}
            finally {working=false}
        }
    }
    DisposableEffect(lifecycle) {
        Sync.openChat=h
        ctx.getSystemService(android.app.NotificationManager::class.java).cancel(h,24)
        val observer=LifecycleEventObserver { _,event->
            if(event==Lifecycle.Event.ON_RESUME) {
                Sync.openChat=h
                ctx.getSystemService(android.app.NotificationManager::class.java).cancel(h,24)
            }
            if(event==Lifecycle.Event.ON_PAUSE) {
                Sync.openChat=null
                opened=emptySet(); selected="";letters=emptyList()
                if(edit!=""){draft="";file=null;sticker=null;edit=""}
                reply=""
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); if(Sync.openChat==h) Sync.openChat=null }
    }
    LaunchedEffect(refresh,limit,opened,window) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while(isActive) {
                val visible=list.layoutInfo.visibleItemsInfo.map {it.key.toString()}.toSet()
                val previous=letters
                val access=opened+listOfNotNull(defaultRole)
                try {
                    val recent=android.os.SystemClock.elapsedRealtime()-lastTyped<2700 && draft.isNotBlank() && valid
                    val priorEvents=events
                    val result=vm.channel(h){
                        val mail=inbox(previous,limit,access,visible,window)
                        if(recent && can("send"))runCatching {rpc("sync","typing",JSONObject().put("role",target.ifBlank{null}))}
                        val names=rpc("sync","presence",JSONObject()).strings("names").joinToString()
                        Triple(mail,entries(priorEvents),names)
                    }
                    letters=result.first
                    events=result.second
                    typing=result.third
                    loading=false
                } catch(e:CancellationException){throw e}
                catch(_:Exception){loading=false;error=t("Brak synchronizacji czatu","Chat unavailable")}
                delay(if(vm.relay)1600 else 6000)
            }
        }
    }
    Column(Modifier.fillMaxSize().padding(horizontal=10.dp)) {
        LaunchedEffect(search) { if(!search){query="";pinsOnly=false} }
        LaunchedEffect(filter) {
            if(filter.active && window!=null) {
                window=null;limit=60;letters=emptyList();loading=true;jumpTo=""
            }
            if(filter.active) list.scrollToItem(0)
        }
        if(search) Row(full,verticalAlignment=Alignment.CenterVertically) {
            OutlinedTextField(query,{query=it},Modifier.weight(1f),singleLine=true,
                placeholder={Text(t("Szukaj w rozmowie","Find in chat"))})
            FilterChip(selected=pinsOnly,onClick={pinsOnly=!pinsOnly},
                label={Text(t("Przypięte","Pinned"))})
        }
        if(window!=null) TextButton(onClick={changeWindow(null)}) { Text(t("Wróć do najnowszych","Back to latest")) }
        if(error.isNotBlank()) Text(error,full.clickable{error="";refresh++},color=colors.error,fontSize=13.sp)
        if(loading || history.busy) LinearProgressIndicator(full)
        if(history.failed) TextButton(onClick={history.attempt++}) {
            Text(t("Nie pobrano starszych wiadomości · Ponów","Couldn’t load older messages · Retry"))
        }
        val links=remember(events) { EntryLinks(events) }
        val names=g.rows("members").associate { it.value("person") to it.value("nickname") }
        val system=events.filter{it.clear!=null && (it.kind=="quest" || it.kind=="penalty")}.flatMap { e->
            val role=if(e.row.value("visibility")=="role")e.row.value("audience").takeUnless { it==defaultRole }.orEmpty() else ""
            fun event(tag:String,time:String,description:String):Letter {
                val raw=JSONObject().put("id",e.id+tag).put("sent",time).put("name","QuestHold")
                    .put("system",true).put("entry",e.id).put("kind",e.kind).put("role",role).put("access",true)
                val detail=when {
                    e.kind=="penalty" -> listOfNotNull(names[e.recipient],links.penaltyContext(e,pl))
                    tag=="new" || tag=="lost" -> listOfNotNull(names[e.recipient],localTime(e.row.value("deadline")))
                    tag=="end" -> listOfNotNull(names[e.row.value("completed_by")])
                    else -> emptyList()
                }.filter { it.isNotBlank() }.joinToString(" · ")
                val text=description+" · "+e.title+if(detail.isBlank()) "" else "\n"+detail
                return Letter(raw,JSONObject().put("text",text),null)
            }
            buildList {
                add(event("new",e.row.value("created"),if(e.kind=="quest")t("Dodano zadanie","Quest created") else t("Nałożono karę","Penalty given")))
                if(e.kind=="quest" && e.closed) add(event("end",e.row.value("changed"),when(e.state){
                    "done"->t("Wykonano","Completed");"late"->t("Wykonano po terminie","Completed late")
                    "failed"->t("Porażka","Failed");else->t("Anulowano","Cancelled")
                }))
                if(e.kind=="quest") {
                    for(reminder in e.chatReminders(me,limit)) {
                        add(event(reminder.id,reminder.time.toString(),reminder.text))
                    }
                }
                if(e.kind=="quest" && e.row.optBoolean("overdue") && e.cfg.optBoolean("reward"))
                    add(event("lost",e.row.value("overdue_at").ifBlank { e.row.value("deadline").ifBlank { e.row.value("changed") } },t("Utracona nagroda","Reward lost")+" · "+e.clear?.value("reward")))
            }
        }
        val cutoff=window?.let { OffsetDateTime.parse(it.sent).toInstant() }
        val shown=(letters+system).filter {
            filter.accepts(it,keeper,opened) && (cutoff==null || !OffsetDateTime.parse(it.raw.value("sent")).toInstant().isAfter(cutoff))
        }
            .sortedByDescending {OffsetDateTime.parse(it.raw.value("sent")).toInstant()}
        LaunchedEffect(jumpTo,query,loading) {
            if(jumpTo.isNotEmpty() && query.isBlank() && !loading) {
                val index=shown.indexOfFirst { it.id==jumpTo }
                if(index>=0) list.scrollToItem(index)
                else error=t("Wiadomość niedostępna","Message unavailable")
                jumpTo=""
            }
        }
        val pins=shown.withIndex().filter { (_,m) ->
            m.raw.optBoolean("pin") && m.payload!=null && (!keeper || m.role.isBlank() || m.role in opened)
        }
        var showPins by remember(h,query,pins.map { it.value.id }) { mutableStateOf(false) }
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
            LazyColumn(state=list,reverseLayout=true,verticalArrangement=Arrangement.spacedBy(6.dp),modifier=Modifier.fillMaxSize()) {
                itemsIndexed(shown,key={_,letter->letter.id}) { index,m ->
                    val own=m.author==me
                    val unlocked=m.payload!=null && (!keeper || m.role.isBlank() || m.role in opened)
                    if(m.raw.optBoolean("system") && unlocked) {
                        Text(m.text,Modifier.fillMaxWidth().clickable {
                            vm.openEntry(h,m.raw.getString("kind"),m.raw.getString("entry"))
                        }.padding(vertical=10.dp,horizontal=6.dp),color=colors.primary,fontSize=13.sp,lineHeight=17.sp,
                            maxLines=4,overflow=TextOverflow.Ellipsis,
                            textAlign=androidx.compose.ui.text.style.TextAlign.Center)
                        return@itemsIndexed
                    }
                    var taps by remember { mutableIntStateOf(0) }
                    var last by remember { mutableLongStateOf(0L) }
                    val older=shown.getOrNull(index+1)
                    val grouped=unlocked && older!=null && older.payload!=null && older.author==m.author &&
                        older.role==m.role && !older.raw.optBoolean("system") &&
                        m.raw.value("sent").take(10)==older.raw.value("sent").take(10) &&
                        java.time.Duration.between(OffsetDateTime.parse(older.raw.value("sent")),OffsetDateTime.parse(m.raw.value("sent"))).seconds<300
                    Row(full.padding(top=if(grouped)0.dp else 8.dp),horizontalArrangement=if(own && unlocked)Arrangement.End else Arrangement.Start) {
                        if(!own && unlocked) {
                            if(!grouped) Initials(m.raw.value("name")) else Spacer(Modifier.width(30.dp))
                            Spacer(Modifier.width(8.dp))
                        }
                        Surface(shape=RoundedCornerShape(if(own)14.dp else 4.dp,if(own)4.dp else 14.dp,14.dp,14.dp),
                            color=if(own && unlocked)colors.surfaceVariant else colors.surfaceContainer,
                            modifier=Modifier.widthIn(max=282.dp).heightIn(min=48.dp).combinedClickable(onClick={
                                if(unlocked){selected=m.id;actions=false}
                                else if(keeper && m.role.isNotBlank()) {
                                    val now=android.os.SystemClock.elapsedRealtime()
                                    taps=if(now-last<650)taps+1 else 1
                                    last=now
                                    if(taps>=3){opened=opened+m.role;taps=0}
                                }
                            },onLongClick={if(unlocked){selected=m.id;actions=true}})) {
                            Column(Modifier.padding(horizontal=12.dp,vertical=7.dp)) {
                                if(!unlocked) {
                                    Text("🔒 "+when {
                                        !m.raw.optBoolean("access") -> t("Wymagana rola: ","Requires ")+label(m.role)
                                        keeper && m.role.isNotBlank() && m.role !in opened -> label(m.role)+t(" · stuknij 3 razy"," · tap 3 times")
                                        else -> t("Oczekiwanie na klucz","Waiting for a key")
                                    },fontSize=13.sp,color=colors.onSurfaceVariant)
                                } else {
                                    val parent=letters.find { it.id==m.payload?.value("reply") && it.payload!=null && it.role==m.role }
                                    if(!grouped && (!own || m.role.isNotBlank())) Text(m.raw.value("name")+if(m.role.isBlank())"" else " · "+label(m.role),color=colors.primary,fontSize=12.sp,lineHeight=16.sp,fontWeight=FontWeight.Bold)
                                    if(parent!=null) Text("↳ "+parent.summary(pl),Modifier.clickable(
                                        onClickLabel=t("Przejdź do wiadomości","Jump to message")
                                    ) { query=""; pinsOnly=false; jumpTo=parent.id }.padding(vertical=6.dp),
                                        maxLines=1,overflow=TextOverflow.Ellipsis,color=colors.onSurfaceVariant,fontSize=13.sp)
                                    m.payload?.optJSONObject("file")?.let {OpenFile(vm,h,pl,it)}
                                    m.sticker?.Art(pl,Modifier.size(124.dp))
                                    if(m.caption!="") Text(linkedText(m.caption),fontSize=15.sp,lineHeight=21.sp)
                                    val count=m.receipts.filter {it.value("id")!=m.author}
                                    val emojis=m.receipts.map { it.value("emoji") }.filter { it.isNotBlank() }
                                        .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }
                                        .joinToString(" ",limit=4,truncated="…") { (emoji,n) -> if(n==1) emoji else "$emoji$n" }
                                    val time=OffsetDateTime.parse(m.raw.getString("sent")).atZoneSameInstant(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("HH:mm"))
                                    Text(emojis+" "+time+(if(m.raw.optBoolean("edited"))t(" · edytowano"," · edited") else "")+
                                        (if(own)"  ✓"+count.size+"  ✓✓"+count.count{it.optBoolean("seen")} else "")+
                                        (if(m.receipts.any {it.optBoolean("keeper")})"  👁 K" else ""),fontSize=11.sp,lineHeight=16.sp,color=colors.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
                if(filter.active) {
                    items(history.hits,key={it.id}) { hit ->
                        Column(full.clickable { changeWindow(hit.before,hit.id) }.padding(vertical=8.dp)) {
                            Text((if(hit.pinned)"📌 " else "")+hit.author+" · "+localTime(hit.sent),
                                fontSize=12.sp,color=colors.primary)
                            Text(hit.preview,maxLines=3,overflow=TextOverflow.Ellipsis)
                        }
                    }
                    if(history.more) item { TextButton(onClick={history.attempt++}) { Text(t("Więcej wyników","More results")) } }
                } else if(letters.size>=limit) item {TextButton(onClick={limit+=60}) { Text(t("Starsze","Older")) }}
            }
        }
        HorizontalDivider(color=colors.outlineVariant)
        val outgoing=vm.outgoing.filter { it.hold==h }
        if(outgoing.isNotEmpty()) {
            var expanded by remember(h) { mutableStateOf(false) }
            val failed=outgoing.count { it.failed }
            val waiting=outgoing.size-failed
            TextButton(onClick={expanded=true}) {
                Text(listOfNotNull(
                    if(failed>0) t("Nie wysłano","Failed")+" ($failed)" else null,
                    if(waiting>0) t("W kolejce","Queued")+" ($waiting)" else null
                ).joinToString(" · "),color=if(failed>0) colors.error else colors.primary)
            }
            if(expanded) AlertDialog(onDismissRequest={expanded=false},
                title={Text(t("Wysyłka","Outbox"))},
                text={LazyColumn(Modifier.heightIn(max=360.dp)) {
                    items(outgoing,key={it.job}) { item ->
                        Column(Modifier.padding(vertical=6.dp)) {
                            Text((if(item.edit)t("Edycja","Edit") else t("Wiadomość","Message"))+" · "+label(item.role))
                            if(item.failed) {
                                Text(t("Serwer odrzucił zmianę","Rejected by server"),color=colors.error)
                                Row {
                                    TextButton(enabled=!vm.busy,onClick={vm.resolveSend(item.job,true)}) { Text(t("Ponów","Retry")) }
                                    TextButton(enabled=!vm.busy,onClick={vm.resolveSend(item.job,false)}) { Text(t("Odrzuć","Discard")) }
                                }
                            } else Text(t("Oczekuje na synchronizację","Waiting for sync"))
                        }
                    }
                }},
                confirmButton={TextButton(onClick={expanded=false}) { Text(t("Zamknij","Close")) }})
        }
        if(can("send")) {
        Row(full,verticalAlignment=Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                TextButton(onClick={menu=true},enabled=edit.isBlank() && can("send")) {
                    Glyph("people",16)
                    Spacer(Modifier.width(6.dp))
                    Text(label(target),Modifier.weight(1f,false),maxLines=1,overflow=TextOverflow.Ellipsis)
                    Icon(Icons.Default.ArrowDropDown,null)
                }
                DropdownMenu(expanded=menu,onDismissRequest={menu=false}) {
                    (listOf("")+eligible.map {it.getString("id")}).forEach { id ->
                        DropdownMenuItem(text={Text(label(id))},onClick={audience=id;prefs.edit().putString(h,id).apply();menu=false})
                    }
                }
            }
        }
        }
        if(edit.isNotEmpty() || reply.isNotEmpty()) Row(verticalAlignment=Alignment.CenterVertically) {
            Text(if(edit.isNotEmpty())t("Edycja","Editing") else "↳ "+letters.find{it.id==reply}?.summary(pl).orEmpty(),Modifier.weight(1f),maxLines=1,overflow=TextOverflow.Ellipsis)
            IconButton(onClick={edit="";reply="";draft="";file=null;sticker=null}) {Icon(Icons.Default.Close,t("Anuluj","Cancel"))}
        }
        if(typing.isNotBlank()) Text(typing+t(" pisze…"," is typing…"),fontSize=12.sp)
        sticker?.let { art ->
            Row(verticalAlignment=Alignment.CenterVertically) {
                art.Art(pl,Modifier.size(64.dp))
                Text(art.label(pl),fontSize=13.sp)
                IconButton(onClick={sticker=null},enabled=!working) {
                    Icon(Icons.Default.Close,t("Usuń naklejkę","Remove sticker"))
                }
            }
        }
        file?.let {f->TextButton(onClick={file=null}){Text("📎 "+f.value("name")+" ×")}}
        if(!can("send")) Text(t("Tylko odczyt","Read only"),Modifier.padding(12.dp))
        else Row(full.padding(bottom=6.dp),verticalAlignment=Alignment.CenterVertically) {
            if(can("attach") && edit.isBlank() && !working)
                AddFile(vm,h,pl,voice=true,onUploading={uploading=it}){file=it;sticker=null}
            OutlinedTextField(draft,{if(it.length<=4000) {draft=it;lastTyped=android.os.SystemClock.elapsedRealtime()}},Modifier.weight(1f),maxLines=4,enabled=!working,
                trailingIcon=if(can("attach") && !working && !uploading && edit.isBlank()) {
                    { IconButton(onClick={pickingSticker=true}) { Text("☺",fontSize=24.sp,
                        modifier=Modifier.semantics { contentDescription=t("Naklejki","Stickers") }) } }
                } else null,
                shape=RoundedCornerShape(10.dp),colors=OutlinedTextFieldDefaults.colors(unfocusedBorderColor=colors.surfaceContainer,unfocusedContainerColor=colors.surfaceContainer,focusedContainerColor=colors.surfaceContainer),placeholder={Text(if(valid)t("Wiadomość","Message") else t("Zmień rolę","Change role"))})
            val media=file!=null || sticker!=null
            IconButton(enabled=valid && (draft.isNotBlank() || media) && (!media || can("attach")) && !working && !uploading,onClick={
                val body=draft.trim();val parent=reply;val change=edit
                val attachment=file
                val art=sticker?.code
                act({send(target,body,parent,change,attachment,art)}) {
                    draft="";file=null;sticker=null;reply="";edit="";query="";pinsOnly=false
                    if(window!=null) changeWindow(null)
                    scope.launch{list.scrollToItem(0)}
                }
            }) {Icon(Icons.AutoMirrored.Filled.Send,t("Wyślij","Send"))}
        }
    }
    if(current!=null) {
        val id=current.id
        val own=current.author==me
        val others=current.receipts
        AlertDialog(onDismissRequest={selected=""},title={Text(if(actions)t("Wiadomość","Message") else t("Wyświetlili","Seen by"))},
            text={Column(Modifier.verticalScroll(rememberScrollState())) {
                if(actions) {
                    if(can("react") && can("send")) {
                        val mine=others.firstOrNull { it.value("id")==me }?.value("emoji")
                        var expanded by remember(id) { mutableStateOf(false) }
                        val choices=listOf("👍","❤️","😂","🎉","😮","😢","🔥","👏","🙏","👀",
                            "✅","💪","🤔","😍","😅","👎","💯","🚀","🥳","😡")
                        val quick=(listOfNotNull(mine?.takeIf { it in choices })+choices).distinct()
                        for(row in quick.take(if(expanded) choices.size else 4).chunked(4)) {
                            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly) {
                                for(emoji in row) {
                                    val active=mine==emoji
                                    IconButton(onClick={
                                        act({action("react",id,JSONObject().put("emoji",if(active) "" else emoji))})
                                    },modifier=Modifier.background(if(active) colors.primaryContainer else colors.surface,
                                        RoundedCornerShape(16.dp)).semantics { this.selected=active }) {
                                        Text(emoji,fontSize=20.sp)
                                    }
                                }
                            }
                        }
                        TextButton(onClick={expanded=!expanded}) {
                            Text(if(expanded)t("Zwiń","Show less") else t("Więcej reakcji","More reactions"))
                        }
                    }
                    if(current.caption.isNotBlank()) androidx.compose.foundation.text.selection.SelectionContainer {
                        Text(current.caption,Modifier.fillMaxWidth().padding(vertical=8.dp))
                    }
                    if(can("send")) TextButton(onClick={reply=id;edit="";selected=""}){Text(t("Odpowiedz","Reply"))}
                    if(own && can("send") && can("editMessage")) TextButton(onClick={
                        edit=id;reply=current.payload?.value("reply").orEmpty();draft=current.caption;sticker=current.sticker;file=current.payload?.optJSONObject("file");selected=""
                    }){Text(t("Edytuj","Edit"))}
                    if(can("pin")) TextButton(onClick={act({action("pin",id)})}){Text(if(current.raw.optBoolean("pin"))t("Odepnij","Unpin") else t("Przypnij","Pin"))}
                    if(can(if(own)"removeMessage" else "moderate")) {
                        var sure by remember { mutableStateOf(false) }
                        TextButton(onClick={if(sure)act({action("delete",id)}) else sure=true}){Text(if(sure)t("Potwierdź usunięcie","Confirm deletion") else t("Usuń","Delete"),color=colors.error)}
                    }
                    Text(t("Odczyt i dostarczenie","Read and delivery"),fontWeight=FontWeight.Bold)
                }
                others.filter{actions || it.optBoolean("seen")}.forEach {
                    Text((if(it.optBoolean("seen"))"✓✓ " else "✓ ")+it.value("name")+(if(it.optBoolean("keeper"))" 👁 Keeper" else "")+" "+it.value("emoji"))
                }
            }},confirmButton={TextButton(onClick={selected=""}){Text("OK")}})
    }
}
