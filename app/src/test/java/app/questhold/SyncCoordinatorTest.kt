// Android background scheduling needs OS services. These tests supply refresh triggers directly.
package app.questhold

import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.util.Collections

class SyncCoordinatorTest {
    @Test fun interruptionDuringHistorySharingReleasesTheLockAndDiscardsOldWork() {
        val started=CompletableDeferred<Unit>()
        val work=object:SyncWork {
            override suspend fun holds()=listOf("a","b")
            override suspend fun retain(holds:Set<String>) { assertTrue(lock.isLocked) }
            override suspend fun refresh(hold:String):Boolean {
                log.add(hold)
                return hold!="new"
            }
            override suspend fun share(hold:String):Boolean {
                log.add("share $hold")
                started.complete(Unit)
                awaitCancellation()
            }
        }
        test(work) { sync ->
            val job=sync.request()
            started.await()
            job.cancelAndJoin()
            assertFalse(lock.isLocked)
            sync.request(listOf("new")).join()
            assertEquals(listOf("a","b","share a","new"),log)
        }
    }

    @Test fun aMembershipListIsASnapshotWhenItIsSubmitted() {
        val work=Work(emptyList())
        test(work) { sync ->
            val houses=mutableListOf("first","first","second")
            val job=sync.request(houses)
            houses.clear()
            job.join()
            assertEquals(listOf("first","second"),log)
            assertEquals(setOf("first","second"),work.retained.single())
        }
    }

    @Test fun cancellingWhileWaitingForTheLockNeverStartsTheCancelledRead() {
        val work=Work(listOf("old"))
        test(work) { sync ->
            lock.withLock {
                val job=sync.request(listOf("old"))
                yield()
                job.cancelAndJoin()
                assertTrue(log.isEmpty())
                assertTrue(work.retained.isEmpty())
            }
            sync.request(listOf("current")).join()
            assertEquals(listOf("current"),log)
        }
    }

    @Test fun sharingIsBoundedAndRoundRobinEvenIfOneHouseFails() {
        val work=object:SyncWork {
            override suspend fun holds()=listOf("a","b","c")
            override suspend fun retain(holds:Set<String>) { assertTrue(lock.isLocked) }
            override suspend fun refresh(hold:String)=true
            override suspend fun share(hold:String):Boolean {
                assertTrue(lock.isLocked)
                log.add(hold)
                if(hold=="b")throw IOException()
                return true
            }
        }
        test(work) { sync ->
            sync.request().join()
            assertEquals(listOf("a","b","c","a","c","a","c","a","c","a"),log)
            assertFalse(lock.isLocked)
        }
    }

    @Test fun unlinkedIsDifferentFromAnEmptyMembershipList() {
        val work=object:SyncWork {
            override suspend fun holds():List<String>?=null
            override suspend fun retain(holds:Set<String>) { log.add("retain") }
            override suspend fun refresh(hold:String):Boolean=error("unexpected read")
            override suspend fun share(hold:String):Boolean=error("unexpected share")
        }
        test(work) { sync ->
            sync.request().join()
            assertTrue(log.isEmpty())
            sync.request(emptyList()).join()
            assertEquals(listOf("retain"),log)
        }
    }

    private val lock=Mutex()
    private val log=Collections.synchronizedList(mutableListOf<String>())
    private inner class Work(val holds:List<String>,val refresh:suspend (String)->Unit={}):SyncWork {
        var batches=0
        val retained=mutableListOf<Set<String>>()
        override suspend fun retain(holds:Set<String>) { retained.add(holds) }
        override suspend fun holds():List<String> { log.add("list");return holds }
        override suspend fun refresh(hold:String):Boolean { log.add(hold);refresh.invoke(hold);return batches>0 }
        override suspend fun share(hold:String):Boolean { log.add("share $hold");return --batches>0 }
    }
    private fun test(work:SyncWork,block:suspend CoroutineScope.(SyncCoordinator)->Unit)=runBlocking {
        withTimeout(10000) { block(SyncCoordinator(lock,this,work,1)) }
    }

    @Test fun overlappingTriggersShareOneRefreshPerHold() {
        lateinit var sync:SyncCoordinator
        val work=Work(listOf("a","b"))
        test(work) {
            sync=it
            val first=sync.request()
            assertSame(first,sync.request())
            first.join()
            assertEquals(listOf("list","a","b"),log)
            sync.request(listOf("b")).join()
            assertEquals(listOf("list","a","b","b"),log)
            assertEquals(listOf(setOf("a","b"),setOf("b")),work.retained)
        }
    }

    @Test fun laterTriggerRepeatsOnlyHoldsAlreadyRead() {
        val reading=CompletableDeferred<Unit>()
        val release=CompletableDeferred<Unit>()
        test(Work(listOf("a","b","c")) { if(it=="b" && !reading.isCompleted){reading.complete(Unit);release.await()} }) { sync ->
            val job=sync.request()
            reading.await()
            sync.request()
            sync.request()
            release.complete(Unit)
            job.join()
            // C had not been read when the triggers arrived.
            assertEquals(listOf("list","a","b","c","list","a","b"),log)
        }
    }

    @Test fun failingHoldDoesNotBlockTheNext() {
        test(Work(listOf("a","b")) { if(it=="a")throw IOException("timeout") }) {
            it.request().join()
            assertEquals(listOf("list","a","b"),log)
        }
    }

    @Test fun userActionRunsBetweenHoldsAndHistoryYields() {
        val reading=CompletableDeferred<Unit>()
        val release=CompletableDeferred<Unit>()
        val work=Work(listOf("a","b")) { if(it=="a"){reading.complete(Unit);release.await()} }
        test(work) { sync ->
            work.batches=2
            val job=sync.request()
            reading.await()
            val action=launch(start=CoroutineStart.UNDISPATCHED) { lock.withLock { log.add("user") } }
            release.complete(Unit)
            joinAll(job,action)
            assertEquals(listOf("list","a","user","b","share a","share b","share a"),log)
        }
    }

    @Test fun cancellingAnInFlightReadReleasesTheLockAndAllowsAFreshRequest() {
        val started=CompletableDeferred<Unit>()
        val work=Work(listOf("a","b")) {
            assertTrue(lock.isLocked)
            if(started.complete(Unit)) awaitCancellation()
        }
        test(work) { sync ->
            val first=sync.request()
            started.await()
            first.cancelAndJoin()
            assertFalse(lock.isLocked)
            assertEquals(listOf("list","a"),log)
            val second=sync.request(listOf("b"))
            second.join()
            assertFalse(second.isCancelled)
            assertEquals(listOf("list","a","b"),log)
        }
    }

    @Test fun lastSuppliedMembershipWinsBeforeWorkStartsAndEmptyIsARealList() {
        val work=Work(listOf("stale"))
        test(work) { sync ->
            val job=sync.request(listOf("old"))
            assertSame(job,sync.request(listOf("new","new")))
            job.join()
            sync.request(emptyList()).join()
            assertEquals(listOf("new"),log)
            assertEquals(listOf(setOf("new"),emptySet<String>()),work.retained)
        }
    }

    @Test fun losingMembershipDuringRefreshDropsPendingHistoryForThatHouse() {
        val started=CompletableDeferred<Unit>()
        val finish=CompletableDeferred<Unit>()
        val work=Work(listOf("lost","kept")) {
            if(it=="lost") { started.complete(Unit);finish.await() }
        }.apply { batches=1 }
        test(work) { sync ->
            val job=sync.request()
            started.await()
            assertSame(job,sync.request(listOf("kept")))
            finish.complete(Unit)
            job.join()
            assertEquals(listOf("list","lost","kept","share kept"),log)
            assertEquals(setOf("kept"),work.retained.last())
        }
    }

    @Test fun failedListEndsTheRunAndTheNextTriggerRetries() {
        var offline=true
        val work=object:SyncWork {
            override suspend fun retain(holds:Set<String>) { log.add("retain") }
            override suspend fun holds():List<String> { if(offline)throw IOException("Offline");return listOf("a") }
            override suspend fun refresh(hold:String):Boolean { log.add(hold);return false }
            override suspend fun share(hold:String)=false
        }
        test(work) { sync ->
            sync.request().join()
            assertTrue(log.isEmpty())
            offline=false
            sync.request().join()
            assertEquals(listOf("retain","a"),log)
        }
    }
}
