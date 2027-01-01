package app.questhold

import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

internal class QuestGroup(
    val name: String,
    val items: List<Entry>,
    val note: String = "",
    val day: LocalDate? = null,
    val ring: Boolean = false,
)

// Projects the selected person's quests into lists for the board, calendar, archive and search.
internal class BoardQuests(
    private val scene: BoardScene,
    entries: List<Entry>,
    private val upcoming: Upcoming,
    private val person: String,
    private val given: Boolean,
) {
    private val today = scene.today
    private val locale = if (scene.pl) Locale.forLanguageTag("pl") else Locale.ENGLISH
    private val matching = entries.filter(::matchesPerson)
    private val dated = matching.filter { it.state != "cancelled" }.groupBy { it.day(scene.zone) }
    private val byDeadline = compareBy<Entry>(
        { it.row.value("deadline").takeIf(String::isNotBlank)?.let(::instant) ?: Instant.MAX },
        { instant(it.row.value("created")) },
    )

    fun search(query: String): List<Entry> = matching.filter { it.matchesSearch(query, scene.people) }
        .sortedWith(compareBy<Entry>(
            { it.closed },
            { if (it.closed) -instant(it.row.value("changed")).epochSecond else 0L },
        ))

    fun archive(): List<Entry> = matching.filter { it.closed }

    fun counts(date: LocalDate): DayCount? =
        (dated[date].orEmpty() + ahead(date)).takeIf { it.isNotEmpty() }?.let { dayCount(it, scene) }

    fun calendarDay(date: LocalDate): QuestGroup = group(date, on(date).sortedWith(byDeadline))

    // Today starts with overdue quests and ends with those already closed when the board opened.
    fun groups(retained: Map<String, BoardColumn>): List<QuestGroup> {
        fun closedBeforeOpening(entry: Entry) = entry.closed && entry.id !in retained
        fun overdue(entry: Entry) = scene.late(entry) || entry.closed && retained[entry.id] == BoardColumn.OVERDUE

        // Include upcoming occurrences for today and tomorrow.
        val shown = matching.filterNot(::closedBeforeOpening) +
            dated[today].orEmpty().filter(::closedBeforeOpening) +
            ahead(today) + ahead(today.plusDays(1))
        val days = shown.groupBy { entry ->
            when {
                overdue(entry) || closedBeforeOpening(entry) -> today
                scene.boardColumn(entry, retained) == BoardColumn.UNDATED -> null
                else -> entry.day(scene.zone)
            }
        }
        val current = days[today].orEmpty().sortedWith(
            compareBy<Entry>({ closedBeforeOpening(it) }, { !overdue(it) }).then(byDeadline),
        )
        return buildList {
            add(group(today, current, ring = true))
            days.keys.filterNotNull().filter { it != today }.sorted().forEach { date ->
                add(group(date, days.getValue(date).sortedWith(byDeadline)))
            }
            days[null]?.let { add(QuestGroup(scene.t("Bez terminu", "No deadline"), it.sortedWith(byDeadline))) }
        }
    }

    private fun matchesPerson(entry: Entry) = entry.inQuestFilter(person, scene.me, given)
    private fun ahead(date: LocalDate) = upcoming.on(date).filter(::matchesPerson)
    private fun on(date: LocalDate) = ahead(date) + dated[date].orEmpty()

    private fun group(date: LocalDate, items: List<Entry>, ring: Boolean = false): QuestGroup {
        fun text(pattern: String) = date.format(DateTimeFormatter.ofPattern(pattern, locale))
            .replaceFirstChar { it.titlecase(locale) }.replace(".", "")
        val away = ChronoUnit.DAYS.between(today, date)
        val (name, note) = when (away) {
            0L -> scene.t("Dzisiaj", "Today") to text("EEE d")
            1L -> scene.t("Jutro", "Tomorrow") to text("EEE d")
            -1L -> scene.t("Wczoraj", "Yesterday") to text("EEE d")
            in 2L..6L -> text("EEEE") to text("d MMM")
            else -> text(if (date.year == today.year || away in 0..90) "d MMMM" else "d MMMM yyyy") to text("EEE")
        }
        return QuestGroup(name, items, note, date, ring)
    }
}
