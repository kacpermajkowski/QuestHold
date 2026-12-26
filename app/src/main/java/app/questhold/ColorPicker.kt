package app.questhold

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

private class Shade(val rgb:Int,val pl:String,val en:String)

// Six in a row, 23 in all. The last place is for a custom color.
private val shades=listOf(
    Shade(0xc62828,"Czerwony","Red"),Shade(0xbe6423,"Pomarańczowy","Orange"),Shade(0xf2a600,"Bursztynowy","Amber"),
    Shade(0xf4d03f,"Żółty","Yellow"),Shade(0x9bbf30,"Limonkowy","Lime"),Shade(0x3f9142,"Zielony","Green"),
    Shade(0x00796b,"Morski","Teal"),Shade(0x18a999,"Turkusowy","Turquoise"),Shade(0x26b5d9,"Błękitny","Cyan"),
    Shade(0x3371b7,"Niebieski","Blue"),Shade(0x2746a6,"Granatowy","Navy"),Shade(0x5b5bd6,"Indygo","Indigo"),
    Shade(0x865ac0,"Fioletowy","Purple"),Shade(0xb452c4,"Purpurowy","Magenta"),Shade(0xe06fae,"Jasnoróżowy","Light pink"),
    Shade(0xb74464,"Różowy","Pink"),Shade(0x8e2442,"Bordowy","Burgundy"),Shade(0xff7f6b,"Koralowy","Coral"),
    Shade(0x7a5238,"Brązowy","Brown"),Shade(0xc4a26a,"Piaskowy","Sand"),Shade(0x76803a,"Oliwkowy","Olive"),
    Shade(0x65727c,"Szary","Gray"),Shade(0xb8c2c9,"Srebrny","Silver"))

private fun solid(rgb:Int)=Color(rgb or 0xff000000.toInt())
private fun inkOn(color:Color)=if(color.luminance()>.4f)Color.Black else Color.White
private fun hex(rgb:Int)="%06X".format(java.util.Locale.ROOT,rgb and 0xffffff)

@Composable
internal fun ColorChoice(color:Int,pl:Boolean,change:(Int)->Unit) {
    var custom by remember { mutableStateOf(false) }
    val own=shades.none { it.rgb==color }
    Column(Modifier.fillMaxWidth()) {
        val places:List<Shade?> =shades+listOf(null)
        places.chunked(6).forEach { line ->
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly) {
                line.forEach { shade ->
                    val on=if(shade==null)own else shade.rgb==color
                    val name=if(shade==null)(if(pl)"Własny kolor" else "Custom color")
                        else (if(pl)"Kolor · "+shade.pl else "Color · "+shade.en)
                    Box(Modifier.size(48.dp).selectable(selected=on,role=Role.RadioButton) {
                        if(shade==null)custom=true else change(shade.rgb)
                    }.semantics { contentDescription=name },contentAlignment=Alignment.Center) {
                        if(shade==null) {
                            // The rainbow ring opens the full range. A chosen custom color fills it.
                            Box(Modifier.size(38.dp).background(Brush.sweepGradient(rainbow),CircleShape),contentAlignment=Alignment.Center) {
                                val fill=if(own)solid(color) else MaterialTheme.colorScheme.surface
                                Box(Modifier.size(28.dp).background(fill,CircleShape),contentAlignment=Alignment.Center) {
                                    Icon(if(own)Icons.Default.Check else Icons.Default.Add,null,Modifier.size(20.dp),
                                        tint=if(own)inkOn(fill) else MaterialTheme.colorScheme.onSurface)
                                }
                            }
                        } else Box(if(on)Modifier.size(46.dp).border(RING,MaterialTheme.colorScheme.primary,CircleShape).padding(RING+GAP).background(solid(shade.rgb),CircleShape)
                            else Modifier.size(38.dp).background(solid(shade.rgb),CircleShape),contentAlignment=Alignment.Center) {
                            if(on) Icon(Icons.Default.Check,null,tint=inkOn(solid(shade.rgb)))
                        }
                    }
                }
            }
        }
    }
    if(custom) ColorDialog(color,pl,{custom=false}) { custom=false;change(it) }
}

private val rainbow=(0..6).map { Color.hsv(it*60f%360f,1f,1f) }

@Composable
private fun ColorDialog(start:Int,pl:Boolean,close:()->Unit,choose:(Int)->Unit) {
    fun t(p:String,e:String)=if(pl)p else e
    val first=remember { FloatArray(3).also { android.graphics.Color.colorToHSV(start or 0xff000000.toInt(),it) } }
    var hue by remember { mutableFloatStateOf(first[0]) }
    var saturation by remember { mutableFloatStateOf(first[1]) }
    var brightness by remember { mutableFloatStateOf(first[2]) }
    var code by remember { mutableStateOf(hex(start)) }
    fun picked() { code=hex(Color.hsv(hue.coerceIn(0f,360f),saturation,brightness).toArgb()) }
    fun typed(text:String) {
        code=text.filter { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }.take(6).uppercase(java.util.Locale.ROOT)
        if(code.length==6) {
            val hsv=FloatArray(3)
            android.graphics.Color.colorToHSV(code.toInt(16) or 0xff000000.toInt(),hsv)
            hue=hsv[0];saturation=hsv[1];brightness=hsv[2]
        }
    }
    val current=Color.hsv(hue.coerceIn(0f,360f),saturation,brightness)
    AlertDialog(onDismissRequest=close,title={Text(t("Własny kolor","Custom color"))},text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Canvas(Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(22.dp)).pointerInput(Unit) {
                fun move(at:Offset) {
                    saturation=(at.x/size.width).coerceIn(0f,1f)
                    brightness=1f-(at.y/size.height).coerceIn(0f,1f)
                    picked()
                }
                awaitEachGesture {
                    val down=awaitFirstDown()
                    down.consume()
                    move(down.position)
                    drag(down.id) { it.consume();move(it.position) }
                }
            }) {
                drawRect(Color.hsv(hue.coerceIn(0f,360f),1f,1f))
                drawRect(Brush.horizontalGradient(listOf(Color.White,Color.White.copy(alpha=0f))))
                drawRect(Brush.verticalGradient(listOf(Color.Transparent,Color.Black)))
                val at=Offset(saturation*size.width,(1f-brightness)*size.height)
                drawCircle(current,10.dp.toPx(),at)
                drawCircle(inkOn(current),10.dp.toPx(),at,style=Stroke(2.dp.toPx()))
            }
            Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.Center) {
                Box(Modifier.fillMaxWidth().height(16.dp).background(Brush.horizontalGradient(rainbow),CircleShape))
                Slider(hue,{hue=it;picked()},Modifier.fillMaxWidth().semantics { contentDescription=t("Odcień","Hue") },valueRange=0f..360f,
                    colors=SliderDefaults.colors(thumbColor=MaterialTheme.colorScheme.onSurface,
                        activeTrackColor=Color.Transparent,inactiveTrackColor=Color.Transparent))
            }
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(48.dp).background(current,CircleShape))
                HoldField(code,::typed,Modifier.weight(1f),label={Text(t("Kod koloru","Color code"))},prefix={Text("#")},singleLine=true,
                    keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Ascii,imeAction=ImeAction.Done))
            }
        }
    },confirmButton={MainAnswer(t("Wybierz","Choose"),code.length==6){choose(code.toInt(16))}},
        dismissButton={OtherAnswer(t("Wróć","Go back"),click=close)})
}
