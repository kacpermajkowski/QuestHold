package app.questhold

import androidx.compose.runtime.*
import org.json.JSONObject

internal data class DraftKey(val person:String,val hold:String,val kind:String)
internal enum class DraftExit { WAIT, CONFIRM, LEAVE }

internal class EntryDrafts {
    private val drafts=mutableStateMapOf<DraftKey,EntryDraft>()
    // The form opened last in each Hold. Another one waits until it closes.
    private val front=mutableStateMapOf<String,DraftKey>()
    operator fun get(key:DraftKey)=drafts[key]
    fun open(draft:EntryDraft){drafts[draft.key]=draft;front[draft.key.hold]=draft.key}
    // A form being sent is out of the way. It returns if the server refuses.
    fun current(person:String,hold:String):EntryDraft? {
        val open=drafts.values.filter { it.key.person==person && it.key.hold==hold && !it.submitting }
        return open.find { it.key==front[hold] } ?: open.minByOrNull { it.key.kind }
    }
    // Turns a new entry into another kind. The name and an allowed person move along, and the rest returns when switching back.
    fun change(draft:EntryDraft,kind:String,canNotify:Boolean,keepsTarget:Boolean) {
        val key=draft.key.copy(kind=kind)
        if(draft.entryId.isNotBlank() || draft.saved!=null || key in drafts)return
        val next=draft.parked[kind] ?: EntryDraft(key,null,canNotify)
        next.parked=draft.parked-kind+(draft.key.kind to draft)
        draft.parked=emptyMap()
        fun move(to:EntryDraft) {
            to.title=draft.title
            if(keepsTarget && draft.target.isNotBlank())to.target=draft.target
        }
        // A person chosen by a tap on the board is no unsaved change.
        if(draft.dirty() || next.dirty())move(next) else next.preset { move(this) }
        close(draft)
        open(next)
    }
    fun close(draft:EntryDraft){if(drafts[draft.key]===draft)drafts.remove(draft.key)}
    fun unsaved()=drafts.values.filter { it.dirty() }.map { it.store() }
    fun restore(items:List<JSONObject>,edits:List<SavedEdit>) {
        for(item in items) if(item.value("kind")!="chat") {
            val key=DraftKey(item.value("person"),item.value("h"),item.value("kind"))
            if(key !in drafts) open(EntryDraft(key,null,true,edits.find { it.job==item.value("job") },item))
        }
    }
    fun retain(groups:JSONObject) {
        val me=groups.value("me")
        val ids=groups.rows("holds").map { it.value("id") }.toSet()
        drafts.keys.filter { it.person!=me || it.hold !in ids }.forEach { drafts.remove(it) }
    }
}

// Survives configuration changes in the account ViewModel. No payloads, file keys
// or draft text go into the saved activity bundle or unprotected preferences.
// A saved edit supplies the content, while the current entry supplies the revision it will replace.
// A stored draft returns after the system closed the app. The form still checks access and the revision.
internal class EntryDraft(val key:DraftKey,current:Entry?,canNotify:Boolean,val saved:SavedEdit?=null,stored:JSONObject?=null) {
    private val args=saved?.let { JSONObject(it.args) }
    val entryId=stored?.value("entry") ?: saved?.entry ?: current?.id.orEmpty()
    val original=if(stored!=null) stored.value("original").ifEmpty { null } else current?.row?.optJSONObject("data")?.value("signature")
    // The same new entry as the other kinds, kept while its form is open.
    var parked=emptyMap<String,EntryDraft>()
    var submitting by mutableStateOf(false)
    var failure by mutableStateOf<Exception?>(null)
    var focusTitle by mutableStateOf(current==null && saved==null && stored==null)
    val cfg=stored?.optJSONObject("cfg") ?: args?.optJSONObject("config") ?: current?.cfg ?: JSONObject()
    val old=stored?.optJSONObject("old") ?: saved?.let { JSONObject(it.clear) } ?: current?.clear ?: JSONObject()
    var alarms by mutableStateOf(cfg.rows("alarms"))
    var messages by mutableStateOf(JSONObject(old.optJSONObject("reminderText")?.toString() ?: "{}"))
    var reminderText by mutableStateOf("")
    var audio by mutableStateOf(old.optJSONObject("audio"))
    val soundsByRule=JSONObject(old.optJSONObject("sounds")?.toString() ?: "{}")
    val audioUpload=UploadSlot()
    var uploadingAudio by audioUpload::busy
    var alarmPanel by mutableStateOf(false)
    var typ by mutableStateOf(if(canNotify)"cycle" else "lasting")
    var mins by mutableStateOf("15")
    var sound by mutableStateOf("default")
    var loop by mutableStateOf(false)
    var only by mutableStateOf(false)
    var title by mutableStateOf(old.value("title"))
    var desc by mutableStateOf(old.value("desc"))
    val description=DescriptionDraft(old)
    var giver by mutableStateOf(args?.value("giver") ?: current?.giver ?: key.person)
    var target by mutableStateOf(args?.value("recipient") ?: current?.recipient.orEmpty())
    var visibility by mutableStateOf(args?.value("visibility") ?: current?.row?.value("visibility") ?: if(key.kind=="quest")"all" else "private")
    var role by mutableStateOf(args?.value("role") ?: current?.row?.value("audience").orEmpty())
    var deadline by mutableStateOf(args?.value("deadline") ?: current?.row?.value("deadline").orEmpty())
    var fail by mutableStateOf(cfg.optBoolean("autoFail"))
    var prize by mutableStateOf(old.value("reward"))
    var penalty by mutableStateOf(old.value("penalty"))
    // Whether the entry already has a reward or penalty. A stored draft knows it from the entry's own settings.
    private val gives=listOf("reward","penalty").associateWith { cfg.optBoolean(it) || key.kind==it && (current!=null || args!=null) }
    // Minutes and days, or ENDLESS. The choice of who starts them is empty in entries from older versions.
    var duration by mutableStateOf(if(cfg.optInt("minutes")>0)cfg.optInt("minutes").toString() else if(gives.getValue("penalty"))ENDLESS else DAY.toString())
    var validity by mutableStateOf(if(cfg.optInt("validDays")>0)cfg.optInt("validDays").toString() else if(gives.getValue("reward"))ENDLESS else "7")
    var rewardDays by mutableStateOf(when {
        cfg.has("rewardDays") -> cfg.optInt("rewardDays").takeIf { it>0 }?.toString() ?: ENDLESS
        gives.getValue("reward") -> ""
        else -> "1"
    })
    var penaltyStart by mutableStateOf(cfg.value("penaltyStart").ifEmpty { if(gives.getValue("penalty"))"" else "now" })
    var rewardStart by mutableStateOf(cfg.value("rewardStart").ifEmpty { if(gives.getValue("reward"))"" else "them" })
    var unit by mutableStateOf(cfg.value("unit"))
    var every by mutableStateOf(cfg.optInt("every",1).toString())
    var schedule by mutableStateOf(cfg.value("schedule").ifEmpty{"fixed"})
    // The open tray of the form. A new form shows what is missing only after the first attempt to save.
    var tray by mutableStateOf("")
    var tried by mutableStateOf(false)

    private fun snapshot()=listOf(title,desc,giver,target,visibility,role,deadline,fail,prize,penalty,duration,validity,rewardDays,rewardStart,penaltyStart,
        unit,every,schedule,description.snapshot(),alarms,reminderText,audio,typ,mins,sound,loop,only)
    init { convertExpiry() }
    // Older versions gave a reward an expiry date. Now it is valid for a number of days.
    private fun convertExpiry() {
        if(key.kind!="reward" || deadline.isEmpty())return
        val minutes=java.time.Duration.between(java.time.Instant.now(),instant(deadline)).toMinutes()
        validity=((minutes+DAY-1)/DAY).coerceIn(1,3650).toString()
        if(rewardStart.isEmpty())rewardStart="them"
        deadline=""
    }
    private var initial=snapshot()
    // Filled in by a tap on a person or column, so leaving needs no question.
    fun preset(change:EntryDraft.()->Unit){change();initial=snapshot()}
    private val texts get()=mapOf("title" to ::title,"desc" to ::desc,"giver" to ::giver,"target" to ::target,"visibility" to ::visibility,
        "role" to ::role,"deadline" to ::deadline,"prize" to ::prize,"penalty" to ::penalty,"duration" to ::duration,
        "validity" to ::validity,"rewardDays" to ::rewardDays,"rewardStart" to ::rewardStart,"penaltyStart" to ::penaltyStart,"unit" to ::unit,"every" to ::every,"schedule" to ::schedule,"reminderText" to ::reminderText,
        "typ" to ::typ,"mins" to ::mins,"sound" to ::sound)
    private val flags get()=mapOf("fail" to ::fail,"loop" to ::loop,"only" to ::only,"alarmPanel" to ::alarmPanel)
    init {
        if(stored!=null) {
            // A draft stored by an older version lacks some fields.
            texts.forEach { (name,field) -> if(stored.has(name)) field.set(stored.value(name)) }
            // An empty length meant no end there.
            if(validity.isEmpty() && !stored.has("rewardStart")) validity=if(key.kind=="reward" || prize.isNotBlank())ENDLESS else "7"
            if(duration.isEmpty() && !stored.has("penaltyStart")) duration=if(key.kind=="penalty" || penalty.isNotBlank())ENDLESS else DAY.toString()
            convertExpiry()
            flags.forEach { (name,field) -> field.set(stored.optBoolean(name)) }
            alarms=stored.rows("alarms")
            messages=stored.getJSONObject("messages")
            audio=stored.optJSONObject("audio")
            val sounds=stored.getJSONObject("sounds")
            soundsByRule.keys().asSequence().toList().forEach { soundsByRule.remove(it) }
            sounds.keys().forEach { soundsByRule.put(it,sounds.get(it)) }
            description.items.clear()
            description.items.addAll(stored.getJSONObject("description").description())
        }
    }
    fun store():JSONObject {
        val result=JSONObject().put("h",key.hold).put("person",key.person).put("kind",key.kind).put("entry",entryId)
            .put("original",original).put("job",saved?.job).put("cfg",cfg).put("old",old).put("alarms",org.json.JSONArray(alarms))
            .put("messages",messages).put("audio",audio).put("sounds",soundsByRule)
            .put("description",JSONObject().apply { putDescription(description.snapshot()) })
        texts.forEach { (name,field) -> result.put(name,field.get()) }
        flags.forEach { (name,field) -> result.put(name,field.get()) }
        return JSONObject(result.toString())
    }
    fun dirty()=description.uploading || uploadingAudio || initial!=snapshot()
    fun exitAction()=when {
        submitting -> DraftExit.WAIT
        dirty() || parked.values.any { it.dirty() } -> DraftExit.CONFIRM
        else -> DraftExit.LEAVE
    }
    // Only the giver edits a quest, not even the Keeper.
    fun readable(entry:Entry?,me:String):Boolean =
        me==key.person && (entryId.isBlank() || entry!=null && entry.id==entryId && entry.clear!=null && entry.giver==me)
    fun stale(entry:Entry?):Boolean = entryId.isNotBlank() && (entry==null || entry.id!=entryId ||
        entry.closed || entry.row.optJSONObject("data")?.value("signature")!=original)
}

internal enum class EntryField { TITLE, DESCRIPTION, GIVER, QUESTEE, VISIBILITY, DEADLINE, REWARD, PENALTY, REPEAT, REMINDERS }

// Lists what saving this draft would change in the latest revision, including fields the author never touched.
internal fun EntryDraft.differences(latest:EntryDraft):List<EntryField> {
    fun time(s:String)=if(s.isBlank())null else java.time.OffsetDateTime.parse(s).toInstant()
    fun EntryDraft.bubbles()=description.snapshot().map { it.text to it.file?.value("id") }
    // The server adds the start time of each reminder.
    fun EntryDraft.reminders()=alarms.map { rule ->
        rule.keys().asSequence().filter { it!="started" }.associateWith { rule.get(it).toString() } to messages.value(rule.value("id"))
    }
    fun EntryDraft.repeats()=if(unit.isBlank())null else Triple(unit,every,schedule)
    return EntryField.values().filter {
        when(it) {
            EntryField.TITLE -> title.trim()!=latest.title.trim()
            EntryField.DESCRIPTION -> bubbles()!=latest.bubbles()
            EntryField.GIVER -> giver!=latest.giver
            EntryField.QUESTEE -> target!=latest.target
            EntryField.VISIBILITY -> visibility!=latest.visibility || visibility=="role" && role!=latest.role
            EntryField.DEADLINE -> time(deadline)!=time(latest.deadline) || deadline.isNotBlank() && fail!=latest.fail
            EntryField.REWARD -> prize!=latest.prize || prize.isNotBlank() && (validity!=latest.validity || rewardDays!=latest.rewardDays || rewardStart!=latest.rewardStart)
            EntryField.PENALTY -> penalty!=latest.penalty || penalty.isNotBlank() && (duration!=latest.duration || penaltyStart!=latest.penaltyStart)
            EntryField.REPEAT -> repeats()!=latest.repeats()
            EntryField.REMINDERS -> reminders()!=latest.reminders()
        }
    }
}
