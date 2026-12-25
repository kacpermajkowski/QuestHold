package app.questhold

import org.json.JSONArray
import org.json.JSONObject

internal val repeatLimits=mapOf("hour" to 167,"day" to 30,"week" to 53,"month" to 11,"year" to 1)

// Reads the draft once. `allowed` holds everyone this entry may be given to.
internal class EntryCheck(draft:EntryDraft,current:Entry?,me:String,people:Set<String>,roles:Set<String>,
                          allowed:Set<String>,canRemind:Boolean) {
    private val quest=draft.key.kind=="quest"
    private val creator=current?.row?.value("creator") ?: me
    // A personal quest has no reward or penalty.
    val personal=draft.target.isNotEmpty() && draft.target in setOf(me,creator,draft.giver)
    val changed=draft.stale(current)
    val missingGiver=draft.giver !in people
    val missingPerson=draft.target.isEmpty() && (!quest || draft.visibility=="private")
    val missingRole=draft.visibility=="role" && draft.role !in roles
    val invalidTarget=draft.target.isNotEmpty() && draft.target !in allowed
    // A penalty that was already given is not given again, so it needs no person or day. See dropSpentPenalty.
    val missingPenalty=current?.row?.optBoolean("overdue")!=true && !personal && draft.penalty.isNotBlank() && (draft.deadline.isEmpty() || draft.target.isEmpty())
    val invalidReminder=draft.alarms.any {
        it.optBoolean("only") && draft.target.isEmpty() || it.value("type")=="before" && draft.deadline.isEmpty()
    }
    val invalidPeriod=draft.unit!="" && (draft.every.toIntOrNull() ?: 0) !in 1..(repeatLimits[draft.unit] ?: 0)
    val noPerson=draft.target.isEmpty()
    // An empty box must not mean "no end".
    val invalidValidity=(draft.key.kind=="reward" || !personal && draft.prize.isNotBlank()) &&
        draft.validity!=ENDLESS && (draft.validity.toIntOrNull() ?: 0)<1
    val invalidDuration=(draft.key.kind=="penalty" || !personal && draft.penalty.isNotBlank()) &&
        draft.duration!=ENDLESS && (draft.duration.toIntOrNull() ?: 0)<1
    val pendingNote=draft.reminderText.isNotBlank() && canRemind
    val missingReason=draft.key.kind=="penalty" && draft.desc.isBlank()
    val ok=draft.title.isNotBlank() && !draft.uploadingAudio && !draft.description.uploading && !changed && !missingGiver &&
        !missingPerson && !missingRole && !invalidTarget && !missingPenalty && !invalidReminder && !invalidPeriod &&
        !invalidValidity && !invalidDuration && !pendingNote && !missingReason
}

// `args` is readable by the server. `clear` is encrypted on this device.
internal class EntryCommand(val args:JSONObject,val clear:JSONObject)

internal fun EntryDraft.command(personal:Boolean,zone:String):EntryCommand {
    val rewarded=!personal && prize.isNotBlank()
    val punished=!personal && penalty.isNotBlank()
    val options=JSONObject().put("autoFail",fail && deadline.isNotBlank()).put("reward",rewarded).put("penalty",punished)
        .put("minutes",duration.toIntOrNull()?.takeIf { !personal && (key.kind=="penalty" || punished) })
        .put("validDays",validity.toIntOrNull()?.takeIf { key.kind=="reward" || rewarded })
        .put("rewardDays",(rewardDays.toIntOrNull() ?: 0).takeIf { rewardStart=="them" && rewardDays.isNotEmpty() && (key.kind=="reward" || rewarded) })
        .put("rewardStart",rewardStart.takeIf { key.kind=="reward" || rewarded })
        .put("penaltyStart",penaltyStart.takeIf { key.kind=="penalty" || punished })
    if(alarms.isNotEmpty()) options.put("alarms",JSONArray(alarms))
    // Keep the zone of an existing schedule, or its calendar days would shift.
    if(unit!="") options.put("repeat",true).put("unit",unit).put("every",every.toInt()).put("schedule",schedule)
        .put("zone",cfg.value("zone").ifBlank { zone.takeUnless { it.startsWith("GMT") } ?: "UTC" })
    val args=JSONObject().put("kind",key.kind).put("visibility",visibility).put("giver",giver)
        .put("recipient",target.ifBlank{null}).put("role",if(visibility=="role")role else null)
        .put("deadline",deadline.ifBlank{null}).put("config",options)
    // Reminders that no longer fit before the deadline are not saved.
    val left=aside.map { it.value("id") }.toSet()
    val notes=JSONObject(messages.toString()).apply { left.forEach { remove(it) } }
    val clear=JSONObject().put("title",title.trim()).put("desc",desc).put("reward",if(personal) "" else prize)
        .put("penalty",if(personal) "" else penalty).put("audio",audio).put("reminderText",notes)
    if(key.kind=="quest") {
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
    }
    return EntryCommand(args,clear)
}
