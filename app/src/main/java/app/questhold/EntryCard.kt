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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.launch
import java.time.*
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// The colors of the board that the shared theme lacks.
internal class BoardColors(val dark:Boolean,val gold:Color,val goldBand:Color,val high:Color,val card:Color,val anyone:Color,
                           // Volunteering is blue in the opened quest, so it never looks like being assigned.
                           val volunteer:Color,val volunteerBand:Color,val onVolunteer:Color)
private val darkBoard=BoardColors(true,Color(0xFFF1CE8C),Color(0xFF3F352A),Color(0xFF352D34),Color(0xFF352D34),Color(0xFF4C424A),
    Color(0xFF8FC4F7),Color(0xFF20374B),Color(0xFF151E1C))
private val lightBoard=BoardColors(false,Color(0xFF8A6200),Color(0xFFFBF5E2),Color(0xFFE9EFEC),Color(0xFFFFFFFF),Color(0xFFE9EFEC),
    Color(0xFF1C64AE),Color(0xFFE6F1FB),Color(0xFFFFFFFF))
@Composable internal fun boardColors()=if(MaterialTheme.colorScheme.surface.luminance()<.5f)darkBoard else lightBoard

// Each person keeps one color on every device. The deep tone marks people on a light background.
internal class PersonColor(val soft:Color,val deep:Color)
internal val personColors=listOf(0xFFA8DCB8 to 0xFF106453,0xFFA9CDF5 to 0xFF1C64AE,0xFFF6B3C4 to 0xFFB5366C,0xFFEFC27A to 0xFF8F5600,
    0xFFCDBDF7 to 0xFF6C49BC,0xFFF3B79F to 0xFFA8421F,0xFFCADD93 to 0xFF4A6B12,0xFF98DBE5 to 0xFF0E6472,0xFFE8BFEC to 0xFF863C96)
    .map { (soft,deep) -> PersonColor(Color(soft),Color(deep)) }
internal val darkInk=Color(0xFF1C1720)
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
internal class BoardScene(val pl:Boolean,val me:String,val keeper:Boolean,val people:Map<String,String>,
                          val roles:Map<String,String>,val now:Instant,val zone:ZoneId,val waiting:Map<String,String>) {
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
    fun completes(e:Entry)=!e.closed && e.clear!=null && (e.recipient==me || keeper || e.recipient.isBlank()) &&
        // The server accepts a repetition up to a year ahead.
        (e.upcoming.isEmpty() || instant(e.row.value("deadline"))<now.plusSeconds(365*86400L))
    // Undoing a completion that still waits for a connection is safe, because the queue keeps their order.
    fun undoable(e:Entry)=e.clear!=null && e.canUndo(me,now) && (idle(e) || waiting[e.id]=="complete")
    fun late(e:Entry)=!e.closed && e.column(today,zone)==BoardColumn.OVERDUE
    fun due(e:Entry)=e.row.value("deadline").takeIf { it.isNotBlank() }?.let { instant(it).atZone(zone).toLocalDate() }
    fun title(e:Entry)=if(e.clear!=null)e.title else t("Oczekiwanie na klucz","Waiting for key")
    // Under the heading of "day" only the time remains, unless the quest is there for another reason than that day.
    fun time(e:Entry,day:LocalDate?=null):String {
        val at=e.row.value(if(e.closed)"changed" else "deadline")
        return dueLabel(at,today,pl,zone,day!=null && !late(e) && at.isNotBlank() && instant(at).atZone(zone).toLocalDate()==day)
    }
}

internal fun stateLabel(e:Entry,pl:Boolean)=when(e.state) {
    "done","late" -> if(pl)"Gotowe" else "Done"
    "failed" -> if(pl)"Porażka" else "Failed"
    "cancelled" -> if(pl)"Anulowano" else "Cancelled"
    else -> if(pl)"Aktywne" else "Active"
}

internal val Entry.openToAll get()=!closed && recipient.isBlank()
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

// "day" is the heading the entry stands under.
internal class CardLook(val day:LocalDate?=null,val fresh:Boolean=false,val held:Boolean=false,val dim:Boolean=false,val still:Boolean=false)

// A ring that fills up with what is done.
@Composable
internal fun ProgressRing(part:Float,size:Dp,width:Dp,modifier:Modifier=Modifier,content:@Composable BoxScope.()->Unit={}) {
    val c=MaterialTheme.colorScheme
    val shown by animateFloatAsState(part,tween(350),label="progress")
    Box(modifier.size(size).drawBehind {
        val line=width.toPx()
        val box=androidx.compose.ui.geometry.Size(this.size.width-line,this.size.height-line)
        drawArc(c.track,0f,360f,false,Offset(line/2,line/2),box,style=Stroke(line))
        if(shown>0f)drawArc(c.primary,-90f,360f*shown,false,Offset(line/2,line/2),box,style=Stroke(line,cap=StrokeCap.Round))
    },contentAlignment=Alignment.Center,content=content)
}
// The empty part of a ring.
internal val ColorScheme.track get()=if(dark)surfaceContainerHighest else outlineVariant

// A tap on the ring completes the quest, and on the check takes that back. Your own quests of today have a bright ring,
// overdue ones a red one, and quests for anyone a dashed one. A dot means that this person cannot complete the quest.
@Composable
private fun QuestRing(scene:BoardScene,e:Entry,look:CardLook,tick:()->Unit,undo:()->Unit) {
    val c=MaterialTheme.colorScheme
    val idle=scene.idle(e)
    val late=scene.late(e)
    val bright=e.recipient==scene.me && scene.due(e)==scene.today
    val ticks=!look.still && scene.completes(e)
    val undoes=!look.still && scene.undoable(e)
    val touch=when {
        ticks -> Modifier.clip(CircleShape).clickable(enabled=idle,role=Role.Button,onClick=tick)
            .semantics { contentDescription=scene.t("Wykonaj","Complete")+" · "+e.title }
        undoes -> Modifier.clip(CircleShape).clickable(role=Role.Button,onClick=undo)
            .semantics { contentDescription=scene.t("Cofnij wykonanie","Undo completion")+" · "+e.title }
        else -> Modifier
    }
    Box(Modifier.size(52.dp).then(touch),contentAlignment=Alignment.Center) {
        if(e.closed) {
            val done=e.completed
            Box(Modifier.size(32.dp).background(if(done)lerp(c.surface,c.primary,.28f) else c.track,CircleShape),contentAlignment=Alignment.Center) {
                Glyph(if(done)"check" else "close",if(done)19 else 15,if(done)c.primary else c.onSurfaceVariant,true)
            }
            return@Box
        }
        val ink=when { late -> c.error;bright -> c.primary;e.recipient.isBlank() || e.recipient==scene.me -> c.onSurfaceVariant;else -> c.outline.copy(alpha=.75f) }
        Canvas(Modifier.size(33.dp)) {
            val line=(if(late || bright)3.dp else 2.2.dp).toPx()
            val radius=(size.width-line)/2
            val alpha=if(idle)1f else .45f
            val dash=(2*PI*radius/22).toFloat()
            drawCircle(ink,radius,style=if(e.recipient.isBlank())Stroke(line,cap=StrokeCap.Round,pathEffect=PathEffect.dashPathEffect(floatArrayOf(dash*.95f,dash*1.05f)))
                else Stroke(line),alpha=alpha)
            if(!scene.completes(e))drawCircle(ink,3.5.dp.toPx(),alpha=alpha)
        }
    }
}

// Volunteers for a quest anyone can do, small, with a raised hand after them.
@Composable
private fun Volunteers(scene:BoardScene,people:List<String>) {
    val c=MaterialTheme.colorScheme
    Row(Modifier.clearAndSetSemantics { contentDescription=scene.t("Zgłoszeni: ","Volunteers: ")+people.joinToString(", ",transform=scene::you) },
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
        for(person in people.take(3))PersonMark(scene,person,personShape(20),DpSize(20.dp,20.dp),10f)
        if(people.size>3)Text("+"+(people.size-3),fontSize=14.sp,lineHeight=19.sp,color=c.onSurfaceVariant)
        Glyph("hand",16,c.onSurfaceVariant,true)
    }
}

// The raised hand. Filled once this person volunteered.
@Composable
private fun HandButton(scene:BoardScene,e:Entry,click:()->Unit) {
    val c=MaterialTheme.colorScheme
    val on=scene.me in e.volunteers(scene.me)
    val idle=scene.idle(e)
    Box(Modifier.size(52.dp).clip(RoundedCornerShape(16.dp)).clickable(enabled=idle,role=Role.Button,onClick=click)
        .semantics { contentDescription=(if(on)scene.t("Wycofaj się","Withdraw") else scene.t("Zgłaszam się","Volunteer"))+" · "+e.title },contentAlignment=Alignment.Center) {
        Box(Modifier.size(42.dp).background(if(on)c.primary else c.raised,RoundedCornerShape(13.dp)),contentAlignment=Alignment.Center) {
            Glyph("hand",22,(if(on)c.onPrimary else c.primary).copy(alpha=if(idle)1f else .45f),true)
        }
    }
}

// The words of an entry: the title, and under it the time and what else matters.
@Composable
private fun QuestWords(scene:BoardScene,e:Entry,day:LocalDate?,modifier:Modifier) {
    val c=MaterialTheme.colorScheme
    val late=scene.late(e)
    val strong=!e.closed && e.recipient==scene.me && (late || scene.due(e)==scene.today)
    val time=scene.time(e,day)
    val state=if(e.closed && e.state!="done")stateLabel(e,scene.pl) else ""
    val volunteers=e.volunteers(scene.me)
    val repeats=!e.closed && e.cfg.value("unit").isNotEmpty()
    Column(modifier) {
        Text(scene.title(e),fontSize=17.sp,lineHeight=22.sp,fontWeight=if(strong)FontWeight.Bold else FontWeight.Normal,
            color=if(e.closed)c.onSurfaceVariant else c.onSurface,maxLines=3,overflow=TextOverflow.Ellipsis)
        if(time.isNotEmpty() || state.isNotEmpty() || volunteers.isNotEmpty() || repeats)
            Row(Modifier.padding(top=2.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                val ink=if(late)c.error else c.onSurfaceVariant
                if(late)Glyph("clock",16,ink,true)
                val words=listOf(state,time).filter { it.isNotEmpty() }.joinToString(" · ")
                if(words.isNotEmpty())Text(words,Modifier.weight(1f,false),fontSize=15.sp,lineHeight=20.sp,color=ink,fontWeight=if(late)FontWeight.Bold else FontWeight.Normal)
                if(repeats)Box(Modifier.semantics { contentDescription=scene.t("Powtarza się","Repeats") }){Glyph("repeat",16,ink,true)}
                if(volunteers.isNotEmpty())Volunteers(scene,volunteers)
            }
        scene.waiting[e.id]?.let { Text(scene.t("Czeka na połączenie · ","Waiting for a connection · ")+commandLabel("game",it,scene.pl),
            Modifier.padding(top=2.dp),fontSize=14.sp,lineHeight=19.sp,color=c.quiet) }
    }
}

@Composable
private fun Assignee(scene:BoardScene,e:Entry)=Box(Modifier.size(52.dp).clearAndSetSemantics { contentDescription=scene.you(e.recipient) },contentAlignment=Alignment.Center) {
    PersonMark(scene,e.recipient,personShape(38),DpSize(38.dp,38.dp),17f,Modifier.alpha(if(e.closed).38f else 1f))
}

// One entry on the board: the ring to complete it, what it is, and whose it is. The parent handles taps and dragging through "touch".
@Composable
internal fun BoardCard(scene:BoardScene,e:Entry,look:CardLook,touch:Modifier,tick:()->Unit,undo:()->Unit,volunteer:()->Unit) {
    val c=MaterialTheme.colorScheme
    val shape=RoundedCornerShape(24.dp)
    val lift by animateFloatAsState(if(look.held)1f else 0f,tween(160),label="lift")
    val shown by animateFloatAsState(if(look.dim).35f else 1f,tween(160),label="dim")
    val marked=look.held || look.fresh
    Row(Modifier.fillMaxWidth().graphicsLayer {
        alpha=shown
        rotationZ=-lift
        scaleX=1f+.02f*lift
        scaleY=scaleX
        shadowElevation=14.dp.toPx()*lift
        this.shape=shape
    }.clip(shape).then(if(marked)Modifier.background(c.surfaceContainer).border(RING,c.primary,shape) else Modifier).then(touch)
        .heightIn(min=66.dp).padding(horizontal=4.dp,vertical=6.dp),verticalAlignment=Alignment.CenterVertically) {
        QuestRing(scene,e,look,tick,undo)
        QuestWords(scene,e,look.day,Modifier.weight(1f).padding(start=9.dp,end=6.dp))
        if(scene.volunteers(e) && !look.still)HandButton(scene,e,volunteer) else Assignee(scene,e)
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
        BoardCard(scene,e,CardLook(held=true,still=true),Modifier,{},{}) {}
    }
}

// A closed entry in the archive and in the search results.
@Composable
internal fun PastRow(scene:BoardScene,e:Entry,open:()->Unit)=
    BoardCard(scene,e,CardLook(still=true),Modifier.clickable(role=Role.Button,onClick=open),{},{}) {}
