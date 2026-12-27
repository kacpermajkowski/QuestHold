package app.questhold

import org.json.JSONObject
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

// Live entries are always complete. Retired revisions arrive in pages, newest first. The cursor is null at the end.
internal class EventFeed(val entries:List<Entry> = emptyList(),val hidden:List<JSONObject> = emptyList(),
                         val version:String="",val pages:Int=0,val cursor:ChatCursor?=null) {
    // An event is never newer than the moment its revision was retired, so events after the cursor are complete.
    val horizon=cursor?.let { java.time.OffsetDateTime.parse(it.sent).toInstant() }
    fun covers(since:Instant?)=horizon==null || since==null || horizon<since
    fun letters(defaultRole:String?,names:Map<String,String>,pl:Boolean):List<Letter> {
        fun t(polish:String,english:String)=if(pl)polish else english
        // A deleted day of a series is in the history already.
        val entries=entries.filterNot { it.removed }
        val current=entries.filterNot { it.row.has("revision") }
        val active=current.map { it.id }.toSet()
        // An edit keeps the missed deadline, so every later revision repeats it. The oldest one shows the quest as it was then.
        val missed=entries.filter { it.row.value("overdue_at").isNotBlank() }.associateBy { it.id to instant(it.row.value("overdue_at")) }.values.toSet()
        val system=entries.flatMap { e->
            val role=if(e.row.value("visibility")=="role")e.row.value("audience").takeUnless { it==defaultRole }.orEmpty() else ""
            fun event(tag:String,time:String,state:String=tag):Letter {
                val raw=JSONObject().put("id",e.id+"/"+tag+"/"+time).put("sent",time).put("name","Ganek")
                    .put("system",true).put("entry",e.id).put("role",role).put("access",true).put("removed",e.id !in active)
                if(e.clear==null) return Letter(raw,null,null)
                val person=if(tag=="end")e.row.value("completed_by") else e.recipient
                val name=names[person].orEmpty()
                val due=if(tag=="new")localTime(e.row.value("deadline"),pl) else ""
                val detail=listOf(name,if(due.isBlank())"" else t("termin ","due ")+due).filter { it.isNotBlank() }.joinToString(" · ")
                val text=eventLabel(state,pl)+" · "+e.title+if(detail.isBlank()) "" else "\n"+detail
                // The text is for search and screen readers. EventLine draws the parts, and its details use the rest.
                val parts=JSONObject().put("state",state).put("title",e.title).put("person",person).put("name",name)
                for(key in listOf("creator","recipient","deadline","overdue_at","completed_by","done_by")) parts.put(key,e.row.value(key))
                return Letter(raw,JSONObject().put("text",text).put("event",parts),null)
            }
            buildList {
                if(e.row.value("revision_since").isBlank()) add(event("new",e.row.value("created")))
                // A quest that failed at its deadline says so once.
                if(e in missed && !(e.state=="failed" && instant(e.row.value("changed"))==instant(e.row.value("overdue_at"))))
                    add(event("overdue",e.row.value("overdue_at")))
                if(e.closed) add(event("end",e.row.value("changed"),e.state))
            }
        }
        return system+hidden.map {
            Letter(JSONObject(it.toString()).put("system",true).put("access",false),null,null)
        }
    }
}

internal fun eventLabel(state:String,pl:Boolean)=when(state) {
    "new" -> if(pl)"Dodano zadanie" else "Quest added"
    "overdue" -> if(pl)"Minął termin zadania" else "Quest overdue"
    "done" -> if(pl)"Wykonano zadanie" else "Quest done"
    "late" -> if(pl)"Wykonano zadanie po terminie" else "Quest done late"
    "failed" -> if(pl)"Zadanie zakończone porażką" else "Quest failed"
    else -> if(pl)"Anulowano zadanie" else "Quest cancelled"
}

// The hour under the title of an event.
internal fun Letter.eventHour(pl:Boolean,zone:ZoneId=ZoneId.systemDefault()):String=
    sentAt.atZone(zone).format(DateTimeFormatter.ofPattern("HH:mm"))+
        if(payload?.optJSONObject("event")?.value("state")!="late")"" else if(pl)" · po terminie" else " · late"

// A row of the details of an event. With a person, the value is their name.
internal data class EventFact(val label:String,val value:String,val person:String="",val alert:Boolean=false)
// Only what is known: a quest may have no deadline or be for anyone, and people leave.
internal fun Letter.eventFacts(names:Map<String,String>,pl:Boolean,today:LocalDate,zone:ZoneId=ZoneId.systemDefault()):List<EventFact> {
    val event=payload?.optJSONObject("event") ?: return emptyList()
    fun t(polish:String,english:String)=if(pl)polish else english
    fun person(label:String,key:String)=event.value(key).let { EventFact(label,names[it].orEmpty(),it) }
    fun deadline(time:String,alert:Boolean=false)=EventFact(t("Termin","Deadline"),dueLabel(time,today,pl,zone),alert=alert)
    val at=sentAt.atZone(zone)
    val time=EventFact(t("Kiedy","When"),dayLabel(at.toLocalDate(),today,pl)+", "+at.format(DateTimeFormatter.ofPattern("HH:mm")))
    val creator=person(t("Dodane przez","Added by"),"creator")
    val recipient=person(t("Dla","For"),"recipient")
    val due=event.value("deadline")
    return when(event.value("state")) {
        "new" -> listOf(time,creator,recipient,deadline(due))
        "overdue" -> listOf(deadline(event.value("overdue_at"),true),recipient,creator)
        "done","late" -> buildList {
            // A deadline moved after it was missed can be later than the end. The quest is late because of the missed one.
            val late=event.value("state")=="late"
            val missed=if(late && (due.isBlank() || instant(due)>=sentAt))event.value("overdue_at") else due
            add(time)
            add(deadline(missed))
            if(late && missed.isNotBlank()) {
                // Counted between the minutes on screen.
                val minutes=Duration.between(instant(missed).truncatedTo(ChronoUnit.MINUTES),sentAt.truncatedTo(ChronoUnit.MINUTES)).toMinutes()
                add(EventFact(t("Spóźnienie","Late by"),if(minutes>0)durationLabel(minutes) else t("mniej niż minuta","under a minute")))
            }
            add(person(t("Wykonane przez","Done by"),"completed_by"))
            if(event.value("done_by")!=event.value("completed_by")) add(person(t("Oznaczone przez","Marked by"),"done_by"))
        }
        else -> listOf(time,deadline(due),recipient,creator)
    }.filter { it.value.isNotBlank() }
}

// Whether a quest event starts or ends the frame it shares with the events next to it.
internal data class EventEdges(val first:Boolean,val last:Boolean)
private val Letter.isEvent get()=raw.optBoolean("system") && payload!=null
// The list is newest first. Events of one day with nothing between them share a frame.
internal fun List<Letter>.eventEdges(index:Int,zone:ZoneId):EventEdges {
    fun day(m:Letter)=m.sentAt.atZone(zone).toLocalDate()
    fun joins(other:Int)=getOrNull(other)?.let { it.isEvent && day(it)==day(this[index]) }==true
    return EventEdges(!joins(index+1),!joins(index-1))
}
