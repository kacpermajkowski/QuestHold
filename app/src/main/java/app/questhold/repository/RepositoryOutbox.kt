package app.questhold

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.UUID

// Sends durable commands in order and leaves them queued when a request cannot reach the server.
internal class RepositoryOutbox(
    private val local: JSONObject,
    private val save: () -> Unit,
    private val authenticate: () -> Unit,
    private val call: (String, String, JSONObject) -> JSONObject,
    private val seal: (JSONObject) -> Unit,
    private val outdated: () -> Boolean,
) {
    val queued get() = local.optJSONArray("pendingOps")?.length() ?: 0

    fun submit(hold: String, kind: String, op: String, args: JSONObject, copy: JSONObject?): JSONObject {
        val job=UUID.randomUUID().toString()
        val item=JSONObject().put("job",job).put("kind",kind).put("h",hold).put("command",op).put("data",args)
        // A revised submission replaces the rejected edit once it is committed or safely queued.
        val replaced=copy?.remove("replaces") as? String
        try {
            flush()
            val result=call("sync","commit",item).put("job",job)
            if(replaced!=null && Outbox(local).forget(replaced)) save()
            return result
        } catch(e:IOException) {
            // A newer server may not understand work prepared by this version.
            if(outdated()) throw UpdateRequired()
            if(copy!=null) Outbox(local).keep(item,copy)
            if(replaced!=null) Outbox(local).forget(replaced)
            enqueue(item)
            return JSONObject().put("queued",true).put("job",job)
        }
    }

    fun enqueue(item:JSONObject) {
        val queue=local.optJSONArray("pendingOps") ?: JSONArray()
        // Callers can reuse their input objects while this command waits for a connection.
        local.put("pendingOps",queue.put(JSONObject(item.toString())))
        save()
    }
    fun queueReceipts(h:String,args:JSONObject) {
        val pending=local.optJSONObject("receipts") ?: JSONObject()
        val batch=pending.optJSONObject(h) ?: JSONObject().put("h",h)
            .put("states",JSONObject()).put("versions",JSONObject())
        val states=batch.getJSONObject("states")
        val versions=batch.getJSONObject("versions")
        val before=batch.toString()
        val incoming=args.getJSONObject("states")
        incoming.keys().forEach { id ->
            val signature=args.getJSONObject("versions").getString(id)
            if(versions.value(id)!=signature || states.value(id)!="read") {
                states.put(id,incoming.getString(id))
                versions.put(id,signature)
            }
        }
        if(batch.toString()!=before) {
            local.put("receipts",pending.put(h,batch))
            save()
        }
    }
    fun flush() {
        if(queued==0 && !local.has("receipts")) return
        // A failed sign-in says nothing about the queued work.
        authenticate()
        local.optJSONObject("receipts")?.let { pending ->
            for(h in pending.keys().asSequence().toList()) {
                try { call("chat","receipts",pending.getJSONObject(h)) }
                catch(e:SessionExpired) { throw e }
                catch(_:IllegalStateException) { /* Access was revoked or the Hold was removed. */ }
                pending.remove(h)
                save()
            }
        }
        val queue=local.optJSONArray("pendingOps") ?: return
        var renewed=""
        while(queue.length()>0) {
            val item=queue.getJSONObject(0)
            try {
                // A message kept after a refusal is encrypted only when it is sent again.
                if(item.value("kind")=="chat" && item.value("command") in setOf("send","edit") && !item.getJSONObject("data").has("signature")) seal(item)
                call("sync","commit",item)
                Outbox(local).forget(item.getString("job"))
            } catch(e:SessionExpired) { throw e }
            catch(e:IllegalStateException) {
                val job=item.getString("job")
                val reason=e.message.orEmpty()
                val box=Outbox(local)
                if(reason=="audience changed" && renewed!=job && renew(item)) {
                    renewed=job
                    save()
                    continue
                }
                if(!box.reject(item,reason)) {
                    box.report(item.getString("h"),item.value("kind"),item.value("command"),reason,box.note(job)?.value("title").orEmpty())
                    box.forget(job)
                }
            }
            queue.remove(0)
            save()
        }
    }
    // Someone joined, left or changed devices while the message waited. Encrypt it for the same role again.
    private fun renew(item:JSONObject):Boolean {
        if(item.value("kind")!="chat" || Outbox(local).note(item.getString("job"))==null) return false
        return try { seal(item);true } catch(e:SessionExpired) { throw e } catch(_:IllegalStateException) { false }
    }
}
