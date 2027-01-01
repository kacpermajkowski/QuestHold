package app.questhold

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import javax.crypto.spec.SecretKeySpec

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
