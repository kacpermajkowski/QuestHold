package app.questhold

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Duration
import java.time.Instant

@Composable
internal fun OutcomeDrawers(scene:BoardScene,entries:List<Entry>,query:String,given:Boolean,choose:(Boolean)->Unit,
    expanded:String,expand:(String)->Unit,creates:(String)->Boolean,add:(String)->Unit,info:(Entry)->Unit,
    notify:(String)->Unit,start:(Entry)->Unit) {
    val c=MaterialTheme.colorScheme
    val board=boardColors()
    fun t(p:String,en:String)=scene.t(p,en)
    val types=mapOf("reward" to t("Nagrody","Rewards"),"penalty" to t("Kary","Penalties"))
    val groups=remember(entries,scene.me,query,scene.people) {
        entries.filter { it.kind!="quest" && !it.closed && it.matchesSearch(query,scene.people,scene.links) }
            .groupBy { it.giver==scene.me }.mapValues { (sent,list) ->
                list.filter { sent || it.recipient==scene.me }.sortedBy { it.state=="running" }
            }
    }
    val selected=groups[given].orEmpty()
    val full=Modifier.fillMaxWidth()
    Column(Modifier.fillMaxSize().padding(horizontal=10.dp)) {
        Row(full.heightIn(min=56.dp),verticalAlignment=Alignment.CenterVertically) {
            Text(t("Nagrody i kary","Rewards & penalties"),Modifier.weight(1f).semantics { heading() },fontSize=23.sp,lineHeight=29.sp,fontWeight=FontWeight.Bold)
            val allowed=types.keys.filter(creates)
            if(allowed.isNotEmpty())Box {
                var menu by remember { mutableStateOf(false) }
                FilledIconButton({if(allowed.size==1)add(allowed.first()) else menu=true},Modifier.size(48.dp)
                    .semantics { contentDescription=t("Przyznaj nagrodę lub karę","Give reward or penalty") },shape=RoundedCornerShape(14.dp)) { Glyph("plus",22) }
                DropdownMenu(menu,{menu=false}) {
                    for(k in allowed)DropdownMenuItem(text={Text(if(k=="reward")t("Nagroda","Reward") else t("Kara","Penalty"))},
                        leadingIcon={Glyph(if(k=="reward")"gift" else "warn")},onClick={menu=false;add(k)})
                }
            }
        }
        Row(full.padding(vertical=6.dp).background(c.surfaceContainer,RoundedCornerShape(16.dp)).padding(4.dp)) {
            for(sent in listOf(false,true)) {
                val on=sent==given
                val label=if(sent)t("Przyznane","Given") else t("Otrzymane","Received")
                Text((if(sent)"↗ " else "↙ ")+label+"  "+groups[sent].orEmpty().size,
                    Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(if(on)c.primary else Color.Transparent)
                        .selectable(on,role=Role.Tab){choose(sent)}.heightIn(min=48.dp).wrapContentHeight().padding(4.dp),
                    color=if(on)c.onPrimary else c.onSurfaceVariant,textAlign=androidx.compose.ui.text.style.TextAlign.Center,
                    fontSize=15.sp,lineHeight=20.sp,fontWeight=FontWeight.SemiBold)
            }
        }
        key(given,expanded,query) {
            LazyColumn(Modifier.weight(1f),contentPadding=PaddingValues(bottom=64.dp)) {
                for((kind,label) in types) {
                    val reward=kind=="reward"
                    val list=selected.filter { it.kind==kind }
                    val running=list.count { it.state=="running" }
                    val waiting=list.size-running
                    val open=expanded==kind
                    val ink=board.ink(reward,c.error)
                    val bg=board.band(reward)
                    item(kind) {
                        Row(full.padding(top=5.dp).clip(RoundedCornerShape(16.dp,16.dp,if(open)0.dp else 16.dp,if(open)0.dp else 16.dp))
                            .background(bg).clickable(role=Role.Button){expand(if(open)"" else kind)}.padding(horizontal=12.dp,vertical=10.dp),
                            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                            Glyph(if(reward)"gift" else "warn",30,ink)
                            Column(Modifier.weight(1f)){
                                Text(label,Modifier.semantics { heading() },color=ink,fontSize=19.sp,fontWeight=FontWeight.Bold)
                                Text(t("Oczekujące: $waiting · W toku: $running","$waiting waiting · $running ongoing"),fontSize=13.sp,lineHeight=17.sp,color=c.onSurfaceVariant)
                            }
                            Glyph(if(open)"up" else "down",21,ink)
                        }
                    }
                    if(open) {
                        if(list.isEmpty())item { Text(if(query.isNotBlank())t("Brak wyników","No matches") else t("Brak aktywnych wpisów","No active entries"),
                            full.background(bg,RoundedCornerShape(bottomStart=16.dp,bottomEnd=16.dp)).padding(12.dp),color=c.onSurfaceVariant) }
                        itemsIndexed(list,key={_,e->e.id}) { index,e ->
                            OutcomeRow(scene,e,index==list.lastIndex,info,notify,start)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OutcomeRow(scene:BoardScene,e:Entry,last:Boolean,info:(Entry)->Unit,notify:(String)->Unit,start:(Entry)->Unit) {
    val c=MaterialTheme.colorScheme
    val board=boardColors()
    fun t(p:String,en:String)=scene.t(p,en)
    val reward=e.kind=="reward"
    val live=e.state=="running"
    val review=e.state=="review"
    val ink=board.ink(reward,c.error)
    val bg=if(!live)board.band(reward) else if(reward)Color(if(board.dark)0xFF4A4026 else 0xFFF9EDC9)
        else Color(if(board.dark)0xFF4B332F else 0xFFFAE3DE)
    val mode=e.starts().ifBlank { if(reward)"them" else "me" }
    val actor=if(mode=="them")e.recipient else e.giver
    val other=if(e.recipient==scene.me)e.giver else e.recipient
    val name=scene.you(actor)
    val title=scene.title(e)
    val primary=e.primaryAction(scene.me,scene.keeper,scene.retry)
    val enabled=primary==ObligationAction.START || primary==ObligationAction.REDEEM || primary==ObligationAction.EXECUTE
    val large=largeText()
    val full=Modifier.fillMaxWidth()
    val end=e.obligationTime()
    val left=if(end==Instant.MAX)null else Duration.between(scene.now,end).seconds
    val minutes=e.lasts().toLong()
    val bottom=if(last)16.dp else 0.dp
    Column(full.clip(RoundedCornerShape(bottomStart=bottom,bottomEnd=bottom)).background(bg).drawBehind {
        if(live)drawRect(ink,size=Size(4.dp.toPx(),size.height))
    }) {
        HorizontalDivider(color=ink.copy(alpha=.19f))
        Column(full.padding(horizontal=12.dp,vertical=8.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
            Row(full,verticalAlignment=Alignment.CenterVertically) {
                if(!large) {
                    Face(other,scene.name(other),32)
                    Spacer(Modifier.width(8.dp))
                }
                Column(Modifier.weight(1f).padding(end=4.dp)){
                    Text(title,fontSize=15.sp,lineHeight=19.sp,fontWeight=FontWeight.Bold,maxLines=4,overflow=TextOverflow.Ellipsis)
                    Text(scene.you(e.giver)+" → "+scene.you(e.recipient),fontSize=12.sp,lineHeight=17.sp,color=c.onSurfaceVariant)
                }
                if(!live && !review && e.clear!=null){
                    val description=if(enabled)primary!!.label(scene.pl) else t("Dlaczego zablokowano?","Why is this locked?")
                    Box(Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)).background(if(enabled)c.primary else c.surface)
                        .clickable(enabled=scene.idle(e),role=Role.Button){
                            when {
                                !enabled -> notify(if(reward && mode=="them")t("Tylko $name może odebrać nagrodę.","Only $name can redeem this reward.")
                                    else t("$name wybiera moment rozpoczęcia.","$name decides when this starts."))
                                left!=null && left<=0 -> notify(t("Termin minął. Oczekiwanie na aktualizację.","Deadline passed. Awaiting update."))
                                else -> start(e)
                            }
                        }.semantics { contentDescription="$description · $title" },contentAlignment=Alignment.Center){
                        Glyph(if(enabled)"play" else "lock",21,if(enabled)c.onPrimary else c.onSurfaceVariant,true)
                    }
                }
                IconButton({info(e)},Modifier.semantics { contentDescription=t("Informacje: ","Information: ")+title }){Glyph("info",22,ink)}
            }
            @Composable fun caption(text:String)=Text(text,fontSize=12.sp,lineHeight=16.sp,color=c.onSurfaceVariant)
            @Composable fun value(text:String,icon:String,highlight:Boolean=false){
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)){
                    Glyph(icon,16,ink)
                    Text(text,fontSize=if(highlight)20.sp else 13.sp,lineHeight=if(highlight)25.sp else 18.sp,
                        color=if(highlight)ink else c.onSurface,fontWeight=FontWeight.SemiBold)
                }
            }
            @Composable fun timers(modifier:Modifier){
                Column(modifier){
                    caption(when {
                        live && left==null -> t("Data końca","End date")
                        live -> if(reward)t("Do końca nagrody","Reward ends in") else t("Do końca kary","Penalty ends in")
                        review -> t("Czas na sprzeciw","Time to object")
                        reward && mode=="them" -> t("Czas na odbiór","Time left to redeem")
                        else -> t("Czas na rozpoczęcie","Time left to start")
                    })
                    val text=if(left==null) { if(live)t("Bez końca","No set end") else t("Bez terminu","No deadline") }
                        else obligationCountdown(e.kind,left,scene.pl,false).substringAfter(" · ")
                    value(text,if(live)"clock" else "time",live && left!=null)
                    val total=if(live)minutes else if(review)14*DAY else e.cfg.optLong("validDays")*DAY
                    if(left!=null && total>0)Box(full.padding(top=5.dp,end=18.dp).height(4.dp).clip(RoundedCornerShape(4.dp)).background(ink.copy(alpha=.16f))){
                        Box(Modifier.fillMaxWidth((left/(60f*total)).coerceIn(0f,1f)).fillMaxHeight().background(ink))
                    }
                    if(!live){
                        Spacer(Modifier.height(6.dp))
                        val single=reward && mode=="them" && !e.timedReward() || !reward && e.starts().isEmpty() && minutes==0L
                        caption(if(reward && mode=="them")t("Po odbiorze","Lasts once redeemed") else t("Po rozpoczęciu","Lasts once started"))
                        value(if(single)t("Jednorazowo","One-time") else if(minutes>0)spanLabel(minutes,scene.pl) else t("Bez końca","No end"),"clock")
                    }
                }
            }
            @Composable fun status(modifier:Modifier){
                Column(modifier){
                    caption(t("Stan","Status"))
                    Text(when {
                        live -> t("W toku","Ongoing")
                        review -> t("Do rozpatrzenia","In review")
                        e.row.optBoolean("requested") -> t("Prośba","Requested")
                        else -> t("Oczekuje","Waiting")
                    },Modifier.background(if(live)c.primary else c.tertiaryContainer,RoundedCornerShape(8.dp)).padding(horizontal=8.dp,vertical=3.dp),
                        fontSize=12.sp,lineHeight=16.sp,fontWeight=FontWeight.Bold,color=if(live)c.onPrimary else c.onTertiaryContainer)
                    Spacer(Modifier.height(6.dp))
                    caption(t("Uruchomienie","Activation"))
                    if(mode=="now")value(t("Od razu","Instant"),"instant")
                    else value((if(mode=="them")t("Odbiorca","Recipient") else t("Przyznający","Giver"))+" · "+name,"people")
                }
            }
            if(large){timers(full);status(full)}
            else Row(full.height(IntrinsicSize.Min),verticalAlignment=Alignment.CenterVertically){
                timers(Modifier.weight(1.08f).padding(end=6.dp))
                VerticalDivider(color=ink.copy(alpha=.2f))
                status(Modifier.weight(1f).padding(start=12.dp))
            }
            scene.waiting[e.id]?.let { caption(t("Czeka na połączenie · ","Waiting for a connection · ")+commandLabel("game",it,scene.pl)) }
        }
    }
}
