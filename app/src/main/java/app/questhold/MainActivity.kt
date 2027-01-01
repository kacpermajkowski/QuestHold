package app.questhold

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private val vm: AccountModel by viewModels()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if(savedInstanceState==null) vm.link(intent)
        // Always light symbols on the system bars. "auto" keeps the system's shade behind the navigation buttons.
        val shade=android.graphics.Color.argb(0x80,0x1b,0x1b,0x1b)
        enableEdgeToEdge(SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),SystemBarStyle.auto(shade,shade) { true })
        setContent { QuestHold(vm) }
        lifecycleScope.run {
            launch {
                repeatOnLifecycle(Lifecycle.State.RESUMED) {
                    withContext(Dispatchers.IO) {
                        applicationContext.clearFilePreviews()
                        Reminders.resumeBlocked(applicationContext)
                    }
                    while (isActive) {
                        delay(3500)
                        vm.checkNotifications()
                        vm.pollLocal()
                    }
                }
            }
        }
    }
    override fun onStart() {
        super.onStart()
        Diagnostics.note(Trace.OPENED)
    }
    // Also after the permission dialog and the settings of the phone.
    override fun onResume() {
        super.onResume()
        vm.checkNotifications()
    }
    override fun onStop() {
        super.onStop()
        Diagnostics.note(Trace.LEFT)
        vm.storeDrafts()
    }
    override fun onNewIntent(intent:android.content.Intent) {
        super.onNewIntent(intent)
        vm.link(intent)
    }
}
