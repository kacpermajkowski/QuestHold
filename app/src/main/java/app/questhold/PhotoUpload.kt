package app.questhold

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.net.Uri
import java.io.ByteArrayOutputStream

internal fun photoDimensions(width:Int,height:Int):Pair<Int,Int> {
    require(width>0 && height>0)
    val longest=maxOf(width,height)
    if(longest<=1920) return width to height
    fun resized(side:Int)=((side*1920L+longest/2)/longest).toInt().coerceAtLeast(1)
    return resized(width) to resized(height)
}

// Explicit still-photo option only. Generic attachments keep the original file and metadata.
internal fun Context.photoJpeg(uri:Uri):ByteArray {
    val bitmap=ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver,uri)) { decoder,info,_ ->
        val (w,h)=photoDimensions(info.size.width,info.size.height)
        decoder.setTargetSize(w,h)
        decoder.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
        decoder.isMutableRequired=true
    }
    try {
        if(bitmap.hasAlpha()) Canvas(bitmap).drawColor(Color.WHITE,android.graphics.PorterDuff.Mode.DST_OVER)
        val output=ByteArrayOutputStream()
        check(bitmap.compress(Bitmap.CompressFormat.JPEG,85,output))
        require(output.size() in 1..8*1024*1024)
        return output.toByteArray()
    } finally { bitmap.recycle() }
}
