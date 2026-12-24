package app.questhold

import org.json.JSONArray
import org.json.JSONObject
import java.time.Duration
import java.time.Instant

// Something the person just did. The app shows its result at once, on top of the last list from the server.
// It goes away with the first list that includes it, or when the server refuses it.
// The arguments and content are copies, because sending changes the originals on another thread.
internal class LocalChange(val hold:String,val kind:String,val command:String,val id:String,args:JSONObject=JSONObject(),
                           content:JSONObject?=null,val title:String="",@Volatile var job:String="",val at:Instant=Instant.now(),
                           // The penalty this change returns, when the list no longer has it.
                           val former:Entry?=null) {
    val args=JSONObject(args.toString())
    val content=content?.let { JSONObject(it.toString()) }
    // The server has not answered yet, and the change is not in the queue either.
    val sending get()=job.isEmpty()
}

internal fun JSONObject.with(vararg changes:Pair<String,Any?>)=JSONObject(this,keys().asSequence().toList().toTypedArray())
    .apply { for((key,value) in changes) put(key,value ?: JSONObject.NULL) }

internal fun List<Entry>.with(changes:List<LocalChange>,me:String,keeper:Boolean):List<Entry> {
    // The last penalty taken back from each quest, as in qh_private.withdrawn.
    val withdrawn=mutableMapOf<String,Entry?>()
    return changes.fold(this) { all,change ->
        // An upcoming day gets its own row first.
        val list=if(all.any { it.id==change.id })all else all.find { it.id==change.args.value("source") }
            ?.occurrence(change.id,change.args.optInt("step"),change.args.value("occurrence"),change.at)?.let { listOf(it)+all } ?: all
        if(change.command=="new") { if(list.any { it.id==change.id }) list else listOf(change.entry(me))+list }
        else {
            // The reward for an undone completion goes away, unless it was already redeemed.
            val undone=change.command=="undo" && list.any { it.id==change.id && it.canUndo(me,change.at) }
            // Someone else gets the quest, so a penalty already given for it goes away.
            val target=change.args.value("recipient")
            val passed=change.command=="edit" && list.any { it.id==change.id && !it.closed && it.giver==me && it.recipient!=target }
            val back=(if(change.id in withdrawn)withdrawn[change.id] else change.former)
                ?.takeIf { passed && change.args.optBoolean("restore") && it.recipient==target }
            if(passed) withdrawn[change.id]=if(back==null)list.find { it.kind=="penalty" && it.row.value("parent")==change.id } else null
            list.mapNotNull {
                if(it.id==change.id) it.after(change,me,keeper)
                else if(undone && it.kind=="reward" && it.row.value("parent")==change.id && it.state!="redeemed") null
                else if(passed && it.kind=="penalty" && it.row.value("parent")==change.id) null
                else it
            }+listOfNotNull(back)
        }
    }
}

private fun LocalChange.terms(me:String)=arrayOf<Pair<String,Any?>>("giver" to args.value("giver").ifBlank { me },
    "recipient" to args.value("recipient").ifBlank { null },"visibility" to args.value("visibility"),
    "audience" to args.value("role").ifBlank { null },"deadline" to args.value("deadline").ifBlank { null },
    "config" to (args.optJSONObject("config") ?: JSONObject()))

private fun LocalChange.entry(me:String):Entry {
    val row=JSONObject().put("id",id).put("h",hold).put("kind",args.value("kind")).put("state","active").put("creator",me)
        .put("created",at.toString()).put("changed",at.toString()).put("data",JSONObject())
    val entry=Entry(row.with(*terms(me)),content,null)
    val mode=entry.starts()
    if(entry.kind=="quest" || mode.isEmpty()) return entry
    // Mirrors begin_outcome on the server.
    val end=(if(entry.kind=="reward" && mode=="them")entry.cfg.optInt("validDays")*DAY.toInt() else entry.lasts()).takeIf { it>0 }?.let { at.plusSeconds(it*60L).toString() }
    return entry.copy(row=entry.row.with("deadline" to end.takeIf { entry.kind=="reward" && mode=="them" },
        "state" to if(mode=="now")"running" else "active","finish" to end.takeIf { mode=="now" }))
}

// Mirrors qh_game on the server. Null means the entry is gone. A change the server would refuse has no effect here.
internal fun Entry.after(change:LocalChange,me:String,keeper:Boolean):Entry? {
    val now=change.at
    val args=change.args
    fun set(vararg changes:Pair<String,Any?>)=copy(row=row.with(*changes))
    fun close(state:String,vararg more:Pair<String,Any?>)=set("state" to state,"changed" to now.toString(),*more)
    if(change.command=="remove") return null
    if(change.command=="undo" && canUndo(me,now)) return close("active","completed_by" to null,"done_by" to null)
    if(closed) return this
    if(kind=="quest") return when(change.command) {
        "edit" -> if(giver!=me) this else Entry(row.with(*change.terms(me),
            "volunteers" to if(args.value("recipient")==recipient) row.optJSONArray("volunteers") else null,*rescheduled(args)),change.content ?: clear,secret)
        "take" -> {
            val others=row.strings("volunteers")-me
            set("volunteers" to JSONArray(if(args.optBoolean("on")) others+me else others))
        }
        "complete" -> {
            val late=row.optBoolean("overdue") || row.value("deadline").let { it.isNotBlank() && instant(it)<now }
            close(if(late)"late" else "done","overdue" to late,"completed_by" to recipient.ifBlank { me },"done_by" to me)
        }
        "cancel" -> close("cancelled")
        "fail" -> close("failed")
        else -> this
    }
    val reward=kind=="reward"
    val minutes=cfg.optInt("minutes")
    val leads=giver==me || keeper && recipient!=me
    val mode=starts()
    return when(change.command) {
        "request" -> if((reward || mode=="me") && state=="active" && recipient==me) set("requested" to true) else this
        "contest" -> if(state!="review") this else close(
            if(reward && row.value("deadline").let { it.isNotBlank() && instant(it)<=now }) "expired" else "active","disputed" to true,"finish" to null)
        "start" -> when {
            state=="running" -> this
            state=="active" && mode.isNotEmpty() && !(reward && mode=="them") -> if(if(mode=="them")recipient!=me else !leads) this
                else close("running","finish" to lasts().takeIf { it>0 }?.let { now.plusSeconds(it*60L).toString() })
            // The person who would otherwise decide does not have to wait for anyone.
            if(reward) recipient==me else leads -> when {
                timedReward() -> close("running","deadline" to null,"finish" to lasts().takeIf { it>0 }?.let { now.plusSeconds(it*60L).toString() })
                reward -> close("redeemed","finish" to null)
                minutes>0 -> close("running","finish" to now.plus(Duration.ofMinutes(minutes.toLong())).toString())
                else -> close("executed","finish" to null)
            }
            state=="active" -> close("review","finish" to now.plus(Duration.ofDays(14)).toString())
            else -> this
        }
        "cancel" -> close("cancelled","finish" to null)
        "finish" -> if(!reward) close("executed","finish" to null) else if(state=="running") close("redeemed","finish" to null) else this
        "shorten" -> {
            val shorter=args.optInt("minutes",minutes)
            val config="config" to cfg.with("minutes" to shorter)
            val finish=row.value("finish")
            if(shorter>=minutes) this
            else if(state!="running" || finish.isBlank()) set(config)
            else {
                val end=instant(finish).minus(Duration.ofMinutes((minutes-shorter).toLong()))
                if(end>now) set(config,"finish" to end.toString()) else close("executed",config,"finish" to now.toString())
            }
        }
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
            listOf(Letter(row,change.content.shown(),null))+list
        }
    }

// A sticker message carries its words separately from the text older versions show.
private fun JSONObject.shown()=if(value("sticker").isEmpty()) this else with("caption" to value("text"))

private fun Letter.after(change:LocalChange,me:String,name:String):Letter? = when(change.command) {
    "delete" -> null
    "pin" -> copy(raw=raw.with("pin" to change.args.optBoolean("on")))
    "edit" -> if(change.content==null) this else copy(raw=raw.with("edited" to true,"pending" to true),payload=change.content.shown())
    "react" -> {
        val emoji="emoji" to change.args.value("emoji")
        val mine=receipts.find { it.value("id")==me }?.with(emoji) ?: JSONObject().put("id",me).put("name",name).put("seen",true).with(emoji)
        copy(raw=raw.with("receipts" to JSONArray(receipts.filter { it.value("id")!=me }+mine)))
    }
    else -> this
}
