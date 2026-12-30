// Command delivery needs a relay and is covered by repository tests.
package app.questhold

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class EntryFormTest {
    private val people=setOf("me","ann","bob")
    private fun draft(current:Entry?=null,edit:EntryDraft.()->Unit={})=
        EntryDraft(DraftKey("me","h"),current).apply { title="Clean";edit() }
    private fun EntryDraft.check(current:Entry?=null,allowed:Set<String> = people)=
        EntryCheck(this,current,people,setOf("team"),allowed)
    private fun entry(config:JSONObject=JSONObject(),creator:String="me",signature:String="s")=Entry(JSONObject()
        .put("id","q").put("state","active").put("giver","me").put("creator",creator).put("visibility","all")
        .put("config",config).put("data",JSONObject().put("signature",signature)),JSONObject().put("title","Clean"),ByteArray(1))

    @Test fun eachRuleBlocksSaving() {
        assertTrue(draft().check().ok)
        val cases=mapOf<String,Pair<EntryDraft,(EntryCheck)->Boolean>>(
            "giver" to (draft { giver="left" } to { it.missingGiver }),
            "private" to (draft { visibility="private" } to { it.missingPerson }),
            "role" to (draft { visibility="role";role="deleted" } to { it.missingRole }),
            "before" to (draft { alarms=listOf(JSONObject().put("type","before")) } to { it.invalidReminder }),
            "period" to (draft { unit="day";every="31" } to { it.invalidPeriod }))
        for((name,case) in cases) {
            val check=case.first.check()
            assertTrue(name,case.second(check))
            assertFalse(name,check.ok)
        }
        assertFalse(draft { title=" " }.check().ok)
        assertTrue(draft { target="ann" }.check(allowed=setOf("bob")).invalidTarget)
        for((unit,max) in repeatLimits) {
            assertTrue(unit,draft { this.unit=unit;every=max.toString() }.check().ok)
            assertTrue(unit,draft { this.unit=unit;every="${max+1}" }.check().invalidPeriod)
        }
    }

    @Test fun changedQuestCannotBeSaved() {
        val opened=draft(current=entry())
        assertTrue(opened.check(entry()).ok)
        assertTrue(opened.check(entry(signature="newer")).changed)
        assertFalse(opened.check(null).ok)
    }

    @Test fun commandKeepsPrivateTextOutOfServerFields() {
        val command=draft { title=" Secret title ";description=" Hidden\ntext " }.command("UTC")
        for(text in listOf("Secret","Hidden")) assertFalse(text,command.args.toString().contains(text))
        assertEquals("Secret title",command.clear.value("title"))
        assertEquals("Hidden\ntext",command.clear.value("desc"))
        assertFalse(command.args.has("role") || command.args.has("deadline"))
        assertEquals("team",draft { visibility="role";role="team" }.command("UTC").args.value("role"))
    }

    @Test fun scheduleKeepsItsZone() {
        fun EntryDraft.zone(device:String)=command(device).args.getJSONObject("config").value("zone")
        val weekly=JSONObject().put("unit","week").put("every","2").put("schedule","fixed").put("zone","Asia/Tokyo")
        assertEquals("Asia/Tokyo",draft(current=entry(weekly)).zone("Europe/Warsaw"))
        assertEquals("Europe/Warsaw",draft { unit="day" }.zone("Europe/Warsaw"))
        assertEquals("UTC",draft { unit="day" }.zone("GMT+02:00"))
    }
}
