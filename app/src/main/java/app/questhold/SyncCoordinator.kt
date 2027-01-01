package app.questhold

import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

// Every call runs under the shared lock.
internal interface SyncWork {
    // Null when this device is not linked.
    suspend fun holds():List<String>?
    // Drops local work for every other Hold.
    suspend fun retain(holds:Set<String>)
    // True when older history is waiting to be shared from this device.
    suspend fun refresh(hold:String):Boolean
    suspend fun share(hold:String):Boolean
}

// Owns background work for all Holds. Triggers that arrive before a Hold is read share that read.
// Later triggers repeat only the Holds already read. The lock is free between steps for user actions.
internal class SyncCoordinator(private val lock:Mutex,private val scope:CoroutineScope,private val work:SyncWork,
                               private val pause:Long=150) {
    private var requested=0L
    private var listed:List<String>?=null
    private var running:Job?=null

    // Pass the Holds when they were just listed to avoid a second request.
    @Synchronized fun request(holds:List<String>?=null):Job {
        requested++
        listed=holds?.toList()
        return running?.takeIf { it.isActive } ?: scope.launch { run() }.also { running=it }
    }
    @Synchronized private fun goal()=requested
    @Synchronized private fun takeListed()=listed.also { listed=null }
    @Synchronized private fun finished(goal:Long):Boolean {
        if(requested!=goal) return false
        running=null
        return true
    }
    private suspend fun <T> step(block:suspend ()->T):T?=try { lock.withLock { block() } }
        catch(e:CancellationException) { throw e }
        catch(e:Exception) { Diagnostics.failure(Trace.SYNC,e);null }

    private suspend fun run() {
        val read=mutableMapOf<String,Long>()
        val sharing=LinkedHashSet<String>()
        while(true) {
            val goal=goal()
            val current=takeListed() ?: step { work.holds() }
            if(current!=null) step { work.retain(current.toSet()) }
            val holds=current.orEmpty()
            sharing.retainAll(holds.toSet())
            for(hold in holds) {
                if((read[hold] ?: 0L)>=goal) continue
                // A failure in one Hold must not delay the others.
                val more=step { read[hold]=goal();work.refresh(hold) }
                if(more==true) sharing.add(hold)
            }
            var budget=sharing.size+7
            while(sharing.isNotEmpty() && budget-- > 0 && goal()==goal) {
                delay(pause)
                val hold=sharing.first()
                sharing.remove(hold)
                if(step { work.share(hold) }==true) sharing.add(hold)
            }
            if(finished(goal)) return
        }
    }
}
