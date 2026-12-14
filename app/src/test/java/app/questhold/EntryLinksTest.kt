package app.questhold

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class EntryLinksTest {
    private fun item(id:String,kind:String,parent:String="",readable:Boolean=true):Entry {
        val row=JSONObject().put("id",id).put("kind",kind).put("parent",parent)
            .put("state","active").put("config",JSONObject())
        val content=JSONObject().put("title",if(kind=="quest") "Live title" else "Old title")
            .put("penalty","Wash dishes").put("reward","Coffee").put("desc","Manual reason")
        return Entry(row,content.takeIf { readable },null)
    }

    @Test fun resolvesBothDirectionsById() {
        val quest=item("one","quest")
        val penalty=item("two","penalty","one")
        val reward=item("three","reward","one")
        val links=EntryLinks(listOf(quest,penalty,reward,item("four","quest")))
        assertSame(quest,links.source(reward))
        assertSame(quest,links.source(penalty))
        assertSame(penalty,links.outcome(quest,"penalty"))
        assertSame(reward,links.outcome(quest,"reward"))
        assertEquals("Missed deadline · Live title",links.penaltyContext(penalty,false))
    }

    @Test fun noLinksOrSnapshotTitleForUnavailableQuest() {
        val penalty=item("two","penalty","one")
        val quest=item("one","quest",readable=false)
        for(entries in listOf(listOf(quest,penalty),listOf(penalty))) {
            val links=EntryLinks(entries)
            assertNull(links.source(penalty))
            assertEquals("Przekroczony termin",links.penaltyContext(penalty,true))
        }
        val manual=item("three","penalty")
        val links=EntryLinks(listOf(manual,item("four","reward","one",false)))
        assertNull(links.source(manual))
        assertNull(links.outcome(quest,"reward"))
        assertEquals("Manual reason",links.penaltyContext(manual,false))
    }
}
