package app.questhold

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*

internal fun guideText(tip:Tip,say:String,pl:Boolean):String {
    val text=if(pl)tip.pl else tip.en
    return if(tip.pl.endsWith(": "))text+say else say.ifEmpty { text }
}

// The same overlay lays out a running guide and a preview captured by the screen tests.
@Composable
internal fun GuideOverlay(run:GuideRun,text:String,pl:Boolean,hole:Rect,insets:WindowInsets,
                          skip:()->Unit,next:()->Unit,modifier:Modifier=Modifier) {
    val c=MaterialTheme.colorScheme
    Box(Modifier.fillMaxSize().then(modifier).drawBehind {
        val line=3.dp.toPx()
        val rim=hole.intersect(size.toRect().deflate(line/2))
        val round=CornerRadius(minOf(rim.height/2,24.dp.toPx()).coerceAtLeast(0f))
        val all=Path().apply { addRect(size.toRect()) }
        val bright=Path().apply { addRoundRect(RoundRect(rim,round)) }
        drawPath(Path.combine(PathOperation.Difference,all,bright),c.surface.copy(alpha=.78f))
        drawRoundRect(c.primary,rim.topLeft,rim.size,round,Stroke(line))
    }) {
        Layout({ GuideCard(run,text,pl,skip,next) }) { parts,limits ->
            val side=12.dp.roundToPx()
            val top=insets.getTop(this)+side
            val bottom=limits.maxHeight-insets.getBottom(this)-side
            val width=minOf(limits.maxWidth-2*side,420.dp.roundToPx())
            val place=cardSpot(top,bottom,hole.top.toInt(),hole.bottom.toInt(),12.dp.roundToPx(),parts[0].maxIntrinsicHeight(width),170.dp.roundToPx())
            val card=parts[0].measure(Constraints.fixed(width,place.height.coerceAtLeast(0)))
            layout(limits.maxWidth,limits.maxHeight) { card.place((hole.center.x.toInt()-width/2).coerceIn(side,limits.maxWidth-side-width),place.top) }
        }
    }
}

@Composable
private fun GuideCard(run:GuideRun,text:String,pl:Boolean,onSkip:()->Unit,onNext:()->Unit) {
    fun t(p:String,e:String)=if(pl)p else e
    val c=MaterialTheme.colorScheme
    val large=largeText()
    val focus=remember { FocusRequester() }
    // A screen reader moves to the new sentence.
    LaunchedEffect(run) { withFrameNanos {};runCatching { focus.requestFocus() } }
    val spoken=(if(run.tips.size>1)t("Krok ${run.at+1} z ${run.tips.size}. ","Step ${run.at+1} of ${run.tips.size}. ") else "")+(if(pl)run.tip.plName else run.tip.enName)+": "+text
    Column(Modifier.clip(cardShape).background(c.floating).border(1.dp,c.outlineVariant,cardShape).padding(start=20.dp,top=18.dp,end=12.dp,bottom=10.dp)
        .semantics { paneTitle=t("Wskazówka","Tip") }) {
        @Composable fun sentence(modifier:Modifier)=Text(text,modifier.focusRequester(focus).focusable().semantics { contentDescription=spoken },
            fontSize=if(large)17.sp else 20.sp,lineHeight=if(large)23.sp else 27.sp,fontWeight=FontWeight.SemiBold)
        val body=Modifier.weight(1f,false).verticalScroll(rememberScrollState()).padding(end=8.dp)
        if(run.tip==Tip.COLORS)Column(body) {
            sentence(Modifier)
            Column(Modifier.padding(top=6.dp)) { RingLegend(::t) }
        } else sentence(body)
        @Composable fun dots(modifier:Modifier)=Row(modifier.clearAndSetSemantics {},horizontalArrangement=Arrangement.spacedBy(7.dp)) {
            if(run.tips.size>1)for(n in run.tips.indices)Box(Modifier.size(if(n==run.at)22.dp else 8.dp,8.dp).background(if(n<=run.at)c.primary else c.outline,CircleShape))
        }
        @Composable fun skip() { if(!run.last)Action(t("Pomiń","Skip"),weight=Weight.PLAIN){onSkip()} }
        @Composable fun next()=Action(if(run.last)t("Gotowe","Done") else t("Dalej","Next")){onNext()}
        if(large) {
            if(run.tips.size>1)dots(Modifier.padding(top=12.dp))
            FlowRow(Modifier.fillMaxWidth().padding(top=8.dp),horizontalArrangement=Arrangement.End) { skip();next() }
        } else Row(Modifier.fillMaxWidth().padding(top=10.dp),verticalAlignment=Alignment.CenterVertically) { dots(Modifier.weight(1f));skip();Spacer(Modifier.width(4.dp));next() }
    }
}
