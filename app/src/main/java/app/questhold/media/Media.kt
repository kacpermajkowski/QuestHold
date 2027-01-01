package app.questhold

import android.content.Intent
import androidx.compose.ui.text.LinkAnnotation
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
import java.io.File
import java.util.UUID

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
