package app.questhold

import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

// The first start. Everyone goes through it once on each phone, also people who had a profile before it existed.
internal enum class IntroStep { WELCOME, NOTIFY, DEVICES, FINISH, GIVE, ADD, START, DONE }
// What covers the app. REFUSED also comes back later, whenever notifications are off.
internal enum class IntroCard { WELCOME, NOTIFY, REFUSED, DEVICES, FINISH, GIVE, ADD, START }

// "first" is true for someone without a House and without an invitation that waits. Only they get the last card.
internal fun IntroStep.next(first:Boolean)=when(this) {
    IntroStep.ADD,IntroStep.START,IntroStep.DONE -> if(this==IntroStep.ADD && first)IntroStep.START else IntroStep.DONE
    else -> IntroStep.values()[ordinal+1]
}
// Leaves out all the practice.
internal fun IntroStep.skip(first:Boolean)=if(this in IntroStep.FINISH..IntroStep.ADD)IntroStep.ADD.next(first) else this
internal fun IntroStep.back()=if(this==IntroStep.WELCOME || this==IntroStep.DONE)null else IntroStep.values()[ordinal-1]

// Null shows the app. "asks" is false before Android 13, where only the settings can turn notifications on.
internal fun introCard(step:IntroStep,named:Boolean,notified:Boolean,refused:Boolean,asks:Boolean)=when {
    !named || step==IntroStep.WELCOME -> IntroCard.WELCOME
    !notified -> if(step==IntroStep.NOTIFY && asks && !refused)IntroCard.NOTIFY else IntroCard.REFUSED
    step==IntroStep.DONE -> null
    else -> IntroCard.valueOf(step.name)
}

// The progress is kept on this phone only.
internal class Introduction(private val prefs:SharedPreferences) {
    private var kept by mutableStateOf(IntroStep.values().find { it.name==prefs.getString(STEP,"") } ?: IntroStep.WELCOME)
    var step:IntroStep
        get()=kept
        private set(value) {
            kept=value
            prefs.edit().putString(STEP,value.name).apply()
            if(value==IntroStep.DONE)invite=""
        }
    var refused by mutableStateOf(false)
    // A link opened before the end, kept in case the app is closed until then.
    var invite:String
        get()=prefs.getString(INVITE,"").orEmpty()
        set(value) { prefs.edit().apply { if(value.isEmpty())remove(INVITE) else putString(INVITE,value) }.apply() }
    // The person has a profile, a new one or one from a linked phone.
    fun named() { if(step==IntroStep.WELCOME)step=IntroStep.NOTIFY }
    fun notified() { refused=false;if(step==IntroStep.NOTIFY)step=IntroStep.DEVICES }
    fun next(first:Boolean) { step=step.next(first) }
    fun skip(first:Boolean) { step=step.skip(first) }
    fun back() { step.back()?.let { step=it } }
    fun finish() { step=IntroStep.DONE }
    companion object { const val STEP="introduction";private const val INVITE="introductionInvite" }
}
