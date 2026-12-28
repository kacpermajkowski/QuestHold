package app.questhold

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay

// One thing a person can do with an open entry. "main" is the circle beside the times, "side" a pill under it and the rest is in the menu.
internal class CardAction(val label:String,val enabled:Boolean=true,val main:Boolean=false,val side:Boolean=false,val danger:Boolean=false,val run:()->Unit)

// The width that keeps the longest word of a pill whole.
// With large text the symbol stands beside the label.
private fun CardAction.need(scale:Float)=maxOf(66f,label.split(' ').maxOf { it.length }*8.6f*scale+16+if(scale>1.3f)34 else 0)
// As many pills in a row as fit with whole words. The first row leaves "taken" for the menu.
internal fun pillRows(actions:List<CardAction>,width:Float,scale:Float,taken:Float=0f):List<List<CardAction>> {
    val rows=mutableListOf<MutableList<CardAction>>()
    var left=0f
    for(action in actions) {
        val need=action.need(scale)
        if(rows.isEmpty() || left<need+8) { left=width-(if(rows.isEmpty())taken else 0f)-need;rows+=mutableListOf(action) }
        else { left-=need+8;rows.last()+=action }
    }
    return rows
}

private const val ARROW="M4 12h16M14 6l6 6-6 6"
private const val UNDO="M9 14 4 9l5-5M4 9h10a6 6 0 0 1 0 12h-3"
private const val SWAP="M4 8h15M15 4l4 4-4 4M20 16H5M9 12l-4 4 4 4"
// A symbol that only the opened quest uses.
@Composable
private fun Sign(outline:String,size:Int,tint:Color) {
    val path=remember(outline) { PathParser().parsePathString(outline).toPath() }
    Canvas(Modifier.size(size.dp)) {
        scale(this.size.width/24f,pivot=androidx.compose.ui.geometry.Offset.Zero) {
            drawPath(path,tint,style=Stroke(2.2f,cap=StrokeCap.Round,join=StrokeJoin.Round))
        }
    }
}
// The symbol follows the label, so a new action of the board needs its line here.
@Composable
private fun ActionSign(label:String,size:Int,tint:Color)=when(label) {
    "Wykonaj","Mark done" -> Glyph("check",size,tint,true)
    "Zgłaszam się","Volunteer" -> Glyph("hand",size,tint,true)
    "Cofnij","Undo","Wycofaj się","Withdraw" -> Sign(UNDO,size,tint)
    "Przenieś","Move" -> Sign(SWAP,size,tint)
    "Edytuj","Edit","Zapisywanie…","Saving…" -> Glyph("squarePen",size,tint,true)
    "Usuń","Delete" -> Glyph("bin",size,tint,true)
    "Porażka","Fail" -> Glyph("failed",size,tint,true)
    "Pomiń ten dzień","Skip this day" -> Glyph("calendar",size,tint,true)
    else -> Glyph("close",size,tint,true)
}

// A person as a rounded square, or the group that stands for anyone.
@Composable
internal fun PersonTile(scene:BoardScene,person:String,size:Int) {
    if(person.isNotBlank())Face(person,scene.name(person),size)
    else Box(Modifier.size(size.dp).background(BoardColors.volunteerBand,personShape(size)),contentAlignment=Alignment.Center) {
        Glyph("people",size/2,BoardColors.volunteer,true)
    }
}

// From one person to another.
@Composable
internal fun HandArrow()=Sign(ARROW,20,MaterialTheme.colorScheme.onSurfaceVariant)

// The surface of everything that covers the board, and the controls on it.
@Composable
internal fun sheetColor()=MaterialTheme.colorScheme.surfaceContainer
@Composable
internal fun pillColor()=MaterialTheme.colorScheme.surfaceContainerHighest
@Composable
private fun Modifier.pill(enabled:Boolean=true,click:()->Unit)=heightIn(min=60.dp).clip(RoundedCornerShape(28.dp)).background(pillColor())
    .clickable(enabled=enabled,role=Role.Button,onClick=click)
@Composable
private fun PillLabel(label:String,ink:Color)=Text(label,color=ink,fontSize=14.sp,lineHeight=18.sp,fontWeight=FontWeight.SemiBold,textAlign=TextAlign.Center)

// Who gave the quest to whom.
@Composable
private fun QuestHeader(scene:BoardScene,e:Entry,close:()->Unit) {
    val c=MaterialTheme.colorScheme
    val large=largeText()
    val from=if(e.giver==scene.me)scene.t("Od Ciebie","From you") else scene.t("Od: ","From ")+scene.name(e.giver)
    @Composable fun names(modifier:Modifier)=Column(modifier) {
        Text(if(e.openToAll)scene.plan(emptyList()) else scene.you(e.recipient),color=if(e.openToAll)BoardColors.volunteer else c.onSurface,
            fontSize=17.sp,lineHeight=22.sp,fontWeight=FontWeight.Bold,maxLines=2,overflow=TextOverflow.Ellipsis)
        Text(from,fontSize=14.sp,lineHeight=19.sp,color=c.onSurfaceVariant,maxLines=2,overflow=TextOverflow.Ellipsis)
    }
    Column(Modifier.fillMaxWidth().padding(start=20.dp,top=16.dp,end=15.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Row(Modifier.clearAndSetSemantics {},verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                if(e.giver!=e.recipient) {
                    PersonTile(scene,e.giver,42)
                    HandArrow()
                }
                PersonTile(scene,e.recipient,42)
            }
            if(large)Spacer(Modifier.weight(1f)) else names(Modifier.weight(1f).padding(start=12.dp,end=6.dp))
            RoundIcon("close",scene.t("Zamknij","Close"),click=close)
        }
        if(large)names(Modifier.padding(top=8.dp,end=5.dp))
    }
}

// A circle with its name under it.
@Composable
private fun NamedCircle(label:String,ink:Color,edge:Color,width:Dp,modifier:Modifier=Modifier,sign:@Composable ()->Unit) {
    val large=largeText()
    Column(modifier.widthIn(min=88.dp).padding(6.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(if(large)76.dp else 64.dp).border(width,edge,CircleShape),contentAlignment=Alignment.Center) { sign() }
        Text(label,color=ink,fontSize=fixedText(if(large)22f else 15f),lineHeight=fixedText(if(large)28f else 19f),fontWeight=FontWeight.Bold,textAlign=TextAlign.Center)
    }
}

// The main action as an open circle to tick.
@Composable
private fun ActionCircle(action:CardAction,title:String,color:Color,click:()->Unit) {
    val c=MaterialTheme.colorScheme
    NamedCircle(action.label,if(action.enabled)c.onSurface else c.onSurfaceVariant,if(action.enabled)color else c.outlineVariant,4.dp,
        Modifier.clip(RoundedCornerShape(24.dp)).clickable(enabled=action.enabled,role=Role.Button,onClick=click).semantics { contentDescription=action.label+" · "+title }) {
        ActionSign(action.label,if(largeText())36 else 30,if(action.enabled)color else c.onSurfaceVariant)
    }
}

// How a closed quest ended, when nothing can be done with it. The circle is thin and its name is in color, so it does not look like a button.
@Composable
private fun ResultCircle(e:Entry,pl:Boolean) {
    val ink=stateColor(e)
    NamedCircle(stateLabel(e,pl),ink,ink.copy(alpha=.5f),2.dp) { Glyph(stateSymbol(e),if(largeText())34 else 28,ink,true) }
}

@Composable
private fun Volunteers(scene:BoardScene,e:Entry) {
    val c=MaterialTheme.colorScheme
    val people=e.volunteers(scene.me)
    Column(Modifier.fillMaxWidth().padding(top=8.dp).background(BoardColors.volunteerBand,RoundedCornerShape(24.dp)).padding(horizontal=16.dp,vertical=13.dp),
        verticalArrangement=Arrangement.spacedBy(9.dp)) {
        Row(horizontalArrangement=Arrangement.spacedBy(9.dp)) {
            Glyph("hand",20,BoardColors.volunteer,true)
            Text(if(people.isEmpty())scene.t("Kto chce to zrobić?","Who wants to do it?") else scene.plan(people),Modifier.weight(1f),
                color=BoardColors.volunteer,fontSize=16.sp,lineHeight=21.sp,fontWeight=FontWeight.Bold)
        }
        for(person in people)Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            PersonTile(scene,person,32)
            Text(scene.you(person),fontSize=16.sp,lineHeight=21.sp)
        }
        Text(scene.t("Zadanie nadal może wykonać ktokolwiek.","Anyone can still complete it."),fontSize=14.sp,lineHeight=19.sp,color=c.onSurfaceVariant)
    }
}

@Composable
private fun Pill(action:CardAction,modifier:Modifier,click:()->Unit) {
    val c=MaterialTheme.colorScheme
    val ink=if(action.enabled)c.quiet else c.onSurfaceVariant
    val body=modifier.fillMaxHeight().pill(action.enabled,click).padding(horizontal=6.dp,vertical=8.dp)
    if(largeText())Row(body,verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp,Alignment.CenterHorizontally)) {
        ActionSign(action.label,24,ink)
        PillLabel(action.label,ink)
    } else Column(body,horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(3.dp,Alignment.CenterVertically)) {
        ActionSign(action.label,21,ink)
        PillLabel(action.label,ink)
    }
}
// Without pills next to it the menu says what it is.
@Composable
private fun MoreMenu(actions:List<CardAction>,pl:Boolean,alone:Boolean) {
    val c=MaterialTheme.colorScheme
    val label=if(pl)"Więcej działań" else "More actions"
    Box((if(alone)Modifier.fillMaxWidth() else Modifier.fillMaxHeight()).guide(Tip.MORE,actions.size>1,actions.joinToString { it.label })) {
        var open by remember { mutableStateOf(false) }
        Row((if(alone)Modifier.fillMaxWidth() else Modifier.width(MORE.dp).fillMaxHeight()).pill { open=true }.semantics { if(!alone)contentDescription=label },
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp,Alignment.CenterHorizontally)) {
            Row(horizontalArrangement=Arrangement.spacedBy(5.dp)) { repeat(3) { Box(Modifier.size(5.dp).background(c.quiet,CircleShape)) } }
            if(alone)PillLabel(label,c.quiet)
        }
        HoldMenu(open,{open=false}) {
            for(action in actions) {
                val ink=if(!action.enabled)c.onSurfaceVariant else if(action.danger)c.error else c.onSurface
                DropdownMenuItem(text={Text(action.label,color=ink,fontSize=16.sp,lineHeight=21.sp)},leadingIcon={ActionSign(action.label,20,ink)},
                    enabled=action.enabled,contentPadding=PaddingValues(horizontal=18.dp,vertical=6.dp),onClick={open=false;action.run()})
            }
        }
    }
}
private const val MORE=62

// The opened quest: everything about it, with a circle for the main action and pills for the others.
@Composable
internal fun EntrySheet(scene:BoardScene,e:Entry,actions:List<CardAction>,close:()->Unit,volunteer:(()->Unit)?=null) {
    val c=MaterialTheme.colorScheme
    val pl=scene.pl
    fun t(p:String,en:String)=if(pl)p else en
    val large=largeText()
    val narrow=narrowScreen()
    // Until this person volunteers, that is the main action of a quest for anyone.
    val offer=volunteer?.let { val on=scene.me in e.volunteers(scene.me)
        CardAction(if(on)t("Wycofaj się","Withdraw") else t("Zgłaszam się","Volunteer"),scene.idle(e),main=!on,side=on,run=it) }
    val all=actions+listOfNotNull(offer)
    val main=offer?.takeIf { it.main } ?: all.find { it.main }
    val pills=all.filter { it!==main && (it.side || it.main) }
    val menu=all.filter { it!==main && it !in pills }
    // Another action can take the place of the one just tapped. A second quick tap must not reach it.
    val places=listOfNotNull(main).plus(pills).joinToString("|") { it.label }
    var settled by remember { mutableStateOf(places) }
    LaunchedEffect(places) { if(settled!=places) { delay(700);settled=places } }
    fun press(action:CardAction)={ if(settled==places)action.run() }

    Dialog(onDismissRequest=close,properties=DialogProperties(usePlatformDefaultWidth=false,decorFitsSystemWindows=false)) {
        Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() },null,onClickLabel=t("Zamknij","Close"),onClick=close)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top+WindowInsetsSides.Horizontal)).padding(top=20.dp),contentAlignment=Alignment.BottomCenter) {
            // A low screen has no room for a part that stays in place, so there everything scrolls.
            val tall=LocalConfiguration.current.screenHeightDp>=600
            Column(Modifier.widthIn(max=560.dp).fillMaxWidth().clip(RoundedCornerShape(topStart=30.dp,topEnd=30.dp)).background(sheetColor())
                .clickable(remember { MutableInteractionSource() },null){}.then(if(tall)Modifier else Modifier.verticalScroll(rememberScrollState()))
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)).padding(bottom=20.dp)) {
                QuestHeader(scene,e,close)
                val side=Modifier.padding(horizontal=20.dp)
                Column((if(tall)Modifier.weight(1f,false).verticalScroll(rememberScrollState()) else Modifier).then(side).padding(top=16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    Text(scene.title(e),Modifier.semantics { heading() },fontSize=27.sp,lineHeight=34.sp,fontWeight=FontWeight.Bold)
                    if(e.clear==null)Text(t("Klucz prześle urządzenie osoby, która ma dostęp, gdy połączy się z siecią.",
                        "A device with access will send the key when it comes online."),fontSize=15.sp,lineHeight=21.sp,color=c.onSurfaceVariant)
                    val description=e.clear?.value("desc").orEmpty()
                    if(description.isNotBlank())Text(description,fontSize=17.sp,lineHeight=25.sp)
                    QuestFacts(e,scene.people,scene.roles,pl)
                    if(large)QuestTimes(scene,e,main!=null,Modifier.padding(top=8.dp))
                    if(scene.volunteers(e))Volunteers(scene,e)
                    scene.waiting[e.id]?.let { Text(t("Czeka na połączenie · ","Waiting for a connection · ")+commandLabel("game",it,pl),fontSize=14.sp,lineHeight=19.sp,color=c.primary) }
                }
                val circle:(@Composable ()->Unit)?=if(main!=null)({ Box(Modifier.guide(if(main===offer)Tip.HAND else Tip.DONE,main.enabled && !e.closed)) {
                    ActionCircle(main,e.title,if(main===offer)BoardColors.volunteer else c.primary,press(main))
                } })
                    else if(e.closed)({ ResultCircle(e,pl) }) else null
                if(large) { if(circle!=null)Box(Modifier.align(Alignment.CenterHorizontally).padding(top=16.dp)){circle()} }
                else Row(side.fillMaxWidth().padding(top=20.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(if(narrow)14.dp else 20.dp)) {
                    QuestTimes(scene,e,main!=null,Modifier.weight(1f))
                    circle?.invoke()
                }
                if(pills.isNotEmpty() || menu.isNotEmpty())BoxWithConstraints(side.fillMaxWidth().padding(top=20.dp)) {
                    val scale=LocalDensity.current.fontScale
                    val rows=pillRows(pills,maxWidth.value,scale,if(menu.isEmpty())0f else MORE+8f).ifEmpty { listOf(emptyList()) }
                    Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        rows.forEachIndexed { index,row -> Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(8.dp,Alignment.End)) {
                            for(action in row)Pill(action,Modifier.weight(action.need(scale)).guide(Tip.CHANGE,action.enabled && action.label==t("Przenieś","Move")),press(action))
                            if(index==0 && menu.isNotEmpty())MoreMenu(menu,pl,pills.isEmpty())
                        } }
                    }
                }
            }
        }
    }
}
