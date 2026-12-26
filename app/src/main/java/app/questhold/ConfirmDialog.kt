package app.questhold

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*

// With choices, a tap on one of them is the answer, and "action" is not used.
internal class Choice(val label:String,val detail:String,val action:()->Unit)
internal class Confirmation(val title:String,val effect:String="",val yes:String="",val no:String="",val choices:List<Choice> = emptyList(),val danger:Boolean=false,val action:()->Unit)

@Composable
internal fun ConfirmDialog(request:Confirmation?,pl:Boolean,close:()->Unit) {
    if(request==null) return
    AlertDialog(onDismissRequest=close,title={Text(request.title)},
        text=if(request.effect.isBlank() && request.choices.isEmpty()) null else ({
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                if(request.effect.isNotBlank())Text(request.effect)
                val c=MaterialTheme.colorScheme
                for(choice in request.choices)Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(c.surfaceContainerHighest)
                    .clickable(role=Role.Button){close();choice.action()}.heightIn(min=52.dp).padding(horizontal=18.dp,vertical=9.dp),verticalArrangement=Arrangement.Center) {
                    Text(choice.label,color=c.error,fontSize=16.sp,lineHeight=21.sp,fontWeight=FontWeight.Bold)
                    Text(choice.detail,color=c.onSurfaceVariant,fontSize=13.sp,lineHeight=18.sp)
                }
            }
        }),
        confirmButton={if(request.choices.isEmpty())MainAnswer(request.yes.ifEmpty { if(pl)"Potwierdź" else "Confirm" },danger=request.danger){close();request.action()}},
        dismissButton={OtherAnswer(request.no.ifEmpty { if(pl)"Wróć" else "Go back" },click=close)})
}
