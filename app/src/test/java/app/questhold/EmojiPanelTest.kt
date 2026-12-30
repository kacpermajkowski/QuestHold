// Glyph appearance depends on device fonts. These checks compare text and cursor positions.
package app.questhold

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import org.junit.Assert.*
import org.junit.Test

class EmojiPanelTest {
    private fun field(text:String,from:Int=text.length,to:Int=from)=TextFieldValue(text,TextRange(from,to))

    @Test fun insertsAtTheCursorAndKeepsGoing() {
        val value=field("ab",1).insert("😀").insert("🎉")
        assertEquals("a😀🎉b",value.text)
        assertEquals(TextRange(5),value.selection)
    }

    @Test fun replacesTheSelectionInBothDirections() {
        for(value in listOf(field("abcd",1,3),field("abcd",3,1))) {
            assertEquals(field("a😀d",3),value.insert("😀"))
            assertEquals(field("ad",1),value.backspace())
        }
    }

    @Test fun backspaceRemovesOneWholeEmoji() {
        val family="\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67"
        val thumb="\uD83D\uDC4D\uD83C\uDFFD"
        val heart="\u2764\uFE0F"
        val keycap="1\uFE0F\u20E3"
        val poland="\uD83C\uDDF5\uD83C\uDDF1"
        val germany="\uD83C\uDDE9\uD83C\uDDEA"
        for(emoji in listOf("😀",family,thumb,heart,keycap,poland,"é","z")) {
            assertEquals(emoji,field("a"),field("a$emoji").backspace())
            assertEquals(emoji,field("😀"),field("😀$emoji").backspace())
            assertEquals(emoji,field(""),field(emoji).backspace())
        }
        assertEquals(field(poland),field(poland+germany).backspace())
        assertEquals(field("ab",1),field("a${family}b",1+family.length).backspace())
    }

    @Test fun backspaceAtTheStartChangesNothing() {
        assertEquals(field("ab",0),field("ab",0).backspace())
    }
}
