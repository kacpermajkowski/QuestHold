package app.questhold

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.time.*
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// The colors of the board that the shared theme lacks.
internal class BoardColors(val dark:Boolean,val gold:Color,val goldBand:Color,val redBand:Color,val high:Color,val card:Color,
                           val edge:Color,val anyone:Color,val errorSoft:Color,
                           // Volunteering is blue, so it never looks like being assigned.
                           val volunteer:Color,val volunteerBand:Color,val onVolunteer:Color) {
    fun ink(reward:Boolean,error:Color)=if(reward)gold else error
    fun band(reward:Boolean)=if(reward)goldBand else redBand
}
private val darkBoard=BoardColors(true,Color(0xFFE9C46A),Color(0xFF3A3727),Color(0xFF3E322F),Color(0xFF2A3A34),Color(0xFF2A3A34),
    Color.Transparent,Color(0xFF3A4C45),Color(0xFF43302C),
    Color(0xFF8FC4F7),Color(0xFF20374B),Color(0xFF151E1C))
private val lightBoard=BoardColors(false,Color(0xFF8A6200),Color(0xFFFBF5E2),Color(0xFFFBF0EE),Color(0xFFE9EFEC),Color(0xFFFFFFFF),
    Color(0xFFDCE4E0),Color(0xFFE9EFEC),Color(0xFFFAE9E6),
    Color(0xFF1C64AE),Color(0xFFE6F1FB),Color(0xFFFFFFFF))
@Composable internal fun boardColors()=if(MaterialTheme.colorScheme.surface.luminance()<.5f)darkBoard else lightBoard

// Each person keeps one color on every device. The deep tone marks people on a light background.
internal class PersonColor(val soft:Color,val deep:Color)
private val personColors=listOf(0xFF8DDCC1 to 0xFF106453,0xFF5FA8F0 to 0xFF1C64AE,0xFFEE7FAA to 0xFFB5366C,0xFFEDA83F to 0xFF8F5600,
    0xFFA98BEE to 0xFF6C49BC,0xFFE58A6B to 0xFFA8421F,0xFF9CCB5A to 0xFF4A6B12,0xFF62C9D8 to 0xFF0E6472,0xFFD7A6E0 to 0xFF863C96)
    .map { (soft,deep) -> PersonColor(Color(soft),Color(deep)) }
internal val darkInk=Color(0xFF151E1C)
internal fun colorPlaces(people:Collection<String>,size:Int=personColors.size):Map<String,Int> {
    val used=HashSet<Int>()
    return people.sorted().associateWith { id ->
        if(used.size==size)used.clear()
        var place=id.hashCode().mod(size)
        while(!used.add(place))place=(place+1)%size
        place
    }
}

// What every part of the board needs to draw an entry.
internal class BoardScene(val pl:Boolean,val me:String,val keeper:Boolean,val retry:Boolean,val people:Map<String,String>,
                          val roles:Map<String,String>,val links:EntryLinks,val now:Instant,val zone:ZoneId,val waiting:Map<String,String>) {
    val today:LocalDate=now.atZone(zone).toLocalDate()
    private val places=colorPlaces(people.keys)
    fun t(p:String,e:String)=if(pl)p else e
    fun color(person:String)=places[person]?.let(personColors::get)
    fun name(person:String)=if(person.isBlank())t("Dowolny","Anyone") else people[person] ?: t("Były członek","Former member")
    fun you(person:String)=if(person==me)t("Ty","You") else name(person)
    fun idle(e:Entry)=waiting[e.id]==null
    // An upcoming day has no row on the server yet, so nobody can volunteer for it.
    fun volunteers(e:Entry)=e.openToAll && e.upcoming.isEmpty()
    fun plan(people:List<String>):String {
        val mine=me in people
        val names=when(people.size) {
            0 -> return t("Dla każdego","Open to anyone")
            1 -> if(mine)"" else name(people[0])
            2 -> people.joinToString(t(" i "," and "),transform=::you)
            else -> you(people[0])+" +"+(people.size-1)
        }
        return when {
            names.isEmpty() -> t("Planujesz to zrobić","You plan to do it")
            people.size==1 -> t("$names planuje to zrobić","$names plans to do it")
            else -> names+t(if(mine)" planujecie to zrobić" else " planują to zrobić"," plan to do it")
        }
    }
    fun completes(e:Entry)=e.kind=="quest" && !e.closed && e.clear!=null && (e.recipient==me || keeper || e.recipient.isBlank()) &&
        // The server accepts a repetition up to a year ahead.
        (e.upcoming.isEmpty() || instant(e.row.value("deadline"))<now.plusSeconds(365*86400L))
    // Undoing a completion that still waits for a connection is safe, because the queue keeps their order.
    fun undoable(e:Entry)=e.clear!=null && e.canUndo(me,now) && (idle(e) || waiting[e.id]=="complete")
    fun late(e:Entry)=e.kind=="quest" && !e.closed && e.column(me,today,zone)==BoardColumn.OVERDUE
    fun title(e:Entry)=if(e.clear!=null)e.title else t("Oczekiwanie na klucz","Waiting for key")
    fun time(e:Entry,column:BoardColumn?=null):String = when {
        e.closed -> dueLabel(e.row.value("changed"),today,pl,zone)
        e.kind!="quest" -> if(e.clear==null) "" else e.outcomeStatus(me,name(e.giver),now,today,zone,pl)
        else -> dueLabel(e.row.value("deadline"),today,pl,zone,column==BoardColumn.TODAY || column==BoardColumn.TOMORROW)
    }
}

internal fun stateLabel(e:Entry,pl:Boolean)=when(e.state) {
    "done","late" -> if(pl)"Gotowe" else "Done"
    "failed" -> if(pl)"Porażka" else "Failed"
    "cancelled" -> if(pl)"Anulowano" else "Cancelled"
    "redeemed" -> if(pl)"Odebrana" else "Used"
    "executed" -> if(pl)"Koniec" else "Over"
    "expired" -> if(pl)"Wygasła" else "Expired"
    "running" -> if(pl)"W toku" else "Running"
    "review" -> if(pl)"Czas na sprzeciw" else "Under review"
    else -> if(pl)"Aktywna" else "Active"
}

internal val Entry.openToAll get()=kind=="quest" && !closed && recipient.isBlank()
// Volunteering only says who intends to do a quest for anyone. This person comes first.
internal fun Entry.volunteers(me:String)=if(openToAll)row.strings("volunteers").distinct().sortedBy { it!=me } else emptyList()

// A profile picture where there is one, otherwise the first letter. Nobody is drawn as a group of people.
@Composable
internal fun PersonMark(scene:BoardScene,person:String,shape:Shape,size:DpSize,letter:Float,modifier:Modifier=Modifier,deep:Boolean=false) {
    val c=MaterialTheme.colorScheme
    val board=boardColors()
    val color=scene.color(person)
    val solid=deep && !board.dark
    val fill=when {
        person.isBlank() || color==null -> if(solid)Color(0xFF5A6B64) else board.anyone
        solid -> color.deep
        else -> color.soft
    }
    val ink=if(solid)Color.White else if(person.isBlank() || color==null)c.onSurfaceVariant else darkInk
    val picture=if(person.isBlank())null else facePicture(person)
    Box(modifier.size(size).clip(shape).background(fill),contentAlignment=Alignment.Center) {
        when {
            picture!=null -> Image(picture,null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
            person.isBlank() -> Glyph("people",(letter+4).toInt(),ink,true)
            else -> Text(scene.name(person).trim().take(1).uppercase(),color=ink,fontWeight=FontWeight.Bold,fontSize=fixedText(letter),
                lineHeight=fixedText(letter*1.3f),maxLines=1)
        }
    }
}

@Composable
internal fun Stamp(label:String,size:Int=15) {
    val ink=MaterialTheme.colorScheme.primary
    val large=size>20
    Box(Modifier.rotate(-9f).border(2.5.dp,ink,RoundedCornerShape(7.dp)).padding(4.5.dp)) {
        Text(label,Modifier.border(1.dp,ink,RoundedCornerShape(3.dp)).padding(horizontal=if(large)14.dp else 8.dp,vertical=if(large)3.dp else 0.dp),
            color=ink,fontWeight=FontWeight.Bold,fontSize=size.sp,lineHeight=(size+6).sp,letterSpacing=.4.sp,maxLines=1)
    }
}

// A round seal with a wavy edge, for repetition and reminders.
@Composable
internal fun Seal(symbol:String,size:Int) {
    val c=MaterialTheme.colorScheme
    Box(Modifier.size(size.dp).drawBehind {
        val unit=this.size.width/48f
        val path=Path()
        for(i in 0..96) {
            val angle=i/96.0*PI*2
            val radius=22+1.6*cos(angle*14)
            val x=((24+radius*cos(angle))*unit).toFloat()
            val y=((24+radius*sin(angle))*unit).toFloat()
            if(i==0)path.moveTo(x,y) else path.lineTo(x,y)
        }
        path.close()
        drawPath(path,c.primaryContainer)
        drawPath(path,c.primary,style=Stroke((if(size>30)1.6f else 2.6f)*unit))
    },contentAlignment=Alignment.Center){Glyph(symbol,size/2,c.primary,true)}
}

internal fun Modifier.dashed(color:Color,radius:Dp,width:Dp=1.5.dp)=drawBehind {
    val line=width.toPx()
    drawRoundRect(color,Offset(line/2,line/2),androidx.compose.ui.geometry.Size(size.width-line,size.height-line),
        androidx.compose.ui.geometry.CornerRadius(radius.toPx()-line/2),
        Stroke(line,pathEffect=PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(),4.dp.toPx()))))
}

// Reward or penalty as one quiet line on a full tint. The opened card shows it larger, with a note.
@Composable
internal fun StakeBand(stake:Stake,reward:Boolean,modifier:Modifier=Modifier,note:String?=null,open:(()->Unit)?=null,label:String="") {
    val c=MaterialTheme.colorScheme
    val board=boardColors()
    val large=note!=null
    Row(modifier.fillMaxHeight().background(board.band(reward)).then(if(open==null)Modifier else Modifier.clickable(role=Role.Button,onClick=open))
        .padding(horizontal=if(large)14.dp else 10.dp,vertical=if(large)10.dp else 5.dp),horizontalArrangement=Arrangement.spacedBy(7.dp)) {
        Box(Modifier.padding(top=if(large)2.dp else 1.dp).then(if(label.isEmpty())Modifier else Modifier.semantics { contentDescription=label })){Glyph(if(reward)"gift" else "warn",if(large)18 else 16,board.ink(reward,c.error))}
        Column(Modifier.weight(1f)) {
            Text(stake.text,fontSize=if(large)15.sp else 13.sp,lineHeight=if(large)20.sp else 18.sp,fontWeight=FontWeight.Medium,
                maxLines=if(large)4 else 2,overflow=TextOverflow.Ellipsis,color=if(stake.lost)c.onSurfaceVariant else c.onSurface,
                textDecoration=if(stake.lost)TextDecoration.LineThrough else null)
            if(!note.isNullOrEmpty())Text(note,fontSize=13.sp,lineHeight=18.sp,color=c.onSurfaceVariant)
        }
        if(open!=null)Glyph("right",15,c.onSurfaceVariant)
    }
}

@Composable
private fun QuestPeople(scene:BoardScene,e:Entry,modifier:Modifier) {
    val c=MaterialTheme.colorScheme
    val label=scene.you(e.recipient)
    val fill=if(boardColors().dark)Color(0xFF204339) else Color(0xFFE3F2EB)
    Row(modifier.background(fill,CircleShape).clearAndSetSemantics { contentDescription=label }
        .padding(start=3.dp,end=11.dp,top=2.dp,bottom=2.dp),verticalAlignment=Alignment.CenterVertically) {
        PersonMark(scene,e.recipient,CircleShape,DpSize(28.dp,28.dp),12f,Modifier.border(2.dp,fill,CircleShape))
        Text(label,Modifier.weight(1f,false).padding(start=6.dp),color=c.primary,fontSize=14.sp,lineHeight=18.sp,
            fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis)
    }
}

// The face of a volunteer, with a raised hand on its corner.
@Composable
internal fun VolunteerMark(scene:BoardScene,person:String,size:Dp=28.dp) {
    val board=boardColors()
    Box(Modifier.padding(end=5.dp,bottom=3.dp)) {
        PersonMark(scene,person,CircleShape,DpSize(size,size),12f)
        Box(Modifier.align(Alignment.BottomEnd).offset(5.dp,3.dp).size(17.dp).background(board.volunteer,CircleShape),contentAlignment=Alignment.Center) {
            Glyph("hand",11,board.onVolunteer,true)
        }
    }
}

// The top of a quest for anyone: who plans to do it, instead of who it is assigned to.
@Composable
private fun VolunteerHeader(scene:BoardScene,e:Entry) {
    val board=boardColors()
    val people=e.volunteers(scene.me)
    val label=scene.plan(people)
    Row(Modifier.heightIn(min=32.dp).clearAndSetSemantics {
        contentDescription=if(people.isEmpty())label else scene.t("Zgłoszeni: ","Volunteers: ")+people.joinToString(", ",transform=scene::you)
    },verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        if(people.isEmpty())Box(Modifier.padding(start=3.dp)){Glyph("people",18,board.volunteer,true)}
        for(person in people.take(2))VolunteerMark(scene,person)
        Text(label,Modifier.weight(1f,false),color=board.volunteer,fontSize=14.sp,lineHeight=18.sp,fontWeight=FontWeight.SemiBold,
            maxLines=2,overflow=TextOverflow.Ellipsis)
    }
}

// "strong" is the full button of the opened card.
@Composable
internal fun VolunteerButton(scene:BoardScene,e:Entry,modifier:Modifier=Modifier,strong:Boolean=false,click:()->Unit) {
    val c=MaterialTheme.colorScheme
    val board=boardColors()
    val on=scene.me in e.volunteers(scene.me)
    val idle=scene.idle(e)
    val label=if(on)scene.t("Wycofaj się","Withdraw") else scene.t("Zgłaszam się","Volunteer")
    val shape=RoundedCornerShape(if(strong)14.dp else 11.dp)
    val ink=if(!idle)c.onSurfaceVariant else if(strong && !on)board.onVolunteer else board.volunteer
    Row(modifier.heightIn(min=if(strong)52.dp else 44.dp).clip(shape)
        .background(when { on -> Color.Transparent; !strong -> board.volunteerBand; idle -> board.volunteer; else -> board.high })
        .then(if(strong && on)Modifier.border(1.5.dp,ink,shape) else Modifier)
        .clickable(enabled=idle,role=Role.Button,onClick=click).semantics { contentDescription=label+" · "+e.title }.padding(horizontal=12.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp,Alignment.CenterHorizontally)) {
        if(!on)Glyph("hand",if(strong)19 else 16,ink,true)
        Text(label,color=ink,fontSize=if(strong)16.sp else 14.sp,lineHeight=20.sp,fontWeight=FontWeight.Bold)
    }
}

internal class CardLook(val column:BoardColumn?=null,val fresh:Boolean=false,val held:Boolean=false,val dim:Boolean=false,val still:Boolean=false)

// One entry in a column. The parent handles taps and dragging through "touch".
@Composable
internal fun BoardCard(scene:BoardScene,e:Entry,look:CardLook,touch:Modifier,tick:()->Unit,undo:()->Unit,settle:(ObligationAction)->Unit,volunteer:()->Unit,review:()->Unit) {
    val c=MaterialTheme.colorScheme
    val board=boardColors()
    val pl=scene.pl
    fun t(p:String,en:String)=if(pl)p else en
    val quest=e.kind=="quest"
    val reward=e.kind=="reward"
    val off=e.closed
    val late=scene.late(e)
    val idle=scene.idle(e)
    val shape=RoundedCornerShape(15.dp)
    val faded=if(off).42f else 1f
    // Done says nothing about rewards and penalties.
    val stakes=look.column!=BoardColumn.DONE
    val win=if(stakes)e.stake("reward",scene.links) else null
    val risk=if(stakes)e.stake("penalty",scene.links) else null
    val lift by animateFloatAsState(if(look.held)1f else 0f,tween(160),label="lift")
    val shown by animateFloatAsState(if(look.dim).35f else 1f,tween(160),label="dim")
    Column(Modifier.fillMaxWidth().graphicsLayer {
        alpha=shown
        rotationZ=-2f*lift
        scaleX=1f+.02f*lift
        scaleY=scaleX
        shadowElevation=14.dp.toPx()*lift
        this.shape=shape
    }.clip(shape).background(if(quest)board.card else board.band(reward))
        .border(1.5.dp,when { look.held || look.fresh -> c.primary; late -> c.error; else -> board.edge },shape).then(touch)) {
        val time=scene.time(e,look.column)
        val inset=quest && !off
        val open=e.openToAll
        val below=inset && time.isNotEmpty() && (largeText() || time.length>8)
        @Composable fun due(modifier:Modifier)=Text(time,modifier,fontSize=13.sp,lineHeight=18.sp,
            color=if(late)c.error else c.onSurfaceVariant,fontWeight=if(late)FontWeight.Bold else FontWeight.Medium)
        Row(if(open)Modifier.background(board.volunteerBand) else Modifier,verticalAlignment=if(inset)Alignment.CenterVertically else Alignment.Top) {
            if(inset) {
                Box(Modifier.weight(1f).padding(start=8.dp,end=5.dp,top=5.dp,bottom=5.dp)) {
                    if(open)VolunteerHeader(scene,e) else QuestPeople(scene,e,Modifier)
                }
                if(!below && time.isNotEmpty())due(Modifier.padding(end=if(scene.completes(e) && !look.still)0.dp else 12.dp))
            } else {
                PersonMark(scene,e.recipient,RoundedCornerShape(topStart=13.dp,bottomEnd=13.dp),DpSize(40.dp,36.dp),15f,Modifier.alpha(faded))
                Text(listOf(scene.you(e.recipient),time).filter { it.isNotEmpty() }.joinToString(" · "),
                    Modifier.weight(1f).padding(start=10.dp,top=9.dp,end=4.dp).alpha(faded),fontSize=14.sp,lineHeight=19.sp,color=c.onSurfaceVariant,
                    maxLines=2,overflow=TextOverflow.Ellipsis)
            }
            when {
                look.still -> {}
                off && scene.undoable(e) -> Box(Modifier.heightIn(min=48.dp).clickable(role=Role.Button,onClick=undo)
                    .semantics { contentDescription=t("Cofnij wykonanie","Undo completion")+" · "+e.title }.padding(horizontal=12.dp),
                    contentAlignment=Alignment.Center){Text(t("Cofnij","Undo"),fontSize=14.sp,fontWeight=FontWeight.SemiBold,color=c.primary)}
                scene.completes(e) -> Box(Modifier.size(48.dp,42.dp).clip(androidx.compose.foundation.shape.CircleShape).clickable(enabled=idle,role=Role.Button,onClick=tick)
                    .semantics { contentDescription=t("Wykonaj","Complete")+" · "+e.title },contentAlignment=Alignment.Center) {
                    val ink=if(idle)c.primary else c.outline
                    Box(Modifier.size(30.dp).dashed(ink,15.dp,2.dp),contentAlignment=Alignment.Center){Glyph("check",15,ink,true)}
                }
                !quest && !off -> Box(Modifier.padding(top=10.dp,end=14.dp).semantics { contentDescription=if(reward)t("Nagroda","Reward") else t("Kara","Penalty") }) {
                    Glyph(if(reward)"gift" else "warn",20,board.ink(reward,c.error))
                }
            }
        }
        if(below)due(Modifier.padding(start=11.dp,top=if(open)5.dp else 0.dp,end=11.dp))
        val primary=if(look.still)null else e.primaryAction(scene.me,scene.keeper,scene.retry)
        @Composable fun button() {
            if(open && !look.still && scene.volunteers(e)) { VolunteerButton(scene,e,click=volunteer);return }
            if(quest || off || primary==null && !(e.state=="review" && scene.keeper))return
            val ink=board.ink(reward,c.error)
            val decides=e.state=="review"
            val label=if(decides || primary==null)t("Rozpatrz","Review") else primary.label(pl)
            Box(Modifier.heightIn(min=44.dp).clip(RoundedCornerShape(11.dp)).background(ink.copy(alpha=.133f))
                .clickable(enabled=idle,role=Role.Button){if(decides || primary==null)review() else settle(primary)}
                .semantics { contentDescription=label+" · "+e.title }.padding(horizontal=14.dp),contentAlignment=Alignment.Center) {
                Text(label,fontSize=14.sp,fontWeight=FontWeight.Bold,color=if(idle)ink else c.onSurfaceVariant)
            }
        }
        val large=largeText()
        Row(Modifier.fillMaxWidth().heightIn(min=34.dp).padding(start=11.dp,top=if(open)6.dp else 1.dp,end=if(open && !large)7.dp else 11.dp,bottom=7.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Text(scene.title(e),Modifier.weight(1f).alpha(faded),fontSize=18.sp,lineHeight=24.sp,fontWeight=FontWeight.Bold,maxLines=3,overflow=TextOverflow.Ellipsis)
            if(off)Stamp(stateLabel(e,pl))
            else if(quest && e.cfg.value("unit").isNotEmpty())Box(Modifier.semantics { contentDescription=t("Powtarza się","Repeats") }){Seal("repeat",24)}
            if(!large)button()
        }
        if(large)Box(Modifier.padding(start=11.dp,end=11.dp,bottom=7.dp)){button()}
        scene.waiting[e.id]?.let { Text(t("Czeka na połączenie · ","Waiting for a connection · ")+commandLabel("game",it,pl),
            Modifier.padding(start=11.dp,end=11.dp,bottom=7.dp),fontSize=13.sp,lineHeight=18.sp,color=c.primary) }
        @Composable fun band(stake:Stake,reward:Boolean,modifier:Modifier)=StakeBand(stake,reward,modifier,
            label=if(!reward)t("Kara","Penalty") else if(stake.lost)t("Nagroda niedostępna","Reward not available") else t("Nagroda","Reward"))
        if(large) {
            win?.let { band(it,true,Modifier.fillMaxWidth().height(IntrinsicSize.Min).alpha(faded)) }
            risk?.let { band(it,false,Modifier.fillMaxWidth().height(IntrinsicSize.Min).alpha(faded)) }
        } else if(win!=null || risk!=null)Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).alpha(faded),horizontalArrangement=Arrangement.spacedBy(1.dp)) {
            win?.let { band(it,true,Modifier.weight(1f)) }
            risk?.let { band(it,false,Modifier.weight(1f)) }
        }
    }
}

// The card under the finger while it is dragged. It stays above the finger and glides below it near the top, where
// it would cover the people. "at" is read only while placing, so following the finger redraws nothing.
@Composable
internal fun CarriedCard(scene:BoardScene,e:Entry,at:()->Offset?) {
    val density=LocalDensity.current
    var height by remember { mutableIntStateOf(0) }
    val below=remember { Animatable(0f) }
    val appear=remember { Animatable(0f) }
    LaunchedEffect(Unit) { appear.animateTo(1f,tween(140)) }
    LaunchedEffect(Unit) {
        var side:Boolean?=null
        snapshotFlow { at()?.y to height }.collect { (y,tall) ->
            if(y==null || tall==0)return@collect
            with(density) {
                // The two limits differ, so a finger resting between them does not flip the card back and forth.
                val limit=tall+108.dp.toPx()
                val next=when(side) { null -> y<limit; true -> y<limit+24.dp.toPx(); false -> y<limit-24.dp.toPx() }
                if(next!=side) {
                    val goal=if(next)1f else 0f
                    val first=side==null
                    side=next
                    launch { if(first)below.snapTo(goal) else below.animateTo(goal,spring(Spring.DampingRatioNoBouncy,Spring.StiffnessMediumLow)) }
                }
            }
        }
    }
    Box(Modifier.layout { measurable,limits ->
        val card=measurable.measure(limits)
        height=card.height
        val edge=8.dp.toPx()
        layout(card.width,card.height) {
            at()?.let { point ->
                val x=(point.x-card.width/2f).coerceIn(edge,maxOf(edge,limits.maxWidth-card.width-edge))
                val above=point.y-card.height-28.dp.toPx()
                val y=above+(point.y+56.dp.toPx()-above)*below.value
                card.placeWithLayer(x.toInt(),y.toInt()) { alpha=appear.value;scaleX=.92f+.08f*appear.value;scaleY=scaleX }
            }
        }
    }.width(250.dp).clearAndSetSemantics {}) {
        BoardCard(scene,e,CardLook(held=true,still=true),Modifier,{},{},{},{}) {}
    }
}

// A closed entry in the archive under Done and in the search results.
@Composable
internal fun PastRow(scene:BoardScene,e:Entry,open:()->Unit) {
    val c=MaterialTheme.colorScheme
    val icon=when(e.state) { "done","late","redeemed","executed" -> "check"; else -> "close" }
    Row(Modifier.fillMaxWidth().heightIn(min=50.dp).clickable(role=Role.Button,onClick=open).padding(horizontal=11.dp,vertical=6.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)) {
        Glyph(if(e.kind=="quest")icon else if(e.kind=="reward")"gift" else "warn",16,c.onSurfaceVariant,true)
        Column(Modifier.weight(1f)) {
            Text(scene.title(e),fontSize=15.sp,lineHeight=21.sp,maxLines=3,overflow=TextOverflow.Ellipsis)
            Text(listOf(scene.you(e.recipient),scene.time(e),stateLabel(e,scene.pl).takeIf { e.state!="done" }.orEmpty()).filter { it.isNotEmpty() }.joinToString(", "),
                fontSize=13.sp,lineHeight=18.sp,color=c.onSurfaceVariant)
        }
    }
    HorizontalDivider(color=c.outlineVariant)
}
