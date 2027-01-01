package app.questhold

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first
import org.json.JSONObject

@Composable
internal fun JoinHouse(vm: AccountModel, pl: Boolean, hold: String) {
    fun t(p: String, e: String) = if (pl) p else e
    val full = Modifier.fillMaxWidth()
    var code by remember(vm.incoming) { mutableStateOf(vm.incoming) }
    val scan=rememberLauncherForActivityResult(ScanCode(pl)) { it?.let { value->code=value.limitText(256) } }
    Heading(t("Dołącz do Domu","Join a House"))
    HoldField(code,{code=it.limitText(256)},full,label={Text(t("Link z zaproszeniem","Invite link"))},maxLines=4,enabled=!vm.busy)
    val token=InviteLink.code(code)
    if(token.isNotBlank()) {
        var preview by remember(token) { mutableStateOf<JSONObject?>(null) }
        var failed by remember(token) { mutableStateOf(false) }
        var attempt by remember(token) { mutableIntStateOf(0) }
        LaunchedEffect(token,attempt) {
            failed=false
            preview=null
            try { preview=vm.previewInvite(token) }
            catch(e:kotlinx.coroutines.CancellationException){throw e}
            catch(_:Exception){failed=true}
        }
        val info=preview
        when {
            failed -> Action(t("Nie udało się sprawdzić · Ponów","Could not check invite · Retry"),weight=Weight.TONE){attempt++}
            info==null -> LinearProgressIndicator(full)
            info.value("title").isEmpty() -> Text(t("Zaproszenie niedostępne. Sprawdź też swoje Domy i prośby.",
                "Invite unavailable. Check your Houses and pending requests."),color=MaterialTheme.colorScheme.error)
            else -> {
                val review=info.optBoolean("review")
                val available=!info.optBoolean("full") || review
                Panel {
                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                        HoldIcon(info.value("icon"),40)
                        Title(info.value("title"))
                    }
                    Text(t("Rola · ","Role · ")+info.value("role").ifBlank { t("Domyślna","Default") })
                    if(info.value("expires").isNotBlank()) Text(t("Wygasa · ","Expires · ")+localTime(info.value("expires"),pl))
                    if(info.optBoolean("full")) Text(t("Brak wolnych miejsc","House is full"),color=MaterialTheme.colorScheme.error)
                    if(review) Detail(if(info.optInt("remaining")>0)
                        t("Wysłanie prośby zużyje jedno użycie, nawet jeśli prośba zostanie odrzucona.",
                          "Sending a request uses one invitation use, even if declined.")
                        else t("Dołączenie wymaga akceptacji.","Joining requires approval."),color=LocalContentColor.current)
                }
                if(available) WideButton(if(review)t("Wyślij prośbę","Send request") else t("Dołącz","Join"),!vm.busy){vm.hold("join", JSONObject().put("code",token), hold)}
                else Action(t("Sprawdź ponownie","Check again"),weight=Weight.TONE){attempt++}
            }
        }
    } else if(code.isNotBlank()) Note(t("Wklej cały link albo zeskanuj kod QR.","Paste the whole link or scan the QR code."),color=LocalContentColor.current)
    WideButton(t("Skanuj QR","Scan QR"),!vm.busy,outline=true){scan.launch(ScanKind.INVITE)}

}

@Composable
internal fun HouseSettings(
    vm: AccountModel,
    g: JSONObject?,
    screen: String,
    pl: Boolean,
    access: HoldAccess,
    send: (String, JSONObject) -> Unit,
    leave: @Composable () -> Unit,
) {
    fun t(p: String, e: String) = if (pl) p else e
    val full = Modifier.fillMaxWidth()
    val me = access.me
    val boss = access.boss
    fun can(key: String) = !vm.outdated && access.can(key)
    val create = screen == "create"
    var title by remember { mutableStateOf(g?.value("title").orEmpty()) }
    var icon by remember { mutableStateOf(g?.value("icon") ?: "🏠") }
    var info by remember { mutableStateOf(g?.value("description").orEmpty()) }
    var limit by remember { mutableStateOf((g?.optInt("capacity") ?: 8).toString()) }
    var opened by remember { mutableStateOf(g) }
    // After a conflict, saving again replaces the latest values.
    LaunchedEffect(vm.notice,g) { if(vm.notice=="changed") opened=g }
    Heading(if(create)t("Nowy Dom","New House") else t("Ustawienia","Settings"))
    if(create || can("edit")) {
        Row(full,verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            HoldIconButton(icon,pl){icon=it}
            HoldField(title,{title=it.limitText(60)},Modifier.weight(1f),singleLine=true,label={Text(t("Nazwa","Name"))})
        }
        HoldField(info,{info=it.limitText(500)},full,maxLines=5,label={Text(t("Opis","Description"))})
    }
    if(create || can("limit")) HouseField(t("Limit osób","Capacity"),limit,t("Od ${HoldForm.SEATS.first} do ${HoldForm.SEATS.last}","From ${HoldForm.SEATS.first} to ${HoldForm.SEATS.last}"),true){limit=it.filter(Char::isDigit).take(2)}
    val form=HoldForm(title,icon,info,limit)
    if(create || can("edit") || can("limit")) WideButton(if(create)t("Utwórz","Create") else t("Zapisz","Save"),!vm.busy && form.valid) {
        send(screen,form.args().put("was",opened?.pick("title","icon","description","capacity")))
    }
    if(!create) {
        if(g?.keptBy(me)==true && !boss && !can("edit") && !can("limit"))Detail(t("Włącz tryb Gospodarza, aby zmienić Dom.","Turn on Host mode to change the House."))
        leave()
    }

}

@Composable internal fun HouseField(label:String,value:String,hint:String="",number:Boolean=false,change:(String)->Unit) {
    HoldField(value,change,Modifier.fillMaxWidth(),label={Text(label)},singleLine=true,supportingText=if(hint.isEmpty())null else ({Text(hint)}),
        keyboardOptions=if(number)KeyboardOptions(keyboardType=KeyboardType.Number,imeAction=ImeAction.Done) else KeyboardOptions.Default)
}
