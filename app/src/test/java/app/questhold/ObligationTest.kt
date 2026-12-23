package app.questhold

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

class ObligationTest {
    private fun entry(kind:String,state:String="active",requested:Boolean=false,disputed:Boolean=false,
                      minutes:Int=0,readable:Boolean=true,starts:String="",days:Int=0):Entry {
        val row=JSONObject().put("id","id").put("kind",kind).put("state",state)
            .put("giver","giver").put("recipient","recipient").put("requested",requested)
            .put("disputed",disputed).put("config",JSONObject().put("minutes",minutes)
                .apply { if(starts.isNotEmpty())put(kind+"Start",starts);if(days>0)put("validDays",days) })
        return Entry(row,if(readable)JSONObject() else null,null)
    }
    private val noon=instant("2026-12-23T12:00:00Z")
    private val today=LocalDate.parse("2026-12-23")
    private fun Entry.place(me:String,now:Instant=noon)=column(me,today,ZoneOffset.UTC,now)
    private fun Entry.status(me:String,pl:Boolean=false)=outcomeStatus(me,"Ola",noon,today,ZoneOffset.UTC,pl)
    private fun Entry.note(me:String,of:String=kind)=stakeNote(of,me,{ it.replaceFirstChar(Char::uppercase) },false)

    @Test fun columnsGoByDayAndDecisionsWaitInToday() {
        fun due(day:Int,state:String="active")=entry("quest",state).apply { row.put("deadline","2026-12-${day}T12:00:00+00:00") }
        assertEquals(BoardColumn.OVERDUE,due(22).place("recipient"))
        assertEquals(BoardColumn.TODAY,due(22,"done").place("recipient"))
        assertEquals(BoardColumn.TODAY,due(23).place("recipient",noon.minusSeconds(60)))
        assertEquals(BoardColumn.OVERDUE,due(23).place("recipient"))
        assertEquals(BoardColumn.TOMORROW,due(24).place("recipient"))
        assertEquals(BoardColumn.LATER,due(25).place("recipient"))
        assertEquals(BoardColumn.UNDATED,entry("quest").place("recipient"))
        val missed=due(23).apply { row.put("overdue",true).put("overdue_at","2026-12-23T12:00:00+00:00") }
        assertEquals(BoardColumn.OVERDUE,missed.place("recipient"))
        missed.row.put("deadline","2026-12-24T12:00:00+00:00")
        assertEquals(BoardColumn.TOMORROW,missed.place("recipient"))
        assertEquals("The new day passed as well",BoardColumn.OVERDUE,missed.place("recipient",noon.plusSeconds(86400)))
        missed.row.put("deadline","")
        assertEquals(BoardColumn.UNDATED,missed.place("recipient"))
        assertEquals(BoardColumn.TODAY,entry("reward",requested=true).place("giver"))
        assertEquals(BoardColumn.UNDATED,entry("reward",requested=true).place("recipient"))
        assertEquals(BoardColumn.TODAY,entry("reward","review").place("recipient"))
        assertEquals(BoardColumn.TODAY,entry("penalty","review").place("giver"))
    }

    @Test fun outcomesGoByTheDayTheyEnd() {
        for(kind in listOf("reward","penalty")) {
            val running=entry(kind,"running",starts="now")
            assertEquals(BoardColumn.UNDATED,running.place("recipient"))
            for((day,column) in mapOf(22 to BoardColumn.TODAY,23 to BoardColumn.TODAY,24 to BoardColumn.TOMORROW,25 to BoardColumn.LATER)) {
                running.row.put("finish","2026-12-${day}T18:00:00+00:00")
                assertEquals(column,running.place("recipient"))
            }
            // A request waits for the giver only. Waiting for a start has no day.
            val asked=entry(kind,requested=true,starts="me")
            assertEquals(BoardColumn.TODAY,asked.place("giver"))
            for(person in listOf("recipient","other"))assertEquals(BoardColumn.UNDATED,asked.place(person))
        }
        val waiting=entry("reward",starts="them").apply { row.put("deadline","2026-12-24T12:00:00+00:00") }
        assertEquals(BoardColumn.TOMORROW,waiting.place("recipient"))
    }

    // The same rules as 'start' and 'finish' in qh_game: giver, recipient, Keeper, Keeper as the recipient and anyone else.
    @Test fun everyStartChoiceGivesEachPersonTheRightAction() {
        val people=listOf("giver" to false,"recipient" to false,"other" to true,"recipient" to true,"other" to false)
        fun check(item:Entry,vararg expected:ObligationAction?)=
            assertEquals(item.kind+"/"+item.starts()+"/"+item.state,expected.toList(),people.map { (me,keeper) -> item.primaryAction(me,keeper,false) })
        val start=ObligationAction.START
        val finish=ObligationAction.FINISH
        val approve=ObligationAction.APPROVE
        val claim=ObligationAction.CLAIM_REWARD
        val redeem=ObligationAction.REDEEM
        for(minutes in listOf(0,1440)) {
            check(entry("penalty",minutes=minutes,starts="me"),start,null,start,null,null)
            check(entry("penalty",minutes=minutes,starts="them"),null,start,null,start,null)
            for(mode in listOf("","now","them","me"))check(entry("penalty","running",minutes=minutes,starts=mode),finish,null,finish,finish,null)
            val now=if(minutes>0)start else ObligationAction.EXECUTE
            check(entry("penalty",minutes=minutes),now,ObligationAction.CLAIM_PENALTY,now,ObligationAction.CLAIM_PENALTY,null)
            check(entry("penalty","review",minutes=minutes),approve,null,approve,null,null)
        }
        check(entry("reward",starts="me"),start,null,start,null,null)
        for(mode in listOf("now","me"))check(entry("reward","running",starts=mode),null,null,null,null,null)
        for(mode in listOf("","them")) {
            check(entry("reward",starts=mode),claim,redeem,claim,redeem,null)
            check(entry("reward","review",starts=mode),null,approve,null,approve,null)
        }
    }

    @Test fun onlyTheRecipientAsks() {
        for(mode in listOf("","them","me")) {
            assertTrue(entry("reward",starts=mode).canRequest("recipient"))
            assertEquals(mode=="me",entry("penalty",starts=mode).canRequest("recipient"))
        }
        for(kind in listOf("reward","penalty")) {
            for(person in listOf("giver","other"))assertFalse(entry(kind,starts="me").canRequest(person))
            assertFalse(entry(kind,requested=true,starts="me").canRequest("recipient"))
            assertFalse(entry(kind,"running",starts="me").canRequest("recipient"))
            assertFalse(entry(kind,readable=false,starts="me").canRequest("recipient"))
        }
    }

    @Test fun statusSaysWhatHappensNext() {
        assertEquals("Waiting for you",entry("penalty",starts="me").status("giver"))
        assertEquals("Ola starts it",entry("reward",starts="me").status("recipient"))
        assertEquals("Waiting for you",entry("penalty",starts="them").status("recipient"))
        assertEquals("Nie zaczęta",entry("penalty",starts="them").status("giver",true))
        assertEquals("Start requested",entry("reward",requested=true,starts="me").status("giver"))
        assertEquals("Requested",entry("reward",requested=true,starts="them").status("giver"))
        assertEquals("No end",entry("reward","running",starts="now").status("other"))
        assertEquals("One-time",entry("penalty").status("other"))
        assertEquals("2 days",entry("penalty",minutes=2880).status("other"))
        fun left(finish:String)=entry("penalty","running").apply { row.put("finish",finish) }.status("other")
        assertEquals("2 days left",left("2026-12-25T11:59:00Z"))
        assertEquals("1 day left",left("2026-12-24T11:59:00Z"))
        assertEquals("5 h left",left("2026-12-23T17:10:00Z"))
        assertEquals("30 min left",left("2026-12-23T12:30:00Z"))
        assertEquals("< 1 min left",left("2026-12-23T11:59:00Z"))
    }

    @Test fun notesNameTheLengthAndWhoStarts() {
        assertEquals("Lasts 2 days. You choose when",entry("penalty",minutes=2880,starts="me").note("giver"))
        assertEquals("Lasts until ended. Giver chooses when",entry("penalty",starts="me").note("recipient"))
        assertEquals("Lasts until you end it. Recipient chooses when",entry("penalty",starts="them").note("giver"))
        assertEquals("Valid for 1 day. You choose when",entry("reward",starts="them",days=1).note("recipient"))
        assertEquals("Valid forever. Starts right away",entry("reward",starts="now").note("recipient"))
        // Older entries keep their meaning.
        assertEquals("One-time. Giver chooses when",entry("penalty").note("recipient"))
        val old=entry("reward").apply { row.put("deadline","2026-12-28T12:00:00Z") }
        assertTrue(old.note("recipient").startsWith("Valid until 28 Dec 2026"))
        // Nobody has the quest yet, and its own deadline says nothing about the reward.
        val open=entry("quest").row.put("recipient","").put("deadline","2026-12-28T12:00:00Z").put("config",JSONObject().put("rewardStart","them").put("validDays",7))
        val quest=Entry(open,JSONObject(),null)
        assertEquals("Valid for 7 days. They choose when",quest.note("giver","reward"))
        assertEquals("Lasts until you end it",entry("penalty","running",starts="now").endlessNote("giver",false))
        assertEquals("Trwa do odwołania",entry("penalty","running",starts="now").endlessNote("recipient",true))
    }

    @Test fun rewardDecisionsBelongToRecipient() {
        val reward=entry("reward",requested=true)
        assertEquals(ObligationAction.CLAIM_REWARD,reward.primaryAction("giver",false,false))
        assertEquals(ObligationAction.REDEEM,reward.primaryAction("recipient",true,false))
        val review=entry("reward","review")
        assertNull(review.primaryAction("giver",true,true))
        assertEquals(ObligationAction.APPROVE,review.primaryAction("recipient",false,false))
    }

    @Test fun penaltyActionsRespectCounterpartyEvenForKeeper() {
        val penalty=entry("penalty",minutes=60)
        assertEquals(ObligationAction.CLAIM_PENALTY,penalty.primaryAction("recipient",true,false))
        assertEquals(ObligationAction.START,penalty.primaryAction("giver",false,false))
        assertEquals(ObligationAction.START,penalty.primaryAction("other",true,false))
        assertNull(penalty.primaryAction("other",false,false))
        val review=entry("penalty","review")
        assertEquals(ObligationAction.APPROVE,review.primaryAction("giver",false,false))
        assertNull(review.primaryAction("recipient",true,true))
        assertEquals(ObligationAction.EXECUTE,entry("penalty").primaryAction("giver",false,false))
    }

    @Test fun guardRetryAndUnavailableActions() {
        val claim=entry("reward",disputed=true)
        assertNull(claim.primaryAction("giver",true,false))
        assertEquals(ObligationAction.CLAIM_REWARD,claim.primaryAction("giver",true,true))
        assertEquals(ObligationAction.FINISH,entry("penalty","running").primaryAction("giver",false,true))
        assertNull(entry("penalty","running").primaryAction("recipient",false,true))
        assertNull(entry("reward","expired").primaryAction("recipient",true,true))
        assertNull(entry("reward",readable=false).primaryAction("recipient",true,true))
    }

    @Test fun sortByActualInstantAndSeparateTimers() {
        val soon=entry("reward","review")
        soon.row.put("finish","2026-12-15T12:00:00+02:00")
        val later=entry("reward","review")
        later.row.put("finish","2026-12-15T11:00:00Z")
        assertTrue(soon.obligationTime()<later.obligationTime())
        assertTrue(later.obligationTime()<entry("reward").obligationTime())
        assertEquals("Time to object · 1 d 2 h",obligationCountdown("review",93600,false,false))
        assertEquals("Do końca kary · 01:01:01",obligationCountdown("penalty",3661,true,true))
        assertEquals("Awaiting update",obligationCountdown("review",0,false,true))
    }
}
