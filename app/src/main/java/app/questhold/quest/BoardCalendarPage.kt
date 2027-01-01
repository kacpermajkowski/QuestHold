package app.questhold

import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.drop
import java.time.LocalDate

@Composable
internal fun BoardCalendarPage(
    scene: BoardScene,
    quests: BoardQuests,
    day: LocalDate,
    selectedDay: () -> LocalDate,
    drag: BoardDrag,
    moved: Boolean,
    over: String?,
    step: (Int) -> Unit,
    pick: (LocalDate) -> Unit,
    card: @Composable (Entry, LocalDate?, Modifier) -> Unit,
) {
    fun visible(): LocalDate {
        val selected = selectedDay()
        val months = drag.moving?.months ?: 0
        return if (months == 0) selected else selected.withDayOfMonth(1).plusMonths(months.toLong())
    }

    UnderCalendar({
        Column {
            MonthBar(scene, visible(), step, drag.targets, over) { pick(scene.today) }
            MonthCalendar(
                scene, visible(), ::visible, quests::counts, drag.targets, over, moved,
                Modifier.guide(Tip.MONTH).padding(horizontal = 12.dp), day, pick,
            )
        }
    }) { scroll ->
        DayPager(day, drag.moving == null, Modifier.weight(1f).fillMaxWidth(), pick) { date, shown ->
            val list = rememberLazyListState()
            if (shown) SideEffect { scroll.list = list }
            QuestList(scene, listOf(quests.calendarDay(date)), card, list)
        }
    }
}

// Days as pages, and whether each is the one in view. A swipe chooses a day, and a day chosen elsewhere shows at once, without sliding.
@Composable
private fun DayPager(day:LocalDate,swipe:Boolean,modifier:Modifier,choose:(LocalDate)->Unit,content:@Composable (LocalDate,Boolean)->Unit) {
    val first=remember { LocalDate.of(2000,1,1).toEpochDay() }
    val place=(day.toEpochDay()-first).toInt()
    val pager=rememberPagerState(place){40000}
    val current by rememberUpdatedState(place)
    val pick by rememberUpdatedState(choose)
    val dragged by pager.interactionSource.collectIsDraggedAsState()
    // Only a finger changes the day. An interrupted animation can settle on a page that nobody chose.
    var byHand by remember { mutableStateOf(false) }
    LaunchedEffect(dragged){if(dragged)byHand=true}
    LaunchedEffect(place) {
        // A day chosen elsewhere wins over a swipe that is still settling.
        if(pager.currentPage!=place && !dragged)byHand=false
        if(pager.currentPage!=place)pager.scrollToPage(place)
    }
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.drop(1).collect { if(byHand) { byHand=false;if(it!=current)pick(LocalDate.ofEpochDay(first+it)) } }
    }
    HorizontalPager(pager,modifier,userScrollEnabled=swipe,verticalAlignment=Alignment.Top) { content(LocalDate.ofEpochDay(first+it),pager.currentPage==it) }
}
