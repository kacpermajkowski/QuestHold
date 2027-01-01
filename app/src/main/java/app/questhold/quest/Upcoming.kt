package app.questhold

import java.time.*
import java.time.temporal.ChronoUnit

// The next days a quest in the form would come back on. An unchanged schedule keeps counting from its first date.
internal fun EntryDraft.coming(current:Entry?,zone:ZoneId,count:Int=3):List<Instant> {
    val n=every.toLongOrNull() ?: return emptyList()
    if(unit.isEmpty() || deadline.isBlank())return emptyList()
    val due=instant(deadline)
    val same=current?.takeIf { it.steady && schedule=="fixed" && unit==it.cfg.value("unit") && n==it.cfg.optLong("every",1) &&
        it.row.value("deadline").isNotBlank() && instant(it.row.value("deadline"))==due }
    val from=same?.let { instant(it.seriesAnchor) } ?: due
    val done=same?.row?.optInt("series_index") ?: 0
    val own=runCatching { ZoneId.of(cfg.value("zone")) }.getOrDefault(zone)
    return (1..count).map { from.advanceSeries(unit,(done+it)*n,own) }
}

internal class Upcoming(entries:List<Entry>,private val zone:ZoneId) {
    private class Series(val tail:Entry,rows:List<Entry>) {
        val every=tail.cfg.optInt("every",1).coerceAtLeast(1).toLong()
        val unit=tail.cfg.value("unit")
        val zone=tail.seriesZone()
        val anchor=instant(tail.seriesAnchor)
        val first=tail.row.optInt("series_index")+1
        private val end=tail.seriesEnd
        private val local=anchor.atZone(zone).toLocalDateTime()
        // Days that have their own row already.
        private val taken=rows.filter { it.slot.isNotBlank() }.map { mark(instant(it.slot)) }.toSet()
        // Everything but hours has at most one step in a day.
        private fun mark(time:Instant):Any=if(unit=="hour")time.epochSecond/60 else time.atZone(zone).toLocalDate()
        // Counted from the first date, so February does not shift March.
        fun at(step:Long):Instant {
            return anchor.advanceSeries(unit,step*every,zone)
        }
        // The days that are still to come, from the nearest one.
        fun next()=generateSequence(first.toLong()) { it+1 }.take(20000).map(::at).takeWhile { end==null || it<end }.filter(::free)
        fun free(time:Instant)=(end==null || time<end) && mark(time) !in taken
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
        val groups=entries.groupBy { it.root }
        entries.filter { it.steady && it.clear!=null && !it.row.optBoolean("renewed") && it.seriesAnchor.isNotBlank() }.map { Series(it,groups[it.root].orEmpty()) }
    }
    private val days=HashMap<LocalDate,List<Entry>>()
    private val rows=entries.filter { !it.removed }

    // The days are endless, so each is worked out when it is first shown.
    fun on(day:LocalDate):List<Entry> = days.getOrPut(day) {
        series.flatMap { s ->
            s.steps(day,zone).filter { it>=s.first }.mapNotNull { step ->
                val time=s.at(step)
                if(time.atZone(zone).toLocalDate()!=day || !s.free(time))null else entry(s,step,time)
            }
        }.distinctBy { it.id }
    }
    // Finds an upcoming day also after it got its own row, for a form or a card that was open meanwhile.
    fun find(id:String):Entry? {
        rows.find { it.id==id }?.let { return it }
        val time=id.substringAfter('@',"").toLongOrNull()?.let(Instant::ofEpochSecond) ?: return null
        return on(time.atZone(zone).toLocalDate()).find { it.id==id }
            ?: rows.find { it.root==id.substringBefore('@') && it.slot.isNotBlank() && instant(it.slot).epochSecond==time.epochSecond }
    }
    // The row that the days after this one come from.
    fun lead(day:Entry):Entry? = series.map { it.tail }.filter { it.root==day.root && it.seriesPosition<=day.seriesPosition && it.seriesEnd.let { end -> end==null || end>day.seriesPosition } }.maxByOrNull { it.seriesPosition }
        ?: series.map { it.tail }.filter { it.root==day.root && it.seriesPosition>day.seriesPosition }.minByOrNull { it.seriesPosition }
    // Whether anything comes after this day, so that a change can be for it alone or for the later ones too.
    fun goesOn(day:Entry)=rows.any { it.root==day.root && it.id!=day.id && !it.closed && it.seriesPosition>day.seriesPosition } ||
        series.any { s -> s.tail.root==day.root && s.next().any { it>day.seriesPosition } }
    // The dates of a series from this moment on.
    fun dates(root:String,from:Instant,count:Int=3):List<Instant> = (rows.filter { it.root==root && !it.closed }.mapNotNull { it.row.value("deadline").takeIf(String::isNotBlank)?.let(::instant) }.filter { it>=from }+
        series.filter { it.tail.root==root }.flatMap { s -> s.next().filter { it>=from }.take(count).toList() }).distinct().sorted().take(count)
    private fun entry(s:Series,step:Long,time:Instant):Entry {
        // The name of the day, so it stays the same when another row continues the series.
        val e=s.tail.occurrence(s.tail.root+"@"+time.epochSecond,step.toInt(),time.toString(),instant(s.tail.row.value("created")))
        return e.copy(row=e.row.with("upcoming" to s.tail.id))
    }
}
