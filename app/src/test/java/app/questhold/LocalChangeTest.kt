package app.questhold

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class LocalChangeTest {
    private val now=instant("2026-12-23T12:00:00Z")
    private fun quest(vararg more:Pair<String,Any?>)=Entry(JSONObject().put("id","q").put("kind","quest").put("state","active")
        .put("giver","a").put("config",JSONObject()).apply { more.forEach { put(it.first,it.second) } },JSONObject().put("title","Cats"),null)
    private fun change(op:String,args:JSONObject=JSONObject(),kind:String="game",id:String="q",content:JSONObject?=null)=
        LocalChange("h",kind,op,id,args,content,at=now)

    @Test fun removingTheChangeRestoresTheList() {
        val list=listOf(quest())
        val done=list.with(listOf(change("complete")),"b",false).single()
        assertEquals("done",done.state)
        assertEquals("b",done.row.value("completed_by"))
        assertEquals("active",list.single().state)
        assertEquals("active",list.with(emptyList(),"b",false).single().state)
    }

    @Test fun aQuestPastItsDeadlineIsLateBeforeTheServerSaysSo() {
        assertEquals("late",quest("deadline" to "2026-12-23T11:59:00+00:00").after(change("complete"),"b",false)!!.state)
        assertEquals("done",quest("deadline" to "2026-12-23T12:01:00+00:00").after(change("complete"),"b",false)!!.state)
    }

    // An answer can get lost after the server applied the change. Showing it again must not undo it.
    @Test fun repeatingAChangeKeepsItsResult() {
        for(on in listOf(true,false)) {
            val take=change("take",JSONObject().put("on",on))
            val once=quest("volunteers" to JSONArray(listOf("a","b"))).after(take,"b",false)!!
            assertEquals(if(on)setOf("a","b") else setOf("a"),once.row.strings("volunteers"))
            assertEquals(once.row.strings("volunteers"),once.after(take,"b",false)!!.row.strings("volunteers"))
        }
        val closed=quest("state" to "failed")
        assertSame(closed,closed.after(change("complete"),"b",false))
    }

    @Test fun undoingReopensTheQuestAndTakesBackAnUnusedReward() {
        fun reward(state:String)=Entry(JSONObject().put("id","r").put("kind","reward").put("state",state).put("parent","q")
            .put("config",JSONObject()),null,null)
        val quest=quest("recipient" to "b","creator" to "c")
        // The Keeper marks it for the questee.
        val done=listOf(quest,reward("active")).with(listOf(change("complete")),"k",true)
        assertEquals("b",done[0].row.value("completed_by"))
        for(me in listOf("k","c")) {
            val back=done.with(listOf(change("undo")),me,false).single()
            assertEquals("active",back.state)
            assertEquals("",back.row.value("completed_by"))
        }
        assertEquals(listOf("done","active"),done.with(listOf(change("undo")),"b",false).map { it.state })
        assertEquals(listOf("active","redeemed"),listOf(done[0],reward("redeemed")).with(listOf(change("undo")),"k",true).map { it.state })
    }

    @Test fun handingOverTakesThePenaltyBackAndUndoingReturnsIt() {
        fun edit(person:String,restore:Boolean=false,former:Entry?=null)=LocalChange("h","game","edit","q",JSONObject().put("giver","a")
            .put("recipient",person).put("restore",restore),JSONObject().put("title","Cats"),at=now,former=former)
        val penalty=Entry(JSONObject().put("id","p").put("kind","penalty").put("state","running").put("parent","q").put("recipient","b")
            .put("config",JSONObject()),null,null)
        val list=listOf(quest("recipient" to "b","overdue" to true),penalty)
        fun List<Entry>.ids(vararg changes:LocalChange)=with(changes.toList(),"a",false).map { it.id }
        assertEquals(listOf("q"),list.ids(edit("c")))
        assertEquals(listOf("q","p"),list.ids(edit("b")))
        assertEquals(listOf("q","p"),list.ids(edit("c"),edit("b",true)))
        assertEquals(listOf("q"),list.ids(edit("c"),edit("b")))
        assertEquals(listOf("q"),list.ids(edit("c"),edit("d"),edit("c",true)))
        val handed=list.with(listOf(edit("c")),"a",false)
        assertEquals(listOf("q","p"),handed.ids(edit("b",true,penalty)))
        assertEquals(listOf("q"),handed.ids(edit("d",true,penalty)))
        // Only the giver edits, so the Keeper's edit changes nothing.
        assertEquals("b",list.with(listOf(edit("c")),"k",true).first().recipient)
    }

    @Test fun messagesAppearOnTopAndReactionsReplaceEachOther() {
        val old=Letter(JSONObject().put("id","m").put("author","a").put("sent","2026-12-23T12:05:00+00:00")
            .put("receipts",JSONArray().put(JSONObject().put("id","b").put("emoji","👍").put("seen",true))),JSONObject().put("text","Hi"),null)
        val send=change("send",kind="chat",id="n",content=JSONObject().put("role","").put("text","Hello"))
        val react=change("react",JSONObject().put("emoji","🎉"),"chat","m")
        val shown=listOf(old).with(listOf(send,react),"b","Bea",null,true)
        assertEquals(listOf("n","m"),shown.map { it.id })
        assertTrue("A slow phone clock must not hide the new message",shown[0].sentAt>shown[1].sentAt)
        assertTrue(shown[0].raw.optBoolean("pending"))
        assertEquals("🎉",shown[1].receipts.single().value("emoji"))
        assertEquals("👍",old.receipts.single().value("emoji"))
        assertEquals(listOf("m"),listOf(old).with(listOf(send),"b","Bea",null,false).map { it.id })
        assertTrue(listOf(old).with(listOf(change("delete",kind="chat",id="m")),"b","Bea",null,true).isEmpty())
    }
}
