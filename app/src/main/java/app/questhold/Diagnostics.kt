package app.questhold

import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.UnknownHostException
import java.time.Instant
import java.time.temporal.ChronoUnit

class Ganek:Application() {
    override fun onCreate() {
        super.onCreate()
        Diagnostics.start(this)
    }
}

// What the app was doing. Only these fixed words can be noted, so no title, name or code gets in.
internal enum class Trace(val text:String) {
    OPENED("app opened"),LEFT("app left"),PUSH("push received"),REFRESH("background refresh"),OFFLINE("offline"),OUTDATED("version too old"),
    PROFILE("screen profile"),HOUSES("screen houses"),HOUSE("screen house"),BOARD("screen board"),CHAT("screen chat"),NOTICES("screen notifications"),
    ROLES("screen roles"),INVITES("screen invites"),JOIN("screen join"),PAGE("screen other"),INTRO("screen introduction"),
    // Where something failed.
    ACTION("action"),UPDATE("update"),CHANGE("change"),SYNC("sync"),UPLOAD("upload"),REPORT("report")
}
internal fun screenTrace(active:String,detail:String,panel:Boolean)=when {
    panel -> Trace.PROFILE
    detail=="join" -> Trace.JOIN
    active.isEmpty() && detail.isEmpty() -> Trace.HOUSES
    detail.isEmpty() -> Trace.HOUSE
    detail=="board" -> Trace.BOARD
    detail=="chat" -> Trace.CHAT
    detail=="notices" -> Trace.NOTICES
    detail=="roles" || detail=="createRole" || detail.startsWith("role:") -> Trace.ROLES
    detail=="invite" || detail=="invites" -> Trace.INVITES
    else -> Trace.PAGE
}

// A log for reports (Feedback), kept only on this phone until the person taps Send.
// Never write here a message of an exception, a URL, a request body or an ID: any of them can hold private text.
internal object Diagnostics {
    @Volatile private var store:LogStore?=null
    // A failure that is already in the log or says nothing new.
    @Volatile private var known:Throwable?=null

    fun start(app:Context) {
        val log=LogStore(app.noBackupFilesDir.resolve("diagnostics.log"))
        store=log
        val previous=Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread,problem ->
            try { log.add("CRASH "+describe(problem,12)) } catch(_:Throwable) { /* The app is closing anyway. */ }
            previous?.uncaughtException(thread,problem)
        }
        log.add("app started ${BuildConfig.VERSION_NAME}")
        if(Build.VERSION.SDK_INT>=30) Thread { try { log.lastEnd(app) } catch(_:Exception) { } }.start()
    }
    // Endings that no exception reports.
    @androidx.annotation.RequiresApi(30)
    private fun LogStore.lastEnd(app:Context) {
        val end=app.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(null,0,1).firstOrNull() ?: return
        val reason=when(end.reason) {
            ApplicationExitInfo.REASON_ANR -> "not responding"
            ApplicationExitInfo.REASON_CRASH -> "crash"
            ApplicationExitInfo.REASON_CRASH_NATIVE -> "native crash"
            ApplicationExitInfo.REASON_LOW_MEMORY -> "low memory"
            ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "failed start"
            ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "too many resources"
            else -> return
        }
        add("the last run ended at ${stamp(Instant.ofEpochMilli(end.timestamp))}: $reason")
    }
    fun note(what:Trace) { store?.add(what.text) }
    fun failure(where:Trace,problem:Throwable) { if(problem!==known) store?.add("failed ${where.text}: "+describe(problem,3)) }
    fun skip(problem:Throwable) { known=problem }
    fun request(path:String,body:JSONObject,status:Int,problem:Throwable) {
        store?.add(describeRequest(path,body,status,problem))
        known=problem
    }
    fun read()=store?.read().orEmpty()
}

// The kinds of exceptions and the places in the code, never their messages.
internal fun describe(problem:Throwable,frames:Int)=generateSequence(problem) { it.cause }.take(4).joinToString("\n  caused by ") { item ->
    item.javaClass.name+item.stackTrace.filterIndexed { i,frame -> i<frames || frame.className.startsWith("app.questhold.") }.take(frames*2)
        .joinToString("") { "\n    at ${it.className}.${it.methodName}:${it.lineNumber}" }
}
private val place=Regex("qh_[a-z_]{1,24}|token|signup|media|report")
private val word=Regex("[A-Za-z]{1,20}")
internal fun describeRequest(path:String,body:JSONObject,status:Int,problem:Throwable):String {
    // Without a connection every request fails alike, so they share one line.
    if(status==0 && (problem is UnknownHostException || problem is ConnectException)) return "no connection: ${problem.javaClass.simpleName}"
    val name=path.substringBefore('?').substringAfterLast('/').takeIf(place::matches)
    val args=body.optJSONObject("args")
    val steps=(listOf(body.optString("op"))+if(name=="qh_sync")listOf(args?.optString("kind"),args?.optString("command")) else emptyList()).filter { it!=null && word.matches(it) }
    val result=when {
        status==0 -> problem.javaClass.simpleName
        problem is IOException || problem is SessionExpired -> "$status"
        status in 200..299 -> "$status ${problem.javaClass.simpleName}"
        else -> "$status ${refusalCode(problem.message.orEmpty())}"
    }
    return "request ${(listOf(name ?: "other")+steps).joinToString(" ")}: $result"
}
// Database errors can quote what was sent, so only refusals known by heart are kept.
private val refusals=setOf("invalid action","not a member","edit","not member","role","rank","target","quest action","occurrence","duration","membership","denied",
    "stale","read only","undo time","undo person","wrong hold","remove","start","scope","recipient","period","origin","member","giver","create","closed",
    "audience changed","unknown operation","unavailable","timezone","size","self role","self order","self assignment","schedule","rule","quest changed",
    "invite limit","invite denied","invalid target","full","changed","attachment owner","role sponsorship expired","no recipient","key mismatch","key changed",
    "invalid recipient","delete","audience","alarm","start mode","protected order","protected denial","protected assignment","penalty","kind",
    "invite no longer authorized","unknown request","unavailable revision","role denied","permission","permission repeat","no data","duplicate reminder",
    "attachment denied","profile operation","invalid request","device","capacity","batch too large","attachment unavailable","Unknown operation","Sender revoked",
    "Invalid ticket","Device revoked","Device not linked","Device mismatch","Cannot revoke device","Authentication required","report limit","reports full")
internal fun refusalCode(message:String)=when {
    message in refusals -> message
    message.startsWith("permission ") -> "permission"
    message.contains("no rows") -> "no rows"
    else -> "other"
}

private fun stamp(time:Instant)=time.truncatedTo(ChronoUnit.SECONDS).toString()

// A text file that drops its oldest half when it is full. Every line is written at once, so it is there after a crash.
internal class LogStore(private val file:File,private val limit:Int=48_000,private val now:()->Instant=Instant::now) {
    private var last=""
    private var repeats=0
    private var until=""
    private fun repeated()=if(repeats==0)"" else "  … $repeats more, the last at $until\n"
    @Synchronized fun add(text:String) {
        val time=stamp(now())
        // Trying again for hours must not push everything else out.
        if(text==last) { repeats++;until=time;return }
        val entry=repeated()+"$time ${text.take(6000)}\n"
        last=text;repeats=0
        try {
            if(file.length()+entry.length*3>limit) {
                val half=file.takeIf { it.exists() }?.readText().orEmpty().takeLast(limit/2)
                val copy=File(file.path+".new")
                copy.writeText(half.substringAfter('\n',""))
                if(!copy.renameTo(file)) file.delete()
            }
            file.appendText(entry)
        } catch(_:IOException) { /* A log must never get in the way. */ }
    }
    @Synchronized fun read():String=try { if(file.exists())file.readText()+repeated() else "" } catch(_:IOException) { "" }
}
