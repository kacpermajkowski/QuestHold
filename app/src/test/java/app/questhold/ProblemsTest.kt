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
            val texts=listOf("start","edit","start mode","closed","rank","period","unknown").map { problemText(it,pl) }
            assertEquals(texts.size,texts.toSet().size)
            assertEquals(problemText("start mode",pl),problemText("duration",pl))
        }
    }

    @Test fun noticesNameWhatHappenedToAReward() {
        assertEquals("Reward redeemed",noticeLabel("reward_progress","redeemed",false))
        assertEquals("Reward redeemed",noticeLabel("reward_progress","redeemed",false,"them"))
        assertEquals("Reward ended",noticeLabel("reward_progress","redeemed",false,"now"))
        assertEquals("Prośba o rozpoczęcie nagrody",noticeLabel("reward_progress","requested",true,"me"))
        assertEquals("Prośba o realizację nagrody",noticeLabel("reward_progress","requested",true))
        val unknown=noticeLabel("","",false)
        for(event in listOf("started","requested","removed"))for(kind in listOf("reward","penalty"))
            assertNotEquals(unknown,noticeLabel(kind+"_progress",event,false))
    }

    @Test fun startingSaysHowLongItLasts() {
        fun start(minutes:Int,reward:Boolean,giver:Boolean=true)=ObligationAction.START.effect(minutes,false,reward,false,giver)
        assertTrue("lasts 7 days" in start(7*1440,true))
        assertTrue("until someone ends it" in start(0,true))
        assertTrue("until it is ended" in start(0,false))
        assertTrue("You can shorten" in start(1440,false))
        assertFalse("You can shorten" in start(1440,false,false))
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
