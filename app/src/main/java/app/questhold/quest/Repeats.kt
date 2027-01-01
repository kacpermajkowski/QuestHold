package app.questhold

import org.json.JSONObject
import java.time.*

// A repeating quest is one schedule. The server stores the row that continues it ("tail") and the days that are current,
// past, or were completed or skipped early. Every later day comes from the schedule here, the same on each device.
// A change from some day on splits the series: the part before it ends there ("series_end"), and that day continues it.
// A deleted day stays as a row that is "removed", so the schedule goes on without it. Only this file reads such rows.
// A day changed alone leaves the series to such a row in the same place, which keeps the person and settings of the later days.
internal val Entry.root get()=row.value("series").ifBlank { id }
// The day of the schedule a row stands for. It stays when only that row moves.
internal val Entry.slot get()=row.value("series_slot").ifBlank { row.value("deadline") }
// The row an upcoming day comes from. Empty for everything the server stores.
internal val Entry.upcoming get()=row.value("upcoming")
internal val Entry.repeats get()=cfg.value("unit").isNotEmpty()
internal val Entry.removed get()=state=="removed"
private val Entry.renewed get()=row.optBoolean("renewed")
internal val Entry.seriesEnd get()=row.value("series_end").takeIf { it.isNotBlank() }?.let(::instant)
// The place of a row in its series. Mirrors series_at.
internal val Entry.seriesPosition get()=slot.ifBlank { row.value("created") }.takeIf { it.isNotBlank() }?.let(::instant) ?: Instant.EPOCH
internal val Entry.steady get()=cfg.value("unit").isNotEmpty() && cfg.value("schedule")=="fixed" && slot.isNotEmpty()
internal val Entry.seriesAnchor get()=row.value("series_anchor").ifBlank { row.value("deadline") }
internal fun Entry.seriesZone():ZoneId=runCatching { ZoneId.of(cfg.value("zone").ifBlank { "UTC" }) }.getOrDefault(ZoneOffset.UTC)

// Another device may already have given the same occurrence a different row ID.
// Match the server's same_slot rule in the schedule's original time zone.
internal fun List<Entry>.existingDay(source:Entry,wanted:Instant):Entry? {
    val zone=source.seriesZone()
    return filter { row ->
        if(row.root!=source.root || row.slot.isBlank()) return@filter false
        val at=instant(row.slot)
        if(source.cfg.value("unit")=="hour")Duration.between(at,wanted).abs()<=Duration.ofMinutes(1)
        else at.atZone(zone).toLocalDate()==wanted.atZone(zone).toLocalDate()
    }.maxWithOrNull(compareBy<Entry> { !it.closed }.thenBy { time(it.row.value("created")) })
}

// Match series_day against the current schedule, allowing the same two hours for a clock change.
internal fun List<Entry>.scheduledDay(source:Entry,id:String,step:Int,wanted:Instant,at:Instant):Entry? {
    for(tail in this) {
        if(tail.root!=source.root || !tail.steady || tail.renewed || tail.row.optInt("series_index")>=step)continue
        val start=time(tail.seriesAnchor) ?: continue
        val due=start.advanceSeries(tail.cfg.value("unit"),step*tail.cfg.optLong("every",1),tail.seriesZone())
        if(tail.seriesEnd?.let { due>=it }==true || Duration.between(due,wanted).abs()>Duration.ofHours(2))continue
        return tail.occurrence(id,step,due.toString(),at)
    }
    return null
}

// One day of the schedule as its own quest, as qh_game creates it.
internal fun Entry.occurrence(id:String,step:Int,due:String,at:Instant)=copy(row=row.with("id" to id,"state" to "active","deadline" to due,
    "created" to at.toString(),"changed" to at.toString(),"overdue" to false,"overdue_at" to null,"completed_by" to null,"done_by" to null,
    "volunteers" to null,"renewed" to true,"series_end" to null,"series" to root,"series_slot" to due,"series_anchor" to seriesAnchor,"series_index" to step))

// What an edit does to the schedule. Mirrors qh_game: "once" moves a single day, any other new date or rule starts the schedule again.
internal fun Entry.rescheduled(args:JSONObject):Array<Pair<String,Any?>> {
    val next=args.optJSONObject("config") ?: JSONObject()
    fun time(s:String)=s.takeIf { it.isNotBlank() }?.let(::instant)
    val same=cfg.sameRule(next)
    return when {
        args.optBoolean("once") && steady && same -> arrayOf("series_anchor" to seriesAnchor.ifBlank { null },"series_slot" to slot)
        same && time(args.value("deadline"))==time(row.value("deadline")) -> emptyArray()
        else -> arrayOf("series_anchor" to null,"series_index" to 0,
            "series_slot" to if(row.optBoolean("renewed"))row.value("series_slot").ifBlank { null } else args.value("deadline").ifBlank { null })
    }
}

// Tells the server which upcoming day a change is about, because it has no row there yet.
internal fun JSONObject.nameDay(day:Entry) {
    if(day.upcoming.isNotEmpty())put("source",day.upcoming).put("step",day.row.optInt("series_index")).put("occurrence",day.row.value("deadline"))
}

// How much of a series a deletion, a move or a handover takes.
internal enum class Span(val key:String) { ONE("one"),FUTURE("future"),ALL("all") }

private fun JSONObject.sameRule(other:JSONObject)=listOf("unit","every","schedule").all { opt(it)?.toString()==other.opt(it)?.toString() }
private fun time(s:String)=s.takeIf { it.isNotBlank() }?.let(::instant)
private val ruleKeys=listOf("repeat","unit","every","schedule","zone")

// Applies an edit to one day only. If it continued the series, a removed row does that from now on. Mirrors "rest" in qh_game.
internal fun List<Entry>.editedAlone(change:LocalChange,me:String,boss:Boolean=false):List<Entry> = flatMap { old ->
    val next=if(old.id==change.id)old.after(change,me,boss) else old
    when {
        next==null -> emptyList()
        next===old || !change.args.optBoolean("once") || !old.steady || old.renewed || !old.cfg.sameRule(next.cfg) -> listOf(next)
        else -> listOf(next.copy(row=next.row.with("renewed" to true)),old.copy(row=old.row.with("id" to change.args.value("rest"),"state" to "removed",
            "deadline" to old.slot,"changed" to old.row.value("created"),"volunteers" to null,"overdue" to false,"overdue_at" to null,
            "series" to old.root,"series_slot" to old.slot,"series_anchor" to old.seriesAnchor.ifBlank { old.slot })))
    }
}

// Takes back an edit of a series: every day is again as it was. Mirrors restore_series.
internal fun List<Entry>.restored(change:LocalChange,past:List<Entry>?):List<Entry> {
    val before=change.before.ifEmpty {
        val root=(find { it.id==change.id } ?: return this).root
        past.orEmpty().filter { it.root==root }
    }
    val root=before.firstOrNull()?.root ?: return this
    return before+filter { it.root!=root }
}

// Applies an edit to one day and the later ones. Mirrors edit_ahead.
internal fun List<Entry>.editedAhead(change:LocalChange,me:String,boss:Boolean=false):List<Entry> {
    val old=find { it.id==change.id } ?: return this
    if(old.closed || old.giver!=me && !boss)return this
    val giver=old.giver
    var next=old.after(change,me,boss) ?: return this
    val from=old.seriesPosition
    val same=time(old.row.value("deadline"))==time(next.row.value("deadline")) && old.cfg.sameRule(next.cfg)
    val family=filter { it.root==old.root && it.id!=old.id }
    val before=family.filter { it.giver==giver && !it.renewed && it.repeats && it.seriesPosition<from && it.seriesEnd.let { end -> end==null || end>from } }
    val changed=HashMap<String,Entry?>()
    fun Entry.set(vararg more:Pair<String,Any?>)=copy(row=row.with(*more))
    // A day due later than the schedule says, because its hour has passed, still starts the schedule at that hour.
    val began=time(change.args.value("start"))
    val due=began ?: time(next.row.value("deadline"))
    for(e in before)changed[e.id]=e.set("series_end" to (if(same || due==null)from else minOf(from,due)).toString())
    if(same) {
        if(before.isNotEmpty())next=next.set("renewed" to false,"series_end" to before.maxBy { it.seriesPosition }.seriesEnd?.toString())
    } else {
        val start=due ?: next.seriesPosition
        val every=next.cfg.optLong("every",1)
        var step=0
        // Days that have already passed do not come back with the new schedule.
        if(next.cfg.value("schedule")=="fixed")while(step<20000 && start.advanceSeries(next.cfg.value("unit"),(step+1)*every,next.seriesZone())<=change.at)step++
        val others=family.filter { it.giver!=giver && !it.renewed && it.repeats && it.seriesPosition>from }.minOfOrNull { it.seriesPosition }
        next=next.set("renewed" to false,"series_end" to others?.toString(),"series_slot" to due?.toString(),
            "series_index" to step,"series_anchor" to if(step>0 || began!=null)start.toString() else null)
    }
    // A removed row in the same place continues the series after this day.
    for(e in family.filter { it.giver==giver && (it.seriesPosition>from || it.removed && it.seriesPosition==from) }.sortedBy { it.seriesPosition }) when {
        !same && (e.removed || !e.closed && e.seriesPosition>change.at) -> changed[e.id]=null
        e.removed || !e.closed -> {
            val cfg=JSONObject(next.cfg.toString())
            if(same)for(key in ruleKeys) { cfg.remove(key);e.cfg.opt(key)?.let { cfg.put(key,it) } }
            // A day without a deadline has no reminders and cannot fail, which says nothing about the others.
            if(next.row.value("deadline").isBlank())for(key in listOf("alarms","autoFail")) { cfg.remove(key);e.cfg.opt(key)?.let { cfg.put(key,it) } }
            if(e.row.value("deadline").isBlank()) { cfg.remove("alarms");cfg.put("autoFail",false) }
            changed[e.id]=Entry(e.row.with("giver" to next.giver,"recipient" to next.recipient.ifBlank { null },"visibility" to next.row.value("visibility"),
                "audience" to next.row.value("audience").ifBlank { null },"config" to cfg,"renewed" to (e.renewed || !same),
                "volunteers" to if(e.recipient==next.recipient)e.row.optJSONArray("volunteers") else null),next.clear,e.secret)
        }
        e.renewed -> Unit
        !same -> changed[e.id]=e.set("renewed" to true)
        e.cfg.sameRule(next.cfg) && time(e.seriesAnchor)==time(next.seriesAnchor) -> {
            // A finished day stays as it was, so this row continues the schedule after it.
            changed[e.id]=e.set("renewed" to true)
            next=next.set("renewed" to false,"series_index" to e.row.optInt("series_index"),"series_end" to e.seriesEnd?.toString(),"series_anchor" to next.seriesAnchor)
        }
    }
    return mapNotNull { if(it.id==next.id)next else if(it.id in changed)changed[it.id] else it }
}

// Mirrors remove_days.
internal fun List<Entry>.removedDays(change:LocalChange,id:String=change.id):List<Entry> {
    val day=find { it.id==id } ?: return this
    val from=day.seriesPosition
    return when(change.args.value("scope")) {
        Span.ONE.key -> mapNotNull { e -> when {
            e.id!=day.id -> e
            !e.repeats || e.renewed && from<=change.at -> null
            else -> e.copy(row=e.row.with("state" to "removed","changed" to if(e.closed)e.row.value("changed") else change.at.toString(),
                "completed_by" to null,"done_by" to null,"volunteers" to null))
        } }
        Span.FUTURE.key -> filter { it.root!=day.root || it.id!=day.id && it.seriesPosition<from }
            .map { if(it.root!=day.root || it.renewed || it.seriesEnd.let { end -> end!=null && end<=from })it else it.copy(row=it.row.with("series_end" to from.toString())) }
        else -> filter { it.root!=day.root }
    }
}

internal fun Instant.advanceSeries(unit:String,n:Long,zone:ZoneId):Instant {
    val local=atZone(zone).toLocalDateTime()
    return when(unit) {
        "hour" -> return plusSeconds(n*3600)
        "day" -> local.plusDays(n)
        "week" -> local.plusWeeks(n)
        "month" -> local.plusMonths(n)
        else -> local.plusYears(n)
    }.atZone(zone).toInstant()
}
