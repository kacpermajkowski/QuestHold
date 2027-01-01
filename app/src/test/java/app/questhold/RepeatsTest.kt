// Database recurrence updates require SQL and are checked in the series suite.
package app.questhold

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.*

class RepeatsTest {
    private val now=Instant.parse("2026-12-24T12:00:00Z")
    private val first=LocalDate.parse("2026-12-24")
    private fun due(day:Int)=first.plusDays(day.toLong()).atTime(18,0).toInstant(ZoneOffset.UTC).toString()
    private fun rule(unit:String="day",every:Int=1,schedule:String="fixed")=
        JSONObject().put("repeat",true).put("unit",unit).put("every",every).put("schedule",schedule).put("zone","UTC")
    private fun quest(id:String="q",day:Int=0,vararg more:Pair<String,Any?>)=Entry(JSONObject().put("id",id).put("h","h").put("state","active")
        .put("giver","me").put("creator","me").put("visibility","all").put("deadline",due(day)).put("created","2026-12-20T12:00:00Z")
        .put("changed","2026-12-20T12:00:00Z").put("config",rule()).put("data",JSONObject().put("signature","s")).with(*more),JSONObject().put("title","Old"),null)
    private fun upcoming(list:List<Entry>)=Upcoming(list,ZoneOffset.UTC)
    private fun List<Entry>.on(day:Int)=upcoming(this).on(first.plusDays(day.toLong())).singleOrNull()
    // The titles of the coming days, stored or not.
    private fun List<Entry>.days(vararg range:Int)=range.map { day ->
        find { !it.removed && it.slot==due(day) }?.let { it.title+if(it.closed)"!" else "" } ?: on(day)?.title ?: "-" }.joinToString(" ")
    private fun List<Entry>.apply(op:String,quest:Entry,id:String,args:JSONObject,title:String?=null):List<Entry> {
        args.nameDay(quest)
        return with(listOf(LocalChange("h","game",op,id,args,title?.let { JSONObject().put("title",it) },at=now)),"me")
    }
    private fun List<Entry>.edit(quest:Entry,id:String=quest.id,title:String="New",due:String=quest.row.value("deadline"),config:JSONObject=quest.cfg)=
        apply("edit",quest,id,JSONObject().put("scope","future").put("giver","me").put("visibility","all").put("deadline",due).put("config",config),title)
    private fun List<Entry>.remove(quest:Entry,span:Span,id:String=quest.id)=apply("remove",quest,id,JSONObject().put("scope",span.key))
    private fun List<Entry>.done(day:Int)=apply("complete",on(day)!!,"done$day",JSONObject())

    @Test fun queuedOccurrenceNeedsACurrentScheduleAndUsesTheRecalculatedTime() {
        val day=listOf(quest()).on(2)!!
        fun replay(source:Entry)=listOf(source).apply("complete",day,"extra",JSONObject())
        for(change in listOf("series_end" to due(2),"renewed" to true,"config" to rule(every=2),
            "config" to rule(schedule="after"),"series_anchor" to instant(due(0)).plusSeconds(7201).toString())) {
            val source=quest("q",0,change)
            assertEquals(listOf(source),replay(source))
        }
        for(offset in listOf(-7200L,7200L)) {
            val source=quest("q",0,"series_anchor" to instant(due(0)).plusSeconds(offset).toString())
            val done=replay(source).single { it.completed }
            assertEquals(instant(due(2)).plusSeconds(offset),instant(done.slot))
        }
    }

    @Test fun twoPhonesCompletingTheSameUpcomingDayProduceOnlyOneResult() {
        val original=listOf(quest())
        val next=original.on(2)!!
        val first=original.apply("complete",next,"first",JSONObject())
        val result=first.apply("complete",next,"second",JSONObject())
        assertEquals(first,result)
        assertEquals("first",result.single { it.completed }.id)
        assertEquals("Old Old Old! Old",result.days(0,1,2,3))
    }

    @Test fun aStaleUpcomingEditCannotReplaceContentSavedUnderAnotherId() {
        val original=listOf(quest())
        val next=original.on(2)!!
        val first=original.edit(next,"first","Updated")
        val second=first.edit(next,"second","Stale")
        assertEquals(first,second)
        assertEquals("Old Old Updated Updated",second.days(0,1,2,3))
    }

    @Test fun aRemovedDayCannotBeCompletedFromAnOldCalendar() {
        val original=listOf(quest())
        val next=original.on(1)!!
        val removed=original.remove(next,Span.ONE,"deleted")
        assertEquals(removed,removed.apply("complete",next,"late",JSONObject()))
        assertEquals("Old - Old",removed.days(0,1,2))
    }

    @Test fun anUpcomingDayCannotBeCreatedByVolunteeringOrAnInvalidStep() {
        val original=listOf(quest())
        val day=original.on(1)!!
        assertEquals(original,original.apply("take",day,"extra",JSONObject().put("on",true)))
        for(step in listOf(-1,0,20001)) {
            val args=JSONObject().apply { nameDay(day);put("step",step) }
            val change=LocalChange("h","game","complete","extra",args,at=now)
            assertEquals(original,original.with(listOf(change),"me"))
        }
    }

    @Test fun aNewRuleStartsOnTheChosenDay() {
        val list=listOf(quest())
        val changed=list.edit(list.on(3)!!,"new",config=rule(every=2))
        assertEquals("Old Old Old New - New - New",changed.days(0,1,2,3,4,5,6,7))
        assertEquals("Turning it off keeps the earlier days","Old Old New - -",list.edit(list.on(2)!!,"new",config=JSONObject()).days(0,1,2,3,4))
        assertEquals("An earlier date replaces the days it passes","Old New New New",list.edit(list.on(3)!!,"new",due=due(1)).days(0,1,2,3))
    }

    @Test fun newContentKeepsTheDatesAndWhatIsFinished() {
        val list=listOf(quest()).done(4)
        val changed=list.edit(list.on(2)!!,"new")
        assertEquals("Old Old New New Old! New",changed.days(0,1,2,3,4,5))
        assertEquals("s",changed.on(3)!!.row.getJSONObject("data").value("signature"))
        // The current day is the last one before the change. The change of an earlier part reaches the later part too.
        assertEquals("Two Two Two Two Old! Two",changed.edit(changed.first { it.id=="q" },title="Two").days(0,1,2,3,4,5))
    }

    @Test fun anOverdueDayChangesTheLaterOnesOnly() {
        val list=listOf(quest("b",-2,"renewed" to true),quest("c",-1,"renewed" to true,"series" to "b","series_slot" to due(-1),"series_anchor" to due(-2),"series_index" to 1),
            quest("d",0,"series" to "b","series_slot" to due(0),"series_anchor" to due(-2),"series_index" to 2))
        assertEquals("Old New New New",list.edit(list[1]).days(-2,-1,0,1))
        val weekly=list.edit(list[1],config=rule("week"))
        assertEquals("Old New - - New",weekly.days(-2,-1,0,1,6))
        // Today is finished, so the changed day continues the series.
        val done=list.with(listOf(LocalChange("h","game","complete","d",at=now)),"me")
        assertEquals("Old New Old! New New",done.edit(list[1]).days(-2,-1,0,1,2))
    }

    @Test fun aMovedDayKeepsItsPlace() {
        val moved=listOf(quest("q",0,"deadline" to due(2),"series_slot" to due(0),"series_anchor" to due(0)))
        assertEquals("New New",moved.edit(moved[0]).days(0,1))
        assertEquals("- Old",moved.remove(moved[0],Span.ONE).days(0,1))
        assertTrue(moved.remove(moved[0],Span.FUTURE).isEmpty())
    }

    @Test fun deletingTakesOneTheLaterOrAll() {
        val list=listOf(quest()).done(4)
        val day=list.on(2)!!
        assertEquals("Old Old - Old Old! Old",list.remove(day,Span.ONE,"x").days(0,1,2,3,4,5))
        assertEquals("Old Old - - - -",list.remove(day,Span.FUTURE,"x").days(0,1,2,3,4,5))
        assertTrue(list.remove(day,Span.ALL,"x").isEmpty())
        // The current day continues the series, also when it is the one deleted.
        val rest=list.remove(list.first { it.id=="q" },Span.ONE)
        assertEquals("- Old Old Old Old! Old",rest.days(0,1,2,3,4,5))
        assertEquals("- Old - -",rest.remove(rest.on(2)!!,Span.FUTURE,"y").days(0,1,2,3))
        // Both parts of a changed series belong together.
        val split=list.edit(day,"new",config=rule(every=2))
        assertTrue(split.remove(split.on(6)!!,Span.ALL,"z").isEmpty())
        assertEquals("Old Old New - Old! - -",split.remove(split.on(6)!!,Span.FUTURE,"z").days(0,1,2,3,4,5,6))
    }

    // Moves or hands over one day as the board does.
    private fun List<Entry>.change(quest:Entry,span:Span,id:String=quest.id,start:String="",draft:EntryDraft):List<Entry> {
        val command=draft.command("UTC").about(quest,span,start)
        return with(listOf(LocalChange("h","game","edit",id,command.args,command.clear,at=now)),"me")
    }
    private fun List<Entry>.people(vararg range:Int)=range.map { day -> (find { !it.removed && it.slot==due(day) } ?: on(day))?.recipient?.ifEmpty { "any" } ?: "-" }.joinToString(" ")
    private fun List<Entry>.dates(from:Int=0)=upcoming(this).dates("q",instant(due(from))).map { it.toString() }
    private val strict=rule().put("autoFail",true).put("alarms",org.json.JSONArray().put(JSONObject().put("id","a").put("type","before").put("min",60)))

    @Test fun handingOverOneDayKeepsTheOthers() {
        val list=listOf(quest("q",0,"recipient" to "ann","config" to strict))
        val today=list.change(list[0],Span.ONE,draft=list[0].handedTo("bob","me"))
        assertEquals("bob ann ann",today.people(0,1,2))
        assertEquals("bob bob bob",list.change(list[0],Span.FUTURE,draft=list[0].handedTo("bob","me")).people(0,1,2))
        val day=list.on(2)!!
        assertEquals("ann ann bob ann",list.change(day,Span.ONE,"x",draft=day.handedTo("bob","me")).people(0,1,2,3))
        assertEquals("ann ann bob bob",list.change(day,Span.FUTURE,"x",draft=day.handedTo("bob","me")).people(0,1,2,3))
        // After one day went to someone, handing it over again can still reach the later ones, and those can go on their own.
        assertEquals("cid cid cid",today.change(today.first { it.id=="q" },Span.FUTURE,draft=today.first { it.id=="q" }.handedTo("cid","me")).people(0,1,2))
        val next=today.on(1)!!
        assertEquals("bob cid ann",today.change(next,Span.ONE,"y",draft=next.handedTo("cid","me")).people(0,1,2))
        assertEquals("ann",upcoming(today).lead(today.first { it.id=="q" })?.recipient)
    }

    @Test fun aDayWithoutADeadlineLeavesTheSettingsOfTheOthers() {
        val list=listOf(quest("q",0,"config" to strict))
        val free=list.change(list[0],Span.ONE,draft=list[0].movedTo(null,"me",now,ZoneOffset.UTC))
        val quest=free.first { it.id=="q" }
        assertEquals("",quest.row.value("deadline"))
        assertFalse(quest.cfg.optBoolean("autoFail"))
        fun kept(all:List<Entry>)=all.on(1)!!.cfg.let { it.optBoolean("autoFail") && it.reminders().size==1 }
        assertTrue(kept(free))
        val given=free.change(quest,Span.FUTURE,draft=quest.handedTo("bob","me"))
        assertTrue(kept(given))
        assertEquals("bob bob",given.people(0,1))
        // Back on a day with the later ones, it has its settings again.
        val later=quest.movedLater(first.plusDays(1),upcoming(free).lead(quest),"me",now,ZoneOffset.UTC)
        val back=free.change(quest,Span.FUTURE,start=later.start,draft=later.draft)
        assertTrue(back.first { it.id=="q" }.cfg.optBoolean("autoFail"))
        assertEquals(listOf(due(1),due(2),due(3)),back.dates())
    }

    @Test fun movingADayLeavesAGapOrTakesTheLaterOnesAlong() {
        val list=listOf(quest("q",0,"config" to rule("week")))
        val day=upcoming(list).on(first.plusDays(7)).single()
        val alone=list.change(day,Span.ONE,"x",draft=day.movedTo(first.plusDays(6),"me",now,ZoneOffset.UTC))
        assertEquals(listOf(due(6),due(14),due(21)),alone.dates(6))
        val later=day.movedLater(first.plusDays(6),list[0],"me",now,ZoneOffset.UTC)
        assertEquals("",later.start)
        val along=list.change(day,Span.FUTURE,"x",draft=later.draft)
        assertEquals(listOf(due(0),due(6),due(13)),along.dates())
        // The day that continues the series moves alone, and then with the others. Only one schedule is left.
        val moved=list.change(list[0],Span.ONE,draft=list[0].movedTo(first.plusDays(2),"me",now,ZoneOffset.UTC))
        assertEquals(listOf(due(2),due(7),due(14)),moved.dates())
        val quest=moved.first { it.id=="q" }
        assertEquals(listOf(due(3),due(10),due(17)),moved.change(quest,Span.FUTURE,draft=quest.movedTo(first.plusDays(3),"me",now,ZoneOffset.UTC)).dates())
    }

    @Test fun aPassedHourMovesOnlyTheChosenDay() {
        val list=listOf(quest("q",-1,"deadline" to "2026-12-23T09:00:00Z"))
        val later=list[0].movedLater(first,list[0],"me",now,ZoneOffset.UTC)
        assertEquals("2026-12-24T23:59:00Z",later.draft.deadline)
        val changed=list.change(list[0],Span.FUTURE,start=later.start,draft=later.draft)
        assertEquals(listOf("2026-12-24T23:59:00Z","2026-12-25T09:00:00Z","2026-12-26T09:00:00Z"),changed.dates())
    }

    @Test fun undoingBringsBackTheWholeSeries() {
        val start=listOf(quest("q",0,"recipient" to "ann")).done(4)
        val list=start.remove(start.on(5)!!,Span.ONE,"gone")
        val day=list.on(3)!!
        val command=day.movedTo(first.plusDays(1),"me",now,ZoneOffset.UTC).command("UTC").about(day,Span.FUTURE)
        val edit=LocalChange("h","game","edit","x",command.args,command.clear,at=now)
        fun shape(all:List<Entry>)=all.map { it.id to it.row.toString() }.toSet()
        assertNotEquals(shape(list),shape(list.with(listOf(edit),"me")))
        // Also when the list from the server already has the edit, and after a restart, when only the queue is left.
        assertEquals(shape(list),shape(list.with(listOf(edit),"me").with(listOf(LocalChange("h","game","restore","x",before=list)),"me")))
        assertEquals(shape(list),shape(list.with(listOf(edit,LocalChange("h","game","restore","x")),"me")))
    }

    @Test fun theLastDayHasNothingAfterIt() {
        val list=listOf(quest())
        assertTrue(upcoming(list).goesOn(list[0]))
        val ended=list.remove(list.on(2)!!,Span.FUTURE,"x")
        assertTrue(upcoming(ended).goesOn(ended[0]))
        assertFalse(upcoming(ended).goesOn(ended.on(1)!!))
        assertFalse(upcoming(listOf(quest("q",0,"config" to rule(schedule="after")))).goesOn(quest()))
    }

    @Test fun aPastDayIsDeletedForGood() {
        val list=listOf(quest("b",-1,"renewed" to true),quest("c",0,"series" to "b","series_slot" to due(0),"series_anchor" to due(-1),"series_index" to 1))
        assertEquals(listOf("c"),list.remove(list[0],Span.ONE).map { it.id })
        val plain=listOf(quest("p",0,"config" to JSONObject()))
        assertTrue(plain.remove(plain[0],Span.ONE).isEmpty())
    }

    @Test fun anUpcomingDayKeepsItsNameWhenItGetsARow() {
        val list=listOf(quest())
        val day=list.on(2)!!
        assertEquals(day.id,upcoming(list).find(day.id)?.id)
        assertEquals("done2",upcoming(list.done(2)).find(day.id)?.id)
        assertNull(upcoming(list.remove(day,Span.ONE,"x")).find(day.id))
        // Another row continues the series after midnight.
        val next=listOf(quest("q",0,"renewed" to true),quest("r",1,"series" to "q","series_slot" to due(1),"series_anchor" to due(0),"series_index" to 1))
        assertEquals(day.id,upcoming(next).find(day.id)?.id)
        val draft=EntryDraft(DraftKey("me","h"),day)
        assertTrue(draft.readable(day,"me"))
        assertFalse(draft.stale(day))
        assertTrue(draft.stale(upcoming(list.done(2)).find(day.id)))
    }

    @Test fun deletedDaysHaveNoEventsAndOthersCannotEdit() {
        val list=listOf(quest())
        assertTrue(EventFeed(list.remove(list[0],Span.ONE)).letters(null,emptyMap(),false).isEmpty())
        val args=JSONObject().put("scope","future").put("giver","me").put("config",JSONObject())
        val edit=listOf(LocalChange("h","game","edit","q",args,JSONObject().put("title","New"),at=now))
        assertEquals("Old Old",list.with(edit,"bob").days(0,1))
    }

    @Test fun theKeeperChangesASeriesAsItsGiverWould() {
        val list=listOf(quest())
        val day=list.on(2)!!
        val args=JSONObject().put("scope","future").put("giver","bob").put("visibility","all").put("deadline",day.row.value("deadline")).put("config",day.cfg)
        args.nameDay(day)
        val changed=list.with(listOf(LocalChange("h","game","edit","new",args,JSONObject().put("title","New"),at=now)),"bob",true)
        assertEquals("Old Old New New",changed.days(0,1,2,3))
        assertEquals(setOf("me"),changed.map { it.giver }.toSet())
    }
}
