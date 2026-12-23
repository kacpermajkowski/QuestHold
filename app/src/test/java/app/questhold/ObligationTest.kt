package app.questhold

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class ObligationTest {
    private fun entry(kind:String,state:String="active",requested:Boolean=false,disputed:Boolean=false,
                      minutes:Int=0,readable:Boolean=true):Entry {
        val row=JSONObject().put("id","id").put("kind",kind).put("state",state)
            .put("giver","giver").put("recipient","recipient").put("requested",requested)
            .put("disputed",disputed).put("config",JSONObject().put("minutes",minutes))
        return Entry(row,if(readable)JSONObject() else null,null)
    }
    private fun Entry.place(me:String)=column(me,LocalDate.parse("2026-12-23"),ZoneOffset.UTC)

    @Test fun columnsGoByDayAndDecisionsWaitInToday() {
        fun due(day:Int,state:String="active")=entry("quest",state).apply { row.put("deadline","2026-12-${day}T12:00:00+00:00") }
        assertEquals(BoardColumn.OVERDUE,due(22).place("recipient"))
        assertEquals(BoardColumn.TODAY,due(22,"done").place("recipient"))
        assertEquals(BoardColumn.TODAY,due(23).place("recipient"))
        assertEquals(BoardColumn.TOMORROW,due(24).place("recipient"))
        assertEquals(BoardColumn.LATER,due(25).place("recipient"))
        assertEquals(BoardColumn.UNDATED,entry("quest").place("recipient"))
        val missed=due(23).apply { row.put("overdue",true).put("overdue_at","2026-12-23T12:00:00+00:00") }
        assertEquals(BoardColumn.OVERDUE,missed.place("recipient"))
        missed.row.put("deadline","2026-12-24T12:00:00+00:00")
        assertEquals(BoardColumn.TOMORROW,missed.place("recipient"))
        assertEquals(BoardColumn.TODAY,entry("reward",requested=true).place("giver"))
        assertEquals(BoardColumn.UNDATED,entry("reward",requested=true).place("recipient"))
        assertEquals(BoardColumn.TODAY,entry("reward","review").place("recipient"))
        assertEquals(BoardColumn.TODAY,entry("penalty","review").place("giver"))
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
