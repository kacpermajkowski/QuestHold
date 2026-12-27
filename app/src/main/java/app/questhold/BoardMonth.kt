package app.questhold

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.DrawStyle
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.floor
import kotlin.math.roundToInt

// Quests of one day. Failed ones are closed, overdue ones still open, and the rest up to "total" is still to do, "mine" of it by you.
internal class DayCount(val done:Int,val failed:Int,val overdue:Int,val total:Int,val mine:Int=0)
internal fun dayCount(items:List<Entry>,scene:BoardScene)=DayCount(items.count { it.completed },items.count { it.closed && !it.completed },items.count { scene.late(it) },
    items.size,items.count { !it.closed && !scene.late(it) && it.recipient==scene.me })

private const val MIDDLE=1200
private val rowHeight=48.dp
private fun monthIndex(month:YearMonth)=month.year*12+month.monthValue-1
private fun monthAt(index:Int)=YearMonth.of(Math.floorDiv(index,12),Math.floorMod(index,12)+1)
private fun daysBefore(month:YearMonth)=month.atDay(1).dayOfWeek.value-1
private fun weekRows(month:YearMonth)=(daysBefore(month)+month.lengthOfMonth()+6)/7

// Each month is a page with only its own days. The day decides which one shows, and a swipe selects a day in the next month.
// "marked" differs from it only while a dragged quest looks into other months.
@Composable
internal fun MonthCalendar(scene:BoardScene,day:LocalDate,selectedDay:()->LocalDate,counts:(LocalDate)->DayCount?,targets:DropTargets,over:String?,moving:Boolean,
                           modifier:Modifier=Modifier,marked:LocalDate=day,choose:(LocalDate)->Unit) {
    val c=MaterialTheme.colorScheme
    val month=YearMonth.from(day)
    val base=rememberSaveable { monthIndex(month) }
    fun pageOf(of:YearMonth)=(monthIndex(of)-base+MIDDLE).coerceIn(0,2*MIDDLE)
    fun monthOf(page:Int)=monthAt(base+page-MIDDLE)
    val pager=rememberPagerState(pageOf(month)){2*MIDDLE+1}
    val latestDay by rememberUpdatedState(selectedDay)
    val latestToday by rememberUpdatedState(scene.today)
    val latestChoose by rememberUpdatedState(choose)
    val held by pager.interactionSource.collectIsDraggedAsState()
    // The pager is on its way to a month chosen elsewhere, so the pages it passes mean nothing.
    var gliding by remember { mutableStateOf(false) }
    LaunchedEffect(pager) {
        var aim=pager.currentPage
        var glide:Job?=null
        var wasHeld=false
        var before=latestDay()
        // A new selected month always moves the pager. Any other page in the middle comes from a swipe
        // and is selected as soon as the finger is up, while the page still slides into place.
        snapshotFlow {
            Triple(pageOf(YearMonth.from(latestDay())),pager.currentPage.takeUnless { held || gliding },held)
        }.collect { (selected,swiped,holding) ->
            if(holding && !wasHeld)before=latestDay()
            wasHeld=holding
            if(selected!=aim) {
                aim=selected
                before=latestDay()
                glide?.cancelAndJoin()
                gliding=!holding
                if(!holding)glide=launch { try { pager.animateScrollToPage(selected) } finally { gliding=false } }
            } else if(swiped!=null && swiped!=aim) {
                aim=swiped
                val next=monthOf(swiped)
                // A swipe that turns back at the last moment keeps the day it started from.
                latestChoose(when(next) { YearMonth.from(before) -> before;YearMonth.from(latestToday) -> latestToday;else -> next.atDay(1) })
            }
        }
    }
    val configuration=LocalViewConfiguration.current
    val swipeConfiguration=remember(configuration) {
        // Give the enclosing vertical scroll first chance at diagonal drags.
        object:ViewConfiguration by configuration { override val touchSlop=configuration.touchSlop*1.75f }
    }
    val locale=if(scene.pl)Locale.forLanguageTag("pl") else Locale.ENGLISH
    val names=remember(locale) {
        val format=DateTimeFormatter.ofPattern("EEE",locale)
        // Any Monday will do.
        (0L..6L).map { LocalDate.of(2024,1,1).plusDays(it).format(format).removeSuffix(".").replaceFirstChar { first -> first.titlecase(locale) } }
    }
    val spoken=remember(locale){DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy",locale)}
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().clearAndSetSemantics {}) {
            for(name in names)Text(name,Modifier.weight(1f),color=c.onSurfaceVariant,fontSize=fixedText(13f),lineHeight=fixedText(22f),textAlign=TextAlign.Center,maxLines=1)
        }
        // The pager is always six weeks high. What shows of it follows the swipe and grows early, so that a longer month is not cut off.
        CompositionLocalProvider(LocalViewConfiguration provides swipeConfiguration) {
            HorizontalPager(pager,Modifier.fillMaxWidth().clipToBounds().layout { measurable,constraints ->
                val full=measurable.measure(constraints.copy(minHeight=0,maxHeight=Constraints.Infinity))
                val place=pager.currentPage+pager.currentPageOffsetFraction
                val left=floor(place).toInt()
                val part=place-left
                val before=weekRows(monthOf(left))
                val after=weekRows(monthOf(left+1))
                val rows=if(after>before)before+(after-before)*(part*3).coerceAtMost(1f) else after+(before-after)*((1-part)*3).coerceAtMost(1f)
                layout(full.width,(rows*rowHeight.toPx()).roundToInt()) { full.place(0,0) }
            }.height(rowHeight*6),verticalAlignment=Alignment.Top,userScrollEnabled=!moving) { page ->
                val shown=monthOf(page)
                val start=shown.atDay(1).minusDays(daysBefore(shown).toLong())
                val settled=page==pager.settledPage
                Column(Modifier.fillMaxWidth()) {
                    for(week in 0 until weekRows(shown))Row(Modifier.fillMaxWidth()) {
                        for(place in 0..6) {
                            val date=start.plusDays(week*7L+place)
                            if(YearMonth.from(date)!=shown) { Spacer(Modifier.weight(1f).height(rowHeight));continue }
                            val offset=ChronoUnit.DAYS.between(scene.today,date)
                            key(offset) {
                                MonthCell(scene,date,date==marked,offset,counts(date),spoken,
                                    if(settled && offset>=0)targets else null,moving,moving && over=="d$offset",Modifier.weight(1f)) { choose(date) }
                            }
                        }
                    }
                }
            }
        }
    }
}

// The mark of today is a rounded square turned by 45 degrees. These are half of its side and its corner.
private val todayHalf=17.5.dp
private val todayCorner=7.dp
private fun DrawScope.drawDiamond(color:Color,half:Float,corner:Float,style:DrawStyle=Fill)=rotate(45f) {
    drawRoundRect(color,center-Offset(half,half),Size(half*2,half*2),CornerRadius(corner),style)
}
// The outline before it is turned. It starts in the middle of the corner that ends up on top, and goes clockwise.
private fun diamondRing(center:Offset,half:Float,corner:Float)=Path().apply {
    val inner=half-corner
    fun curve(x:Float,y:Float,start:Float,sweep:Float,first:Boolean=false)=arcTo(Rect(center+Offset(x,y),corner),start,sweep,first)
    curve(-inner,-inner,225f,45f,true)
    curve(inner,-inner,270f,90f)
    curve(inner,inner,0f,90f)
    curve(-inner,inner,90f,90f)
    curve(-inner,-inner,180f,45f)
    close()
}

@Composable
private fun MonthCell(scene:BoardScene,date:LocalDate,chosen:Boolean,offset:Long,count:DayCount?,spoken:DateTimeFormatter,
                      targets:DropTargets?,moving:Boolean,hit:Boolean,modifier:Modifier,click:()->Unit) {
    val c=MaterialTheme.colorScheme
    val shape=RoundedCornerShape(16.dp)
    val target="c:d$offset"
    if(targets!=null)DisposableEffect(targets,target) { onDispose { targets.forget(target) } }
    val total=count?.total ?: 0
    val done=count?.done ?: 0
    val failed=count?.failed ?: 0
    val overdue=count?.overdue ?: 0
    val mine=count?.mine ?: 0
    // A color means the same on every day. Each has at least 3:1 contrast with the background. In the dark theme green and coral stay clearly lighter than red.
    val green=if(c.dark)Color(0xFF8BE0B0) else c.primary
    val red=Color(if(c.dark)0xFFEE5468 else 0xFFC62B45)
    val coral=if(c.dark)c.error else Color(0xFFE66A48)
    val todo=Color(if(c.dark)0xFF6E636B else 0xFF82938B)
    val now=offset==0L
    Box(modifier.height(rowHeight).then(if(targets==null)Modifier else Modifier.drop(targets,target))
        .alpha(if(moving && offset<0).4f else 1f).clip(shape)
        .then(if(hit)Modifier.border(2.dp,c.primary,shape) else Modifier).clickable(role=Role.Button,onClick=click)
        .clearAndSetSemantics {
            contentDescription=listOfNotNull(date.format(spoken),if(offset==0L)scene.t("dzisiaj","today") else null,
                if(total>0)scene.t("zrobione: $done z $total","$done of $total done") else null,
                if(failed>0)scene.t("nieudane: $failed","$failed failed") else null,
                if(overdue>0)scene.t("zaległe: $overdue","$overdue overdue") else null,
                if(mine>0)scene.t("dla Ciebie: $mine","$mine for you") else null).joinToString(", ")
            role=Role.Button
            selected=chosen
            onClick { click();true }
        }.drawBehind {
            // Today is a diamond, with or without quests. The chosen day is filled in the same color, whichever day it is.
            if(chosen) { if(now)drawDiamond(c.onSurface,11.dp.toPx(),5.dp.toPx()) else drawCircle(c.onSurface,14.dp.toPx()) }
            if(now && !chosen && total==0) {
                val line=1.5.dp.toPx()
                drawDiamond(c.primary,todayHalf.toPx()-line/2,todayCorner.toPx(),Stroke(line))
            }
            if(total>0) {
                val line=(if(now)4.5.dp else 3.5.dp).toPx()
                val across=40.dp.toPx()-line
                val corner=Offset((size.width-across)/2,(size.height-across)/2)
                val stroke=Stroke(line,cap=StrokeCap.Butt)
                val diamond=if(now)diamondRing(center,todayHalf.toPx()-line/2,todayCorner.toPx()) else null
                val measure=diamond?.let { PathMeasure().apply { setPath(it,false) } }
                // Each quest takes an equal part of the ring: done first, then failed, overdue and the rest.
                var from=0
                for((number,color) in listOf(done to green,failed to red,overdue to coral,total-done-failed-overdue to todo)) {
                    if(number==0)continue
                    if(diamond==null || measure==null)drawArc(color,-90f+360f*from/total,360f*number/total,false,corner,Size(across,across),style=stroke)
                    else {
                        val part=if(number==total)diamond else Path().also { measure.getSegment(measure.length*from/total,measure.length*(from+number)/total,it,true) }
                        rotate(45f) { drawPath(part,color,style=stroke) }
                    }
                    from+=number
                }
            }
        },contentAlignment=Alignment.Center) {
        Text(date.dayOfMonth.toString(),fontSize=fixedText(15f),lineHeight=fixedText(19f),
            color=if(chosen)c.surface else if(now)c.primary else if(offset<0)c.onSurfaceVariant else c.onSurface,
            fontWeight=if(chosen || now)FontWeight.Bold else FontWeight.Normal,maxLines=1)
    }
}
