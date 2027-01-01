package app.questhold

import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext

internal const val HISTORY_PAGE=100

internal data class HistoryFilter(val query:String,val pins:Boolean,val pl:Boolean) {
    val active=query.isNotBlank() || pins
    fun preview(letter:Letter):String {
        val summary=letter.summary(pl)
        val term=query.trim()
        val offset=summary.indexOf(term,ignoreCase=true)
        if(offset<0) return letter.payload?.optJSONObject("file")?.let { fileTitle(it,pl) }.orEmpty()
        // Keep both halves of a supplementary character together at either cut.
        var start=(offset-38).coerceAtLeast(0)
        if(start>0 && summary[start].isLowSurrogate()) start--
        var end=minOf(start+300,summary.length)
        if(end<summary.length && summary[end].isLowSurrogate()) end--
        return (if(start>0) "…" else "")+summary.substring(start,end)
    }
    fun accepts(letter:Letter):Boolean {
        if(!active) return true
        if(letter.payload==null) return false
        if(pins && !letter.raw.optBoolean("pin")) return false
        val term=query.trim()
        return letter.summary(pl).contains(term,true) ||
            letter.payload.optJSONObject("file")?.value("name")?.contains(term,true)==true
    }
}

// Store matching previews and the cursor needed to reopen their original page.
// Nonmatches, key material and large receipt lists are released after each page.
internal data class HistoryHit(
    val before:ChatCursor, val id:String, val sent:String, val author:String, val preview:String,
    val signature:String, val pinned:Boolean
)

internal class HistorySearch {
    var attempt by mutableIntStateOf(0)
    var hits by mutableStateOf(emptyList<HistoryHit>())
    var busy by mutableStateOf(false)
    var failed by mutableStateOf(false)
    var more by mutableStateOf(false)
    private var cursor:ChatCursor?=null
    private val seen=mutableSetOf<String>()
    private val found=mutableSetOf<String>()

    suspend fun scan(start:ChatCursor,filter:HistoryFilter,fetch:suspend (ChatCursor)->List<Letter>) {
        if(busy) return
        busy=true
        failed=false
        more=false
        val stopAfter=hits.size+HISTORY_PAGE
        try {
            while(true) {
                val before=cursor ?: start
                val page=fetch(before)
                coroutineContext.ensureActive()
                val last=page.lastOrNull() ?: return
                val next=ChatCursor(last.raw)
                check(next!=before)
                val matches=page.filter { filter.accepts(it) }.map {
                    HistoryHit(before,it.id,it.raw.getString("sent"),it.raw.value("name"),
                        filter.preview(it),it.raw.value("signature"),it.raw.optBoolean("pin"))
                }
                if(matches.isNotEmpty()) hits=hits+matches.filter { found.add(it.id) }
                cursor=next
                if(page.size<HISTORY_PAGE) return
                if(hits.size>=stopAfter) { more=true;return }
                delay(50)
            }
        } catch(e:CancellationException) { throw e }
        catch(_:Exception) { failed=true }
        finally { busy=false }
    }

    fun markVisible(channel:Channel,visible:Set<String>) {
        val batch=hits.filter { it.id in visible && it.id !in seen && it.signature.isNotEmpty() }
        if(batch.isEmpty()) return
        channel.sendReceipts("read",batch.associate { it.id to it.signature })
        seen.addAll(batch.map { it.id })
    }
}

@Composable
internal fun rememberHistorySearch(vm:AccountModel,h:String,lifecycle:Lifecycle,filter:HistoryFilter,
    letters:List<Letter>,limit:Int,refresh:Int):HistorySearch {
    val epoch=letters.firstOrNull()?.raw?.value("epoch")
    val available=filter.active && letters.isNotEmpty() && letters.size>=limit
    val start=if(available) ChatCursor(letters.last().raw) else null
    val search=remember(h,filter,start,epoch,refresh) { HistorySearch() }
    LaunchedEffect(search,search.attempt) {
        if(start==null) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            search.busy=true
            delay(350)
            search.busy=false
            search.scan(start,filter) { cursor ->
                vm.channel(h) { inbox(emptyList(),HISTORY_PAGE,cursor,epoch) }
            }
        }
    }
    return search
}
