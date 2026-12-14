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
    private val transfers=mutableMapOf<String,HistoryTransfer>()
    fun run(c:Context,done:()->Unit={}):Job=worker.launch {
        try {
            val remaining=ArrayDeque<String>()
            lock.withLock {
                val repo=repository(c)
                if(!repo.snapshot().linked)return@withLock
                val groups=repo.holds("list",JSONObject()).rows("holds")
                val active=groups.map{it.value("id")}.toSet()
                transfers.keys.retainAll(active)
                Reminders.retain(c,active)
                groups.forEach {
                    val channel=repo.channel(it.value("id"))
                    val latest=channel.directory(25)
                    if(openChat!=channel.h) notifyChat(c,channel,repo.snapshot().lang,latest)
                    channel.restoreFiles(c)
                    val transfer=transfers.getOrPut(channel.h){ HistoryTransfer() }
                    val entries=if(transfer.due(latest) || transfer.pendingEntries) {
                        remaining.addLast(channel.h)
                        val feed=channel.timeline(EventFeed())
                        transfer.pendingEntries=feed.entries.any { e->e.secret!=null && e.row.strings("missing").isNotEmpty() }
                        feed.entries.filterNot { e->e.row.has("revision") }
                    } else channel.entries(emptyList())
                    Reminders.reconcile(c,channel,entries)
                }
            }
            // Yield between bounded batches so opening chat or editing a quest
            // never waits behind the entire history of a large Hold.
            var budget=remaining.size+7
            while(remaining.isNotEmpty() && budget-- > 0) {
                delay(150)
                val h=remaining.removeFirst()
                lock.withLock {
                    val transfer=transfers[h] ?: return@withLock
                    val channel=repository(c).channel(h)
                    if(transfer.step(channel,channel.directory())) remaining.addLast(h)
                }
            }
        } catch(e:CancellationException){throw e}
        catch(_:Exception){ /* Local alarms stay scheduled through network outages. */ }
        finally{done()}
    }

    @SuppressLint("MissingPermission")
    private fun notifyChat(ctx:Context,ch:Channel,language:String,latest:JSONObject) {
        val nm=ctx.getSystemService(NotificationManager::class.java)
        val pending=latest.rows("items").filter { msg ->
            msg.value("packet").isNotBlank() && msg.value("author")!=ch.me &&
                msg.rows("receipts").none {it.value("id")==ch.me}
        }
        if(pending.isEmpty())return
        val states=JSONObject()
        val versions=JSONObject()
        pending.forEach {
            states.put(it.value("id"),"delivered")
            versions.put(it.value("id"),it.getString("signature"))
        }
        ch.action("receipts",args=JSONObject().put("states",states).put("versions",versions))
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
                if(intent.action==Intent.ACTION_BOOT_COMPLETED) Sync.run(c.applicationContext)
            } finally {pending.finish()}
        }
    }
}

object Reminders {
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
        val stale=all.keys().asSequence().filter{all.getJSONObject(it).value("h")==ch.h}.toMutableSet()
        for(e in entries.filter{it.kind=="quest" && !it.closed && it.clear!=null}) {
            for((index,rule) in e.cfg.rows("alarms").withIndex()) {
                if(rule.optBoolean("only") && ch.me!=e.recipient)continue
                val key=e.reminderKey(rule,index)
                stale.remove(key)
                val legacy=fingerprint(e.id+"/"+index+"/"+e.row.getJSONObject("data").value("signature"))
                val previous=all.optJSONObject(key) ?: all.optJSONObject(legacy)
                val now=System.currentTimeMillis()
                val deadline=e.row.value("deadline").takeIf{it!=""}?.let{OffsetDateTime.parse(it).toInstant().toEpochMilli()}
                val delay=rule.optLong("min")*60000L
                val at=if(rule.value("type")=="before") (deadline ?: continue)-delay else now
                val note=e.clear?.optJSONObject("reminderText")?.value(rule.value("id")).orEmpty()
                val title=if(note.isBlank()) e.title else e.title+" · "+note
                val state=JSONObject(rule.toString()).put("h",ch.h).put("quest",e.id).put("title",title).put("when",at)
                    .put("end",if(e.cfg.optBoolean("autoFail"))deadline else null)
                val file=if(rule.value("sound")=="custom")
                    e.clear?.optJSONObject("sounds")?.optJSONObject(rule.value("id")) ?: e.clear?.optJSONObject("audio")
                    else null
                val soundId=file?.value("id").orEmpty()
                if(previous!=null && previous.value("title")==title && previous.value("end")==state.value("end")
                    && previous.has("quest") && previous.value("sound")==rule.value("sound")
                    && previous.optBoolean("loop")==rule.optBoolean("loop")
                    && (rule.value("sound")!="custom" || previous.has("uri") && previous.value("soundId")==soundId)) continue
                if(file!=null) {
                    runCatching {
                        val dir=File(ctx.filesDir,"sounds").apply{mkdirs()}
                        val sound=File(dir,fingerprint(file.value("id")))
                        if(!sound.exists())sound.writeBytes(ch.download(ctx,file))
                        val uri=FileProvider.getUriForFile(ctx,"app.questhold.files",sound)
                        ctx.grantUriPermission("com.android.systemui",uri,Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        ctx.grantUriPermission("android",uri,Intent.FLAG_GRANT_READ_URI_PERMISSION)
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
                if(muted>now)state.put("mutedUntil",muted)
                when {
                    next>now -> plan(ctx,key,next)
                    next>0 || previous==null -> fire(ctx,key,state,previous!=null && lasting && !all.has(legacy))
                }
            }
        }
        stale.forEach{cancel(ctx,it);all.remove(it)}
        if(before!=all.toString()) {
            vault.save(all)
            pruneSounds(ctx,all)
        }
    }
    @Synchronized fun receive(ctx:Context,intent:Intent) {
        val vault=Vault(ctx,"alarms")
        val all=vault.read()
        if(intent.action==Intent.ACTION_BOOT_COMPLETED) {
            all.keys().forEach { key->
                val state=all.getJSONObject(key)
                if(state.value("type")=="lasting" && state.optLong("mutedUntil")<=System.currentTimeMillis())
                    fire(ctx,key,state)
                else if(state.optLong("when")>0) plan(ctx,key,state.getLong("when"))
            }
        } else {
            val key=intent.data?.lastPathSegment ?: return
            val state=all.optJSONObject(key) ?: return
            if(intent.action=="mute") {
                cancel(ctx,key)
                val until=System.currentTimeMillis()+900000L
                state.put("when",until).put("mutedUntil",until)
                plan(ctx,key,until)
            } else fire(ctx,key,state)
        }
        vault.save(all)
    }
    @SuppressLint("MissingPermission")
    private fun fire(ctx:Context,key:String,state:JSONObject,update:Boolean=false) {
        val now=System.currentTimeMillis()
        val nm=ctx.getSystemService(NotificationManager::class.java)
        if(state.optLong("end",Long.MAX_VALUE)<=now){cancel(ctx,key);return}
        if(state.optLong("mutedUntil")>now) {
            plan(ctx,key,state.getLong("mutedUntil"))
            return
        }
        state.remove("mutedUntil")
        val lasting=state.value("type")=="lasting"
        val sound=when(state.value("sound")){
            "quiet"->null
            "custom"->state.value("uri").takeIf{it.isNotBlank()}?.let{Uri.parse(it)}
            else->Settings.System.DEFAULT_NOTIFICATION_URI
        }
        val channel="qh-"+fingerprint(sound.toString()).take(12)
        val spec=NotificationChannel(channel,"QuestHold · "+state.value("sound"),if(sound==null)NotificationManager.IMPORTANCE_LOW else NotificationManager.IMPORTANCE_DEFAULT)
        spec.setSound(sound,AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).build())
        nm.createNotificationChannel(spec)
        val open=PendingIntent.getActivity(ctx,key.hashCode(),Intent(ctx,MainActivity::class.java)
            .setData(Uri.parse("qh-local://quest/$key"))
            .putExtra("hold",state.value("h")).putExtra("quest",state.value("quest")),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val builder=Notification.Builder(ctx,channel).setSmallIcon(R.drawable.mark).setContentTitle("QuestHold")
            .setContentText(state.value("title")).setVisibility(Notification.VISIBILITY_PRIVATE)
            .setOnlyAlertOnce(update).setContentIntent(open).setOngoing(lasting).setAutoCancel(!lasting)
        if(lasting) builder.addAction(Notification.Action.Builder(null,"15 min",pending(ctx,key,"mute")).build())
        val notification=builder.build()
        if(lasting && sound!=null && state.optBoolean("loop"))notification.flags=notification.flags or Notification.FLAG_INSISTENT
        if(nm.areNotificationsEnabled())nm.notify(key,23,notification)
        val next=when {
            !nm.areNotificationsEnabled()->now+900000L
            state.value("type")=="cycle"->now+state.optLong("min").coerceAtLeast(1)*60000L
            lasting && state.has("end")->state.getLong("end")
            else->0L
        }
        state.put("when",next)
        if(next>0)plan(ctx,key,next)
    }
}
