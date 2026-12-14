package app.questhold

/** Stable reversible encoding of the same invitation token in both languages. */
object InvitePhrase {
    private val words = """
acorn apple apricot arch arrow ash atlas autumn avocado axe badge bamboo banana barn basil bay
bean bear bee bell berry birch bird boat book boots bowl bread brick bridge brook brush
bubble bucket cabin cactus cake camel candle canoe canyon cape carrot castle cat cedar chalk cherry
chess chest cloud coat coconut comet coral corn cotton crab crane creek crown cup dawn deer
desert dew dice dog dolphin dove dragon dream drum duck dune eagle earth egg elm ember
fern field fig fin fire fish flame flower flute fog forest fox frog frost garden gate
gem ghost glass globe gold goose grape grass green guitar harbor hare hat hawk heart hill
honey horse house ice ink iris island ivory jar jelly jewel kite kiwi lake lamp lantern
leaf lemon light lily lime lion loaf lotus maple marble meadow milk mint moon moss mountain
mouse mug mushroom nest night north oak ocean olive orange otter owl peach pear pearl pine
pink plum pond pool poppy rabbit rain raven red reed reef rice river road rock rose
ruby sail salt sand sea seal seed shadow sheep shell shore sky snake snow soap song
sparrow spring star stone storm stream sun swan tea tent tiger tower tree tulip turtle valley
wave whale wheat wind winter wolf wood yellow zebra anchor angel apron balloon beach beetle bench
blade blanket blue bolt bottle breeze button camera candy cart cave circle clock clover coffee coin
cow crow daisy diamond door donkey drop feather flag gardenia giant goat grapevine hammer hoop key
    """.trim().split(Regex("\\s+"))
    private val index = words.withIndex().associate { it.value to it.index }
    fun link(code:String):String {
        require(code.matches(Regex("[0-9a-f]{32}")))
        return "questhold://join/$code"
    }
    fun encode(code:String):String {
        require(code.matches(Regex("[0-9a-f]{32}")))
        return code.chunked(2).joinToString(" ") { words[it.toInt(16)] }
    }
    fun decode(raw:String):String {
        val value=raw.trim().lowercase()
        val content=value.removePrefix("questhold://join/")
        if('/' in content) return ""
        val parts=content.split(Regex("[\\s-]+"))
        val hex=parts.joinToString("")
        if(hex.matches(Regex("[a-f0-9]{32}"))) return hex
        if(parts.size!=16 || parts.any {it !in index}) return ""
        return parts.joinToString(""){index.getValue(it).toString(16).padStart(2,'0')}
    }
}
