package app.questhold.account

import android.app.Application
import app.questhold.Channel
import app.questhold.ChatMessage
import app.questhold.LocalChange
import app.questhold.VoiceNote
import app.questhold.note
import app.questhold.upload
import app.questhold.uploadProblem
import org.json.JSONObject

internal class ChatSending(
    private val app: Application,
    private val accountDrafts: AccountDrafts,
    private val submit: (LocalChange, Channel.() -> String, ((Exception) -> Unit)?, () -> Unit) -> Unit,
    private val keepUnsent: (LocalChange, Exception) -> Unit,
) {
    fun sendMessage(h:String,message:ChatMessage) {
        val item=LocalChange(h,"chat",if(message.edit.isEmpty())"send" else "edit",
            message.edit.ifEmpty { java.util.UUID.randomUUID().toString() },content=message.note)
        submit(item,{send(item.id,message.edit.isNotEmpty(),message.note).getString("job")},{ keepUnsent(item,it) }, {})
    }
    // The message appears at once. The recording is uploaded first, then the message that points to it.
    fun sendVoice(h:String,note:VoiceNote) {
        val message=ChatMessage(note.role,"",note.reply,"",note.meta)
        val item=LocalChange(h,"chat","send",java.util.UUID.randomUUID().toString(),content=message.note)
        var uploaded:JSONObject?=null
        submit(item,{
            val file=note.described(upload(app,android.net.Uri.fromFile(note.recording.file)))
            uploaded=file
            send(item.id,false,message.note.put("file",file)).getString("job")
        },{ problem ->
            val file=uploaded
            if(file==null) {
                note.problem=uploadProblem(problem)
                accountDrafts.openComposer(h)?.unsent?.add(note) ?: note.recording.file.delete()
            } else {
                note.recording.file.delete()
                keepUnsent(LocalChange(h,"chat","send",item.id,content=message.note.put("file",file)),problem)
            }
        }) { note.recording.file.delete() }
    }
}
