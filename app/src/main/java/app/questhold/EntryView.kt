package app.questhold

import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.focus.*
import androidx.compose.ui.semantics.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.lifecycle.*
import kotlinx.coroutines.*
import org.json.JSONObject
import java.time.*
import java.time.format.DateTimeFormatter
import androidx.compose.ui.text.style.TextOverflow

internal fun questDueLabel(fullDate:String, section:Int, year:Int):String = when {
    fullDate.isBlank() -> ""
    section==1 || section==2 -> fullDate.substringAfter(' ')
    fullDate.substringBefore(' ').endsWith(".$year") -> fullDate.replace(".$year ", " · ")
    else -> fullDate
}

internal fun localTime(s:String):String=if(s.isBlank())"" else OffsetDateTime.parse(s).atZoneSameInstant(ZoneId.systemDefault())
    .format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"))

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
    Text(obligationCountdown(entry.state=="review",left,pl,exact),fontSize=13.sp,lineHeight=18.sp,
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
    fun can(key:String)=g.getJSONObject("rights").optInt(key,-1)>=0
    val audience=remember(g){EntryAudience(g)}
    val people=audience.people
    val roles=audience.roles
    val full=Modifier.fillMaxWidth()
    val scope=rememberCoroutineScope()
    var entries by remember { mutableStateOf(emptyList<Entry>()) }
    val links=remember(entries) { EntryLinks(entries) }
    var loaded by remember { mutableStateOf(false) }
    val targetEntry=vm.entryTarget?.takeIf { it.hold==h && it.kind==kind }
    var mode by rememberSaveable { mutableStateOf("active") }
    var query by remember(search){mutableStateOf("")}
    var outcome by rememberSaveable(mode){mutableStateOf("")}
    var form by remember { mutableStateOf("") }
    var expanded by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var awaitingRefresh by remember { mutableStateOf(false) }
    val busy by remember { derivedStateOf { saving || awaitingRefresh } }
    var error by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf<Pair<String,()->Unit>?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    val quest=kind=="quest"
    val notifications=ctx.getSystemService(android.app.NotificationManager::class.java)
    var enabled by remember { mutableStateOf(notifications.areNotificationsEnabled()) }
    val permit=androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()){
        enabled=it
        if(it)Sync.run(ctx.applicationContext)
    }
    val reward=kind=="reward"
    val create=can(if(quest)"quest" else if(reward)"giveReward" else "givePenalty")
    val statuses=mapOf("active" to t("Aktywne","Active"),"done" to t("Wykonano","Done"),"late" to t("Po terminie","Late"),
        "failed" to t("Porażka","Failed"),"cancelled" to t("Anulowano","Cancelled"),"review" to t("Czas na sprzeciw","Under review"),
        "running" to t("W toku","Running"),"executed" to t("Wykonano","Executed"),"redeemed" to t("Zrealizowano","Redeemed"),"expired" to t("Wygasła","Expired"))
    fun execute(block:Channel.()->Unit) {
        if(busy)return
        saving=true;error=""
        scope.launch {
            try {
                vm.channel(h,block)
                Sync.run(ctx.applicationContext)
                form="";awaitingRefresh=true;refresh++
            } catch(e:CancellationException){throw e}
            catch(e:Exception){error=t("Nie zapisano. Sprawdź uprawnienia, termin, widoczność i połączenie.","Could not save. Check permissions, deadline, visibility and connection.")}
            finally{saving=false}
        }
    }
    LaunchedEffect(refresh) {
        val revision=refresh
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while(isActive) {
                val previous=entries
                try {
                    entries=vm.channel(h){entries(previous).also { Reminders.reconcile(ctx,this,it) }}
                    loaded=true
                }
                catch(e:CancellationException){throw e}
                catch(_:Exception){error=t("Nie udało się odświeżyć.","Refresh failed.")}
                if(revision==refresh && awaitingRefresh) {
                    delay(300)
                    awaitingRefresh=false
                }
                delay(if(vm.relay)3000 else 12000)
            }
        }
    }
    LaunchedEffect(form){onEditing(form.isNotEmpty())}
    BackHandler(enabled=form=="" && (expanded!="" || search || mode!="active")) {
        when {
            expanded!="" -> expanded=""
            search -> closeSearch()
            outcome!="" -> outcome=""
            else -> mode="active"
        }
        error=""
    }
    confirm?.let { action ->
        AlertDialog(onDismissRequest={confirm=null},title={Text(action.first)},
            confirmButton={TextButton(onClick={confirm=null;action.second()}){Text(t("Potwierdź","Confirm"))}},
            dismissButton={TextButton(onClick={confirm=null}){Text(t("Anuluj","Cancel"))}})
    }
    Column(Modifier.fillMaxSize().padding(horizontal=16.dp)) {
        if(busy) LinearProgressIndicator(full)
        if(error!="") Text(error,full.clickable{error="";refresh++},color=MaterialTheme.colorScheme.error,fontSize=13.sp)
        if(form.isNotEmpty()) {
            val current=entries.find {it.id==form}
            val revision=current?.row?.optJSONObject("data")?.value("signature")
            val original=remember(form) { revision }
            val changed=form!="new" && (current==null || current.closed || revision!=original)
            val cfg=current?.cfg ?: JSONObject()
            val old=current?.clear ?: JSONObject()
            var alarms by remember { mutableStateOf(cfg.rows("alarms")) }
            var messages by remember { mutableStateOf(old.optJSONObject("reminderText") ?: JSONObject()) }
            var reminderText by remember { mutableStateOf("") }
            var audio by remember { mutableStateOf(old.optJSONObject("audio")) }
            val soundsByRule=remember { JSONObject(old.optJSONObject("sounds")?.toString() ?: "{}") }
            var uploadingAudio by remember { mutableStateOf(false) }
            var alarmPanel by remember { mutableStateOf(false) }
            var typ by remember { mutableStateOf(if(can("notify"))"cycle" else "lasting") }
            var mins by remember { mutableStateOf("15") }
            var sound by remember { mutableStateOf("default") }
            var loop by remember { mutableStateOf(false) }
            var only by remember { mutableStateOf(false) }
            var title by remember { mutableStateOf(old.value("title")) }
            var desc by remember { mutableStateOf(old.value("desc")) }
            val description=remember(form) { DescriptionDraft(old) }
            var giver by remember { mutableStateOf(current?.giver ?: me) }
            var target by remember { mutableStateOf(current?.recipient.orEmpty()) }
            var visibility by remember { mutableStateOf(current?.row?.value("visibility") ?: if(quest)"all" else "private") }
            var role by remember { mutableStateOf(current?.row?.value("audience").orEmpty()) }
            var deadline by remember { mutableStateOf(current?.row?.value("deadline").orEmpty()) }
            var fail by remember { mutableStateOf(cfg.optBoolean("autoFail")) }
            var prize by remember { mutableStateOf(old.value("reward")) }
            var penalty by remember { mutableStateOf(old.value("penalty")) }
            var duration by remember { mutableStateOf(cfg.value("minutes")) }
            var validity by remember { mutableStateOf(cfg.value("validDays")) }
            var unit by remember { mutableStateOf(cfg.value("unit")) }
            var every by remember { mutableStateOf(cfg.value("every").ifEmpty{"1"}) }
            var schedule by remember { mutableStateOf(cfg.value("schedule").ifEmpty{"fixed"}) }
            var more by remember { mutableStateOf(current!=null) }
            val units=mapOf("" to t("Nigdy","Never"),"hour" to t("Godziny","Hours"),"day" to t("Dni","Days"),
                "week" to t("Tygodnie","Weeks"),"month" to t("Miesiące","Months"),"year" to t("Co rok","Annually"))
            val max=mapOf("hour" to 167,"day" to 30,"week" to 53,"month" to 11,"year" to 1)
            val creator=current?.row?.value("creator") ?: me
            val personal=target.isNotEmpty() && target in setOf(me,creator,giver)
            val recipients=remember(audience,me,giver){audience.recipients(me,giver)}
            val questees=remember(audience,visibility,role){audience.questees(if(visibility=="role")role else "")}
            val targetOptions=remember(quest,questees,recipients,pl,me){
                if(!quest)recipients else mapOf("" to t("Dowolny","Anyone"))+questees.mapValues { (id,name) ->
                    if(id==me)name+t(" (Ty)"," (you)") else name
                }
            }
            val missingPerson=target.isEmpty() && (!quest || visibility=="private")
            val missingRole=visibility=="role" && role !in roles
            val invalidTarget=target.isNotEmpty() && target !in targetOptions
            val missingPenalty=!personal && penalty.isNotBlank() && (deadline.isEmpty() || target.isEmpty())
            val invalidReminder=alarms.any { it.optBoolean("only") && target.isEmpty() || it.value("type")=="before" && deadline.isEmpty() }
            val invalidPeriod=unit!="" && (every.toIntOrNull() ?: 0) !in 1..(max[unit] ?: 0)
            val invalidValidity=!personal && prize.isNotBlank() && validity.isNotEmpty() && (validity.toIntOrNull() ?: 0)<1
            val numbers=KeyboardOptions(keyboardType=KeyboardType.Number,imeAction=ImeAction.Done)
            val pendingNote=reminderText.isNotBlank() && (can("notify") || can("lasting"))
            val ok=!pendingNote && !uploadingAudio && !description.uploading && !changed && title.isNotBlank() && giver in people &&
                !missingPerson && !missingRole && !invalidTarget && !missingPenalty && !invalidReminder && !invalidPeriod &&
                !invalidValidity && (quest || reward || desc.isNotBlank())
            fun draftState()=listOf(title,desc,giver,target,visibility,role,deadline,fail,prize,penalty,duration,validity,
                unit,every,schedule,description.snapshot(),alarms,reminderText,audio)
            val initial=remember(form){draftState()}
            var discard by remember { mutableStateOf(false) }
            fun closeForm(){
                if(saving)return
                if(description.uploading || uploadingAudio || initial!=draftState()) discard=true
                else { form="";error="" }
            }
            BackHandler { closeForm() }
            if(discard)AlertDialog(onDismissRequest={discard=false},
                title={Text(t("Odrzucić zmiany?","Discard changes?"))},
                confirmButton={TextButton(onClick={discard=false;form="";error=""}){Text(t("Odrzuć","Discard"),color=MaterialTheme.colorScheme.error)}},
                dismissButton={TextButton(onClick={discard=false}){Text(t("Edytuj dalej","Keep editing"))}})
            fun saveEntry() {
                    if(!ok || busy)return
                    val options=JSONObject().put("autoFail",fail && deadline.isNotBlank()).put("reward",!personal && prize.isNotBlank()).put("penalty",!personal && penalty.isNotBlank())
                        .put("minutes",duration.toIntOrNull()?.takeIf { !personal && (kind=="penalty" || penalty.isNotBlank()) })
                        .put("validDays",validity.toIntOrNull()?.takeIf { !personal && prize.isNotBlank() })
                    if(alarms.isNotEmpty())options.put("alarms",org.json.JSONArray(alarms))
                    if(unit!="") options.put("repeat",true).put("unit",unit).put("every",every.toInt()).put("schedule",schedule)
                        .put("zone",cfg.value("zone").ifBlank { ZoneId.systemDefault().id.takeUnless { it.startsWith("GMT") } ?: "UTC" })
                    val args=JSONObject().put("kind",kind).put("visibility",visibility).put("giver",giver)
                        .put("recipient",target.ifBlank{null}).put("role",if(visibility=="role")role else null)
                        .put("deadline",deadline.ifBlank{null}).put("config",options)
                    val clear=JSONObject().put("title",title.trim()).put("desc",desc).put("reward",if(personal) "" else prize).put("penalty",if(personal) "" else penalty).put("audio",audio).put("reminderText",messages)
                    if(quest) {
                        clear.putDescription(description.snapshot())
                        clear.put("sounds",soundsByRule)
                        val custom=alarms.filter { it.value("sound")=="custom" }
                        val fallback=old.optJSONObject("audio")
                        val first=custom.firstOrNull()
                        clear.put("audio",first?.let { soundsByRule.optJSONObject(it.value("id")) ?: fallback })
                        for(rule in custom) {
                            val key=rule.value("id")
                            if(key.isNotBlank() && !soundsByRule.has(key)) soundsByRule.put(key,fallback)
                        }
                        if(custom.any { it.value("id").isBlank() }) clear.put("audio",fallback)
                    }
                    val id=current?.id.orEmpty()
                    execute { storeEntry(args,clear,id,original) }
            }
            Row(full,verticalAlignment=Alignment.CenterVertically) {
                IconButton(onClick=::closeForm,enabled=!saving,modifier=Modifier.semantics { contentDescription=t("Anuluj","Cancel") }) {Glyph("close")}
                Text(when {
                    current!=null -> t("Edytuj zadanie","Edit quest")
                    quest -> t("Nowe zadanie","New quest")
                    reward -> t("Nowa nagroda","New reward")
                    else -> t("Nowa kara","New penalty")
                },Modifier.weight(1f),fontSize=18.sp,fontWeight=FontWeight.Bold,maxLines=2,overflow=TextOverflow.Ellipsis)
                Action(t("Zapisz","Save"),enabled=ok && !busy){saveEntry()}
            }
            if(changed) Text(t("Zadanie zmieniono na innym urządzeniu. Otwórz je ponownie.",
                "This quest changed on another device. Reopen it to edit the latest version."),
                color=MaterialTheme.colorScheme.error)
            Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom=18.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                val focus=remember { FocusRequester() }
                LaunchedEffect(Unit) { if(current==null)focus.requestFocus() }
                OutlinedTextField(title,{title=it.take(100)},full.focusRequester(focus),
                    keyboardOptions=KeyboardOptions(imeAction=ImeAction.Done),
                    keyboardActions=KeyboardActions(onDone={saveEntry()}),
                    label={Text(if(quest)t("Co jest do zrobienia?","What needs doing?") else t("Nazwa","Name"))},singleLine=true)
                if(!quest && !reward) OutlinedTextField(desc,{desc=it.take(2400)},full,label={Text(t("Powód","Reason"))},maxLines=6)
                Panel {
                    if(can(if(quest)"giver" else "otherGiver") && (quest||reward)) Choice(t("Od","From"),giver,people,pl,
                        selectedLabel=if(giver==me)t("Ty","You") else people[giver]){giver=it; if(!quest && target==giver)target=""}
                    if(giver !in people) FieldProblem(t("Wybierz aktywną osobę.","Choose an active giver."))
                    if(!quest || can("target")) Choice(if(quest)t("Wykonawca","Questee") else t("Dla","To"),target,targetOptions,pl,
                        selectedLabel=targetOptions[target] ?: people[target]){target=it}
                    if(quest && personal) Text(t("Własne zadanie bez nagrody i kary","Personal quest without a reward or penalty"),fontSize=13.sp)
                    if(!quest && recipients.isEmpty()) Text(t("Brak dostępnych odbiorców","No eligible recipients"),fontSize=13.sp)
                    if(!quest || can("visibility")) Choice(t("Widoczność","Visibility"),visibility,
                        mapOf("all" to t("Wszyscy","Everyone"),"private" to t("Prywatne","Private"),"role" to t("Rola","Role")),pl){visibility=it}
                    if(visibility=="role") Choice(t("Rola","Role"),role,roles,pl){role=it}
                    when {
                        missingRole && roles.isEmpty() -> FieldProblem(t("Brak ról. Zmień widoczność.","No roles available. Change visibility."))
                        missingRole -> FieldProblem(t("Wybierz rolę.","Choose a role."))
                        invalidTarget && target !in people -> FieldProblem(t("Ta osoba opuściła Hold. Wybierz inną.","This person left the Hold. Choose someone else."))
                        invalidTarget -> FieldProblem(t("Wykonawca nie ma tej roli. Zmień osobę lub rolę.","The questee lacks this role. Change the questee or role."))
                        missingPerson && quest -> FieldProblem(t("Prywatne zadanie wymaga wykonawcy.","Choose a questee for a private quest."))
                        missingPerson && recipients.isNotEmpty() && title.isNotBlank() -> FieldProblem(t("Wybierz odbiorcę.","Choose a recipient."))
                    }
                    if(quest || reward)DeadlineField(deadline,pl,reward){deadline=it}
                    if(quest && deadline!="") Row(verticalAlignment=Alignment.CenterVertically) {
                        Text(t("Automatyczna porażka po terminie","Fail automatically when overdue"),Modifier.weight(1f))
                        Switch(fail,{fail=it})
                    }
                }
                val canRemind=quest && (can("notify") || can("lasting"))
                if(quest) Row(full,verticalAlignment=Alignment.CenterVertically) {
                    TextButton(enabled=!description.uploading,onClick={more=!more},modifier=Modifier.weight(1f)){
                        Text(t("Więcej opcji","More options") + if(more)" ▲" else " ▼")
                    }
                    if(canRemind) TextButton(enabled=!uploadingAudio,onClick={alarmPanel=!alarmPanel},modifier=Modifier.weight(1f)) {
                        val count=if(alarms.isEmpty()) "" else " (${alarms.size})"
                        Text(t("Przypomnienia","Reminders")+count+if(alarmPanel)" ▲" else " ▼")
                    }
                }
                if(quest && more) {
                    description.Editor(vm,h,pl,can("attach"))
                    if(!personal && can("reward")) OutlinedTextField(prize,{prize=it.take(160)},full,label={Text(t("Nagroda","Reward"))})
                    if(!personal && prize.isNotBlank()) OutlinedTextField(validity,{validity=it.filter(Char::isDigit).take(4)},full,keyboardOptions=numbers,singleLine=true,label={Text(t("Ważność w dniach","Valid for days"))})
                    if(invalidValidity)FieldProblem(t("Podaj co najmniej 1 dzień lub zostaw puste.","Enter at least 1 day or leave blank."))
                    if(!personal && can("penalty")) OutlinedTextField(penalty,{penalty=it.take(160)},full,label={Text(t("Kara","Penalty"))})
                    if(can("repeat")) Choice(t("Powtarzaj","Repeat"),unit,units){unit=it;every="1"}
                    if(unit!=""){
                        if(unit!="year") OutlinedTextField(every,{every=it.filter(Char::isDigit).take(3)},full,keyboardOptions=numbers,singleLine=true,label={Text(t("Co ","Every ")+" (1–"+max[unit]+")")})
                        if(invalidPeriod)FieldProblem(t("Wpisz liczbę od 1 do ","Enter a number from 1 to ")+max[unit])
                        Choice(t("Tryb","Mode"),schedule,mapOf("fixed" to t("Stały","Fixed"),"after" to t("Po zamknięciu","After closing"))){schedule=it}
                    }
                }
                if(kind=="penalty" || !personal && penalty.isNotBlank()) OutlinedTextField(duration,{duration=it.filter(Char::isDigit).take(6)},full,keyboardOptions=numbers,singleLine=true,
                    label={Text(t("Minuty (puste = od razu)","Minutes (blank = instant)"))})
                if(quest && missingPenalty)FieldProblem(when {
                    deadline.isEmpty() && target.isEmpty() -> t("Wybierz osobę i termin dla kary.","Choose a questee and deadline for the penalty.")
                    deadline.isEmpty() -> t("Kara wymaga terminu.","Choose a deadline for the penalty.")
                    else -> t("Kara wymaga wykonawcy.","Choose a questee for the penalty.")
                })
                if(!more && (invalidValidity || invalidPeriod))FieldProblem(t("Sprawdź pola w sekcji Więcej opcji.","Check the fields under More options."))
                if(!alarmPanel && invalidReminder)FieldProblem(t("Sprawdź termin i osobę w przypomnieniach.","Check the deadline and questee in Reminders."))
                if(canRemind) {
                    if(alarmPanel) Panel {
                        if(!enabled && android.os.Build.VERSION.SDK_INT>=33) TextButton(onClick={
                            permit.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                        }){Text(t("Włącz powiadomienia","Enable notifications"))}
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
                        if(typ!="lasting") OutlinedTextField(mins,{mins=it.filter(Char::isDigit).take(6)},full,keyboardOptions=numbers,singleLine=true,label={Text(t("Minuty","Minutes"))})
                        Choice(t("Dźwięk","Sound"),sound,sounds){sound=it}
                        if(sound=="custom") Row(verticalAlignment=Alignment.CenterVertically){
                            AddFile(vm,h,pl,audioOnly=true,onUploading={uploadingAudio=it}){audio=it}
                            Text(audio?.value("name").orEmpty())
                        }
                        if(typ=="lasting" && can("loop") && sound!="quiet") Row(verticalAlignment=Alignment.CenterVertically) {
                            Checkbox(loop,{loop=it});Text(t("Zapętl dźwięk","Loop sound"))
                        }
                        if(target!="") Row(verticalAlignment=Alignment.CenterVertically) {
                            Checkbox(only,{only=it});Text(t("Tylko wykonawca","Questee only"))
                        }
                        OutlinedTextField(reminderText,{reminderText=it.take(240)},full,
                            label={Text(t("Treść przypomnienia na czacie (opcjonalna)","Chat reminder (optional)"))})
                        TextButton(enabled=!uploadingAudio && typ in types && (typ=="lasting" || (mins.toIntOrNull() ?: 0)>0) && (sound!="custom" || audio!=null),onClick={
                            val alarmId=java.util.UUID.randomUUID().toString()
                            if(sound=="custom") soundsByRule.put(alarmId,audio)
                            if(reminderText.isNotBlank()) messages=JSONObject(messages.toString()).put(alarmId,reminderText.trim())
                            reminderText=""
                            alarms=alarms+JSONObject().put("id",alarmId).put("type",typ).put("min",if(typ!="lasting")mins.toInt() else null)
                                .put("only",only && target!="").put("sound",sound).put("loop",can("loop") && loop && typ=="lasting" && sound!="quiet")
                        }){Text(t("+ Dodaj przypomnienie","+ Add reminder"))}
                    }
                    if(pendingNote)FieldProblem(t("Dodaj przypomnienie lub wyczyść jego treść.","Add the reminder or clear its message."))
                }
                if(kind=="penalty" && desc.isBlank() && title.isNotBlank())FieldProblem(t("Podaj powód kary.","Give a reason for the penalty."))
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
        LaunchedEffect(mode,query,outcome){
            if(targetEntry==null && expanded.isBlank() && entries.isNotEmpty())state.scrollToItem(0)
        }
        Row(full.padding(top=8.dp),verticalAlignment=Alignment.CenterVertically) {
            if(search)SearchField(query,t("Nazwa, opis lub osoba","Title, description or person"),pl,Modifier.weight(1f)){
                query=it;expanded=""
            } else Text(when{quest->t("Zadania","Quests");reward->t("Nagrody","Rewards");else->t("Kary","Penalties")},
                Modifier.weight(1f),fontSize=25.sp,lineHeight=32.sp,fontWeight=FontWeight.Bold,letterSpacing=(-0.7).sp)
            Box {
                IconButton(onClick={filter=true},modifier=Modifier.semantics { contentDescription=t("Filtr","Filter") }){Glyph("filter")}
                DropdownMenu(filter,{filter=false}) {
                    modes.forEach { (key,title)->
                        DropdownMenuItem(text={Text(title)},onClick={mode=key;expanded="";filter=false},
                            trailingIcon={if(key==mode)Glyph("check")})
                    }
                }
            }
            if(create && !search)Action(t("Dodaj","Add"),"plus"){form="new"}
        }
        val inMode=remember(entries,kind,mode,me) { entries.filter { it.kind==kind && it.matchesFilter(mode,me) } }
        if(mode!="active")FlowRow(full,horizontalArrangement=Arrangement.SpaceBetween){
            TextButton(onClick={mode="active";expanded=""}) {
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
        val zone=ZoneId.systemDefault()
        val months=remember(matches,archived,zone){if(archived)archiveMonths(matches,zone) else emptyList()}
        val today=LocalDate.now()
        fun group(e:Entry):Int {
            if(!quest)return e.obligationSection(me).ordinal
            val due=e.row.value("deadline")
            if(due=="")return 4
            if(e.row.optBoolean("overdue"))return 0
            val date=OffsetDateTime.parse(due).atZoneSameInstant(ZoneId.systemDefault()).toLocalDate()
            return when { date<today->0; date==today->1; date==today.plusDays(1)->2; else->3 }
        }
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
        val groups=remember(matches,archived,months,today,zone,me) {
            if(archived)months.indices.associateWith {months[it].items}
            else matches.groupBy(::group).toSortedMap().mapValues { (_,items) ->
                when {
                    quest -> items.sortedBy { it.row.value("deadline").takeIf(String::isNotBlank)?.let(Instant::parse) }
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
            val desired=if(selected.closed) "archive" else "active"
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
            Column(full.padding(vertical=24.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                Text(when {
                    filtered -> t("Brak wyników","No matches")
                    archived -> t("Archiwum jest puste","Archive is empty")
                    else -> t("Brak wpisów w tym widoku","Nothing here yet")
                },color=colors.onSurfaceVariant)
                if(filtered)TextButton(onClick={query="";outcome=""}){Text(t("Wyczyść filtry","Clear filters"))}
            }
        }
        LazyColumn(state=state,contentPadding=PaddingValues(bottom=16.dp)) {
          groups.forEach { (section,raw) ->
            item(key="section-$section") {
                Text(labels[section]+"   "+raw.size,Modifier.padding(top=12.dp,bottom=4.dp),
                    fontWeight=FontWeight.SemiBold,fontSize=13.sp,lineHeight=18.sp,
                    color=if(section==0 && quest && mode!="archive")colors.error else colors.onSurfaceVariant)
            }
            itemsIndexed(raw,key={_,entry->entry.id}) { index,e->
                val self=e.recipient==me
                val byMe=e.giver==me
                val data=e.row
                val open=e.id==expanded
                val more=e.clear!=null
                val primary=e.primaryAction(me,keeper,g.optBoolean("retry"))
                fun doIt(op:String,args:JSONObject=JSONObject())=execute{game(op,e.id,args)}
                fun ask(op:String,title:String){confirm=("$title · "+e.title+"?") to { doIt(op) }}
                Panel {
                    Row(full.clickable{expanded=if(open)"" else e.id},verticalAlignment=Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(if(more)e.title else t("Oczekiwanie na klucz","Waiting for key"),fontWeight=FontWeight.Bold,fontSize=17.sp,
                                maxLines=if(open)Int.MAX_VALUE else 2,overflow=TextOverflow.Ellipsis)
                            Text((people[e.giver] ?: "—")+" → "+(people[e.recipient] ?: t("Dowolny","Anyone")),fontSize=13.sp,lineHeight=18.sp)
                        }
                        if(quest && !e.closed && more && (self || keeper || e.recipient==""))
                            FilledIconButton(onClick={doIt("complete")},enabled=!busy){Icon(Icons.Default.Check,t("Wykonano","Complete"))}
                        else Icon(Icons.Default.ArrowDropDown,null)
                    }
                    val late=(data.optBoolean("overdue") || quest && section==0 && !archived) && !e.closed
                    val whenText=localTime(when {
                        e.closed -> data.value("changed")
                        e.state in listOf("review","running") -> data.value("finish")
                        else -> data.value("deadline")
                    })
                    if(reward && !byMe && data.optBoolean("requested") && e.state=="active")
                        Text(t("Prośba o realizację","Redemption requested"),color=colors.primary,fontSize=13.sp)
                    if(!quest && !e.closed && more) {
                        val timed=e.state=="review" || e.state=="running"
                        Row(full,verticalAlignment=Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                if(timed) ObligationTimer(e,pl,open,lifecycle)
                                if(whenText.isNotEmpty() && (!timed || open)) {
                                    val label=when(e.state) {
                                        "review" -> t("Sprzeciw do","Object by")
                                        "running" -> t("Koniec","Ends")
                                        else -> t("Wygasa","Expires")
                                    }
                                    Text("$label · $whenText",fontSize=13.sp,lineHeight=18.sp,color=colors.onSurfaceVariant)
                                } else if(!reward && !timed && !open) {
                                    val duration=e.cfg.optInt("minutes")
                                    Text(if(duration>0)"$duration min" else t("Jednorazowa","One-time"),fontSize=13.sp,color=colors.onSurfaceVariant)
                                }
                            }
                            if(!open && primary!=null && primary!=ObligationAction.APPROVE)
                                TextButton(enabled=!busy,onClick={doIt("start")}){Text(primary.label(pl))}
                            if(!open && e.state=="review" && (primary!=null || keeper))
                                TextButton(onClick={expanded=e.id}){Text(t("Rozpatrz","Review"))}
                        }
                    }
                    val compact=quest && !open && !e.closed && e.state=="active"
                    val take=quest && (e.recipient=="" || self) && !e.closed
                    val due=questDueLabel(whenText,section,today.year)
                    if(compact && !take && due.isNotEmpty()) Text(due,fontSize=13.sp,color=if(late)colors.error else colors.onSurfaceVariant)
                    if(!compact && (quest || e.closed || !more) && (whenText!="" || e.state!="active")) Text((if(late)t("Zaległe","Overdue") else statuses[e.state].orEmpty())+"  "+whenText,
                        fontSize=13.sp,color=if(late)MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                    if(take) {
                        val volunteers=data.strings("volunteers")
                        val names=volunteers.mapNotNull{people[it]}.joinToString()
                        Row(full,verticalAlignment=Alignment.CenterVertically) {
                            val summary=if(compact)listOf(due,names).filter{it.isNotBlank()}.joinToString(" · ") else names
                            Text(summary,Modifier.weight(1f),fontSize=13.sp,color=if(compact && late)colors.error else colors.onSurfaceVariant,
                                maxLines=if(open)Int.MAX_VALUE else 1,overflow=TextOverflow.Ellipsis)
                            TextButton(onClick={doIt("take")},enabled=more && !busy) {
                                Text(if(me in volunteers)t("Wycofaj","Withdraw") else t("Podejmuję się","Take quest"))
                            }
                        }
                    }
                    if(open && !quest && more) {
                        if(e.cfg.optInt("minutes")>0 && !reward) Text(e.cfg.optInt("minutes").toString()+" min",fontSize=13.sp)
                        if(!e.closed) {
                            val review=e.state=="review"
                            val active=e.state=="active"
                            Column(full) {
                                Row(verticalAlignment=Alignment.CenterVertically) {
                                    if(primary!=null) Button(onClick={doIt("start")},enabled=!busy){Text(primary.label(pl))}
                                    if(review && (primary!=null || keeper)) TextButton(enabled=!busy,onClick={doIt("contest")}){Text(t("Sprzeciw","Contest"))}
                                }
                                if(active && reward && self && !data.optBoolean("requested"))
                                    TextButton(onClick={doIt("request")}){Text(t("Poproś o realizację","Request redemption"))}
                                if(!reward && (byMe || keeper)) {
                                    if(e.state=="running") TextButton(onClick={doIt("finish")}) {Text(t("Zakończ","Finish"))}
                                    TextButton(onClick={ask("cancel",t("Anuluj","Cancel"))}){Text(t("Anuluj","Cancel"))}
                                }
                            }
                            if(review) Text(when {
                                reward -> t("Odbiorca ma 14 dni na sprzeciw.","The recipient has 14 days to object.")
                                e.cfg.optInt("minutes")>0 -> t("Licznik ruszy po akceptacji lub 14 dniach bez sprzeciwu.","Starts on approval or after 14 days without objection.")
                                else -> t("Kara zostanie wykonana po akceptacji lub 14 dniach bez sprzeciwu.","Executed on approval or after 14 days without objection.")
                            },fontSize=12.sp,lineHeight=16.sp)
                            if(!reward && open && (byMe || keeper) && e.cfg.optInt("minutes")>0) {
                                var shorter by remember { mutableStateOf("") }
                                Row(verticalAlignment=Alignment.CenterVertically) {
                                    OutlinedTextField(shorter,{shorter=it.filter(Char::isDigit).take(6)},Modifier.weight(1f),label={Text(t("Łącznie min","Total min"))})
                                    TextButton(enabled=(shorter.toIntOrNull() ?: -1) in 0 until e.cfg.optInt("minutes"),
                                        onClick={doIt("shorten",JSONObject().put("minutes",shorter.toInt()))}){Text(t("Skróć","Shorten"))}
                                }
                            }
                        }
                    }
                    if(open && more) {
                        val clear=e.clear!!
                        if(data.value("parent")!="") {
                            val source=links.source(e)
                            if(source!=null) {
                                TextButton(onClick={vm.openEntry(h,"quest",source.id)}) {
                                    Text((if(reward)t("Za wykonanie","For completing") else t("Przekroczony termin","Missed deadline"))+" · "+source.title+" →")
                                }
                            } else Text(if(reward)t("Za wykonanie zadania","For quest completion")
                                else t("Przekroczony termin zadania","Missed quest deadline"))
                        }
                        else clear.description().forEach { bubble ->
                            if(bubble.file!=null) key(bubble.file.value("id")) { OpenFile(vm,h,pl,bubble.file) }
                            else Surface(color=MaterialTheme.colorScheme.surfaceVariant,shape=RoundedCornerShape(14.dp)) {
                                Text(linkedText(bubble.text),Modifier.padding(10.dp))
                            }
                        }
                        if(quest) {
                            for(outcomeKind in listOf("reward","penalty")) {
                                val issued=links.outcome(e,outcomeKind)
                                val icon=if(outcomeKind=="reward") "🎁 " else "⏳ "
                                if(issued!=null) TextButton(onClick={vm.openEntry(h,issued.kind,issued.id)}) {
                                    Text(icon+issued.title+" · "+statuses[issued.state].orEmpty()+" →")
                                } else if(clear.value(outcomeKind).isNotBlank()) Text(icon+clear.value(outcomeKind))
                            }
                            if(e.cfg.has("unit")) Text("↻ "+e.cfg.value("every")+" "+e.cfg.value("unit"))
                            if(data.value("completed_by")!="") Text("✓ "+people[data.value("completed_by")].orEmpty())
                        }
                        Column(full) {
                            if(quest && !e.closed) {
                                if(byMe || keeper) {
                                    TextButton(onClick={form=e.id}){Text(t("Edytuj","Edit"))}
                                    if(byMe) TextButton(onClick={ask("cancel",t("Anuluj","Cancel"))}){Text(t("Anuluj","Cancel"))}
                                }
                                if(can(if(data.value("creator")==me)"failOwn" else "failAll")) TextButton(onClick={ask("fail",t("Porażka","Fail"))}){Text(t("Porażka","Fail"))}
                            }
                            val remove=when(kind) {
                                "quest" -> can(if(data.value("creator")==me)"deleteOwn" else "deleteAll")
                                "reward" -> can(if(byMe)"removeReward" else "removeAnyReward")
                                else -> byMe || keeper
                            }
                            if(remove) TextButton(onClick={ask("remove",t("Usuń","Delete"))}){Text(t("Usuń","Delete"),color=MaterialTheme.colorScheme.error)}
                        }
                    }
                }
            }
          }
        }
    }
}
