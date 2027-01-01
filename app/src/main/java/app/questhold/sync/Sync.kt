package app.questhold

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.FirebaseMessaging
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
