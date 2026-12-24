package app.questhold

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class EntryFormTest {
    private val people=setOf("me","ann","bob")
    private fun draft(kind:String="quest",current:Entry?=null,edit:EntryDraft.()->Unit={})=
        EntryDraft(DraftKey("me","h",kind),current,true).apply { title="Clean";edit() }
    private fun EntryDraft.check(current:Entry?=null,allowed:Set<String> = people,remind:Boolean=true)=
        EntryCheck(this,current,"me",people,setOf("team"),allowed,remind)
    private fun entry(config:JSONObject=JSONObject(),creator:String="me",signature:String="s")=Entry(JSONObject()
        .put("id","q").put("kind","quest").put("state","active").put("giver","me").put("creator",creator).put("visibility","all")
        .put("config",config).put("data",JSONObject().put("signature",signature)),JSONObject().put("title","Clean"),ByteArray(1))

    @Test fun eachRuleBlocksSaving() {
        assertTrue(draft().check().ok)
        val cases=mapOf<String,Pair<EntryDraft,(EntryCheck)->Boolean>>(
            "giver" to (draft { giver="left" } to { it.missingGiver }),
            "private" to (draft { visibility="private" } to { it.missingPerson }),
            "role" to (draft { visibility="role";role="deleted" } to { it.missingRole }),
            "penalty" to (draft { penalty="Dishes";target="ann" } to { it.missingPenalty }),
            "before" to (draft { alarms=listOf(JSONObject().put("type","before")) } to { it.invalidReminder }),
            "only" to (draft { alarms=listOf(JSONObject().put("type","cycle").put("only",true)) } to { it.invalidReminder }),
            "period" to (draft { unit="day";every="31" } to { it.invalidPeriod }),
            "validity" to (draft { prize="Cake";validity="0" } to { it.invalidValidity }),
            "note" to (draft { reminderText="Unsaved" } to { it.pendingNote }),
            "recipient" to (draft("reward") to { it.missingPerson }),
            "reason" to (draft("penalty") { target="ann" } to { it.missingReason }))
        for((name,case) in cases) {
            val check=case.first.check()
            assertTrue(name,case.second(check))
            assertFalse(name,check.ok)
        }
        assertFalse(draft { title=" " }.check().ok)
        assertTrue(draft { target="ann" }.check(allowed=setOf("bob")).invalidTarget)
        assertTrue(draft { reminderText="Ignored" }.check(remind=false).ok)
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

    @Test fun personalQuestsCarryNoRewardOrPenalty() {
        fun EntryDraft.result(current:Entry?=null)=command(check(current).personal,"Europe/Warsaw")
        fun EntryDraft.fill() { prize="Cake";penalty="Dishes";duration="30";validity="5";deadline="2030-01-01T00:00:00Z" }
        for(own in listOf(draft { target="me";fill() }.result(),draft { giver="ann";target="ann";fill() }.result(),
                draft(current=entry(creator="bob")) { target="bob";fill() }.result(entry(creator="bob")))) {
            val config=own.args.getJSONObject("config")
            assertFalse(config.getBoolean("reward"))
            assertFalse(config.getBoolean("penalty"))
            assertFalse(config.has("minutes") || config.has("validDays"))
            assertEquals("",own.clear.value("reward")+own.clear.value("penalty"))
        }
        val shared=draft { target="ann";fill() }.result().args.getJSONObject("config")
        assertTrue(shared.getBoolean("reward") && shared.getBoolean("penalty"))
        assertEquals(30,shared.getInt("minutes"))
        assertEquals(5,shared.getInt("validDays"))
    }

    @Test fun commandKeepsPrivateTextOutOfServerFields() {
        val command=draft { title=" Secret title ";desc="Hidden";prize="Gift";messages=JSONObject().put("r","Note") }.command(false,"UTC")
        for(text in listOf("Secret","Hidden","Gift","Note")) assertFalse(text,command.args.toString().contains(text))
        assertEquals("Secret title",command.clear.value("title"))
        assertFalse(command.args.has("role") || command.args.has("deadline"))
        assertEquals("team",draft { visibility="role";role="team" }.command(false,"UTC").args.value("role"))
    }

    @Test fun scheduleKeepsItsZoneAndSounds() {
        fun EntryDraft.zone(device:String)=command(false,device).args.getJSONObject("config").value("zone")
        val weekly=JSONObject().put("unit","week").put("every","2").put("schedule","fixed").put("zone","Asia/Tokyo")
        assertEquals("Asia/Tokyo",draft(current=entry(weekly)).zone("Europe/Warsaw"))
        assertEquals("Europe/Warsaw",draft { unit="day" }.zone("Europe/Warsaw"))
        assertEquals("UTC",draft { unit="day" }.zone("GMT+02:00"))
        val sound=JSONObject().put("id","f")
        val clear=draft { alarms=listOf(JSONObject().put("id","r").put("sound","custom"));soundsByRule.put("r",sound) }.command(false,"UTC").clear
        assertEquals("f",clear.getJSONObject("audio").value("id"))
        assertEquals("f",clear.getJSONObject("sounds").getJSONObject("r").value("id"))
    }

    @Test fun eachKindSendsItsLengthAndWhoStartsIt() {
        fun EntryDraft.config(personal:Boolean=false)=command(personal,"UTC").args.getJSONObject("config")
        val fresh=draft { target="ann";deadline="2030-01-01T00:00:00Z";prize="Cake";penalty="Dishes" }.config()
        assertEquals(listOf("them",7,"now",DAY.toInt()),listOf(fresh.value("rewardStart"),fresh.getInt("validDays"),fresh.value("penaltyStart"),fresh.getInt("minutes")))
        for(mode in listOf("now","them","me")) {
            val reward=draft("reward") { target="ann";rewardStart=mode;validity="30" }.config()
            assertEquals(mode to 30,reward.value("rewardStart") to reward.getInt("validDays"))
            assertFalse(reward.has("penaltyStart") || reward.has("minutes"))
            val penalty=draft("penalty") { target="ann";penaltyStart=mode;duration="2880" }.config()
            assertEquals(mode to 2880,penalty.value("penaltyStart") to penalty.getInt("minutes"))
            assertFalse(penalty.has("rewardStart") || penalty.has("validDays"))
        }
        val plain=draft { target="ann" }.config()
        assertFalse(listOf("rewardStart","penaltyStart","validDays","minutes").any(plain::has))
        val own=draft { target="me";prize="Cake";penalty="Dishes" }.config(true)
        assertFalse(listOf("rewardStart","penaltyStart","validDays","minutes").any(own::has))
    }

    @Test fun noEndIsAChoiceAndAnEmptyBoxIsNot() {
        val quest=draft { target="ann";deadline="2030-01-01T00:00:00Z";prize="Cake";penalty="Dishes";validity=ENDLESS;duration=ENDLESS }
        assertTrue(quest.check().ok)
        val config=quest.command(false,"UTC").args.getJSONObject("config")
        assertFalse(config.has("validDays") || config.has("minutes"))
        assertEquals("them" to "now",config.value("rewardStart") to config.value("penaltyStart"))
        quest.validity=""
        assertTrue(quest.check().invalidValidity)
        quest.validity="1";quest.duration=""
        assertTrue(quest.check().invalidDuration)
        quest.penalty=""
        assertTrue(quest.check().ok)
        assertTrue(draft("reward") { target="ann";validity="" }.check().invalidValidity)
        assertTrue(draft("penalty") { target="ann";desc="Late";duration="0" }.check().invalidDuration)
        assertTrue(draft("penalty") { target="ann";desc="Late";duration=ENDLESS }.check().ok)
        assertTrue(draft { target="me";prize="Cake";validity="" }.check().ok)
    }

    @Test fun untouchedOlderEntriesKeepTheirRules() {
        val older=entry(JSONObject().put("reward",true).put("penalty",true).put("minutes",90))
        val edit=draft(current=older) { target="ann" }
        assertEquals(listOf(ENDLESS,"90","",""),listOf(edit.validity,edit.duration,edit.rewardStart,edit.penaltyStart))
        edit.prize="Cake";edit.penalty="Dishes"
        val config=edit.command(false,"UTC").args.getJSONObject("config")
        assertEquals(90,config.getInt("minutes"))
        assertFalse(listOf("rewardStart","penaltyStart","validDays").any(config::has))
    }

    @Test fun aPenaltyAlreadyGivenNeedsNoPersonOrDay() {
        val late=entry().apply { row.put("overdue",true) }
        assertTrue(draft(current=late) { penalty="Dishes" }.check(late).ok)
        assertTrue(draft { penalty="Dishes" }.check().run { missingPenalty && noPerson })
    }
}
