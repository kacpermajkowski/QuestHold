// Wheel gestures require a rendered editor and are covered in EntryEditorTest.
package app.questhold

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.*

class EntryDueTest {
    @Test fun choosingMinutesInTheSecondAutumnHourCannotPutTheDeadlineInThePast() {
        val second=ZonedDateTime.parse("2028-10-29T02:10+01:00[Europe/Warsaw]")
        val form=draft { deadline=second.plusMinutes(5).toInstant().toString() }
        form.setDueMinute(20,second)
        assertEquals(second.plusMinutes(10).toInstant(),instant(form.deadline))
        assertEquals(9,form.reminderRoom(second))
        assertEquals(form.deadline,dueOn(second.toLocalDate(),LocalTime.of(2,20),second.toInstant(),zone))
        val first=second.withEarlierOffsetAtOverlap()
        assertEquals(first.plusMinutes(10).toInstant().toString(),dueOn(first.toLocalDate(),LocalTime.of(2,20),first.toInstant(),zone))
        assertEquals(69,form.reminderRoom(first))
    }

    @Test fun oneNanosecondBeforeTheReminderIsStillInTime() {
        val due=now.plusMinutes(10)
        val form=draft { deadline=due.toInstant().toString() }
        assertEquals(9,form.reminderRoom(now))
        assertEquals(10,form.reminderRoom(now.minusNanos(1)))
        assertEquals(9,form.reminderRoom(now.plusNanos(1)))
    }
    private val zone=ZoneId.of("Europe/Warsaw")
    private val now=ZonedDateTime.of(2026,12,25,12,0,0,0,zone)
    private fun draft(edit:EntryDraft.()->Unit={})=EntryDraft(DraftKey("me","h"),null).apply(edit)
    private fun EntryDraft.due()=dueAt(zone).toString()
    private fun day(text:String)=LocalDate.parse(text)
    private fun before(id:String,min:Int)=JSONObject().put("id",id).put("type","before").put("min",min)
    private fun EntryDraft.ids()=alarms.map { it.value("id") }

    @Test fun theDefaultHourIsSixHoursAwayOrTheEndOfTheDay() {
        fun at(time:String,on:String="2026-12-25")=defaultDue(day(on),LocalDateTime.parse("2026-12-25T$time")).toString()
        assertEquals("2026-12-25T18:00",at("12:00"))
        assertEquals("2026-12-25T18:05",at("12:01"))
        assertEquals("2026-12-25T23:55",at("17:55"))
        assertEquals("2026-12-25T23:59",at("17:56"))
        assertEquals("2026-12-25T23:59",at("20:30"))
        assertEquals("2026-12-26T23:59",at("12:00","2026-12-26"))
    }

    @Test fun theHourFollowsTheDayUntilItIsChosen() {
        val draft=draft { setDueDay(day("2026-12-25"),now) }
        assertEquals("2026-12-25T18:00",draft.due())
        draft.setDueDay(day("2026-12-28"),now)
        assertEquals("2026-12-28T23:59",draft.due())
        draft.setDueHour(9,now)
        assertEquals("2026-12-28T09:00",draft.due())
        // Nine has passed today, but it returns on the next day.
        draft.setDueDay(day("2026-12-25"),now)
        assertEquals("2026-12-25T18:00",draft.due())
        draft.setDueDay(day("2026-12-26"),now)
        assertEquals("2026-12-26T09:00",draft.due())
    }

    @Test fun theHourAndMinutesNeverMoveTheDay() {
        val draft=draft { setDueDay(day("2026-12-31"),now) }
        for((hour,minute) in listOf(23 to 55,0 to 0,23 to 59)) {
            draft.setDueMinute(minute,now)
            draft.setDueHour(hour,now)
            assertEquals(day("2026-12-31").atTime(hour,minute),draft.dueAt(zone))
        }
        // Today only the later minutes of this hour are left.
        val today=draft { setDueDay(day("2026-12-25"),now);setDueMinute(0,now);setDueHour(12,now) }
        assertEquals("2026-12-25T12:05",today.due())
    }

    @Test fun theHourGoesAroundTodayPastTheHoursThatAreOver() {
        val draft=draft { setDueDay(day("2026-12-25"),now);setDueMinute(15,now);setDueHour(23,now) }
        assertEquals("2026-12-25T23:15",draft.due())
        val late=now.withMinute(30)
        for(hour in 0..12) {
            draft.setDueHour(hour,late)
            assertEquals("2026-12-25T12:35",draft.due())
        }
        draft.setDueHour(13,late)
        assertEquals("2026-12-25T13:15",draft.due())
    }

    @Test fun theDateWheelsMoveEachOther() {
        val draft=draft { setDueDay(day("2026-12-31"),now) }
        draft.setDueMonth(monthIndex(draft.dueAt(zone)!!.toLocalDate())+1,now)
        assertEquals("2027-01-31T23:59",draft.due())
        draft.setDueMonth(monthIndex(draft.dueAt(zone)!!.toLocalDate())+1,now)
        assertEquals("2027-02-28T23:59",draft.due())
        draft.setDueMonth(monthIndex(draft.dueAt(zone)!!.toLocalDate())+1,now)
        assertEquals("2027-03-31T23:59",draft.due())
        draft.setDueYear(2028,now)
        assertEquals("2028-03-31T23:59",draft.due())
        // A day that has passed is never chosen.
        draft.setDueYear(2026,now)
        assertEquals("2026-12-25",draft.dueAt(zone)!!.toLocalDate().toString())
    }

    @Test fun anExistingDeadlineKeepsItsExactTime() {
        val draft=draft { deadline="2026-12-27T07:32:00Z";timeSet=true;minuteSet=true }
        draft.setDueDay(day("2026-12-30"),now)
        assertEquals("2026-12-30T08:32",draft.due())
        draft.setDueHour(10,now)
        assertEquals("2026-12-30T10:32",draft.due())
    }

    @Test fun remindersThatNoLongerFitStepAsideAndReturn() {
        val draft=draft { setDueDay(day("2026-12-28"),now);alarms=listOf(before("day",1440),before("ten",10)) }
        draft.setDueDay(day("2026-12-25"),now)
        assertEquals(setOf("ten"),draft.ids().toSet())
        assertEquals(1,draft.command("UTC").args.getJSONObject("config").getJSONArray("alarms").length())
        val stored=EntryDrafts().apply { restore(listOf(JSONObject(draft.store().toString())),emptyList()) }[draft.key]!!
        for(one in listOf(draft,stored)) {
            one.setDueDay(day("2026-12-28"),now)
            assertEquals(setOf("day","ten"),one.ids().toSet())
        }
        draft.clearDue(now)
        assertTrue(draft.ids().isEmpty())
        assertFalse(draft.check(null,EntryAudience(JSONObject())).invalidReminder)
    }

    @Test fun aRepeatingQuestKeepsRemindersForItsLaterDays() {
        val draft=draft { setDueDay(day("2026-12-28"),now);alarms=listOf(before("day",1440));setRepeat("week",1,now) }
        draft.setDueDay(day("2026-12-25"),now)
        assertEquals(listOf("day"),draft.ids())
        draft.clearRepeat(now)
        assertTrue(draft.alarms.isEmpty())
    }

    @Test fun changingAReminderReplacesItAndEqualOnesBecomeOne() {
        val rule=before("a",60)
        val draft=draft { setDueDay(day("2026-12-28"),now);alarms=listOf(rule);reminding=rule;putReminder(90,now) }
        assertEquals(listOf("a","90"),draft.alarms.single().let { a -> listOf("id","min").map { a.get(it).toString() } })
        assertEquals(60,rule.getInt("min"))
        draft.reminding=null
        draft.putReminder(30,now)
        draft.reminding=null
        draft.putReminder(30,now)
        assertEquals(3,draft.alarms.size)
        draft.tidyReminders()
        assertEquals(listOf(90,30),draft.alarms.map { it.optInt("min") })
        // A reminder without a deadline brings the default one.
        assertEquals("2026-12-25T18:00",draft { putReminder(60,now) }.due())
    }

    @Test fun theFirstReminderIsAnHourBeforeOrLessWhenTheDeadlineIsClose() {
        val far=draft { firstReminder(now) }
        assertEquals("2026-12-25T18:00",far.due())
        assertEquals(60,far.alarms.single().getInt("min"))
        assertSame(far.alarms.single(),far.reminding)
        fun at(minutes:Long)=draft { deadline=now.plusMinutes(minutes).toInstant().toString();firstReminder(now) }.alarms.map { it.getInt("min") }
        assertEquals(listOf(listOf(60),listOf(10),listOf(5),emptyList()),listOf(61L,60L,8L,1L).map(::at))
    }

    @Test fun eachReminderRangeReachesItsNeighbors() {
        val far=100000
        assertEquals(listOf(59,60,1380,1440),listOf(0,1,23,24).map(RemindSpan.HOURS::at))
        assertEquals(1380,RemindSpan.DAYS.at(0))
        assertEquals(60,RemindSpan.MINUTES.at(60))
        assertEquals(listOf(60,24,30),RemindSpan.values().map { it.high(far) })
        // Only what is still ahead can be chosen.
        assertEquals(listOf(60,3,0),RemindSpan.values().map { it.high(200) })
        assertEquals(40,RemindSpan.MINUTES.high(40))
        for(room in listOf(1,5,59,60,200,1439,1440,5000,far))for(span in RemindSpan.values().filter { it.largest(room)>0 }) {
            val ticks=span.ticks(room)
            assertEquals(ticks.sorted().distinct(),ticks)
            assertTrue(ticks.all { span.at(it)<=room })
            assertTrue("$span $room",ticks.size<=8)
        }
        assertEquals(30,RemindSpan.MINUTES.suggest(far,setOf(10,5,15)))
        assertEquals(RemindSpan.MINUTES,RemindSpan.of(90))
        assertEquals(60,RemindSpan.MINUTES.place(90,far))
    }

    @Test fun repeatingCountsFromTheDeadline() {
        val draft=draft { setRepeat("month",1,now) }
        assertEquals("2026-12-25T18:00",draft.due())
        draft.setDueDay(day("2027-01-31"),now)
        fun days(current:Entry?=null)=draft.coming(current,zone).map { it.atZone(zone).toLocalDate().toString() }
        assertEquals(listOf("2027-02-28","2027-03-31","2027-04-30"),days())
        draft.setRepeat("month",40,now)
        assertEquals("11",draft.every)
        draft.setRepeat("day",2,now)
        assertEquals("2027-02-02",days().first())
        // A series that began on the 31st still remembers it in February.
        val row=JSONObject().put("id","q").put("giver","me").put("state","active").put("deadline","2027-02-28T17:00:00Z")
            .put("series_anchor","2027-01-31T17:00:00Z").put("series_index",1).put("series_slot","2027-02-28T17:00:00Z")
            .put("config",JSONObject().put("unit","month").put("every",1).put("schedule","fixed").put("zone","Europe/Warsaw"))
        val quest=Entry(row,JSONObject().put("title","Rent"),null)
        val edit=EntryDraft(DraftKey("me","h"),quest)
        assertEquals("2027-03-31",edit.coming(quest,zone).first().atZone(zone).toLocalDate().toString())
    }

    @Test fun amountsReadWellInBothLanguages() {
        assertEquals(listOf("Every week","Every 2 weeks"),listOf(1,2).map { ruleLabel("week",it,false) })
        assertEquals(listOf("Co tydzień","Co 2 tygodnie","Co 5 tygodni","Co 12 tygodni","Co 22 tygodnie"),listOf(1,2,5,12,22).map { ruleLabel("week",it,true) })
        assertEquals(listOf("1 hour","90 minutes","2 days"),listOf(60,90,2880).map { timeBefore(it,false) })
        assertEquals("10 min",timeBefore(10,false,true))
        val today=day("2026-12-25")
        assertEquals("Today, 23:59",dueText(today.atTime(23,59),today,false))
        assertEquals("Fri 1 Jan, 18:00",dueText(day("2027-01-01").atTime(18,0),today,false))
        assertEquals("1 Jan 2030, 18:00",dueText(day("2030-01-01").atTime(18,0),today,false))
    }

    @Test fun rolesKeepTheirColorsAndDefaultIsNotListed() {
        val audience=EntryAudience(JSONObject().put("roles",JSONArray().put(JSONObject().put("id","d").put("title","Default").put("priority",0))
            .put(JSONObject().put("id","kids").put("title","Kids").put("priority",1).put("color",0xF2C14E))))
        assertEquals(setOf("kids"),audience.roles.keys)
        assertEquals(androidx.compose.ui.graphics.Color(0xFFF2C14E),audience.colors["kids"])
    }
}
