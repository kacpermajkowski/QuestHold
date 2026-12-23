package app.questhold

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

// Changing the person or the day of a quest without its form. The content is encrypted again, so both are full edits.
internal enum class MoveProblem { PENALTY_PERSON, PENALTY_DAY, PRIVATE_PERSON, ROLE, OTHER;
    fun text(pl:Boolean)=when(this) {
        PENALTY_PERSON -> if(pl)"Kara wymaga osoby" else "A penalty needs a person"
        PENALTY_DAY -> if(pl)"Kara wymaga dnia" else "A penalty needs a day"
        PRIVATE_PERSON -> if(pl)"Prywatne zadanie wymaga osoby" else "A private quest needs a person"
        ROLE -> if(pl)"Ta osoba nie ma roli, dla której jest zadanie" else "This person lacks the role this quest is for"
        OTHER -> if(pl)"Najpierw popraw zadanie w edycji" else "Edit the quest first to fix it"
    }
}

private fun Entry.draft(me:String)=EntryDraft(DraftKey(me,row.value("h"),"quest"),this,false)
private fun EntryDraft.dropAlarms(match:(org.json.JSONObject)->Boolean) {
    alarms.filter(match).forEach { messages.remove(it.value("id"));soundsByRule.remove(it.value("id")) }
    alarms=alarms.filterNot(match)
}

// A penalty is given once. After that its text only matters for a later repetition.
internal fun EntryDraft.dropSpentPenalty(quest:Entry) {
    if(!quest.row.optBoolean("overdue")) return
    val later=quest.cfg.value("unit").isNotEmpty() && !quest.row.optBoolean("renewed")
    if(target.isBlank() || deadline.isBlank() || target!=quest.recipient && !later) penalty=""
}

internal fun Entry.handedTo(person:String,me:String)=draft(me).apply {
    target=person
    if(person.isBlank()) dropAlarms { it.optBoolean("only") }
    dropSpentPenalty(this@handedTo)
}

// Keeps the time of day. Without one, or when it has already passed, the quest is due by the end of the day.
internal fun dueOn(day:LocalDate,time:LocalTime?,now:Instant,zone:ZoneId):String {
    val due=day.atTime(time ?: ANY_TIME).atZone(zone).toInstant()
    return (if(due>now) due else day.atTime(ANY_TIME).atZone(zone).toInstant()).toString()
}

internal fun Entry.movedTo(day:LocalDate?,me:String,now:Instant,zone:ZoneId)=draft(me).apply {
    val time=deadline.takeIf { it.isNotBlank() }?.let { instant(it).atZone(zone).toLocalTime() }
    deadline=if(day==null) "" else dueOn(day,time,now,zone)
    if(day==null) { fail=false;dropAlarms { it.value("type")=="before" } }
    dropSpentPenalty(this@movedTo)
}

internal fun EntryDraft.check(current:Entry?,me:String,audience:EntryAudience,canRemind:Boolean=true)=
    EntryCheck(this,current,me,audience.people.keys,audience.roles.keys,
        if(key.kind=="quest")audience.questees(if(visibility=="role")role else "").keys else audience.recipients(me,giver).keys,canRemind)

internal fun EntryCheck.moveProblem():MoveProblem? = when {
    ok -> null
    missingPenalty -> if(noPerson)MoveProblem.PENALTY_PERSON else MoveProblem.PENALTY_DAY
    missingPerson -> MoveProblem.PRIVATE_PERSON
    invalidTarget -> MoveProblem.ROLE
    else -> MoveProblem.OTHER
}

// What the giver must know before a quest changes hands.
internal class Handover(val quest:Entry,val person:String,val penalty:Entry?,val reward:String,val own:Boolean,val confirm:()->Unit)

internal fun Entry.handover(person:String,links:EntryLinks,personal:Boolean,confirm:()->Unit)=Handover(this,person,
    links.outcome(this,"penalty"),stake("reward",links)?.takeIf { it.lost }?.text.orEmpty(),
    personal && (cfg.optBoolean("reward") || cfg.optBoolean("penalty")),confirm)
