package app.questhold

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import org.json.JSONObject

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ChatMessageDetails(
    current: Letter,
    actions: Boolean,
    me: String,
    pl: Boolean,
    can: (String) -> Boolean,
    canReply: Boolean,
    uploading: Boolean,
    recording: Boolean,
    close: () -> Unit,
    reply: () -> Unit,
    edit: () -> Unit,
    perform: (String, JSONObject, Channel.() -> Unit) -> Unit,
) {
    fun t(p: String, e: String) = if (pl) p else e
    val colors = MaterialTheme.colorScheme
    val full = Modifier.fillMaxWidth()
    fun act(op: String, args: JSONObject = JSONObject(), before: Channel.() -> Unit = {}) =
        perform(op, args, before)
    val id=current.id
    val own=current.author==me
    val others=current.receipts
    var findReader by remember(id,actions) { mutableStateOf("") }
    val receipts=remember(current,findReader) { current.receiptGroups(findReader) }
    val total=if(actions)others.size else others.count { it.optBoolean("seen") }
    @Composable fun person(row:JSONObject) {
        Row(full.padding(vertical=6.dp),verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(row.value("name")+if(row.value("id")==me)t(" (Ty)"," (you)") else "",fontWeight=FontWeight.Medium)
                val tags=listOfNotNull(
                    if(row.optBoolean("keeper")) t("Gospodarz","Host") else null,
                    if(row.value("id")==current.author)t("Nadawca","Sender") else null
                )
                if(tags.isNotEmpty())Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                    if(row.optBoolean("keeper"))Glyph("shield",15,colors.quiet,true)
                    Caption(tags.joinToString(" · "),color=colors.subtle)
                }
            }
            if(row.value("emoji").isNotBlank())Text(row.value("emoji"),fontSize=18.sp)
        }
    }
    Dialog(onDismissRequest={close()},properties=DialogProperties(usePlatformDefaultWidth=false)) {
      BoxWithConstraints(Modifier.padding(16.dp).imePadding()) {
      Surface(Modifier.widthIn(max=480.dp).fillMaxWidth().heightIn(max=maxHeight*0.88f),
          shape=cardShape,color=colors.surfaceContainer) {
        Column(Modifier.padding(start=18.dp,top=10.dp,end=18.dp,bottom=14.dp)) {
          Row(full,verticalAlignment=Alignment.CenterVertically) {
              Title(if(actions)t("Wiadomość","Message") else t("Wyświetlili","Seen by"),Modifier.weight(1f))
              RoundIcon("close",t("Zamknij","Close"),16){close()}
          }
          LazyColumn(full.weight(1f,fill=false)) {
            if(actions) item("actions") { Column {
                if(can("react") && can("send")) {
                    val mine=others.firstOrNull { it.value("id")==me }?.value("emoji")
                    var expanded by remember(id) { mutableStateOf(false) }
                    val choices=listOf("👍","❤️","😂","🎉","😮","😢","🔥","👏","🙏","👀",
                        "✅","💪","🤔","😍","😅","👎","💯","🚀","🥳","😡")
                    val quick=(listOfNotNull(mine?.takeIf { it in choices })+choices).distinct()
                    FlowRow(full,horizontalArrangement=Arrangement.SpaceEvenly,verticalArrangement=Arrangement.spacedBy(6.dp),maxItemsInEachRow=5) {
                            for(emoji in quick.take(if(expanded) choices.size else 4)) {
                                val active=mine==emoji
                                IconButton(onClick={
                                    val read=current.readVersion(me)
                                    act("react",JSONObject().put("emoji",if(active) "" else emoji)) {
                                        if(read!=null) sendReceipts("read",mapOf(id to read))
                                    }
                                },modifier=Modifier.background(colors.surfaceContainerHighest,CircleShape)
                                    .then(if(active)Modifier.border(RING,colors.primary,CircleShape) else Modifier).semantics { this.selected=active }) {
                                    Text(emoji,fontSize=20.sp)
                                }
                            }
                    }
                    OtherAnswer(if(expanded)t("Zwiń","Show less") else t("Więcej reakcji","More reactions")){expanded=!expanded}
                }
                if(current.text.isNotBlank()) {
                    var allText by remember(id){mutableStateOf(false)}
                    var clipped by remember(current.text){mutableStateOf(false)}
                    androidx.compose.foundation.text.selection.SelectionContainer {
                        Text(current.text,full.padding(vertical=6.dp),fontSize=14.sp,lineHeight=19.sp,
                            maxLines=if(allText)Int.MAX_VALUE else 3,overflow=TextOverflow.Ellipsis,
                            onTextLayout={if(!allText)clipped=it.hasVisualOverflow})
                    }
                    if(clipped || allText)OtherAnswer(if(allText)t("Zwiń","Show less") else t("Pokaż całość","Show full message")){allText=!allText}
                }
                FlowRow(full,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                if(can("send") && canReply)
                    Action(t("Odpowiedz","Reply"),weight=Weight.TONE){reply();close()}
                if(own && can("send") && can("editMessage")) Action(t("Edytuj","Edit"),enabled=!uploading && !recording,weight=Weight.PLAIN){edit();close()}
                if(can("pin")) Action(if(current.raw.optBoolean("pin"))t("Odepnij","Unpin") else t("Przypnij","Pin"),weight=Weight.PLAIN){act("pin",JSONObject().put("on",!current.raw.optBoolean("pin")))}
                if(can(if(own)"removeMessage" else "moderate")) {
                    var sure by remember { mutableStateOf(false) }
                    Action(if(sure)t("Potwierdź usunięcie","Confirm deletion") else t("Usuń","Delete"),weight=Weight.PLAIN,danger=true){if(sure)act("delete") else sure=true}
                }
                }
            } }
            if(total>8 || findReader.isNotBlank())item("search") {
                HoldField(findReader,{findReader=it},full,singleLine=true,label={Text(t("Szukaj osoby","Find member"))})
            }
            if(receipts.seen.isNotEmpty()) {
                item("read"){SectionLabel("✓✓ "+t("Odczytano","Read")+" · "+receipts.seen.size)}
                items(receipts.seen,key={it.value("id")}) {person(it)}
            }
            if(actions && receipts.deliveredOnly.isNotEmpty()) {
                item("delivered"){SectionLabel("✓ "+t("Dostarczono, nie odczytano","Delivered, unread")+" · "+receipts.deliveredOnly.size)}
                items(receipts.deliveredOnly,key={it.value("id")}) {person(it)}
            }
            if(receipts.seen.isEmpty() && (!actions || receipts.deliveredOnly.isEmpty()))item("empty") {
                Text(when {
                    findReader.isNotBlank() -> t("Brak wyników","No matches")
                    actions -> t("Brak potwierdzeń dostarczenia","No delivery receipts yet")
                    else -> t("Brak potwierdzeń odczytu","No read receipts yet")
                },color=colors.onSurfaceVariant)
            }
          }
        }
      }
      }
    }
}
