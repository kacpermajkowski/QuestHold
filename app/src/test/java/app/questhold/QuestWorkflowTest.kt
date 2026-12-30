// Only local predictions and UI eligibility are checked here. Final authorization depends on SQL.
package app.questhold

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.ZoneOffset

class QuestWorkflowTest {

    @Test fun anInvalidDeletionScopeCannotBeInterpretedAsDeleteEverything() {
        val root=quest()
        val second=root.copy(row=root.row.with("id" to "second","series" to root.id,"state" to "done"))
        val original=listOf(root,second)
        for(scope in listOf("","ALL","future ","invalid","0")) {
            val remove=command("remove",JSONObject().put("scope",scope))
            assertEquals(scope,original,original.with(listOf(remove),"creator"))
        }
        val remove=command("remove",JSONObject().put("scope","all"))
        assertTrue(original.with(listOf(remove,remove),"creator").isEmpty())
    }

    @Test fun aStaleUpcomingActionCannotMaterializeAGhostAfterHandover() {
        val due="2024-03-01T10:00:00Z"
        val cfg=JSONObject("""{"schedule":"fixed","unit":"day","every":1,"zone":"UTC"}""")
        val original=quest("new").let { it.copy(row=it.row.with("config" to cfg,"deadline" to due)) }
        val next=Upcoming(listOf(original),ZoneOffset.UTC).on(java.time.LocalDate.parse("2024-03-02")).single()
        val args=JSONObject().apply { nameDay(next) }
        fun apply(op:String,actor:String)=listOf(original).with(listOf(LocalChange("h","game",op,next.id,args,at=now)),actor)
        for(op in listOf("complete","cancel","edit")) {
            assertEquals(op,listOf(original),apply(op,"former"))
        }
        val completed=apply("complete","new")
        assertSame(original,completed.last())
        assertEquals("done",completed.first().state)
        assertEquals("new",completed.first().row.value("done_by"))
        assertTrue(Upcoming(completed,ZoneOffset.UTC).on(java.time.LocalDate.parse("2024-03-02")).isEmpty())
    }

    @Test fun formLimitsAreInclusiveForEveryRepeatUnitAndNeverLeakStaleRoleChoices() {
        val people=setOf("me","other")
        val draft=EntryDraft(DraftKey("me","h"),null).apply {
            title="  Łódź 🏠  ";description=" 🗓️ ";visibility="role";role="team";target="other"
            deadline="2024-03-01T10:00:00Z"
        }
        fun check(allowed:Set<String>)=EntryCheck(draft,null,people,setOf("team"),allowed)
        for((unit,max) in mapOf("hour" to 167,"day" to 30,"week" to 53,"month" to 11,"year" to 1)) {
            draft.unit=unit
            for(n in listOf(0,1,max,max+1).distinct()) {
                draft.every=n.toString()
                assertEquals("$unit/$n",n in 1..max,check(people).ok)
                assertFalse(check(setOf("me")).ok)
            }
        }
        draft.every="1"
        draft.visibility="private"
        val command=draft.command("GMT+03:00")
        assertFalse(command.args.has("role"))
        assertEquals("UTC",command.args.getJSONObject("config").value("zone"))
        assertEquals("Łódź 🏠",command.clear.value("title"))
        assertEquals("🗓️",command.clear.value("desc"))
        assertEquals("  Łódź 🏠  ",draft.title)
    }

    private val now=instant("2024-02-29T23:59:59Z")
    private fun scene(person:String,host:Boolean=false,waiting:String?=null)=BoardScene(false,person,host,
        emptyMap(),emptyMap(),now,ZoneOffset.UTC,waiting?.let { mapOf("q" to it) }.orEmpty())
    private fun command(op:String,args:JSONObject=JSONObject(),content:JSONObject?=null)=
        LocalChange("h","game",op,"q",args,content,at=now)
    private fun create(target:String="")=command("new",JSONObject().put("giver","giver").put("recipient",target)
        .put("visibility","role").put("role","team").put("config",JSONObject().put("autoFail",true)),
        JSONObject().put("title","Połóż 🗝️").put("desc","在这里"))
    private fun quest(target:String="")=emptyList<Entry>().with(listOf(create(target)),"creator").single()

    @Test fun replayOfDelegatedCreationKeepsTheOriginalAndSnapshotsNestedData() {
        val create=create("worker")
        val unrelated=quest().let { it.copy(row=it.row.with("id" to "other")) }
        val saved=listOf(unrelated).with(listOf(create,create()),"creator")
        assertSame(unrelated,saved.last())
        val q=saved.first()
        assertEquals(2,saved.size)
        assertEquals("creator",q.row.value("creator"))
        assertEquals("giver",q.giver)
        assertEquals("worker",q.recipient)
        assertEquals("team",q.row.value("audience"))
        assertFalse(q.row.toString().contains(q.title))
        assertTrue(q.matchesSearch(" POŁÓŻ ",emptyMap()))
        assertTrue(q.matchesSearch("这里",emptyMap()))
        val edit=JSONObject().put("giver","giver").put("config",JSONObject().put("autoFail",false))
        val queued=command("edit",edit,JSONObject().put("title","New"))
        edit.getJSONObject("config").put("autoFail",true)
        val edited=saved.with(listOf(queued),"giver").first()
        assertFalse(edited.cfg.getBoolean("autoFail"))
        assertTrue(q.cfg.getBoolean("autoFail"))
        assertEquals("New",edited.title)
        assertEquals("Połóż 🗝️",q.title)
    }

    @Test fun creatorGiverAssigneeVolunteerAndHostHaveDistinctActions() {
        val assigned=quest("worker")
        val open=quest().let { it.copy(row=it.row.with("volunteers" to JSONArray(listOf("guest","worker","guest")))) }
        for(person in listOf("creator","giver","worker","guest","host","other")) {
            val board=scene(person,person=="host")
            assertEquals(person,person=="giver" || person=="host",board.edits(assigned))
            assertEquals(person,person=="worker" || person=="host",board.completes(assigned))
            assertFalse(board.volunteers(assigned))
            assertTrue(board.volunteers(open) && board.completes(open))
            assertFalse(board.completes(assigned.copy(clear=null)))
            assertEquals(person,person=="guest" || person=="worker",open.concerns(person))
        }
        assertEquals(listOf("worker","guest"),open.volunteers("worker"))
        val done=open.after(command("complete"),"other")!!
        assertEquals("other",done.row.getString("completed_by"))
        assertSame(done,done.after(command("complete"),"guest"))
        assertFalse(scene("guest").volunteers(done))
        assertTrue(scene("creator").undoable(done))
        assertFalse(scene("giver").undoable(done))
        assertTrue(scene("other",waiting="complete").undoable(done))
        assertFalse(scene("other",waiting="undo").undoable(done))
        assertFalse(scene("other").undoable(done.copy(clear=null)))
    }

    @Test fun staleQueuedActionsCannotOverrideANewAssignmentOrGiver() {
        val assigned=quest("newWorker")
        val stale=listOf(command("take",JSONObject().put("on",true)),command("complete"),command("cancel"))
        for(person in listOf("oldWorker","creator","oldGiver")) {
            assertSame(person,assigned,listOf(assigned).with(stale,person).single())
        }
        assertSame(assigned,assigned.after(stale.first(),"newWorker"))
        assertSame(assigned,assigned.after(stale.last(),"newWorker"))
        assertEquals("done",assigned.after(stale[1],"newWorker")!!.state)
        assertEquals("cancelled",assigned.after(stale.last(),"giver")!!.state)
        assertEquals("cancelled",assigned.after(stale.last(),"host",true)!!.state)
    }

    @Test fun anUpcomingDayHasAnExclusiveCompletionHorizonAndCannotTakeVolunteers() {
        val base=quest()
        val cutoff=now.plusSeconds(365*86400L)
        for(offset in listOf(-1L,0L,1L)) {
            val day=base.copy(row=base.row.with("upcoming" to "tail","deadline" to cutoff.plusNanos(offset).toString()))
            for(board in listOf(scene("other"),scene("host",true))) {
                assertEquals(offset<0,board.completes(day))
                assertFalse(board.volunteers(day))
            }
        }
    }

    @Test fun terminalStatesRejectSubsequentActionsUntilRemoval() {
        for((op,state) in mapOf("fail" to "failed","cancel" to "cancelled","complete" to "done")) {
            val original=quest()
            val closed=original.after(command(op),"giver")!!
            assertEquals(state,closed.state)
            assertEquals(now.atZone(ZoneOffset.UTC).toLocalDate(),closed.day(ZoneOffset.UTC))
            for(again in listOf("complete","take","cancel","fail","edit","unknown"))
                assertSame(again,closed,closed.after(command(again),"giver",boss=true))
            if(op!="complete") assertSame(closed,closed.after(command("undo"),"giver",boss=true))
            assertNull(closed.after(command("remove"),"giver",boss=true))
            assertNull(original.day(ZoneOffset.UTC))
        }
    }

    @Test fun movingAnOverdueQuestChangesTheColumnButCompletionIsStillLate() {
        val original=quest()
        val moved=original.copy(row=original.row.with("overdue" to true,"overdue_at" to now.minusSeconds(30).toString(),
            "deadline" to now.plusSeconds(60).toString()))
        assertTrue(moved.postponed)
        assertEquals(BoardColumn.TOMORROW,moved.column(scene("giver").today,ZoneOffset.UTC,now))
        val late=moved.after(command("complete"),"worker")!!
        assertEquals("late",late.state)
        val undone=late.after(command("undo"),"worker")!!
        assertTrue(undone.postponed)
        assertEquals("",undone.row.value("done_by"))
        assertEquals("late",undone.after(command("complete"),"guest")!!.state)
    }

    @Test fun formNeverSavesMalformedPeriodsOrStaleAudienceFields() {
        val people=setOf("me")
        val draft=EntryDraft(DraftKey("me","h"),null).apply {
            title="🌳";role="old";unit="day";fail=true
        }
        fun check()=EntryCheck(draft,null,people,emptySet(),people)
        for(value in listOf("","0","-1","1.5","x","2147483648","9".repeat(80))) {
            draft.every=value
            assertTrue(value,check().invalidPeriod)
            assertFalse(value,check().ok)
        }
        draft.every="1"
        draft.unit="century"
        assertFalse(check().ok)
        draft.unit=""
        assertTrue(check().ok)
        val args=draft.command("UTC").args
        assertFalse(args.has("role") || args.has("recipient"))
        val config=args.getJSONObject("config")
        assertFalse(config.getBoolean("autoFail"))
        assertFalse(config.has("repeat"))
    }
}
