package app.questhold

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import com.journeyapps.barcodescanner.*
import org.json.JSONObject

@Composable
private fun RequestRow(vm:AccountModel,pl:Boolean,hold:String,member:JSONObject) {
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(member.value("nickname"),fontWeight=FontWeight.Bold,maxLines=1,overflow=TextOverflow.Ellipsis)
            val role=member.value("requestedTitle")
            val label=when {
                member.optBoolean("keeperReview") -> if(pl)"Wymaga zgody Keepera" else "Keeper approval required"
                role.isNotBlank() -> if(pl)"Prosi o rolę" else "Requested role"
                else -> if(pl)"Chce dołączyć" else "Wants to join"
            }
            Text(listOf(label,role).filter { it.isNotBlank() }.joinToString(" · "),fontSize=12.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
        }
        fun review(op:String)=vm.hold(op,JSONObject().put("person",member.value("person")).put("h",hold))
        IconButton(onClick={review("reject")},enabled=!vm.busy) {Icon(Icons.Default.Close,if(pl)"Odrzuć" else "Reject")}
        FilledTonalButton(onClick={review("approve")},enabled=!vm.busy && !member.optBoolean("keeperReview"),contentPadding=PaddingValues(horizontal=12.dp)){
            Text(if(pl)"Przyjmij" else "Approve")
        }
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
    fun can(key:String)=access.can(key)
    val active=access.active
    val roles=access.roles
    val name=if(g==null) "" else g.value("icon")+"  "+g.value("title")
    @Composable fun leave() {
        val action=if(boss)t("Usuń hold","Delete hold") else t("Opuść hold","Leave hold")
        TextButton(onClick={confirm=Confirmation("$action · $name?",memberEffect(if(boss)"delete" else "leave",pl)) { send(if(boss)"delete" else "leave") }}) {
            Text(action,color=MaterialTheme.colorScheme.error)
        }
    }
    if(screen=="join") {
        var code by remember(vm.incoming) { mutableStateOf(vm.incoming) }
        val scan=rememberLauncherForActivityResult(ScanContract()) { it.contents?.let { value->code=value.take(256) } }
        Heading(t("Dołącz do holdu","Join a hold"))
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
                info.value("title").isEmpty() -> Text(t("Zaproszenie niedostępne. Sprawdź też swoje holdy i prośby.",
                    "Invite unavailable. Check your Holds and pending requests."),color=MaterialTheme.colorScheme.error)
                else -> {
                    val review=info.optBoolean("review")
                    val available=!info.optBoolean("full") || review
                    Panel {
                        Text(info.value("icon")+" "+info.value("title"),fontWeight=FontWeight.Bold,fontSize=18.sp)
                        Text(t("Rola · ","Role · ")+info.value("role").ifBlank { t("Domyślna","Default") })
                        if(info.value("expires").isNotBlank()) Text(t("Wygasa · ","Expires · ")+localTime(info.value("expires"),pl))
                        if(info.optBoolean("full")) Text(t("Brak wolnych miejsc","Hold is full"),color=MaterialTheme.colorScheme.error)
                        if(review) Text(if(info.optInt("remaining")>0)
                            t("Wysłanie prośby zużyje jedno użycie, nawet jeśli prośba zostanie odrzucona.",
                              "Sending a request uses one invitation use, even if declined.")
                            else t("Dołączenie wymaga akceptacji.","Joining requires approval."),fontSize=14.sp)
                    }
                    if(available) Button(onClick={send("join",JSONObject().put("code",token))},modifier=full,enabled=!vm.busy) {
                        Text(if(review)t("Wyślij prośbę","Send request") else t("Dołącz","Join"))
                    } else TextButton(onClick={attempt++}){Text(t("Sprawdź ponownie","Check again"))}
                }
            }
        } else if(code.isNotBlank()) Text(t("Wpisz pełny link, kod lub 16 słów.","Enter a complete link, code or 16 words."),fontSize=13.sp)
        OutlinedButton(enabled=!vm.busy,onClick={scan.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setBeepEnabled(false))},modifier=full){
            Text(t("Skanuj QR","Scan QR"))
        }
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
        Heading(if(create)t("Nowy hold","New hold") else t("Ustawienia","Settings"))
        if(create || can("edit")) {
            Field(t("Nazwa","Name"),title){title=it.take(60)}
            Field(t("Ikona emoji","Emoji icon"),icon){if(it.length<=12) icon=it}
            Field(t("Opis","Description"),info){info=it.take(500)}
        }
        if(create || can("limit")) Field(t("Limit osób (8–1024)","Capacity (8–1024)"),limit){limit=it.filter(Char::isDigit).take(4)}
        if(boss) Toggle(t("Ponawianie zgłoszeń po sprzeciwie","Allow resubmission after objection"),retry){retry=it}
        val form=HoldForm(title,icon,info,limit,retry)
        if(create || can("edit") || can("limit")) Button(shape=RoundedCornerShape(10.dp),modifier=full,enabled=!vm.busy && form.valid,onClick={
            send(screen,form.args().put("was",opened?.pick("title","icon","description","capacity","retry")))
        }) {Text(if(create)t("Utwórz","Create") else t("Zapisz","Save"))}
        if(!create) leave()
        return
    }
    if(g==null) {
        Row(full,verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
            Text(t("Holdy","Holds"),Modifier.weight(1f),fontSize=25.sp,fontWeight=FontWeight.Bold)
            TextButton(onClick={vm.incoming="";vm.active="";page("join")}) {Text(t("Dołącz","Join"))}
            Action(t("Nowy","New"),"plus"){vm.active="";page("create")}
        }
        val requests=vm.groups.rows("requests")
        if(requests.isNotEmpty()) {
            SectionLabel(t("Oczekujące prośby","Pending requests"))
            requests.forEach { request ->
                Text(listOf(request.value("icon")+" "+request.value("title"),request.value("role")).filter{it.isNotBlank()}.joinToString(" · "),
                    Modifier.padding(vertical=6.dp),fontWeight=FontWeight.Medium)
            }
        }
        if(groups.isEmpty() && requests.isEmpty()) Panel {
            Text(t("Zacznij od grupy","Start with a group"),fontSize=18.sp,fontWeight=FontWeight.Bold)
            Text(t("Utwórz hold lub dołącz przez zaproszenie.","Create a hold or use an invitation."))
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
                        Row(Modifier.weight(1f).clickable {open("quest")}.padding(vertical=9.dp,horizontal=4.dp),
                            verticalAlignment=Alignment.CenterVertically) {
                            Text(row.value("icon"),fontSize=23.sp,maxLines=1,modifier=Modifier.width(38.dp))
                            Column {
                                Text(row.value("title"),fontWeight=FontWeight.Bold,fontSize=16.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                                Text((if(row.value("keeper")==me)"Keeper" else t("Członek","Member"))+" · "+count+"/"+row.optInt("capacity"),
                                    fontSize=12.sp,lineHeight=16.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        IconButton(onClick={open("chat")},modifier=Modifier.semantics{contentDescription=t("Czat","Chat")}){Glyph("chat",tint=MaterialTheme.colorScheme.primary)}
                        IconButton(onClick={open("")},modifier=Modifier.semantics{contentDescription="Hold"}){Glyph("people")}
                    }
                    waiting.forEach { HorizontalDivider(color=MaterialTheme.colorScheme.surfaceVariant);RequestRow(vm,pl,id,it) }
                }
            }
        }
        return
    }
    if(screen=="") {
        Column(full) {
            Row(full.heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically) {
                Text("Hold",Modifier.weight(1f),fontSize=25.sp,fontWeight=FontWeight.Bold)
                if(can("invite")) Action(t("Zaproś","Invite"),"plus"){page("invites")}
            }
            if(g.value("description").isNotBlank()) Text(g.value("description"),color=MaterialTheme.colorScheme.onSurfaceVariant)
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
            MenuRow("filter",t("Ustawienia Holdu","Hold settings")){page("settings")}
        }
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
        Row(full,verticalAlignment=Alignment.CenterVertically) {
            Text(t("Członkowie","Members")+"  "+active.size+"/"+g.optInt("capacity"),Modifier.weight(1f),
                fontSize=17.sp,fontWeight=FontWeight.Bold)
            if(can("invite")) Action(t("Zaproś","Invite"),"plus"){page("invites")}
        }
        if(g.value("description").isNotBlank()) Text(g.value("description"),full,fontSize=14.sp)
        if(access.waiting.isNotEmpty()) Panel {access.waiting.forEach {RequestRow(vm,pl,h,it)}}
        var query by remember { mutableStateOf("") }
        if(access.members.size>8 || query.isNotEmpty()) Field(t("Szukaj osoby","Search members"),query){query=it}
        val results=access.members.filter { it.value("status")!="pending" && it.matchesMember(query) }
        var limit by remember(query) { mutableIntStateOf(24) }
        Panel {
            if(results.isEmpty()) Text(t("Brak wyników","No matches"))
            results.take(limit).forEachIndexed { index,m ->
                if(index>0) HorizontalDivider(color=MaterialTheme.colorScheme.surfaceVariant)
                val person=m.value("person")
                val banned=m.value("status")=="banned"
                val role=roles.firstOrNull {(it.value("id") in m.strings("roles")) && it.optInt("priority")>0}
                val names=mapOf("unban" to t("Odblokuj","Unban"),"kick" to t("Usuń","Remove"),
                    "ban" to t("Zablokuj","Ban"),"transfer" to t("Przekaż hold","Transfer hold"))
                val actions=access.actions(m)
                Row(full.heightIn(min=48.dp).clickable(enabled=!banned,onClickLabel=t("Role i uprawnienia","Roles and permissions")){selected=person},verticalAlignment=Alignment.CenterVertically) {
                    Box(Modifier.size(32.dp).background(MaterialTheme.colorScheme.surfaceVariant,CircleShape),contentAlignment=Alignment.Center) {
                        Text(m.value("nickname").take(1).uppercase(),fontWeight=FontWeight.Bold,color=MaterialTheme.colorScheme.primary)
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(m.value("nickname")+if(person==me)t(" (Ty)"," (you)") else "",fontWeight=FontWeight.Medium,maxLines=1,overflow=TextOverflow.Ellipsis)
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            if(role!=null) Box(Modifier.padding(end=5.dp).size(8.dp).background(Color(role.optInt("color") or 0xff000000.toInt()),CircleShape))
                            Text(when {
                                banned -> t("Zablokowany","Banned")
                                person==g.value("keeper") -> "Keeper · "+roles.filter {(it.value("id") in m.strings("roles"))}.joinToString {it.value("title")}
                                else -> roles.filter {(it.value("id") in m.strings("roles"))}.joinToString {it.value("title")}
                            } + if(!banned) t(" · urządzenia: "," · devices: ")+(vm.groups.optJSONObject("deviceCounts")?.optInt(person) ?: 0) else "",fontSize=12.sp,lineHeight=16.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if(!banned) Icon(Icons.Default.KeyboardArrowRight,t("Role i uprawnienia","Roles and permissions"),Modifier.size(20.dp))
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
        if(can("invite")) Row(full,verticalAlignment=Alignment.CenterVertically) {
            Button(onClick={send("invite",JSONObject().put("uses",1).put("review",true))},enabled=!vm.busy,
                modifier=Modifier.weight(1f),contentPadding=PaddingValues(horizontal=8.dp)) {
                Text(t("Utwórz jednorazowe z akceptacją","Create one-time with approval"),fontSize=13.sp)
            }
            TextButton(onClick={page("invite")}) {Text(t("Inne","Custom"))}
        }
        g.rows("invites").sortedByDescending {it.value("code")==vm.lastInvite}.forEach { inv ->
            val code=inv.value("code")
            val link=InvitePhrase.link(code)
            var expanded by remember(code){mutableStateOf(code==vm.lastInvite)}
            Panel {
                Row(verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                val valid=inv.optBoolean("authorized",true)
                if(!valid) Text(t("Uprawnienia wygasły","Permissions lost"),color=MaterialTheme.colorScheme.error)
                Text(if(inv.optBoolean("review"))t("Wymaga zgody","Approval required") else t("Wejście bez zgody","Instant admission"),fontWeight=FontWeight.Bold)
                val roleName=roles.find { it.value("id")==inv.value("role_id") }?.value("title") ?: t("Domyślna","Default")
                Text(roleName+" · "+t("Użycia: ","Uses left: ")+if(inv.optInt("remaining")==-1)"∞" else inv.optInt("remaining"),fontSize=13.sp)
                if(inv.value("expires").isNotBlank()) Text(t("Wygasa · ","Expires · ")+localTime(inv.value("expires"),pl),fontSize=13.sp)
                }
                TextButton(enabled=inv.optBoolean("authorized",true),onClick={expanded=!expanded}) { Text("QR") }
                TextButton(enabled=inv.optBoolean("authorized",true),onClick={clipboard.setPrimaryClip(android.content.ClipData.newPlainText("QuestHold",link))}) {
                        Text(t("Link","Copy link"))
                }
                }
                if(expanded && inv.optBoolean("authorized",true)) {
                val image=remember(code){BarcodeEncoder().encodeBitmap(link,BarcodeFormat.QR_CODE,480,480)}
                Image(image.asImageBitmap(),"QR",Modifier.size(148.dp).align(Alignment.CenterHorizontally))
                androidx.compose.foundation.text.selection.SelectionContainer {Text(code.chunked(4).joinToString("-"))}
                val phrase=remember(code){InvitePhrase.encode(code)}
                Text(phrase,Modifier.clickable(onClickLabel=t("Kopiuj frazę","Copy phrase")) {clipboard.setPrimaryClip(android.content.ClipData.newPlainText("QuestHold",phrase))}.padding(vertical=6.dp),
                    color=MaterialTheme.colorScheme.primary,fontSize=14.sp,lineHeight=19.sp)
                }
                Row {
                    TextButton(enabled=inv.optBoolean("authorized",true),onClick={
                        val share=Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,link)
                        context.startActivity(Intent.createChooser(share,null))
                    }) {Text(t("Udostępnij","Share"))}
                    if(access.canRevoke(inv))
                        TextButton(enabled=!vm.busy,onClick={
                            confirm=Confirmation(t("Cofnąć zaproszenie?","Revoke this invite?"),t("Link, QR i fraza przestaną działać. Wysłane już prośby pozostaną.",
                                "The link, QR code and phrase stop working. Requests already sent remain.")) {
                                send("cancel",JSONObject().put("code",code))
                            }
                        }) {Text(t("Cofnij","Revoke"))}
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
        if(can("multi")) Field(t("Liczba użyć (puste = bez limitu)","Uses (empty = unlimited)"),uses){uses=it.filter(Char::isDigit).take(7)}
        Field(t("Ważność w dniach (opcjonalna)","Days until expiry (optional)"),days){days=it.filter(Char::isDigit).take(4)}
        if(can("instant")) Toggle(t("Wymagaj zatwierdzenia","Require approval"),review){review=it}
        else Text(t("Wymagane zatwierdzenie członkostwa","Approval required"))
        if(access.inviteRoles.isNotEmpty()) SectionLabel(t("Dodatkowa rola po dołączeniu (opcjonalna)","Extra role after joining (optional)"))
        access.inviteRoles.forEach { r ->
            FilterChip(role==r.value("id"),{ role=if(role==r.value("id"))"" else r.value("id") },{Text(r.value("title"))})
        }
        val form=InviteForm(uses,days,review,role)
        Button(onClick={send("invite",form.args())},enabled=!vm.busy && form.valid,modifier=full){Text(t("Generuj","Generate"))}
    }
    if(screen=="roles") {
        Row(full,verticalAlignment=Alignment.CenterVertically) {
            Text(t("Priorytet ról","Role priority"),Modifier.weight(1f),fontWeight=FontWeight.Bold)
            if(can("createRole")) TextButton(onClick={page("createRole")}){Text(t("+ Dodaj rolę","+ Add role"))}
        }
        Panel {
            Text("Keeper  ·  "+t("pełny dostęp","full access"),fontWeight=FontWeight.Bold)
            roles.forEachIndexed { index,r->
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Box(Modifier.size(14.dp).background(Color(r.optInt("color") or 0xff000000.toInt()),CircleShape))
                    TextButton(modifier=Modifier.weight(1f),onClick={page("role:"+r.value("id"))}) {
                        Text(r.value("title"),modifier=Modifier.fillMaxWidth())
                    }
                    val prev=roles.getOrNull(index-1)
                    if(prev!=null && access.canMoveUp(r,prev))
                        TextButton(onClick={send("reorder",JSONObject().put("role",r.value("id")).put("other",prev.value("id")))}){
                            Text("↑",fontSize=22.sp,modifier=Modifier.semantics { contentDescription=t("Przesuń wyżej · ","Move up · ")+r.value("title") })
                        }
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
        Row(full,verticalAlignment=Alignment.CenterVertically) {
            Text(if(create)t("Nowa rola","New role") else r.value("title"),Modifier.weight(1f),fontWeight=FontWeight.Bold,fontSize=18.sp)
            if(!create && access.canEdit(r))
                TextButton(onClick={config=!config}) {Text(t("Edytuj","Edit"))}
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
            Button(onClick={send(if(create)"createRole" else "editRole",data().put("title",title).put("color",color)
                .put("automatic",automatic).put("outside",outside)
                .put("was",if(create)null else opened.pick("title","color","automatic","outside")))},enabled=title.isNotBlank()&&!vm.busy,modifier=full) {
                Text(if(create)t("Utwórz","Create") else t("Zapisz ustawienia","Save settings"))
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

@Composable private fun Field(label:String,value:String,change:(String)->Unit) {
    OutlinedTextField(value,change,Modifier.fillMaxWidth(),label={Text(label)},singleLine=true,shape=RoundedCornerShape(14.dp))
}
@Composable private fun Toggle(label:String,checked:Boolean,enabled:Boolean=true,change:(Boolean)->Unit) {
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Text(label,Modifier.weight(1f))
        Switch(checked,change,enabled=enabled)
    }
}
