// Real transport, process restart, and authorization on the server are covered by repository integration tests.
package app.questhold

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class RepositoryOutboxTest {
    private class Fixture {
        val store = JSONObject()
        val written = mutableListOf<String>()
        val calls = mutableListOf<String>()
        var authenticate: () -> Unit = {}
        var response: (String, JSONObject) -> Unit = { _, _ -> }
        var outdated = false
        var seals = 0
        val queue = RepositoryOutbox(store, { written += store.toString() }, { authenticate() }, { _, op, args ->
            calls += if (op == "receipts") args.value("h") else args.value("job")
            response(op, args)
            JSONObject()
        }, { args ->
            seals++
            args.getJSONObject("data").put("signature", "seal" + seals)
        }, { outdated })
    }

    private fun item(id: String, kind: String = "chat") = JSONObject().put("h", "house")
        .put("job", id).put("kind", kind).put("command", if (kind == "chat") "send" else "complete")
        .put("data", JSONObject().put("id", "message").put("signature", "original"))

    private fun receipts(state: String, version: String) = JSONObject()
        .put("states", JSONObject().put("message", state))
        .put("versions", JSONObject().put("message", version))

    @Test fun flushPersistsAcceptedPrefixAndRetriesUntouchedSuffixInOrder() {
        val f = Fixture()
        listOf("first", "second", "third").forEach { f.queue.enqueue(item(it, "game")) }
        f.response = { _, args -> if (args.value("job") == "second") throw IOException("offline") }
        assertTrue(runCatching { f.queue.flush() }.exceptionOrNull() is IOException)
        assertEquals(listOf("first", "second"), f.calls)
        assertEquals(listOf("second", "third"), JSONObject(f.written.last()).rows("pendingOps").map { it.value("job") })
        f.response = { _, _ -> }
        f.queue.flush()
        assertEquals(listOf("first", "second", "second", "third"), f.calls)
        assertEquals(0, f.queue.queued)
    }

    @Test fun failedAuthenticationDoesNotConsumeReceiptsOrCommands() {
        val f = Fixture()
        f.queue.enqueue(item("job"))
        f.queue.queueReceipts("one", receipts("read", "v1"))
        val saved = f.store.toString()
        val failure = SessionExpired()
        f.authenticate = { throw failure }
        assertSame(failure, runCatching { f.queue.flush() }.exceptionOrNull())
        assertEquals(saved, f.store.toString())
        assertTrue(f.calls.isEmpty())
    }

    @Test fun receiptsStayIndependentByHouseAndReadWinsOnlyForTheSameVersion() {
        val f = Fixture()
        f.queue.queueReceipts("a", receipts("read", "initial"))
        f.queue.queueReceipts("b", receipts("read", "initial"))
        val (first, second) = f.store.getJSONObject("receipts").keys().asSequence().toList()
        f.queue.queueReceipts(first, receipts("read", "v1"))
        val writes = f.written.size
        f.queue.queueReceipts(first, receipts("delivered", "v1"))
        assertEquals(writes, f.written.size)
        f.queue.queueReceipts(second, receipts("read", "different"))
        f.queue.queueReceipts(first, receipts("delivered", "v2"))
        val sent = mutableMapOf<String, JSONObject>()
        f.response = { op, args ->
            assertEquals("receipts", op)
            sent[args.value("h")] = args
            if (args.value("h") == second) throw IOException("offline")
        }
        assertTrue(runCatching { f.queue.flush() }.exceptionOrNull() is IOException)
        assertEquals(listOf(first, second), f.calls)
        val a = sent.getValue(first)
        assertEquals("delivered", a.getJSONObject("states").value("message"))
        assertEquals("v2", a.getJSONObject("versions").value("message"))
        val remaining = f.store.getJSONObject("receipts")
        assertFalse(remaining.has(first))
        assertEquals("read", remaining.getJSONObject(second).getJSONObject("states").value("message"))
        f.response = { _, _ -> }
        f.queue.flush()
        assertEquals(listOf(first, second, second), f.calls)
    }

    @Test fun revokedReceiptsAreDroppedButAnExpiredSessionKeepsTheNextBatch() {
        val f = Fixture()
        f.queue.queueReceipts("a", receipts("read", "v1"))
        f.queue.queueReceipts("b", receipts("read", "v2"))
        val (revoked, expired) = f.store.getJSONObject("receipts").keys().asSequence().toList()
        f.queue.enqueue(item("later", "game"))
        f.response = { _, args ->
            if (args.value("h") == revoked) throw IllegalStateException("no access")
            throw SessionExpired()
        }
        assertTrue(runCatching { f.queue.flush() }.exceptionOrNull() is SessionExpired)
        assertEquals(listOf(revoked, expired), f.calls)
        assertFalse(f.store.getJSONObject("receipts").has(revoked))
        assertTrue(f.store.getJSONObject("receipts").has(expired))
        assertEquals(1, f.queue.queued)
    }

    @Test fun changedAudienceResealsOnlyOnceThenKeepsTheRefusedMessage() {
        val f = Fixture()
        val message = item("job")
        Outbox(f.store).keep(message, JSONObject().put("text", "draft"))
        f.queue.enqueue(message)
        val signatures = mutableListOf<String>()
        f.response = { _, args ->
            signatures += args.getJSONObject("data").value("signature")
            throw IllegalStateException("audience changed")
        }
        f.queue.flush()
        assertEquals(listOf("original", "seal1"), signatures)
        assertEquals(1, f.seals)
        assertEquals(0, f.queue.queued)
        val refused = Outbox(f.store).items().single()
        assertEquals("job", refused.job)
        assertEquals("audience changed", refused.reason)
        assertEquals("draft", refused.content!!.value("text"))
    }

    @Test fun offlineSubmissionSnapshotsItsArgsWhileUpdateRefusalCreatesNoQueue() {
        val f = Fixture()
        f.response = { _, _ -> throw IOException("offline") }
        val args = JSONObject().put("id", "original")
        val response = f.queue.submit("house", "game", "complete", args, null)
        args.put("id", "mutated")
        assertTrue(response.getBoolean("queued"))
        val pending = f.store.rows("pendingOps").single()
        assertEquals(response.getString("job"), pending.value("job"))
        assertEquals("original", pending.getJSONObject("data").value("id"))
        f.outdated = true
        assertTrue(runCatching { f.queue.submit("house", "game", "complete", args, null) }.exceptionOrNull() is UpdateRequired)
        assertEquals(1, f.queue.queued)
    }
}
