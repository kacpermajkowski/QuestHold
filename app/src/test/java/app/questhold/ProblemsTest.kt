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

    @Test fun uploadFailuresSayWhatToDo() {
        assertEquals(UploadProblem.SIZE,uploadProblem(FileTooLarge()))
        assertEquals(UploadProblem.UNREADABLE,uploadProblem(UnreadableFile(IOException())))
        assertEquals(UploadProblem.OFFLINE,uploadProblem(IOException()))
        assertEquals(UploadProblem.OFFLINE,uploadProblem(SessionExpired()))
        assertEquals(UploadProblem.DENIED,uploadProblem(IllegalStateException("attachment denied")))
    }

    @Test fun effectsMatchTheObligation() {
        val instant=ObligationAction.CLAIM_PENALTY.effect(0,true,false,false)
        val timed=ObligationAction.CLAIM_PENALTY.effect(90,false,false,false)
        assertTrue("executed" in instant && "again" !in instant)
        assertTrue("1 h 30 min" in timed && "cannot be reported again" in timed)
        fun quest(config:String)=Entry(JSONObject().put("id","q").put("kind","quest").put("state","active").put("config",JSONObject(config)),JSONObject(),null)
        assertFalse("repetition" in quest("{}").effect("cancel",true,false))
        assertTrue("repetition will still appear" in quest("""{"unit":"day"}""").effect("cancel",true,false))
    }
}
