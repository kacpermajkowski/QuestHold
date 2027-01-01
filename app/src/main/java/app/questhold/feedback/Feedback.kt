package app.questhold

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import kotlinx.coroutines.CancellationException
import org.json.JSONObject
import java.util.UUID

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
