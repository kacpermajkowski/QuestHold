package app.questhold

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
private fun NoticeRow(label:String,note:String,checked:Boolean,enabled:Boolean,change:(Boolean)->Unit) {
    val c=MaterialTheme.colorScheme
    // The text starts under the group name.
    Row(Modifier.fillMaxWidth().heightIn(min=56.dp).toggleable(checked,enabled=enabled,role=Role.Switch,onValueChange=change).padding(start=33.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f).padding(vertical=6.dp)) {
            Text(label,fontSize=16.sp,lineHeight=22.sp,color=if(enabled)c.onSurface else c.onSurfaceVariant)
            if(note.isNotEmpty()) Text(note,fontSize=13.sp,lineHeight=18.sp,color=c.onSurfaceVariant)
        }
        Switch(checked,null,enabled=enabled)
    }
}

@Composable
private fun NoticeList(pl:Boolean,row:@Composable (NoticeType,String,String)->Unit) {
    NoticeGroup.entries.forEach { group ->
        HorizontalDivider(Modifier.padding(top=8.dp),color=MaterialTheme.colorScheme.outlineVariant)
        Row(Modifier.fillMaxWidth().padding(top=16.dp,bottom=4.dp).semantics { heading() },
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            Glyph(group.symbol,21,MaterialTheme.colorScheme.primary)
            Text(if(pl)group.pl else group.en,fontSize=16.sp,lineHeight=22.sp,fontWeight=FontWeight.SemiBold)
        }
        NoticeType.entries.filter { it.group==group }.forEach { row(it,if(pl)it.pl else it.en,if(pl)it.plNote else it.enNote) }
    }
}

@Composable
private fun Explanation(text:String)=Text(text,Modifier.fillMaxWidth(),fontSize=13.sp,lineHeight=18.sp,
    color=MaterialTheme.colorScheme.onSurfaceVariant)

// Everyone sees what the Hold sends. Only the Keeper can change it.
@Composable
internal fun HoldNotices(vm:AccountModel,pl:Boolean,h:String,boss:Boolean) {
    fun t(p:String,e:String)=if(pl)p else e
    Heading(t("Powiadomienia","Notifications"))
    Explanation(if(boss)t("Wybierz, co wysyła ten Hold. Dotyczy wszystkich członków, także Ciebie.",
        "Choose what this Hold sends. This applies to every member, including you.")
    else t("O tym, co wysyła ten Hold, decyduje Keeper.","The Keeper decides what this Hold sends."))
    NoticeList(pl) { type,label,about ->
        NoticeRow(label,about,vm.noticeEdit(h,type.key) ?: holdSends(vm.groups,h,type),boss && !vm.outdated) { vm.setNotice(h,type.key,it) }
    }
}
