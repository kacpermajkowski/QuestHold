package app.questhold

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.ZoneId

class EntrySearchTest {
    private val people=mapOf("a" to "Maja","b" to "Piotr","c" to "Łukasz")
    private fun item(id:String,changed:String="",readable:Boolean=true):Entry {
        val row=JSONObject().put("id",id).put("state","done").put("config",JSONObject()).put("changed",changed)
            .put("giver","a").put("recipient","b").put("completed_by","c")
        val payload=JSONObject().put("title","Groceries")
        payload.putDescription(listOf(Bubble("Kupić jabłka"),Bubble(file=JSONObject().put("name","przepis.pdf"))))
        return Entry(row,payload.takeIf { readable },null)
    }

    @Test fun searchesVisibleContentAndPeople() {
        val quest=item("q")
        for(term in listOf(" GROCER ","jabŁka","pis.PDF","maja","piotr","łuk","  "))
            assertTrue(term,quest.matchesSearch(term,people))
        assertFalse(quest.matchesSearch("Coffee",people))
        assertFalse(item("q",readable=false).matchesSearch("maja",people))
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
