package app.questhold

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.activity.viewModels
import com.google.zxing.BarcodeFormat
import com.journeyapps.barcodescanner.*
import kotlinx.coroutines.*
import java.io.ByteArrayOutputStream
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.json.JSONObject

class MainActivity : ComponentActivity() {
    private val vm: AccountModel by viewModels()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if(savedInstanceState==null) vm.link(intent)
        enableEdgeToEdge()
        setContent { QuestHold(vm) }
    }
    override fun onNewIntent(intent:android.content.Intent) {
        super.onNewIntent(intent)
        vm.link(intent)
    }
}

class AccountModel(app:Application):AndroidViewModel(app) {
    private lateinit var repo:DeviceRepository
    var state by mutableStateOf<Snapshot?>(null)
    var busy by mutableStateOf(false)
    var error by mutableStateOf(false)
    var qr by mutableStateOf<Invitation?>(null)
    var confirm by mutableStateOf<Invitation?>(null)
    var editing by mutableStateOf(false)
    var notice by mutableStateOf("")
    var photo by mutableStateOf<String?>(null)
    val online get() = repo.enabled
    val relay get() = repo.relay
    var home by mutableStateOf(true)
    var groups by mutableStateOf(JSONObject())
    var active by mutableStateOf("")
    var detail by mutableStateOf("")
    var operation by mutableStateOf("")
    var incoming by mutableStateOf("")
    fun link(intent:android.content.Intent) {
        val uri=intent.data ?: return
        if(uri.scheme=="questhold" && uri.host=="join" && uri.lastPathSegment?.matches(Regex("[a-f0-9]{32}"))==true) {
            incoming=uri.toString()
            active=""; detail="join"; home=true
        }
    }
    fun hold(op:String, args:JSONObject = JSONObject()) = task {
        operation = op
        if(active.isNotBlank()) args.put("h",active)
        val result = repo.holds(op,args)
        groups = result
        if(op in setOf("create","join") && !result.optBoolean("pending")) active = result.getString("selected")
        if(op in setOf("leave","delete")) active = ""
        if(op in setOf("create","join","settings","deleteRole","createRole","editRole","transfer")) detail = ""
        if(op=="invite") detail="invites"
        if(result.optBoolean("pending")) notice = "pending"
    }
    init { load() }
    fun load() = task {
        repo = DeviceRepository(Vault(getApplication()))
        groups = repo.cachedHolds()
        state = repo.snapshot()
        if (repo.pending()) repo.finishPairing()
        state = repo.snapshot()
        if(repo.enabled && repo.snapshot().name.isNotBlank()) {
            repo.sync()
            groups = repo.holds("list",JSONObject())
        }
    }
    fun task(block:suspend () -> Unit) {
        if(busy) return
        busy = true
        error = false
        notice = ""
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { block() }
                state = repo.snapshot()
            } catch(e:CancellationException) { throw e }
            catch(e:Exception) { error = true; notice=e.message.orEmpty() }
            finally { busy = false }
        }
    }
    fun save(name:String, avatar:String) = task {
        repo.profile(name,avatar)
        state = repo.snapshot()
        editing = false
        photo = null
        if(online) {
            repo.sync()
            groups = repo.holds("list",JSONObject())
        }
    }
    fun prefs(lang:String, theme:Int) = task { repo.preferences(lang,theme) }
    fun start() = task { qr = repo.begin() }
    fun scan(value:String) = task { confirm = repo.inspect(value) }
    fun approve(data:Invitation) = task { repo.grant(data); confirm = null; notice = "approved" }
    fun refresh() = task { repo.sync() }
    fun remove(device:Device) = task { repo.revoke(device.id) }
    fun collect() = task { if(repo.collect()) qr = null else notice = "waiting" }
    fun avatar(uri:android.net.Uri) = task {
        val src = ImageDecoder.createSource(getApplication<Application>().contentResolver,uri)
        val image = ImageDecoder.decodeBitmap(src) { decoder,info,_ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val size = info.size
            decoder.setTargetSampleSize((maxOf(size.width,size.height)/320).coerceAtLeast(1))
        }
        photo = ByteArrayOutputStream().use { image.compress(Bitmap.CompressFormat.JPEG,85,it); it.toByteArray().b64() }
    }
}

@Composable
fun QuestHold(vm:AccountModel) {
    val profile = vm.state
    val pl = (profile?.lang.orEmpty().ifEmpty { Locale.getDefault().language }) == "pl"
    fun t(p:String,e:String) = if(pl) p else e
    val dark = when(profile?.theme) { 1 -> false; 2 -> true; else -> isSystemInDarkTheme() }
    val colors = if(dark) darkColorScheme(primary=Color(0xFF80D6C8),onPrimary=Color(0xFF003831),
        background=Color(0xFF101515),surface=Color(0xFF191F1F),surfaceVariant=Color(0xFF243634),
        onSurfaceVariant=Color(0xFFBDCDCA)) else lightColorScheme(primary=Color(0xFF006B60),
        onPrimary=Color.White,background=Color(0xFFF4F7F6),surface=Color.White,
        surfaceVariant=Color(0xFFDFEFEB),onSurfaceVariant=Color(0xFF405451))
    val scan = rememberLauncherForActivityResult(ScanContract()) { result -> result.contents?.let(vm::scan) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { it?.let(vm::avatar) }
    var revoke by remember { mutableStateOf<Device?>(null) }
    val invitation = vm.qr
    BackHandler(enabled = (invitation != null || vm.editing) && !vm.busy) {
        vm.qr = null; vm.editing = false; vm.photo = null; vm.notice = ""; vm.error = false
    }
    MaterialTheme(colorScheme=colors) {
        Surface(color=colors.background,modifier=Modifier.fillMaxSize()) {
            val scroll = rememberScrollState()
            LaunchedEffect(vm.active,vm.detail,vm.home,vm.editing,profile?.name) { scroll.scrollTo(0) }
            Column(Modifier.safeDrawingPadding().imePadding().verticalScroll(scroll)
                .padding(horizontal=22.dp,vertical=20.dp),horizontalAlignment=Alignment.CenterHorizontally,
                verticalArrangement=Arrangement.spacedBy(16.dp)) {
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    Image(androidx.compose.ui.res.painterResource(R.drawable.mark),null,Modifier.size(38.dp))
                    Spacer(Modifier.width(10.dp))
                    Text("QuestHold",fontWeight=FontWeight.Bold,fontSize=22.sp,letterSpacing=(-0.7).sp)
                    Spacer(Modifier.weight(1f))
                    if(profile != null) {
                        TextButton(onClick={vm.prefs(if(pl) "en" else "pl",profile.theme)},enabled=!vm.busy) {
                            Text(if(pl) "English" else "Polski")
                        }
                    }
                }
                if(vm.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if(vm.error) {
                    Text(if(profile==null) t("Nie udało się otworzyć profilu. Jeśli trwało parowanie, sprawdź połączenie.","Cannot open profile. If linking was in progress, check your connection.")
                        else if(profile.name.isNotBlank() && vm.home) when(vm.notice) {
                            "full" -> t("Brak wolnych miejsc.","Hold is full.")
                            "unavailable" -> t("Nie możesz dołączyć ponownie.","Cannot join again.")
                            "rank","denied","self role","self order","rule" -> t("Brak uprawnień do tej zmiany.","Insufficient permissions.")
                            else -> t("Nie udało się zapisać lub odświeżyć danych. Sprawdź połączenie i uprawnienia.","Could not save or refresh. Check connectivity and permissions.")
                        }
                        else t("Operacja nie powiodła się. Sprawdź połączenie lub wygeneruj nowy kod, jeśli poprzedni wygasł.",
                            "Operation failed. Check your connection or generate a new code if the previous one expired."),color=colors.error)
                    if(profile==null) TextButton(onClick=vm::load) { Text(t("Spróbuj ponownie","Retry")) }
                }
                if(profile == null) return@Column
                val wide = Modifier.fillMaxWidth().heightIn(min=52.dp)
                if(invitation != null) {
                    Heading(t("Połącz urządzenie","Link device"))
                    Text(t("Na połączonym telefonie wybierz „Dodaj urządzenie”. Zeskanuj kod i porównaj znaki na obu ekranach. Kod jest ważny 5 minut.",
                        "Select “Add device” on a linked phone. Scan this code and compare both displays. The code expires in 5 minutes."))
                    val bitmap = remember(invitation) { BarcodeEncoder().encodeBitmap(invitation.qr,BarcodeFormat.QR_CODE,640,640) }
                    Image(bitmap.asImageBitmap(),"QR",Modifier.size(244.dp))
                    Text(invitation.code,letterSpacing=3.sp,fontWeight=FontWeight.Bold,fontSize=24.sp)
                    if(vm.notice=="waiting") Text(t("Czekam na zatwierdzenie.","Awaiting approval."))
                    Button(onClick=vm::collect,modifier=wide,enabled=!vm.busy) { Text(t("Sprawdź połączenie","Check approval")) }
                    TextButton(onClick=vm::start,enabled=!vm.busy) { Text(t("Nowy kod","New code")) }
                    TextButton(onClick={vm.qr=null},enabled=!vm.busy) { Text(t("Wstecz","Back")) }
                    return@Column
                }
                val new = profile.name.isEmpty()
                if(!new && !vm.editing && vm.online) {
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        listOf(t("Holdy","Holds"), t("Profil","Profile")).forEachIndexed { index,label ->
                            SegmentedButton(selected=vm.home==(index==0), onClick={
                                vm.home=index==0; vm.error=false; vm.notice=""
                            },shape=SegmentedButtonDefaults.itemShape(index,2)) {Text(label)}
                        }
                    }
                    if(vm.home) {
                        Holds(vm,pl)
                        return@Column
                    }
                }
                if(new || vm.editing) {
                    var name by rememberSaveable(profile.name) { mutableStateOf(profile.name) }
                    val avatar = vm.photo ?: profile.avatar
                    Heading(if(new) t("Twój profil","Your profile") else t("Edytuj profil","Edit profile"))
                    Text(t("Ten pseudonim będzie widoczny we wszystkich Twoich holdach.",
                        "This name will appear in all your holds."), modifier=Modifier.fillMaxWidth(),color=colors.onSurfaceVariant)
                    Avatar(name,avatar)
                    Row {
                        TextButton(onClick={picker.launch("image/*")}) { Text(t("Wybierz zdjęcie","Choose photo")) }
                        if(avatar.isNotEmpty()) TextButton(onClick={vm.photo=""}) { Text(t("Usuń","Remove")) }
                    }
                    OutlinedTextField(name,{ if(it.length<=40) name=it },Modifier.fillMaxWidth(),singleLine=true,
                        label={ Text(t("Pseudonim","Display name")) },shape=RoundedCornerShape(16.dp))
                    if(new) Panel {
                        Text(t("Bez hasła","No password"),fontWeight=FontWeight.Bold)
                        Text(t("Utrata wszystkich połączonych urządzeń oznacza utratę dostępu do profilu.",
                            "If you lose all linked devices, you lose access to this profile."))
                    }
                    Button(onClick={vm.save(name,avatar)},modifier=wide,enabled=name.isNotBlank() && !vm.busy) {
                        Text(if(new) t("Utwórz profil","Create profile") else t("Zapisz","Save"))
                    }
                    if(!new) TextButton(onClick={vm.editing=false; vm.photo=null}) { Text(t("Anuluj","Cancel")) }
                    else if(vm.online) OutlinedButton(onClick=vm::start,modifier=wide,enabled=!vm.busy) {
                        Text(t("Mam już profil","I already have a profile"))
                    }
                } else {
                    Avatar(profile.name,profile.avatar)
                    Text(profile.name,fontSize=26.sp,fontWeight=FontWeight.Bold)
                    TextButton(onClick={vm.editing=true}) { Text(t("Edytuj profil","Edit profile")) }
                    Panel {
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            Text(t("Urządzenia","Devices")+" · "+profile.devices.size,fontWeight=FontWeight.Bold,
                                fontSize=18.sp,modifier=Modifier.weight(1f))
                            if(vm.online) IconButton(onClick=vm::refresh,enabled=!vm.busy) {
                                Icon(Icons.Default.Refresh,t("Odśwież","Refresh"))
                            }
                        }
                        profile.devices.forEach { device ->
                            Row(verticalAlignment=Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(device.name,fontWeight=FontWeight.Medium)
                                    val seen = if(device.id==profile.id) t("To urządzenie","This device")
                                        else OffsetDateTime.parse(device.seen).atZoneSameInstant(ZoneId.systemDefault())
                                            .format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"))
                                    Text(seen,fontSize=13.sp,color=colors.onSurfaceVariant)
                                }
                                if(device.id!=profile.id) TextButton(onClick={revoke=device}) { Text(t("Odłącz","Unlink")) }
                            }
                        }
                        if(profile.linked) OutlinedButton(onClick={
                            scan.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                                .setPrompt(t("Zeskanuj kod QuestHold","Scan a QuestHold code")).setBeepEnabled(false))
                        },modifier=wide,enabled=!vm.busy) { Text(t("Dodaj urządzenie","Add device")) }
                        if(vm.notice=="approved") Text(t("Dokończ łączenie na drugim urządzeniu, potem odśwież listę.",
                            "Finish linking on the other device, then refresh."))
                    }
                    Panel {
                        Text(t("Wygląd","Appearance"),fontWeight=FontWeight.Bold)
                        Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                            listOf(t("System","System"),t("Jasny","Light"),t("Ciemny","Dark")).forEachIndexed { index,title ->
                                FilterChip(profile.theme==index,{vm.prefs(profile.lang,index)},{Text(title)})
                            }
                        }
                    }
                }
                if(!vm.online) Text(t("Wersja lokalna · Bez połączenia z Supabase. Parowanie jest niedostępne.",
                    "Local build · Supabase is not configured. Pairing is unavailable."),fontSize=13.sp,color=colors.onSurfaceVariant)
                else if(vm.relay) Text(t("Serwer testowy na komputerze","Local test server"),fontSize=13.sp,color=colors.onSurfaceVariant)
            }
        }
        vm.confirm?.let { data ->
            AlertDialog(onDismissRequest={vm.confirm=null},title={Text(data.label)},
                text={Text(t("Potwierdź tylko wtedy, gdy oba urządzenia pokazują ten sam kod.",
                    "Confirm only if both devices show the same code.")+"\n\n"+data.code)},
                confirmButton={ TextButton(onClick={vm.approve(data)},enabled=!vm.busy) {Text(t("Połącz","Link"))} },
                dismissButton={TextButton(onClick={vm.confirm=null}) { Text(t("Anuluj","Cancel")) }})
        }
        revoke?.let { device ->
            AlertDialog(onDismissRequest={revoke=null},title={Text(t("Odłączyć urządzenie?","Unlink device?"))},
                text={Text(device.name)},confirmButton={TextButton(onClick={vm.remove(device);revoke=null}) {Text(t("Odłącz","Unlink"))}},
                dismissButton={TextButton(onClick={revoke=null}) { Text(t("Anuluj","Cancel")) }})
        }
    }
}

@Composable private fun Avatar(name:String,avatar:String) {
    Box(Modifier.size(96.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment=Alignment.Center) {
        if(avatar.isNotEmpty()) {
            val bitmap = remember(avatar) { avatar.bytes64().let { BitmapFactory.decodeByteArray(it,0,it.size) } }
            Image(bitmap.asImageBitmap(),null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
        } else if(name.isBlank()) Icon(Icons.Default.Person,null,Modifier.size(44.dp),tint=MaterialTheme.colorScheme.primary)
        else Text(name.trim().take(1).uppercase(),fontWeight=FontWeight.Bold,fontSize=36.sp,color=MaterialTheme.colorScheme.primary)
    }
}
@Composable fun Heading(title:String) {
    Text(title,Modifier.fillMaxWidth().padding(top=16.dp),fontSize=30.sp,fontWeight=FontWeight.Bold,letterSpacing=(-0.7).sp)
}
@Composable fun Panel(content:@Composable ColumnScope.()->Unit) {
    Surface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(20.dp)) {
        Column(Modifier.padding(18.dp),verticalArrangement=Arrangement.spacedBy(9.dp),content=content)
    }
}
