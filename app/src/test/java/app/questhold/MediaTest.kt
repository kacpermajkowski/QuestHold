// Local files and scripted replies isolate size limits and retries. Provider permissions and codecs require a device.
package app.questhold

import android.net.Uri
import androidx.compose.ui.text.LinkAnnotation
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.signal.libsignal.protocol.IdentityKeyPair
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
class MediaTest {
    @Test fun incompleteFileVisibilityResponsesCannotEraseTheOnlyRecoveryCopy() {
        val file=context.cacheDir.resolve(id())
        file.writeBytes(byteArrayOf(21))
        var response=JSONObject()
        val source=channel { op,_ ->
            when(op) {
                "put" -> JSONObject()
                "check" -> response
                else -> error("Unexpected $op")
            }
        }
        val meta=source.upload(context,Uri.fromFile(file))
        for(page in listOf("""{"recover":[]}""","""{"visible":[]}""","""{"visible":{},"recover":[]}""")) {
            response=JSONObject(page)
            assertThrows(org.json.JSONException::class.java) { source.sweepFiles(context.blobs()) }
            assertArrayEquals(byteArrayOf(21),source.download(context,meta))
        }
    }
    private val context get()=RuntimeEnvironment.getApplication()
    private fun id()=UUID.randomUUID().toString()
    private fun channel(rpc:(String,JSONObject)->JSONObject):Channel {
        val pair=IdentityKeyPair.generate()
        val device=id()
        return Channel(id(),ChatCrypto(device,pair,Transfer(device,pair).snapshot()),"me",
            { _,_,_,_ -> error("Unexpected submission") }) { _,op,args -> rpc(op,args) }
    }

    @Test fun onlyExplicitWebLinksAreClickableAndTheSurroundingTextStaysIntact() {
        val text="example.com then https://example.com/a and http://example.org or file:///local"
        val body=linkedText(text)
        assertEquals(text,body.text)
        val links=body.getLinkAnnotations(0,body.length)
        assertEquals(listOf("https://example.com/a","http://example.org"),links.map { (it.item as LinkAnnotation.Url).url })
        for(link in links)assertEquals((link.item as LinkAnnotation.Url).url,text.substring(link.start,link.end))
    }

    @Test fun voiceUploadRoundTripsFromCacheAndRestoresOnlyAvailableFiles() {
        val voice=context.cacheDir.resolve("recording.m4a")
        val audio=ByteArray(33000) { it.toByte() }
        voice.writeBytes(audio)
        val requests=JSONArray()
        val operations=mutableListOf<String>()
        var stored=""
        val source=channel { op,args ->
            operations.add(op)
            when(op) {
                "put" -> {
                    assertFalse(args.has("key"))
                    stored=args.getString("cipher")
                    assertNotEquals(audio.b64(),stored)
                    requests.put(args.getString("id")).put(id())
                }
                "requests" -> return@channel JSONObject().put("ids",requests)
                "restore" -> assertEquals(stored,args.getString("cipher"))
                "missing" -> assertEquals(requests.getString(1),args.getString("id"))
                "check" -> return@channel JSONObject("""{"visible":[],"recover":[]}""")
                "get" -> return@channel JSONObject().put("cipher",stored)
                else -> error(op)
            }
            JSONObject()
        }
        val metadata=source.upload(context,Uri.fromFile(voice))
        assertEquals("voice.m4a",metadata.getString("name"))
        assertEquals("audio/mp4",metadata.getString("mime"))
        assertArrayEquals(audio,source.download(context,metadata))
        assertEquals(listOf("put"),operations)
        source.restoreFiles(context)
        source.sweepFiles(context.blobs())
        assertArrayEquals(audio,source.download(context,metadata))
        assertArrayEquals(audio,source.download(context,metadata))
        assertEquals(listOf("put","requests","restore","missing","check","get"),operations)
    }

    @Test fun emptyMissingAndOversizeFilesNeverReachTheRelay() {
        val source=channel { _,_ -> error("Unexpected upload") }
        val file=context.cacheDir.resolve(id())
        val uri=Uri.fromFile(file)
        assertThrows(UnreadableFile::class.java) { source.upload(context,uri) }
        file.createNewFile()
        assertThrows(UnreadableFile::class.java) { source.upload(context,uri) }
        java.io.RandomAccessFile(file,"rw").use { it.setLength(8*1024*1024L+1) }
        assertThrows(FileTooLarge::class.java) { source.upload(context,uri) }
    }

    @Test fun retryAndDiscardClearOnlyTheAffectedUpload() {
        val first=UploadSlot()
        val second=UploadSlot()
        val failure=FailedUpload(Uri.parse("content://test/file"),true,UploadProblem.OFFLINE)
        first.fail(failure)
        second.fail(failure)
        first.retrying()
        assertNull(first.failed)
        assertSame(failure,second.failed)
        second.discard()
        assertNull(second.failed)
    }

    @Test fun theExactSizeLimitIsAllowedAndEveryByteSurvives() {
        val bytes=ByteArray(8*1024*1024) { (it*31).toByte() }
        val file=context.cacheDir.resolve(id())
        file.writeBytes(bytes)
        val source=channel { op,_ ->
            assertEquals("put",op)
            JSONObject()
        }
        val metadata=source.upload(context,Uri.fromFile(file))
        assertArrayEquals(bytes,source.download(context,metadata))
    }

    @Test fun unavailableDownloadsAreNotCachedAndCanRecoverLater() {
        val file=context.cacheDir.resolve(id())
        file.writeBytes(byteArrayOf(42))
        var stored=""
        var attempts=0
        val source=channel { op,args ->
            when(op) {
                "put" -> { stored=args.getString("cipher");JSONObject() }
                "check" -> JSONObject("""{"visible":[],"recover":[]}""")
                "get" -> when(++attempts) {
                    1 -> JSONObject()
                    2 -> JSONObject().put("missing",true)
                    else -> JSONObject().put("cipher",stored)
                }
                else -> error(op)
            }
        }
        val metadata=source.upload(context,Uri.fromFile(file))
        source.sweepFiles(context.blobs())
        for(reason in listOf("waiting","missing")) {
            val failure=assertThrows(IllegalStateException::class.java) { source.download(context,metadata) }
            assertEquals(reason,failure.message)
        }
        repeat(2) { assertArrayEquals(byteArrayOf(42),source.download(context,metadata)) }
        assertEquals(3,attempts)
    }
}
