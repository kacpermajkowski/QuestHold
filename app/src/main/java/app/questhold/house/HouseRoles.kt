package app.questhold

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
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
internal fun HouseRoles(
    vm: AccountModel,
    h: String,
    pl: Boolean,
    access: HoldAccess,
    page: (String) -> Unit,
    send: (String, JSONObject) -> Unit,
) {
    fun t(p: String, e: String) = if (pl) p else e
    fun can(key: String) = !vm.outdated && access.can(key)
    val full = Modifier.fillMaxWidth()
    val roles = access.roles
    val active = access.active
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

@Composable
internal fun HouseRoleEditor(
    vm: AccountModel,
    h: String,
    screen: String,
    pl: Boolean,
    access: HoldAccess,
    page: (String) -> Unit,
    send: (String, JSONObject) -> Unit,
    ask: (Confirmation) -> Unit,
) {
    fun t(p: String, e: String) = if (pl) p else e
    val full = Modifier.fillMaxWidth()
    val roles = access.roles
    val active = access.active
    val boss = access.boss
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
        HouseField(t("Nazwa roli","Role name"),title){title=it.limitText(40)}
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
    HouseField(t("Szukaj uprawnienia","Find permission"),query){query=it}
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
        ask(Confirmation(t("Usunąć rolę · ","Delete role · ")+r.value("title")+"?",
            t("Jej członkowie stracą uprawnienia i dostęp z tej roli. Wiadomości i zadania widoczne tylko dla niej zobaczą już tylko uczestnicy i Gospodarz.",
                "Its members lose the permissions and access it gave. Messages and quests visible only to it remain available only to participants and the Host."),danger=true) {send("deleteRole",data())})
    }
}
