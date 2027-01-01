package app.questhold.account

import app.questhold.ChatComposer
import app.questhold.EntryDrafts
import app.questhold.SavedEdit
import app.questhold.value
import org.json.JSONObject

internal class AccountDrafts {
    val quests = EntryDrafts()
    private val composers = mutableMapOf<String, ChatComposer>()

    fun composer(hold: String, create: () -> ChatComposer): ChatComposer =
        composers.getOrPut(hold, create)

    fun openComposer(hold: String): ChatComposer? = composers[hold]

    fun snapshot(): List<JSONObject> =
        quests.unsaved() + composers.mapNotNull { (hold, composer) -> composer.store(hold) }

    fun restore(items: List<JSONObject>, edits: List<SavedEdit>) {
        quests.restore(items, edits)
        items.filter { it.value("kind") == "chat" }.forEach { item ->
            composer(item.value("h")) { ChatComposer("").apply { restore(item) } }
        }
    }

    fun retain(groups: JSONObject, holds: Set<String>) {
        quests.retain(groups)
        composers.filterKeys { it !in holds }.values.forEach(ChatComposer::release)
        composers.keys.retainAll(holds)
    }

    fun release() {
        composers.values.forEach(ChatComposer::release)
    }
}
