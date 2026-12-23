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
    private fun Entry.sectionFor(me:String)=section(me,LocalDate.parse("2026-12-23"),ZoneOffset.UTC)

    @Test fun oneListPutsDecisionsFirstThenQuestsThenOpenPenaltiesAndRewards() {
        fun due(day:Int,state:String="active")=entry("quest",state).apply { row.put("deadline","2026-12-${day}T12:00:00+00:00") }
        assertEquals(EntrySection.OVERDUE,due(22).sectionFor("recipient"))
        assertEquals(EntrySection.TODAY,due(22,"done").sectionFor("recipient"))
        assertEquals(EntrySection.OVERDUE,due(23).apply { row.put("overdue",true) }.sectionFor("recipient"))
        assertEquals(EntrySection.TOMORROW,due(24).sectionFor("recipient"))
        val list=listOf(entry("reward"),entry("penalty"),entry("penalty","running"),entry("quest"),due(25),due(23),entry("reward","review"))
        assertEquals(listOf(EntrySection.DECIDE,EntrySection.TODAY,EntrySection.LATER,EntrySection.UNDATED,EntrySection.RUNNING,
            EntrySection.PENALTIES,EntrySection.REWARDS),list.map { it.sectionFor("recipient") }.sorted())
        assertEquals(EntrySection.GIVEN,entry("reward").sectionFor("giver"))
        assertEquals(EntrySection.OTHER,entry("penalty").sectionFor("viewer"))
    }

    @Test fun rewardDecisionsBelongToRecipient() {
        val reward=entry("reward",requested=true)
        assertEquals(EntrySection.REQUESTED,reward.sectionFor("giver"))
        assertEquals(ObligationAction.CLAIM_REWARD,reward.primaryAction("giver",false,false))
        assertEquals(ObligationAction.REDEEM,reward.primaryAction("recipient",true,false))
        val review=entry("reward","review")
        assertEquals(EntrySection.DECIDE,review.sectionFor("recipient"))
        assertEquals(EntrySection.WAITING,review.sectionFor("giver"))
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
        assertEquals(EntrySection.DECIDE,review.sectionFor("giver"))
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
