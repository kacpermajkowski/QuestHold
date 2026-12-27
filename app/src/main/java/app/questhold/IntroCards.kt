package app.questhold

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.LifecycleResumeEffect

// The cards of Introduction, in place of the whole app. The practice is in IntroPractice.
@Composable
internal fun IntroCards(vm:AccountModel,profile:Snapshot,pl:Boolean,card:IntroCard,pickPhoto:()->Unit) {
    val intro=vm.intro
    val first=vm.firstHouse
    BackHandler(intro.step.back()!=null && (card!=IntroCard.REFUSED || intro.step==IntroStep.NOTIFY)) { intro.back() }
    // A House can still arrive from the server while the last card is open.
    if(card==IntroCard.START && !first)LaunchedEffect(Unit) { vm.introNext() }
    // Whoever only has to turn notifications on again is not on the way through the cards.
    val place=if(intro.step==IntroStep.DONE)null else when(card) {
        IntroCard.WELCOME -> 0
        IntroCard.NOTIFY,IntroCard.REFUSED -> 1
        else -> card.ordinal-1
    }
    val steps=IntroSteps(place,if(first || card==IntroCard.START)7 else 6)
    key(card) { when(card) {
        IntroCard.WELCOME -> WelcomeCard(vm,profile,pl,steps,pickPhoto)
        IntroCard.NOTIFY,IntroCard.REFUSED -> NoticeCard(vm,pl,steps,card==IntroCard.REFUSED)
        IntroCard.DEVICES -> DevicesCard(pl,steps,vm::introNext)
        IntroCard.FINISH,IntroCard.GIVE,IntroCard.ADD -> PracticeCard(card,profile,pl,steps,vm::introNext,vm::introSkip)
        IntroCard.START -> StartCard(pl,steps,vm::introOpen)
    } }
}

internal class IntroSteps(val place:Int?,val count:Int)

// The step dots, and next to them at most one small action.
@Composable
internal fun IntroBar(steps:IntroSteps,pl:Boolean,action:String?=null,click:()->Unit={}) {
    val c=MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(start=20.dp,end=8.dp).heightIn(min=56.dp),verticalAlignment=Alignment.CenterVertically) {
        val place=steps.place
        if(place==null)Spacer(Modifier.weight(1f))
        else Row(Modifier.weight(1f).semantics(mergeDescendants=true) { contentDescription=if(pl)"Krok ${place+1} z ${steps.count}" else "Step ${place+1} of ${steps.count}" },
            horizontalArrangement=Arrangement.spacedBy(7.dp)) {
            for(n in 0 until steps.count)Box(Modifier.size(if(n==place)22.dp else 8.dp,8.dp).background(if(n<=place)c.primary else c.track,CircleShape))
        }
        if(action!=null)Action(action,weight=Weight.PLAIN,click=click)
    }
}

@Composable
internal fun IntroTitle(text:String,modifier:Modifier=Modifier,align:TextAlign?=null)=Text(text,modifier.semantics { heading() },
    fontSize=if(largeText())19.sp else 27.sp,lineHeight=if(largeText())24.sp else 34.sp,fontWeight=FontWeight.Bold,textAlign=align)
@Composable
private fun IntroText(text:String,modifier:Modifier=Modifier,align:TextAlign?=null)=Text(text,modifier,color=MaterialTheme.colorScheme.onSurfaceVariant,
    fontSize=if(largeText())15.sp else 18.sp,lineHeight=if(largeText())20.sp else 25.sp,textAlign=align)

// Buttons stay at the bottom, the rest scrolls when the text is large.
@Composable
private fun IntroPage(title:String,steps:IntroSteps,pl:Boolean,action:String?=null,click:()->Unit={},buttons:@Composable ColumnScope.()->Unit={},content:@Composable ColumnScope.()->Unit) {
    Column(Modifier.fillMaxSize().semantics { paneTitle=title }) {
        IntroBar(steps,pl,action,click)
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min=maxHeight).padding(horizontal=20.dp,vertical=8.dp),
                verticalArrangement=Arrangement.spacedBy(if(largeText())10.dp else 16.dp),content=content)
        }
        Column(Modifier.fillMaxWidth().padding(start=20.dp,top=8.dp,end=20.dp,bottom=20.dp),verticalArrangement=Arrangement.spacedBy(10.dp),content=buttons)
    }
}

@Composable
private fun MainButton(label:String,enabled:Boolean=true,click:()->Unit)=WideButton(label,enabled,Modifier.fillMaxWidth().heightIn(min=62.dp),click=click)

// Someone who already has a profile only confirms it, so they can never create a second one here.
@Composable
private fun WelcomeCard(vm:AccountModel,profile:Snapshot,pl:Boolean,steps:IntroSteps,pickPhoto:()->Unit) {
    fun t(p:String,e:String)=if(pl)p else e
    val c=MaterialTheme.colorScheme
    val known=profile.name.isNotBlank()
    var name by rememberSaveable(profile.name) { mutableStateOf(profile.name) }
    val avatar=vm.photo ?: profile.avatar
    val changed=name.trim()!=profile.name || avatar!=profile.avatar
    val ready=name.isNotBlank() && (!vm.busy || known && !changed)
    fun go() { if(ready)vm.introduce(name,avatar) }
    val title=t("Witaj w Ganku","Welcome to Ganek")
    IntroPage(title,steps,pl,if(pl)"English" else "Polski",{ vm.prefs(if(pl)"en" else "pl") },{
        MainButton(if(known)t("Dalej","Continue") else t("Utwórz profil","Create profile"),ready,::go)
        if(!known && vm.online)WideButton(t("Mam już profil","I already have a profile"),!vm.busy,outline=true,click=vm::start)
    }) {
        IntroTitle(title)
        val problem=when {
            known -> null
            vm.notice=="expiredLink" -> t("Kod jest już nieważny.","The code is no longer valid.")
            vm.error && vm.outdated -> t("Najpierw zaktualizuj Ganek.","Update Ganek first.")
            vm.error -> t("Operacja nie powiodła się. Sprawdź połączenie.","Operation failed. Check your connection.")
            else -> null
        }
        if(problem!=null)Detail(problem,Modifier.semantics { liveRegion=LiveRegionMode.Polite },c.error)
        Spacer(Modifier.height(4.dp))
        Column(Modifier.align(Alignment.CenterHorizontally),horizontalAlignment=Alignment.CenterHorizontally) {
            Box {
                Box(Modifier.clip(personShape(120)).clickable(!vm.busy,role=Role.Button,onClick=pickPhoto).semantics { contentDescription=t("Zmień zdjęcie","Change photo") }) {
                    Avatar(name,avatar,120,personColor(vm.groups.value("me")) ?: personColors[1])
                }
                EditMark(20)
            }
            if(avatar.isNotEmpty())Action(t("Usuń zdjęcie","Remove photo"),enabled=!vm.busy,weight=Weight.PLAIN) { vm.photo="" }
        }
        HoldField(name,{ if(it.length<=40)name=it },Modifier.fillMaxWidth(),singleLine=true,keyboardOptions=KeyboardOptions(imeAction=ImeAction.Done),
            keyboardActions=KeyboardActions(onDone={ go() }),label={ Text(t("Pseudonim","Display name")) })
        Spacer(Modifier.weight(1f))
        Row(Modifier.fillMaxWidth().background(c.surfaceContainer,cardShape).padding(18.dp),horizontalArrangement=Arrangement.spacedBy(14.dp)) {
            Glyph("lock",26,c.quiet,true)
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                Text(t("Bez hasła","No password"),fontSize=17.sp,fontWeight=FontWeight.Bold)
                Text(t("Utrata wszystkich połączonych urządzeń oznacza utratę dostępu do profilu.",
                    "If you lose all linked devices, you lose access to this profile."),color=c.onSurfaceVariant,fontSize=16.sp,lineHeight=22.sp)
            }
        }
    }
}

// Ganek cannot be used without notifications, so this card has no way around it.
// Coming back from the dialog or the settings resumes the app, which checks again and moves on.
@Composable
private fun NoticeCard(vm:AccountModel,pl:Boolean,steps:IntroSteps,refused:Boolean) {
    fun t(p:String,e:String)=if(pl)p else e
    val activity=LocalActivity.current
    val request=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        vm.checkNotifications()
        if(!vm.notified)vm.intro.refused=true
    }
    val title=if(refused)t("Powiadomienia są wyłączone","Notifications are off") else t("Nie przegap zadania","Never miss a quest")
    IntroPage(title,steps,pl,buttons={
        when {
            refused -> MainButton(t("Otwórz ustawienia","Open settings")) {
                activity?.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,activity.packageName))
            }
            vm.notified -> MainButton(t("Dalej","Continue"),click=vm::introNext)
            else -> MainButton(t("Włącz powiadomienia","Turn on notifications")) { request.launch(Manifest.permission.POST_NOTIFICATIONS) }
        }
    }) {
        Spacer(Modifier.weight(1f))
        if(refused)SettingsSample(pl) else ReminderSample(pl)
        Spacer(Modifier.height(if(largeText())0.dp else 16.dp))
        IntroTitle(title,Modifier.fillMaxWidth(),TextAlign.Center)
        IntroText(if(refused)t("Włącz je, aby używać Ganku.","Turn them on to use Ganek.")
            else t("Ganek wymaga powiadomień.","Ganek needs notifications."),Modifier.fillMaxWidth(),TextAlign.Center)
        Spacer(Modifier.weight(1f))
    }
}

@Composable
private fun AppLine(note:String) {
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        Image(painterResource(R.drawable.mark),null,Modifier.size(26.dp))
        Text("Ganek",Modifier.weight(1f,false),fontSize=15.sp,fontWeight=FontWeight.Bold,maxLines=1)
        if(note.isNotEmpty() && !largeText())Note(note)
    }
}

// Looks like the reminder that the phone shows.
@Composable
private fun ReminderSample(pl:Boolean) {
    fun t(p:String,e:String)=if(pl)p else e
    val c=MaterialTheme.colorScheme
    val large=largeText()
    if(!large)Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.Center) {
        Disc(112,c.surfaceContainer) { Glyph("bell",48,c.primary,true) }
    }
    Column(Modifier.fillMaxWidth().clearAndSetSemantics {}.background(c.surfaceContainer,cardShape).padding(20.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        AppLine(t("teraz","now"))
        Text(t("Przypomnienie o zadaniu","Quest reminder"),Modifier.background(c.raised,CircleShape).padding(horizontal=10.dp,vertical=4.dp),
            fontSize=if(large)12.sp else 14.sp,lineHeight=if(large)16.sp else 19.sp,fontWeight=FontWeight.SemiBold)
        Text(t("Podlać kwiaty","Water the plants"),fontSize=if(large)17.sp else 21.sp,lineHeight=if(large)22.sp else 27.sp,fontWeight=FontWeight.Bold)
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Text(t("Do terminu","Due in"),color=c.onSurfaceVariant,fontSize=if(large)13.sp else 16.sp)
            Text("29:58",fontSize=if(large)15.sp else 21.sp,fontWeight=FontWeight.Bold)
        }
    }
}

// The switch to look for in the settings of the phone.
@Composable
private fun SettingsSample(pl:Boolean) {
    val c=MaterialTheme.colorScheme
    val large=largeText()
    if(!large)Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.Center) {
        Disc(112,c.surfaceContainer) {
            Glyph("bell",48,c.onSurfaceVariant,true)
            Canvas(Modifier.size(56.dp)) {
                drawLine(c.surfaceContainer,Offset(size.width*.1f,size.height*.04f),Offset(size.width*.98f,size.height*.9f),10.dp.toPx(),StrokeCap.Round)
                drawLine(c.onSurfaceVariant,Offset(size.width*.06f,size.height*.08f),Offset(size.width*.94f,size.height*.94f),4.dp.toPx(),StrokeCap.Round)
            }
        }
    }
    Column(Modifier.fillMaxWidth().clearAndSetSemantics {}.background(c.surfaceContainer,cardShape).padding(20.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
        AppLine("")
        val words=@Composable { modifier:Modifier -> Text(if(pl)"Zezwalaj na powiadomienia" else "Allow notifications",modifier,
            fontSize=if(large)15.sp else 18.sp,lineHeight=if(large)20.sp else 24.sp,fontWeight=FontWeight.Bold) }
        val switch=@Composable { Box(Modifier.border(RING,c.primary,CircleShape).padding(horizontal=7.dp)) { HoldSwitch(false,true) } }
        // Beside the switch, the long Polish word would break.
        if(large) { words(Modifier);switch() }
        else Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) { words(Modifier.weight(1f));switch() }
    }
}

@Composable
private fun DevicesCard(pl:Boolean,steps:IntroSteps,next:()->Unit) {
    fun t(p:String,e:String)=if(pl)p else e
    val title=t("Aparat i mikrofon","Camera and microphone")
    IntroPage(title,steps,pl,buttons={ MainButton(t("Dalej","Continue"),click=next) }) {
        IntroTitle(title)
        IntroText(t("Możesz to pominąć.","You can skip these."))
        AllowTile(pl,"qr",t("Aparat","Camera"),t("Skanuj kody, aby dołączyć do Domu lub połączyć telefon","Scan a code to join a House or link a phone"),Manifest.permission.CAMERA)
        AllowTile(pl,"mic",t("Mikrofon","Microphone"),t("Nagrywaj i dyktuj wiadomości","Record and dictate messages"),Manifest.permission.RECORD_AUDIO)
    }
}

@Composable
private fun AllowTile(pl:Boolean,symbol:String,name:String,use:String,permission:String) {
    val c=MaterialTheme.colorScheme
    val large=largeText()
    val activity=LocalActivity.current ?: return
    fun granted()=activity.checkSelfPermission(permission)==PackageManager.PERMISSION_GRANTED
    var allowed by remember { mutableStateOf(granted()) }
    // Android shows no dialog any more, so only the settings are left.
    var blocked by remember { mutableStateOf(false) }
    val request=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        allowed=granted()
        blocked=!allowed && !activity.shouldShowRequestPermissionRationale(permission)
    }
    LifecycleResumeEffect(permission) {
        allowed=granted()
        onPauseOrDispose {}
    }
    Column(Modifier.fillMaxWidth().background(c.surfaceContainer,cardShape).padding(if(large)14.dp else 18.dp),verticalArrangement=Arrangement.spacedBy(if(large)8.dp else 16.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)) {
            Disc(if(large)44 else 54,c.raised) { Glyph(symbol,if(large)22 else 27,c.quiet,true) }
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)) {
                Text(name,fontSize=if(large)16.sp else 20.sp,lineHeight=if(large)21.sp else 26.sp,fontWeight=FontWeight.Bold)
                if(!large)Text(use,color=c.onSurfaceVariant,fontSize=16.sp,lineHeight=22.sp)
            }
        }
        // Beside the symbol, large words would have too little room.
        if(large)Text(use,color=c.onSurfaceVariant,fontSize=14.sp,lineHeight=19.sp)
        if(!allowed)WideButton(if(blocked)(if(pl)"Otwórz ustawienia" else "Open settings") else if(pl)"Zezwól" else "Allow",
            modifier=Modifier.fillMaxWidth().semantics { contentDescription=(if(blocked)(if(pl)"Otwórz ustawienia" else "Open settings") else if(pl)"Zezwól" else "Allow")+" · "+name },outline=true) {
            if(blocked)activity.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.fromParts("package",activity.packageName,null)))
            else request.launch(permission)
        } else Row(Modifier.fillMaxWidth().heightIn(min=if(large)44.dp else 54.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp,Alignment.CenterHorizontally)) {
            ChosenMark()
            Text(if(pl)"Zezwolono" else "Allowed",color=c.primary,fontSize=16.sp,fontWeight=FontWeight.Bold)
        }
    }
}

@Composable
private fun StartCard(pl:Boolean,steps:IntroSteps,open:(String)->Unit) {
    fun t(p:String,e:String)=if(pl)p else e
    val c=MaterialTheme.colorScheme
    val title=t("Wszystko gotowe","You’re ready")
    IntroPage(title,steps,pl) {
        IntroTitle(title)
        IntroText(t("Dom to grupa ze wspólnymi zadaniami.","A House is a group that shares quests."))
        StartTile("flag",t("Utwórz Dom","Create a House"),t("Dla rodziny, znajomych lub zespołu","For family, friends or a team"),c.primary,c.onPrimary,c.onPrimary) { open("create") }
        StartTile("qr",t("Dołącz z zaproszeniem","Join with an invite"),t("Zeskanuj kod lub wklej link","Scan a code or paste a link"),c.surfaceContainer,c.onSurface,c.onSurfaceVariant) { open("join") }
    }
}

@Composable
private fun ColumnScope.StartTile(symbol:String,name:String,note:String,fill:Color,ink:Color,quiet:Color,click:()->Unit) {
    Column(Modifier.weight(1f).fillMaxWidth().clip(cardShape).background(fill).clickable(role=Role.Button,onClick=click).padding(24.dp),verticalArrangement=Arrangement.SpaceBetween) {
        Glyph(symbol,48,ink,true)
        Column(Modifier.padding(top=16.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
            Text(name,color=ink,fontSize=if(largeText())18.sp else 25.sp,lineHeight=if(largeText())23.sp else 32.sp,fontWeight=FontWeight.Bold)
            Text(note,color=quiet,fontSize=if(largeText())14.sp else 17.sp,lineHeight=if(largeText())19.sp else 23.sp)
        }
    }
}
