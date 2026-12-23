package app.questhold

// What the screens of one Hold last showed, decrypted and kept only in memory. Null means it was not read yet.
internal data class Shown(val letters:List<Letter>?=null,val events:EventFeed=EventFeed(),val entries:List<Entry>?=null)
