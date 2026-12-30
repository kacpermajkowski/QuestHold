// Database authorization requires real RPCs and is checked in the SQL suites.
package app.questhold

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class HoldAccessTest {

    @Test fun membershipInALowerRoleStillProtectsItFromSelfDelegation() {
        val own=role("admin",1)
        val actor=access("me","assign" to 4,"rules" to 4,"editRole" to 4,"deleteRole" to 4,
            "reorder" to 4,"kick" to 4,"pin" to 4)
        for(enabled in listOf(true,false)) assertFalse(actor.canAssign(own,"ann",enabled))
        assertFalse(actor.canDelete(own))
        assertFalse(actor.canSetRule(own,"kick"))
        assertFalse(actor.canEdit(own))
        assertFalse(actor.canMoveUp(own,helper))
        assertTrue(actor.canEdit(helper))
    }

    @Test fun losingTheTargetRoleWhileWritingDoesNotWidenAQuestAudience() {
        val draft=EntryDraft(DraftKey("me","h"),null).apply {
            title="Where?";description="秘密";role="helper";visibility="role";target="ann"
        }
        fun audience(status:String,inRole:Boolean,exists:Boolean=true)=EntryAudience(JSONObject()
            .put("keeper","boss").put("roles",JSONArray(if(exists)listOf(helper) else emptyList<JSONObject>()))
            .put("members",JSONArray(listOf(person("boss","active"),person("me","active"),
                if(inRole)person("ann",status,"helper") else person("ann",status)))))
        assertTrue(draft.check(null,audience("active",true)).ok)
        for(status in listOf("pending","banned","left","active")) {
            val current=audience(status,status!="active")
            assertEquals(MoveProblem.ROLE,draft.check(null,current).moveProblem())
            assertEquals(setOf("boss"),current.questees("helper").keys)
        }
        assertTrue(draft.check(null,audience("active",true,false)).missingRole)
        assertEquals("role",draft.visibility)
        assertEquals("helper",draft.role)
        assertEquals("ann",draft.target)
        assertEquals("秘密",draft.description)
        assertTrue(draft.check(null,audience("active",true)).ok)
    }

    private fun role(id:String,priority:Int,vararg rules:Pair<String,Boolean>)=JSONObject().put("id",id).put("priority",priority)
        .put("rules",JSONObject().apply { rules.forEach { (key,value) -> put(key,value) } })
    private val admin=role("admin",3)
    private val helper=role("helper",2,"kick" to true,"pin" to false)
    private val guest=role("guest",1,"ban" to true)
    private val default=role("default",0)
    private fun person(id:String,status:String,vararg roles:String)=
        JSONObject().put("person",id).put("status",status).put("roles",JSONArray(roles.toList()))
    private fun access(me:String,vararg rights:Pair<String,Int>)=HoldAccess(JSONObject().put("keeper","boss")
        .put("rights",JSONObject().apply { rights.forEach { (key,level) -> put(key,level) } })
        .put("roles",JSONArray(listOf(admin,helper,guest,default)))
        .put("members",JSONArray(listOf(person("boss","active"),person("me","active","admin"),person("ann","active"),
            person("new","pending"),person("bad","banned")))),me)

    @Test fun delegationStaysBelowTheGrantingRole() {
        val me=access("me","assign" to 3,"kick" to 3,"editRole" to 2,"rules" to 3,"deleteRole" to 3)
        assertTrue(me.canAssign(helper,"ann",true))
        assertFalse(me.canAssign(admin,"ann",true))
        assertFalse(me.canAssign(default,"ann",true))
        assertFalse(me.canAssign(helper,"me",true))
        assertFalse(me.canAssign(helper,"boss",true))
        assertFalse(me.canAssign(guest,"ann",true))
        assertTrue(me.canAssign(guest,"ann",false))
        assertFalse(me.canEdit(helper))
        assertTrue(me.canEdit(guest))
        assertTrue(me.canSetRule(helper,"kick"))
        assertFalse(me.canSetRule(helper,"ban"))
        assertFalse(me.canSetRule(default,"kick"))
        assertFalse("removing its No would grant pins",me.canDelete(helper))
        assertTrue(me.canDelete(guest))
    }

    @Test fun reorderRequiresBothRolesBelow() {
        val me=access("me","reorder" to 3,"kick" to 3,"pin" to 3,"ban" to 3)
        assertTrue(me.canMoveUp(guest,helper))
        assertFalse(me.canMoveUp(helper,admin))
        assertFalse(me.canMoveUp(default,guest))
        assertFalse(access("me","reorder" to 3).canMoveUp(guest,helper))
    }

    @Test fun memberActionsFollowPermissions() {
        val me=access("me","kick" to 3,"unban" to 3)
        assertEquals(listOf("kick"),me.actions(person("ann","active")))
        assertEquals(emptyList<String>(),me.actions(person("boss","active")))
        assertEquals(emptyList<String>(),me.actions(person("me","active")))
        assertEquals(listOf("unban"),me.actions(person("bad","banned")))
        val rights=arrayOf("kick" to 9,"ban" to 9,"unban" to 9)
        assertEquals(listOf("kick","ban","transfer"),access("boss",*rights).actions(person("ann","active")))
        assertEquals(listOf("new"),me.waiting.map { it.value("person") })
        assertFalse(me.canRevoke(JSONObject().put("creator","me")))
        assertTrue(access("me","cancelInvite" to 0).canRevoke(JSONObject().put("creator","me")))
        assertFalse(access("me","cancelInvite" to 0).canRevoke(JSONObject().put("creator","ann")))
    }

    @Test fun formsBuildCommands() {
        assertFalse(HoldForm("Home","","","7").valid)
        assertFalse(HoldForm(" ","","","8").valid)
        assertTrue(HoldForm("Home","","","8").valid)
        assertTrue(HoldForm("Home","","","32").valid)
        assertFalse(HoldForm("Home","","","33").valid)
        assertFalse(HoldForm("Home","","","").valid)
        assertEquals("Home",HoldForm(" Home ","","","32").args().value("title"))
        assertFalse(InviteForm("0","",true,"").valid)
        val unlimited=InviteForm("","",true,"").args()
        assertEquals(-1,unlimited.getInt("uses"))
        assertFalse(unlimited.has("days") || unlimited.has("role"))
    }

    @Test fun dragReachStopsAtTheFirstProtectedRoleInEitherDirection() {
        val me=access("me","reorder" to 3,"kick" to 3,"pin" to 3,"ban" to 3)
        assertEquals(1..2,me.reach(me.roles,1))
        assertEquals(1..2,me.reach(me.roles,2))
        assertEquals(3..3,me.reach(me.roles,3))
        val limited=access("me","reorder" to 3,"kick" to 3,"ban" to 3)
        assertEquals(2..2,limited.reach(limited.roles,2))
    }

    @Test fun grantingAnInviteRoleRequiresBothInvitationAndAssignmentAuthority() {
        assertTrue(access("me","assign" to 3,"kick" to 3).inviteRoles.isEmpty())
        assertTrue(access("me","inviteRole" to 3,"kick" to 3).inviteRoles.isEmpty())
        val allowed=access("me","assign" to 3,"inviteRole" to 3,"kick" to 3)
        assertEquals(listOf("helper"),allowed.inviteRoles.map { it.value("id") })
        val cached=JSONObject("""{"invites":[{"id":"expired","authorized":false},{"id":"ok","authorized":true}]}""")
        assertEquals("ok",HoldAccess(cached,"me").links.single().getString("id"))
        assertTrue(access("me","manageInvites" to 3).canRevoke(JSONObject().put("creator","ann")))
    }

    @Test fun changingARoleWithBothGrantsAndDenialsDependsOnDirection() {
        for(kick in listOf(false,true)) for(pin in listOf(false,true)) {
            val rights=mutableListOf("assign" to 3,"inviteRole" to 3,"deleteRole" to 3,"reorder" to 3,"ban" to 3)
            if(kick)rights.add("kick" to 0)
            if(pin)rights.add("pin" to 0)
            val actor=access("me",*rights.toTypedArray())
            val case="kick=$kick pin=$pin"
            assertEquals(case,kick,actor.canAssign(helper,"ann",true))
            assertEquals(case,kick,helper in actor.inviteRoles)
            assertEquals(case,pin,actor.canAssign(helper,"ann",false))
            assertEquals(case,pin,actor.canDelete(helper))
            assertEquals(case,kick && pin,actor.canMoveUp(guest,helper))
        }
    }

    @Test fun aRoleAtTheGrantingRankCannotBeAssignedEvenThroughAnInvite() {
        val peer=access("me","assign" to 2,"inviteRole" to 3,"kick" to 3,"pin" to 3,"ban" to 3)
        assertFalse(peer.canAssign(helper,"ann",true))
        assertTrue(peer.canAssign(guest,"ann",true))
        assertEquals(listOf(guest),peer.inviteRoles)
    }
}
