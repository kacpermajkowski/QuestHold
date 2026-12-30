// Server pagination is outside the local archive search, which takes loaded entries.
package app.questhold

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.ZoneId

class EntrySearchTest {

    @Test fun archiveGroupsTheSameInstantByViewerZoneAndPreservesTies() {
        val early=item("first","2023-12-31T23:59:59.999Z")
        val midnight=item("second","2024-01-01T00:00:00Z")
        val tie=item("third","2023-12-31T19:00:00-05:00")
        val input=listOf(tie,early,midnight)
        val utc=archiveMonths(input,ZoneId.of("UTC"))
        assertEquals(listOf("January 2024","December 2023"),utc.map { it.label(false) })
        assertEquals(listOf(tie,midnight),utc.first().items)
        for((zone,month) in mapOf("Pacific/Kiritimati" to "January 2024","Pacific/Pago_Pago" to "December 2023")) {
            val archive=archiveMonths(input,ZoneId.of(zone)).single()
            assertEquals(month,archive.label(false))
            assertEquals(listOf(tie,midnight,early),archive.items)
        }
        assertEquals(listOf(tie,early,midnight),input)
        assertTrue(archiveMonths(emptyList(),ZoneId.of("UTC")).isEmpty())
    }

    @Test fun losingAKeyOrAPersonHidesTheirSearchTermsWithoutRemovingTheRow() {
        val row=item("private-id")
        val locked=row.copy(clear=null)
        val names=mapOf("a" to "Łucja 🌱","b" to "李","c" to "لينا")
        for(term in listOf("łUCJA 🌱","李","لينا")) {
            assertTrue(row.matchesSearch(term,names))
            assertFalse(locked.matchesSearch(term,names))
            assertFalse(row.matchesSearch(term,emptyMap()))
        }
        assertTrue(locked.matchesSearch("\u2003\t",names))
        assertFalse(row.matchesSearch("private-id",names))
        assertFalse(locked.matchesSearch("jabłka",names))
    }

    private val people=mapOf("a" to "Maja","b" to "Piotr","c" to "Łukasz")
    private fun item(id:String,changed:String="",readable:Boolean=true):Entry {
        val row=JSONObject().put("id",id).put("state","done").put("config",JSONObject()).put("changed",changed)
            .put("giver","a").put("recipient","b").put("completed_by","c")
        val payload=JSONObject().put("title","Groceries").put("desc","Kupić jabłka")
        return Entry(row,payload.takeIf { readable },null)
    }

    @Test fun searchesVisibleContentAndPeople() {
        val quest=item("q")
        for(term in listOf(" GROCER ","jabŁka","maja","piotr","łuk","  "))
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
