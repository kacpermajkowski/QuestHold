package app.questhold

// What the screens of one Hold last showed, decrypted and kept only in memory. Null means it was not read yet.
internal data class Shown(val letters:List<Letter>?=null,val events:EventFeed=EventFeed(),val entries:List<Entry>?=null)

// Locks the messages the Keeper opened with three taps.
internal fun List<Letter>.locked(keeper:Boolean)=if(!keeper) this
    else map { if(it.role.isBlank() || it.payload==null) it else Letter(it.raw,null,null) }
