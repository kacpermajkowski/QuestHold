package app.questhold

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal enum class PanelPage { TILES, NAME, DEVICES }

// Taps next to the panel close it. Screen readers use the cross or the arrow instead.
internal fun Modifier.tapOutside(close:()->Unit)=clearAndSetSemantics {}
    .clickable(interactionSource=null,indication=null,onClick=close)

// The person's own profile, over whatever is open. "leave" first asks about a name or picture that is not saved.
@Composable
internal fun ProfilePanel(vm:AccountModel,profile:Snapshot,pl:Boolean,formOpen:Boolean,pickPhoto:()->Unit,addDevice:()->Unit,
                          leave:(()->Unit)->Unit) {
    val c=MaterialTheme.colorScheme
    // The newest handler gets Back first, so it is added again when an entry form appears or closes underneath.
    if(vm.panel) key(formOpen) {
        BackHandler { leave { if(vm.panelPage==PanelPage.TILES)vm.closePanel() else vm.openPanel() } }
    }
    Box(Modifier.fillMaxSize().clipToBounds()) {
        AnimatedVisibility(vm.panel,enter=fadeIn(),exit=fadeOut()) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha=.32f)).tapOutside { leave { vm.closePanel() } })
        }
        AnimatedVisibility(vm.panel,Modifier.align(Alignment.TopCenter).widthIn(max=560.dp),
            enter=slideInVertically { -it },exit=slideOutVertically { -it }) {
            Surface(Modifier.fillMaxWidth().semantics { paneTitle=if(pl)"Profil" else "Profile" },
                shape=RoundedCornerShape(bottomStart=30.dp,bottomEnd=30.dp),color=c.surfaceContainerHigh,shadowElevation=if(c.dark)0.dp else 8.dp) {
                Column {
                    key(vm.panelPage) {
                        Column(Modifier.weight(1f,fill=false).verticalScroll(rememberScrollState()).padding(start=10.dp,end=10.dp,top=8.dp,bottom=8.dp),
                            verticalArrangement=Arrangement.spacedBy(8.dp)) {
                            if(vm.error) Text(if(pl)"Operacja nie powiodła się. Sprawdź połączenie lub wygeneruj nowy kod, jeśli poprzedni wygasł."
                                else "Operation failed. Check your connection or generate a new code if the previous one expired.",
                                Modifier.padding(horizontal=4.dp).semantics { liveRegion=LiveRegionMode.Polite },color=c.error,fontSize=14.sp)
                            when(vm.panelPage) {
                                PanelPage.TILES -> Tiles(vm,profile,pl)
                                PanelPage.NAME -> NamePage(vm,profile,pl,pickPhoto)
                                PanelPage.DEVICES -> DevicesPage(vm,profile,pl,addDevice)
                            }
                        }
                    }
                    if(vm.panelPage!=PanelPage.NAME) Box(Modifier.fillMaxWidth().heightIn(min=48.dp)
                        .clickable(role=Role.Button){vm.closePanel()}.semantics { contentDescription=if(pl)"Zamknij" else "Close" },
                        contentAlignment=Alignment.Center) { Glyph("up",22,c.onSurfaceVariant,true) }
                }
            }
        }
    }
}

@Composable
private fun Tiles(vm:AccountModel,profile:Snapshot,pl:Boolean) {
    fun t(p:String,e:String)=if(pl)p else e
    val c=MaterialTheme.colorScheme
    val large=largeText()
    val full=Modifier.fillMaxWidth()
    Tile(full,click={vm.openPanel(PanelPage.NAME)}) {
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)) {
            Avatar(profile.name,profile.avatar,64,personColor(vm.groups.value("me")))
            Column(Modifier.weight(1f)) {
                Text(profile.name,fontSize=20.sp,lineHeight=26.sp,fontWeight=FontWeight.Bold)
                Meta(t("Zmień nazwę lub zdjęcie","Change name or photo"))
            }
            Glyph("squarePen",20,c.quiet,true)
        }
    }
    NotificationPrompt(pl) { enable ->
        Tile(full,c.primaryContainer) {
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                Glyph("bell",24,c.quiet,true)
                Column(Modifier.weight(1f)) {
                    Text(t("Powiadomienia są wyłączone","Notifications are off"),fontSize=16.sp,lineHeight=22.sp,fontWeight=FontWeight.SemiBold)
                    Meta(t("na tym urządzeniu","on this device"))
                }
                if(!large) Action(t("Włącz","Enable"),click=enable)
            }
            if(large) WideButton(t("Włącz","Enable"),click=enable)
        }
    }
    @Composable fun language(modifier:Modifier)=Tile(modifier) {
        TileLabel(t("Język","Language"))
        Column(Modifier.selectableGroup(),verticalArrangement=Arrangement.spacedBy(6.dp)) {
            for((code,title) in listOf("pl" to "Polski","en" to "English"))
                Setting(title,pl==(code=="pl"),full){vm.prefs(code,profile.theme)}
        }
    }
    @Composable fun devices(modifier:Modifier) {
        val only=vm.online && profile.devices.size==1
        val ink=if(only)boardColors().gold else c.quiet
        Tile(modifier,if(only)boardColors().goldBand else c.surfaceContainerHighest,{vm.openPanel(PanelPage.DEVICES)}) {
            Row(full.padding(bottom=12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
                Glyph("phone",28,ink,true)
                Glyph("right",18,ink,true)
            }
            Text(if(only)t("Tylko to urządzenie","Only this device") else t("Urządzenia","Devices")+" · "+profile.devices.size,
                fontSize=17.sp,lineHeight=22.sp,fontWeight=FontWeight.Bold)
            Meta(if(only)t("Jeśli je utracisz, stracisz profil. Połącz drugie.","Lose it and your profile is gone. Link another.")
                else t("Dodaj lub odłącz","Add or unlink"))
        }
    }
    if(large) { language(full);devices(full) }
    else Row(full.height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        language(Modifier.weight(1f).fillMaxHeight())
        devices(Modifier.weight(1f).fillMaxHeight())
    }
    Tile(full) {
        TileLabel(t("Wygląd","Appearance"))
        val looks=listOf("phone" to t("System","System"),"sun" to t("Jasny","Light"),"moon" to t("Ciemny","Dark"))
        if(large) Column(Modifier.selectableGroup(),verticalArrangement=Arrangement.spacedBy(6.dp)) {
            looks.forEachIndexed { index,(symbol,title) -> Setting(title,profile.theme==index,full,symbol){vm.prefs(profile.lang,index)} }
        } else Row(full.selectableGroup(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            looks.forEachIndexed { index,(symbol,title) ->
                Setting(title,profile.theme==index,Modifier.weight(1f),symbol,true){vm.prefs(profile.lang,index)}
            }
        }
    }
    ServerNote(vm,pl)
}

@Composable
private fun NamePage(vm:AccountModel,profile:Snapshot,pl:Boolean,pickPhoto:()->Unit) {
    fun t(p:String,e:String)=if(pl)p else e
    val avatar=vm.photo ?: profile.avatar
    val ready=vm.typedName.isNotBlank() && !vm.busy
    Tile(Modifier.fillMaxWidth()) {
        NameAndPhoto(vm.typedName,avatar,pl,!vm.saving,pickPhoto,{if(ready)vm.save(vm.typedName,avatar)},vm.groups.value("me"),MaterialTheme.colorScheme.surface) { vm.typedName=it }
        FlowRow(Modifier.padding(top=8.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Action(t("Zmień zdjęcie","Change photo"),enabled=!vm.busy,weight=Weight.TONE,click=pickPhoto)
            if(avatar.isNotEmpty()) Action(t("Usuń zdjęcie","Remove photo"),enabled=!vm.busy,weight=Weight.PLAIN,click={vm.photo=""})
        }
    }
    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        WideButton(t("Anuluj","Cancel"),!vm.saving,Modifier.weight(1f),outline=true){vm.openPanel()}
        WideButton(t("Zapisz","Save"),ready,Modifier.weight(1f)){vm.save(vm.typedName,avatar)}
    }
}

// Also the first form of a new person.
@Composable
internal fun NameAndPhoto(name:String,avatar:String,pl:Boolean,enabled:Boolean,pickPhoto:()->Unit,done:()->Unit,me:String="",fill:Color=MaterialTheme.colorScheme.run { if(dark)surfaceContainerHighest else surfaceVariant },change:(String)->Unit) {
    val c=MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        Box(Modifier.clip(personShape(64)).clickable(enabled,onClickLabel=if(pl)"Zmień zdjęcie" else "Change photo",role=Role.Button,onClick=pickPhoto)) {
            Avatar(name,avatar,64,personColor(me))
            Box(Modifier.align(Alignment.BottomEnd).background(c.primary,CircleShape).padding(5.dp)){Glyph("squarePen",14,c.onPrimary,true)}
        }
        HoldField(name,{ if(it.length<=40)change(it) },Modifier.weight(1f),enabled=enabled,singleLine=true,fill=fill,
            keyboardOptions=KeyboardOptions(imeAction=ImeAction.Done),keyboardActions=KeyboardActions(onDone={done()}),
            label={ Text(if(pl)"Pseudonim" else "Display name") })
    }
}

@Composable
private fun DevicesPage(vm:AccountModel,profile:Snapshot,pl:Boolean,addDevice:()->Unit) {
    fun t(p:String,e:String)=if(pl)p else e
    val c=MaterialTheme.colorScheme
    val full=Modifier.fillMaxWidth()
    var unlink by rememberSaveable { mutableStateOf("") }
    ConfirmDialog(profile.devices.find { it.id==unlink }?.let { device ->
        Confirmation(t("Odłączyć urządzenie?","Unlink device?"),
            device.name+"\n\n"+t("Urządzenie straci dostęp do profilu i Holdów. Ponowne połączenie wymaga innego połączonego urządzenia.",
                "This device will lose access to your profile and Holds. Linking it again requires another linked device.")+
                if(profile.devices.size<=2) "\n\n"+t("To urządzenie zostanie jedynym. Jeśli je utracisz lub wyczyścisz dane aplikacji, stracisz profil na zawsze.",
                    "This phone will be your only device. If you lose it or clear the app’s data, your profile is lost for good.") else "",
            t("Odłącz","Unlink"),t("Anuluj","Cancel"),danger=true) { vm.remove(device) }
    },pl) { unlink="" }
    Row(full,verticalAlignment=Alignment.CenterVertically) {
        RoundIcon("left",t("Wstecz","Back")){vm.openPanel()}
        Spacer(Modifier.width(6.dp))
        Text(t("Urządzenia","Devices")+" · "+profile.devices.size,Modifier.weight(1f),fontSize=19.sp,lineHeight=25.sp,fontWeight=FontWeight.Bold)
        if(vm.online) RoundIcon("refresh",t("Odśwież","Refresh"),18,!vm.busy,click=vm::refresh)
    }
    profile.devices.forEach { device ->
        Tile(full) {
            Row(full.heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                Glyph("phone",24,c.quiet,true)
                Column(Modifier.weight(1f)) {
                    Text(device.name,fontSize=16.sp,lineHeight=22.sp,fontWeight=FontWeight.SemiBold)
                    val seen=if(device.id==profile.id)t("To urządzenie","This device") else localTime(device.seen,pl)
                    if(seen.isNotEmpty()) Meta(seen)
                }
                if(device.id!=profile.id) Action(t("Odłącz","Unlink"),enabled=!vm.busy,weight=Weight.PLAIN,danger=true,click={unlink=device.id})
            }
        }
    }
    if(vm.online && profile.devices.size==1) Tile(full,boardColors().goldBand) {
        Text(t("To jedyne urządzenie z dostępem do profilu. Połącz drugie, aby go nie stracić.",
            "This is the only device with access to your profile. Link another so you don’t lose it."),fontSize=14.sp,lineHeight=20.sp)
    }
    if(vm.notice=="approved") Tile(full.semantics { liveRegion=LiveRegionMode.Polite },c.primaryContainer) {
        Text(t("Dokończ łączenie na drugim urządzeniu, potem odśwież listę.","Finish linking on the other device, then refresh."),
            fontSize=14.sp,lineHeight=20.sp)
    }
    if(profile.linked) {
        WideButton(t("Dodaj urządzenie","Add device"),!vm.busy,click=addDevice)
        Meta(t("Otwórz QuestHold na nowym urządzeniu, wybierz „Mam już profil” i zeskanuj tutaj jego kod.",
            "Open QuestHold on the new device, choose “I already have a profile” and scan its code here."),Modifier.padding(horizontal=4.dp))
    }
}

@Composable
internal fun ServerNote(vm:AccountModel,pl:Boolean) {
    if(!vm.online) Meta(if(pl)"Wersja lokalna · Bez połączenia z Supabase. Parowanie jest niedostępne."
        else "Local build · Supabase is not configured. Pairing is unavailable.",Modifier.padding(horizontal=4.dp))
    else if(vm.relay) Meta(if(pl)"Serwer testowy na komputerze" else "Local test server",Modifier.padding(horizontal=4.dp))
}

@Composable
private fun Tile(modifier:Modifier,fill:Color=MaterialTheme.colorScheme.surfaceContainerHighest,click:(()->Unit)?=null,
                 content:@Composable ColumnScope.()->Unit) {
    Column(modifier.clip(RoundedCornerShape(26.dp)).background(fill)
        .then(if(click==null)Modifier else Modifier.clickable(role=Role.Button,onClick=click)).padding(14.dp),content=content)
}

@Composable
private fun TileLabel(label:String)=Text(label,Modifier.padding(bottom=8.dp),fontSize=14.sp,lineHeight=20.sp,
    fontWeight=FontWeight.SemiBold,color=MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun Meta(text:String,modifier:Modifier=Modifier)=Text(text,modifier,fontSize=14.sp,lineHeight=19.sp,
    color=MaterialTheme.colorScheme.onSurfaceVariant)

// One of a few settings. A tall one has its symbol above the name.
@Composable
private fun Setting(label:String,on:Boolean,modifier:Modifier,symbol:String?=null,tall:Boolean=false,choose:()->Unit) {
    val c=MaterialTheme.colorScheme
    val round=if(tall)22.dp else 24.dp
    val ink=if(c.dark || !on)c.onSurface else c.primary
    val weight=if(on)FontWeight.Bold else FontWeight.Medium
    // The gap of the ring is taken from the padding, so nothing moves when the choice changes.
    val box=modifier.clip(RoundedCornerShape(round)).selectable(on,role=Role.RadioButton,onClick=choose)
        .ringed(on,if(on)c.primaryContainer else c.surfaceContainerHigh,round).padding(if(on)0.dp else RING+GAP)
    if(tall) Column(box.heightIn(min=64.dp).padding(2.dp),horizontalAlignment=Alignment.CenterHorizontally,
        verticalArrangement=Arrangement.spacedBy(5.dp,Alignment.CenterVertically)) {
        Glyph(symbol!!,23,ink,true)
        Text(label,color=ink,fontSize=14.sp,lineHeight=19.sp,fontWeight=weight)
    } else Row(box.heightIn(min=38.dp).padding(horizontal=10.dp,vertical=3.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        if(symbol!=null) Glyph(symbol,20,ink,true)
        Text(label,Modifier.weight(1f),color=ink,fontSize=15.sp,lineHeight=21.sp,fontWeight=weight)
        if(on) Glyph("check",16,if(c.dark)c.primary else ink,true)
    }
}
