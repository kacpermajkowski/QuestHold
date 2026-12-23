package app.questhold

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class DescriptionTest {
    @Test fun preservesOrderAndPendingEditsAcrossFormatUpgrade() {
        val old=JSONObject("""{"desc":"Hello\nWorld","files":[{"id":"photo","key":"secret"}]}""")
        val draft=DescriptionDraft(old)
        draft.items.add(1,draft.items.removeAt(2))
        draft.editing=2
        draft.draft="https://example.com 🌍"
        val updated=JSONObject().apply { putDescription(draft.snapshot()) }
        val restored=JSONObject(updated.toString()).description()
        assertEquals(listOf("Hello","","https://example.com 🌍"),restored.map { it.text })
        assertEquals("secret",restored[1].file!!.getString("key"))
        assertEquals("Hello\nhttps://example.com 🌍",updated.getString("desc"))
        assertEquals("photo",updated.rows("files").single().getString("id"))
        assertEquals("World",draft.items.last().text)
        draft.commit()
        draft.draft="One more"
        assertEquals("One more",draft.snapshot().last().text)
    }

    @Test fun clearingAnEditedTextRemovesIt() {
        val draft=DescriptionDraft(JSONObject("""{"desc":"Hello\nWorld"}"""))
        draft.editing=0;draft.draft="Hello"
        draft.write("")
        assertEquals(listOf("World"),draft.snapshot().map { it.text })
        draft.editing=0;draft.draft="World"
        draft.write("Word");draft.reset()
        assertEquals(listOf("World"),draft.snapshot().map { it.text })
        draft.write("New")
        assertEquals(listOf("World","New"),draft.snapshot().map { it.text })
    }
}
