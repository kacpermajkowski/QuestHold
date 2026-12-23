package app.questhold

import androidx.compose.runtime.*
import org.json.JSONObject

internal data class DraftKey(val person:String,val hold:String,val kind:String)
internal enum class DraftExit { WAIT, CONFIRM, LEAVE }

internal class EntryDrafts {
    private val drafts=mutableStateMapOf<DraftKey,EntryDraft>()
    operator fun get(key:DraftKey)=drafts[key]
    fun open(draft:EntryDraft){drafts[draft.key]=draft}
    fun close(draft:EntryDraft){if(drafts[draft.key]===draft)drafts.remove(draft.key)}
    fun retain(groups:JSONObject) {
        val me=groups.value("me")
        val ids=groups.rows("holds").map { it.value("id") }.toSet()
        drafts.keys.filter { it.person!=me || it.hold !in ids }.forEach { drafts.remove(it) }
    }
}

// Survives configuration changes in the account ViewModel. No payloads, file keys
// or draft text go into the saved activity bundle or unprotected preferences.
internal class EntryDraft(val key:DraftKey,current:Entry?,canNotify:Boolean) {
    val entryId=current?.id.orEmpty()
    val original=current?.row?.optJSONObject("data")?.value("signature")
    var submitting by mutableStateOf(false)
    var failed by mutableStateOf(false)
    var focusTitle=current==null
    val cfg=current?.cfg ?: JSONObject()
    val old=current?.clear ?: JSONObject()
    var alarms by mutableStateOf(cfg.rows("alarms"))
    var messages by mutableStateOf(JSONObject(old.optJSONObject("reminderText")?.toString() ?: "{}"))
    var reminderText by mutableStateOf("")
    var audio by mutableStateOf(old.optJSONObject("audio"))
    val soundsByRule=JSONObject(old.optJSONObject("sounds")?.toString() ?: "{}")
    var uploadingAudio by mutableStateOf(false)
    var alarmPanel by mutableStateOf(false)
    var typ by mutableStateOf(if(canNotify)"cycle" else "lasting")
    var mins by mutableStateOf("15")
    var sound by mutableStateOf("default")
    var loop by mutableStateOf(false)
    var only by mutableStateOf(false)
    var title by mutableStateOf(old.value("title"))
    var desc by mutableStateOf(old.value("desc"))
    val description=DescriptionDraft(old)
    var giver by mutableStateOf(current?.giver ?: key.person)
    var target by mutableStateOf(current?.recipient.orEmpty())
    var visibility by mutableStateOf(current?.row?.value("visibility") ?: if(key.kind=="quest")"all" else "private")
    var role by mutableStateOf(current?.row?.value("audience").orEmpty())
    var deadline by mutableStateOf(current?.row?.value("deadline").orEmpty())
    var fail by mutableStateOf(cfg.optBoolean("autoFail"))
    var prize by mutableStateOf(old.value("reward"))
    var penalty by mutableStateOf(old.value("penalty"))
    var duration by mutableStateOf(cfg.value("minutes"))
    var validity by mutableStateOf(cfg.value("validDays"))
    var unit by mutableStateOf(cfg.value("unit"))
    var every by mutableStateOf(cfg.value("every").ifEmpty{"1"})
    var schedule by mutableStateOf(cfg.value("schedule").ifEmpty{"fixed"})
    var more by mutableStateOf(current!=null)

    private fun snapshot()=listOf(title,desc,giver,target,visibility,role,deadline,fail,prize,penalty,duration,validity,
        unit,every,schedule,description.snapshot(),alarms,reminderText,audio,typ,mins,sound,loop,only)
    private val initial=snapshot()
    fun dirty()=description.uploading || uploadingAudio || initial!=snapshot()
    fun exitAction()=when {
        submitting -> DraftExit.WAIT
        dirty() -> DraftExit.CONFIRM
        else -> DraftExit.LEAVE
    }
    fun readable(entry:Entry?,me:String,keeper:Boolean):Boolean =
        me==key.person && (entryId.isBlank() || entry!=null && entry.id==entryId && entry.clear!=null && (keeper || entry.giver==me))
    fun stale(entry:Entry?):Boolean = entryId.isNotBlank() && (entry==null || entry.id!=entryId ||
        entry.closed || entry.row.optJSONObject("data")?.value("signature")!=original)
}
