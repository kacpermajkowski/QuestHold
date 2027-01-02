// Android file picking and the production blob transport are covered separately.
package app.questhold

import app.questhold.account.AccountDrafts
import app.questhold.account.ChatSending
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.signal.libsignal.protocol.IdentityKeyPair
import java.io.File
import java.io.IOException
import java.util.UUID

class ChatSendingTest {
    @get:Rule val folder = TemporaryFolder()

    private class Fixture {
        val drafts = AccountDrafts()
        val requests = mutableListOf<LocalChange>()
        val failed = mutableListOf<Pair<LocalChange, Exception>>()
        val sent = mutableListOf<Pair<String, JSONObject>>()
        val files = mutableListOf<File>()
        var uploadFailure: Exception? = null
        var sendFailure: Exception? = null
        private val id = UUID.randomUUID().toString()
        private val pair = IdentityKeyPair.generate()
        private val crypto = ChatCrypto(id, pair, Transfer(id, pair).snapshot())
        private val receiver = UUID.randomUUID().toString()
        private val receiverPair = IdentityKeyPair.generate()
        private val device = JSONObject().put("id", receiver).put("key", receiverPair.publicKey.serialize().b64())
            .put("bundle", Transfer(receiver, receiverPair).snapshot().getString("bundle")).put("owner", "me")
        private val channel = Channel("house", crypto, "me", { _, op, _, note ->
            sent += op to note
            sendFailure?.let { throw it }
            JSONObject().put("job", "job")
        }) { _, _, _ -> JSONObject().put("keeper", "me").put("devices", JSONArray().put(device)) }
        val sending = ChatSending({ file ->
            files += file
            assertTrue(file.exists())
            uploadFailure?.let { throw it }
            JSONObject().put("id", "blob")
        }, drafts, { item, send, refused, accepted ->
            requests += item
            val result = runCatching { channel.send() }
            result.fold({ accepted() }, { refused!!(it as Exception) })
        }, { change, error -> failed += change to error })
    }

    private fun voice() = VoiceNote(Recording(folder.newFile(), 4200, "abc"), "role", "parent")

    @Test fun textAndEditKeepTheirRecipientReplyAndIdentity() {
        val f = Fixture()
        f.sending.sendMessage("house", ChatMessage("role", "hello", "parent", "", null))
        f.sending.sendMessage("house", ChatMessage("role", "edited", "parent", "original", null))
        assertEquals(listOf("send", "edit"), f.sent.map { it.first })
        UUID.fromString(f.requests.first().id)
        assertEquals("original", f.requests.last().id)
        assertEquals(listOf("hello", "edited"), f.sent.map { it.second.value("text") })
        assertTrue(f.sent.all { it.second.value("role") == "role" && it.second.value("reply") == "parent" })
        assertTrue(f.files.isEmpty())
    }

    @Test fun rejectedTextKeepsTheOriginalChangeForRetry() {
        val f = Fixture()
        val problem = IOException("offline")
        f.sendFailure = problem
        f.sending.sendMessage("house", ChatMessage("role", "hello", "", "", null))
        assertSame(f.requests.single(), f.failed.single().first)
        assertSame(problem, f.failed.single().second)
    }

    @Test fun voiceUploadsBeforeSendingAndCleansUpAfterAcceptance() {
        val f = Fixture()
        val note = voice()
        f.sending.sendVoice("house", note)
        assertEquals(listOf(note.recording.file), f.files)
        val message = f.sent.single().second
        assertEquals("parent", message.value("reply"))
        assertEquals("role", message.value("role"))
        val file = message.getJSONObject("file")
        assertEquals("blob", file.value("id"))
        assertEquals(4200L, file.getLong("ms"))
        assertEquals("abc", file.value("levels"))
        assertTrue(file.getBoolean("voice"))
        assertTrue(f.failed.isEmpty())
        assertFalse(note.recording.file.exists())
    }

    @Test fun failedUploadKeepsRecordingOnlyForItsOpenComposer() {
        val f = Fixture()
        val composer = f.drafts.composer("house") { ChatComposer("") }
        f.uploadFailure = FileTooLarge()
        val note = voice()
        f.sending.sendVoice("house", note)
        assertEquals(UploadProblem.SIZE, note.problem)
        assertSame(note, composer.unsent.single())
        assertTrue(note.recording.file.exists())
        val orphan = voice()
        f.sending.sendVoice("other", orphan)
        assertFalse(orphan.recording.file.exists())
        assertTrue(f.sent.isEmpty())
        assertTrue(f.failed.isEmpty())
    }

    @Test fun failedSendKeepsUploadedMetadataAndDeletesTheRecording() {
        val f = Fixture()
        val composer = f.drafts.composer("house") { ChatComposer("") }
        val note = voice()
        val problem = IllegalStateException("read only")
        f.sendFailure = problem
        f.sending.sendVoice("house", note)
        val (change, refusal) = f.failed.single()
        assertSame(problem, refusal)
        assertEquals(f.requests.single().id, change.id)
        assertEquals("blob", change.content!!.getJSONObject("file").value("id"))
        assertEquals("parent", change.content.value("reply"))
        assertTrue(composer.unsent.isEmpty())
        assertFalse(note.recording.file.exists())
    }
}
