// Speech recognition accuracy depends on the device engine. These tests supply transcripts.
package app.questhold

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class VoiceTest {
    @Test fun dictationRewritesThePhraseAndKeepsWhatWasTyped() {
        val text=DictationText("Hi.")
        assertEquals("Hi. Buy",text.hear("Hi.","buy",false))
        assertEquals("Hi. By milk",text.hear("Hi. Buy","by milk",false))
        val first=text.hear("Hi. By milk","buy milk",true)
        assertEquals("Hi. Buy milk",first)
        assertEquals("Hi. Buy milk and bread",text.hear(first,"and bread",true))
    }
    @Test fun editingWhileDictatingIsNotUndone() {
        val text=DictationText("")
        assertEquals("Buy milk",text.hear("","buy milk",false))
        assertTrue(text.untouched("Buy milk"))
        assertFalse(text.untouched("Buy oat milk"))
        assertEquals("Buy oat milk today",text.hear("Buy oat milk","buy milk today",false))
        assertEquals("Buy oat milk today please",text.hear("Buy oat milk today","buy milk today please",true))
        // The person cleared the field in the middle of a phrase.
        assertEquals("Later",text.hear("Buy oat milk today please","later",false).removePrefix("Buy oat milk today please ").replaceFirstChar { it.titlecase() })
        assertEquals("",text.hear("","later",false))
    }
    @Test fun segmentsAreNeitherLostNorDoubled() {
        val text=DictationText("")
        assertEquals("Yes",text.hear("","yes",true))
        // Said twice on purpose.
        assertEquals("Yes yes please",text.hear("Yes","yes please",false))
        assertEquals("Yes yes please bring",text.hear("Yes yes please","yes please bring",true))
        // From here the service repeats everything since the start of the recording.
        assertEquals("Yes yes please bring milk",text.hear("Yes yes please bring","Yes, yes please bring milk",false))
        assertEquals("Yes yes please bring milk",text.hear("Yes yes please bring milk","Yes, yes please bring milk.",true).removeSuffix("."))
    }
    @Test fun wordsWithoutAFinalVersionStay() {
        val text=DictationText("")
        val seen=text.hear("","buy milk",false)
        text.end(seen)
        assertEquals("Buy milk and bread",text.hear(seen,"and bread",false))
        // A new recording may begin with the same words.
        text.end("Buy milk and bread")
        assertEquals("Buy milk and bread buy milk",text.hear("Buy milk and bread","buy milk",true))
    }
    @Test fun languageIsFoundInAnotherRegion() {
        assertEquals("pl-PL",matchLanguage("pl-PL",listOf("en-US","pl-PL")))
        assertEquals("en-GB",matchLanguage("en-GB",listOf("en-US","en-GB")))
        assertEquals("en-US",matchLanguage("en-PL",listOf("en-AU","en-US")))
        assertEquals("pl_pl",matchLanguage("pl-PL",listOf("pl_pl")))
        assertNull(matchLanguage("pl-PL",listOf("en-US")))
    }
    @Test fun dictationStopsAtTheMessageLimit() {
        val text=DictationText("a".repeat(MESSAGE_LIMIT-3))
        assertEquals(MESSAGE_LIMIT,text.hear("a".repeat(MESSAGE_LIMIT-3),"more words",true).length)
    }
    @Test fun levelsSurviveTheTripInsideAMessage() {
        assertEquals(0f,voiceLevel(0));assertEquals(1f,voiceLevel(32767))
        assertTrue(voiceLevel(3000) in .3f..0.8f)
        assertEquals("",packLevels(emptyList()))
        assertEquals("0z",packLevels(listOf(0f,1f)))
        val packed=packLevels(List(1000) { it/999f })
        assertEquals(36,packed.length)
        assertEquals(1f,unpackLevels(packed).last())
        assertEquals(listOf(0f),unpackLevels("?"))
    }
    @Test fun voiceMessagesAreNamed() {
        val meta=JSONObject().put("name","voice.m4a").put("voice",true).put("ms",67000)
        assertEquals("🎤 Voice message · 1:07",fileTitle(meta,false))
        assertEquals("🎤 Wiadomość głosowa",fileTitle(JSONObject().put("name","voice.m4a").put("mime","audio/mp4"),true))
        assertEquals("a.pdf",fileTitle(JSONObject().put("name","a.pdf"),true))
    }
}
