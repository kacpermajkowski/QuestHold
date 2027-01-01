package app.questhold

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.view.PixelCopy
import android.view.View
import android.view.WindowManager
import android.view.inspector.WindowInspector
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.ByteArrayOutputStream
import kotlin.coroutines.resume
import kotlin.math.roundToInt

// The limit of the bucket. Drawing the picture again also leaves out where and when a photo was taken.
internal const val REPORT_PICTURE=1_572_864
internal fun Bitmap.forReport():ByteArray {
    var side=2400
    while(true) {
        val part=(side/maxOf(width,height).toFloat()).coerceAtMost(1f)
        val small=if(part<1f)Bitmap.createScaledBitmap(this,(width*part).roundToInt().coerceAtLeast(1),(height*part).roundToInt().coerceAtLeast(1),true) else this
        for(quality in listOf(85,65)) {
            val bytes=ByteArrayOutputStream().also { small.compress(Bitmap.CompressFormat.JPEG,quality,it) }.toByteArray()
            if(bytes.size<=REPORT_PICTURE)return bytes
        }
        side=side*2/3
    }
}

internal val reportCircleColor=Color(0xFFFF9472)
// A smooth line through the points of the finger.
internal fun List<Offset>.reportCirclePath(width:Float,height:Float)=Path().also { path ->
    forEachIndexed { i,point ->
        val (x,y)=Offset(point.x*width,point.y*height)
        if(i==0)path.moveTo(x,y)
        else this[i-1].let { path.quadraticTo(it.x*width,it.y*height,(it.x*width+x)/2,(it.y*height+y)/2) }
    }
}
internal fun reportCircleStroke(width:Float)=Stroke(width*.018f,cap=StrokeCap.Round,join=StrokeJoin.Round)
internal fun Bitmap.circled(points:List<Offset>):Bitmap {
    if(points.isEmpty())return this
    val copy=copy(Bitmap.Config.ARGB_8888,true)
    val stroke=reportCircleStroke(width.toFloat())
    Canvas(copy.asImageBitmap()).drawPath(points.reportCirclePath(width.toFloat(),height.toFloat()),Paint().apply {
        color=reportCircleColor;style=PaintingStyle.Stroke;strokeWidth=stroke.width;strokeCap=stroke.cap;strokeJoin=stroke.join
    })
    return copy
}

// The system only tells that a screenshot was taken, so this draws the same screen again. An opened quest or a dialog is a window of its own.
@RequiresApi(34)
internal suspend fun Activity.pictureOfScreen():Bitmap? {
    val base=window.decorView
    if(base.width==0 || base.height==0)return null
    val result=Bitmap.createBitmap(base.width,base.height,Bitmap.Config.ARGB_8888)
    val canvas=android.graphics.Canvas(result)
    val origin=IntArray(2).also(base::getLocationOnScreen)
    for(view in WindowInspector.getGlobalWindowViews().filter { it.isShown && it.width>0 && it.height>0 }) {
        val piece=view.copyWindow() ?: if(view===base)return null else continue
        val params=view.layoutParams as? WindowManager.LayoutParams
        if(view!==base && params!=null && params.flags and WindowManager.LayoutParams.FLAG_DIM_BEHIND!=0)
            canvas.drawColor(android.graphics.Color.argb((params.dimAmount*255).roundToInt(),0,0,0))
        val place=IntArray(2).also(view::getLocationOnScreen)
        canvas.drawBitmap(piece,(place[0]-origin[0]).toFloat(),(place[1]-origin[1]).toFloat(),null)
    }
    return result
}
@RequiresApi(34)
private suspend fun View.copyWindow():Bitmap?=suspendCancellableCoroutine { next ->
    try {
        val target=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888)
        PixelCopy.request(PixelCopy.Request.Builder.ofWindow(this).setSourceRect(android.graphics.Rect(0,0,width,height)).setDestinationBitmap(target).build(),context.mainExecutor) {
            next.resume(target.takeIf { _ -> it.status==PixelCopy.SUCCESS })
        }
    } catch(_:IllegalArgumentException) { next.resume(null) }
}

internal fun Activity.reportPicture(uri:Uri)=ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver,uri)) { decoder,info,_ ->
    decoder.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
    decoder.setTargetSampleSize((maxOf(info.size.width,info.size.height)/1600).coerceAtLeast(1))
}
