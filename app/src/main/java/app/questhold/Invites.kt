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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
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

// Sends a command and waits for its answer. Empty means that the server accepted it.
private suspend fun AccountModel.settled(op:String,args:JSONObject,h:String):String {
    snapshotFlow { busy }.first { !it }
    hold(op,args,h)
    snapshotFlow { busy }.first { !it }
    return if(error) notice.ifEmpty { "failed" } else notice.takeIf { it in setOf("queued","offline","update") }.orEmpty()
}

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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Sheet(close:()->Unit,content:@Composable ColumnScope.()->Unit) {
    ModalBottomSheet(close,sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true)) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(horizontal=16.dp).padding(bottom=16.dp),
            verticalArrangement=Arrangement.spacedBy(12.dp),content=content)
    }
}
@Composable private fun SheetTitle(text:String)=Text(text,fontSize=19.sp,lineHeight=25.sp,fontWeight=FontWeight.Bold)

@Composable
private fun SheetRow(symbol:String,label:String,tint:Color,click:()->Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min=52.dp).clickable(role=Role.Button,onClick=click),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(16.dp)) {
        Glyph(symbol,20,tint)
        Text(label,color=if(symbol=="bin")tint else Color.Unspecified,fontWeight=FontWeight.Medium,fontSize=16.sp)
    }
}

// People who wait for a decision. A person with a request only the Keeper can settle has no buttons.
// Without 'report' the page around it shows problems.
@Composable
internal fun Requests(vm:AccountModel,pl:Boolean,h:String,people:List<JSONObject>,report:((String,String)->Unit)?=null) {
    fun t(p:String,e:String)=if(pl)p else e
    val c=MaterialTheme.colorScheme
    val scope=rememberCoroutineScope()
    var deciding by remember(h) { mutableStateOf<Pair<String,String>?>(null) }
    var opened by remember(h) { mutableStateOf("") }
    val idle=!vm.busy && !vm.outdated && deciding==null
    fun decide(op:String,member:JSONObject) {
        val person=member.value("person")
        opened=""
        deciding=person to op
        scope.launch {
            try {
                val problem=vm.settled(op,JSONObject().put("person",person),h)
                if(problem.isNotEmpty() && report!=null) {
                    vm.error=false
                    vm.notice=""
                    report(problem,member.value("nickname"))
                }
            } finally { deciding=null }
        }
    }
    fun wish(member:JSONObject)=member.value("requestedTitle").let { role ->
        if(role.isBlank())t("Chce dołączyć","Wants to join") else t("Prosi o rolę ","Asks for the role ")+role
    }
    Column(Modifier.fillMaxWidth()) {
        people.forEach { member ->
            val name=member.value("nickname")
            val locked=member.optBoolean("keeperReview")
            Row(Modifier.fillMaxWidth().clickable(onClickLabel=t("Szczegóły","Details")){opened=member.value("person")}.padding(vertical=8.dp),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                Face(member.value("person"),name,44)
                Column(Modifier.weight(1f).padding(start=4.dp)) {
                    Text(name,fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis)
                    Text(if(locked)t("Czeka na Keepera","Waiting for the Keeper") else wish(member),fontSize=13.sp,lineHeight=18.sp,color=c.onSurfaceVariant)
                }
                val now=deciding?.takeIf { it.first==member.value("person") }
                if(now!=null) {
                    CircularProgressIndicator(Modifier.size(16.dp),strokeWidth=2.dp)
                    Text(if(now.second=="approve")t("Wpuszczanie","Letting in") else t("Odrzucanie","Declining"),fontSize=13.sp,color=c.onSurfaceVariant)
                } else if(locked) Box(Modifier.size(48.dp),contentAlignment=Alignment.Center) { Glyph("lock",20,c.onSurfaceVariant) }
                else {
                    @Composable fun decision(symbol:String,label:String,fill:Color,ink:Color,op:String) {
                        Box(Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)).background(if(idle)fill else c.surfaceContainer)
                            .clickable(enabled=idle,role=Role.Button){decide(op,member)}.semantics { contentDescription="$label · $name" },
                            contentAlignment=Alignment.Center) { Glyph(symbol,20,if(idle)ink else c.onSurfaceVariant,true) }
                    }
                    decision("close",t("Odrzuć","Decline"),c.surfaceContainer,c.error,"reject")
                    decision("check",t("Wpuść","Let in"),c.primary,c.onPrimary,"approve")
                }
            }
            HorizontalDivider(Modifier.padding(start=56.dp),color=c.outlineVariant)
        }
    }
    people.find { it.value("person")==opened }?.let { member ->
        val name=member.value("nickname")
        val role=member.value("requestedTitle")
        Sheet({opened=""}) {
            Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Face(member.value("person"),name,72)
                Text(name,fontSize=20.sp,lineHeight=26.sp,fontWeight=FontWeight.Bold,textAlign=TextAlign.Center)
                Text(wish(member)+"."+if(member.optBoolean("keeperReview"))
                    t(" Osoba, która zaprosiła, nie może już jej nadać, więc przyjąć lub odrzucić może tylko Keeper.",
                        " The person who invited $name can no longer give it, so only the Keeper can accept or decline.") else "",
                    color=c.onSurfaceVariant,fontSize=14.sp,textAlign=TextAlign.Center)
            }
            if(member.optBoolean("keeperReview")) WideButton("OK",outline=true){opened=""}
            else {
                WideButton(if(role.isBlank())t("Wpuść","Let $name in") else t("Wpuść z rolą $role","Let $name in as $role"),idle){decide("approve",member)}
                Action(t("Odrzuć","Decline"),enabled=idle,weight=Weight.PLAIN,danger=true,modifier=Modifier.fillMaxWidth()){decide("reject",member)}
            }
        }
    }
}

@Composable
private fun CountTabs(tabs:List<Triple<String,String,Int>>,selected:String,choose:(String)->Unit) {
    val c=MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth()) {
        tabs.forEach { (key,label,count) ->
            val on=key==selected
            Column(Modifier.weight(1f).selectable(on,role=Role.Tab){choose(key)},horizontalAlignment=Alignment.CenterHorizontally) {
                Row(Modifier.heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    Text(label,fontWeight=if(on)FontWeight.Bold else FontWeight.Medium,color=if(on)c.primary else c.onSurfaceVariant,fontSize=15.sp)
                    Text(count.toString(),Modifier.background(if(on)c.primary else c.surfaceVariant,CircleShape).defaultMinSize(minWidth=22.dp)
                        .padding(horizontal=6.dp,vertical=2.dp),fontSize=12.sp,lineHeight=16.sp,fontWeight=FontWeight.Bold,
                        textAlign=TextAlign.Center,color=if(on)c.onPrimary else c.onSurfaceVariant)
                }
                Box(Modifier.fillMaxWidth().height(3.dp).background(if(on)c.primary else Color.Transparent))
            }
        }
    }
    HorizontalDivider(color=c.outlineVariant)
}

@Composable
private fun Blank(symbol:String,title:String,text:String,action:@Composable ()->Unit={}) {
    val c=MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(32.dp),horizontalAlignment=Alignment.CenterHorizontally,
        verticalArrangement=Arrangement.spacedBy(8.dp,Alignment.CenterVertically)) {
        Glyph(symbol,40,c.onSurfaceVariant)
        Text(title,fontSize=17.sp,fontWeight=FontWeight.Bold,textAlign=TextAlign.Center)
        Text(text,fontSize=14.sp,color=c.onSurfaceVariant,textAlign=TextAlign.Center)
        action()
    }
}

@Composable private fun LeftPill(invite:JSONObject,pl:Boolean) {
    val c=MaterialTheme.colorScheme
    Text(usesLeft(invite.optInt("remaining"),pl),Modifier.background(c.surfaceVariant,CircleShape).padding(horizontal=9.dp,vertical=3.dp),
        fontSize=12.sp,lineHeight=16.sp,fontWeight=FontWeight.SemiBold,color=c.primary,maxLines=1)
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
    val links=group.rows("invites").sortedByDescending { it.value("code")==vm.lastInvite }
    val scope=rememberCoroutineScope()
    var chosen by rememberSaveable(h) { mutableStateOf("requests") }
    val tab=if(reviews)chosen else "links"
    val list=rememberLazyListState()
    // The list keeps its place when a new link appears above it.
    LaunchedEffect(vm.lastInvite) { if(vm.lastInvite.isNotEmpty()) list.scrollToItem(0) }
    var toast by remember(h) { mutableStateOf<Toast?>(null) }
    var menu by remember(h) { mutableStateOf("") }
    var code by remember(h) { mutableStateOf("") }
    var words by remember(h) { mutableStateOf("") }
    var confirm by remember(h) { mutableStateOf<Confirmation?>(null) }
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
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("QuestHold",text))
        toast=Toast(told)
    }
    fun share(link:String)=context.startActivity(Intent.createChooser(
        Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,link),null))
    fun revoke(token:String) {
        menu=""
        confirm=Confirmation(t("Cofnąć ten link?","Revoke this link?"),t("Link, kod QR i słowa przestaną działać. Wysłane już prośby pozostaną.",
            "The link, QR code and words stop working. Requests already sent stay."),t("Cofnij","Revoke"),t("Zostaw","Keep it")) {
            scope.launch {
                val reason=vm.settled("cancel",JSONObject().put("code",token),h)
                vm.error=false
                vm.notice=""
                toast=if(reason.isEmpty())Toast(t("Link cofnięty","Link revoked")) else Toast(problem(reason),reason!="queued")
            }
        }
    }
    fun meta(invite:JSONObject)=listOfNotNull(
        if(!invite.optBoolean("review"))t("Wejście od razu","Enters at once") else if(reviews)t("Ty zatwierdzasz","You approve") else t("Wymaga zgody","Needs approval"),
        access.roles.find { it.value("id")==invite.value("role_id") }?.value("title"),inviteEnd(invite.value("expires"),pl)).joinToString(" · ")
    ConfirmDialog(confirm,pl){confirm=null}

    Column(Modifier.fillMaxSize()) {
        Box(Modifier.padding(horizontal=16.dp,vertical=8.dp)) { Heading(t("Zaproszenia","Invitations")) }
        if(reviews) CountTabs(listOf(Triple("requests",t("Prośby","Requests"),access.waiting.size),Triple("links",t("Linki","Links"),links.size)),tab){chosen=it}
        Box(Modifier.fillMaxWidth().weight(1f)) {
            if(tab=="requests") {
                if(access.waiting.isEmpty()) Blank("door",t("Nikt nie czeka","Nobody is at the door"),
                    t("Osoby, które użyją linku z zatwierdzaniem, czekają tu na decyzję.","People who use a link with approval wait here for your decision.")) {
                    Action(t("Zobacz linki","See links"),weight=Weight.TONE){chosen="links"}
                } else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=16.dp,vertical=8.dp)) {
                    Requests(vm,pl,h,access.waiting) { reason,name ->
                        toast=if("no rows" in reason)Toast(t("$name już nie czeka","$name is no longer waiting"),true) else Toast(problem(reason),reason!="queued")
                    }
                    Text(t("Dotknij osoby, aby zobaczyć szczegóły.","Tap a person for details."),Modifier.padding(vertical=12.dp),fontSize=13.sp,color=c.onSurfaceVariant)
                }
            } else if(links.isEmpty()) Blank("link",t("Brak aktywnych linków","No active links"),
                if(creates)t("Utwórz link, aby zaprosić pierwszą osobę.","Create one to invite the first person.") else "")
            else LazyColumn(Modifier.fillMaxSize(),list,contentPadding=PaddingValues(start=16.dp,end=16.dp,top=12.dp,bottom=72.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                items(links,key={it.value("code")}) { invite ->
                    LinkCard(invite,pl,if(invite.value("creator")==me)t("Ty","You") else names[invite.value("creator")] ?: "?",meta(invite),
                        invite.value("code")==vm.lastInvite,access.canRevoke(invite) && !vm.busy && !vm.outdated,
                        more={menu=invite.value("code")},revoke={revoke(invite.value("code"))},share={share(InvitePhrase.link(invite.value("code")))},
                        copy={copy(InvitePhrase.link(invite.value("code")),t("Link skopiowany","Link copied"))},qr={code=invite.value("code")})
                }
            }
            toast?.let { note ->
                Row(Modifier.align(Alignment.BottomCenter).padding(16.dp).fillMaxWidth()
                    .background(if(note.bad)c.errorContainer else c.onSurface,RoundedCornerShape(12.dp)).clickable{toast=null}
                    .padding(horizontal=14.dp,vertical=12.dp).semantics { liveRegion=LiveRegionMode.Polite },
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    val ink=if(note.bad)c.onErrorContainer else c.surface
                    Glyph(if(note.bad)"warn" else "check",18,ink,true)
                    Text(note.text,color=ink,fontSize=14.sp,fontWeight=FontWeight.Medium)
                }
            }
        }
        if(creates) {
            HorizontalDivider(color=c.outlineVariant)
            Button({vm.detail="invite"},Modifier.padding(horizontal=16.dp,vertical=10.dp).fillMaxWidth().heightIn(min=48.dp),
                shape=RoundedCornerShape(10.dp)) {
                Glyph("plus",18,bold=true)
                Spacer(Modifier.width(8.dp))
                Text(t("Nowy link","New link"))
            }
        }
    }

    @Composable fun creator(invite:JSONObject) {
        val person=invite.value("creator")
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            Face(person,names[person] ?: "?",40)
            Column(Modifier.weight(1f)) {
                Text(if(person==me)t("Twój link","Created by you") else t("Tworzy: ","Created by ")+(names[person] ?: "?"),
                    fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis)
                Text(meta(invite),fontSize=13.sp,lineHeight=18.sp,color=c.onSurfaceVariant)
            }
            LeftPill(invite,pl)
        }
    }
    links.find { it.value("code")==menu }?.let { invite ->
        Sheet({menu=""}) {
            creator(invite)
            Column {
                SheetRow("text",t("Pokaż 16 słów","Show 16 words"),c.primary){words=menu;menu=""}
                if(access.canRevoke(invite) && !vm.outdated) SheetRow("bin",t("Cofnij","Revoke"),c.error){revoke(menu)}
            }
        }
    }
    links.find { it.value("code")==code }?.let { invite ->
        val link=InvitePhrase.link(code)
        Sheet({code=""}) {
            SheetTitle(t("Daj do zeskanowania","Let them scan this"))
            val image=remember(link) { BarcodeEncoder().encodeBitmap(link,BarcodeFormat.QR_CODE,720,720).asImageBitmap() }
            Image(image,"QR",Modifier.align(Alignment.CenterHorizontally).widthIn(max=320.dp).fillMaxWidth(.8f).aspectRatio(1f).clip(RoundedCornerShape(14.dp)))
            creator(invite)
            Action(t("Użyj 16 słów","Use 16 words"),"text",weight=Weight.PLAIN,modifier=Modifier.fillMaxWidth()){words=code;code=""}
        }
    }
    links.find { it.value("code")==words }?.let {
        val phrase=remember(words) { InvitePhrase.encode(words) }
        Sheet({words=""}) {
            SheetTitle(t("16 słów do dołączenia","16 words to join"))
            Text(phrase,fontSize=18.sp,lineHeight=27.sp)
            Text(words.chunked(4).joinToString("-"),fontSize=12.sp,color=c.onSurfaceVariant)
            WideButton(t("Kopiuj słowa","Copy the words"),outline=true) { words="";copy(phrase,t("Skopiowano 16 słów","16 words copied")) }
        }
    }
    // The form closes as soon as the link exists, so the request runs in the scope of the page.
    if(vm.detail=="invite" && creates) NewLink(access,pl,{vm.detail="invites"}) { args,failed ->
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
private fun LinkCard(invite:JSONObject,pl:Boolean,name:String,meta:String,fresh:Boolean,revocable:Boolean,
                     more:()->Unit,revoke:()->Unit,share:()->Unit,copy:()->Unit,qr:()->Unit) {
    fun t(p:String,e:String)=if(pl)p else e
    val c=MaterialTheme.colorScheme
    val shape=RoundedCornerShape(14.dp)
    val works=invite.optBoolean("authorized",true)
    val stacked=largeText()
    Column(Modifier.fillMaxWidth().clip(shape).background(c.surfaceContainer).then(if(fresh)Modifier.border(2.dp,c.primary,shape) else Modifier)) {
        Row(Modifier.fillMaxWidth().padding(start=12.dp).heightIn(min=62.dp),verticalAlignment=Alignment.CenterVertically) {
            Face(invite.value("creator"),name,38)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f).padding(vertical=8.dp)) {
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    Text(name,Modifier.weight(1f),fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis)
                    if(works && !stacked) LeftPill(invite,pl)
                }
                Text(if(works)meta else t("Nie działa, brak uprawnień","Not working, lost permission"),fontSize=13.sp,lineHeight=18.sp,
                    color=if(works)c.onSurfaceVariant else c.error)
                if(works && stacked) LeftPill(invite,pl)
            }
            if(works) IconButton(more,Modifier.semantics { contentDescription=t("Więcej","More")+" · "+name }) { Glyph("more",20,c.onSurfaceVariant,true) }
            else if(revocable) Action(t("Cofnij","Revoke"),weight=Weight.PLAIN,danger=true,modifier=Modifier.padding(end=4.dp),click=revoke)
            else Spacer(Modifier.width(12.dp))
        }
        if(works) {
            HorizontalDivider(color=c.outlineVariant)
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                @Composable fun RowScope.act(symbol:String,label:String,click:()->Unit) {
                    Row(Modifier.weight(1f).heightIn(min=48.dp).clickable(role=Role.Button,onClick=click),verticalAlignment=Alignment.CenterVertically,
                        horizontalArrangement=Arrangement.spacedBy(8.dp,Alignment.CenterHorizontally)) {
                        if(!stacked) Glyph(symbol,18,c.primary)
                        Text(label,color=c.primary,fontWeight=FontWeight.SemiBold,fontSize=14.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                    }
                }
                act("share",t("Wyślij","Share"),share)
                VerticalDivider(color=c.outlineVariant)
                act("copy",t("Kopiuj","Copy"),copy)
                VerticalDivider(color=c.outlineVariant)
                act("qr","QR",qr)
            }
        }
    }
}

// One choice from a few. Longer labels get more room, and large text wraps into chips.
@Composable
private fun Segments(options:Map<String,String>,selected:String,choose:(String)->Unit) {
    val c=MaterialTheme.colorScheme
    if(largeText()) {
        FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) { Chips(options,selected,choose=choose) }
        return
    }
    Row(Modifier.fillMaxWidth().background(c.surfaceContainerHighest,RoundedCornerShape(12.dp)).padding(3.dp)) {
        options.forEach { (key,label) ->
            val on=key==selected
            Box(Modifier.weight(label.length.coerceAtLeast(4).toFloat()).heightIn(min=48.dp).clip(RoundedCornerShape(10.dp))
                .background(if(on)c.primary else Color.Transparent).selectable(on,role=Role.RadioButton){choose(key)},contentAlignment=Alignment.Center) {
                Text(label,color=if(on)c.onPrimary else c.onSurface,fontWeight=FontWeight.SemiBold,fontSize=13.sp,maxLines=1)
            }
        }
    }
}

@Composable
private fun NewLink(access:HoldAccess,pl:Boolean,close:()->Unit,create:(JSONObject,(String)->Unit)->Unit) {
    fun t(p:String,e:String)=if(pl)p else e
    val c=MaterialTheme.colorScheme
    var uses by rememberSaveable { mutableStateOf("1") }
    var otherUses by rememberSaveable { mutableStateOf("") }
    var days by rememberSaveable { mutableStateOf("") }
    var otherDays by rememberSaveable { mutableStateOf("") }
    var role by rememberSaveable { mutableStateOf("") }
    var review by rememberSaveable { mutableStateOf(true) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    var creating by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf("") }
    val multi=access.can("multi")
    val instant=access.can("instant")
    val given=access.inviteRoles
    val form=InviteForm(if(!multi)"1" else if(uses=="other")otherUses else uses,if(days=="other")otherDays else days,review || !instant,
        role.takeIf { id -> given.any { it.value("id")==id } }.orEmpty())
    // "Other" without a number must not mean "no limit".
    val complete=form.valid && !(multi && uses=="other" && otherUses.isEmpty()) && !(days=="other" && otherDays.isEmpty())
    Sheet(close) {
        if(choosing) {
            SheetTitle(t("Dodatkowa rola","Extra role"))
            Column {
                (listOf("" to t("Brak","None"))+given.map { it.value("id") to it.value("title") }).forEach { (id,title) ->
                    Row(Modifier.fillMaxWidth().heightIn(min=52.dp).selectable(id==form.role,role=Role.RadioButton){role=id;choosing=false},verticalAlignment=Alignment.CenterVertically) {
                        Text(title,Modifier.weight(1f),fontSize=16.sp,fontWeight=if(id==form.role)FontWeight.SemiBold else FontWeight.Normal)
                        if(id==form.role) Glyph("check",20,c.primary,true)
                    }
                }
            }
            return@Sheet
        }
        SheetTitle(t("Nowy link","New link"))
        @Composable fun number(label:String,value:String,digits:Int,change:(String)->Unit)=OutlinedTextField(value,{ change(it.filter(Char::isDigit).take(digits)) },
            Modifier.fillMaxWidth(),label={Text(label)},singleLine=true,keyboardOptions=androidx.compose.foundation.text.KeyboardOptions(
                keyboardType=androidx.compose.ui.text.input.KeyboardType.Number,imeAction=androidx.compose.ui.text.input.ImeAction.Done))
        if(multi) Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
            Text(t("Liczba zaproszeń","Invites"),fontSize=13.sp,color=c.onSurfaceVariant)
            Segments(linkedMapOf("1" to "1","5" to "5","10" to "10","" to t("Bez limitu","No limit"),"other" to t("Inna","Other")),uses){uses=it}
            if(uses=="other") number(t("Ile osób","How many people"),otherUses,7){otherUses=it}
        }
        Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
            Text(t("Działa przez","Works for"),fontSize=13.sp,color=c.onSurfaceVariant)
            Segments(linkedMapOf("" to t("Bez końca","No end"),"1" to t("1 dzień","1 day"),"7" to t("7 dni","7 days"),"30" to t("30 dni","30 days"),
                "other" to t("Inny","Other")),days){days=it}
            if(days=="other") number(t("Ile dni","How many days"),otherDays,4){otherDays=it}
        }
        if(given.isNotEmpty()) Row(Modifier.fillMaxWidth().heightIn(min=48.dp).clickable(role=Role.Button){choosing=true},
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Text(t("Dodatkowa rola","Extra role"),Modifier.weight(1f),fontWeight=FontWeight.Medium)
            Text(given.find { it.value("id")==form.role }?.value("title") ?: t("Brak","None"),color=c.primary,fontWeight=FontWeight.SemiBold,
                maxLines=1,overflow=TextOverflow.Ellipsis,modifier=Modifier.weight(1f,false))
            Glyph("down",16,c.primary)
        }
        if(instant) {
            HorizontalDivider(color=c.outlineVariant)
            Toggle(t("Zatwierdzanie","Approval"),review){review=it}
            Text(if(review)t("Prośby pojawią się w pierwszej karcie.","Requests appear in the first tab.")
                else t("Wyłączone: każdy z linkiem wchodzi od razu.","Off: anyone with the link enters at once."),fontSize=13.sp,color=c.onSurfaceVariant)
        }
        if(!multi && !instant && given.isEmpty()) Text(t("Możesz tworzyć linki dla jednej osoby, z zatwierdzaniem. Keeper może zezwolić na więcej.",
            "You can make links for one person, with approval. The Keeper can allow more."),fontSize=13.sp,lineHeight=18.sp,color=c.onSurfaceVariant)
        if(failure.isNotEmpty()) Text(failure,Modifier.semantics { liveRegion=LiveRegionMode.Polite },color=c.error,fontSize=14.sp)
        WideButton(if(creating)t("Tworzenie…","Creating…") else t("Utwórz link","Create link"),complete && !creating) {
            creating=true
            failure=""
            create(form.args()) { failure=it;creating=false }
        }
    }
}
