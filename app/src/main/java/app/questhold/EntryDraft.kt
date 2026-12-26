package app.questhold

import androidx.compose.runtime.*
import org.json.JSONObject

internal data class DraftKey(val person:String,val hold:String)
internal enum class DraftExit { WAIT, CONFIRM, KEEP, LEAVE }
// A form put away for later. Its content stays as stored until it is opened again.
internal class KeptDraft(val content:JSONObject) {
    val id=content.value("kept")
    val key=DraftKey(content.value("person"),content.value("h"))
    val entry=content.value("entry")
    val job=content.value("job")
    val title=content.value("title").trim()
}

internal class EntryDrafts {
    private val drafts=mutableStateMapOf<DraftKey,EntryDraft>()
    // The form opened last in each Hold. Another one waits until it closes.
    private val front=mutableStateMapOf<String,DraftKey>()
    private val kept=mutableStateListOf<KeptDraft>()
    operator fun get(key:DraftKey)=drafts[key]
    fun kept(person:String,hold:String)=kept.filter { it.key.person==person && it.key.hold==hold }
    fun keep(draft:EntryDraft) {
        if(drafts[draft.key]!==draft || draft.submitting)return
        kept.add(0,KeptDraft(draft.store().put("kept",java.util.UUID.randomUUID().toString())))
        close(draft)
    }
    fun resume(item:KeptDraft,edits:List<SavedEdit>) {
        if(item.key in drafts || !kept.remove(item))return
        open(EntryDraft(item.key,null,true,edits.find { it.job==item.job },item.content).apply { resumed() })
    }
    fun discard(item:KeptDraft){kept.remove(item)}
    // Changes to quests that are gone or no longer mine cannot be saved. Returns whether any were dropped.
    fun limit(person:String,hold:String,editable:Set<String>)=
        kept.removeAll { it.key.person==person && it.key.hold==hold && it.entry.isNotBlank() && it.entry !in editable }
    fun open(draft:EntryDraft){drafts[draft.key]=draft;front[draft.key.hold]=draft.key}
    // A form being sent is out of the way. It returns if the server refuses.
    fun current(person:String,hold:String):EntryDraft? {
        val open=drafts.values.filter { it.key.person==person && it.key.hold==hold && !it.submitting }
        return open.find { it.key==front[hold] } ?: open.firstOrNull()
    }
    fun close(draft:EntryDraft){if(drafts[draft.key]===draft)drafts.remove(draft.key)}
    fun unsaved()=drafts.values.filter { it.dirty() }.map { it.store() }+kept.map { it.content }
    fun restore(items:List<JSONObject>,edits:List<SavedEdit>) {
        for(item in items) if(item.value("kind")=="quest") {
            if(item.value("kept").isNotEmpty()) {
                if(kept.none { it.id==item.value("kept") })kept.add(KeptDraft(item))
                continue
            }
            val key=DraftKey(item.value("person"),item.value("h"))
            if(key !in drafts) open(EntryDraft(key,null,true,edits.find { it.job==item.value("job") },item))
        }
    }
    fun retain(groups:JSONObject) {
        val me=groups.value("me")
        val ids=groups.rows("holds").map { it.value("id") }.toSet()
        drafts.keys.filter { it.person!=me || it.hold !in ids }.forEach { drafts.remove(it) }
        kept.removeAll { it.key.person!=me || it.key.hold !in ids }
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
    // Reminders that would come too early for the chosen deadline. They return when it moves back.
    var aside by mutableStateOf(emptyList<JSONObject>())
    var typ by mutableStateOf(if(canNotify)"cycle" else "lasting")
    var mins by mutableStateOf("15")
    var sound by mutableStateOf("default")
    var loop by mutableStateOf(false)
    var only by mutableStateOf(false)
    var title by mutableStateOf(old.value("title"))
    val description=DescriptionDraft(old)
    var giver by mutableStateOf(args?.value("giver") ?: current?.giver ?: key.person)
    var target by mutableStateOf(args?.value("recipient") ?: current?.recipient.orEmpty())
    var visibility by mutableStateOf(args?.value("visibility") ?: current?.row?.value("visibility") ?: "all")
    var role by mutableStateOf(args?.value("role") ?: current?.row?.value("audience").orEmpty())
    var deadline by mutableStateOf(args?.value("deadline") ?: current?.row?.value("deadline").orEmpty())
    // Until the hour is chosen it follows the day. The wanted time and day of the month survive days they do not fit.
    var timeSet=deadline.isNotBlank()
    var minuteSet=timeSet
    var wantedTime:java.time.LocalTime?=null
    var wantedDay=0
    var wantedMinute:Int?=null
    var wantedEvery=0
    var fail by mutableStateOf(cfg.optBoolean("autoFail"))
    var unit by mutableStateOf(cfg.value("unit"))
    var every by mutableStateOf(cfg.optInt("every",1).toString())
    var schedule by mutableStateOf(cfg.value("schedule").ifEmpty{"fixed"})
    // The open tray of the form. A new form shows what is missing only after the first attempt to save.
    var tray by mutableStateOf("")
    var tried by mutableStateOf(false)
    // A new quest asks who does it until someone or Everyone is chosen.
    var picked by mutableStateOf(current!=null || saved!=null || stored!=null)
    var remindView by mutableStateOf(RemindView.LIST)
    var remindBack by mutableStateOf(false)
    // The reminder being edited, or null for a new one.
    var reminding by mutableStateOf<JSONObject?>(null)

    private fun snapshot()=listOf(title,giver,target,visibility,role,deadline,fail,unit,every,schedule,description.snapshot(),alarms,reminderText,audio,typ,mins,sound,loop,only)
    private var initial=snapshot()
    // Filled in by a tap on a person or column, so leaving needs no question.
    fun preset(change:EntryDraft.()->Unit){change();initial=snapshot()}
    // What a kept draft held when it was opened again. Leaving it untouched needs no question either.
    private var before:List<Any?>?=null
    fun resumed(){before=snapshot()}
    private val texts get()=mapOf("title" to ::title,"giver" to ::giver,"target" to ::target,"visibility" to ::visibility,
        "role" to ::role,"deadline" to ::deadline,"unit" to ::unit,"every" to ::every,"schedule" to ::schedule,"reminderText" to ::reminderText,
        "typ" to ::typ,"mins" to ::mins,"sound" to ::sound)
    private val flags get()=mapOf("fail" to ::fail,"loop" to ::loop,"only" to ::only)
    init {
        if(stored!=null) {
            texts.forEach { (name,field) -> field.set(stored.value(name)) }
            flags.forEach { (name,field) -> field.set(stored.optBoolean(name)) }
            alarms=stored.rows("alarms")
            aside=stored.rows("aside")
            timeSet=deadline.isNotBlank()
            minuteSet=timeSet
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
        val result=JSONObject().put("h",key.hold).put("person",key.person).put("kind","quest").put("entry",entryId)
            .put("original",original).put("job",saved?.job).put("cfg",cfg).put("old",old).put("alarms",org.json.JSONArray(alarms)).put("aside",org.json.JSONArray(aside))
            .put("messages",messages).put("audio",audio).put("sounds",soundsByRule)
            .put("description",JSONObject().apply { putDescription(description.snapshot()) })
        texts.forEach { (name,field) -> result.put(name,field.get()) }
        flags.forEach { (name,field) -> result.put(name,field.get()) }
        return JSONObject(result.toString())
    }
    fun dirty()=description.uploading || uploadingAudio || initial!=snapshot()
    fun exitAction()=when {
        submitting -> DraftExit.WAIT
        !description.uploading && !uploadingAudio && before==snapshot() -> DraftExit.KEEP
        dirty() -> DraftExit.CONFIRM
        else -> DraftExit.LEAVE
    }
    // Only the giver edits a quest, not even the Keeper.
    fun readable(entry:Entry?,me:String):Boolean =
        me==key.person && (entryId.isBlank() || entry!=null && entry.id==entryId && entry.clear!=null && entry.giver==me)
    fun stale(entry:Entry?):Boolean = entryId.isNotBlank() && (entry==null || entry.id!=entryId ||
        entry.closed || entry.row.optJSONObject("data")?.value("signature")!=original)
}

internal enum class EntryField { TITLE, DESCRIPTION, GIVER, QUESTEE, VISIBILITY, DEADLINE, REPEAT, REMINDERS }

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
            EntryField.REPEAT -> repeats()!=latest.repeats()
            EntryField.REMINDERS -> reminders()!=latest.reminders()
        }
    }
}
