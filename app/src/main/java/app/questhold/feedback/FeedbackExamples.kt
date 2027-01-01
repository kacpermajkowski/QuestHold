package app.questhold

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import java.time.Instant
import java.time.ZoneId
import kotlin.math.*

// Shows the way back with two example screens that have the person’s own name, picture and language.
@Composable
internal fun FeedbackOfferDisabled(vm:AccountModel,profile:Snapshot,pl:Boolean) {
    fun t(p:String,e:String)=if(pl)p else e
    val c=MaterialTheme.colorScheme
    val f=vm.feedback
    Column(Modifier.padding(4.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
      // With large text only this part scrolls, so the answers are always there.
      Column(Modifier.weight(1f,false).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        RowName(t("Ganek nie będzie już tego proponować","Ganek won’t offer this again"),Modifier.semantics { heading() })
        Detail(t("Nadal możesz coś zgłosić lub włączyć to ponownie:","You can still report, or turn this back on:"))
        val first=@Composable { modifier:Modifier ->
            Example("1",t("Dotknij swojego zdjęcia","Tap your picture"),240,14,modifier,{ Offset(-.95f,1.05f) }) { spot -> ExampleBoard(vm,profile,pl,spot) }
        }
        val second=@Composable { modifier:Modifier ->
            Example("2",t("Dotknij „Pomóż ulepszyć Ganek”","Tap Help improve Ganek"),360,30,modifier,{ Offset(.75f,-1.25f) }) { spot -> ExampleProfile(vm,profile,pl,spot) }
        }
        if(largeText()) { first(Modifier.fillMaxWidth());second(Modifier.fillMaxWidth()) }
        else Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
            first(Modifier.weight(1f))
            Box(Modifier.height(EXAMPLE),contentAlignment=Alignment.Center){Glyph("right",18,c.quiet,true)}
            second(Modifier.weight(1f))
        }
      }
        FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp,Alignment.End)) {
            Action(t("Cofnij","Undo"),weight=Weight.PLAIN,click=f::undoTurnOff)
            Action(t("Rozumiem","Got it"),click=f::close)
        }
    }
}
private val EXAMPLE=190.dp
private const val SCREEN=360
// Draws a real part of the app smaller, "part" of its 360 dp wide, darkens all but the place to tap and points an arrow at it.
// "from" says where the arrow starts, in the width of the picture from the place it points at.
@Composable
private fun Example(number:String,text:String,part:Int,radius:Int,modifier:Modifier,from:()->Offset,screen:@Composable (Modifier)->Unit) {
    val c=MaterialTheme.colorScheme
    val shape=RoundedCornerShape(16.dp)
    Column(modifier,verticalArrangement=Arrangement.spacedBy(8.dp)) {
        BoxWithConstraints(Modifier.widthIn(max=220.dp).fillMaxWidth().height(EXAMPLE).clip(shape).background(c.surface).border(1.dp,c.outline,shape).clearAndSetSemantics {}) {
            val density=LocalDensity.current
            val zoom=maxWidth.value/part
            val small=remember(density,zoom) { Density(density.density*zoom,1f) }
            val root=remember { arrayOfNulls<LayoutCoordinates>(1) }
            var spot by remember { mutableStateOf<Rect?>(null) }
            // Lower places move up until they are in the picture.
            fun up(height:Int)=((spot?.bottom ?: 0f)+with(small){10.dp.toPx()}-height).coerceAtLeast(0f).roundToInt()
            CompositionLocalProvider(LocalDensity provides small) {
                Box(Modifier.layout { content,limits ->
                    val whole=content.measure(Constraints.fixedWidth(with(small){SCREEN.dp.roundToPx()}))
                    layout(limits.maxWidth,limits.maxHeight){whole.place(limits.maxWidth-whole.width,-up(limits.maxHeight))}
                }.onGloballyPositioned { root[0]=it }) {
                    screen(Modifier.onGloballyPositioned { place -> root[0]?.takeIf { it.isAttached }?.let { spot=it.localBoundingBoxOf(place,false) } })
                }
            }
            // It also takes the taps, so nothing in the picture reacts.
            Canvas(Modifier.fillMaxSize().pointerInput(Unit){}) {
                val found=spot ?: return@Canvas
                val edge=with(small){4.dp.toPx()}
                val hole=found.translate(size.width-with(small){SCREEN.dp.toPx()},-up(size.height.roundToInt()).toFloat()).inflate(edge)
                val ring=Path().apply { addRoundRect(RoundRect(hole,CornerRadius(with(small){radius.dp.toPx()}))) }
                clipPath(ring,ClipOp.Difference) { drawRect(Color.Black.copy(alpha=.5f)) }
                drawPath(ring,c.primary,style=Stroke(2.5.dp.toPx()))
                val way=from()
                val gap=6.dp.toPx()
                val end=if(way.y>0)Offset(hole.center.x,hole.bottom+gap) else Offset(hole.center.x+size.width*.1f,hole.top-gap)
                val unit=size.width*.5f
                val start=Offset(end.x+way.x*unit,end.y+way.y*unit).let { Offset(it.x.coerceIn(gap*2,size.width-gap*2),it.y.coerceIn(gap*2,size.height-gap*2)) }
                val bend=Offset(end.x+(start.x-end.x)*.1f,start.y+(end.y-start.y)*.15f)
                val stroke=Stroke(3.5.dp.toPx(),cap=StrokeCap.Round,join=StrokeJoin.Round)
                val turn=atan2(end.y-bend.y,end.x-bend.x)
                val head=10.dp.toPx()
                drawPath(Path().apply {
                    moveTo(start.x,start.y);quadraticTo(bend.x,bend.y,end.x,end.y)
                    moveTo(end.x-head*cos(turn-.6f),end.y-head*sin(turn-.6f));lineTo(end.x,end.y)
                    lineTo(end.x-head*cos(turn+.6f),end.y-head*sin(turn+.6f))
                },c.primary,style=stroke)
            }
        }
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            // In the middle of the first line.
            Disc(22,c.primary,Modifier.padding(top=with(LocalDensity.current){((19.sp.toDp()-22.dp)/2).coerceAtLeast(0.dp)})){Text(number,color=c.onPrimary,fontSize=fixedText(13f),lineHeight=fixedText(18f),fontWeight=FontWeight.Bold)}
            Detail(text,Modifier.weight(1f),c.onSurface,true)
        }
    }
}
// The top of the app as this person sees it.
@Composable
private fun ExampleTop(vm:AccountModel,profile:Snapshot,open:Boolean,spot:Modifier) {
    val c=MaterialTheme.colorScheme
    val house=vm.exampleHouse()
    Row(Modifier.fillMaxWidth().height(50.dp).padding(start=14.dp,end=6.dp),verticalAlignment=Alignment.CenterVertically) {
        if(house!=null)HoldIcon(house.value("icon")) else Image(androidx.compose.ui.res.painterResource(R.drawable.mark),null,Modifier.size(30.dp))
        Text(house?.value("title") ?: "Ganek",Modifier.weight(1f,false).padding(horizontal=8.dp),maxLines=1,
            overflow=TextOverflow.Ellipsis,fontWeight=FontWeight.Bold)
        Glyph("down",16)
        Spacer(Modifier.weight(.01f))
        if(house?.keptBy(vm.groups.value("me"))==true)RoundIcon("shield",""){}
        RoundIcon("search",""){}
        Box(Modifier.size(48.dp),contentAlignment=Alignment.Center) {
            if(open)Disc(36,c.primaryContainer){Glyph("close",17,c.quiet,true)}
            else Box(spot){Avatar(profile.name,profile.avatar,36,personColor(vm.groups.value("me")))}
        }
    }
}
private fun AccountModel.exampleHouse()=houses.run { find { it.value("id")==active } ?: firstOrNull() }
@Composable
private fun ExampleBoard(vm:AccountModel,profile:Snapshot,pl:Boolean,spot:Modifier) {
    val c=MaterialTheme.colorScheme
    val me=vm.groups.value("me")
    val scene=remember(vm.groups,pl) {
        BoardScene(pl,me,false,vm.exampleHouse()?.let { EntryAudience(it).people } ?: mapOf(me to profile.name),emptyMap(),Instant.now(),ZoneId.systemDefault(),emptyMap())
    }
    Column(Modifier.fillMaxWidth()) {
        ExampleTop(vm,profile,false,spot)
        PeopleBar(scene,emptyList(),me,true,null,null,rememberScrollState(),remember { DropTargets() }) {}
        BoardTabs(scene,BoardTab.QUESTS) {}
        Text(scene.t("Dziś","Today"),Modifier.padding(start=20.dp,top=16.dp),fontSize=26.sp,fontWeight=FontWeight.Bold)
        for(name in listOf(scene.t("Podlać kwiaty","Water the plants"),scene.t("Zrobić zakupy","Do the shopping")))
            Row(Modifier.fillMaxWidth().padding(start=18.dp,end=16.dp,top=14.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(16.dp)) {
                Box(Modifier.size(32.dp).border(2.5.dp,c.outline,CircleShape))
                RowName(name,Modifier.weight(1f))
                Avatar(profile.name,profile.avatar,38,personColor(me))
            }
    }
}
@Composable
private fun ExampleProfile(vm:AccountModel,profile:Snapshot,pl:Boolean,spot:Modifier) {
    val c=MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        ExampleTop(vm,profile,true,Modifier)
        Column(Modifier.fillMaxWidth().background(c.surfaceContainerHigh,RoundedCornerShape(bottomStart=30.dp,bottomEnd=30.dp)).padding(horizontal=10.dp).padding(top=8.dp),
            horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(8.dp)) {
            ProfileTiles(vm,profile,pl,spot)
            Box(Modifier.height(48.dp),contentAlignment=Alignment.Center){Glyph("up",22,c.onSurfaceVariant,true)}
        }
    }
}
