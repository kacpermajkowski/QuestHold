package app.questhold

import android.annotation.SuppressLint
import android.app.*
import android.app.job.*
import android.content.*
import android.media.AudioAttributes
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.*
import org.json.JSONObject
import java.io.File
import java.time.OffsetDateTime

object Sync {
    val lock=Mutex()
    @Volatile var openChat:String?=null
    private var instance:DeviceRepository?=null
    private val worker=CoroutineScope(SupervisorJob()+Dispatchers.IO)
    @Synchronized fun repository(c:Context):DeviceRepository {
        return instance ?: DeviceRepository(Vault(c.applicationContext)).also{instance=it}
    }
    fun start(c:Context) {
        val ctx=c.applicationContext
        val scheduler=ctx.getSystemService(JobScheduler::class.java)
        if(scheduler.getPendingJob(8471)==null) scheduler.schedule(JobInfo.Builder(8471,ComponentName(ctx,RefreshJob::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPeriodic(900000L).setPersisted(true).build())
        if(BuildConfig.FIREBASE_APP_ID.isNotBlank() && !repository(ctx).relay) {
            if(FirebaseApp.getApps(ctx).isEmpty()) FirebaseApp.initializeApp(ctx,FirebaseOptions.Builder()
                .setProjectId(BuildConfig.FIREBASE_PROJECT_ID).setApplicationId(BuildConfig.FIREBASE_APP_ID)
                .setApiKey(BuildConfig.FIREBASE_API_KEY).setGcmSenderId(BuildConfig.FIREBASE_SENDER_ID).build())
            FirebaseMessaging.getInstance().token.addOnSuccessListener{token->register(ctx,token)}
        }
        run(ctx)
    }
    fun register(c:Context,token:String) {
        worker.launch {
            runCatching {
                lock.withLock {
                    val repo=repository(c)
                    if(repo.snapshot().linked && !repo.revoked && !repo.relay)repo.registerPush(token)
                }
            }
        }
    }
    private var coordinator:SyncCoordinator?=null
    @Synchronized private fun coordinator(c:Context):SyncCoordinator {
        return coordinator ?: SyncCoordinator(lock,worker,DeviceSync(c.applicationContext)).also { coordinator=it }
    }
    // Pass the Holds when the caller has just listed them.
    fun run(c:Context,holds:List<String>?=null):Job=coordinator(c).request(holds)
    fun run(c:Context,done:()->Unit):Job=worker.launch { run(c).join();done() }

    // The caller holds the lock.
    private class DeviceSync(private val c:Context):SyncWork {
        private val transfers=mutableMapOf<String,HistoryTransfer>()
        private val nextSweep=mutableMapOf<String,Long>()
        private var nextDeviceCheck=0L
        override suspend fun holds():List<String>? {
            val repo=repository(c)
            if(!repo.snapshot().linked || repo.revoked) return null
            val now=android.os.SystemClock.elapsedRealtime()
            if(now>=nextDeviceCheck) {
                // Revocation clears private data even when the app stays closed.
                repo.sync()
                nextDeviceCheck=now+30000
            }
            return repo.holds("list",JSONObject()).rows("holds").map { it.value("id") }
        }
        override suspend fun retain(holds:Set<String>) {
            transfers.keys.retainAll(holds)
            Reminders.retain(c,holds)
            nextSweep.keys.retainAll(holds)
            c.blobs().retain(holds)
            if(holds.isNotEmpty() && nextSweep.keys.containsAll(holds)) c.blobs().dropUnclaimed()
        }
        // Access may have changed since the Holds were listed.
        private fun channel(hold:String):Channel? {
            val repo=repository(c)
            if(repo.revoked || repo.cachedHolds().rows("holds").none { it.value("id")==hold }) return null
            return repo.channel(hold)
        }
        override suspend fun refresh(hold:String):Boolean {
            val channel=channel(hold) ?: return false
            val repo=repository(c)
            val latest=channel.recent()
            if(openChat!=hold) notifyChat(c,channel,repo.snapshot().lang,latest)
            val transfer=transfers.getOrPut(hold){ HistoryTransfer() }
            val sharing=transfer.due(latest)
            val now=android.os.SystemClock.elapsedRealtime()
            // The entries are absent after a restart or an access change.
            if(repo.decrypted[hold]==null || now>=(nextSweep[hold] ?: 0L)) {
                nextSweep.remove(hold)
                runCatching { channel.sweepFiles(c.blobs()) }.onSuccess { nextSweep[hold]=now+3600000 }
            }
            val entries=channel.entries(repo.decrypted[hold].orEmpty())
            repo.decrypted[hold]=entries
            Reminders.reconcile(c,channel,entries)
            // A missing attachment must not repeat the whole Hold.
            runCatching { channel.restoreFiles(c) }
            return sharing
        }
        override suspend fun share(hold:String):Boolean {
            val channel=channel(hold) ?: return false
            return transfers[hold]?.step(channel,channel.directory()) ?: false
        }
    }

    @SuppressLint("MissingPermission")
    private fun notifyChat(ctx:Context,ch:Channel,language:String,latest:JSONObject) {
        val nm=ctx.getSystemService(NotificationManager::class.java)
        val pending=latest.rows("items").filter { msg ->
            msg.value("packet").isNotBlank() && msg.value("author")!=ch.me &&
                msg.rows("receipts").none {it.value("id")==ch.me}
        }
        if(pending.isEmpty())return
        ch.sendReceipts("delivered",pending.associate { it.value("id") to it.getString("signature") })
        if(!nm.areNotificationsEnabled() || openChat==ch.h)return
        val pl=language.ifBlank{java.util.Locale.getDefault().language}=="pl"
        nm.createNotificationChannel(NotificationChannel("chat",if(pl)"Czat" else "Chat",NotificationManager.IMPORTANCE_DEFAULT))
        val intent=Intent(ctx,MainActivity::class.java).putExtra("hold",ch.h).putExtra("chat",true)
        val tap=PendingIntent.getActivity(ctx,ch.h.hashCode(),intent,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        nm.notify(ch.h,24,Notification.Builder(ctx,"chat").setSmallIcon(R.drawable.mark)
            .setContentTitle("QuestHold").setContentText(if(pl)"Nowa wiadomość" else "New message")
            .setAutoCancel(true).setContentIntent(tap).build())
    }
}
class RefreshJob:JobService(){
    private var job:Job?=null
    override fun onStartJob(params:JobParameters):Boolean {
        job=Sync.run(applicationContext){jobFinished(params,false)}
        return true
    }
    override fun onStopJob(params:JobParameters):Boolean {job?.cancel();return true}
}
class QuestPush:FirebaseMessagingService(){
    override fun onNewToken(token:String){Sync.register(applicationContext,token)}
    override fun onMessageReceived(message:RemoteMessage){
        if(message.data["event"]!="sync")return
        getSystemService(JobScheduler::class.java).schedule(JobInfo.Builder(8472,ComponentName(this,RefreshJob::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setOverrideDeadline(8000L).build())
    }
}
class ReminderReceiver:BroadcastReceiver(){
    override fun onReceive(c:Context,intent:Intent){
        val pending=goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                Reminders.receive(c,intent)
                if(intent.restoresAlarms()) Sync.run(c.applicationContext)
            } finally {pending.finish()}
        }
    }
}

private fun Intent.restoresAlarms()=action==Intent.ACTION_BOOT_COMPLETED || action==Intent.ACTION_MY_PACKAGE_REPLACED

// Notifications can appear before the encrypted profile is opened. The language is not private.
internal fun Context.rememberLanguage(lang:String)=getSharedPreferences("ui",0).edit().putString("lang",lang).apply()
internal fun Context.usesPolish()=getSharedPreferences("ui",0).getString("lang","").orEmpty()
    .ifBlank { java.util.Locale.getDefault().language }=="pl"

object Reminders {
    private fun grantSound(ctx:Context,uri:Uri) {
        for(pkg in listOf("android","com.android.systemui")) {
            runCatching { ctx.grantUriPermission(pkg,uri,Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        }
    }

    @Synchronized fun resumeBlocked(ctx:Context) {
        if(!ctx.getSystemService(NotificationManager::class.java).areNotificationsEnabled())return
        val vault=Vault(ctx,"alarms")
        val all=vault.read()
        val blocked=all.keys().asSequence().filter{all.getJSONObject(it).optBoolean("blocked")}.toList()
        if(blocked.isEmpty())return
        blocked.forEach { key -> deliverSaved(ctx,all,key) }
        vault.save(all)
        pruneSounds(ctx,all)
    }
    private fun pending(ctx:Context,key:String,action:String="fire"):PendingIntent {
        val intent=Intent(ctx,ReminderReceiver::class.java).setAction(action).setData(Uri.parse("qh-local://alarm/$key"))
        return PendingIntent.getBroadcast(ctx,0,intent,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
    private fun cancel(ctx:Context,key:String) {
        ctx.getSystemService(AlarmManager::class.java).cancel(pending(ctx,key))
        ctx.getSystemService(NotificationManager::class.java).cancel(key,23)
    }
    private fun plan(ctx:Context,key:String,time:Long) {
        ctx.getSystemService(AlarmManager::class.java).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,time,pending(ctx,key))
    }
    private fun pruneSounds(ctx:Context,all:JSONObject) {
        val active=all.keys().asSequence().mapNotNull { key ->
            all.getJSONObject(key).value("uri").takeIf { it.isNotBlank() }?.let { Uri.parse(it).lastPathSegment }
        }.toSet()
        File(ctx.filesDir,"sounds").listFiles()?.filter { it.isFile && it.name !in active }
            ?.forEach { ctx.removeSharedCopy(it) }
    }
    @Synchronized fun retain(ctx:Context,holds:Set<String>){
        val vault=Vault(ctx,"alarms")
        val all=vault.read()
        val invalid=all.keys().asSequence().filter{all.getJSONObject(it).value("h") !in holds}.toList()
        invalid.forEach{cancel(ctx,it);all.remove(it)}
        if(invalid.isNotEmpty())vault.save(all)
        pruneSounds(ctx,all)
    }
    @Synchronized fun reconcile(ctx:Context,ch:Channel,entries:List<Entry>){
        val vault=Vault(ctx,"alarms")
        val all=vault.read()
        val before=all.toString()
        val enabled=ctx.getSystemService(NotificationManager::class.java).areNotificationsEnabled()
        val stale=all.keys().asSequence().filter{all.getJSONObject(it).value("h")==ch.h}.toMutableSet()
        for(e in entries.filter{it.kind=="quest" && !it.closed && it.clear!=null}) {
            for((index,rule) in e.cfg.rows("alarms").withIndex()) {
                if(rule.optBoolean("only") && ch.me!=e.recipient)continue
                val key=e.reminderKey(rule,index)
                val legacy=fingerprint(e.id+"/"+index+"/"+e.row.getJSONObject("data").value("signature"))
                val previous=all.optJSONObject(key) ?: all.optJSONObject(legacy)
                val now=System.currentTimeMillis()
                val deadline=e.row.value("deadline").takeIf{it!=""}?.let{OffsetDateTime.parse(it).toInstant().toEpochMilli()}
                val delay=rule.optLong("min")*60000L
                val at=if(rule.value("type")=="before") (deadline ?: continue)-delay else now
                if(e.cfg.optBoolean("autoFail") && deadline!=null && deadline<=now)continue
                stale.remove(key)
                val note=e.clear?.optJSONObject("reminderText")?.value(rule.value("id")).orEmpty()
                val title=if(note.isBlank()) e.title else e.title+" · "+note
                val state=JSONObject(rule.toString()).put("h",ch.h).put("quest",e.id).put("title",title).put("when",at)
                    .put("end",if(e.cfg.optBoolean("autoFail"))deadline else null)
                val file=if(rule.value("sound")=="custom")
                    e.clear?.optJSONObject("sounds")?.optJSONObject(rule.value("id")) ?: e.clear?.optJSONObject("audio")
                    else null
                val soundId=file?.value("id").orEmpty()
                if(previous!=null && all.has(key) && previous.value("title")==title && previous.cutoff()==state.cutoff()
                    && previous.has("quest") && previous.value("sound")==rule.value("sound")
                    && previous.optBoolean("loop")==rule.optBoolean("loop")
                    && (rule.value("sound")!="custom" || previous.has("uri") && previous.value("soundId")==soundId)) {
                    if(previous.reminderAction(now,enabled)==ReminderAction.SHOW) fire(ctx,key,previous)
                    continue
                }
                if(file!=null) {
                    runCatching {
                        val dir=File(ctx.filesDir,"sounds").apply{mkdirs()}
                        val sound=File(dir,fingerprint(file.value("id")))
                        if(!sound.exists())sound.writeBytes(ch.download(ctx,file))
                        val uri=FileProvider.getUriForFile(ctx,"app.questhold.files",sound)
                        state.put("uri",uri.toString()).put("soundId",soundId)
                    }
                }
                all.put(key,state)
                val lasting=rule.value("type")=="lasting"
                val muted=previous?.optLong("mutedUntil") ?: 0L
                val next=when {
                    muted>now -> muted
                    previous==null || lasting -> at
                    else -> previous.optLong("when")
                }
                state.put("when",next)
                if(muted>0L)state.put("mutedUntil",muted)
                if(previous?.optBoolean("blocked")==true)state.put("blocked",true)
                fire(ctx,key,state,update=previous!=null && lasting && !all.has(legacy) && muted==0L)
            }
        }
        stale.forEach{cancel(ctx,it);all.remove(it)}
        if(before!=all.toString()) {
            vault.save(all)
            pruneSounds(ctx,all)
        }
    }
    private fun deliverSaved(ctx:Context,all:JSONObject,key:String,update:Boolean=false,restore:Boolean=false) {
        val state=all.getJSONObject(key)
        if(state.cutoff()<=System.currentTimeMillis()) {
            cancel(ctx,key)
            all.remove(key)
        } else fire(ctx,key,state,update,restore)
    }

    @Synchronized fun receive(ctx:Context,intent:Intent) {
        val vault=Vault(ctx,"alarms")
        val all=vault.read()
        if(intent.restoresAlarms()) {
            all.keys().asSequence().toList().forEach { key->
                deliverSaved(ctx,all,key,update=intent.action==Intent.ACTION_MY_PACKAGE_REPLACED,restore=true)
            }
        } else {
            val key=intent.data?.lastPathSegment ?: return
            val state=all.optJSONObject(key) ?: return
            if(intent.action=="mute") {
                if(!state.muteReminder(System.currentTimeMillis()))return
                cancel(ctx,key)
                plan(ctx,key,state.nextWake())
            } else if(intent.action=="fire") deliverSaved(ctx,all,key)
            // Android 14 lets people swipe away ongoing notifications. A persistent reminder returns silently until
            // it is muted or the quest closes.
            else if(intent.action=="dismissed") deliverSaved(ctx,all,key,update=true,restore=true)
        }
        vault.save(all)
        pruneSounds(ctx,all)
    }
    @SuppressLint("MissingPermission")
    private fun fire(ctx:Context,key:String,state:JSONObject,update:Boolean=false,restore:Boolean=false) {
        val now=System.currentTimeMillis()
        val nm=ctx.getSystemService(NotificationManager::class.java)
        val enabled=nm.areNotificationsEnabled()
        when(state.reminderAction(now,enabled,restore)) {
            ReminderAction.CANCEL -> {cancel(ctx,key);return}
            ReminderAction.WAIT -> {plan(ctx,key,state.nextWake());return}
            ReminderAction.IDLE -> return
            ReminderAction.SHOW -> Unit
        }
        if(!enabled) {
            state.afterDelivery(now,false)
            plan(ctx,key,state.nextWake())
            return
        }
        val lasting=state.value("type")=="lasting"
        val pl=ctx.usesPolish()
        val sound=when(state.value("sound")){
            "quiet"->null
            "custom"->state.value("uri").takeIf{it.isNotBlank()}?.let{Uri.parse(it)}?.also {grantSound(ctx,it)}
            else->Settings.System.DEFAULT_NOTIFICATION_URI
        }
        val channel="qh-"+fingerprint(sound.toString()).take(12)
        val spec=NotificationChannel(channel,when(state.value("sound")) {
            "quiet" -> if(pl)"Przypomnienia · ciche" else "Reminders · silent"
            "custom" -> if(pl)"Przypomnienia · własny dźwięk" else "Reminders · custom sound"
            else -> if(pl)"Przypomnienia" else "Reminders"
        },if(sound==null)NotificationManager.IMPORTANCE_LOW else NotificationManager.IMPORTANCE_DEFAULT)
        spec.setSound(sound,AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).build())
        nm.createNotificationChannel(spec)
        val open=PendingIntent.getActivity(ctx,key.hashCode(),Intent(ctx,MainActivity::class.java)
            .setData(Uri.parse("qh-local://quest/$key"))
            .putExtra("hold",state.value("h")).putExtra("quest",state.value("quest")),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val builder=Notification.Builder(ctx,channel).setSmallIcon(R.drawable.mark).setContentTitle("QuestHold")
            .setContentText(state.value("title")).setVisibility(Notification.VISIBILITY_PRIVATE)
            .setOnlyAlertOnce(update).setContentIntent(open).setOngoing(lasting).setAutoCancel(!lasting)
        if(lasting) builder.setDeleteIntent(pending(ctx,key,"dismissed")).addAction(Notification.Action.Builder(null,
            if(pl)"Wycisz na 15 min" else "Mute for 15 min",pending(ctx,key,"mute")).build())
        // An update is not a new alert, even when the notification was swiped away.
        if(update) builder.setGroup(key).setGroupAlertBehavior(Notification.GROUP_ALERT_SUMMARY)
        val notification=builder.build()
        if(lasting && sound!=null && state.optBoolean("loop") && !update)notification.flags=notification.flags or Notification.FLAG_INSISTENT
        nm.notify(key,23,notification)
        state.afterDelivery(now,true)
        val next=state.nextWake()
        if(next>0)plan(ctx,key,next)
    }
}
