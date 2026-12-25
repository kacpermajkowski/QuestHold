package app.questhold

import org.json.JSONArray
import org.json.JSONObject

internal val repeatLimits=mapOf("hour" to 167,"day" to 30,"week" to 53,"month" to 11,"year" to 1)

// Reads the draft once. `allowed` holds everyone this entry may be given to.
internal class EntryCheck(draft:EntryDraft,current:Entry?,people:Set<String>,roles:Set<String>,
                          allowed:Set<String>,canRemind:Boolean) {
    val changed=draft.stale(current)
    val missingGiver=draft.giver !in people
    val missingPerson=draft.target.isEmpty() && draft.visibility=="private"
    val missingRole=draft.visibility=="role" && draft.role !in roles
    val invalidTarget=draft.target.isNotEmpty() && draft.target !in allowed
    val invalidReminder=draft.alarms.any {
        it.optBoolean("only") && draft.target.isEmpty() || it.value("type")=="before" && draft.deadline.isEmpty()
    }
    val invalidPeriod=draft.unit!="" && (draft.every.toIntOrNull() ?: 0) !in 1..(repeatLimits[draft.unit] ?: 0)
    val pendingNote=draft.reminderText.isNotBlank() && canRemind
    val ok=draft.title.isNotBlank() && !draft.uploadingAudio && !draft.description.uploading && !changed && !missingGiver &&
        !missingPerson && !missingRole && !invalidTarget && !invalidReminder && !invalidPeriod && !pendingNote
}

// `args` is readable by the server. `clear` is encrypted on this device.
internal class EntryCommand(val args:JSONObject,val clear:JSONObject)

internal fun EntryDraft.command(zone:String):EntryCommand {
    val options=JSONObject().put("autoFail",fail && deadline.isNotBlank())
    if(alarms.isNotEmpty()) options.put("alarms",JSONArray(alarms))
    // Keep the zone of an existing schedule, or its calendar days would shift.
    if(unit!="") options.put("repeat",true).put("unit",unit).put("every",every.toInt()).put("schedule",schedule)
        .put("zone",cfg.value("zone").ifBlank { zone.takeUnless { it.startsWith("GMT") } ?: "UTC" })
    val args=JSONObject().put("visibility",visibility).put("giver",giver)
        .put("recipient",target.ifBlank{null}).put("role",if(visibility=="role")role else null)
        .put("deadline",deadline.ifBlank{null}).put("config",options)
    // Reminders that no longer fit before the deadline are not saved.
    val left=aside.map { it.value("id") }.toSet()
    val notes=JSONObject(messages.toString()).apply { left.forEach { remove(it) } }
    val clear=JSONObject().put("title",title.trim()).put("reminderText",notes)
    clear.putDescription(description.snapshot())
    // Older quests share one sound between all custom reminders.
    val shared=old.optJSONObject("audio")
    val sounds=JSONObject(soundsByRule.toString())
    left.forEach { sounds.remove(it) }
    val custom=alarms.filter { it.value("sound")=="custom" }.map { it.value("id") }
    clear.put("audio",if(custom.any { it.isBlank() }) shared
        else custom.firstOrNull()?.let { sounds.optJSONObject(it) ?: shared })
    for(id in custom) if(id.isNotBlank() && !sounds.has(id)) sounds.put(id,shared)
    clear.put("sounds",sounds)
    return EntryCommand(args,clear)
}
