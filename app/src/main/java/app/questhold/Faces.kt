package app.questhold

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp

// Profile pictures by person, for everyone in the shared Holds.
internal val LocalFaces=compositionLocalOf { emptyMap<String,String>() }
// The colors of the people in the open Hold, the same as on its board.
internal val LocalPeople=compositionLocalOf { emptyMap<String,Color>() }
internal fun peopleColors(people:Collection<String>)=colorPlaces(people).mapValues { personColors[it.value] }
@Composable
internal fun personColor(person:String)=if(person.isEmpty())null else LocalPeople.current[person] ?: personColors[person.hashCode().mod(personColors.size)]

// Pictures come from other people, so check the size before decoding.
private fun picture(data:String):Bitmap? = try {
    val bytes=data.bytes64()
    val bounds=BitmapFactory.Options().apply { inJustDecodeBounds=true }
    BitmapFactory.decodeByteArray(bytes,0,bytes.size,bounds)
    if(bounds.outWidth !in 1..2048 || bounds.outHeight !in 1..2048) null else BitmapFactory.decodeByteArray(bytes,0,bytes.size)
} catch(_:IllegalArgumentException) { null }

// The small square that other people receive.
internal fun sharedFace(avatar:String):String {
    val photo=requireNotNull(picture(avatar)) { "picture" }
    return squarePicture(photo,Crop(1f,photo.width/2f,photo.height/2f))
}

@Composable
internal fun Avatar(name:String,avatar:String,size:Int,color:Color?=null) {
    val c=MaterialTheme.colorScheme
    val image=remember(avatar) { avatar.takeIf { it.isNotEmpty() }?.let(::picture)?.asImageBitmap() }
    if(image==null && name.isNotBlank()) Initials(name,size,color)
    else Box(Modifier.size(size.dp).clip(personShape(size)).background(c.surfaceVariant),contentAlignment=Alignment.Center) {
        if(image!=null) Image(image,null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
        else Icon(Icons.Default.Person,null,Modifier.size((size/2).dp),tint=c.quiet)
    }
}

@Composable
internal fun facePicture(person:String):androidx.compose.ui.graphics.ImageBitmap? {
    val data=LocalFaces.current[person].orEmpty()
    return remember(data) { data.takeIf { it.isNotEmpty() }?.let(::picture)?.asImageBitmap() }
}

@Composable
internal fun Face(person:String,name:String,size:Int=30)=Avatar(name,LocalFaces.current[person].orEmpty(),size,personColor(person))
