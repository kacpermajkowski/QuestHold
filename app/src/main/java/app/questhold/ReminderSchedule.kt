package app.questhold

import org.json.JSONObject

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

// The reminders of a quest as they are saved. The server accepts nothing else.
internal fun JSONObject.reminders():List<JSONObject> = rows("alarms").filter { it.value("type")=="before" }
    .map { JSONObject().put("id",it.value("id")).put("type","before").put("min",it.optInt("min")) }

internal fun JSONObject.reminderLabel(pl:Boolean):String =
    durationLabel(optLong("min"))+if(pl)" przed terminem" else " before due"
