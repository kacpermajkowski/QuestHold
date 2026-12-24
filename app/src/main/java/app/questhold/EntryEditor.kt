package app.questhold

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.activity.compose.BackHandler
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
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
import java.time.*
import java.util.UUID

// The choices under the form. Empty when none is open.
private object Tray { const val WHO="who";const val WHEN="when";const val REPEAT="repeat";const val REMIND="remind";const val REWARD="reward";const val PENALTY="penalty";const val MORE="more" }
private class Problem(val text:String,val button:String="",val tray:String="",val fix:(()->Unit)?=null)

// A text without a frame, as if written on the card.
@Composable
internal fun PlainField(value:String,hint:String,label:String,size:Int,modifier:Modifier=Modifier,bold:Boolean=false,single:Boolean=false,
                       options:KeyboardOptions=KeyboardOptions(capitalization=KeyboardCapitalization.Sentences),actions:KeyboardActions=KeyboardActions.Default,change:(String)->Unit) {
    val c=MaterialTheme.colorScheme
    val style=MaterialTheme.typography.bodyLarge.copy(color=c.onSurface,fontSize=size.sp,fontWeight=if(bold)FontWeight.Bold else FontWeight.Normal)
    BasicTextField(value,change,modifier.semantics { contentDescription=label },textStyle=style,singleLine=single,maxLines=if(single)1 else 6,cursorBrush=SolidColor(c.primary),
        keyboardOptions=options,keyboardActions=actions,decorationBox={ field ->
            Box(Modifier.padding(vertical=6.dp),contentAlignment=Alignment.CenterStart) {
                if(value.isEmpty())Text(hint,style=style.copy(color=c.onSurfaceVariant),maxLines=if(single)1 else 2,overflow=TextOverflow.Ellipsis)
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
    val mode=(if(reward)rewardStart else penaltyStart).ifEmpty { if(reward)"them" else "me" }
    // Once touched, an entry from an older version gets the new choices.
    fun settle(){ if(reward) { if(rewardStart.isEmpty())rewardStart="them" } else if(penaltyStart.isEmpty())penaltyStart="me" }
    fun set(days:String) {
        settle()
        val value=if(days==ENDLESS || days.isEmpty())days else if(reward)days else (days.toLong()*DAY).toString()
        if(reward)validity=value else duration=value
    }
    val minutes=stored.toLongOrNull()
    // An older penalty can last hours. Its box shows that until the length changes.
    val odd=!reward && minutes!=null && minutes%DAY!=0L
    val days=when { stored==ENDLESS || stored.isEmpty() -> stored;odd -> "";reward -> stored;else -> ((minutes ?: 0)/DAY).toString() }
    val name=if(reward && mode=="them")t("Czas na odbiór","Time to redeem") else t("Trwa","Lasts")
    val endless=t("Bez końca","No end")
    val most=maxOf(MOST_DAYS,days.toIntOrNull() ?: 0)
    Row(Modifier.fillMaxWidth().padding(top=12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(name+if(odd)" · "+durationLabel(minutes ?: 0) else "",fontSize=13.sp,lineHeight=18.sp,fontWeight=FontWeight.SemiBold,color=c.onSurfaceVariant)
            AmountSlider(name,days,MOST_DAYS,endless,Modifier.fillMaxWidth(),::set)
        }
        Column(Modifier.width(64.dp),horizontalAlignment=Alignment.CenterHorizontally) {
            Box(Modifier.fillMaxWidth().heightIn(min=44.dp).border(1.dp,if(days.isEmpty() && !odd)c.error else c.outline,RoundedCornerShape(12.dp)),contentAlignment=Alignment.Center) {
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
        AmountSlider(label,rewardDays,MOST_DAYS,endless,Modifier.fillMaxWidth()){settle();rewardDays=it}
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

private fun EntryDraft.brief(reward:Boolean,scene:BoardScene):String {
    fun t(p:String,e:String)=if(scene.pl)p else e
    val stored=if(reward)validity else duration
    val mode=(if(reward)rewardStart else penaltyStart).ifEmpty { if(reward)"them" else "me" }
    val length=if(stored.isEmpty())t("Podaj liczbę dni","Enter the days") else stored.toLongOrNull()?.let { spanLabel(if(reward)it*DAY else it,scene.pl) } ?: t("Bez końca","No end")
    val after=if(reward && mode=="them" && rewardDays.isNotEmpty())t(" na odbiór, potem "," to redeem, then ")+
        (rewardDays.toLongOrNull()?.let { daysLabel(it,scene.pl) } ?: t("bez końca","no end")) else ""
    return length+after+", "+when {
        mode=="now" -> t("od razu","right away")
        mode=="me" -> if(giver==scene.me)t("Ty wybierasz","you choose") else t("wybiera ","")+scene.name(giver)+t(""," chooses")
        target.isEmpty() -> t("wybiera wykonawca","they choose")
        else -> t("wybiera ","")+scene.name(target)+t(""," chooses")
    }
}

// The form of a quest, reward or penalty. It looks like the finished card, and each part opens its choices underneath.
@Composable
internal fun EntryEditor(vm:AccountModel,g:JSONObject,scene:BoardScene,draft:EntryDraft,entries:List<Entry>,audience:EntryAudience,loaded:Boolean,
                         can:(String)->Boolean,creates:(String)->Boolean,report:(String)->Unit,reload:(Entry)->Unit,
                         handover:(Entry,()->Unit)->Unit,saved:(String,EntryDraft,Entry?)->Unit) {
    val pl=scene.pl
    val me=scene.me
    val h=g.value("id")
    val c=MaterialTheme.colorScheme
    val board=boardColors()
    val full=Modifier.fillMaxWidth()
    fun t(p:String,e:String)=if(pl)p else e
    val quest=draft.key.kind=="quest"
    val reward=draft.key.kind=="reward"
    val current=entries.find { it.id==draft.entryId }
    val manager=LocalFocusManager.current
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
    BackHandler { if(draft.tray.isNotEmpty())draft.tray="" else exit(false) }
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
    // A single text is edited in place. Several texts and files stay in a list above the field.
    LaunchedEffect(draft) { if(quest && description.items.size==1 && description.items[0].file==null && description.editing<0 && description.draft.isEmpty()) {
        description.editing=0;description.draft=description.items[0].text
    } }
    fun show(name:String){ manager.clearFocus();tray=if(tray==name) "" else name }
    val problem=when {
        check.changed -> if(current?.closed==true)Problem(t("Zadanie jest już w archiwum. Nie można zapisać zmian.","This quest is archived. Changes can no longer be saved."))
            else Problem(t("Zadanie zmieniono na innym urządzeniu. Wczytaj najnowszą wersję, aby je edytować.","This quest changed on another device. Reload to edit the latest version."),t("Wczytaj","Reload")){exit(true)}
        check.missingGiver -> Problem(t("Wybierz aktywną osobę.","Choose an active giver."),t("Opcje","Options"),Tray.MORE)
        check.missingRole -> Problem(if(roles.isEmpty())t("Brak ról. Zmień widoczność.","No roles available. Change visibility.") else t("Wybierz rolę.","Choose a role."),t("Opcje","Options"),Tray.MORE)
        check.invalidTarget && target !in people -> Problem(t("Ta osoba opuściła Hold. Wybierz inną.","This person left the Hold. Choose someone else."),t("Wybierz osobę","Choose person"),Tray.WHO)
        check.invalidTarget -> Problem(t("Wykonawca nie ma tej roli. Zmień osobę lub rolę.","The questee lacks this role. Change the questee or role."),t("Wybierz osobę","Choose person"),Tray.WHO)
        check.missingPenalty -> when {
            check.noPerson && deadline.isEmpty() -> Problem(t("Kara wymaga osoby i dnia","A penalty needs a person and a day"),t("Wybierz osobę","Choose person"),Tray.WHO)
            check.noPerson -> Problem(t("Kara wymaga osoby","A penalty needs a person"),t("Wybierz osobę","Choose person"),Tray.WHO)
            else -> Problem(t("Kara wymaga dnia","A penalty needs a day"),t("Wybierz dzień","Choose day"),Tray.WHEN)
        }
        check.missingPerson && quest -> Problem(t("Prywatne zadanie wymaga osoby","A private quest needs a person"),t("Wybierz osobę","Choose person"),Tray.WHO)
        check.missingPerson && allowed.isEmpty() -> Problem(t("Brak dostępnych odbiorców","No eligible recipients"))
        check.missingPerson && (title.isNotBlank() || tried) -> Problem(if(reward)t("Wybierz, dla kogo jest ta nagroda","Choose who this reward is for") else t("Wybierz, dla kogo jest ta kara","Choose who this penalty is for"),t("Wybierz osobę","Choose person"),Tray.WHO)
        check.invalidValidity -> Problem(t("Podaj, ile dni jest ważna nagroda.","Enter how many days the reward is valid."),if(quest)t("Popraw","Fix") else "",if(quest)Tray.REWARD else "")
        check.invalidDuration -> Problem(t("Podaj, ile dni trwa kara.","Enter how many days the penalty lasts."),if(quest)t("Popraw","Fix") else "",if(quest)Tray.PENALTY else "")
        check.invalidPeriod -> Problem(t("Powtarzanie: wpisz liczbę od 1 do ","Repeat: enter a number from 1 to ")+repeatLimits[unit],t("Popraw","Fix"),Tray.REPEAT)
        check.invalidReminder -> Problem(t("Sprawdź termin i osobę w przypomnieniach.","Check the deadline and questee in Reminders."),t("Popraw","Fix"),Tray.REMIND)
        check.pendingNote -> Problem(t("Dodaj przypomnienie lub wyczyść jego treść.","Add the reminder or clear its message."),t("Popraw","Fix"),Tray.REMIND,if(alarmPanel)null else ({alarmPanel=true;tray=Tray.REMIND}))
        check.missingReason && (title.isNotBlank() || tried) -> Problem(t("Podaj powód kary","Give a reason for the penalty"))
        else -> null
    }
    // Without the permission the person cannot be chosen, so there is nothing to open.
    val fixable=problem!=null && (problem.tray!=Tray.WHO || chooses)
    val busy=description.uploading || uploadingAudio
    fun save() {
        tried=true
        if(title.isBlank()){tray="";focusTitle=true;return}
        if(!check.ok) {
            if(problem!=null && fixable && !check.changed)problem.fix?.invoke() ?: run { if(problem.tray.isNotEmpty())tray=problem.tray }
            return
        }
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
            Text(when {
                current!=null -> t("Edytuj zadanie","Edit quest")
                quest -> t("Nowe zadanie","New quest")
                reward -> t("Nowa nagroda","New reward")
                else -> t("Nowa kara","New penalty")
            },Modifier.weight(1f).padding(start=4.dp).semantics { heading() },fontSize=18.sp,fontWeight=FontWeight.Bold,maxLines=2,overflow=TextOverflow.Ellipsis)
            val ready=check.ok
            Box(Modifier.heightIn(min=44.dp).clip(RoundedCornerShape(12.dp)).background(if(ready)c.primary else c.primaryContainer).clickable(enabled=!busy && !check.changed,role=Role.Button){save()}
                .padding(horizontal=22.dp),contentAlignment=Alignment.Center) {
                Text(t("Zapisz","Save"),color=if(ready)c.onPrimary else c.primary,fontSize=16.sp,fontWeight=FontWeight.Bold)
            }
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
        val tall=maxHeight
        Column(Modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
        // The card fills the free space, so its lower half stays in one place. The rows under it stay in view.
        val least=(maxHeight-18.dp-(if(tray.isEmpty())108.dp else if(problem!=null)54.dp else 0.dp)).coerceIn(0.dp,500.dp)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start=16.dp,top=4.dp,end=16.dp,bottom=14.dp)) {
            failure?.let { FieldProblem(problemText(it,pl)) }
            if(latest!=null)LatestVersion(draft,latest,people,roles,units,pl)
            val shape=RoundedCornerShape(20.dp)
            Column(full.background(c.surfaceContainer,shape).border(1.dp,if(quest)c.outlineVariant else board.ink(reward,c.error),shape).clip(shape).heightIn(min=least).padding(8.dp),verticalArrangement=Arrangement.SpaceBetween) {
                val inner=RoundedCornerShape(13.dp)
                fun edge(name:String,filled:Boolean,bad:Boolean):Modifier=when {
                    tray==name -> Modifier.border(2.dp,c.primary,inner)
                    bad -> Modifier.dashed(c.error,13.dp,2.dp)
                    filled -> Modifier
                    else -> Modifier.dashed(c.outline,13.dp,2.dp)
                }
                @Composable fun who(modifier:Modifier) {
                    val color=scene.color(target)
                    val ink=if(color!=null)darkInk else c.onSurfaceVariant
                    Row(modifier.heightIn(min=52.dp).clip(inner).background(color?.soft ?: Color.Transparent).then(edge(Tray.WHO,target.isNotEmpty(),check.invalidTarget || check.missingPerson && (quest || title.isNotBlank()) || check.missingPenalty && check.noPerson))
                        .clickable(enabled=chooses,role=Role.Button){show(Tray.WHO)}.semantics { contentDescription=t("Kto: ","Who: ")+scene.you(target) }.padding(horizontal=12.dp),
                        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)) {
                        if(facePicture(target)!=null)PersonMark(scene,target,CircleShape,DpSize(28.dp,28.dp),14f)
                        else if(target.isEmpty())Glyph("people",20,ink,true) else Text(scene.name(target).take(1).uppercase(),color=ink,fontSize=17.sp,fontWeight=FontWeight.Bold)
                        Text(if(target.isEmpty() && !quest)t("Kto","Who") else scene.you(target),color=ink,fontSize=16.sp,fontWeight=FontWeight.Bold,maxLines=1,overflow=TextOverflow.Ellipsis)
                    }
                }
                @Composable fun time(modifier:Modifier) {
                    val past=deadline.isNotEmpty() && instant(deadline)<=scene.now
                    val ink=if(deadline.isEmpty())c.onSurfaceVariant else if(past)c.error else c.onSurface
                    Row(modifier.heightIn(min=52.dp).clip(inner).background(if(deadline.isEmpty())Color.Transparent else board.high).then(edge(Tray.WHEN,deadline.isNotEmpty(),check.missingPenalty && deadline.isEmpty()))
                        .clickable(role=Role.Button){show(Tray.WHEN)}.semantics { contentDescription=t("Kiedy","When");if(deadline.isNotEmpty())stateDescription=dueLabel(deadline,scene.today,pl,scene.zone) }.padding(horizontal=12.dp),
                        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)) {
                        Glyph("clock",19,ink,true)
                        Text(if(deadline.isEmpty())t("Kiedy","When") else dueLabel(deadline,scene.today,pl,scene.zone),color=ink,fontSize=15.sp,fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis)
                    }
                }
                Column(full) {
                if(!quest)who(full)
                else if(largeText())Column(verticalArrangement=Arrangement.spacedBy(8.dp)){who(full);time(full)}
                else Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){who(Modifier.weight(1f));time(Modifier.weight(1.25f))}
                Column(full.padding(10.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                    val focus=remember { FocusRequester() }
                    LaunchedEffect(draft,focusTitle) { if(focusTitle){ if(title.isBlank())focus.requestFocus();focusTitle=false } }
                    val empty=tried && title.isBlank()
                    PlainField(title,if(quest)t("Co jest do zrobienia?","What needs doing?") else if(reward)t("Wpisz nagrodę","Write your reward") else t("Wpisz karę","Write your penalty"),t("Nazwa","Title"),25,
                        full.focusRequester(focus).heightIn(min=52.dp).then(if(title.isEmpty())Modifier.underline(if(empty)c.error else c.outline) else Modifier),true,
                        options=KeyboardOptions(capitalization=KeyboardCapitalization.Sentences,imeAction=ImeAction.Done),actions=KeyboardActions(onDone={manager.clearFocus()})) { title=it.replace("\n"," ").take(100) }
                    if(empty)FieldProblem(t("Wpisz nazwę.","Enter a name."))
                    if(quest)description.Editor(vm,h,pl,can("attach"))
                    else PlainField(desc,if(reward)t("Dodaj notatkę","Add a note") else t("Powód","Reason"),if(reward)t("Notatka","Note") else t("Powód","Reason"),16,full.heightIn(min=44.dp)) { desc=it.take(2400) }
                }
                }
                Column(full) {
                    if(quest) Column(full.padding(start=10.dp,top=8.dp,end=10.dp,bottom=10.dp)) {
                        @Composable fun slot(name:String,symbol:String,value:String,hint:String,label:String,modifier:Modifier)=Row(modifier.heightIn(min=52.dp).clip(RoundedCornerShape(12.dp))
                            .clickable(role=Role.Button){show(name)}.semantics { contentDescription=label;if(value.isNotEmpty())stateDescription=value },verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                            if(value.isNotEmpty())Seal(symbol,48)
                            else Box(Modifier.size(48.dp).then(if(tray==name)Modifier.border(2.dp,c.primary,CircleShape) else Modifier.dashed(c.outline,24.dp,2.dp)),contentAlignment=Alignment.Center){Glyph(symbol,21,c.onSurfaceVariant)}
                            Text(value.ifEmpty { hint },fontSize=15.sp,lineHeight=19.sp,fontWeight=FontWeight.Medium,color=if(value.isEmpty())c.onSurfaceVariant else c.onSurface,maxLines=3,overflow=TextOverflow.Ellipsis)
                        }
                        val repeats=if(unit.isEmpty() || !can("repeat") && cfg.value("unit").isEmpty())"" else JSONObject().put("unit",unit).put("every",every.toIntOrNull() ?: 0).repeatLabel(pl).substringBefore(" · ").ifEmpty { units[unit].orEmpty() }
                        val reminds=when(alarms.size) { 0 -> "";1 -> alarms[0].reminderLabel(pl);else -> t("Przypomnienia: ${alarms.size}","${alarms.size} reminders") }
                        @Composable fun slots(modifier:Modifier) {
                            if(can("repeat") || unit.isNotEmpty())slot(Tray.REPEAT,"repeat",repeats,t("Powtórz","Repeat"),t("Ustaw powtarzanie","Set repeat"),modifier)
                            if(canRemind || alarms.isNotEmpty())slot(Tray.REMIND,"bell",reminds,t("Przypomnij","Remind"),t("Ustaw przypomnienie","Set reminder"),modifier)
                        }
                        // Long words need the whole width.
                        if(largeText() || LocalConfiguration.current.screenWidthDp<350)Column(verticalArrangement=Arrangement.spacedBy(8.dp)){slots(full)}
                        else Row(horizontalArrangement=Arrangement.spacedBy(10.dp)){slots(Modifier.weight(1f))}
                    }
                if(quest && personal)Text(t("Własne zadanie bez nagrody i kary","Personal quest without a reward or penalty"),Modifier.padding(horizontal=10.dp,vertical=8.dp),fontSize=13.sp,lineHeight=18.sp,color=c.onSurfaceVariant)
                else if(quest) {
                    @Composable fun stake(win:Boolean,modifier:Modifier) {
                        val text=if(win)prize else penalty
                        val name=if(win)Tray.REWARD else Tray.PENALTY
                        val ink=board.ink(win,c.error)
                        val round=RoundedCornerShape(12.dp)
                        val lost=win && current?.row?.optBoolean("overdue")==true
                        Column(modifier.heightIn(min=98.dp).clip(round).background(if(text.isNotEmpty() || tray==name)board.band(win) else Color.Transparent)
                            .then(if(tray==name)Modifier.border(2.dp,ink,round) else if(text.isNotEmpty())Modifier else Modifier.dashed(c.outline.copy(alpha=.6f),12.dp,2.dp))
                            .clickable(role=Role.Button){show(name)}.semantics { contentDescription=(if(win)t("Dodaj nagrodę","Add reward") else t("Dodaj karę","Add penalty"));if(text.isNotEmpty())stateDescription=text }
                            .padding(horizontal=11.dp,vertical=8.dp),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                Glyph(if(win)"gift" else "warn",18,ink);Text(if(win)t("Nagroda","Reward") else t("Kara","Penalty"),fontSize=13.sp,lineHeight=18.sp,fontWeight=FontWeight.SemiBold,color=ink)
                            }
                            Text(text.ifBlank { if(win)t("Dodaj nagrodę","Add a reward") else t("Dodaj karę","Add a penalty") },fontSize=15.sp,lineHeight=20.sp,maxLines=2,overflow=TextOverflow.Ellipsis,
                                color=if(text.isBlank() || lost)c.onSurfaceVariant else c.onSurface,fontWeight=if(text.isBlank())FontWeight.Normal else FontWeight.SemiBold,
                                textDecoration=if(lost && text.isNotBlank())androidx.compose.ui.text.style.TextDecoration.LineThrough else null)
                            if(text.isNotBlank())Text(if(lost)t("Niedostępna, po terminie","Not available, overdue") else brief(win,scene),fontSize=12.sp,lineHeight=16.sp,color=c.onSurfaceVariant)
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
            if(problem!=null)Row(full.padding(top=10.dp).heightIn(min=44.dp).semantics { liveRegion=LiveRegionMode.Polite },verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                Glyph("warn",20,c.error,true)
                Text(problem.text,Modifier.weight(1f),fontSize=14.sp,lineHeight=19.sp,fontWeight=FontWeight.Medium,color=c.error)
                if(problem.button.isNotEmpty() && fixable && (problem.fix!=null || tray!=problem.tray))Box(Modifier.heightIn(min=44.dp).clip(RoundedCornerShape(12.dp)).background(board.errorSoft)
                    .clickable(role=Role.Button){problem.fix?.invoke() ?: show(problem.tray)}.padding(horizontal=14.dp),contentAlignment=Alignment.Center) {
                    Text(problem.button,fontSize=14.sp,fontWeight=FontWeight.Bold,color=c.error)
                }
            }
            if(tray.isEmpty()) {
                val gives=quest && can("giver") || reward && can("otherGiver")
                if(gives || !quest || can("visibility") || quest && deadline.isNotEmpty())Row(Modifier.padding(top=6.dp).heightIn(min=44.dp).clip(RoundedCornerShape(12.dp)).clickable(role=Role.Button){show(Tray.MORE)}.padding(horizontal=8.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    Glyph("filter",18,c.primary)
                    val facts=listOfNotNull(if(giver!=me)t("Od: ","From ")+scene.name(giver) else null,
                        when(visibility){"private"->t("Prywatne","Private");"role"->roles[role] ?: t("Rola","Role");else->null},if(quest && fail && deadline.isNotEmpty())t("Automatyczna porażka","Fails automatically") else null)
                    Text(t("Więcej opcji","More options")+if(facts.isEmpty())"" else " · "+facts.joinToString(", "),fontSize=14.sp,lineHeight=19.sp,fontWeight=FontWeight.SemiBold,color=c.primary)
                }
                val kinds=linkedMapOf("quest" to t("Zadanie","Quest"),"reward" to t("Nagroda","Reward"),"penalty" to t("Kara","Penalty")).filterKeys { it!=key.kind && creates(it) }
                if(entryId.isBlank() && draft.saved==null && problem==null && kinds.isNotEmpty())FlowRow(full.padding(top=6.dp),horizontalArrangement=Arrangement.Center,itemVerticalAlignment=Alignment.CenterVertically) {
                    Text(t("Albo daj:","Or give a"),fontSize=14.sp,color=c.onSurfaceVariant)
                    for((next,label) in kinds)TextButton(enabled=!busy && vm.drafts[key.copy(kind=next)]==null,contentPadding=PaddingValues(horizontal=10.dp),onClick={
                        vm.drafts.change(draft,next,can("notify"),if(next=="quest")can("target") else target in audience.recipients(me,me))
                    }) { Text(label,fontSize=14.sp,fontWeight=FontWeight.Bold,color=if(next=="quest")c.primary else board.ink(next=="reward",c.error)) }
                }
            }
        }
        }
        // The keyboard leaves little room, and the field being typed in is in the tray.
        if(tray.isNotEmpty())Column(full.heightIn(max=tall*(if(tall<400.dp).85f else .62f)).background(c.surfaceContainer)) {
            HorizontalDivider(color=c.outlineVariant)
            Row(full.heightIn(min=48.dp).padding(start=16.dp,end=4.dp),verticalAlignment=Alignment.CenterVertically) {
                Text(when(tray) {
                    Tray.WHO -> if(quest)t("Kto to zrobi?","Who does it?") else t("Dla kogo?","Who is it for?")
                    Tray.WHEN -> t("Dzień i godzina","Day and time")
                    Tray.REWARD -> t("Co można wygrać?","What do they win?")
                    Tray.PENALTY -> t("Co, jeśli minie termin?","What if it is missed?")
                    Tray.REPEAT -> t("Jak często?","How often?")
                    Tray.REMIND -> t("Kiedy przypomnieć?","When to remind?")
                    else -> t("Więcej opcji","More options")
                },Modifier.weight(1f).semantics { heading() },fontSize=16.sp,fontWeight=FontWeight.Bold)
                IconButton(onClick={tray=""},modifier=Modifier.semantics { contentDescription=t("Ukryj wybór","Hide choices") }){Glyph("down",22)}
            }
            Column(full.verticalScroll(rememberScrollState()).padding(start=16.dp,end=16.dp,bottom=20.dp)) {
                when(tray) {
                    Tray.WHO -> PersonTray(scene,(if(quest)listOf("") else emptyList())+allowed.keys.sortedBy { it!=me },target) { target=it }
                    Tray.WHEN -> WhenTray(scene,deadline) { value ->
                        deadline=value
                        if(value.isEmpty())fail=false
                    }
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
                    Tray.REPEAT -> RepeatTray(scene,units)
                    Tray.REMIND -> RemindTray(vm,h,scene,can)
                    Tray.MORE -> {
                        // Nobody gives a penalty in another person's name.
                        if(quest && can("giver") || reward && can("otherGiver"))Choice(t("Od","From"),giver,people,pl,selectedLabel=if(giver==me)t("Ty","You") else people[giver]){giver=it;if(!quest && target==giver)target=""}
                        if(!quest || can("visibility"))Choice(t("Widoczność","Visibility"),visibility,mapOf("all" to t("Wszyscy","Everyone"),"private" to t("Prywatne","Private"),"role" to t("Rola","Role")),pl){visibility=it}
                        if(visibility=="role")Choice(t("Rola","Role"),role,roles,pl){role=it}
                        if(quest && deadline.isNotEmpty())Toggle(t("Automatyczna porażka po terminie","Fail automatically when overdue"),fail){fail=it}
                    }
                }
            }
        }
        }
        }
    }
    }
}

private fun Modifier.underline(color:Color)=drawBehind {
    drawLine(color,Offset(0f,size.height),Offset(size.width,size.height),2.dp.toPx(),pathEffect=PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(),4.dp.toPx())))
}

@Composable
private fun PersonTray(scene:BoardScene,ids:List<String>,chosen:String,choose:(String)->Unit) {
    val c=MaterialTheme.colorScheme
    val pl=scene.pl
    var query by remember { mutableStateOf("") }
    val all=ids
    if(all.size>16)SearchField(query,if(pl)"Szukaj" else "Search",pl,Modifier.fillMaxWidth().padding(vertical=4.dp)){query=it}
    // A large Hold shows the first people, and the search finds the rest.
    val ids=if(all.size<=16)all else matchingChoices(all.associateWith(scene::name),chosen,query).take(48)
    if(ids.isEmpty())Text(if(pl)"Brak wyników" else "No matches",Modifier.padding(vertical=16.dp),color=c.onSurfaceVariant)
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top=4.dp)) {
        val columns=(maxWidth/(if(largeText())96.dp else 62.dp)).toInt().coerceIn(1,maxOf(1,minOf(ids.size,8)))
        Column(verticalArrangement=Arrangement.spacedBy(12.dp)) {
            for(line in ids.chunked(columns))Row {
                for(id in line)Column(Modifier.weight(1f).clip(RoundedCornerShape(13.dp)).clickable(role=Role.Button){choose(id)}
                    .semantics(mergeDescendants=true) { selected=id==chosen }.padding(vertical=5.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                    val on=id==chosen
                    Box(Modifier.then(if(on)Modifier.border(2.dp,c.primary,RoundedCornerShape(18.dp)) else Modifier).padding(5.dp)){PersonMark(scene,id,RoundedCornerShape(13.dp),DpSize(44.dp,44.dp),17f)}
                    Text(scene.you(id),fontSize=13.sp,lineHeight=17.sp,maxLines=1,overflow=TextOverflow.Ellipsis,color=if(on)c.onSurface else c.onSurfaceVariant,fontWeight=if(on)FontWeight.Bold else FontWeight.Medium)
                }
                repeat(columns-line.size){Spacer(Modifier.weight(1f))}
            }
        }
    }
}

@Composable
private fun WhenTray(scene:BoardScene,deadline:String,change:(String)->Unit) {
    val ctx=LocalContext.current
    val c=MaterialTheme.colorScheme
    val board=boardColors()
    val pl=scene.pl
    val zone=scene.zone
    fun t(p:String,e:String)=if(pl)p else e
    val due=deadline.takeIf { it.isNotEmpty() }?.let { instant(it).atZone(zone) }
    val day=due?.toLocalDate()
    val time=due?.toLocalTime()?.withSecond(0)?.withNano(0)?.takeIf { it!=ANY_TIME }
    fun set(date:LocalDate,at:LocalTime?)=change(date.atTime(at ?: ANY_TIME).atZone(zone).toInstant().toString())
    fun shift(minutes:Long)=set(day ?: scene.today,if(time==null)LocalTime.of(18,0) else time.plusMinutes(minutes))
    fun calendar() { val first=day ?: scene.today
        DatePickerDialog(ctx,{ _,y,m,d -> set(LocalDate.of(y,m+1,d),time) },first.year,first.monthValue-1,first.dayOfMonth).show() }
    fun clock() { val first=time ?: LocalTime.of(18,0)
        TimePickerDialog(ctx,{ _,hour,minute -> set(day ?: scene.today,LocalTime.of(hour,minute)) },first.hour,first.minute,true).show() }
    DayRow(scene.today,pl,{ dayLabel(it,scene.today,pl) },{ _,date -> Modifier.background(if(date==day)c.primary else board.high) to if(date==day)c.onPrimary else c.onSurface }){set(it,time)}
    Row(Modifier.fillMaxWidth().padding(vertical=12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        @Composable fun step(symbol:String,label:String,minutes:Long)=Box(Modifier.size(48.dp,44.dp).clip(RoundedCornerShape(12.dp)).background(board.high).clickable(role=Role.Button){shift(minutes)}
            .semantics { contentDescription=label },contentAlignment=Alignment.Center){Glyph(symbol,20,c.onSurface,true)}
        step("minus",t("15 minut wcześniej","15 minutes earlier"),-15)
        Text(time?.toString() ?: t("Dowolna godzina","Any time"),Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(role=Role.Button,onClickLabel=t("Wybierz godzinę","Choose time")){clock()}.padding(vertical=8.dp),
            fontSize=20.sp,fontWeight=FontWeight.Bold,textAlign=TextAlign.Center)
        step("plus",t("15 minut później","15 minutes later"),15)
    }
    val large=largeText()
    FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp),maxItemsInEachRow=if(large)2 else 4) {
        for(hour in listOf(9,12,18,21)) { val at=LocalTime.of(hour,0);Pick(at.toString(),time==at,Modifier.weight(1f)){set(day ?: scene.today,at)} }
    }
    FlowRow(horizontalArrangement=Arrangement.spacedBy(4.dp)) {
        @Composable fun link(label:String,click:()->Unit)=TextButton(onClick=click,contentPadding=PaddingValues(horizontal=8.dp)){Text(label,fontSize=14.sp,fontWeight=FontWeight.SemiBold)}
        link(if(day!=null && scene.today.until(day,java.time.temporal.ChronoUnit.DAYS) !in 0..6)dayLabel(day,scene.today,pl) else t("Inny dzień","Other day"),::calendar)
        if(time!=null)link(t("Dowolna godzina","Any time")){set(day!!,null)}
        if(day!=null)link(t("Bez terminu","No deadline")){change("")}
    }
}

@Composable
private fun EntryDraft.RepeatTray(scene:BoardScene,units:Map<String,String>) {
    val pl=scene.pl
    fun t(p:String,e:String)=if(pl)p else e
    FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        for((label,value) in listOf(t("Codziennie","Every day") to ("day" to "1"),t("Co 2 dni","Every 2 days") to ("day" to "2"),t("Co tydzień","Every week") to ("week" to "1"),t("Co miesiąc","Every month") to ("month" to "1"))) {
            val on=unit==value.first && every==value.second
            Pick(label,on,Modifier.widthIn(min=72.dp)){ if(on)unit="" else {
                unit=value.first;every=value.second
                if(deadline.isEmpty())deadline=dueOn(scene.today,null,Instant.now(),scene.zone)
            } }
        }
    }
    Choice(t("Powtarzaj","Repeat"),unit,units,pl){unit=it;every="1"}
    if(unit!="") {
        if(unit!="year")OutlinedTextField(every,{every=it.filter(Char::isDigit).take(3)},Modifier.fillMaxWidth(),singleLine=true,
            keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number,imeAction=ImeAction.Done),label={Text(t("Co","Every")+" (1–"+repeatLimits[unit]+")")})
        Choice(t("Następne zadanie","Next quest"),schedule,mapOf("fixed" to t("O stałej porze","On a fixed schedule"),"after" to t("Po zamknięciu","After closing")),pl){schedule=it}
    }
}

@Composable
private fun EntryDraft.RemindTray(vm:AccountModel,h:String,scene:BoardScene,can:(String)->Boolean) {
    val pl=scene.pl
    val c=MaterialTheme.colorScheme
    val full=Modifier.fillMaxWidth()
    fun t(p:String,e:String)=if(pl)p else e
    fun remove(rule:JSONObject){messages.remove(rule.value("id"));soundsByRule.remove(rule.value("id"));alarms=alarms.filter { it!==rule }}
    NotificationPrompt(pl)
    if(!holdSends(vm.groups,h,NoticeType.REMINDER))Text(t("Ten Hold nie wysyła teraz przypomnień.","This Hold doesn’t send reminders right now."),fontSize=13.sp,lineHeight=18.sp,color=c.onSurfaceVariant)
    if(can("notify"))FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        for((label,minutes) in listOf(t("10 min przed","10 min before") to 10,t("1 godz. przed","1 hour before") to 60,t("1 dzień przed","1 day before") to 1440)) {
            val rule=alarms.find { it.value("type")=="before" && it.optInt("min")==minutes }
            Pick(label,rule!=null) {
                if(rule!=null)remove(rule)
                else {
                    // A reminder before the deadline needs a day and an hour.
                    val due=deadline.takeIf { it.isNotEmpty() }?.let { instant(it).atZone(scene.zone) }
                    if(due==null || due.toLocalTime().withSecond(0).withNano(0)==ANY_TIME)deadline=dueOn(due?.toLocalDate() ?: scene.today,LocalTime.of(18,0),Instant.now(),scene.zone)
                    alarms=alarms+JSONObject().put("id",UUID.randomUUID().toString()).put("type","before").put("min",minutes).put("only",false).put("sound","default").put("loop",false)
                }
            }
        }
    }
    for(a in alarms) {
        Row(full.padding(top=8.dp),verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(a.reminderLabel(pl),fontWeight=FontWeight.SemiBold)
                Text(a.reminderDetails(pl),fontSize=13.sp,lineHeight=18.sp,color=c.onSurfaceVariant)
                if(a.value("type")=="before" && deadline.isEmpty())FieldProblem(t("Wybierz termin","Choose a deadline"))
                if(a.optBoolean("only") && target.isEmpty())FieldProblem(t("Wybierz wykonawcę","Choose a questee"))
                val note=messages.value(a.value("id"))
                if(note.isNotBlank())Text(note,fontSize=13.sp)
            }
            IconButton(onClick={remove(a)},modifier=Modifier.semantics { contentDescription=t("Usuń","Remove") }){Glyph("close",18)}
        }
    }
    Expander("bell",t("Własne przypomnienie","Custom reminder"),if(alarmPanel)"" else t("Cykliczne, trwałe, dźwięk, treść","Recurring, persistent, sound, message"),alarmPanel,!uploadingAudio){alarmPanel=!alarmPanel}
    if(!alarmPanel)return
    val types=linkedMapOf<String,String>()
    if(can("notify")) {
        types["cycle"]=t("Cykliczne","Recurring")
        if(deadline!="")types["before"]=t("Przed terminem","Before due")
    }
    if(can("lasting"))types["lasting"]=t("Trwałe","Persistent")
    val sounds=linkedMapOf("quiet" to t("Cichy","Silent"),"default" to t("Systemowy","System"))
    if(can("sound"))sounds["custom"]=t("Własny","Custom")
    Choice(t("Typ","Type"),typ,types,pl){typ=it}
    if(typ!="lasting")DurationField(if(typ=="before")t("Ile przed terminem","Time before the deadline") else t("Powtarzaj co","Repeat every"),mins,pl){mins=it}
    Choice(t("Dźwięk","Sound"),sound,sounds,pl){sound=it}
    if(sound=="custom") {
        Row(verticalAlignment=Alignment.CenterVertically) {
            AddFile(vm,h,pl,audioUpload,audioOnly=true){audio=it}
            Text(audio?.value("name") ?: t("Wybierz plik dźwiękowy","Choose an audio file"))
        }
        FailedUploadRow(vm,h,pl,audioUpload){audio=it}
    }
    if(typ=="lasting" && can("loop") && sound!="quiet")Toggle(t("Zapętl dźwięk","Loop sound"),loop){loop=it}
    if(target!="")Toggle(t("Tylko wykonawca","Questee only"),only){only=it}
    OutlinedTextField(reminderText,{reminderText=it.take(240)},full,label={Text(t("Treść przypomnienia na czacie (opcjonalna)","Chat reminder (optional)"))})
    Action(t("Dodaj przypomnienie","Add reminder"),"plus",!uploadingAudio && typ in types && (typ=="lasting" || (mins.toIntOrNull() ?: 0)>0) && (sound!="custom" || audio!=null),Weight.TONE) {
        val id=UUID.randomUUID().toString()
        if(sound=="custom")soundsByRule.put(id,audio)
        if(reminderText.isNotBlank())messages=JSONObject(messages.toString()).put(id,reminderText.trim())
        reminderText=""
        alarms=alarms+JSONObject().put("id",id).put("type",typ).put("min",if(typ!="lasting")mins.toInt() else null)
            .put("only",only && target!="").put("sound",sound).put("loop",can("loop") && loop && typ=="lasting" && sound!="quiet")
    }
}
