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

    private var windowRevision = 0L

    fun open(window: ChatCursor?) {
        windowRevision++
        cursor.value = window
        size.intValue = if (window == null) CHAT_WINDOW else HISTORY_PAGE
        messages.value = emptyList()
        waiting.value = true
        cached.value = false
    }

    fun restore(saved: Shown) {
        val letters = saved.letters ?: return
        if (!waiting.value || cached.value || cursor.value != null) return
        messages.value = letters.take(size.intValue)
        feed.value = saved.events
        cached.value = true
    }

    suspend fun refresh(
        read: suspend (ChatPageRequest, (ChatRefresh) -> Unit) -> Boolean,
    ): Boolean {
        val revision = windowRevision
        val request = ChatPageRequest(messages.value, cursor.value, size.intValue, feed.value, pages.intValue)
        var complete = true
        try {
            complete = read(request) { result ->
                if (revision == windowRevision) {
                    messages.value = result.messages
                    feed.value = result.events
                    presence.value = result.presence
                }
            }
            if (revision == windowRevision) {
                waiting.value = false
                cached.value = true
                offline.value = false
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            if (revision == windowRevision) {
                waiting.value = false
                offline.value = true
            }
        }
        if (revision == windowRevision) completed.intValue++
        return complete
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
        LaunchedEffect(Unit) {
            restore(vm.shown(h) { it.takeIf { shown -> shown.letters != null } })
        }
        LaunchedEffect(requested.intValue, vm.answered, size.intValue, cursor.value, pages.intValue, filter.active) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (isActive) {
                    val complete = refresh { request, apply ->
                        var covered = true
                        vm.fetch(h, "chat", {
                            val mail = inbox(request.messages, request.limit, request.cursor)
                            val recent = android.os.SystemClock.elapsedRealtime() - lastTyped.longValue < 2700
                            typingTarget.value?.takeIf { recent }?.let { role ->
                                runCatching { rpc("sync", "typing", JSONObject().put("role", role.ifBlank { null })) }
                            }
                            val names = rpc("sync", "presence", JSONObject()).strings("names").joinToString()
                            // Search covers all events. Otherwise load only those next to the visible messages.
                            val since = if (filter.active) java.time.Instant.EPOCH else mail.lastOrNull()?.sentAt
                            val feed = timeline(request.events, since, request.pages)
                            covered = feed.covers(since) || feed.pages == request.events.pages
                            if (request.cursor == null) vm.keepChat(h, mail, feed)
                            ChatRefresh(mail, feed, names)
                        }, apply)
                        covered
                    }
                    delay(if (!complete) 150 else if (vm.relay) 1600 else 6000)
                }
            }
        }
    }
}

internal data class ChatRefresh(val messages: List<Letter>, val events: EventFeed, val presence: String)

internal data class ChatPageRequest(
    val messages: List<Letter>,
    val cursor: ChatCursor?,
    val limit: Int,
    val events: EventFeed,
    val pages: Int,
)
