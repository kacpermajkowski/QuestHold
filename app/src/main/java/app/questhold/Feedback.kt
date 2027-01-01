package app.questhold

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.view.PixelCopy
import android.view.View
import android.view.WindowManager
import android.view.inspector.WindowInspector
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.math.*

// Reporting bugs and ideas. When this is off, nobody sees the tile or the offer, and no screenshot is listened for.
internal const val FEEDBACK=true

internal enum class ReportPlace(val symbol:String,private val pl:String,private val en:String) {
    BOARD("task","Tablica","Board"),
    CHAT("chat","Czat","Chat"),
    HOUSE("people","Dom","House"),
    OTHER("more","Inne","Other");
    fun label(polish:Boolean)=if(polish)pl else en
}
// The picture already has the circle on it.
internal class Report(val id:String,val idea:Boolean,val place:ReportPlace,val text:String,val picture:Bitmap?)

// Everything that is sent. The server adds the time and the ID of the account. The page "What is shared" says the same, so change both together.
internal fun reportBody(report:Report,name:String,language:String,logs:String)=JSONObject()
    .put("id",report.id).put("kind",if(report.idea)"idea" else "bug").put("place",report.place.name.lowercase()).put("text",report.text)
    .put("name",name).put("phone",Build.MANUFACTURER+" "+Build.MODEL).put("android",Build.VERSION.RELEASE)
    .put("app","${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})").put("language",language).put("logs",logs)
    .apply { report.picture?.let { put("picture",it.forReport().b64()) } }
internal const val REPORT_TEXT=4000
// The limit of the bucket. Drawing the picture again also leaves out where and when a photo was taken.
internal const val REPORT_PICTURE=1_572_864
internal fun Bitmap.forReport():ByteArray {
    var side=2400
    while(true) {
        val part=(side/maxOf(width,height).toFloat()).coerceAtMost(1f)
        val small=if(part<1f)Bitmap.createScaledBitmap(this,(width*part).roundToInt().coerceAtLeast(1),(height*part).roundToInt().coerceAtLeast(1),true) else this
        for(quality in listOf(85,65)) {
            val bytes=ByteArrayOutputStream().also { small.compress(Bitmap.CompressFormat.JPEG,quality,it) }.toByteArray()
            if(bytes.size<=REPORT_PICTURE)return bytes
        }
        side=side*2/3
    }
}

internal enum class ReportPage { OFFER, TURNED_OFF, CIRCLE, FORM, THANKS }
internal enum class ReportProblem { SEND, LIMIT, PICTURE }

// A report being written. It stays until it is sent, also when the form is closed.
internal class Feedback(app:android.app.Application) {
    private val prefs=app.getSharedPreferences("ui",0)
    var page by mutableStateOf<ReportPage?>(null)
        private set
    // The page on what is shared, over the form or the picture.
    var sharing by mutableStateOf(false)
    var idea by mutableStateOf(false)
    var place by mutableStateOf(ReportPlace.OTHER)
    var text by mutableStateOf("")
    var picture by mutableStateOf<Bitmap?>(null)
        private set
    // The line drawn on the picture, in parts of its width and height.
    val circle=mutableStateListOf<Offset>()
    var problem by mutableStateOf<ReportProblem?>(null)
    var sending by mutableStateOf(false)
        private set
    private var fromForm=false
    // Stays until the report is sent, so one that arrived without an answer is replaced and not doubled.
    private var id=UUID.randomUUID().toString()
    private var offered by mutableStateOf(prefs.getBoolean("offerReport",true))
    var offers:Boolean
        get()=offered
        set(value) { offered=value;prefs.edit().putBoolean("offerReport",value).apply() }
    val ready get()=!sending && (text.isNotBlank() || picture!=null)

    fun open(where:ReportPlace) { place=where;problem=null;page=ReportPage.FORM }
    fun offer(shot:Bitmap,where:ReportPlace) {
        if(sending)return
        attach(shot)
        place=where;problem=null;page=ReportPage.OFFER
    }
    fun accept(asIdea:Boolean) { idea=asIdea;fromForm=false;page=ReportPage.CIRCLE }
    fun turnOff() { offers=false;page=ReportPage.TURNED_OFF }
    fun undoTurnOff() { offers=true;page=ReportPage.OFFER }
    fun mark() { fromForm=true;problem=null;page=ReportPage.CIRCLE }
    fun attach(shot:Bitmap?) { picture=shot;circle.clear();problem=null }
    fun removePicture() { attach(null);page=ReportPage.FORM }
    fun close() {
        if(page==ReportPage.CIRCLE && fromForm) { page=ReportPage.FORM;return }
        page=null;sharing=false;problem=null
        if(!sending && text.isBlank()) { attach(null);idea=false }
    }
    // "deliver" returns once the report has arrived. Any exception keeps the form.
    suspend fun send(deliver:suspend (Report)->Unit) {
        if(!ready)return
        sending=true;problem=null
        try {
            deliver(Report(id,idea,place,text.trim(),picture?.circled(circle.toList())))
            text="";attach(null);idea=false;fromForm=false;id=UUID.randomUUID().toString()
            close()
            page=ReportPage.THANKS
        } catch(e:CancellationException) { throw e }
        catch(e:Exception) {
            Diagnostics.failure(Trace.REPORT,e)
            problem=if(e.reason=="report limit")ReportProblem.LIMIT else ReportProblem.SEND
            // Closed while sending, so it comes back to say that it failed.
            if(page==null)page=ReportPage.FORM
        }
        finally { sending=false }
    }
}

private fun AccountModel.reportPlace()=when {
    panel || active.isEmpty() -> ReportPlace.OTHER
    detail=="board" -> ReportPlace.BOARD
    detail=="chat" -> ReportPlace.CHAT
    else -> ReportPlace.HOUSE
}

private val circleColor=Color(0xFFFF9472)
// A smooth line through the points of the finger.
private fun List<Offset>.line(width:Float,height:Float)=Path().also { path ->
    forEachIndexed { i,point ->
        val (x,y)=Offset(point.x*width,point.y*height)
        if(i==0)path.moveTo(x,y)
        else this[i-1].let { path.quadraticTo(it.x*width,it.y*height,(it.x*width+x)/2,(it.y*height+y)/2) }
    }
}
private fun lineStroke(width:Float)=Stroke(width*.018f,cap=StrokeCap.Round,join=StrokeJoin.Round)
private fun Bitmap.circled(points:List<Offset>):Bitmap {
    if(points.isEmpty())return this
    val copy=copy(Bitmap.Config.ARGB_8888,true)
    val stroke=lineStroke(width.toFloat())
    Canvas(copy.asImageBitmap()).drawPath(points.line(width.toFloat(),height.toFloat()),Paint().apply {
        color=circleColor;style=PaintingStyle.Stroke;strokeWidth=stroke.width;strokeCap=stroke.cap;strokeJoin=stroke.join
    })
    return copy
}

// The system only tells that a screenshot was taken, so this draws the same screen again. An opened quest or a dialog is a window of its own.
@RequiresApi(34)
internal suspend fun Activity.pictureOfScreen():Bitmap? {
    val base=window.decorView
    if(base.width==0 || base.height==0)return null
    val result=Bitmap.createBitmap(base.width,base.height,Bitmap.Config.ARGB_8888)
    val canvas=android.graphics.Canvas(result)
    val origin=IntArray(2).also(base::getLocationOnScreen)
    for(view in WindowInspector.getGlobalWindowViews().filter { it.isShown && it.width>0 && it.height>0 }) {
        val piece=view.copyWindow() ?: if(view===base)return null else continue
        val params=view.layoutParams as? WindowManager.LayoutParams
        if(view!==base && params!=null && params.flags and WindowManager.LayoutParams.FLAG_DIM_BEHIND!=0)
            canvas.drawColor(android.graphics.Color.argb((params.dimAmount*255).roundToInt(),0,0,0))
        val place=IntArray(2).also(view::getLocationOnScreen)
        canvas.drawBitmap(piece,(place[0]-origin[0]).toFloat(),(place[1]-origin[1]).toFloat(),null)
    }
    return result
}
@RequiresApi(34)
private suspend fun View.copyWindow():Bitmap?=suspendCancellableCoroutine { next ->
    try {
        val target=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888)
        PixelCopy.request(PixelCopy.Request.Builder.ofWindow(this).setSourceRect(android.graphics.Rect(0,0,width,height)).setDestinationBitmap(target).build(),context.mainExecutor) {
            next.resume(target.takeIf { _ -> it.status==PixelCopy.SUCCESS })
        }
    } catch(_:IllegalArgumentException) { next.resume(null) }
}

@Composable
internal fun FeedbackTile(pl:Boolean,modifier:Modifier=Modifier,click:()->Unit) {
    val c=MaterialTheme.colorScheme
    Row(modifier.fillMaxWidth().clip(menuShape).background(c.surfaceContainerHighest).clickable(role=Role.Button,onClick=click).padding(14.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        Glyph("chat",26,c.quiet,true)
        Column(Modifier.weight(1f)) {
            RowName(if(pl)"Pomóż ulepszyć Ganek" else "Help improve Ganek")
            Detail(if(pl)"Zgłoś błąd lub zaproponuj pomysł" else "Report a bug or suggest an idea")
        }
        Glyph("right",18,c.quiet,true)
    }
}
internal fun AccountModel.openFeedback() { closePanel();feedback.open(reportPlace()) }

// Everything but the tile: it listens for screenshots and shows the open page.
@Composable
internal fun FeedbackLayer(vm:AccountModel,profile:Snapshot,pl:Boolean,tabs:Boolean) {
    fun t(p:String,e:String)=if(pl)p else e
    val f=vm.feedback
    val activity=LocalActivity.current
    val scope=rememberCoroutineScope()
    if(Build.VERSION.SDK_INT>=34 && activity!=null && f.offers)LifecycleStartEffect(activity) {
        val heard=Activity.ScreenCaptureCallback {
            if(f.page==null)scope.launch {
                val place=vm.reportPlace()
                val shot=activity.pictureOfScreen()
                if(shot!=null && f.page==null)f.offer(shot,place)
            }
        }
        activity.registerScreenCaptureCallback(activity.mainExecutor,heard)
        onStopOrDispose { activity.unregisterScreenCaptureCallback(heard) }
    }
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if(uri!=null && activity!=null)scope.launch {
            val shot=withContext(Dispatchers.IO) { runCatching { activity.reportPicture(uri) }.getOrNull() }
            if(shot!=null)f.attach(shot) else f.problem=ReportProblem.PICTURE
        }
    }
    fun send() { vm.viewModelScope.launch { f.send(vm::sendReport) } }
    when(f.page) {
        ReportPage.OFFER -> Card(tabs,t("Zamknij","Close"),true,f::close) { Offer(f,pl) }
        ReportPage.TURNED_OFF -> Card(tabs,t("Zamknij","Close"),false,f::close) { TurnedOff(vm,profile,pl) }
        ReportPage.THANKS -> Card(tabs,t("Zamknij","Close"),true,f::close) { Thanks(f,pl) }
        ReportPage.CIRCLE -> CirclePage(f,pl,::send)
        ReportPage.FORM -> if(!f.sharing)FormSheet(f,pl,{picker.launch("image/*")},::send)
        null -> {}
    }
    if(f.page!=null && f.sharing)SharedSheet(pl) { f.sharing=false }
}
private fun Activity.reportPicture(uri:Uri)=ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver,uri)) { decoder,info,_ ->
    decoder.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
    decoder.setTargetSampleSize((maxOf(info.size.width,info.size.height)/1600).coerceAtLeast(1))
}

// A card at the bottom, above anything that was open during the screenshot. The screen behind it stays bright.
@Composable
private fun Card(tabs:Boolean,label:String,outside:Boolean,close:()->Unit,content:@Composable ColumnScope.()->Unit) {
    val c=MaterialTheme.colorScheme
    Dialog(close,DialogProperties(usePlatformDefaultWidth=false,decorFitsSystemWindows=false)) {
        val window=(LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect { window?.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND) }
        Box(Modifier.fillMaxSize().then(if(outside)Modifier.clickable(null,null,onClickLabel=label,onClick=close) else Modifier)
            .windowInsetsPadding(WindowInsets.safeDrawing).padding(12.dp).padding(bottom=if(tabs)56.dp else 0.dp),contentAlignment=Alignment.BottomCenter) {
            Column(Modifier.widthIn(max=560.dp).fillMaxWidth().clip(cardShape).background(c.floating).border(1.dp,c.outlineVariant,cardShape)
                .pointerInput(Unit){}.padding(12.dp),content=content)
        }
    }
}

@Composable
private fun Thanks(f:Feedback,pl:Boolean) {
    val c=MaterialTheme.colorScheme
    LaunchedEffect(Unit) { delay(4000);if(f.page==ReportPage.THANKS)f.close() }
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants=true) { liveRegion=LiveRegionMode.Polite },verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        Disc(42,c.primaryContainer){Glyph("check",20,c.primary,true)}
        Column(Modifier.weight(1f)) {
            RowName(if(pl)"Dziękujemy!" else "Thank you!")
            Detail(if(pl)"Zgłoszenie zostało wysłane." else "Your report was sent.")
        }
    }
}

@Composable
private fun Offer(f:Feedback,pl:Boolean) {
    fun t(p:String,e:String)=if(pl)p else e
    val c=MaterialTheme.colorScheme
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        f.picture?.let { Image(it.asImageBitmap(),null,Modifier.size(58.dp,92.dp).clip(RoundedCornerShape(14.dp)),contentScale=ContentScale.Crop,alignment=Alignment.TopCenter) }
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                RowName(t("Wysłać ten ekran?","Send this screen?"),Modifier.weight(1f).semantics { heading() })
                RoundIcon("close",t("Zamknij","Close"),15,fill=Color.Transparent,click=f::close)
            }
            FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                Action(t("Błąd","Bug"),"bug"){f.accept(false)}
                Action(t("Pomysł","Idea"),"bulb",weight=Weight.TONE){f.accept(true)}
            }
        }
    }
    HorizontalDivider(Modifier.padding(top=10.dp),color=c.outlineVariant)
    Action(t("Nie proponuj więcej","Don’t offer this again"),weight=Weight.PLAIN,modifier=Modifier.fillMaxWidth(),click=f::turnOff)
}

// Shows the way back with two example screens that have the person’s own name, picture and language.
@Composable
private fun TurnedOff(vm:AccountModel,profile:Snapshot,pl:Boolean) {
    fun t(p:String,e:String)=if(pl)p else e
    val c=MaterialTheme.colorScheme
    val f=vm.feedback
    Column(Modifier.padding(4.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
      // With large text only this part scrolls, so the answers are always there.
      Column(Modifier.weight(1f,false).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        RowName(t("Ganek nie będzie już tego proponować","Ganek won’t offer this again"),Modifier.semantics { heading() })
        Detail(t("Nadal możesz coś zgłosić lub włączyć to ponownie:","You can still report, or turn this back on:"))
        val first=@Composable { modifier:Modifier ->
            Example("1",t("Dotknij swojego zdjęcia","Tap your picture"),240,14,modifier,{ Offset(-.95f,1.05f) }) { spot -> ExampleBoard(vm,profile,pl,spot) }
        }
        val second=@Composable { modifier:Modifier ->
            Example("2",t("Dotknij „Pomóż ulepszyć Ganek”","Tap Help improve Ganek"),360,30,modifier,{ Offset(.75f,-1.25f) }) { spot -> ExampleProfile(vm,profile,pl,spot) }
        }
        if(largeText()) { first(Modifier.fillMaxWidth());second(Modifier.fillMaxWidth()) }
        else Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
            first(Modifier.weight(1f))
            Box(Modifier.height(EXAMPLE),contentAlignment=Alignment.Center){Glyph("right",18,c.quiet,true)}
            second(Modifier.weight(1f))
        }
      }
        FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp,Alignment.End)) {
            Action(t("Cofnij","Undo"),weight=Weight.PLAIN,click=f::undoTurnOff)
            Action(t("Rozumiem","Got it"),click=f::close)
        }
    }
}
private val EXAMPLE=190.dp
private const val SCREEN=360
// Draws a real part of the app smaller, "part" of its 360 dp wide, darkens all but the place to tap and points an arrow at it.
// "from" says where the arrow starts, in the width of the picture from the place it points at.
@Composable
private fun Example(number:String,text:String,part:Int,radius:Int,modifier:Modifier,from:()->Offset,screen:@Composable (Modifier)->Unit) {
    val c=MaterialTheme.colorScheme
    val shape=RoundedCornerShape(16.dp)
    Column(modifier,verticalArrangement=Arrangement.spacedBy(8.dp)) {
        BoxWithConstraints(Modifier.widthIn(max=220.dp).fillMaxWidth().height(EXAMPLE).clip(shape).background(c.surface).border(1.dp,c.outline,shape).clearAndSetSemantics {}) {
            val density=LocalDensity.current
            val zoom=maxWidth.value/part
            val small=remember(density,zoom) { Density(density.density*zoom,1f) }
            val root=remember { arrayOfNulls<LayoutCoordinates>(1) }
            var spot by remember { mutableStateOf<Rect?>(null) }
            // Lower places move up until they are in the picture.
            fun up(height:Int)=((spot?.bottom ?: 0f)+with(small){10.dp.toPx()}-height).coerceAtLeast(0f).roundToInt()
            CompositionLocalProvider(LocalDensity provides small) {
                Box(Modifier.layout { content,limits ->
                    val whole=content.measure(Constraints.fixedWidth(with(small){SCREEN.dp.roundToPx()}))
                    layout(limits.maxWidth,limits.maxHeight){whole.place(limits.maxWidth-whole.width,-up(limits.maxHeight))}
                }.onGloballyPositioned { root[0]=it }) {
                    screen(Modifier.onGloballyPositioned { place -> root[0]?.takeIf { it.isAttached }?.let { spot=it.localBoundingBoxOf(place,false) } })
                }
            }
            // It also takes the taps, so nothing in the picture reacts.
            Canvas(Modifier.fillMaxSize().pointerInput(Unit){}) {
                val found=spot ?: return@Canvas
                val edge=with(small){4.dp.toPx()}
                val hole=found.translate(size.width-with(small){SCREEN.dp.toPx()},-up(size.height.roundToInt()).toFloat()).inflate(edge)
                val ring=Path().apply { addRoundRect(RoundRect(hole,CornerRadius(with(small){radius.dp.toPx()}))) }
                clipPath(ring,ClipOp.Difference) { drawRect(Color.Black.copy(alpha=.5f)) }
                drawPath(ring,c.primary,style=Stroke(2.5.dp.toPx()))
                val way=from()
                val gap=6.dp.toPx()
                val end=if(way.y>0)Offset(hole.center.x,hole.bottom+gap) else Offset(hole.center.x+size.width*.1f,hole.top-gap)
                val unit=size.width*.5f
                val start=Offset(end.x+way.x*unit,end.y+way.y*unit).let { Offset(it.x.coerceIn(gap*2,size.width-gap*2),it.y.coerceIn(gap*2,size.height-gap*2)) }
                val bend=Offset(end.x+(start.x-end.x)*.1f,start.y+(end.y-start.y)*.15f)
                val stroke=Stroke(3.5.dp.toPx(),cap=StrokeCap.Round,join=StrokeJoin.Round)
                val turn=atan2(end.y-bend.y,end.x-bend.x)
                val head=10.dp.toPx()
                drawPath(Path().apply {
                    moveTo(start.x,start.y);quadraticTo(bend.x,bend.y,end.x,end.y)
                    moveTo(end.x-head*cos(turn-.6f),end.y-head*sin(turn-.6f));lineTo(end.x,end.y)
                    lineTo(end.x-head*cos(turn+.6f),end.y-head*sin(turn+.6f))
                },c.primary,style=stroke)
            }
        }
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            // In the middle of the first line.
            Disc(22,c.primary,Modifier.padding(top=with(LocalDensity.current){((19.sp.toDp()-22.dp)/2).coerceAtLeast(0.dp)})){Text(number,color=c.onPrimary,fontSize=fixedText(13f),lineHeight=fixedText(18f),fontWeight=FontWeight.Bold)}
            Detail(text,Modifier.weight(1f),c.onSurface,true)
        }
    }
}
// The top of the app as this person sees it.
@Composable
private fun ExampleTop(vm:AccountModel,profile:Snapshot,open:Boolean,spot:Modifier) {
    val c=MaterialTheme.colorScheme
    val house=vm.exampleHouse()
    Row(Modifier.fillMaxWidth().height(50.dp).padding(start=14.dp,end=6.dp),verticalAlignment=Alignment.CenterVertically) {
        if(house!=null)HoldIcon(house.value("icon")) else Image(androidx.compose.ui.res.painterResource(R.drawable.mark),null,Modifier.size(30.dp))
        Text(house?.value("title") ?: "Ganek",Modifier.weight(1f,false).padding(horizontal=8.dp),maxLines=1,
            overflow=TextOverflow.Ellipsis,fontWeight=FontWeight.Bold)
        Glyph("down",16)
        Spacer(Modifier.weight(.01f))
        if(house?.keptBy(vm.groups.value("me"))==true)RoundIcon("shield",""){}
        RoundIcon("search",""){}
        Box(Modifier.size(48.dp),contentAlignment=Alignment.Center) {
            if(open)Disc(36,c.primaryContainer){Glyph("close",17,c.quiet,true)}
            else Box(spot){Avatar(profile.name,profile.avatar,36,personColor(vm.groups.value("me")))}
        }
    }
}
private fun AccountModel.exampleHouse()=houses.run { find { it.value("id")==active } ?: firstOrNull() }
@Composable
private fun ExampleBoard(vm:AccountModel,profile:Snapshot,pl:Boolean,spot:Modifier) {
    val c=MaterialTheme.colorScheme
    val me=vm.groups.value("me")
    val scene=remember(vm.groups,pl) {
        BoardScene(pl,me,false,vm.exampleHouse()?.let { EntryAudience(it).people } ?: mapOf(me to profile.name),emptyMap(),Instant.now(),ZoneId.systemDefault(),emptyMap())
    }
    Column(Modifier.fillMaxWidth()) {
        ExampleTop(vm,profile,false,spot)
        PeopleBar(scene,emptyList(),me,true,null,null,rememberScrollState(),remember { DropTargets() }) {}
        BoardTabs(scene,BoardTab.QUESTS) {}
        Text(scene.t("Dziś","Today"),Modifier.padding(start=20.dp,top=16.dp),fontSize=26.sp,fontWeight=FontWeight.Bold)
        for(name in listOf(scene.t("Podlać kwiaty","Water the plants"),scene.t("Zrobić zakupy","Do the shopping")))
            Row(Modifier.fillMaxWidth().padding(start=18.dp,end=16.dp,top=14.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(16.dp)) {
                Box(Modifier.size(32.dp).border(2.5.dp,c.outline,CircleShape))
                RowName(name,Modifier.weight(1f))
                Avatar(profile.name,profile.avatar,38,personColor(me))
            }
    }
}
@Composable
private fun ExampleProfile(vm:AccountModel,profile:Snapshot,pl:Boolean,spot:Modifier) {
    val c=MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        ExampleTop(vm,profile,true,Modifier)
        Column(Modifier.fillMaxWidth().background(c.surfaceContainerHigh,RoundedCornerShape(bottomStart=30.dp,bottomEnd=30.dp)).padding(horizontal=10.dp).padding(top=8.dp),
            horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(8.dp)) {
            ProfileTiles(vm,profile,pl,spot)
            Box(Modifier.height(48.dp),contentAlignment=Alignment.Center){Glyph("up",22,c.onSurfaceVariant,true)}
        }
    }
}

@Composable
private fun circleHint(idea:Boolean,pl:Boolean)=if(idea) { if(pl)"Zakreśl, czego dotyczy" else "Circle what it’s about" } else if(pl)"Zakreśl, co jest nie tak" else "Circle what’s wrong"
private fun reportHint(idea:Boolean,pl:Boolean)=if(idea) { if(pl)"Jaki masz pomysł?" else "What is your idea?" } else if(pl)"Co poszło nie tak?" else "What went wrong?"
@Composable
private fun Problem(f:Feedback,pl:Boolean) {
    val text=when(f.problem) {
        ReportProblem.SEND -> if(pl)"Nie wysłano. Twój opis nadal tu jest." else "Not sent. What you wrote is still here."
        ReportProblem.LIMIT -> if(pl)"Można wysłać 10 zgłoszeń dziennie. Twój opis nadal tu jest, spróbuj jutro." else "You can send 10 reports a day. What you wrote is still here, try tomorrow."
        ReportProblem.PICTURE -> if(pl)"Nie udało się otworzyć zdjęcia." else "Couldn’t open this picture."
        null -> return
    }
    Detail(text,Modifier.padding(horizontal=4.dp).semantics { liveRegion=LiveRegionMode.Polite },MaterialTheme.colorScheme.error)
}
@Composable
private fun SharedRow(pl:Boolean,click:()->Unit) {
    val c=MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clip(rowShape).clickable(role=Role.Button,onClick=click).heightIn(min=48.dp).padding(horizontal=8.dp,vertical=6.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        Glyph("info",20,c.quiet,true)
        Column(Modifier.weight(1f)) {
            Detail(if(pl)"Wysyła też logi i dane telefonu" else "Also sends app logs and phone details",color=c.onSurface)
            Note(if(pl)"Zobacz, co udostępniasz" else "See what is shared")
        }
        Glyph("right",16,c.onSurfaceVariant,true)
    }
}
// The picture with the line drawn on it.
@Composable
private fun Marked(f:Feedback,picture:Bitmap,modifier:Modifier) {
    val image=remember(picture) { picture.asImageBitmap() }
    Box(modifier) {
        Image(image,null,Modifier.fillMaxSize(),contentScale=ContentScale.FillBounds)
        Canvas(Modifier.fillMaxSize()) { if(f.circle.isNotEmpty())drawPath(f.circle.line(size.width,size.height),circleColor,style=lineStroke(size.width)) }
    }
}

@Composable
private fun CirclePage(f:Feedback,pl:Boolean,send:()->Unit) {
    fun t(p:String,e:String)=if(pl)p else e
    val c=MaterialTheme.colorScheme
    val picture=f.picture ?: return
    Dialog(f::close,DialogProperties(usePlatformDefaultWidth=false,decorFitsSystemWindows=false)) {
        BoxWithConstraints(Modifier.fillMaxSize().background(c.surface).windowInsetsPadding(WindowInsets.safeDrawing)) {
            val most=maxHeight*(if(largeText()).4f else .6f)
            Column(Modifier.align(Alignment.TopCenter).widthIn(max=560.dp).fillMaxSize().padding(horizontal=12.dp).padding(bottom=12.dp),
                horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    RoundIcon("close",t("Zamknij","Close"),17,click=f::close)
                    // Very large text would take the room of the picture.
                    val size=19*LocalDensity.current.fontScale.coerceAtMost(1.3f)
                    Text(circleHint(f.idea,pl),Modifier.weight(1f).semantics { heading() },fontSize=fixedText(size),lineHeight=fixedText(size*1.3f),fontWeight=FontWeight.Bold)
                    RoundIcon("bin",t("Usuń zdjęcie","Remove picture"),18,click=f::removePicture)
                }
                Box(Modifier.weight(1f).fillMaxWidth(),contentAlignment=Alignment.Center) {
                    // A new line takes the place of the last one.
                    Marked(f,picture,Modifier.aspectRatio(picture.width/picture.height.toFloat(),true).clip(RoundedCornerShape(24.dp))
                        .semantics { contentDescription=t("Zdjęcie ekranu","Picture of the screen") }.pointerInput(picture) {
                            fun part(at:Offset)=Offset((at.x/size.width).coerceIn(0f,1f),(at.y/size.height).coerceIn(0f,1f))
                            detectDragGestures(onDragStart={ f.circle.clear();f.circle.add(part(it)) }) { change,_ -> change.consume();f.circle.add(part(change.position)) }
                        })
                }
                // Large text and the keyboard leave little room, so this part scrolls and the picture stays.
                Column(Modifier.fillMaxWidth().heightIn(max=most).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    HoldField(f.text,{f.text=it.limitText(REPORT_TEXT)},Modifier.fillMaxWidth(),maxLines=4){Text(reportHint(f.idea,pl))}
                    SharedRow(pl){f.sharing=true}
                    Problem(f,pl)
                    WideButton(t("Wyślij","Send"),f.ready,click=send)
                }
            }
        }
    }
}

@Composable
private fun FormSheet(f:Feedback,pl:Boolean,pick:()->Unit,send:()->Unit) {
    fun t(p:String,e:String)=if(pl)p else e
    val c=MaterialTheme.colorScheme
    Sheet(f::close) {
        Title(t("Pomóż ulepszyć Ganek","Help improve Ganek"),Modifier.padding(horizontal=4.dp).semantics { heading() })
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).selectableGroup(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            for((symbol,label,idea) in listOf(Triple("bug",t("Błąd","Bug"),false),Triple("bulb",t("Pomysł","Idea"),true))) {
                val on=f.idea==idea
                Column(Modifier.weight(1f).fillMaxHeight().heightIn(min=84.dp).clip(menuShape).selectable(on,role=Role.RadioButton){f.idea=idea}
                    .ringed(on,if(on)c.primaryContainer else c.raised,26.dp).padding(vertical=if(on)4.dp else 4.dp+RING+GAP),
                    horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(4.dp,Alignment.CenterVertically)) {
                    Glyph(symbol,26,if(on)c.primary else c.quiet,true)
                    RowName(label)
                }
            }
        }
        val stacked=largeText()
        ChoiceTrack(stacked) { part ->
            for(place in ReportPlace.values()) {
                val on=f.place==place
                val tap=part.clip(boxShape).selectable(on,role=Role.RadioButton){f.place=place}.ringed(on,if(on)c.primaryContainer else Color.Transparent,22.dp)
                    .padding(vertical=if(on)4.dp else 4.dp+RING+GAP)
                val ink=if(on)c.primary else c.quiet
                if(stacked)Row(tap.padding(horizontal=if(on)12.dp else 12.dp+RING+GAP),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    Glyph(place.symbol,24,ink,true);Note(place.label(pl),color=c.onSurface,strong=on)
                } else Column(tap,horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(2.dp)) {
                    Glyph(place.symbol,21,ink,true);Note(place.label(pl),color=c.onSurface,strong=on,lines=1)
                }
            }
        }
        HoldField(f.text,{f.text=it.limitText(REPORT_TEXT)},Modifier.fillMaxWidth(),minLines=2,maxLines=6){Text(reportHint(f.idea,pl))}
        val picture=f.picture
        if(picture==null)Row(Modifier.fillMaxWidth().clip(boxShape).clickable(role=Role.Button,onClick=pick).dashed(c.outline,22.dp).heightIn(min=56.dp).padding(horizontal=16.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            Glyph("photo",22,c.quiet,true);RowName(t("Dodaj zdjęcie","Add a picture"))
        } else Row(Modifier.fillMaxWidth().clip(boxShape).background(c.raised).clickable(role=Role.Button,onClick=f::mark).padding(8.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(52.dp,68.dp),contentAlignment=Alignment.Center) {
                Marked(f,picture,Modifier.aspectRatio(picture.width/picture.height.toFloat(),picture.height>picture.width).clip(RoundedCornerShape(8.dp)))
            }
            RowName(circleHint(f.idea,pl),Modifier.weight(1f))
            RoundIcon("close",t("Usuń zdjęcie","Remove picture"),16,fill=Color.Transparent,click=f::removePicture)
        }
        SharedRow(pl){f.sharing=true}
        Problem(f,pl)
        WideButton(t("Wyślij","Send"),f.ready,click=send)
        // Older phones cannot tell the app about a screenshot.
        if(Build.VERSION.SDK_INT>=34) {
            HorizontalDivider(color=c.outlineVariant)
            Toggle(t("Proponuj po zrzucie ekranu","Offer after a screenshot"),f.offers,modifier=Modifier.padding(horizontal=4.dp)){f.offers=it}
        }
    }
}

// Says what "reportBody" sends, so change both together.
@Composable
private fun SharedSheet(pl:Boolean,close:()->Unit) {
    fun t(p:String,e:String)=if(pl)p else e
    val c=MaterialTheme.colorScheme
    @Composable fun part(symbol:String,title:String,text:String)=Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)) {
        Disc(42,c.raised){Glyph(symbol,20,c.quiet,true)}
        Column(Modifier.weight(1f)){RowName(title);Detail(text)}
    }
    Sheet(close) {
        Title(t("Co udostępniasz","What is shared"),Modifier.padding(horizontal=4.dp).semantics { heading() })
        part("squarePen",t("To, co napiszesz","What you write"),t("Z rodzajem i miejscem zgłoszenia, Twoim pseudonimem i identyfikatorem konta","With the kind and place of the report, your display name and account ID"))
        part("photo",t("Zdjęcie, jeśli je dodasz","The picture, if you add one"),t("Może pokazywać zadania, wiadomości i imiona","It may show quests, messages and names"))
        part("phone",t("Dane telefonu","Phone details"),t("Producent i model, wersja Androida i Ganku, język","Make and model, Android version, Ganek version, language"))
        part("file",t("Logi aplikacji","App logs"),t("Ostatnie błędy, awarie i nieudane połączenia, otwierane ekrany i godziny","Recent errors, crashes and failed requests, the screens you opened and the times"))
        Row(Modifier.fillMaxWidth().background(c.raised,rowShape).padding(14.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            Glyph("lock",22,c.primary,true)
            Column(Modifier.weight(1f)) {
                RowName(t("Nigdy w logach","Never in the logs"))
                Detail(t("Nazwy zadań, wiadomości, imiona, zdjęcia, klucze ani kody zaproszeń","Quest titles, messages, names, photos, keys or invite codes"))
            }
        }
        Detail(t("Zgłoszenie może przeczytać tylko twórca Ganku. Znika po 30 dniach.","Only the maker of Ganek can read the report. It is deleted after 30 days."),Modifier.padding(horizontal=4.dp))
        WideButton(t("Rozumiem","Got it"),click=close)
    }
}
