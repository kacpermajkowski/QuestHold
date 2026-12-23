package app.questhold

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject

internal data class Bubble(val text:String="",val file:JSONObject?=null)

internal fun JSONObject.description():List<Bubble> {
    if(has("bubbles")) return rows("bubbles").map { Bubble(it.value("text"),it.optJSONObject("file")) }
    return value("desc").lines().filter { it.isNotBlank() }.map { Bubble(it) }+
        rows("files").map { Bubble(file=it) }
}

internal fun JSONObject.putDescription(items:List<Bubble>) {
    val bubbles=items.filter { it.text.isNotBlank() || it.file!=null }
    put("bubbles",JSONArray(bubbles.map { JSONObject().put("text",it.text).put("file",it.file) }))
    // Older clients display text first and files underneath.
    put("desc",bubbles.filter { it.file==null }.joinToString("\n") { it.text })
    put("files",JSONArray(bubbles.mapNotNull { it.file }))
}

internal class DescriptionDraft(original:JSONObject) {
    val items=original.description().toMutableStateList()
    var editing by mutableIntStateOf(-1)
    var draft by mutableStateOf("")
    val upload=UploadSlot()
    var uploading by upload::busy
    fun addFile(file:JSONObject) { commit();items.add(Bubble(file=file)) }
    fun snapshot():List<Bubble> {
        val result=items.toMutableList()
        if(draft.isNotBlank()) {
            val bubble=Bubble(draft.trim())
            if(editing<0) result.add(bubble) else result[editing]=bubble
        }
        return result
    }
    fun reset() { editing=-1; draft="" }
    fun commit() {
        if(draft.isBlank()) return
        val result=snapshot()
        items.clear()
        items.addAll(result)
        reset()
    }
}

@Composable
internal fun DescriptionDraft.Editor(vm:AccountModel,h:String,pl:Boolean,attach:Boolean) {
    fun t(p:String,e:String)=if(pl)p else e
    items.forEachIndexed { index,item ->
        Row(verticalAlignment=Alignment.CenterVertically) {
            Surface(modifier=Modifier.weight(1f),shape=RoundedCornerShape(14.dp),
                color=MaterialTheme.colorScheme.surfaceVariant) {
                Text(item.file?.let { "📎 "+it.value("name") } ?: item.text,
                    Modifier.padding(10.dp),maxLines=5,overflow=TextOverflow.Ellipsis)
            }
            if(editing<0 && draft.isEmpty()) {
                var menu by remember { mutableStateOf(false) }
                Box {
                    IconButton(onClick={menu=true}) { Icon(Icons.Default.MoreVert,t("Opcje","Options")) }
                    DropdownMenu(menu,{menu=false}) {
                        if(item.file==null) DropdownMenuItem(text={Text(t("Edytuj","Edit"))},onClick={
                            menu=false; editing=index; draft=item.text
                        })
                        if(index>0) DropdownMenuItem(text={Text(t("W górę","Move up"))},onClick={
                            menu=false; items.add(index-1,items.removeAt(index))
                        })
                        if(index<items.lastIndex) DropdownMenuItem(text={Text(t("W dół","Move down"))},onClick={
                            menu=false; items.add(index+1,items.removeAt(index))
                        })
                        DropdownMenuItem(text={Text(t("Usuń","Remove"))},onClick={menu=false;items.removeAt(index)})
                    }
                }
            }
        }
    }
    Row(verticalAlignment=Alignment.CenterVertically) {
        if(attach && editing<0) AddFile(vm,h,pl,upload,onFile=::addFile)
        OutlinedTextField(draft,{draft=it.take(2400)},Modifier.weight(1f),maxLines=6,
            label={Text(if(editing<0)t("Opis","Description") else t("Edytuj","Edit"))})
        if(editing>=0) IconButton(onClick=::reset) {Icon(Icons.Default.Close,t("Anuluj","Cancel"))}
        IconButton(onClick=::commit,enabled=draft.isNotBlank()) {
            Icon(Icons.Default.Check,t("Zapisz dymek","Save bubble"))
        }
    }
    FailedUploadRow(vm,h,pl,upload,::addFile)
}
