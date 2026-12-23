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

@Composable
internal fun ProfileNotices(vm:AccountModel,pl:Boolean) {
    fun t(p:String,e:String)=if(pl)p else e
    val choices=NoticeChoices(vm.groups)
    Heading(t("Powiadomienia","Notifications"))
    Explanation(t("Dotyczy wszystkich Holdów i Twoich urządzeń. To, co tu wyłączysz, nie przyjdzie z żadnego Holdu.",
        "Applies to all Holds and your devices. Anything you turn off here won’t arrive from any Hold."))
    NoticeList(pl) { type,label,about ->
        NoticeRow(label,about,vm.noticeEdit("receive","",type.key) ?: choices.profile(type.key),!vm.outdated) { vm.setNotice("receive","",type.key,it) }
    }
}

@Composable
internal fun HoldNotices(vm:AccountModel,pl:Boolean,h:String,boss:Boolean) {
    fun t(p:String,e:String)=if(pl)p else e
    val choices=NoticeChoices(vm.groups,h)
    var whole by remember(h,boss) { mutableStateOf(false) }
    Heading(t("Powiadomienia","Notifications"))
    if(boss) FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        FilterChip(!whole,{whole=false},{Text(t("Dla mnie","For me"))})
        FilterChip(whole,{whole=true},{Text(t("Dla całego Holdu","For the whole Hold"))})
    }
    if(whole) {
        Explanation(t("Wybierz, co wysyła ten Hold. Wyłączonych powiadomień nie dostanie nikt.",
            "Choose what this Hold sends. Nobody receives what you turn off."))
        NoticeList(pl) { type,label,about ->
            NoticeRow(label,about,vm.noticeEdit("send",h,type.key) ?: choices.sent(type.key),!vm.outdated) { vm.setNotice("send",h,type.key,it) }
        }
    } else {
        Explanation(t("Tylko ten Hold. Powiadomienie przychodzi, gdy Hold je wysyła, a Ty masz je włączone tutaj i w profilu.",
            "This Hold only. A notification arrives when the Hold sends it and you have it on both here and in your profile."))
        NoticeList(pl) { type,label,about ->
            val blocked=when {
                !choices.sent(type.key) -> t("Ten Hold tego nie wysyła","This Hold doesn’t send this")
                !choices.profile(type.key) -> t("Wyłączone w profilu","Off in your profile")
                else -> ""
            }
            NoticeRow(label,blocked.ifEmpty { about },blocked.isEmpty() && (vm.noticeEdit("receive",h,type.key) ?: choices.here(type.key)),
                blocked.isEmpty() && !vm.outdated) { vm.setNotice("receive",h,type.key,it) }
        }
    }
}
