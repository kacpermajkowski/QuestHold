// Scrolling and tap targets need the rendered editor. This suite checks the choices it offers.
package app.questhold

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class EntryPickerTest {
    private val group=JSONObject("""{
        "keeper":"k",
        "members":[
            {"person":"k","nickname":"Keeper","status":"active"},
            {"person":"a","nickname":"Adam","status":"active","roles":["x"]},
            {"person":"b","nickname":"Basia","status":"active"},
            {"person":"c","nickname":"Cezary","status":"left","roles":["x"]}
        ],
        "roles":[{"id":"d","title":"Default","priority":0},{"id":"x","title":"Team","priority":1}]
    }""")

    @Test fun questsUseCurrentRoleMembershipAndAlwaysIncludeKeeper() {
        val audience=EntryAudience(group)
        assertEquals(setOf("k","a","b"),audience.questees("").keys)
        assertEquals(setOf("k","a"),audience.questees("x").keys)
        assertTrue(audience.questees("deleted").isEmpty())
        assertEquals(setOf("x"),audience.roles.keys)
        group.getJSONArray("members").getJSONObject(1).remove("roles")
        assertEquals(setOf("k"),EntryAudience(group).questees("x").keys)
    }

    @Test fun privateQuestNamesTheOnlyOtherPersonWhoSeesIt() {
        val audience=EntryAudience(group)
        assertEquals("a",audience.privateWith("k","k","a"))
        assertEquals("k",audience.privateWith("a","a","k"))
        assertEquals("a",audience.privateWith("k","a","k"))
        assertEquals("a",audience.privateWith("k","a","a"))
        assertNull(audience.privateWith("k","k","k"))
        assertNull(audience.privateWith("a","a","a"))
        assertNull(audience.privateWith("k","k",""))
        // The Keeper sees it too, so it is not only between two people.
        assertNull(audience.privateWith("a","a","b"))
        assertNull(audience.privateWith("k","a","b"))
        assertNull(audience.privateWith("k","k","c"))
    }

    @Test fun largeListsKeepSelectionAndAnyoneReachableWithoutHidingOtherMatches() {
        val values=(1..1024).associate { it.toString() to "Łukasz $it" }+("" to "Anyone")
        assertEquals(listOf("900","","1"),matchingChoices(values,"900","").take(3))
        assertEquals(listOf("1023","102","1020","1021","1022","1024"),matchingChoices(values,"1023"," łukASZ 102 "))
        assertTrue(matchingChoices(values,"900","nobody").isEmpty())
    }

    @Test fun numbersStayWithinTheSliderAndNoEndGivesWay() {
        assertEquals(listOf("30","14","","5"),listOf("99","14","","∞5").map { amountText(it,30) })
        assertEquals("",amountText(ENDLESS,30))
    }
}
