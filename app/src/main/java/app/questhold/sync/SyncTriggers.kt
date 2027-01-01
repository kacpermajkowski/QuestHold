package app.questhold

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.Job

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
