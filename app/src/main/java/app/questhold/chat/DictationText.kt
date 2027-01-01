package app.questhold

internal const val MESSAGE_LIMIT=4000

// Puts recognized words after the text already in the field. A phrase is rewritten while the person speaks.
// Words they already saw and then edited are not added again.
internal class DictationText(draft:String) {
    private var base=draft
    private var shown=draft
    private var heard=0
    private var skipped=0
    // Finished words of the current recording, in case the service repeats them.
    private val finished=mutableListOf<String>()
    fun untouched(current:String)=current==shown
    // `whole` marks a result that may cover the entire recording, not only what was said since the last final words.
    fun hear(current:String,phrase:String,final:Boolean,whole:Boolean=false):String {
        if(current!=shown) { base=current;skipped=heard }
        val words=fresh(phrase.trim().split(Regex("\\s+")).filter { it.isNotEmpty() },whole)
        heard=maxOf(skipped,words.size)
        shown=join(base,words.drop(skipped).joinToString(" ")).limitText(MESSAGE_LIMIT)
        if(final) { finished+=words;base=shown;heard=0;skipped=0 }
        return shown
    }
    // The recording is over. Words that never got a final version stay as they are.
    fun end(current:String) { base=current;shown=current;heard=0;skipped=0;finished.clear() }
    // Drops what is already in the text. In an ordinary phrase only a long match counts,
    // because people do repeat a word or two.
    private fun fresh(words:List<String>,whole:Boolean):List<String> {
        if(finished.isEmpty()) return words
        val before=finished.map(::plain)
        val now=words.map(::plain)
        return when {
            (whole || before.size>=4) && now.take(before.size)==before -> words.drop(before.size)
            whole && heard==0 && before.takeLast(now.size)==now -> emptyList()
            else -> words
        }
    }
    private fun plain(word:String)=word.lowercase().filter { it.isLetterOrDigit() }.ifEmpty { word }
    private fun join(before:String,words:String):String {
        if(words.isEmpty()) return before
        val start=before.isBlank() || before.trimEnd().last() in ".!?…" || before.last()=='\n'
        return before+(if(before.isEmpty() || before.last().isWhitespace())"" else " ")+if(start)words.replaceFirstChar { it.titlecase() } else words
    }
}

// The same language in the best region on offer, so "en-PL" finds "en-US".
internal fun matchLanguage(wanted:String,offered:List<String>):String? {
    fun plain(tag:String)=tag.replace('_','-').lowercase()
    val same=offered.filter { plain(it).substringBefore('-')==plain(wanted).substringBefore('-') }
    return same.find { plain(it)==plain(wanted) } ?: same.find { plain(it)=="en-us" } ?: same.firstOrNull()
}
