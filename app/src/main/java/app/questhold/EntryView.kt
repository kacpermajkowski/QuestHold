package app.questhold

import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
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

// The card being moved. "at" follows the finger and is null when it was only lifted.
private class Moving(val id:String) { var at by mutableStateOf<Offset?>(null) }
private class Goal(val column:BoardColumn)

// The board of a Hold: its quests, rewards and penalties in columns by day, which vm.entryKind can narrow to one kind.
// Done has only quests.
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
    val drawers=vm.detail=="outcomes"
    val kind=if(drawers)"" else vm.entryKind
    var given by rememberSaveable { mutableStateOf(false) }
    var expanded by rememberSaveable { mutableStateOf("reward") }
    fun can(key:String)=!vm.outdated && g.getJSONObject("rights").optInt(key,-1)>=0
    val audience=remember(g){EntryAudience(g)}
    val people=audience.people
    val full=Modifier.fillMaxWidth()
    val start=remember { vm.shown(h)?.entries }
    var fetched by remember { mutableStateOf(start.orEmpty()) }
    val changes=vm.changes.filter { it.hold==h && it.kind=="game" }
    val entries=remember(fetched,changes,me,keeper) { fetched.with(changes,me,keeper) }
    val links=remember(entries) { EntryLinks(entries) }
    // True after the server answers. Older saved entries can already be on screen.
    var loaded by remember { mutableStateOf(false) }
    var known by remember { mutableStateOf(start!=null) }
    var now by remember { mutableStateOf(Instant.now()) }
    LaunchedEffect(Unit) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { while(isActive) { now=Instant.now();delay(60000) } }
    }
    // A change made between two ticks must not look like it lies in the future.
    val clock=remember(now,entries){maxOf(now,Instant.now())}
    val zone=ZoneId.systemDefault()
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
    var mode by rememberSaveable { mutableStateOf("all") }
    val pager=rememberPagerState(BoardColumn.TODAY.ordinal){BoardColumn.values().size}
    // Closed entries stay in their column until the column or the filter changes.
    val stay=remember(mode,kind,search){mutableStateMapOf<String,BoardColumn>()}
    LaunchedEffect(pager,stay){snapshotFlow { pager.settledPage }.drop(1).collect { stay.clear() }}
    // The columns are not on screen under a form or the search, so the scroll waits for them.
    var goal by remember { mutableStateOf<Goal?>(null) }
    fun go(column:BoardColumn){goal=Goal(column)}
    var query by remember(search){mutableStateOf("")}
    var outcome by rememberSaveable(kind){mutableStateOf("")}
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
    // What a new entry is. The form can still switch to another kind.
    val adds=(if(kind=="")entryKinds else listOf(kind)+entryKinds).firstOrNull(::creates)
    fun columnOf(e:Entry)=if(e.closed)stay[e.id] ?: BoardColumn.DONE else e.column(me,today,zone)
    // A closed reward or penalty that has left its column is not on the board.
    fun onBoard(e:Entry)=e.kind=="quest" || columnOf(e)!=BoardColumn.DONE
    // Done has only quests, so a filter for another kind does not apply there.
    val narrowed=kind!="" && (kind=="quest" || pager.currentPage!=BoardColumn.DONE.ordinal)
    // The filters give way to an entry that they would hide.
    fun reveal(e:Entry) {
        if(search)closeSearch()
        if(!onBoard(e))return
        if(!e.inView(mode,me))mode="all"
        if(kind!="" && e.kind!=kind)vm.entryKind=""
        go(columnOf(e))
    }
    fun latest()=fetched.with(vm.changes.filter { it.hold==h && it.kind=="game" },me,keeper)
    fun act(op:String,item:Entry,args:JSONObject=JSONObject()) {
        error="";message=null;fresh=""
        if(op in setOf("complete","start","finish") && !item.closed)stay[item.id]=columnOf(item)
        vm.change(LocalChange(h,"game",op,item.id,args,title=item.title),{game(op,item.id,args,item.title).getString("job")})
    }
    fun undo(item:Entry) {
        fun run() {
            val back=columnOf(item)==BoardColumn.DONE
            act("undo",item)
            if(back)item.copy(row=JSONObject(item.row.toString()).put("state","active")).let {
                message=BoardMessage(t("Wróciło do: ","Back in ")+it.column(me,today,zone).label(pl))
            }
        }
        val effect=item.undoEffect(links.outcome(item,"reward"),Instant.now(),pl)
        if(effect=="")run()
        else confirm=Confirmation(t("Cofnij wykonanie","Undo completion")+" · "+item.title+"?",effect) { run() }
    }
    // The latest state of an entry. Buttons in a message can outlive the list they were made from.
    val current=rememberUpdatedState(entries)
    fun changed(before:Entry,text:String,passed:Boolean):BoardMessage {
        val old=EntryDraft(DraftKey(me,h,"quest"),before,false)
        val command=old.command(old.check(before,me,audience).personal,zone.id)
        return BoardMessage(text) { current.value.find { it.id==before.id && !it.closed }?.let { vm.revise(it,command,passed);fresh="" } }
    }
    fun revise(quest:Entry,draft:EntryDraft,text:String,column:BoardColumn?) {
        val passed=draft.target!=quest.recipient
        val undo=changed(quest,text,passed)
        vm.revise(quest,draft.command(draft.check(quest,me,audience).personal,zone.id))
        if(passed && mode=="mine" && draft.target.isNotEmpty() && draft.target!=me)mode="all"
        fresh=quest.id
        message=undo
        column?.let(::go)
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
        },null)
        val ask=quest.handover(person,links,check.personal,::go)
        if(quest.recipient.isNotEmpty() || ask.own)asking=ask else go()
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
        revise(quest,draft,if(name==null)t("Bez terminu","No deadline now") else t("Przeniesiono: ","Moved to ")+if(day<=today.plusDays(1))name.lowercase() else name,
            when(day) { null -> BoardColumn.UNDATED;today -> BoardColumn.TODAY;today.plusDays(1) -> BoardColumn.TOMORROW;else -> BoardColumn.LATER })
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
    fun begin(title:String,person:String,day:LocalDate?) {
        val kind=adds ?: return
        if(sending(kind))return
        message=null;fresh=""
        val next=EntryDraft(DraftKey(me,h,kind),null,can("notify"))
        next.preset {
            if(kind=="quest") {
                if(can("target"))target=person
                deadline=day?.let { dueOn(it,null,Instant.now(),zone) }.orEmpty()
            } else if(person in audience.recipients(me,me))target=person
        }
        next.title=title.take(100)
        vm.drafts.open(next)
    }
    fun saved(id:String,draft:EntryDraft,before:Entry?) {
        val quest=draft.key.kind=="quest"
        val item=latest().find { it.id==id }
        val column=item?.let(::columnOf) ?: BoardColumn.TODAY
        fresh=id
        val remove=can(if(quest)"deleteOwn" else if(draft.giver==me)"removeReward" else "removeAnyReward") || draft.key.kind=="penalty"
        message=if(before!=null)changed(before,t("Zapisano: ","Saved in ")+column.label(pl),draft.target!=before.recipient)
            else BoardMessage(t("Dodano: ","Added to ")+column.label(pl),if(!remove)null else ({ current.value.find { it.id==id }?.let { act("remove",it) } }))
        if(drawers && quest)vm.openBoard(h) else if(drawers){
            if(search)closeSearch()
            given=draft.giver==me
            expanded=draft.key.kind
            message=BoardMessage(t("Dodano: ","Added: ")+draft.title,message?.undo)
        } else if(item!=null)reveal(item) else go(column)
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
    BackHandler(enabled=draft==null && (moving!=null || search || kind!="" || mode!="all" || pager.currentPage!=BoardColumn.TODAY.ordinal)) {
        when {
            moving!=null -> moving=null
            search -> closeSearch()
            outcome!="" && pager.currentPage==BoardColumn.DONE.ordinal -> outcome=""
            narrowed -> vm.entryKind=""
            pager.currentPage!=BoardColumn.TODAY.ordinal -> go(BoardColumn.TODAY)
            else -> mode="all"
        }
        error=""
    }
    // A notification or a chat event opens its entry on top of the right column, or of the current one when no column has it.
    val target=vm.entryTarget?.takeIf { it.hold==h }
    LaunchedEffect(target,loaded) {
        if(target==null || !loaded)return@LaunchedEffect
        moving=null
        error=""
        outcome=""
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
    // Opening the board for one kind shows Today, or the first column that has it. Returning to the tab keeps the column.
    var shownKind by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(kind,known || loaded) {
        if(kind==shownKind || kind.isNotEmpty() && !known && !loaded)return@LaunchedEffect
        shownKind=kind
        if(kind.isEmpty() || target!=null)return@LaunchedEffect
        val columns=entries.filter { it.kind==kind && !it.closed }.map { it.column(me,today,zone) }.toSet()
        if(columns.isNotEmpty())go(if(BoardColumn.TODAY in columns)BoardColumn.TODAY else columns.min())
    }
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
    entries.find { it.id==opened }?.let { e ->
        fun ask(op:String,title:String){confirm=Confirmation("$title · "+e.title+"?",e.effect(op,scene.retry,pl)) { opened="";act(op,e) }}
        fun run(block:()->Unit)={ opened="";block() }
        val idle=scene.idle(e)
        val own=e.giver==me
        val quest=e.kind=="quest"
        val reward=e.kind=="reward"
        val readable=e.clear!=null
        val editing=changes.any { it.id==e.id && it.command in setOf("new","edit") }
        val actions=buildList {
            if(quest && !e.closed) {
                if(own && readable) {
                    add(CardAction(if(editing)t("Zapisywanie…","Saving…") else t("Edytuj","Edit"),!editing && !vm.outdated,side=true,run=run { edit("quest",e) }))
                    add(CardAction(t("Przenieś","Move"),!editing && !busy(e) && !vm.outdated,side=true,run=run { if(!stuck(e,e.recipient)) { reveal(e);message=null;fresh="";moving=Moving(e.id) } }))
                }
                if(e.recipient=="" || e.recipient==me) {
                    val on=me in e.row.strings("volunteers")
                    add(CardAction(if(on)t("Wycofaj się","Withdraw") else t("Podejmuję się","Take quest"),idle,side=!own){act("take",e,JSONObject().put("on",!on))})
                }
                if(scene.completes(e))add(CardAction(t("Wykonaj","Mark done"),idle,main=true,run=run { act("complete",e) }))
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
        val source=if(drawers)links.source(e) else null
        EntrySheet(vm,h,scene,source ?: e,actions,{opened=""},if(source!=null)e else null){opened=it.id}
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
        if(drawers) {
            if(search)SearchField(query,t("Nazwa, opis lub osoba","Title, description or person"),pl,full.padding(horizontal=16.dp)){query=it}
            Box(Modifier.weight(1f).fillMaxWidth()){
                OutcomeDrawers(scene,entries,if(search)query else "",given,{given=it},expanded,{expanded=it},
                    {creates(it) && !sending(it)},{edit(it)},{opened=it.id},{message=BoardMessage(it)}) { e ->
                    if(vm.outdated)message=BoardMessage(t("Zaktualizuj aplikację.","Update the app.")) else if(scene.idle(e))act("start",e)
                }
                message?.let { BoardToast(it,pl,Modifier.align(Alignment.BottomCenter)){message=null} }
            }
            return@Column
        }
        // The gesture outlives the composition that started it.
        val lifting by rememberUpdatedState<(Entry)->Unit> { lift(it) }
        val dropping by rememberUpdatedState<(Entry,String?)->Unit> { quest,place -> drop(quest,place) }
        @Composable fun card(e:Entry,column:BoardColumn?,modifier:Modifier=Modifier) {
            val movable=column!=null && e.kind=="quest" && !e.closed && e.clear!=null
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
                BoardCard(scene,e,CardLook(column,fresh==e.id,moving?.let { it.id==e.id && it.at==null }==true,moving!=null && !(moving?.id==e.id && moving?.at==null)),touch,
                    // Letting go after a hold on the check must not complete the quest that was just lifted.
                    {if(moving==null)act("complete",e)},{undo(e)},{settle(e,it)}) {opened=e.id}
            }
        }
        val kinds=linkedMapOf("quest" to t("Zadania","Quests"),"reward" to t("Nagrody","Rewards"),"penalty" to t("Kary","Penalties"))
        if(search) {
            SearchField(query,t("Nazwa, opis lub osoba","Title, description or person"),pl,full.padding(start=16.dp,top=8.dp,end=16.dp)){query=it}
            FlowRow(full.padding(horizontal=16.dp),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                Chips(kinds,kind){vm.entryKind=if(it==kind)"" else it}
            }
            val found=remember(entries,query,kind,people,links) {
                entries.filter { (kind=="" || it.kind==kind) && it.matchesSearch(query,people,links) }
                    .sortedWith(compareBy<Entry>({ it.closed },{ if(it.closed)-instant(it.row.value("changed")).epochSecond else 0L }))
            }
            if(found.isEmpty())Text(t("Brak wyników","No matches"),full.padding(24.dp),color=colors.onSurfaceVariant)
            LazyColumn(contentPadding=PaddingValues(start=16.dp,top=8.dp,end=16.dp,bottom=16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                items(found,key={it.id}) { e -> if(e.closed)PastRow(scene,e){opened=e.id} else card(e,null) }
            }
            return@Column
        }
        val bar=rememberScrollState()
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
            Column(Modifier.fillMaxSize()) {
                PeopleBar(scene,entries,adds,moved,over,bar,targets,{ adds!=null && !sending(adds) && (it=="" || adds!="quest" || can("target")) }) { person ->
                    if(moved!=null)give(moved,person) else begin("",person,BoardColumn.values()[pager.currentPage].day(today))
                }
                if(moved!=null)Box(full.heightIn(min=50.dp).padding(horizontal=18.dp),contentAlignment=Alignment.CenterStart) {
                    Text(t("Upuść na osobę lub dzień","Drop it on a person or a day"),fontSize=14.sp,color=colors.onSurfaceVariant)
                } else BoardTabs(pl,mode,pager.currentPage,{mode=it;message=null;fresh=""},::go)
                if(narrowed)Row(Modifier.padding(start=16.dp).heightIn(min=44.dp).clip(RoundedCornerShape(12.dp)).clickable(role=Role.Button){vm.entryKind=""}
                    .semantics { contentDescription=t("Pokaż wszystko","Show everything") }.padding(horizontal=6.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    Text(t("Tylko: ","Only: ")+kinds[kind],fontSize=14.sp,fontWeight=FontWeight.SemiBold,color=colors.primary);Glyph("close",14,colors.primary,true)
                }
                if(!loaded && !known && entries.isEmpty()){LinearProgressIndicator(full);return@Column}
                val placed=remember(entries,mode,kind,stay.toMap(),scene) {
                    entries.filter { onBoard(it) && (kind=="" || it.kind==kind || columnOf(it)==BoardColumn.DONE) && it.inView(mode,me) }.groupBy(::columnOf)
                }
                val quick=rememberSaveable { mutableStateOf("") }
                var quickColumn by rememberSaveable { mutableIntStateOf(-1) }
                LaunchedEffect(goal) {
                    val next=goal ?: return@LaunchedEffect
                    try { pager.animateScrollToPage(next.column.ordinal) } finally { if(goal===next)goal=null }
                }
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    // The neighbors always show an edge. On a wide screen every column can still reach the center.
                    val width=min(max(maxWidth-88.dp,260.dp),max(302.dp,maxWidth/2-18.dp))
                    HorizontalPager(pager,Modifier.fillMaxSize(),PaddingValues(horizontal=14.dp),PageSize.Fixed(width),pageSpacing=10.dp,
                        snapPosition=SnapPosition.Center,verticalAlignment=Alignment.Top,userScrollEnabled=moving==null) { page ->
                        val column=BoardColumn.values()[page]
                        val here=page==pager.currentPage
                        val list=placed[column].orEmpty()
                        val drop=when(column){BoardColumn.TODAY->"c:d0";BoardColumn.TOMORROW->"c:d1";BoardColumn.UNDATED->"c:dn";else->null}
                        if(drop!=null)DisposableEffect(drop){onDispose { targets.forget(drop) }}
                        Box(Modifier.fillMaxSize().then(if(drop==null)Modifier else Modifier.drop(targets,drop)).alpha(if(moved!=null && !here).4f else 1f)
                            .clip(RoundedCornerShape(topStart=18.dp,topEnd=18.dp)).background(colors.surfaceContainer)) {
                            Box(if(here)Modifier else Modifier.clearAndSetSemantics {}) {
                                ColumnContent(scene,column,list,outcome,{outcome=it},moved==null && column in BoardColumn.TODAY..BoardColumn.UNDATED && adds=="quest",
                                    if(quickColumn==page)quick.value else "",{quickColumn=page;quick.value=it},{ title ->
                                        if(!sending("quest")) { quick.value="";begin(title,"",column.day(today)) }
                                    },{opened=it.id}) { e,modifier -> card(e,column,modifier) }
                            }
                            if(!here && moved==null)Box(Modifier.matchParentSize().clickable(remember { MutableInteractionSource() },null,role=Role.Button){go(column)}
                                .semantics { contentDescription=(if(page<pager.currentPage)t("Poprzednia kolumna: ","Previous column: ") else t("Następna kolumna: ","Next column: "))+column.label(pl) })
                        }
                    }
                }
            }
            if(moved!=null) {
                MovePanel(scene,moved,over,targets,Modifier.align(Alignment.BottomCenter),{place(moved,it)}){moving=null}
                moving?.at?.let { at ->
                    var size by remember { mutableStateOf(IntSize.Zero) }
                    GhostCard(scene,moved,Modifier.offset {
                        val above=at.y>=260.dp.toPx()
                        IntOffset((at.x-size.width/2).toInt(),(if(above)at.y-size.height*1.35f else at.y+56.dp.toPx()).toInt())
                    }.onSizeChanged { size=it })
                }
            } else message?.let { BoardToast(it,pl,Modifier.align(Alignment.BottomCenter)){message=null;fresh=""} }
        }
    }
}

@Composable
private fun BoardTabs(pl:Boolean,mode:String,page:Int,choose:(String)->Unit,go:(BoardColumn)->Unit) {
    val c=MaterialTheme.colorScheme
    @Composable fun tab(label:String,on:Boolean,click:()->Unit)=Box(Modifier.heightIn(min=46.dp).selectable(on,role=Role.Tab,onClick=click),contentAlignment=Alignment.Center) {
        Text(label,Modifier.background(if(on)c.primaryContainer else Color.Transparent,RoundedCornerShape(17.dp)).padding(horizontal=if(pl)8.dp else 11.dp,vertical=7.dp),
            fontSize=14.sp,lineHeight=20.sp,maxLines=1,fontWeight=if(on)FontWeight.Bold else FontWeight.Medium,color=if(on)c.primary else c.onSurfaceVariant)
    }
    FlowRow(Modifier.fillMaxWidth().padding(start=10.dp,end=10.dp,bottom=4.dp),horizontalArrangement=Arrangement.SpaceBetween) {
        // With large text each group can take more than one line.
        FlowRow {
            tab(if(pl)"Wszystko" else "All",mode=="all"){choose("all")}
            tab(if(pl)"Dla mnie" else "For me",mode=="mine"){choose("mine")}
            tab(if(pl)"Ode mnie" else "From me",mode=="given"){choose("given")}
        }
        FlowRow {
            tab(if(pl)"Dziś" else "Today",page==BoardColumn.TODAY.ordinal){go(BoardColumn.TODAY)}
            tab(if(pl)"Gotowe" else "Done",page==BoardColumn.DONE.ordinal){go(BoardColumn.DONE)}
        }
    }
}

// One column: its quests, the field for a new one and then rewards and penalties. Done has only quests and also holds the archive.
@Composable
private fun ColumnContent(scene:BoardScene,column:BoardColumn,entries:List<Entry>,outcome:String,filter:(String)->Unit,canAdd:Boolean,typed:String,type:(String)->Unit,
                          add:(String)->Unit,open:(Entry)->Unit,card:@Composable (Entry,Modifier)->Unit) {
    val c=MaterialTheme.colorScheme
    val pl=scene.pl
    fun t(p:String,e:String)=if(pl)p else e
    val done=column==BoardColumn.DONE
    val recent=remember(entries,scene.today,done){if(!done)emptyList() else entries.filter { instant(it.row.value("changed")).atZone(scene.zone).toLocalDate()==scene.today }
        .sortedByDescending { instant(it.row.value("changed")) }}
    val quests=remember(entries,done){if(done)emptyList() else entries.filter { it.kind=="quest" }.sortedWith(compareBy<Entry>(
        { it.row.value("deadline").takeIf(String::isNotBlank)?.let(::instant) },{ instant(it.row.value("created")) }))}
    val others=remember(entries,done){if(done)emptyList() else entries.filter { it.kind!="quest" }.sortedWith(compareBy<Entry>({ !it.awaits(scene.me) },{ it.obligationTime() }))}
    val earlier=remember(entries,recent,outcome,done){if(!done)emptyList() else archiveMonths((entries-recent.toSet()).filter { outcome=="" || stateLabel(it,false)==outcome },scene.zone)}
    val count=if(done)recent.size else entries.count { !it.closed }
    val late=column==BoardColumn.OVERDUE && count>0
    val locale=if(pl)Locale.forLanguageTag("pl") else Locale.ENGLISH
    fun date(day:LocalDate)=day.format(DateTimeFormatter.ofPattern("EEE d MMM",locale))
    val list=rememberLazyListState()
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().heightIn(min=44.dp).padding(horizontal=16.dp).semantics(mergeDescendants=true) { heading() },
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Text(column.label(pl),fontSize=17.sp,fontWeight=FontWeight.Bold,color=if(late)c.error else c.onSurface,maxLines=1)
            Text(when(column) { BoardColumn.TODAY -> date(scene.today);BoardColumn.TOMORROW -> date(scene.today.plusDays(1))
                BoardColumn.LATER -> t("Od: ","From ")+date(scene.today.plusDays(2));else -> "" },Modifier.weight(1f),fontSize=13.sp,color=c.onSurfaceVariant,maxLines=1,overflow=TextOverflow.Ellipsis)
            if(count>0)Text(count.toString(),fontSize=15.sp,fontWeight=FontWeight.Bold,color=if(late)c.error else c.onSurface)
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
            val field=52.dp
            LazyColumn(Modifier.fillMaxSize(),list,PaddingValues(start=8.dp,end=8.dp,bottom=24.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                items(if(done)recent else quests,key={it.id}) { e -> card(e,Modifier.animateItem()) }
                if(if(done)recent.isEmpty() else quests.isEmpty())item("empty") {
                    Text(when(column) {
                        BoardColumn.OVERDUE -> t("Nic zaległego","Nothing overdue")
                        BoardColumn.TODAY -> t("Nic na dzisiaj","Nothing for today")
                        BoardColumn.TOMORROW -> t("Nic na jutro","Nothing for tomorrow")
                        BoardColumn.LATER -> t("Nic na później","Nothing later")
                        BoardColumn.UNDATED -> t("Brak zadań bez terminu","No quests without a deadline")
                        BoardColumn.DONE -> t("Dziś nic nie ukończono","Nothing done today")
                    },Modifier.padding(horizontal=8.dp,vertical=14.dp),fontSize=15.sp,lineHeight=21.sp,color=c.onSurfaceVariant)
                }
                // Holds the place of the field for a new quest, which stays on screen while the column scrolls.
                if(canAdd)item("quick"){Spacer(Modifier.height(field))}
                if(others.isNotEmpty())item("others") {
                    Text(t("Nagrody i kary","Rewards and penalties"),Modifier.padding(start=8.dp,top=12.dp).semantics { heading() },fontSize=13.sp,lineHeight=18.sp,fontWeight=FontWeight.Medium,color=c.onSurfaceVariant)
                }
                items(others,key={it.id}) { e -> card(e,Modifier.animateItem()) }
                if(done) {
                    item("earlier") {
                        Row(Modifier.fillMaxWidth().padding(start=8.dp,top=8.dp),verticalAlignment=Alignment.CenterVertically) {
                            Text(t("Wcześniej","Earlier"),Modifier.weight(1f).semantics { heading() },fontSize=13.sp,lineHeight=18.sp,fontWeight=FontWeight.Medium,color=c.onSurfaceVariant)
                            Box {
                                var choose by remember { mutableStateOf(false) }
                                val counts=remember(entries,recent){(entries-recent.toSet()).groupBy { stateLabel(it,false) }}
                                TextButton(onClick={choose=true}) {
                                    Text(counts[outcome]?.first()?.let { stateLabel(it,pl) } ?: t("Wszystkie stany","All statuses"),fontSize=13.sp)
                                    Glyph("down",15)
                                }
                                DropdownMenu(choose,{choose=false}) {
                                    DropdownMenuItem(text={Text(t("Wszystkie stany","All statuses"))},trailingIcon={if(outcome=="")Glyph("check")},onClick={filter("");choose=false})
                                    for((code,items) in counts)DropdownMenuItem(text={Text(stateLabel(items[0],pl)+" · "+items.size)},
                                        trailingIcon={if(outcome==code)Glyph("check")},onClick={filter(code);choose=false})
                                }
                            }
                        }
                    }
                    if(earlier.isEmpty())item("nothing"){Text(t("Pusto","Nothing here"),Modifier.padding(horizontal=8.dp,vertical=4.dp),fontSize=14.sp,color=c.onSurfaceVariant)}
                    for(month in earlier) {
                        item("month-${month.month}"){Text(month.label(pl),Modifier.padding(start=8.dp,top=8.dp),fontSize=13.sp,color=c.onSurfaceVariant)}
                        items(month.items,key={it.id}) { e -> PastRow(scene,e){open(e)} }
                    }
                }
            }
            if(canAdd) {
                val height=constraints.maxHeight
                QuickField(typed,t("Wpisz nowe zadanie","Type a new quest"),t("Nowe zadanie: ","New quest in ")+column.label(pl),t("Dalej","Continue"),
                    Modifier.padding(horizontal=8.dp).offset {
                        val bottom=height-(field+8.dp).roundToPx()
                        val info=list.layoutInfo
                        val slot=info.visibleItemsInfo.find { it.key=="quick" }
                        val hidden=slot==null && (info.visibleItemsInfo.firstOrNull()?.index ?: 0)>quests.size
                        IntOffset(0,if(hidden)-field.roundToPx()*2 else minOf(slot?.offset ?: bottom,bottom).coerceAtLeast(-field.roundToPx()*2))
                    },type,add)
            }
        }
    }
}

@Composable
private fun QuickField(value:String,hint:String,label:String,next:String,modifier:Modifier,change:(String)->Unit,add:(String)->Unit) {
    val c=MaterialTheme.colorScheme
    val ready=value.isNotBlank()
    fun send(){if(ready)add(value.trim())}
    Row(modifier.fillMaxWidth().height(52.dp).background(c.surfaceContainer,RoundedCornerShape(14.dp)).dashed(c.outline,14.dp).padding(start=14.dp,end=4.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        Glyph("plus",20,c.primary,true)
        BasicTextField(value,{change(it.take(100))},Modifier.weight(1f).semantics { contentDescription=label },singleLine=true,cursorBrush=SolidColor(c.primary),
            textStyle=MaterialTheme.typography.bodyLarge.copy(color=c.onSurface,fontWeight=FontWeight.Medium),
            keyboardOptions=KeyboardOptions(capitalization=KeyboardCapitalization.Sentences,imeAction=ImeAction.Next),keyboardActions=KeyboardActions(onNext={send()}),
            decorationBox={ field -> Box(contentAlignment=Alignment.CenterStart) {
                if(value.isEmpty())Text(hint,color=c.onSurfaceVariant,fontSize=16.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                field()
            } })
        if(ready)Box(Modifier.size(44.dp,48.dp).clickable(role=Role.Button){send()}.semantics { contentDescription=next },contentAlignment=Alignment.Center) {
            Box(Modifier.size(36.dp).background(c.primary,RoundedCornerShape(11.dp)),contentAlignment=Alignment.Center){Glyph("right",20,c.onPrimary,true)}
        }
    }
}
