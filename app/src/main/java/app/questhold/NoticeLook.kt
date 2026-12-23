package app.questhold

import android.app.Notification
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import java.time.Instant

internal enum class NoticeTone(val ink:Int,val pill:Int) {
    PLAIN(R.color.notice_plain,R.drawable.notice_pill_plain),
    REWARD(R.color.notice_reward,R.drawable.notice_pill_reward),
    PENALTY(R.color.notice_penalty,R.drawable.notice_pill_penalty)
}

// The label says what happened, the text names the item. A deadline adds a countdown.
internal class NoticeLook(val symbol:Int,val tone:NoticeTone,val label:String,val text:String,val person:String="",
                          val picture:Bitmap?=null,val due:Long=0L)

private const val DAY_MS=24*60*60*1000L

// Android keeps its own header, buttons and margins around the custom part.
internal fun Notification.Builder.look(ctx:Context,look:NoticeLook):Notification.Builder {
    val line=listOf(look.text,look.person).filter { it.isNotBlank() }.joinToString(" · ")
    // Watches, cars and the lock screen use the plain texts.
    return setSmallIcon(look.symbol).setColor(ctx.getColor(look.tone.ink)).setContentTitle(look.label).setContentText(line)
        .setStyle(Notification.DecoratedCustomViewStyle())
        .setCustomContentView(views(ctx,R.layout.notice_small,look).apply { setTextViewText(R.id.notice_text,line) })
        .setCustomBigContentView(views(ctx,R.layout.notice_big,look).apply {
            setTextViewText(R.id.notice_text,look.text)
            setInt(R.id.notice_label,"setBackgroundResource",look.tone.pill)
            if(look.person.isNotBlank()) {
                val name=look.person.trim()
                setViewVisibility(R.id.notice_person,View.VISIBLE)
                setTextViewText(R.id.notice_initial,name.substring(0,name.offsetByCodePoints(0,1)).uppercase())
                setTextViewText(R.id.notice_name,name)
            }
            if(look.due>0L) {
                val pl=ctx.usesPolish()
                val left=look.due-System.currentTimeMillis()
                setViewVisibility(R.id.notice_due,View.VISIBLE)
                setTextViewText(R.id.notice_due_text,when {
                    left<=0L -> if(pl)"Po terminie" else "Overdue"
                    left<DAY_MS -> if(pl)"Do terminu" else "Due in"
                    else -> (if(pl)"Termin · " else "Due · ")+localTime(Instant.ofEpochMilli(look.due).toString(),pl)
                })
            }
        })
}

private fun views(ctx:Context,layout:Int,look:NoticeLook)=RemoteViews(ctx.packageName,layout).apply {
    setTextViewText(R.id.notice_label,look.label)
    // Newer versions choose the color when drawing, so it follows a later change of the dark theme.
    if(Build.VERSION.SDK_INT>=31) setColor(R.id.notice_label,"setTextColor",look.tone.ink)
    else setTextColor(R.id.notice_label,ctx.getColor(look.tone.ink))
    if(look.picture!=null) {
        setViewVisibility(R.id.notice_picture,View.VISIBLE)
        setImageViewBitmap(R.id.notice_picture,look.picture)
    }
    val left=look.due-System.currentTimeMillis()
    if(left in 1 until DAY_MS) {
        setViewVisibility(R.id.notice_timer,View.VISIBLE)
        setChronometerCountDown(R.id.notice_timer,true)
        setChronometer(R.id.notice_timer,SystemClock.elapsedRealtime()+left,null,true)
    }
}
