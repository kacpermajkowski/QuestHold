package app.questhold

import androidx.compose.runtime.*
import org.json.JSONObject

// Who this person may write to, based on the latest Hold snapshot.
internal class ChatAccess(g:JSONObject,val me:String) {
    private val rights=g.optJSONObject("rights") ?: JSONObject()
    private val boss=g.hosting(me)
    val roles=g.rows("roles")
    private val mine=g.rows("members").find { it.value("person")==me }?.strings("roles").orEmpty()
    val defaultRole=roles.find { it.optInt("priority")==0 }?.value("id")
    fun can(key:String)=rights.optInt(key,-1)>=0
    val eligible=roles.filter { it.optInt("priority")>0 && can("sendRole") &&
        (boss || it.optBoolean("outside") || it.value("id") in mine) }.map { it.value("id") }
    fun canSendTo(role:String)=role.isBlank() || role==defaultRole || role in eligible
}

internal class ChatMessage(val role:String,val text:String,val reply:String,val edit:String,val file:JSONObject?)

internal class ChatComposer(audience:String) {
    var audience by mutableStateOf(audience)
    var edit by mutableStateOf("")
        private set
    var reply by mutableStateOf<ReplyTarget?>(null)
        private set
    val upload=UploadSlot()
    val voice=VoiceRecorder()
    // Finished recordings that could not be uploaded.
    val unsent=mutableStateListOf<VoiceNote>()
    fun release() { voice.discard();unsent.forEach { it.recording.file.delete() };unsent.clear() }
    // Where this Hold's chat was left. Empty means the newest message.
    var place=""
        private set
    var depth=CHAT_WINDOW
        private set
    fun leaveAt(id:String,loaded:Int) { place=id;depth=if(id.isEmpty())CHAT_WINDOW else loaded }
    var draft by mutableStateOf("")
    var file by mutableStateOf<JSONObject?>(null)
        private set

    fun attach(value:JSONObject?) { file=value }
    fun replyTo(letter:Letter) { reply=ReplyTarget(letter.id,letter.role);edit="" }
    fun edit(letter:Letter) {
        edit=letter.id
        reply=null
        draft=letter.text
        file=letter.payload?.optJSONObject("file")
    }
    fun clear() { draft="";file=null;reply=null;edit="" }
    // Leaving an edit drops its content. A reply keeps the text already written.
    fun cancelContext() { if(edit.isNotEmpty()) clear() else reply=null }
    // Edited text is existing private content, so it does not stay on screen in the background.
    fun pause() { if(edit.isNotEmpty()) clear() }

    // Null when there is nothing to keep.
    fun store(h:String):JSONObject? {
        if(edit.isNotEmpty() || draft.isBlank() && file==null) return null
        return JSONObject().put("h",h).put("kind","chat").put("audience",audience).put("text",draft).put("file",file)
            .put("reply",reply?.id).put("replyRole",reply?.role)
    }
    fun restore(item:JSONObject) {
        audience=item.value("audience")
        draft=item.value("text")
        file=item.optJSONObject("file")
        reply=item.value("reply").takeIf { it.isNotEmpty() }?.let { ReplyTarget(it,item.value("replyRole")) }
    }

    fun state(letters:List<Letter>,access:ChatAccess)=ComposerState(this,letters,access)
}

internal class ComposerState(composer:ChatComposer,letters:List<Letter>,access:ChatAccess) {
    val editing=letters.find { it.id==composer.edit }
    val quoted=composer.reply?.source(letters)
    val target=editing?.raw?.value("role") ?: composer.reply?.role ?: composer.audience
    val valid=access.canSendTo(target) && (composer.edit.isEmpty() ||
        editing?.payload!=null && editing.author==access.me && access.can("editMessage")) &&
        (composer.reply==null || quoted!=null)
    // Null means nothing may be announced.
    val typingTarget=target.takeIf { valid && access.can("send") && composer.draft.isNotBlank() }
    val message=if(!valid || !access.can("send") || composer.draft.isBlank() && composer.file==null || composer.file!=null && !access.can("attach")) null
        else ChatMessage(target,composer.draft.trim(),editing?.payload?.value("reply") ?: composer.reply?.id.orEmpty(),
            composer.edit,composer.file)
}

internal val ChatMessage.note get()=JSONObject().put("role",role).put("text",text).put("reply",reply).put("file",file)
