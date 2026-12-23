package app.questhold

import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal fun Entry.matchesSearch(query:String,people:Map<String,String>,links:EntryLinks):Boolean {
    val term=query.trim()
    if(term.isEmpty())return true
    val payload=clear ?: return false
    fun match(value:String?)=value?.contains(term,ignoreCase=true)==true
    if(match(title) || match(people[giver]) || match(people[recipient]))return true
    // An obligation may reuse an old quest payload. Only search a currently readable source.
    if(row.value("parent").isNotBlank())return match(links.source(this)?.title)
    if(kind=="quest" && match(people[row.value("completed_by")]))return true
    return payload.description().any { match(it.text) || match(it.file?.value("name")) }
}

internal data class ArchiveMonth(val month:YearMonth,val items:List<Entry>) {
    fun label(pl:Boolean):String {
        val locale=if(pl)Locale.forLanguageTag("pl") else Locale.ENGLISH
        return month.format(DateTimeFormatter.ofPattern("LLLL yyyy",locale)).replaceFirstChar { it.titlecase(locale) }
    }
}

internal fun archiveMonths(items:List<Entry>,zone:ZoneId):List<ArchiveMonth> =
    items.map { it to Instant.parse(it.row.getString("changed")) }
        .sortedByDescending { it.second }
        .groupBy({ YearMonth.from(it.second.atZone(zone)) },{ it.first })
        .map { (month,entries)->ArchiveMonth(month,entries) }
