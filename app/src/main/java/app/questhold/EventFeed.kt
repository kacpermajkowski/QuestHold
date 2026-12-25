package app.questhold

import org.json.JSONObject
import java.time.Instant

// Live entries are always complete. Retired revisions arrive in pages, newest first. The cursor is null at the end.
internal class EventFeed(val entries:List<Entry> = emptyList(),val hidden:List<JSONObject> = emptyList(),
                         val version:String="",val pages:Int=0,val cursor:ChatCursor?=null) {
    // An event is never newer than the moment its revision was retired, so events after the cursor are complete.
    val horizon=cursor?.let { java.time.OffsetDateTime.parse(it.sent).toInstant() }
    fun covers(since:Instant?)=horizon==null || since==null || horizon<since
    fun letters(me:String,defaultRole:String?,names:Map<String,String>,pl:Boolean,limit:Int,
                now:Instant=Instant.now()):List<Letter> {
        fun t(polish:String,english:String)=if(pl)polish else english
        val current=entries.filterNot { it.row.has("revision") }
        val active=current.map { it.id }.toSet()
        val system=entries.flatMap { e->
            val role=if(e.row.value("visibility")=="role")e.row.value("audience").takeUnless { it==defaultRole }.orEmpty() else ""
            fun event(tag:String,time:String,description:String):Letter {
                val raw=JSONObject().put("id",e.id+"/"+tag+"/"+time).put("sent",time).put("name","QuestHold")
                    .put("system",true).put("entry",e.id).put("role",role).put("access",true).put("removed",e.id !in active)
                if(e.clear==null) return Letter(raw,null,null)
                val detail=when {
                    tag=="new" -> listOfNotNull(names[e.recipient],localTime(e.row.value("deadline"),pl))
                    tag=="end" -> listOfNotNull(names[e.row.value("completed_by")])
                    else -> emptyList()
                }.filter { it.isNotBlank() }.joinToString(" · ")
                val text=description+" · "+e.title+if(detail.isBlank()) "" else "\n"+detail
                return Letter(raw,JSONObject().put("text",text),null)
            }
            buildList {
                if(e.row.value("revision_since").isBlank()) add(event("new",e.row.value("created"),t("Dodano zadanie","Quest created")))
                if(e.closed) add(event("end",e.row.value("changed"),when(e.state){
                    "done"->t("Wykonano","Completed");"late"->t("Wykonano po terminie","Completed late")
                    "failed"->t("Porażka","Failed");else->t("Anulowano","Cancelled")
                }))
                for(reminder in e.chatReminders(me,limit,now)) add(event(reminder.id,reminder.time.toString(),reminder.text))
            }
        }
        return system+hidden.map {
            Letter(JSONObject(it.toString()).put("system",true).put("access",false),null,null)
        }
    }
}
