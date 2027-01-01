package app.questhold

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    if (screen == "join") {
        JoinHouse(vm, pl, h)
        return
    }
    if (screen == "create" || screen == "settings" && g != null) {
        HouseSettings(vm, g, screen, pl, access, ::send) { leave() }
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
    if (screen == "members") HouseMembers(vm, g, h, pl, access, ::page, ::send) { confirm = it }
    if (screen == "roles") HouseRoles(vm, h, pl, access, ::page, ::send)
    if(screen=="createRole" && !can("createRole")) {
        LaunchedEffect(Unit){page("roles")}
        return
    }
    if (screen == "createRole" || screen.startsWith("role:")) {
        HouseRoleEditor(vm, h, screen, pl, access, ::page, ::send) { confirm = it }
    }
}
