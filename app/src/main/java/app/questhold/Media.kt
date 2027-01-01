package app.questhold

import android.content.Context
import android.content.Intent
import androidx.compose.ui.text.LinkAnnotation
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.withLink
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import javax.crypto.spec.SecretKeySpec

internal fun linkedText(text:String)=buildAnnotatedString {
    val matcher=android.util.Patterns.WEB_URL.matcher(text)
    var start=0
    while(matcher.find()) {
        val link=matcher.group()
        if(!link.startsWith("https://",true) && !link.startsWith("http://",true)) continue
        append(text.substring(start,matcher.start()))
        withLink(LinkAnnotation.Url(link)) { append(link) }
        start=matcher.end()
    }
    append(text.substring(start))
}

private var blobCache:BlobCache?=null
internal fun Context.blobs():BlobCache=synchronized(BlobCache::class.java) {
    blobCache ?: BlobCache(applicationContext.noBackupFilesDir).also { blobCache=it }
}

internal fun Context.removeSharedCopy(file:File) {
    val uri=FileProvider.getUriForFile(this,"app.questhold.files",file)
    revokeUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION)
    file.delete()
}

internal fun Context.clearFilePreviews() {
    cacheDir.resolve("open").listFiles()?.filter { it.isFile }?.forEach { removeSharedCopy(it) }
}
private fun Context.readSmall(uri:Uri):ByteArray {
    val result=ByteArrayOutputStream()
    (contentResolver.openInputStream(uri) ?: throw UnreadableFile()).use { input ->
        val buffer=ByteArray(32768)
        while(true){
            val n=input.read(buffer)
            if(n<0)break
            if(result.size()+n>8*1024*1024) throw FileTooLarge()
            result.write(buffer,0,n)
        }
    }
    return result.toByteArray()
}
fun Channel.upload(ctx:Context,uri:Uri,still:Boolean=false):JSONObject {
    // A GIF keeps its original file, otherwise it would stop moving.
    val photo=still && ctx.contentResolver.getType(uri)!="image/gif"
    val voice=uri.scheme=="file"
    val name=if(photo)"photo.jpg" else if(voice)"voice.m4a" else ctx.contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use {
        if(it.moveToFirst())it.getString(0) else null
    } ?: "file"
    val mime=if(photo)"image/jpeg" else if(voice)"audio/mp4" else ctx.contentResolver.getType(uri) ?: "application/octet-stream"
    val key=randomKey()
    val id=UUID.randomUUID().toString()
    val raw=try { if(photo)ctx.photoJpeg(uri) else ctx.readSmall(uri) }
        catch(e:FileTooLarge) { throw e }
        catch(e:Exception) { throw UnreadableFile(e) }
    if(raw.isEmpty()) throw UnreadableFile()
    val encrypted=Box.seal(SecretKeySpec(key,"AES"),raw,"$h/$id")
    rpc("blob","put",JSONObject().put("id",id).put("cipher",encrypted.b64()))
    ctx.blobs().write(h,id,encrypted)
    return JSONObject().put("name",name.limitText(120)).put("mime",mime).put("id",id).put("key",key.b64())
}
fun Channel.download(ctx:Context,meta:JSONObject):ByteArray {
    val id=meta.getString("id")
    val saved=ctx.blobs().read(h,id)
    val raw=saved ?: run {
        val response=rpc("blob","get",JSONObject().put("id",id))
        check(!response.isNull("cipher")) {if(response.optBoolean("missing"))"missing" else "waiting"}
        response.bytes("cipher")
    }
    val plain=Box.open(SecretKeySpec(meta.bytes("key"),"AES"),raw,"$h/$id")
    if(saved==null) ctx.blobs().write(h,id,raw)
    return plain
}
fun Channel.restoreFiles(ctx:Context) {
    for(id in rpc("blob","requests",JSONObject()).strings("ids").take(4)){
        val copy=ctx.blobs().read(h,id)
        rpc("blob",if(copy!=null)"restore" else "missing",JSONObject().put("id",id).put("cipher",copy?.b64()))
    }
}
internal fun Channel.sweepFiles(cache:BlobCache)=cache.sweep(h) { ids ->
    val answer=rpc("files","check",JSONObject().put("ids",org.json.JSONArray(ids)))
    // Both arrays are mandatory. A broken response cannot authorize removal of local uploads.
    answer.getJSONArray("visible")
    answer.getJSONArray("recover")
    answer.strings("visible") to answer.strings("recover")
}

@Composable
internal fun AddFile(vm:AccountModel,h:String,pl:Boolean,slot:UploadSlot,onFile:(JSONObject)->Unit) {
    fun t(p:String,e:String)=if(pl)p else e
    var menu by remember{mutableStateOf(false)}
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.GetContent()){uri->uri?.let{vm.upload(h,slot,it,false,onFile)}}
    val photoPicker=rememberLauncherForActivityResult(ActivityResultContracts.GetContent()){uri->uri?.let{vm.upload(h,slot,it,true,onFile)}}
    if(slot.busy) CircularProgressIndicator(Modifier.padding(12.dp).size(24.dp)
        .semantics { contentDescription=t("Wysyłanie pliku","Uploading file") })
    else RoundIcon("plus",t("Załącz plik","Attach file")){menu=true}
    if(menu) Sheet({menu=false}) {
        val stacked=largeText()
        @Composable fun tiles(size:Modifier) {
            AttachTile("photo",t("Zdjęcie","Photo"),personColors[1],stacked,size){menu=false;photoPicker.launch("image/*")}
            AttachTile("video",t("Wideo","Video"),personColors[2],stacked,size){menu=false;picker.launch("video/*")}
            AttachTile("file",t("Plik","File"),personColors[3],stacked,size){menu=false;picker.launch("*/*")}
        }
        if(stacked) Column(verticalArrangement=Arrangement.spacedBy(8.dp)) { tiles(Modifier.fillMaxWidth()) }
        else Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) { tiles(Modifier.weight(1f)) }
        Note(t("Wideo i pliki do 8 MB","Videos and files up to 8 MB"),Modifier.fillMaxWidth(),align=TextAlign.Center)
    }
}

// One kind of attachment, large enough to hit without looking. With large text it is a row.
@Composable
private fun AttachTile(symbol:String,label:String,color:Color,stacked:Boolean,modifier:Modifier,click:()->Unit) {
    val tile=modifier.clip(cardShape).background(MaterialTheme.colorScheme.raised).clickable(role=Role.Button,onClick=click)
    @Composable fun mark(size:Int)=Disc(size,color){Glyph(symbol,size/2,darkInk,true)}
    if(stacked) Row(tile.padding(12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(16.dp)) {
        mark(52)
        RowName(label,lines=1)
    } else Column(tile.padding(vertical=18.dp,horizontal=6.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(10.dp)) {
        mark(64)
        RowName(label,lines=1)
    }
}

@Composable
fun OpenFile(vm:AccountModel,h:String,pl:Boolean,meta:JSONObject) {
    key(h,meta.value("id")) { Attachment(vm,h,pl,meta) }
}

@Composable
private fun Attachment(vm:AccountModel,h:String,pl:Boolean,meta:JSONObject) {
    val ctx=LocalContext.current
    val scope=rememberCoroutineScope()
    var status by remember(meta.value("id")){mutableStateOf("")}
    var image by remember(meta.value("id")){mutableStateOf<android.graphics.drawable.Drawable?>(null)}
    val mime=meta.getString("mime")
    val lifecycle=(ctx as MainActivity).lifecycle
    var playback by remember(h,meta.value("id")){mutableStateOf<ByteArray?>(null)}
    var fetching by remember(h,meta.value("id")){mutableStateOf(false)}
    var waiting by remember(h,meta.value("id")){mutableStateOf(false)}
    var saving by remember { mutableStateOf(false) }
    var export by remember { mutableStateOf(false) }
    val save=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(mime)){uri->
        if(uri!=null) scope.launch {
            saving=true
            try {
                val bytes=vm.channel(h){download(ctx,meta)}
                withContext(Dispatchers.IO) { ctx.contentResolver.openOutputStream(uri,"wt")!!.use{it.write(bytes)} }
                Toast.makeText(ctx,if(pl)"Zapisano plik" else "File saved",Toast.LENGTH_SHORT).show()
            }
            catch(e:CancellationException){throw e}
            catch(_:Exception){status=if(pl)"Błąd zapisu" else "Save failed"}
            finally {saving=false}
        }
    }
    playback?.let { bytes ->
        Playback(bytes,meta.value("name"),mime.startsWith("video/"),pl,
            save={save.launch(meta.value("name"))},close={playback=null})
    }
    image?.let { preview ->
        ImagePreview(preview,meta.value("name"),pl,save={save.launch(meta.value("name"))},close={image=null})
    }
    LaunchedEffect(fetching,h,meta.value("id")) {
        if(fetching) {
            status="…"
            try {
                var attempt=0
                suspend fun fetch():ByteArray {
                    while(true) {
                        try { return vm.channel(h){download(ctx,meta)} }
                        catch(e:IllegalStateException) {
                            if(e.message!="waiting" || attempt>=4) throw e
                            waiting=true
                            status=if(pl)"Poproszono nadawcę o plik" else "Requested from the sender"
                            delay(5000L shl attempt++)
                            if(lifecycle.currentState!=Lifecycle.State.RESUMED) throw e
                        }
                    }
                }
                val raw=fetch()
                status=""
                if(waiting && (export || !mime.startsWith("image/"))) {
                    status=if(export) (if(pl)"Gotowe do zapisu" else "Ready to save")
                        else if(pl)"Gotowe do otwarcia" else "Ready to open"
                    return@LaunchedEffect
                }
                if(export) {
                    save.launch(meta.value("name"))
                    return@LaunchedEffect
                }
                if(mime.startsWith("audio/") || mime.startsWith("video/")) {
                    playback=raw
                    return@LaunchedEffect
                }
                if(mime.startsWith("image/") && image==null){
                    image=withContext(Dispatchers.IO){
                        val source=android.graphics.ImageDecoder.createSource(java.nio.ByteBuffer.wrap(raw))
                        try {
                            android.graphics.ImageDecoder.decodeDrawable(source) { decoder,info,_ ->
                                val largest=maxOf(info.size.width,info.size.height)
                                decoder.setTargetSampleSize(1+(largest-1)/1920)
                            }
                        } catch(_:java.io.IOException) { null }
                    }
                    if(image!=null)return@LaunchedEffect
                }
                if(waiting) {
                    status=if(pl)"Gotowe do otwarcia" else "Ready to open"
                    return@LaunchedEffect
                }
                val dir=File(ctx.cacheDir,"open").apply{mkdirs()}
                val f=File(dir,UUID.randomUUID().toString())
                withContext(Dispatchers.IO){f.writeBytes(raw)}
                val uri=FileProvider.getUriForFile(ctx,"app.questhold.files",f)
                try {ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri,mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))}
                catch(_:android.content.ActivityNotFoundException){save.launch(meta.getString("name"))}
            } catch(e:CancellationException) { throw e }
            catch(e:Exception) {
                status=when(e.message){
                    "waiting" -> if(pl)"Nadawca jest niedostępny · Sprawdź ponownie" else "Sender unavailable · Check again"
                    "missing" -> if(pl)"Nadawca nie ma już kopii · Poproś ponownie" else "The sender has no copy · Ask again"
                    else -> if(e is java.io.IOException) (if(pl)"Brak połączenia · Ponów" else "No connection · Retry")
                        else if(pl)"Nie można otworzyć pliku · Ponów" else "Could not open the file · Retry"
                }
            } finally { fetching=false;waiting=false }
        }
    }
    Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
        val ink=ButtonDefaults.textButtonColors(contentColor=MaterialTheme.colorScheme.quiet)
        TextButton(modifier=Modifier.weight(1f,false),enabled=!fetching && !saving,colors=ink,onClick={
            export=false
            fetching=true
        }) {
            Text("📎 "+meta.value("name"),maxLines=1,overflow=TextOverflow.Ellipsis)
        }
        TextButton(enabled=!fetching && !saving,colors=ink,onClick={export=true;fetching=true}) {
            Text(if(saving)"…" else if(pl)"Zapisz" else "Save",fontWeight=androidx.compose.ui.text.font.FontWeight.Bold)
        }
    }
    if(status.isNotBlank()) TextButton(enabled=!saving && (waiting || !fetching),colors=ButtonDefaults.textButtonColors(contentColor=MaterialTheme.colorScheme.quiet),onClick={
        if(waiting) {status="";fetching=false} else fetching=true
    }) {Text(status+if(waiting) (if(pl)" · Anuluj" else " · Cancel") else "")}
}
