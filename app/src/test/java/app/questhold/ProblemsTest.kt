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
}
