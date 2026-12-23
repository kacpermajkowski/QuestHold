package app.questhold

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class EntryDraftTest {
    private val key=DraftKey("alice","home","quest")
    private fun quest(signature:String="original",visible:Boolean=true,giver:String="alice"):Entry {
        val row=JSONObject().put("id","q").put("kind","quest").put("giver",giver).put("state","active")
            .put("config",JSONObject()).put("data",JSONObject().put("signature",signature))
        val clear=JSONObject().put("title","Walk").put("reminderText",JSONObject().put("alarm","Shoes"))
        return Entry(row,clear.takeIf { visible },null)
    }

    @Test fun interruptedFormKeepsTextAndBubblesWithoutCrossingScopes() {
        val drafts=EntryDrafts()
        val draft=EntryDraft(key,null,true)
        drafts.open(draft)
        assertFalse(draft.dirty())
        draft.title="Groceries"
        draft.description.draft="Milk"
        draft.description.commit()
        draft.description.draft="Tea"
        draft.visibility="private"
        draft.target="bob"
        assertTrue(draft.dirty())
        val resumed=drafts[key]!!
        assertSame(draft,resumed)
        assertEquals(listOf("Milk","Tea"),resumed.description.snapshot().map { it.text })
        assertEquals("private",resumed.visibility)
        assertNull(drafts[key.copy(person="bob")])
        assertNull(drafts[key.copy(hold="work")])
        assertNull(drafts[key.copy(kind="reward")])
        drafts.close(resumed)
        assertNull(drafts[key])
    }

    @Test fun storedDraftReturnsAfterRestart() {
        val drafts=EntryDrafts()
        drafts.open(EntryDraft(key.copy(kind="reward"),null,true))
        val source=quest()
        val draft=EntryDraft(key,source,true)
        drafts.open(draft)
        assertTrue(drafts.unsaved().isEmpty())
        draft.title="Long walk"
        draft.prize="Cake"
        draft.unit="week"
        draft.fail=true
        draft.alarms=listOf(JSONObject().put("id","r").put("type","cycle"))
        draft.messages=JSONObject().put("r","Shoes")
        draft.soundsByRule.put("r",JSONObject().put("id","f"))
        draft.description.items.add(Bubble("Park"))
        draft.description.items.add(Bubble(file=JSONObject().put("id","file")))
        draft.description.draft="Unfinished"
        val stored=drafts.unsaved().map { JSONObject(it.toString()) }
        val resumed=EntryDrafts().apply { restore(stored,emptyList()) }[key]!!
        assertTrue(resumed.dirty())
        assertEquals(draft.command(false,"UTC").args.toString(),resumed.command(false,"UTC").args.toString())
        assertEquals(draft.command(false,"UTC").clear.toString(),resumed.command(false,"UTC").clear.toString())
        assertFalse(resumed.stale(source))
        assertTrue(resumed.stale(quest("newer")))
        assertFalse(resumed.readable(quest(giver="bob"),"alice"))
    }

    @Test fun verifyAccessAndOriginalVersionBeforeShowingAnEdit() {
        val source=quest()
        val edit=EntryDraft(key,source,true)
        assertFalse(edit.dirty())
        assertFalse(edit.stale(quest()))
        assertTrue(edit.stale(quest("changed")))
        assertTrue(edit.stale(null))
        assertFalse(edit.readable(null,"alice"))
        assertFalse(edit.readable(quest(visible=false),"alice"))
        assertFalse(edit.readable(quest(giver="bob"),"alice"))
        edit.messages.remove("alarm")
        assertEquals("Shoes",source.clear!!.getJSONObject("reminderText").getString("alarm"))
    }

    @Test fun protectChangesBeforeTheEntryReloadsAndDuringSubmission() {
        val edit=EntryDraft(key,quest(),true)
        assertEquals(DraftExit.LEAVE,edit.exitAction())
        edit.mins="30"
        assertFalse(edit.readable(null,"alice"))
        assertEquals(DraftExit.CONFIRM,edit.exitAction())
        edit.submitting=true
        assertEquals(DraftExit.WAIT,edit.exitAction())
        edit.submitting=false
        edit.mins="15"
        edit.description.uploading=true
        assertEquals(DraftExit.CONFIRM,edit.exitAction())
        edit.description.uploading=false
        assertEquals(DraftExit.LEAVE,edit.exitAction())
    }

    @Test fun revokeOnlyRemovedHoldsAndIgnoreStaleSaveCallbacks() {
        val drafts=EntryDrafts()
        val old=EntryDraft(key,null,true)
        val newer=EntryDraft(key,null,true)
        val outside=EntryDraft(key.copy(hold="work"),null,false)
        listOf(old,newer,outside).forEach(drafts::open)
        drafts.close(old)
        drafts.retain(JSONObject("""{"me":"alice","holds":[{"id":"home"}]}"""))
        assertNull(drafts[outside.key])
        assertSame(newer,drafts[key])
        drafts.retain(JSONObject())
        assertNull(drafts[key])
    }

    @Test fun switchingTheKindOfANewEntryKeepsItsNameAndTheOtherFields() {
        val drafts=EntryDrafts()
        val quest=EntryDraft(key,null,true).apply { title="Dishes";target="bob";prize="Coffee" }
        drafts.open(quest)
        drafts.change(quest,"penalty",true,true)
        val penalty=drafts.current("alice","home")!!
        assertEquals(listOf("penalty","Dishes","bob","private"),listOf(penalty.key.kind,penalty.title,penalty.target,penalty.visibility))
        assertNull(drafts[key])
        penalty.title=""
        assertEquals(DraftExit.CONFIRM,penalty.exitAction())
        penalty.title="Dishes again"
        drafts.change(penalty,"quest",true,false)
        assertSame(quest,drafts.current("alice","home"))
        assertEquals("Dishes again" to "Coffee",quest.title to quest.prize)
        drafts.close(quest)
        assertNull(drafts.current("alice","home"))
    }

    @Test fun aRefusedFormWaitsBehindTheOneOpenedLater() {
        val drafts=EntryDrafts()
        val reward=EntryDraft(key.copy(kind="reward"),null,true).apply { submitting=true }
        drafts.open(reward)
        assertNull(drafts.current("alice","home"))
        val quest=EntryDraft(key,null,true)
        drafts.open(quest)
        reward.submitting=false
        assertSame(quest,drafts.current("alice","home"))
        drafts.change(quest,"reward",true,true)
        assertSame(quest,drafts.current("alice","home"))
        drafts.close(quest)
        assertSame(reward,drafts.current("alice","home"))
        assertNull(drafts.current("alice","work"))
    }

    @Test fun reviewedEditStartsFromSavedTextAndTargetsTheLatestRevision() {
        val alarm=JSONObject().put("id","alarm").put("type","lasting")
        val saved=SavedEdit("job","home","quest","q",
            JSONObject().put("giver","alice").put("recipient","bob").put("visibility","all").put("deadline","2026-12-24T10:00:00Z")
                .put("config",JSONObject().put("alarms",org.json.JSONArray().put(alarm))).toString(),
            JSONObject().put("title","Walk the dog").put("desc","Park")
                .put("reminderText",JSONObject().put("alarm","Shoes")).toString(),true,"quest changed")
        val latest=quest("newer")
        latest.row.put("visibility","all").put("deadline","2026-12-24T11:00:00+01:00")
        latest.cfg.put("alarms",org.json.JSONArray().put(JSONObject(alarm.toString()).put("started","2026-12-23T10:00:00Z")))
        val review=EntryDraft(key,latest,true,saved)
        assertEquals("Walk the dog",review.title)
        assertEquals("newer",review.original)
        assertFalse(review.stale(latest))
        assertTrue(review.stale(quest("newest")))
        assertFalse(review.readable(quest(giver="bob"),"alice"))
        val current=EntryDraft(key,latest,false)
        assertEquals(listOf(EntryField.TITLE,EntryField.DESCRIPTION,EntryField.QUESTEE),review.differences(current))
        review.title="Walk"
        review.target=""
        review.description.items.clear()
        assertTrue(review.differences(current).isEmpty())
        review.messages.put("alarm","Boots")
        assertEquals(listOf(EntryField.REMINDERS),review.differences(current))
    }

    @Test fun rejectedNewQuestReopensAsANewDraft() {
        val saved=SavedEdit("job","home","quest","",JSONObject().put("giver","alice").put("visibility","private")
            .put("recipient","bob").put("config",JSONObject()).toString(),JSONObject().put("title","Tea").toString(),true,"role")
        val draft=EntryDraft(key,null,true,saved)
        assertEquals("",draft.entryId)
        assertNull(draft.original)
        assertEquals("Tea" to "private",draft.title to draft.visibility)
        assertEquals("bob",draft.target)
        assertTrue(draft.readable(null,"alice"))
        assertFalse(draft.stale(null))
        assertFalse(saved.conflict)
    }

    // What an older version stored has no choice of who starts it.
    private fun older(kind:String,edit:JSONObject.()->Unit={}):EntryDraft {
        val stored=EntryDraft(key.copy(kind=kind),null,true).store().put("validity","").put("duration","")
        stored.remove("rewardStart");stored.remove("penaltyStart")
        return EntryDrafts().apply { restore(listOf(stored.apply(edit)),emptyList()) }[key.copy(kind=kind)]!!
    }

    @Test fun draftsFromOlderVersionsKeepTheirMeaning() {
        older("quest") { put("title","Walk") }.let {
            assertEquals(listOf("Walk","7",DAY.toString(),"them","now"),listOf(it.title,it.validity,it.duration,it.rewardStart,it.penaltyStart))
        }
        older("quest") { put("prize","Cake").put("penalty","Dishes").put("duration","90") }.let {
            assertEquals(ENDLESS to "90",it.validity to it.duration)
        }
        // An edit of an entry that already had both.
        older("quest") { put("entry","q").put("prize","Cake").put("penalty","Dishes").put("cfg",JSONObject().put("reward",true).put("penalty",true)) }.let {
            assertEquals(listOf(ENDLESS,ENDLESS,"",""),listOf(it.validity,it.duration,it.rewardStart,it.penaltyStart))
        }
        assertEquals(ENDLESS,older("penalty").duration)
        assertEquals(ENDLESS,older("reward").validity)
    }

    @Test fun anExpiryDateOfAnOlderRewardBecomesDays() {
        val due=java.time.Instant.now().plus(java.time.Duration.ofHours(60)).toString()
        val restored=older("reward") { put("deadline",due) }
        val saved=SavedEdit("job","home","reward","",JSONObject().put("giver","alice").put("recipient","bob").put("visibility","private")
            .put("deadline",due).put("config",JSONObject()).toString(),JSONObject().put("title","Tea").toString(),true,"role")
        val rejected=EntryDraft(key.copy(kind="reward"),null,true,saved)
        for(draft in listOf(restored,rejected)) assertEquals(listOf("3","them",""),listOf(draft.validity,draft.rewardStart,draft.deadline))
        assertFalse(rejected.dirty())
    }

    @Test fun storedDraftKeepsNoEndAndWhoStarts() {
        val draft=EntryDraft(key,null,true).apply { prize="Cake";validity=ENDLESS;rewardStart="me";penalty="Dishes";duration="";penaltyStart="them" }
        val resumed=EntryDrafts().apply { restore(listOf(JSONObject(draft.store().toString())),emptyList()) }[key]!!
        assertEquals(listOf(ENDLESS,"me","","them"),listOf(resumed.validity,resumed.rewardStart,resumed.duration,resumed.penaltyStart))
    }

    @Test fun aPersonTappedOnTheBoardIsNoUnsavedChangeInAnotherKind() {
        val drafts=EntryDrafts()
        val quest=EntryDraft(key,null,true).apply { preset { target="bob" } }
        drafts.open(quest)
        drafts.change(quest,"reward",true,true)
        val reward=drafts.current("alice","home")!!
        assertEquals("bob",reward.target)
        assertEquals(DraftExit.LEAVE,reward.exitAction())
        reward.title="Cinema"
        assertEquals(DraftExit.CONFIRM,reward.exitAction())
    }
}
