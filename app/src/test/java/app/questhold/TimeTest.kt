// Platform-specific parser behavior on older Android needs those runtimes. These checks run on the JVM.
package app.questhold

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.time.Instant

class TimeTest {
    @Test fun readServerAndLocalTimes() {
        val expected=Instant.ofEpochSecond(1_798_005_600)
        for(text in listOf("2026-12-23T06:00:00+00:00","2026-12-23T06:00:00Z","2026-12-23T07:00:00+01:00"))
            assertEquals(expected,instant(text))
        assertEquals(expected.plusNanos(123_456_000),instant("2026-12-23T06:00:00.123456+00:00"))
    }

    // Java here accepts offsets in Instant.parse, so only the source can show a call that crashes older Android.
    @Test fun neverUseTheParserThatFailsOnOlderAndroid() {
        val sources=File("src/main/java").walk().filter { it.extension=="kt" }.toList()
        assertTrue(sources.size>10)
        val calls=sources.flatMap { file -> file.readLines().filter { Regex("""Instant(\.|::)parse""").containsMatchIn(it.substringBefore("//")) }.map { "${file.name}: ${it.trim()}" } }
        assertEquals(emptyList<String>(),calls)
    }
}
