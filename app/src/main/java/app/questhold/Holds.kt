package app.questhold

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.zxing.BarcodeFormat
import com.journeyapps.barcodescanner.*
import org.json.JSONObject

fun JSONObject.rows(key:String): List<JSONObject> {
    val items = optJSONArray(key) ?: return emptyList()
    return List(items.length()) { items.getJSONObject(it) }
}
private fun JSONObject.str(key:String) = optString(key,"")
private fun JSONObject.hasRole(id:String) = optJSONArray("roles")?.let { a ->
    (0 until a.length()).any { a.optString(it)==id }
} ?: false

@Composable
fun Holds(vm:AccountModel, pl:Boolean) {
    fun t(a:String,b:String)=if(pl) a else b
    val groups=vm.groups.rows("holds")
    val me=vm.groups.str("me")
    val g=groups.find { it.str("id")==vm.active }
    val screen=vm.detail
    val full=Modifier.fillMaxWidth()
    val context=LocalContext.current
    fun page(value:String) { vm.detail=value; vm.error=false; vm.notice="" }
    fun back() {
        when {
            screen.startsWith("role:") || screen=="createRole" -> page("roles")
            screen=="invite" -> page("invites")
            screen.isNotEmpty() -> page("")
            else -> vm.active=""
        }
    }
    BackHandler(enabled=screen.isNotEmpty()||vm.active.isNotEmpty()) { back() }
    var confirm by remember { mutableStateOf<Pair<String,()->Unit>?>(null) }
    confirm?.let { action ->
        AlertDialog(onDismissRequest={confirm=null}, title={Text(action.first)},
            confirmButton={TextButton(onClick={confirm=null; action.second()}){Text(t("Potwierdź","Confirm"))}},
            dismissButton={TextButton(onClick={confirm=null}){Text(t("Anuluj","Cancel"))}})
    }
    Row(full,verticalAlignment=Alignment.CenterVertically) {
        if(g!=null || screen.isNotEmpty()) TextButton(onClick={back()}) { Text(t("‹ Wstecz","‹ Back")) }
        else Text(t("Twoje holdy","Your holds"),fontSize=24.sp,fontWeight=FontWeight.Bold)
        Spacer(Modifier.weight(1f))
        IconButton(onClick={vm.hold("list")},enabled=!vm.busy) { Icon(Icons.Default.Refresh,t("Odśwież","Refresh")) }
    }
    if(vm.notice=="pending") Text(t("Wysłano prośbę. Odśwież po zatwierdzeniu.","Request sent. Refresh after approval."))
    val rights=g?.optJSONObject("rights") ?: JSONObject()
    val boss=g!=null && g.str("keeper")==me
    fun level(key:String)=rights.optInt(key,-1)
    fun can(key:String)=level(key)>=0
    val members=g?.rows("members").orEmpty()
    val active=members.filter { it.str("status")=="active" }
    val roles=g?.rows("roles").orEmpty()
    val mine=active.find {it.str("person")==me}
    val name=if(g==null) "" else g.str("icon")+"  "+g.str("title")
    if(screen=="join") {
        var code by remember(vm.incoming) { mutableStateOf(vm.incoming) }
        val scan=rememberLauncherForActivityResult(ScanContract()) { it.contents?.let { value->code=value } }
        Heading(t("Dołącz do holdu","Join a hold"))
        Field(t("Link lub kod","Link or code"),code){code=it}
        val token=code.trim().substringAfterLast('/').replace("-","").replace(" ","").lowercase()
        Button(onClick={vm.hold("join",JSONObject().put("code",token))},modifier=full,
            enabled=!vm.busy && token.matches(Regex("[a-f0-9]{32}"))) {Text(t("Dołącz","Join"))}
        OutlinedButton(onClick={scan.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setBeepEnabled(false))},modifier=full){
            Text(t("Skanuj QR","Scan QR"))
        }
        return
    }
    if(screen=="create" || (screen=="settings" && g!=null)) {
        val create=screen=="create"
        var title by remember { mutableStateOf(g?.str("title").orEmpty()) }
        var icon by remember { mutableStateOf(g?.str("icon") ?: "🏠") }
        var info by remember { mutableStateOf(g?.str("description").orEmpty()) }
        var limit by remember { mutableStateOf((g?.optInt("capacity") ?: 8).toString()) }
        var retry by remember { mutableStateOf(g?.optBoolean("retry") ?: true) }
        Heading(if(create)t("Nowy hold","New hold") else t("Ustawienia","Settings"))
        if(create || can("edit")) {
            Field(t("Nazwa","Name"),title){title=it.take(60)}
            Field(t("Ikona emoji","Emoji icon"),icon){if(it.length<=12) icon=it}
            Field(t("Opis","Description"),info){info=it.take(500)}
        }
        if(create || can("limit")) Field(t("Limit osób (8–1024)","Capacity (8–1024)"),limit){limit=it.filter(Char::isDigit).take(4)}
        if(boss) Toggle(t("Ponawianie zgłoszeń po sprzeciwie","Allow resubmission after objection"),retry){retry=it}
        Button(modifier=full,enabled=!vm.busy && title.isNotBlank() && (limit.toIntOrNull() ?: 0) in 8..1024,onClick={
            vm.hold(screen,JSONObject().put("title",title).put("icon",icon).put("description",info).put("capacity",limit.toInt()).put("retry",retry))
        }) {Text(if(create)t("Utwórz","Create") else t("Zapisz","Save"))}
        return
    }
    if(g==null) {
        if(groups.isEmpty()) Panel {
            Text(t("Zacznij od grupy","Start with a group"),fontSize=19.sp,fontWeight=FontWeight.Bold)
            Text(t("Utwórz własny hold lub użyj zaproszenia od znajomych.","Create a hold or use an invitation from friends."))
        }
        groups.forEach { row ->
            Surface(onClick={vm.active=row.str("id");page("")},modifier=full,shape=RoundedCornerShape(18.dp)) {
                Row(Modifier.padding(18.dp),verticalAlignment=Alignment.CenterVertically) {
                    Text(row.str("icon"),fontSize=26.sp)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(row.str("title"),fontWeight=FontWeight.Bold,fontSize=18.sp)
                        Text(if(row.str("keeper")==me)"Keeper" else t("Członek","Member"),fontSize=14.sp)
                    }
                    Text("›",fontSize=24.sp)
                }
            }
        }
        Button(onClick={vm.active="";page("create")},modifier=full){ Text(t("Utwórz hold","Create hold")) }
        OutlinedButton(onClick={vm.incoming="";vm.active="";page("join")},modifier=full){Text(t("Dołącz do holdu","Join a hold"))}
        if(vm.relay) Text(t("Serwer testowy na komputerze","Local test server"),fontSize=13.sp)
        return
    }
    if(screen=="") {
        Panel {
            Text(name,fontSize=24.sp,fontWeight=FontWeight.Bold)
            if(g.str("description").isNotBlank()) Text(g.str("description"))
            Text((if(boss)"Keeper" else t("Członek","Member"))+"  ·  "+active.size+" / "+g.optInt("capacity"))
        }
        val waiting=members.count { it.str("status")=="pending" }
        val menu=linkedMapOf("members" to (t("Członkowie","Members")+if(waiting>0)"  ·  +$waiting" else ""),
            "roles" to t("Role i uprawnienia","Roles and permissions"))
        if(can("invite")||can("manageInvites")||can("cancelInvite")) menu["invites"]=t("Zaproszenia","Invites")
        if(can("edit")||can("limit")) menu["settings"]=t("Ustawienia","Settings")
        Panel {
            menu.forEach { (key,title)->
                TextButton(onClick={page(key)},modifier=full) {
                    Text(title,modifier=Modifier.weight(1f),fontSize=17.sp)
                    Text("›",fontSize=20.sp)
                }
            }
        }
        val action=if(boss)t("Usuń hold","Delete hold") else t("Opuść hold","Leave hold")
        TextButton(onClick={confirm=("$action · $name?") to { vm.hold(if(boss)"delete" else "leave") }}) {
            Text(action,color=MaterialTheme.colorScheme.error)
        }
    }
    if(screen=="members") {
        Heading(t("Członkowie","Members"))
        members.forEach { m ->
            val person=m.str("person")
            Panel {
                Text(m.str("nickname") + if(person==me)t(" (Ty)"," (you)") else "",fontWeight=FontWeight.Bold)
                Text(when(m.str("status")){
                    "pending" -> t("Prośba o dołączenie","Join request")
                    "banned" -> t("Zablokowany","Banned")
                    else -> if(person==g.str("keeper")) "Keeper" else roles.filter {m.hasRole(it.str("id"))}.joinToString {it.str("title")}
                })
                val actions=when(m.str("status")) {
                    "pending" -> mapOf("approve" to t("Przyjmij","Approve"),"reject" to t("Odrzuć","Reject"))
                    "banned" -> mapOf("unban" to t("Odblokuj","Unban"))
                    else -> if(person==me || person==g.str("keeper")) emptyMap() else
                        mapOf("kick" to t("Usuń","Remove"),"ban" to t("Zablokuj","Ban"),"transfer" to t("Przekaż hold","Transfer hold"))
                            .filterKeys { if(it=="transfer") boss else can(it) }
                }
                actions.forEach { (op,label) ->
                    TextButton(onClick={confirm=("$label · "+m.str("nickname")+"?") to { vm.hold(op,JSONObject().put("person",person)) }}) {Text(label)}
                }
            }
        }
    }
    if(screen=="invites") {
        Heading(t("Zaproszenia","Invites"))
        if(can("invite")) Button(onClick={page("invite")},modifier=full){Text(t("Nowe zaproszenie","New invitation"))}
        g.rows("invites").forEach { inv ->
            val code=inv.str("code")
            val link="questhold://join/$code"
            Panel {
                Text(if(inv.optBoolean("review"))t("Wymaga zgody","Approval required") else t("Wejście bez zgody","Instant admission"),fontWeight=FontWeight.Bold)
                Text(t("Pozostało użyć: ","Uses left: ")+if(inv.optInt("remaining")==-1)"∞" else inv.str("remaining"))
                val image=remember(code){BarcodeEncoder().encodeBitmap(link,BarcodeFormat.QR_CODE,480,480)}
                Image(image.asImageBitmap(),"QR",Modifier.size(176.dp).align(Alignment.CenterHorizontally))
                androidx.compose.foundation.text.selection.SelectionContainer {Text(code.chunked(4).joinToString("-"))}
                Row {
                    TextButton(onClick={
                        val share=Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,link)
                        context.startActivity(Intent.createChooser(share,null))
                    }) {Text(t("Udostępnij","Share"))}
                    if(can("manageInvites") || can("cancelInvite") && inv.str("creator")==me)
                        TextButton(onClick={vm.hold("cancel",JSONObject().put("code",code))}) {Text(t("Cofnij","Revoke"))}
                }
            }
        }
    }
    if(screen=="invite") {
        var uses by remember { mutableStateOf("1") }
        var days by remember { mutableStateOf("") }
        var review by remember { mutableStateOf(true) }
        var role by remember { mutableStateOf("") }
        Heading(t("Nowe zaproszenie","New invitation"))
        if(can("multi")) Field(t("Liczba użyć (puste = bez limitu)","Uses (empty = unlimited)"),uses){uses=it.filter(Char::isDigit).take(7)}
        Field(t("Ważność w dniach (opcjonalna)","Days until expiry (optional)"),days){days=it.filter(Char::isDigit).take(4)}
        if(can("instant")) Toggle(t("Wymagaj zatwierdzenia","Require approval"),review){review=it}
        else Text(t("Wymagane zatwierdzenie członkostwa","Approval required"))
        if(can("inviteRole")) roles.filter {it.optInt("priority") in 1 until level("assign")}.forEach { r ->
            FilterChip(role==r.str("id"),{ role=if(role==r.str("id"))"" else r.str("id") },{Text(r.str("title"))})
        }
        Button(onClick={
            vm.hold("invite",JSONObject().put("uses",uses.toIntOrNull() ?: -1).put("days",days.toIntOrNull())
                .put("review",review).put("role",role.ifEmpty { null }))
        },enabled=!vm.busy && uses.toIntOrNull()!=0 && days.toIntOrNull()!=0,modifier=full){Text(t("Generuj","Generate"))}
    }
    if(screen=="roles") {
        Heading(t("Role i uprawnienia","Roles and permissions"))
        if(can("createRole")) Button(onClick={page("createRole")},modifier=full){Text(t("Dodaj rolę","Add role"))}
        Panel {
            Text("Keeper  ·  "+t("pełny dostęp","full access"),fontWeight=FontWeight.Bold)
            roles.forEachIndexed { index,r->
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Box(Modifier.size(14.dp).background(Color(r.optInt("color") or 0xff000000.toInt()),CircleShape))
                    TextButton(modifier=Modifier.weight(1f),onClick={page("role:"+r.str("id"))}) {
                        Text(r.str("title"),modifier=Modifier.fillMaxWidth())
                    }
                    val prev=roles.getOrNull(index-1)
                    if(prev!=null && r.optInt("priority")>0 && prev.optInt("priority")<level("reorder"))
                        TextButton(onClick={vm.hold("reorder",JSONObject().put("role",r.str("id")).put("other",prev.str("id")))}){Text("↑",fontSize=22.sp)}
                }
            }
        }
    }
    if(screen=="createRole" || screen.startsWith("role:")) {
        val create=screen=="createRole"
        val r=roles.find {it.str("id")==screen.substringAfter(':')} ?: JSONObject()
        val id=r.str("id")
        val priority=r.optInt("priority")
        val default=!create && priority==0
        val mutable=boss || (!default && mine?.hasRole(id)!=true)
        fun data()=JSONObject().put("role",id)
        var title by remember(id){mutableStateOf(r.str("title"))}
        var automatic by remember(id){mutableStateOf(r.optBoolean("automatic"))}
        var outside by remember(id){mutableStateOf(r.optBoolean("outside"))}
        var color by remember(id){mutableIntStateOf(r.optInt("color",0x00796b))}
        var query by remember(id){mutableStateOf("")}
        Heading(if(create)t("Nowa rola","New role") else r.str("title"))
        if(create || (!default && mutable && level("editRole")>priority)) {
            Field(t("Nazwa roli","Role name"),title){title=it.take(40)}
            Row(full,horizontalArrangement=Arrangement.SpaceEvenly){
                for(c in listOf(0x00796b,0x3371b7,0x865ac0,0xb74464,0xbe6423,0x65727c)) {
                    Box(Modifier.size(38.dp).background(Color(c or 0xff000000.toInt()),CircleShape).clickable{ color=c },contentAlignment=Alignment.Center){
                        if(c==color) Text("✓",color=Color.White)
                    }
                }
            }
            if(!create) {
                if(boss) Toggle(t("Wszyscy poza wyjątkami","Everyone except exclusions"),automatic){automatic=it}
                Toggle(t("Wiadomości spoza roli","Messages from non-members"),outside){outside=it}
            }
            Button(onClick={vm.hold(if(create)"createRole" else "editRole",data().put("title",title).put("color",color)
                .put("automatic",automatic).put("outside",outside))},enabled=title.isNotBlank()&&!vm.busy,modifier=full) {
                Text(if(create)t("Utwórz","Create") else t("Zapisz ustawienia","Save settings"))
            }
        }
        if(create) return
        if(!default && mutable && level("assign")>priority) {
            Panel {
                Text(t("Członkowie roli","Role members"),fontWeight=FontWeight.Bold)
                active.filter {it.str("person")!=me && it.str("person")!=g.str("keeper")}.forEach { m ->
                    Toggle(m.str("nickname"),m.hasRole(id)) {
                        vm.hold("assign",data().put("person",m.str("person")).put("enabled",it))
                    }
                }
            }
        }
        Field(t("Szukaj uprawnienia","Find permission"),query){query=it}
        val rules=r.optJSONObject("rules") ?: JSONObject()
        permissions.filter { t(it.pl,it.en).contains(query,true) }.forEach { perm ->
            val key=perm.key
            val choice=if(!rules.has(key)) "unset" else if(rules.optBoolean(key)) "yes" else "no"
            Column(full) {
                Text(t(perm.pl,perm.en),fontWeight=FontWeight.Medium)
                Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    val options=if(default)listOf("yes","no") else listOf("yes","no","unset")
                    options.forEach { option ->
                        FilterChip(selected=choice==option,onClick={
                            vm.hold("rules",data().put("key",key).put("value",option))
                        },enabled=!vm.busy && mutable && level("rules")>priority && (boss||can(key)),label={
                            Text(when(option){"yes"->t("Tak","Yes");"no"->t("Nie","No");else->t("Nie ustawiono","Unset")})
                        })
                    }
                }
            }
        }
        if(!default && mutable && level("deleteRole")>priority) TextButton(onClick={
            confirm=t("Usunąć rolę?","Delete role?") to {vm.hold("deleteRole",data())}
        }) {Text(t("Usuń rolę","Delete role"),color=MaterialTheme.colorScheme.error)}
    }
}

@Composable private fun Field(label:String,value:String,change:(String)->Unit) {
    OutlinedTextField(value,change,Modifier.fillMaxWidth(),label={Text(label)},singleLine=true,shape=RoundedCornerShape(14.dp))
}
@Composable private fun Toggle(label:String,checked:Boolean,change:(Boolean)->Unit) {
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Text(label,Modifier.weight(1f))
        Switch(checked,change)
    }
}
