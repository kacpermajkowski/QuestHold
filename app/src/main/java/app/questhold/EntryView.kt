package app.questhold

import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.focus.*
import androidx.compose.ui.semantics.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.lifecycle.*
import kotlinx.coroutines.*
import org.json.JSONObject
import java.time.*
import java.time.format.DateTimeFormatter
import androidx.compose.ui.text.style.TextOverflow

@Composable
private fun ObligationTimer(entry:Entry,pl:Boolean,exact:Boolean,lifecycle:Lifecycle) {
    val until=entry.obligationTime().epochSecond
    fun seconds()=(until-Instant.now().epochSecond).coerceAtLeast(0)
    var left by remember(until){mutableLongStateOf(seconds())}
    LaunchedEffect(until,exact) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while(isActive) {
                left=seconds()
                if(left==0L)break
                delay(if(exact) 1000L else minOf(left,60L)*1000L)
            }
        }
    }
    Text(obligationCountdown(entry.state=="review",left,pl,exact),fontSize=13.sp,
        fontWeight=FontWeight.SemiBold,color=MaterialTheme.colorScheme.primary)
}

@Composable
fun EntryView(vm:AccountModel,g:JSONObject,pl:Boolean,kind:String,search:Boolean,closeSearch:()->Unit,onEditing:(Boolean)->Unit) {
    fun t(p:String,e:String)=if(pl)p else e
    val ctx=LocalContext.current
    val lifecycle=(ctx as MainActivity).lifecycle
    val me=vm.groups.value("me")
    val h=g.value("id")
    val keeper=me==g.value("keeper")
    fun can(key:String)=!vm.outdated && g.getJSONObject("rights").optInt(key,-1)>=0
    val audience=remember(g){EntryAudience(g)}
    val people=audience.people
    val roles=audience.roles
    val full=Modifier.fillMaxWidth()
    val start=remember { vm.shown(h)?.entries }
    var fetched by remember { mutableStateOf(start.orEmpty()) }
    val changes=vm.changes.filter { it.hold==h && it.kind=="game" }
    val entries=remember(fetched,changes,me,keeper) { fetched.with(changes,me,keeper) }
    val links=remember(entries) { EntryLinks(entries) }
    // True after the server answers. Older saved entries can already be on screen.
    var loaded by remember { mutableStateOf(false) }
    var known by remember { mutableStateOf(start!=null) }
    val targetEntry=vm.entryTarget?.takeIf { it.hold==h && it.kind==kind }
    var mode by rememberSaveable { mutableStateOf("active") }
    // Quests seen since this view was opened. The value is the section of a quest last seen unfinished, so
    // completing it moves nothing. It is null for a quest that was already completed, which goes below the others.
    val visit=remember(mode) { HashMap<String,Int?>() }
    var now by remember { mutableStateOf(Instant.now()) }
    LaunchedEffect(Unit) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { while(isActive) { now=Instant.now();delay(60000) } }
    }
    var query by remember(search){mutableStateOf("")}
    var outcome by rememberSaveable(mode){mutableStateOf("")}
    val draftKey=DraftKey(me,h,kind)
    // A form being sent is out of the way. It returns if the server refuses.
    val sending=vm.drafts[draftKey]?.submitting==true
    val draft=vm.drafts[draftKey]?.takeUnless { it.submitting }
    fun edit(item:Entry?=null,saved:SavedEdit?=null){if(!sending)vm.drafts.open(EntryDraft(draftKey,item,can("notify"),saved))}
    val savedEdits=vm.savedEdits.filter { it.hold==h && it.kind==kind }
    var expanded by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var unsynced by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<Confirmation?>(null) }
    var shortening by remember { mutableStateOf<Entry?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    val quest=kind=="quest"
    val reward=kind=="reward"
    val create=can(if(quest)"quest" else if(reward)"giveReward" else "givePenalty")
    val statuses=mapOf("active" to t("Aktywne","Active"),"done" to t("Wykonano","Done"),"late" to t("Po terminie","Late"),
        "failed" to t("Porażka","Failed"),"cancelled" to t("Anulowano","Cancelled"),"review" to t("Czas na sprzeciw","Under review"),
        "running" to t("W toku","Running"),"executed" to t("Wykonano","Executed"),"redeemed" to t("Zrealizowano","Redeemed"),"expired" to t("Wygasła","Expired"))
    fun act(op:String,item:Entry,args:JSONObject=JSONObject()) {
        error=""
        vm.change(LocalChange(h,"game",op,item.id,args,title=item.title),{game(op,item.id,args,item.title).getString("job")})
    }
    fun undo(item:Entry) {
        val effect=item.undoEffect(links.outcome(item,"reward"),Instant.now(),pl)
        if(effect=="")act("undo",item)
        else confirm=Confirmation(t("Cofnij wykonanie","Undo completion")+" · "+item.title+"?",effect) { act("undo",item) }
    }
    LaunchedEffect(Unit) {
        val saved=vm.shown(h) { it.entries }
        if(!loaded && !known) { fetched=saved;known=true }
    }
    LaunchedEffect(refresh,vm.answered,draft==null) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while(isActive) {
                val previous=fetched
                try {
                    vm.fetch(h,"game",{entries(previous).also { vm.keepEntries(h,it);Reminders.reconcile(ctx,this,it,NoticeChoices(vm.groups,h).arrives(NoticeType.REMINDER.key)) }}) { fetched=it }
                    loaded=true
                    unsynced=false
                }
                catch(e:CancellationException){throw e}
                catch(_:Exception){unsynced=true}
                delay(if(vm.relay)3000 else 12000)
            }
        }
    }
    LaunchedEffect(draft){onEditing(draft!=null)}
    BackHandler(enabled=draft==null && (expanded!="" || search || mode!="active")) {
        when {
            expanded!="" -> expanded=""
            search -> closeSearch()
            outcome!="" -> outcome=""
            else -> mode="active"
        }
        error=""
    }
    ConfirmDialog(confirm,pl){confirm=null}
    shortening?.let { item ->
        val total=item.cfg.optInt("minutes")
        var shorter by remember(item.id) { mutableStateOf("") }
        val minutes=shorter.toIntOrNull()
        AlertDialog(onDismissRequest={shortening=null},title={Text(t("Skróć karę","Shorten penalty"))},text={
            Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Text(item.title+" · "+durationLabel(total.toLong()))
                DurationField(t("Nowy łączny czas","New total time"),shorter,pl){shorter=it}
                if(minutes!=null && minutes>=total)FieldProblem(t("Podaj czas krótszy niż obecny.","Enter less than the current time."))
            }
        },confirmButton={TextButton(enabled=minutes!=null && minutes<total,onClick={
            shortening=null
            act("shorten",item,JSONObject().put("minutes",minutes))
        }){Text(t("Skróć","Shorten"))}},dismissButton={TextButton(onClick={shortening=null}){Text(t("Wróć","Go back"))}})
    }
    Column(Modifier.fillMaxSize().padding(horizontal=16.dp)) {
        if(error!="") Text(error,full.clickable(onClickLabel=t("Zamknij i odśwież","Dismiss and refresh")){error="";refresh++},color=MaterialTheme.colorScheme.error,fontSize=13.sp)
        if(unsynced && !vm.offline) TextButton(onClick={refresh++}) { Text(t("Nie udało się odświeżyć · Ponów","Refresh failed · Retry"),fontSize=13.sp) }
        if(draft!=null) {
            val current=entries.find {it.id==draft.entryId}
            var discard by remember(draft) { mutableStateOf(false) }
            var reload by remember(draft) { mutableStateOf(false) }
            fun leaveEditor() {
                error=""
                if(reload && current!=null && !current.closed && draft.readable(current,me,keeper))edit(current)
                else vm.closeDraft(draft)
            }
            fun requestExit(latest:Boolean) {
                reload=latest
                when(draft.exitAction()) {
                    DraftExit.WAIT -> return
                    DraftExit.CONFIRM -> discard=true
                    DraftExit.LEAVE -> leaveEditor()
                }
            }
            fun closeForm()=requestExit(false)
            BackHandler { closeForm() }
            if(discard)AlertDialog(onDismissRequest={discard=false},
                title={Text(if(reload)t("Odrzucić zmiany i wczytać nową wersję?","Discard changes and load the latest version?")
                    else t("Odrzucić zmiany?","Discard changes?"))},
                confirmButton={TextButton(onClick={discard=false;leaveEditor()}){Text(t("Odrzuć","Discard"),color=MaterialTheme.colorScheme.error)}},
                dismissButton={TextButton(onClick={discard=false}){Text(t("Zachowaj szkic","Keep draft"))}})
            if(draft.entryId.isNotBlank() && !loaded) {
                LinearProgressIndicator(full)
                Text(t("Sprawdzanie dostępu…","Checking access…"),Modifier.padding(vertical=12.dp),fontSize=14.sp)
                TextButton(onClick=::closeForm){Text(t("Zamknij","Close"))}
                return@Column
            }
            if(!draft.readable(current,me,keeper)) {
                LaunchedEffect(draft){vm.closeDraft(draft);error=t("Brak dostępu do edycji.","Editing access lost.")}
                return@Column
            }
            with(draft) {
            failure?.let { FieldProblem(problemText(it,pl)) }
            val units=mapOf("" to t("Nigdy","Never"),"hour" to t("Godziny","Hours"),"day" to t("Dni","Days"),
                "week" to t("Tygodnie","Weeks"),"month" to t("Miesiące","Months"),"year" to t("Co rok","Annually"))
            val latest=remember(draft,current) { current?.takeIf { saved!=null }?.let { EntryDraft(key,it,false) } }
            val recipients=remember(audience,me,giver){audience.recipients(me,giver)}
            val questees=remember(audience,visibility,role){audience.questees(if(visibility=="role")role else "")}
            val canRemind=quest && (can("notify") || can("lasting"))
            val check=EntryCheck(draft,current,me,people.keys,roles.keys,if(quest)questees.keys else recipients.keys,canRemind)
            val personal=check.personal
            val targetOptions=remember(quest,questees,recipients,pl,me){
                if(!quest)recipients else mapOf("" to t("Dowolny","Anyone"))+questees.mapValues { (id,name) ->
                    if(id==me)name+t(" (Ty)"," (you)") else name
                }
            }
            val numbers=KeyboardOptions(keyboardType=KeyboardType.Number,imeAction=ImeAction.Done)
            fun saveEntry() {
                if(check.ok) vm.saveDraft(draft,draft.command(personal,ZoneId.systemDefault().id))
            }
            Row(full,verticalAlignment=Alignment.CenterVertically) {
                IconButton(onClick=::closeForm,modifier=Modifier.semantics { contentDescription=t("Anuluj","Cancel") }) {Glyph("close")}
                Text(when {
                    current!=null -> t("Edytuj zadanie","Edit quest")
                    quest -> t("Nowe zadanie","New quest")
                    reward -> t("Nowa nagroda","New reward")
                    else -> t("Nowa kara","New penalty")
                },Modifier.weight(1f),fontSize=18.sp,fontWeight=FontWeight.Bold,maxLines=2,overflow=TextOverflow.Ellipsis)
                if(check.changed && current!=null && !current.closed)
                    Action(t("Wczytaj","Reload")){requestExit(true)}
                else Action(t("Zapisz","Save"),enabled=check.ok){saveEntry()}
            }
            if(check.changed)FieldProblem(if(current?.closed==true)
                t("Zadanie jest już w archiwum. Nie można zapisać zmian.","This quest is archived. Changes can no longer be saved.")
                else t("Zadanie zmieniono na innym urządzeniu. Wczytaj najnowszą wersję, aby je edytować.",
                    "This quest changed on another device. Reload to edit the latest version."))
            Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom=18.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                if(latest!=null) LatestVersion(draft,latest,people,roles,units,pl)
                val focus=remember { FocusRequester() }
                LaunchedEffect(draft) { if(focusTitle){focus.requestFocus();focusTitle=false} }
                OutlinedTextField(title,{title=it.take(100)},full.focusRequester(focus),
                    keyboardOptions=KeyboardOptions(imeAction=ImeAction.Done),
                    keyboardActions=KeyboardActions(onDone={saveEntry()}),
                    label={Text(if(quest)t("Co jest do zrobienia?","What needs doing?") else t("Nazwa","Name"))},singleLine=true)
                if(!quest && !reward) OutlinedTextField(desc,{desc=it.take(2400)},full,label={Text(t("Powód","Reason"))},maxLines=6)
                Panel {
                    if(can(if(quest)"giver" else "otherGiver") && (quest||reward)) Choice(t("Od","From"),giver,people,pl,
                        selectedLabel=if(giver==me)t("Ty","You") else people[giver]){giver=it; if(!quest && target==giver)target=""}
                    if(check.missingGiver) FieldProblem(t("Wybierz aktywną osobę.","Choose an active giver."))
                    if(!quest || can("target")) Choice(if(quest)t("Wykonawca","Questee") else t("Dla","To"),target,targetOptions,pl,
                        selectedLabel=targetOptions[target] ?: people[target]){target=it}
                    if(quest && personal) Text(t("Własne zadanie bez nagrody i kary","Personal quest without a reward or penalty"),fontSize=13.sp)
                    if(!quest && recipients.isEmpty()) Text(t("Brak dostępnych odbiorców","No eligible recipients"),fontSize=13.sp)
                    if(!quest || can("visibility")) Choice(t("Widoczność","Visibility"),visibility,
                        mapOf("all" to t("Wszyscy","Everyone"),"private" to t("Prywatne","Private"),"role" to t("Rola","Role")),pl){visibility=it}
                    if(visibility=="role") Choice(t("Rola","Role"),role,roles,pl){role=it}
                    when {
                        check.missingRole && roles.isEmpty() -> FieldProblem(t("Brak ról. Zmień widoczność.","No roles available. Change visibility."))
                        check.missingRole -> FieldProblem(t("Wybierz rolę.","Choose a role."))
                        check.invalidTarget && target !in people -> FieldProblem(t("Ta osoba opuściła Hold. Wybierz inną.","This person left the Hold. Choose someone else."))
                        check.invalidTarget -> FieldProblem(t("Wykonawca nie ma tej roli. Zmień osobę lub rolę.","The questee lacks this role. Change the questee or role."))
                        check.missingPerson && quest -> FieldProblem(t("Prywatne zadanie wymaga wykonawcy.","Choose a questee for a private quest."))
                        check.missingPerson && recipients.isNotEmpty() && title.isNotBlank() -> FieldProblem(t("Wybierz odbiorcę.","Choose a recipient."))
                    }
                    if(quest || reward)DeadlineField(deadline,pl,reward){deadline=it}
                    if(quest && deadline!="") Toggle(t("Automatyczna porażka po terminie","Fail automatically when overdue"),fail){fail=it}
                }
                if(quest) Expander("filter",t("Więcej opcji","More options"),if(more)"" else
                    t("Opis, pliki, nagroda, kara, powtarzanie","Description, files, reward, penalty, repeat"),more,!description.uploading){more=!more}
                if(quest && more) {
                    description.Editor(vm,h,pl,can("attach"))
                    if(!personal && can("reward")) OutlinedTextField(prize,{prize=it.take(160)},full,label={Text(t("Nagroda","Reward"))})
                    if(!personal && prize.isNotBlank()) OutlinedTextField(validity,{validity=it.filter(Char::isDigit).take(4)},full,keyboardOptions=numbers,singleLine=true,label={Text(t("Ważność w dniach","Valid for days"))})
                    if(check.invalidValidity)FieldProblem(t("Podaj co najmniej 1 dzień lub zostaw puste.","Enter at least 1 day or leave blank."))
                    if(!personal && can("penalty")) OutlinedTextField(penalty,{penalty=it.take(160)},full,label={Text(t("Kara","Penalty"))})
                    if(!personal && penalty.isNotBlank()) DurationField(t("Czas trwania kary","Penalty duration"),duration,pl,
                        hint=t("Puste oznacza karę jednorazową.","Leave blank for a one-time penalty.")){duration=it}
                    if(can("repeat")) Choice(t("Powtarzaj","Repeat"),unit,units){unit=it;every="1"}
                    if(unit!=""){
                        if(unit!="year") OutlinedTextField(every,{every=it.filter(Char::isDigit).take(3)},full,keyboardOptions=numbers,singleLine=true,label={Text(t("Co","Every")+" (1–"+repeatLimits[unit]+")")})
                        if(check.invalidPeriod)FieldProblem(t("Wpisz liczbę od 1 do ","Enter a number from 1 to ")+repeatLimits[unit])
                        Choice(t("Następne zadanie","Next quest"),schedule,mapOf("fixed" to t("O stałej porze","On a fixed schedule"),"after" to t("Po zamknięciu","After closing")),pl){schedule=it}
                    }
                }
                if(kind=="penalty") DurationField(t("Czas trwania","Duration"),duration,pl,
                    hint=t("Puste oznacza karę jednorazową.","Leave blank for a one-time penalty.")){duration=it}
                if(quest && check.missingPenalty)FieldProblem(when {
                    deadline.isEmpty() && target.isEmpty() -> t("Wybierz osobę i termin dla kary.","Choose a questee and deadline for the penalty.")
                    deadline.isEmpty() -> t("Kara wymaga terminu.","Choose a deadline for the penalty.")
                    else -> t("Kara wymaga wykonawcy.","Choose a questee for the penalty.")
                })
                if(!more && (check.invalidValidity || check.invalidPeriod))FieldProblem(t("Sprawdź pola w sekcji Więcej opcji.","Check the fields under More options."))
                if(!alarmPanel && check.invalidReminder)FieldProblem(t("Sprawdź termin i osobę w przypomnieniach.","Check the deadline and questee in Reminders."))
                if(canRemind) {
                    Expander("bell",t("Przypomnienia","Reminders"),if(alarmPanel)"" else alarms.joinToString { it.reminderLabel(pl) }.ifEmpty { t("Brak","None") },
                        alarmPanel,!uploadingAudio){alarmPanel=!alarmPanel}
                    if(alarmPanel) Column(verticalArrangement=Arrangement.spacedBy(4.dp)) {
                        NotificationPrompt(pl)
                        if(!NoticeChoices(vm.groups,h).sent(NoticeType.REMINDER.key)) Text(
                            t("Ten Hold nie wysyła teraz przypomnień.","This Hold doesn’t send reminders right now."),
                            fontSize=13.sp,lineHeight=18.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
                        val types=linkedMapOf<String,String>()
                        if(can("notify")) {
                            types["cycle"]=t("Cykliczne","Recurring")
                            if(deadline!="")types["before"]=t("Przed terminem","Before due")
                        }
                        if(can("lasting"))types["lasting"]=t("Trwałe","Persistent")
                        val sounds=linkedMapOf("quiet" to t("Cichy","Silent"),"default" to t("Systemowy","System"))
                        if(can("sound")) sounds["custom"]=t("Własny","Custom")
                        alarms.forEachIndexed { index,a ->
                            Row(verticalAlignment=Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(a.reminderLabel(pl),fontWeight=FontWeight.SemiBold)
                                    Text(a.reminderDetails(pl),fontSize=13.sp,lineHeight=18.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
                                    if(a.value("type")=="before" && deadline.isEmpty())
                                        Text(t("Wybierz termin","Choose a deadline"),fontSize=13.sp,color=MaterialTheme.colorScheme.error)
                                    if(a.optBoolean("only") && target.isEmpty())
                                        Text(t("Wybierz wykonawcę","Choose a questee"),fontSize=13.sp,color=MaterialTheme.colorScheme.error)
                                    val note=messages.value(a.value("id"))
                                    if(note.isNotBlank()) Text(note,fontSize=13.sp)
                                }
                                IconButton(onClick={messages.remove(a.value("id"));soundsByRule.remove(a.value("id"));alarms=alarms.filterIndexed{i,_->i!=index}}){Icon(Icons.Default.Close,t("Usuń","Remove"))}
                            }
                        }
                        Choice(t("Typ","Type"),typ,types){typ=it}
                        if(typ!="lasting") DurationField(if(typ=="before")t("Ile przed terminem","Time before the deadline") else t("Powtarzaj co","Repeat every"),mins,pl){mins=it}
                        Choice(t("Dźwięk","Sound"),sound,sounds){sound=it}
                        if(sound=="custom") Row(verticalAlignment=Alignment.CenterVertically){
                            AddFile(vm,h,pl,audioUpload,audioOnly=true){audio=it}
                            Text(audio?.value("name") ?: t("Wybierz plik dźwiękowy","Choose an audio file"))
                        }
                        if(sound=="custom") FailedUploadRow(vm,h,pl,audioUpload){audio=it}
                        if(typ=="lasting" && can("loop") && sound!="quiet") Toggle(t("Zapętl dźwięk","Loop sound"),loop){loop=it}
                        if(target!="") Toggle(t("Tylko wykonawca","Questee only"),only){only=it}
                        OutlinedTextField(reminderText,{reminderText=it.take(240)},full,
                            label={Text(t("Treść przypomnienia na czacie (opcjonalna)","Chat reminder (optional)"))})
                        Action(t("Dodaj przypomnienie","Add reminder"),"plus",!uploadingAudio && typ in types && (typ=="lasting" || (mins.toIntOrNull() ?: 0)>0) && (sound!="custom" || audio!=null),Weight.TONE) {
                            val alarmId=java.util.UUID.randomUUID().toString()
                            if(sound=="custom") soundsByRule.put(alarmId,audio)
                            if(reminderText.isNotBlank()) messages=JSONObject(messages.toString()).put(alarmId,reminderText.trim())
                            reminderText=""
                            alarms=alarms+JSONObject().put("id",alarmId).put("type",typ).put("min",if(typ!="lasting")mins.toInt() else null)
                                .put("only",only && target!="").put("sound",sound).put("loop",can("loop") && loop && typ=="lasting" && sound!="quiet")
                        }
                    }
                    if(check.pendingNote)FieldProblem(t("Dodaj przypomnienie lub wyczyść jego treść.","Add the reminder or clear its message."))
                }
                if(check.missingReason && title.isNotBlank())FieldProblem(t("Podaj powód kary.","Give a reason for the penalty."))
            }
            }
            return@Column
        }
        val colors=MaterialTheme.colorScheme
        val modes=linkedMapOf("active" to t("Aktywne","Active"))
        modes["mine"]=t("Dla mnie","For me")
        if(reward) {
            modes["redeemable"]=t("Do odebrania","Redeemable")
            modes["requested"]=t("Prośby o realizację","Redemption requests")
        }
        if(kind=="penalty") {
            modes["pending"]=t("Moje oczekujące","My pending penalties")
            modes["running"]=t("Moje w toku","My running penalties")
        }
        modes["given"]=if(quest)t("Zlecone","Assigned") else t("Przyznane","Given")
        if(!quest)modes["history"]=t("Moje archiwum","My archive")
        modes["archive"]=t("Archiwum","Archive")
        val archived=mode=="archive" || mode=="history"
        var filter by remember { mutableStateOf(false) }
        val state=rememberLazyListState()
        // The first list keeps its restored position.
        var placed by remember { mutableStateOf(listOf(mode,query,outcome)) }
        LaunchedEffect(mode,query,outcome){
            val view=listOf(mode,query,outcome)
            if(view==placed)return@LaunchedEffect
            placed=view
            if(targetEntry==null && expanded.isBlank() && entries.isNotEmpty())state.scrollToItem(0)
        }
        // The section headings already separate these, so they stay behind the icon.
        val extra=modes.filterKeys { it !in setOf("active","mine","given","archive") }
        fun show(view:String){mode=view;expanded=""}
        Row(full.padding(top=4.dp).heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically) {
            if(search)SearchField(query,t("Nazwa, opis lub osoba","Title, description or person"),pl,Modifier.weight(1f)){
                query=it;expanded=""
            } else Text(when{quest->t("Zadania","Quests");reward->t("Nagrody","Rewards");else->t("Kary","Penalties")},
                Modifier.weight(1f),fontSize=25.sp,lineHeight=32.sp,fontWeight=FontWeight.Bold,letterSpacing=(-0.5).sp)
            if(extra.isNotEmpty())Box {
                IconButton(onClick={filter=true},modifier=Modifier.semantics { contentDescription=t("Więcej widoków","More views") }){Glyph("filter")}
                DropdownMenu(filter,{filter=false}) {
                    extra.forEach { (key,title)->
                        DropdownMenuItem(text={Text(title)},onClick={show(key);filter=false},
                            trailingIcon={if(key==mode)Glyph("check")})
                    }
                }
            }
            if(create && !search)Action(t("Dodaj","Add"),"plus",enabled=!sending){edit()}
        }
        ViewTabs(modes-extra.keys,mode,::show)
        SavedEditsRow(savedEdits.filter { it.failed },pl,!sending && !vm.busy,{ item ->
            if(item.entry.isBlank())create else entries.any { it.id==item.entry && it.clear!=null && (keeper || it.giver==me) }
        },{ item -> edit(entries.find { it.id==item.entry },item) }) { item ->
            confirm=Confirmation(t("Odrzucić zapisane zmiany?","Discard the saved changes?")) { vm.discardEdit(item.job) }
        }
        val zone=ZoneId.systemDefault()
        val today=LocalDate.now()
        fun questSection(e:Entry):Int {
            val due=e.row.value("deadline")
            if(due=="")return 4
            if(e.row.optBoolean("overdue"))return 0
            val date=OffsetDateTime.parse(due).atZoneSameInstant(zone).toLocalDate()
            // Completed on time just before midnight, so not overdue.
            return when { date<today->if(e.state=="done")1 else 0; date==today->1; date==today.plusDays(1)->2; else->3 }
        }
        val inMode=remember(entries,kind,mode,me,now,today,zone) {
            entries.filter { e ->
                if(e.kind!=kind)return@filter false
                val recent=e.justCompleted(now)
                val shown=e.matchesFilter(mode,me,recent || !archived && e.completed && e.id in visit)
                if(shown && quest && !archived) {
                    if(!e.closed)visit[e.id]=questSection(e) else if(e.id !in visit)visit[e.id]=null
                }
                shown
            }
        }
        if(mode in extra || archived)FlowRow(full,horizontalArrangement=Arrangement.SpaceBetween){
            if(mode in extra)TextButton(onClick={show("active")}) {
                Text(modes.getValue(mode),Modifier.weight(1f,false))
                Spacer(Modifier.width(6.dp))
                Glyph("close",16)
            }
            if(archived)Box {
                var choose by remember { mutableStateOf(false) }
                val all=t("Wszystkie stany","All statuses")
                TextButton(onClick={choose=true}) {
                    Text(statuses[outcome] ?: all)
                    Glyph("down",16)
                }
                DropdownMenu(choose,{choose=false}) {
                    val counts=inMode.groupingBy {it.state}.eachCount()
                    for(code in listOf("")+statuses.keys.filter {it in counts || it==outcome}) {
                        DropdownMenuItem(text={Text((statuses[code] ?: all)+" · "+if(code=="")inMode.size else counts[code] ?: 0)},
                            trailingIcon={if(outcome==code)Glyph("check")},onClick={outcome=code;expanded="";choose=false})
                    }
                }
            }
        }
        val matches=remember(inMode,query,outcome,people,links,targetEntry) {
            if(targetEntry!=null)inMode else inMode.filter { (outcome.isBlank() || it.state==outcome) && it.matchesSearch(query,people,links) }
        }
        val months=remember(matches,archived,zone){if(archived)archiveMonths(matches,zone) else emptyList()}
        fun group(e:Entry)=if(!quest)e.obligationSection(me).ordinal else visit[e.id]?.takeIf { e.completed } ?: questSection(e)
        val labels=when {
            archived -> months.map { it.label(pl) }
            quest -> listOf(t("Po terminie","Overdue"),t("Dzisiaj","Today"),t("Jutro","Tomorrow"),t("Później","Later"),t("Bez terminu","No deadline"))
            else -> ObligationSection.values().map {
                when(it) {
                    ObligationSection.DECIDE -> t("Twoja decyzja","Your decision")
                    ObligationSection.REQUESTED -> t("Prośby o realizację","Redemption requests")
                    ObligationSection.RUNNING -> t("W toku","In progress")
                    ObligationSection.WAITING -> t("Oczekują na decyzję","Awaiting a decision")
                    ObligationSection.RECEIVED -> if(reward)t("Do odebrania","To redeem") else t("Oczekujące","Pending")
                    ObligationSection.GIVEN -> t("Przyznane przeze mnie","Given by me")
                    ObligationSection.OTHER -> t("Pozostałe","Others")
                }
            }
        }
        val groups=remember(matches,mode,months,today,zone,me) {
            if(archived)months.indices.associateWith {months[it].items}
            else matches.groupBy(::group).toSortedMap().mapValues { (_,items) ->
                when {
                    quest -> items.sortedWith(compareBy<Entry>({ it.completed && visit[it.id]==null },
                        { it.row.value("deadline").takeIf(String::isNotBlank)?.let(::instant) }))
                    else -> items.sortedBy { it.obligationTime() }
                }
            }
        }
        LaunchedEffect(targetEntry,loaded,mode,entries) {
            val destination=targetEntry ?: return@LaunchedEffect
            if(!loaded) return@LaunchedEffect
            query=""
            outcome=""
            if(search)closeSearch()
            val selected=entries.find { it.kind==kind && it.id==destination.id }
            if(selected==null) {
                error=t("Wpis jest niedostępny.","Entry unavailable.")
                vm.entryTarget=null
                return@LaunchedEffect
            }
            val desired=if(selected.closed && !selected.justCompleted(now)) "archive" else "active"
            if(mode!=desired) {
                mode=desired
                return@LaunchedEffect
            }
            var position=0
            for(rows in groups.values) {
                val index=rows.indexOf(selected)
                if(index>=0) {
                    expanded=selected.id
                    state.scrollToItem(position+1+index)
                    break
                }
                position+=1+rows.size
            }
            if(vm.entryTarget==destination) vm.entryTarget=null
        }
        if(groups.isEmpty() && loaded) {
            val filtered=query.isNotBlank() || outcome.isNotBlank()
            Column(full.padding(vertical=24.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Text(when {
                    filtered -> t("Brak wyników","No matches")
                    archived -> t("Archiwum jest puste","Archive is empty")
                    else -> t("Brak wpisów w tym widoku","Nothing here yet")
                },color=colors.onSurfaceVariant)
                if(filtered)TextButton(onClick={query="";outcome=""}){Text(t("Wyczyść filtry","Clear filters"))}
                else if(create && mode=="active")Action(when{quest->t("Dodaj pierwsze zadanie","Add the first quest");reward->t("Przyznaj nagrodę","Give a reward")
                    else->t("Nałóż karę","Give a penalty")},"plus",weight=Weight.TONE){edit()}
            }
        }
        // Without this, an empty first frame would reset the restored position.
        if(!loaded && !known && entries.isEmpty()) LinearProgressIndicator(full)
        else LazyColumn(state=state,contentPadding=PaddingValues(bottom=16.dp)) {
          groups.forEach { (section,raw) ->
            item(key="section-$section") {
                Text(labels[section]+"  "+raw.size,Modifier.padding(top=8.dp,bottom=2.dp),
                    fontWeight=FontWeight.SemiBold,fontSize=13.sp,lineHeight=18.sp,
                    color=if(section==0 && quest && mode!="archive")colors.error else colors.onSurfaceVariant)
            }
            itemsIndexed(raw,key={_,entry->entry.id}) { index,e->
                val self=e.recipient==me
                val byMe=e.giver==me
                val data=e.row
                val open=e.id==expanded
                val more=e.clear!=null
                val retry=g.optBoolean("retry")
                val primary=e.primaryAction(me,keeper,retry)
                // A second action would conflict with the one still waiting for a connection.
                val waiting=vm.waitingEntries[e.id]
                val idle=waiting==null
                // A completed quest that is still in its section.
                val ticked=e.completed && !archived
                // Undoing a completion that still waits for a connection is safe, because the queue keeps their order.
                val undoable=more && e.canUndo(me,now) && (idle || waiting=="complete")
                fun doIt(op:String,args:JSONObject=JSONObject()){if(idle)act(op,e,args)}
                fun ask(op:String,title:String){confirm=Confirmation("$title · "+e.title+"?",e.effect(op,retry,pl)) { doIt(op) }}
                fun settle(action:ObligationAction){confirm=Confirmation(action.label(pl)+" · "+e.title+"?",
                    action.effect(e.cfg.optInt("minutes"),retry,reward,pl)) { doIt("start") }}
                val completes=quest && !e.closed && more && (self || keeper || e.recipient=="")
                val former=t("Były członek","Former member")
                fun person(id:String)=if(id==me)t("Ty","You") else people[id] ?: former
                val between=when {
                    e.giver==e.recipient -> if(self)t("Własne","Personal") else person(e.giver)
                    e.recipient.isBlank() -> person(e.giver)+" → "+t("Dowolny","Anyone")
                    else -> person(e.giver)+" → "+person(e.recipient)
                }
                val late=(data.optBoolean("overdue") || quest && section==0 && !archived) && !e.closed
                val timed=!quest && more && (e.state=="review" || e.state=="running")
                val whenText=localTime(when {
                    e.closed -> data.value("changed")
                    timed -> data.value("finish")
                    else -> data.value("deadline")
                },pl)
                val volunteers=data.strings("volunteers")
                val names=volunteers.joinToString { person(it) }
                val take=quest && (e.recipient=="" || self) && !e.closed
                val lead=when {
                    e.closed -> statuses[e.state].orEmpty()+" · "+whenText
                    quest -> questDueLabel(data.value("deadline"),section,today.year,pl)
                    else -> ""
                }
                val large=largeText()
                val inset=if(large)0.dp else 52.dp
                fun toggle(){expanded=if(open)"" else e.id}
                Column(full.animateItem()) {
                    if(index>0)HorizontalDivider(Modifier.padding(start=inset),color=colors.outlineVariant)
                    Row(full.clickable(onClickLabel=if(open)t("Zwiń","Collapse") else t("Pokaż szczegóły","Show details"),onClick=::toggle).padding(vertical=6.dp),
                        verticalAlignment=if(open)Alignment.Top else Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                        if(ticked)CompleteButton((if(undoable)t("Cofnij wykonanie","Undo completion") else t("Wykonano","Done"))+" · "+e.title,undoable,true){undo(e)}
                        else if(completes)CompleteButton(t("Wykonaj","Complete")+" · "+e.title,idle){act("complete",e)}
                        else Box(Modifier.size(48.dp),contentAlignment=Alignment.Center) {
                            if(quest && e.closed)when(e.state) {
                                "done" -> Glyph("check",20,colors.primary,true)
                                "late" -> Glyph("clockDone",24,colors.primary,true)
                                else -> Glyph("clockClosed",24,colors.onSurfaceVariant,true)
                            }
                            else Initials(people[if(self || e.recipient.isBlank())e.giver else e.recipient] ?: "?",34)
                        }
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                Text(if(more)e.title else t("Oczekiwanie na klucz","Waiting for key"),Modifier.weight(1f),fontWeight=FontWeight.SemiBold,
                                    fontSize=16.sp,maxLines=if(open)Int.MAX_VALUE else 2,overflow=TextOverflow.Ellipsis,
                                    color=if(ticked)colors.onSurfaceVariant else Color.Unspecified,
                                    textDecoration=if(ticked)androidx.compose.ui.text.style.TextDecoration.LineThrough else null)
                                Glyph(if(open)"up" else "down",16,colors.onSurfaceVariant)
                            }
                            @Composable fun facts() {
                                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                                    if(late && lead!="")Glyph("clock",14,colors.error)
                                    Text(buildAnnotatedString {
                                        if(lead!="")withStyle(SpanStyle(color=if(late)colors.error else colors.onSurface)){append(lead+" · ")}
                                        append(between)
                                        if(take && names!="" && !open)append(" · "+t("podjęte: ","taken by ")+names)
                                    },fontSize=13.sp,color=colors.onSurfaceVariant,maxLines=2,overflow=TextOverflow.Ellipsis)
                                }
                                if(waiting!=null) Text(t("Czeka na połączenie · ","Waiting for a connection · ")+commandLabel("game",waiting,pl),
                                    color=colors.primary,fontSize=13.sp)
                                if(!more) Text(t("Klucz prześle urządzenie osoby, która ma dostęp, gdy połączy się z siecią.",
                                    "A device with access will send the key when it comes online."),fontSize=13.sp,color=colors.onSurfaceVariant)
                                if(reward && !byMe && data.optBoolean("requested") && e.state=="active")
                                    Text(t("Prośba o realizację","Redemption requested"),color=colors.primary,fontSize=13.sp)
                                if(timed)ObligationTimer(e,pl,open,lifecycle)
                                else if(!quest && !e.closed && more && whenText!="")
                                    Text(t("Wygasa","Expires")+" · "+whenText,fontSize=13.sp,color=colors.onSurfaceVariant)
                                else if(kind=="penalty" && !e.closed && more) {
                                    val duration=e.cfg.optInt("minutes")
                                    Text(if(duration>0)durationLabel(duration.toLong()) else t("Jednorazowa","One-time"),fontSize=13.sp,color=colors.onSurfaceVariant)
                                }
                            }
                            @Composable fun shortcut() {
                                if(quest || e.closed || open)return
                                if(e.state=="review" && (primary!=null || keeper))Action(t("Rozpatrz","Review"),weight=Weight.TONE,click=::toggle)
                                else if(primary!=null)Action(primary.label(pl),enabled=idle,weight=Weight.TONE){settle(primary)}
                            }
                            if(large){facts();shortcut()}
                            else Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                Column(Modifier.weight(1f)){facts()}
                                shortcut()
                            }
                        }
                    }
                    if(open && more) Column(full.padding(start=inset,bottom=8.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                        val clear=e.clear!!
                        if(data.value("parent")!="") {
                            val source=links.source(e)
                            if(source!=null) Action((if(reward)t("Za wykonanie","For completing") else t("Przekroczony termin","Missed deadline"))+" · "+source.title,
                                "right",weight=Weight.PLAIN){vm.openEntry(h,"quest",source.id)}
                            else Text(if(reward)t("Za wykonanie zadania","For quest completion")
                                else t("Przekroczony termin zadania","Missed quest deadline"),fontSize=14.sp)
                        }
                        else clear.description().forEach { bubble ->
                            if(bubble.file!=null) key(bubble.file.value("id")) { OpenFile(vm,h,pl,bubble.file) }
                            else Surface(color=colors.surfaceContainer,shape=RoundedCornerShape(14.dp)) {
                                Text(linkedText(bubble.text),Modifier.padding(horizontal=12.dp,vertical=8.dp),fontSize=15.sp)
                            }
                        }
                        if(quest) {
                            if(names!="")DetailLine("flag",t("Podjęte: ","Taken by ")+names)
                            QuestDetails(e,links,people,roles,statuses,pl){vm.openEntry(h,it.kind,it.id)}
                        } else {
                            val minutes=e.cfg.optInt("minutes")
                            if(timed && whenText!="")DetailLine("clock",(if(e.state=="review")t("Sprzeciw do","Object by") else t("Koniec","Ends"))+" · "+whenText)
                            if(minutes>0 && !reward && timed)DetailLine("time",t("Łącznie","In total")+" · "+durationLabel(minutes.toLong()))
                            if(e.state=="review") Text(when {
                                reward -> t("Odbiorca ma 14 dni na sprzeciw.","The recipient has 14 days to object.")
                                minutes>0 -> t("Licznik ruszy po akceptacji lub 14 dniach bez sprzeciwu.","Starts on approval or after 14 days without objection.")
                                else -> t("Kara zostanie wykonana po akceptacji lub 14 dniach bez sprzeciwu.","Executed on approval or after 14 days without objection.")
                            },fontSize=13.sp,color=colors.onSurfaceVariant)
                        }
                        FlowRow(full,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            if(undoable)Action(t("Cofnij wykonanie","Undo completion"),weight=Weight.TONE){undo(e)}
                            if(quest && !e.closed) {
                                if(completes)Action(t("Wykonaj","Complete"),"check",idle){act("complete",e)}
                                if(take)Action(if(me in volunteers)t("Wycofaj się","Withdraw") else t("Podejmuję się","Take quest"),enabled=idle,weight=Weight.TONE){doIt("take",JSONObject().put("on",me !in volunteers))}
                                if(byMe || keeper) {
                                    // A second edit would conflict with the one still waiting.
                                    val editing=changes.any { it.id==e.id && it.command in setOf("new","edit") }
                                    Action(if(editing)t("Zapisywanie…","Saving…") else t("Edytuj","Edit"),enabled=!editing,weight=Weight.TONE){edit(e)}
                                }
                                if(byMe)Action(t("Anuluj zadanie","Cancel quest"),enabled=idle,weight=Weight.PLAIN){ask("cancel",t("Anuluj zadanie","Cancel quest"))}
                                if(can(if(data.value("creator")==me)"failOwn" else "failAll"))
                                    Action(t("Porażka","Fail"),enabled=idle,weight=Weight.PLAIN){ask("fail",t("Porażka","Fail"))}
                            }
                            if(!quest && !e.closed) {
                                if(primary!=null)Action(primary.label(pl),enabled=idle){settle(primary)}
                                if(e.state=="review" && (primary!=null || keeper))
                                    Action(t("Sprzeciw","Contest"),enabled=idle,weight=Weight.TONE){ask("contest",t("Sprzeciw","Contest"))}
                                if(e.state=="active" && reward && self && !data.optBoolean("requested"))
                                    Action(t("Poproś o realizację","Request redemption"),enabled=idle,weight=Weight.TONE){doIt("request")}
                                if(!reward && (byMe || keeper)) {
                                    if(e.state=="running")Action(t("Zakończ","Finish"),enabled=idle,weight=Weight.TONE){ask("finish",t("Zakończ","Finish"))}
                                    if(e.cfg.optInt("minutes")>0)Action(t("Skróć","Shorten"),enabled=idle,weight=Weight.TONE){shortening=e}
                                    Action(t("Anuluj karę","Cancel penalty"),enabled=idle,weight=Weight.PLAIN){ask("cancel",t("Anuluj karę","Cancel penalty"))}
                                }
                            }
                            val remove=when(kind) {
                                "quest" -> can(if(data.value("creator")==me)"deleteOwn" else "deleteAll")
                                "reward" -> can(if(byMe)"removeReward" else "removeAnyReward")
                                else -> byMe || keeper
                            }
                            if(remove)Action(t("Usuń","Delete"),enabled=idle,weight=Weight.PLAIN,danger=true){ask("remove",t("Usuń","Delete"))}
                        }
                    }
                }
            }
          }
        }
    }
}
