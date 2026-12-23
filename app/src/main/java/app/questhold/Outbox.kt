package app.questhold

import org.json.JSONArray
import org.json.JSONObject

internal data class Outgoing(val job:String,val hold:String,val role:String,val edit:Boolean,val failed:Boolean,
                             val reason:String="",val note:String="") {
    val content get()=if(note.isEmpty()) null else JSONObject(note)
}

// A queued change the server did not accept.
internal data class Rejection(val hold:String,val kind:String,val command:String,val reason:String,val title:String)

// Content of a queued or rejected quest, reward or penalty. It stays in the encrypted vault, apart
// from the queued command, so plaintext never reaches the server.
internal data class SavedEdit(val job:String,val hold:String,val kind:String,val entry:String,
                              val args:String,val clear:String,val failed:Boolean,val reason:String) {
    val title get()=JSONObject(clear).value("title")
    val conflict get()=reason=="quest changed"
}

internal class Outbox(private val store:JSONObject) {
    private fun JSONObject.message()=value("kind")=="chat" && value("command") in setOf("send","edit")

    fun items()=listOf("failedChat","pendingOps").flatMap { key ->
        store.rows(key).filter { it.message() }.map {
            Outgoing(it.getString("job"),it.getString("h"),it.getJSONObject("data").value("role"),
                it.value("command")=="edit",key=="failedChat",it.value("reason"),note(it.getString("job"))?.toString().orEmpty())
        }
    }

    fun edits()=store.rows("edits").map {
        SavedEdit(it.getString("job"),it.getString("h"),it.getString("kind"),it.value("entry"),
            it.getJSONObject("args").toString(),it.getJSONObject("clear").toString(),it.optBoolean("failed"),it.value("reason"))
    }

    // Readable copies of queued messages and entry titles. Like edits, they stay apart from the command.
    fun note(job:String)=store.optJSONObject("notes")?.optJSONObject(job)

    fun waitingEntries()=store.rows("pendingOps").filter { it.value("kind")=="game" }
        .associate { it.getJSONObject("data").value("id") to it.value("command") }

    // Queued changes to entries and messages. After a restart, the app shows their results again.
    fun changes():List<LocalChange> {
        val edits by lazy { store.rows("edits").associateBy { it.getString("job") } }
        return store.rows("pendingOps").filter { it.value("kind") in setOf("game","chat") }.map {
            val job=it.getString("job")
            val data=it.getJSONObject("data")
            LocalChange(it.getString("h"),it.value("kind"),it.value("command"),data.value("id"),data,
                edits[job]?.optJSONObject("clear") ?: note(job),note(job)?.value("title").orEmpty(),job)
        }
    }

    fun rejections()=store.rows("rejections").map {
        Rejection(it.value("h"),it.value("kind"),it.value("command"),it.value("reason"),it.value("title"))
    }

    fun report(h:String,kind:String,command:String,reason:String,title:String="") {
        val all=store.rows("rejections")+JSONObject().put("h",h).put("kind",kind).put("command",command).put("reason",reason).put("title",title)
        store.put("rejections",JSONArray(all.takeLast(50)))
    }

    fun keep(item:JSONObject,copy:JSONObject) {
        if(!copy.has("clear")) {
            val notes=store.optJSONObject("notes") ?: JSONObject().also { store.put("notes",it) }
            notes.put(item.getString("job"),JSONObject(copy.toString()).put("h",item.getString("h")))
            return
        }
        val saved=JSONObject(copy.toString()).put("job",item.getString("job")).put("h",item.getString("h"))
        store.put("edits",(store.optJSONArray("edits") ?: JSONArray()).put(saved))
    }

    fun forget(job:String):Boolean {
        val noted=store.optJSONObject("notes")?.remove(job)!=null
        return dropEdits { it.value("job")==job }>0 || noted
    }

    private fun dropEdits(match:(JSONObject)->Boolean):Int {
        val saved=store.optJSONArray("edits") ?: return 0
        var dropped=0
        for(i in saved.length()-1 downTo 0) if(match(saved.getJSONObject(i))) {
            saved.remove(i)
            dropped++
        }
        return dropped
    }

    // A rejected edit repeats the quest's content. Drop it once this person can no longer edit the quest.
    fun retainEditable(h:String,editable:Set<String>)=dropEdits {
        it.optBoolean("failed") && it.value("h")==h && it.value("entry").isNotBlank() && it.value("entry") !in editable
    }

    fun reject(item:JSONObject,reason:String=""):Boolean {
        if(!item.message()) {
            val saved=store.rows("edits").find { it.value("job")==item.value("job") } ?: return false
            saved.put("failed",true).put("reason",reason)
            return true
        }
        store.put("failedChat",(store.optJSONArray("failedChat") ?: JSONArray()).put(item.put("reason",reason)))
        return true
    }

    fun resolve(job:String,retry:Boolean) {
        val failures=store.optJSONArray("failedChat") ?: return
        val index=(0 until failures.length()).firstOrNull { failures.getJSONObject(it).value("job")==job } ?: return
        val item=failures.remove(index) as JSONObject
        item.remove("reason")
        if(!retry) forget(job)
        else store.put("pendingOps",(store.optJSONArray("pendingOps") ?: JSONArray()).put(item))
    }

    fun retain(holds:Set<String>):Int {
        store.optJSONArray("failedChat")?.let { failures ->
            for(i in failures.length()-1 downTo 0)
                if(failures.getJSONObject(i).value("h") !in holds) failures.remove(i)
        }
        store.optJSONObject("notes")?.let { notes ->
            notes.keys().asSequence().filter { notes.getJSONObject(it).value("h") !in holds }.toList().forEach { notes.remove(it) }
        }
        store.rows("rejections").filter { it.value("h") !in holds }.forEach { it.remove("title") }
        return dropEdits { it.optBoolean("failed") && it.value("h") !in holds }
    }
}
