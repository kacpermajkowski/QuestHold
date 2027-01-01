package app.questhold

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID

// Changing the person or the day of a quest without its form. The content is encrypted again, so both are full edits.
internal enum class MoveProblem { PRIVATE_PERSON, ROLE, OTHER;
    fun text(pl:Boolean)=when(this) {
        PRIVATE_PERSON -> if(pl)"Prywatne zadanie wymaga osoby" else "A private quest needs a person"
        ROLE -> if(pl)"Ta osoba nie ma roli, dla której jest zadanie" else "This person lacks the role this quest is for"
        OTHER -> if(pl)"Najpierw popraw zadanie w edycji" else "Edit the quest first to fix it"
    }
}

private fun Entry.draft(me:String)=EntryDraft(DraftKey(me,row.value("h")),this)

internal fun Entry.handedTo(person:String,me:String)=draft(me).apply { target=person }

// In the repeated hour the second occurrence can still be ahead when the first is over.
internal fun LocalDateTime.afterOverlap(now:Instant,zone:ZoneId):Instant {
    val time=atZone(zone)
    return if(time.toInstant()>now)time.toInstant() else time.withLaterOffsetAtOverlap().toInstant()
}

// Keeps the time of day. Without one, or when it has already passed, the quest is due by the end of the day.
internal fun dueOn(day:LocalDate,time:LocalTime?,now:Instant,zone:ZoneId):String {
    val due=day.atTime(time ?: ANY_TIME).afterOverlap(now,zone)
    return (if(due>now) due else day.atTime(ANY_TIME).atZone(zone).toInstant()).toString()
}

internal fun Entry.movedTo(day:LocalDate?,me:String,now:Instant,zone:ZoneId)=draft(me).apply {
    val time=deadline.takeIf { it.isNotBlank() }?.let { instant(it).atZone(zone).toLocalTime() }
    deadline=if(day==null) "" else dueOn(day,time,now,zone)
    if(day==null) { fail=false;alarms=emptyList() }
}

// Moves this day and the later ones. The schedule keeps its hour, also when this day was moved alone before or that hour has
// already passed today. "start" is then where the schedule begins, while the quest is due later. "lead" has what the later days have.
internal class LaterMove(val draft:EntryDraft,val start:String)
internal fun Entry.movedLater(day:LocalDate,lead:Entry?,me:String,now:Instant,zone:ZoneId):LaterMove {
    val time=instant(slot).atZone(zone).toLocalTime()
    val start=day.atTime(time).afterOverlap(now,zone).toString()
    val draft=draft(me).apply {
        // It lost these together with its deadline.
        if(deadline.isBlank() && lead!=null) { fail=lead.cfg.optBoolean("autoFail");alarms=lead.cfg.reminders() }
        deadline=dueOn(day,time,now,zone)
    }
    return LaterMove(draft,if(start==draft.deadline)"" else start)
}

// Says how much of its series an edit of this day changes. "rest" names the row that continues the series without this day.
internal fun EntryCommand.about(quest:Entry,span:Span,start:String=""):EntryCommand {
    if(span==Span.ONE)args.put("once",true).put("rest",UUID.randomUUID().toString())
    else args.put("scope",span.key).put("start",start.ifEmpty { null })
    args.nameDay(quest)
    return this
}

internal fun EntryDraft.check(current:Entry?,audience:EntryAudience)=
    EntryCheck(this,current,audience.people.keys,audience.roles.keys,
        audience.questees(if(visibility=="role")role else "").keys)

internal fun EntryCheck.moveProblem():MoveProblem? = when {
    ok -> null
    missingPerson -> MoveProblem.PRIVATE_PERSON
    invalidTarget -> MoveProblem.ROLE
    else -> MoveProblem.OTHER
}

// What the giver must know before a quest changes hands. "later" is who has the later days, when they can stay with that person.
internal class Handover(val quest:Entry,val person:String,val later:String?=null,val confirm:(Span)->Unit)
