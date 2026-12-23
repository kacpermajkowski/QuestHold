package app.questhold

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import org.json.JSONObject
import java.time.*

internal class EntryAudience(group:JSONObject) {
    private val members=group.rows("members").filter { it.value("status")=="active" }
    private val keeper=group.value("keeper")
    val people=members.associate { it.value("person") to it.value("nickname") }
    val roles=group.rows("roles").filter { it.optInt("priority")>0 }.associate { it.value("id") to it.value("title") }
    fun questees(role:String):Map<String,String> {
        if(role.isBlank())return people
        if(role !in roles)return emptyMap()
        return members.filter { it.value("person")==keeper || role in it.strings("roles") }
            .associate { it.value("person") to it.value("nickname") }
    }
    fun recipients(me:String,giver:String)=people-me-giver
}

internal fun matchingChoices(values:Map<String,String>,current:String,query:String):List<String> {
    val term=query.trim()
    return values.keys.filter { values.getValue(it).contains(term,ignoreCase=true) }
        .sortedBy { when(it) { current -> 0; "" -> 1; else -> 2 } }
}

@Composable
internal fun FieldProblem(message:String) {
    Text(message,fontSize=13.sp,lineHeight=18.sp,color=MaterialTheme.colorScheme.error)
}

@Composable
internal fun Choice(label:String,current:String,values:Map<String,String>,pl:Boolean=false,
                    selectedLabel:String?=null,change:(String)->Unit) {
    var expanded by remember { mutableStateOf(false) }
    val colors=MaterialTheme.colorScheme
    val enabled=values.isNotEmpty()
    fun choose(key:String) { expanded=false;change(key) }
    Box {
        Row(Modifier.fillMaxWidth().clickable(enabled,role=Role.Button){expanded=true}.heightIn(min=48.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Text(label,Modifier.weight(1f),fontSize=15.sp)
            Text(selectedLabel ?: values[current] ?: if(pl)"Wybierz" else "Choose",Modifier.widthIn(max=190.dp),
                fontSize=15.sp,fontWeight=FontWeight.SemiBold,textAlign=androidx.compose.ui.text.style.TextAlign.End,maxLines=2,overflow=TextOverflow.Ellipsis,
                color=when { !enabled -> colors.onSurfaceVariant; current.isNotBlank() && current !in values -> colors.error; else -> colors.primary })
            if(enabled)Glyph("down",16,colors.onSurfaceVariant)
        }
        if(expanded && values.size>8) {
            Dialog(onDismissRequest={expanded=false}) {
                Surface(shape=RoundedCornerShape(20.dp),color=colors.surface) {
                    var query by remember { mutableStateOf("") }
                    val ids=remember(values,current,query){matchingChoices(values,current,query)}
                    Column(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=8.dp)) {
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            Text(label,Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
                            IconButton(onClick={expanded=false},modifier=Modifier.semantics { contentDescription=if(pl)"Zamknij" else "Close" }){Glyph("close")}
                        }
                        SearchField(query,if(pl)"Szukaj" else "Search",pl,Modifier.fillMaxWidth()){query=it}
                        if(ids.isEmpty())Text(if(pl)"Brak wyników" else "No matches",Modifier.padding(vertical=16.dp),color=colors.onSurfaceVariant)
                        key(query) {
                            LazyColumn(Modifier.weight(1f,false).fillMaxWidth()) {
                                items(ids,key={it}) { id ->
                                    ChoiceItem(values.getValue(id),current==id){choose(id)}
                                }
                            }
                        }
                    }
                }
            }
        } else DropdownMenu(expanded && enabled,{expanded=false}) {
            values.forEach { (id,name)->ChoiceItem(name,current==id){choose(id)} }
        }
    }
}

@Composable
private fun ChoiceItem(name:String,selected:Boolean,choose:()->Unit) {
    DropdownMenuItem(text={Text(name,fontWeight=if(selected)FontWeight.Bold else FontWeight.Normal)},
        trailingIcon={if(selected)Glyph("check",18,MaterialTheme.colorScheme.primary)},onClick=choose)
}

internal fun quickDeadline(now:ZonedDateTime,tomorrow:Boolean):String =
    (if(tomorrow)now.plusDays(1) else now.plusHours(1)).withSecond(0).withNano(0).toInstant().toString()

@Composable
internal fun DeadlineField(value:String,pl:Boolean,reward:Boolean,change:(String)->Unit) {
    val ctx=LocalContext.current
    fun t(p:String,e:String)=if(pl)p else e
    val label=if(reward)t("Wygasa","Expires") else t("Termin","Deadline")
    fun choose() {
        val date=if(value.isEmpty())ZonedDateTime.now().plusHours(1) else Instant.parse(value).atZone(ZoneId.systemDefault())
        DatePickerDialog(ctx,{_,y,m,d->
            TimePickerDialog(ctx,{_,hr,min->
                change(LocalDateTime.of(y,m+1,d,hr,min).atZone(date.zone).toInstant().toString())
            },date.hour,date.minute,true).show()
        },date.year,date.monthValue-1,date.dayOfMonth).show()
    }
    FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
        Row(Modifier.clickable(role=Role.Button){choose()}.heightIn(min=48.dp).weight(1f,false),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Glyph("clock",18,MaterialTheme.colorScheme.primary)
            Text(if(value.isBlank())label else "$label · "+localTime(value,pl),fontSize=15.sp,fontWeight=if(value.isBlank())FontWeight.Normal else FontWeight.SemiBold)
        }
        if(value.isEmpty()) {
            TextButton(onClick={change(quickDeadline(ZonedDateTime.now(),false))}){Text(t("+1 godz.","+1 hr"))}
            TextButton(onClick={change(quickDeadline(ZonedDateTime.now(),true))}){Text(t("Jutro","Tomorrow"))}
        } else IconButton(onClick={change("")},modifier=Modifier.semantics {contentDescription=t("Usuń termin","Clear date")}){Glyph("close",18)}
    }
}
