package app.questhold

import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal fun Entry.matchesSearch(query:String,people:Map<String,String>):Boolean {
    val term=query.trim()
    if(term.isEmpty())return true
    val payload=clear ?: return false
    fun match(value:String?)=value?.contains(term,ignoreCase=true)==true
    if(match(title) || match(payload.value("desc")) || match(people[giver]) || match(people[recipient]))return true
    return match(people[row.value("completed_by")])
}

internal data class ArchiveMonth(val month:YearMonth,val items:List<Entry>) {
    fun label(pl:Boolean):String {
        val locale=if(pl)Locale.forLanguageTag("pl") else Locale.ENGLISH
        return month.format(DateTimeFormatter.ofPattern("LLLL yyyy",locale)).replaceFirstChar { it.titlecase(locale) }
    }
}

internal fun archiveMonths(items:List<Entry>,zone:ZoneId):List<ArchiveMonth> =
    items.map { it to instant(it.row.getString("changed")) }
        .sortedByDescending { it.second }
        .groupBy({ YearMonth.from(it.second.atZone(zone)) },{ it.first })
        .map { (month,entries)->ArchiveMonth(month,entries) }
