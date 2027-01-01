package app.questhold

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.zxing.BarcodeFormat
import com.journeyapps.barcodescanner.BarcodeEncoder
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.json.JSONObject

private data class Toast(val text:String,val bad:Boolean=false)

internal fun usesLeft(remaining:Int,pl:Boolean)=when(remaining) {
    -1 -> if(pl)"Bez limitu" else "No limit"
    1 -> if(pl)"Zostało: 1" else "1 invite left"
    else -> if(pl)"Zostało: $remaining" else "$remaining invites left"
}
internal fun inviteEnd(expires:String,pl:Boolean,today:LocalDate=LocalDate.now(),zone:ZoneId=ZoneId.systemDefault()):String {
    if(expires.isBlank()) return if(pl)"Bez terminu" else "No end date"
    val end=instant(expires).atZone(zone)
    val date=end.toLocalDate()
    return (if(pl)"Do " else "Until ")+when {
        date==today -> end.format(DateTimeFormatter.ofPattern("HH:mm"))
        date==today.plusDays(1) -> if(pl)"jutra" else "tomorrow"
        else -> date.format(DateTimeFormatter.ofPattern((if(pl)"d.MM" else "d MMM")+
            if(date.year==today.year)"" else if(pl)".yyyy" else " yyyy",Locale.ENGLISH))
    }
}

@Composable
private fun CountTabs(tabs:List<Triple<String,String,Int>>,selected:String,choose:(String)->Unit) {
    val c=MaterialTheme.colorScheme
    Box(Modifier.padding(horizontal=12.dp,vertical=4.dp)) { ChoiceTrack(largeText(),c.surfaceContainer) { place ->
        tabs.forEach { (key,label,count) ->
            val on=key==selected
            Row(place.clip(CircleShape).background(if(on)c.raised else Color.Transparent).selectable(on,role=Role.Tab){choose(key)}
                .heightIn(min=48.dp).padding(horizontal=4.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp,Alignment.CenterHorizontally)) {
                    Text(label,Modifier.weight(1f,false),fontWeight=FontWeight.SemiBold,color=if(on)c.onSurface else c.onSurfaceVariant,fontSize=15.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                    Caption(count.toString(),Modifier.background(if(on)c.primary else c.surfaceVariant,CircleShape).defaultMinSize(minWidth=22.dp)
                        .padding(horizontal=6.dp,vertical=2.dp),if(on)c.onPrimary else c.onSurfaceVariant,strong=true,align=TextAlign.Center)
            }
        }
    } }
}

@Composable
private fun Blank(symbol:String,title:String,text:String,action:@Composable ()->Unit={}) {
    val c=MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(32.dp),horizontalAlignment=Alignment.CenterHorizontally,
        verticalArrangement=Arrangement.spacedBy(8.dp,Alignment.CenterVertically)) {
        Box(Modifier.size(84.dp).dashed(c.outline.copy(alpha=.6f),42.dp,2.dp),contentAlignment=Alignment.Center){Glyph(symbol,36,c.onSurfaceVariant)}
        Text(title,fontSize=17.sp,fontWeight=FontWeight.Bold,textAlign=TextAlign.Center)
        Detail(text,align=TextAlign.Center)
        action()
    }
}

@Composable private fun LeftPill(invite:JSONObject,pl:Boolean) {
    val c=MaterialTheme.colorScheme
    Pill(usesLeft(invite.optInt("remaining"),pl),c.surfaceVariant,c.quiet)
}

// The whole invitations page. The detail "invite" is the same page with the form for a new link open.
@Composable
internal fun Invites(vm:AccountModel,group:JSONObject,pl:Boolean) {
    fun t(p:String,e:String)=if(pl)p else e
    val c=MaterialTheme.colorScheme
    val context=LocalContext.current
    val h=group.value("id")
    val me=vm.groups.value("me")
    val access=remember(group,me) { HoldAccess(group,me) }
    val reviews=access.can("review")
    val creates=access.can("invite") && !vm.outdated
    val names=access.members.associate { it.value("person") to it.value("nickname") }
    val links=access.links.sortedByDescending { it.value("code")==vm.lastInvite }
    val scope=rememberCoroutineScope()
    var chosen by rememberSaveable(h) { mutableStateOf("requests") }
    val tab=if(reviews)chosen else "links"
    val list=rememberLazyListState()
    // The list keeps its place when a new link appears above it.
    LaunchedEffect(vm.lastInvite) { if(vm.lastInvite.isNotEmpty()) list.scrollToItem(0) }
    var toast by remember(h) { mutableStateOf<Toast?>(null) }
    var code by remember(h) { mutableStateOf("") }
    LaunchedEffect(toast) { if(toast!=null) { delay(3000);toast=null } }
    DisposableEffect(h) { onDispose { vm.lastInvite="" } }
    fun problem(reason:String)=when(reason) {
        "queued" -> t("Zapisano. Zmiana zostanie wysłana po odzyskaniu sieci.","Saved. The change will be sent when you’re back online.")
        else -> problemText(reason,pl)
    }
    // Problems of commands sent from elsewhere, such as Refresh.
    LaunchedEffect(vm.error) {
        if(vm.error && vm.detail=="invites") {
            delay(300)
            if(vm.error) { toast=Toast(problem(vm.notice),true);vm.error=false;vm.notice="" }
        }
    }
    fun copy(text:String,told:String) {
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Ganek",text))
        toast=Toast(told)
    }
    fun share(link:String)=context.startActivity(Intent.createChooser(
        Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,link),null))
    fun revoke(token:String) {
        scope.launch {
            val reason=vm.settled("cancel",JSONObject().put("code",token),h)
            vm.error=false
            vm.notice=""
            toast=if(reason.isEmpty())Toast(t("Link cofnięty","Link revoked")) else Toast(problem(reason),reason!="queued")
        }
    }
    fun meta(invite:JSONObject)=listOfNotNull(
        if(!invite.optBoolean("review"))t("Wejście od razu","Enters at once") else if(reviews)t("Ty zatwierdzasz","You approve") else t("Wymaga zgody","Needs approval"),
        access.roles.find { it.value("id")==invite.value("role_id") }?.value("title"),inviteEnd(invite.value("expires"),pl)).joinToString(" · ")

    Column(Modifier.fillMaxSize()) {
        Box(Modifier.padding(horizontal=16.dp,vertical=8.dp)) { Heading(t("Zaproszenia","Invitations")) }
        if(reviews) CountTabs(listOf(Triple("requests",t("Prośby","Requests"),access.waiting.size),Triple("links",t("Linki","Links"),links.size)),tab){chosen=it}
        PullToRefresh(pl,vm::reload,Modifier.fillMaxWidth().weight(1f),vm.online && vm.detail=="invites") {
            if(tab=="requests") {
                if(access.waiting.isEmpty()) Blank("door",t("Nikt nie czeka","Nobody is at the door"),
                    t("Osoby, które użyją linku z zatwierdzaniem, czekają tu na decyzję.","People who use a link with approval wait here for your decision.")) {
                    Action(t("Zobacz linki","See links"),weight=Weight.TONE){chosen="links"}
                } else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=16.dp,vertical=8.dp)) {
                    Requests(vm,pl,h,access.waiting) { reason,name ->
                        toast=if("no rows" in reason)Toast(t("$name już nie czeka","$name is no longer waiting"),true) else Toast(problem(reason),reason!="queued")
                    }
                    Note(t("Dotknij osoby, aby zobaczyć szczegóły.","Tap a person for details."),Modifier.padding(vertical=12.dp))
                }
            } else if(links.isEmpty()) Blank("link",t("Brak aktywnych linków","No active links"),
                if(creates)t("Utwórz link, aby zaprosić pierwszą osobę.","Create one to invite the first person.") else "")
            else LazyColumn(Modifier.fillMaxSize(),list,contentPadding=PaddingValues(start=16.dp,end=16.dp,top=12.dp,bottom=72.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                items(links,key={it.value("code")}) { invite ->
                    LinkCard(invite,pl,if(invite.value("creator")==me)t("Ty","You") else names[invite.value("creator")] ?: "?",names[invite.value("creator")] ?: "?",meta(invite),
                        invite.value("code")==vm.lastInvite,access.canRevoke(invite) && !vm.outdated,!vm.busy,
                        revoke={revoke(invite.value("code"))},share={share(InviteLink.of(invite.value("code")))},
                        copy={copy(InviteLink.of(invite.value("code")),t("Link skopiowany","Link copied"))},qr={code=invite.value("code")})
                }
            }
            toast?.let { note ->
                Banner(if(note.bad)c.errorContainer else c.raised,Modifier.align(Alignment.BottomCenter).padding(16.dp),{toast=null}) {
                    val ink=if(note.bad)c.onErrorContainer else c.onSurface
                    Glyph(if(note.bad)"warn" else "check",18,ink,true)
                    Detail(note.text,color=ink)
                }
            }
        }
        if(creates) {
            WideButton(t("Nowy link","New link"),modifier=Modifier.padding(horizontal=16.dp,vertical=10.dp).fillMaxWidth().guide(Tip.INVITE),symbol="plus"){vm.detail="invite"}
        }
    }

    @Composable fun creator(invite:JSONObject) {
        val person=invite.value("creator")
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            Face(person,names[person] ?: "?",40)
            Column(Modifier.weight(1f)) {
                Text(if(person==me)t("Twój link","Created by you") else t("Tworzy: ","Created by ")+(names[person] ?: "?"),
                    fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis)
                Note(meta(invite))
                if(largeText()) LeftPill(invite,pl)
            }
            if(!largeText()) LeftPill(invite,pl)
        }
    }
    links.find { it.value("code")==code }?.let { invite ->
        val link=InviteLink.of(code)
        Sheet({code=""}) {
            Title(t("Daj do zeskanowania","Let them scan this"))
            val image=remember(link) { BarcodeEncoder().encodeBitmap(link,BarcodeFormat.QR_CODE,720,720).asImageBitmap() }
            Image(image,"QR",Modifier.align(Alignment.CenterHorizontally).widthIn(max=320.dp).fillMaxWidth(.8f).aspectRatio(1f).clip(rowShape))
            creator(invite)
        }
    }
    // The form closes as soon as the link exists, so the request runs in the scope of the page.
    if(vm.detail=="invite" && creates) NewInviteLink(access,pl,{vm.detail="invites"}) { args,failed ->
        scope.launch {
            val reason=vm.settled("invite",args,h)
            if(reason.isEmpty()) {
                chosen="links"
                toast=Toast(t("Link utworzony","Link created"))
            } else {
                vm.error=false
                vm.notice=""
                val text=if(reason=="offline")t("Nie utworzono. To wymaga połączenia.","Not created. This needs a connection.") else problem(reason)
                if(vm.detail=="invite") failed(text)
                else { toast=Toast(text,true) }
            }
        }
    }
}

@Composable
private fun LinkCard(invite:JSONObject,pl:Boolean,name:String,nickname:String,meta:String,fresh:Boolean,revocable:Boolean,idle:Boolean,
                     revoke:()->Unit,share:()->Unit,copy:()->Unit,qr:()->Unit) {
    fun t(p:String,e:String)=if(pl)p else e
    val c=MaterialTheme.colorScheme
    val shape=cardShape
    val stacked=largeText()
    val edge=if(fresh)Modifier.border(RING,c.primary,shape) else Modifier
    Column(Modifier.fillMaxWidth().clip(shape).background(c.surfaceContainer).then(edge)) {
        Row(Modifier.fillMaxWidth().padding(start=14.dp,top=4.dp,end=4.dp).heightIn(min=62.dp),verticalAlignment=Alignment.CenterVertically) {
            Face(invite.value("creator"),nickname,42)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f).padding(vertical=8.dp)) {
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    Text(name,Modifier.weight(1f),fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis)
                    if(!stacked) LeftPill(invite,pl)
                }
                Note(meta)
                if(stacked) LeftPill(invite,pl)
            }
            if(revocable) RoundIcon("bin",t("Cofnij link","Revoke link")+" · "+name,18,idle,click=revoke)
            else Spacer(Modifier.width(12.dp))
        }
        Row(Modifier.fillMaxWidth().padding(start=8.dp,top=4.dp,end=8.dp,bottom=8.dp).height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            @Composable fun RowScope.act(symbol:String,label:String,click:()->Unit) {
                Row(Modifier.weight(1f).heightIn(min=48.dp).clip(CircleShape).background(c.raised)
                    .clickable(role=Role.Button,onClick=click).padding(horizontal=4.dp),verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.spacedBy(8.dp,Alignment.CenterHorizontally)) {
                    if(!stacked) Glyph(symbol,18,c.quiet,true)
                    Detail(label,color=c.quiet,strong=true,lines=1)
                }
            }
            act("share",t("Wyślij","Share"),share)
            act("copy",t("Kopiuj","Copy"),copy)
            act("qr","QR",qr)
        }
    }
}


// A slider for a quick choice and a box for an exact number.
