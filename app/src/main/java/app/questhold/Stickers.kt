package app.questhold

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal enum class Sticker(val code:String,val en:String,val pl:String,val tint:Color,val expression:String) {
    CHEER("cheer","Hooray","Brawo",Color(0xFFFFD66E),"M29 47 Q35 36 41 47 M59 47 Q65 36 71 47 M42 53 Q50 72 58 53 Z"),
    LOVE("love","Love","Miłość",Color(0xFFFFAABB),"M31 46 L32 49 M68 46 L69 49 M43 52 Q50 61 57 52"),
    COOL("cool","Nice","Super",Color(0xFF8EE4C2),"M23 41 H77 M26 42 Q33 66 44 42 Z M56 42 Q67 66 74 42 Z M44 58 Q52 62 57 55"),
    SLEEP("sleep","Sleepy","Śpię",Color(0xFFBFB1FF),"M28 46 Q34 53 40 46 M60 46 Q66 53 72 46 M47 56 Q50 51 53 56 Q50 61 47 56"),
    SURPRISE("wow","Wow","Wow",Color(0xFF9BDEFA),"M32 40 V48 M68 40 V48 M45 56 Q50 46 55 56 Q50 68 45 56"),
    SAD("sad","Sad","Smutno",Color(0xFFB2CBFF),"M27 45 L39 41 M61 41 L73 45 M44 59 Q50 51 56 59"),
    WINK("wink","Wink","Oczko",Color(0xFFFFBA84),"M33 42 V49 M61 42 L71 46 L61 49 M44 55 Q51 64 58 53"),
    ANGRY("grr","Grr","Wrr",Color(0xFFFF9788),"M26 39 L40 45 M60 45 L74 39 M34 44 V48 M66 44 V48 M43 59 L50 54 L57 59"),
    READY("ready","Ready","Gotowe",Color(0xFFA8E38D),"M33 41 V48 M67 41 V48 M44 53 Q50 60 56 53");

    fun label(polish:Boolean)=if(polish) pl else en
    companion object {
        fun find(code:String?)=entries.firstOrNull { it.code==code }
    }
}

@Composable
internal fun Sticker.Art(pl:Boolean,modifier:Modifier=Modifier) {
    val ink=Color(0xFF193039)
    val body=remember { PathParser().parsePathString(
        "M15 81 Q13 75 16 57 C16 9 82 8 84 54 Q85 70 89 78 Q90 88 78 84 L68 79 Q61 94 50 82 Q38 94 31 79 Q13 91 15 81 Z"
    ).toPath() }
    val face=remember(this) { PathParser().parsePathString(expression).toPath() }
    val caption=label(pl)
    Canvas(modifier.semantics { contentDescription=caption }) {
        scale(size.minDimension/100f,pivot=Offset.Zero) {
            fun outline(width:Float)=Stroke(width,cap=StrokeCap.Round,join=StrokeJoin.Round)
            drawPath(body,Color.White,style=outline(9f))
            drawPath(body,tint)
            drawPath(body,ink,style=outline(3f))
            drawCircle(Color.White.copy(alpha=.65f),4f,Offset(34f,31f))
            for(x in listOf(27f,73f)) drawCircle(Color(0x55EF5764),5f,Offset(x,55f))
            drawPath(face,ink,style=outline(4f))
            fun accent(path:String,color:Color,fill:Boolean=false) {
                val shape=PathParser().parsePathString(path).toPath()
                if(fill) drawPath(shape,color)
                else {
                    drawPath(shape,Color.White,style=outline(7f))
                    drawPath(shape,color,style=outline(3f))
                }
            }
            when(this@Art) {
                Sticker.LOVE -> accent("M71 27 C40 12 63 0 70 11 C83 0 95 14 71 27",Color(0xFFE84166),true)
                Sticker.SLEEP -> accent("M69 27 H79 L69 37 H79 M79 8 H92 L79 20 H92",ink)
                Sticker.SAD -> accent("M32 48 Q18 66 32 67 Q46 66 32 48",Color(0xFF428EE5),true)
                Sticker.ANGRY -> accent("M66 15 Q72 17 70 23 M78 23 Q76 17 83 15 M66 31 Q72 29 70 26 M78 26 Q76 29 83 31",Color(0xFFC52D30))
                Sticker.READY -> accent("M64 17 L71 24 L86 7",Color(0xFF10754C))
                Sticker.SURPRISE -> accent("M75 5 L72 18 M71 24 L71 25",ink)
                Sticker.CHEER -> accent("M12 19 L19 26 M29 10 L31 19 M78 23 L88 13",Color(0xFFE58C11))
                else -> accent("M75 9 V25 M67 17 H83",Color(0xFFDE8D22))
            }
        }
    }
}

@Composable
internal fun StickerPicker(pl:Boolean,close:()->Unit,pick:(Sticker)->Unit) {
    AlertDialog(onDismissRequest=close,title={Text(if(pl)"Naklejki" else "Stickers")},
        text={
            Column(Modifier.verticalScroll(rememberScrollState())) {
                for(line in Sticker.entries.chunked(3)) Row(Modifier.fillMaxWidth()) {
                    for(item in line) Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(22.dp)).clickable { pick(item) }.padding(4.dp),
                        horizontalAlignment=Alignment.CenterHorizontally
                    ) {
                        item.Art(pl,Modifier.fillMaxWidth().aspectRatio(1f))
                        Text(item.label(pl),fontSize=12.sp)
                    }
                }
            }
        },
        confirmButton={OtherAnswer(if(pl)"Zamknij" else "Close",click=close)})
}
