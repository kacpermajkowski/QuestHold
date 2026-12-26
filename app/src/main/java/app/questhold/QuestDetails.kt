package app.questhold

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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

private val CLOCK=Regex("\\d\\d:\\d\\d")

internal fun stateSymbol(e:Entry)=when(e.state) { "done","late" -> "check"; "failed" -> "failed"; else -> "close" }
@Composable
internal fun stateColor(e:Entry)=MaterialTheme.colorScheme.run { when(e.state) { "done","late" -> primary; "failed" -> error; else -> onSurfaceVariant } }

// One fact next to its symbol, with a quieter note under it.
@Composable
private fun Fact(symbol:String,label:String,note:String="",tint:Color=MaterialTheme.colorScheme.onSurfaceVariant,ink:Color=MaterialTheme.colorScheme.onSurface,
                 size:Int=17,bold:Boolean=false,spoken:String="") {
    val c=MaterialTheme.colorScheme
    Row(Modifier.semantics(mergeDescendants=true) { if(spoken.isNotEmpty())contentDescription=spoken },horizontalArrangement=Arrangement.spacedBy(if(narrowScreen())8.dp else 10.dp)) {
        Box(Modifier.height(with(LocalDensity.current){(size*1.32f).sp.toDp()}),contentAlignment=Alignment.Center){Glyph(symbol,21,tint,true)}
        Column(Modifier.weight(1f,false)) {
            Text(label,color=ink,fontSize=size.sp,lineHeight=(size*1.32f).sp,fontWeight=if(bold)FontWeight.Bold else FontWeight.Normal)
            if(note.isNotEmpty())Text(note,color=if(bold && ink!=c.onSurface)ink else c.onSurfaceVariant,fontSize=14.sp,lineHeight=19.sp)
        }
    }
}

// When the quest is due or was closed, how it repeats and when it reminds. "result" adds how it ended.
@Composable
internal fun QuestTimes(scene:BoardScene,e:Entry,result:Boolean,modifier:Modifier=Modifier) {
    val c=MaterialTheme.colorScheme
    val pl=scene.pl
    Column(modifier,verticalArrangement=Arrangement.spacedBy(9.dp)) {
        if(result && e.closed)Fact(stateSymbol(e),stateLabel(e,pl),tint=stateColor(e),ink=stateColor(e),size=20,bold=true)
        val time=scene.time(e).ifEmpty { if(e.closed || e.clear==null)"" else scene.t("Bez terminu","No deadline") }
        val hour=time.substringAfterLast(", ").takeIf { it.matches(CLOCK) }
        val late=scene.late(e)
        if(time.isNotEmpty()) {
            val ink=if(late)c.error else c.onSurface
            val tint=if(late)c.error else if(e.closed)c.onSurfaceVariant else c.primary
            if(hour!=null && !e.closed)Fact("clock",hour,time.substringBeforeLast(", ",""),tint,ink,24,true)
            else Fact("clock",time,"",tint,ink,if(e.closed)17 else 19,!e.closed)
        }
        if(e.clear!=null) {
            val repeat=e.cfg.repeatLabel(pl)
            if(repeat.isNotBlank())Fact("repeat",repeat.substringBefore(" · "),repeat.substringAfter(" · ",""))
            val alarms=e.cfg.reminders()
            if(alarms.isNotEmpty())Fact("bell",alarms.sortedByDescending { it.optInt("min") }.joinToString { timeBefore(it.optInt("min"),pl,true) },scene.t("przed terminem","before due"),
                spoken=scene.t("Przypomnienia: ","Reminders: ")+alarms.joinToString { it.reminderLabel(pl) })
        }
    }
}

// Who sees the quest, automatic failure and who completed it.
@Composable
internal fun QuestFacts(e:Entry,people:Map<String,String>,roles:Map<String,String>,pl:Boolean) {
    if(e.clear==null) return
    fun t(p:String,en:String)=if(pl)p else en
    @Composable fun line(icon:String,label:String)=Fact(icon,label,ink=MaterialTheme.colorScheme.onSurfaceVariant,size=15)
    when(e.row.value("visibility")) {
        "private" -> line("lock",t("Prywatne","Private"))
        "role" -> line("people",roles[e.row.value("audience")] ?: t("Usunięta rola","Deleted role"))
    }
    if(!e.closed && e.cfg.optBoolean("autoFail") && e.row.value("deadline").isNotEmpty())
        line("deadline",t("Automatyczna porażka po terminie","Fails automatically at the deadline"))
    people[e.row.value("completed_by")]?.let { line("check",t("Wykonano","Completed")+" · "+it) }
}
