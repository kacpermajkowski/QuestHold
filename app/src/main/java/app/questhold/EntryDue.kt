package app.questhold

import org.json.JSONObject
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

// What the date, repeat and reminder choices of the form do to its draft. "now" carries the time zone of the board.

// Minutes go in fives, and the last stop ends the hour.
internal val minuteStops=(0..55 step 5)+59

// A deadline always has an hour: six hours from now if that is still today, otherwise the end of the day.
internal fun defaultDue(day:LocalDate,now:LocalDateTime):LocalDateTime {
    val end=day.atTime(ANY_TIME)
    if(day!=now.toLocalDate())return end
    val later=now.plusHours(6)
    val seconds=later.minute*60+later.second+if(later.nano>0)1 else 0
    val rounded=later.truncatedTo(ChronoUnit.HOURS).plusMinutes((seconds+299)/300*5L)
    return if(rounded.toLocalDate()==day)rounded else end
}

// In the last minute of a day nothing is left of it to choose.
internal fun firstDay(now:LocalDateTime):LocalDate=if(now.toLocalTime()<ANY_TIME)now.toLocalDate() else now.toLocalDate().plusDays(1)

internal fun EntryDraft.dueAt(zone:ZoneId):LocalDateTime?=deadline.takeIf { it.isNotEmpty() }?.let { instant(it).atZone(zone).toLocalDateTime() }
// What the wheels show, also before anything is chosen.
internal fun EntryDraft.dueShown(now:ZonedDateTime)=dueAt(now.zone) ?: now.toLocalDateTime().let { defaultDue(firstDay(it),it) }

private fun EntryDraft.placeDue(day:LocalDate,now:ZonedDateTime) {
    val clock=now.toLocalDateTime()
    if(timeSet && wantedTime==null)wantedTime=dueAt(now.zone)?.toLocalTime()
    val on=maxOf(day,firstDay(clock))
    val at=wantedTime?.takeIf { timeSet }?.let(on::atTime)?.takeIf { it>clock } ?: defaultDue(on,clock)
    deadline=at.atZone(now.zone).toInstant().toString()
    fitReminders(now.toInstant())
}
internal fun EntryDraft.setDueDay(day:LocalDate,now:ZonedDateTime) { wantedDay=0;placeDue(day,now) }
internal fun monthIndex(date:LocalDate)=date.year*12+date.monthValue-1
// The 31st turns into the last day of a shorter month and returns in a longer one.
internal fun EntryDraft.setDueMonth(index:Int,now:ZonedDateTime) {
    if(wantedDay==0)wantedDay=dueShown(now).dayOfMonth
    val month=YearMonth.of(Math.floorDiv(index,12),Math.floorMod(index,12)+1)
    placeDue(month.atDay(minOf(wantedDay,month.lengthOfMonth())),now)
}
internal fun EntryDraft.setDueYear(year:Int,now:ZonedDateTime)=setDueMonth(year*12+dueShown(now).monthValue-1,now)
// The hour and the minutes never move the day. A time that has passed today becomes the soonest one left.
private fun EntryDraft.setDueTime(hour:Int,minute:Int,now:ZonedDateTime) {
    val clock=now.toLocalDateTime()
    val day=maxOf(dueShown(now).toLocalDate(),firstDay(clock))
    val times=listOf(minute)+minuteStops
    wantedTime=(hour..23).firstNotNullOf { h -> times.map { LocalTime.of(h,it) }.firstOrNull { day.atTime(it)>clock } }
    timeSet=true
    placeDue(day,now)
}
// The chosen minutes return after the wheel has turned past hours that had no room for them.
internal fun EntryDraft.setDueHour(hour:Int,now:ZonedDateTime) {
    if(minuteSet && wantedMinute==null)wantedMinute=dueShown(now).minute
    setDueTime(hour,wantedMinute ?: if(hour==23)59 else 0,now)
}
internal fun EntryDraft.setDueMinute(minute:Int,now:ZonedDateTime) { minuteSet=true;wantedMinute=minute;setDueTime(dueShown(now).hour,minute,now) }
internal fun EntryDraft.clearDue(now:ZonedDateTime) {
    deadline="";fail=false
    timeSet=false;minuteSet=false;wantedTime=null;wantedDay=0;wantedMinute=null
    clearRepeat(now)
}

internal fun EntryDraft.setRepeat(next:String,count:Int,now:ZonedDateTime) {
    if(deadline.isEmpty())placeDue(firstDay(now.toLocalDateTime()),now)
    unit=next
    every=count.coerceIn(1,repeatLimits.getValue(next)).toString()
    fitReminders(now.toInstant())
}
internal fun EntryDraft.clearRepeat(now:ZonedDateTime) { unit="";every="1";wantedEvery=0;fitReminders(now.toInstant()) }

// Whole minutes left for a reminder before this moment.
private fun minutesLeft(due:Instant,now:Instant)=((Duration.between(now,due).seconds+59)/60-1).coerceIn(0,Int.MAX_VALUE.toLong()).toInt()
internal fun EntryDraft.reminderRoom(now:ZonedDateTime)=minutesLeft(dueShown(now).atZone(now.zone).toInstant(),now.toInstant())
// A reminder for a time that has passed steps aside. A repeating quest still needs it on its later days.
internal fun EntryDraft.fitReminders(now:Instant) {
    val room=if(deadline.isEmpty())-1 else if(unit.isNotEmpty())Int.MAX_VALUE else minutesLeft(instant(deadline),now)
    val (kept,left)=(alarms+aside).partition { it.value("type")!="before" || it.optInt("min")<=room }
    if(left.isEmpty() && aside.isEmpty())return
    alarms=kept
    aside=left
}
internal fun EntryDraft.dropReminder(rule:JSONObject) {
    messages.remove(rule.value("id"))
    soundsByRule.remove(rule.value("id"))
    alarms=alarms.filter { it!==rule }
}
// Changes only the time of the edited reminder, so its sound, message and audience stay.
internal fun EntryDraft.putReminder(minutes:Int,now:ZonedDateTime) {
    if(deadline.isEmpty())placeDue(firstDay(now.toLocalDateTime()),now)
    val old=reminding
    val next=old?.let { JSONObject(it.toString()) } ?: JSONObject().put("id",java.util.UUID.randomUUID().toString()).put("type","before")
        .put("only",false).put("sound","default").put("loop",false)
    next.put("min",minutes)
    alarms=if(alarms.any { it===old })alarms.map { if(it===old)next else it } else alarms+next
    reminding=next
}
// An hour before, or less when the deadline is closer than that.
internal fun EntryDraft.firstReminder(now:ZonedDateTime) {
    val room=reminderRoom(now)
    if(room>0)putReminder((if(room>=60)RemindSpan.HOURS else RemindSpan.MINUTES).suggest(room,emptySet()),now)
}
// Two plain reminders for the same time are one.
internal fun EntryDraft.tidyReminders() {
    val seen=HashSet<List<Any>>()
    val twice=alarms.filter { it.value("type")=="before" && it.value("sound")!="custom" && messages.value(it.value("id")).isBlank() &&
        !seen.add(listOf(it.optInt("min"),it.optBoolean("only"),it.value("sound"))) }
    twice.forEach(::dropReminder)
}

// Minutes, hours or days. Each range also reaches the nearest value of its neighbors, which leads over to them.
internal enum class RemindSpan(val minutes:Int,val most:Int,private val steps:List<Int>,private val first:List<Int>) {
    MINUTES(1,59,listOf(1,2,5,10,15),listOf(10,5,15,30,20)),
    HOURS(60,23,listOf(1,2,3,6),listOf(1,2,3,6,12)),
    DAYS(1440,30,listOf(1,2,7),listOf(1,2,3,7,14));
    private val before get()=values().getOrNull(ordinal-1)
    private val after get()=values().getOrNull(ordinal+1)
    fun largest(room:Int)=minOf(most,room/minutes)
    fun low()=if(before==null)1 else 0
    fun high(room:Int)=largest(room).let { if(it==most && after!=null && room>=after!!.minutes)it+1 else it }
    fun at(place:Int)=when {
        place<1 -> before!!.let { it.most*it.minutes }
        place>most && after!=null -> after!!.minutes
        else -> place*minutes
    }
    fun place(time:Int,room:Int)=(time/minutes).coerceIn(low(),maxOf(low(),high(room)))
    fun part(place:Int,room:Int)=if(high(room)<=low())1f else (place-low()).toFloat()/(high(room)-low())
    // The first choice when this range is tapped.
    fun suggest(room:Int,taken:Set<Int>)=(first.firstOrNull { it<=largest(room) && it*minutes !in taken } ?: 1)*minutes
    // Marks under the slider that leave each other enough space.
    fun ticks(room:Int):List<Int> {
        val top=high(room)
        val own=largest(room)
        val step=steps.firstOrNull { own/it.toFloat()<=5 } ?: steps.last()
        val from=if(before!=null).17f else .08f
        val to=if(top>own).86f else .91f
        val inner=(step until top step step).filter { part(it,room) in from..to }
        return (listOf(low())+inner+top).distinct()
    }
    companion object {
        fun of(time:Int)=if(time%1440==0)DAYS else if(time%60==0)HOURS else MINUTES
    }
}

// The number with its unit, in the form that fits "every", "before" and "after".
internal fun amountWord(unit:String,n:Int,pl:Boolean):String {
    if(!pl)return if(n==1)unit else unit+"s"
    val (one,few,many)=when(unit) {
        "minute" -> listOf("minutę","minuty","minut")
        "hour" -> listOf("godzinę","godziny","godzin")
        "day" -> listOf("dzień","dni","dni")
        "week" -> listOf("tydzień","tygodnie","tygodni")
        "month" -> listOf("miesiąc","miesiące","miesięcy")
        else -> listOf("rok","lata","lat")
    }
    return if(n==1)one else if(n%10 in 2..4 && n%100 !in 12..14)few else many
}
internal fun amountLabel(unit:String,n:Int,pl:Boolean)="$n "+amountWord(unit,n,pl)
internal fun ruleLabel(unit:String,n:Int,pl:Boolean)=(if(pl)"Co " else "Every ")+if(n==1)amountWord(unit,1,pl) else amountLabel(unit,n,pl)
internal fun timeBefore(minutes:Int,pl:Boolean,short:Boolean=false):String {
    val span=RemindSpan.of(minutes)
    val n=minutes/span.minutes
    return if(short && span==RemindSpan.MINUTES)"$n min" else amountLabel(span.name.lowercase().dropLast(1),n,pl)
}

private fun LocalDate.text(pattern:String,pl:Boolean):String {
    val locale=if(pl)Locale.forLanguageTag("pl") else Locale.ENGLISH
    return format(DateTimeFormatter.ofPattern(pattern,locale)).replace(".","").replaceFirstChar { it.titlecase(locale) }
}
internal fun monthName(index:Int,pl:Boolean)=LocalDate.of(2024,Math.floorMod(index,12)+1,1).text("LLL",pl)
// The year shows only for days far from now.
internal fun shortDay(date:LocalDate,today:LocalDate,pl:Boolean,year:Boolean=kotlin.math.abs(ChronoUnit.DAYS.between(today,date))>330):String=
    date.text(if(year)"d MMM yyyy" else "EEE d MMM",pl)
internal fun clockText(time:LocalDateTime):String=time.format(DateTimeFormatter.ofPattern("HH:mm"))
// In the form the hour always shows, because it is always set.
internal fun dueText(at:LocalDateTime,today:LocalDate,pl:Boolean):String=when(at.toLocalDate()) {
    today -> if(pl)"Dzisiaj" else "Today"
    today.plusDays(1) -> if(pl)"Jutro" else "Tomorrow"
    else -> shortDay(at.toLocalDate(),today,pl)
}+", "+clockText(at)
