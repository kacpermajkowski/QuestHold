package app.questhold

import android.content.Context
import android.content.Intent
import android.os.*
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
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
import java.util.Locale

internal const val MESSAGE_LIMIT=4000

// Puts recognized words after the text already in the field. A phrase is rewritten while the person speaks.
// Words they already saw and then edited are not added again.
internal class DictationText(draft:String) {
    private var base=draft
    private var shown=draft
    private var heard=0
    private var skipped=0
    fun untouched(current:String)=current==shown
    fun hear(current:String,phrase:String,final:Boolean):String {
        if(current!=shown) { base=current;skipped=heard }
        val words=phrase.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        heard=maxOf(skipped,words.size)
        shown=join(base,words.drop(skipped).joinToString(" ")).take(MESSAGE_LIMIT)
        if(final) { base=shown;heard=0;skipped=0 }
        return shown
    }
    private fun join(before:String,words:String):String {
        if(words.isEmpty()) return before
        val start=before.isBlank() || before.trimEnd().last() in ".!?…" || before.last()=='\n'
        return before+(if(before.isEmpty() || before.last().isWhitespace())"" else " ")+if(start)words.replaceFirstChar { it.titlecase() } else words
    }
}

internal enum class DictationProblem { MISSING, LANGUAGE, OFFLINE, FAILED }

// Listens until stopped. The recognizer ends after each pause in speech, so it is started again.
internal class Dictation {
    var active by mutableStateOf(false)
        private set
    var level by mutableFloatStateOf(0f)
        private set
    // True when the phone's speech service hears the audio instead of the on-device recognizer.
    var service by mutableStateOf(false)
        private set
    var problem by mutableStateOf<DictationProblem?>(null)
    private val main=Handler(Looper.getMainLooper())
    private var recognizer:SpeechRecognizer?=null
    private var silent=0
    private var busy=0

    fun start(ctx:Context,pl:Boolean,read:()->String,write:(String)->Unit) {
        release()
        problem=null
        val language=if(pl)"pl-PL" else Locale.getDefault().takeIf { it.language=="en" }?.toLanguageTag() ?: "en-US"
        val local=Build.VERSION.SDK_INT>=31 && language !in unsupported && SpeechRecognizer.isOnDeviceRecognitionAvailable(ctx)
        if(!local && !SpeechRecognizer.isRecognitionAvailable(ctx)) { problem=DictationProblem.MISSING;return }
        active=true;silent=0;busy=0
        listen(ctx.applicationContext,language,local,DictationText(read()),read,write)
    }

    private fun listen(ctx:Context,language:String,local:Boolean,text:DictationText,read:()->String,write:(String)->Unit) {
        service=!local
        val engine=if(local && Build.VERSION.SDK_INT>=31) SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx) else SpeechRecognizer.createSpeechRecognizer(ctx)
        recognizer=engine
        val request=Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE,language).putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS,true)
        if(Build.VERSION.SDK_INT>=33) request.putExtra(RecognizerIntent.EXTRA_ENABLE_FORMATTING,RecognizerIntent.FORMATTING_OPTIMIZE_LATENCY)
        var found=false
        fun again(wait:Long=0) { main.postDelayed({ if(active && recognizer===engine) engine.startListening(request) },wait) }
        fun heard(results:Bundle?,final:Boolean) {
            if(recognizer!==engine) return
            val phrase=results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()+
                if(final)"" else results?.getStringArrayList("android.speech.extra.UNSTABLE_TEXT")?.firstOrNull().orEmpty()
            if(phrase.isBlank()) return
            found=true;silent=0
            // The last words may arrive after stopping. They must not disturb what the person did since.
            if(active || text.untouched(read())) write(text.hear(read(),phrase,final))
            if(read().length>=MESSAGE_LIMIT) release()
        }
        engine.setRecognitionListener(object:RecognitionListener {
            override fun onReadyForSpeech(params:Bundle?) { busy=0 }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rms:Float) { level=((rms+2)/12).coerceIn(0f,1f) }
            override fun onBufferReceived(buffer:ByteArray?) {}
            override fun onEndOfSpeech() { level=0f }
            override fun onEvent(type:Int,params:Bundle?) {}
            override fun onPartialResults(results:Bundle?)=heard(results,false)
            override fun onResults(results:Bundle?) {
                heard(results,true)
                if(active) again() else if(recognizer===engine) release()
            }
            override fun onError(error:Int) {
                if(recognizer!==engine) return
                level=0f
                val nothing=error==SpeechRecognizer.ERROR_NO_MATCH || error==SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                when {
                    !active -> release()
                    // A long silence ends dictation, so the microphone is not left on.
                    nothing -> if(++silent<4) again() else release()
                    error==SpeechRecognizer.ERROR_RECOGNIZER_BUSY && ++busy<4 -> again(300)
                    local && !found && SpeechRecognizer.isRecognitionAvailable(ctx) -> {
                        // Usually this language is missing on the device.
                        unsupported.add(language)
                        engine.destroy()
                        listen(ctx,language,false,text,read,write)
                    }
                    else -> {
                        release()
                        problem=when(error) {
                            SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> DictationProblem.LANGUAGE
                            SpeechRecognizer.ERROR_NETWORK,SpeechRecognizer.ERROR_NETWORK_TIMEOUT,SpeechRecognizer.ERROR_SERVER -> DictationProblem.OFFLINE
                            else -> DictationProblem.FAILED
                        }
                    }
                }
            }
        })
        engine.startListening(request)
    }

    fun stop() {
        if(!active) return
        active=false;level=0f
        val engine=recognizer ?: return
        engine.stopListening()
        main.postDelayed({ if(!active && recognizer===engine) release() },2000)
    }
    fun release() {
        active=false;level=0f
        recognizer?.destroy();recognizer=null
    }
    private companion object { val unsupported=mutableSetOf<String>() }
}

// The ring follows the voice, so it is clear that the phone is listening.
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
