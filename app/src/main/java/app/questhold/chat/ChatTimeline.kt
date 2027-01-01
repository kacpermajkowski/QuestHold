package app.questhold

import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import org.json.JSONObject

internal class ChatTimeline(start: Shown?, depth: Int) {
    val messages = mutableStateOf(start?.letters.orEmpty().take(depth))
    val cursor = mutableStateOf<ChatCursor?>(null)
    val feed = mutableStateOf(start?.events ?: EventFeed())
    val pages = mutableIntStateOf(1)
    val presence = mutableStateOf("")
    val size = mutableIntStateOf(depth)
    val waiting = mutableStateOf(true)
    val cached = mutableStateOf(start?.letters != null)
    val offline = mutableStateOf(false)
    val requested = mutableIntStateOf(0)
    val completed = mutableIntStateOf(0)

    fun open(window: ChatCursor?) {
        cursor.value = window
        size.intValue = if (window == null) CHAT_WINDOW else HISTORY_PAGE
        messages.value = emptyList()
        waiting.value = true
        cached.value = false
    }

    @Composable
    fun observe(
        vm: AccountModel,
        h: String,
        lifecycle: Lifecycle,
        filter: HistoryFilter,
        typingTarget: State<String?>,
        lastTyped: LongState,
    ) {
        var fetched by messages
        val window by cursor
        var events by feed
        val eventPages by pages
        var typing by presence
        val limit by size
        var loading by waiting
        var known by cached
        var unsynced by offline
        val refresh by requested
        var rounds by completed
        LaunchedEffect(Unit) {
            val saved = vm.shown(h) { it.takeIf { shown -> shown.letters != null } }
            if (loading && !known && window == null) {
                fetched = saved.letters.orEmpty().take(limit)
                events = saved.events
                known = true
            }
        }
        LaunchedEffect(refresh, vm.answered, limit, window, eventPages, filter.active) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (isActive) {
                    val previous = fetched
                    val cursor = window
                    var complete = true
                    try {
                        val priorEvents = events
                        vm.fetch(h, "chat", {
                            val mail = inbox(previous, limit, cursor)
                            val recent = android.os.SystemClock.elapsedRealtime() - lastTyped.longValue < 2700
                            typingTarget.value?.takeIf { recent }?.let { role ->
                                runCatching { rpc("sync", "typing", JSONObject().put("role", role.ifBlank { null })) }
                            }
                            val names = rpc("sync", "presence", JSONObject()).strings("names").joinToString()
                            // Search covers all events. Otherwise load only those next to the visible messages.
                            val since = if (filter.active) java.time.Instant.EPOCH else mail.lastOrNull()?.sentAt
                            val feed = timeline(priorEvents, since, eventPages)
                            complete = feed.covers(since) || feed.pages == priorEvents.pages
                            if (cursor == null) vm.keepChat(h, mail, feed)
                            ChatRefresh(mail, feed, names)
                        }) { (mail, feed, names) ->
                            fetched = mail
                            events = feed
                            typing = names
                        }
                        loading = false
                        known = true
                        unsynced = false
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        loading = false
                        unsynced = true
                    }
                    rounds++
                    delay(if (!complete) 150 else if (vm.relay) 1600 else 6000)
                }
            }
        }
    }
}

private data class ChatRefresh(val messages: List<Letter>, val events: EventFeed, val presence: String)
