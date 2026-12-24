package app.questhold

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject
import java.time.ZoneId

internal fun JSONObject.repeatLabel(pl:Boolean,zone:ZoneId=ZoneId.systemDefault()):String {
    val n=optInt("every")
    if(n<=0)return ""
    fun interval(singular:String,english:String,one:String,few:String,many:String):String {
        if(!pl)return if(n==1)singular else "Every $n $english"
        if(n==1)return "Co $one"
        return "Co $n "+if(n%10 in 2..4 && n%100 !in 12..14)few else many
    }
    val frequency=when(value("unit")) {
        "hour" -> interval("Hourly","hours","godzinę","godziny","godzin")
        "day" -> interval("Daily","days","dzień","dni","dni")
        "week" -> interval("Weekly","weeks","tydzień","tygodnie","tygodni")
        "month" -> interval("Monthly","months","miesiąc","miesiące","miesięcy")
        "year" -> if(pl)"Co rok" else "Yearly"
        else -> return ""
    }
    val basis=if(value("schedule")=="after") {
        if(pl)"po zamknięciu" else "after closing"
    } else if(pl)"stały harmonogram" else "fixed schedule"
    val origin=value("zone").takeIf { it.isNotBlank() && it!=zone.id && value("unit")!="hour" }
    return listOfNotNull(frequency,basis,origin).joinToString(" · ")
}

@Composable
internal fun DetailLine(icon:String,label:String,warning:Boolean=false) {
    val color=if(warning)MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth().padding(vertical=2.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        Glyph(icon,17,color)
        Text(label,fontSize=13.sp,lineHeight=18.sp,color=color)
    }
}

// What an opened quest shows besides its text: who sees it, automatic failure and who completed it.
@Composable
internal fun QuestFacts(e:Entry,people:Map<String,String>,roles:Map<String,String>,pl:Boolean) {
    if(e.clear==null) return
    fun t(p:String,en:String)=if(pl)p else en
    when(e.row.value("visibility")) {
        "private" -> DetailLine("lock",t("Prywatne","Private"))
        "role" -> DetailLine("people",roles[e.row.value("audience")] ?: t("Usunięta rola","Deleted role"))
    }
    if(!e.closed && e.cfg.optBoolean("autoFail") && e.row.value("deadline").isNotEmpty())
        DetailLine("clock",t("Automatyczna porażka po terminie","Fails automatically at the deadline"))
    people[e.row.value("completed_by")]?.let {DetailLine("check",t("Wykonano","Completed")+" · "+it)}
}

// Repetition and reminders as seals. A tap on the reminders lists them.
@Composable
internal fun QuestSeals(e:Entry,pl:Boolean) {
    if(e.clear==null) return
    fun t(p:String,en:String)=if(pl)p else en
    val repeat=e.cfg.repeatLabel(pl)
    val alarms=e.cfg.rows("alarms")
    if(repeat.isBlank() && alarms.isEmpty()) return
    var visible by remember(e.id){mutableStateOf(false)}
    Column(Modifier.fillMaxWidth().padding(start=18.dp,end=18.dp,bottom=20.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        FlowRow(horizontalArrangement=Arrangement.spacedBy(22.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            @Composable fun seal(symbol:String,label:String,modifier:Modifier=Modifier)=Row(modifier,verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                Seal(symbol,44)
                Text(label,Modifier.weight(1f,false),fontSize=15.sp,lineHeight=19.sp,fontWeight=FontWeight.Medium)
            }
            if(repeat.isNotBlank())seal("repeat",repeat)
            if(alarms.isNotEmpty())seal("bell",if(alarms.size==1)alarms[0].reminderLabel(pl) else t("Przypomnienia: ${alarms.size}","${alarms.size} reminders"),
                Modifier.clickable(role=Role.Button,onClickLabel=if(visible)t("Zwiń","Collapse") else t("Pokaż szczegóły","Show details")){visible=!visible})
        }
        if(visible)for(alarm in alarms) {
            Column(Modifier.fillMaxWidth().padding(start=54.dp,bottom=6.dp)) {
                Text(alarm.reminderLabel(pl),fontSize=14.sp,fontWeight=FontWeight.SemiBold)
                Text(alarm.reminderDetails(pl),fontSize=13.sp,lineHeight=18.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
