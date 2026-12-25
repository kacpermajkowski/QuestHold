package app.questhold

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

// The columns of the board, from left to right.
internal enum class BoardColumn(private val pl:String,private val en:String) {
    OVERDUE("Zaległe","Overdue"),
    TODAY("Dzisiaj","Today"),
    TOMORROW("Jutro","Tomorrow"),
    LATER("Później","Later"),
    UNDATED("Bez terminu","No deadline"),
    DONE("Gotowe","Done");
    fun label(polish:Boolean)=if(polish)pl else en
    // The day a quest gets when it is added here. Null means no deadline.
    fun day(today:LocalDate):LocalDate? = when(this) {
        TOMORROW -> today.plusDays(1)
        LATER -> today.plusDays(2)
        UNDATED -> null
        else -> today
    }
}

// The giver can move a missed quest to a later day. It still counts as overdue.
internal val Entry.postponed get()=row.optBoolean("overdue") && row.value("overdue_at").let { missed ->
    val due=row.value("deadline")
    missed.isNotBlank() && (due.isBlank() || instant(due)>instant(missed))
}

internal fun Entry.column(today:LocalDate,zone:ZoneId,now:Instant=Instant.now()):BoardColumn {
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
