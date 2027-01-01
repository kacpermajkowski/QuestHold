package app.questhold

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject

@Composable
fun Holds(vm:AccountModel, pl:Boolean) {
    fun t(a:String,b:String)=if(pl) a else b
    val groups=vm.houses
    val me=vm.groups.value("me")
    val g=groups.find { it.value("id")==vm.active }
    val screen=vm.detail
    // Dialogs outlive a Hold switch. Send each command to the Hold it was opened for.
    val h=vm.active
    fun send(op:String,args:JSONObject=JSONObject())=vm.hold(op,args,h)
    val full=Modifier.fillMaxWidth()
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
        // The Host cannot leave, and deletes the House only in Host mode.
        if(g?.keptBy(me)==true && !boss)return
        val action=if(boss)t("Usuń Dom","Delete House") else t("Opuść Dom","Leave House")
        Spacer(Modifier.height(8.dp))
        Action(action,weight=Weight.PLAIN,danger=true,click={confirm=Confirmation("$action · $name?",memberEffect(if(boss)"delete" else "leave",pl),danger=true) { send(if(boss)"delete" else "leave") }})
    }
    if(screen=="join") {
        var code by remember(vm.incoming) { mutableStateOf(vm.incoming) }
        val scan=rememberLauncherForActivityResult(ScanCode(pl)) { it?.let { value->code=value.limitText(256) } }
        Heading(t("Dołącz do Domu","Join a House"))
        HoldField(code,{code=it.limitText(256)},full,label={Text(t("Link z zaproszeniem","Invite link"))},maxLines=4,enabled=!vm.busy)
        val token=InviteLink.code(code)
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
                failed -> Action(t("Nie udało się sprawdzić · Ponów","Could not check invite · Retry"),weight=Weight.TONE){attempt++}
                info==null -> LinearProgressIndicator(full)
                info.value("title").isEmpty() -> Text(t("Zaproszenie niedostępne. Sprawdź też swoje Domy i prośby.",
                    "Invite unavailable. Check your Houses and pending requests."),color=MaterialTheme.colorScheme.error)
                else -> {
                    val review=info.optBoolean("review")
                    val available=!info.optBoolean("full") || review
                    Panel {
                        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                            HoldIcon(info.value("icon"),40)
                            Title(info.value("title"))
                        }
                        Text(t("Rola · ","Role · ")+info.value("role").ifBlank { t("Domyślna","Default") })
                        if(info.value("expires").isNotBlank()) Text(t("Wygasa · ","Expires · ")+localTime(info.value("expires"),pl))
                        if(info.optBoolean("full")) Text(t("Brak wolnych miejsc","House is full"),color=MaterialTheme.colorScheme.error)
                        if(review) Detail(if(info.optInt("remaining")>0)
                            t("Wysłanie prośby zużyje jedno użycie, nawet jeśli prośba zostanie odrzucona.",
                              "Sending a request uses one invitation use, even if declined.")
                            else t("Dołączenie wymaga akceptacji.","Joining requires approval."),color=LocalContentColor.current)
                    }
                    if(available) WideButton(if(review)t("Wyślij prośbę","Send request") else t("Dołącz","Join"),!vm.busy){send("join",JSONObject().put("code",token))}
                    else Action(t("Sprawdź ponownie","Check again"),weight=Weight.TONE){attempt++}
                }
            }
        } else if(code.isNotBlank()) Note(t("Wklej cały link albo zeskanuj kod QR.","Paste the whole link or scan the QR code."),color=LocalContentColor.current)
        WideButton(t("Skanuj QR","Scan QR"),!vm.busy,outline=true){scan.launch(ScanKind.INVITE)}
        return
    }
    if(screen=="create" || (screen=="settings" && g!=null)) {
        val create=screen=="create"
        var title by remember { mutableStateOf(g?.value("title").orEmpty()) }
        var icon by remember { mutableStateOf(g?.value("icon") ?: "🏠") }
        var info by remember { mutableStateOf(g?.value("description").orEmpty()) }
        var limit by remember { mutableStateOf((g?.optInt("capacity") ?: 8).toString()) }
        var opened by remember { mutableStateOf(g) }
        // After a conflict, saving again replaces the latest values.
        LaunchedEffect(vm.notice,g) { if(vm.notice=="changed") opened=g }
        Heading(if(create)t("Nowy Dom","New House") else t("Ustawienia","Settings"))
        if(create || can("edit")) {
            Row(full,verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                HoldIconButton(icon,pl){icon=it}
                HoldField(title,{title=it.limitText(60)},Modifier.weight(1f),singleLine=true,label={Text(t("Nazwa","Name"))})
            }
            HoldField(info,{info=it.limitText(500)},full,maxLines=5,label={Text(t("Opis","Description"))})
        }
        if(create || can("limit")) Field(t("Limit osób","Capacity"),limit,t("Od ${HoldForm.SEATS.first} do ${HoldForm.SEATS.last}","From ${HoldForm.SEATS.first} to ${HoldForm.SEATS.last}"),true){limit=it.filter(Char::isDigit).take(2)}
        val form=HoldForm(title,icon,info,limit)
        if(create || can("edit") || can("limit")) WideButton(if(create)t("Utwórz","Create") else t("Zapisz","Save"),!vm.busy && form.valid) {
            send(screen,form.args().put("was",opened?.pick("title","icon","description","capacity")))
        }
        if(!create) {
            if(g?.keptBy(me)==true && !boss && !can("edit") && !can("limit"))Detail(t("Włącz tryb Gospodarza, aby zmienić Dom.","Turn on Host mode to change the House."))
            leave()
        }
        return
    }
    if(g==null) {
        Heading(t("Domy","Houses")) {
            Action(t("Dołącz","Join"),weight=Weight.PLAIN){vm.incoming="";vm.active="";page("join")}
            Spacer(Modifier.width(4.dp))
            Action(t("Nowy","New"),"plus"){vm.active="";page("create")}
        }
        val requests=vm.groups.rows("requests")
        if(requests.isNotEmpty()) {
            SectionLabel(t("Oczekujące prośby","Pending requests"))
            requests.forEach { request ->
                Row(full.background(MaterialTheme.colorScheme.surfaceContainer,menuShape).padding(10.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    HoldIcon(request.value("icon"))
                    Text(listOf(request.value("title"),request.value("role")).filter{it.isNotBlank()}.joinToString(" · "),fontWeight=FontWeight.Medium)
                }
            }
        }
        if(groups.isEmpty() && requests.isEmpty()) Panel {
            Title(t("Zacznij od grupy","Start with a group"))
            Text(t("Utwórz Dom lub dołącz przez zaproszenie.","Create a House or use an invitation."))
        }
        groups.forEach { row ->
            val id=row.value("id")
            val people=row.rows("members")
            val waiting=people.filter {it.value("status")=="pending"}
            val count=people.count {it.value("status")=="active"}
            fun open(where:String){vm.active=id;page(where)}
            Column(full.clip(cardShape).background(MaterialTheme.colorScheme.surfaceContainer)) {
                Column(full) {
                    Row(Modifier.padding(end=8.dp),verticalAlignment=Alignment.CenterVertically) {
                        Row(Modifier.weight(1f).clickable {vm.openBoard(id);page("board")}.padding(start=14.dp,top=14.dp,bottom=14.dp),
                            verticalAlignment=Alignment.CenterVertically) {
                            HoldIcon(row.value("icon"),if(largeText())32 else 46)
                            Spacer(Modifier.width(if(largeText())8.dp else 12.dp))
                            Column {
                                Text(row.value("title"),fontWeight=FontWeight.Bold,fontSize=16.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                                Note((if(row.value("keeper")==me)t("Gospodarz","Host") else t("Członek","Member"))+" · "+count+"/"+row.optInt("capacity"))
                            }
                        }
                        RoundIcon("chat",t("Czat","Chat")){open("chat")}
                        RoundIcon("people",t("Dom","House")){open("")}
                    }
                    if(waiting.isNotEmpty()) Box(Modifier.padding(start=14.dp,end=8.dp,bottom=8.dp)){Requests(vm,pl,id,waiting)}
                }
            }
        }
        return
    }
    if(screen=="") {
        Column(full) {
            Heading(t("Dom","House")) {
                if(can("invite")) Action(t("Zaproś","Invite"),"plus"){page("invites")}
            }
            if(g.value("description").isNotBlank()) Text(g.value("description"),fontSize=15.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
            SectionLabel(t("Ludzie i dostęp","People and access"))
            MenuRow("people",t("Członkowie","Members"),"${active.size} / ${g.optInt("capacity")}"){page("members")}
            Box(Modifier.guide(Tip.RIGHTS)) { MenuRow("shield",t("Role i uprawnienia","Roles and permissions"),roles.size.toString()){page("roles")} }
            if(can("invite") || can("manageInvites") || can("cancelInvite") || can("review"))
                MenuRow("mail",t("Zaproszenia","Invitations"),access.links.size.toString()){page("invites")}
            if(access.waiting.isNotEmpty()){
                SectionLabel(t("Prośby o dołączenie","Join requests"))
                Requests(vm,pl,h,access.waiting)
            }
            SectionLabel(t("Ustawienia","Settings"))
            MenuRow("bell",t("Powiadomienia","Notifications")){page("notices")}
            if(boss || !g.keptBy(me) || can("edit") || can("limit"))MenuRow("filter",t("Ustawienia Domu","House settings")){page("settings")}
        }
        return
    }
    if(screen=="notices") {
        HoldNotices(vm,pl,h,boss)
        return
    }
    if(screen=="members") {
        var selected by remember(vm.active){ mutableStateOf("") }
        active.find {it.value("person")==selected}?.let { member -> key(selected) {
            val person=selected
            val mine=member.strings("roles")
            PickSheet(vm,pl,member.value("nickname"),if(person==g.value("keeper"))t("Gospodarz · pełny dostęp","Host · full access") else t("Zmiany zapisują się od razu","Changes save at once"),
                t("Szukaj roli","Find role"),roles.filter { it.optInt("priority")>0 }.map { role ->
                    val on=role.value("id") in mine
                    Pick(role.value("id"),role.value("title"),on,access.canAssign(role,person,!on),roleColor(role)) {
                        Dot(roleColor(role),16)
                    }
                },{Face(person,member.value("nickname"),44)},{ id,on ->
                    vm.settled("assign",JSONObject().put("person",person).put("role",id).put("enabled",on),h)
                }){selected=""}
        } }
        Heading(t("Członkowie","Members")) {
            if(can("invite")) Action(t("Zaproś","Invite"),"plus"){page("invites")}
        }
        if(access.waiting.isNotEmpty()) Column(full) {
            SectionLabel(t("Prośby o dołączenie","Join requests"))
            Requests(vm,pl,h,access.waiting)
        }
        var query by remember { mutableStateOf("") }
        if(access.members.size>8 || query.isNotEmpty()) Field(t("Szukaj osoby","Search members"),query){query=it}
        val results=access.members.filter { it.value("status")!="pending" && it.matchesMember(query) }
        var limit by remember(query) { mutableIntStateOf(24) }
        Column(full) {
            SectionLabel(t("W tym Domu","In this House")+" · "+active.size+" / "+g.optInt("capacity"))
            if(results.isEmpty()) Text(t("Brak wyników","No matches"))
            results.take(limit).forEach { m ->
                val person=m.value("person")
                val banned=m.value("status")=="banned"
                // Everyone has the default role, so naming it says nothing.
                val own=roles.filter {(it.value("id") in m.strings("roles")) && it.optInt("priority")>0}
                val names=mapOf("unban" to t("Odblokuj","Unban"),"kick" to t("Usuń","Remove"),
                    "ban" to t("Zablokuj","Ban"),"transfer" to t("Przekaż Dom","Transfer House"))
                val actions=access.actions(m)
                Row(full.guide(Tip.MEMBER,!banned,if(roles.any { access.canAssign(it,person,true) })t("Dotknij osoby, aby zmienić jej role","Tap a person to change their roles") else "")
                    .heightIn(min=60.dp).clip(rowShape).clickable(enabled=!banned,onClickLabel=t("Role","Roles")){selected=person}.padding(vertical=6.dp),verticalAlignment=Alignment.CenterVertically) {
                    Box(Modifier.width(48.dp),contentAlignment=Alignment.Center){Face(person,m.value("nickname"),44)}
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                        Text(m.value("nickname")+if(person==me)t(" (Ty)"," (you)") else "",fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis)
                        if(banned) Note(t("Zablokowany","Banned"))
                        else RoleChips(own,person==g.value("keeper"),roles.any { access.canAssign(it,person,true) },pl)
                    }
                    if(!banned && actions.isEmpty()) Box(Modifier.width(48.dp),contentAlignment=Alignment.Center){Glyph("right",16,MaterialTheme.colorScheme.onSurfaceVariant,true)}
                    if(actions.isNotEmpty()) Box(Modifier.guide(Tip.MANAGE,!banned,actions.joinToString { names.getValue(it) })) {
                        var show by remember(person){mutableStateOf(false)}
                        RoundIcon("more",t("Akcje","Actions")){show=true}
                        HoldMenu(show,{show=false}) {
                            actions.forEach { op ->
                                val label=names.getValue(op)
                                DropdownMenuItem(text={Text(label,color=if(op=="kick" || op=="ban")MaterialTheme.colorScheme.error else Color.Unspecified)},onClick={
                                    show=false
                                    confirm=Confirmation("$label · "+m.value("nickname")+"?",memberEffect(op,pl),danger=op=="kick" || op=="ban") { send(op,JSONObject().put("person",person)) }
                                })
                            }
                        }
                    }
                }
            }
            if(results.size>limit)Action(t("Pokaż więcej","Show more")+" · "+(results.size-limit),weight=Weight.TONE){limit+=24}
        }
    }
    if(screen=="roles") {
        Heading(t("Role","Roles")) {
            if(can("createRole"))Action(t("Dodaj","Add"),"plus"){page("createRole")}
        }
        val quiet=MaterialTheme.colorScheme.onSurfaceVariant
        val drag=can("reorder") && roles.indices.any { access.reach(roles,it).run { first<last } }
        Note(t("Gdy role się różnią, decyduje ta wyżej.","When roles disagree, the higher one decides.")+
            if(drag)t(" Przytrzymaj rolę, aby ją przesunąć."," Hold a role to move it.") else "",full,quiet)
        @Composable fun row(title:String,meta:String,mark:@Composable ()->Unit,end:@Composable ()->Unit={}) {
            Row(full.heightIn(min=58.dp).padding(top=4.dp,end=6.dp,bottom=4.dp),verticalAlignment=Alignment.CenterVertically) {
                Box(Modifier.width(48.dp),contentAlignment=Alignment.Center){mark()}
                Spacer(Modifier.width(4.dp))
                Column(Modifier.weight(1f)) {
                    Text(title,fontWeight=FontWeight.SemiBold,maxLines=2,overflow=TextOverflow.Ellipsis)
                    Note(meta,color=quiet)
                }
                end()
            }
        }
        Column(full) {
            row(t("Gospodarz","Host"),t("Pełny dostęp","Full access"),{Glyph("shield",22,MaterialTheme.colorScheme.quiet,true)})
            RoleList(h,roles,access,can("reorder"),{page("role:"+it)},{ id,passed ->
                // Another request may hold the queue. Wait for it, then for the answer.
                snapshotFlow{vm.busy}.first{!it}
                send("reorder",JSONObject().put("role",id).put("others",JSONArray(passed)))
                snapshotFlow{vm.busy}.first{!it}
            }) { r,up ->
                val count=active.count {r.value("id") in it.strings("roles")}
                Box(Modifier.guide(Tip.ROLE,say=if(access.canEdit(r))t("Dotknij roli, aby wybrać, na co pozwala","Tap a role to choose what it allows") else "")) { row(r.value("title"),if(r.optInt("priority")==0)t("Wszyscy członkowie Domu","All members of the House") else t("Osoby: ","People: ")+count,
                    {Dot(Color(r.optInt("color") or 0xff000000.toInt()),16)}) {
                    if(up!=null) RoundIcon("up",t("Przesuń wyżej · ","Move up · ")+r.value("title"),18,click=up)
                    Glyph("right",16,quiet)
                } }
            }
        }
    }
    if(screen=="createRole" && !can("createRole")) {
        LaunchedEffect(Unit){page("roles")}
        return
    }
    if(screen=="createRole" || screen.startsWith("role:")) {
        val create=screen=="createRole"
        val r=roles.find {it.value("id")==screen.substringAfter(':')} ?: JSONObject()
        val id=r.value("id")
        if(!create && id.isEmpty()) {
            Text(t("Ta rola już nie istnieje.","This role no longer exists."))
            Action(t("Wróć do ról","Back to roles"),weight=Weight.TONE){page("roles")}
            return
        }
        val priority=r.optInt("priority")
        val default=!create && priority==0
        // A new role has no id yet. The server refuses an empty one.
        fun data()=JSONObject().put("role",id.ifEmpty { null })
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
        PausePull()
        if(create || (access.canEdit(r))) {
            Field(t("Nazwa roli","Role name"),title){title=it.limitText(40)}
            ColorChoice(color,pl){color=it}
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
            if(showMembers) PickSheet(vm,pl,r.value("title"),if(r.optBoolean("automatic"))t("Wszyscy poza wyłączonymi osobami","Everyone except excluded members")
                else t("Kto ma tę rolę","Who has this role"),t("Szukaj osoby","Search members"),active.map { m ->
                    val person=m.value("person")
                    val on=id in m.strings("roles")
                    Pick(person,m.value("nickname"),on,access.canAssign(r,person,!on),roleColor(r)) { Face(person,m.value("nickname"),36) }
                },{Dot(roleColor(r),44)},{ person,on ->
                    vm.settled("assign",data().put("person",person).put("enabled",on),h)
                }){showMembers=false}
        }
        Field(t("Szukaj uprawnienia","Find permission"),query){query=it}
        Caption(if(default)t("✓ Tak    × Nie","✓ Yes    × No") else t("✓ Tak    × Nie    — Dziedzicz","✓ Yes    × No    — Inherit"))
        val rules=r.optJSONObject("rules") ?: JSONObject()
        val fallback=roles.firstOrNull { it.optInt("priority")==0 }?.optJSONObject("rules")
        val groups=permissionGroups(query)
        if(groups.isEmpty())Text(t("Brak wyników","No matches"))
        groups.forEach { (group,optionsInGroup) ->
          SectionLabel(t(group.pl,group.en))
          optionsInGroup.forEach { perm ->
            val key=perm.key
            val choice=if(!default && !rules.has(key)) "unset" else if(rules.optBoolean(key)) "yes" else "no"
            Row(full.heightIn(min=58.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(t(perm.pl,perm.en),fontSize=15.sp,lineHeight=19.sp)
                    if(choice=="unset") Caption(if(fallback?.optBoolean(key)==true)t("Domyślna · Tak","Default · Yes")
                        else t("Domyślna · Nie","Default · No"))
                }
                Row(Modifier.guide(Tip.INHERIT,!default).background(MaterialTheme.colorScheme.surfaceContainer,CircleShape)) {
                    val options=if(default)listOf("yes","no") else listOf("yes","no","unset")
                    options.forEach { option ->
                        val description=t(perm.pl,perm.en)+" · "+when(option){"yes"->t("Tak","Yes");"no"->t("Nie","No");else->t("Dziedzicz","Inherit")}
                        val isOn=choice==option
                        val shade=when(option){"yes"->MaterialTheme.colorScheme.primary;"no"->MaterialTheme.colorScheme.error;else->MaterialTheme.colorScheme.onSurfaceVariant}
                        Box(Modifier.size(if(narrowScreen())44.dp else 48.dp,48.dp).clip(CircleShape).selectable(selected=isOn,
                            enabled=!vm.busy && access.canSetRule(r,key),
                            role=androidx.compose.ui.semantics.Role.RadioButton) {
                                if(!isOn) send("rules",data().put("key",key).put("value",option)
                                    .put("was",JSONObject().put("value",choice)))
                            },contentAlignment=Alignment.Center) {
                            Disc(36,if(isOn)shade else Color.Transparent) {
                                val tint=if(isOn) MaterialTheme.colorScheme.run { if(option=="unset")surface else onPrimary } else MaterialTheme.colorScheme.onSurfaceVariant
                                if(option=="unset") Text("—",color=tint,modifier=Modifier.semantics { contentDescription=description })
                                else Box(Modifier.semantics { contentDescription=description }){Glyph(if(option=="yes")"check" else "close",if(option=="yes")17 else 14,tint,true)}
                            }
                        }
                    }
                }
            }
          }
        }
        if(access.canDelete(r)) Action(t("Usuń rolę","Delete role"),weight=Weight.PLAIN,danger=true) {
            confirm=Confirmation(t("Usunąć rolę · ","Delete role · ")+r.value("title")+"?",
                t("Jej członkowie stracą uprawnienia i dostęp z tej roli. Wiadomości i zadania widoczne tylko dla niej zobaczą już tylko uczestnicy i Gospodarz.",
                    "Its members lose the permissions and access it gave. Messages and quests visible only to it remain available only to participants and the Host."),danger=true) {send("deleteRole",data())}
        }
    }
}

@Composable private fun Field(label:String,value:String,hint:String="",number:Boolean=false,change:(String)->Unit) {
    HoldField(value,change,Modifier.fillMaxWidth(),label={Text(label)},singleLine=true,supportingText=if(hint.isEmpty())null else ({Text(hint)}),
        keyboardOptions=if(number)KeyboardOptions(keyboardType=KeyboardType.Number,imeAction=ImeAction.Done) else KeyboardOptions.Default)
}
