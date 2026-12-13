package app.questhold

import android.Manifest
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.media.MediaRecorder
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import javax.crypto.spec.SecretKeySpec

private fun Context.copyOfBlob(id:String)=File(noBackupFilesDir,"blob-"+UUID.fromString(id))
private fun Context.readSmall(uri:Uri):ByteArray {
    val result=ByteArrayOutputStream()
    contentResolver.openInputStream(uri)!!.use { input ->
        val buffer=ByteArray(32768)
        while(true){
            val n=input.read(buffer)
            if(n<0)break
            require(result.size()+n<=8*1024*1024)
            result.write(buffer,0,n)
        }
    }
    return result.toByteArray()
}
fun Channel.upload(ctx:Context,uri:Uri):JSONObject {
    val voice=uri.scheme=="file"
    val name=if(voice)"voice.m4a" else ctx.contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use {
        if(it.moveToFirst())it.getString(0) else null
    } ?: "file"
    val mime=if(voice)"audio/mp4" else ctx.contentResolver.getType(uri) ?: "application/octet-stream"
    val key=randomKey()
    val id=UUID.randomUUID().toString()
    val raw=ctx.readSmall(uri)
    require(raw.isNotEmpty())
    val encrypted=Box.seal(SecretKeySpec(key,"AES"),raw,"$h/$id")
    rpc("blob","put",JSONObject().put("id",id).put("cipher",encrypted.b64()))
    ctx.copyOfBlob(id).writeBytes(encrypted)
    return JSONObject().put("name",name.take(120)).put("mime",mime).put("id",id).put("key",key.b64())
}
fun Channel.download(ctx:Context,meta:JSONObject):ByteArray {
    val id=meta.getString("id")
    val file=ctx.copyOfBlob(id)
    val raw=if(file.exists()) file.readBytes() else {
        val response=rpc("blob","get",JSONObject().put("id",id))
        check(!response.isNull("cipher")) {if(response.optBoolean("missing"))"missing" else "waiting"}
        response.bytes("cipher")
    }
    val plain=Box.open(SecretKeySpec(meta.bytes("key"),"AES"),raw,"$h/$id")
    if(!file.exists()) file.writeBytes(raw)
    return plain
}
fun Channel.restoreFiles(ctx:Context) {
    for(id in rpc("blob","requests",JSONObject()).strings("ids").take(4)){
        val file=ctx.copyOfBlob(id)
        rpc("blob",if(file.exists())"restore" else "missing",JSONObject().put("id",id)
            .put("cipher",if(file.exists())file.readBytes().b64() else null))
    }
}

@Composable
fun AddFile(vm:AccountModel,h:String,pl:Boolean,voice:Boolean=false,audioOnly:Boolean=false,onFile:(JSONObject)->Unit) {
    val ctx=LocalContext.current
    val scope=rememberCoroutineScope()
    var menu by remember{mutableStateOf(false)}
    var sending by remember{mutableStateOf(false)}
    var recorder by remember{mutableStateOf<MediaRecorder?>(null)}
    val tmp=remember{File(ctx.cacheDir,"voice-"+UUID.randomUUID()+".m4a")}
    fun fail(){Toast.makeText(ctx,if(pl)"Błąd załącznika. Limit 8 MB." else "Attachment failed. Limit 8 MB.",Toast.LENGTH_LONG).show()}
    fun upload(uri:Uri){
        sending=true
        scope.launch {
            try {onFile(vm.channel(h){upload(ctx,uri)})}
            catch(e:CancellationException){throw e}
            catch(_:Exception){fail()}
            finally {sending=false;if(uri.scheme=="file")tmp.delete()}
        }
    }
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.GetContent()){uri->uri?.let{upload(it)}}
    val mic=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){granted->
        if(granted) {
            val r=MediaRecorder()
            try {
                r.setAudioSource(MediaRecorder.AudioSource.MIC)
                r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                r.setMaxFileSize(8000000L)
                r.setOutputFile(tmp.absolutePath)
                r.prepare();r.start();recorder=r
            } catch(_:Exception){r.release();fail()}
        }
    }
    DisposableEffect(Unit){onDispose{recorder?.release();tmp.delete()}}
    Box {
        if(sending) CircularProgressIndicator(Modifier.size(24.dp))
        else if(recorder!=null) TextButton(onClick={
            val r=recorder!!;recorder=null
            try{r.stop();upload(Uri.fromFile(tmp))}catch(_:Exception){fail()}finally{r.release()}
        }) {Text("■",color=MaterialTheme.colorScheme.error)}
        else IconButton(onClick={if(voice)menu=true else picker.launch(if(audioOnly)"audio/*" else "*/*")}) {
            Icon(Icons.Default.Add,if(pl)"Załącz plik" else "Attach file")
        }
        DropdownMenu(expanded=menu,onDismissRequest={menu=false}){
            DropdownMenuItem(text={Text(if(pl)"Zdjęcie, film lub plik" else "Photo, video or file")},onClick={menu=false;picker.launch("*/*")})
            DropdownMenuItem(text={Text(if(pl)"Nagraj głos" else "Record voice")},onClick={menu=false;mic.launch(Manifest.permission.RECORD_AUDIO)})
        }
    }
}
@Composable
fun OpenFile(vm:AccountModel,h:String,pl:Boolean,meta:JSONObject) {
    val ctx=LocalContext.current
    val scope=rememberCoroutineScope()
    var status by remember(meta.value("id")){mutableStateOf("")}
    var image by remember(meta.value("id")){mutableStateOf<android.graphics.Bitmap?>(null)}
    val mime=meta.getString("mime")
    val save=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(mime)){uri->
        if(uri!=null) scope.launch {
            try {vm.channel(h){ctx.contentResolver.openOutputStream(uri)!!.use{it.write(download(ctx,meta))}}}
            catch(_:Exception){status=if(pl)"Błąd zapisu" else "Save failed"}
        }
    }
    image?.let{Image(it.asImageBitmap(),null,Modifier.heightIn(max=190.dp))}
    TextButton(onClick={
        scope.launch {
            status="…"
            try {
                val raw=vm.channel(h){download(ctx,meta)}
                status=""
                if(mime.startsWith("image/") && image==null && mime!="image/gif"){
                    image=withContext(Dispatchers.IO){
                        val opts=BitmapFactory.Options().apply {inJustDecodeBounds=true}
                        BitmapFactory.decodeByteArray(raw,0,raw.size,opts)
                        opts.inSampleSize=(maxOf(opts.outWidth,opts.outHeight)/640).coerceAtLeast(1)
                        opts.inJustDecodeBounds=false
                        BitmapFactory.decodeByteArray(raw,0,raw.size,opts)
                    }
                    if(image!=null)return@launch
                }
                val dir=File(ctx.cacheDir,"open").apply{mkdirs()}
                val f=File(dir,UUID.randomUUID().toString())
                withContext(Dispatchers.IO){f.writeBytes(raw)}
                val uri=FileProvider.getUriForFile(ctx,"app.questhold.files",f)
                try {ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri,mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))}
                catch(_:android.content.ActivityNotFoundException){save.launch(meta.getString("name"))}
            } catch(e:Exception) {
                status=when(e.message){
                    "waiting" -> if(pl)"Oczekiwanie na nadawcę" else "Waiting for sender"
                    "missing" -> if(pl)"Brak kopii u nadawcy" else "No sender copy"
                    else -> if(pl)"Błąd pliku" else "File error"
                }
            }
        }
    }) {Text("📎 "+meta.value("name")+" "+status,maxLines=2,overflow=TextOverflow.Ellipsis)}
}
