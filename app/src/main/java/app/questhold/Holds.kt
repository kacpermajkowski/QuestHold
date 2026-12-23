package app.questhold

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.zxing.BarcodeFormat
import com.journeyapps.barcodescanner.BarcodeEncoder
import org.json.JSONObject

@Composable
private fun RequestRow(vm:AccountModel,pl:Boolean,hold:String,member:JSONObject) {
    Row(Modifier.fillMaxWidth().padding(vertical=4.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
        Box(Modifier.width(48.dp),contentAlignment=Alignment.Center){Initials(member.value("nickname"),34)}
        Column(Modifier.weight(1f)) {
            Text(member.value("nickname"),fontWeight=FontWeight.SemiBold,maxLines=2,overflow=TextOverflow.Ellipsis)
            val role=member.value("requestedTitle")
            val label=when {
                member.optBoolean("keeperReview") -> if(pl)"Wymaga zgody Keepera" else "Keeper approval required"
                role.isNotBlank() -> if(pl)"Prosi o rolę" else "Requested role"
                else -> if(pl)"Chce dołączyć" else "Wants to join"
            }
            Text(listOf(label,role).filter { it.isNotBlank() }.joinToString(" · "),fontSize=13.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
        }
        fun review(op:String)=vm.hold(op,JSONObject().put("person",member.value("person")).put("h",hold))
        IconButton(onClick={review("reject")},enabled=!vm.busy) {Icon(Icons.Default.Close,if(pl)"Odrzuć" else "Reject")}
        Action(if(pl)"Przyjmij" else "Approve",enabled=!vm.busy && !member.optBoolean("keeperReview"),weight=Weight.TONE){review("approve")}
    }
}

@Composable
fun Holds(vm:AccountModel, pl:Boolean) {
    fun t(a:String,b:String)=if(pl) a else b
    val groups=vm.groups.rows("holds")
    val me=vm.groups.value("me")
    val g=groups.find { it.value("id")==vm.active }
    val screen=vm.detail
    // Dialogs outlive a Hold switch. Send each command to the Hold it was opened for.
    val h=vm.active
    fun send(op:String,args:JSONObject=JSONObject())=vm.hold(op,args,h)
    val full=Modifier.fillMaxWidth()
    val context=LocalContext.current
    fun page(value:String) { vm.detail=value; vm.error=false; vm.notice="" }
    var confirm by remember { mutableStateOf<Confirmation?>(null) }
    ConfirmDialog(confirm,pl){confirm=null}
    val access=remember(g,me) { HoldAccess(g,me) }
    val boss=access.boss
    fun can(key:String)=!vm.outdated && access.can(key)
    val active=access.active
    val roles=access.roles
    val name=if(g==null) "" else listOf(iconText(g.value("icon")),g.value("title")).filter { it.isNotBlank() }.joinToString("  ")
    @Composable fun leave() {
        val action=if(boss)t("Usuń Hold","Delete Hold") else t("Opuść Hold","Leave Hold")
        HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant)
        Action(action,weight=Weight.PLAIN,danger=true,click={confirm=Confirmation("$action · $name?",memberEffect(if(boss)"delete" else "leave",pl)) { send(if(boss)"delete" else "leave") }})
    }
    if(screen=="join") {
        var code by remember(vm.incoming) { mutableStateOf(vm.incoming) }
        val scan=rememberLauncherForActivityResult(ScanCode(pl)) { it?.let { value->code=value.take(256) } }
        Heading(t("Dołącz do Holdu","Join a Hold"))
        OutlinedTextField(code,{code=it.take(256)},full,label={Text(t("Link, fraza lub kod","Link, phrase or code"))},maxLines=4,enabled=!vm.busy)
        val token=InvitePhrase.decode(code)
        if(token.isNotBlank()) {
            var preview by remember(token) { mutableStateOf<JSONObject?>(null) }
            var failed by remember(token) { mutableStateOf(false) }
            var attempt by remember(token) { mutableIntStateOf(0) }
            LaunchedEffect(token,attempt) {
                failed=false
                preview=null
                try { preview=vm.previewInvite(token) }
                catch(e:kotlinx.coroutines.CancellationException){throw e}
                catch(_:Exception){failed=true}
            }
            val info=preview
            when {
                failed -> TextButton(onClick={attempt++}){Text(t("Nie udało się sprawdzić · Ponów","Could not check invite · Retry"))}
                info==null -> LinearProgressIndicator(full)
                info.value("title").isEmpty() -> Text(t("Zaproszenie niedostępne. Sprawdź też swoje Holdy i prośby.",
                    "Invite unavailable. Check your Holds and pending requests."),color=MaterialTheme.colorScheme.error)
                else -> {
                    val review=info.optBoolean("review")
                    val available=!info.optBoolean("full") || review
                    Panel {
                        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                            HoldIcon(info.value("icon"),40)
                            Text(info.value("title"),fontWeight=FontWeight.Bold,fontSize=18.sp)
                        }
                        Text(t("Rola · ","Role · ")+info.value("role").ifBlank { t("Domyślna","Default") })
                        if(info.value("expires").isNotBlank()) Text(t("Wygasa · ","Expires · ")+localTime(info.value("expires"),pl))
                        if(info.optBoolean("full")) Text(t("Brak wolnych miejsc","Hold is full"),color=MaterialTheme.colorScheme.error)
                        if(review) Text(if(info.optInt("remaining")>0)
                            t("Wysłanie prośby zużyje jedno użycie, nawet jeśli prośba zostanie odrzucona.",
                              "Sending a request uses one invitation use, even if declined.")
                            else t("Dołączenie wymaga akceptacji.","Joining requires approval."),fontSize=14.sp)
                    }
                    if(available) WideButton(if(review)t("Wyślij prośbę","Send request") else t("Dołącz","Join"),!vm.busy){send("join",JSONObject().put("code",token))}
                    else TextButton(onClick={attempt++}){Text(t("Sprawdź ponownie","Check again"))}
                }
            }
        } else if(code.isNotBlank()) Text(t("Wpisz pełny link, kod lub 16 słów.","Enter a complete link, code or 16 words."),fontSize=13.sp)
        WideButton(t("Skanuj QR","Scan QR"),!vm.busy,outline=true){scan.launch(ScanKind.INVITE)}
        return
    }
    if(screen=="create" || (screen=="settings" && g!=null)) {
        val create=screen=="create"
        var title by remember { mutableStateOf(g?.value("title").orEmpty()) }
        var icon by remember { mutableStateOf(g?.value("icon") ?: "🏠") }
        var info by remember { mutableStateOf(g?.value("description").orEmpty()) }
        var limit by remember { mutableStateOf((g?.optInt("capacity") ?: 8).toString()) }
        var retry by remember { mutableStateOf(g?.optBoolean("retry") ?: true) }
        var opened by remember { mutableStateOf(g) }
        // After a conflict, saving again replaces the latest values.
        LaunchedEffect(vm.notice,g) { if(vm.notice=="changed") opened=g }
        Heading(if(create)t("Nowy Hold","New Hold") else t("Ustawienia","Settings"))
        if(create || can("edit")) {
            Row(full,verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                HoldIconButton(icon,pl){icon=it}
                OutlinedTextField(title,{title=it.take(60)},Modifier.weight(1f),singleLine=true,label={Text(t("Nazwa","Name"))})
            }
            OutlinedTextField(info,{info=it.take(500)},full,maxLines=5,label={Text(t("Opis","Description"))})
        }
        if(create || can("limit")) Field(t("Limit osób","Capacity"),limit,t("Od 8 do 1024","From 8 to 1024"),true){limit=it.filter(Char::isDigit).take(4)}
        if(boss) Toggle(t("Ponawianie zgłoszeń po sprzeciwie","Allow resubmission after objection"),retry){retry=it}
        val form=HoldForm(title,icon,info,limit,retry)
        if(create || can("edit") || can("limit")) WideButton(if(create)t("Utwórz","Create") else t("Zapisz","Save"),!vm.busy && form.valid) {
            send(screen,form.args().put("was",opened?.pick("title","icon","description","capacity","retry")))
        }
        if(!create) leave()
        return
    }
    if(g==null) {
        Heading(t("Holdy","Holds")) {
            Action(t("Dołącz","Join"),weight=Weight.PLAIN){vm.incoming="";vm.active="";page("join")}
            Spacer(Modifier.width(4.dp))
            Action(t("Nowy","New"),"plus"){vm.active="";page("create")}
        }
        val requests=vm.groups.rows("requests")
        if(requests.isNotEmpty()) {
            SectionLabel(t("Oczekujące prośby","Pending requests"))
            requests.forEach { request ->
                Row(Modifier.padding(vertical=6.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    HoldIcon(request.value("icon"))
                    Text(listOf(request.value("title"),request.value("role")).filter{it.isNotBlank()}.joinToString(" · "),fontWeight=FontWeight.Medium)
                }
            }
        }
        if(groups.isEmpty() && requests.isEmpty()) Panel {
            Text(t("Zacznij od grupy","Start with a group"),fontSize=18.sp,fontWeight=FontWeight.Bold)
            Text(t("Utwórz Hold lub dołącz przez zaproszenie.","Create a Hold or use an invitation."))
        }
        groups.forEach { row ->
            val id=row.value("id")
            val people=row.rows("members")
            val waiting=people.filter {it.value("status")=="pending"}
            val count=people.count {it.value("status")=="active"}
            fun open(where:String){vm.active=id;page(where)}
            Column(full) {
                HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant)
                Column(full) {
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Row(Modifier.weight(1f).clickable {vm.openBoard(id);page("board")}.padding(vertical=8.dp),
                            verticalAlignment=Alignment.CenterVertically) {
                            HoldIcon(row.value("icon"),40)
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text(row.value("title"),fontWeight=FontWeight.Bold,fontSize=16.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                                Text((if(row.value("keeper")==me)"Keeper" else t("Członek","Member"))+" · "+count+"/"+row.optInt("capacity"),
                                    fontSize=12.sp,lineHeight=16.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        IconButton(onClick={open("chat")},modifier=Modifier.semantics{contentDescription=t("Czat","Chat")}){Glyph("chat",tint=MaterialTheme.colorScheme.primary)}
                        IconButton(onClick={open("")},modifier=Modifier.semantics{contentDescription="Hold"}){Glyph("people")}
                    }
                    waiting.forEach { RequestRow(vm,pl,id,it) }
                }
            }
        }
        return
    }
    if(screen=="") {
        Column(full) {
            Heading("Hold") {
                if(can("invite")) Action(t("Zaproś","Invite"),"plus"){page("invites")}
            }
            if(g.value("description").isNotBlank()) Text(g.value("description"),fontSize=15.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
            SectionLabel(t("Ludzie i dostęp","People and access"))
            MenuRow("people",t("Członkowie","Members"),"${active.size} / ${g.optInt("capacity")}"){page("members")}
            MenuRow("shield",t("Role i uprawnienia","Roles and permissions"),roles.size.toString()){page("roles")}
            if(can("invite") || can("manageInvites") || can("cancelInvite"))
                MenuRow("mail",t("Zaproszenia","Invitations"),g.rows("invites").size.toString()){page("invites")}
            if(access.waiting.isNotEmpty()){
                SectionLabel(t("Prośby o dołączenie","Join requests"))
                access.waiting.forEach {RequestRow(vm,pl,h,it)}
            }
            SectionLabel(t("Ustawienia","Settings"))
            MenuRow("bell",t("Powiadomienia","Notifications")){page("notices")}
            MenuRow("filter",t("Ustawienia Holdu","Hold settings")){page("settings")}
        }
        return
    }
    if(screen=="notices") {
        HoldNotices(vm,pl,h,boss)
        return
    }
    if(screen=="members") {
        var selected by remember(vm.active){ mutableStateOf("") }
        active.find {it.value("person")==selected}?.let { member ->
            val effective=MemberAccess(roles,member,selected==g.value("keeper"))
            var search by remember(selected){mutableStateOf("")}
            var preview by remember(selected){mutableStateOf(false)}
            AlertDialog(onDismissRequest={selected=""},title={Text(member.value("nickname"))},text={
                Column {
                    if(active.size>1) Text(t("Urządzenia","Devices")+" · "+(vm.groups.optJSONObject("deviceCounts")?.optInt(selected) ?: 0))
                    TextButton(onClick={preview=!preview;search=""}) {
                        Text(if(preview)t("← Role","← Roles") else t("Sprawdź uprawnienia →","View permissions →"))
                    }
                    if(preview || roles.size>8) Field(if(preview)t("Szukaj uprawnienia","Find permission") else t("Szukaj roli","Find role"),search){search=it}
                    key(preview,search) {
                        LazyColumn(Modifier.fillMaxWidth().weight(1f,fill=false)) {
                            if(preview) {
                                val groups=permissionGroups(search)
                                if(groups.isEmpty()) item { Text(t("Brak wyników","No matches")) }
                                groups.forEach { (group,rules) ->
                                    item { SectionLabel(t(group.pl,group.en)) }
                                    items(rules,key={it.key}) { perm ->
                                        val source=effective.resolve(perm.key)
                                        Column(Modifier.padding(vertical=6.dp)) {
                                            Text(t(perm.pl,perm.en),fontWeight=FontWeight.Medium)
                                            Text((if(source.allowed)t("Tak","Yes") else t("Nie","No"))+" · "+source.name,
                                                fontSize=13.sp,color=if(source.allowed)MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                }
                            } else {
                                if(selected==g.value("keeper")) item {Text(t("Keeper · pełny dostęp","Keeper · full access"))}
                                val filtered=roles.filter { it.value("title").contains(search.trim(),true) }
                                if(filtered.isEmpty())item { Text(t("Brak wyników","No matches")) }
                                items(filtered,key={it.value("id")}) { role ->
                                    val id=role.value("id")
                                    val included=(id in member.strings("roles"))
                                    Toggle(role.value("title"),included,!vm.busy && access.canAssign(role,selected,!included)) {
                                        send("assign",JSONObject().put("person",selected).put("role",id).put("enabled",it))
                                    }
                                }
                            }
                        }
                    }
                }
            },confirmButton={TextButton(onClick={selected=""}){Text(t("Zamknij","Close"))}})
        }
        Heading(t("Członkowie","Members")) {
            if(can("invite")) Action(t("Zaproś","Invite"),"plus"){page("invites")}
        }
        if(access.waiting.isNotEmpty()) Column(full) {
            SectionLabel(t("Prośby o dołączenie","Join requests"))
            access.waiting.forEach {RequestRow(vm,pl,h,it)}
        }
        var query by remember { mutableStateOf("") }
        if(access.members.size>8 || query.isNotEmpty()) Field(t("Szukaj osoby","Search members"),query){query=it}
        val results=access.members.filter { it.value("status")!="pending" && it.matchesMember(query) }
        var limit by remember(query) { mutableIntStateOf(24) }
        Column(full) {
            SectionLabel(t("W Holdzie","In this Hold")+" · "+active.size+" / "+g.optInt("capacity"))
            if(results.isEmpty()) Text(t("Brak wyników","No matches"))
            results.take(limit).forEachIndexed { index,m ->
                if(index>0) HorizontalDivider(Modifier.padding(start=52.dp),color=MaterialTheme.colorScheme.outlineVariant)
                val person=m.value("person")
                val banned=m.value("status")=="banned"
                // Everyone has the default role, so naming it says nothing.
                val own=roles.filter {(it.value("id") in m.strings("roles")) && it.optInt("priority")>0}
                val role=own.firstOrNull()
                val names=mapOf("unban" to t("Odblokuj","Unban"),"kick" to t("Usuń","Remove"),
                    "ban" to t("Zablokuj","Ban"),"transfer" to t("Przekaż Hold","Transfer Hold"))
                val actions=access.actions(m)
                Row(full.heightIn(min=56.dp).clickable(enabled=!banned,onClickLabel=t("Role i uprawnienia","Roles and permissions")){selected=person},verticalAlignment=Alignment.CenterVertically) {
                    Box(Modifier.width(48.dp),contentAlignment=Alignment.Center){Initials(m.value("nickname"),34)}
                    Spacer(Modifier.width(4.dp))
                    Column(Modifier.weight(1f)) {
                        Text(m.value("nickname")+if(person==me)t(" (Ty)"," (you)") else "",fontWeight=FontWeight.Medium,maxLines=1,overflow=TextOverflow.Ellipsis)
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            if(role!=null) Box(Modifier.padding(end=5.dp).size(8.dp).background(Color(role.optInt("color") or 0xff000000.toInt()),CircleShape))
                            Text(when {
                                banned -> t("Zablokowany","Banned")
                                else -> (listOfNotNull(if(person==g.value("keeper"))"Keeper" else null)+own.map {it.value("title")})
                                    .joinToString().ifEmpty {t("Członek","Member")}
                            } + if(!banned) t(" · urządzenia: "," · devices: ")+(vm.groups.optJSONObject("deviceCounts")?.optInt(person) ?: 0) else "",fontSize=13.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if(!banned && actions.isEmpty()) Icon(Icons.Default.KeyboardArrowRight,t("Role i uprawnienia","Roles and permissions"),Modifier.size(20.dp))
                    if(actions.isNotEmpty()) Box {
                        var show by remember(person){mutableStateOf(false)}
                        IconButton(onClick={show=true}) {Icon(Icons.Default.MoreVert,t("Akcje","Actions"))}
                        DropdownMenu(expanded=show,onDismissRequest={show=false}) {
                            actions.forEach { op ->
                                val label=names.getValue(op)
                                DropdownMenuItem(text={Text(label)},onClick={
                                    show=false
                                    confirm=Confirmation("$label · "+m.value("nickname")+"?",memberEffect(op,pl)) { send(op,JSONObject().put("person",person)) }
                                })
                            }
                        }
                    }
                }
            }
            if(results.size>limit)TextButton(onClick={limit+=24}){Text(t("Pokaż więcej","Show more")+" · "+(results.size-limit))}
        }
    }
    if(screen=="invites") {
        Heading(t("Zaproszenia","Invitations"))
        val clipboard=context.getSystemService(android.content.ClipboardManager::class.java)
        if(can("invite")) FlowRow(full,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Action(t("Jednorazowe z akceptacją","One-time with approval"),"plus",!vm.busy){send("invite",JSONObject().put("uses",1).put("review",true))}
            Action(t("Inne…","Custom…"),weight=Weight.TONE){page("invite")}
        }
        g.rows("invites").sortedByDescending {it.value("code")==vm.lastInvite}.forEach { inv ->
            val code=inv.value("code")
            val link=InvitePhrase.link(code)
            var expanded by remember(code){mutableStateOf(code==vm.lastInvite)}
            Panel {
                val valid=inv.optBoolean("authorized",true)
                if(!valid) Text(t("Uprawnienia wygasły","Permissions lost"),color=MaterialTheme.colorScheme.error,fontSize=13.sp)
                Text(if(inv.optBoolean("review"))t("Wymaga zgody","Approval required") else t("Wejście bez zgody","Instant admission"),fontWeight=FontWeight.SemiBold)
                val roleName=roles.find { it.value("id")==inv.value("role_id") }?.value("title") ?: t("Domyślna","Default")
                Text(listOfNotNull(t("Rola: ","Role: ")+roleName,t("Użycia: ","Uses left: ")+if(inv.optInt("remaining")==-1)"∞" else inv.optInt("remaining"),
                    if(inv.value("expires").isNotBlank())t("Wygasa ","Expires ")+localTime(inv.value("expires"),pl) else null).joinToString(" · "),
                    fontSize=13.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
                if(expanded && valid) {
                val image=remember(code){BarcodeEncoder().encodeBitmap(link,BarcodeFormat.QR_CODE,480,480)}
                Image(image.asImageBitmap(),"QR",Modifier.size(148.dp).align(Alignment.CenterHorizontally))
                androidx.compose.foundation.text.selection.SelectionContainer {Text(code.chunked(4).joinToString("-"))}
                val phrase=remember(code){InvitePhrase.encode(code)}
                Text(phrase,Modifier.clickable(onClickLabel=t("Kopiuj frazę","Copy phrase")) {clipboard.setPrimaryClip(android.content.ClipData.newPlainText("QuestHold",phrase))}.padding(vertical=6.dp),
                    color=MaterialTheme.colorScheme.primary,fontSize=14.sp,lineHeight=19.sp)
                }
                FlowRow(full,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    Action(t("Udostępnij","Share"),enabled=valid,weight=Weight.TONE) {
                        val share=Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,link)
                        context.startActivity(Intent.createChooser(share,null))
                    }
                    Action(t("Kopiuj link","Copy link"),enabled=valid,weight=Weight.TONE){clipboard.setPrimaryClip(android.content.ClipData.newPlainText("QuestHold",link))}
                    Action("QR",enabled=valid,weight=Weight.TONE){expanded=!expanded}
                    if(access.canRevoke(inv))
                        Action(t("Cofnij","Revoke"),enabled=!vm.busy,weight=Weight.PLAIN,danger=true) {
                            confirm=Confirmation(t("Cofnąć zaproszenie?","Revoke this invite?"),t("Link, QR i fraza przestaną działać. Wysłane już prośby pozostaną.",
                                "The link, QR code and phrase stop working. Requests already sent remain.")) {
                                send("cancel",JSONObject().put("code",code))
                            }
                        }
                }
            }
        }
    }
    if(screen=="invite") {
        var uses by remember { mutableStateOf("1") }
        var days by remember { mutableStateOf("") }
        var review by remember { mutableStateOf(true) }
        var role by remember { mutableStateOf("") }
        Heading(t("Nowe zaproszenie","New invitation"))
        if(can("multi")) Field(t("Liczba użyć","Uses"),uses,t("Puste oznacza brak limitu.","Leave blank for no limit."),true){uses=it.filter(Char::isDigit).take(7)}
        Field(t("Ważność w dniach","Days until expiry"),days,t("Puste oznacza brak terminu.","Leave blank for no expiry."),true){days=it.filter(Char::isDigit).take(4)}
        if(can("instant")) Toggle(t("Wymagaj zatwierdzenia","Require approval"),review){review=it}
        else Text(t("Wymagane zatwierdzenie członkostwa","Approval required"))
        if(access.inviteRoles.isNotEmpty()) SectionLabel(t("Dodatkowa rola po dołączeniu (opcjonalna)","Extra role after joining (optional)"))
        FlowRow(full,horizontalArrangement=Arrangement.spacedBy(8.dp)) { access.inviteRoles.forEach { r ->
            FilterChip(role==r.value("id"),{ role=if(role==r.value("id"))"" else r.value("id") },{Text(r.value("title"))})
        } }
        val form=InviteForm(uses,days,review,role)
        WideButton(t("Utwórz zaproszenie","Create invitation"),!vm.busy && form.valid){send("invite",form.args())}
    }
    if(screen=="roles") {
        Heading(t("Role","Roles")) {
            if(can("createRole"))Action(t("Dodaj","Add"),"plus"){page("createRole")}
        }
        val quiet=MaterialTheme.colorScheme.onSurfaceVariant
        Text(t("Gdy role się różnią, decyduje ta wyżej.","When roles disagree, the higher one decides."),full,fontSize=13.sp,color=quiet)
        @Composable fun row(title:String,meta:String,mark:@Composable ()->Unit,modifier:Modifier=Modifier,end:@Composable ()->Unit={}) {
            Row(full.heightIn(min=56.dp).then(modifier),verticalAlignment=Alignment.CenterVertically) {
                Box(Modifier.width(48.dp),contentAlignment=Alignment.Center){mark()}
                Spacer(Modifier.width(4.dp))
                Column(Modifier.weight(1f)) {
                    Text(title,fontWeight=FontWeight.Medium,maxLines=2,overflow=TextOverflow.Ellipsis)
                    Text(meta,fontSize=13.sp,color=quiet)
                }
                end()
            }
        }
        Column(full) {
            row("Keeper",t("Pełny dostęp","Full access"),{Glyph("shield",22,MaterialTheme.colorScheme.primary,true)})
            roles.forEachIndexed { index,r->
                HorizontalDivider(Modifier.padding(start=52.dp),color=MaterialTheme.colorScheme.outlineVariant)
                val count=active.count {r.value("id") in it.strings("roles")}
                row(r.value("title"),if(r.optInt("priority")==0)t("Wszyscy w Holdzie","Everyone in the Hold") else t("Osoby: ","People: ")+count,
                    {Box(Modifier.size(16.dp).background(Color(r.optInt("color") or 0xff000000.toInt()),CircleShape))},
                    Modifier.clickable(role=androidx.compose.ui.semantics.Role.Button){page("role:"+r.value("id"))}) {
                    val prev=roles.getOrNull(index-1)
                    if(prev!=null && access.canMoveUp(r,prev))
                        IconButton(onClick={send("reorder",JSONObject().put("role",r.value("id")).put("other",prev.value("id")))},
                            modifier=Modifier.semantics { contentDescription=t("Przesuń wyżej · ","Move up · ")+r.value("title") }){Glyph("up",20,MaterialTheme.colorScheme.primary)}
                    Glyph("right",16,quiet)
                }
            }
        }
    }
    if(screen=="createRole" || screen.startsWith("role:")) {
        val create=screen=="createRole"
        val r=roles.find {it.value("id")==screen.substringAfter(':')} ?: JSONObject()
        val id=r.value("id")
        if(!create && id.isEmpty()) {
            Text(t("Ta rola już nie istnieje.","This role no longer exists."))
            TextButton(onClick={page("roles")}) { Text(t("Wróć do ról","Back to roles")) }
            return
        }
        val priority=r.optInt("priority")
        val default=!create && priority==0
        fun data()=JSONObject().put("role",id)
        var title by remember(id){mutableStateOf(r.value("title"))}
        var automatic by remember(id){mutableStateOf(r.optBoolean("automatic"))}
        var outside by remember(id){mutableStateOf(r.optBoolean("outside"))}
        var color by remember(id){mutableIntStateOf(r.optInt("color",0x00796b))}
        var query by remember(id){mutableStateOf("")}
        var config by remember(id){ mutableStateOf(create) }
        var opened by remember(id){ mutableStateOf(r) }
        LaunchedEffect(vm.notice,r) { if(vm.notice=="changed") opened=r }
        Heading(if(create)t("Nowa rola","New role") else r.value("title")) {
            if(!create && access.canEdit(r))Action(if(config)t("Zwiń","Close") else t("Edytuj","Edit"),weight=Weight.TONE){config=!config}
        }
        if(config) {
        if(create || (access.canEdit(r))) {
            Field(t("Nazwa roli","Role name"),title){title=it.take(40)}
            Row(full,horizontalArrangement=Arrangement.SpaceEvenly){
                val shades=listOf(0x00796b to t("Morski","Teal"),0x3371b7 to t("Niebieski","Blue"),0x865ac0 to t("Fioletowy","Purple"),
                    0xb74464 to t("Różowy","Pink"),0xbe6423 to t("Pomarańczowy","Orange"),0x65727c to t("Szary","Gray"))
                for((c,shade) in shades) {
                    Box(Modifier.size(48.dp).selectable(selected=c==color,role=androidx.compose.ui.semantics.Role.RadioButton){color=c}
                        .semantics { contentDescription=t("Kolor · ","Color · ")+shade },contentAlignment=Alignment.Center){
                        Box(Modifier.size(38.dp).background(Color(c or 0xff000000.toInt()),CircleShape),contentAlignment=Alignment.Center) {
                            if(c==color) Icon(Icons.Default.Check,null,tint=Color.White)
                        }
                    }
                }
            }
            if(!create) {
                if(boss) Toggle(t("Wszyscy poza wyjątkami","Everyone except exclusions"),automatic){automatic=it}
                Toggle(t("Wiadomości spoza roli","Messages from non-members"),outside){outside=it}
            }
            WideButton(if(create)t("Utwórz","Create") else t("Zapisz ustawienia","Save settings"),title.isNotBlank()&&!vm.busy) {
                send(if(create)"createRole" else "editRole",data().put("title",title).put("color",color)
                .put("automatic",automatic).put("outside",outside)
                .put("was",if(create)null else opened.pick("title","color","automatic","outside")))
            }
        }
        }
        if(create) return
        if(!default) {
            var showMembers by remember(id){mutableStateOf(false)}
            val label=t("Członkowie roli","Role members")
            MenuRow("people",label,active.count{(id in it.strings("roles"))}.toString()){showMembers=true}
            if(showMembers) {
                var search by remember { mutableStateOf("") }
                val automaticRole=r.optBoolean("automatic")
                AlertDialog(onDismissRequest={showMembers=false},title={Text(r.value("title"))},text={
                    Column {
                        Text(if(automaticRole)t("Wszyscy poza wyłączonymi osobami","Everyone except excluded members")
                            else t("Tylko wybrane osoby","Selected members only"),Modifier.padding(bottom=8.dp))
                        if(active.size>8 || search.isNotEmpty())Field(t("Szukaj osoby","Search members"),search){search=it}
                        val filtered=active.filter { it.matchesMember(search) }
                        if(filtered.isEmpty()) Text(t("Brak wyników","No matches"))
                        key(search) {
                            LazyColumn(Modifier.fillMaxWidth().weight(1f,fill=false)) {
                                items(filtered,key={it.value("person")}) { m ->
                                    val person=m.value("person")
                                    val included=(id in m.strings("roles"))
                                    Toggle(m.value("nickname"),included,!vm.busy && access.canAssign(r,person,!included)) {
                                        send("assign",data().put("person",person).put("enabled",it))
                                    }
                                }
                            }
                        }
                    }
                },confirmButton={TextButton(onClick={showMembers=false}){Text(t("Zamknij","Close"))}})
            }
        }
        Field(t("Szukaj uprawnienia","Find permission"),query){query=it}
        Text(if(default)t("✓ Tak    × Nie","✓ Yes    × No") else t("✓ Tak    × Nie    — Dziedzicz","✓ Yes    × No    — Inherit"),fontSize=12.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
        val rules=r.optJSONObject("rules") ?: JSONObject()
        val fallback=roles.firstOrNull { it.optInt("priority")==0 }?.optJSONObject("rules")
        val groups=permissionGroups(query)
        if(groups.isEmpty())Text(t("Brak wyników","No matches"))
        groups.forEach { (group,optionsInGroup) ->
          SectionLabel(t(group.pl,group.en))
          optionsInGroup.forEach { perm ->
            val key=perm.key
            val choice=if(!default && !rules.has(key)) "unset" else if(rules.optBoolean(key)) "yes" else "no"
            Row(full.heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(t(perm.pl,perm.en),fontSize=14.sp,lineHeight=17.sp)
                    if(choice=="unset") Text(if(fallback?.optBoolean(key)==true)t("Domyślna · Tak","Default · Yes")
                        else t("Domyślna · Nie","Default · No"),fontSize=12.sp,lineHeight=16.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row {
                    val options=if(default)listOf("yes","no") else listOf("yes","no","unset")
                    options.forEach { option ->
                        val description=t(perm.pl,perm.en)+" · "+when(option){"yes"->t("Tak","Yes");"no"->t("Nie","No");else->t("Dziedzicz","Inherit")}
                        val isOn=choice==option
                        val shade=when(option){"yes"->MaterialTheme.colorScheme.primary;"no"->MaterialTheme.colorScheme.error;else->MaterialTheme.colorScheme.onSurfaceVariant}
                        Box(Modifier.size(48.dp).selectable(selected=isOn,
                            enabled=!vm.busy && access.canSetRule(r,key),
                            role=androidx.compose.ui.semantics.Role.RadioButton) {
                                if(!isOn) send("rules",data().put("key",key).put("value",option)
                                    .put("was",JSONObject().put("value",choice)))
                            },contentAlignment=Alignment.Center) {
                            Box(Modifier.size(32.dp).background(if(isOn)shade else Color.Transparent,CircleShape),contentAlignment=Alignment.Center) {
                                val tint=if(isOn) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.onSurfaceVariant
                                if(option=="unset") Text("—",color=tint,modifier=Modifier.semantics { contentDescription=description })
                                else Icon(if(option=="yes")Icons.Default.Check else Icons.Default.Close,description,Modifier.size(18.dp),tint=tint)
                            }
                        }
                    }
                }
            }
          }
        }
        if(access.canDelete(r)) TextButton(onClick={
            confirm=Confirmation(t("Usunąć rolę · ","Delete role · ")+r.value("title")+"?",
                t("Jej członkowie stracą uprawnienia i dostęp z tej roli. Wiadomości i zadania widoczne tylko dla niej zobaczą już tylko uczestnicy i Keeper.",
                    "Its members lose the permissions and access it gave. Messages and quests visible only to it remain available only to participants and the Keeper.")) {send("deleteRole",data())}
        }) {Text(t("Usuń rolę","Delete role"),color=MaterialTheme.colorScheme.error)}
    }
}

@Composable private fun Field(label:String,value:String,hint:String="",number:Boolean=false,change:(String)->Unit) {
    OutlinedTextField(value,change,Modifier.fillMaxWidth(),label={Text(label)},singleLine=true,supportingText=if(hint.isEmpty())null else ({Text(hint)}),
        keyboardOptions=if(number)KeyboardOptions(keyboardType=KeyboardType.Number,imeAction=ImeAction.Done) else KeyboardOptions.Default)
}
