package app.questhold

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ReminderScheduleTest {
    private val now=1_800_000_000_000L
    private fun alarm(type:String)=JSONObject().put("type",type).put("when",now)

    @Test fun delayedBroadcastAfterRefreshCannotReplayDelivery() {
        val once=alarm("before")
        assertEquals(ReminderAction.SHOW,once.reminderAction(now,true))
        once.afterDelivery(now,true)
        assertEquals(ReminderAction.IDLE,once.reminderAction(now+100,true))
        assertEquals(ReminderAction.IDLE,once.reminderAction(now+200,true,restore=true))
        val cycle=alarm("cycle").put("min",12)
        cycle.afterDelivery(now,true)
        assertEquals(now+720000,cycle.nextWake())
        assertEquals(ReminderAction.WAIT,cycle.reminderAction(now+1000,true))
        assertEquals(ReminderAction.SHOW,cycle.reminderAction(now+780000,true))
        cycle.afterDelivery(now+780000,true)
        assertEquals(now+1500000,cycle.nextWake())
    }

    @Test fun muteSurvivesRebootAndCannotBeExtendedByDuplicateTap() {
        val rule=alarm("lasting")
        rule.afterDelivery(now,true)
        assertTrue(rule.muteReminder(now))
        val saved=JSONObject(rule.toString())
        assertFalse(saved.muteReminder(now+5000))
        assertEquals(now+900000,saved.nextWake())
        assertEquals(ReminderAction.WAIT,saved.reminderAction(now+899999,true,restore=true))
        assertEquals(ReminderAction.SHOW,saved.reminderAction(now+900000,true))
        saved.afterDelivery(now+900000,true)
        assertFalse(saved.has("mutedUntil"))
        assertEquals(ReminderAction.IDLE,saved.reminderAction(now+900001,true))
        assertEquals(ReminderAction.SHOW,saved.reminderAction(now+900001,true,restore=true))
        assertFalse(alarm("cycle").muteReminder(now))
    }

    @Test fun autoFailureCancelsEvenDuringMuteAndAfterSingleDelivery() {
        val end=now+120000
        for(type in listOf("before","cycle","lasting")) {
            val rule=alarm(type).put("end",end).put("min",30)
            rule.afterDelivery(now,true)
            if(type=="lasting") rule.muteReminder(now)
            assertEquals(end,rule.nextWake())
            assertEquals(ReminderAction.WAIT,rule.reminderAction(end-1,true))
            assertEquals(ReminderAction.CANCEL,rule.reminderAction(end,true,restore=true))
        }
        val overdue=alarm("lasting")
        overdue.afterDelivery(now,true)
        assertEquals(ReminderAction.SHOW,overdue.reminderAction(end,true,restore=true))
    }

    @Test fun permissionRecoveryDoesNotWaitForNextRetryOrFireEarly() {
        val rule=alarm("before")
        assertEquals(ReminderAction.WAIT,rule.reminderAction(now-1000,true))
        rule.afterDelivery(now,false)
        assertEquals(ReminderAction.WAIT,rule.reminderAction(now+1,false))
        assertEquals(ReminderAction.SHOW,rule.reminderAction(now+1,true))
        rule.afterDelivery(now+1,true)
        assertEquals(ReminderAction.IDLE,rule.reminderAction(now+2,true))
    }

    @Test fun summaryNamesAudienceSoundAndUnits() {
        val rule=alarm("cycle").put("min",15).put("sound","quiet")
        assertEquals("Every 15 min",rule.reminderLabel(false))
        assertEquals("Wszyscy z dostępem · Ciche",rule.reminderDetails(true))
        rule.put("type","lasting").put("only",true).put("sound","custom").put("loop",true)
        assertEquals("Questee only · Custom sound · Loop",rule.reminderDetails(false))
    }
}
