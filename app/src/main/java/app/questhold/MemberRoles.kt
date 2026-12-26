package app.questhold

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

internal fun roleColor(role:JSONObject)=Color(role.optInt("color") or 0xff000000.toInt())

// The roles of one person in the member list. Default is left out, because everyone has it.
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RoleChips(roles:List<JSONObject>,keeper:Boolean,give:Boolean,pl:Boolean) {
    fun t(p:String,e:String)=if(pl)p else e
    val c=MaterialTheme.colorScheme
    if(roles.isEmpty() && !keeper) {
        if(give) Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
            Glyph("plus",14,c.quiet,true)
            Note(t("Nadaj rolę","Give a role"),color=c.quiet,strong=true)
        } else Note(t("Członek","Member"))
        return
    }
    FlowRow(horizontalArrangement=Arrangement.spacedBy(5.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
        if(keeper) Pill(if(pl)"Gospodarz" else "Host",c.raised,c.onPrimaryContainer) { Glyph("shield",13,c.onPrimaryContainer,true) }
        roles.take(3).forEach { role ->
            val color=roleColor(role)
            Pill(role.value("title"),color.copy(alpha=.2f),c.onSurface) { Dot(color,9) }
        }
        if(roles.size>3) Note("+${roles.size-3}",Modifier.align(Alignment.CenterVertically),strong=true)
    }
}

internal class Pick(val id:String,val title:String,val on:Boolean,val free:Boolean,val color:Color,val lead:@Composable ()->Unit)

// A menu of roles for one person, or of people for one role. A tap shows at once and is sent in order.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PickSheet(vm:AccountModel,pl:Boolean,title:String,note:String,search:String,picks:List<Pick>,
                       lead:@Composable ()->Unit,send:suspend (String,Boolean)->Unit,close:()->Unit) {
    fun t(p:String,e:String)=if(pl)p else e
    val c=MaterialTheme.colorScheme
    val waiting=remember { mutableStateMapOf<String,Boolean>() }
    val order=remember { Mutex() }
    var query by remember { mutableStateOf("") }
    // Taps already made are sent even if the menu closes first.
    fun change(id:String,on:Boolean) {
        waiting[id]=on
        vm.viewModelScope.launch {
            try { order.withLock { send(id,on) } }
            finally { if(waiting[id]==on) waiting.remove(id) }
        }
    }
    Sheet(close,scrolls=false) {
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            lead()
            Column(Modifier.weight(1f)) {
                Title(title,lines=2)
                Note(note)
            }
        }
        if(picks.size>8) SearchField(query,search,pl,Modifier.fillMaxWidth(),c.surface){query=it}
        val found=picks.filter { it.title.contains(query.trim(),true) }
        Column(Modifier.weight(1f,fill=false).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(3.dp)) {
            if(found.isEmpty()) Text(if(picks.isEmpty())t("Brak ról do nadania","No roles to give") else t("Brak wyników","No matches"),color=c.onSurfaceVariant)
            found.forEach { pick -> key(pick.id) {
                val on=waiting[pick.id] ?: pick.on
                val free=(pick.free || pick.id in waiting) && !vm.outdated
                Row(Modifier.fillMaxWidth().heightIn(min=56.dp).alpha(if(free)1f else .5f).clip(boxShape)
                    .background(if(on)pick.color.copy(alpha=.2f) else Color.Transparent)
                    .toggleable(on,enabled=free,role=Role.Checkbox){change(pick.id,it)}.padding(horizontal=12.dp,vertical=6.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(13.dp)) {
                    pick.lead()
                    RowName(pick.title,Modifier.weight(1f),lines=2)
                    Box(Modifier.size(26.dp).then(if(on)Modifier.background(pick.color,CircleShape) else Modifier.border(2.dp,c.outline,CircleShape)),
                        contentAlignment=Alignment.Center) {
                        if(on) Glyph("check",16,if(pick.color.luminance()>.3f)darkInk else Color.White,true)
                        else if(!free) Glyph("lock",14,c.onSurface)
                    }
                }
            } }
        }
        if(picks.any { !it.free && it.id !in waiting }) Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Glyph("lock",16,c.onSurfaceVariant)
            Note(t("Przygaszonych pozycji nie możesz zmienić.","You can’t change the dimmed ones."))
        }
        if(vm.error) Note(problemText(vm.notice,pl),Modifier.semantics { liveRegion=LiveRegionMode.Polite },c.error)
        WideButton(t("Gotowe","Done"),click=close)
    }
}
