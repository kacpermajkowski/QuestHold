package app.questhold

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import org.json.JSONObject

// The choices under the form. Empty when none is open.
private object Tray { const val WHO="who";const val WHEN="when";const val REPEAT="repeat";const val REMIND="remind" }
// "person" and "day" mark the parts of the card that need a choice.
private class Problem(val text:String,val person:Boolean=false,val day:Boolean=false,val fix:(()->Unit)?=null)

// What is missing is marked only after an attempt to save, in a quiet red.
private object MissingColors { val edge=Color(0xFFAD7A6E);val hint=Color(0xFFC2978C) }

// The form of a quest. It looks like the finished card, and each part opens its choices underneath.
@Composable
internal fun EntryEditor(vm:AccountModel,g:JSONObject,scene:BoardScene,draft:EntryDraft,current:Entry?,audience:EntryAudience,loaded:Boolean,
                         can:(String)->Boolean,report:(String)->Unit,reload:(Entry)->Unit,
                         handover:(Entry,()->Unit)->Unit,saved:(String,EntryDraft,Entry?)->Unit) {
    val pl=scene.pl
    val me=scene.me
    val h=g.value("id")
    val c=MaterialTheme.colorScheme
    val full=Modifier.fillMaxWidth()
    fun t(p:String,e:String)=if(pl)p else e
    val manager=LocalFocusManager.current
    val wheels=remember(draft) { WheelGroup() }
    var discard by remember(draft) { mutableStateOf(false) }
    var latestWanted by remember(draft) { mutableStateOf(false) }
    fun leave() {
        report("")
        if(latestWanted && current!=null && !current.closed && draft.readable(current,me,scene.host))reload(current) else vm.closeDraft(draft)
    }
    fun exit(latest:Boolean) {
        latestWanted=latest
        when(draft.exitAction()) {
            DraftExit.WAIT -> return
            DraftExit.CONFIRM -> discard=true
            // Loading the latest version would replace the draft, so that still asks.
            DraftExit.KEEP -> if(latest)discard=true else { report("");vm.keepDraft(draft) }
            DraftExit.LEAVE -> leave()
        }
    }
    BackHandler { when {
        draft.tray==Tray.REPEAT -> draft.tray=Tray.WHEN
        draft.tray==Tray.REMIND && draft.reminderBack() -> Unit
        draft.tray.isNotEmpty() -> draft.tray=""
        else -> exit(false)
    } }
    if(discard)AlertDialog(onDismissRequest={discard=false},modifier=Modifier.padding(horizontal=20.dp),
        title={Text(if(latestWanted)t("Odrzucić zmiany i wczytać nową wersję?","Discard changes and load the latest version?") else t("Zachować szkic?","Keep a draft?"))},
        text=if(latestWanted)null else ({Text(t("Szkic będzie czekał na górze tablicy, tylko na tym urządzeniu.","The draft will wait at the top of the board, only on this device."))}),
        confirmButton={
            if(latestWanted)MainAnswer(t("Odrzuć","Discard"),danger=true){discard=false;leave()}
            else MainAnswer(t("Zachowaj szkic","Keep draft")){discard=false;report("");vm.keepDraft(draft)}
        },
        dismissButton={
            if(latestWanted)OtherAnswer(t("Wróć","Go back")){discard=false}
            else OtherAnswer(t("Odrzuć","Discard"),danger=true){discard=false;leave()}
        })
    if(draft.entryId.isNotBlank() && !loaded) {
        Column(full.padding(16.dp)) {
            LinearProgressIndicator(full)
            Text(t("Sprawdzanie dostępu…","Checking access…"),Modifier.padding(vertical=12.dp),fontSize=14.sp)
            Action(t("Zamknij","Close"),weight=Weight.TONE){exit(false)}
        }
        return
    }
    if(!draft.readable(current,me,scene.host)) {
        LaunchedEffect(draft) {
            // Host mode does not survive a restart, but what was written in it does.
            if(g.keptBy(me) && draft.readable(current,me,true)) {
                vm.keepDraft(draft)
                report(t("Włącz tryb Gospodarza, aby dokończyć szkic.","Turn on Host mode to finish the draft."))
            } else {
                vm.closeDraft(draft)
                report(t("Brak dostępu do edycji.","Editing access lost."))
            }
        }
        return
    }
    with(draft) {
    val canRemind=can("notify")
    val check=draft.check(current,audience)
    val people=audience.people
    val roles=audience.roles
    val allowed=audience.questees(if(visibility=="role")role else "")
    val chooses=can("target")
    val units=mapOf("" to t("Nigdy","Never"),"hour" to t("Godziny","Hours"),"day" to t("Dni","Days"),"week" to t("Tygodnie","Weeks"),"month" to t("Miesiące","Months"),"year" to t("Co rok","Annually"))
    val latest=remember(draft,current) { current?.takeIf { draft.saved!=null }?.let { EntryDraft(key,it) } }
    // The Host edits it, but it stays from the same person.
    val theirs=current!=null && current.giver!=me
    val gives=can("giver") && !theirs
    val limitsView=can("visibility")
    var seenPage by remember(draft) { mutableStateOf(QuestAudiencePage.CLOSED) }
    var posting by remember(draft) { mutableStateOf(false) }
    val titleFocus=remember { FocusRequester() }
    LaunchedEffect(tray,remindView) { if(tray!=Tray.REMIND || remindView==RemindView.LIST)tidyReminders() }
    fun show(name:String){ manager.clearFocus();tray=if(tray==name || name==Tray.WHEN && tray==Tray.REPEAT) "" else name }
    fun fix(name:String):()->Unit={ manager.clearFocus();tray=name }
    fun writing(){ if(tray.isNotEmpty())tray="" }
    // The first thing that stops saving. Its text replaces "Save", and a tap leads to where it can be fixed.
    val problem=when {
        check.changed -> if(current?.closed==true)Problem(t("Jest już w archiwum","Already archived")) else Problem(t("Zmieniono gdzie indziej · Wczytaj","Changed elsewhere · Reload")){exit(true)}
        title.isBlank() -> Problem(t("Podaj nazwę","Needs a name")){tray="";focusTitle=true}
        check.missingGiver -> Problem(t("Wybierz, od kogo to jest","Choose who it is from"),fix=if(gives)({posting=true}) else null)
        check.missingRole -> Problem(if(roles.isEmpty())t("Brak ról, zmień, kto to widzi","No roles left, change who sees it") else t("Wybierz rolę, która to widzi","Choose which role sees it"),
            fix=if(limitsView)({seenPage=if(roles.isEmpty())QuestAudiencePage.MAIN else QuestAudiencePage.ROLES}) else null)
        check.invalidTarget && target !in people -> Problem(t("Ta osoba nie należy już do Domu","This person is no longer a member"),person=true,fix=fix(Tray.WHO))
        check.invalidTarget -> Problem(if(visibility=="role")t("${scene.name(target)} nie ma roli ${roles[role]}","${scene.name(target)} isn’t in ${roles[role]}") else t("Wybierz inną osobę","Choose someone else"),person=true,fix=fix(Tray.WHO))
        check.missingPerson -> Problem(t("Prywatne zadanie wymaga osoby","A private quest needs a person"),person=true,fix=fix(Tray.WHO))
        check.invalidPeriod -> Problem(t("Powtarzanie: wybierz od 1 do ","Repeat: choose from 1 to ")+repeatLimits[unit],fix=fix(Tray.REPEAT))
        check.invalidReminder -> Problem(t("Przypomnienie wymaga terminu","A reminder needs a deadline"),day=true,fix=fix(Tray.WHEN))
        else -> null
    }
    val badPerson=tried && problem?.person==true
    val badDay=tried && problem?.day==true
    fun save() {
        wheels.settle()
        if(problem!=null) {
            tried=true
            // Without the permission the person cannot be chosen, so there is nothing to open.
            if(!problem.person || chooses)problem.fix?.invoke()
            return
        }
        // The wheels may have just stopped on another time.
        if(!draft.check(current,audience).ok)return
        tidyReminders()
        fun send() {
            // The person may have changed the quest in the meantime, so read it again.
            val before=current
            vm.saveDraft(draft,command(scene.zone.id),before)?.let { saved(it,draft,before) }
        }
        if(current!=null && current.recipient!=target && (current.recipient.isNotEmpty() || current.volunteers(scene.me).isNotEmpty()))handover(current,::send) else send()
    }
    Column(Modifier.fillMaxSize()) {
        Row(full.heightIn(min=60.dp).padding(start=6.dp,end=16.dp),verticalAlignment=Alignment.CenterVertically) {
            IconButton(onClick={exit(false)},modifier=Modifier.semantics { contentDescription=t("Anuluj","Cancel") }) {Glyph("close",21,bold=true)}
            Box(Modifier.weight(1f)) {
                val from=if(giver==me)t("Ty","You") else scene.name(giver)
                Column(Modifier.clip(RoundedCornerShape(10.dp)).then(if(gives)Modifier.clickable(role=Role.DropdownList,onClickLabel=t("Zmień, od kogo to jest","Change who it is from")){manager.clearFocus();posting=true} else Modifier)
                    .heightIn(min=48.dp).padding(horizontal=4.dp),verticalArrangement=Arrangement.Center) {
                    Text(if(current?.repeats==true)t("Edytuj to i następne","Edit this and later") else if(current!=null)t("Edytuj zadanie","Edit quest") else t("Nowe zadanie","New quest"),Modifier.semantics { heading() },fontSize=18.sp,lineHeight=23.sp,fontWeight=FontWeight.Bold,maxLines=2,overflow=TextOverflow.Ellipsis)
                    if(gives || theirs)Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                        Note(if(theirs)t("Od","From") else t("Jako","Posting as"),lines=1)
                        PersonMark(scene,giver,RoundedCornerShape(5.dp),DpSize(17.dp,17.dp),10.5f)
                        Note(from,Modifier.weight(1f,false),LocalContentColor.current,strong=true,lines=1)
                    }
                }
                GiverMenu(scene,people,giver,posting && gives,{posting=false}) {
                    giver=it
                    posting=false
                }
            }
            if(limitsView || visibility!="all")Box(Modifier.guide(Tip.SEEN_BY,limitsView)) { SeenBy(scene,audience,pl,limitsView,seenPage) { page ->
                if(page==QuestAudiencePage.MAIN && seenPage==QuestAudiencePage.CLOSED){manager.clearFocus();tray=""}
                seenPage=page
            } }
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
        val tall=maxHeight
        Column(Modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
        val open=tray.isNotEmpty()
        val remind=canRemind || alarms.isNotEmpty()
        // The card fills the free space above Save.
        val least=(maxHeight-18.dp-70.dp).coerceIn(0.dp,430.dp)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start=16.dp,top=4.dp,end=16.dp,bottom=14.dp)) {
            failure?.let { FieldProblem(problemText(it,pl)) }
            if(latest!=null)LatestVersion(draft,latest,people,roles,units,pl)
            val shape=cardShape
            Column(full.background(c.surfaceContainer,shape).clip(shape).heightIn(min=least).padding(8.dp),verticalArrangement=Arrangement.SpaceBetween) {
                val inner=boxShape
                val quiet=c.outline.copy(alpha=.6f)
                @Composable fun Modifier.edge(on:Boolean,filled:Boolean,bad:Boolean,fill:Color,across:Dp):Modifier=when {
                    on -> ringed(true,if(filled)fill else Color.Transparent,22.dp).padding(horizontal=across-RING-GAP)
                    bad -> dashed(MissingColors.edge,22.dp,2.dp).padding(horizontal=across)
                    filled -> background(fill).padding(horizontal=across)
                    else -> dashed(quiet,22.dp,2.dp).padding(horizontal=across)
                }
                val slot=if(open)58.dp else 64.dp
                val narrow=narrowScreen()
                // Says what the value under it means. Beside the other box there is no room for it to grow with the font.
                @Composable fun caption(text:String,ink:Color)=Text(text,color=ink,fontSize=if(largeText())12.sp else fixedText(11.5f),
                    lineHeight=if(largeText())16.sp else fixedText(15f),fontWeight=FontWeight.Normal,maxLines=2,overflow=TextOverflow.Ellipsis)
                @Composable fun who(modifier:Modifier) {
                    val chosen=target.isNotEmpty() || picked
                    val color=scene.color(target)
                    val ink=if(color!=null)darkInk else if(chosen)c.onSurface else c.onSurfaceVariant
                    Column(modifier.guide(Tip.WHO,chooses).heightIn(min=slot).clip(inner)
                        .clickable(enabled=chooses,role=Role.Button){show(Tray.WHO)}.semantics { contentDescription=t("Kto: ","Who: ")+scene.you(target) }
                        .edge(tray==Tray.WHO,chosen,badPerson,color ?: BoardColors.anyone,if(narrow)9.dp else 11.dp).padding(vertical=if(chosen)5.dp else 0.dp),verticalArrangement=Arrangement.Center) {
                        // In Polish the verb has to agree with "Ty".
                        if(chosen)caption(if(target==me)t("Zadanie zrobisz","Will be done by") else t("To zadanie zrobi","Will be done by"),ink)
                        Row(full.heightIn(min=34.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(if(narrow)6.dp else 8.dp)) {
                        if(target.isEmpty())Glyph("people",if(narrow)20 else 22,ink,true)
                        else if(facePicture(target)!=null)PersonMark(scene,target,RoundedCornerShape(11.dp),DpSize(34.dp,34.dp),17f)
                        else Box(Modifier.size(34.dp).background(darkInk.copy(alpha=.15f),RoundedCornerShape(11.dp)),contentAlignment=Alignment.Center) {
                            Text(scene.name(target).initial(),color=ink,fontSize=fixedText(17f),fontWeight=FontWeight.Bold)
                        }
                        Column(Modifier.weight(1f)) {
                            Text(if(chosen)scene.you(target) else t("Kto?","Who?"),color=ink,fontSize=if(target.isNotEmpty() || !chosen)16.sp else if(narrow)13.sp else 14.sp,lineHeight=21.sp,fontWeight=FontWeight.Bold,maxLines=1,overflow=TextOverflow.Ellipsis)
                            if(!chosen)Text(scene.you(""),color=ink,fontSize=12.5.sp,lineHeight=17.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                        }
                        }
                    }
                }
                @Composable fun time(modifier:Modifier) {
                    val due=dueAt(scene.zone)
                    val past=due!=null && instant(deadline)<=scene.now
                    val ink=if(due==null)c.onSurfaceVariant else if(past)c.error else c.onSurface
                    val rule=if(unit.isEmpty())"" else ruleLabel(unit,every.toIntOrNull() ?: 0,pl)
                    val late=if(fail && due!=null)t("Porażka po terminie","Fails when late") else ""
                    Column(modifier.guide(Tip.DATE,say=if(can("repeat"))"" else t("Ustaw termin","Set when it’s due")).heightIn(min=slot).clip(inner)
                        .clickable(role=Role.Button){show(Tray.WHEN)}.semantics { contentDescription=t("Kiedy","When")
                            stateDescription=listOf(due?.let { dueText(it,scene.today,pl) } ?: t("Bez terminu","No deadline"),rule,late).filter { it.isNotEmpty() }.joinToString(", ") }
                        .edge(tray==Tray.WHEN || tray==Tray.REPEAT,due!=null,badDay,BoardColors.high,if(narrow)11.dp else 14.dp).padding(vertical=if(due!=null)5.dp else 0.dp),verticalArrangement=Arrangement.Center) {
                        if(due!=null)caption(t("Termin","Due"),ink)
                        Row(full.heightIn(min=34.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                        if(due==null)Glyph("calendar",22,ink,true)
                        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(1.dp)) {
                            Text(due?.let { dueText(it,scene.today,pl) } ?: t("Kiedy?","When?"),color=ink,fontSize=if(narrow)15.sp else 16.sp,lineHeight=21.sp,fontWeight=FontWeight.Bold,maxLines=2,overflow=TextOverflow.Ellipsis)
                            if(rule.isNotEmpty() || late.isNotEmpty())Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)) {
                                for((symbol,text) in listOf("repeat" to rule,"deadline" to late))if(text.isNotEmpty())Row(if(symbol=="repeat" || rule.isEmpty())Modifier.weight(1f,false) else Modifier,verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                                    Glyph(symbol,14,c.primary,true)
                                    if(symbol=="repeat" || rule.isEmpty())Text(text,color=c.primary,fontSize=12.5.sp,lineHeight=17.sp,fontWeight=FontWeight.Medium,maxLines=1,overflow=TextOverflow.Ellipsis)
                                }
                            } else if(due==null)Text(t("Bez terminu","No deadline"),color=ink,fontSize=12.5.sp,lineHeight=17.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                        }
                        }
                    }
                }
                Column(full) {
                if(largeText())Column(verticalArrangement=Arrangement.spacedBy(8.dp)){who(full);time(full)}
                else Row(Modifier.height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(8.dp)){who(Modifier.weight(1f).fillMaxHeight());time(Modifier.weight(if(narrow)1.35f else 1.5f).fillMaxHeight())}
                Column(full.padding(start=10.dp,top=if(open)6.dp else 10.dp,end=2.dp,bottom=8.dp)) {
                    // The keyboard would keep the first guide away.
                    val guided=LocalGuides.current?.let { it.run!=null || it.fresh(GuidePlace.FORM) }==true
                    LaunchedEffect(draft,focusTitle,guided) { if(focusTitle && !guided){ titleFocus.requestFocus();focusTitle=false } }
                    PlainField(title,t("Co jest do zrobienia?","What needs doing?"),t("Nazwa","Title"),if(open)23 else 27,
                        full.focusRequester(titleFocus).onFocusChanged { if(it.isFocused)writing() },true,hintColor=if(tried && title.isBlank())MissingColors.hint else c.onSurfaceVariant,most=if(open)2 else 6,
                        options=KeyboardOptions(capitalization=KeyboardCapitalization.Sentences,imeAction=ImeAction.Done),actions=KeyboardActions(onDone={manager.clearFocus()})) { title=titleText(it) }
                    PlainField(description,t("Dodaj opis","Add a description"),t("Opis","Description"),16,
                        full.heightIn(min=40.dp).onFocusChanged { if(it.isFocused)writing() },most=if(open)1 else 6) { description=it.limitText(5000) }
                }
                }
                if(remind)Box(Modifier.guide(Tip.REMIND,canRemind)) { ReminderRows(scene,canRemind) }
            }
            val ready=problem==null
            Box(full.padding(top=16.dp).heightIn(min=54.dp).clip(CircleShape).background(if(ready)c.primary else c.surfaceContainer)
                .clickable(enabled=problem==null || !check.changed || problem.fix!=null,role=Role.Button){save()}.semantics { if(!ready)liveRegion=LiveRegionMode.Polite }.padding(horizontal=16.dp,vertical=8.dp),contentAlignment=Alignment.Center) {
                Text(problem?.text ?: t("Zapisz","Save"),color=if(ready)c.onPrimary else c.outline,fontSize=17.sp,lineHeight=22.sp,
                    fontWeight=if(ready)FontWeight.Bold else FontWeight.SemiBold,textAlign=TextAlign.Center)
            }
        }
        }
        val sheet=RoundedCornerShape(topStart=30.dp,topEnd=30.dp)
        // The keyboard leaves little room, and the field being typed in is in the tray.
        Column(full.animateContentSize(tween(240))) { if(tray.isNotEmpty())Column(full.heightIn(max=tall*(if(tall<400.dp).85f else .62f)).clip(sheet).background(c.surfaceContainer)) {
            Row(full.heightIn(min=54.dp).padding(start=if(tray==Tray.REPEAT || tray==Tray.REMIND && canGoBack())11.dp else 18.dp,top=6.dp,end=11.dp),verticalAlignment=Alignment.CenterVertically) {
                if(tray==Tray.REPEAT)RoundIcon("left",t("Wróć do terminu","Back to the deadline")){tray=Tray.WHEN}
                else if(tray==Tray.REMIND && canGoBack())RoundIcon("left",t("Wróć do przypomnień","Back to reminders")){reminderBack()}
                Text(when(tray) {
                    Tray.WHO -> t("Kto to zrobi?","Who does it?")
                    Tray.WHEN -> t("Na kiedy?","When is it due?")
                    Tray.REPEAT -> t("Jak często?","How often?")
                    else -> reminderTitle(pl)
                },Modifier.weight(1f).padding(start=if(tray==Tray.REPEAT || tray==Tray.REMIND && canGoBack())5.dp else 0.dp).semantics { heading() },fontSize=17.sp,fontWeight=FontWeight.Bold)
                @Composable fun bin(label:String,click:()->Unit)=RoundIcon("bin",label,18,click=click)
                val now=scene.now.atZone(scene.zone)
                val edited=reminding
                if(tray==Tray.WHEN && deadline.isNotEmpty())bin(t("Usuń termin","Remove deadline")){wheels.settle();clearDue(now)}
                if(tray==Tray.REPEAT && unit.isNotEmpty())bin(t("Nie powtarzaj","Stop repeating")){wheels.settle();clearRepeat(now)}
                if(tray==Tray.REMIND && remindView==RemindView.EDIT && edited!=null)bin(t("Usuń przypomnienie","Remove reminder")) {
                    dropReminder(edited);reminding=null
                    if(!remindBack || alarms.isEmpty() || !reminderBack())tray=""
                }
                RoundIcon("down",t("Ukryj wybór","Hide choices")){tray=""}
            }
            Column(full.verticalScroll(rememberScrollState()).padding(start=16.dp,end=16.dp,bottom=20.dp)) {
                when(tray) {
                    Tray.WHO -> {
                        // The role also limits who can do the quest. The tray stays, so the people change in view.
                        if(visibility=="role" && role in roles)Row(full.clip(RoundedCornerShape(12.dp)).clickable(enabled=limitsView,role=Role.Button){seenPage=QuestAudiencePage.MAIN}.heightIn(min=44.dp),
                            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)) {
                            Text(t("Możesz wybrać tylko osoby z rolą","You can only pick people from"),Modifier.weight(1f,false),fontSize=13.5.sp,lineHeight=18.sp,color=c.onSurfaceVariant)
                            RoleDot(audience.colors[role])
                            Detail(roles[role].orEmpty(),Modifier.widthIn(max=if(largeText())160.dp else 104.dp),LocalContentColor.current,strong=true,lines=1)
                        }
                        PersonTray(scene,listOf("")+allowed.keys.sortedBy { it!=me },if(target.isEmpty() && !picked)null else target) { target=it;picked=true }
                    }
                    Tray.WHEN -> DueTray(scene,wheels,can("repeat")){tray=Tray.REPEAT}
                    Tray.REPEAT -> RepeatTray(scene,wheels,current)
                    Tray.REMIND -> RemindTray(vm,h,scene,canRemind)
                }
            }
        } }
        }
        }
    }
    }
}
