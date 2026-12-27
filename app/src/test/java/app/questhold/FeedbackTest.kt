package app.questhold

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],application=Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FeedbackTest {
    private val app get()=RuntimeEnvironment.getApplication()
    private fun shot()=Bitmap.createBitmap(100,200,Bitmap.Config.ARGB_8888)

    @Test fun aReportThatWasNotSentStays()=runBlocking {
        val f=Feedback(app)
        f.open(ReportPlace.BOARD)
        f.text="It came back"
        f.send()
        assertEquals(ReportProblem.SEND,f.problem)
        assertEquals(ReportPage.FORM,f.page)
        assertEquals("It came back",f.text)
        f.close()
        assertEquals("It came back",f.text)
    }
    @Test fun aSentReportHasTheCircleAndIsForgotten()=runBlocking {
        val f=Feedback(app)
        f.offer(shot(),ReportPlace.CHAT)
        f.accept(true)
        f.circle.addAll(listOf(Offset(.2f,.5f),Offset(.8f,.5f),Offset(.8f,.5f)))
        var sent:Report?=null
        f.send { sent=it }
        assertTrue(sent!!.idea)
        assertEquals(ReportPlace.CHAT,sent!!.place)
        assertNotEquals(0,sent!!.picture!!.getPixel(50,100))
        assertEquals(0,sent!!.picture!!.getPixel(50,20))
        assertNull(f.page)
        assertNull(f.picture)
        assertTrue(f.circle.isEmpty())
    }
    @Test fun turningTheOfferOffIsSavedAndCanBeUndone() {
        val f=Feedback(app)
        f.offer(shot(),ReportPlace.BOARD)
        f.turnOff()
        assertEquals(ReportPage.TURNED_OFF,f.page)
        assertFalse(Feedback(app).offers)
        f.undoTurnOff()
        assertEquals(ReportPage.OFFER,f.page)
        assertTrue(Feedback(app).offers)
        f.close()
        assertNull(f.picture)
    }
}
