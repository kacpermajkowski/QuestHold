package app.questhold

import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId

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
        val system=entries.flatMap { e->
            val role=if(e.row.value("visibility")=="role")e.row.value("audience").takeUnless { it==defaultRole }.orEmpty() else ""
            fun event(tag:String,time:String,description:String):Letter {
                val raw=JSONObject().put("id",e.id+"/"+tag+"/"+time).put("sent",time).put("name","Ganek")
                    .put("system",true).put("entry",e.id).put("role",role).put("access",true).put("removed",e.id !in active)
                if(e.clear==null) return Letter(raw,null,null)
                val person=if(tag=="new")e.recipient else e.row.value("completed_by")
                val name=names[person].orEmpty()
                val due=if(tag=="new")e.row.value("deadline") else ""
                val detail=listOf(name,localTime(due,pl)).filter { it.isNotBlank() }.joinToString(" · ")
                val text=description+" · "+e.title+if(detail.isBlank()) "" else "\n"+detail
                // The text is for search, the record and screen readers. EventLine draws the parts.
                val parts=JSONObject().put("state",if(tag=="new")tag else e.state).put("title",e.title)
                    .put("person",person).put("name",name)
                return Letter(raw,JSONObject().put("text",text).put("event",parts),null)
            }
            buildList {
                if(e.row.value("revision_since").isBlank()) add(event("new",e.row.value("created"),t("Dodano zadanie","Quest created")))
                if(e.closed) add(event("end",e.row.value("changed"),when(e.state){
                    "done"->t("Wykonano","Completed");"late"->t("Wykonano po terminie","Completed late")
                    "failed"->t("Porażka","Failed");else->t("Anulowano","Cancelled")
                }))
            }
        }
        return system+hidden.map {
            Letter(JSONObject(it.toString()).put("system",true).put("access",false),null,null)
        }
    }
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
