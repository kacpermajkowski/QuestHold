package app.questhold

import org.json.JSONObject
import java.util.UUID

internal const val RETRY_MS=15*60*1000L

internal enum class ReminderAction { CANCEL, WAIT, SHOW, IDLE }

internal fun JSONObject.cutoff()=optLong("end",Long.MAX_VALUE)

// "when" is the time of the reminder. Zero means it was already shown.
internal val JSONObject.delivered get()=optLong("when")==0L

// The cutoff can still wake the receiver to remove it from the tray.
internal fun JSONObject.nextWake():Long {
    val due=optLong("when").takeIf { it>0 } ?: Long.MAX_VALUE
    return minOf(due,cutoff()).takeUnless { it==Long.MAX_VALUE } ?: 0L
}

internal fun JSONObject.reminderAction(now:Long,enabled:Boolean):ReminderAction {
    if(cutoff()<=now) return ReminderAction.CANCEL
    if(enabled && optBoolean("blocked")) return ReminderAction.SHOW
    return when {
        !delivered && optLong("when")<=now -> ReminderAction.SHOW
        nextWake()>now -> ReminderAction.WAIT
        else -> ReminderAction.IDLE
    }
}

internal fun JSONObject.afterDelivery(now:Long,enabled:Boolean) {
    if(enabled) remove("blocked") else put("blocked",true)
    put("when",if(enabled)0L else now+RETRY_MS)
}

// The server lets a completion be undone for 24 hours. The clocks may differ a little.
internal fun Entry.canReturn(now:Long)=closed && row.value("changed").let { it.isNotBlank() && now-instant(it).toEpochMilli()<25*3600_000L }

// One reminder of a quest: the rule it comes from and its time.
internal data class ReminderTime(val rule:String,val at:Long)

// Finds the saved reminder of each rule. "saved" has those of one quest by key. When a rule was replaced by another whose
// time has also passed, the reminder already shown counts for it, so the same quest does not ring again.
internal fun matchReminders(times:List<ReminderTime>,saved:Map<String,JSONObject>,now:Long):Map<String,String> {
    val free=saved.toMutableMap()
    val found=mutableMapOf<String,String>()
    fun take(time:ReminderTime,fits:(JSONObject)->Boolean) {
        val key=free.entries.find { fits(it.value) }?.key ?: return
        found[time.rule]=key
        free.remove(key)
    }
    times.forEach { time -> take(time) { it.value("rule")==time.rule } }
    times.filter { it.rule !in found && it.at<=now }.forEach { time -> take(time) { it.delivered } }
    return found
}

// The key stays the same when the time changes, so a shown reminder can be updated in place.
internal fun newReminderKey(quest:String,rule:String,taken:(String)->Boolean)=
    fingerprint("$quest/$rule").takeUnless(taken) ?: UUID.randomUUID().toString()

// Decides when a reminder with the time "at" comes, given the one saved before.
internal fun JSONObject.continues(prior:JSONObject?,now:Long):JSONObject {
    val at=getLong("at")
    val same=prior?.takeIf { it.optLong("at")==at }
    put("when",when {
        same!=null -> same.optLong("when")
        // It was already shown and its new time has passed too, so it does not come again.
        prior?.delivered==true && at<=now -> 0L
        else -> at
    })
    if(same?.optBoolean("blocked")==true) put("blocked",true)
    return this
}
internal fun JSONObject.sameReminder(other:JSONObject)=
    listOf("rule","title","due","at","when","end").all { opt(it)?.toString()==other.opt(it)?.toString() }

// The reminders of a quest as they are saved. The server accepts nothing else.
internal fun JSONObject.reminders():List<JSONObject> = rows("alarms").filter { it.value("type")=="before" }
    .map { JSONObject().put("id",it.value("id")).put("type","before").put("min",it.optInt("min")) }

internal fun JSONObject.reminderLabel(pl:Boolean):String =
    durationLabel(optLong("min"))+if(pl)" przed terminem" else " before due"
