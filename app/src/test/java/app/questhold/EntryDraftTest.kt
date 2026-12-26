package app.questhold

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class EntryDraftTest {
    private val key=DraftKey("alice","home")
    private fun quest(signature:String="original",visible:Boolean=true,giver:String="alice"):Entry {
        val row=JSONObject().put("id","q").put("giver",giver).put("state","active")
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
        drafts.close(resumed)
        assertNull(drafts[key])
    }

    @Test fun storedDraftReturnsAfterRestart() {
        val drafts=EntryDrafts()
        val source=quest()
        val draft=EntryDraft(key,source,true)
        drafts.open(draft)
        assertTrue(drafts.unsaved().isEmpty())
        draft.title="Long walk"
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
        assertEquals(draft.command("UTC").args.toString(),resumed.command("UTC").args.toString())
        assertEquals(draft.command("UTC").clear.toString(),resumed.command("UTC").clear.toString())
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

    @Test fun aFormBeingSavedHidesUntilItIsRefused() {
        val drafts=EntryDrafts()
        val quest=EntryDraft(key,null,true).apply { submitting=true }
        drafts.open(quest)
        assertNull(drafts.current("alice","home"))
        quest.submitting=false
        assertSame(quest,drafts.current("alice","home"))
        assertNull(drafts.current("alice","work"))
    }

    @Test fun reviewedEditStartsFromSavedTextAndTargetsTheLatestRevision() {
        val alarm=JSONObject().put("id","alarm").put("type","lasting")
        val saved=SavedEdit("job","home","q",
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
        val saved=SavedEdit("job","home","",JSONObject().put("giver","alice").put("visibility","private")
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

    @Test fun keptDraftsWaitThroughARestartUntilOpenedOrDiscarded() {
        val drafts=EntryDrafts()
        for(name in listOf("Groceries","Cinema")) {
            val draft=EntryDraft(key,null,true).apply { title=name }
            drafts.open(draft)
            drafts.keep(draft)
        }
        assertNull(drafts.current("alice","home"))
        val stored=drafts.unsaved().map { JSONObject(it.toString()) }
        val later=EntryDrafts().apply { restore(stored,emptyList());restore(stored,emptyList()) }
        assertNull(later.current("alice","home"))
        assertEquals(listOf("Cinema","Groceries"),later.kept("alice","home").map { it.title })
        assertTrue(later.kept("alice","work").isEmpty())
        later.resume(later.kept("alice","home").last(),emptyList())
        val resumed=later.current("alice","home")!!
        assertEquals("Groceries",resumed.title)
        // Untouched, it goes back without a question. The system closing the app does not lose it either.
        assertEquals(DraftExit.KEEP,resumed.exitAction())
        assertEquals(2,later.unsaved().size)
        resumed.title="Shopping"
        assertEquals(DraftExit.CONFIRM,resumed.exitAction())
        later.keep(resumed)
        later.discard(later.kept("alice","home").last())
        assertEquals(listOf("Shopping"),later.kept("alice","home").map { it.title })
        later.retain(JSONObject())
        assertTrue(later.unsaved().isEmpty())
    }

    @Test fun aKeptEditLeavesWithItsQuest() {
        val drafts=EntryDrafts()
        for(entry in listOf(quest(),null)) {
            val draft=EntryDraft(key,entry,true).apply { title="Later" }
            drafts.open(draft)
            drafts.keep(draft)
        }
        assertFalse(drafts.limit("alice","home",setOf("q")))
        assertTrue(drafts.limit("alice","home",emptySet()))
        assertEquals("",drafts.kept("alice","home").single().entry)
    }

    @Test fun aPersonTappedOnTheBoardIsNoUnsavedChange() {
        val quest=EntryDraft(key,null,true).apply { preset { target="bob" } }
        assertEquals(DraftExit.LEAVE,quest.exitAction())
        quest.title="Cinema"
        assertEquals(DraftExit.CONFIRM,quest.exitAction())
    }
}
