package app.questhold

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate

@Composable
internal fun SearchQuestList(
    scene: BoardScene,
    found: List<Entry>,
    open: (Entry) -> Unit,
    card: @Composable (Entry) -> Unit,
) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = listPadding) {
        if (found.isEmpty()) item("empty") {
            Text(
                scene.t("Brak wyników", "No matches"),
                Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 16.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        items(found, key = { it.id }) { entry ->
            if (entry.closed) PastRow(scene, entry) { open(entry) } else card(entry)
        }
    }
}

@Composable
private fun GroupHeading(scene:BoardScene,group:QuestGroup) {
    val c=MaterialTheme.colorScheme
    val count=dayCount(group.items,scene)
    val ring=group.ring && group.items.isNotEmpty()
    Row(Modifier.fillMaxWidth().padding(start=if(ring)9.dp else 16.dp,top=if(group.ring)4.dp else 12.dp,end=14.dp,bottom=4.dp).semantics(mergeDescendants=true) { heading() },
        verticalAlignment=Alignment.CenterVertically) {
        if(ring)ProgressDiamond(count,Modifier.guide(Tip.COLORS).clearAndSetSemantics { contentDescription=count.spoken(scene) }) {
            val text="${count.done}/${count.total}"
            Text(text,fontSize=fixedText(if(text.length>4)13f else 17f),fontWeight=FontWeight.Bold,maxLines=1)
        }
        Text(group.name,Modifier.weight(1f).padding(start=if(ring)11.dp else 0.dp,end=8.dp),fontSize=if(group.ring && !largeText())25.sp else if(group.ring)20.sp else 17.sp,fontWeight=FontWeight.Bold)
        if(group.note.isNotEmpty())Text(group.note,fontSize=15.sp,color=c.onSurfaceVariant,maxLines=1)
    }
}

private val listPadding=PaddingValues(start=6.dp,top=8.dp,end=6.dp,bottom=12.dp)

@Composable
internal fun QuestList(scene:BoardScene,groups:List<QuestGroup>,card:@Composable (Entry,LocalDate?,Modifier)->Unit,state:LazyListState=rememberLazyListState()) {
    LazyColumn(Modifier.fillMaxSize(),state,contentPadding=listPadding) {
        for(group in groups) {
            item("group-"+(group.day ?: "")) { GroupHeading(scene,group) }
            if(group.items.isEmpty())item("empty-"+group.day) {
                Text(scene.t("Nic na ten dzień","Nothing for this day"),Modifier.padding(horizontal=16.dp,vertical=8.dp),fontSize=16.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
            items(group.items,key={it.id}) { e -> card(e,group.day,Modifier.animateItem()) }
        }
    }
}

// Closed quests by month.
@Composable
internal fun ArchiveList(scene:BoardScene,past:List<Entry>,open:(Entry)->Unit) {
    val pl=scene.pl
    var outcome by rememberSaveable { mutableStateOf("") }
    val counts=remember(past){past.groupBy { stateLabel(it,false) }}
    // The chosen state may have lost its last quest.
    val chosen=outcome.takeIf { it in counts }.orEmpty()
    val months=remember(past,chosen){archiveMonths(if(chosen=="")past else counts[chosen].orEmpty(),scene.zone)}
    LazyColumn(Modifier.fillMaxSize(),contentPadding=listPadding) {
        if(past.isEmpty())item("empty") {
            Text(scene.t("Archiwum jest puste","The archive is empty"),Modifier.fillMaxWidth().padding(vertical=28.dp),color=MaterialTheme.colorScheme.onSurfaceVariant,fontSize=16.sp,textAlign=TextAlign.Center)
        }
        if(counts.size>1)item("states") {
            Box(Modifier.padding(start=10.dp)) {
                var choose by remember { mutableStateOf(false) }
                PillButton(counts[chosen]?.first()?.let { stateLabel(it,pl) } ?: if(pl)"Wszystkie stany" else "All statuses",true){choose=true}
                HoldMenu(choose,{choose=false}) {
                    @Composable fun choice(label:String,code:String)=DropdownMenuItem(text={Text(label,fontSize=16.sp)},trailingIcon={if(chosen==code)ChosenMark()},
                        onClick={outcome=code;choose=false},modifier=Modifier.semantics { selected=chosen==code })
                    choice(if(pl)"Wszystkie stany" else "All statuses","")
                    for((code,items) in counts)choice(stateLabel(items[0],pl)+" · "+items.size,code)
                }
            }
        }
        for(month in months) {
            item("month-${month.month}"){ Box(Modifier.guide(Tip.PAST)) { GroupHeading(scene,QuestGroup(month.label(pl),month.items)) } }
            items(month.items,key={it.id}) { e -> PastRow(scene,e){open(e)} }
        }
    }
}
