package app.questhold.account

import app.questhold.Channel
import app.questhold.Entry
import app.questhold.EntryCommand
import app.questhold.EntryDraft
import app.questhold.EntryDrafts
import app.questhold.LocalChange
import app.questhold.game
import app.questhold.nameDay
import app.questhold.storeEntry
import app.questhold.upcoming
import app.questhold.value
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

internal class QuestChanges(
    private val drafts: EntryDrafts,
    private val closeDraft: (EntryDraft) -> Unit,
    private val submit: (LocalChange, Channel.() -> String, ((Exception) -> Unit)?, () -> Unit) -> Unit,
) {
    // The next edit builds on the latest revision sent before it appears in the quest list.
    private val signatures = ConcurrentHashMap<String, String>()

    fun save(draft: EntryDraft, command: EntryCommand, current: Entry?): String? {
        if (drafts[draft.key] !== draft || draft.submitting) return null
        draft.submitting = true
        draft.failure = null

        val creating = draft.entryId.isBlank()
        val id = if (creating || current?.upcoming?.isNotEmpty() == true) {
            UUID.randomUUID().toString()
        } else {
            draft.entryId
        }
        if (!creating) command.args.put("scope", "future")
        current?.let { command.args.nameDay(it) }
        val change = LocalChange(
            draft.key.hold, "game", if (creating) "new" else "edit", id, command.args, command.clear,
        )

        // The form closes at once and returns with the reason if the server refuses.
        submit(change, {
            val stored = storeEntry(command.args, command.clear, draft.entryId, draft.original, draft.saved?.job, id)
            signatures[id] = stored.signature
            stored.job
        }, { problem ->
            draft.failure = problem
            draft.submitting = false
        }, {
            closeDraft(draft)
            draft.submitting = false
        })
        return id
    }

    fun revise(hold: String, item: Entry, command: EntryCommand, id: String) {
        val change = LocalChange(hold, "game", "edit", id, command.args, command.clear, item.title)
        submit(change, {
            val base = signatures[id] ?: item.row.optJSONObject("data")?.value("signature")?.ifEmpty { null }
            val stored = storeEntry(command.args, command.clear, item.id, base, ref = id)
            signatures[id] = stored.signature
            stored.job
        }, null, {})
    }

    // The server returns the whole series to its prior state. The board can show that state immediately.
    fun restore(hold: String, id: String, title: String, before: List<Entry>) {
        val change = LocalChange(hold, "game", "restore", id, title = title, before = before)
        submit(change, {
            signatures.remove(id)
            game("restore", id, JSONObject(), title).getString("job")
        }, null, {})
    }

    fun retainPendingRevisions(changes: List<LocalChange>) {
        signatures.keys.retainAll(changes.filter { it.command == "new" || it.command == "edit" }.map { it.id }.toSet())
    }
}
