package app.questhold

import android.Manifest
import android.annotation.TargetApi
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.*
import android.speech.RecognitionListener
import android.speech.RecognitionService
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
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
    // Finished words of the current recording, in case the service repeats them.
    private val finished=mutableListOf<String>()
    fun untouched(current:String)=current==shown
    // `whole` marks a result that may cover the entire recording, not only what was said since the last final words.
    fun hear(current:String,phrase:String,final:Boolean,whole:Boolean=false):String {
        if(current!=shown) { base=current;skipped=heard }
        val words=fresh(phrase.trim().split(Regex("\\s+")).filter { it.isNotEmpty() },whole)
        heard=maxOf(skipped,words.size)
        shown=join(base,words.drop(skipped).joinToString(" ")).limitText(MESSAGE_LIMIT)
        if(final) { finished+=words;base=shown;heard=0;skipped=0 }
        return shown
    }
    // The recording is over. Words that never got a final version stay as they are.
    fun end(current:String) { base=current;shown=current;heard=0;skipped=0;finished.clear() }
    // Drops what is already in the text. In an ordinary phrase only a long match counts,
    // because people do repeat a word or two.
    private fun fresh(words:List<String>,whole:Boolean):List<String> {
        if(finished.isEmpty()) return words
        val before=finished.map(::plain)
        val now=words.map(::plain)
        return when {
            (whole || before.size>=4) && now.take(before.size)==before -> words.drop(before.size)
            whole && heard==0 && before.takeLast(now.size)==now -> emptyList()
            else -> words
        }
    }
    private fun plain(word:String)=word.lowercase().filter { it.isLetterOrDigit() }.ifEmpty { word }
    private fun join(before:String,words:String):String {
        if(words.isEmpty()) return before
        val start=before.isBlank() || before.trimEnd().last() in ".!?…" || before.last()=='\n'
        return before+(if(before.isEmpty() || before.last().isWhitespace())"" else " ")+if(start)words.replaceFirstChar { it.titlecase() } else words
    }
}

// The same language in the best region on offer, so "en-PL" finds "en-US".
internal fun matchLanguage(wanted:String,offered:List<String>):String? {
    fun plain(tag:String)=tag.replace('_','-').lowercase()
    val same=offered.filter { plain(it).substringBefore('-')==plain(wanted).substringBefore('-') }
    return same.find { plain(it)==plain(wanted) } ?: same.find { plain(it)=="en-us" } ?: same.firstOrNull()
}

internal enum class DictationProblem { MISSING, LANGUAGE, OFFLINE, FAILED }

// What the phone itself can recognize, asked once and remembered while the app runs.
private object LocalSpeech {
    private const val KEEP=10_000L
    // The installed variant of a language, empty when it cannot be used, absent when not known.
    private val installed=mutableMapOf<String,String>()
    private val requested=mutableSetOf<String>()
    fun offered(ctx:Context)=Build.VERSION.SDK_INT>=31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(ctx)
    operator fun get(language:String)=installed[language]
    fun failed(language:String) { installed[language]="" }

    // With `download`, a missing language is fetched for next time. The phone may ask the person about it.
    fun check(ctx:Context,language:String,download:Boolean=false,done:()->Unit={}) {
        if(Build.VERSION.SDK_INT>=33 && offered(ctx)) ask(ctx,language,download,done) else done()
    }
    @TargetApi(33)
    private fun ask(ctx:Context,language:String,download:Boolean,done:()->Unit) {
        val engine=SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx)
        // It stays connected for a moment, so a download can begin. It never opens the microphone.
        Handler(Looper.getMainLooper()).postDelayed({ engine.destroy() },KEEP)
        engine.checkRecognitionSupport(speechRequest(language),ctx.mainExecutor,object:RecognitionSupportCallback {
            override fun onSupportResult(support:RecognitionSupport) {
                val ready=matchLanguage(language,support.installedOnDeviceLanguages)
                installed[language]=ready.orEmpty()
                val missing=matchLanguage(language,support.supportedOnDeviceLanguages)
                if(download && ready==null && missing!=null && matchLanguage(language,support.pendingOnDeviceLanguages)==null && requested.add(missing))
                    engine.triggerModelDownload(speechRequest(missing))
                done()
            }
            // The service does not tell. Dictation then simply tries it.
            override fun onError(error:Int)=done()
        })
    }
}

private fun speechRequest(language:String)=Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
    .putExtra(RecognizerIntent.EXTRA_LANGUAGE,language)

// Google's services, best first: the Google app, then Speech Recognition & Synthesis.
private fun googleSpeech(ctx:Context):List<ComponentName> {
    val services=ctx.packageManager.queryIntentServices(Intent(RecognitionService.SERVICE_INTERFACE),0).mapNotNull { it.serviceInfo }
    return listOf("com.google.android.googlequicksearchbox","com.google.android.tts").mapNotNull { name ->
        services.find { it.packageName==name && it.exported }?.let { ComponentName(it.packageName,it.name) }
    }
}

// Listens until stopped or until a long silence.
internal class Dictation {
    var active by mutableStateOf(false)
        private set
    var level by mutableFloatStateOf(0f)
        private set
    // True when a speech service hears the audio instead of the on-device recognizer.
    var service by mutableStateOf(false)
        private set
    var problem by mutableStateOf<DictationProblem?>(null)
    private val main=Handler(Looper.getMainLooper())
    private var recognizer:SpeechRecognizer?=null
    private var turn=0
    private var afterwards:(()->Unit)?=null

    private fun language(pl:Boolean)=if(pl)"pl-PL" else Locale.getDefault().takeIf { it.language=="en" && it.country.length==2 }?.let { "en-${it.country}" } ?: "en-US"

    // Asks early what the phone can do, so that dictation starts at once.
    fun prepare(ctx:Context,pl:Boolean) {
        if(LocalSpeech[language(pl)].isNullOrEmpty() && ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED)
            LocalSpeech.check(ctx.applicationContext,language(pl))
    }

    // `names` help the on-device recognizer. They are never given to a service.
    fun start(ctx:Context,pl:Boolean,names:List<String>,read:()->String,write:(String)->Unit) {
        release()
        problem=null
        val app=ctx.applicationContext
        val language=language(pl)
        val mine=++turn
        var begun=false
        fun begin() {
            if(begun || !active || mine!=turn) return
            begun=true
            val known=LocalSpeech[language]
            val local=LocalSpeech.offered(app)
            val engines=buildList {
                if(local && known!="") add(Engine(true,null,known ?: language))
                googleSpeech(app).forEach { add(Engine(false,it,language)) }
                if(SpeechRecognizer.isRecognitionAvailable(app)) add(Engine(false,null,language))
            }
            afterwards={ if(LocalSpeech[language].isNullOrEmpty()) LocalSpeech.check(app,language,true) }
            if(engines.isEmpty()) {
                release()
                problem=if(local)DictationProblem.LANGUAGE else DictationProblem.MISSING
            } else Run(app,language,engines,names,DictationText(read()),read,write).open()
        }
        active=true;service=false
        if(LocalSpeech[language]!=null) begin() else {
            main.postDelayed({ begin() },CHECK_WAIT)
            LocalSpeech.check(app,language) { begin() }
        }
    }

    private class Engine(val local:Boolean,val component:ComponentName?,val language:String)

    // One dictation. It moves on to the next engine when one cannot be used.
    private inner class Run(val ctx:Context,val language:String,val engines:List<Engine>,val names:List<String>,val text:DictationText,
        val read:()->String,val write:(String)->Unit) {
        private var at=0
        // One recording across pauses. A service that ignores this ends after each pause and is started again.
        private var segmented=Build.VERSION.SDK_INT>=33
        private var found=false
        private var silent=0
        private var retries=0
        private var spoke=SystemClock.elapsedRealtime()
        private var trouble=DictationProblem.FAILED

        fun open() {
            val use=engines[at]
            service=!use.local
            val engine=when {
                use.local && Build.VERSION.SDK_INT>=31 -> SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx)
                use.component!=null -> SpeechRecognizer.createSpeechRecognizer(ctx,use.component)
                else -> SpeechRecognizer.createSpeechRecognizer(ctx)
            }
            recognizer=engine
            engine.setRecognitionListener(Listener(engine,use))
            engine.startListening(request(use))
        }
        private fun reopen(engine:SpeechRecognizer) { engine.destroy();open() }

        private fun request(use:Engine):Intent {
            val request=speechRequest(use.language).putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS,true)
            if(Build.VERSION.SDK_INT>=33) {
                request.putExtra(RecognizerIntent.EXTRA_ENABLE_FORMATTING,RecognizerIntent.FORMATTING_OPTIMIZE_LATENCY)
                    .putExtra(RecognizerIntent.EXTRA_HIDE_PARTIAL_TRAILING_PUNCTUATION,true)
                if(segmented) request.putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION,RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS)
                    .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS,SEGMENT_SILENCE)
                if(use.local && names.isNotEmpty()) request.putStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS,ArrayList(names))
            }
            return request
        }

        private inner class Listener(val engine:SpeechRecognizer,val use:Engine):RecognitionListener {
            private var segments=false
            private fun again(wait:Long=0) {
                segments=false
                main.postDelayed({ if(active && recognizer===engine) engine.startListening(request(use)) },wait)
            }
            // A long silence ends dictation, so the microphone is not left on.
            private fun goOn() { if(++silent>8 || SystemClock.elapsedRealtime()-spoke>QUIET) release() else again() }
            private fun heard(results:Bundle?,final:Boolean,whole:Boolean=false) {
                if(recognizer!==engine) return
                val phrase=results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()+
                    if(final)"" else results?.getStringArrayList("android.speech.extra.UNSTABLE_TEXT")?.firstOrNull().orEmpty()
                if(phrase.isBlank()) return
                found=true;silent=0;retries=0;spoke=SystemClock.elapsedRealtime()
                // The last words may arrive after stopping. They must not disturb what the person did since.
                if(active || text.untouched(read())) write(text.hear(read(),phrase,final,whole))
                if(read().length>=MESSAGE_LIMIT) release()
            }
            private fun ended() {
                if(recognizer!==engine) return
                level=0f
                if(!active) { release();return }
                text.end(read())
                goOn()
            }
            override fun onReadyForSpeech(params:Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rms:Float) { if(active && recognizer===engine) level=((rms+2)/12).coerceIn(0f,1f) }
            override fun onBufferReceived(buffer:ByteArray?) {}
            override fun onEndOfSpeech() { level=0f }
            override fun onEvent(type:Int,params:Bundle?) {}
            override fun onPartialResults(results:Bundle?)=heard(results,false)
            override fun onSegmentResults(results:Bundle) { segments=true;heard(results,true) }
            override fun onEndOfSegmentedSession()=ended()
            override fun onResults(results:Bundle?) {
                if(recognizer!==engine) return
                heard(results,true,segments)
                if(active && !segments) segmented=false
                ended()
            }
            override fun onError(error:Int) {
                if(recognizer!==engine) return
                level=0f
                if(!active) { release();return }
                text.end(read())
                val now=when(error) {
                    SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> DictationProblem.LANGUAGE
                    SpeechRecognizer.ERROR_NETWORK,SpeechRecognizer.ERROR_NETWORK_TIMEOUT,SpeechRecognizer.ERROR_SERVER -> DictationProblem.OFFLINE
                    else -> DictationProblem.FAILED
                }
                if(now!=DictationProblem.FAILED) trouble=now
                when {
                    error==SpeechRecognizer.ERROR_NO_MATCH || error==SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> goOn()
                    (error==SpeechRecognizer.ERROR_RECOGNIZER_BUSY || error==SpeechRecognizer.ERROR_TOO_MANY_REQUESTS) && ++retries<4 -> again(300)
                    error==SpeechRecognizer.ERROR_SERVER_DISCONNECTED && ++retries<4 -> reopen(engine)
                    // Perhaps this service refuses a request it does not know.
                    segmented && !found && now==DictationProblem.FAILED -> { segmented=false;reopen(engine) }
                    !found && at<engines.lastIndex -> {
                        // Usually this language is missing on the device.
                        if(use.local && LocalSpeech[language]==null) LocalSpeech.failed(language)
                        at++;retries=0
                        segmented=Build.VERSION.SDK_INT>=33
                        reopen(engine)
                    }
                    else -> { release();problem=if(found)now else trouble }
                }
            }
        }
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
        // Only now, because a download may open a question on the screen.
        afterwards?.let { afterwards=null;it() }
    }
    private companion object {
        const val CHECK_WAIT=600L
        const val SEGMENT_SILENCE=10_000
        const val QUIET=15_000L
    }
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
