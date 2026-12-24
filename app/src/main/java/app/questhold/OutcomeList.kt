package app.questhold

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Duration
import java.time.Instant

// The rewards or penalties of the board, already narrowed to one kind, person and direction.
@Composable
internal fun OutcomeList(scene:BoardScene,kind:String,entries:List<Entry>,fresh:String,modifier:Modifier=Modifier,open:(Entry)->Unit,
    notify:(String)->Unit,settle:(Entry,ObligationAction)->Unit) {
    val c=MaterialTheme.colorScheme
    val ink=boardColors().ink(kind=="reward",c.error)
    fun t(p:String,en:String)=scene.t(p,en)
    val reward=kind=="reward"
    val groups=remember(entries,scene.me,scene.pl) {
        val (mine,others)=entries.filter { !it.closed }.sortedBy { it.obligationTime() }.partition { it.awaits(scene.me) }
        val (running,waiting)=others.partition { it.state=="running" }
        listOf(Triple("needs",t("Do decyzji","Needs you"),mine),Triple("running",t("W toku","Ongoing"),running),
            Triple("waiting",t("Oczekujące","Waiting"),waiting)).filter { it.third.isNotEmpty() }
    }
    val past=remember(entries){entries.filter { it.closed }}
    val months=remember(past,scene.zone){archiveMonths(past,scene.zone)}
    // Rewards and penalties keep their own scroll position and open archive.
    key(kind) {
        var expanded by rememberSaveable { mutableStateOf(false) }
        LazyColumn(modifier.fillMaxSize(),rememberLazyListState(),PaddingValues(start=12.dp,top=8.dp,end=12.dp,bottom=96.dp),
            verticalArrangement=Arrangement.spacedBy(7.dp)) {
            for((id,label,list) in groups) {
                item("group-$id") {
                    Row(Modifier.fillMaxWidth().padding(start=4.dp,top=4.dp,end=4.dp).semantics(mergeDescendants=true) { heading() }) {
                        val color=if(id=="needs")ink else c.onSurface
                        Text(label,Modifier.weight(1f),fontSize=16.sp,lineHeight=22.sp,fontWeight=FontWeight.Bold,color=color)
                        Text(list.size.toString(),fontSize=14.sp,lineHeight=22.sp,fontWeight=FontWeight.Bold,color=color)
                    }
                }
                items(list,key={it.id}) { e -> OutcomeCard(scene,e,e.id==fresh,Modifier.animateItem(),{open(e)},notify){settle(e,it)} }
            }
            if(groups.isEmpty())item("empty") {
                Text(if(reward)t("Brak aktywnych nagród","No active rewards") else t("Brak aktywnych kar","No active penalties"),
                    Modifier.fillMaxWidth().padding(horizontal=8.dp,vertical=28.dp),fontSize=15.sp,lineHeight=21.sp,color=c.onSurfaceVariant,textAlign=TextAlign.Center)
            }
            if(past.isNotEmpty()) {
                item("past") {
                    Row(Modifier.fillMaxWidth().heightIn(min=48.dp).clip(RoundedCornerShape(12.dp)).clickable(role=Role.Button){expanded=!expanded}
                        .semantics { stateDescription=if(expanded)t("Rozwinięte","Expanded") else t("Zwinięte","Collapsed") }
                        .padding(horizontal=4.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        Text((if(reward)t("Wykorzystane nagrody","Used rewards") else t("Zakończone kary","Past penalties"))+" (${past.size})",
                            Modifier.weight(1f),fontSize=14.sp,lineHeight=20.sp,fontWeight=FontWeight.SemiBold,color=c.onSurfaceVariant)
                        Glyph(if(expanded)"up" else "down",16,c.onSurfaceVariant)
                    }
                }
                if(expanded)for(month in months) {
                    item("month-${month.month}"){Text(month.label(scene.pl),Modifier.padding(start=4.dp,top=4.dp).semantics { heading() },
                        fontSize=13.sp,lineHeight=18.sp,color=c.onSurfaceVariant)}
                    items(month.items,key={it.id}) { e -> PastRow(scene,e){open(e)} }
                }
            }
        }
    }
}

@Composable
private fun OutcomeCard(scene:BoardScene,e:Entry,fresh:Boolean,modifier:Modifier,open:()->Unit,notify:(String)->Unit,settle:(ObligationAction)->Unit) {
    val c=MaterialTheme.colorScheme
    val board=boardColors()
    fun t(p:String,en:String)=scene.t(p,en)
    val reward=e.kind=="reward"
    val live=e.state=="running"
    val review=e.state=="review"
    val ink=board.ink(reward,c.error)
    val mode=e.starts().ifBlank { if(reward)"them" else "me" }
    val redeemed=reward && mode=="them"
    val name=scene.you(if(mode=="them")e.recipient else e.giver)
    val title=scene.title(e)
    val idle=scene.idle(e)
    val large=largeText()
    val full=Modifier.fillMaxWidth()
    val shape=RoundedCornerShape(15.dp)
    val end=e.obligationTime()
    val left=if(end==Instant.MAX)null else Duration.between(scene.now,end).seconds
    val minutes=e.lasts().toLong()
    val primary=e.primaryAction(scene.me,scene.keeper,scene.retry)
    val decides=review && e.clear!=null && (primary!=null || scene.keeper)
    val locked=e.state=="active" && e.clear!=null && primary==null

    @Composable fun button(size:Modifier) {
        if(locked) {
            Box(Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)).background(c.surface).clickable(role=Role.Button) {
                notify(if(redeemed)t("Tylko $name może odebrać nagrodę.","Only $name can redeem this reward.")
                    else t("$name wybiera moment rozpoczęcia.","$name decides when this starts."))
            }.semantics { contentDescription=t("Dlaczego zablokowano?","Why is this locked?")+" · "+title },contentAlignment=Alignment.Center) {
                Glyph("lock",21,c.onSurfaceVariant,true)
            }
            return
        }
        if(!decides && primary==null)return
        val label=if(decides || primary==null)t("Rozpatrz","Review") else primary.label(scene.pl)
        Box(size.heightIn(min=44.dp).clip(RoundedCornerShape(11.dp)).background(if(idle)ink else c.surfaceContainer)
            .clickable(enabled=idle,role=Role.Button) {
                when {
                    decides || primary==null -> open()
                    !live && left!=null && left<=0 -> notify(t("Termin minął. Oczekiwanie na aktualizację.","Deadline passed. Awaiting update."))
                    else -> settle(primary)
                }
            }.semantics { contentDescription="$label · $title" }.padding(horizontal=14.dp,vertical=6.dp),contentAlignment=Alignment.Center) {
            Text(label,fontSize=14.sp,lineHeight=18.sp,fontWeight=FontWeight.Bold,textAlign=TextAlign.Center,color=if(idle)c.surface else c.onSurfaceVariant)
        }
    }
    @Composable fun note(text:String)=Text(text,fontSize=13.sp,lineHeight=18.sp,color=c.onSurfaceVariant)

    Column(modifier.fillMaxWidth().clip(shape).background(board.band(reward)).border(1.5.dp,if(fresh)c.primary else board.edge,shape)
        .clickable(role=Role.Button,onClickLabel=t("Pokaż szczegóły","Show details"),onClick=open)
        .padding(start=12.dp,top=11.dp,end=12.dp,bottom=12.dp),verticalArrangement=Arrangement.spacedBy(9.dp)) {
        Row(full,verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            PersonMark(scene,e.recipient,CircleShape,DpSize(26.dp,26.dp),11f,Modifier.clearAndSetSemantics {})
            Text(scene.you(e.giver)+" → "+scene.you(e.recipient),Modifier.weight(1f),fontSize=13.sp,lineHeight=18.sp,color=c.onSurfaceVariant,
                maxLines=2,overflow=TextOverflow.Ellipsis)
            Box(Modifier.semantics { contentDescription=if(reward)t("Nagroda","Reward") else t("Kara","Penalty") }){Glyph(if(reward)"gift" else "warn",20,ink)}
        }
        Row(full,verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f)) {
                Text(title,fontSize=18.sp,lineHeight=24.sp,fontWeight=FontWeight.Bold,maxLines=4,overflow=TextOverflow.Ellipsis)
                val span=if(left==null)"" else obligationCountdown(e.kind,left,scene.pl,false).substringAfter(" · ")
                Text(when {
                    left==null -> if(live)t("Bez końca","No set end") else t("Bez terminu","No deadline")
                    left<=0 -> span
                    live -> if(reward)t("Do końca nagrody: $span","Reward ends in $span") else t("Do końca kary: $span","Penalty ends in $span")
                    review -> t("Czas na sprzeciw: $span","Time to object: $span")
                    redeemed -> t("Czas na odbiór: $span","Time left to redeem: $span")
                    else -> t("Czas na rozpoczęcie: $span","Time left to start: $span")
                },fontSize=14.sp,lineHeight=20.sp,fontWeight=FontWeight.Medium,color=ink)
            }
            if(!large)button(Modifier.widthIn(max=150.dp))
        }
        val total=if(live)minutes else if(review)14*DAY else e.cfg.optLong("validDays")*DAY
        if(left!=null && total>0)Box(full.height(5.dp).clip(RoundedCornerShape(5.dp)).background(ink.copy(alpha=.16f))) {
            Box(Modifier.fillMaxWidth((left/(60f*total)).coerceIn(0f,1f)).fillMaxHeight().background(ink))
        }
        // How long it lasts and who starts it no longer matter once it runs.
        if(!live)Column(full) {
            val requested=e.row.optBoolean("requested")
            if(review || requested)Text(if(review)t("Do rozpatrzenia","In review") else t("Prośba","Requested"),
                Modifier.padding(bottom=4.dp).background(c.tertiaryContainer,RoundedCornerShape(8.dp)).padding(horizontal=8.dp,vertical=3.dp),
                fontSize=12.sp,lineHeight=16.sp,fontWeight=FontWeight.Bold,color=c.onTertiaryContainer)
            val single=redeemed && !e.timedReward() || !reward && e.starts().isEmpty() && minutes==0L
            val length=if(single)t("jednorazowo","one-time") else if(minutes>0)spanLabel(minutes,scene.pl) else t("bez końca","no end")
            note((if(redeemed)t("Po odbiorze: ","Once redeemed: ") else t("Po rozpoczęciu: ","Once started: "))+length)
            note(if(mode=="now")t("Uruchomienie: od razu","Activation: instant")
                else t("Uruchamia: ","Started by: ")+(if(mode=="them")t("odbiorca","recipient") else t("przyznający","giver"))+" · "+name)
        }
        if(large)button(full)
        scene.waiting[e.id]?.let { Text(t("Czeka na połączenie · ","Waiting for a connection · ")+commandLabel("game",it,scene.pl),
            fontSize=13.sp,lineHeight=18.sp,color=c.primary) }
    }
}
