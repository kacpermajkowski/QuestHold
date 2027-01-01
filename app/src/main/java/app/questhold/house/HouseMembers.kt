package app.questhold

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.json.JSONObject

@Composable
internal fun HouseMembers(
    vm: AccountModel,
    g: JSONObject,
    h: String,
    pl: Boolean,
    access: HoldAccess,
    page: (String) -> Unit,
    send: (String, JSONObject) -> Unit,
    ask: (Confirmation) -> Unit,
) {
    fun t(p: String, e: String) = if (pl) p else e
    val full = Modifier.fillMaxWidth()
    val me = access.me
    val active = access.active
    val roles = access.roles
    fun can(key: String) = !vm.outdated && access.can(key)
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
    if(access.members.size>8 || query.isNotEmpty()) HouseField(t("Szukaj osoby","Search members"),query){query=it}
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
                                ask(Confirmation("$label · "+m.value("nickname")+"?",memberEffect(op,pl),danger=op=="kick" || op=="ban") { send(op,JSONObject().put("person",person)) })
                            })
                        }
                    }
                }
            }
        }
        if(results.size>limit)Action(t("Pokaż więcej","Show more")+" · "+(results.size-limit),weight=Weight.TONE){limit+=24}
    }
}
