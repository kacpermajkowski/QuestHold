package app.questhold

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.json.JSONObject

// Sends a command and waits for its answer. Empty means that the server accepted it.
internal suspend fun AccountModel.settled(op:String,args:JSONObject,h:String):String {
    snapshotFlow { busy }.first { !it }
    hold(op,args,h)
    snapshotFlow { busy }.first { !it }
    return if(error) notice.ifEmpty { "failed" } else notice.takeIf { it in setOf("queued","offline","update") }.orEmpty()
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
            Row(Modifier.fillMaxWidth().clip(rowShape).clickable(onClickLabel=t("Szczegóły","Details")){opened=member.value("person")}.padding(vertical=8.dp),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                Face(member.value("person"),name,44)
                Column(Modifier.weight(1f).padding(start=4.dp)) {
                    Text(name,fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis)
                    Note(if(locked && member.optBoolean("hostReview"))t("Wymaga trybu Gospodarza","Needs Host mode") else if(locked)t("Czeka na Gospodarza","Waiting for the Host") else wish(member))
                }
                val now=deciding?.takeIf { it.first==member.value("person") }
                if(now!=null) {
                    CircularProgressIndicator(Modifier.size(16.dp),strokeWidth=2.dp)
                    Note(if(now.second=="approve")t("Wpuszczanie","Letting in") else t("Odrzucanie","Declining"))
                } else if(locked) Box(Modifier.size(48.dp),contentAlignment=Alignment.Center) { Glyph("lock",20,c.onSurfaceVariant) }
                else {
                    @Composable fun decision(symbol:String,label:String,fill:Color,ink:Color,op:String)=
                        SolidIcon(symbol,"$label · $name",if(idle)fill else c.surfaceContainerHighest,if(idle)ink else c.onSurfaceVariant,idle){decide(op,member)}
                    decision("close",t("Odrzuć","Decline"),c.surfaceContainerHighest,c.error,"reject")
                    decision("check",t("Wpuść","Let in"),c.primary,c.onPrimary,"approve")
                }
            }
        }
    }
    people.find { it.value("person")==opened }?.let { member ->
        val name=member.value("nickname")
        val role=member.value("requestedTitle")
        Sheet({opened=""}) {
            Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Face(member.value("person"),name,72)
                Title(name,align=TextAlign.Center)
                Detail(wish(member)+"."+if(member.optBoolean("keeperReview"))
                    t(" Osoba, która zaprosiła, nie może już jej nadać, więc przyjąć lub odrzucić może tylko Gospodarz.",
                        " The person who invited $name can no longer give it, so only the Host can accept or decline.") else "",align=TextAlign.Center)
            }
            if(member.optBoolean("keeperReview")) WideButton("OK",outline=true){opened=""}
            else {
                WideButton(if(role.isBlank())t("Wpuść","Let $name in") else t("Wpuść z rolą $role","Let $name in as $role"),idle){decide("approve",member)}
                Action(t("Odrzuć","Decline"),enabled=idle,weight=Weight.PLAIN,danger=true,modifier=Modifier.fillMaxWidth()){decide("reject",member)}
            }
        }
    }
}
