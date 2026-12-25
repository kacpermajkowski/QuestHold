package app.questhold

import org.json.JSONObject
import java.time.*
import java.time.temporal.ChronoUnit

// A repeating quest is one schedule. The server stores the row that continues it ("tail") and the days that are current,
// past, or were completed or skipped early. Every later day comes from the schedule here, the same on each device.
internal val Entry.root get()=row.value("series").ifBlank { id }
// The day of the schedule a row stands for. It stays when only that row moves.
internal val Entry.slot get()=row.value("series_slot").ifBlank { row.value("deadline") }
// The row an upcoming day comes from. Empty for everything the server stores.
internal val Entry.upcoming get()=row.value("upcoming")
internal val Entry.steady get()=kind=="quest" && cfg.value("unit").isNotEmpty() && cfg.value("schedule")=="fixed" && slot.isNotEmpty()
private val Entry.anchor get()=row.value("series_anchor").ifBlank { row.value("deadline") }
private fun Entry.scheduleZone():ZoneId=runCatching { ZoneId.of(cfg.value("zone").ifBlank { "UTC" }) }.getOrDefault(ZoneOffset.UTC)

// One day of the schedule as its own quest, as qh_game creates it.
internal fun Entry.occurrence(id:String,step:Int,due:String,at:Instant)=copy(row=row.with("id" to id,"state" to "active","deadline" to due,
    "created" to at.toString(),"changed" to at.toString(),"overdue" to false,"overdue_at" to null,"completed_by" to null,"done_by" to null,
    "volunteers" to null,"renewed" to true,"series" to root,"series_slot" to due,"series_anchor" to anchor,"series_index" to step))

// What an edit does to the schedule. Mirrors qh_game: "once" moves a single day, any other new date or rule starts the schedule again.
internal fun Entry.rescheduled(args:JSONObject):Array<Pair<String,Any?>> {
    val next=args.optJSONObject("config") ?: JSONObject()
    fun time(s:String)=s.takeIf { it.isNotBlank() }?.let(::instant)
    val same=listOf("unit","every","schedule").all { cfg.value(it)==next.value(it) }
    return when {
        args.optBoolean("once") && steady && same -> arrayOf("series_anchor" to anchor.ifBlank { null },"series_slot" to slot)
        same && time(args.value("deadline"))==time(row.value("deadline")) -> emptyArray()
        else -> arrayOf("series_anchor" to null,"series_index" to 0,
            "series_slot" to if(row.optBoolean("renewed"))row.value("series_slot").ifBlank { null } else args.value("deadline").ifBlank { null })
    }
}

private fun Instant.later(unit:String,n:Long,zone:ZoneId):Instant {
    val local=atZone(zone).toLocalDateTime()
    return when(unit) {
        "hour" -> return plusSeconds(n*3600)
        "day" -> local.plusDays(n)
        "week" -> local.plusWeeks(n)
        "month" -> local.plusMonths(n)
        else -> local.plusYears(n)
    }.atZone(zone).toInstant()
}

// The next days a quest in the form would come back on. An unchanged schedule keeps counting from its first date.
internal fun EntryDraft.coming(current:Entry?,zone:ZoneId,count:Int=3):List<Instant> {
    val n=every.toLongOrNull() ?: return emptyList()
    if(unit.isEmpty() || deadline.isBlank())return emptyList()
    val due=instant(deadline)
    val same=current?.takeIf { it.steady && schedule=="fixed" && unit==it.cfg.value("unit") && n==it.cfg.optLong("every",1) &&
        it.row.value("deadline").isNotBlank() && instant(it.row.value("deadline"))==due }
    val from=same?.let { instant(it.anchor) } ?: due
    val done=same?.row?.optInt("series_index") ?: 0
    val own=runCatching { ZoneId.of(cfg.value("zone")) }.getOrDefault(zone)
    return (1..count).map { from.later(unit,(done+it)*n,own) }
}

internal class Upcoming(entries:List<Entry>,private val zone:ZoneId) {
    private class Series(val tail:Entry,rows:List<Entry>) {
        val every=tail.cfg.optInt("every",1).coerceAtLeast(1).toLong()
        val unit=tail.cfg.value("unit")
        val zone=tail.scheduleZone()
        val anchor=instant(tail.anchor)
        val first=tail.row.optInt("series_index")+1
        private val local=anchor.atZone(zone).toLocalDateTime()
        // Days that have their own row already.
        private val taken=rows.filter { it.slot.isNotBlank() }.map { mark(instant(it.slot)) }.toSet()
        // Everything but hours has at most one step in a day.
        private fun mark(time:Instant):Any=if(unit=="hour")time.epochSecond/60 else time.atZone(zone).toLocalDate()
        // Counted from the first date, so February does not shift March.
        fun at(step:Long):Instant {
            return anchor.later(unit,step*every,zone)
        }
        fun free(time:Instant)=mark(time) !in taken
        fun steps(day:LocalDate,shown:ZoneId):LongRange {
            if(unit=="hour") {
                val start=day.atStartOfDay(shown).toInstant()
                val near=Math.floorDiv(Duration.between(anchor,start).seconds,every*3600)
                return near..near+25/every+2
            }
            val between=when(unit) { "day" -> ChronoUnit.DAYS;"week" -> ChronoUnit.WEEKS;"month" -> ChronoUnit.MONTHS;else -> ChronoUnit.YEARS }
                .between(local.toLocalDate(),day)
            val near=Math.floorDiv(between,every)
            return near-1..near+2
        }
    }
    private val series:List<Series> by lazy {
        val groups=entries.filter { it.kind=="quest" }.groupBy { it.root }
        entries.filter { it.steady && it.clear!=null && !it.row.optBoolean("renewed") && it.anchor.isNotBlank() }.map { Series(it,groups[it.root].orEmpty()) }
    }
    private val days=HashMap<LocalDate,List<Entry>>()

    // The days are endless, so each is worked out when it is first shown.
    fun on(day:LocalDate):List<Entry> = days.getOrPut(day) {
        series.flatMap { s ->
            s.steps(day,zone).filter { it>=s.first }.mapNotNull { step ->
                val time=s.at(step)
                if(time.atZone(zone).toLocalDate()!=day || !s.free(time))null else entry(s,step,time)
            }
        }
    }
    fun find(id:String):Entry? {
        val step=id.substringAfter('@',"").toLongOrNull() ?: return null
        val s=series.find { it.tail.id==id.substringBefore('@') } ?: return null
        return s.at(step).takeIf { step>=s.first && s.free(it) }?.let { entry(s,step,it) }
    }
    private fun entry(s:Series,step:Long,time:Instant):Entry {
        val e=s.tail.occurrence(s.tail.id+"@"+step,step.toInt(),time.toString(),instant(s.tail.row.value("created")))
        return e.copy(row=e.row.with("upcoming" to s.tail.id))
    }
}
