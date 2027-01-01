package app.questhold

import android.annotation.SuppressLint
import android.app.*
import android.content.*
import android.media.AudioAttributes
import android.net.Uri
import android.provider.Settings
import kotlinx.coroutines.*
import org.json.JSONObject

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
