package app.questhold

import android.content.SharedPreferences
import android.view.View
import android.view.WindowManager
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateRectAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

// Where the tips of one guide are. The first one with something to show starts first.
internal enum class GuidePlace { QUESTS, GIVEN, ARCHIVE, CALENDAR, QUEST, FORM, CHAT, HOUSE, MEMBERS, ROLES, ROLE, INVITES, LINK, PROFILE, HAND, HOST }

// One step of a guide: what it points at, for screen readers, and what it says. A control marks itself with Modifier.guide(Tip).
// To add a step, add a line here and the mark. The names are saved, so a renamed tip appears again.
internal enum class Tip(val place:GuidePlace,val plName:String,val enName:String,val pl:String,val en:String) {
    PEOPLE(GuidePlace.QUESTS,"Osoby","People","Dotknij osoby, aby zobaczyć jej zadania","Tap a person to see their quests"),
    ADD_FOR(GuidePlace.QUESTS,"Osoby","People","Dotknij osoby dwa razy, aby dodać dla niej zadanie","Tap a person twice to add a quest for them"),
    COLORS(GuidePlace.QUESTS,"Postęp dnia","Progress of the day","Kolory pokazują stan zadań","Colors show each quest’s status"),
    MOVE(GuidePlace.QUESTS,"Zadanie","Quest","Przytrzymaj zadanie, aby dać je komuś innemu lub zmienić dzień","Hold a quest to move it to another person or day"),
    GIVEN_BY(GuidePlace.GIVEN,"Osoby","People","Dotknij osoby, aby zobaczyć, co zleciła","Tap a person to see the quests they gave"),
    PAST(GuidePlace.ARCHIVE,"Miesiąc","Month","Tu są zrobione, nieudane i anulowane zadania, miesiąc po miesiącu","Finished, failed and cancelled quests are here, by month"),
    DAY(GuidePlace.CALENDAR,"Dzień","Day","Dotknij dnia, aby zobaczyć jego zadania","Tap a day to see its quests"),
    MONTH(GuidePlace.CALENDAR,"Kalendarz","Calendar","Przesuń, aby zmienić miesiąc","Swipe to change the month"),
    LEGEND(GuidePlace.CALENDAR,"Legenda","Legend","Tu sprawdzisz, co znaczą kolory","See what the colors mean"),
    DONE(GuidePlace.QUEST,"Wykonaj","Mark done","Dotknij, gdy zrobione","Tap when it’s done"),
    CHANGE(GuidePlace.QUEST,"Przenieś","Move","Zmień osobę lub dzień","Change the person or the day"),
    MORE(GuidePlace.QUEST,"Więcej działań","More actions","Tu znajdziesz: ","Also here: "),
    WHO(GuidePlace.FORM,"Kto","Who","Wybierz, kto to zrobi. „Ktokolwiek” oznacza, że może to zrobić każdy","Choose who does it. Anyone means whoever gets to it first"),
    DATE(GuidePlace.FORM,"Kiedy","When","Ustaw termin. Zadanie może się też powtarzać","Set when it’s due. It can also repeat"),
    REMIND(GuidePlace.FORM,"Przypomnienie","Reminder","Wybierz, kiedy przypomnieć przed terminem","Choose when to remind before it’s due"),
    SEEN_BY(GuidePlace.FORM,"Kto widzi","Seen by","Wybierz, kto widzi to zadanie","Choose who can see this quest"),
    LATE(GuidePlace.FORM,"Porażka po terminie","Fail when late","Włącz, jeśli po terminie zadanie ma się nie udać. Inaczej nadal można je zrobić","Turn on to make it fail after the deadline. Otherwise it stays open"),
    WRITE(GuidePlace.CHAT,"Wiadomość","Message","To, co tu napiszesz, przeczyta cały Dom","Everyone in the House can read what you write here"),
    VOICE(GuidePlace.CHAT,"Głos","Voice","Nagraj lub podyktuj wiadomość","Record or dictate a message"),
    MESSAGE(GuidePlace.CHAT,"Wiadomość","A message","Dotknij, aby zobaczyć, kto ją odczytał. Przytrzymaj, aby zareagować lub odpowiedzieć","Tap to see who read it. Hold to react or reply"),
    EVENT(GuidePlace.CHAT,"Zdarzenie zadania","Quest event","Dotknij, aby zobaczyć, co się stało z zadaniem","Tap to see what happened to the quest"),
    AUDIENCE(GuidePlace.CHAT,"Wyślij","Send","Przytrzymaj, aby wybrać, kto to przeczyta","Hold to choose who can read it"),
    RIGHTS(GuidePlace.HOUSE,"Role i uprawnienia","Roles and permissions","Tu widać, co każda osoba może robić","See what each person may do"),
    MEMBER(GuidePlace.MEMBERS,"Osoba","Person","Dotknij osoby, aby zobaczyć jej role","Tap a person to see their roles"),
    MANAGE(GuidePlace.MEMBERS,"Akcje","Actions","Tu znajdziesz: ","Here you can: "),
    ROLE(GuidePlace.ROLES,"Rola","Role","Dotknij roli, aby zobaczyć, na co pozwala","Tap a role to see what it allows"),
    INHERIT(GuidePlace.ROLE,"Uprawnienie","Permission","✓ pozwala, × zabrania, a — zostawia decyzję niższym rolom","✓ allows it, × forbids it, and — leaves it to the lower roles"),
    INVITE(GuidePlace.INVITES,"Nowy link","New link","Zaproś do Domu linkiem lub kodem","Let people join with a link or a code"),
    LIMITS(GuidePlace.LINK,"Limity linku","Limits of the link","Wybierz, ile osób może dołączyć i jak długo","Choose how many people can join and for how long"),
    DEVICES(GuidePlace.PROFILE,"Urządzenia","Devices","Możesz mieć ten sam profil na drugim telefonie","Use the same profile on another phone"),
    REPORT(GuidePlace.PROFILE,"Pomóż ulepszyć Ganek","Help improve Ganek","Zgłoś błąd lub pomysł. Możesz też w dowolnym miejscu zrobić zrzut ekranu","Report a bug or an idea. A screenshot anywhere works too"),
    HAND(GuidePlace.HAND,"Zgłaszam się","Volunteer","Daj znać, że chcesz to zrobić. Nadal może to wykonać ktokolwiek","Tell others you plan to do it. Anyone can still finish it"),
    HOST(GuidePlace.HOST,"Tryb Gospodarza","Host mode","Włącz, aby zarządzać wszystkim. Dotknij ponownie, aby wyłączyć","Turn on to manage everything. Tap again to turn it off");
    companion object { fun of(place:GuidePlace)=values().filter { it.place==place } }
}

// The unseen tips of the first place that has any on screen, in order. The rest wait until their control appears.
internal fun tipsNow(here:Set<Tip>,seen:Set<Tip>):List<Tip> {
    val left=Tip.values().filter { it in here && it !in seen }.sortedBy { it.place }
    return left.filter { it.place==left[0].place }
}

internal class GuideRun(val tips:List<Tip>,val at:Int=0) {
    val tip get()=tips[at]
    val last get()=at==tips.lastIndex
    // Leaves out what is no longer on screen. Null when nothing is left.
    fun next(here:Set<Tip>)=(at+1..tips.lastIndex).firstOrNull { tips[it] in here }?.let { GuideRun(tips,it) }
}

// Where the card goes, and how high it may be: under what it points at, above it, or over it when neither side has room.
internal class CardSpot(val top:Int,val height:Int)
internal fun cardSpot(top:Int,bottom:Int,holeTop:Int,holeBottom:Int,gap:Int,height:Int,least:Int):CardSpot {
    val below=bottom-holeBottom-gap
    val above=holeTop-gap-top
    return when {
        height<=below -> CardSpot(holeBottom+gap,height)
        height<=above -> CardSpot(holeTop-gap-height,height)
        // The text scrolls.
        maxOf(below,above)>=least -> if(below>=above)CardSpot(holeBottom+gap,below) else CardSpot(top,above)
        else -> minOf(height,bottom-top).let { if((holeTop+holeBottom)/2<(top+bottom)/2)CardSpot(bottom-it,it) else CardSpot(top,it) }
    }
}

// A marked control on screen, in the coordinates of the screen, because dialogs and sheets are windows of their own.
internal class GuideSpot(val tip:Tip,val view:View,val window:WindowInfo,val keyboard:()->Boolean) {
    var say by mutableStateOf("")
    // What shows of it.
    var seen by mutableStateOf<Rect?>(null)
    var whole=true
    val bring=BringIntoViewRequester()
}

// Which tips were seen or skipped, on this phone. One guide runs at a time.
internal class Guides(private val prefs:SharedPreferences) {
    var seen by mutableStateOf(prefs.getStringSet(SEEN,null).orEmpty().mapNotNull { name -> Tip.values().find { it.name==name } }.toSet())
        private set
    val spots=mutableStateListOf<GuideSpot>()
    var run by mutableStateOf<GuideRun?>(null)
        private set
    var pauses by mutableIntStateOf(0)
    var touched by mutableStateOf(false)
    // After a guide its window rests until the person does something there, so that guides do not follow one another.
    var resting by mutableStateOf<View?>(null)

    private fun save(next:Set<Tip>) { seen=next;prefs.edit().putStringSet(SEEN,next.map { it.name }.toSet()).apply() }
    // The first one on a list, preferably one that shows whole.
    fun spot(tip:Tip)=spots.filter { it.tip==tip && it.seen!=null }.minWithOrNull(compareBy<GuideSpot>({ !it.whole },{ it.seen!!.top }))
    private fun here(all:List<GuideSpot>)=all.mapTo(mutableSetOf()) { it.tip }
    // Tips that may start now, in the window that is in front.
    fun ready(only:(GuidePlace)->Boolean={ true }):List<Tip> {
        if(run!=null || pauses>0 || touched)return emptyList()
        return tipsNow(here(spots.filter { only(it.tip.place) && it.seen!=null && it.window.isWindowFocused && !it.keyboard() && it.view.rootView!==resting }),seen)
    }
    fun start(tips:List<Tip>) { if(run==null && tips.isNotEmpty())run=GuideRun(tips) }
    // "read" is false for a step whose control is gone.
    fun next(read:Boolean=true) {
        val now=run ?: return
        val next=now.next(here(spots.filter { it.seen!=null }))
        if(next==null)rest()
        run=next
        if(read)save(seen+now.tip)
    }
    fun skip() { run?.let { now -> rest();run=null;save(seen+Tip.of(now.tip.place)) } }
    // Something more important opened. The guide comes back later.
    fun stop() { run=null }
    fun reset() { run=null;resting=null;save(emptySet()) }
    // Nothing of this place was seen yet.
    fun fresh(place:GuidePlace)=Tip.of(place).none { it in seen }
    private fun rest() { resting=run?.let { spot(it.tip) }?.view?.rootView ?: resting }
    companion object {
        const val SEEN="tips"
        val all=Tip.values().map { it.name }.toSet()
    }
}

internal val LocalGuides=staticCompositionLocalOf<Guides?> { null }

// Marks what a tip points at. "say" replaces or ends its text. Without the permission or the function, do not mark.
@Composable
internal fun Modifier.guide(tip:Tip,on:Boolean=true,say:String=""):Modifier {
    val guides=LocalGuides.current
    if(guides==null || !on || tip in guides.seen)return this
    val view=LocalView.current
    val window=LocalWindowInfo.current
    val density=LocalDensity.current
    val keyboard=WindowInsets.ime
    val spot=remember(guides,tip,view) { GuideSpot(tip,view,window) { keyboard.getBottom(density)>0 } }
    SideEffect { spot.say=say }
    DisposableEffect(spot) { guides.spots+=spot;onDispose { guides.spots-=spot } }
    return bringIntoViewRequester(spot.bring).onGloballyPositioned {
        val part=it.boundsInWindow()
        spot.whole=part.width>=it.size.width-1 && part.height>=it.size.height-1
        spot.seen=if(it.size.width==0 || it.size.height==0)null else (if(part.isEmpty)Rect(it.positionInWindow(),it.size.toSize()) else part).translate(it.positionOnScreen()-it.positionInWindow())
    }
}

// No guide while the caller is on screen, such as a recording.
@Composable
internal fun PauseGuides() {
    val guides=LocalGuides.current ?: return
    DisposableEffect(guides) { guides.pauses++;onDispose { guides.pauses-- } }
}

// Notices a finger on the main window.
internal fun Modifier.guideTouch(guides:Guides)=pointerInput(guides) {
    awaitEachGesture {
        try { do {
            val event=awaitPointerEvent(PointerEventPass.Initial)
            val down=event.changes.any { it.pressed }
            if(down) { guides.touched=true;guides.resting=null }
        } while(down) } finally { guides.touched=false }
    }
}

// Starts guides and draws them. "blocked" ends one that is open, and "loading" only keeps a new one from starting.
@Composable
internal fun GuideHost(guides:Guides,pl:Boolean,blocked:Boolean,loading:Boolean,only:(GuidePlace)->Boolean) {
    val free by rememberUpdatedState(!blocked && !loading)
    val fits by rememberUpdatedState(only)
    LaunchedEffect(guides) {
        // Any movement on screen starts the wait again.
        snapshotFlow { if(!free)null else guides.ready(fits).takeIf { it.isNotEmpty() }?.let { it to guides.spot(it[0])?.seen } }
            .collectLatest { found -> if(found!=null) { delay(600);guides.start(found.first) } }
    }
    LaunchedEffect(blocked) { if(blocked)guides.stop() }
    val run=guides.run
    if(run!=null && !blocked)GuideWindow(guides,run,pl)
}

@Composable
private fun GuideWindow(guides:Guides,run:GuideRun,pl:Boolean) {
    val spot=guides.spot(run.tip)
    LaunchedEffect(run,spot==null) { if(spot==null) { delay(400);guides.next(false) } }
    LaunchedEffect(run,spot) { if(spot!=null && !spot.whole)spot.bring.bringIntoView() }
    // Without the control there is nothing to point at, also for the moment before the next step.
    var kept by remember { mutableStateOf(spot?.seen) }
    spot?.seen?.let { SideEffect { kept=it } }
    val aim=spot?.seen ?: kept ?: return
    Dialog({ guides.skip() },DialogProperties(dismissOnClickOutside=false,usePlatformDefaultWidth=false,decorFitsSystemWindows=false)) {
        val window=(LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect { window?.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND) }
        var corner by remember { mutableStateOf(Offset.Zero) }
        val hole by animateRectAsState(aim.translate(-corner).inflate(with(LocalDensity.current) { 5.dp.toPx() }),tween(200),label="guide")
        GuideOverlay(run,guideText(run.tip,spot?.say.orEmpty(),pl),pl,hole,WindowInsets.safeDrawing,
            skip={ guides.skip() },next={ guides.next() },modifier=Modifier.onGloballyPositioned { corner=it.positionOnScreen() })
    }
}
