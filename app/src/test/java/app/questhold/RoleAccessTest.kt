package app.questhold

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class RoleAccessTest {
    @Test fun searchGroupsAndNamesInBothLanguages() {
        val all=permissionGroups("").values.flatten()
        assertEquals(permissions.size,all.map { it.key }.distinct().size)
        assertEquals(permissions.toSet(),all.toSet())
        assertEquals(setOf("notify","lasting","sound","loop"),permissionGroups("Przypomnienia").values.flatten().map{it.key}.toSet())
        assertEquals("loop",permissionGroups("  LOOP sound ").values.flatten().single().key)
        assertTrue(permissionGroups("no such permission").isEmpty())
        val person=JSONObject().put("nickname","Łukasz")
        assertTrue(person.matchesMember(" łUK "))
        assertFalse(person.matchesMember("Ola"))
    }
}
