package app.questhold

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import java.time.Instant

// One thing a person can do with an open entry. "main" is the filled button, "side" stands next to it and the rest is in the menu.
internal class CardAction(val label:String,val enabled:Boolean=true,val main:Boolean=false,val side:Boolean=false,val danger:Boolean=false,val run:()->Unit)

@Composable
private fun ObligationTimer(entry:Entry,pl:Boolean,lifecycle:Lifecycle) {
    val until=entry.obligationTime().epochSecond
    fun seconds()=(until-Instant.now().epochSecond).coerceAtLeast(0)
    var left by remember(until){mutableLongStateOf(seconds())}
    LaunchedEffect(until) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while(isActive) {
                left=seconds()
                if(left==0L)break
                delay(1000)
            }
        }
    }
    Text(obligationCountdown(if(entry.state=="review")"review" else entry.kind,left,pl,true),fontSize=14.sp,
        fontWeight=FontWeight.SemiBold,color=MaterialTheme.colorScheme.primary)
}

// The opened card: everything about one entry, with its actions underneath.
@Composable
internal fun EntrySheet(vm:AccountModel,h:String,scene:BoardScene,e:Entry,actions:List<CardAction>,close:()->Unit,open:(Entry)->Unit) {
    val c=MaterialTheme.colorScheme
    val board=boardColors()
    val pl=scene.pl
    fun t(p:String,en:String)=if(pl)p else en
    val activity=LocalContext.current
    val lifecycle=(activity as MainActivity).lifecycle
    val quest=e.kind=="quest"
    val reward=e.kind=="reward"
    val timed=!quest && e.clear!=null && (e.state=="review" || e.state=="running") && e.obligationTime()!=Instant.MAX
    Dialog(onDismissRequest=close,properties=DialogProperties(usePlatformDefaultWidth=false)) {
        // Files need the activity, which a dialog replaces with its own context.
        CompositionLocalProvider(LocalContext provides activity) {
        Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() },null,onClickLabel=t("Zamknij","Close"),onClick=close),contentAlignment=Alignment.BottomCenter) {
            Column(Modifier.widthIn(max=560.dp).padding(start=16.dp,top=24.dp,end=16.dp,bottom=28.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                val shape=RoundedCornerShape(20.dp)
                Column(Modifier.weight(1f,false).fillMaxWidth().shadow(16.dp,shape).background(board.card).border(1.dp,c.outlineVariant,shape)
                    .clickable(remember { MutableInteractionSource() },null){}.verticalScroll(rememberScrollState())) {
                    Row(Modifier.fillMaxWidth().heightIn(min=52.dp),verticalAlignment=Alignment.CenterVertically) {
                        PersonMark(scene,e.recipient,RoundedCornerShape(topStart=18.dp,bottomEnd=17.dp),DpSize(52.dp,52.dp),17f)
                        Text(scene.name(e.recipient),Modifier.weight(1f).padding(horizontal=12.dp),fontSize=16.sp,fontWeight=FontWeight.Bold,maxLines=2,overflow=TextOverflow.Ellipsis)
                        val late=scene.late(e)
                        Text(scene.time(e),Modifier.widthIn(max=170.dp).padding(end=16.dp),fontSize=15.sp,lineHeight=20.sp,
                            color=if(late)c.error else c.onSurface,fontWeight=if(late)FontWeight.Bold else FontWeight.Medium)
                    }
                    Column(Modifier.fillMaxWidth().padding(start=18.dp,top=22.dp,end=18.dp,bottom=20.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        Text(scene.title(e),Modifier.semantics { heading() },fontSize=26.sp,lineHeight=33.sp,fontWeight=FontWeight.Bold)
                        if(e.clear==null)Text(t("Klucz prześle urządzenie osoby, która ma dostęp, gdy połączy się z siecią.",
                            "A device with access will send the key when it comes online."),fontSize=14.sp,lineHeight=20.sp,color=c.onSurfaceVariant)
                        val source=scene.links.source(e)
                        if(e.row.value("parent").isNotEmpty()) {
                            val label=if(reward)t("Za wykonanie","For completing") else t("Przekroczony termin","Missed deadline")
                            if(source!=null)Action(label+" · "+source.title,"right",weight=Weight.PLAIN){open(source)}
                            else Text(if(reward)t("Za wykonanie zadania","For quest completion") else t("Przekroczony termin zadania","Missed quest deadline"),fontSize=14.sp)
                        } else e.clear?.description()?.forEach { bubble ->
                            if(bubble.file!=null) key(bubble.file.value("id")) { OpenFile(vm,h,pl,bubble.file) }
                            else Text(linkedText(bubble.text),fontSize=16.sp,lineHeight=23.sp)
                        }
                        Row(Modifier.fillMaxWidth().heightIn(min=30.dp),verticalAlignment=Alignment.CenterVertically) {
                            Text(if(e.giver==scene.me)t("Od Ciebie","From you") else t("Od: ","From ")+scene.name(e.giver),Modifier.weight(1f),fontSize=14.sp,lineHeight=20.sp,color=c.onSurfaceVariant)
                            if(e.closed)Box(Modifier.padding(horizontal=6.dp,vertical=8.dp)){Stamp(stateLabel(e,pl),28)}
                        }
                        val taken=e.row.strings("volunteers")
                        if(quest && taken.isNotEmpty())DetailLine("flag",t("Podjęte: ","Taken by ")+taken.joinToString { scene.you(it) })
                        if(quest)QuestDetails(e,scene.people,scene.roles,pl)
                        if(timed)ObligationTimer(e,pl,lifecycle)
                        if(!quest && !e.closed && e.clear!=null) {
                            if(timed)DetailLine("clock",(if(e.state=="review")t("Sprzeciw do","Object by") else t("Koniec","Ends"))+" · "+localTime(e.row.value("finish"),pl))
                            if(e.state=="active")Text(e.stakeNote(e.kind,scene.me,scene::name,pl),fontSize=14.sp,lineHeight=20.sp,color=c.onSurfaceVariant)
                            if(e.state=="review")Text(when {
                                reward -> t("Odbiorca ma 14 dni na sprzeciw.","The recipient has 14 days to object.")
                                e.lasts()>0 -> t("Licznik ruszy po akceptacji lub 14 dniach bez sprzeciwu.","Starts on approval or after 14 days without objection.")
                                else -> t("Kara zostanie wykonana po akceptacji lub 14 dniach bez sprzeciwu.","Executed on approval or after 14 days without objection.")
                            },fontSize=14.sp,lineHeight=20.sp,color=c.onSurfaceVariant)
                        }
                        scene.waiting[e.id]?.let { Text(t("Czeka na połączenie · ","Waiting for a connection · ")+commandLabel("game",it,pl),fontSize=13.sp,color=c.primary) }
                    }
                    val win=e.stake("reward",scene.links)
                    val risk=e.stake("penalty",scene.links)
                    @Composable fun band(stake:Stake,kind:String,modifier:Modifier) {
                        val issued=stake.issued
                        val note=when {
                            issued!=null -> if(issued.closed)stateLabel(issued,pl) else issued.outcomeStatus(scene.me,scene.name(issued.giver),scene.now,scene.today,scene.zone,pl)
                            stake.lost -> t("Niedostępna, po terminie","Not available, overdue")
                            else -> e.stakeNote(kind,scene.me,scene::name,pl)
                        }
                        StakeBand(stake,kind=="reward",modifier,note,issued?.let { { open(it) } })
                    }
                    if(largeText()) {
                        win?.let { band(it,"reward",Modifier.fillMaxWidth().height(IntrinsicSize.Min)) }
                        risk?.let { band(it,"penalty",Modifier.fillMaxWidth().height(IntrinsicSize.Min)) }
                    } else if(win!=null || risk!=null)Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(1.dp)) {
                        win?.let { band(it,"reward",Modifier.weight(1f)) }
                        risk?.let { band(it,"penalty",Modifier.weight(1f)) }
                    }
                    if(!quest)KindBand(reward,pl)
                }
                val shown=actions.filter { it.side || it.main }
                val menu=actions-shown.toSet()
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    if(shown.isEmpty())BigButton(t("Zamknij","Close"),Modifier.weight(1f),false,click=close)
                    for(action in shown)BigButton(action.label,Modifier.weight(if(action.main)1.4f else 1f),action.main,action.enabled,click=action.run)
                    if(menu.isNotEmpty())Box {
                        var more by remember { mutableStateOf(false) }
                        Box(Modifier.size(52.dp).clip(RoundedCornerShape(14.dp)).background(board.high).clickable(role=Role.Button){more=true},contentAlignment=Alignment.Center) {
                            Icon(Icons.Default.MoreVert,t("Więcej działań","More actions"),tint=c.onSurface)
                        }
                        DropdownMenu(more,{more=false}) {
                            for(action in menu)DropdownMenuItem(text={Text(action.label,color=if(!action.enabled)c.onSurfaceVariant else if(action.danger)c.error else c.onSurface)},
                                enabled=action.enabled,onClick={more=false;action.run()})
                        }
                    }
                }
            }
        }
        }
    }
}

@Composable
internal fun KindBand(reward:Boolean,pl:Boolean) {
    val board=boardColors()
    val ink=board.ink(reward,MaterialTheme.colorScheme.error)
    Row(Modifier.fillMaxWidth().background(board.band(reward)).heightIn(min=50.dp).padding(horizontal=16.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)) {
        Glyph(if(reward)"gift" else "warn",20,ink)
        Text(if(reward)(if(pl)"Nagroda" else "Reward") else if(pl)"Kara" else "Penalty",color=ink,fontSize=15.sp,fontWeight=FontWeight.SemiBold)
    }
}
