// Alarm delivery during Doze requires a running Android system and real elapsed time.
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

    private fun saved(rule:String,at:Long,time:Long=at)=JSONObject().put("rule",rule).put("title","Quest").put("due",now+5000).put("at",at).put("when",time)
    private fun next(at:Long,prior:JSONObject?)=JSONObject().put("rule","a").put("title","Quest").put("due",now+5000).put("at",at).continues(prior,now)

    @Test fun aShownReminderStaysShownWhenItsNewTimeHasPassedToo() {
        val shown=saved("a",now-2000,0)
        val moved=next(now-1000,shown)
        assertTrue(moved.delivered)
        assertEquals(ReminderAction.IDLE,moved.reminderAction(now,true))
        assertFalse(shown.sameReminder(moved))
        assertTrue(shown.sameReminder(next(now-2000,shown)))
    }

    @Test fun aShownReminderIsPlannedAgainWhenItsNewTimeIsAhead() {
        val moved=next(now+1000,saved("a",now-2000,0))
        assertFalse(moved.delivered)
        assertEquals(ReminderAction.WAIT,moved.reminderAction(now,true))
        assertEquals(ReminderAction.SHOW,moved.reminderAction(now+1000,true))
    }

    @Test fun aReminderNotYetShownFollowsItsNewTime() {
        assertEquals(now-1000,next(now-1000,saved("a",now+2000)).getLong("when"))
        assertEquals(now+3000,next(now+3000,saved("a",now+2000)).getLong("when"))
        assertEquals(now+3000,next(now+3000,null).getLong("when"))
        // One that Android blocked keeps its retry only while its time is the same.
        val blocked=saved("a",now-1000,now+RETRY_MS).put("blocked",true)
        assertTrue(blocked.sameReminder(next(now-1000,blocked)))
        assertTrue(next(now-1000,blocked).optBoolean("blocked"))
        assertEquals(ReminderAction.WAIT,next(now+1000,blocked).reminderAction(now,true))
    }

    @Test fun aReplacedRuleTakesOverTheShownReminder() {
        val kept=mapOf("x" to saved("a",now-2000,0),"y" to saved("b",now+2000))
        assertEquals(mapOf("a" to "x","b" to "y"),matchReminders(listOf(ReminderTime("b",now+1),ReminderTime("a",now-1)),kept,now))
        assertEquals(mapOf("c" to "x"),matchReminders(listOf(ReminderTime("c",now-1)),kept,now))
        // Its time is still ahead, so it is a new reminder.
        assertEquals(emptyMap<String,String>(),matchReminders(listOf(ReminderTime("c",now+1)),kept,now))
        // One shown reminder counts for one rule.
        assertEquals(mapOf("c" to "x"),matchReminders(listOf(ReminderTime("c",now-1),ReminderTime("d",now-1)),kept,now))
    }

    @Test fun exactMatchesAreReservedBeforeReusingAnyDeliveredReminder() {
        val kept=mapOf("x" to saved("same",now-1,0),"y" to saved("gone",now-1,0),
            "z" to saved("pending",now+1))
        val rules=listOf(ReminderTime("new",now),ReminderTime("same",now+10),ReminderTime("extra",now))
        assertEquals(mapOf("new" to "y","same" to "x"),matchReminders(rules,kept,now))
        assertEquals(3,kept.size)
    }

    @Test fun cutoffWinsOverBlockedDeliveryEvenWhenPermissionReturnsAtThatInstant() {
        val delayed=alarm().put("end",now+1)
        delayed.afterDelivery(now,false)
        assertEquals(now+1,delayed.nextWake())
        assertEquals(ReminderAction.SHOW,delayed.reminderAction(now,true))
        for(enabled in listOf(true,false))
            assertEquals(ReminderAction.CANCEL,delayed.reminderAction(now+1,enabled))
    }

    @Test fun reminderEditorBackReturnsToTheListOnlyIfOpenedFromIt() {
        val draft=EntryDraft(DraftKey("me","h"),null)
        val rule=alarm()
        draft.openReminder(rule)
        assertFalse(draft.reminderBack())
        draft.openReminder(rule)
        assertEquals("",draft.tray)
        draft.openReminders()
        draft.openReminder(null)
        assertTrue(draft.canGoBack())
        assertTrue(draft.reminderBack())
        assertEquals(RemindView.LIST,draft.remindView)
        assertNull(draft.reminding)
        assertFalse(draft.reminderBack())
        assertTrue(draft.alarms.isEmpty())
    }

    @Test fun remindersAreRememberedWhileACompletionCanBeUndone() {
        fun done(changed:String,state:String="done")=quest().let { Entry(it.row.put("state",state).put("changed",changed),it.clear,null) }
        val at=java.time.Instant.parse("2026-12-26T12:00:00Z").toEpochMilli()
        assertTrue(done("2026-12-25T13:00:00Z").canReturn(at))
        assertFalse(done("2026-12-25T10:00:00Z").canReturn(at))
        assertFalse(done("2026-12-26T11:00:00Z","active").canReturn(at))
    }

    @Test fun aReminderKeyIsNeverShared() {
        val key=newReminderKey("q","a") { false }
        assertEquals(key,newReminderKey("q","a") { false })
        assertNotEquals(key,newReminderKey("q","b") { false })
        assertNotEquals(key,newReminderKey("q","a") { it==key })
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
