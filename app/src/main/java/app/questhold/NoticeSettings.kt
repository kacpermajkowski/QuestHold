package app.questhold

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@Composable
private fun NoticeList(pl:Boolean,row:@Composable (NoticeType,String,String)->Unit) {
    NoticeGroup.entries.forEach { group ->
        Panel {
        Row(Modifier.fillMaxWidth().padding(bottom=2.dp).semantics { heading() },
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            Glyph(group.symbol,21,MaterialTheme.colorScheme.quiet,true)
            RowName(if(pl)group.pl else group.en)
        }
        NoticeType.entries.filter { it.group==group }.forEach { row(it,if(pl)it.pl else it.en,if(pl)it.plNote else it.enNote) }
        }
    }
}

// Everyone sees what the Hold sends. Only the Keeper can change it.
@Composable
internal fun HoldNotices(vm:AccountModel,pl:Boolean,h:String,boss:Boolean) {
    fun t(p:String,e:String)=if(pl)p else e
    Heading(t("Powiadomienia","Notifications"))
    Note(if(boss)t("Wybierz, co wysyła ten Dom. Dotyczy wszystkich członków, także Ciebie.",
        "Choose what this House sends. This applies to every member, including you.")
    else t("O tym, co wysyła ten Dom, decyduje Gospodarz.","The Host decides what this House sends."))
    // The text starts under the group name.
    NoticeList(pl) { type,label,about ->
        Toggle(label,vm.noticeEdit(h,type.key) ?: holdSends(vm.groups,h,type),boss && !vm.outdated,about,Modifier.heightIn(min=56.dp).padding(start=33.dp)) { vm.setNotice(h,type.key,it) }
    }
}
