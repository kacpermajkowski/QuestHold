package app.questhold

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.ZonedDateTime
import java.time.Instant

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

    @Test fun manualObligationsExcludeBothCreatorAndGiver() {
        val audience=EntryAudience(group)
        assertEquals(setOf("b"),audience.recipients("k","a").keys)
        assertEquals(setOf("a","b"),audience.recipients("k","k").keys)
    }

    @Test fun largeListsKeepSelectionAndAnyoneReachableWithoutHidingOtherMatches() {
        val values=(1..1024).associate { it.toString() to "Łukasz $it" }+("" to "Anyone")
        assertEquals(listOf("900","","1"),matchingChoices(values,"900","").take(3))
        assertEquals(listOf("1023","102","1020","1021","1022","1024"),matchingChoices(values,"1023"," łukASZ 102 "))
        assertTrue(matchingChoices(values,"900","nobody").isEmpty())
    }

    @Test fun tomorrowKeepsLocalTimeWhileOneHourUsesElapsedTime() {
        val start=ZonedDateTime.parse("2026-03-28T15:15:00+01:00[Europe/Warsaw]")
        assertEquals("2026-03-29T13:15:00Z",quickDeadline(start,true))
        val beforeGap=start.plusHours(10)
        assertEquals(beforeGap.toInstant().plusSeconds(3600),Instant.parse(quickDeadline(beforeGap,false)))
    }
}
