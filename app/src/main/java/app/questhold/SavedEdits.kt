package app.questhold

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun SavedEditsRow(edits:List<SavedEdit>,pl:Boolean,enabled:Boolean,canReview:(SavedEdit)->Boolean,
                           review:(SavedEdit)->Unit,discard:(SavedEdit)->Unit) {
    if(edits.isEmpty()) return
    fun t(p:String,e:String)=if(pl)p else e
    val colors=MaterialTheme.colorScheme
    var expanded by remember { mutableStateOf(false) }
    val failed=edits.count { it.failed }
    val waiting=edits.size-failed
    TextButton(onClick={expanded=true}) {
        Text(listOfNotNull(
            if(failed>0) t("Nie zapisano","Not saved")+" ($failed)" else null,
            if(waiting>0) t("W kolejce","Queued")+" ($waiting)" else null
        ).joinToString(" · "),color=if(failed>0) colors.error else colors.primary)
    }
    if(expanded) AlertDialog(onDismissRequest={expanded=false},
        title={Text(t("Zmiany na tym urządzeniu","Changes on this device"))},
        text={LazyColumn(Modifier.heightIn(max=360.dp)) {
            items(edits,key={it.job}) { item ->
                Column(Modifier.padding(vertical=6.dp)) {
                    Text(item.title,fontWeight=FontWeight.SemiBold)
                    if(item.failed) {
                        Text(problemText(item.reason,pl),fontSize=13.sp,color=colors.error)
                        Row {
                            TextButton(enabled=enabled && canReview(item),onClick={expanded=false;review(item)}) { Text(t("Sprawdź","Review")) }
                            TextButton(enabled=enabled,onClick={expanded=false;discard(item)}) { Text(t("Odrzuć","Discard")) }
                        }
                    } else Text(t("Oczekuje na synchronizację","Waiting for sync"),fontSize=13.sp)
                }
            }
        }},
        confirmButton={TextButton(onClick={expanded=false}) { Text(t("Zamknij","Close")) }})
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
                EntryField.DESCRIPTION -> t("Opis","Description") to latest.description.snapshot()
                    .joinToString("\n") { it.file?.let { file -> "📎 "+file.value("name") } ?: it.text }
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
                EntryField.REWARD -> t("Nagroda","Reward") to latest.prize+
                    if(latest.prize.isNotBlank() && latest.validity.isNotBlank())" · ${latest.validity} "+t("dni","days") else ""
                EntryField.PENALTY -> t("Kara","Penalty") to latest.penalty+
                    if(latest.penalty.isNotBlank() && latest.duration.isNotBlank())" · "+durationLabel(latest.duration.toLong()) else ""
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
    val colors=MaterialTheme.colorScheme
    var open by remember { mutableStateOf(false) }
    TextButton(onClick={open=true}) {
        Text(t("Niezastosowane zmiany: ","Changes not applied: ")+vm.rejected,color=colors.error)
    }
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
        confirmButton={TextButton(enabled=!vm.busy,onClick={open=false;vm.dismissConflict()}) { Text(t("Rozumiem","Got it")) }},
        dismissButton={TextButton(onClick={open=false}) { Text(t("Zamknij","Close")) }})
}
