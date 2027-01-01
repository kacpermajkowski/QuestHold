// Editor navigation needs Compose and is exercised separately in EntryEditorTest.
package app.questhold

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class EntryDraftTest {
    @Test fun repeatedRestoreCannotOverwriteNewTypingOrDuplicateKeptWork() {
        val saved=EntryDrafts()
        val parked=EntryDraft(key,null).apply { title="Parked" }
        saved.open(parked)
        saved.keep(parked)
        saved.open(EntryDraft(key,null).apply { title="First" })
        val disk=saved.unsaved()
        val next=EntryDrafts()
        next.restore(disk,emptyList())
        val current=next.current("alice","home")!!
        current.title="Typing"
        next.restore(disk,emptyList())
        val item=next.kept("alice","home").single()
        next.resume(item,emptyList())
        assertSame(current,next.current("alice","home"))
        assertEquals("Typing",current.title)
        assertEquals("Parked",next.kept("alice","home").single().title)
        next.close(current)
        next.resume(item,emptyList())
        next.resume(item,emptyList())
        assertEquals("Parked",next.current("alice","home")!!.title)
        assertTrue(next.kept("alice","home").isEmpty())
    }
    private val key=DraftKey("alice","home")
    private fun quest(signature:String="original",visible:Boolean=true,giver:String="alice"):Entry {
        val row=JSONObject().put("id","q").put("giver",giver).put("state","active")
            .put("config",JSONObject()).put("data",JSONObject().put("signature",signature))
        val clear=JSONObject().put("title","Walk")
        return Entry(row,clear.takeIf { visible },null)
    }

    @Test fun conflictReviewIgnoresPresentationButShowsEveryMeaningfulDifference() {
        fun draft()=EntryDraft(key,quest()).apply {
            description="Résumé"
            deadline="2024-02-29T22:00:00Z"
            alarms=listOf(JSONObject().put("id","a").put("min",30))
        }
        val mine=draft()
        val latest=draft().apply {
            title=" Walk ";description="Résumé\n";deadline="2024-03-01T00:00:00+02:00"
            role="unused";every="2";schedule="after"
        }
        assertTrue(mine.differences(latest).isEmpty())
        latest.apply {
            title="Run";description="Other";giver="b";target="c";visibility="role";role="r"
            fail=true;unit="month";alarms=listOf(JSONObject().put("id","a").put("min",31))
        }
        assertEquals(EntryField.values().toList(),mine.differences(latest))
        assertEquals(mine.differences(latest),latest.differences(mine))
    }

    @Test fun switchingAccountsClearsNamesOpenFormsAndKeptDraftsEvenForTheSameHouse() {
        val drafts=EntryDrafts()
        val next=key.copy(person="bob")
        for(person in listOf(key,next)) {
            drafts.name(person,person.person)
            val saved=EntryDraft(person,null).apply { title=person.person }
            drafts.open(saved)
            drafts.keep(saved)
            drafts.open(EntryDraft(person,null).apply { title=person.person })
        }
        drafts.retain(JSONObject("""{"me":"bob","holds":[{"id":"home"}]}"""))
        assertNull(drafts.current("alice","home"))
        assertEquals("",drafts.name(key))
        assertTrue(drafts.kept("alice","home").isEmpty())
        assertEquals("bob",drafts.current("bob","home")!!.title)
        assertEquals("bob",drafts.kept("bob","home").single().title)
        assertEquals("bob",drafts.name(next))
        assertTrue(drafts.unsaved().all { it.value("person")=="bob" })
    }

    @Test fun interruptedFormKeepsTextWithoutCrossingScopes() {
        val drafts=EntryDrafts()
        val draft=EntryDraft(key,null)
        drafts.open(draft)
        assertFalse(draft.dirty())
        draft.title="Groceries"
        draft.description="Milk\nTea"
        draft.visibility="private"
        draft.target="bob"
        assertTrue(draft.dirty())
        val resumed=drafts[key]!!
        assertSame(draft,resumed)
        assertEquals("Milk\nTea",resumed.description)
        assertEquals("private",resumed.visibility)
        assertNull(drafts[key.copy(person="bob")])
        assertNull(drafts[key.copy(hold="work")])
        drafts.close(resumed)
        assertNull(drafts[key])
    }

    @Test fun storedDraftReturnsAfterRestart() {
        val drafts=EntryDrafts()
        val source=quest()
        val draft=EntryDraft(key,source)
        drafts.open(draft)
        assertTrue(drafts.unsaved().isEmpty())
        draft.title="Long walk"
        draft.unit="week"
        draft.fail=true
        draft.alarms=listOf(JSONObject().put("id","r").put("type","before").put("min",15))
        draft.description="Park\nUnfinished"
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
        val edit=EntryDraft(key,source)
        assertFalse(edit.dirty())
        assertFalse(edit.stale(quest()))
        assertTrue(edit.stale(quest("changed")))
        assertTrue(edit.stale(null))
        assertFalse(edit.readable(null,"alice"))
        assertFalse(edit.readable(quest(visible=false),"alice"))
        assertFalse(edit.readable(quest(giver="bob"),"alice"))
        assertTrue(edit.readable(quest(giver="bob"),"alice",true))
        assertFalse(edit.readable(quest(visible=false),"alice",true))
    }

    @Test fun protectChangesBeforeTheEntryReloadsAndDuringSubmission() {
        val edit=EntryDraft(key,quest())
        assertEquals(DraftExit.LEAVE,edit.exitAction())
        edit.title="Run"
        assertFalse(edit.readable(null,"alice"))
        assertEquals(DraftExit.CONFIRM,edit.exitAction())
        edit.submitting=true
        assertEquals(DraftExit.WAIT,edit.exitAction())
        edit.submitting=false
        edit.title="Walk"
        assertEquals(DraftExit.LEAVE,edit.exitAction())
    }

    @Test fun revokeOnlyRemovedHoldsAndIgnoreStaleSaveCallbacks() {
        val drafts=EntryDrafts()
        val old=EntryDraft(key,null)
        val newer=EntryDraft(key,null)
        val outside=EntryDraft(key.copy(hold="work"),null)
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
        val quest=EntryDraft(key,null).apply { submitting=true }
        drafts.open(quest)
        assertNull(drafts.current("alice","home"))
        quest.submitting=false
        assertSame(quest,drafts.current("alice","home"))
        assertNull(drafts.current("alice","work"))
    }

    @Test fun reviewedEditStartsFromSavedTextAndTargetsTheLatestRevision() {
        val alarm=JSONObject().put("id","alarm").put("type","before").put("min",60)
        val saved=SavedEdit("job","home","q",
            JSONObject().put("giver","alice").put("recipient","bob").put("visibility","all").put("deadline","2026-12-24T10:00:00Z")
                .put("config",JSONObject().put("alarms",org.json.JSONArray().put(alarm))).toString(),
            JSONObject().put("title","Walk the dog").put("desc","Park").toString(),true,"quest changed")
        val latest=quest("newer")
        latest.row.put("visibility","all").put("deadline","2026-12-24T11:00:00+01:00")
        latest.cfg.put("alarms",org.json.JSONArray().put(JSONObject(alarm.toString())))
        val review=EntryDraft(key,latest,saved)
        assertEquals("Walk the dog",review.title)
        assertEquals("newer",review.original)
        assertFalse(review.stale(latest))
        assertTrue(review.stale(quest("newest")))
        assertFalse(review.readable(quest(giver="bob"),"alice"))
        val current=EntryDraft(key,latest)
        assertEquals(listOf(EntryField.TITLE,EntryField.DESCRIPTION,EntryField.QUESTEE),review.differences(current))
        review.title="Walk"
        review.target=""
        review.description=""
        assertTrue(review.differences(current).isEmpty())
        review.alarms=listOf(JSONObject(alarm.toString()).put("min",30))
        assertEquals(listOf(EntryField.REMINDERS),review.differences(current))
    }

    @Test fun rejectedNewQuestReopensAsANewDraft() {
        val saved=SavedEdit("job","home","",JSONObject().put("giver","alice").put("visibility","private")
            .put("recipient","bob").put("config",JSONObject()).toString(),JSONObject().put("title","Tea").toString(),true,"role")
        val draft=EntryDraft(key,null,saved)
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
            val draft=EntryDraft(key,null).apply { title=name }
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
            val draft=EntryDraft(key,entry).apply { title="Later" }
            drafts.open(draft)
            drafts.keep(draft)
        }
        assertFalse(drafts.limit("alice","home",setOf("q")))
        assertTrue(drafts.limit("alice","home",emptySet()))
        assertEquals("",drafts.kept("alice","home").single().entry)
    }

    @Test fun aPersonTappedOnTheBoardIsNoUnsavedChange() {
        val quest=EntryDraft(key,null).apply { preset { target="bob" } }
        assertEquals(DraftExit.LEAVE,quest.exitAction())
        quest.title="Cinema"
        assertEquals(DraftExit.CONFIRM,quest.exitAction())
    }
}
