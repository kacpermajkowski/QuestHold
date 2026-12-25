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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import org.json.JSONObject

// The choices under the form. Empty when none is open.
private object Tray { const val WHO="who";const val WHEN="when";const val REPEAT="repeat";const val REMIND="remind";const val REWARD="reward";const val PENALTY="penalty" }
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

@Composable
private fun Pick(label:String,on:Boolean,modifier:Modifier=Modifier,description:String=label,enabled:Boolean=true,click:()->Unit) {
    val c=MaterialTheme.colorScheme
    Box(modifier.heightIn(min=44.dp).clip(RoundedCornerShape(12.dp)).background(if(on)c.primary else boardColors().high).clickable(enabled=enabled,role=Role.Button,onClick=click)
        .semantics { contentDescription=description;selected=on }.padding(horizontal=8.dp,vertical=6.dp),contentAlignment=Alignment.Center) {
        Text(label,color=if(on)c.onPrimary else c.onSurface,fontSize=14.sp,lineHeight=18.sp,fontWeight=if(on)FontWeight.Bold else FontWeight.Medium,textAlign=TextAlign.Center)
    }
}

@Composable
private fun Small(label:String)=Text(label,Modifier.padding(top=12.dp,bottom=6.dp),fontSize=13.sp,lineHeight=18.sp,fontWeight=FontWeight.SemiBold,color=MaterialTheme.colorScheme.onSurfaceVariant)

private const val MOST_DAYS=30

// How long a reward or penalty lasts and who starts it.
@Composable
private fun EntryDraft.Terms(reward:Boolean,scene:BoardScene) {
    val c=MaterialTheme.colorScheme
    fun t(p:String,e:String)=if(scene.pl)p else e
    val quest=key.kind=="quest"
    val stored=if(reward)validity else duration
    val mode=if(reward)rewardStart else penaltyStart
    fun set(days:String) {
        val value=if(days==ENDLESS || days.isEmpty())days else if(reward)days else (days.toLong()*DAY).toString()
        if(reward)validity=value else duration=value
    }
    val days=if(reward || stored==ENDLESS || stored.isEmpty())stored else (stored.toLong()/DAY).toString()
    val name=if(reward && mode=="them")t("Czas na odbiór","Time to redeem") else t("Trwa","Lasts")
    val endless=t("Bez końca","No end")
    val most=maxOf(MOST_DAYS,days.toIntOrNull() ?: 0)
    Row(Modifier.fillMaxWidth().padding(top=12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(name,fontSize=13.sp,lineHeight=18.sp,fontWeight=FontWeight.SemiBold,color=c.onSurfaceVariant)
            AmountSlider(name,days,MOST_DAYS,endless,Modifier.fillMaxWidth(),::set)
        }
        Column(Modifier.width(64.dp),horizontalAlignment=Alignment.CenterHorizontally) {
            Box(Modifier.fillMaxWidth().heightIn(min=44.dp).border(1.dp,if(days.isEmpty())c.error else c.outline,RoundedCornerShape(12.dp)),contentAlignment=Alignment.Center) {
                BasicTextField(days,{ typed -> set(amountText(typed,most).let { if(it.toIntOrNull()==0)"1" else it }) },Modifier.fillMaxWidth().semantics { contentDescription=t("Liczba dni","Number of days") },
                    singleLine=true,cursorBrush=SolidColor(c.primary),textStyle=MaterialTheme.typography.bodyLarge.copy(color=c.onSurface,fontSize=17.sp,fontWeight=FontWeight.SemiBold,textAlign=TextAlign.Center),
                    keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number,imeAction=ImeAction.Done))
            }
            Text(if(days==ENDLESS)endless else if(days=="1")t("dzień","day") else t("dni","days"),Modifier.padding(top=2.dp),fontSize=12.sp,lineHeight=16.sp,color=c.onSurfaceVariant,textAlign=TextAlign.Center)
        }
    }
    if(reward && mode=="them") {
        val label=t("Po odbiorze","After redemption")
        val span=when(rewardDays) {
            "" -> t("Jednorazowa","One-time")
            ENDLESS -> endless
            else -> daysLabel(rewardDays.toLong(),scene.pl)
        }
        Small("$label · $span")
        AmountSlider(label,rewardDays,MOST_DAYS,endless,Modifier.fillMaxWidth()){rewardDays=it}
    }
    Small(t("Początek","Starts"))
    val mine=giver==scene.me
    val them=scene.name(target)
    val options=listOf("now" to t("Od razu","Right away"),"them" to if(target.isEmpty())(if(quest)t("Wybiera wykonawca","They choose") else t("Wybiera odbiorca","They choose")) else t("Wybiera $them","$them chooses"),
        "me" to if(mine)t("Ty wybierasz","You choose") else t("Wybiera ${scene.name(giver)}","${scene.name(giver)} chooses"))
    fun choose(value:String){ if(reward)rewardStart=value else penaltyStart=value }
    if(largeText())Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
        for((value,label) in options)Pick(label,mode==value,Modifier.fillMaxWidth(),t("Początek: ","Start: ")+label){choose(value)}
    } else Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        for((value,label) in options)Pick(label,mode==value,Modifier.weight(1f).fillMaxHeight(),t("Początek: ","Start: ")+label){choose(value)}
    }
    Text(when(mode) {
        "now" -> if(!quest)t("Zaczyna się zaraz po zapisaniu.","Starts as soon as you save.") else if(reward)t("Zaczyna się zaraz po wykonaniu zadania.","Starts as soon as the quest is done.")
            else t("Zaczyna się zaraz po terminie.","Starts as soon as the deadline passes.")
        "me" -> if(mine)t("Zaczniesz ją później, kiedy zechcesz.","You start it later, when you want.") else t("Zacznie ją później ${scene.name(giver)}.","${scene.name(giver)} starts it later.")
        else -> if(target.isEmpty() && !quest)(if(reward)t("Odbiorca odbierze ją, kiedy zechce.","They redeem it when they want.") else t("Odbiorca wybierze, kiedy ją zacząć.","They pick when it starts."))
        else (if(target.isEmpty())t("Wykonawca","Whoever does it") else them)+if(reward)t(" odbierze ją, kiedy zechce."," redeems it when they want.") else t(" wybierze, kiedy ją zacząć."," picks when it starts.")
    },Modifier.padding(top=8.dp),fontSize=13.sp,lineHeight=18.sp,color=c.onSurfaceVariant)
}

// Two short lines: how long it lasts and who starts it.
private fun EntryDraft.brief(reward:Boolean,scene:BoardScene):String {
    fun t(p:String,e:String)=if(scene.pl)p else e
    val stored=if(reward)validity else duration
    val mode=if(reward)rewardStart else penaltyStart
    if(stored.isEmpty())return t("Podaj liczbę dni","Enter the days")
    val length=stored.toLongOrNull()?.let { spanLabel(if(reward)it*DAY else it,scene.pl) }
    if(reward && mode=="them")return (length?.plus(t(" na odbiór"," to redeem")) ?: t("Odbiór bez terminu","Redeem any time"))+"\n"+when(rewardDays) {
        "" -> t("Jednorazowa","One-time")
        ENDLESS -> t("Potem bez końca","Then no end")
        else -> t("Potem trwa ","Then lasts ")+daysLabel(rewardDays.toLong(),scene.pl)
    }
    return (length?.let { t("Trwa ","Lasts ")+it } ?: t("Bez końca","No end"))+"\n"+when {
        mode=="now" -> t("Zaczyna się od razu","Starts right away")
        mode=="me" -> if(giver==scene.me)t("Ty ją zaczynasz","You start it") else t("Zaczyna: ","Started by ")+scene.name(giver)
        target.isEmpty() -> t("Wybiera wykonawca","They pick when")
        else -> t("Wybiera ","")+scene.name(target)+t(""," picks when")
    }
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

// The form of a quest, reward or penalty. It looks like the finished card, and each part opens its choices underneath.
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
    val quest=draft.key.kind=="quest"
    val reward=draft.key.kind=="reward"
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
        title={Text(if(latestWanted)t("Odrzucić zmiany i wczytać nową wersję?","Discard changes and load the latest version?") else t("Odrzucić zmiany?","Discard changes?"))},
        confirmButton={TextButton(onClick={discard=false;leave()}){Text(t("Odrzuć","Discard"),color=c.error)}},
        dismissButton={TextButton(onClick={discard=false}){Text(t("Zachowaj szkic","Keep draft"))}})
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
    val canRemind=quest && (can("notify") || can("lasting"))
    val check=draft.check(current,me,audience,canRemind)
    val personal=check.personal
    val people=audience.people
    val roles=audience.roles
    val allowed=if(quest)audience.questees(if(visibility=="role")role else "") else audience.recipients(me,giver)
    val chooses=!quest || can("target")
    val units=mapOf("" to t("Nigdy","Never"),"hour" to t("Godziny","Hours"),"day" to t("Dni","Days"),"week" to t("Tygodnie","Weeks"),"month" to t("Miesiące","Months"),"year" to t("Co rok","Annually"))
    val latest=remember(draft,current) { current?.takeIf { draft.saved!=null }?.let { EntryDraft(key,it,false) } }
    // Nobody gives a penalty in another person's name.
    val gives=quest && can("giver") || reward && can("otherGiver")
    val limitsView=!quest || can("visibility")
    var seenPage by remember(draft) { mutableIntStateOf(PAGE_CLOSED) }
    var posting by remember(draft) { mutableStateOf(false) }
    val titleFocus=remember { FocusRequester() }
    val textFocus=remember { FocusRequester() }
    // A single text is edited in place. Several texts and files stay in a list above the field.
    LaunchedEffect(draft) { if(quest && description.items.size==1 && description.items[0].file==null && description.editing<0 && description.draft.isEmpty()) {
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
        title.isBlank() -> Problem(if(quest)t("Podaj nazwę","Needs a name") else if(reward)t("Wpisz nagrodę","Write the reward") else t("Wpisz karę","Write the penalty")){tray="";focusTitle=true}
        check.missingGiver -> Problem(t("Wybierz, od kogo to jest","Choose who it is from"),fix=if(gives)({posting=true}) else null)
        check.missingRole -> Problem(if(roles.isEmpty())t("Brak ról, zmień, kto to widzi","No roles left, change who sees it") else t("Wybierz rolę, która to widzi","Choose which role sees it"),
            fix=if(limitsView)({seenPage=if(roles.isEmpty())PAGE_MAIN else PAGE_ROLES}) else null)
        check.invalidTarget && target !in people -> Problem(t("Tej osoby nie ma już w Holdzie","This person left the Hold"),person=true,fix=fix(Tray.WHO))
        check.invalidTarget -> Problem(if(visibility=="role" && quest)t("${scene.name(target)} nie ma roli ${roles[role]}","${scene.name(target)} isn’t in ${roles[role]}") else t("Wybierz inną osobę","Choose someone else"),person=true,fix=fix(Tray.WHO))
        check.missingPenalty -> when {
            check.noPerson && deadline.isEmpty() -> Problem(t("Kara wymaga osoby i dnia","Penalty needs a person and a day"),person=true,day=true,fix=fix(Tray.WHO))
            check.noPerson -> Problem(t("Kara wymaga osoby","Penalty needs a person"),person=true,fix=fix(Tray.WHO))
            else -> Problem(t("Kara wymaga dnia","Penalty needs a day"),day=true,fix=fix(Tray.WHEN))
        }
        check.missingPerson && quest -> Problem(t("Prywatne zadanie wymaga osoby","A private quest needs a person"),person=true,fix=fix(Tray.WHO))
        check.missingPerson && allowed.isEmpty() -> Problem(t("Brak dostępnych odbiorców","No eligible recipients"))
        check.missingPerson -> Problem(t("Wybierz, dla kogo to jest","Choose who it is for"),person=true,fix=fix(Tray.WHO))
        check.invalidValidity -> Problem(t("Podaj, ile dni jest ważna nagroda","Enter how many days the reward is valid"),fix=if(quest)fix(Tray.REWARD) else null)
        check.invalidDuration -> Problem(t("Podaj, ile dni trwa kara","Enter how many days the penalty lasts"),fix=if(quest)fix(Tray.PENALTY) else null)
        check.invalidPeriod -> Problem(t("Powtarzanie: wybierz od 1 do ","Repeat: choose from 1 to ")+repeatLimits[unit],fix=fix(Tray.REPEAT))
        check.invalidReminder && alarms.any { it.optBoolean("only") } && target.isEmpty() -> Problem(t("Przypomnienie wymaga osoby","A reminder needs a person"),person=true,fix=fix(Tray.WHO))
        check.invalidReminder -> Problem(t("Przypomnienie wymaga terminu","A reminder needs a deadline"),day=true,fix=fix(Tray.WHEN))
        check.pendingNote -> Problem(t("Dodaj przypomnienie lub wyczyść treść","Add the reminder or clear its message")){remindView=RemindView.CUSTOM;reminding=null;tray=Tray.REMIND}
        check.missingReason -> Problem(t("Podaj powód kary","Needs a reason")){tray="";textFocus.requestFocus()}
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
        if(!draft.check(current,me,audience,canRemind).ok)return
        tidyReminders()
        fun send() {
            // The person may have changed the quest in the meantime, so read it again.
            val before=current
            before?.let { dropSpentPenalty(it) }
            vm.saveDraft(draft,command(personal,scene.zone.id))?.let { saved(it,draft,before) }
        }
        if(quest && current!=null && current.recipient!=target && (current.recipient.isNotEmpty() || current.volunteers(scene.me).isNotEmpty()))handover(current,::send) else send()
    }
    Column(Modifier.fillMaxSize()) {
        Row(full.heightIn(min=60.dp).padding(start=6.dp,end=16.dp),verticalAlignment=Alignment.CenterVertically) {
            IconButton(onClick={exit(false)},modifier=Modifier.semantics { contentDescription=t("Anuluj","Cancel") }) {Glyph("close",22)}
            Box(Modifier.weight(1f)) {
                val from=if(giver==me)t("Ty","You") else scene.name(giver)
                Column(Modifier.clip(RoundedCornerShape(10.dp)).then(if(gives)Modifier.clickable(role=Role.DropdownList,onClickLabel=t("Zmień, od kogo to jest","Change who it is from")){manager.clearFocus();posting=true} else Modifier)
                    .heightIn(min=48.dp).padding(horizontal=4.dp),verticalArrangement=Arrangement.Center) {
                    Text(when {
                        current!=null -> t("Edytuj zadanie","Edit quest")
                        quest -> t("Nowe zadanie","New quest")
                        reward -> t("Nowa nagroda","New reward")
                        else -> t("Nowa kara","New penalty")
                    },Modifier.semantics { heading() },fontSize=18.sp,lineHeight=23.sp,fontWeight=FontWeight.Bold,maxLines=2,overflow=TextOverflow.Ellipsis)
                    if(gives)Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                        Text(t("Jako","Posting as"),fontSize=13.sp,lineHeight=18.sp,color=c.onSurfaceVariant,maxLines=1)
                        PersonMark(scene,giver,RoundedCornerShape(5.dp),DpSize(17.dp,17.dp),10.5f)
                        Text(from,Modifier.weight(1f,false),fontSize=13.sp,lineHeight=18.sp,fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis)
                    }
                }
                SheetMenu(posting && gives,{posting=false}) {
                    for((id,name) in people)SheetRow(if(id==me)t("Ty","You") else name,id==giver,{PersonMark(scene,id,RoundedCornerShape(8.dp),DpSize(26.dp,26.dp),13f,Modifier.requiredSize(26.dp))}) {
                        giver=id
                        if(!quest && target==giver)target=""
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
        val remind=quest && (canRemind || alarms.isNotEmpty())
        // The card fills the free space above Save and grows with every reminder, so the description keeps its room.
        val least=(maxHeight-18.dp-70.dp).coerceIn(0.dp,430.dp+(if(remind)52.dp*extraReminderRows() else 0.dp))
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start=16.dp,top=4.dp,end=16.dp,bottom=14.dp)) {
            failure?.let { FieldProblem(problemText(it,pl)) }
            if(latest!=null)LatestVersion(draft,latest,people,roles,units,pl)
            val shape=RoundedCornerShape(20.dp)
            Column(full.background(c.surfaceContainer,shape).border(1.dp,if(quest)c.outlineVariant else board.ink(reward,c.error),shape).clip(shape).heightIn(min=least).padding(8.dp),verticalArrangement=Arrangement.SpaceBetween) {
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
                    val chosen=target.isNotEmpty() || quest && picked
                    val color=scene.color(target)
                    val ink=if(color!=null)darkInk else if(chosen)c.onSurface else c.onSurfaceVariant
                    val everyone=t("Wszyscy","Everyone")
                    Row(modifier.heightIn(min=slot).clip(inner).background(if(!chosen)Color.Transparent else color?.soft ?: board.anyone).then(edge(tray==Tray.WHO,chosen,badPerson))
                        .clickable(enabled=chooses,role=Role.Button){show(Tray.WHO)}.semantics { contentDescription=t("Kto: ","Who: ")+if(target.isEmpty())(if(quest)everyone else "") else scene.you(target) }
                        .padding(horizontal=9.dp,vertical=6.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        if(target.isEmpty())Glyph("people",22,ink)
                        else if(facePicture(target)!=null)PersonMark(scene,target,RoundedCornerShape(11.dp),DpSize(34.dp,34.dp),17f)
                        else Box(Modifier.size(34.dp).background(darkInk.copy(alpha=.15f),RoundedCornerShape(11.dp)),contentAlignment=Alignment.Center) {
                            Text(scene.name(target).trim().take(1).uppercase(),color=ink,fontSize=fixedText(17f),fontWeight=FontWeight.Bold)
                        }
                        Column(Modifier.weight(1f)) {
                            Text(if(target.isNotEmpty())scene.you(target) else if(chosen)everyone else if(quest)t("Kto?","Who?") else t("Dla kogo?","For whom?"),color=ink,fontSize=16.sp,lineHeight=21.sp,fontWeight=FontWeight.Bold,maxLines=1,overflow=TextOverflow.Ellipsis)
                            if(!chosen && quest)Text(everyone,color=ink,fontSize=12.5.sp,lineHeight=17.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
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
                if(!quest)who(full)
                else if(largeText())Column(verticalArrangement=Arrangement.spacedBy(8.dp)){who(full);time(full)}
                else Row(Modifier.height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(8.dp)){who(Modifier.weight(1f).fillMaxHeight());time(Modifier.weight(1.5f).fillMaxHeight())}
                Column(full.padding(start=10.dp,top=if(open)6.dp else 10.dp,end=if(quest)2.dp else 10.dp,bottom=8.dp)) {
                    LaunchedEffect(draft,focusTitle) { if(focusTitle){ if(title.isBlank())titleFocus.requestFocus();focusTitle=false } }
                    PlainField(title,if(quest)t("Co jest do zrobienia?","What needs doing?") else if(reward)t("Wpisz nagrodę","Write your reward") else t("Wpisz karę","Write your penalty"),t("Nazwa","Title"),if(open)23 else 27,
                        full.focusRequester(titleFocus).onFocusChanged { if(it.isFocused)writing() },true,hintColor=if(tried && title.isBlank())missing.hint else c.onSurfaceVariant,most=if(open)2 else 6,
                        options=KeyboardOptions(capitalization=KeyboardCapitalization.Sentences,imeAction=ImeAction.Done),actions=KeyboardActions(onDone={manager.clearFocus()})) { title=it.replace("\n"," ").take(100) }
                    if(quest)description.Editor(vm,h,pl,can("attach"),open,::writing)
                    else PlainField(desc,if(reward)t("Dodaj notatkę","Add a note") else t("Powód","Reason"),if(reward)t("Notatka","Note") else t("Powód","Reason"),16,full.heightIn(min=44.dp).focusRequester(textFocus)
                        .onFocusChanged { if(it.isFocused)writing() },hintColor=if(tried && check.missingReason)missing.hint else c.onSurfaceVariant) { desc=it.take(2400) }
                }
                }
                Column(full,verticalArrangement=Arrangement.spacedBy(8.dp)) {
                if(remind)ReminderRows(pl,canRemind,can("notify"))
                if(quest && personal)Text(if(target==me)t("To Twoje własne zadanie, więc nie ma nagrody ani kary.","Your own quest, so there is no reward or penalty.")
                    else t("To własne zadanie tej osoby, więc nie ma nagrody ani kary.","Their own quest, so there is no reward or penalty."),Modifier.padding(horizontal=10.dp,vertical=8.dp),fontSize=13.sp,lineHeight=18.sp,color=c.onSurfaceVariant)
                else if(quest) {
                    @Composable fun stake(win:Boolean,modifier:Modifier) {
                        val text=if(win)prize else penalty
                        val name=if(win)Tray.REWARD else Tray.PENALTY
                        val ink=board.ink(win,c.error)
                        val lost=win && current?.row?.optBoolean("overdue")==true
                        Column(modifier.heightIn(min=if(open)80.dp else 98.dp).clip(inner).background(if(text.isNotEmpty() || tray==name)board.band(win) else Color.Transparent)
                            .then(if(tray==name)Modifier.border(2.dp,ink,inner) else if(text.isNotEmpty())Modifier else Modifier.dashed(quiet,13.dp,2.dp))
                            .clickable(role=Role.Button){show(name)}.semantics { contentDescription=(if(win)t("Dodaj nagrodę","Add reward") else t("Dodaj karę","Add penalty"));if(text.isNotEmpty())stateDescription=text }
                            .padding(horizontal=11.dp,vertical=if(open)7.dp else 9.dp),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)) {
                                Glyph(if(win)"gift" else "warn",17,ink,true);Text(if(win)t("Nagroda","Reward") else t("Kara","Penalty"),fontSize=13.sp,lineHeight=18.sp,fontWeight=FontWeight.SemiBold,color=ink)
                            }
                            Text(text.ifBlank { if(win)t("Za wykonanie","If it gets done") else t("Po terminie","If it is missed") },fontSize=if(text.isBlank())15.sp else 16.sp,lineHeight=21.sp,maxLines=2,overflow=TextOverflow.Ellipsis,
                                color=if(text.isBlank() || lost)c.onSurfaceVariant else c.onSurface,fontWeight=if(text.isBlank())FontWeight.Normal else FontWeight.Bold,
                                textDecoration=if(lost && text.isNotBlank())androidx.compose.ui.text.style.TextDecoration.LineThrough else null)
                            if(text.isNotBlank())Text(if(lost)t("Niedostępna, po terminie","Not available, overdue") else brief(win,scene),fontSize=12.5.sp,lineHeight=17.sp,fontWeight=FontWeight.Medium,color=c.onSurfaceVariant)
                        }
                    }
                    val win=can("reward") || prize.isNotEmpty()
                    val risk=can("penalty") || penalty.isNotEmpty()
                    if(largeText())Column(verticalArrangement=Arrangement.spacedBy(8.dp)){if(win)stake(true,full);if(risk)stake(false,full)}
                    else if(win || risk)Row(Modifier.height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        if(win)stake(true,Modifier.weight(1f).fillMaxHeight())
                        if(risk)stake(false,Modifier.weight(1f).fillMaxHeight())
                    }
                } else {
                    Column(full.padding(start=8.dp,end=8.dp,bottom=12.dp)){Terms(reward,scene)}
                    Box(Modifier.clip(RoundedCornerShape(12.dp))){KindBand(reward,pl)}
                }
                }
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
                    Tray.WHO -> if(quest)t("Kto to zrobi?","Who does it?") else t("Dla kogo?","Who is it for?")
                    Tray.WHEN -> t("Na kiedy?","When is it due?")
                    Tray.REWARD -> t("Co można wygrać?","What do they win?")
                    Tray.PENALTY -> t("Co, jeśli minie termin?","What if it is missed?")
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
                        if(quest && visibility=="role" && role in roles)Row(full.clip(RoundedCornerShape(10.dp)).clickable(enabled=limitsView,role=Role.Button){seenPage=PAGE_MAIN}.heightIn(min=44.dp),
                            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)) {
                            Text(t("Możesz wybrać tylko osoby z rolą","You can only pick people from"),Modifier.weight(1f,false),fontSize=14.sp,lineHeight=19.sp,color=c.onSurfaceVariant)
                            RoleDot(audience.colors[role])
                            Text(roles[role].orEmpty(),Modifier.weight(.6f,false),fontSize=14.sp,lineHeight=19.sp,fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis)
                        }
                        PersonTray(scene,(if(quest)listOf("") else emptyList())+allowed.keys.sortedBy { it!=me },if(target.isEmpty() && !picked)null else target) { target=it;picked=true }
                    }
                    Tray.WHEN -> DueTray(scene,wheels,can("repeat")){tray=Tray.REPEAT}
                    Tray.REPEAT -> RepeatTray(scene,wheels,current)
                    Tray.REWARD,Tray.PENALTY -> {
                        val win=tray==Tray.REWARD
                        val text=if(win)prize else penalty
                        val usable=can(if(win)"reward" else "penalty")
                        Row(full.heightIn(min=52.dp).background(c.surface,RoundedCornerShape(13.dp)).border(2.dp,if(text.isEmpty())c.outline else board.ink(win,c.error),RoundedCornerShape(13.dp)).padding(start=14.dp),
                            verticalAlignment=Alignment.CenterVertically) {
                            val focus=remember(win) { FocusRequester() }
                            LaunchedEffect(win) { if(text.isEmpty() && usable)focus.requestFocus() }
                            PlainField(text,if(win)t("Wpisz własną nagrodę","Write your own reward") else t("Wpisz własną karę","Write your own penalty"),
                                if(win)t("Treść nagrody","Reward text") else t("Treść kary","Penalty text"),17,Modifier.weight(1f).focusRequester(focus),single=true,
                                options=KeyboardOptions(capitalization=KeyboardCapitalization.Sentences,imeAction=ImeAction.Done),actions=KeyboardActions(onDone={manager.clearFocus()})) {
                                if(usable || it.length<text.length){ if(win)prize=it.take(160) else penalty=it.take(160) }
                            }
                            if(text.isNotEmpty())IconButton(onClick={if(win)prize="" else penalty=""},modifier=Modifier.semantics { contentDescription=t("Wyczyść tekst","Clear text") }){Glyph("close",18,c.onSurfaceVariant)}
                        }
                        Terms(win,scene)
                    }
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
