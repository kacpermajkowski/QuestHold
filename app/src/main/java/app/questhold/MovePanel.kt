package app.questhold

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

// Places a dragged card can be dropped on: "p:" and a person, "d" and the days from today, "dn" for no deadline.
// The panel covers the columns, so it wins, and between its buttons there is nothing to hit.
internal class DropTargets {
    private val places=HashMap<String,LayoutCoordinates>()
    var board:LayoutCoordinates?=null
    fun place(key:String,at:LayoutCoordinates){places[key]=at}
    fun forget(key:String){places.remove(key)}
    fun at(point:Offset):String? {
        val root=board?.takeIf { it.isAttached } ?: return null
        val hits=places.filterValues { it.isAttached && root.localBoundingBoxOf(it).contains(point) }.keys
        return hits.find { it.startsWith("d") } ?: if(PANEL in hits)null else hits.firstOrNull()?.removePrefix("c:")
    }
    companion object { const val PANEL="panel" }
}
internal fun Modifier.drop(targets:DropTargets,key:String)=onGloballyPositioned { targets.place(key,it) }

private fun weekday(day:LocalDate,pl:Boolean)=day.format(DateTimeFormatter.ofPattern("EEE",if(pl)Locale.forLanguageTag("pl") else Locale.ENGLISH))
    .replaceFirstChar { it.titlecase() }.removeSuffix(".")

// Seven days in a row, for moving a quest and for its form. "extra" can make a button a drop target.
@Composable
internal fun DayRow(today:LocalDate,pl:Boolean,label:(LocalDate)->String,look:@Composable (Int,LocalDate)->Pair<Modifier,Color>,extra:(Int)->Modifier={Modifier},choose:(LocalDate)->Unit) {
    val shape=RoundedCornerShape(12.dp)
    Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        for(n in 0..6) {
            val day=today.plusDays(n.toLong())
            val (style,ink)=look(n,day)
            Column(Modifier.weight(1f).then(extra(n)).heightIn(min=54.dp).clip(shape).then(style).clickable(role=Role.Button){choose(day)}
                .clearAndSetSemantics { contentDescription=label(day);role=Role.Button;onClick { choose(day);true } },
                horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
                Text(if(n==0)(if(pl)"Dziś" else "Today") else weekday(day,pl),color=ink,fontSize=fixedText(12f),lineHeight=fixedText(16f),fontWeight=FontWeight.Medium,maxLines=1)
                Text(day.dayOfMonth.toString(),color=ink,fontSize=fixedText(17f),lineHeight=fixedText(21f),fontWeight=FontWeight.Bold,maxLines=1)
            }
        }
    }
}

// The days to drop a card on. It works without dragging too.
@Composable
internal fun MovePanel(scene:BoardScene,quest:Entry,over:String?,targets:DropTargets,modifier:Modifier,place:(LocalDate?)->Unit,cancel:()->Unit) {
    val c=MaterialTheme.colorScheme
    val pl=scene.pl
    val shape=RoundedCornerShape(16.dp)
    val due=quest.row.value("deadline").takeIf { it.isNotBlank() }?.let { instant(it).atZone(scene.zone).toLocalDate() }
    DisposableEffect(Unit) { onDispose { targets.forget(DropTargets.PANEL);targets.forget("dn");for(n in 0..6)targets.forget("d$n") } }
    Column(modifier.fillMaxWidth().padding(10.dp).drop(targets,DropTargets.PANEL).background(c.primaryContainer,shape).border(1.5.dp,c.primary,shape)
        .padding(start=10.dp,top=2.dp,end=10.dp,bottom=6.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text(buildAnnotatedString { append(if(pl)"Przenieś " else "Move ");withStyle(SpanStyle(fontWeight=FontWeight.Bold)){append(quest.title)} },
                Modifier.weight(1f).padding(start=4.dp),fontSize=15.sp,lineHeight=20.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
            TextButton(onClick=cancel,contentPadding=PaddingValues(horizontal=6.dp)) { Text(if(pl)"Anuluj" else "Cancel",fontSize=15.sp,fontWeight=FontWeight.Bold) }
        }
        DayRow(scene.today,pl,{ (if(pl)"Przenieś na: " else "Move to ")+dayLabel(it,scene.today,pl) },{ n,day ->
            val hit=over=="d$n"
            Modifier.background(if(hit)c.primary else c.surfaceContainer)
                .then(if(hit)Modifier.border(1.5.dp,c.primary,RoundedCornerShape(12.dp)) else Modifier.dashed(if(due==day)c.primary else c.outline,12.dp)) to
                if(hit)c.onPrimary else if(due==day)c.primary else c.onSurface
        },{ n -> Modifier.drop(targets,"d$n") }) { place(it) }
        val hit=over=="dn"
        Box(Modifier.fillMaxWidth().padding(top=4.dp).drop(targets,"dn").heightIn(min=44.dp).clip(RoundedCornerShape(12.dp))
            .background(if(hit)c.primary else Color.Transparent).clickable(role=Role.Button){place(null)}
            .semantics { contentDescription=if(pl)"Przenieś do: Bez terminu" else "Move to No deadline" },contentAlignment=Alignment.Center) {
            Text(if(pl)"Bez terminu" else "No deadline",fontSize=14.sp,fontWeight=FontWeight.SemiBold,color=if(hit)c.onPrimary else c.primary)
        }
    }
}

// Asks before a quest changes hands, and says what goes away with it.
@Composable
internal fun HandoverDialog(scene:BoardScene,ask:Handover,close:()->Unit) {
    val c=MaterialTheme.colorScheme
    val board=boardColors()
    fun t(p:String,e:String)=if(scene.pl)p else e
    val now=ask.quest.recipient
    val shape=RoundedCornerShape(14.dp)
    Dialog(onDismissRequest=close) {
        Column(Modifier.fillMaxWidth().shadow(20.dp,RoundedCornerShape(24.dp)).background(c.surfaceContainer).verticalScroll(rememberScrollState())
            .padding(start=20.dp,top=22.dp,end=20.dp,bottom=20.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth().padding(bottom=4.dp),horizontalArrangement=Arrangement.spacedBy(4.dp,Alignment.CenterHorizontally)) {
                @Composable fun face(id:String)=Column(Modifier.width(92.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                    PersonMark(scene,id,RoundedCornerShape(16.dp),DpSize(52.dp,52.dp),19f)
                    Text(scene.you(id),Modifier.padding(top=7.dp),fontSize=14.sp,lineHeight=19.sp,fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis)
                }
                face(now)
                Box(Modifier.padding(top=15.dp)){Glyph("right",22,c.onSurfaceVariant,true)}
                face(ask.person)
            }
            Text(when {
                ask.person.isBlank() -> t("Pozwolić na to każdemu?","Let anyone do it?")
                ask.person==scene.me -> t("Przejąć to zadanie?","Give it to you instead?")
                else -> t("Przekazać: ${scene.name(ask.person)}?","Give it to ${scene.name(ask.person)} instead?")
            },Modifier.fillMaxWidth().semantics { heading() },fontSize=21.sp,lineHeight=28.sp,fontWeight=FontWeight.Bold,textAlign=TextAlign.Center)
            val title="„${ask.quest.title}”"
            Text(when {
                now.isBlank() -> t("$title może teraz zrobić każdy.","Anyone can do “${ask.quest.title}” now.")
                now==scene.me -> t("$title jest teraz u Ciebie.","You have “${ask.quest.title}” now.")
                else -> t("${scene.name(now)} ma teraz $title.","${scene.name(now)} has “${ask.quest.title}” now.")
            },Modifier.fillMaxWidth(),fontSize=15.sp,lineHeight=21.sp,color=c.onSurfaceVariant,textAlign=TextAlign.Center)
            @Composable fun loss(reward:Boolean,text:String)=Row(Modifier.fillMaxWidth().background(board.band(reward),RoundedCornerShape(12.dp)).padding(horizontal=13.dp,vertical=11.dp),
                horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                Glyph(if(reward)"gift" else "warn",19,board.ink(reward,c.error))
                Text(text,Modifier.weight(1f),fontSize=14.sp,lineHeight=20.sp)
            }
            val volunteers=ask.quest.volunteers(scene.me)
            if(volunteers.isNotEmpty())Row(Modifier.fillMaxWidth().background(board.volunteerBand,RoundedCornerShape(12.dp)).padding(horizontal=13.dp,vertical=11.dp),
                horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                Glyph("hand",19,board.volunteer)
                Text(t("Zgłoszenia zostaną usunięte: ","Volunteers are removed: ")+volunteers.joinToString(", ",transform=scene::you),Modifier.weight(1f),fontSize=14.sp,lineHeight=20.sp)
            }
            ask.penalty?.let { loss(false,when {
                it.recipient==scene.me -> t("Twoja kara zostanie usunięta: ","Your penalty is removed: ")
                else -> t("Kara (${scene.name(it.recipient)}) zostanie usunięta: ","${scene.name(it.recipient)}’s penalty is removed: ")
            }+it.title) }
            if(ask.own)loss(true,t("Własne zadanie nie ma nagrody ani kary, więc zostaną usunięte.","A personal quest has no reward or penalty, so they are removed."))
            else if(ask.reward.isNotEmpty())loss(true,t("Nagroda pozostaje niedostępna: ","The reward stays unavailable: ")+ask.reward)
            Row(Modifier.fillMaxWidth().padding(top=6.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                BigButton(t("Anuluj","Cancel"),Modifier.weight(1f),false,click=close)
                BigButton(if(now.isBlank())t("Przekaż","Assign") else t("Przekaż","Reassign"),Modifier.weight(1.4f)) { close();ask.confirm() }
            }
        }
    }
}

@Composable
internal fun BigButton(label:String,modifier:Modifier,main:Boolean=true,enabled:Boolean=true,description:String=label,click:()->Unit) {
    val c=MaterialTheme.colorScheme
    Box(modifier.heightIn(min=52.dp).clip(RoundedCornerShape(14.dp)).background(if(main && enabled)c.primary else boardColors().high)
        .clickable(enabled=enabled,role=Role.Button,onClick=click).semantics { contentDescription=description }.padding(horizontal=8.dp,vertical=6.dp),contentAlignment=Alignment.Center) {
        Text(label,color=if(!enabled)c.onSurfaceVariant else if(main)c.onPrimary else c.onSurface,fontSize=16.sp,lineHeight=20.sp,
            fontWeight=if(main)FontWeight.Bold else FontWeight.SemiBold,textAlign=TextAlign.Center)
    }
}

internal class BoardMessage(val text:String,val undo:(()->Unit)?=null)

@Composable
internal fun BoardToast(message:BoardMessage,pl:Boolean,modifier:Modifier,close:()->Unit) {
    val c=MaterialTheme.colorScheme
    Row(modifier.fillMaxWidth().padding(12.dp).background(c.onSurface,RoundedCornerShape(14.dp)).heightIn(min=52.dp).padding(start=16.dp,top=4.dp,end=4.dp,bottom=4.dp)
        .semantics { liveRegion=LiveRegionMode.Polite },verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        Text(message.text,Modifier.weight(1f),color=c.surface,fontSize=15.sp,lineHeight=20.sp,maxLines=3,overflow=TextOverflow.Ellipsis)
        if(message.undo!=null)TextButton(onClick={close();message.undo.invoke()}) {
            Text(if(pl)"Cofnij" else "Undo",color=Color(if(boardColors().dark)0xFF106453 else 0xFF8DDCC1),fontSize=15.sp,fontWeight=FontWeight.Bold)
        }
    }
}
