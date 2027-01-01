package app.questhold

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.first
import org.json.JSONObject

@Composable
private fun Amount(label:String,value:String,most:Int,endless:String,change:(String)->Unit) {
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        AmountSlider(label,value,most,endless,Modifier.weight(1f),change)
        HoldField(value,{ typed -> change(amountText(typed,most)) },Modifier.width(104.dp),label={Text(label,maxLines=1)},singleLine=true,
            keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number,imeAction=ImeAction.Done))
    }
}

// The extra role for people who use the link. The menu opens at the row, so the form stays in view.
@Composable
private fun RoleMenu(roles:List<JSONObject>,people:List<JSONObject>,chosen:String,pl:Boolean,choose:(String)->Unit) {
    fun t(p:String,e:String)=if(pl)p else e
    val c=MaterialTheme.colorScheme
    var open by remember { mutableStateOf(false) }
    val none=t("Brak","None")
    fun color(role:JSONObject)=Color(role.optInt("color") or 0xff000000.toInt())
    @Composable fun dot(role:JSONObject?,size:Int)=Box(Modifier.size(size.dp).then(
        if(role==null)Modifier.border(2.dp,c.outline,CircleShape) else Modifier.background(color(role),CircleShape)))
    val current=roles.find { it.value("id")==chosen }
    Row(Modifier.fillMaxWidth().heightIn(min=48.dp).clip(rowShape).clickable(role=Role.DropdownList){open=true},
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        Text(t("Dodatkowa rola","Extra role"),Modifier.weight(1f),fontWeight=FontWeight.SemiBold)
        // The value stands at the end of the row, like every other one.
        Box(Modifier.weight(1f),contentAlignment=Alignment.CenterEnd) {
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                if(current==null) Text(none,color=c.onSurfaceVariant,fontWeight=FontWeight.SemiBold)
                else Pill(current.value("title"),color(current).copy(alpha=.2f),c.onSurface,Modifier.weight(1f,false)) { dot(current,10) }
                Glyph(if(open)"up" else "down",16,c.quiet,true)
            }
            HoldMenu(open,{open=false},Modifier.width(236.dp).heightIn(max=300.dp)) {
                (listOf<JSONObject?>(null)+roles).forEach { role ->
                    val id=role?.value("id").orEmpty()
                    val on=role===current
                    DropdownMenuItem(text={Text(role?.value("title") ?: none,fontSize=16.sp,fontWeight=if(on)FontWeight.Bold else FontWeight.Medium,maxLines=1,overflow=TextOverflow.Ellipsis)},
                        onClick={choose(id);open=false},
                        modifier=Modifier.background(if(!on)Color.Transparent else if(role==null)c.surfaceVariant else color(role).copy(alpha=.2f)).semantics { selected=on },
                        leadingIcon={dot(role,14)},
                        trailingIcon={
                            if(on) ChosenMark()
                            else if(role!=null) Note(people.count { id in it.strings("roles") }.toString())
                        })
                }
            }
        }
    }
}

@Composable
internal fun NewInviteLink(access:HoldAccess,pl:Boolean,close:()->Unit,create:(JSONObject,(String)->Unit)->Unit) {
    fun t(p:String,e:String)=if(pl)p else e
    val c=MaterialTheme.colorScheme
    var uses by rememberSaveable { mutableStateOf("1") }
    var days by rememberSaveable { mutableStateOf("7") }
    var role by rememberSaveable { mutableStateOf("") }
    var review by rememberSaveable { mutableStateOf(true) }
    var creating by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf("") }
    val multi=access.can("multi")
    val instant=access.can("instant")
    val given=access.inviteRoles
    val form=InviteForm(if(multi)uses.removePrefix(ENDLESS) else "1",days.removePrefix(ENDLESS),review || !instant,
        role.takeIf { id -> given.any { it.value("id")==id } }.orEmpty())
    // An empty box must not mean "no limit".
    val complete=form.valid && !(multi && uses.isEmpty()) && days.isNotEmpty()
    Sheet(close) {
        Title(t("Nowy link","New link"))
        Column(Modifier.guide(Tip.LIMITS,say=if(multi)"" else t("Wybierz, jak długo działa link","Choose how long the link works")),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        if(multi) Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
            Note(t("Liczba zaproszeń","Invites")+if(uses==ENDLESS)" · "+t("bez limitu","no limit") else "")
            Amount(t("Osoby","People"),uses,32,t("Bez limitu","No limit")){uses=it}
        }
        Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
            Note(t("Działa przez","Works for")+if(days==ENDLESS)" · "+t("bez końca","no end") else "")
            Amount(t("Dni","Days"),days,30,t("Bez końca","No end")){days=it}
        }
        }
        if(given.isNotEmpty()) RoleMenu(given,access.active,form.role,pl){role=it}
        if(instant) {
            Toggle(t("Zatwierdzanie","Approval"),review){review=it}
            Note(if(review)t("Prośby pojawią się w pierwszej karcie.","Requests appear in the first tab.")
                else t("Wyłączone: każdy z linkiem wchodzi od razu.","Off: anyone with the link enters at once."))
        }
        if(!multi && !instant && given.isEmpty()) Note(t("Możesz tworzyć linki dla jednej osoby, z zatwierdzaniem. Gospodarz może zezwolić na więcej.",
            "You can make links for one person, with approval. The Host can allow more."))
        if(failure.isNotEmpty()) Detail(failure,Modifier.semantics { liveRegion=LiveRegionMode.Polite },c.error)
        WideButton(if(creating)t("Tworzenie…","Creating…") else t("Utwórz link","Create link"),complete && !creating) {
            creating=true
            failure=""
            create(form.args()) { failure=it;creating=false }
        }
    }
}
