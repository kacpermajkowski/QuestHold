package app.questhold

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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

// The width that keeps the longest word of a button whole. The main button is wider.
private fun CardAction.need(scale:Float)=maxOf(72f,label.split(' ').maxOf { it.length }*9.5f*scale+16)*if(main)1.4f else 1f
// One row when the words fit, otherwise the main button below the others, and in the end one button in each row.
internal fun buttonRows(actions:List<CardAction>,width:Float,scale:Float):List<List<CardAction>> {
    fun fits(row:List<CardAction>)=row.sumOf { it.need(scale).toDouble() }+8*(row.size-1)<=width
    if(actions.isEmpty() || fits(actions))return listOf(actions).filter { it.isNotEmpty() }
    val (main,side)=actions.partition { it.main }
    return (if(fits(side))listOf(side).filter { it.isNotEmpty() } else side.map { listOf(it) })+main.map { listOf(it) }
}

// The person as a colored corner of the card.
@Composable
private fun PersonTag(scene:BoardScene,person:String,modifier:Modifier=Modifier) {
    val color=scene.color(person)
    val ink=if(color==null)MaterialTheme.colorScheme.onSurfaceVariant else darkInk
    val picture=if(person.isBlank())null else facePicture(person)
    Row(modifier.clip(RoundedCornerShape(topStart=18.dp,bottomEnd=17.dp)).background(color?.soft ?: boardColors().anyone).heightIn(min=52.dp)
        .padding(start=if(picture==null)16.dp else 10.dp,top=6.dp,end=16.dp,bottom=6.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)) {
        val name=scene.you(person)
        when {
            picture!=null -> Image(picture,null,Modifier.size(32.dp).clip(CircleShape),contentScale=ContentScale.Crop)
            person.isBlank() -> Glyph("people",20,ink,true)
            else -> Text(scene.name(person).trim().take(1).uppercase(),Modifier.clearAndSetSemantics {},color=ink,fontSize=17.sp,fontWeight=FontWeight.Bold)
        }
        Text(name,Modifier.weight(1f,false),color=ink,fontSize=16.sp,lineHeight=20.sp,fontWeight=FontWeight.Bold,maxLines=2,overflow=TextOverflow.Ellipsis)
    }
}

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
internal fun EntrySheet(vm:AccountModel,h:String,scene:BoardScene,e:Entry,actions:List<CardAction>,close:()->Unit,sourceFor:Entry?=null,volunteer:(()->Unit)?=null,open:(Entry)->Unit) {
    val c=MaterialTheme.colorScheme
    val board=boardColors()
    val pl=scene.pl
    fun t(p:String,en:String)=if(pl)p else en
    val activity=LocalContext.current
    val lifecycle=(activity as MainActivity).lifecycle
    val quest=e.kind=="quest"
    val reward=e.kind=="reward"
    val large=largeText()
    val timed=!quest && e.clear!=null && (e.state=="review" || e.state=="running") && e.obligationTime()!=Instant.MAX
    Dialog(onDismissRequest=close,properties=DialogProperties(usePlatformDefaultWidth=false)) {
        // Files need the activity, which a dialog replaces with its own context.
        CompositionLocalProvider(LocalContext provides activity) {
        Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() },null,onClickLabel=t("Zamknij","Close"),onClick=close),contentAlignment=Alignment.BottomCenter) {
            Column(Modifier.widthIn(max=560.dp).padding(start=12.dp,top=20.dp,end=12.dp,bottom=20.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                val shape=RoundedCornerShape(20.dp)
                Column(Modifier.weight(1f,false).fillMaxWidth().shadow(16.dp,shape).background(board.card).border(1.dp,c.outlineVariant,shape)
                    .clickable(remember { MutableInteractionSource() },null){}.verticalScroll(rememberScrollState()).heightIn(min=300.dp)) {
                    val late=scene.late(e)
                    val time=(if(sourceFor!=null && e.row.value("deadline").isNotEmpty())localTime(e.row.value("deadline"),pl) else scene.time(e)).ifEmpty { if(e.closed || e.clear==null)"" else if(quest)t("Bez terminu","No deadline") else t("Bez daty końca","No end date") }
                    @Composable fun time(modifier:Modifier,align:TextAlign)=Text(time,modifier,fontSize=15.sp,lineHeight=20.sp,textAlign=align,
                        color=if(late)c.error else c.onSurface,fontWeight=if(late)FontWeight.Bold else FontWeight.Medium)
                    if(e.openToAll) {
                        @Composable fun label(modifier:Modifier)=Row(modifier,verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)) {
                            Glyph("people",20,board.volunteer,true)
                            Text(scene.plan(emptyList()),color=board.volunteer,fontSize=16.sp,lineHeight=20.sp,fontWeight=FontWeight.Bold)
                        }
                        val band=Modifier.fillMaxWidth().background(board.volunteerBand).heightIn(min=52.dp).padding(horizontal=16.dp,vertical=6.dp)
                        if(large)Column(band,verticalArrangement=Arrangement.spacedBy(6.dp)) {
                            label(Modifier)
                            if(time.isNotEmpty())time(Modifier,TextAlign.Start)
                        } else Row(band,verticalAlignment=Alignment.CenterVertically) {
                            label(Modifier)
                            time(Modifier.weight(1f).padding(start=10.dp),TextAlign.End)
                        }
                    } else if(large) {
                        PersonTag(scene,e.recipient)
                        if(time.isNotEmpty())time(Modifier.padding(start=16.dp,top=10.dp,end=16.dp),TextAlign.Start)
                    } else Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                        PersonTag(scene,e.recipient,Modifier.widthIn(max=170.dp))
                        time(Modifier.weight(1f).padding(start=10.dp,end=16.dp),TextAlign.End)
                    }
                    Column(Modifier.fillMaxWidth().padding(start=16.dp,top=16.dp,end=16.dp,bottom=14.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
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
                            if(e.closed && !large)Box(Modifier.padding(horizontal=6.dp,vertical=8.dp)){Stamp(stateLabel(e,pl),28)}
                        }
                        if(e.closed && large)Box(Modifier.align(Alignment.End).padding(horizontal=6.dp,vertical=14.dp)){Stamp(stateLabel(e,pl),21)}
                        if(quest)QuestFacts(e,scene.people,scene.roles,pl)
                        if(timed)ObligationTimer(e,pl,lifecycle)
                        if(!quest && !e.closed && e.clear!=null) {
                            if(timed)DetailLine("clock",(if(e.state=="review")t("Sprzeciw do","Object by") else t("Koniec","Ends"))+" · "+localTime(e.row.value("finish"),pl))
                            if(e.state=="active")Text(e.stakeNote(e.kind,scene.me,scene::name,pl),fontSize=14.sp,lineHeight=20.sp,color=c.onSurfaceVariant)
                            if(e.state=="running" && !timed)Text(e.endlessNote(scene.me,pl),fontSize=14.sp,lineHeight=20.sp,color=c.onSurfaceVariant)
                            if(e.state=="review")Text(when {
                                e.timedReward() -> t("Nagroda ruszy po akceptacji lub 14 dniach bez sprzeciwu.","The reward starts upon approval or after 14 days without objection.")
                                reward -> t("Odbiorca ma 14 dni na sprzeciw.","The recipient has 14 days to object.")
                                e.lasts()>0 -> t("Licznik ruszy po akceptacji lub 14 dniach bez sprzeciwu.","Starts on approval or after 14 days without objection.")
                                else -> t("Kara zostanie wykonana po akceptacji lub 14 dniach bez sprzeciwu.","Executed on approval or after 14 days without objection.")
                            },fontSize=14.sp,lineHeight=20.sp,color=c.onSurfaceVariant)
                        }
                        scene.waiting[e.id]?.let { Text(t("Czeka na połączenie · ","Waiting for a connection · ")+commandLabel("game",it,pl),fontSize=13.sp,color=c.primary) }
                    }
                    // The seals and the bands stay at the bottom of a short card.
                    Spacer(Modifier.weight(1f))
                    if(quest)QuestSeals(e,pl)
                    if(scene.volunteers(e))Column(Modifier.fillMaxWidth().padding(start=16.dp,end=16.dp,bottom=14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        val people=e.volunteers(scene.me)
                        Text(if(people.isEmpty())t("Kto chce to zrobić?","Who wants to do it?") else scene.plan(people),
                            color=board.volunteer,fontSize=15.sp,lineHeight=20.sp,fontWeight=FontWeight.SemiBold)
                        for(person in people)Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)) {
                            VolunteerMark(scene,person,30.dp)
                            Text(scene.you(person),fontSize=15.sp,lineHeight=20.sp)
                        }
                        Text(t("Zadanie nadal może wykonać każdy.","Anyone can still complete it."),fontSize=13.sp,lineHeight=18.sp,color=c.onSurfaceVariant)
                        if(volunteer!=null)VolunteerButton(scene,e,Modifier.fillMaxWidth(),true,volunteer)
                    }
                    if(sourceFor!=null) {
                        val won=sourceFor.kind=="reward"
                        Column(Modifier.fillMaxWidth().background(board.band(won)).padding(16.dp)) {
                            DetailLine(if(won)"gift" else "warn",if(won)t("Nagroda za wykonanie","Reward for completion") else t("Kara za przekroczenie terminu","Penalty for missing the deadline"))
                            Text(scene.title(sourceFor),fontSize=17.sp,lineHeight=22.sp,fontWeight=FontWeight.Bold)
                            Text(sourceFor.stakeNote(sourceFor.kind,scene.me,scene::name,pl),fontSize=13.sp,lineHeight=18.sp)
                        }
                    }
                    val win=if(sourceFor==null)e.stake("reward",scene.links) else null
                    val risk=if(sourceFor==null)e.stake("penalty",scene.links) else null
                    @Composable fun band(stake:Stake,kind:String,modifier:Modifier) {
                        val issued=stake.issued
                        val note=when {
                            issued!=null -> if(issued.closed)stateLabel(issued,pl) else issued.outcomeStatus(scene.me,scene.name(issued.giver),scene.now,scene.today,scene.zone,pl)
                                .ifEmpty { issued.stakeNote(kind,scene.me,scene::name,pl) }
                            stake.lost -> t("Niedostępna, po terminie","Not available, overdue")
                            else -> e.stakeNote(kind,scene.me,scene::name,pl)
                        }
                        StakeBand(stake,kind=="reward",modifier,note,issued?.let { { open(it) } },if(kind=="reward")t("Nagroda","Reward") else t("Kara","Penalty"))
                    }
                    if(large) {
                        win?.let { band(it,"reward",Modifier.fillMaxWidth().height(IntrinsicSize.Min)) }
                        risk?.let { band(it,"penalty",Modifier.fillMaxWidth().height(IntrinsicSize.Min)) }
                    } else if(win!=null || risk!=null)Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(1.dp)) {
                        win?.let { band(it,"reward",Modifier.weight(1f)) }
                        risk?.let { band(it,"penalty",Modifier.weight(1f)) }
                    }
                    if(!quest)KindBand(reward,pl)
                }
                val shown=actions.filter { sourceFor==null && (it.side || it.main) }
                val menu=actions-shown.toSet()
                @Composable fun more() {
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
                val scale=LocalDensity.current.fontScale
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val rows=buttonRows(shown,maxWidth.value-if(menu.isEmpty())0f else 60f,scale)
                    Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        if(rows.isEmpty())Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            BigButton(t("Zamknij","Close"),Modifier.weight(1f),false,click=close)
                            more()
                        }
                        rows.forEachIndexed { index,row -> Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            for(action in row)BigButton(action.label,Modifier.weight(action.need(scale)),action.main,action.enabled,click=action.run)
                            if(index==0)more()
                        } }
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
