package app.questhold

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.File
import java.util.UUID
import kotlin.math.log10

private const val WAVE_BARS=36
// At 64 kbit/s this stays below the 8 MB file limit.
private const val VOICE_LIMIT=15*60_000L

internal fun voiceLevel(amplitude:Int)=if(amplitude<=0)0f else ((20*log10(amplitude/32767f)+48)/48).coerceIn(0f,1f)
// One character per bar, so the picture of the recording travels inside the encrypted message.
internal fun packLevels(levels:List<Float>):String {
    if(levels.isEmpty()) return ""
    val bars=minOf(WAVE_BARS,levels.size)
    return (0 until bars).joinToString("") { bar ->
        val from=bar*levels.size/bars
        val part=levels.subList(from,maxOf(from+1,(bar+1)*levels.size/bars))
        (part.max()*35).toInt().toString(36)
    }
}
internal fun unpackLevels(text:String)=text.take(200).map { (Character.digit(it,36).coerceAtLeast(0))/35f }
internal fun voiceTime(ms:Long)="${ms/60000}:${(ms/1000%60).toString().padStart(2,'0')}"
// Versions before 0.8.36 sent recordings as files with this name and no length.
internal fun JSONObject.isVoice()=optBoolean("voice") || value("name")=="voice.m4a" && value("mime")=="audio/mp4"
private fun JSONObject.duration()=optLong("ms").let { if(it>0)voiceTime(it) else "" }
internal fun fileTitle(meta:JSONObject,pl:Boolean)=if(meta.isVoice()) "🎤 "+(if(pl)"Wiadomość głosowa" else "Voice message")+meta.duration().let { if(it.isEmpty())"" else " · $it" }
    else meta.value("name")

internal class Recording(val file:File,val ms:Long,val levels:String)

// A finished voice message. It keeps its audience and quoted message until it is sent.
internal class VoiceNote(val recording:Recording,val role:String,val reply:String) {
    var problem:UploadProblem?=null
    val meta get()=JSONObject().put("name","voice.m4a").put("mime","audio/mp4").describe()
    fun JSONObject.describe()=put("voice",true).put("ms",recording.ms).put("levels",recording.levels)
    fun described(file:JSONObject)=file.describe()
}

private fun Context.audioFocus(gain:Int,lost:()->Unit):()->Unit {
    val manager=getSystemService(AudioManager::class.java)
    val request=AudioFocusRequest.Builder(gain).setAudioAttributes(AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
        .setOnAudioFocusChangeListener { if(it<0) lost() }.build()
    manager.requestAudioFocus(request)
    return { manager.abandonAudioFocusRequest(request) }
}

// Belongs to the Hold's draft. Leaving the chat pauses a recording instead of losing it.
internal class VoiceRecorder {
    enum class Phase { IDLE, RUNNING, PAUSED, FULL }
    var phase by mutableStateOf(Phase.IDLE)
        private set
    var millis by mutableLongStateOf(0L)
        private set
    val levels=mutableStateListOf<Float>()
    private var recorder:MediaRecorder?=null
    private var file:File?=null
    private var since=0L
    private var earlier=0L
    private var quiet:()->Unit={}

    fun start(ctx:Context):Boolean {
        discard()
        val target=File(ctx.cacheDir,"voice-"+UUID.randomUUID()+".m4a")
        @Suppress("DEPRECATION") val r=MediaRecorder()
        return try {
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioChannels(1)
            r.setAudioSamplingRate(44100)
            r.setAudioEncodingBitRate(64000)
            r.setOutputFile(target.absolutePath)
            r.prepare();r.start()
            recorder=r;file=target
            earlier=0;millis=0;since=SystemClock.elapsedRealtime()
            quiet=ctx.audioFocus(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE) { pause() }
            phase=Phase.RUNNING
            true
        } catch(_:Exception) { r.release();target.delete();false }
    }
    fun sample() {
        if(phase!=Phase.RUNNING) return
        millis=earlier+SystemClock.elapsedRealtime()-since
        levels.add(voiceLevel(runCatching { recorder?.maxAmplitude }.getOrNull() ?: 0))
        if(millis>=VOICE_LIMIT) { pause();phase=Phase.FULL }
    }
    fun pause() {
        if(phase!=Phase.RUNNING) return
        try { recorder?.pause() } catch(_:IllegalStateException) { return }
        earlier+=SystemClock.elapsedRealtime()-since
        millis=earlier
        phase=Phase.PAUSED
    }
    fun resume() {
        if(phase!=Phase.PAUSED) return
        try { recorder?.resume() } catch(_:IllegalStateException) { return }
        since=SystemClock.elapsedRealtime()
        phase=Phase.RUNNING
    }
    // Null when there is nothing worth sending.
    fun finish():Recording? {
        pause()
        val target=file
        val complete=millis>=500 && try { recorder?.stop();true } catch(_:RuntimeException) { false }
        val result=if(complete && target!=null) Recording(target,millis,packLevels(levels)) else null
        if(result!=null) file=null
        discard()
        return result
    }
    fun discard() {
        recorder?.release();recorder=null
        file?.delete();file=null
        quiet();quiet={}
        levels.clear();millis=0;phase=Phase.IDLE
    }
}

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
internal fun RecordingBar(recorder:VoiceRecorder,pl:Boolean,ready:Boolean,send:()->Unit) {
    fun t(p:String,e:String)=if(pl)p else e
    val c=MaterialTheme.colorScheme
    val running=recorder.phase==VoiceRecorder.Phase.RUNNING
    val view=LocalView.current
    LaunchedEffect(running) { while(running) { recorder.sample();delay(70) } }
    DisposableEffect(running) { view.keepScreenOn=running;onDispose { view.keepScreenOn=false } }
    Row(Modifier.fillMaxWidth().padding(bottom=6.dp),verticalAlignment=Alignment.CenterVertically) {
        IconButton(recorder::discard,Modifier.semantics { contentDescription=t("Usuń nagranie","Discard recording") }) { Glyph("bin",22,c.error) }
        Row(Modifier.weight(1f).heightIn(min=48.dp).background(c.surfaceContainer,RoundedCornerShape(22.dp)).padding(horizontal=14.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(9.dp).background(if(running)c.error else c.outline,CircleShape))
            Text(voiceTime(recorder.millis),fontSize=15.sp,maxLines=1,color=if(recorder.phase==VoiceRecorder.Phase.FULL)c.error else c.onSurface)
            BoxWithConstraints(Modifier.weight(1f)) {
                // The newest level enters on the right.
                val bars=(maxWidth/5.dp).toInt().coerceAtLeast(1)
                val recent=recorder.levels.takeLast(bars)
                Wave(List(bars-recent.size) { 0f }+recent,if(running)c.primary else c.outline,Modifier.fillMaxWidth().height(34.dp))
            }
        }
        if(recorder.phase!=VoiceRecorder.Phase.FULL) IconButton({ if(running) recorder.pause() else recorder.resume() },
            Modifier.semantics { contentDescription=if(running)t("Wstrzymaj","Pause") else t("Nagrywaj dalej","Continue recording") }) {
            Glyph(if(running)"pause" else "mic",22,c.onSurface,running)
        }
        IconButton(send,enabled=ready,modifier=Modifier.semantics { contentDescription=t("Zakończ i wyślij","Finish and send") }) {
            Box(Modifier.size(38.dp).background(if(ready)c.primary else c.surfaceContainer,CircleShape),contentAlignment=Alignment.Center) {
                Glyph("send",20,if(ready)c.onPrimary else c.onSurfaceVariant,true)
            }
        }
    }
}

@Composable
internal fun UnsentVoice(note:VoiceNote,pl:Boolean,retry:()->Unit,discard:()->Unit) {
    fun t(p:String,e:String)=if(pl)p else e
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Text(t("Nie wysłano nagrania ","Voice message not sent · ")+voiceTime(note.recording.ms)+". "+
            if(note.problem==UploadProblem.OFFLINE)t("Brak połączenia.","No connection.") else t("Spróbuj ponownie.","Try again."),
            Modifier.weight(1f),fontSize=13.sp,lineHeight=18.sp,color=MaterialTheme.colorScheme.error)
        TextButton(retry) { Text(t("Ponów","Retry")) }
        IconButton(discard,Modifier.semantics { contentDescription=t("Usuń nagranie","Discard recording") }) { Glyph("bin",18) }
    }
}

// One player for the whole chat, so starting a message stops the previous one.
internal class VoicePlayer(private val vm:AccountModel,private val app:Context,private val scope:CoroutineScope) {
    var current by mutableStateOf("")
        private set
    var playing by mutableStateOf(false)
        private set
    var loading by mutableStateOf(false)
        private set
    var position by mutableFloatStateOf(0f)
        private set
    // "waiting" means the sender was asked for the file.
    var problem by mutableStateOf("")
        private set
    private var player:MediaPlayer?=null
    private var job:Job?=null
    private var quiet:()->Unit={}

    fun toggle(h:String,meta:JSONObject,from:Float?=null) {
        val id=meta.value("id")
        if(id.isEmpty()) return
        val ready=player
        if(current==id && ready!=null) {
            if(from!=null) { ready.seekTo((from*ready.duration).toInt());position=from;if(!playing) play(ready) }
            else if(playing) pause() else play(ready)
            return
        }
        if(current==id && loading) return stop()
        stop()
        current=id;loading=true
        job=scope.launch {
            try {
                val bytes=fetch(h,meta)
                val next=MediaPlayer()
                player=next
                next.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                next.setDataSource(MemorySource(bytes))
                next.setOnCompletionListener { pause();position=0f;it.seekTo(0) }
                next.setOnErrorListener { _,_,_ -> stop();current=id;problem="broken";true }
                withContext(Dispatchers.IO) { next.prepare() }
                loading=false;problem=""
                if(from!=null) next.seekTo((from*next.duration).toInt())
                play(next)
            } catch(e:CancellationException) { throw e }
            catch(e:Exception) {
                stop()
                current=id
                problem=when { e is java.io.IOException -> "offline";e.message=="waiting" || e.message=="missing" -> "missing";else -> "broken" }
            }
        }
    }
    private suspend fun fetch(h:String,meta:JSONObject):ByteArray {
        var attempt=0
        while(true) {
            try { return vm.channel(h) { download(app,meta) } }
            catch(e:IllegalStateException) {
                if(e.message!="waiting" || attempt>=4) throw e
                problem="waiting"
                delay(5000L shl attempt++)
            }
        }
    }
    private fun play(ready:MediaPlayer) {
        quiet();quiet=app.audioFocus(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT) { pause() }
        ready.start();playing=true
        job=scope.launch { while(playing) { position=ready.currentPosition/ready.duration.coerceAtLeast(1).toFloat();delay(60) } }
    }
    fun pause() {
        if(playing) runCatching { player?.pause() }
        playing=false
        quiet();quiet={}
    }
    fun stop() {
        pause()
        job?.cancel();job=null
        player?.release();player=null
        current="";loading=false;position=0f;problem=""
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
                contentDescription=(if(active)t("Wstrzymaj wiadomość głosową","Pause voice message") else t("Odtwórz wiadomość głosową","Play voice message"))+meta.duration().let { if(it.isEmpty())"" else ", $it" }
            }) {
                Box(Modifier.size(38.dp).background(if(id.isEmpty())c.outline else c.primary,CircleShape),contentAlignment=Alignment.Center) {
                    if(mine && player.loading) CircularProgressIndicator(Modifier.size(20.dp),c.onPrimary,2.dp)
                    else Glyph(if(active)"pause" else "play",19,c.onPrimary,true)
                }
            }
            Wave(levels,c.primary,Modifier.weight(1f).height(32.dp).pointerInput(id) {
                detectTapGestures(onLongPress={options()}) { player.toggle(h,meta,(it.x/size.width).coerceIn(0f,1f)) }
            },c.outline.copy(alpha=.55f),progress)
            Text(if(mine && progress>0 && total>0)voiceTime((total*progress).toLong()) else meta.duration(),Modifier.widthIn(min=32.dp),
                fontSize=12.sp,maxLines=1,textAlign=TextAlign.End,color=c.onSurfaceVariant)
        }
        if(mine && player.problem.isNotEmpty()) Text(when(player.problem) {
            "waiting" -> t("Poproszono nadawcę o nagranie","Requested from the sender")
            "offline" -> t("Brak połączenia. Dotknij, aby ponowić.","No connection. Tap to retry.")
            "missing" -> t("Nadawca jest niedostępny. Dotknij, aby ponowić.","Sender unavailable. Tap to retry.")
            else -> t("Nie można odtworzyć nagrania.","This recording can’t be played.")
        },fontSize=12.sp,lineHeight=16.sp,color=if(player.problem=="waiting")c.onSurfaceVariant else c.error)
    }
}
