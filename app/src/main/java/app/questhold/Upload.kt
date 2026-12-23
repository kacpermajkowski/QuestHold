package app.questhold

import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import java.io.File
import java.io.IOException

internal class FileTooLarge:Exception()
internal class UnreadableFile(cause:Exception?=null):Exception(cause)

internal enum class UploadProblem { SIZE, UNREADABLE, OFFLINE, DENIED }

internal fun uploadProblem(e:Exception)=when(e) {
    is FileTooLarge -> UploadProblem.SIZE
    is UnreadableFile -> UploadProblem.UNREADABLE
    is IOException,is SessionExpired -> UploadProblem.OFFLINE
    else -> UploadProblem.DENIED
}

internal class FailedUpload(val uri:Uri,val photo:Boolean,val problem:UploadProblem)

// Belongs to the draft, so an upload and its failure survive leaving the screen.
internal class UploadSlot {
    var busy by mutableStateOf(false)
    var failed by mutableStateOf<FailedUpload?>(null)
        private set
    fun fail(value:FailedUpload) { failed=value }
    fun retrying() { failed=null }
    fun discard() {
        failed?.uri?.removeRecording()
        failed=null
    }
}

// Recordings are temporary app files. Chosen documents belong to the person.
internal fun Uri.removeRecording() { if(scheme=="file") path?.let { File(it).delete() } }

@Composable
internal fun FailedUploadRow(vm:AccountModel,h:String,pl:Boolean,slot:UploadSlot,onFile:(org.json.JSONObject)->Unit) {
    val failure=slot.failed ?: return
    fun t(p:String,e:String)=if(pl)p else e
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Text(t("Nie dodano pliku. ","File not added. ")+when(failure.problem) {
            UploadProblem.SIZE -> t("Limit to 8 MB.","The limit is 8 MB.")
            UploadProblem.UNREADABLE -> t("Nie można go odczytać.","It could not be read.")
            UploadProblem.OFFLINE -> t("Brak połączenia.","No connection.")
            UploadProblem.DENIED -> t("Brak uprawnień.","Permission denied.")
        },Modifier.weight(1f),fontSize=13.sp,lineHeight=18.sp,maxLines=3,overflow=TextOverflow.Ellipsis,color=MaterialTheme.colorScheme.error)
        if(failure.problem!=UploadProblem.SIZE) TextButton(onClick={vm.upload(h,slot,failure.uri,failure.photo,onFile)}) { Text(t("Ponów","Retry")) }
        IconButton(onClick=slot::discard,modifier=Modifier.semantics { contentDescription=t("Odrzuć plik","Discard file") }) { Glyph("close",18) }
    }
}
