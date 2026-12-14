package app.questhold

import org.json.JSONArray
import org.json.JSONObject

internal data class Outgoing(val job:String,val hold:String,val role:String,val edit:Boolean,val failed:Boolean)

internal class Outbox(private val store:JSONObject) {
    private fun JSONObject.message()=value("kind")=="chat" && value("command") in setOf("send","edit")

    fun items()=listOf("failedChat","pendingOps").flatMap { key ->
        store.rows(key).filter { it.message() }.map {
            Outgoing(it.getString("job"),it.getString("h"),it.getJSONObject("data").value("role"),
                it.value("command")=="edit",key=="failedChat")
        }
    }

    fun reject(item:JSONObject):Boolean {
        if(!item.message()) return false
        store.put("failedChat",(store.optJSONArray("failedChat") ?: JSONArray()).put(item))
        return true
    }

    fun resolve(job:String,retry:Boolean) {
        val failures=store.optJSONArray("failedChat") ?: return
        val index=(0 until failures.length()).firstOrNull { failures.getJSONObject(it).value("job")==job } ?: return
        val item=failures.remove(index)
        if(retry) store.put("pendingOps",(store.optJSONArray("pendingOps") ?: JSONArray()).put(item))
    }

    fun retain(holds:Set<String>) {
        store.optJSONArray("failedChat")?.let { failures ->
            for(i in failures.length()-1 downTo 0)
                if(failures.getJSONObject(i).value("h") !in holds) failures.remove(i)
        }
    }
}
