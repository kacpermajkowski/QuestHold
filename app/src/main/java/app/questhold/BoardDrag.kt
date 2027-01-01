package app.questhold

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

internal class BoardDrag {
    val targets = DropTargets()
    var moving by mutableStateOf<MovingQuest?>(null)
        private set

    fun lift(id: String) {
        moving = MovingQuest(id)
    }

    fun clear() {
        moving = null
    }
}

internal class MovingQuest(val id: String) {
    // At first the card is lifted in place. The position follows the finger once it moves.
    var at by mutableStateOf<Offset?>(null)
    val carried by derivedStateOf { at != null }
    // Browsing another month during a drag keeps the selected day and its gesture alive.
    var months by mutableIntStateOf(0)
}

internal fun Modifier.dragQuest(
    id: String,
    drag: BoardDrag,
    coordinates: () -> LayoutCoordinates?,
    latest: () -> Entry?,
    lift: (Entry) -> Unit,
    drop: (Entry, String?) -> Unit,
): Modifier = pointerInput(id) {
    var travelled = Offset.Zero
    detectDragGesturesAfterLongPress(
        onDragStart = {
            travelled = Offset.Zero
            if (drag.moving == null) latest()?.let(lift)
        },
        onDragEnd = {
            val at = drag.moving?.takeIf { it.id == id }?.at
            if (at != null) {
                val entry = latest()
                if (entry != null) drop(entry, drag.targets.at(at)) else drag.clear()
            }
        },
        onDragCancel = {
            if (drag.moving?.let { it.id == id && it.at != null } == true) drag.clear()
        },
    ) { change, by ->
        val card = drag.moving?.takeIf { it.id == id } ?: return@detectDragGesturesAfterLongPress
        change.consume()
        travelled += by
        val row = coordinates()?.takeIf { it.isAttached }
        val board = drag.targets.board?.takeIf { it.isAttached }
        if (row != null && board != null && (card.at != null || travelled.getDistance() > 8.dp.toPx())) {
            card.at = board.localPositionOf(row, change.position)
        }
    }
}

@Composable
internal fun rememberBoardDropHover(drag: BoardDrag, peopleBar: ScrollState): State<String?> {
    val view = LocalView.current
    val hover = remember { mutableStateOf<String?>(null) }
    val moving = drag.moving
    LaunchedEffect(moving) {
        hover.value = null
        val card = moving ?: return@LaunchedEffect
        val edge = 36 * view.resources.displayMetrics.density
        var framesOverTarget = 0
        while (isActive) {
            val at = card.at
            // The target can change while the finger rests and the people bar scrolls.
            val target = at?.let(drag.targets::at)
            framesOverTarget = if (target != null && target == hover.value) framesOverTarget + 1 else 0
            hover.value = target
            // About 0.7 seconds over a month arrow turns the page.
            if (framesOverTarget == 44 && target?.startsWith(DropTargets.MONTH) == true) {
                card.months += target.removePrefix(DropTargets.MONTH).toInt()
                framesOverTarget = 0
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            }
            val width = drag.targets.board?.takeIf { it.isAttached }?.size?.width ?: 0
            if (at != null && at.y < 3 * edge) {
                if (at.x < edge) peopleBar.scrollTo((peopleBar.value - edge / 6).toInt())
                else if (at.x > width - edge) peopleBar.scrollTo((peopleBar.value + edge / 6).toInt())
            }
            delay(16)
        }
    }
    return hover
}
