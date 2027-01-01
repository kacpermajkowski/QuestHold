// Network retries are outside the navigation fixture and are covered by repository tests.
package app.questhold

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class HoldCommandTest {
    @Test fun confirmedInviteAndRoleCommandsCloseOnlyTheirOwnForms() {
        val place=Place("a","form")
        for((op,expected) in mapOf("deleteRole" to "roles","createRole" to "roles","invite" to "invites")) {
            val input=JSONObject().put("role",JSONObject().put("id","original"))
            val action=command(op,place.detail,input)
            input.getJSONObject("role").put("id","changed")
            assertEquals("original",action.args.getJSONObject("role").value("id"))
            assertEquals(Place("a",expected),action.destination(groups,place))
            assertNull(action.destination(groups,Place("a","other")))
        }
    }
    private val groups=JSONObject("""{"holds":[{"id":"a","roles":[{"id":"default"}]},{"id":"b"}]}""")
    private fun command(op:String,detail:String="",args:JSONObject=JSONObject())=HoldCommand(op,args,Place("a",detail),groups)

    @Test fun switchingHoldsCannotRedirectAWaitingCommand() {
        for(op in listOf("leave","delete","settings","transfer","deleteRole","createRole","invite")) {
            val item=command(op)
            assertEquals("a",item.args.getString("h"))
            assertNull(op,item.destination(groups,Place("b","")))
        }
        assertEquals("b",command("approve",args=JSONObject().put("h","b")).args.getString("h"))
    }

    @Test fun commandsNavigateOnlyFromWhereTheyStarted() {
        assertEquals(Place("",""),command("leave","settings").destination(groups,Place("a","chat")))
        assertNull(command("settings","settings").destination(groups,Place("a","chat")))
        assertEquals(Place("a",""),command("settings","settings").destination(groups,Place("a","settings")))
        val added=JSONObject("""{"holds":[{"id":"a","roles":[{"id":"new"},{"id":"default"}]}]}""")
        assertEquals(Place("a","role:new"),command("createRole","createRole").destination(added,Place("a","createRole")))
        assertNull(command("list").destination(groups,Place("a","")))
    }

    @Test fun joiningOpensTheHoldUnlessThePersonMovedOn() {
        val join=HoldCommand("join",JSONObject().put("code","x"),Place("","join"),groups)
        assertFalse(join.args.has("h"))
        val result=JSONObject().put("selected","b")
        assertEquals(Place("b",""),join.destination(result,Place("","join")))
        assertNull(join.destination(result,Place("a","chat")))
        assertEquals(Place("",""),join.destination(JSONObject().put("pending",true),Place("","join")))
    }
}
