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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.Role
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

// Places a dragged card can be dropped on: "p:" and a person, "d" and the days from today, "dn" for no deadline,
// "m:" and 1 or -1 for the arrows, which only turn the month.
// The panel covers the columns, so it wins, and between its buttons there is nothing to hit.
internal class DropTargets {
    private val places=HashMap<String,LayoutCoordinates>()
    var board:LayoutCoordinates?=null
    // Told whenever a place is laid out.
    var placed:((String)->Unit)?=null
    fun place(key:String,at:LayoutCoordinates){places[key]=at;placed?.invoke(key)}
    fun box(key:String):Rect? {
        val root=board?.takeIf { it.isAttached } ?: return null
        return places[key]?.takeIf { it.isAttached }?.let { root.localBoundingBoxOf(it) }
    }
    fun forget(key:String){places.remove(key)}
    fun at(point:Offset):String? {
        val root=board?.takeIf { it.isAttached } ?: return null
        val hits=places.filterValues { it.isAttached && root.localBoundingBoxOf(it).contains(point) }.keys
        return hits.find { it.startsWith("d") } ?: if(PANEL in hits)null else hits.firstOrNull()?.removePrefix("c:")
    }
    companion object { const val PANEL="panel";const val MONTH="m:" }
}
internal fun Modifier.drop(targets:DropTargets,key:String)=onGloballyPositioned { targets.place(key,it) }

private fun weekday(day:LocalDate,pl:Boolean)=day.format(DateTimeFormatter.ofPattern("EEE",if(pl)Locale.forLanguageTag("pl") else Locale.ENGLISH))
    .replaceFirstChar { it.titlecase() }.removeSuffix(".")

// A place to drop on. It fills under the finger, and a ring marks where the quest is now.
@Composable
private fun Modifier.dropSpot(hit:Boolean,now:Boolean,radius:Dp):Modifier {
    val fill=if(hit)MaterialTheme.colorScheme.primary else pillColor()
    val shape=RoundedCornerShape(radius)
    return if(now && !hit)border(RING,MaterialTheme.colorScheme.primary,shape).drawBehind {
        val edge=(RING+GAP).toPx()
        drawRoundRect(fill,Offset(edge,edge),androidx.compose.ui.geometry.Size(size.width-2*edge,size.height-2*edge),CornerRadius(radius.toPx()-edge))
    } else background(fill,shape)
}

// The days to drop a card on. It works without dragging too.
@Composable
internal fun MovePanel(scene:BoardScene,quest:Entry,over:String?,targets:DropTargets,modifier:Modifier,place:(LocalDate?)->Unit,cancel:()->Unit) {
    val c=MaterialTheme.colorScheme
    val pl=scene.pl
    val due=quest.row.value("deadline").takeIf { it.isNotBlank() }?.let { instant(it).atZone(scene.zone).toLocalDate() }
    val shape=RoundedCornerShape(topStart=30.dp,topEnd=30.dp)
    DisposableEffect(Unit) { onDispose { targets.forget(DropTargets.PANEL);targets.forget("dn");for(n in 0..6)targets.forget("d$n") } }
    Column(modifier.fillMaxWidth().drop(targets,DropTargets.PANEL).shadow(12.dp,shape).background(sheetColor())
        .padding(start=16.dp,top=8.dp,end=16.dp,bottom=14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text(buildAnnotatedString { append(if(pl)"Przenieś " else "Move ");withStyle(SpanStyle(fontWeight=FontWeight.Bold)){append(quest.title)} },
                Modifier.weight(1f).padding(start=2.dp,end=8.dp),fontSize=17.sp,lineHeight=22.sp,maxLines=2,overflow=TextOverflow.Ellipsis)
            RoundIcon("close",if(pl)"Anuluj" else "Cancel",click=cancel)
        }
        Row(horizontalArrangement=Arrangement.spacedBy(5.dp)) {
            for(n in 0..6) {
                val day=scene.today.plusDays(n.toLong())
                val hit=over=="d$n"
                val label=(if(pl)"Przenieś na: " else "Move to ")+dayLabel(day,scene.today,pl)
                Column(Modifier.weight(1f).drop(targets,"d$n").heightIn(min=62.dp).clip(RoundedCornerShape(20.dp)).dropSpot(hit,due==day,20.dp)
                    .clickable(role=Role.Button){place(day)}.clearAndSetSemantics { contentDescription=label;selected=due==day;role=Role.Button;onClick { place(day);true } },
                    horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
                    Text(if(n==0)(if(pl)"Dziś" else "Today") else weekday(day,pl),color=if(hit)c.onPrimary else c.onSurfaceVariant,fontSize=fixedText(12.5f),lineHeight=fixedText(16f),maxLines=1,softWrap=false)
                    Text(day.dayOfMonth.toString(),color=if(hit)c.onPrimary else c.onSurface,fontSize=fixedText(19f),lineHeight=fixedText(24f),fontWeight=FontWeight.Bold,maxLines=1)
                }
            }
        }
        val hit=over=="dn"
        Box(Modifier.fillMaxWidth().drop(targets,"dn").heightIn(min=50.dp).clip(RoundedCornerShape(25.dp)).dropSpot(hit,due==null,25.dp)
            .clickable(role=Role.Button){place(null)}.semantics { contentDescription=if(pl)"Przenieś do: Bez terminu" else "Move to No deadline";selected=due==null },contentAlignment=Alignment.Center) {
            Text(if(pl)"Bez terminu" else "No deadline",fontSize=16.sp,lineHeight=21.sp,fontWeight=FontWeight.SemiBold,color=if(hit)c.onPrimary else c.onSurface)
        }
    }
}

// Asks before a quest changes hands, and names the volunteers who lose their place.
@Composable
internal fun HandoverDialog(scene:BoardScene,ask:Handover,close:()->Unit) {
    val c=MaterialTheme.colorScheme
    fun t(p:String,e:String)=if(scene.pl)p else e
    val now=ask.quest.recipient
    Dialog(onDismissRequest=close) {
        Column(Modifier.fillMaxWidth().shadow(20.dp,RoundedCornerShape(30.dp)).background(sheetColor()).verticalScroll(rememberScrollState())
            .padding(start=20.dp,top=22.dp,end=20.dp,bottom=20.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth().padding(bottom=4.dp),horizontalArrangement=Arrangement.spacedBy(4.dp,Alignment.CenterHorizontally)) {
                @Composable fun face(id:String)=Column(Modifier.width(92.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                    PersonTile(scene,id,58)
                    if(id.isEmpty())Box(Modifier.padding(top=7.dp)){FitText(scene.you(id),16.sp,fixedText(14f),21.sp,FontWeight.SemiBold)}
                    else Text(scene.you(id),Modifier.padding(top=7.dp),fontSize=16.sp,lineHeight=21.sp,fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis)
                }
                face(now)
                Box(Modifier.padding(top=19.dp)){HandArrow()}
                face(ask.person)
            }
            Text(when {
                ask.person.isBlank() -> t("Zostawić to dla kogokolwiek?","Let anyone do it?")
                ask.person==scene.me -> t("Przejąć to zadanie?","Give it to you instead?")
                else -> t("Przekazać: ${scene.name(ask.person)}?","Give it to ${scene.name(ask.person)} instead?")
            },Modifier.fillMaxWidth().semantics { heading() },fontSize=21.sp,lineHeight=28.sp,fontWeight=FontWeight.Bold,textAlign=TextAlign.Center)
            val title="„${ask.quest.title}”"
            Text(when {
                now.isBlank() -> t("$title może teraz zrobić ktokolwiek.","Anyone can do “${ask.quest.title}” now.")
                now==scene.me -> t("$title jest teraz u Ciebie.","You have “${ask.quest.title}” now.")
                else -> t("${scene.name(now)} ma teraz $title.","${scene.name(now)} has “${ask.quest.title}” now.")
            },Modifier.fillMaxWidth(),fontSize=16.sp,lineHeight=22.sp,color=c.onSurfaceVariant,textAlign=TextAlign.Center)
            val volunteers=ask.quest.volunteers(scene.me)
            if(volunteers.isNotEmpty())Row(Modifier.fillMaxWidth().background(BoardColors.volunteerBand,RoundedCornerShape(22.dp)).padding(horizontal=16.dp,vertical=12.dp),
                horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                Glyph("hand",19,BoardColors.volunteer)
                Text(t("Zgłoszenia zostaną usunięte: ","Volunteers are removed: ")+volunteers.joinToString(", ",transform=scene::you),Modifier.weight(1f),fontSize=15.sp,lineHeight=21.sp)
            }
            // One that renews after closing has no later days yet, so there is nothing to choose.
            if(ask.quest.repeats && !ask.quest.steady)Text(when(ask.person) {
                "" -> t("Zadanie się powtarza. Następne też będą dla kogokolwiek.","This quest repeats. Later ones will be open to anyone too.")
                scene.me -> t("Zadanie się powtarza. Następne też będą Twoje.","This quest repeats. Later ones will be yours too.")
                else -> t("Zadanie się powtarza. Następne też dostanie ${scene.name(ask.person)}.","This quest repeats. Later ones go to ${scene.name(ask.person)} too.")
            },Modifier.fillMaxWidth(),fontSize=16.sp,lineHeight=22.sp,textAlign=TextAlign.Center)
            val later=ask.later
            if(later!=null) {
                ChoiceRow(Choice(Span.ONE.label(scene.pl),when(later) {
                    "" -> t("Następne zostają dla kogokolwiek","Later ones stay open to anyone")
                    scene.me -> t("Następne zostają u Ciebie","Later ones stay yours")
                    else -> t("Następne zostają: ${scene.name(later)}","Later ones stay with ${scene.name(later)}")
                },false) { ask.confirm(Span.ONE) },close)
                ChoiceRow(Choice(Span.FUTURE.label(scene.pl),when(ask.person) {
                    "" -> t("Następne też może zrobić ktokolwiek","Anyone can do the later ones too")
                    scene.me -> t("Następne też będą Twoje","Later ones become yours too")
                    else -> t("Następne też dostanie ${scene.name(ask.person)}","Later ones go to ${scene.name(ask.person)} too")
                },false) { ask.confirm(Span.FUTURE) },close)
                WideButton(t("Anuluj","Cancel"),modifier=Modifier.padding(top=6.dp),outline=true,click=close)
                return@Column
            }
            val yes=if(now.isBlank())t("Przekaż","Assign") else t("Przekaż","Reassign")
            if(largeText())Column(Modifier.padding(top=6.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                WideButton(yes) { close();ask.confirm(Span.ONE) }
                WideButton(t("Anuluj","Cancel"),outline=true,click=close)
            } else Row(Modifier.fillMaxWidth().padding(top=6.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                WideButton(t("Anuluj","Cancel"),modifier=Modifier.weight(1f),outline=true,click=close)
                WideButton(yes,modifier=Modifier.weight(1.4f)) { close();ask.confirm(Span.ONE) }
            }
        }
    }
}

internal class BoardMessage(val text:String,val undo:(()->Unit)?=null)

@Composable
internal fun BoardToast(message:BoardMessage,pl:Boolean,modifier:Modifier,close:()->Unit) {
    val c=MaterialTheme.colorScheme
    val shape=RoundedCornerShape(28.dp)
    Row(modifier.fillMaxWidth().padding(12.dp).shadow(10.dp,shape).background(c.surfaceContainerHighest).heightIn(min=56.dp).padding(start=20.dp,top=4.dp,end=6.dp,bottom=4.dp)
        .semantics { liveRegion=LiveRegionMode.Polite },verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        Text(message.text,Modifier.weight(1f),color=c.onSurface,fontSize=16.sp,lineHeight=21.sp,maxLines=3,overflow=TextOverflow.Ellipsis)
        if(message.undo!=null)Box(Modifier.heightIn(min=48.dp).clip(RoundedCornerShape(24.dp)).clickable(role=Role.Button){close();message.undo.invoke()}.padding(horizontal=14.dp),contentAlignment=Alignment.Center) {
            Text(if(pl)"Cofnij" else "Undo",color=Color(0xFFFFE2B2),fontSize=16.sp,fontWeight=FontWeight.Bold)
        }
    }
}
