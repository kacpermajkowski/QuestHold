package app.questhold

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaRecorder
import android.os.SystemClock
import androidx.compose.runtime.*
import org.json.JSONObject
import java.io.File
import java.util.UUID
import kotlin.math.log10

internal const val WAVE_BARS=36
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
internal fun JSONObject.voiceDuration()=optLong("ms").let { if(it>0)voiceTime(it) else "" }
internal fun fileTitle(meta:JSONObject,pl:Boolean)=if(meta.isVoice()) "🎤 "+(if(pl)"Wiadomość głosowa" else "Voice message")+meta.voiceDuration().let { if(it.isEmpty())"" else " · $it" }
    else meta.value("name")

internal class Recording(val file:File,val ms:Long,val levels:String)

// A finished voice message. It keeps its audience and quoted message until it is sent.
internal class VoiceNote(val recording:Recording,val role:String,val reply:String) {
    var problem:UploadProblem?=null
    val meta get()=JSONObject().put("name","voice.m4a").put("mime","audio/mp4").describe()
    fun JSONObject.describe()=put("voice",true).put("ms",recording.ms).put("levels",recording.levels)
    fun described(file:JSONObject)=file.describe()
}

internal fun Context.voiceAudioFocus(gain:Int,lost:()->Unit):()->Unit {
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
            quiet=ctx.voiceAudioFocus(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE) { pause() }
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
