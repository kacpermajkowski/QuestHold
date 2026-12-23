package app.questhold

import androidx.compose.material3.*
import androidx.compose.runtime.Composable

internal class Confirmation(val title:String,val action:()->Unit)

@Composable
internal fun ConfirmDialog(request:Confirmation?,pl:Boolean,close:()->Unit) {
    if(request==null) return
    AlertDialog(onDismissRequest=close,title={Text(request.title)},
        confirmButton={TextButton(onClick={close();request.action()}){Text(if(pl)"Potwierdź" else "Confirm")}},
        dismissButton={TextButton(onClick=close){Text(if(pl)"Anuluj" else "Cancel")}})
}
