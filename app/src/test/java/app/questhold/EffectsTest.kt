// Confirmation dialogs need a Compose host. These checks cover what users are told before acting.
package app.questhold

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class EffectsTest {
    private val now=Instant.parse("2026-03-01T10:00:00Z")
    private fun quest(state:String="done",due:Instant?=now,config:String="{}")=Entry(
        JSONObject().put("id","q").put("state",state).put("deadline",due?.toString())
            .put("config",JSONObject(config)),JSONObject(),null)

    @Test fun undoWarnsOnlyWhenReopeningAnOnTimeCompletionAfterItsDeadline() {
        for(pl in listOf(false,true)) {
            assertEquals("",quest(due=null).undoEffect(now,pl))
            assertEquals("",quest(due=now.plusSeconds(1)).undoEffect(now,pl))
            assertEquals("",quest("late").undoEffect(now,pl))
            assertTrue(quest().undoEffect(now,pl).contains(if(pl)"zaległe" else "overdue"))
            val automatic=quest(config="""{"autoFail":true}""")
            assertTrue(automatic.undoEffect(now,pl).contains(if(pl)"porażką" else "fails at once"))
        }
    }

    @Test fun deletingDoesNotPromiseAnotherOccurrenceOrEraseChatHistory() {
        val daily=quest(config="""{"unit":"day"}""")
        for(pl in listOf(false,true)) {
            val warning=if(pl)"powtórzenie" else "repetition"
            for(action in listOf("cancel","fail")) {
                assertTrue(warning in daily.effect(action,pl))
                assertFalse(warning in quest().effect(action,pl))
            }
            val removal=daily.effect("remove",pl)
            assertFalse(warning in removal)
            assertTrue((if(pl)"czacie" else "Chat events") in removal)
            assertEquals("",daily.effect("take",pl))
        }
    }

    @Test fun oneOccurrenceExplainsWhenTheNextOneDependsOnCompletion() {
        val after=quest(config="""{"schedule":"after","unit":"day"}""")
        val fixed=quest(config="""{"schedule":"fixed","unit":"day"}""")
        for(pl in listOf(false,true)) {
            assertTrue((if(pl)"Następne" else "next one") in Span.ONE.effect(after,pl))
            assertTrue((if(pl)"Pozostałe dni" else "other days") in Span.ONE.effect(fixed,pl))
            assertTrue((if(pl)"Poprzednie zostają" else "Previous ones stay") in Span.FUTURE.effect(fixed,pl))
            assertTrue((if(pl)"poprzednie i wykonane" else "previous and finished") in Span.ALL.effect(fixed,pl))
            assertEquals(3,Span.entries.map { it.label(pl) }.toSet().size)
        }
    }

    @Test fun destructiveHouseActionsExplainHowAccessChangesInBothLanguages() {
        val effects=mapOf("leave" to ("all your devices" to "wszystkich swoich urządzeniach"),
            "delete" to ("cannot be undone" to "nie można cofnąć"),
            "kick" to ("invites stop working" to "zaproszenia przestaną działać"),
            "ban" to ("until unbanned" to "nie odblokujesz"),
            "unban" to ("new invite" to "nowym zaproszeniem"),
            "transfer" to ("regular member" to "zwykłym członkiem"))
        for((action,words) in effects) {
            assertTrue(action,words.first in memberEffect(action,false))
            assertTrue(action,words.second in memberEffect(action,true))
        }
        assertEquals("",memberEffect("list",false))
    }
}
