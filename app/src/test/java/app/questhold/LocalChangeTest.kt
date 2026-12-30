// Relay reconciliation needs a server and is checked separately in RepositoryJourneyTest.
package app.questhold

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class LocalChangeTest {
    private val now=instant("2026-12-23T12:00:00Z")
    private fun quest(vararg more:Pair<String,Any?>)=Entry(JSONObject().put("id","q").put("state","active")
        .put("giver","a").put("config",JSONObject()).apply { more.forEach { put(it.first,it.second) } },JSONObject().put("title","Cats"),null)
    private fun change(op:String,args:JSONObject=JSONObject(),kind:String="game",id:String="q",content:JSONObject?=null)=
        LocalChange("h",kind,op,id,args,content,at=now)

    @Test fun removingTheChangeRestoresTheList() {
        val list=listOf(quest())
        val done=list.with(listOf(change("complete")),"b").single()
        assertEquals("done",done.state)
        assertEquals("b",done.row.value("completed_by"))
        assertEquals("active",list.single().state)
        assertEquals("active",list.with(emptyList(),"b").single().state)
    }

    @Test fun aQuestPastItsDeadlineIsLateBeforeTheServerSaysSo() {
        assertEquals("late",quest("deadline" to "2026-12-23T11:59:00+00:00").after(change("complete"),"b")!!.state)
        assertEquals("done",quest("deadline" to "2026-12-23T12:01:00+00:00").after(change("complete"),"b")!!.state)
    }

    // An answer can get lost after the server applied the change. Showing it again must not undo it.
    @Test fun repeatingAChangeKeepsItsResult() {
        for(on in listOf(true,false)) {
            val take=change("take",JSONObject().put("on",on))
            val once=quest("volunteers" to JSONArray(listOf("a","b"))).after(take,"b")!!
            assertEquals(if(on)setOf("a","b") else setOf("a"),once.row.strings("volunteers"))
            assertEquals(once.row.strings("volunteers"),once.after(take,"b")!!.row.strings("volunteers"))
        }
        val closed=quest("state" to "failed")
        assertSame(closed,closed.after(change("complete"),"b"))
    }

    @Test fun undoingReopensTheQuest() {
        val quest=quest("recipient" to "b","creator" to "c")
        // The Keeper marks it for the questee.
        val done=listOf(quest).with(listOf(change("complete")),"k",boss=true)
        assertEquals("b",done[0].row.value("completed_by"))
        for(me in listOf("k","c")) {
            val back=done.with(listOf(change("undo")),me).single()
            assertEquals("active",back.state)
            assertEquals("",back.row.value("completed_by"))
        }
        assertEquals(listOf("done"),done.with(listOf(change("undo")),"b").map { it.state })
    }

    @Test fun onlyTheGiverHandsAQuestOver() {
        val edit=change("edit",JSONObject().put("giver","a").put("recipient","c"),content=JSONObject().put("title","Cats"))
        val list=listOf(quest("recipient" to "b"))
        assertEquals("c",list.with(listOf(edit),"a").single().recipient)
        assertEquals("b",list.with(listOf(edit),"k").single().recipient)
    }

    @Test fun theKeeperEditsAndReopensAnyQuestAndItStaysFromItsGiver() {
        for(giver in listOf("","k","a")) {
            val edit=change("edit",JSONObject().put("giver",giver).put("recipient","c"),content=JSONObject().put("title","Dogs"))
            val changed=listOf(quest("recipient" to "b")).with(listOf(edit),"k",true).single()
            assertEquals(listOf("a","c","Dogs"),listOf(changed.giver,changed.recipient,changed.title))
        }
        val done=listOf(quest("recipient" to "b","creator" to "c")).with(listOf(change("complete")),"b")
        assertEquals("active",done.with(listOf(change("undo")),"k",true).single().state)
        assertEquals("done",done.with(listOf(change("undo")),"k").single().state)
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

    @Test fun queuedMessagesAreCopiedOnceAndEditsAndPinsLeaveTheSourceUntouched() {
        val body=JSONObject().put("role","default").put("text","Original")
        val send=change("send",kind="chat",content=body)
        body.put("text","Changed after sending")
        fun List<Letter>.applyChanges(vararg changes:LocalChange)=with(changes.toList(),"a","Ada","default",true)
        val sent=emptyList<Letter>().applyChanges(send,send)
        assertTrue(sent.single().raw.getBoolean("defaultAudience"))
        assertEquals("Original",sent.single().payload!!.getString("text"))
        val edited=sent.applyChanges(change("pin",JSONObject().put("on",true),"chat"),
            change("edit",kind="chat",content=JSONObject().put("text","Correction")),
            change("react",JSONObject().put("emoji","!"),"chat")).single()
        assertTrue(edited.raw.getBoolean("pin"))
        assertTrue(edited.raw.getBoolean("edited"))
        assertEquals("Correction",edited.payload!!.getString("text"))
        assertEquals("Ada",edited.receipts.single().getString("name"))
        assertTrue(edited.receipts.single().getBoolean("seen"))
        assertFalse(sent.single().raw.has("pin"))
        assertTrue(sent.single().receipts.isEmpty())
        assertEquals("Original",sent.single().payload!!.getString("text"))
    }

    @Test fun assigningAQuestDropsVolunteersButChangingItsTitleKeepsThem() {
        val original=quest("volunteers" to JSONArray(listOf("b","c")))
        fun edit(recipient:String)=original.after(change("edit",JSONObject().put("recipient",recipient),
            content=JSONObject().put("title","New name")),"a")!!
        assertEquals(setOf("b","c"),edit("").row.strings("volunteers"))
        assertTrue(edit("d").row.strings("volunteers").isEmpty())
        assertEquals(setOf("b","c"),original.row.strings("volunteers"))
    }

    @Test fun completionSeparatesTheAssigneeFromTheActorAndUndoExpiresForEveryone() {
        val done=quest("creator" to "giver","recipient" to "assignee","deadline" to "2026-12-23T13:00:00+01:00")
            .after(change("complete"),"actor",boss=true)!!
        assertEquals("done",done.state)
        assertEquals("assignee",done.row.getString("completed_by"))
        assertEquals("actor",done.row.getString("done_by"))
        val cutoff=now.plusSeconds(86400)
        for(person in listOf("actor","giver","assignee","host","other")) {
            val boss=person=="host"
            assertEquals(person,person in listOf("actor","giver","host"),done.canUndo(person,cutoff.minusMillis(1),boss))
            assertFalse(person,done.canUndo(person,cutoff,boss))
            assertFalse(person,done.canUndo(person,cutoff.plusMillis(1),boss))
        }
    }

    @Test fun volunteeringDoesNotReturnWhenAnAssignmentIsClearedOffline() {
        val original=quest("volunteers" to JSONArray(listOf("b","c")))
        fun assign(id:String)=change("edit",JSONObject().put("recipient",id))
        val open=listOf(original).with(listOf(assign("b"),assign("")),"a").single()
        assertEquals("",open.recipient)
        assertTrue(open.row.strings("volunteers").isEmpty())
        assertTrue(open.concerns("other"))
        assertEquals(setOf("b","c"),original.row.strings("volunteers"))
    }

    @Test fun olderHistoryStillShowsReactionRemovalWithoutLosingOtherReadersOrAddingNewMessages() {
        val first=Letter(JSONObject("""{"id":"q","receipts":[{"id":"me","emoji":"👍","seen":true},{"id":"b","emoji":"❤️"}]}"""),
            JSONObject().put("text","Hello"),null)
        val add=change("send",kind="chat",id="new",content=JSONObject().put("text","New"))
        val remove=change("react",JSONObject().put("emoji",""),"chat")
        val edited=listOf(first).with(listOf(add,remove,remove),"me","Ada",null,false).single()
        assertEquals("q",edited.id)
        assertEquals(2,edited.receipts.size)
        val mine=edited.receipts.single { it.value("id")=="me" }
        assertTrue(mine.getBoolean("seen"))
        assertEquals("",mine.getString("emoji"))
        assertEquals("❤️",edited.receipts.single { it.value("id")=="b" }.value("emoji"))
        assertEquals("👍",first.receipts.first().value("emoji"))
    }
}
