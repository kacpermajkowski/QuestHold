// Lifecycle and Compose rendering run in ScreenTest. These tests drive the same refresh operation with controlled reads.
package app.questhold

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class ChatTimelineTest {
    private fun letter(id: String) = Letter(JSONObject().put("id", id), null, null)
    private fun result(id: String) = ChatRefresh(listOf(letter(id)), EventFeed(version = id), "Ada")

    @Test fun cacheDistinguishesAnUnreadPageFromAnEmptyPageAndHonorsDepth() {
        val entries = listOf(letter("new"), letter("old"))
        val feed = EventFeed(version = "saved")
        val timeline = ChatTimeline(null, 1)
        assertFalse(timeline.cached.value)
        timeline.restore(Shown(events = feed))
        assertFalse(timeline.cached.value)
        timeline.restore(Shown(entries, feed))
        assertEquals(entries.take(1), timeline.messages.value)
        assertSame(feed, timeline.feed.value)
        assertTrue(timeline.cached.value)
        assertTrue(timeline.waiting.value)
        timeline.restore(Shown(emptyList()))
        assertEquals(entries.take(1), timeline.messages.value)
        assertTrue(ChatTimeline(Shown(emptyList()), 1).cached.value)
        assertEquals(entries.take(1), ChatTimeline(Shown(entries), 1).messages.value)
    }

    @Test fun historicalWindowClearsMessagesAndRejectsLateCacheUntilReturningLive() {
        val saved = Shown(listOf(letter("new")))
        val timeline = ChatTimeline(saved, 1)
        val cursor = ChatCursor("2026-01-03T00:00:00Z", "boundary")
        timeline.open(cursor)
        assertEquals(cursor, timeline.cursor.value)
        assertEquals(HISTORY_PAGE, timeline.size.intValue)
        timeline.restore(saved)
        assertTrue(timeline.messages.value.isEmpty())
        assertFalse(timeline.cached.value)
        timeline.open(null)
        assertEquals(CHAT_WINDOW, timeline.size.intValue)
        timeline.restore(saved)
        assertEquals(saved.letters, timeline.messages.value)
    }

    @Test fun failurePreservesSavedContentAndRecoveryAppliesNewPageAndPresence() = runBlocking {
        val saved = Shown(listOf(letter("saved")))
        val timeline = ChatTimeline(saved, 7)
        assertTrue(timeline.refresh { request, _ ->
            assertEquals(7, request.limit)
            assertEquals(saved.letters, request.messages)
            assertSame(saved.events, request.events)
            throw IOException("offline")
        })
        assertEquals(saved.letters, timeline.messages.value)
        assertTrue(timeline.cached.value)
        assertTrue(timeline.offline.value)
        assertFalse(timeline.waiting.value)
        assertEquals(1, timeline.completed.intValue)
        val recovered = result("recovered")
        assertFalse(timeline.refresh { _, apply -> apply(recovered); false })
        assertEquals(recovered.messages, timeline.messages.value)
        assertSame(recovered.events, timeline.feed.value)
        assertEquals("Ada", timeline.presence.value)
        assertFalse(timeline.offline.value)
        assertEquals(2, timeline.completed.intValue)
    }

    @Test fun delayedResponseCannotReplaceAReopenedWindow() = runBlocking {
        val timeline = ChatTimeline(null, 1)
        val cursor = ChatCursor("2026-01-03T00:00:00Z", "boundary")
        timeline.open(cursor)
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val old = launch {
            timeline.refresh { request, apply ->
                assertEquals(cursor, request.cursor)
                started.complete(Unit)
                release.await()
                apply(result("old"))
                true
            }
        }
        started.await()
        timeline.open(cursor)
        timeline.refresh { _, apply -> apply(result("current")); true }
        release.complete(Unit)
        old.join()
        assertEquals(listOf("current"), timeline.messages.value.map { it.id })
        assertEquals(1, timeline.completed.intValue)
        assertFalse(timeline.waiting.value)
    }

    @Test fun cancellationPropagatesWithoutPublishingAFailureOrCompletingARound() = runBlocking {
        val timeline = ChatTimeline(null, 1)
        val cancelled = CancellationException("screen paused")
        val thrown = runCatching { timeline.refresh { _, _ -> throw cancelled } }.exceptionOrNull()
        assertSame(cancelled, thrown)
        assertFalse(timeline.offline.value)
        assertTrue(timeline.waiting.value)
        assertEquals(0, timeline.completed.intValue)
    }
}
