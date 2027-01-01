package app.questhold

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@Composable
internal fun ProfileDevices(vm:AccountModel,profile:Snapshot,pl:Boolean,addDevice:()->Unit) {
    fun t(p:String,e:String)=if(pl)p else e
    val c=MaterialTheme.colorScheme
    val full=Modifier.fillMaxWidth()
    var unlink by rememberSaveable { mutableStateOf("") }
    ConfirmDialog(profile.devices.find { it.id==unlink }?.let { device ->
        Confirmation(t("Odłączyć urządzenie?","Unlink device?"),
            device.name+"\n\n"+t("Urządzenie straci dostęp do profilu i Domów. Ponowne połączenie wymaga innego połączonego urządzenia.",
                "This device will lose access to your profile and Houses. Linking it again requires another linked device.")+
                if(profile.devices.size<=2) "\n\n"+t("To urządzenie zostanie jedynym. Jeśli je utracisz lub wyczyścisz dane aplikacji, stracisz profil na zawsze.",
                    "This phone will be your only device. If you lose it or clear the app’s data, your profile is lost for good.") else "",
            t("Odłącz","Unlink"),t("Anuluj","Cancel"),danger=true) { vm.remove(device) }
    },pl) { unlink="" }
    Row(full,verticalAlignment=Alignment.CenterVertically) {
        RoundIcon("left",t("Wstecz","Back")){vm.openPanel()}
        Spacer(Modifier.width(6.dp))
        Title(t("Urządzenia","Devices")+" · "+profile.devices.size,Modifier.weight(1f))
        if(vm.online) RoundIcon("refresh",t("Odśwież","Refresh"),18,!vm.busy,click=vm::refresh)
    }
    profile.devices.forEach { device ->
        ProfileTile(full) {
            Row(full.heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                Glyph("phone",24,c.quiet,true)
                Column(Modifier.weight(1f)) {
                    RowName(device.name)
                    val seen=if(device.id==profile.id)t("To urządzenie","This device") else localTime(device.seen,pl)
                    if(seen.isNotEmpty()) Detail(seen)
                }
                if(device.id!=profile.id) Action(t("Odłącz","Unlink"),enabled=!vm.busy,weight=Weight.PLAIN,danger=true,click={unlink=device.id})
            }
        }
    }
    if(vm.online && profile.devices.size==1) ProfileTile(full,BoardColors.goldBand) {
        Detail(t("To jedyne urządzenie z dostępem do profilu. Połącz drugie, aby go nie stracić.",
            "This is the only device with access to your profile. Link another so you don’t lose it."),color=LocalContentColor.current)
    }
    if(vm.notice=="approved") ProfileTile(full.semantics { liveRegion=LiveRegionMode.Polite },c.primaryContainer) {
        Detail(t("Dokończ łączenie na drugim urządzeniu, potem odśwież listę.","Finish linking on the other device, then refresh."),color=LocalContentColor.current)
    }
    if(profile.linked) {
        WideButton(t("Dodaj urządzenie","Add device"),!vm.busy,click=addDevice)
        Detail(t("Otwórz Ganek na nowym urządzeniu, wybierz „Mam już profil” i zeskanuj tutaj jego kod.",
            "Open Ganek on the new device, choose “I already have a profile” and scan its code here."),Modifier.padding(horizontal=4.dp))
    }
}
