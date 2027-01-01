// Disk exhaustion and permission errors need a filesystem with controlled quotas and permissions.
package app.questhold

import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class BlobCacheTest {
    @Test fun anUploadThatArrivesDuringTheCheckIsProtectedEvenUnderPressure() {
        val pending=id()
        val old=id()
        cache.write(h,old,ByteArray(20))
        cache.sweep(h) {
            cache.write(h,pending,ByteArray(31))
            it.toSet() to emptySet()
        }
        assertNotNull(cache.read(h,pending))
        cache.sweep(other) { error("Empty House") }
        assertNotNull(cache.read(h,pending))
        cache.sweep(h) { it.toSet() to emptySet() }
        assertNull(cache.read(h,pending))
    }

    @Test fun secondBatchFailureNeverCommitsPartialAccessLoss() {
        val ids=List(501) { id() }
        ids.forEach { cache.write(h,it,byteArrayOf(1)) }
        val seen=mutableListOf<String>()
        assertThrows(java.io.IOException::class.java) {
            cache.sweep(h) { batch ->
                assertTrue(batch.size in 1..500)
                seen+=batch
                if(seen.size>500) throw java.io.IOException()
                emptySet<String>() to emptySet()
            }
        }
        assertEquals(ids.sorted(),seen.sorted())
        ids.forEach { assertArrayEquals(byteArrayOf(1),cache.read(h,it)) }
        cache.sweep(h) { emptySet<String>() to emptySet() }
        assertTrue(ids.all { cache.read(h,it)==null })
    }
    private val root=kotlin.io.path.createTempDirectory("blobs").toFile()
    private var time=1_000_000_000_000L
    private val cache=BlobCache(root,30) { time.also { time+=10000 } }
    private val h=UUID.randomUUID().toString()
    private val other=UUID.randomUUID().toString()
    private fun id()=UUID.randomUUID().toString()
    @After fun clean() { root.deleteRecursively() }

    @Test fun trimsOldestReplaceableCopiesButKeepsUploads() {
        val (upload,first,second,third)=List(4) { id() }
        for(file in listOf(upload,first,second,third)) cache.write(h,file,ByteArray(15))
        cache.read(h,first)
        cache.sweep(h) { ids -> ids.toSet() to setOf(upload) }
        assertNotNull(cache.read(h,upload))
        assertNotNull(cache.read(h,first))
        assertNull(cache.read(h,second))
        assertNotNull(cache.read(h,third))
    }

    @Test fun sweepRemovesInaccessibleCopiesOfOneHold() {
        val (kept,lost,foreign)=List(3) { id() }
        cache.write(h,kept,ByteArray(4))
        cache.write(h,lost,ByteArray(4))
        cache.write(other,foreign,ByteArray(4))
        var added=""
        cache.sweep(h) { added=id();cache.write(h,added,ByteArray(4));setOf(kept) to emptySet() }
        assertNotNull(cache.read(h,kept))
        assertNull(cache.read(h,lost))
        assertNotNull(cache.read(h,added))
        assertNotNull(cache.read(other,foreign))
        cache.retain(setOf(other))
        assertNull(cache.read(h,kept))
        assertNotNull(cache.read(other,foreign))
    }

    @Test fun failedCheckKeepsEverything() {
        val file=id()
        cache.write(h,file,ByteArray(4))
        assertThrows(java.io.IOException::class.java) { cache.sweep(h) { throw java.io.IOException("Offline") } }
        assertNotNull(cache.read(h,file))
    }
}
