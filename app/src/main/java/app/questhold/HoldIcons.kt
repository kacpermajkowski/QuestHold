package app.questhold

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.view.ContextThemeWrapper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.emoji2.emojipicker.EmojiPickerView
import java.io.ByteArrayOutputStream
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// A Hold icon is an emoji, or a small picture stored as this prefix and base64.
private const val PICTURE="img:"
private const val PICTURE_SIDE=192
private const val PICTURE_BYTES=15000 // The database allows 20000 base64 characters.

// For places that show only text.
internal fun iconText(icon:String)=if(icon.startsWith(PICTURE)) "" else icon

// Pictures come from other people, so check the size before decoding.
private fun iconPicture(icon:String):Bitmap? {
    if(!icon.startsWith(PICTURE)) return null
    return try {
        val bytes=icon.removePrefix(PICTURE).bytes64()
        val bounds=BitmapFactory.Options().apply { inJustDecodeBounds=true }
        BitmapFactory.decodeByteArray(bytes,0,bytes.size,bounds)
        if(bounds.outWidth !in 1..512 || bounds.outHeight !in 1..512) null else BitmapFactory.decodeByteArray(bytes,0,bytes.size)
    } catch(_:IllegalArgumentException) { null }
}

@Composable
internal fun HoldIcon(icon:String,size:Int=34) {
    val c=MaterialTheme.colorScheme
    val picture=remember(icon) { iconPicture(icon)?.asImageBitmap() }
    Box(Modifier.size(size.dp).clip(RoundedCornerShape(10.dp)).background(c.surfaceVariant),contentAlignment=Alignment.Center) {
        if(picture!=null)Image(picture,null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
        else if(iconText(icon).isBlank())Glyph("flag",size*3/5,c.primary)
        else Text(icon,fontSize=fixedText(size*0.52f),maxLines=1)
    }
}

// The same tile as a picture for notifications. Without an icon there is none.
internal fun holdBadge(icon:String):Bitmap? {
    val picture=iconPicture(icon)
    val text=iconText(icon)
    if(picture==null && text.isBlank()) return null
    val side=PICTURE_SIDE.toFloat()
    val image=Bitmap.createBitmap(PICTURE_SIDE,PICTURE_SIDE,Bitmap.Config.ARGB_8888)
    val canvas=android.graphics.Canvas(image)
    val paint=android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG)
    val area=android.graphics.RectF(0f,0f,side,side)
    canvas.clipPath(android.graphics.Path().apply { addRoundRect(area,side*.28f,side*.28f,android.graphics.Path.Direction.CW) })
    canvas.drawColor(0xFFE3F2EB.toInt())
    if(picture!=null) canvas.drawBitmap(picture,null,area,paint)
    else {
        paint.textSize=side*.56f
        paint.textAlign=android.graphics.Paint.Align.CENTER
        canvas.drawText(text,side/2,side/2-(paint.ascent()+paint.descent())/2,paint)
    }
    return image
}

// The visible square of a photo. The center is in photo pixels, and zoom 1 fits the shorter side.
internal data class Crop(val zoom:Float,val x:Float,val y:Float) {
    fun edge(width:Int,height:Int)=minOf(width,height)/zoom
    // Focus and pan are fractions of the square on screen. The point under the fingers stays there.
    fun move(width:Int,height:Int,factor:Float,focusX:Float=.5f,focusY:Float=.5f,panX:Float=0f,panY:Float=0f):Crop {
        val scale=(zoom*factor).coerceIn(1f,5f)
        val old=edge(width,height)
        val new=minOf(width,height)/scale
        fun axis(center:Float,focus:Float,pan:Float,length:Int):Float {
            val point=center-old/2+(focus-pan)*old
            return (point-focus*new+new/2).coerceIn(new/2,length-new/2)
        }
        return Crop(scale,axis(x,focusX,panX,width),axis(y,focusY,panY,height))
    }
}

private fun Context.iconPhoto(uri:Uri):Bitmap =
    ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver,uri)) { decoder,info,_ ->
        val (w,h)=photoDimensions(info.size.width,info.size.height)
        decoder.setTargetSize(w,h)
        decoder.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
    }

private fun croppedIcon(photo:Bitmap,crop:Crop):String {
    val edge=crop.edge(photo.width,photo.height)
    val side=edge.toInt().coerceIn(1,minOf(photo.width,photo.height))
    val left=(crop.x-edge/2).toInt().coerceIn(0,photo.width-side)
    val top=(crop.y-edge/2).toInt().coerceIn(0,photo.height-side)
    var image=Bitmap.createBitmap(photo,left,top,side,side)
    // Halving keeps small details smooth.
    while(image.width>=PICTURE_SIDE*2) image=Bitmap.createScaledBitmap(image,image.width/2,image.height/2,true)
    image=Bitmap.createScaledBitmap(image,PICTURE_SIDE,PICTURE_SIDE,true)
    for(quality in 85 downTo 10 step 15) {
        val output=ByteArrayOutputStream()
        @Suppress("DEPRECATION") // WEBP_LOSSY needs Android 11.
        check(image.compress(Bitmap.CompressFormat.WEBP,quality,output))
        if(output.size()<=PICTURE_BYTES) return PICTURE+output.toByteArray().b64()
    }
    error("size")
}

@Composable
internal fun HoldIconButton(icon:String,pl:Boolean,change:(String)->Unit) {
    val c=MaterialTheme.colorScheme
    var open by remember { mutableStateOf(false) }
    val label=if(pl)"Zmień ikonę" else "Change icon"
    Box(Modifier.clip(RoundedCornerShape(10.dp)).clickable(role=Role.Button){open=true}.semantics { contentDescription=label }) {
        HoldIcon(icon,56)
        Icon(Icons.Default.Edit,null,Modifier.align(Alignment.BottomEnd).background(c.primary,CircleShape).padding(3.dp).size(12.dp),tint=c.onPrimary)
    }
    if(open) IconDialog(pl,{open=false}) { change(it);open=false }
}

@Composable
private fun IconDialog(pl:Boolean,close:()->Unit,choose:(String)->Unit) {
    fun t(p:String,e:String)=if(pl)p else e
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    var photo by remember { mutableStateOf<Bitmap?>(null) }
    var crop by remember { mutableStateOf(Crop(1f,0f,0f)) }
    var working by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    fun work(block:suspend ()->Unit) {
        working=true
        failed=false
        scope.launch {
            try { block() }
            catch(e:CancellationException) { throw e }
            catch(_:Exception) { failed=true }
            finally { working=false }
        }
    }
    val gallery=rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if(uri!=null) work {
            val image=withContext(Dispatchers.IO) { context.iconPhoto(uri) }
            crop=Crop(1f,image.width/2f,image.height/2f)
            photo=image
        }
    }
    Dialog(onDismissRequest=close,properties=DialogProperties(usePlatformDefaultWidth=false)) {
        Surface(Modifier.safeDrawingPadding().padding(16.dp).widthIn(max=480.dp).fillMaxWidth(),
            shape=MaterialTheme.shapes.extraLarge,color=MaterialTheme.colorScheme.surfaceContainerHigh) {
            Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                val image=photo
                Text(if(image==null)t("Ikona Holdu","Hold icon") else t("Przytnij zdjęcie","Crop photo"),
                    fontSize=19.sp,lineHeight=25.sp,fontWeight=FontWeight.Bold)
                if(image==null) {
                    WideButton(t("Wybierz zdjęcie","Choose a photo"),!working,outline=true){gallery.launch("image/*")}
                    EmojiGrid(pl,Modifier.fillMaxWidth().weight(1f),choose)
                } else {
                    CropArea(image,crop,Modifier.weight(1f,false).aspectRatio(1f).align(Alignment.CenterHorizontally)){crop=it(crop)}
                    Slider(crop.zoom,{crop=crop.move(image.width,image.height,it/crop.zoom)},valueRange=1f..5f,
                        modifier=Modifier.semantics { contentDescription=t("Powiększenie","Zoom") })
                }
                if(failed) Text(t("Nie udało się użyć tego zdjęcia. Wybierz inne.","Could not use this photo. Choose another one."),
                    color=MaterialTheme.colorScheme.error,fontSize=13.sp,lineHeight=18.sp)
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End) {
                    TextButton(onClick={if(image==null)close() else {photo=null;failed=false}}) {
                        Text(if(image==null)t("Anuluj","Cancel") else t("Wróć","Back"))
                    }
                    if(image!=null) TextButton(enabled=!working,onClick={
                        val chosen=crop
                        work { choose(withContext(Dispatchers.Default) { croppedIcon(image,chosen) }) }
                    }) { Text(t("Użyj","Use")) }
                }
            }
        }
    }
}

@Composable
private fun CropArea(photo:Bitmap,crop:Crop,modifier:Modifier,change:((Crop)->Crop)->Unit) {
    val image=remember(photo) { photo.asImageBitmap() }
    val update by rememberUpdatedState(change)
    Canvas(modifier.clip(RoundedCornerShape(22.dp)).background(MaterialTheme.colorScheme.surfaceVariant).pointerInput(photo) {
        detectTransformGestures { center,pan,zoom,_ ->
            val side=size.width.toFloat()
            update { it.move(photo.width,photo.height,zoom,center.x/side,center.y/side,pan.x/side,pan.y/side) }
        }
    }) {
        val edge=crop.edge(photo.width,photo.height)
        val ratio=size.width/edge
        withTransform({
            scale(ratio,ratio,Offset.Zero)
            translate(edge/2-crop.x,edge/2-crop.y)
        }) { drawImage(image) }
    }
}

// The AndroidX picker lists every emoji this phone can draw, with skin tones and recent ones.
@Composable
private fun EmojiGrid(pl:Boolean,modifier:Modifier,choose:(String)->Unit) {
    val dark=MaterialTheme.colorScheme.surface.luminance()<.5f
    val picked by rememberUpdatedState(choose)
    AndroidView(factory={ context ->
        // The app has its own language and theme settings, which a View does not know.
        val themed=ContextThemeWrapper(context,R.style.HoldEmojiPicker).apply {
            applyOverrideConfiguration(Configuration().apply {
                fontScale=0f // Keep the system text size.
                setLocale(Locale.forLanguageTag(if(pl)"pl" else "en"))
                uiMode=if(dark)Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
            })
        }
        EmojiPickerView(themed).apply { setOnEmojiPickedListener { picked(it.emoji) } }
    },modifier=modifier)
}
