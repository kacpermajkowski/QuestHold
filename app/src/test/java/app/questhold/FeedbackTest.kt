// Screenshots and delivery outcomes are injected because Android capture services and the hosted inbox are external.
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
        f.send { throw java.io.IOException() }
        assertEquals(ReportProblem.SEND,f.problem)
        assertEquals(ReportPage.FORM,f.page)
        assertEquals("It came back",f.text)
        f.close()
        assertEquals("It came back",f.text)
    }
    @Test fun reportLimitPreservesTheDraftAndItsIdentifierForALaterAttempt()=runBlocking {
        val form=Feedback(app)
        form.open(ReportPlace.CHAT)
        form.text="  Łódź 🌿  "
        var first=""
        form.send { first=it.id;throw IllegalStateException("report limit") }
        assertEquals(ReportProblem.LIMIT,form.problem)
        assertEquals("  Łódź 🌿  ",form.text)
        assertFalse(form.sending)
        form.send {
            assertEquals(first,it.id)
            assertEquals("Łódź 🌿",it.text)
        }
        assertEquals(ReportPage.THANKS,form.page)
        assertNull(form.problem)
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
        assertEquals(ReportPage.THANKS,f.page)
        f.close()
        assertNull(f.page)
        assertNull(f.picture)
        assertTrue(f.circle.isEmpty())
    }
    @Test fun aRepeatedReportKeepsItsIdAndTheNextOneIsNew()=runBlocking {
        val f=Feedback(app)
        val ids=mutableListOf<String>()
        f.open(ReportPlace.BOARD)
        f.text="One"
        f.send { ids.add(it.id);throw IllegalStateException("report limit") }
        assertEquals(ReportProblem.LIMIT,f.problem)
        f.send { ids.add(it.id) }
        f.open(ReportPlace.BOARD)
        f.text="Two"
        f.send { ids.add(it.id) }
        assertEquals(ids[0],ids[1])
        assertNotEquals(ids[1],ids[2])
    }
    @Test fun aFailureAfterClosingBringsTheFormBack()=runBlocking {
        val f=Feedback(app)
        f.open(ReportPlace.BOARD)
        f.text="One"
        f.send { f.close();throw java.io.IOException() }
        assertEquals(ReportPage.FORM,f.page)
        assertEquals(ReportProblem.SEND,f.problem)
        assertEquals("One",f.text)
    }
    // The page "What is shared" lists exactly these.
    @Test fun aReportHasOnlyWhatThePageSays() {
        val body=reportBody(Report("id",true,ReportPlace.CHAT,"Text",null),"Ola","pl","log")
        assertEquals(setOf("id","kind","place","text","name","phone","android","app","language","logs"),body.keys().asSequence().toSet())
        assertEquals(listOf("idea","chat","Text","Ola","pl","log"),listOf("kind","place","text","name","language","logs").map(body::getString))
        assertEquals(body.keys().asSequence().toSet()+"picture",reportBody(Report("id",false,ReportPlace.CHAT,"",shot()),"Ola","pl","").keys().asSequence().toSet())
    }
    @Test fun aLargePictureIsMadeToFit() {
        val random=java.util.Random(1)
        val noise=Bitmap.createBitmap(IntArray(3000*3000) { random.nextInt() or (0xff shl 24) },3000,3000,Bitmap.Config.ARGB_8888)
        val bytes=noise.forReport()
        assertTrue(bytes.size<=REPORT_PICTURE)
        assertEquals(listOf(0xff,0xd8,0xff),bytes.take(3).map { it.toInt() and 0xff })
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

    @Test fun leavingTheAnnotationPageKeepsTheDraftUntilThePictureIsRemoved() {
        val form=Feedback(app)
        form.open(ReportPlace.HOUSE)
        form.text="A draft"
        val image=shot()
        form.attach(image)
        form.mark()
        form.circle.add(Offset(.1f,.2f))
        form.close()
        assertEquals(ReportPage.FORM,form.page)
        assertSame(image,form.picture)
        form.removePicture()
        assertTrue(form.circle.isEmpty())
        assertNull(form.picture)
        assertEquals("A draft",form.text)
    }

    @Test fun cancelledSendKeepsItsDraftAndIgnoresDuplicateSubmissions()=runBlocking {
        val form=Feedback(app)
        form.open(ReportPlace.BOARD)
        form.text="  "
        form.send { fail("Empty report") }
        form.text="  Try again  "
        try {
            form.send { report ->
                assertEquals("Try again",report.text)
                assertFalse(form.ready)
                form.send { fail("Duplicate report") }
                throw kotlinx.coroutines.CancellationException()
            }
            fail("Cancellation swallowed")
        } catch (_:kotlinx.coroutines.CancellationException) {
            assertTrue(form.ready)
            assertFalse(form.sending)
            assertNull(form.problem)
            assertEquals("  Try again  ",form.text)
        }
    }

    @Test fun closingAPictureOnlyReportDuringAFailedSendPreservesItForRetry()=runBlocking {
        val form=Feedback(app)
        val image=shot()
        form.offer(image,ReportPlace.CHAT)
        form.accept(true)
        form.circle.addAll(listOf(Offset(.1f,.2f),Offset(.3f,.4f)))
        var firstId=""
        form.send {
            firstId=it.id
            form.close()
            // A second screenshot can arrive while the first is still being delivered.
            form.offer(shot(),ReportPlace.BOARD)
            assertNull(form.page)
            throw java.io.IOException()
        }
        assertSame(image,form.picture)
        assertEquals(2,form.circle.size)
        assertTrue(form.ready)
        assertEquals(ReportPage.FORM,form.page)
        form.send {
            assertEquals(firstId,it.id)
            assertTrue(it.idea)
            assertNotNull(it.picture)
        }
        assertEquals(ReportPage.THANKS,form.page)
        assertNull(form.picture)
        assertFalse(form.idea)
    }

    @Test fun replacingAnAnnotatedPictureDoesNotSendTheOldMarks()=runBlocking {
        val form=Feedback(app)
        form.open(ReportPlace.HOUSE)
        form.attach(shot())
        form.circle.addAll(listOf(Offset(.2f,.5f),Offset(.8f,.5f)))
        val replacement=shot()
        form.attach(replacement)
        form.send { assertSame(replacement,it.picture) }
        assertEquals(ReportPage.THANKS,form.page)
    }
}
