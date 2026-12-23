package app.questhold

import org.junit.Assert.*
import org.junit.Test

class DurationFieldTest {
    @Test fun storedMinutesOpenInTheirLargestExactUnit() {
        assertEquals(DAY,naturalUnit("2880"))
        assertEquals(HOUR,naturalUnit("120"))
        assertEquals(1L,naturalUnit("90"))
        assertEquals(1L,naturalUnit(""))
        assertEquals(1L,naturalUnit("0"))
    }
    @Test fun unitNeverHidesMinutes() {
        assertEquals(HOUR,durationUnit("180",HOUR))
        assertEquals(1L,durationUnit("15",HOUR))
        assertEquals(DAY,durationUnit("",DAY))
    }
    @Test fun amountsBecomeMinutesWithinTheLimit() {
        assertEquals("120",durationMinutes("2",HOUR))
        assertEquals("2880",durationMinutes("2 d",DAY))
        assertEquals("",durationMinutes("",DAY))
        assertEquals("999999",durationMinutes("999999",1))
        assertNull(durationMinutes("700",DAY))
    }
}
