package app.questhold

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import org.json.JSONArray
import org.json.JSONObject
import org.junit.runner.JUnitCore
import org.junit.runner.Request
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import java.io.File
import kotlin.system.exitProcess

// Use one configuration for live windows, plain screens and replayed overlays.
internal class PreviewVariant(name:String) {
    private val options=name.split('-')
    val lang=options.first()
    val qualifiers="w${if("narrow" in options)320 else 360}dp-h800dp-xhdpi"
    val fontScale=if("large" in options)2f else 1f
}

internal class GuidePreviews private constructor(
    val capture:Boolean,val variant:String,val selected:Set<Tip>,val output:File,private val cache:File,private val copy:JSONObject,
) {
    private val device=PreviewVariant(variant)
    private val cacheFolder=File(cache,variant)
    private fun png(tip:Tip)=File(cacheFolder,"${tip.name}.png")
    private fun metadata(tip:Tip)=File(cacheFolder,"${tip.name}.json")

    fun cache(name:String,background:Bitmap,guides:Guides,window:View,drawX:Int,drawY:Int) {
        val run=checkNotNull(guides.run)
        val spot=checkNotNull(guides.spot(run.tip))
        val anchor=checkNotNull(spot.seen)
        val location=IntArray(2).also(window::getLocationOnScreen)
        val local=anchor.translate(Offset(-location[0].toFloat(),-location[1].toFloat()))
        val type=WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime()
        val insets=ViewCompat.getRootWindowInsets(window)?.getInsets(type)
        val data=JSONObject()
            .put("version",1)
            .put("name",name)
            .put("mark",JSONArray(listOf(local.left,local.top,local.right,local.bottom)))
            .put("window",JSONArray(listOf(drawX,drawY,window.width,window.height)))
            .put("top",insets?.top ?: 0)
            .put("bottom",insets?.bottom ?: 0)
            .put("run",JSONArray(run.tips.map { it.name }))
            .put("at",run.at)
            .put("say",spot.say)
        cacheFolder.mkdirs()
        metadata(run.tip).let { if(it.exists())check(it.delete()) { "Could not replace ${it.name}" } }
        png(run.tip).outputStream().use { check(background.compress(Bitmap.CompressFormat.PNG,100,it)) }
        metadata(run.tip).writeText(data.toString())
    }

    private class Frame(source:JSONObject,tip:Tip,variant:String,copy:JSONObject,pl:Boolean) {
        val name=source.getString("name")
        val run=GuideRun(source.getJSONArray("run").let { ids -> List(ids.length()) { Tip.valueOf(ids.getString(it)) } },source.getInt("at"))
        val text=if(copy.has(tip.name))copy.getString(tip.name) else guideText(tip,source.getString("say"),pl)
        val insets=WindowInsets(top=source.getInt("top"),bottom=source.getInt("bottom"))
        val mark=source.getJSONArray("mark").let { Rect(it.getDouble(0).toFloat(),it.getDouble(1).toFloat(),it.getDouble(2).toFloat(),it.getDouble(3).toFloat()) }
        private val window=source.getJSONArray("window")
        val x=window.getInt(0)
        val y=window.getInt(1)
        val width=window.getInt(2)
        val height=window.getInt(3)

        init {
            require(source.getInt("version")==1 && run.tip==tip && name.matches(Regex("[a-z]+-[0-9]+-$variant"))) { "Invalid guide cache for ${tip.name}. Capture the guide again." }
        }
    }

    fun renderCached(compose:ComposeTestRule) {
        // Fresh captures already have the original. Replay only their requested alternatives.
        val requested=if(capture)selected.filter { copy.has(it.name) } else selected
        if(requested.isEmpty())return
        val folder=if(capture)File(output,"overrides").apply { mkdirs() } else output
        val frames=requested.associateWith { tip ->
            require(metadata(tip).isFile && png(tip).isFile) { "Capture ${tip.name} for $variant before using its cache." }
            Frame(JSONObject(metadata(tip).readText()),tip,variant,copy,device.lang=="pl")
        }
        RuntimeEnvironment.setQualifiers(device.qualifiers)
        RuntimeEnvironment.setFontScale(device.fontScale)
        val controller=Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            val activity=controller.get()
            val frame=mutableStateOf(frames.values.first())
            val overlay=ComposeView(activity)
            activity.setContentView(overlay)
            overlay.setContent {
                val current=frame.value
                key(current.run.tip) {
                    MaterialTheme(colorScheme=holdColors,shapes=holdShapes,typography=holdType) {
                        val hole=current.mark.inflate(with(LocalDensity.current) { 5.dp.toPx() })
                        CompositionLocalProvider(LocalContentColor provides holdColors.onBackground) {
                            GuideOverlay(current.run,current.text,device.lang=="pl",hole,current.insets,skip={},next={})
                        }
                    }
                }
            }
            for((tip,current) in frames) {
                compose.runOnIdle {
                    frame.value=current
                    fun exact(size:Int)=View.MeasureSpec.makeMeasureSpec(size,View.MeasureSpec.EXACTLY)
                    overlay.measure(exact(current.width),exact(current.height))
                    overlay.layout(0,0,current.width,current.height)
                }
                compose.waitForIdle()
                val background=checkNotNull(BitmapFactory.decodeFile(png(tip).path,BitmapFactory.Options().apply { inMutable=true }))
                try {
                    compose.runOnIdle {
                        val canvas=Canvas(background)
                        canvas.translate(current.x.toFloat(),current.y.toFloat())
                        overlay.draw(canvas)
                    }
                    File(folder,"${current.name}.png").outputStream().use { check(background.compress(Bitmap.CompressFormat.PNG,100,it)) }
                    println("SHOT ${current.name} ${background.width}x${background.height} (cached)")
                } finally { background.recycle() }
            }
        } finally { controller.pause().stop().destroy() }
    }

    companion object {
        fun read(mode:String):GuidePreviews {
            fun required(name:String)=checkNotNull(System.getenv("QH_GUIDE_PREVIEW_$name")) { "QH_GUIDE_PREVIEW_$name must be set" }
            fun directory(name:String)=File(required(name)).also {
                require(it.isAbsolute && (it.isDirectory || it.mkdirs())) { "Expected a writable absolute directory for $name" }
            }
            require(mode=="capture" || mode=="cached") { "Expected capture or cached, got $mode" }
            val variant=required("VARIANT")
            require(variant.matches(Regex("(en|pl)-dark(-large)?(-narrow)?"))) { "Unknown guide preview variant $variant" }
            val pick=required("STEPS")
            val steps=if(pick=="all")Tip.entries.toSet() else pick.split(',').map { Tip.valueOf(it.trim()) }.toSet()
            val copy=System.getenv("QH_GUIDE_PREVIEW_COPY")?.takeIf { it.isNotBlank() }?.let {
                JSONObject(File(it).readText()).apply { keys().forEach { id ->
                    require(Tip.valueOf(id) in steps && get(id) is String) { "Expected replacement text for a selected tip, got $id" }
                } }
            } ?: JSONObject()
            return GuidePreviews(mode=="capture",variant,steps,directory("OUT"),directory("CACHE"),copy)
        }
    }
}

// Allows preview tooling to run the cached screenshot test without starting Gradle.
fun main() {
    check(System.getenv("QH_GUIDE_PREVIEW_MODE")=="cached")
    val result=JUnitCore().run(Request.method(ScreenTest::class.java,"renderGuidePreviews"))
    result.failures.forEach { System.err.println(it.trace) }
    exitProcess(if(result.wasSuccessful() && result.runCount==1)0 else 1)
}
