package app.questhold

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import org.json.JSONObject

@Composable
private fun Wave(levels:List<Float>,color:Color,modifier:Modifier,rest:Color=color,progress:Float=1f)=Canvas(modifier) {
    val step=size.width/levels.size.coerceAtLeast(1)
    levels.forEachIndexed { index,level ->
        val x=step*(index+.5f)
        val half=(size.height/2-2.dp.toPx())*level.coerceAtLeast(.06f)
        drawLine(if((index+.5f)/levels.size<=progress)color else rest,Offset(x,size.height/2-half),Offset(x,size.height/2+half),
            minOf(3.dp.toPx(),step*.6f),StrokeCap.Round)
    }
}

// Takes the place of the message field while recording.
@Composable
internal fun RecordingBar(recorder:VoiceRecorder,pl:Boolean,send:@Composable ()->Unit) {
    fun t(p:String,e:String)=if(pl)p else e
    val c=MaterialTheme.colorScheme
    val running=recorder.phase==VoiceRecorder.Phase.RUNNING
    val view=LocalView.current
    LaunchedEffect(running) { while(running) { recorder.sample();delay(70) } }
    DisposableEffect(running) { view.keepScreenOn=running;onDispose { view.keepScreenOn=false } }
    Row(Modifier.fillMaxWidth().padding(vertical=6.dp),verticalAlignment=Alignment.CenterVertically) {
        RoundIcon("bin",t("Usuń nagranie","Discard recording"),19,ink=c.error,click=recorder::discard)
        Row(Modifier.weight(1f).heightIn(min=48.dp).background(c.surfaceContainer,rowShape).padding(horizontal=14.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Dot(if(running)c.error else c.outline,9)
            Text(voiceTime(recorder.millis),fontSize=15.sp,maxLines=1,color=if(recorder.phase==VoiceRecorder.Phase.FULL)c.error else c.onSurface)
            BoxWithConstraints(Modifier.weight(1f)) {
                // The newest level enters on the right.
                val bars=(maxWidth/5.dp).toInt().coerceAtLeast(1)
                val recent=recorder.levels.takeLast(bars)
                Wave(List(bars-recent.size) { 0f }+recent,if(running)c.primary else c.outline,Modifier.fillMaxWidth().height(34.dp))
            }
        }
        if(recorder.phase!=VoiceRecorder.Phase.FULL) RoundIcon(if(running)"pause" else "mic",if(running)t("Wstrzymaj","Pause") else t("Nagrywaj dalej","Continue recording")) {
            if(running) recorder.pause() else recorder.resume()
        }
        send()
    }
}

@Composable
internal fun UnsentVoice(note:VoiceNote,pl:Boolean,retry:()->Unit,discard:()->Unit) {
    fun t(p:String,e:String)=if(pl)p else e
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Note(t("Nie wysłano nagrania ","Voice message not sent · ")+voiceTime(note.recording.ms)+". "+
            if(note.problem==UploadProblem.OFFLINE)t("Brak połączenia.","No connection.") else t("Spróbuj ponownie.","Try again."),Modifier.weight(1f),MaterialTheme.colorScheme.error)
        Action(t("Ponów","Retry"),weight=Weight.TONE,click=retry)
        RoundIcon("bin",t("Usuń nagranie","Discard recording"),18,click=discard)
    }
}

@Composable
internal fun VoiceMessage(player:VoicePlayer,h:String,meta:JSONObject,pl:Boolean,options:()->Unit) {
    fun t(p:String,e:String)=if(pl)p else e
    val c=MaterialTheme.colorScheme
    val id=meta.value("id")
    val mine=id.isNotEmpty() && player.current==id
    val active=mine && player.playing
    val levels=remember(meta.value("levels")) { unpackLevels(meta.value("levels")).ifEmpty { List(WAVE_BARS) { .3f } } }
    val total=meta.optLong("ms")
    val progress=if(mine)player.position else 0f
    Column {
        Row(Modifier.width(236.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            IconButton({ player.toggle(h,meta) },enabled=id.isNotEmpty(),modifier=Modifier.semantics {
                contentDescription=(if(active)t("Wstrzymaj wiadomość głosową","Pause voice message") else t("Odtwórz wiadomość głosową","Play voice message"))+meta.voiceDuration().let { if(it.isEmpty())"" else ", $it" }
            }) {
                Disc(38,if(id.isEmpty())c.outline else c.primary) {
                    if(mine && player.loading) CircularProgressIndicator(Modifier.size(20.dp),c.onPrimary,2.dp)
                    else Glyph(if(active)"pause" else "play",19,c.onPrimary,true)
                }
            }
            Wave(levels,c.primary,Modifier.weight(1f).height(32.dp).pointerInput(id) {
                detectTapGestures(onLongPress={options()}) { player.toggle(h,meta,(it.x/size.width).coerceIn(0f,1f)) }
            },c.outline.copy(alpha=.55f),progress)
            Caption(if(mine && progress>0 && total>0)voiceTime((total*progress).toLong()) else meta.voiceDuration(),Modifier.widthIn(min=32.dp),lines=1,align=TextAlign.End)
        }
        if(mine && player.problem.isNotEmpty()) Caption(when(player.problem) {
            "waiting" -> t("Poproszono nadawcę o nagranie","Requested from the sender")
            "offline" -> t("Brak połączenia. Dotknij, aby ponowić.","No connection. Tap to retry.")
            "missing" -> t("Nadawca jest niedostępny. Dotknij, aby ponowić.","Sender unavailable. Tap to retry.")
            else -> t("Nie można odtworzyć nagrania.","This recording can’t be played.")
        },color=if(player.problem=="waiting")c.onSurfaceVariant else c.error)
    }
}
