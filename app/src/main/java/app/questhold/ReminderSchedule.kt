package app.questhold

import org.json.JSONObject

internal const val MUTE_MS=15*60*1000L

internal enum class ReminderAction { CANCEL, WAIT, SHOW, IDLE }

internal fun JSONObject.cutoff()=optLong("end",Long.MAX_VALUE)

// "when" is the next delivery. Zero means the one-shot was already shown.
// The cutoff can still wake the receiver to remove it from the tray.
internal fun JSONObject.nextWake():Long {
    val due=optLong("when").takeIf { it>0 } ?: Long.MAX_VALUE
    return minOf(due,cutoff()).takeUnless { it==Long.MAX_VALUE } ?: 0L
}

internal fun JSONObject.reminderAction(now:Long,enabled:Boolean,restore:Boolean=false):ReminderAction {
    if(cutoff()<=now) return ReminderAction.CANCEL
    val muted=optLong("mutedUntil")
    if(muted>now) return ReminderAction.WAIT
    if(muted!=0L || (enabled && optBoolean("blocked"))) return ReminderAction.SHOW
    if(restore && value("type")=="lasting") return ReminderAction.SHOW
    val at=optLong("when")
    return when {
        at>0L && at<=now -> ReminderAction.SHOW
        nextWake()>now -> ReminderAction.WAIT
        else -> ReminderAction.IDLE
    }
}

internal fun JSONObject.muteReminder(now:Long):Boolean {
    if(value("type")!="lasting" || cutoff()<=now || optLong("mutedUntil")>now) return false
    val until=now+MUTE_MS
    put("mutedUntil",until).put("when",until)
    return true
}

internal fun JSONObject.afterDelivery(now:Long,enabled:Boolean) {
    remove("mutedUntil")
    if(enabled) remove("blocked") else put("blocked",true)
    val next=when {
        !enabled -> now+MUTE_MS
        value("type")=="cycle" -> now+optLong("min").coerceAtLeast(1)*60000L
        else -> 0L
    }
    put("when",next)
}

internal fun JSONObject.reminderLabel(pl:Boolean):String {
    val minutes=optLong("min")
    return when(value("type")) {
        "cycle" -> if(pl)"Co $minutes min" else "Every $minutes min"
        "before" -> if(pl)"$minutes min przed terminem" else "$minutes min before due"
        else -> if(pl)"Trwałe" else "Persistent"
    }
}

internal fun JSONObject.reminderDetails(pl:Boolean):String {
    val audience=if(optBoolean("only")) (if(pl)"Tylko wykonawca" else "Questee only")
        else if(pl)"Wszyscy z dostępem" else "Everyone with access"
    val tone=when(value("sound")) {
        "quiet" -> if(pl)"Ciche" else "Silent"
        "custom" -> if(pl)"Własny dźwięk" else "Custom sound"
        else -> if(pl)"Systemowy" else "System sound"
    }
    return listOfNotNull(audience,tone,if(optBoolean("loop")) (if(pl)"Pętla" else "Loop") else null).joinToString(" · ")
}
