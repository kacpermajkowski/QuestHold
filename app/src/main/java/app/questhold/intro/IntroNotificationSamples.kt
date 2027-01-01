package app.questhold

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*

// The app line in the notification and phone settings samples.
@Composable
private fun AppLine(note:String) {
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        Image(painterResource(R.drawable.mark),null,Modifier.size(26.dp))
        Text("Ganek",Modifier.weight(1f,false),fontSize=15.sp,fontWeight=FontWeight.Bold,maxLines=1)
        if(note.isNotEmpty() && !largeText())Note(note)
    }
}

// Looks like the reminder that the phone shows.
@Composable
internal fun ReminderSample(pl:Boolean) {
    fun t(p:String,e:String)=if(pl)p else e
    val c=MaterialTheme.colorScheme
    val large=largeText()
    if(!large)Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.Center) {
        Disc(112,c.surfaceContainer) { Glyph("bell",48,c.primary,true) }
    }
    Column(Modifier.fillMaxWidth().clearAndSetSemantics {}.background(c.surfaceContainer,cardShape).padding(20.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        AppLine(t("teraz","now"))
        Text(t("Przypomnienie o zadaniu","Quest reminder"),Modifier.background(c.raised,CircleShape).padding(horizontal=10.dp,vertical=4.dp),
            fontSize=if(large)12.sp else 14.sp,lineHeight=if(large)16.sp else 19.sp,fontWeight=FontWeight.SemiBold)
        Text(t("Podlać kwiaty","Water the plants"),fontSize=if(large)17.sp else 21.sp,lineHeight=if(large)22.sp else 27.sp,fontWeight=FontWeight.Bold)
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Text(t("Do terminu","Due in"),color=c.onSurfaceVariant,fontSize=if(large)13.sp else 16.sp)
            Text("29:58",fontSize=if(large)15.sp else 21.sp,fontWeight=FontWeight.Bold)
        }
    }
}

// The switch to look for in the settings of the phone.
@Composable
internal fun SettingsSample(pl:Boolean) {
    val c=MaterialTheme.colorScheme
    val large=largeText()
    if(!large)Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.Center) {
        Disc(112,c.surfaceContainer) {
            Glyph("bell",48,c.onSurfaceVariant,true)
            Canvas(Modifier.size(56.dp)) {
                drawLine(c.surfaceContainer,Offset(size.width*.1f,size.height*.04f),Offset(size.width*.98f,size.height*.9f),10.dp.toPx(),StrokeCap.Round)
                drawLine(c.onSurfaceVariant,Offset(size.width*.06f,size.height*.08f),Offset(size.width*.94f,size.height*.94f),4.dp.toPx(),StrokeCap.Round)
            }
        }
    }
    Column(Modifier.fillMaxWidth().clearAndSetSemantics {}.background(c.surfaceContainer,cardShape).padding(20.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
        AppLine("")
        val words=@Composable { modifier:Modifier -> Text(if(pl)"Zezwalaj na powiadomienia" else "Allow notifications",modifier,
            fontSize=if(large)15.sp else 18.sp,lineHeight=if(large)20.sp else 24.sp,fontWeight=FontWeight.Bold) }
        val switch=@Composable { Box(Modifier.border(RING,c.primary,CircleShape).padding(horizontal=7.dp)) { HoldSwitch(false,true) } }
        // Beside the switch, the long Polish word would break.
        if(large) { words(Modifier);switch() }
        else Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) { words(Modifier.weight(1f));switch() }
    }
}
