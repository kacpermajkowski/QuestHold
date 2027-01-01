package app.questhold

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

// Where an entry belongs on the board.
internal enum class BoardColumn { OVERDUE,TODAY,TOMORROW,LATER,UNDATED,DONE }

// A quest closed on the current board stays where the action was taken.
internal fun BoardScene.boardColumn(entry: Entry, retained: Map<String, BoardColumn>): BoardColumn =
    retained[entry.id] ?: if (entry.closed) BoardColumn.DONE else entry.column(today, zone, now)

// The giver can move a missed quest to a later day. It still counts as overdue.
internal val Entry.postponed get()=row.optBoolean("overdue") && row.value("overdue_at").let { missed ->
    val due=row.value("deadline")
    missed.isNotBlank() && (due.isBlank() || instant(due)>instant(missed))
}

internal fun Entry.column(today:LocalDate,zone:ZoneId,now:Instant):BoardColumn {
    val due=row.value("deadline").takeIf { it.isNotBlank() }?.let(::instant) ?: return BoardColumn.UNDATED
    if(state!="done" && (due<=now || row.optBoolean("overdue") && !postponed))return BoardColumn.OVERDUE
    val date=due.atZone(zone).toLocalDate()
    return when {
        // Completed on time just before midnight.
        date<=today -> BoardColumn.TODAY
        date==today.plusDays(1) -> BoardColumn.TOMORROW
        else -> BoardColumn.LATER
    }
}
