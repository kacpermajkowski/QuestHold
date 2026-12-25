package app.questhold

import androidx.compose.animation.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.UUID
import kotlin.math.roundToInt

internal enum class RemindView { LIST, EDIT, CUSTOM }

// From this many on, the card keeps one line and the reminders move to a list in the tray.
private const val MANY=3

private class SpanLook(val symbol:String,val ink:Color,val band:Color)
@Composable
private fun RemindSpan.look():SpanLook {
    val c=MaterialTheme.colorScheme
    val dark=boardColors().dark
    return when(this) {
        RemindSpan.DAYS -> if(dark)SpanLook("calendar",Color(0xFF93BCEB),Color(0xFF263B4B)) else SpanLook("calendar",Color(0xFF1C64AE),Color(0xFFE6F1FB))
        RemindSpan.HOURS -> SpanLook("clock",c.primary,c.primaryContainer)
        RemindSpan.MINUTES -> if(dark)SpanLook("timer",Color(0xFFD3DC8A),Color(0xFF3A4229)) else SpanLook("timer",Color(0xFF5F6A12),Color(0xFFF1F4DA))
    }
}
private fun RemindSpan.label(pl:Boolean)=when(this) {
    RemindSpan.MINUTES -> if(pl)"Minuty" else "Minutes"
    RemindSpan.HOURS -> if(pl)"Godziny" else "Hours"
    RemindSpan.DAYS -> if(pl)"Dni" else "Days"
}

private val JSONObject.early get()=value("type")=="before"
// The earliest first. Recurring and persistent ones have no place before the deadline, so they follow.
private fun EntryDraft.remindersInOrder()=alarms.sortedByDescending { if(it.early)it.optInt("min") else -1 }
private fun JSONObject.sentence(pl:Boolean)=if(early)timeBefore(optInt("min"),pl)+(if(pl)" przed" else " before") else reminderLabel(pl)
private fun String.capital()=replaceFirstChar { it.titlecase() }

private const val REMIND="remind"
internal fun EntryDraft.openReminder(rule:JSONObject?,editable:Boolean) {
    val open=tray==REMIND
    if(open && remindView==RemindView.EDIT && reminding===rule){ tray="";return }
    remindBack=open && remindView==RemindView.LIST
    reminding=rule
    remindView=if(!editable)(if(rule==null)RemindView.CUSTOM else RemindView.LIST) else if(rule==null || rule.early)RemindView.EDIT else RemindView.LIST
    tray=REMIND
}
internal fun EntryDraft.openReminders() {
    if(tray==REMIND && remindView==RemindView.LIST){ tray="";return }
    remindView=RemindView.LIST;reminding=null
    tray=REMIND
}
// Back inside the tray. False when there is nothing to go back to.
internal fun EntryDraft.reminderBack():Boolean {
    if(!canGoBack())return false
    remindView=RemindView.LIST;reminding=null
    return true
}
internal fun EntryDraft.canGoBack()=remindView==RemindView.CUSTOM && alarms.isNotEmpty() || remindView==RemindView.EDIT && remindBack
internal fun EntryDraft.reminderTitle(pl:Boolean)=when {
    remindView==RemindView.LIST -> if(pl)"Przypomnienia" else "Reminders"
    remindView==RemindView.CUSTOM -> if(pl)"Własne przypomnienie" else "Custom reminder"
    reminding==null -> if(remindBack || alarms.isNotEmpty())(if(pl)"Nowe przypomnienie" else "New reminder") else if(pl)"Kiedy przypomnieć?" else "When to remind?"
    remindBack -> if(pl)"Przypomnienie" else "Reminder"
    else -> if(pl)"Kiedy przypomnieć?" else "When to remind?"
}

@Composable
private fun CardLine(symbol:String,text:String,filled:Boolean,open:Boolean,modifier:Modifier=Modifier.fillMaxWidth(),detail:String="",label:String=text,click:()->Unit) {
    val c=MaterialTheme.colorScheme
    val shape=RoundedCornerShape(13.dp)
    Row(modifier.heightIn(min=if(detail.isEmpty())46.dp else 54.dp).clip(shape).background(if(filled)boardColors().high else Color.Transparent)
        .then(if(open)Modifier.border(2.dp,c.primary,shape) else if(filled)Modifier else Modifier.dashed(c.outline.copy(alpha=.6f),13.dp,2.dp))
        .clickable(role=Role.Button,onClick=click).semantics { contentDescription=label }.padding(horizontal=14.dp,vertical=6.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        Glyph(symbol,19,if(filled)c.primary else c.onSurfaceVariant,true)
        Column(Modifier.weight(1f)) {
            Text(text,fontSize=15.sp,lineHeight=20.sp,fontWeight=FontWeight.SemiBold,color=if(filled)c.onSurface else c.onSurfaceVariant,maxLines=2,overflow=TextOverflow.Ellipsis)
            if(detail.isNotEmpty())Text(detail,fontSize=13.sp,lineHeight=17.sp,color=c.onSurfaceVariant,maxLines=1,overflow=TextOverflow.Ellipsis)
        }
    }
}

// How many rows the card shows, so it can grow with them.
private fun EntryDraft.compactReminders()=alarms.size>=MANY || tray.isNotEmpty() && tray!=REMIND && alarms.size>1
internal fun EntryDraft.extraReminderRows()=if(compactReminders())0 else alarms.size.coerceAtMost(MANY-1)

@Composable
internal fun EntryDraft.ReminderRows(pl:Boolean,add:Boolean,editable:Boolean) {
    fun t(p:String,e:String)=if(pl)p else e
    val open=tray==REMIND
    val rows=remindersInOrder()
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(6.dp)) {
        if(compactReminders()) {
            val (early,other)=rows.partition { it.early }
            val times=early.joinToString(", ") { timeBefore(it.optInt("min"),pl,true) }
            val detail=(listOfNotNull(times.takeIf { it.isNotEmpty() }?.plus(t(" przed"," before")))+other.map { it.reminderLabel(pl).lowercase() }).joinToString(", ")
            Row(Modifier.height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                CardLine("bell",t("Przypomnienia: ${rows.size}","${rows.size} reminders"),true,open,Modifier.weight(1f),detail){ openReminders() }
                if(add && (tray.isEmpty() || open))Box(Modifier.width(54.dp).fillMaxHeight().clip(RoundedCornerShape(13.dp)).background(boardColors().high)
                    .clickable(role=Role.Button){ openReminder(null,editable) }.semantics { contentDescription=t("Dodaj przypomnienie","Add a reminder") },contentAlignment=Alignment.Center) {
                    Glyph("plus",19,MaterialTheme.colorScheme.primary,true)
                }
            }
        } else {
            for(rule in rows)CardLine("bell",if(rule.early)t("Przypomnij ","Remind ")+rule.sentence(pl) else rule.sentence(pl),true,open && reminding===rule){ openReminder(rule,editable) }
            val crowded=rows.isNotEmpty() && tray.isNotEmpty() && !open || rows.size==MANY-1 && open && remindView==RemindView.EDIT && reminding!=null
            if(add && !crowded)CardLine(if(rows.isEmpty())"bell" else "plus",t("Dodaj przypomnienie","Add a reminder"),false,open && remindView==RemindView.EDIT && reminding==null) {
                openReminder(null,editable)
            }
        }
    }
}

@Composable
internal fun EntryDraft.RemindTray(vm:AccountModel,h:String,scene:BoardScene,can:(String)->Boolean) {
    val pl=scene.pl
    val c=MaterialTheme.colorScheme
    val editable=can("notify")
    fun t(p:String,e:String)=if(pl)p else e
    NotificationPrompt(pl)
    if(!holdSends(vm.groups,h,NoticeType.REMINDER))Text(t("Ten Hold nie wysyła teraz przypomnień.","This Hold doesn’t send reminders right now."),Modifier.padding(bottom=8.dp),fontSize=13.sp,lineHeight=18.sp,color=c.onSurfaceVariant)
    when(remindView) {
        RemindView.LIST -> ReminderList(scene,editable,editable || can("lasting"))
        RemindView.EDIT -> ReminderTime(scene)
        RemindView.CUSTOM -> CustomReminder(vm,h,pl,can)
    }
    // The slider covers the usual reminder. The others keep their own form.
    if(remindView!=RemindView.CUSTOM && (editable || can("lasting")))TextButton(onClick={remindView=RemindView.CUSTOM},Modifier.fillMaxWidth(),enabled=!uploadingAudio) {
        Text(t("Cykliczne, trwałe, dźwięk lub treść","Recurring, persistent, sound or message"),fontSize=14.sp,fontWeight=FontWeight.SemiBold,textAlign=TextAlign.Center)
    }
}

@Composable
private fun EntryDraft.arrival(minutes:Int,scene:BoardScene):String {
    val due=dueShown(scene.now.atZone(scene.zone)).atZone(scene.zone).toInstant()
    val at=due.minusSeconds(minutes*60L)
    return if(at<=scene.now)scene.t("Ta pora już minęła","Already passed") else dueText(at.atZone(scene.zone).toLocalDateTime(),scene.today,scene.pl)
}

// The path to the deadline: the reminders on one line that ends with it.
@Composable
private fun EntryDraft.ReminderList(scene:BoardScene,editable:Boolean,add:Boolean) {
    val c=MaterialTheme.colorScheme
    val pl=scene.pl
    val line=c.outlineVariant
    fun t(p:String,e:String)=if(pl)p else e
    val (early,other)=remindersInOrder().partition { it.early }
    @Composable fun row(rule:JSONObject) {
        val look=if(rule.early)RemindSpan.of(rule.optInt("min")).look() else SpanLook("bell",c.primary,c.primaryContainer)
        // What differs from a plain reminder shows next to its time.
        val special=!rule.early || rule.optBoolean("only") || rule.value("sound").let { it.isNotEmpty() && it!="default" }
        val note=messages.value(rule.value("id"))
        Row(Modifier.fillMaxWidth().heightIn(min=52.dp).drawBehind { if(rule.early){ val x=20.dp.toPx();drawLine(line,Offset(x,size.height/2),Offset(x,size.height+26.dp.toPx()),2.dp.toPx()) } },
            verticalAlignment=Alignment.CenterVertically) {
            Row(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(enabled=editable && rule.early,role=Role.Button){ openReminder(rule,editable) }.padding(start=2.dp,top=4.dp,bottom=4.dp),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(36.dp).background(look.band,CircleShape),contentAlignment=Alignment.Center){Glyph(look.symbol,18,look.ink)}
                Column(Modifier.weight(1f)) {
                    Text(rule.sentence(pl).capital(),fontSize=15.sp,lineHeight=20.sp,fontWeight=FontWeight.SemiBold)
                    if(rule.early && deadline.isEmpty())FieldProblem(t("Wybierz termin","Choose a deadline"))
                    else Text(listOfNotNull(if(rule.early)arrival(rule.optInt("min"),scene) else null,if(special)rule.reminderDetails(pl) else null).joinToString(" · "),
                        fontSize=13.sp,lineHeight=17.sp,color=c.onSurfaceVariant)
                    if(rule.optBoolean("only") && target.isEmpty())FieldProblem(t("Wybierz wykonawcę","Choose a questee"))
                    if(note.isNotBlank())Text(note,fontSize=13.sp,lineHeight=17.sp)
                }
            }
            IconButton(onClick={dropReminder(rule);if(alarms.isEmpty())tray=""},modifier=Modifier.semantics { contentDescription=t("Usuń: ","Remove: ")+rule.sentence(pl) }){Glyph("close",15,c.onSurfaceVariant,true)}
        }
    }
    for(rule in early)row(rule)
    if(early.isNotEmpty() && deadline.isNotEmpty())Row(Modifier.fillMaxWidth().heightIn(min=40.dp).padding(start=2.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(36.dp).background(c.surfaceContainer),contentAlignment=Alignment.Center){Glyph("deadline",17,c.onSurfaceVariant,true)}
        Text(t("Termin: ","Due ")+dueText(dueShown(scene.now.atZone(scene.zone)),scene.today,pl),fontSize=14.sp,lineHeight=19.sp,fontWeight=FontWeight.SemiBold,color=c.onSurfaceVariant)
    }
    for(rule in other)row(rule)
    if(add)Box(Modifier.padding(top=8.dp)){CardLine("plus",t("Dodaj przypomnienie","Add a reminder"),false,false){ openReminder(null,editable) }}
}

// Minutes, hours or days first, then the exact number.
@Composable
private fun EntryDraft.ReminderTime(scene:BoardScene) {
    val c=MaterialTheme.colorScheme
    val board=boardColors()
    val pl=scene.pl
    fun t(p:String,e:String)=if(pl)p else e
    val now=scene.now.atZone(scene.zone)
    val room=reminderRoom(now)
    if(room<1) {
        Text(t("Termin jest za blisko, aby o nim przypomnieć.","The deadline is too close for a reminder."),Modifier.padding(vertical=8.dp),fontSize=14.sp,lineHeight=19.sp,color=c.onSurfaceVariant)
        return
    }
    val chosen=reminding?.optInt("min")
    val span=if(chosen!=null)RemindSpan.of(chosen) else if(RemindSpan.HOURS.largest(room)>0)RemindSpan.HOURS else RemindSpan.MINUTES
    val look=span.look()
    val spans=RemindSpan.values().filter { it.largest(room)>0 }
    if(spans.size>1)Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        for(one in spans) {
            val on=chosen!=null && one==span
            val own=one.look()
            val fill by animateColorAsState(if(on)own.band else board.high,tween(260),label="span")
            val edge by animateColorAsState(if(on)own.ink else Color.Transparent,tween(260),label="edge")
            Row(Modifier.weight(1f).fillMaxHeight().heightIn(min=44.dp).clip(RoundedCornerShape(12.dp)).background(fill).border(1.5.dp,edge,RoundedCornerShape(12.dp))
                .clickable(role=Role.Button){ if(!on)putReminder(one.suggest(room,alarms.filter { it.early && it!==reminding }.map { it.optInt("min") }.toSet()),now) }
                .semantics { selected=on }.padding(horizontal=6.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp,Alignment.CenterHorizontally)) {
                Glyph(own.symbol,17,own.ink)
                Text(one.label(pl),fontSize=14.sp,lineHeight=18.sp,fontWeight=FontWeight.SemiBold,color=if(on)c.onSurface else c.onSurfaceVariant)
            }
        }
    }
    Row(Modifier.fillMaxWidth().padding(vertical=10.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        @Composable fun step(symbol:String,label:String,by:Int) {
            val next=chosen?.let { (span.place(it,room)+by).takeIf { place -> place in span.low()..span.high(room) } }
            Box(Modifier.size(48.dp).alpha(if(next==null).35f else 1f).clip(RoundedCornerShape(14.dp)).background(board.high)
                .clickable(enabled=next!=null,role=Role.Button){ putReminder(span.at(next!!),now) }.semantics { contentDescription=label },contentAlignment=Alignment.Center){Glyph(symbol,19,c.onSurface,true)}
        }
        step("minus",t("Później","Closer to the deadline"),-1)
        Column(Modifier.weight(1f).semantics(mergeDescendants=true) { liveRegion=LiveRegionMode.Polite },horizontalAlignment=Alignment.CenterHorizontally) {
            Text(chosen?.let { timeBefore(it,pl)+t(" przed"," before") } ?: t("Jeszcze nie wybrano","No reminder yet"),fontSize=24.sp,lineHeight=31.sp,fontWeight=FontWeight.Bold,textAlign=TextAlign.Center)
            Text(chosen?.let { arrival(it,scene) } ?: if(spans.size>1)t("Wybierz minuty, godziny lub dni","Choose minutes, hours or days") else t("Przesuń suwak","Move the slider"),
                fontSize=14.sp,lineHeight=19.sp,fontWeight=FontWeight.SemiBold,color=look.ink,textAlign=TextAlign.Center)
        }
        step("plus",t("Wcześniej","Earlier"),1)
    }
    SpanSlider(span,chosen,room,pl,chosen!=null || spans.size==1){ putReminder(it,now) }
}

// While dragging the scale stays, so the thumb never jumps. Letting go on a value of a neighbor glides over to its range.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SpanSlider(span:RemindSpan,chosen:Int?,room:Int,pl:Boolean,enabled:Boolean,change:(Int)->Unit) {
    val c=MaterialTheme.colorScheme
    val scope=rememberCoroutineScope()
    var held by remember { mutableStateOf(false) }
    var scale by remember { mutableStateOf(span) }
    LaunchedEffect(span,held) { if(!held)scale=span }
    val goal=scale.part(scale.place(chosen ?: scale.minutes,room),room)
    val thumb=remember { Animatable(goal) }
    var glided by remember { mutableStateOf(scale) }
    LaunchedEffect(goal,scale,held) { if(!held) {
        val time=if(glided==scale)200 else 420
        glided=scale
        thumb.animateTo(goal,tween(time,easing=LinearOutSlowInEasing))
    } }
    val ink by animateColorAsState(span.look().ink,tween(250),label="ink")
    Column(Modifier.fillMaxWidth().alpha(if(enabled)1f else .35f)) {
        Slider(thumb.value,{ part ->
            held=true
            val place=(scale.low()+part*(scale.high(room)-scale.low())).roundToInt()
            scope.launch { thumb.snapTo(scale.part(place,room)) }
            change(scale.at(place))
        },Modifier.fillMaxWidth().semantics {
            contentDescription=if(pl)"Ile przed terminem" else "Time before the deadline"
            stateDescription=chosen?.let { timeBefore(it,pl) }.orEmpty()
        },enabled,onValueChangeFinished={held=false},
            thumb={ Box(Modifier.size(22.dp).background(ink,CircleShape)) },
            track={ Box(Modifier.fillMaxWidth().height(6.dp).background(c.surface,CircleShape)) {
                Box(Modifier.fillMaxWidth(thumb.value.coerceIn(0f,1f)).fillMaxHeight().background(ink,CircleShape))
            } })
        AnimatedContent(scale,Modifier.fillMaxWidth().clipToBounds(),transitionSpec={
            val side=if(targetState>initialState)1 else -1
            (slideInHorizontally(tween(420)) { it*side }+fadeIn(tween(420))) togetherWith (slideOutHorizontally(tween(420)) { -it*side }+fadeOut(tween(420)))
        },label="scale") { shown ->
            val ticks=shown.ticks(room)
            Layout({
                for(place in ticks) {
                    val time=shown.at(place)
                    val near=RemindSpan.of(time)
                    // The values of the neighbors carry their unit and color.
                    Box(Modifier.sizeIn(minWidth=24.dp,minHeight=32.dp).clickable(enabled=enabled,role=Role.Button){change(time)}.semantics { contentDescription=timeBefore(time,pl) },contentAlignment=Alignment.Center) {
                        Text(if(near==shown)place.toString() else timeBefore(time,pl,true),fontSize=12.sp,lineHeight=16.sp,maxLines=1,softWrap=false,
                            fontWeight=if(near==shown)FontWeight.Medium else FontWeight.SemiBold,color=if(near==shown)c.onSurfaceVariant else near.look().ink)
                    }
                }
            },Modifier.fillMaxWidth()) { items,limits ->
                val placed=items.map { it.measure(limits.copy(minWidth=0,minHeight=0)) }
                val inset=11.dp.toPx()
                layout(limits.maxWidth,placed.maxOfOrNull { it.height } ?: 0) {
                    placed.forEachIndexed { index,item ->
                        val x=inset+(limits.maxWidth-2*inset)*shown.part(ticks[index],room)-item.width/2f
                        item.place(x.roundToInt().coerceIn(0,maxOf(0,limits.maxWidth-item.width)),0)
                    }
                }
            }
        }
    }
}

@Composable
private fun EntryDraft.CustomReminder(vm:AccountModel,h:String,pl:Boolean,can:(String)->Boolean) {
    fun t(p:String,e:String)=if(pl)p else e
    val types=linkedMapOf<String,String>()
    if(can("notify")) {
        types["cycle"]=t("Cykliczne","Recurring")
        if(deadline!="")types["before"]=t("Przed terminem","Before due")
    }
    if(can("lasting"))types["lasting"]=t("Trwałe","Persistent")
    val sounds=linkedMapOf("quiet" to t("Cichy","Silent"),"default" to t("Systemowy","System"))
    if(can("sound"))sounds["custom"]=t("Własny","Custom")
    Choice(t("Typ","Type"),typ,types,pl){typ=it}
    if(typ!="lasting")DurationField(if(typ=="before")t("Ile przed terminem","Time before the deadline") else t("Powtarzaj co","Repeat every"),mins,pl){mins=it}
    Choice(t("Dźwięk","Sound"),sound,sounds,pl){sound=it}
    if(sound=="custom") {
        Row(verticalAlignment=Alignment.CenterVertically) {
            AddFile(vm,h,pl,audioUpload,audioOnly=true){audio=it}
            Text(audio?.value("name") ?: t("Wybierz plik dźwiękowy","Choose an audio file"))
        }
        FailedUploadRow(vm,h,pl,audioUpload){audio=it}
    }
    if(typ=="lasting" && can("loop") && sound!="quiet")Toggle(t("Zapętl dźwięk","Loop sound"),loop){loop=it}
    if(target!="")Toggle(t("Tylko wykonawca","Questee only"),only){only=it}
    OutlinedTextField(reminderText,{reminderText=it.take(240)},Modifier.fillMaxWidth(),label={Text(t("Treść przypomnienia na czacie (opcjonalna)","Chat reminder (optional)"))},
        keyboardOptions=KeyboardOptions(capitalization=KeyboardCapitalization.Sentences))
    Action(t("Dodaj przypomnienie","Add reminder"),"plus",!uploadingAudio && typ in types && (typ=="lasting" || (mins.toIntOrNull() ?: 0)>0) && (sound!="custom" || audio!=null),Weight.TONE) {
        val id=UUID.randomUUID().toString()
        if(sound=="custom")soundsByRule.put(id,audio)
        if(reminderText.isNotBlank())messages=JSONObject(messages.toString()).put(id,reminderText.trim())
        reminderText=""
        alarms=alarms+JSONObject().put("id",id).put("type",typ).put("min",if(typ!="lasting")mins.toInt() else null)
            .put("only",only && target!="").put("sound",sound).put("loop",can("loop") && loop && typ=="lasting" && sound!="quiet")
        openReminders()
    }
}
