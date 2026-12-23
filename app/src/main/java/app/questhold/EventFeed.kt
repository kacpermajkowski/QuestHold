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
        val links=EntryLinks(current)
        val readableQuests=entries.filter { it.kind=="quest" && it.clear!=null }.map { it.id }.toSet()
        val system=entries.filter{it.kind=="quest" || it.kind=="penalty"}.flatMap { e->
            val role=if(e.row.value("visibility")=="role")e.row.value("audience").takeUnless { it==defaultRole }.orEmpty() else ""
            fun event(tag:String,time:String,description:String):Letter {
                val raw=JSONObject().put("id",e.id+"/"+tag+"/"+time).put("sent",time).put("name","QuestHold")
                    .put("system",true).put("entry",e.id).put("kind",e.kind).put("role",role).put("access",true).put("removed",e.id !in active)
                if(e.clear==null) return Letter(raw,null,null)
                val detail=when {
                    e.kind=="penalty" && e.row.value("parent") in readableQuests ->
                        listOfNotNull(names[e.recipient],t("Przekroczony termin","Missed deadline"),e.clear.value("title"))
                    e.kind=="penalty" -> listOfNotNull(names[e.recipient],links.penaltyContext(e,pl))
                    tag=="new" || tag=="lost" -> listOfNotNull(names[e.recipient],localTime(e.row.value("deadline"),pl))
                    tag=="end" -> listOfNotNull(names[e.row.value("completed_by")])
                    else -> emptyList()
                }.filter { it.isNotBlank() }.joinToString(" · ")
                val text=description+" · "+e.title+if(detail.isBlank()) "" else "\n"+detail
                return Letter(raw,JSONObject().put("text",text),null)
            }
            buildList {
                if(e.row.value("revision_since").isBlank()) {
                    val caption=if(e.kind=="quest") t("Dodano zadanie","Quest created") else t("Nałożono karę","Penalty given")
                    add(event("new",e.row.value("created"),caption))
                }
                if(e.kind=="quest" && e.closed) add(event("end",e.row.value("changed"),when(e.state){
                    "done"->t("Wykonano","Completed");"late"->t("Wykonano po terminie","Completed late")
                    "failed"->t("Porażka","Failed");else->t("Anulowano","Cancelled")
                }))
                if(e.kind=="quest") {
                    for(reminder in e.chatReminders(me,limit,now)) {
                        add(event(reminder.id,reminder.time.toString(),reminder.text))
                    }
                }
                if(e.kind=="quest" && e.row.optBoolean("overdue") && !e.row.optBoolean("prior_loss") && e.cfg.optBoolean("reward")) {
                    val time=e.row.value("overdue_at").ifBlank { e.row.value("deadline").ifBlank { e.row.value("changed") } }
                    add(event("lost",time,t("Utracona nagroda","Reward lost")+" · "+e.clear?.value("reward").orEmpty()))
                }
            }
        }
        return system+hidden.map {
            Letter(JSONObject(it.toString()).put("system",true).put("access",false),null,null)
        }
    }
}
