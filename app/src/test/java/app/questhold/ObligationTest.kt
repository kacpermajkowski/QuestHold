package app.questhold

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ObligationTest {
    private fun entry(kind:String,state:String="active",requested:Boolean=false,disputed:Boolean=false,
                      minutes:Int=0,readable:Boolean=true):Entry {
        val row=JSONObject().put("id","id").put("kind",kind).put("state",state)
            .put("giver","giver").put("recipient","recipient").put("requested",requested)
            .put("disputed",disputed).put("config",JSONObject().put("minutes",minutes))
        return Entry(row,if(readable)JSONObject() else null,null)
    }

    @Test fun rewardDecisionsBelongToRecipient() {
        val reward=entry("reward",requested=true)
        assertEquals(ObligationSection.REQUESTED,reward.obligationSection("giver"))
        assertEquals(ObligationAction.CLAIM_REWARD,reward.primaryAction("giver",false,false))
        assertEquals(ObligationAction.REDEEM,reward.primaryAction("recipient",true,false))
        val review=entry("reward","review")
        assertEquals(ObligationSection.DECIDE,review.obligationSection("recipient"))
        assertEquals(ObligationSection.WAITING,review.obligationSection("giver"))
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
        assertEquals(ObligationSection.DECIDE,review.obligationSection("giver"))
        assertEquals(ObligationAction.APPROVE,review.primaryAction("giver",false,false))
        assertNull(review.primaryAction("recipient",true,true))
        assertEquals(ObligationAction.EXECUTE,entry("penalty").primaryAction("giver",false,false))
    }

    @Test fun guardRetryAndUnavailableActions() {
        val claim=entry("reward",disputed=true)
        assertNull(claim.primaryAction("giver",true,false))
        assertEquals(ObligationAction.CLAIM_REWARD,claim.primaryAction("giver",true,true))
        assertNull(entry("penalty","running").primaryAction("giver",true,true))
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
        assertEquals("Time to object · 1 d 2 h",obligationCountdown(true,93600,false,false))
        assertEquals("Do końca kary · 01:01:01",obligationCountdown(false,3661,true,true))
        assertEquals("Awaiting update",obligationCountdown(true,0,false,true))
    }
}
