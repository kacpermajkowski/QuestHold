package app.questhold

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class RoleAccessTest {
    private fun role(id:String,rank:Int,send:Boolean?)=JSONObject().put("id",id).put("title",id)
        .put("priority",rank).put("rules",JSONObject().put("send",send))
    private fun member(vararg ids:String)=JSONObject().put("roles",org.json.JSONArray(ids.toList()))

    @Test fun explicitDecisionWinsByPriorityRegardlessOfInputOrder() {
        val roles=listOf(role("default",0,true),role("other",4,true),role("low",1,true),
            role("unset",3,null),role("deny",2,false))
        val denied=MemberAccess(roles,member("low","deny","unset"),false)
        assertEquals(PermissionSource(false,"deny"),denied.resolve("send"))
        assertEquals(PermissionSource(true,"other"),MemberAccess(roles,member("deny","other"),false).resolve("send"))
        assertEquals(PermissionSource(true,"default"),MemberAccess(roles,member("unset"),false).resolve("send"))
        assertEquals(PermissionSource(true,"Keeper"),MemberAccess(roles,member("deny"),true).resolve("send"))
        assertFalse(denied.resolve("loop").allowed)
    }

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
