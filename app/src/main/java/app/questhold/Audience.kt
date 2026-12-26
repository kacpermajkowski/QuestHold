package app.questhold

import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*

private const val HOLD_MS=280L

// A null color means the entire Hold.
internal class Audience(val id:String,val name:String,val people:String,val color:Color?)

internal class AudiencePicker {
    var open by mutableStateOf(false)
    // The row under the finger that is still holding the send button.
    var hover by mutableStateOf<String?>(null)
    val rows=mutableMapOf<String,LayoutCoordinates>()
    fun at(point:Offset)=rows.entries.firstOrNull { (_,row) ->
        row.isAttached && Rect(row.positionOnScreen(),Size(row)).contains(point)
    }?.key
    private fun Size(row:LayoutCoordinates)=androidx.compose.ui.geometry.Size(row.size.width.toFloat(),row.size.height.toFloat())
}

@Composable
private fun AudienceMark(color:Color?,ink:Color,ring:Color) = Box(Modifier.size(20.dp),contentAlignment=Alignment.Center) {
    if(color==null) Glyph("people",18,ink) else Box(Modifier.size(16.dp).background(ring,CircleShape).padding(2.dp).background(color,CircleShape))
}

// A tap sends. Holding opens the audience above the button. The finger can slide to a row, or lift and tap one.
@Composable
internal fun SendButton(picker:AudiencePicker,pl:Boolean,label:String,audience:String,symbol:String,ready:Boolean,
                        choosable:Boolean,mustChoose:Boolean,held:()->Unit,choose:(String)->Unit,send:()->Unit) {
    val c=MaterialTheme.colorScheme
    val view=LocalView.current
    var pressed by remember { mutableStateOf(false) }
    var place by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val size by animateFloatAsState(if(picker.open)1.12f else if(pressed).9f else 1f,tween(if(pressed && !picker.open)HOLD_MS.toInt() else 120),label="send")
    fun show() { picker.hover=null;picker.open=true }
    val tap by rememberUpdatedState { if(ready) { picker.open=false;send() } else if(mustChoose) show() }
    val hold by rememberUpdatedState { if(choosable) show() else held() }
    val pick by rememberUpdatedState(choose)
    val lit=ready || picker.open
    Box(Modifier.size(48.dp).onGloballyPositioned { place=it }.pointerInput(Unit) {
        awaitEachGesture {
            val first=awaitFirstDown()
            first.consume()
            pressed=true
            try {
                var ended=false
                val up=withTimeoutOrNull(HOLD_MS) { waitForUpOrCancellation().also { ended=true } }
                if(ended) {
                    if(up!=null) { up.consume();tap() }
                    return@awaitEachGesture
                }
                view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                hold()
                while(true) {
                    val change=awaitPointerEvent().changes.firstOrNull { it.id==first.id } ?: break
                    change.consume()
                    val over=if(picker.open) place?.takeIf { it.isAttached }?.let { picker.at(it.positionOnScreen()+change.position) } else null
                    if(over!=null && over!=picker.hover) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    picker.hover=over
                    if(!change.pressed) {
                        if(over!=null) { picker.open=false;pick(over) }
                        break
                    }
                }
            } finally { pressed=false;picker.hover=null }
        }
    }.semantics {
        role=Role.Button
        contentDescription=label
        stateDescription=audience
        if(!ready && !mustChoose) disabled()
        onClick { tap();true }
        if(choosable) onLongClick(if(pl)"Wybierz odbiorców" else "Choose audience") { show();true }
    },contentAlignment=Alignment.Center) {
        Box(Modifier.scale(size).size(38.dp).background(if(lit)c.primary else c.surfaceContainerHighest,CircleShape),contentAlignment=Alignment.Center) {
            Glyph(if(picker.open)"people" else symbol,20,if(lit)c.onPrimary else c.onSurfaceVariant,true)
        }
    }
}

// Rises from the button it is placed next to. The entire Hold is last, closest to the thumb.
@Composable
internal fun AudiencePanel(picker:AudiencePicker,choices:List<Audience>,target:String,note:String,pl:Boolean,choose:(String)->Unit) {
    val grow by animateFloatAsState(if(picker.open)1f else 0f,tween(if(picker.open)140 else 90),label="audience")
    BackHandler(picker.open) { picker.open=false }
    if(!picker.open && grow==0f) return
    val c=MaterialTheme.colorScheme
    val tall=minOf(330,LocalConfiguration.current.screenHeightDp/2).dp
    Popup(remember { object:PopupPositionProvider {
        override fun calculatePosition(anchorBounds:IntRect,windowSize:IntSize,layoutDirection:LayoutDirection,popupContentSize:IntSize)=
            IntOffset(anchorBounds.right-popupContentSize.width,(anchorBounds.top-popupContentSize.height).coerceAtLeast(0))
    } },onDismissRequest={picker.open=false},properties=PopupProperties(focusable=false,clippingEnabled=false)) {
        // The outer padding leaves room for the shadow.
        Column(Modifier.graphicsLayer { alpha=grow;scaleX=.7f+.3f*grow;scaleY=scaleX;transformOrigin=TransformOrigin(.9f,1f) }
            .padding(start=16.dp,top=16.dp,end=2.dp,bottom=10.dp).width(256.dp)
            .shadow(10.dp,RoundedCornerShape(28.dp)).background(if(c.dark)c.surfaceContainerHighest else c.surface)
            .then(if(c.dark)Modifier else Modifier.border(1.dp,c.outlineVariant,RoundedCornerShape(28.dp))).padding(7.dp)) {
            Text(if(pl)"Kto zobaczy wiadomość" else "Who sees this message",Modifier.padding(start=12.dp,top=6.dp,bottom=4.dp),
                fontSize=12.sp,lineHeight=16.sp,fontWeight=FontWeight.SemiBold,color=c.onSurfaceVariant)
            Column(Modifier.heightIn(max=tall).verticalScroll(rememberScrollState(Int.MAX_VALUE)).selectableGroup()) {
                for(choice in choices) {
                    val chosen=choice.id==target
                    val over=picker.hover==choice.id
                    val ink=if(over)c.onPrimary else c.onSurface
                    DisposableEffect(choice.id) { onDispose { picker.rows.remove(choice.id) } }
                    Row(Modifier.fillMaxWidth().onGloballyPositioned { picker.rows[choice.id]=it }.clip(RoundedCornerShape(22.dp))
                        .background(if(over)c.primary else if(chosen)c.outlineVariant else Color.Transparent)
                        .clickable { picker.open=false;choose(choice.id) }
                        .semantics(mergeDescendants=true) { role=Role.RadioButton;selected=chosen }
                        .heightIn(min=52.dp).padding(horizontal=12.dp,vertical=6.dp),
                        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                        AudienceMark(choice.color,if(over)c.onPrimary else c.quiet,if(over)c.onPrimary else Color.Transparent)
                        Column(Modifier.weight(1f)) {
                            Text(choice.name,fontSize=15.sp,lineHeight=20.sp,fontWeight=FontWeight.SemiBold,color=ink,
                                maxLines=1,overflow=TextOverflow.Ellipsis)
                            Text(choice.people,fontSize=12.sp,lineHeight=16.sp,color=if(over)c.onPrimary else c.onSurfaceVariant,
                                maxLines=1,overflow=TextOverflow.Ellipsis)
                        }
                        if(chosen) { if(over)Glyph("check",18,c.onPrimary,true) else ChosenMark() }
                    }
                }
            }
            if(note.isNotEmpty()) Text(note,Modifier.padding(start=12.dp,top=6.dp,end=12.dp,bottom=8.dp),fontSize=12.sp,lineHeight=16.sp,color=c.onSurfaceVariant)
        }
    }
}

// Stays visible while a message goes to fewer people than the entire Hold.
@Composable
internal fun AudienceTag(name:String,color:Color?,valid:Boolean,fixed:Boolean,pl:Boolean,change:()->Unit,clear:()->Unit) {
    val c=MaterialTheme.colorScheme
    val ink=if(valid)c.onSurface else c.error
    Row(Modifier.padding(start=6.dp,top=6.dp).clip(RoundedCornerShape(18.dp)).background(if(color==null)c.surfaceVariant else color.copy(alpha=.18f)),
        verticalAlignment=Alignment.CenterVertically) {
        Row(Modifier.weight(1f,false).clickable(enabled=!fixed,role=Role.Button,onClickLabel=if(pl)"Zmień odbiorców" else "Change audience",onClick=change)
            .heightIn(min=34.dp).padding(start=10.dp,end=if(fixed)12.dp else 4.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)) {
            if(fixed) Glyph("lock",14,ink) else Box(Modifier.size(9.dp).background(color ?: c.error,CircleShape))
            Text((if(pl)"Tylko: " else "Only: ")+name,fontSize=13.sp,lineHeight=17.sp,fontWeight=FontWeight.SemiBold,color=ink,
                maxLines=1,overflow=TextOverflow.Ellipsis)
        }
        if(!fixed) Box(Modifier.size(40.dp,34.dp).clickable(role=Role.Button,onClick=clear)
            .semantics { contentDescription=if(pl)"Wyślij do całego Holdu" else "Send to the entire Hold" },contentAlignment=Alignment.Center) { Glyph("close",13,ink,true) }
    }
}
