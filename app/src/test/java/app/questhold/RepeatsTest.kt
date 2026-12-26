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
