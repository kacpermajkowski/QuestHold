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

// The opened card: everything about one entry, with its actions underneath.
@Composable
internal fun EntrySheet(vm:AccountModel,h:String,scene:BoardScene,e:Entry,actions:List<CardAction>,close:()->Unit,volunteer:(()->Unit)?=null) {
    val c=MaterialTheme.colorScheme
    val board=boardColors()
    val pl=scene.pl
    fun t(p:String,en:String)=if(pl)p else en
    val activity=LocalContext.current
    val large=largeText()
    Dialog(onDismissRequest=close,properties=DialogProperties(usePlatformDefaultWidth=false)) {
        // Files need the activity, which a dialog replaces with its own context.
        CompositionLocalProvider(LocalContext provides activity) {
        Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() },null,onClickLabel=t("Zamknij","Close"),onClick=close),contentAlignment=Alignment.BottomCenter) {
            Column(Modifier.widthIn(max=560.dp).padding(start=12.dp,top=20.dp,end=12.dp,bottom=20.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                val shape=RoundedCornerShape(20.dp)
                Column(Modifier.weight(1f,false).fillMaxWidth().shadow(16.dp,shape).background(board.card).border(1.dp,c.outlineVariant,shape)
                    .clickable(remember { MutableInteractionSource() },null){}.verticalScroll(rememberScrollState()).heightIn(min=300.dp)) {
                    val late=scene.late(e)
                    val time=scene.time(e).ifEmpty { if(e.closed || e.clear==null)"" else t("Bez terminu","No deadline") }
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
                        e.clear?.description()?.forEach { bubble ->
                            if(bubble.file!=null) key(bubble.file.value("id")) { OpenFile(vm,h,pl,bubble.file) }
                            else Text(linkedText(bubble.text),fontSize=16.sp,lineHeight=23.sp)
                        }
                        Row(Modifier.fillMaxWidth().heightIn(min=30.dp),verticalAlignment=Alignment.CenterVertically) {
                            Text(if(e.giver==scene.me)t("Od Ciebie","From you") else t("Od: ","From ")+scene.name(e.giver),Modifier.weight(1f),fontSize=14.sp,lineHeight=20.sp,color=c.onSurfaceVariant)
                            if(e.closed && !large)Box(Modifier.padding(horizontal=6.dp,vertical=8.dp)){Stamp(stateLabel(e,pl),28)}
                        }
                        if(e.closed && large)Box(Modifier.align(Alignment.End).padding(horizontal=6.dp,vertical=14.dp)){Stamp(stateLabel(e,pl),21)}
                        QuestFacts(e,scene.people,scene.roles,pl)
                        scene.waiting[e.id]?.let { Text(t("Czeka na połączenie · ","Waiting for a connection · ")+commandLabel("game",it,pl),fontSize=13.sp,color=c.primary) }
                    }
                    // The seals stay at the bottom of a short card.
                    Spacer(Modifier.weight(1f))
                    QuestSeals(e,pl)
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
                }
                val shown=actions.filter { it.side || it.main }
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
