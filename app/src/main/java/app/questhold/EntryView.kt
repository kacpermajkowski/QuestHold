package app.questhold

import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.lifecycle.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import java.time.*
import java.util.UUID

// The last tap on a person and the person chosen before it.
private class PersonTap(val id:String,val at:Long,val person:String,val picked:Boolean)

// The board of a Hold: its quests by day. The people bar chooses whose quests it shows.
@Composable
fun EntryView(vm:AccountModel,g:JSONObject,pl:Boolean,search:Boolean,closeSearch:()->Unit,onEditing:(Boolean)->Unit) {
    fun t(p:String,e:String)=if(pl)p else e
    val ctx=LocalContext.current
    val view=LocalView.current
    val lifecycle=(ctx as MainActivity).lifecycle
    val colors=MaterialTheme.colorScheme
    val me=vm.groups.value("me")
    val h=g.value("id")
    // The server takes the Keeper's changes at any time. The board offers them in Host mode.
    val keeper=g.keptBy(me)
    val host=g.hosting(me)
    // Whose quests are on the board. Empty for everyone.
    var person by rememberSaveable { mutableStateOf(me) }
    val prefs=remember { ctx.getSharedPreferences("board",0) }
    // Opens on the list or the calendar, whichever was used last.
    var tab by rememberSaveable { mutableStateOf(if(prefs.getString("view","")==BoardTab.CALENDAR.name)BoardTab.CALENDAR else BoardTab.QUESTS) }
    val byYou=tab==BoardTab.GIVEN
    // Given cannot show everyone. It shows yours instead, and Everyone comes back in the other tabs.
    val chosen=if(byYou && person=="")me else person
    // Whether the person was chosen in this tab.
    var picked by rememberSaveable(tab) { mutableStateOf(false) }
    fun matchesBoard(e:Entry)=e.inQuestFilter(chosen,me,byYou)
    fun can(key:String)=!vm.outdated && g.getJSONObject("rights").optInt(key,-1)>=0
    val audience=remember(g){EntryAudience(g)}
    val people=audience.people
    val full=Modifier.fillMaxWidth()
    val start=remember { vm.shown(h)?.entries }
    var fetched by remember { mutableStateOf(start.orEmpty()) }
    val changes=vm.changes.filter { it.hold==h && it.kind=="game" }
    val stored=remember(fetched,changes,me,keeper) { fetched.with(changes,me,keeper) }
    val entries=remember(stored) { stored.filterNot { it.removed } }
    val zone=ZoneId.systemDefault()
    // Later days of repeating quests, which the server has not created yet.
    val upcoming=remember(stored,zone) { Upcoming(stored,zone) }
    // True after the server answers. Older saved entries can already be on screen.
    var loaded by remember { mutableStateOf(false) }
    var known by remember { mutableStateOf(start!=null) }
    var now by remember { mutableStateOf(Instant.now()) }
    LaunchedEffect(Unit) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { while(isActive) { now=Instant.now();delay(60000) } }
    }
    // A change made between two ticks must not look like it lies in the future.
    val clock=remember(now,entries){maxOf(now,Instant.now())}
    val scene=remember(pl,me,host,audience,clock,zone,vm.waitingEntries) {
        BoardScene(pl,me,host,people,audience.roles,clock,zone,vm.waitingEntries)
    }
    val today=scene.today
    val draft=vm.drafts.current(me,h)
    fun sending()=vm.drafts[DraftKey(me,h)]?.submitting==true
    fun edit(item:Entry?=null,saved:SavedEdit?=null){
        if(sending())return
        // An edit put away earlier continues where it was left.
        val kept=vm.drafts.kept(me,h).find { if(saved!=null)it.job==saved.job else item!=null && it.job.isEmpty() && it.entry==item.id }
        if(kept!=null)vm.resumeDraft(kept) else vm.drafts.open(EntryDraft(DraftKey(me,h),item,saved))
    }
    val savedEdits=vm.savedEdits.filter { it.hold==h }
    var dayNumber by rememberSaveable { mutableLongStateOf(today.toEpochDay()) }
    fun selectedDay()=LocalDate.ofEpochDay(dayNumber)
    val day=selectedDay()
    // Closed quests keep their place until the view changes.
    val stay=remember(tab,dayNumber,chosen,search){mutableStateMapOf<String,BoardColumn>()}
    var query by remember(search){mutableStateOf("")}
    var opened by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var unsynced by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<Confirmation?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    var rounds by remember { mutableIntStateOf(0) }
    var message by remember { mutableStateOf<BoardMessage?>(null) }
    var fresh by remember { mutableStateOf("") }
    var asking by remember { mutableStateOf<Handover?>(null) }
    val drag = remember { BoardDrag() }
    val targets = drag.targets
    val moved = drag.moving?.let { card -> upcoming.find(card.id)?.takeIf { !it.closed && scene.edits(it) } }
    LaunchedEffect(moved == null) { if (moved == null) drag.clear() }
    if(moved!=null)PauseGuides()
    // People who need longer to read or reach a button get more time.
    val reading=LocalAccessibilityManager.current?.calculateRecommendedTimeoutMillis(7000,containsText=true,containsControls=true) ?: 7000
    LaunchedEffect(message) {
        if(message!=null) { delay(reading);message=null;fresh="" }
    }
    // The server took the change back, so there is nothing left to undo.
    LaunchedEffect(vm.refusal) { vm.refusal?.let { if(it.hold==h && it.kind=="game") { message=null;fresh="" } } }
    fun creates()=can("quest")
    fun pick(date:LocalDate){dayNumber=date.toEpochDay()}
    fun step(by:Int) {
        val next=selectedDay().withDayOfMonth(1).plusMonths(by.toLong())
        pick(if(YearMonth.from(next)==YearMonth.from(today))today else next)
    }
    fun show(next:BoardTab) {
        tab=next
        if(next==BoardTab.QUESTS || next==BoardTab.CALENDAR)prefs.edit().putString("view",next.name).apply()
        message=null;fresh=""
    }
    // The tab and the person give way to a quest that they would hide.
    fun reveal(e:Entry) {
        if(search)closeSearch()
        if(tab==BoardTab.ARCHIVE && !e.closed)tab=BoardTab.QUESTS
        // Quests closed on an earlier day are only in the calendar and the archive.
        val past=e.closed && e.id !in stay && (e.state=="cancelled" || e.day(zone)!=today)
        if(!matchesBoard(e) || byYou && past) {
            if(!past && e.inQuestFilter(me,me,true) && (byYou || e.recipient!=me)) { tab=BoardTab.GIVEN;if(person!="")person=me }
            else {
                if(past && tab!=BoardTab.CALENDAR)tab=BoardTab.ARCHIVE else if(tab==BoardTab.GIVEN)tab=BoardTab.QUESTS
                if(!e.inQuestFilter(person,me,false))person=if(e.recipient.isBlank() || e.recipient==me)me else ""
            }
        }
        if(tab==BoardTab.CALENDAR) { val date=e.day(zone);if(date==null)tab=BoardTab.QUESTS else pick(date) }
    }
    fun latest()=fetched.with(vm.changes.filter { it.hold==h && it.kind=="game" },me,keeper).filterNot { it.removed }
    fun act(op:String,item:Entry,args:JSONObject=JSONObject()) {
        error="";message=null;fresh=""
        // An upcoming day becomes a quest of its own with the first thing that happens to it.
        val id=if(item.upcoming.isEmpty())item.id else UUID.randomUUID().toString()
        args.nameDay(item)
        if(op=="complete" && !item.closed)stay[id]=scene.boardColumn(item,stay)
        vm.change(LocalChange(h,"game",op,id,args,title=item.title),{game(op,id,args,item.title).getString("job")})
    }
    fun volunteer(item:Entry)=act("take",item,JSONObject().put("on",me !in item.volunteers(me)))
    fun undo(item:Entry) {
        fun run() {
            val away=tab==BoardTab.ARCHIVE && item.id !in stay
            act("undo",item)
            if(away)message=BoardMessage(t("Wróciło na tablicę","Back on the board"))
        }
        val effect=item.undoEffect(Instant.now(),pl)
        if(effect=="")run()
        else confirm=Confirmation(t("Cofnij wykonanie","Undo completion")+" · "+item.title+"?",effect) { run() }
    }
    // The latest state of an entry. Buttons in a message can outlive the list they were made from.
    val current=rememberUpdatedState(entries)
    val series=rememberUpdatedState(stored)
    val days=rememberUpdatedState(upcoming)
    // "scope" takes back a form that made a quest repeat.
    fun changed(before:Entry,text:String,scope:Boolean=false):BoardMessage {
        val id=before.id
        val old=EntryDraft(DraftKey(me,h),before)
        val command=old.command(zone.id)
        if(scope)command.args.put("scope","future")
        return BoardMessage(text) { current.value.find { it.id==id && !it.closed }?.let { vm.revise(it,command);fresh="" } }
    }
    // A change of a repeating quest can reach many days, so taking it back brings all of them back. "all" is the list before it.
    fun changedSeries(before:Entry,id:String,text:String,all:List<Entry>):BoardMessage {
        val family=all.filter { it.root==before.root }
        return BoardMessage(text) { current.value.find { it.id==id && !it.closed }?.let { vm.restore(h,id,before.title,family);fresh="" } }
    }
    fun rowId(quest:Entry)=if(quest.upcoming.isEmpty())quest.id else UUID.randomUUID().toString()
    fun revise(quest:Entry,command:EntryCommand,text:String,id:String=quest.id,follow:()->Unit) {
        val undo=if(quest.steady)changedSeries(quest,id,text,series.value) else changed(quest,text)
        vm.revise(quest,command,id)
        fresh=id
        message=undo
        follow()
    }
    // A change of another day may have changed this one too.
    fun seriesChanging(e:Entry)=changes.any { change ->
        if(change.command=="restore")change.before.firstOrNull()?.root==e.root
        else change.command=="edit" && change.id!=e.id && change.args.value("scope").isNotEmpty() && stored.find { it.id==change.id }?.root==e.root }
    // Two edits would conflict while the first still waits for its answer.
    fun busy(e:Entry)=!scene.idle(e) || changes.any { it.id==e.id && it.command in setOf("new","edit") && it.sending } || seriesChanging(e)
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
        drag.clear()
        if(quest.recipient==person || stuck(quest,person))return
        val draft=quest.handedTo(person,me)
        draft.check(quest,audience).moveProblem()?.let { return refuse(it) }
        fun go(span:Span)=revise(quest,draft.command(zone.id).also { if(quest.steady)it.about(quest,span) },when(person) {
            "" -> t("Teraz może to zrobić ktokolwiek","Anyone can do it now")
            me -> t("Zadanie jest Twoje","Given to you")
            else -> t("Przekazano: ","Given to ")+scene.name(person)
        },rowId(quest)) {}
        val later=if(quest.steady && upcoming.goesOn(quest))(upcoming.lead(quest) ?: quest).recipient else null
        if(later!=null || quest.repeats && !quest.steady || quest.recipient.isNotEmpty() || quest.volunteers(me).isNotEmpty())asking=Handover(quest,person,later,::go)
        else go(Span.ONE)
    }
    fun place(quest:Entry,day:LocalDate?) {
        drag.clear()
        val before=scene.due(quest)
        // A quest missed earlier today can still get the rest of the day.
        if(before==day && !(day==today && scene.late(quest)) || stuck(quest,quest.recipient))return
        val draft=quest.movedTo(day,me,Instant.now(),zone)
        // The person stays, so a problem with them is not about this move.
        draft.check(quest,audience).moveProblem()?.let { return refuse(if(it==MoveProblem.ROLE)MoveProblem.OTHER else it) }
        val name=day?.let { dayLabel(it,today,pl) }
        val id=rowId(quest)
        fun go(command:EntryCommand)=revise(quest,command,if(name==null)t("Bez terminu","No deadline now") else t("Przeniesiono: ","Moved to ")+if(day<=today.plusDays(1))name.lowercase() else name,id) {
            if(tab==BoardTab.CALENDAR) { if(day!=null)pick(day) else tab=BoardTab.QUESTS }
        }
        val alone=draft.command(zone.id)
        if(!quest.steady)return go(alone)
        alone.about(quest,Span.ONE)
        if(day==null || before==day || !upcoming.goesOn(quest))return go(alone)
        val lead=upcoming.lead(quest)
        val later=quest.movedLater(day,lead,me,Instant.now(),zone)
        val onward=later.draft.command(zone.id).about(quest,Span.FUTURE,later.start)
        // The dates each choice leads to, from the earlier of the old and the new day.
        fun dates(command:EntryCommand):String {
            val from=listOf(quest.row.value("deadline"),command.args.value("deadline")).filter { it.isNotBlank() }.minOf { instant(it) }
            val after=stored.with(listOf(LocalChange(h,"game","edit",id,command.args,command.clear)),me,keeper)
            return Upcoming(after,zone).dates(quest.root,from).joinToString(" · ",postfix="…") { val at=it.atZone(zone).toLocalDateTime()
                shortDay(at.toLocalDate(),today,pl)+if(quest.cfg.value("unit")=="hour")", "+clockText(at) else "" }
        }
        val others=if(lead==null || lead.recipient==quest.recipient)"" else "\n"+when(quest.recipient) {
            "" -> t("Wszystkie będą dla kogokolwiek","All of them will be open to anyone")
            me -> t("Wszystkie będą Twoje","All of them will be yours")
            else -> t("Wszystkie dostanie ","All of them go to ")+scene.name(quest.recipient)
        }
        confirm=Confirmation(t("Przenieś","Move")+" · "+quest.title+"?",t("To zadanie się powtarza. Najbliższe terminy:","This quest repeats. The next dates:"),
            choices=listOf(Choice(Span.ONE.label(pl),dates(alone),false) { go(alone) },Choice(Span.FUTURE.label(pl),dates(onward)+others,false) { go(onward) })) {}
    }
    fun drop(quest:Entry,target:String?) = when {
        target==null || target.startsWith(DropTargets.MONTH) -> drag.clear()
        target.startsWith("p:") -> give(quest,target.drop(2))
        target=="dn" -> place(quest,null)
        else -> place(quest,today.plusDays(target.drop(1).toLong()))
    }
    fun lift(e:Entry) {
        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        message=null;fresh="";opened=""
        if(!scene.edits(e))message=BoardMessage(if(keeper)t("Włącz tryb Gospodarza, aby przenieść to zadanie","Turn on Host mode to move this quest") else t("Tylko ${scene.name(e.giver)} może przenieść to zadanie","Only ${scene.name(e.giver)} can move this quest"))
        else if(!stuck(e,e.recipient))drag.lift(e.id)
    }
    fun begin(person:String,day:LocalDate,name:String="") {
        if(sending())return
        message=null;fresh=""
        val next=EntryDraft(DraftKey(me,h),null)
        next.preset {
            if(can("target"))target=person
            deadline=defaultDue(day,LocalDateTime.now(zone)).atZone(zone).toInstant().toString()
        }
        // Typed by hand, so leaving the form asks about it.
        if(name.isNotBlank())next.title=name
        vm.drafts.open(next)
    }
    fun saved(id:String,draft:EntryDraft,before:Entry?) {
        fresh=id
        val text=t("Zapisano: ","Saved: ")+draft.title
        val all=vm.changes.filter { it.hold==h && it.kind=="game" }
        message=if(before?.repeats==true)changedSeries(before,id,text,fetched.with(all-setOfNotNull(all.findLast { it.id==id }),me,keeper))
            else if(before!=null)changed(before,text,true)
            else BoardMessage(t("Dodano: ","Added: ")+draft.title,if(!can("deleteOwn"))null else ({ current.value.find { it.id==id }?.let { act("remove",it) } }))
        latest().find { it.id==id }?.let(::reveal)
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
                    vm.fetch(h,"game",{ vm.quests(this,previous) }) { fetched=it }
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
    LaunchedEffect(loaded,entries) { if(loaded)vm.limitDrafts(h,stored.filter { keeper || it.giver==me }.flatMap { listOf(it.id,it.root) }.toSet()) }
    // A form that comes back was refused, so its message no longer holds.
    LaunchedEffect(draft){onEditing(draft!=null);if(draft!=null)message=null}
    val away=tab==BoardTab.CALENDAR && day!=today
    BackHandler(enabled=draft==null && (drag.moving!=null || search || away || person!=me || tab==BoardTab.GIVEN || tab==BoardTab.ARCHIVE)) {
        when {
            drag.moving!=null -> drag.clear()
            search -> closeSearch()
            away -> pick(today)
            tab==BoardTab.GIVEN || tab==BoardTab.ARCHIVE -> tab=BoardTab.QUESTS
            else -> person=me
        }
        error=""
    }
    // A notification or a chat event opens its entry on top of the right column, or of the current one when no column has it.
    val target=vm.entryTarget?.takeIf { it.hold==h }
    LaunchedEffect(target,loaded) {
        if(target==null || !loaded)return@LaunchedEffect
        drag.clear()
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
    suspend fun reload() {
        val seen=rounds
        refresh++
        vm.reload()
        snapshotFlow { rounds }.first { it!=seen }
    }
    // Someone who left the Hold can no longer be chosen.
    LaunchedEffect(people){if(person!="" && person !in people)person=me}
    // The board that was left on Today opens on the new day.
    var lastToday by rememberSaveable { mutableLongStateOf(today.toEpochDay()) }
    LaunchedEffect(today) { if(dayNumber==lastToday)dayNumber=today.toEpochDay();lastToday=today.toEpochDay() }
    ConfirmDialog(confirm,pl){confirm=null}
    asking?.let { ask -> HandoverDialog(scene,ask){asking=null} }
    upcoming.find(opened)?.let { e ->
        fun ask(op:String,title:String){confirm=Confirmation("$title · "+e.title+"?",e.effect(op,pl)) { opened="";act(op,e) }}
        fun run(block:()->Unit)={ opened="";block() }
        val idle=scene.idle(e)
        val own=scene.edits(e)
        val readable=e.clear!=null
        val editing=changes.any { it.id==e.id && it.command in setOf("new","edit") } || seriesChanging(e)
        val actions=buildList {
            fun change() {
                add(CardAction(if(editing)t("Zapisywanie…","Saving…") else t("Edytuj","Edit"),!editing && !vm.outdated,side=true,run=run { edit(e) }))
                add(CardAction(t("Przenieś","Move"),!editing && !busy(e) && !vm.outdated,side=true,run=run { if(!stuck(e,e.recipient)) { reveal(e);message=null;fresh="";drag.lift(e.id) } }))
            }
            if(e.upcoming.isNotEmpty()) {
                if(own && readable)change()
                if(scene.completes(e))add(CardAction(t("Wykonaj","Mark done"),idle,main=true,run=run { act("complete",e) }))
                if(own && scene.completes(e))add(CardAction(t("Pomiń ten dzień","Skip this day"),idle) {
                    confirm=Confirmation(t("Pomiń ten dzień","Skip this day")+" · "+e.title+"?",
                        t("Zadanie nie pojawi się tego dnia. Pozostałe dni zostają.","The quest will not appear on this day. The other days stay.")) { opened="";act("cancel",e) }
                })
            } else if(!e.closed) {
                if(own && readable)change()
                // Until this person volunteers, that is the main button of a quest for anyone.
                val main=!scene.volunteers(e) || me in e.volunteers(me)
                if(scene.completes(e))add(CardAction(t("Wykonaj","Mark done"),idle,main=main,side=!main,run=run { act("complete",e) }))
                if(own)add(CardAction(t("Anuluj zadanie","Cancel quest"),idle){ask("cancel",t("Anuluj zadanie","Cancel quest"))})
                if(can(if(e.row.value("creator")==me)"failOwn" else "failAll"))add(CardAction(t("Porażka","Fail"),idle){ask("fail",t("Porażka","Fail"))})
            }
            if(scene.undoable(e))add(CardAction(t("Cofnij","Undo"),main=true,run=run { undo(e) }))
            if(can(if(e.row.value("creator")==me)"deleteOwn" else "deleteAll"))add(CardAction(t("Usuń","Delete"),idle,danger=true) {
                if(!e.repeats)ask("remove",t("Usuń","Delete"))
                else confirm=Confirmation(t("Usuń","Delete")+" · "+e.title+"?",t("To zadanie się powtarza. Zniknie wszystkim, a zdarzenia na czacie pozostaną.","This quest repeats. It disappears for everyone, and chat events remain."),
                    choices=Span.values().map { span -> Choice(span.label(pl),span.effect(e,pl)) { opened="";act("remove",e,JSONObject().put("scope",span.key)) } }) {}
            })
        }
        EntrySheet(scene,e,actions,{opened=""},if(scene.volunteers(e))({ volunteer(e) }) else null)
    }

    if(draft!=null) {
        EntryEditor(vm,g,scene,draft,upcoming.find(draft.entryId),audience,loaded,::can,{ error=it },{ edit(it) },
            { quest,confirm -> asking=Handover(quest,draft.target){confirm()} },::saved)
        return
    }
    Column(Modifier.fillMaxSize()) {
        if(error!="") Text(error,full.padding(horizontal=16.dp,vertical=4.dp).clickable(onClickLabel=t("Zamknij i odśwież","Dismiss and refresh")){error="";refresh++},color=colors.error,fontSize=13.sp)
        if(unsynced && !vm.offline) Action(t("Nie udało się odświeżyć · Ponów","Refresh failed · Retry"),"refresh",weight=Weight.PLAIN,modifier=Modifier.padding(horizontal=4.dp)){refresh++}
        SavedEditsRow(savedEdits.filter { it.failed },pl,!sending() && !vm.busy,{ item ->
            if(item.entry.isBlank())creates() else upcoming.find(item.entry)?.let { it.clear!=null && scene.edits(it) }==true
        },{ item -> edit(upcoming.find(item.entry),item) }) { item ->
            confirm=Confirmation(t("Odrzucić zapisane zmiany?","Discard the saved changes?")) { vm.discardEdit(item.job) }
        }
        KeptDraftsRow(vm.drafts.kept(me,h),pl,{ !sending() && !vm.outdated && if(it.entry.isBlank())creates() else upcoming.find(it.entry)?.let(scene::edits)!=false },vm::resumeDraft) { item ->
            confirm=Confirmation(t("Odrzucić szkic?","Discard the draft?"),item.title,t("Odrzuć","Discard")) { vm.discardDraft(item) }
        }

        // The gesture outlives the composition that started it.
        val lifting by rememberUpdatedState<(Entry)->Unit> { lift(it) }
        val dropping by rememberUpdatedState<(Entry,String?)->Unit> { quest,place -> drop(quest,place) }
        @Composable fun card(e:Entry,day:LocalDate?,board:Boolean,modifier:Modifier=Modifier) {
            val movable=board && !e.closed && e.clear!=null
            var place by remember { mutableStateOf<LayoutCoordinates?>(null) }
            val touch=Modifier.clickable(role=Role.Button,onClickLabel=t("Pokaż szczegóły","Show details")) {
                if(drag.moving!=null)drag.clear() else { message=null;fresh="";opened=e.id }
            }.semantics {
                if(movable && scene.edits(e))customActions=listOf(CustomAccessibilityAction(t("Przenieś","Move")){lift(e);true})
            // Inside clickable, so letting go after a hold does not open the card.
            }.then(if (!movable) Modifier else Modifier.dragQuest(
                e.id, drag, { place }, { days.value.find(e.id) },
                lift = { lifting(it) },
                drop = { quest, target -> dropping(quest, target) },
            ))
            Box(modifier.guide(Tip.MOVE,tab==BoardTab.QUESTS && movable && scene.edits(e)).onGloballyPositioned { place=it }) {
                BoardCard(scene,e,CardLook(day,fresh==e.id,drag.moving?.let { it.id==e.id && !it.carried }==true,drag.moving?.let { it.id!=e.id || it.carried }==true),touch,
                    // Letting go after a hold on the check must not complete the quest that was just lifted.
                    {if(drag.moving==null)act("complete",e)},{undo(e)}) {if(drag.moving==null)volunteer(e)}
            }
        }
        val quests = remember(scene, entries, upcoming, chosen, byYou) { BoardQuests(scene, entries, upcoming, chosen, byYou) }
        if (search) {
            SearchField(query,t("Nazwa, opis lub osoba","Title, description or person"),pl,full.padding(start=12.dp,top=6.dp,end=12.dp)){query=it}
            val found = remember(quests, query) { quests.search(query) }
            PullToRefresh(pl, ::reload, enabled = vm.online) {
                SearchQuestList(scene, found, open = { opened = it.id }) { card(it, null, false) }
            }
            return@Column
        }
        val bar=rememberScrollState()
        val newDay=if(tab!=BoardTab.CALENDAR || day<today)today else day
        // Given shows who gave the quests, not who gets a new one, so that is yours until you choose someone there.
        val owner=if(byYou && !picked)me else chosen
        Box(Modifier.weight(1f).fillMaxWidth().endsTyping().onGloballyPositioned { targets.board=it }) {
            val over by rememberBoardDropHover(drag, bar)
            var tapped by remember { mutableStateOf<PersonTap?>(null) }
            // Measured between two releases, so it includes the time the finger stays down.
            val doubleTap=LocalViewConfiguration.current.doubleTapTimeoutMillis+100
            Column(Modifier.fillMaxSize()) {
                fun selectMember(id:String) {
                    person=id
                    picked=true
                    message=null
                    fresh=""
                }
                val addsQuest=creates() && !sending()
                // A tap filters at once. The second one takes the filter back and starts a quest for that person, or for nobody in particular on Everyone.
                fun tapMember(id:String) {
                    val first=tapped
                    val at=android.os.SystemClock.elapsedRealtime()
                    if(addsQuest && first!=null && first.id==id && at-first.at<=doubleTap) {
                        tapped=null
                        selectMember(first.person)
                        picked=first.picked
                        begin(id,newDay)
                        return
                    }
                    tapped=PersonTap(id,at,person,picked)
                    selectMember(id)
                }
                val several=people.size>1
                Box(Modifier.guide(Tip.PEOPLE,several && tab==BoardTab.QUESTS).guide(Tip.ADD_FOR,several && addsQuest && tab==BoardTab.QUESTS).guide(Tip.GIVEN_BY,several && byYou)) {
                    PeopleBar(scene,entries,chosen,!byYou,moved,over,bar,targets,if(addsQuest)({begin(it,newDay)}) else null) {
                        if(moved!=null)give(moved,it) else tapMember(it)
                    }
                }
                if(moved!=null)Box(full.padding(horizontal=12.dp).background(colors.primary,RoundedCornerShape(28.dp)).heightIn(min=56.dp).padding(horizontal=20.dp),contentAlignment=Alignment.CenterStart) {
                    Text(t("Upuść na osobę lub dzień","Drop it on a person or a day"),
                        fontSize=16.sp,fontWeight=FontWeight.Bold,color=colors.onPrimary)
                } else BoardTabs(scene,tab,::show)
                if(!loaded && !known && entries.isEmpty()){LinearProgressIndicator(full);return@Column}
                val draw: @Composable (Entry, LocalDate?, Modifier) -> Unit = { entry, date, modifier ->
                    card(entry, date, true, modifier)
                }
                PullToRefresh(pl, ::reload, Modifier.weight(1f).fillMaxWidth(), vm.online && drag.moving == null) {
                    when (tab) {
                        BoardTab.QUESTS, BoardTab.GIVEN -> key(tab) { QuestList(scene, quests.groups(stay), draw) }
                        BoardTab.ARCHIVE -> key(tab) { ArchiveList(scene, quests.archive()) { opened = it.id } }
                        BoardTab.CALENDAR -> BoardCalendarPage(scene, quests, day, ::selectedDay, drag, moved != null, over, ::step, ::pick, draw)
                    }
                }
            }
            if(moved!=null) {
                MovePanel(scene,moved,over,targets,Modifier.align(Alignment.BottomCenter),{place(moved,it)}){drag.clear()}
                drag.moving?.takeIf { it.carried }?.let { card -> key(card) { CarriedCard(scene,moved){card.at} } }
            } else message?.let { BoardToast(it,pl,Modifier.align(Alignment.BottomCenter)){message=null;fresh=""} }
        }
        if(moved==null && creates()) {
            val label=scene.newQuestLabel(owner)
            val key=DraftKey(me,h)
            AddField(vm.drafts.name(key),t("Co jest do zrobienia?","What needs doing?"),label,t("Otwórz formularz zadania","Open the quest form"),
                full.padding(start=12.dp,top=6.dp,end=12.dp),!sending(),{ vm.drafts.name(key,it) }) {
                begin(owner,newDay,vm.drafts.name(key))
                vm.drafts.name(key,"")
            }
        }
    }
}
