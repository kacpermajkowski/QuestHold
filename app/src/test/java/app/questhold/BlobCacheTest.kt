package app.questhold

import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class BlobCacheTest {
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

    @Test fun earlierCopiesMoveToTheirHold() {
        val (mine,theirs,lost)=List(3) { id() }
        for(file in listOf(mine,theirs,lost)) root.resolve("blob-$file").writeBytes(ByteArray(4))
        cache.sweep(h) { ids -> ids.filter { it==mine }.toSet() to emptySet() }
        assertNotNull(cache.read(h,mine))
        assertTrue(root.resolve("blob-$theirs").exists())
        assertNotNull(cache.read(other,theirs))
        cache.dropUnclaimed()
        assertFalse(root.resolve("blob-$lost").exists())
        assertNotNull(cache.read(h,mine))
        cache.clear()
        assertNull(cache.read(h,mine))
    }
}
