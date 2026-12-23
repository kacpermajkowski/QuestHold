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

    @Test fun verifyAccessAndOriginalVersionBeforeShowingAnEdit() {
        val source=quest()
        val edit=EntryDraft(key,source,true)
        assertFalse(edit.dirty())
        assertFalse(edit.stale(quest()))
        assertTrue(edit.stale(quest("changed")))
        assertTrue(edit.stale(null))
        assertFalse(edit.readable(null,"alice",true))
        assertFalse(edit.readable(quest(visible=false),"alice",true))
        assertFalse(edit.readable(quest(giver="bob"),"alice",false))
        assertTrue(edit.readable(quest(giver="bob"),"alice",true))
        edit.messages.remove("alarm")
        assertEquals("Shoes",source.clear!!.getJSONObject("reminderText").getString("alarm"))
    }

    @Test fun protectChangesBeforeTheEntryReloadsAndDuringSubmission() {
        val edit=EntryDraft(key,quest(),true)
        assertEquals(DraftExit.LEAVE,edit.exitAction())
        edit.mins="30"
        assertFalse(edit.readable(null,"alice",true))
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
}
