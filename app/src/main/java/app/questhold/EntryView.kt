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
    val keeper=me==g.value("keeper")
    // Whose quests are on the board. Empty for everyone.
    var person by rememberSaveable { mutableStateOf(me) }
    var byYou by rememberSaveable { mutableStateOf(false) }
    fun matchesBoard(e:Entry)=e.inQuestFilter(person,me,byYou)
    fun can(key:String)=!vm.outdated && g.getJSONObject("rights").optInt(key,-1)>=0
    val audience=remember(g){EntryAudience(g)}
    val people=audience.people
    val full=Modifier.fillMaxWidth()
    val start=remember { vm.shown(h)?.entries }
    var fetched by remember { mutableStateOf(start.orEmpty()) }
    val changes=vm.changes.filter { it.hold==h && it.kind=="game" }
    val stored=remember(fetched,changes,me) { fetched.with(changes,me) }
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
    val scene=remember(pl,me,keeper,audience,clock,zone,vm.waitingEntries) {
        BoardScene(pl,me,keeper,people,audience.roles,clock,zone,vm.waitingEntries)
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
    val prefs=remember { ctx.getSharedPreferences("board",0) }
    var mode by rememberSaveable { mutableStateOf(prefs.getString("view","").let { saved -> BoardMode.values().find { it.key==saved } ?: BoardMode.DAY }) }
    var dayNumber by rememberSaveable { mutableLongStateOf(today.toEpochDay()) }
    fun selectedDay()=LocalDate.ofEpochDay(dayNumber)
    val day=selectedDay()
    val locale=if(pl)Locale.forLanguageTag("pl") else Locale.ENGLISH
    // Closed quests keep their place until the view changes.
    val stay=remember(mode,dayNumber,person,byYou,search){mutableStateMapOf<String,BoardColumn>()}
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
    fun creates()=can("quest")
    fun columnOf(e:Entry)=stay[e.id] ?: if(e.closed)BoardColumn.DONE else e.column(today,zone)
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
    // The filters give way to a quest that they would hide.
    fun reveal(e:Entry) {
        if(search)closeSearch()
        if(!matchesBoard(e)) {
            byYou=e.inQuestFilter(me,me,true)
            person=if(byYou || e.recipient.isBlank())me else ""
        }
        val date=e.day(zone)
        when {
            mode==BoardMode.ALL -> {}
            date==null -> { mode=BoardMode.DAY;pick(today) }
            mode==BoardMode.DAY && scene.late(e) -> pick(today)
            else -> pick(date)
        }
    }
    fun latest()=fetched.with(vm.changes.filter { it.hold==h && it.kind=="game" },me).filterNot { it.removed }
    fun act(op:String,item:Entry,args:JSONObject=JSONObject()) {
        error="";message=null;fresh=""
        // An upcoming day becomes a quest of its own with the first thing that happens to it.
        val id=if(item.upcoming.isEmpty())item.id else UUID.randomUUID().toString()
        args.nameDay(item)
        if(op=="complete" && !item.closed)stay[id]=columnOf(item)
        vm.change(LocalChange(h,"game",op,id,args,title=item.title),{game(op,id,args,item.title).getString("job")})
    }
    fun volunteer(item:Entry)=act("take",item,JSONObject().put("on",me !in item.volunteers(me)))
    fun undo(item:Entry) {
        fun run() {
            val away=mode==BoardMode.ALL && item.id !in stay
            act("undo",item)
            if(away)message=BoardMessage(t("Wróciło na tablicę","Back on the board"))
        }
        val effect=item.undoEffect(Instant.now(),pl)
        if(effect=="")run()
        else confirm=Confirmation(t("Cofnij wykonanie","Undo completion")+" · "+item.title+"?",effect) { run() }
    }
    // The latest state of an entry. Buttons in a message can outlive the list they were made from.
    val current=rememberUpdatedState(entries)
    // "scope" takes back a form, which also changed the later days.
    fun changed(before:Entry,text:String,once:Boolean=false,id:String=before.id,scope:Boolean=false):BoardMessage {
        val old=EntryDraft(DraftKey(me,h),before)
        val command=old.command(zone.id)
        if(once)command.args.put("once",true)
        if(scope)command.args.put("scope","future")
        return BoardMessage(text) { current.value.find { it.id==id && !it.closed }?.let { vm.revise(it,command);fresh="" } }
    }
    // "once" moves one day of a repeating quest and leaves the others.
    fun revise(quest:Entry,draft:EntryDraft,text:String,once:Boolean=false,follow:()->Unit) {
        val undo=changed(quest,text,once)
        val command=draft.command(zone.id)
        if(once)command.args.put("once",true)
        vm.revise(quest,command)
        fresh=quest.id
        message=undo
        follow()
    }
    // An edit of another day may have changed this one too.
    fun seriesChanging(e:Entry)=changes.any { change -> change.command=="edit" && change.id!=e.id && change.args.value("scope").isNotEmpty() &&
        stored.find { it.id==change.id }?.root==e.root }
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
        moving=null
        if(quest.recipient==person || stuck(quest,person))return
        val draft=quest.handedTo(person,me)
        draft.check(quest,audience).moveProblem()?.let { return refuse(it) }
        fun go()=revise(quest,draft,when(person) {
            "" -> t("Teraz może to zrobić każdy","Anyone can do it now")
            me -> t("Zadanie jest Twoje","Given to you")
            else -> t("Przekazano: ","Given to ")+scene.name(person)
        }) {}
        if(quest.recipient.isNotEmpty() || quest.volunteers(me).isNotEmpty())asking=Handover(quest,person,::go) else go()
    }
    fun place(quest:Entry,day:LocalDate?) {
        moving=null
        val before=quest.row.value("deadline").takeIf { it.isNotBlank() }?.let { instant(it).atZone(zone).toLocalDate() }
        // A quest missed earlier today can still get the rest of the day.
        if(before==day && !(day==today && scene.late(quest)) || stuck(quest,quest.recipient))return
        val draft=quest.movedTo(day,me,Instant.now(),zone)
        // The person stays, so a problem with them is not about this move.
        draft.check(quest,audience).moveProblem()?.let { return refuse(if(it==MoveProblem.ROLE)MoveProblem.OTHER else it) }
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
    fun begin(person:String,day:LocalDate) {
        if(sending())return
        message=null;fresh=""
        val next=EntryDraft(DraftKey(me,h),null)
        next.preset {
            if(can("target"))target=person
            deadline=defaultDue(day,LocalDateTime.now(zone)).atZone(zone).toInstant().toString()
        }
        vm.drafts.open(next)
    }
    fun saved(id:String,draft:EntryDraft,before:Entry?) {
        fresh=id
        message=if(before!=null)changed(before,t("Zapisano: ","Saved: ")+draft.title,id=id,scope=true)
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
    LaunchedEffect(loaded,entries) { if(loaded)vm.limitDrafts(h,stored.filter { it.giver==me }.flatMap { listOf(it.id,it.root) }.toSet()) }
    // A form that comes back was refused, so its message no longer holds.
    LaunchedEffect(draft){onEditing(draft!=null);if(draft!=null)message=null}
    val away=mode!=BoardMode.ALL && day!=today
    BackHandler(enabled=draft==null && (moving!=null || search || away || person!=me || byYou)) {
        when {
            moving!=null -> moving=null
            search -> closeSearch()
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
    upcoming.find(opened)?.let { e ->
        fun ask(op:String,title:String){confirm=Confirmation("$title · "+e.title+"?",e.effect(op,pl)) { opened="";act(op,e) }}
        fun run(block:()->Unit)={ opened="";block() }
        val idle=scene.idle(e)
        val own=e.giver==me
        val readable=e.clear!=null
        val editing=changes.any { it.id==e.id && it.command in setOf("new","edit") } || seriesChanging(e)
        val actions=buildList {
            if(e.upcoming.isNotEmpty()) {
                if(own && readable)add(CardAction(if(editing)t("Zapisywanie…","Saving…") else t("Edytuj","Edit"),!editing && !vm.outdated,side=true,run=run { edit(e) }))
                if(scene.completes(e))add(CardAction(t("Wykonaj","Mark done"),idle,main=true,run=run { act("complete",e) }))
                if(own && scene.completes(e))add(CardAction(t("Pomiń ten dzień","Skip this day"),idle) {
                    confirm=Confirmation(t("Pomiń ten dzień","Skip this day")+" · "+e.title+"?",
                        t("Zadanie nie pojawi się tego dnia. Pozostałe dni zostają.","The quest will not appear on this day. The other days stay.")) { opened="";act("cancel",e) }
                })
            } else if(!e.closed) {
                if(own && readable) {
                    add(CardAction(if(editing)t("Zapisywanie…","Saving…") else t("Edytuj","Edit"),!editing && !vm.outdated,side=true,run=run { edit(e) }))
                    add(CardAction(t("Przenieś","Move"),!editing && !busy(e) && !vm.outdated,side=true,run=run { if(!stuck(e,e.recipient)) { reveal(e);message=null;fresh="";moving=Moving(e.id) } }))
                }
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
            { quest,confirm -> asking=Handover(quest,draft.target,confirm) },::saved)
        return
    }
    Column(Modifier.fillMaxSize()) {
        if(error!="") Text(error,full.padding(horizontal=16.dp,vertical=4.dp).clickable(onClickLabel=t("Zamknij i odśwież","Dismiss and refresh")){error="";refresh++},color=colors.error,fontSize=13.sp)
        if(unsynced && !vm.offline) TextButton(onClick={refresh++}) { Text(t("Nie udało się odświeżyć · Ponów","Refresh failed · Retry"),fontSize=13.sp) }
        SavedEditsRow(savedEdits.filter { it.failed },pl,!sending() && !vm.busy,{ item ->
            if(item.entry.isBlank())creates() else upcoming.find(item.entry)?.let { it.clear!=null && it.giver==me }==true
        },{ item -> edit(upcoming.find(item.entry),item) }) { item ->
            confirm=Confirmation(t("Odrzucić zapisane zmiany?","Discard the saved changes?")) { vm.discardEdit(item.job) }
        }
        KeptDraftsRow(vm.drafts.kept(me,h),pl,{ !sending() && !vm.outdated && (it.entry.isNotBlank() || creates()) },vm::resumeDraft) { item ->
            confirm=Confirmation(t("Odrzucić szkic?","Discard the draft?"),item.title,t("Odrzuć","Discard")) { vm.discardDraft(item) }
        }

        // The gesture outlives the composition that started it.
        val lifting by rememberUpdatedState<(Entry)->Unit> { lift(it) }
        val dropping by rememberUpdatedState<(Entry,String?)->Unit> { quest,place -> drop(quest,place) }
        @Composable fun card(e:Entry,column:BoardColumn?,board:Boolean,modifier:Modifier=Modifier) {
            val movable=board && !e.closed && e.clear!=null && e.upcoming.isEmpty()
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
                    {if(moving==null)act("complete",e)},{undo(e)}) {if(moving==null)volunteer(e)}
            }
        }
        if(search) {
            SearchField(query,t("Nazwa, opis lub osoba","Title, description or person"),pl,full.padding(start=12.dp,top=6.dp,end=12.dp)){query=it}
            val found=remember(entries,query,people,person,byYou,me) {
                entries.filter { matchesBoard(it) && it.matchesSearch(query,people) }
                    .sortedWith(compareBy<Entry>({ it.closed },{ if(it.closed)-instant(it.row.value("changed")).epochSecond else 0L }))
            }
            if(found.isEmpty())Text(t("Brak wyników","No matches"),full.padding(24.dp),color=colors.onSurfaceVariant)
            LazyColumn(contentPadding=PaddingValues(start=12.dp,top=6.dp,end=12.dp,bottom=12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                items(found,key={it.id}) { e -> if(e.closed)PastRow(scene,e){opened=e.id} else card(e,null,false) }
            }
            return@Column
        }
        val bar=rememberScrollState()
        LaunchedEffect(byYou,moving==null) {
            if(byYou && moving==null)bar.scrollTo(0)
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
            val newDay=if(mode==BoardMode.ALL || day<today)today else day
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
                val addsQuest=creates() && !sending()
                // A tap filters at once. The second one takes the filter back and starts a quest for that person, or for nobody in particular on Everyone.
                fun tapMember(id:String) {
                    val first=tapped
                    val at=android.os.SystemClock.elapsedRealtime()
                    if(addsQuest && first!=null && first.id==id && at-first.at<=doubleTap) {
                        tapped=null
                        person=first.person
                        byYou=first.byYou
                        begin(id,newDay)
                        return
                    }
                    tapped=PersonTap(id,at,person,byYou)
                    selectMember(id)
                }
                PeopleBar(scene,entries,person,moved,over,bar,targets,byYou=byYou,
                    showCreated={selectMember(me,true)},
                    create=if(addsQuest)({begin(it,newDay)}) else null) {
                    if(moved!=null)give(moved,it) else tapMember(it)
                }
                when {
                    moved!=null -> Box(full.background(colors.primary).heightIn(min=52.dp).padding(horizontal=16.dp),contentAlignment=Alignment.CenterStart) {
                        Text(t("Upuść na osobę lub dzień","Drop it on a person or a day"),fontSize=15.sp,fontWeight=FontWeight.SemiBold,color=colors.onPrimary)
                    }
                    else -> QuestStrip(scene,mode,day,::step,{pick(today)},::show)
                }
                if(!loaded && !known && entries.isEmpty()){LinearProgressIndicator(full);return@Column}
                val quests=remember(entries,person,byYou,me){entries.filter { matchesBoard(it) }}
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
            if(moved==null && creates()) {
                val label=t("Nowe zadanie: ","New quest for ")+(if(person=="")t("dowolny","anyone") else scene.you(person))
                val shape=RoundedCornerShape(18.dp)
                Box(Modifier.align(Alignment.BottomEnd).padding(16.dp).shadow(6.dp,shape).size(56.dp).background(colors.primary,shape)
                    .clickable(enabled=!sending(),role=Role.Button){begin(person,newDay)}.semantics { contentDescription=label },contentAlignment=Alignment.Center){Glyph("plus",26,colors.surface,true)}
            }
            if(moved!=null) {
                MovePanel(scene,moved,over,targets,Modifier.align(Alignment.BottomCenter),{place(moved,it)}){moving=null}
                moving?.takeIf { it.carried }?.let { card -> key(card) { CarriedCard(scene,moved){card.at} } }
            } else message?.let { BoardToast(it,pl,Modifier.align(Alignment.BottomCenter).padding(end=if(creates())64.dp else 0.dp)){message=null;fresh=""} }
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
