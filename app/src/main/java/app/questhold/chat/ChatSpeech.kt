package app.questhold

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import org.json.JSONObject

internal class ChatSpeech(val dictation: Dictation, val start: (Boolean) -> Unit)

@Composable
internal fun rememberChatSpeech(
    vm: AccountModel,
    g: JSONObject,
    pl: Boolean,
    voice: VoiceRecorder,
    read: () -> String,
    write: (String) -> Unit,
): ChatSpeech {
    val dictation=remember { Dictation() }
    val ctx = LocalContext.current
    fun t(p: String, e: String) = if (pl) p else e
    LaunchedEffect(pl) { dictation.prepare(ctx,pl) }
    fun warn(text:String)=android.widget.Toast.makeText(ctx,text,android.widget.Toast.LENGTH_LONG).show()
    fun listen(record:Boolean) {
        vm.voices.stop()
        if(record) { if(!voice.start(ctx)) warn(t("Nie udało się nagrać.","Recording failed.")) }
        else dictation.start(ctx,pl,(g.rows("members").map { it.value("nickname") }+g.value("title")).filter { it.isNotBlank() },read, write)
    }
    var wantsRecording by remember { mutableStateOf(true) }
    val microphone=androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) {
        if(it) listen(wantsRecording) else warn(t("Zezwól na mikrofon w ustawieniach aplikacji.","Allow the microphone in the app settings."))
    }
    return ChatSpeech(dictation) { record ->
        wantsRecording = record
        microphone.launch(android.Manifest.permission.RECORD_AUDIO)
    }
}

@Composable
internal fun StopDictation(dictation:Dictation,pl:Boolean) {
    val c=MaterialTheme.colorScheme
    val ring by animateFloatAsState(dictation.level,label="voice")
    IconButton(dictation::stop,Modifier.semantics { contentDescription=if(pl)"Zakończ dyktowanie" else "Stop dictating" }) {
        Box(Modifier.size(34.dp+14.dp*ring).background(c.error.copy(alpha=.25f),CircleShape),contentAlignment=Alignment.Center) {
            Box(Modifier.size(34.dp).background(c.error,CircleShape),contentAlignment=Alignment.Center) { Glyph("stop",20,c.onError,true) }
        }
    }
}
