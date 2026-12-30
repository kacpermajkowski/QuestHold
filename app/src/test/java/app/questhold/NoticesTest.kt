// Fixed timestamps isolate eligibility. NotificationTrayTest checks posted news and device push needs Android services.
package app.questhold

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class NoticesTest {

    @Test fun mutingATypeAffectsOnlyThatTypeInTheChosenHouse() {
        for(type in NoticeType.entries) {
            val group=JSONObject().put("id","h").put("silenced",JSONArray().put(type.key))
            val groups=JSONObject().put("holds",JSONArray().put(group).put(JSONObject().put("id","other")))
            for(event in NoticeType.entries) {
                assertEquals(type.key,event!=type,holdSends(groups,"h",event))
                assertTrue(holdSends(groups,"other",event))
            }
        }
    }

    @Test fun volunteerAndCompletionNewsTracksOfflineActionsAndTheirUndo() {
        val open=quest()
        fun Entry.act(op:String,person:String,on:Boolean=true)=after(
            LocalChange("h","game",op,id,JSONObject().put("on",on),at=now),person)!!
        val volunteered=open.act("take","ann").act("take","bob")
        val withdrawn=volunteered.act("take","bob",false)
        val done=withdrawn.act("complete","bob")
        val reopened=done.act("undo","cid")
        assertEquals(listOf("ann","bob"),hears("quest_changed","taken",volunteered))
        assertTrue(hears("quest_changed","taken",withdrawn).isEmpty())
        assertEquals(listOf("ann","cid"),hears("quest_done","done",done))
        assertTrue(hears("quest_done","done",reopened).isEmpty())
        assertEquals(listOf("ann"),hears("quest_done","undone",reopened))
        assertTrue(open.concerns("bob"))
    }

    private val now=Instant.parse("2026-12-26T12:00:00Z")
    private fun quest(vararg values:Pair<String,Any?>)=Entry(JSONObject().put("id","q").put("state","active").put("creator","cid")
        .put("changed","2026-12-26T11:00:00Z").put("config",JSONObject()).with(*values),JSONObject(),null)
    private fun volunteers(vararg people:String)="volunteers" to JSONArray(people.toList())
    private fun hears(type:String,event:String,quest:Entry?)=listOf("ann","bob","cid").filter { stillNews(type,event,quest,it,now) }

    @Test fun aDeletedQuestTakesItsNewsBackExceptItsEnd() {
        for(gone in listOf(null,quest("state" to "removed"))) {
            assertTrue(hears("quest_assigned","new",gone).isEmpty())
            assertTrue(hears("quest_done","done",gone).isEmpty())
            assertEquals(3,hears("quest_changed","removed",gone).size)
            assertEquals(3,hears("quest_changed","cancelled",gone).size)
        }
    }

    @Test fun aQuestThatCannotBeOpenedYetKeepsItsNews() {
        assertEquals(3,hears("quest_assigned","new",quest("recipient" to "ann").copy(clear=null)).size)
    }

    @Test fun newsFollowsWhomTheQuestConcerns() {
        assertEquals(listOf("bob"),hears("quest_assigned","new",quest("recipient" to "bob")))
        assertTrue(hears("quest_assigned","new",quest()).isEmpty())
        assertEquals(listOf("ann","bob","cid"),hears("quest_new","new",quest()))
        assertEquals(listOf("ann"),hears("quest_new","new",quest(volunteers("ann"))))
        assertEquals(listOf("bob"),hears("quest_changed","edited",quest("recipient" to "bob")))
        // Its giver hears when the Keeper edits it.
        assertEquals(listOf("ann","bob"),hears("quest_changed","edited",quest("recipient" to "bob","giver" to "ann")))
        // Completing it later does not make the assignment untrue.
        assertEquals(listOf("bob"),hears("quest_assigned","new",quest("recipient" to "bob","state" to "done")))
    }

    @Test fun volunteeringIsNewsWhileSomeoneElseVolunteers() {
        assertTrue(hears("quest_changed","taken",quest(volunteers("ann"))).isEmpty())
        assertEquals(listOf("ann","bob"),hears("quest_changed","taken",quest(volunteers("ann","bob"))))
        assertTrue(hears("quest_changed","taken",quest(volunteers())).isEmpty())
    }

    @Test fun completionIsNewsUntilItIsUndone() {
        val done=quest("recipient" to "bob","state" to "done","done_by" to "ann")
        assertEquals(listOf("bob","cid"),hears("quest_done","done",done))
        assertEquals(listOf("cid"),hears("quest_done","done",quest("recipient" to "bob","state" to "late","done_by" to "bob")))
        assertTrue(hears("quest_done","done",quest("recipient" to "bob")).isEmpty())
        assertEquals(listOf("bob"),hears("quest_done","undone",quest("recipient" to "bob")))
        assertTrue(hears("quest_done","undone",done).isEmpty())
    }

    @Test fun aMissedDeadlineIsNewsUntilItMovesAhead() {
        fun missed(deadline:String?,vararg more:Pair<String,Any?>)=hears("quest_missed","overdue",quest("recipient" to "bob","overdue" to true,
            "overdue_at" to "2026-12-25T10:00:00Z","deadline" to deadline,*more))
        assertEquals(listOf("bob","cid"),missed("2026-12-25T10:00:00Z"))
        assertTrue(missed("2026-12-27T10:00:00Z").isEmpty())
        assertTrue(missed(null).isEmpty())
        // The new deadline has passed as well.
        assertEquals(listOf("bob","cid"),missed("2026-12-26T10:00:00Z"))
        // Completed before the new deadline.
        assertTrue(missed("2026-12-26T11:30:00Z","state" to "late").isEmpty())
        assertTrue(hears("quest_missed","overdue",quest("recipient" to "bob","deadline" to "2026-12-27T10:00:00Z")).isEmpty())
        assertEquals(listOf("bob","cid"),hears("quest_missed","failed",quest("recipient" to "bob","state" to "failed")))
        assertTrue(hears("quest_missed","failed",quest("recipient" to "bob")).isEmpty())
    }

    @Test fun overtakenNewsIsLeftOutBeforeItIsShown() {
        fun news(type:String,event:String,item:String)=JSONObject().put("type",type).put("event",event).put("item",item)
        val items=listOf(news("quest_assigned","new","q"),news("quest_new","new","gone"),news("message","new","m"),news("quest_changed","removed","gone"))
        assertEquals(listOf("message","quest_changed"),items.current(listOf(quest("recipient" to "bob")),"ann").map { it.value("type") })
        assertEquals(listOf("quest_assigned","message","quest_changed"),
            items.current(listOf(quest("recipient" to "bob")),"bob").map { it.value("type") })
    }

    @Test fun everyNotificationEventHasADistinctLocalizedLabel() {
        val events=mapOf("quest_assigned" to "new","quest_new" to "new",
            "quest_changed" to "edited taken cancelled removed","quest_done" to "done undone",
            "quest_missed" to "overdue failed","message" to "new","reaction" to "new","pin" to "pinned",
            "request" to "new","member" to "joined left removed keeper",
            "access" to "accepted declined removed deleted keeper role_added role_removed")
        for(pl in listOf(false,true)) {
            val seen=mutableSetOf(noticeLabel("unknown","unknown",pl))
            for((type,actions) in events) for(event in actions.split(" ")) {
                val label=noticeLabel(type,event,pl)
                assertTrue("$type/$event",label.isNotBlank() && seen.add(label))
                assertNotEquals(label,noticeLabel(type,event,!pl))
            }
        }
    }

    @Test fun silencingOneTypeIsLocalToItsHouse() {
        val groups=JSONObject("""{"holds":[{"id":"a","silenced":["message"]},{"id":"b"}]}""")
        for(type in NoticeType.entries) {
            assertEquals(type!=NoticeType.MESSAGE,holdSends(groups,"a",type))
            assertTrue(holdSends(groups,"b",type))
        }
    }

    @Test fun creatorWhoCompletedTheQuestDoesNotHearTheirOwnNewsEvenAsAVolunteer() {
        val done=quest("state" to "late","done_by" to "cid",volunteers("ann","cid"))
        assertEquals(listOf("ann"),hears("quest_done","done",done))
    }

    @Test fun postponementUsesTheClosingInstantForFinishedQuestsEvenAfterTimePasses() {
        fun missed(state:String,deadline:String)=hears("quest_missed","overdue",quest("state" to state,
            "overdue" to true,"overdue_at" to "2026-12-25T10:00:00Z","deadline" to deadline,"recipient" to "bob"))
        val audience=listOf("bob","cid")
        for(state in listOf("done","late","failed")) {
            assertEquals(audience,missed(state,"2026-12-26T12:00:00+01:00"))
            assertTrue(missed(state,"2026-12-26T11:00:00.001Z").isEmpty())
        }
        assertEquals(audience,missed("active",now.toString()))
        assertTrue(missed("active",now.plusMillis(1).toString()).isEmpty())
    }
}
