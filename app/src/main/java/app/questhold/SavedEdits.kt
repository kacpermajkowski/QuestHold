package app.questhold

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Changes the server refused. Those still waiting already appear in the list.
@Composable
internal fun SavedEditsRow(edits:List<SavedEdit>,pl:Boolean,enabled:Boolean,canReview:(SavedEdit)->Boolean,
                           review:(SavedEdit)->Unit,discard:(SavedEdit)->Unit) {
    if(edits.isEmpty()) return
    fun t(p:String,e:String)=if(pl)p else e
    val colors=MaterialTheme.colorScheme
    var expanded by remember { mutableStateOf(false) }
    Action(t("Nie zapisano","Not saved")+" (${edits.size})",weight=Weight.TONE,danger=true,modifier=Modifier.padding(horizontal=12.dp)){expanded=true}
    if(expanded) AlertDialog(onDismissRequest={expanded=false},
        title={Text(t("Zmiany na tym urządzeniu","Changes on this device"))},
        text={LazyColumn(Modifier.heightIn(max=360.dp)) {
            items(edits,key={it.job}) { item ->
                Column(Modifier.padding(vertical=6.dp)) {
                    Text(item.title,fontWeight=FontWeight.SemiBold)
                    Text(problemText(item.reason,pl),fontSize=13.sp,color=colors.error)
                    Row {
                        Action(t("Sprawdź","Review"),enabled=enabled && canReview(item),weight=Weight.TONE){expanded=false;review(item)}
                        OtherAnswer(t("Odrzuć","Discard"),enabled,true){expanded=false;discard(item)}
                    }
                }
            }
        }},
        confirmButton={OtherAnswer(t("Zamknij","Close")){expanded=false}})
}

// Forms put away for later, above the board. A tap continues one.
@Composable
internal fun KeptDraftsRow(drafts:List<KeptDraft>,pl:Boolean,enabled:(KeptDraft)->Boolean,open:(KeptDraft)->Unit,discard:(KeptDraft)->Unit) {
    if(drafts.isEmpty()) return
    fun t(p:String,e:String)=if(pl)p else e
    val colors=MaterialTheme.colorScheme
    val shape=RoundedCornerShape(24.dp)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal=12.dp,vertical=4.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        for(item in drafts)key(item.id) {
            val name=item.title.ifEmpty { t("Bez nazwy","Untitled") }
            Row(Modifier.clip(shape).background(colors.surfaceContainer).dashed(colors.outline.copy(alpha=.6f),24.dp,2.dp)
                .clickable(enabled=enabled(item),role=Role.Button,onClickLabel=t("Otwórz szkic","Open draft")){open(item)}.padding(start=16.dp),verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.widthIn(max=200.dp).padding(vertical=5.dp)) {
                    Text(if(item.entry.isBlank())t("Szkic","Draft") else t("Szkic zmian","Draft changes"),color=colors.onSurfaceVariant,fontSize=12.sp,lineHeight=16.sp,maxLines=1)
                    Text(name,fontSize=14.sp,lineHeight=19.sp,fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis)
                }
                IconButton(onClick={discard(item)},modifier=Modifier.semantics { contentDescription=t("Odrzuć szkic: ","Discard draft: ")+name }) { Glyph("close",15,colors.onSurfaceVariant,true) }
            }
        }
    }
}

@Composable
internal fun LatestVersion(draft:EntryDraft,latest:EntryDraft,people:Map<String,String>,roles:Map<String,String>,
                           units:Map<String,String>,pl:Boolean) {
    fun t(p:String,e:String)=if(pl)p else e
    val none=t("brak","none")
    val changes=draft.differences(latest)
    Panel {
        Text(if(changes.isEmpty())t("Zmiany są już w najnowszej wersji.","The latest version already has these changes.")
            else t("Zapis zastąpi te wartości z najnowszej wersji:","Saving replaces these values from the latest version:"),
            fontSize=13.sp,fontWeight=FontWeight.SemiBold)
        for(field in changes) {
            val (label,value)=when(field) {
                EntryField.TITLE -> t("Nazwa","Name") to latest.title
                EntryField.DESCRIPTION -> t("Opis","Description") to latest.description.trim()
                EntryField.GIVER -> t("Od","From") to (people[latest.giver] ?: "?")
                EntryField.QUESTEE -> t("Wykonawca","Questee") to
                    if(latest.target.isBlank())t("Dowolny","Anyone") else people[latest.target] ?: "?"
                EntryField.VISIBILITY -> t("Widoczność","Visibility") to when(latest.visibility) {
                    "all" -> t("Wszyscy","Everyone")
                    "private" -> t("Prywatne","Private")
                    else -> roles[latest.role] ?: t("Rola","Role")
                }
                EntryField.DEADLINE -> t("Termin","Deadline") to localTime(latest.deadline,pl)+
                    if(latest.deadline.isNotBlank() && latest.fail)t(" · automatyczna porażka"," · fails automatically") else ""
                EntryField.REPEAT -> t("Powtarzaj","Repeat") to if(latest.unit.isBlank())units.getValue("")
                    else units[latest.unit]+" · ${latest.every} · "+if(latest.schedule=="after")t("Po zamknięciu","After closing") else t("O stałej porze","On a fixed schedule")
                EntryField.REMINDERS -> t("Przypomnienia","Reminders") to latest.alarms.joinToString { it.reminderLabel(pl) }
            }
            Text("$label: "+value.ifBlank { none },fontSize=13.sp,lineHeight=18.sp)
        }
    }
}

@Composable
internal fun RejectedChanges(vm:AccountModel,pl:Boolean) {
    fun t(p:String,e:String)=if(pl)p else e
    var open by remember { mutableStateOf(false) }
    Action(t("Niezastosowane zmiany: ","Changes not applied: ")+vm.rejected,weight=Weight.TONE,danger=true,modifier=Modifier.padding(horizontal=12.dp)){open=true}
    if(open) AlertDialog(onDismissRequest={open=false},
        title={Text(t("Serwer nie przyjął zmian","The server did not accept these changes"))},
        text={LazyColumn(Modifier.heightIn(max=360.dp)) {
            if(vm.rejections.isEmpty()) item { Text(t("Szczegóły są niedostępne.","Details are unavailable.")) }
            items(vm.rejections.asReversed()) { item ->
                val hold=vm.groups.rows("holds").find { it.value("id")==item.hold }?.value("title").orEmpty()
                Column(Modifier.padding(vertical=6.dp)) {
                    Text(listOf(commandLabel(item.kind,item.command,pl),item.title,hold).filter { it.isNotBlank() }.joinToString(" · "),
                        fontWeight=FontWeight.SemiBold)
                    Text(problemText(item.reason,pl),fontSize=13.sp,lineHeight=18.sp)
                }
            }
        }},
        confirmButton={MainAnswer(t("Rozumiem","Got it"),!vm.busy){open=false;vm.dismissConflict()}},
        dismissButton={OtherAnswer(t("Zamknij","Close")){open=false}})
}
