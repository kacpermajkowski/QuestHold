// Host mode controls are exercised separately in ScreenTest because this fixture has no UI.
package app.questhold

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class HostModeTest {
    private fun json(vararg pairs:Pair<String,Any?>)=JSONObject().also { for((key,value) in pairs)it.put(key,value) }
    private fun person(id:String,status:String="active",vararg roles:String,more:JSONObject=JSONObject())=
        JSONObject(more.toString()).put("person",id).put("status",status).put("roles",JSONArray(roles.toList()))
    private fun role(id:String,priority:Int,vararg rules:Pair<String,Boolean>)=json("id" to id,"priority" to priority,"rules" to json(*rules))
    // The server gives the Keeper every right.
    private fun house(vararg roles:String)=json("id" to "h","keeper" to "me",
        "rights" to JSONObject().also { all -> listOf("kick","ban","pin","review","unban","manageInvites","new","delete","assign","sendRole").forEach { all.put(it,Int.MAX_VALUE) } },
        "roles" to JSONArray(listOf(role("top",3,"kick" to true,"pin" to false),role("mid",2,"pin" to true,"kick" to false,"review" to true),role("low",1,"ban" to true),
            role("d",0,"new" to true,"kick" to false,"sendRole" to true))),
        "members" to JSONArray(listOf(person("me","active","d",*roles),person("ann","active","d"),person("new","pending",more=json("hostReview" to true)),person("bad","banned"))),
        "invites" to JSONArray(listOf(json("id" to "a","creator" to "me"),json("id" to "b","creator" to "ann"))))
    private fun JSONObject.allowed()=optJSONObject("rights")!!.let { rights -> rights.keys().asSequence().filter { rights.optInt(it,-1)>=0 }.toSet() }

    @Test fun withTheModeOffOnlyTheirRolesCount() {
        assertEquals(setOf("new","sendRole"),house().inMode("me",false).allowed())
        // The highest role with a Yes or No decides, and its place is the level of the right.
        val rights=house("top","mid").inMode("me",false).optJSONObject("rights")!!
        assertEquals(listOf(3,-1,2,0),listOf("kick","pin","review","new").map { rights.getInt(it) })
        assertFalse(rights.has("ban"))
    }

    @Test fun keeperActionsNeedTheMode() {
        val off=HoldAccess(house("top").inMode("me",false),"me")
        assertFalse(off.boss)
        assertEquals(listOf("kick"),off.actions(person("ann")))
        assertTrue(off.waiting.isEmpty())
        val on=HoldAccess(house("top").inMode("me",true),"me")
        assertTrue(on.boss)
        assertEquals(listOf("kick","ban","transfer"),on.actions(person("ann")))
        assertEquals(listOf("new"),on.waiting.map { it.value("person") })
    }

    @Test fun peopleAndInvitesBeyondTheRolesAreHidden() {
        fun JSONObject.people()=rows("members").map { it.value("person") }
        val off=house().inMode("me",false)
        assertEquals(listOf("me","ann"),off.people())
        assertEquals(listOf("a"),off.rows("invites").map { it.value("id") })
        // A request the roles do not cover waits for the mode, as it waits for the Keeper when others review it.
        val reviews=house("mid").inMode("me",false).rows("members").single { it.value("person")=="new" }
        assertTrue(reviews.optBoolean("keeperReview"))
        assertEquals(4,house().inMode("me",true).people().size)
    }

    @Test fun rolesLimitWhoTheHostWritesTo() {
        assertEquals(listOf("top","mid","low"),ChatAccess(house("mid").inMode("me",true),"me").eligible)
        assertEquals(listOf("mid"),ChatAccess(house("mid").inMode("me",false),"me").eligible)
    }

    @Test fun rolePrecedenceIsIndependentOfTransportOrderForEveryPermission() {
        val group=house("high","low")
        for(permission in permissions) {
            val key=permission.key
            val base=role("d",0,key to permission.initial)
            val low=role("low",1,key to !permission.initial)
            val high=role("high",3)
            val stranger=role("stranger",4,key to permission.initial)
            fun level(vararg roles:JSONObject):Int {
                group.put("roles",JSONArray(roles.toList()))
                return HoldAccess(group.inMode("me",false),"me").level(key)
            }
            assertEquals(key,if(permission.initial)0 else -1,level(base,high,stranger))
            assertEquals(key,if(permission.initial)-1 else 1,level(base,low,stranger,high))
            high.getJSONObject("rules").put(key,permission.initial)
            assertEquals(key,if(permission.initial)3 else -1,level(low,stranger,base,high))
        }
    }

    @Test fun othersAreNotAffected() {
        val house=house().put("keeper","ann")
        assertSame(house,house.inMode("me",false))
        assertFalse(house.hosting("me"))
        assertFalse(JSONObject().keptBy(""))
    }
}
