package app.questhold

import android.annotation.SuppressLint
import android.app.*
import android.app.job.*
import android.content.*
import android.media.AudioAttributes
import android.net.Uri
import android.provider.Settings
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.*
import org.json.JSONObject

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
    // Reads the quests of a Hold and takes back notifications that no longer apply. A list saved on this device may be
    // outdated, so it changes nothing. The caller holds the lock.
    internal fun quests(c:Context,repo:DeviceRepository,ch:Channel,previous:List<Entry>):List<Entry> {
        val before=repo.questLists
        val entries=ch.entries(previous)
        repo.keepEntries(ch.h,entries)
        if(repo.questLists!=before) {
            val holds=repo.cachedHolds()
            Reminders.reconcile(c,ch,entries,holdSends(holds,ch.h,NoticeType.REMINDER))
            Notices.revoke(c,holds,ch.h,entries,ch.me)
        }
        return entries
    }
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
            val holds=repo.holds("list",JSONObject()).rows("holds").map { it.value("id") }
            runCatching { repo.notices() }.onSuccess { Notices.lost(c,it) }
            return holds
        }
        override suspend fun retain(holds:Set<String>) {
            transfers.keys.retainAll(holds)
            Reminders.retain(c,holds)
            nextSweep.keys.retainAll(holds)
            c.blobs().retain(holds)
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
            if(openChat!=hold) confirmDelivery(channel,latest)
            val transfer=transfers.getOrPut(hold){ HistoryTransfer() }
            val sharing=transfer.due(latest)
            val now=android.os.SystemClock.elapsedRealtime()
            // After a restart no sweep is planned yet.
            if(repo.accessChanged.remove(hold) || now>=(nextSweep[hold] ?: 0L)) {
                nextSweep.remove(hold)
                runCatching { channel.sweepFiles(c.blobs()) }.onSuccess { nextSweep[hold]=now+3600000 }
            }
            val entries=quests(c,repo,channel,repo.shown[hold]?.entries.orEmpty())
            repo.cachedHolds().rows("holds").find { it.value("id")==hold }?.let { group ->
                runCatching { repo.notices(hold) }.onSuccess { items ->
                    // The news can be newer than the quests, so it is judged by quests read after it.
                    val before=repo.questLists
                    val latest=if(items.none { it.aboutQuest })null else runCatching { quests(c,repo,channel,entries) }.getOrNull()
                    val current=latest!=null && repo.questLists!=before
                    Notices.show(c,group,if(current)items.current(latest.orEmpty(),channel.me) else items,latest ?: entries)
                }
            }
            // A missing attachment must not repeat the whole Hold.
            runCatching { channel.restoreFiles(c) }
            return sharing
        }
        override suspend fun share(hold:String):Boolean {
            val channel=channel(hold) ?: return false
            return transfers[hold]?.step(channel,channel.directory()) ?: false
        }
    }

    private fun confirmDelivery(ch:Channel,latest:JSONObject) {
        val pending=latest.rows("items").filter { msg ->
            msg.value("packet").isNotBlank() && msg.value("author")!=ch.me &&
                msg.rows("receipts").none {it.value("id")==ch.me}
        }
        if(pending.isNotEmpty()) ch.sendReceipts("delivered",pending.associate { it.value("id") to it.getString("signature") })
    }
}
class RefreshJob:JobService(){
    private var job:Job?=null
    override fun onStartJob(params:JobParameters):Boolean {
        Diagnostics.note(Trace.REFRESH)
        job=Sync.run(applicationContext){jobFinished(params,false)}
        return true
    }
    override fun onStopJob(params:JobParameters):Boolean {job?.cancel();return true}
}
class QuestPush:FirebaseMessagingService(){
    override fun onNewToken(token:String){Sync.register(applicationContext,token)}
    override fun onMessageReceived(message:RemoteMessage){
        if(message.data["event"]!="sync")return
        Diagnostics.note(Trace.PUSH)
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
    // The settings people chose for this channel in Android belong to its name.
    private val CHANNEL="qh-"+fingerprint(Settings.System.DEFAULT_NOTIFICATION_URI.toString()).take(12)

    @Synchronized fun resumeBlocked(ctx:Context) {
        if(!ctx.getSystemService(NotificationManager::class.java).areNotificationsEnabled())return
        val vault=Vault(ctx,"alarms")
        val all=vault.read()
        val blocked=all.keys().asSequence().filter{all.getJSONObject(it).optBoolean("blocked")}.toList()
        if(blocked.isEmpty())return
        blocked.forEach { key -> deliverSaved(ctx,all,key) }
        vault.save(all)
    }
    private fun pending(ctx:Context,key:String):PendingIntent {
        val intent=Intent(ctx,ReminderReceiver::class.java).setAction("fire").setData(Uri.parse("qh-local://alarm/$key"))
        return PendingIntent.getBroadcast(ctx,0,intent,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
    private fun cancel(ctx:Context,key:String) {
        ctx.getSystemService(AlarmManager::class.java).cancel(pending(ctx,key))
        ctx.getSystemService(NotificationManager::class.java).cancel(key,23)
    }
    private fun plan(ctx:Context,key:String,time:Long) {
        ctx.getSystemService(AlarmManager::class.java).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,time,pending(ctx,key))
    }
    @Synchronized fun retain(ctx:Context,holds:Set<String>){
        Notices.retain(ctx,holds)
        val vault=Vault(ctx,"alarms")
        val all=vault.read()
        val invalid=all.keys().asSequence().filter{all.getJSONObject(it).value("h") !in holds}.toList()
        invalid.forEach{cancel(ctx,it);all.remove(it)}
        if(invalid.isNotEmpty())vault.save(all)
    }
    @Synchronized fun reconcile(ctx:Context,ch:Channel,entries:List<Entry>,wanted:Boolean){
        val vault=Vault(ctx,"alarms")
        val all=vault.read()
        val before=all.toString()
        val nm=ctx.getSystemService(NotificationManager::class.java)
        val enabled=nm.areNotificationsEnabled()
        val stale=all.keys().asSequence().filter{all.getJSONObject(it).value("h")==ch.h}.toMutableSet()
        val byQuest=stale.groupBy { all.getJSONObject(it).value("quest") }
        // Reminders that are turned off count as stale and are cancelled below.
        if(wanted) for(e in entries) {
            val saved=byQuest[e.id].orEmpty().associateWith { all.getJSONObject(it) }
            val shown=saved.filterValues { it.delivered }.keys
            // A quest this device cannot open yet keeps what it has shown.
            if(e.clear==null) {
                stale.removeAll(shown)
                continue
            }
            if(e.closed) {
                // Remembered while the completion can be undone, so that it does not ring again.
                if(e.canReturn(System.currentTimeMillis())) {
                    stale.removeAll(shown)
                    shown.forEach { nm.cancel(it,23) }
                }
                continue
            }
            val deadline=e.row.value("deadline").takeIf{it!=""}?.let{instant(it).toEpochMilli()} ?: continue
            val now=System.currentTimeMillis()
            val autoFail=e.cfg.optBoolean("autoFail")
            if(autoFail && deadline<=now)continue
            if(!e.concerns(ch.me)) {
                // Remembered once shown, so it does not come twice when the quest concerns this person again.
                stale.removeAll(shown)
                shown.forEach { nm.cancel(it,23) }
                continue
            }
            val times=e.cfg.reminders().map { ReminderTime(it.value("id"),deadline-it.optLong("min")*60000L) }
            val keys=matchReminders(times,saved,now)
            for(time in times) {
                val key=keys[time.rule] ?: newReminderKey(e.id,time.rule,all::has)
                val previous=saved[key]
                stale.remove(key)
                val state=JSONObject().put("h",ch.h).put("quest",e.id).put("rule",time.rule).put("title",e.title).put("due",deadline)
                    .put("at",time.at).put("end",if(autoFail)deadline else null).continues(previous,now)
                if(previous!=null && previous.sameReminder(state)) {
                    if(previous.reminderAction(now,enabled)==ReminderAction.SHOW) fire(ctx,key,previous)
                    continue
                }
                if(previous?.delivered==true) {
                    if(!state.delivered) nm.cancel(key,23)
                    // Still on screen, so only its content changes. One that was swiped away stays away.
                    else nm.activeNotifications.find { it.id==23 && it.tag==key }?.let { post(ctx,key,state,it.notification.`when`) }
                }
                all.put(key,state)
                fire(ctx,key,state)
            }
        }
        stale.forEach{cancel(ctx,it);all.remove(it)}
        if(before!=all.toString())vault.save(all)
    }
    private fun deliverSaved(ctx:Context,all:JSONObject,key:String) {
        val state=all.getJSONObject(key)
        if(state.cutoff()<=System.currentTimeMillis()) {
            cancel(ctx,key)
            all.remove(key)
        } else fire(ctx,key,state)
    }

    @Synchronized fun receive(ctx:Context,intent:Intent) {
        val vault=Vault(ctx,"alarms")
        val all=vault.read()
        if(intent.action==Intent.ACTION_MY_PACKAGE_REPLACED) {
            // Versions with a choice of sounds left their files and channels.
            ctx.filesDir.resolve("sounds").deleteRecursively()
            val nm=ctx.getSystemService(NotificationManager::class.java)
            nm.notificationChannels.filter { it.id.startsWith("qh-") && it.id!=CHANNEL }.forEach { nm.deleteNotificationChannel(it.id) }
        }
        if(intent.restoresAlarms()) all.keys().asSequence().toList().forEach { deliverSaved(ctx,all,it) }
        else {
            val key=intent.data?.lastPathSegment ?: return
            if(!all.has(key))return
            deliverSaved(ctx,all,key)
        }
        vault.save(all)
    }
    @SuppressLint("MissingPermission")
    private fun fire(ctx:Context,key:String,state:JSONObject) {
        val now=System.currentTimeMillis()
        val nm=ctx.getSystemService(NotificationManager::class.java)
        val enabled=nm.areNotificationsEnabled()
        when(state.reminderAction(now,enabled)) {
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
        post(ctx,key,state,now)
        state.afterDelivery(now,true)
        val next=state.nextWake()
        if(next>0)plan(ctx,key,next)
    }
    // Replacing one that is still on screen makes no sound.
    @SuppressLint("MissingPermission")
    private fun post(ctx:Context,key:String,state:JSONObject,time:Long) {
        val nm=ctx.getSystemService(NotificationManager::class.java)
        val pl=ctx.usesPolish()
        val sound=Settings.System.DEFAULT_NOTIFICATION_URI
        val spec=NotificationChannel(CHANNEL,if(pl)"Przypomnienia" else "Reminders",NotificationManager.IMPORTANCE_DEFAULT)
        spec.setSound(sound,AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).build())
        nm.createNotificationChannel(spec)
        val open=PendingIntent.getActivity(ctx,key.hashCode(),Intent(ctx,MainActivity::class.java)
            .setData(Uri.parse("qh-local://quest/$key"))
            .putExtra("hold",state.value("h")).putExtra("quest",state.value("quest")),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification=Notification.Builder(ctx,CHANNEL).look(ctx,NoticeLook(R.drawable.notice_reminder,NoticeTone.PLAIN,
            if(pl)"Przypomnienie o zadaniu" else "Quest reminder",state.value("title"),due=state.optLong("due")))
            .setCategory(Notification.CATEGORY_REMINDER).setShowWhen(true).setWhen(time).setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setContentIntent(open).setAutoCancel(true).build()
        nm.notify(key,23,notification)
    }
}
