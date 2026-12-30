// Permission dialogs belong to Android and cannot be driven by the onboarding state model.
package app.questhold

import android.content.Context
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
class IntroductionTest {
    private val prefs=RuntimeEnvironment.getApplication().getSharedPreferences("intro-test",Context.MODE_PRIVATE)
    private fun card(step:IntroStep,named:Boolean=true,notified:Boolean=true,refused:Boolean=false,asks:Boolean=true)=introCard(step,named,notified,refused,asks)

    @Test fun lastCardIsOnlyForPeopleWithoutAHouse() {
        fun way(first:Boolean)=generateSequence(IntroStep.WELCOME) { if(it==IntroStep.DONE)null else it.next(first) }.toList()
        assertEquals(IntroStep.values().toList(),way(true))
        assertEquals(IntroStep.values().toList()-IntroStep.START,way(false))
        // A House that arrives while the last card is open ends it.
        assertEquals(IntroStep.DONE,IntroStep.START.next(false))
    }
    @Test fun skipLeavesOutAllPracticeAndNothingElse() {
        for(step in listOf(IntroStep.FINISH,IntroStep.GIVE,IntroStep.ADD)) {
            assertEquals(IntroStep.START,step.skip(true))
            assertEquals(IntroStep.DONE,step.skip(false))
        }
        for(step in IntroStep.values().toList()-listOf(IntroStep.FINISH,IntroStep.GIVE,IntroStep.ADD))assertEquals(step,step.skip(true))
    }
    @Test fun backGoesOneCardBack() {
        assertNull(IntroStep.WELCOME.back())
        assertNull(IntroStep.DONE.back())
        assertEquals(IntroStep.WELCOME,IntroStep.NOTIFY.back())
        assertEquals(IntroStep.ADD,IntroStep.START.back())
    }
    @Test fun nobodyUsesTheAppWithoutNotifications() {
        assertNull(card(IntroStep.DONE))
        for(step in IntroStep.values().drop(2))assertEquals(IntroCard.REFUSED,card(step,notified=false))
        assertEquals(IntroCard.NOTIFY,card(IntroStep.NOTIFY,notified=false))
        assertEquals(IntroCard.REFUSED,card(IntroStep.NOTIFY,notified=false,refused=true))
        // Before Android 13 there is no dialog, so only the settings help.
        assertEquals(IntroCard.REFUSED,card(IntroStep.NOTIFY,notified=false,asks=false))
        assertEquals(IntroCard.NOTIFY,card(IntroStep.NOTIFY,asks=false))
        // The profile comes first.
        assertEquals(IntroCard.WELCOME,card(IntroStep.WELCOME,notified=false))
        assertEquals(IntroCard.WELCOME,card(IntroStep.DONE,named=false))
    }
    @Test fun unknownProgressStartsSafelyAndBackKeepsThePendingInvitation() {
        prefs.edit().putString(Introduction.STEP,"unknown").commit()
        val intro=Introduction(prefs)
        assertEquals(IntroStep.WELCOME,intro.step)
        intro.invite="invitation"
        intro.named()
        intro.notified()
        intro.next(true)
        intro.skip(true)
        assertEquals(IntroStep.START,intro.step)
        intro.back()
        val restored=Introduction(prefs)
        assertEquals(IntroStep.ADD,restored.step)
        assertEquals("invitation",restored.invite)
        restored.finish()
        restored.back()
        assertEquals(IntroStep.DONE,restored.step)
        assertEquals("",Introduction(prefs).invite)
    }

    @Test fun progressSurvivesARestart() {
        val first=Introduction(prefs)
        assertEquals(IntroStep.WELCOME,first.step)
        first.invite="questhold://join/1"
        first.named()
        assertEquals(IntroStep.NOTIFY,Introduction(prefs).step)
        first.refused=true
        first.notified()
        assertFalse(first.refused)
        first.next(true)
        val again=Introduction(prefs)
        assertEquals(IntroStep.FINISH,again.step)
        assertEquals("questhold://join/1",again.invite)
        // Turning notifications off and on again later does not move anyone.
        again.notified();again.named()
        assertEquals(IntroStep.FINISH,again.step)
        again.skip(false)
        assertEquals(IntroStep.DONE,Introduction(prefs).step)
        assertEquals("",Introduction(prefs).invite)
    }
}
