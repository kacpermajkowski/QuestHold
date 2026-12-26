package app.questhold

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.ui.graphics.SolidColor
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

// A text without a frame, as if written on the card.
@Composable
internal fun PlainField(value:String,hint:String,label:String,size:Int,modifier:Modifier=Modifier,bold:Boolean=false,single:Boolean=false,
                       hintColor:Color=MaterialTheme.colorScheme.onSurfaceVariant,most:Int=6,
                       options:KeyboardOptions=KeyboardOptions(capitalization=KeyboardCapitalization.Sentences),actions:KeyboardActions=KeyboardActions.Default,change:(String)->Unit) {
    val c=MaterialTheme.colorScheme
    val style=MaterialTheme.typography.bodyLarge.copy(color=c.onSurface,fontSize=size.sp,fontWeight=if(bold)FontWeight.Bold else FontWeight.Normal)
    BasicTextField(value,change,modifier.semantics { contentDescription=label },textStyle=style,singleLine=single,maxLines=if(single)1 else most,cursorBrush=SolidColor(c.primary),
        keyboardOptions=options,keyboardActions=actions,decorationBox={ field ->
            Box(Modifier.padding(vertical=6.dp),contentAlignment=Alignment.CenterStart) {
                if(value.isEmpty())Text(hint,style=style.copy(color=hintColor),maxLines=if(single)1 else 2,overflow=TextOverflow.Ellipsis)
                field()
            }
        })
}

private const val PAGE_CLOSED=0
private const val PAGE_MAIN=1
private const val PAGE_ROLES=2

@Composable
private fun RoleDot(color:Color?)=Box(Modifier.size(11.dp).background(color ?: MaterialTheme.colorScheme.outline,CircleShape))

@Composable
private fun SheetMenu(open:Boolean,close:()->Unit,content:@Composable ColumnScope.()->Unit) {
    val c=MaterialTheme.colorScheme
    DropdownMenu(open,close,Modifier.width(216.dp),offset=DpOffset(0.dp,4.dp),shape=RoundedCornerShape(15.dp),containerColor=if(boardColors().dark)boardColors().high else c.surface,
        border=BorderStroke(1.dp,c.outlineVariant),content=content)
}
@Composable
private fun SheetRow(label:String,chosen:Boolean,mark:@Composable ()->Unit,end:String=if(chosen)"check" else "",detail:String="",click:()->Unit) {
    val c=MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(horizontal=5.dp).clip(RoundedCornerShape(11.dp)).background(if(chosen)c.primaryContainer else Color.Transparent)
        .clickable(role=Role.Button,onClick=click).semantics { selected=chosen }.heightIn(min=46.dp).padding(horizontal=12.dp,vertical=6.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(11.dp)) {
        Box(Modifier.width(19.dp),contentAlignment=Alignment.Center){mark()}
        Text(label,Modifier.weight(1f),fontSize=15.sp,lineHeight=20.sp,fontWeight=if(chosen)FontWeight.Bold else FontWeight.Medium,maxLines=2,overflow=TextOverflow.Ellipsis)
        if(detail.isNotEmpty())Text(detail,Modifier.widthIn(max=76.dp),fontSize=13.sp,color=c.onSurfaceVariant,maxLines=1,overflow=TextOverflow.Ellipsis)
        if(end.isNotEmpty())Glyph(end,17,if(end=="check")c.primary else c.onSurfaceVariant,true)
    }
}

// Who sees the entry: the current choice, and its menu underneath. The roles are its second page.
@Composable
private fun EntryDraft.SeenBy(audience:EntryAudience,pl:Boolean,usable:Boolean,page:Int,turn:(Int)->Unit) {
    val c=MaterialTheme.colorScheme
    fun t(p:String,e:String)=if(pl)p else e
    val everyone=t("Wszyscy","Everyone")
    val private=t("Prywatne","Private")
    val now=when(visibility){"all"->everyone;"private"->private;else->audience.roles[role] ?: t("Wybierz rolę","Choose a role")}
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        if(!largeText())Text(t("Widzi","Seen by"),fontSize=13.sp,lineHeight=18.sp,fontWeight=FontWeight.Medium,color=c.onSurfaceVariant)
        Box {
            Box(Modifier.heightIn(min=48.dp).clip(RoundedCornerShape(10.dp)).clickable(enabled=usable,role=Role.DropdownList){turn(PAGE_MAIN)}
                .semantics { contentDescription=t("Widzi: ","Seen by: ")+now },contentAlignment=Alignment.Center) {
                Row(Modifier.heightIn(min=36.dp).background(boardColors().high,RoundedCornerShape(10.dp)).padding(horizontal=9.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    if(visibility=="role")RoleDot(audience.colors[role]) else Glyph(if(visibility=="private")"lock" else "people",16,c.primary,true)
                    Text(now,Modifier.widthIn(max=118.dp),fontSize=14.sp,lineHeight=18.sp,fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis)
                }
            }
            SheetMenu(page!=PAGE_CLOSED,{turn(PAGE_CLOSED)}) {
                if(page==PAGE_ROLES) {
                    SheetRow(t("Rola","Role"),false,{Glyph("left",17,c.onSurfaceVariant,true)}){turn(PAGE_MAIN)}
                    HorizontalDivider(Modifier.padding(horizontal=13.dp,vertical=5.dp),color=c.outlineVariant)
                    for((id,name) in audience.roles)SheetRow(name,visibility=="role" && role==id,{RoleDot(audience.colors[id])}){visibility="role";role=id;turn(PAGE_CLOSED)}
                } else {
                    SheetRow(everyone,visibility=="all",{Glyph("people",18,if(visibility=="all")c.primary else c.onSurfaceVariant)}){visibility="all";turn(PAGE_CLOSED)}
                    SheetRow(private,visibility=="private",{Glyph("lock",18,if(visibility=="private")c.primary else c.onSurfaceVariant)}){visibility="private";turn(PAGE_CLOSED)}
                    if(audience.roles.isNotEmpty())SheetRow(t("Rola","Role"),visibility=="role",{Glyph("shield",18,if(visibility=="role")c.primary else c.onSurfaceVariant)},"right",
                        if(visibility=="role")audience.roles[role].orEmpty() else ""){turn(PAGE_ROLES)}
                }
            }
        }
    }
}

// What is missing is marked only after an attempt to save, in a quiet red.
private class MissingColors(val edge:Color,val hint:Color)
@Composable private fun missingColors()=if(boardColors().dark)MissingColors(Color(0xFF94736D),Color(0xFFB08F88)) else MissingColors(Color(0xFFBE8F87),Color(0xFF96635A))

// The form of a quest. It looks like the finished card, and each part opens its choices underneath.
@Composable
internal fun EntryEditor(vm:AccountModel,g:JSONObject,scene:BoardScene,draft:EntryDraft,entries:List<Entry>,audience:EntryAudience,loaded:Boolean,
                         can:(String)->Boolean,report:(String)->Unit,reload:(Entry)->Unit,
                         handover:(Entry,()->Unit)->Unit,saved:(String,EntryDraft,Entry?)->Unit) {
    val pl=scene.pl
    val me=scene.me
    val h=g.value("id")
    val c=MaterialTheme.colorScheme
    val board=boardColors()
    val missing=missingColors()
    val full=Modifier.fillMaxWidth()
    fun t(p:String,e:String)=if(pl)p else e
    val current=entries.find { it.id==draft.entryId }
    val manager=LocalFocusManager.current
    val wheels=remember(draft) { WheelGroup() }
    var discard by remember(draft) { mutableStateOf(false) }
    var latestWanted by remember(draft) { mutableStateOf(false) }
    fun leave() {
        report("")
        if(latestWanted && current!=null && !current.closed && draft.readable(current,me))reload(current) else vm.closeDraft(draft)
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
    if(discard)AlertDialog(onDismissRequest={discard=false},
        title={Text(if(latestWanted)t("Odrzucić zmiany i wczytać nową wersję?","Discard changes and load the latest version?") else t("Zachować szkic?","Keep a draft?"))},
        text=if(latestWanted)null else ({Text(t("Szkic będzie czekał na górze tablicy, tylko na tym urządzeniu.","The draft will wait at the top of the board, only on this device."))}),
        confirmButton={
            val sending=draft.description.uploading || draft.uploadingAudio
            if(latestWanted)TextButton(onClick={discard=false;leave()}){Text(t("Odrzuć","Discard"),color=c.error)}
            // A file still being sent would be missing from the draft.
            else TextButton(enabled=!sending,onClick={discard=false;report("");vm.keepDraft(draft)}){Text(if(sending)t("Wysyłanie pliku…","Uploading file…") else t("Zachowaj szkic","Keep draft"))}
        },
        dismissButton={
            if(latestWanted)TextButton(onClick={discard=false}){Text(t("Wróć","Go back"))}
            else TextButton(onClick={discard=false;leave()}){Text(t("Odrzuć","Discard"),color=c.error)}
        })
    if(draft.entryId.isNotBlank() && !loaded) {
        Column(full.padding(16.dp)) {
            LinearProgressIndicator(full)
            Text(t("Sprawdzanie dostępu…","Checking access…"),Modifier.padding(vertical=12.dp),fontSize=14.sp)
            TextButton(onClick={exit(false)}){Text(t("Zamknij","Close"))}
        }
        return
    }
    if(!draft.readable(current,me)) {
        LaunchedEffect(draft){vm.closeDraft(draft);report(t("Brak dostępu do edycji.","Editing access lost."))}
        return
    }
    with(draft) {
    val canRemind=can("notify") || can("lasting")
    val check=draft.check(current,audience,canRemind)
    val people=audience.people
    val roles=audience.roles
    val allowed=audience.questees(if(visibility=="role")role else "")
    val chooses=can("target")
    val units=mapOf("" to t("Nigdy","Never"),"hour" to t("Godziny","Hours"),"day" to t("Dni","Days"),"week" to t("Tygodnie","Weeks"),"month" to t("Miesiące","Months"),"year" to t("Co rok","Annually"))
    val latest=remember(draft,current) { current?.takeIf { draft.saved!=null }?.let { EntryDraft(key,it,false) } }
    val gives=can("giver")
    val limitsView=can("visibility")
    var seenPage by remember(draft) { mutableIntStateOf(PAGE_CLOSED) }
    var posting by remember(draft) { mutableStateOf(false) }
    val titleFocus=remember { FocusRequester() }
    // A single text is edited in place. Several texts and files stay in a list above the field.
    LaunchedEffect(draft) { if(description.items.size==1 && description.items[0].file==null && description.editing<0 && description.draft.isEmpty()) {
        description.editing=0;description.draft=description.items[0].text
    } }
    LaunchedEffect(tray,remindView) { if(tray!=Tray.REMIND || remindView==RemindView.LIST)tidyReminders() }
    fun show(name:String){ manager.clearFocus();tray=if(tray==name || name==Tray.WHEN && tray==Tray.REPEAT) "" else name }
    fun fix(name:String):()->Unit={ manager.clearFocus();tray=name }
    fun writing(){ if(tray.isNotEmpty())tray="" }
    val busy=description.uploading || uploadingAudio
    // The first thing that stops saving. Its text replaces "Save", and a tap leads to where it can be fixed.
    val problem=when {
        check.changed -> if(current?.closed==true)Problem(t("Jest już w archiwum","Already archived")) else Problem(t("Zmieniono gdzie indziej · Wczytaj","Changed elsewhere · Reload")){exit(true)}
        title.isBlank() -> Problem(t("Podaj nazwę","Needs a name")){tray="";focusTitle=true}
        check.missingGiver -> Problem(t("Wybierz, od kogo to jest","Choose who it is from"),fix=if(gives)({posting=true}) else null)
        check.missingRole -> Problem(if(roles.isEmpty())t("Brak ról, zmień, kto to widzi","No roles left, change who sees it") else t("Wybierz rolę, która to widzi","Choose which role sees it"),
            fix=if(limitsView)({seenPage=if(roles.isEmpty())PAGE_MAIN else PAGE_ROLES}) else null)
        check.invalidTarget && target !in people -> Problem(t("Tej osoby nie ma już w Holdzie","This person left the Hold"),person=true,fix=fix(Tray.WHO))
        check.invalidTarget -> Problem(if(visibility=="role")t("${scene.name(target)} nie ma roli ${roles[role]}","${scene.name(target)} isn’t in ${roles[role]}") else t("Wybierz inną osobę","Choose someone else"),person=true,fix=fix(Tray.WHO))
        check.missingPerson -> Problem(t("Prywatne zadanie wymaga osoby","A private quest needs a person"),person=true,fix=fix(Tray.WHO))
        check.invalidPeriod -> Problem(t("Powtarzanie: wybierz od 1 do ","Repeat: choose from 1 to ")+repeatLimits[unit],fix=fix(Tray.REPEAT))
        check.invalidReminder && alarms.any { it.optBoolean("only") } && target.isEmpty() -> Problem(t("Przypomnienie wymaga osoby","A reminder needs a person"),person=true,fix=fix(Tray.WHO))
        check.invalidReminder -> Problem(t("Przypomnienie wymaga terminu","A reminder needs a deadline"),day=true,fix=fix(Tray.WHEN))
        check.pendingNote -> Problem(t("Dodaj przypomnienie lub wyczyść treść","Add the reminder or clear its message")){remindView=RemindView.CUSTOM;reminding=null;tray=Tray.REMIND}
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
        if(!draft.check(current,audience,canRemind).ok)return
        tidyReminders()
        fun send() {
            // The person may have changed the quest in the meantime, so read it again.
            val before=current
            vm.saveDraft(draft,command(scene.zone.id))?.let { saved(it,draft,before) }
        }
        if(current!=null && current.recipient!=target && (current.recipient.isNotEmpty() || current.volunteers(scene.me).isNotEmpty()))handover(current,::send) else send()
    }
    Column(Modifier.fillMaxSize()) {
        Row(full.heightIn(min=60.dp).padding(start=6.dp,end=16.dp),verticalAlignment=Alignment.CenterVertically) {
            IconButton(onClick={exit(false)},modifier=Modifier.semantics { contentDescription=t("Anuluj","Cancel") }) {Glyph("close",22)}
            Box(Modifier.weight(1f)) {
                val from=if(giver==me)t("Ty","You") else scene.name(giver)
                Column(Modifier.clip(RoundedCornerShape(10.dp)).then(if(gives)Modifier.clickable(role=Role.DropdownList,onClickLabel=t("Zmień, od kogo to jest","Change who it is from")){manager.clearFocus();posting=true} else Modifier)
                    .heightIn(min=48.dp).padding(horizontal=4.dp),verticalArrangement=Arrangement.Center) {
                    Text(if(current!=null)t("Edytuj zadanie","Edit quest") else t("Nowe zadanie","New quest"),Modifier.semantics { heading() },fontSize=18.sp,lineHeight=23.sp,fontWeight=FontWeight.Bold,maxLines=2,overflow=TextOverflow.Ellipsis)
                    if(gives)Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                        Text(t("Jako","Posting as"),fontSize=13.sp,lineHeight=18.sp,color=c.onSurfaceVariant,maxLines=1)
                        PersonMark(scene,giver,RoundedCornerShape(5.dp),DpSize(17.dp,17.dp),10.5f)
                        Text(from,Modifier.weight(1f,false),fontSize=13.sp,lineHeight=18.sp,fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis)
                    }
                }
                SheetMenu(posting && gives,{posting=false}) {
                    for((id,name) in people)SheetRow(if(id==me)t("Ty","You") else name,id==giver,{PersonMark(scene,id,RoundedCornerShape(8.dp),DpSize(26.dp,26.dp),13f,Modifier.requiredSize(26.dp))}) {
                        giver=id
                        posting=false
                    }
                }
            }
            if(limitsView || visibility!="all")SeenBy(audience,pl,limitsView,seenPage) { page ->
                if(page==PAGE_MAIN && seenPage==PAGE_CLOSED){manager.clearFocus();tray=""}
                seenPage=page
            }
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
            val shape=RoundedCornerShape(20.dp)
            Column(full.background(c.surfaceContainer,shape).border(1.dp,c.outlineVariant,shape).clip(shape).heightIn(min=least).padding(8.dp),verticalArrangement=Arrangement.SpaceBetween) {
                val inner=RoundedCornerShape(13.dp)
                val quiet=c.outline.copy(alpha=.6f)
                fun edge(on:Boolean,filled:Boolean,bad:Boolean):Modifier=when {
                    on -> Modifier.border(2.dp,c.primary,inner)
                    bad -> Modifier.dashed(missing.edge,13.dp,2.dp)
                    filled -> Modifier
                    else -> Modifier.dashed(quiet,13.dp,2.dp)
                }
                val slot=if(open)58.dp else 64.dp
                @Composable fun who(modifier:Modifier) {
                    val chosen=target.isNotEmpty() || picked
                    val color=scene.color(target)
                    val ink=if(color!=null)darkInk else if(chosen)c.onSurface else c.onSurfaceVariant
                    val everyone=t("Wszyscy","Everyone")
                    Row(modifier.heightIn(min=slot).clip(inner).background(if(!chosen)Color.Transparent else color?.soft ?: board.anyone).then(edge(tray==Tray.WHO,chosen,badPerson))
                        .clickable(enabled=chooses,role=Role.Button){show(Tray.WHO)}.semantics { contentDescription=t("Kto: ","Who: ")+if(target.isEmpty())everyone else scene.you(target) }
                        .padding(horizontal=9.dp,vertical=6.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        if(target.isEmpty())Glyph("people",22,ink)
                        else if(facePicture(target)!=null)PersonMark(scene,target,RoundedCornerShape(11.dp),DpSize(34.dp,34.dp),17f)
                        else Box(Modifier.size(34.dp).background(darkInk.copy(alpha=.15f),RoundedCornerShape(11.dp)),contentAlignment=Alignment.Center) {
                            Text(scene.name(target).trim().take(1).uppercase(),color=ink,fontSize=fixedText(17f),fontWeight=FontWeight.Bold)
                        }
                        Column(Modifier.weight(1f)) {
                            Text(if(target.isNotEmpty())scene.you(target) else if(chosen)everyone else t("Kto?","Who?"),color=ink,fontSize=16.sp,lineHeight=21.sp,fontWeight=FontWeight.Bold,maxLines=1,overflow=TextOverflow.Ellipsis)
                            if(!chosen)Text(everyone,color=ink,fontSize=12.5.sp,lineHeight=17.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                        }
                    }
                }
                @Composable fun time(modifier:Modifier) {
                    val due=dueAt(scene.zone)
                    val past=due!=null && instant(deadline)<=scene.now
                    val ink=if(due==null)c.onSurfaceVariant else if(past)c.error else c.onSurface
                    val rule=if(unit.isEmpty())"" else ruleLabel(unit,every.toIntOrNull() ?: 0,pl)
                    val late=if(fail && due!=null)t("Porażka po terminie","Fails when late") else ""
                    Row(modifier.heightIn(min=slot).clip(inner).background(if(due==null)Color.Transparent else board.high).then(edge(tray==Tray.WHEN || tray==Tray.REPEAT,due!=null,badDay))
                        .clickable(role=Role.Button){show(Tray.WHEN)}.semantics { contentDescription=t("Kiedy","When")
                            stateDescription=listOf(due?.let { dueText(it,scene.today,pl) } ?: t("Bez terminu","No deadline"),rule,late).filter { it.isNotEmpty() }.joinToString(", ") }
                        .padding(horizontal=11.dp,vertical=6.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                        if(due==null)Glyph("calendar",22,ink)
                        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(1.dp)) {
                            Text(due?.let { dueText(it,scene.today,pl) } ?: t("Kiedy?","When?"),color=ink,fontSize=16.sp,lineHeight=21.sp,fontWeight=FontWeight.Bold,maxLines=if(largeText())2 else 1,overflow=TextOverflow.Ellipsis)
                            if(rule.isNotEmpty() || late.isNotEmpty())Row(horizontalArrangement=Arrangement.spacedBy(9.dp)) {
                                for((symbol,text) in listOf("repeat" to rule,"failed" to late))if(text.isNotEmpty())Row(Modifier.weight(1f,false),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                                    Glyph(symbol,13,c.primary,true)
                                    Text(text,color=c.primary,fontSize=12.5.sp,lineHeight=17.sp,fontWeight=FontWeight.Medium,maxLines=1,overflow=TextOverflow.Ellipsis)
                                }
                            } else if(due==null)Text(t("Bez terminu","No deadline"),color=ink,fontSize=12.5.sp,lineHeight=17.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                        }
                    }
                }
                Column(full) {
                if(largeText())Column(verticalArrangement=Arrangement.spacedBy(8.dp)){who(full);time(full)}
                else Row(Modifier.height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(8.dp)){who(Modifier.weight(1f).fillMaxHeight());time(Modifier.weight(1.5f).fillMaxHeight())}
                Column(full.padding(start=10.dp,top=if(open)6.dp else 10.dp,end=2.dp,bottom=8.dp)) {
                    LaunchedEffect(draft,focusTitle) { if(focusTitle){ if(title.isBlank())titleFocus.requestFocus();focusTitle=false } }
                    PlainField(title,t("Co jest do zrobienia?","What needs doing?"),t("Nazwa","Title"),if(open)23 else 27,
                        full.focusRequester(titleFocus).onFocusChanged { if(it.isFocused)writing() },true,hintColor=if(tried && title.isBlank())missing.hint else c.onSurfaceVariant,most=if(open)2 else 6,
                        options=KeyboardOptions(capitalization=KeyboardCapitalization.Sentences,imeAction=ImeAction.Done),actions=KeyboardActions(onDone={manager.clearFocus()})) { title=it.replace("\n"," ").take(100) }
                    description.Editor(vm,h,pl,can("attach"),open,::writing)
                }
                }
                if(remind)ReminderRows(scene,canRemind,can("notify"))
            }
            val ready=problem==null && !busy
            Box(full.padding(top=16.dp).heightIn(min=54.dp).clip(RoundedCornerShape(16.dp)).background(if(ready)c.primary else c.surfaceContainer)
                .clickable(enabled=!busy && (problem==null || !check.changed || problem.fix!=null),role=Role.Button){save()}.semantics { if(!ready)liveRegion=LiveRegionMode.Polite }.padding(horizontal=16.dp,vertical=8.dp),contentAlignment=Alignment.Center) {
                Text(if(busy)t("Wysyłanie pliku…","Uploading the file…") else problem?.text ?: t("Zapisz","Save"),color=if(ready)c.onPrimary else if(board.dark)c.outline else c.onSurfaceVariant,fontSize=17.sp,lineHeight=22.sp,
                    fontWeight=if(ready)FontWeight.Bold else FontWeight.SemiBold,textAlign=TextAlign.Center)
            }
        }
        }
        val sheet=RoundedCornerShape(topStart=20.dp,topEnd=20.dp)
        // The keyboard leaves little room, and the field being typed in is in the tray.
        Column(full.animateContentSize(tween(240))) { if(tray.isNotEmpty())Column(full.heightIn(max=tall*(if(tall<400.dp).85f else .62f)).clip(sheet).background(c.surfaceContainer).border(1.dp,c.outlineVariant,sheet)) {
            Row(full.heightIn(min=52.dp).padding(start=if(tray==Tray.REPEAT || tray==Tray.REMIND && canGoBack())4.dp else 16.dp,top=4.dp,end=4.dp),verticalAlignment=Alignment.CenterVertically) {
                if(tray==Tray.REPEAT)IconButton(onClick={tray=Tray.WHEN},modifier=Modifier.semantics { contentDescription=t("Wróć do terminu","Back to the deadline") }){Glyph("left",19,bold=true)}
                else if(tray==Tray.REMIND && canGoBack())IconButton(onClick={reminderBack()},modifier=Modifier.semantics { contentDescription=t("Wróć do przypomnień","Back to reminders") }){Glyph("left",19,bold=true)}
                Text(when(tray) {
                    Tray.WHO -> t("Kto to zrobi?","Who does it?")
                    Tray.WHEN -> t("Na kiedy?","When is it due?")
                    Tray.REPEAT -> t("Jak często?","How often?")
                    else -> reminderTitle(pl)
                },Modifier.weight(1f).semantics { heading() },fontSize=16.sp,fontWeight=FontWeight.Bold)
                @Composable fun bin(label:String,click:()->Unit)=IconButton(onClick=click,modifier=Modifier.semantics { contentDescription=label }){Glyph("bin",19,c.onSurfaceVariant)}
                val now=scene.now.atZone(scene.zone)
                val edited=reminding
                if(tray==Tray.WHEN && deadline.isNotEmpty())bin(t("Usuń termin","Remove deadline")){wheels.settle();clearDue(now)}
                if(tray==Tray.REPEAT && unit.isNotEmpty())bin(t("Nie powtarzaj","Stop repeating")){wheels.settle();clearRepeat(now)}
                if(tray==Tray.REMIND && remindView==RemindView.EDIT && edited!=null)bin(t("Usuń przypomnienie","Remove reminder")) {
                    dropReminder(edited);reminding=null
                    if(!remindBack || alarms.isEmpty() || !reminderBack())tray=""
                }
                IconButton(onClick={tray=""},modifier=Modifier.semantics { contentDescription=t("Ukryj wybór","Hide choices") }){Glyph("down",22)}
            }
            Column(full.verticalScroll(rememberScrollState()).padding(start=16.dp,end=16.dp,bottom=20.dp)) {
                when(tray) {
                    Tray.WHO -> {
                        // The role also limits who can do the quest. The tray stays, so the people change in view.
                        if(visibility=="role" && role in roles)Row(full.clip(RoundedCornerShape(10.dp)).clickable(enabled=limitsView,role=Role.Button){seenPage=PAGE_MAIN}.heightIn(min=44.dp),
                            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)) {
                            Text(t("Możesz wybrać tylko osoby z rolą","You can only pick people from"),Modifier.weight(1f,false),fontSize=14.sp,lineHeight=19.sp,color=c.onSurfaceVariant)
                            RoleDot(audience.colors[role])
                            Text(roles[role].orEmpty(),Modifier.weight(.6f,false),fontSize=14.sp,lineHeight=19.sp,fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis)
                        }
                        PersonTray(scene,listOf("")+allowed.keys.sortedBy { it!=me },if(target.isEmpty() && !picked)null else target) { target=it;picked=true }
                    }
                    Tray.WHEN -> DueTray(scene,wheels,can("repeat")){tray=Tray.REPEAT}
                    Tray.REPEAT -> RepeatTray(scene,wheels,current)
                    Tray.REMIND -> RemindTray(vm,h,scene,can)
                }
            }
        } }
        }
        }
    }
    }
}

@Composable
private fun PersonTray(scene:BoardScene,ids:List<String>,chosen:String?,choose:(String)->Unit) {
    val c=MaterialTheme.colorScheme
    val pl=scene.pl
    var query by remember { mutableStateOf("") }
    val all=ids
    fun label(id:String)=if(id.isEmpty())scene.t("Wszyscy","Everyone") else scene.you(id)
    if(all.size>16)SearchField(query,if(pl)"Szukaj" else "Search",pl,Modifier.fillMaxWidth().padding(vertical=4.dp)){query=it}
    // A large Hold shows the first people, and the search finds the rest.
    val ids=if(all.size<=16)all else matchingChoices(all.associateWith(::label),chosen.orEmpty(),query).take(48)
    if(ids.isEmpty())Text(if(pl)"Brak wyników" else "No matches",Modifier.padding(vertical=16.dp),color=c.onSurfaceVariant)
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top=4.dp)) {
        val columns=(maxWidth/(if(largeText())96.dp else 62.dp)).toInt().coerceIn(1,maxOf(1,minOf(ids.size,8)))
        Column(verticalArrangement=Arrangement.spacedBy(12.dp)) {
            for(line in ids.chunked(columns))Row {
                for(id in line)Column(Modifier.weight(1f).clip(RoundedCornerShape(13.dp)).clickable(role=Role.Button){choose(id)}
                    .semantics(mergeDescendants=true) { selected=id==chosen }.padding(vertical=5.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                    val on=id==chosen
                    Box(Modifier.then(if(on)Modifier.border(2.dp,c.primary,RoundedCornerShape(18.dp)) else Modifier).padding(5.dp)){PersonMark(scene,id,RoundedCornerShape(13.dp),DpSize(44.dp,44.dp),17f)}
                    Text(label(id),fontSize=13.sp,lineHeight=17.sp,maxLines=1,overflow=TextOverflow.Ellipsis,color=if(on)c.onSurface else c.onSurfaceVariant,fontWeight=if(on)FontWeight.Bold else FontWeight.Medium)
                }
                repeat(columns-line.size){Spacer(Modifier.weight(1f))}
            }
        }
    }
}
