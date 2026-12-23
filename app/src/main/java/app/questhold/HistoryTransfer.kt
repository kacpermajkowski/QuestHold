package app.questhold

import org.json.JSONArray
import org.json.JSONObject

// State lives only while the app process is alive. The server skips completed
// envelopes on restart. A failed packet cannot block the rest of the history.
internal class HistoryTransfer {
    private var epoch=""
    private var cursor:ChatCursor?=null
    private var messagesDone=false
    private var completedAt:Long?=null

    fun due(directory:JSONObject):Boolean {
        val completed=completedAt ?: return true
        return epoch!=directory.value("epoch") || System.nanoTime()-completed>=3_600_000_000_000L
    }

    fun step(channel:Channel,directory:JSONObject):Boolean {
        if(!due(directory)) return false
        val current=directory.getString("epoch")
        if(epoch!=current) { epoch=current;cursor=null;messagesDone=false }
        completedAt=null
        if(messagesDone) return shareRevisions(channel,directory)
        val args=JSONObject().put("epoch",epoch)
        cursor?.let { args.put("after",it.sent).put("afterId",it.id) }
        val rows=channel.rpc("history","pending",args).rows("items")
        val devices=directory.rows("devices").associateBy { it.getString("id") }
        val batch=JSONArray()
        var revisit=false
        for(row in rows) {
            val ids=row.strings("targets")
            val targets=ids.mapNotNull { devices[it] }
            if(targets.isEmpty()) continue
            val sig=row.getString("signature")
            val packets=runCatching {
                val key=channel.crypto.historyKey(channel.h,row)
                try { channel.crypto.wrap(targets,key,sig) } finally { key.fill(0) }
            }.getOrNull() ?: continue
            batch.put(JSONObject().put("id",row.getString("id")).put("signature",sig).put("packets",packets))
            if(ids.size>=32) revisit=true
        }
        if(batch.length()>0)
            channel.rpc("history","share",JSONObject().put("epoch",epoch).put("items",batch))
        if(revisit) return true
        if(rows.size==12) {
            cursor=ChatCursor(rows.last())
            return true
        }
        cursor=null
        messagesDone=true
        return shareRevisions(channel,directory)
    }

    // Retired quest revisions that a newly authorized device cannot open yet.
    private fun shareRevisions(channel:Channel,directory:JSONObject):Boolean {
        val args=JSONObject().put("paged",true).put("pending",true).put("size",8)
        cursor?.let { args.put("before",it.sent).put("beforeId",it.id) }
        val page=channel.rpc("events","list",args)
        val devices=directory.rows("devices").associateBy { it.getString("id") }
        for(row in page.rows("history")) {
            val targets=row.strings("missing").mapNotNull { devices[it] }
            if(targets.isEmpty()) continue
            val data=row.getJSONObject("data")
            val sig=data.getString("signature")
            val packets=runCatching {
                val key=channel.crypto.historyKey(channel.h,data)
                try { channel.crypto.wrap(targets,key,sig) } finally { key.fill(0) }
            }.getOrNull() ?: continue
            channel.rpc("events","share",JSONObject().put("id",row.getString("revision")).put("signature",sig).put("packets",packets))
        }
        if(page.optBoolean("more")) {
            val next=page.getJSONObject("cursor")
            cursor=ChatCursor(next.getString("before"),next.getString("beforeId"))
            return true
        }
        cursor=null
        messagesDone=false
        completedAt=System.nanoTime()
        return false
    }
}
