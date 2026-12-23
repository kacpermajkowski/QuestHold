package app.questhold

import org.json.JSONArray
import org.json.JSONObject

internal data class Outgoing(val job:String,val hold:String,val role:String,val edit:Boolean,val failed:Boolean)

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
                it.value("command")=="edit",key=="failedChat")
        }
    }

    fun edits()=store.rows("edits").map {
        SavedEdit(it.getString("job"),it.getString("h"),it.getString("kind"),it.value("entry"),
            it.getJSONObject("args").toString(),it.getJSONObject("clear").toString(),it.optBoolean("failed"),it.value("reason"))
    }

    fun keep(item:JSONObject,copy:JSONObject) {
        val saved=JSONObject(copy.toString()).put("job",item.getString("job")).put("h",item.getString("h"))
        store.put("edits",(store.optJSONArray("edits") ?: JSONArray()).put(saved))
    }

    fun forget(job:String)=dropEdits { it.value("job")==job }>0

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
        store.put("failedChat",(store.optJSONArray("failedChat") ?: JSONArray()).put(item))
        return true
    }

    fun resolve(job:String,retry:Boolean) {
        val failures=store.optJSONArray("failedChat") ?: return
        val index=(0 until failures.length()).firstOrNull { failures.getJSONObject(it).value("job")==job } ?: return
        val item=failures.remove(index)
        if(retry) store.put("pendingOps",(store.optJSONArray("pendingOps") ?: JSONArray()).put(item))
    }

    fun retain(holds:Set<String>):Int {
        store.optJSONArray("failedChat")?.let { failures ->
            for(i in failures.length()-1 downTo 0)
                if(failures.getJSONObject(i).value("h") !in holds) failures.remove(i)
        }
        return dropEdits { it.optBoolean("failed") && it.value("h") !in holds }
    }
}
