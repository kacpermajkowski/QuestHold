package app.questhold

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

// The emoji picker of the chat, which stands where the keyboard was.
internal class EmojiPanelState {
    var open by mutableStateOf(false)
        private set
    // The keyboard was asked to come back.
    var leaving by mutableStateOf(false)
    var height by mutableStateOf(0.dp)
        private set
    // Of the message field.
    val focus=FocusRequester()
    fun show(tall:Dp) { height=tall;leaving=false;open=true }
    fun close() { open=false;leaving=false }
}

// How far the keyboard rises above the system bar. The app already leaves this space empty.
@Composable
private fun keyboardHeight():()->Dp {
    val density=LocalDensity.current
    val keyboard=WindowInsets.ime
    val bars=WindowInsets.systemBars
    return { with(density) { (keyboard.getBottom(this)-bars.getBottom(this)).coerceAtLeast(0).toDp() } }
}

@Composable
private fun EmojiPanelState.backToKeyboard():()->Unit {
    val keyboard=LocalSoftwareKeyboardController.current
    return { leaving=true;focus.requestFocus();keyboard?.show() }
}

// Opens the picker, and brings the keyboard back while it is open.
@Composable
internal fun EmojiButton(state:EmojiPanelState,pl:Boolean) {
    val c=MaterialTheme.colorScheme
    val keyboard=LocalSoftwareKeyboardController.current
    val risen=keyboardHeight()
    val usual=minOf(320f,LocalConfiguration.current.screenHeightDp*.45f).dp
    val back=state.backToKeyboard()
    val label=if(state.open) { if(pl)"Klawiatura" else "Keyboard" } else "Emoji"
    IconButton(onClick={
        if(state.open) back()
        else {
            // The same height as the keyboard, so that the field stays in place.
            state.show(risen().takeIf { it>=200.dp } ?: usual)
            keyboard?.hide()
        }
    },modifier=Modifier.semantics { contentDescription=label }) {
        Glyph("smile",22,if(state.open)c.primary else c.onSurfaceVariant,state.open)
    }
}

@Composable
internal fun EmojiPanel(state:EmojiPanelState,pl:Boolean,backCloses:Boolean,pick:(String)->Unit,erase:()->Unit) {
    val c=MaterialTheme.colorScheme
    val risen=keyboardHeight()
    val back=state.backToKeyboard()
    BackHandler(backCloses) { state.close() }
    // The keyboard rises again after a tap on the field or on the button. The panel makes room for it, then leaves.
    LaunchedEffect(state) {
        var before=risen()
        snapshotFlow { risen() }.first { now -> (now>before).also { before=now } }
        withTimeoutOrNull(500) { snapshotFlow { risen() }.first { it>=state.height } }
        state.close()
    }
    // A phone with a hardware keyboard may show none on the screen.
    LaunchedEffect(state.leaving) { if(state.leaving) { delay(700);state.close() } }
    Box(Modifier.fillMaxWidth().height((state.height-risen()).coerceAtLeast(0.dp)).clipToBounds()) {
        Column(Modifier.fillMaxWidth().wrapContentHeight(Alignment.Top,unbounded=true).height(state.height)
            .padding(bottom=5.dp).clip(rowShape).background(c.surfaceContainer).padding(horizontal=6.dp)) {
            EmojiGrid(pl,Modifier.fillMaxWidth().weight(1f),(LocalConfiguration.current.screenWidthDp/50).coerceAtLeast(6),pick)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                RoundIcon("keyboard",if(pl)"Klawiatura" else "Keyboard",20,click=back)
                EraseButton(if(pl)"Usuń znak" else "Delete",erase)
            }
        }
    }
}

// Holding it keeps deleting, as on a keyboard.
@Composable
private fun EraseButton(label:String,erase:()->Unit) {
    val c=MaterialTheme.colorScheme
    val act by rememberUpdatedState(erase)
    Box(Modifier.size(48.dp).clip(CircleShape).pointerInput(Unit) {
        detectTapGestures(onPress={
            val press=this
            coroutineScope {
                val repeat=launch {
                    act()
                    delay(400)
                    while(true) { act();delay(70) }
                }
                press.tryAwaitRelease()
                repeat.cancel()
            }
        })
    }.semantics { role=Role.Button;contentDescription=label;onClick { act();true } },contentAlignment=Alignment.Center) {
        Disc(38,c.surfaceContainerHighest) { Glyph("backspace",20,c.onSurface,true) }
    }
}

// Puts the text at the cursor, or in place of the selection.
internal fun TextFieldValue.insert(piece:String)=
    TextFieldValue(text.replaceRange(selection.min,selection.max,piece),TextRange(selection.min+piece.length))

internal fun TextFieldValue.backspace():TextFieldValue {
    if(!selection.collapsed) return insert("")
    val end=selection.start
    if(end==0) return this
    val start=characterStart(text,end)
    return TextFieldValue(text.removeRange(start,end),TextRange(start))
}

private const val JOINER=0x200D
private fun flagLetter(code:Int)=code in 0x1F1E6..0x1F1FF
// Accents, emoji variants, keycaps, skin tones and the letters of regional flags belong to what stands before them.
private fun follows(code:Int)=code==JOINER || code in 0x1F3FB..0x1F3FF || code in 0xE0020..0xE007F ||
    Character.getType(code).toByte() in setOf(Character.NON_SPACING_MARK,Character.ENCLOSING_MARK,Character.COMBINING_SPACING_MARK)

// Where the last character before "end" begins. One emoji can have many code points.
internal fun characterStart(text:String,end:Int):Int {
    var at=text.offsetByCodePoints(end,-1)
    while(at>0 && (follows(text.codePointAt(at)) || text.codePointBefore(at)==JOINER)) at=text.offsetByCodePoints(at,-1)
    if(!flagLetter(text.codePointAt(at))) return at
    // A flag is a pair of letters, counted from the first one in the row.
    var first=at
    var letters=1
    while(first>0 && flagLetter(text.codePointBefore(first))) { first=text.offsetByCodePoints(first,-1);letters++ }
    return if(letters%2==0) text.offsetByCodePoints(at,-1) else at
}
