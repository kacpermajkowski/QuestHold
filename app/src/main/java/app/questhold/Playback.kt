package app.questhold

import android.media.AudioAttributes
import android.media.MediaDataSource
import android.media.MediaPlayer
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.delay

internal fun readMedia(bytes:ByteArray,position:Long,target:ByteArray,offset:Int,size:Int):Int {
    if(size==0) return 0
    if(position<0 || position>=bytes.size) return -1
    val start=position.toInt()
    val count=minOf(size,bytes.size-start)
    bytes.copyInto(target,offset,start,start+count)
    return count
}

internal class MemorySource(private val bytes:ByteArray):MediaDataSource() {
    override fun getSize()=bytes.size.toLong()
    override fun close()=Unit
    override fun readAt(position:Long,buffer:ByteArray,offset:Int,size:Int)=
        readMedia(bytes,position,buffer,offset,size)
}

private fun clockText(ms:Int)="${ms/60000}:${(ms/1000%60).toString().padStart(2,'0')}"

@Composable
internal fun Playback(bytes:ByteArray,name:String,video:Boolean,pl:Boolean,save:()->Unit,close:()->Unit) {
    val lifecycle=(LocalContext.current as MainActivity).lifecycle
    val player=remember(bytes){ MediaPlayer() }
    var ready by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf(false) }
    var position by remember { mutableIntStateOf(0) }
    var duration by remember { mutableIntStateOf(0) }
    var aspect by remember { mutableFloatStateOf(16f/9) }
    var seeking by remember { mutableStateOf(false) }
    fun pause() {
        if(playing && ready) player.pause()
        playing=false
    }
    DisposableEffect(player) {
        val observer=LifecycleEventObserver { _,event -> if(event==Lifecycle.Event.ON_PAUSE) pause() }
        lifecycle.addObserver(observer)
        player.setOnErrorListener { _,_,_ -> failed=true; ready=false; playing=false; true }
        player.setOnVideoSizeChangedListener { _,w,h -> if(w>0 && h>0) aspect=w.toFloat()/h }
        player.setOnCompletionListener { playing=false; position=duration }
        player.setOnPreparedListener {
            duration=it.duration.coerceAtLeast(0)
            ready=true
            if(lifecycle.currentState==Lifecycle.State.RESUMED) { it.start(); playing=true }
        }
        try {
            player.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
            player.setDataSource(MemorySource(bytes))
            player.prepareAsync()
        } catch(_:Exception) { failed=true }
        onDispose {
            lifecycle.removeObserver(observer)
            player.release()
        }
    }
    LaunchedEffect(playing) {
        while(playing) {
            if(!seeking) position=player.currentPosition.coerceIn(0,duration)
            delay(300)
        }
    }
    AlertDialog(onDismissRequest=close,title={Text(name,maxLines=2)},text={
        Column {
            if(failed) Text(if(pl)"Nie można odtworzyć pliku" else "Unable to play this file")
            else {
                if(video) AndroidView(factory={ ctx ->
                    SurfaceView(ctx).apply {
                        holder.addCallback(object:SurfaceHolder.Callback {
                            override fun surfaceCreated(holder:SurfaceHolder) { player.setDisplay(holder) }
                            override fun surfaceChanged(holder:SurfaceHolder,format:Int,width:Int,height:Int)=Unit
                            override fun surfaceDestroyed(holder:SurfaceHolder) { runCatching { player.setDisplay(null) } }
                        })
                    }
                },modifier=Modifier.heightIn(max=320.dp).fillMaxWidth().aspectRatio(aspect))
                if(!ready) LinearProgressIndicator(Modifier.fillMaxWidth())
                else {
                    Slider(value=position.toFloat(),valueRange=0f..duration.coerceAtLeast(1).toFloat(),
                        onValueChange={seeking=true;position=it.toInt()},
                        onValueChangeFinished={player.seekTo(position);seeking=false})
                    Text(clockText(position)+" / "+clockText(duration))
                    TextButton(onClick={
                        if(playing) pause() else {
                            if(position>=duration) { player.seekTo(0);position=0 }
                            player.start();playing=true
                        }
                    }) { Text(if(playing) (if(pl)"Pauza" else "Pause") else (if(pl)"Odtwórz" else "Play")) }
                }
            }
        }
    },confirmButton={TextButton(onClick=close){Text(if(pl)"Zamknij" else "Close")}},
        dismissButton={TextButton(onClick={pause();save()}){Text(if(pl)"Zapisz" else "Save")}})
}
