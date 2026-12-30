// Role mutations need database permissions. This fixture checks local permission search.
package app.questhold

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class RoleAccessTest {
    @Test fun searchGroupsAndNamesInBothLanguages() {
        val all=permissionGroups("").values.flatten()
        assertEquals(permissions.size,all.map { it.key }.distinct().size)
        assertEquals(permissions.toSet(),all.toSet())
        assertEquals(setOf("notify"),permissionGroups("Przypomnienia").values.flatten().map{it.key}.toSet())
        assertEquals("notify",permissionGroups("  SET reminders ").values.flatten().single().key)
        assertTrue(permissionGroups("no such permission").isEmpty())
        val person=JSONObject().put("nickname","Łukasz")
        assertTrue(person.matchesMember(" łUK "))
        assertFalse(person.matchesMember("Ola"))
    }
}
