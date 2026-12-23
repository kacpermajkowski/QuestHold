package app.questhold

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import com.google.zxing.BarcodeFormat
import com.journeyapps.barcodescanner.*
import com.journeyapps.barcodescanner.camera.CenterCropStrategy
import kotlinx.coroutines.delay

internal enum class ScanKind(private val accepts:(String)->Boolean) {
    INVITE({ InvitePhrase.decode(it).isNotEmpty() }), DEVICE({ it.startsWith("qh1:") });
    fun fits(value:String)=accepts(value)
}

// Returns the scanned text, or null when the person closes the scanner.
internal class ScanCode(private val pl:Boolean):ActivityResultContract<ScanKind,String?>() {
    override fun createIntent(context:Context,input:ScanKind)=
        Intent(context,ScanActivity::class.java).putExtra("kind",input.name).putExtra("pl",pl)
    override fun parseResult(resultCode:Int,intent:Intent?)=intent?.getStringExtra("code").takeIf { resultCode==Activity.RESULT_OK }
}

internal enum class ScanProblem { DENIED, BLOCKED, BROKEN }

class ScanActivity:ComponentActivity() {
    private val kind by lazy { ScanKind.valueOf(intent.getStringExtra("kind") ?: ScanKind.INVITE.name) }
    private var allowed by mutableStateOf(false)
    internal var problem by mutableStateOf<ScanProblem?>(null)
    private var torch by mutableStateOf(false)
    private var refused by mutableIntStateOf(0)
    private val permission=registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if(!ok) problem=if(shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)) ScanProblem.DENIED else ScanProblem.BLOCKED
    }
    private val camera by lazy {
        BarcodeView(this).apply {
            setUseTextureView(true)
            previewScalingStrategy=CenterCropStrategy()
            // Reads the whole width around the drawn frame, so the code need not fit it exactly.
            marginFraction=0.0
            decoderFactory=DefaultDecoderFactory(listOf(BarcodeFormat.QR_CODE))
            addStateListener(object:CameraPreview.StateListener {
                override fun previewSized() {}
                override fun previewStarted() { problem=null }
                override fun previewStopped() {}
                override fun cameraError(error:Exception) { problem=ScanProblem.BROKEN }
                override fun cameraClosed() {}
            })
            decodeContinuous { found(it.text.orEmpty()) }
        }
    }

    internal fun found(code:String) {
        if(isFinishing) return
        if(!kind.fits(code)) { refused++;return }
        setResult(RESULT_OK,Intent().putExtra("code",code))
        finish()
    }

    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        val bars=SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(bars,bars)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val pl=intent.getBooleanExtra("pl",true)
        val light=packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_FLASH)
        setContent {
            var wrong by remember { mutableStateOf(false) }
            LaunchedEffect(refused) { if(refused>0) { wrong=true;delay(2500);wrong=false } }
            MaterialTheme(colorScheme=holdColors(true),shapes=holdShapes,typography=holdType) {
                ScanScreen(kind,pl,allowed,problem,wrong,torch.takeIf { light && allowed && problem==null },
                    close=::finish,light={ torch=!torch;camera.setTorch(torch) },fix=::fix) {
                    AndroidView({ camera },Modifier.fillMaxSize())
                }
            }
        }
        if(savedInstanceState==null && !granted()) permission.launch(Manifest.permission.CAMERA)
    }
    private fun granted()=checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED
    private fun fix() {
        when(problem) {
            ScanProblem.DENIED -> permission.launch(Manifest.permission.CAMERA)
            ScanProblem.BLOCKED -> startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.fromParts("package",packageName,null)))
            else -> { problem=null;camera.pause();camera.resume() }
        }
    }
    override fun onResume() {
        super.onResume()
        allowed=granted()
        if(allowed) { problem=null;camera.resume() }
    }
    override fun onPause() {
        super.onPause()
        torch=false
        if(allowed) camera.pause()
    }
}

@Composable
internal fun ScanScreen(kind:ScanKind,pl:Boolean,allowed:Boolean,problem:ScanProblem?,wrong:Boolean,torch:Boolean?,
                        close:()->Unit,light:()->Unit,fix:()->Unit,camera:@Composable ()->Unit) {
    fun t(p:String,e:String)=if(pl)p else e
    val c=MaterialTheme.colorScheme
    val invite=kind==ScanKind.INVITE
    BoxWithConstraints(Modifier.fillMaxSize().background(if(problem==null)Color.Black else c.background)) {
        val frame=minOf(maxWidth*.72f,maxHeight*.5f,320.dp)
        if(allowed && problem==null) {
            camera()
            ScanFrame(frame,if(wrong)c.error else c.primary)
            Box(Modifier.fillMaxWidth().padding(top=maxHeight/2+frame/2+24.dp,start=24.dp,end=24.dp),contentAlignment=Alignment.TopCenter) {
                Text(when {
                    wrong && invite -> t("To nie jest zaproszenie QuestHold.","This isn’t a QuestHold invite.")
                    wrong -> t("To nie jest kod urządzenia QuestHold.","This isn’t a QuestHold device code.")
                    invite -> t("Skieruj aparat na kod QR zaproszenia.","Point the camera at the invite QR code.")
                    else -> t("Skieruj aparat na kod QR na drugim urządzeniu.","Point the camera at the QR code on the other device.")
                },Modifier.background(Color.Black.copy(alpha=.6f),RoundedCornerShape(12.dp)).padding(horizontal=14.dp,vertical=9.dp)
                    .semantics { liveRegion=LiveRegionMode.Polite },
                    color=if(wrong)c.error else Color.White,fontSize=15.sp,textAlign=TextAlign.Center)
            }
        }
        if(problem!=null) Column(Modifier.align(Alignment.Center).widthIn(max=420.dp).padding(24.dp),
            horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(12.dp)) {
            val broken=problem==ScanProblem.BROKEN
            Text(if(broken)t("Aparat nie działa","The camera isn’t working") else t("Brak dostępu do aparatu","No camera access"),
                color=c.onBackground,fontSize=19.sp,fontWeight=FontWeight.Bold,textAlign=TextAlign.Center)
            Text(if(broken)t("Zamknij inne aplikacje, które używają aparatu, i spróbuj ponownie.","Close other apps that use the camera and try again.")
                else t("QuestHold używa aparatu tylko do skanowania kodów QR.","QuestHold uses the camera only to scan QR codes."),
                color=c.onSurfaceVariant,textAlign=TextAlign.Center)
            WideButton(when(problem) {
                ScanProblem.DENIED -> t("Zezwól na aparat","Allow camera")
                ScanProblem.BLOCKED -> t("Otwórz ustawienia","Open settings")
                ScanProblem.BROKEN -> t("Spróbuj ponownie","Try again")
            },click=fix)
        }
        Row(Modifier.fillMaxWidth().safeDrawingPadding().padding(4.dp),verticalAlignment=Alignment.CenterVertically) {
            IconButton(close,Modifier.semantics { contentDescription=t("Zamknij","Close") }) { Glyph("close",22,Color.White) }
            Text(if(invite)t("Zeskanuj zaproszenie","Scan an invite") else t("Dodaj urządzenie","Add device"),
                Modifier.weight(1f),color=Color.White,fontSize=18.sp,fontWeight=FontWeight.Bold,textAlign=TextAlign.Center)
            if(torch==null) Spacer(Modifier.size(48.dp))
            else IconToggleButton(torch,{ light() },Modifier.semantics { contentDescription=t("Latarka","Flashlight") },
                colors=IconButtonDefaults.iconToggleButtonColors(contentColor=Color.White,checkedContainerColor=Color.White,checkedContentColor=Color.Black)) {
                Glyph("torch",22)
            }
        }
    }
}

// Dims everything around the frame and marks its four corners.
@Composable
private fun ScanFrame(size:Dp,color:Color) = Canvas(Modifier.fillMaxSize()) {
    val side=size.toPx()
    val round=CornerRadius(24.dp.toPx())
    val box=Rect(Offset((this.size.width-side)/2,(this.size.height-side)/2),Size(side,side))
    drawPath(Path().apply {
        fillType=PathFillType.EvenOdd
        addRect(Rect(Offset.Zero,this@Canvas.size))
        addRoundRect(RoundRect(box,round))
    },Color.Black.copy(alpha=.55f))
    val reach=side*.2f
    val corners=Path().apply {
        for(x in listOf(box.left,box.right-reach)) for(y in listOf(box.top,box.bottom-reach)) addRect(Rect(Offset(x,y),Size(reach,reach)).inflate(4.dp.toPx()))
    }
    drawContext.canvas.save()
    drawContext.canvas.clipPath(corners)
    drawRoundRect(color,box.topLeft,box.size,round,Stroke(4.dp.toPx()))
    drawContext.canvas.restore()
}
