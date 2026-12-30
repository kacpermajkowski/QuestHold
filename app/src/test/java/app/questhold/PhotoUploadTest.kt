// Vendor camera codecs need device images. These checks operate on dimensions.
package app.questhold

import org.junit.Assert.*
import org.junit.Test

class PhotoUploadTest {
    @Test fun preserveAspectAndAvoidUpscaling() {
        assertEquals(1920 to 1440,photoDimensions(4032,3024))
        assertEquals(1440 to 1920,photoDimensions(3024,4032))
        assertEquals(256 to 128,photoDimensions(256,128))
        assertEquals(1920 to 1,photoDimensions(100000,1))
    }
}
