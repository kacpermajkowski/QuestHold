package app.questhold

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    // Emptying the field removes the text it edits.
    fun write(text:String) {
        if(text.isEmpty() && editing>=0) { items.removeAt(editing);reset() } else draft=text.take(2400)
    }
    fun commit() {
        if(draft.isBlank()) return
        val result=snapshot()
        items.clear()
        items.addAll(result)
        reset()
    }
}

@Composable
internal fun DescriptionDraft.Editor(vm:AccountModel,h:String,pl:Boolean,attach:Boolean,compact:Boolean,focused:()->Unit) {
    fun t(p:String,e:String)=if(pl)p else e
    // While choices are open below, the list makes room for them and only its size stays.
    if(!compact)items.forEachIndexed { index,item ->
        if(index!=editing)Row(verticalAlignment=Alignment.CenterVertically) {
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
        PlainField(draft,t("Dodaj opis","Add a description"),t("Opis","Description"),16,Modifier.weight(1f).heightIn(min=40.dp).onFocusChanged { if(it.isFocused)focused() },
            most=if(compact)1 else 6,change=::write)
        if(editing>=0 && items.size>1) IconButton(onClick=::reset) { Icon(Icons.Default.Close,t("Anuluj","Cancel")) }
        if(draft.isNotBlank()) IconButton(onClick=::commit) {
            Icon(Icons.Default.Check,t("Zapisz dymek","Save bubble"))
        }
        val hidden=if(compact)items.indices.count { it!=editing } else 0
        if(hidden>0)Text(hidden.toString(),fontSize=13.sp,fontWeight=FontWeight.Bold,color=MaterialTheme.colorScheme.primary)
        if(attach) AddFile(vm,h,pl,upload,clip=true,onFile=::addFile)
    }
    FailedUploadRow(vm,h,pl,upload,::addFile)
}
