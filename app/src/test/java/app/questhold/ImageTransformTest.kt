// Gesture recognition needs a touch surface. These checks start with pan and zoom deltas.
package app.questhold

import org.junit.Assert.*
import org.junit.Test

class ImageTransformTest {
    @Test fun zoomAroundFingerAndReset() {
        val zoomed=ImageTransform().move(200,200,1f,2f,50f,80f)
        assertEquals(ImageTransform(2f,50f,20f),zoomed)
        assertEquals(ImageTransform(),zoomed.move(200,200,1f,.3f,100f,100f))
    }
    @Test fun clampToVisibleContentAndZoomLimit() {
        val start=ImageTransform()
        assertEquals(ImageTransform(2f,100f,0f),start.move(200,400,2f,2f,100f,200f,600f,500f))
        assertEquals(ImageTransform(5f,0f,-400f),start.move(600,200,.5f,9f,300f,100f,-900f,-900f))
    }
}
