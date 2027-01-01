package app.questhold

import androidx.compose.runtime.*
import org.json.JSONObject

internal data class DraftKey(val person:String,val hold:String)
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
    // Names typed on the board before their form opens.
    private val names=mutableStateMapOf<DraftKey,String>()
    fun name(key:DraftKey)=names[key].orEmpty()
    fun name(key:DraftKey,text:String){if(text.isEmpty())names.remove(key) else names[key]=text}
    fun kept(person:String,hold:String)=kept.filter { it.key.person==person && it.key.hold==hold }
    fun keep(draft:EntryDraft) {
        if(drafts[draft.key]!==draft || draft.submitting)return
        kept.add(0,KeptDraft(draft.store().put("kept",java.util.UUID.randomUUID().toString())))
        close(draft)
    }
    fun resume(item:KeptDraft,edits:List<SavedEdit>) {
        if(item.key in drafts || !kept.remove(item))return
        open(EntryDraft(item.key,null,edits.find { it.job==item.job },item.content).apply { resumed() })
    }
    fun discard(item:KeptDraft){kept.remove(item)}
    // Changes to quests that are gone or no longer mine cannot be saved. Returns whether any were dropped.
    fun limit(person:String,hold:String,editable:Set<String>)=
        kept.removeAll { it.key.person==person && it.key.hold==hold && it.entry.isNotBlank() && it.entry.substringBefore('@') !in editable }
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
            if(key !in drafts) open(EntryDraft(key,null,edits.find { it.job==item.value("job") },item))
        }
    }
    fun retain(groups:JSONObject) {
        val me=groups.value("me")
        val ids=groups.rows("holds").map { it.value("id") }.toSet()
        drafts.keys.filter { it.person!=me || it.hold !in ids }.forEach { drafts.remove(it) }
        kept.removeAll { it.key.person!=me || it.key.hold !in ids }
        names.keys.filter { it.person!=me || it.hold !in ids }.forEach { names.remove(it) }
    }
}
