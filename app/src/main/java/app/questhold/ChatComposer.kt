package app.questhold

import androidx.compose.runtime.*
import org.json.JSONObject

// Who this person may write to, based on the latest Hold snapshot.
internal class ChatAccess(g:JSONObject,val me:String) {
    private val rights=g.optJSONObject("rights") ?: JSONObject()
    val keeper=me==g.value("keeper")
    val roles=g.rows("roles")
    private val mine=g.rows("members").find { it.value("person")==me }?.strings("roles").orEmpty()
    val defaultRole=roles.find { it.optInt("priority")==0 }?.value("id")
    fun can(key:String)=rights.optInt(key,-1)>=0
    val eligible=roles.filter { it.optInt("priority")>0 && can("sendRole") &&
        (keeper || it.optBoolean("outside") || it.value("id") in mine) }.map { it.value("id") }
    fun canSendTo(role:String)=role.isBlank() || role==defaultRole || role in eligible
    // The Keeper opens restricted messages with three taps.
    fun shows(role:String,opened:Set<String>)=!keeper || role.isBlank() || role in opened
}

internal class ChatMessage(val role:String,val text:String,val reply:String,val edit:String,val file:JSONObject?,val sticker:String?)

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
    var sticker by mutableStateOf<Sticker?>(null)
        private set

    fun attach(value:JSONObject?) { file=value;if(value!=null) sticker=null }
    fun pick(value:Sticker?) { sticker=value;if(value!=null) file=null }
    fun replyTo(letter:Letter) { reply=ReplyTarget(letter.id,letter.role);edit="" }
    fun edit(letter:Letter) {
        edit=letter.id
        reply=null
        draft=letter.caption
        sticker=letter.sticker
        file=letter.payload?.optJSONObject("file")
    }
    fun clear() { draft="";file=null;sticker=null;reply=null;edit="" }
    // Leaving an edit drops its content. A reply keeps the text already written.
    fun cancelContext() { if(edit.isNotEmpty()) clear() else reply=null }
    // Edited text is existing private content, so it does not stay on screen in the background.
    fun pause() { if(edit.isNotEmpty()) clear() }

    // Null when there is nothing to keep.
    fun store(h:String):JSONObject? {
        if(edit.isNotEmpty() || draft.isBlank() && file==null && sticker==null) return null
        return JSONObject().put("h",h).put("kind","chat").put("audience",audience).put("text",draft).put("file",file)
            .put("sticker",sticker?.code).put("reply",reply?.id).put("replyRole",reply?.role)
    }
    fun restore(item:JSONObject) {
        audience=item.value("audience")
        draft=item.value("text")
        file=item.optJSONObject("file")
        sticker=Sticker.find(item.value("sticker"))
        reply=item.value("reply").takeIf { it.isNotEmpty() }?.let { ReplyTarget(it,item.value("replyRole")) }
    }

    fun state(letters:List<Letter>,access:ChatAccess,opened:Set<String>)=ComposerState(this,letters,access,opened)
}

internal class ComposerState(composer:ChatComposer,letters:List<Letter>,access:ChatAccess,opened:Set<String>) {
    val editing=letters.find { it.id==composer.edit }
    val quoted=composer.reply?.source(letters,access.keeper,opened)
    val target=editing?.raw?.value("role") ?: composer.reply?.role ?: composer.audience
    val valid=access.canSendTo(target) && (composer.edit.isEmpty() || editing?.payload!=null) &&
        (composer.reply==null || quoted!=null)
    // Null means nothing may be announced.
    val typingTarget=target.takeIf { valid && access.can("send") && composer.draft.isNotBlank() }
    private val media=composer.file!=null || composer.sticker!=null
    val message=if(!valid || !access.can("send") || composer.draft.isBlank() && !media || media && !access.can("attach")) null
        else ChatMessage(target,composer.draft.trim(),editing?.payload?.value("reply") ?: composer.reply?.id.orEmpty(),
            composer.edit,composer.file,composer.sticker?.code)
}

internal val ChatMessage.note get()=JSONObject().put("role",role).put("text",text).put("reply",reply).put("file",file).put("sticker",sticker)
