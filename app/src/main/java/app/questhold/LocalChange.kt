package app.questhold

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

// Something the person just did. The app shows its result at once, on top of the last list from the server.
// It goes away with the first list that includes it, or when the server refuses it.
// The arguments and content are copies, because sending changes the originals on another thread.
internal class LocalChange(val hold:String,val kind:String,val command:String,val id:String,args:JSONObject=JSONObject(),
                           content:JSONObject?=null,val title:String="",@Volatile var job:String="",val at:Instant=Instant.now(),
                           // For "restore": the days of the series as they were before the edit it takes back.
                           val before:List<Entry> =emptyList()) {
    val args=JSONObject(args.toString())
    val content=content?.let { JSONObject(it.toString()) }
    // The server has not answered yet, and the change is not in the queue either.
    val sending get()=job.isEmpty()
}

internal fun JSONObject.with(vararg changes:Pair<String,Any?>)=JSONObject(this,keys().asSequence().toList().toTypedArray())
    .apply { for((key,value) in changes) put(key,value ?: JSONObject.NULL) }

// "boss" is the Keeper, also while Host mode is off: the server takes what they prepared earlier.
internal fun List<Entry>.with(changes:List<LocalChange>,me:String,boss:Boolean=false):List<Entry> {
    // What each edit of a series started from. After a restart only this tells what a waiting "restore" brings back.
    val past=HashMap<String,List<Entry>>()
    return changes.fold(this) { all,change ->
        if(change.command=="edit")past[change.id]=all
        if(change.command=="restore")all.restored(change,past[change.id]) else all.with(change,me,boss)
    }
}

private fun List<Entry>.with(change:LocalChange,me:String,boss:Boolean):List<Entry> {
    val all=this
    // remove_days rejects an unknown scope before creating a row for an upcoming day.
    if(change.command=="remove" && change.args.has("scope") &&
        Span.entries.none { it.key==change.args.value("scope") }) return all
    // Only the first successful action creates a row for an upcoming day.
    var list=all
    if(change.args.has("occurrence") && all.none { it.id==change.id }) {
        if(change.command !in setOf("complete","cancel","edit","remove"))return all
        val source=all.find { it.id==change.args.value("source") } ?: return all
        val wanted=change.args.value("occurrence").takeIf { it.isNotBlank() }?.let(::instant) ?: return all
        val existing=all.existingDay(source,wanted)
        if(existing!=null) {
            // The new content of an edit was encrypted for a different ID.
            if(change.command=="edit")return all
            if(change.command=="remove")return all.removedDays(change,existing.id)
            return all.mapNotNull { if(it===existing)it.after(change,me,boss) else it }
        }
        val step=change.args.optInt("step")
        if(step !in 1..20000)return all
        val day=all.scheduledDay(source,change.id,step,wanted,change.at) ?: return all
        list=listOf(day)+all
    }
    val scoped=change.args.value("scope").isNotEmpty()
    val result=if(change.command=="edit" && scoped) list.editedAhead(change,me,boss)
    else if(change.command=="edit" && change.args.value("rest").isNotEmpty()) list.editedAlone(change,me,boss)
    else if(change.command=="remove" && scoped) list.removedDays(change)
    else if(change.command!="new") list.mapNotNull { if(it.id==change.id) it.after(change,me,boss) else it }
    else if(list.any { it.id==change.id }) list else listOf(change.entry(me))+list
    // A refused action also rolls back the new occurrence, as in the server transaction.
    return if(list!==all && result.firstOrNull()===list.first()) all else result
}

private fun LocalChange.terms(me:String)=arrayOf<Pair<String,Any?>>("giver" to args.value("giver").ifBlank { me },
    "recipient" to args.value("recipient").ifBlank { null },"visibility" to args.value("visibility"),
    "audience" to args.value("role").ifBlank { null },"deadline" to args.value("deadline").ifBlank { null },
    "config" to (args.optJSONObject("config") ?: JSONObject()))

private fun LocalChange.entry(me:String)=Entry(JSONObject().put("id",id).put("h",hold).put("state","active").put("creator",me)
    .put("created",at.toString()).put("changed",at.toString()).put("data",JSONObject()).with(*terms(me)),content,null)

// Mirrors qh_game on the server. Null means the entry is gone. A change the server would refuse has no effect here.
internal fun Entry.after(change:LocalChange,me:String,boss:Boolean=false):Entry? {
    val now=change.at
    val args=change.args
    fun set(vararg changes:Pair<String,Any?>)=copy(row=row.with(*changes))
    fun close(state:String,vararg more:Pair<String,Any?>)=set("state" to state,"changed" to now.toString(),*more)
    if(change.command=="remove") return null
    if(change.command=="undo" && canUndo(me,now,boss)) return close("active","completed_by" to null,"done_by" to null)
    if(closed) return this
    return when(change.command) {
        "edit" -> if(giver!=me && !boss) this else Entry(row.with(*change.terms(me),
            // The Keeper's edit leaves the quest with its giver.
            "giver" to if(giver==me)args.value("giver").ifBlank { me } else giver,
            "volunteers" to if(args.value("recipient")==recipient) row.optJSONArray("volunteers") else null,*rescheduled(args)),change.content ?: clear,secret)
        "take" -> {
            if(recipient.isNotBlank()) return this
            val others=row.strings("volunteers")-me
            set("volunteers" to JSONArray(if(args.optBoolean("on")) others+me else others))
        }
        "complete" -> {
            if(recipient.isNotBlank() && recipient!=me && !boss) return this
            val late=row.optBoolean("overdue") || row.value("deadline").let { it.isNotBlank() && instant(it)<now }
            close(if(late)"late" else "done","overdue" to late,"completed_by" to recipient.ifBlank { me },"done_by" to me)
        }
        "cancel" -> if(giver==me || boss) close("cancelled") else this
        "fail" -> close("failed")
        else -> this
    }
}

// New messages are left out while older history is open.
internal fun List<Letter>.with(changes:List<LocalChange>,me:String,name:String,defaultRole:String?,latest:Boolean):List<Letter> =
    changes.fold(this) { list,change ->
        if(change.command!="send") list.mapNotNull { if(it.id==change.id) it.after(change,me,name) else it }
        else if(!latest || change.content==null || list.any { it.id==change.id }) list
        else {
            // A phone clock that runs behind must not put a new message above older ones.
            val sent=maxOf(change.at,list.firstOrNull()?.sentAt?.plusMillis(1) ?: change.at)
            val role=change.content.value("role")
            val row=JSONObject().put("id",change.id).put("author",me).put("name",name).put("sent",sent.toString()).put("role",role)
                .put("access",true).put("pending",true)
            if(role.isNotEmpty() && role==defaultRole) row.put("defaultAudience",true)
            listOf(Letter(row,change.content,null))+list
        }
    }

private fun Letter.after(change:LocalChange,me:String,name:String):Letter? = when(change.command) {
    "delete" -> null
    "pin" -> copy(raw=raw.with("pin" to change.args.optBoolean("on")))
    "edit" -> if(change.content==null) this else copy(raw=raw.with("edited" to true,"pending" to true),payload=change.content)
    "react" -> {
        val emoji="emoji" to change.args.value("emoji")
        val mine=receipts.find { it.value("id")==me }?.with(emoji) ?: JSONObject().put("id",me).put("name",name).put("seen",true).with(emoji)
        copy(raw=raw.with("receipts" to JSONArray(receipts.filter { it.value("id")!=me }+mine)))
    }
    else -> this
}
