// Speaker output and audio focus need an audio service. The fixture checks byte reads.
package app.questhold

import org.junit.Assert.*
import org.junit.Test

class PlaybackTest {
    @Test fun randomReadsAndEndOfStream() {
        val bytes=byteArrayOf(1,2,3,4)
        val output=ByteArray(5)
        assertEquals(2,readMedia(bytes,2,output,1,4))
        assertArrayEquals(byteArrayOf(0,3,4,0,0),output)
        assertEquals(1,readMedia(bytes,0,output,4,1))
        assertEquals(1,output[4].toInt())
        assertEquals(-1,readMedia(bytes,4,output,0,1))
        assertEquals(-1,readMedia(bytes,Long.MAX_VALUE,output,0,1))
        assertEquals(0,readMedia(bytes,4,output,0,0))
    }
}
