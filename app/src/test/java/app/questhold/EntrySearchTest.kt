package app.questhold

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.ZoneId

class EntrySearchTest {
    private val people=mapOf("a" to "Maja","b" to "Piotr","c" to "Łukasz")
    private fun item(id:String,changed:String="",parent:String="",readable:Boolean=true):Entry {
        val row=JSONObject().put("id",id).put("kind",if(parent=="") "quest" else "reward")
            .put("parent",parent).put("state","done").put("config",JSONObject()).put("changed",changed)
            .put("giver","a").put("recipient","b").put("completed_by","c")
        val payload=JSONObject().put("title",if(parent=="") "Groceries" else "Old list")
            .put("reward","Coffee")
        payload.putDescription(listOf(Bubble("Kupić jabłka"),Bubble(file=JSONObject().put("name","przepis.pdf"))))
        return Entry(row,payload.takeIf { readable },null)
    }

    @Test fun searchesVisibleContentAndPeople() {
        val quest=item("q")
        val links=EntryLinks(listOf(quest))
        for(term in listOf(" GROCER ","jabŁka","pis.PDF","maja","piotr","łuk","  "))
            assertTrue(term,quest.matchesSearch(term,people,links))
        assertFalse(quest.matchesSearch("Coffee",people,links))
        assertFalse(item("q",readable=false).matchesSearch("maja",people,links))
    }

    @Test fun generatedRewardsNeverSearchAnObsoleteSnapshot() {
        val reward=item("r",parent="q")
        val links=EntryLinks(listOf(reward,item("q")))
        assertTrue(reward.matchesSearch("coffee",people,links))
        assertTrue(reward.matchesSearch("groceries",people,links))
        for(term in listOf("Old list","jabłka","pdf","Łukasz"))
            assertFalse(term,reward.matchesSearch(term,people,links))
        val hidden=EntryLinks(listOf(reward,item("q",readable=false)))
        assertFalse(reward.matchesSearch("Groceries",people,hidden))
    }

    @Test fun archiveUsesLocalMonthsAndSortsByActualTime() {
        val a=item("1","2026-01-31T23:30:00Z")
        val b=item("2","2026-01-31T23:50:00+01:00")
        val c=item("3","2026-02-01T00:10:00+01:00")
        val groups=archiveMonths(listOf(b,c,a),ZoneId.of("Europe/Warsaw"))
        assertEquals(listOf("February 2026","January 2026"),groups.map { it.label(false) })
        assertEquals("Luty 2026",groups.first().label(true))
        assertEquals(listOf(a,c),groups.first().items)
        assertEquals(listOf(b),groups.last().items)
    }
}
