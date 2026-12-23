package app.questhold

/** The link that is shared and put in the QR code. Reading also accepts the code from it alone. */
object InviteLink {
    private const val PREFIX="questhold://join/"
    private val token=Regex("[0-9a-f]{32}")
    fun of(code:String):String {
        require(code.matches(token))
        return PREFIX+code
    }
    fun code(raw:String)=raw.trim().lowercase().removePrefix(PREFIX).takeIf { it.matches(token) }.orEmpty()
}
