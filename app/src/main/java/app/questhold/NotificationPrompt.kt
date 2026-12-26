package app.questhold

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.compose.LifecycleResumeEffect

// Shown only while notifications are off. The permission dialog and system settings both pause the app,
// so checking on return catches every way of turning them on.
@Composable
internal fun NotificationPrompt(pl:Boolean,look:@Composable (enable:()->Unit)->Unit={ enable ->
    Action(if(pl)"Włącz powiadomienia" else "Enable notifications","bell",weight=Weight.TONE,click=enable)
}) {
    val activity=LocalActivity.current ?: return
    val manager=remember(activity) { activity.getSystemService(NotificationManager::class.java) }
    var enabled by remember { mutableStateOf(manager.areNotificationsEnabled()) }
    fun check() {
        val before=enabled
        enabled=manager.areNotificationsEnabled()
        if(enabled && !before) Sync.run(activity.applicationContext)
    }
    var explained by remember { mutableStateOf(false) }
    fun openSettings()=activity.startActivity(
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,activity.packageName))
    fun canExplain()=activity.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)
    val request=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        check()
        // Android no longer shows the dialog, so the button would do nothing.
        if(!enabled && !explained && !canExplain()) openSettings()
    }
    LifecycleResumeEffect(manager) {
        check()
        onPauseOrDispose {}
    }
    if(!enabled) look {
        // Before Android 13 there is no permission to ask for.
        if(Build.VERSION.SDK_INT<33) openSettings()
        else {
            explained=canExplain()
            request.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}
