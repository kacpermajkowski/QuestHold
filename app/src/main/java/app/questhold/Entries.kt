package app.questhold

import org.json.JSONObject
import java.util.UUID
import java.time.Instant

data class Entry(val row:JSONObject,val clear:JSONObject?,val secret:ByteArray?) {
    val id=row.getString("id")
    val kind=row.getString("kind")
    val state=row.getString("state")
    val closed=state !in listOf("active","review","running")
    val giver=row.value("giver")
    val recipient=row.value("recipient")
    val cfg=row.getJSONObject("config")
    val title=clear?.value(if(row.value("parent").isBlank())"title" else kind).orEmpty()
}
// Build links only from entries readable in the current Hold. Child payloads
// contain an older quest snapshot, which may no longer be visible.
internal class EntryLinks(entries:List<Entry>) {
    private val readable=entries.filter { it.clear!=null }
    private val quests=readable.filter { it.kind=="quest" }.associateBy { it.id }
    private val issued=readable.filter { it.kind!="quest" && it.row.value("parent").isNotBlank() }
        .associateBy { it.row.value("parent") to it.kind }

    fun source(item:Entry)=quests[item.row.value("parent")]
    fun outcome(quest:Entry,kind:String)=issued[quest.id to kind]

    fun penaltyContext(item:Entry,pl:Boolean):String {
        if(item.kind!="penalty" || item.clear==null) return ""
        if(item.row.value("parent").isBlank()) return item.clear.value("desc").trim()
        val reason=if(pl)"Przekroczony termin" else "Missed deadline"
        return source(item)?.let { reason+" · "+it.title } ?: reason
    }
}

internal val Entry.completed get()=kind=="quest" && (state=="done" || state=="late")
// A completed quest stays in its usual section for an hour. Only then it moves to the archive.
internal fun Entry.justCompleted(now:Instant)=completed && now<instant(row.value("changed")).plusSeconds(3600)
// Mirrors 'undo' in qh_game. completed_by is the questee, done_by the person who marked the quest.
internal fun Entry.canUndo(me:String,now:Instant)=completed && (row.value("done_by")==me || row.value("creator")==me) &&
    now<instant(row.value("changed")).plusSeconds(86400)

// 'staying' keeps a completed quest among the active ones.
internal fun Entry.matchesFilter(mode:String,me:String,staying:Boolean=false):Boolean = when(mode) {
    "archive" -> closed && !staying
    "history" -> closed && recipient==me
    "given" -> (!closed || staying) && giver==me
    "mine" -> (!closed || staying) && recipient==me
    "requested" -> kind=="reward" && state=="active" && giver==me && row.optBoolean("requested")
    "redeemable" -> kind=="reward" && state=="active" && recipient==me
    "pending" -> kind=="penalty" && state=="active" && recipient==me
    "running" -> kind=="penalty" && state=="running" && recipient==me
    else -> !closed || staying
}

internal fun Entry.reminderKey(rule:JSONObject,index:Int):String {
    val ruleId=rule.value("id").ifBlank { "legacy-$index" }
    val deadline=if(rule.value("type")=="before") row.value("deadline") else ""
    return fingerprint(listOf(id,ruleId,rule.value("type"),rule.optLong("min").toString(),deadline).joinToString("/"))
}

internal data class ChatReminder(val id:String,val time:Instant,val text:String)

// Each schedule runs only within the lifetime of the corresponding revision.
internal fun Entry.chatReminders(me:String,limit:Int,now:Instant=Instant.now()):List<ChatReminder> {
    val notes=clear?.optJSONObject("reminderText") ?: return emptyList()
    val created=instant(row.value("created"))
    val since=row.value("revision_since").takeIf { it.isNotBlank() }?.let(::instant) ?: created
    val retired=row.value("retired").takeIf { it.isNotBlank() }?.let(::instant)
    val due=row.value("deadline").takeIf { it.isNotBlank() }?.let(::instant)
    val end=when {
        closed -> instant(row.value("changed"))
        cfg.optBoolean("autoFail") && due!=null -> due
        else -> now
    }.coerceAtMost(now).coerceAtMost(retired?.minusNanos(1) ?: now)
    return buildList {
        for(rule in cfg.rows("alarms")) {
            if(rule.optBoolean("only") && recipient!=me) continue
            val key=rule.value("id")
            val text=notes.value(key)
            if(text.isBlank()) continue
            val start=rule.value("started").takeIf { it.isNotBlank() }?.let(::instant) ?: created
            val seconds=rule.optLong("min")*60L
            val first=if(rule.value("type")=="before") (due ?: continue).minusSeconds(seconds).coerceAtLeast(start) else start
            if(first>end) continue
            val repeat=rule.value("type")=="cycle" && seconds>0
            val last=if(repeat) java.time.Duration.between(first,end).seconds/seconds else 0L
            for(index in last downTo maxOf(0L,last-limit+1)) {
                val time=first.plusSeconds(index*seconds)
                if(time<since) break
                add(ChatReminder("$key/$index",time,text))
            }
        }
    }
}

fun Channel.game(op:String,id:String="",args:JSONObject=JSONObject(),title:String=""):JSONObject {
    if(id.isNotBlank()) args.put("id",id)
    return if(title.isEmpty()) rpc("game",op,args) else submit("game",op,args,JSONObject().put("title",title))
}
// The server applies each job once. A rejection while online is thrown instead.
data class Submission(val job:String,val queued:Boolean)

fun Channel.storeEntry(args:JSONObject,clear:JSONObject,id:String,baseSignature:String?=null,replaces:String?=null,
                       ref:String=id.ifBlank { UUID.randomUUID().toString() }):Submission {
    val copy=JSONObject().put("kind",args.value("kind")).put("entry",id).put("args",JSONObject(args.toString()))
        .put("clear",JSONObject(clear.toString())).put("replaces",replaces)
    val visibility=args.value("visibility")
    val group=directory()
    val audience=args.value("role")
    val keep=setOf(group.value("keeper"),args.value("giver"),args.value("recipient"))
    val targets=group.rows("devices").filter {
        visibility=="all" || it.value("owner") in keep || (visibility=="role" && audience in it.strings("roles"))
    }
    val source=JSONObject(crypto.bundle)
    val payload=crypto.encrypt(h,"entry",ref,clear.toString(),"",targets)
        .put("ref",ref).put("source",source.value("device")).put("key",source.value("identity"))
    if(args.value("kind")=="quest") payload.put("fileIds",org.json.JSONArray(clear.questFiles(args.optJSONObject("config") ?: JSONObject())))
    if(id.isNotBlank() && baseSignature!=null) payload.put("baseSignature",baseSignature)
    val packets=payload.getJSONObject("packets")
    for(recipient in targets) {
        val key=recipient.value("id")
        packets.put(key,JSONObject().put("packet",packets.getString(key)).put("origin",source.value("device")).put("originKey",source.value("identity")))
    }
    val result=submit("game",if(id.isBlank())"new" else "edit",args.put("id",ref).put("payload",payload),copy)
    return Submission(result.getString("job"),result.optBoolean("queued"))
}
fun Channel.entries(previous:List<Entry>)=decodeEntries(previous,game("list").rows("entries"))

// Reads at most two more pages per call, so other work can run between them.
internal fun Channel.timeline(previous:EventFeed,since:Instant?=null,pages:Int=1):EventFeed {
    val first=rpc("events","list",JSONObject().put("paged",true).put("size",50))
    if(!first.has("live")) return EventFeed(decodeEntries(previous.entries,first.rows("entries")),first.rows("hidden"))
    val version=first.value("tag")+"/"+first.getJSONObject("live").value("tag")
    var rows=previous.entries.map { it.row }
    var hidden=previous.hidden
    var cursor=previous.cursor
    var loaded=previous.pages
    fun add(page:JSONObject) {
        rows=rows+page.rows("history")
        hidden=hidden+page.rows("hidden")
        cursor=page.optJSONObject("cursor")?.takeIf { page.optBoolean("more") }
            ?.let { ChatCursor(it.getString("before"),it.getString("beforeId")) }
        loaded++
    }
    fun next(after:ChatCursor)=add(rpc("events","list",JSONObject().put("paged",true).put("size",200)
        .put("before",after.sent).put("beforeId",after.id)))
    try {
        if(version!=previous.version) {
            // An edit or access change can affect every page. Replace all of them together.
            rows=first.getJSONObject("live").rows("entries")
            hidden=emptyList()
            loaded=0
            add(first)
            while(loaded<previous.pages) next(cursor ?: break)
        }
    } catch(_:java.io.IOException) { return previous }
    try {
        repeat(2) {
            val after=cursor ?: return@repeat
            if(loaded<pages || !EventFeed(cursor=after).covers(since)) next(after)
        }
    } catch(_:java.io.IOException) { /* Continue on the next refresh. */ }
    if(version==previous.version && loaded==previous.pages && previous.entries.none { it.unfinished }) return previous
    return EventFeed(decodeEntries(previous.entries,rows),hidden,version,loaded,cursor)
}
// Still locked although this device has a packet, or readable but not yet shared with every device.
private val Entry.unfinished get()=if(secret==null) row.getJSONObject("data").value("packet").isNotEmpty()
    else row.strings("missing").isNotEmpty()

private fun Channel.decodeEntries(previous:List<Entry>,rows:List<JSONObject>):List<Entry> {
    val old=previous.associateBy {it.id to it.row.getJSONObject("data").value("signature")}
    val directory by lazy {directory().rows("devices")}
    var budget=if(saved) 0 else 8
    val legacy=LegacyFiles()
    val entries=rows.map { row ->
        val data=row.getJSONObject("data")
        val prior=old[row.value("id") to data.value("signature")]
        val missing=row.strings("missing")
        val result=when {
            data.value("packet").isEmpty() -> Entry(row,null,null)
            prior?.secret!=null -> Entry(row,prior.clear,prior.secret)
            else -> runCatching {
                val (key,body)=crypto.open(h,data)
                Entry(row,JSONObject(body.getString("text")),key)
            }.getOrElse { Entry(row,null,null) }
        }
        if(result.kind=="quest" && result.clear!=null && !row.has("revision") && !data.has("fileIds")) {
            val unlinked=result.clear.questFiles(result.cfg)-row.strings("file_ids")
            if(unlinked.isNotEmpty() && (row.value("creator")==me || result.giver==me ||
                directory.any { it.value("id")==data.value("source") && it.value("owner")==me })) {
                for(fid in unlinked) legacy.add("quest",result.id,data.value("signature"),fid)
            }
        }
        if(result.secret!=null && missing.isNotEmpty() && budget>0) {
            val sig=data.getString("signature")
            val packets=crypto.wrap(directory.filter{it.value("id") in missing},result.secret,sig)
            val revision=row.value("revision")
            val args=JSONObject().put("signature",sig).put("packets",packets)
            if(revision.isBlank()) game("share",result.id,args)
            else rpc("events","share",args.put("id",revision))
            budget--
        }
        result
    }
    if(!saved) legacy.register(this)
    return entries
}
