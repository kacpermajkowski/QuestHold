package app.questhold

import android.graphics.drawable.Animatable
import android.graphics.drawable.Drawable
import android.widget.ImageView
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

internal data class ImageTransform(val zoom:Float=1f,val x:Float=0f,val y:Float=0f) {
    fun move(width:Int,height:Int,aspect:Float,factor:Float,focusX:Float,focusY:Float,
             dx:Float=0f,dy:Float=0f):ImageTransform {
        val scale=(zoom*factor).coerceIn(1f,5f)
        if(scale==1f || width<=0 || height<=0 || aspect<=0f) return ImageTransform()
        val fitWidth=minOf(width.toFloat(),height*aspect)
        fun axis(value:Float,focus:Float,pan:Float,view:Int,content:Float):Float {
            val bound=((content*scale-view)/2).coerceAtLeast(0f)
            if(bound==0f) return 0f
            val pivot=focus-view/2f
            return (pivot+(value-pivot)*(scale/zoom)+pan).coerceIn(-bound,bound)
        }
        return ImageTransform(scale,axis(x,focusX,dx,width,fitWidth),axis(y,focusY,dy,height,fitWidth/aspect))
    }
}

@Composable
internal fun ImagePreview(image:Drawable,name:String,pl:Boolean,save:()->Unit,close:()->Unit) {
    val aspect=image.intrinsicWidth.coerceAtLeast(1).toFloat()/image.intrinsicHeight.coerceAtLeast(1)
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    var transform by remember(viewport,image) { mutableStateOf(ImageTransform()) }
    Dialog(onDismissRequest=close,properties=DialogProperties(usePlatformDefaultWidth=false)) {
        Column(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                IconButton(onClick=close,modifier=Modifier.semantics { contentDescription=if(pl)"Zamknij" else "Close" }) { Glyph("close",19,Color.White,true) }
                Text(name,Modifier.weight(1f),color=Color.White,maxLines=1,overflow=TextOverflow.Ellipsis)
                TextButton(onClick=save) { Text(if(pl)"Zapisz" else "Save",color=Color.White) }
            }
            Box(Modifier.fillMaxWidth().weight(1f).clipToBounds().onSizeChanged { viewport=it }
                .pointerInput(image) {
                    detectTapGestures(onDoubleTap={ point ->
                        transform=if(transform.zoom>1f) ImageTransform()
                            else transform.move(size.width,size.height,aspect,2.5f,point.x,point.y)
                    })
                }.pointerInput(image) {
                    detectTransformGestures { center,pan,zoom,_ ->
                        transform=transform.move(size.width,size.height,aspect,zoom,center.x,center.y,pan.x,pan.y)
                    }
                }) {
                AndroidView(factory={ ctx -> ImageView(ctx).apply {
                    scaleType=ImageView.ScaleType.FIT_CENTER
                    contentDescription=name
                    setImageDrawable(image)
                } },modifier=Modifier.fillMaxSize().graphicsLayer {
                    scaleX=transform.zoom
                    scaleY=transform.zoom
                    translationX=transform.x
                    translationY=transform.y
                })
                DisposableEffect(image) {
                    (image as? Animatable)?.start()
                    onDispose { (image as? Animatable)?.stop() }
                }
            }
        }
    }
}
