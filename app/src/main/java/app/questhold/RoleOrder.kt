package app.questhold

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.json.JSONObject

// The order on screen. It runs ahead of the server while a role is dragged or saved.
// A row sits at its place in the order plus a shift, which springs back to zero.
internal class RoleOrder(first:List<String>,private val scope:CoroutineScope) {
    var ids by mutableStateOf(first)
        private set
    var dragged by mutableStateOf<String?>(null)
        private set
    // Stays above the others while it settles.
    var top by mutableStateOf<String?>(null)
        private set
    var saving by mutableStateOf(false)
    val heights=mutableMapOf<String,Int>()
    private val shifts=mutableStateMapOf<String,Float>()
    private val jobs=mutableMapOf<String,Job>()
    private var start=first
    private var reach=0..0
    private var pull=0f

    fun shift(id:String)=shifts[id] ?: 0f
    private fun height(id:String)=(heights[id] ?: 0).toFloat()
    private fun places(list:List<String>):Map<String,Float> {
        var y=0f
        return list.associateWith { id -> y.also { y+=height(id) } }
    }
    private fun settle(id:String,from:Float) {
        jobs.remove(id)?.cancel()
        shifts[id]=from
        jobs[id]=scope.launch { animate(from,0f,animationSpec=spring(dampingRatio=.6f,stiffness=380f)) { value,_ -> shifts[id]=value } }
    }
    // Every row stays where it is on screen, then slides to its new place.
    fun reorder(next:List<String>) {
        if(next==ids) return
        val before=places(ids)
        val after=places(next)
        ids=next
        for(id in next) {
            val by=(before[id] ?: continue)-after.getValue(id)
            if(id==dragged) pull+=by else if(by!=0f) settle(id,shift(id)+by)
        }
    }
    fun lift(id:String,allowed:IntRange):Boolean {
        if(saving || dragged!=null) return false
        jobs.remove(id)?.cancel()
        start=ids
        reach=allowed
        pull=shift(id)
        dragged=id
        top=id
        return true
    }
    // True when the role passed another one.
    fun drag(id:String,by:Float):Boolean {
        if(dragged!=id) return false
        pull+=by
        var moved=false
        while(true) {
            val at=ids.indexOf(id)
            // More than half, so a finger on the border does not switch them back and forth.
            val to=when {
                at>reach.first && pull< -height(ids[at-1])*.6f -> at-1
                at<reach.last && pull>height(ids[at+1])*.6f -> at+1
                else -> break
            }
            reorder(ids.toMutableList().apply { add(to,removeAt(at)) })
            moved=true
        }
        val at=ids.indexOf(id)
        // Past the last allowed place the row only stretches a little.
        val blocked=at<=reach.first && pull<0 || at>=reach.last && pull>0
        shifts[id]=if(blocked)(pull*.2f).coerceIn(-height(id)*.3f,height(id)*.3f) else pull
        return moved
    }
    // The roles it passed, nearest first.
    fun drop(id:String):List<String> {
        if(dragged!=id) return emptyList()
        dragged=null
        settle(id,shift(id))
        val from=start.indexOf(id)
        val to=ids.indexOf(id)
        return if(to<from) start.subList(to,from).reversed() else start.subList(from+1,to+1)
    }
    fun cancel(id:String) {
        if(dragged!=id) return
        dragged=null
        settle(id,shift(id))
        reorder(start)
    }
}

// Hold a role to drag it. The arrows from `row` do the same with one tap and for screen readers.
@Composable
internal fun RoleList(hold:String,roles:List<JSONObject>,access:HoldAccess,enabled:Boolean,open:(String)->Unit,
                      save:suspend (String,List<String>)->Unit,row:@Composable (JSONObject,(()->Unit)?)->Unit) {
    val scope=rememberCoroutineScope()
    val view=LocalView.current
    val server=roles.map { it.value("id") }
    val order=remember(hold) { RoleOrder(server,scope) }
    val known=roles.associateBy { it.value("id") }
    val shown=order.ids.filter { it in known }+server.filter { it !in order.ids }
    // After saving, a refusal or a change by someone else, the rows slide to the order of the server.
    LaunchedEffect(server,order.dragged,order.saving) { if(order.dragged==null && !order.saving) order.reorder(server) }
    val phase=remember { mutableFloatStateOf(0f) }
    val moving=order.dragged!=null
    LaunchedEffect(moving) {
        if(moving) animate(0f,2*PI.toFloat(),animationSpec=infiniteRepeatable(tween(420,easing=LinearEasing))) { value,_ -> phase.floatValue=value }
    }
    fun submit(id:String,passed:List<String>) {
        if(passed.isEmpty()) return
        order.saving=true
        scope.launch { try { save(id,passed) } finally { order.saving=false } }
    }
    val list=shown.map(known::getValue)
    val colors=MaterialTheme.colorScheme
    Layout(content={
        // A fixed sequence keeps the gesture alive while the places change.
        server.sorted().forEach { id -> key(id) {
            val at=shown.indexOf(id)
            val reach=if(enabled)access.reach(list,at) else at..at
            val movable=reach.first<reach.last
            val held=order.dragged==id
            val lift by animateFloatAsState(if(held)1f else 0f,spring(dampingRatio=.55f,stiffness=500f),label="lift")
            val wiggle by animateFloatAsState(if(held).7f else if(moving && movable).3f else 0f,label="wiggle")
            val begin by rememberUpdatedState({ if(order.lift(id,reach)) view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS) })
            val finish by rememberUpdatedState({ submit(id,order.drop(id)) })
            DisposableEffect(id) { onDispose { order.cancel(id) } }
            val raised=lift.coerceIn(0f,1f)
            Column(Modifier.layoutId(id).graphicsLayer { translationY=order.shift(id) }
                .clickable(role=Role.Button) { open(id) }
                // Inside clickable, so letting go after a hold does not open the role.
                .then(if(!movable)Modifier else Modifier.pointerInput(id,order) {
                    detectDragGesturesAfterLongPress(onDragStart={ begin() },onDragEnd={ finish() },onDragCancel={ order.cancel(id) }) { change,by ->
                        change.consume()
                        if(order.drag(id,by.y)) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    }
                })
                .graphicsLayer {
                    rotationZ=sin(phase.floatValue+at*1.7f)*wiggle
                    scaleX=1f+.02f*lift
                    scaleY=1f+.02f*lift
                    shadowElevation=8.dp.toPx()*raised
                    shape=RoundedCornerShape(12.dp)
                }
                .background(if(raised>0f)lerp(colors.surface,colors.surfaceVariant,raised) else Color.Transparent,RoundedCornerShape(12.dp))) {
                HorizontalDivider(Modifier.padding(start=52.dp),color=colors.outlineVariant.copy(alpha=1f-raised))
                row(known.getValue(id),if(at<=reach.first)null else ({
                    if(!order.saving && order.dragged==null) {
                        val above=order.ids[at-1]
                        order.reorder(order.ids.toMutableList().apply { add(at-1,removeAt(at)) })
                        submit(id,listOf(above))
                    }
                }))
            }
        } }
    },modifier=Modifier.fillMaxWidth()) { measurables,constraints ->
        val rows=measurables.associate { (it.layoutId as String) to it.measure(constraints.copy(minHeight=0)) }
        rows.forEach { (id,item) -> order.heights[id]=item.height }
        layout(constraints.maxWidth,rows.values.sumOf { it.height }) {
            var y=0
            shown.forEach { id -> rows[id]?.let { it.placeRelative(0,y,if(id==order.top)1f else 0f);y+=it.height } }
        }
    }
}
