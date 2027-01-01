package app.questhold

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.zxing.BarcodeFormat
import com.journeyapps.barcodescanner.BarcodeEncoder
import kotlinx.coroutines.delay

@Composable
internal fun DeviceLinkContent(vm: AccountModel, invitation: Invitation?, pl: Boolean) {
    fun t(p: String, e: String) = if (pl) p else e
    if (vm.finishingLink) {
        Heading(t("Kończenie łączenia", "Finishing device link"))
        Text(t("Zatwierdzono. Połączenie zostanie wznowione po odzyskaniu sieci.",
            "Approved. Linking will resume when you’re connected."))
        Action(t("Ponów teraz", "Retry now"), enabled = !vm.busy, weight = Weight.TONE, click = vm::collect)
        return
    }
    if (invitation == null) return

    var left by remember(invitation) { mutableLongStateOf(invitation.secondsLeft()) }
    LaunchedEffect(invitation) {
        while (left > 0) {
            delay(1000)
            left = invitation.secondsLeft()
        }
    }
    Heading(t("Połącz urządzenie", "Link device"))
    if (left > 0) {
        Text(t("Na połączonym telefonie wybierz „Dodaj urządzenie”. Zeskanuj kod i porównaj znaki na obu ekranach.",
            "Select “Add device” on a linked phone. Scan the QR code and compare both displays."))
        val bitmap = remember(invitation) { BarcodeEncoder().encodeBitmap(invitation.qr, BarcodeFormat.QR_CODE, 640, 640) }
        Image(bitmap.asImageBitmap(), "QR", Modifier.size(244.dp).clip(rowShape))
        Text(invitation.code, letterSpacing = 3.sp, fontWeight = FontWeight.Bold, fontSize = 24.sp)
        val status = if (vm.error || vm.offline) t("Ponawianie połączenia", "Reconnecting")
            else t("Czekam na zatwierdzenie", "Awaiting approval")
        Text(status + " · %d:%02d".format(left / 60, left % 60))
        if (vm.error) Action(t("Ponów teraz", "Retry now"), enabled = !vm.busy, weight = Weight.TONE, click = vm::collect)
    } else {
        Text(t("Kod wygasł.", "Code expired."))
    }
    Action(t("Nowy kod", "New code"), enabled = !vm.busy, weight = Weight.TONE, click = vm::start)
    Action(t("Anuluj", "Cancel"), enabled = !vm.busy, weight = Weight.PLAIN, click = vm::cancelLink)
}
