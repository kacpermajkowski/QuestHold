// Actual network refusals need the relay. These checks start from known error codes.
package app.questhold

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class ProblemsTest {
    @Test fun distinguishConnectionConflictAndAccess() {
        val texts=listOf<Exception>(IOException(),IllegalStateException("closed"),IllegalStateException("rank"),
            IllegalStateException("query returned no rows"),IllegalStateException("something new")).map { problemText(it,false) }
        assertEquals(texts.size,texts.toSet().size)
        assertNotEquals(problemText("closed",true),problemText("closed",false))
    }

    @Test fun newRefusalsHaveTheirOwnText() {
        for(pl in listOf(true,false)) {
            val texts=listOf("edit","closed","rank","period","full","capacity","unknown").map { problemText(it,pl) }
            assertEquals(texts.size,texts.toSet().size)
        }
    }

    @Test fun uploadFailuresSayWhatToDo() {
        assertEquals(UploadProblem.SIZE,uploadProblem(FileTooLarge()))
        assertEquals(UploadProblem.UNREADABLE,uploadProblem(UnreadableFile(IOException())))
        assertEquals(UploadProblem.OFFLINE,uploadProblem(IOException()))
        assertEquals(UploadProblem.OFFLINE,uploadProblem(SessionExpired()))
        assertEquals(UploadProblem.DENIED,uploadProblem(IllegalStateException("attachment denied")))
    }

    @Test fun cancellingSaysThatARepeatingQuestReturns() {
        fun quest(config:String)=Entry(JSONObject().put("id","q").put("state","active").put("config",JSONObject(config)),JSONObject(),null)
        assertFalse("repetition" in quest("{}").effect("cancel",false))
        assertTrue("repetition will still appear" in quest("""{"unit":"day"}""").effect("cancel",false))
    }

    @Test fun refusalsGroupAliasesAndNeverShowArbitraryServerDetails() {
        val groups=listOf("full","capacity","unavailable","invite limit","invite no longer authorized",
            "role sponsorship expired","changed|quest changed|stale","audience changed","edit",
            "closed|quest action|invalid action","occurrence","undo person","undo time","read only",
            "role|audience","membership|not member|not a member","member|recipient|target|invalid target|invalid recipient",
            "attachment denied|attachment owner|attachment unavailable","period|schedule|timezone|alarm",
            "rank|denied|self role|self order|self assignment|rule|remove|delete|create|giver|scope|protected denial|protected order|protected assignment|invite denied|role denied",
            "update","offline","Session expired","permission private","query returned no rows")
        for(pl in listOf(false,true)) {
            val fallback=problemText("",pl)
            assertEquals(fallback,problemText(IllegalStateException("unknown private detail"),pl))
            for(group in groups) {
                val codes=group.split('|')
                val expected=problemText(codes.first(),pl)
                assertNotEquals(group,fallback,expected)
                assertNotEquals(group,problemText(codes.first(),!pl),expected)
                assertFalse(expected.contains("private"))
                for(code in codes) assertEquals(code,expected,problemText(code,pl))
            }
        }
    }

    @Test fun queueLabelsDistinguishActionsBySourceAndKeepUnknownCommandsPrivate() {
        val actions=mapOf("game" to "new edit take complete restore undo cancel fail remove",
            "chat" to "delete react pin",
            "hold" to "settings leave kick ban unban cancel approve reject rules editRole deleteRole assign")
        for(pl in listOf(false,true)) {
            val fallback=commandLabel("","",pl)
            assertEquals(fallback,commandLabel("private","edit",pl))
            for((source,commands) in actions) for(command in commands.split(' ')) {
                val label=commandLabel(source,command,pl)
                assertNotEquals(command,fallback,label)
                assertNotEquals(command,commandLabel(source,command,!pl),label)
            }
            assertNotEquals(commandLabel("hold","cancel",pl),commandLabel("game","cancel",pl))
        }
    }
}
