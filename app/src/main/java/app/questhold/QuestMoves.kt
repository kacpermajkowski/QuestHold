package app.questhold

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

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

// Keeps the time of day. Without one, or when it has already passed, the quest is due by the end of the day.
internal fun dueOn(day:LocalDate,time:LocalTime?,now:Instant,zone:ZoneId):String {
    val due=day.atTime(time ?: ANY_TIME).atZone(zone).toInstant()
    return (if(due>now) due else day.atTime(ANY_TIME).atZone(zone).toInstant()).toString()
}

internal fun Entry.movedTo(day:LocalDate?,me:String,now:Instant,zone:ZoneId)=draft(me).apply {
    val time=deadline.takeIf { it.isNotBlank() }?.let { instant(it).atZone(zone).toLocalTime() }
    deadline=if(day==null) "" else dueOn(day,time,now,zone)
    if(day==null) { fail=false;alarms=emptyList() }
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

// What the giver must know before a quest changes hands.
internal class Handover(val quest:Entry,val person:String,val confirm:()->Unit)
