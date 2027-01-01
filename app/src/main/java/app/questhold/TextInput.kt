package app.questhold

// Field limits are UTF-16 lengths. A supplementary character needs both code units.
internal fun String.limitText(limit:Int):String {
    if(length<=limit)return this
    val split=limit>0 && this[limit-1].isHighSurrogate() && this[limit].isLowSurrogate()
    return substring(0,if(split)limit-1 else limit)
}

internal fun String.initial():String {
    val name=trim()
    return if(name.isEmpty()) "" else name.substring(0,name.offsetByCodePoints(0,1)).uppercase()
}
