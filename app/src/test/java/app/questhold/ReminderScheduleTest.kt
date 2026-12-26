package app.questhold

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ReminderScheduleTest {
    private val now=1_800_000_000_000L
    private fun alarm()=JSONObject().put("when",now)
    private fun quest(recipient:String="",vararg volunteers:String)=Entry(JSONObject().put("id","q").put("state","active")
        .put("recipient",recipient).put("volunteers",JSONArray(volunteers.toList())).put("deadline","2026-12-24T10:00:00Z")
        .put("config",JSONObject()),JSONObject(),null)
    private fun heard(quest:Entry)=listOf("ann","bob","cid").filter(quest::concerns)

    // tests/notices.mjs checks the same order on the server.
    @Test fun theAssignedPersonThenVolunteersThenEveryoneIsReminded() {
        assertEquals(listOf("bob"),heard(quest("bob")))
        assertEquals(listOf("ann","bob","cid"),heard(quest()))
        assertEquals(listOf("ann","cid"),heard(quest("","cid","ann")))
        // Volunteers of a quest that was assigned later no longer count.
        assertEquals(listOf("bob"),heard(quest("bob","ann")))
    }

    @Test fun volunteeringAndWithdrawingChangeWhoIsReminded() {
        fun take(on:Boolean)=LocalChange("h","game","take","q",JSONObject().put("on",on))
        val taken=quest().after(take(true),"ann")!!
        assertEquals(listOf("ann"),heard(taken))
        assertEquals(listOf("ann","bob"),heard(taken.after(take(true),"bob")!!))
        assertEquals(listOf("ann","bob","cid"),heard(taken.after(take(false),"ann")!!))
    }

    @Test fun onlyPlainRemindersCount() {
        val config=JSONObject("""{"alarms":[{"id":"a","type":"before","min":60,"sound":"quiet"},{"id":"b","type":"cycle","min":5}]}""")
        val rule=config.reminders().single()
        assertEquals(setOf("id","type","min"),rule.keys().asSequence().toSet())
        assertEquals("a" to 60,rule.value("id") to rule.getInt("min"))
    }

    @Test fun aNewDeadlineIsANewReminder() {
        val rule=JSONObject().put("id","a").put("min",60)
        val quest=quest()
        val key=quest.reminderKey(rule)
        assertEquals(key,quest("bob").reminderKey(rule))
        quest.row.put("deadline","2026-12-25T10:00:00Z")
        assertNotEquals(key,quest.reminderKey(rule))
    }

    @Test fun delayedBroadcastAfterRefreshCannotReplayDelivery() {
        val once=alarm()
        assertFalse(once.delivered)
        assertEquals(ReminderAction.WAIT,once.reminderAction(now-1,true))
        assertEquals(ReminderAction.SHOW,once.reminderAction(now,true))
        once.afterDelivery(now,true)
        assertTrue(once.delivered)
        assertEquals(ReminderAction.IDLE,once.reminderAction(now+100,true))
    }

    @Test fun autoFailureCancelsAlsoAfterDelivery() {
        val end=now+120000
        val rule=alarm().put("end",end)
        rule.afterDelivery(now,true)
        assertEquals(end,rule.nextWake())
        assertEquals(ReminderAction.WAIT,rule.reminderAction(end-1,true))
        assertEquals(ReminderAction.CANCEL,rule.reminderAction(end,true))
    }

    @Test fun permissionRecoveryDoesNotWaitForNextRetryOrFireEarly() {
        val rule=alarm()
        assertEquals(ReminderAction.WAIT,rule.reminderAction(now-1000,true))
        rule.afterDelivery(now,false)
        assertEquals(ReminderAction.WAIT,rule.reminderAction(now+1,false))
        assertEquals(ReminderAction.SHOW,rule.reminderAction(now+1,true))
        rule.afterDelivery(now+1,true)
        assertEquals(ReminderAction.IDLE,rule.reminderAction(now+2,true))
    }

    @Test fun theLabelSaysHowLongBefore() {
        val rule=JSONObject().put("min",90)
        assertEquals("1 h 30 min before due",rule.reminderLabel(false))
        assertEquals("1 h 30 min przed terminem",rule.reminderLabel(true))
    }
}
