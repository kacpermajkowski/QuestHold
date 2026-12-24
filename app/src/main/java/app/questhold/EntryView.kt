package app.questhold

import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.lifecycle.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt

// The card being moved. "at" follows the finger and is null when it was only lifted.
private class Moving(val id:String) {
    var at by mutableStateOf<Offset?>(null)
    // Changes once, while "at" changes with every movement. The board reads only this one.
    val carried by derivedStateOf { at!=null }
}

// The last tap on a person and the filter it replaced.
private class PersonTap(val id:String,val at:Long,val person:String,val byYou:Boolean)

// The board of a Hold in three sections: quests by day, rewards and penalties. The people bar chooses whose entries it shows.
@Composable
fun EntryView(vm:AccountModel,g:JSONObject,pl:Boolean,search:Boolean,closeSearch:()->Unit,onEditing:(Boolean)->Unit) {
    fun t(p:String,e:String)=if(pl)p else e
    val ctx=LocalContext.current
    val view=LocalView.current
    val lifecycle=(ctx as MainActivity).lifecycle
    val colors=MaterialTheme.colorScheme
    val me=vm.groups.value("me")
    val h=g.value("id")
    val keeper=me==g.value("keeper")
    val section=vm.entryKind.ifEmpty { "quest" }
    // Whose entries are on the board. Empty for everyone.
    var person by rememberSaveable { mutableStateOf(me) }
    var byYou by rememberSaveable { mutableStateOf(false) }
    fun matchesBoard(e:Entry)=if(e.kind=="quest")e.inQuestFilter(person,me,byYou) else e.regards(person)
    // Which outcomes of that person: "any", "to" for received and "from" for given ones.
    var side by rememberSaveable { mutableStateOf("any") }
    fun can(key:String)=!vm.outdated && g.getJSONObject("rights").optInt(key,-1)>=0
    val audience=remember(g){EntryAudience(g)}
    val people=audience.people
    val full=Modifier.fillMaxWidth()
    val start=remember { vm.shown(h)?.entries }
    var fetched by remember { mutableStateOf(start.orEmpty()) }
    val changes=vm.changes.filter { it.hold==h && it.kind=="game" }
    val entries=remember(fetched,changes,me,keeper) { fetched.with(changes,me,keeper) }
    val links=remember(entries) { EntryLinks(entries) }
    val zone=ZoneId.systemDefault()
    // Later days of repeating quests, which the server has not created yet.
    val upcoming=remember(entries,zone) { Upcoming(entries,zone) }
    // True after the server answers. Older saved entries can already be on screen.
    var loaded by remember { mutableStateOf(false) }
    var known by remember { mutableStateOf(start!=null) }
    var now by remember { mutableStateOf(Instant.now()) }
    LaunchedEffect(Unit) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { while(isActive) { now=Instant.now();delay(60000) } }
    }
    // A change made between two ticks must not look like it lies in the future.
    val clock=remember(now,entries){maxOf(now,Instant.now())}
    val scene=remember(pl,me,keeper,audience,links,clock,zone,vm.waitingEntries,g) {
        BoardScene(pl,me,keeper,g.optBoolean("retry"),people,audience.roles,links,clock,zone,vm.waitingEntries)
    }
    val today=scene.today
    val draft=vm.drafts.current(me,h)
    fun sending(kind:String)=vm.drafts[DraftKey(me,h,kind)]?.submitting==true
    fun edit(kind:String,item:Entry?=null,saved:SavedEdit?=null){
        if(!sending(kind))vm.drafts.open(EntryDraft(DraftKey(me,h,kind),item,can("notify"),saved))
    }
    val savedEdits=vm.savedEdits.filter { it.hold==h }
    val prefs=remember { ctx.getSharedPreferences("board",0) }
    var mode by rememberSaveable { mutableStateOf(prefs.getString("view","").let { saved -> BoardMode.values().find { it.key==saved } ?: BoardMode.DAY }) }
    var dayNumber by rememberSaveable { mutableLongStateOf(today.toEpochDay()) }
    fun selectedDay()=LocalDate.ofEpochDay(dayNumber)
    val day=selectedDay()
    val locale=if(pl)Locale.forLanguageTag("pl") else Locale.ENGLISH
    // Closed quests keep their place until the view changes.
    val stay=remember(mode,dayNumber,person,byYou,section,search){mutableStateMapOf<String,BoardColumn>()}
    var query by remember(search){mutableStateOf("")}
    var searched by remember(search){mutableStateOf("")}
    var opened by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var unsynced by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<Confirmation?>(null) }
    var shortening by remember { mutableStateOf<Entry?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    var rounds by remember { mutableIntStateOf(0) }
    var message by remember { mutableStateOf<BoardMessage?>(null) }
    var fresh by remember { mutableStateOf("") }
    var asking by remember { mutableStateOf<Handover?>(null) }
    var moving by remember { mutableStateOf<Moving?>(null) }
    val targets=remember { DropTargets() }
    val moved=moving?.let { m -> entries.find { it.id==m.id && !it.closed } }
    LaunchedEffect(moved==null){if(moved==null)moving=null}
    // People who need longer to read or reach a button get more time.
    val reading=LocalAccessibilityManager.current?.calculateRecommendedTimeoutMillis(7000,containsText=true,containsControls=true) ?: 7000
    LaunchedEffect(message) {
        if(message!=null) { delay(reading);message=null;fresh="" }
    }
    // The server took the change back, so there is nothing left to undo.
    LaunchedEffect(vm.refusal) { vm.refusal?.let { if(it.hold==h && it.kind=="game") { message=null;fresh="" } } }
    fun creates(kind:String)=can(when(kind){"quest"->"quest";"reward"->"giveReward";else->"givePenalty"})
    fun columnOf(e:Entry)=stay[e.id] ?: if(e.closed)BoardColumn.DONE else e.column(me,today,zone)
    fun pick(date:LocalDate){dayNumber=date.toEpochDay()}
    fun step(by:Int) {
        val selected=selectedDay()
        val next=if(mode==BoardMode.DAY)selected.plusDays(by.toLong()) else selected.withDayOfMonth(1).plusMonths(by.toLong())
        pick(if(mode==BoardMode.MONTH && YearMonth.from(next)==YearMonth.from(today))today else next)
    }
    fun show(next:BoardMode) {
        mode=next
        prefs.edit().putString("view",next.key).apply()
        message=null;fresh=""
    }
    // The filters give way to an entry that they would hide.
    fun reveal(e:Entry) {
        if(search)closeSearch()
        vm.entryKind=e.kind
        if(!matchesBoard(e)) {
            byYou=e.kind=="quest" && e.inQuestFilter(me,me,true)
            person=if(byYou || (e.kind=="quest" && e.recipient.isBlank()))me else ""
        }
        if(e.kind!="quest") { side="any";return }
        val date=e.day(zone)
        when {
            mode==BoardMode.ALL -> {}
            date==null -> { mode=BoardMode.DAY;pick(today) }
            mode==BoardMode.DAY && scene.late(e) -> pick(today)
            else -> pick(date)
        }
    }
    fun latest()=fetched.with(vm.changes.filter { it.hold==h && it.kind=="game" },me,keeper)
    fun act(op:String,item:Entry,args:JSONObject=JSONObject()) {
        error="";message=null;fresh=""
        // An upcoming day becomes a quest of its own with the first thing that happens to it.
        val id=if(item.upcoming.isEmpty())item.id else UUID.randomUUID().toString()
        if(id!=item.id)args.put("source",item.upcoming).put("step",item.row.optInt("series_index")).put("occurrence",item.row.value("deadline"))
        if(op in setOf("complete","start","finish") && !item.closed)stay[id]=columnOf(item)
        vm.change(LocalChange(h,"game",op,id,args,title=item.title),{game(op,id,args,item.title).getString("job")})
    }
    fun volunteer(item:Entry)=act("take",item,JSONObject().put("on",me !in item.volunteers(me)))
    fun undo(item:Entry) {
        fun run() {
            val away=mode==BoardMode.ALL && item.id !in stay
            act("undo",item)
            if(away)message=BoardMessage(t("Wróciło na tablicę","Back on the board"))
        }
        val effect=item.undoEffect(links.outcome(item,"reward"),Instant.now(),pl)
        if(effect=="")run()
        else confirm=Confirmation(t("Cofnij wykonanie","Undo completion")+" · "+item.title+"?",effect) { run() }
    }
    // The latest state of an entry. Buttons in a message can outlive the list they were made from.
    val current=rememberUpdatedState(entries)
    fun changed(before:Entry,text:String,passed:Boolean,once:Boolean=false):BoardMessage {
        val old=EntryDraft(DraftKey(me,h,"quest"),before,false)
        val command=old.command(old.check(before,me,audience).personal,zone.id)
        if(once)command.args.put("once",true)
        return BoardMessage(text) { current.value.find { it.id==before.id && !it.closed }?.let { vm.revise(it,command,passed);fresh="" } }
    }
    // "once" moves one day of a repeating quest and leaves the others.
    fun revise(quest:Entry,draft:EntryDraft,text:String,once:Boolean=false,follow:()->Unit) {
        val passed=draft.target!=quest.recipient
        val undo=changed(quest,text,passed,once)
        val command=draft.command(draft.check(quest,me,audience).personal,zone.id)
        if(once)command.args.put("once",true)
        vm.revise(quest,command)
        fresh=quest.id
        message=undo
        follow()
    }
    // Two edits would conflict while the first still waits for its answer.
    fun busy(e:Entry)=!scene.idle(e) || changes.any { it.id==e.id && it.command in setOf("new","edit") && it.sending }
    fun refuse(problem:MoveProblem){message=BoardMessage(problem.text(pl))}
    // Says why a quest cannot move now. The server checks "target" on every edit of a quest that has a person.
    fun stuck(e:Entry,person:String):Boolean {
        val reason=when {
            vm.outdated -> t("Najpierw zaktualizuj aplikację","Update the app first")
            busy(e) -> t("Poprzednia zmiana jeszcze czeka na wysłanie","The last change is still being sent")
            !can("target") && (person.isNotEmpty() || e.recipient.isNotEmpty()) -> t("Nie możesz wybierać wykonawcy","You cannot choose the questee")
            else -> return false
        }
        message=BoardMessage(reason)
        return true
    }
    fun give(quest:Entry,person:String) {
        moving=null
        if(quest.recipient==person || stuck(quest,person))return
        val draft=quest.handedTo(person,me)
        val check=draft.check(quest,me,audience)
        check.moveProblem()?.let { return refuse(it) }
        fun go()=revise(quest,draft,when(person) {
            "" -> t("Teraz może to zrobić każdy","Anyone can do it now")
            me -> t("Zadanie jest Twoje","Given to you")
            else -> t("Przekazano: ","Given to ")+scene.name(person)
        }) {}
        val ask=quest.handover(person,links,check.personal,::go)
        if(quest.recipient.isNotEmpty() || ask.own || quest.volunteers(me).isNotEmpty())asking=ask else go()
    }
    fun place(quest:Entry,day:LocalDate?) {
        moving=null
        val before=quest.row.value("deadline").takeIf { it.isNotBlank() }?.let { instant(it).atZone(zone).toLocalDate() }
        // A quest missed earlier today can still get the rest of the day.
        if(before==day && !(day==today && scene.late(quest)) || stuck(quest,quest.recipient))return
        val draft=quest.movedTo(day,me,Instant.now(),zone)
        // The person stays, so a problem with them is not about this move.
        draft.check(quest,me,audience).moveProblem()?.let { return refuse(if(it==MoveProblem.ROLE)MoveProblem.OTHER else it) }
        val name=day?.let { dayLabel(it,today,pl) }
        revise(quest,draft,if(name==null)t("Bez terminu","No deadline now") else t("Przeniesiono: ","Moved to ")+if(day<=today.plusDays(1))name.lowercase() else name,quest.steady) {
            if(day!=null)pick(day) else { pick(today);if(mode==BoardMode.MONTH)mode=BoardMode.DAY }
        }
    }
    fun drop(quest:Entry,target:String?) = when {
        target==null -> moving=null
        target.startsWith("p:") -> give(quest,target.drop(2))
        target=="dn" -> place(quest,null)
        else -> place(quest,today.plusDays(target.drop(1).toLong()))
    }
    fun lift(e:Entry) {
        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        message=null;fresh="";opened=""
        if(e.giver!=me)message=BoardMessage(t("Tylko ${scene.name(e.giver)} może przenieść to zadanie","Only ${scene.name(e.giver)} can move this quest"))
        else if(!stuck(e,e.recipient))moving=Moving(e.id)
    }
    fun begin(kind:String,person:String,day:LocalDate) {
        if(sending(kind))return
        message=null;fresh=""
        val next=EntryDraft(DraftKey(me,h,kind),null,can("notify"))
        next.preset {
            if(kind=="quest") {
                if(can("target"))target=person
                deadline=dueOn(day,null,Instant.now(),zone)
            } else if(person in audience.recipients(me,me))target=person
        }
        vm.drafts.open(next)
    }
    fun saved(id:String,draft:EntryDraft,before:Entry?) {
        val quest=draft.key.kind=="quest"
        val item=latest().find { it.id==id }
        fresh=id
        val remove=can(if(quest)"deleteOwn" else if(draft.giver==me)"removeReward" else "removeAnyReward") || draft.key.kind=="penalty"
        message=if(before!=null)changed(before,t("Zapisano: ","Saved: ")+draft.title,draft.target!=before.recipient)
            else BoardMessage(t("Dodano: ","Added: ")+draft.title,if(!remove)null else ({ current.value.find { it.id==id }?.let { act("remove",it) } }))
        if(item!=null)reveal(item) else vm.entryKind=draft.key.kind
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
                    vm.fetch(h,"game",{entries(previous).also { vm.keepEntries(h,it);Reminders.reconcile(ctx,this,it,holdSends(vm.groups,h,NoticeType.REMINDER)) }}) { fetched=it }
                    loaded=true
                    unsynced=false
                }
                catch(e:CancellationException){throw e}
                catch(_:Exception){unsynced=true}
                rounds++
                delay(if(vm.relay)3000 else 12000)
            }
        }
    }
    // A form that comes back was refused, so its message no longer holds.
    LaunchedEffect(draft){onEditing(draft!=null);if(draft!=null)message=null}
    val away=mode!=BoardMode.ALL && section=="quest" && day!=today
    BackHandler(enabled=draft==null && (moving!=null || search || section!="quest" || away || person!=me || byYou)) {
        when {
            moving!=null -> moving=null
            search -> closeSearch()
            section!="quest" -> vm.entryKind=""
            away -> pick(today)
            else -> { person=me;byYou=false }
        }
        error=""
    }
    // A notification or a chat event opens its entry on top of the right column, or of the current one when no column has it.
    val target=vm.entryTarget?.takeIf { it.hold==h }
    LaunchedEffect(target,loaded) {
        if(target==null || !loaded)return@LaunchedEffect
        moving=null
        error=""

        var selected=latest().find { it.id==target.id }
        // The notification can be newer than the list on screen.
        if(selected==null) {
            val seen=rounds
            refresh++
            snapshotFlow { rounds }.first { it!=seen }
            selected=latest().find { it.id==target.id }
        }
        if(selected==null) {
            if(search)closeSearch()
            error=t("Wpis jest niedostępny.","Entry unavailable.")
        } else {
            opened=selected.id
            reveal(selected)
        }
        if(vm.entryTarget==target)vm.entryTarget=null
    }
    // Someone who left the Hold can no longer be chosen.
    LaunchedEffect(people){if(person!="" && person !in people)person=me}
    // The board that was left on Today opens on the new day.
    var lastToday by rememberSaveable { mutableLongStateOf(today.toEpochDay()) }
    LaunchedEffect(today) { if(dayNumber==lastToday)dayNumber=today.toEpochDay();lastToday=today.toEpochDay() }
    ConfirmDialog(confirm,pl){confirm=null}
    asking?.let { ask -> HandoverDialog(scene,ask){asking=null} }
    shortening?.let { item ->
        val total=item.cfg.optInt("minutes")
        var shorter by remember(item.id) { mutableStateOf("") }
        val minutes=shorter.toIntOrNull()
        val least=if(item.starts().isEmpty())0 else 1
        AlertDialog(onDismissRequest={shortening=null},title={Text(t("Skróć karę","Shorten penalty"))},text={
            Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Text(item.title+" · "+spanLabel(total.toLong(),pl))
                DurationField(t("Nowy łączny czas","New total time"),shorter,pl){shorter=it}
                if(minutes!=null && minutes>=total)FieldProblem(t("Podaj czas krótszy niż obecny.","Enter less than the current time."))
            }
        },confirmButton={TextButton(enabled=minutes!=null && minutes in least until total,onClick={
            shortening=null
            act("shorten",item,JSONObject().put("minutes",minutes))
        }){Text(t("Skróć","Shorten"))}},dismissButton={TextButton(onClick={shortening=null}){Text(t("Wróć","Go back"))}})
    }
    fun settle(e:Entry,action:ObligationAction) {
        val effect=when {
            !e.timedReward() -> action.effect(e.lasts(),scene.retry,e.kind=="reward",pl,e.giver==me || keeper)
            action==ObligationAction.CLAIM_REWARD -> t("Nagroda ruszy po akceptacji lub 14 dniach bez sprzeciwu.","The reward starts upon approval or after 14 days without objection.")
            else -> ObligationAction.START.effect(e.lasts(),scene.retry,true,pl)
        }
        confirm=Confirmation(action.label(pl)+" · "+e.title+"?",effect) {
            opened="";act(action.command,e)
        }
    }
    (entries.find { it.id==opened } ?: upcoming.find(opened))?.let { e ->
        fun ask(op:String,title:String){confirm=Confirmation("$title · "+e.title+"?",e.effect(op,scene.retry,pl)) { opened="";act(op,e) }}
        fun run(block:()->Unit)={ opened="";block() }
        val idle=scene.idle(e)
        val own=e.giver==me
        val quest=e.kind=="quest"
        val reward=e.kind=="reward"
        val readable=e.clear!=null
        val editing=changes.any { it.id==e.id && it.command in setOf("new","edit") }
        val actions=buildList {
            if(e.upcoming.isNotEmpty()) {
                val series=entries.find { it.id==e.upcoming }
                if(own && readable && series?.closed==false)add(CardAction(t("Edytuj serię","Edit series"),!busy(series) && !vm.outdated,side=true,run=run { edit("quest",series) }))
                if(scene.completes(e))add(CardAction(t("Wykonaj","Mark done"),idle,main=true,run=run { act("complete",e) }))
                if(own && scene.completes(e))add(CardAction(t("Pomiń ten dzień","Skip this day"),idle) {
                    confirm=Confirmation(t("Pomiń ten dzień","Skip this day")+" · "+e.title+"?",
                        t("Zadanie nie pojawi się tego dnia. Pozostałe dni zostają.","The quest will not appear on this day. The other days stay.")) { opened="";act("cancel",e) }
                })
            } else if(quest && !e.closed) {
                if(own && readable) {
                    add(CardAction(if(editing)t("Zapisywanie…","Saving…") else t("Edytuj","Edit"),!editing && !vm.outdated,side=true,run=run { edit("quest",e) }))
                    add(CardAction(t("Przenieś","Move"),!editing && !busy(e) && !vm.outdated,side=true,run=run { if(!stuck(e,e.recipient)) { reveal(e);message=null;fresh="";moving=Moving(e.id) } }))
                }
                // Until this person volunteers, that is the main button of a quest for anyone.
                val main=!scene.volunteers(e) || me in e.volunteers(me)
                if(scene.completes(e))add(CardAction(t("Wykonaj","Mark done"),idle,main=main,side=!main,run=run { act("complete",e) }))
                if(own)add(CardAction(t("Anuluj zadanie","Cancel quest"),idle){ask("cancel",t("Anuluj zadanie","Cancel quest"))})
                if(can(if(e.row.value("creator")==me)"failOwn" else "failAll"))add(CardAction(t("Porażka","Fail"),idle){ask("fail",t("Porażka","Fail"))})
            }
            if(quest && scene.undoable(e))add(CardAction(t("Cofnij","Undo"),main=true,run=run { undo(e) }))
            if(!quest && !e.closed && readable) {
                val primary=e.primaryAction(me,keeper,scene.retry)
                if(e.state=="review" && (primary!=null || keeper))
                    add(CardAction(t("Sprzeciw","Contest"),idle,side=true){ask("contest",t("Sprzeciw","Contest"))})
                if(e.canRequest(me))add(CardAction(if(reward && e.starts()!="me")t("Poproś o realizację","Request redemption") else t("Poproś o rozpoczęcie","Ask to start"),
                    idle,side=true,run=run { act("request",e) }))
                if(primary!=null)add(CardAction(primary.label(pl),idle,main=true){settle(e,primary)})
                if(reward && e.state=="running" && (own || keeper || e.recipient==me))add(CardAction(t("Zakończ nagrodę","End reward"),idle){ask("finish",t("Zakończ nagrodę","End reward"))})
                if(!reward && (own || keeper)) {
                    if(e.cfg.optInt("minutes")>0)add(CardAction(t("Skróć","Shorten"),idle){shortening=e;opened=""})
                    add(CardAction(t("Anuluj karę","Cancel penalty"),idle){ask("cancel",t("Anuluj karę","Cancel penalty"))})
                }
            }
            val remove=when(e.kind) {
                "quest" -> can(if(e.row.value("creator")==me)"deleteOwn" else "deleteAll")
                "reward" -> can(if(own)"removeReward" else "removeAnyReward")
                else -> own || keeper
            }
            if(remove)add(CardAction(t("Usuń","Delete"),idle,danger=true){ask("remove",t("Usuń","Delete"))})
        }
        val source=links.source(e)
        EntrySheet(vm,h,scene,source ?: e,actions,{opened=""},if(source!=null)e else null,
            if(source==null && scene.volunteers(e))({ volunteer(e) }) else null){opened=it.id}
    }

    if(draft!=null) {
        EntryEditor(vm,g,scene,draft,entries,audience,loaded,::can,::creates,{ error=it },{ edit(draft.key.kind,it) },
            { quest,confirm -> asking=quest.handover(draft.target,links,draft.check(quest,me,audience).personal,confirm) },::saved)
        return
    }
    Column(Modifier.fillMaxSize()) {
        if(error!="") Text(error,full.padding(horizontal=16.dp,vertical=4.dp).clickable(onClickLabel=t("Zamknij i odśwież","Dismiss and refresh")){error="";refresh++},color=colors.error,fontSize=13.sp)
        if(unsynced && !vm.offline) TextButton(onClick={refresh++}) { Text(t("Nie udało się odświeżyć · Ponów","Refresh failed · Retry"),fontSize=13.sp) }
        SavedEditsRow(savedEdits.filter { it.failed },pl,entryKinds.none(::sending) && !vm.busy,{ item ->
            if(item.entry.isBlank())creates(item.kind) else entries.any { it.id==item.entry && it.clear!=null && it.giver==me }
        },{ item -> edit(item.kind,entries.find { it.id==item.entry },item) }) { item ->
            confirm=Confirmation(t("Odrzucić zapisane zmiany?","Discard the saved changes?")) { vm.discardEdit(item.job) }
        }

        // The gesture outlives the composition that started it.
        val lifting by rememberUpdatedState<(Entry)->Unit> { lift(it) }
        val dropping by rememberUpdatedState<(Entry,String?)->Unit> { quest,place -> drop(quest,place) }
        @Composable fun card(e:Entry,column:BoardColumn?,board:Boolean,modifier:Modifier=Modifier) {
            val movable=board && e.kind=="quest" && !e.closed && e.clear!=null && e.upcoming.isEmpty()
            var place by remember { mutableStateOf<LayoutCoordinates?>(null) }
            val touch=Modifier.clickable(role=Role.Button,onClickLabel=t("Pokaż szczegóły","Show details")) {
                if(moving!=null)moving=null else { message=null;fresh="";opened=e.id }
            }.semantics {
                if(movable && e.giver==me)customActions=listOf(CustomAccessibilityAction(t("Przenieś","Move")){lift(e);true})
            // Inside clickable, so letting go after a hold does not open the card.
            }.then(if(!movable)Modifier else Modifier.pointerInput(e.id) {
                var travelled=Offset.Zero
                fun entry()=current.value.find { it.id==e.id }
                detectDragGesturesAfterLongPress(onDragStart={ travelled=Offset.Zero;if(moving==null)entry()?.let(lifting) },
                    onDragEnd={
                        val at=moving?.takeIf { it.id==e.id }?.at
                        if(at!=null) { val quest=entry();if(quest!=null)dropping(quest,targets.at(at)) else moving=null }
                    },onDragCancel={ if(moving?.let { it.id==e.id && it.at!=null }==true)moving=null }) { change,by ->
                    val card=moving?.takeIf { it.id==e.id } ?: return@detectDragGesturesAfterLongPress
                    change.consume()
                    travelled+=by
                    val here=place?.takeIf { it.isAttached }
                    val board=targets.board?.takeIf { it.isAttached }
                    if(here!=null && board!=null && (card.at!=null || travelled.getDistance()>8.dp.toPx()))card.at=board.localPositionOf(here,change.position)
                }
            })
            Box(modifier.onGloballyPositioned { place=it }) {
                BoardCard(scene,e,CardLook(if(e.closed)BoardColumn.DONE else column,fresh==e.id,moving?.let { it.id==e.id && !it.carried }==true,moving?.let { it.id!=e.id || it.carried }==true),touch,
                    // Letting go after a hold on the check must not complete the quest that was just lifted.
                    {if(moving==null)act("complete",e)},{undo(e)},{settle(e,it)},{if(moving==null)volunteer(e)}) {opened=e.id}
            }
        }
        val kinds=linkedMapOf("quest" to t("Zadania","Quests"),"reward" to t("Nagrody","Rewards"),"penalty" to t("Kary","Penalties"))
        if(search) {
            SearchField(query,t("Nazwa, opis lub osoba","Title, description or person"),pl,full.padding(start=12.dp,top=6.dp,end=12.dp)){query=it}
            FlowRow(full.padding(horizontal=12.dp),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                Chips(kinds,searched){searched=if(it==searched)"" else it}
            }
            val found=remember(entries,query,searched,people,links,person,byYou,me) {
                entries.filter { (searched=="" || it.kind==searched) && (it.kind!="quest" || matchesBoard(it)) && it.matchesSearch(query,people,links) }
                    .sortedWith(compareBy<Entry>({ it.closed },{ if(it.closed)-instant(it.row.value("changed")).epochSecond else 0L }))
            }
            if(found.isEmpty())Text(t("Brak wyników","No matches"),full.padding(24.dp),color=colors.onSurfaceVariant)
            LazyColumn(contentPadding=PaddingValues(start=12.dp,top=6.dp,end=12.dp,bottom=12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                items(found,key={it.id}) { e -> if(e.closed)PastRow(scene,e){opened=e.id} else card(e,null,false) }
            }
            return@Column
        }
        val bar=rememberScrollState()
        LaunchedEffect(byYou,moving==null,section) {
            if(byYou && moving==null && section=="quest")bar.scrollTo(0)
        }
        Box(Modifier.weight(1f).fillMaxWidth().onGloballyPositioned { targets.board=it }) {
            var over by remember { mutableStateOf<String?>(null) }
            LaunchedEffect(moving) {
                over=null
                val card=moving ?: return@LaunchedEffect
                val edge=36*view.resources.displayMetrics.density
                // More people than fit: holding the card at the edge of the bar scrolls it.
                while(isActive) {
                    val at=card.at
                    // Also when the people scroll under a finger that rests.
                    over=at?.let(targets::at)
                    val width=targets.board?.takeIf { it.isAttached }?.size?.width ?: 0
                    if(at!=null && at.y<3*edge) {
                        if(at.x<edge)bar.scrollTo((bar.value-edge/6).toInt()) else if(at.x>width-edge)bar.scrollTo((bar.value+edge/6).toInt())
                    }
                    delay(16)
                }
            }
            // Only Quests shows the chosen day. A new quest from another section is for today.
            val newDay=if(section!="quest" || mode==BoardMode.ALL || day<today)today else day
            var tapped by remember { mutableStateOf<PersonTap?>(null) }
            // Measured between two releases, so it includes the time the finger stays down.
            val doubleTap=LocalViewConfiguration.current.doubleTapTimeoutMillis+100
            Column(Modifier.fillMaxSize()) {
                fun selectMember(id:String,created:Boolean=false) {
                    person=id
                    byYou=created
                    message=null
                    fresh=""
                }
                val addsQuest=creates("quest") && !sending("quest")
                // A tap filters at once. The second one takes the filter back and starts a quest for that person.
                fun tapMember(id:String) {
                    val first=tapped
                    val at=android.os.SystemClock.elapsedRealtime()
                    if(addsQuest && first!=null && first.id==id && at-first.at<=doubleTap) {
                        tapped=null
                        person=first.person
                        byYou=first.byYou
                        begin("quest",id,newDay)
                        return
                    }
                    tapped=if(id.isEmpty())null else PersonTap(id,at,person,byYou)
                    selectMember(id)
                }
                PeopleBar(scene,entries,person,moved,over,bar,targets,byYou=byYou && section=="quest",
                    showCreated=if(section=="quest")({selectMember(me,true)}) else null,
                    create=if(addsQuest)({begin("quest",it,newDay)}) else null) {
                    if(moved!=null)give(moved,it) else tapMember(it)
                }
                SectionTabs(scene,section,remember(entries,person,byYou,me){
                    entries.filter { !it.closed && matchesBoard(it) }.groupingBy { it.kind }.eachCount()
                }) {
                    if(it!="quest")byYou=false
                    vm.entryKind=it;message=null;fresh=""
                }
                when {
                    moved!=null -> Box(full.background(colors.primary).heightIn(min=52.dp).padding(horizontal=16.dp),contentAlignment=Alignment.CenterStart) {
                        Text(t("Upuść na osobę lub dzień","Drop it on a person or a day"),fontSize=15.sp,fontWeight=FontWeight.SemiBold,color=colors.onPrimary)
                    }
                    section=="quest" -> QuestStrip(scene,mode,day,::step,{pick(today)},::show)
                    else -> OutcomeStrip(scene,section,person=="",side,remember(entries,section,person){
                        val open=entries.filter { it.kind==section && !it.closed && it.regards(person) }
                        mapOf("any" to open.size,"to" to open.count { it.recipient==person },"from" to open.count { it.giver==person })
                    }) { side=it }
                }
                if(!loaded && !known && entries.isEmpty()){LinearProgressIndicator(full);return@Column}
                if(section!="quest") {
                    val list=remember(entries,section,person,side){entries.filter { it.kind==section && it.regards(person) && (person=="" || side=="any" || (if(side=="to")it.recipient else it.giver)==person) }}
                    key(section,person,side) {
                        OutcomeList(scene,section,list,fresh,Modifier.weight(1f).fillMaxWidth(),{message=null;fresh="";opened=it.id},{message=BoardMessage(it)}) { e,action ->
                            if(vm.outdated)message=BoardMessage(t("Zaktualizuj aplikację.","Update the app.")) else settle(e,action)
                        }
                    }
                    return@Column
                }
                val quests=remember(entries,person,byYou,me){entries.filter { it.kind=="quest" && matchesBoard(it) }}
                val dated=remember(quests,zone){quests.filter { it.state!="cancelled" }.groupBy { it.day(zone) }}
                val order=compareBy<Entry>({ it.row.value("deadline").takeIf(String::isNotBlank)?.let(::instant) ?: Instant.MAX },{ instant(it.row.value("created")) })
                fun ahead(date:LocalDate)=upcoming.on(date).filter { matchesBoard(it) }
                fun overdue(e:Entry)=scene.late(e) || e.closed && stay[e.id]==BoardColumn.OVERDUE
                fun pageOf(date:LocalDate):List<QuestGroup> {
                    val here=ahead(date)+dated[date].orEmpty()
                    val now=mode==BoardMode.DAY && date==today
                    val own=(if(now)here.filterNot(::overdue) else here).sortedWith(order)
                    val name=when(date) { today -> t("Dzisiaj","Today");today.plusDays(1) -> t("Jutro","Tomorrow");today.minusDays(1) -> t("Wczoraj","Yesterday")
                        else -> date.format(DateTimeFormatter.ofPattern("EEEE",locale)).replaceFirstChar { it.titlecase(locale) } }
                    val main=QuestGroup(name,own,date.format(DateTimeFormatter.ofPattern("d MMMM",locale)),column=BoardColumn.TODAY)
                    if(!now)return listOf(main)
                    val late=quests.filter(::overdue).sortedWith(order)
                    val undated=dated[null].orEmpty().sortedWith(order)
                    return listOfNotNull(QuestGroup(t("Zaległe","Overdue"),late,late=true).takeIf { late.isNotEmpty() },main,
                        QuestGroup(t("Bez terminu","No deadline"),undated).takeIf { undated.isNotEmpty() })
                }
                val open:(Entry)->Unit={opened=it.id}
                val draw:@Composable (Entry,BoardColumn?,Modifier)->Unit={ e,column,modifier -> card(e,column,true,modifier) }
                @Composable fun days(modifier:Modifier)=DayPager(day,moving==null,modifier,::pick) { date ->
                    QuestList(scene,pageOf(date),t("Nic na ten dzień","Nothing for this day"),emptyList(),open,draw)
                }
                when(mode) {
                    BoardMode.DAY -> days(Modifier.weight(1f).fillMaxWidth())
                    BoardMode.MONTH -> UnderCalendar({
                        val counts:(LocalDate)->DayCount? = { date ->
                            (dated[date].orEmpty()+ahead(date)).takeIf { it.isNotEmpty() }?.let { items ->
                                DayCount(items.count { it.completed },items.count { !it.completed && (it.closed || scene.late(it)) },items.size)
                            }
                        }
                        MonthCalendar(scene,day,::selectedDay,counts,targets,over,moved!=null,Modifier.padding(start=8.dp,top=6.dp,end=8.dp),::pick)
                    }){days(Modifier.weight(1f).fillMaxWidth())}
                    BoardMode.ALL -> {
                        // Later days would repeat the same quest endlessly, so only the next ones are here.
                        val placed=(quests.filter { !it.closed || it.id in stay }+ahead(today)+ahead(today.plusDays(1))).groupBy(::columnOf)
                        QuestList(scene,BoardColumn.values().mapNotNull { column -> placed[column]?.let {
                            QuestGroup(column.label(pl),it.sortedWith(order),late=column==BoardColumn.OVERDUE,column=column.takeIf { it==BoardColumn.TODAY || it==BoardColumn.TOMORROW })
                        } },t("Brak zadań","No quests"),quests.filter { it.closed && it.id !in stay },open,draw)
                    }
                }
            }
            if(moved==null && creates(section)) {
                val nobody=section!="quest" && (person=="" || person==me)
                val label=when {
                    nobody -> t("Najpierw wybierz osobę","Pick a person first")
                    section=="quest" -> t("Nowe zadanie: ","New quest for ")+(if(person=="")t("dowolny","anyone") else scene.you(person))
                    section=="reward" -> t("Nowa nagroda: ","New reward for ")+scene.you(person)
                    else -> t("Nowa kara: ","New penalty for ")+scene.you(person)
                }
                val shape=RoundedCornerShape(18.dp)
                Box(Modifier.align(Alignment.BottomEnd).padding(16.dp).shadow(6.dp,shape).size(56.dp).background(if(nobody)boardColors().high else sectionInk(section),shape)
                    .clickable(enabled=!sending(section),role=Role.Button) {
                        if(nobody)message=BoardMessage(if(person=="")t("Wybierz osobę na górze.","Pick a person at the top.")
                            else t("Nie możesz przyznać tego sobie. Wybierz kogoś innego.","You cannot give this to yourself. Pick someone else."))
                        else begin(section,person,newDay)
                    }.semantics { contentDescription=label },contentAlignment=Alignment.Center){Glyph("plus",26,if(nobody)colors.onSurfaceVariant else colors.surface,true)}
            }
            if(moved!=null) {
                MovePanel(scene,moved,over,targets,Modifier.align(Alignment.BottomCenter),{place(moved,it)}){moving=null}
                moving?.takeIf { it.carried }?.let { card -> key(card) { CarriedCard(scene,moved){card.at} } }
            } else message?.let { BoardToast(it,pl,Modifier.align(Alignment.BottomCenter).padding(end=if(creates(section))64.dp else 0.dp)){message=null;fresh=""} }
        }
    }
}

internal class QuestGroup(val name:String,val items:List<Entry>,val note:String="",val late:Boolean=false,val column:BoardColumn?=null)

// Days as pages. A swipe chooses a day, and a day chosen elsewhere moves the pages.
@Composable
private fun DayPager(day:LocalDate,swipe:Boolean,modifier:Modifier,choose:(LocalDate)->Unit,content:@Composable (LocalDate)->Unit) {
    val first=remember { LocalDate.of(2000,1,1).toEpochDay() }
    val place=(day.toEpochDay()-first).toInt()
    val pager=rememberPagerState(place){40000}
    val current by rememberUpdatedState(place)
    val pick by rememberUpdatedState(choose)
    val dragged by pager.interactionSource.collectIsDraggedAsState()
    // Only a finger changes the day. An interrupted animation can settle on a page that nobody chose.
    var byHand by remember { mutableStateOf(false) }
    LaunchedEffect(dragged){if(dragged)byHand=true}
    LaunchedEffect(place) {
        // A day chosen elsewhere wins over a swipe that is still settling.
        if(pager.currentPage!=place && !dragged)byHand=false
        if(pager.currentPage!=place) { if(abs(pager.currentPage-place)==1)pager.animateScrollToPage(place) else pager.scrollToPage(place) }
    }
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.drop(1).collect { if(byHand) { byHand=false;if(it!=current)pick(LocalDate.ofEpochDay(first+it)) } }
    }
    HorizontalPager(pager,modifier,userScrollEnabled=swipe,verticalAlignment=Alignment.Top) { content(LocalDate.ofEpochDay(first+it)) }
}

// The calendar leaves the screen while the quests under it scroll.
@Composable
internal fun UnderCalendar(calendar:@Composable ()->Unit,list:@Composable ColumnScope.()->Unit) {
    var height by remember { mutableIntStateOf(0) }
    var shift by remember { mutableFloatStateOf(0f) }
    val scroll=remember { object:NestedScrollConnection {
        fun move(by:Float):Offset {
            val top=-height.toFloat()
            val before=shift.coerceIn(top,0f)
            shift=(before+by).coerceIn(top,0f)
            return Offset(0f,shift-before)
        }
        override fun onPreScroll(available:Offset,source:NestedScrollSource)=if(available.y<0)move(available.y) else Offset.Zero
        override fun onPostScroll(consumed:Offset,available:Offset,source:NestedScrollSource)=if(available.y>0)move(available.y) else Offset.Zero
    } }
    val calendarScroll=rememberScrollableState { scroll.move(it).y }
    Column(Modifier.fillMaxSize().nestedScroll(scroll)) {
        Box(Modifier.scrollable(calendarScroll,Orientation.Vertical).clipToBounds().layout { measurable,limits ->
            val content=measurable.measure(limits)
            height=content.height
            val shown=(content.height+shift.roundToInt()).coerceAtLeast(0)
            layout(content.width,shown){content.place(0,shown-content.height)}
        }){calendar()}
        list()
    }
}

// Quests in groups. "past" adds the archive of closed ones underneath.
@Composable
private fun QuestList(scene:BoardScene,groups:List<QuestGroup>,empty:String,past:List<Entry>,open:(Entry)->Unit,card:@Composable (Entry,BoardColumn?,Modifier)->Unit) {
    val c=MaterialTheme.colorScheme
    val pl=scene.pl
    var showPast by rememberSaveable { mutableStateOf(false) }
    var outcome by rememberSaveable { mutableStateOf("") }
    val months=remember(past,outcome,showPast){if(!showPast)emptyList() else archiveMonths(past.filter { outcome=="" || stateLabel(it,false)==outcome },scene.zone)}
    LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(start=12.dp,top=4.dp,end=12.dp,bottom=96.dp),verticalArrangement=Arrangement.spacedBy(7.dp)) {
        if(groups.all { it.items.isEmpty() } && groups.none { it.name.isNotEmpty() })item("empty") {
            Text(empty,Modifier.fillMaxWidth().padding(vertical=28.dp),color=c.onSurfaceVariant,fontSize=15.sp,textAlign=TextAlign.Center)
        }
        for(group in groups) {
            item("group-"+group.name) {
                Row(Modifier.fillMaxWidth().padding(start=4.dp,top=6.dp,end=4.dp).semantics(mergeDescendants=true) { heading() },horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    Text(group.name,Modifier.alignByBaseline(),fontSize=16.sp,lineHeight=22.sp,fontWeight=FontWeight.Bold,color=if(group.late)c.error else c.onSurface)
                    Text(group.note,Modifier.weight(1f).alignByBaseline(),fontSize=13.sp,color=c.onSurfaceVariant,maxLines=1,overflow=TextOverflow.Ellipsis)
                    if(group.items.isNotEmpty())Text(group.items.size.toString(),Modifier.alignByBaseline(),fontSize=14.sp,fontWeight=FontWeight.Bold,color=if(group.late)c.error else c.onSurface)
                }
            }
            if(group.items.isEmpty())item("empty-"+group.name) { Text(empty,Modifier.padding(horizontal=4.dp,vertical=4.dp),fontSize=15.sp,color=c.onSurfaceVariant) }
            items(group.items,key={it.id}) { e -> card(e,group.column,Modifier.animateItem()) }
        }
        if(past.isNotEmpty()) {
            item("past") {
                Row(Modifier.fillMaxWidth().heightIn(min=48.dp).clip(RoundedCornerShape(12.dp)).clickable(role=Role.Button){showPast=!showPast}.padding(horizontal=4.dp),verticalAlignment=Alignment.CenterVertically) {
                    Text((if(pl)"Gotowe" else "Done")+" ("+past.size+")",Modifier.weight(1f),fontSize=14.sp,fontWeight=FontWeight.SemiBold,color=c.onSurfaceVariant)
                    Glyph(if(showPast)"up" else "down",16,c.onSurfaceVariant)
                }
            }
            if(showPast)item("states") {
                Box {
                    var choose by remember { mutableStateOf(false) }
                    val counts=remember(past){past.groupBy { stateLabel(it,false) }}
                    TextButton(onClick={choose=true}) {
                        Text(counts[outcome]?.first()?.let { stateLabel(it,pl) } ?: if(pl)"Wszystkie stany" else "All statuses",fontSize=13.sp)
                        Glyph("down",15)
                    }
                    DropdownMenu(choose,{choose=false}) {
                        DropdownMenuItem(text={Text(if(pl)"Wszystkie stany" else "All statuses")},trailingIcon={if(outcome=="")Glyph("check")},onClick={outcome="";choose=false})
                        for((code,items) in counts)DropdownMenuItem(text={Text(stateLabel(items[0],pl)+" · "+items.size)},
                            trailingIcon={if(outcome==code)Glyph("check")},onClick={outcome=code;choose=false})
                    }
                }
            }
            for(month in months) {
                item("month-${month.month}"){Text(month.label(pl),Modifier.padding(start=4.dp,top=8.dp),fontSize=13.sp,color=c.onSurfaceVariant)}
                items(month.items,key={it.id}) { e -> PastRow(scene,e){open(e)} }
            }
        }
    }
}
