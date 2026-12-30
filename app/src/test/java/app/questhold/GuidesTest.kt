// Actual control positions require a running activity and are checked in ScreenTest.
package app.questhold

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
class GuidesTest {
    private val prefs get()=RuntimeEnvironment.getApplication().getSharedPreferences("guides",0)

    @Test fun previewLanguageWidthAndTextSizeVaryIndependently() {
        for(lang in listOf("en","pl"))for(width in listOf(320,360))for(scale in listOf(1f,2f)) {
            val name="$lang-dark"+(if(scale==2f)"-large" else "")+(if(width==320)"-narrow" else "")
            for(variant in listOf(name,name.replace("-dark",""))) {
                val device=PreviewVariant(variant)
                assertEquals(lang,device.lang)
                assertEquals("w${width}dp-h800dp-port-xhdpi",device.qualifiers)
                assertEquals(scale,device.fontScale,0f)
            }
        }
    }

    @Test fun onlyUnseenTipsOnScreenOfOnePlaceShow() {
        assertEquals(emptyList<Tip>(),tipsNow(emptySet(),emptySet()))
        // In the order of the guide, whatever the order on screen.
        assertEquals(listOf(Tip.PEOPLE,Tip.MOVE),tipsNow(setOf(Tip.MOVE,Tip.HOST,Tip.PEOPLE),emptySet()))
        assertEquals(listOf(Tip.HOST),tipsNow(setOf(Tip.MOVE,Tip.HOST,Tip.PEOPLE),setOf(Tip.PEOPLE,Tip.MOVE)))
        // A quest that came later brings its own tip.
        assertEquals(listOf(Tip.MOVE),tipsNow(setOf(Tip.PEOPLE,Tip.MOVE),setOf(Tip.PEOPLE)))
        assertEquals(emptyList<Tip>(),tipsNow(setOf(Tip.PEOPLE),setOf(Tip.PEOPLE)))
    }
    @Test fun aStepWhoseControlIsGoneIsLeftOut() {
        val run=GuideRun(listOf(Tip.PEOPLE,Tip.ADD_FOR,Tip.MOVE))
        assertEquals(Tip.MOVE,run.next(setOf(Tip.PEOPLE,Tip.MOVE))?.tip)
        assertTrue(run.next(setOf(Tip.MOVE))!!.last)
        assertNull(run.next(setOf(Tip.PEOPLE)))
    }
    @Test fun skippingEndsOnlyThatPlaceAndIsRemembered() {
        val guides=Guides(prefs)
        guides.start(listOf(Tip.PEOPLE,Tip.ADD_FOR))
        guides.start(listOf(Tip.HOST))
        assertEquals(Tip.PEOPLE,guides.run?.tip)
        guides.skip()
        assertNull(guides.run)
        assertEquals(Tip.of(GuidePlace.QUESTS).toSet(),Guides(prefs).seen)
        // A guide that something else ended comes back.
        guides.start(listOf(Tip.HOST));guides.stop()
        assertFalse(Tip.HOST in Guides(prefs).seen)
        guides.start(listOf(Tip.HOST));guides.next()
        assertTrue(Tip.HOST in Guides(prefs).seen)
        assertFalse(guides.fresh(GuidePlace.HOST));assertTrue(guides.fresh(GuidePlace.FORM))
        guides.reset()
        assertEquals(emptySet<Tip>(),Guides(prefs).seen)
    }
    @Test fun hiddenInterruptedAndResetStepsStayEligibleAfterRestart() {
        prefs.edit().putStringSet(Guides.SEEN,setOf("obsolete",Tip.HOST.name)).commit()
        val guides=Guides(prefs)
        assertEquals(setOf(Tip.HOST),guides.seen)
        guides.start(listOf(Tip.PEOPLE))
        guides.next(read=false)
        assertNull(guides.run)
        assertTrue(Guides(prefs).fresh(GuidePlace.QUESTS))
        guides.start(listOf(Tip.PEOPLE))
        guides.reset()
        assertNull(guides.run)
        assertTrue(Guides(prefs).seen.isEmpty())
    }

    @Test fun theCardStaysOnScreenAndBesideTheControl() {
        fun spot(from:Int,to:Int,height:Int)=cardSpot(10,790,from,to,12,height,170).let { it.top to it.height }
        assertEquals(162 to 200,spot(100,150,200))
        assertEquals(388 to 200,spot(600,650,200))
        // Too high for either side, so its text scrolls.
        assertEquals(362 to 428,spot(300,350,500))
        assertEquals(10 to 428,spot(450,500,500))
        // The control fills the screen.
        assertEquals(590 to 200,spot(60,700,200))
        assertEquals(10 to 200,spot(120,780,200))
    }
    @Test fun everyTipIsShortInBothLanguages() {
        for(tip in Tip.values()) for(text in listOf(tip.pl,tip.en))assertTrue(text,text.length in 8..90 && !text.endsWith("."))
    }

    @Test fun explicitLandscapeSettingsOverrideThePreset() {
        val landscape=PreviewVariant("pl-dark-large-narrow",
            org.json.JSONObject("""{"lang":"en","width":915,"height":412,"font":125}"""))
        assertEquals("en",landscape.lang)
        assertEquals("w915dp-h412dp-land-xhdpi",landscape.qualifiers)
        assertEquals(1.25f,landscape.fontScale,0f)
    }
}
