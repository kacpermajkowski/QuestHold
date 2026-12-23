package app.questhold

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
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

internal fun Entry.unissuedLabel(outcome:String,pl:Boolean):String {
    fun t(p:String,e:String)=if(pl)p else e
    if(clear==null || kind!="quest" || clear.value(outcome).isBlank())return ""
    val overdue=row.optBoolean("overdue") || state=="late"
    return when {
        outcome=="reward" && overdue -> t("Utracona nagroda","Reward lost")
        closed || overdue -> ""
        outcome=="penalty" -> t("Po terminie","If overdue")
        row.value("deadline").isNotEmpty() -> t("Za wykonanie w terminie","For on-time completion")
        else -> t("Za wykonanie","For completion")
    }
}

@Composable
internal fun DetailLine(icon:String,label:String,warning:Boolean=false) {
    val color=if(warning)MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth().padding(vertical=2.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        Glyph(icon,17,color)
        Text(label,fontSize=13.sp,lineHeight=18.sp,color=color)
    }
}

@Composable
internal fun QuestDetails(e:Entry,links:EntryLinks,people:Map<String,String>,roles:Map<String,String>,
                          statuses:Map<String,String>,pl:Boolean,open:(Entry)->Unit) {
    val clear=e.clear ?: return
    fun t(p:String,en:String)=if(pl)p else en
    val audience=when(e.row.value("visibility")) {
        "private" -> t("Prywatne","Private")
        "role" -> roles[e.row.value("audience")] ?: t("Usunięta rola","Deleted role")
        else -> t("Cały Hold","Entire Hold")
    }
    DetailLine(if(e.row.value("visibility")=="private")"lock" else "people",audience)
    val late=!e.closed && e.row.optBoolean("overdue")
    if(e.row.value("deadline").isNotEmpty())
        DetailLine("clock",(if(late)t("Po terminie","Overdue") else t("Termin","Deadline"))+" · "+localTime(e.row.value("deadline"),pl),late)
    val repeat=e.cfg.repeatLabel(pl)
    if(repeat.isNotBlank())DetailLine("repeat",repeat)
    if(!e.closed && e.cfg.optBoolean("autoFail") && e.row.value("deadline").isNotEmpty())
        DetailLine("clock",t("Automatyczna porażka po terminie","Fails automatically at the deadline"))
    for(kind in listOf("reward","penalty")) {
        val issued=links.outcome(e,kind)
        val icon=if(kind=="reward") "gift" else "time"
        if(issued!=null) {
            TextButton(onClick={open(issued)},contentPadding=PaddingValues(horizontal=0.dp)) {
                Glyph(icon,18)
                Spacer(Modifier.width(8.dp))
                Text(issued.title+" · "+statuses[issued.state].orEmpty(),Modifier.weight(1f,false))
                Glyph("right",16)
            }
        } else {
            val label=e.unissuedLabel(kind,pl)
            if(label.isNotBlank())DetailLine(icon,label+" · "+clear.value(kind),
                warning=kind=="reward" && (e.row.optBoolean("overdue") || e.state=="late"))
        }
    }
    people[e.row.value("completed_by")]?.let {DetailLine("check",t("Wykonano","Completed")+" · "+it)}
    val alarms=e.cfg.rows("alarms")
    if(alarms.isNotEmpty()) {
        var visible by remember(e.id){mutableStateOf(false)}
        TextButton(onClick={visible=!visible},contentPadding=PaddingValues(horizontal=0.dp)) {
            Glyph("clock",17)
            Spacer(Modifier.width(8.dp))
            Text(t("Przypomnienia","Reminders")+" · "+alarms.size,Modifier.weight(1f,false))
            Glyph(if(visible)"down" else "right",16)
        }
        if(visible)for(alarm in alarms) {
            Column(Modifier.fillMaxWidth().padding(start=24.dp,bottom=6.dp)) {
                Text(alarm.reminderLabel(pl),fontSize=14.sp,fontWeight=FontWeight.SemiBold)
                Text(alarm.reminderDetails(pl),fontSize=13.sp,lineHeight=18.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
