package app.questhold

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import org.json.JSONObject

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
        quiet();quiet=app.voiceAudioFocus(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT) { pause() }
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
