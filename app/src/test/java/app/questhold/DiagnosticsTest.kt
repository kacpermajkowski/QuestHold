// Crash-time persistence is untested because the fixture cannot terminate its own process.
package app.questhold

import android.app.Application
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.net.UnknownHostException
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],application=Application::class)
class DiagnosticsTest {
    private val before=Thread.getDefaultUncaughtExceptionHandler()
    @After fun restore() { Thread.setDefaultUncaughtExceptionHandler(before) }
    private val app get()=RuntimeEnvironment.getApplication()
    private val file get()=app.noBackupFilesDir.resolve("diagnostics.log")
    private fun store(limit:Int=48_000,now:()->Instant={ Instant.parse("2026-01-01T10:00:00Z") })=
        LogStore(File.createTempFile("log",".txt").apply { delete() },limit,now)

    private val secrets=listOf("Buy a ring","Ola Nowak","hello from chat","0123456789abcdef0123456789abcdef","eyJhbGciOi.token","sb_secret_key",
        "3f2b8c1e-1111-4222-8333-444455556666","example.supabase.co")
    private fun assertPrivate(log:String) { for(secret in secrets) assertFalse("$secret in $log",secret in log) }

    @Test fun nothingPrivateGetsIntoTheLog() {
        Diagnostics.start(app)
        val all=secrets.joinToString(" ")
        val body=JSONObject().put("op","commit").put("refresh_token",all).put("args",JSONObject().put("kind","game").put("command","new")
            .put("h",secrets[6]).put("data",JSONObject().put("title",all)).put("code",secrets[3]))
        val url="https://example.supabase.co/rest/v1/rpc/qh_sync?token=eyJhbGciOi.token"
        for(status in listOf(0,200,400,401,503)) for(problem in listOf(IOException(all),IllegalStateException(all),IllegalStateException("permission $all"),
            IllegalStateException("no rows $all"),UnknownHostException(all))) Diagnostics.request(url,body,status,problem)
        // Even an operation that holds private text is left out, because it is not one plain word.
        for(secret in secrets) Diagnostics.request("/$secret",JSONObject().put("op",secret),400,IllegalStateException(secret))
        Diagnostics.failure(Trace.ACTION,IllegalArgumentException(all,org.json.JSONException(all)))
        Diagnostics.note(screenTrace(secrets[6],"role:"+secrets[6],false))
        Diagnostics.note(screenTrace(secrets[6],secrets[0],false))
        val seen=mutableListOf<Throwable>()
        Thread.setDefaultUncaughtExceptionHandler { _,e -> seen.add(e) }
        Diagnostics.start(app)
        Thread.getDefaultUncaughtExceptionHandler()!!.uncaughtException(Thread(null,{},all),RuntimeException(all,IllegalStateException(all)))
        val log=Diagnostics.read()
        assertPrivate(log)
        assertPrivate(file.readText())
        assertEquals(1,seen.size)
        for(part in listOf("request qh_sync commit game new: 400 permission","400 no rows","400 other","screen roles","screen other","failed action: java.lang.IllegalArgumentException",
            "CRASH java.lang.RuntimeException","caused by java.lang.IllegalStateException","app.questhold.DiagnosticsTest")) assertTrue("$part in $log",part in log)
        // A new process finds the crash.
        assertTrue("CRASH" in LogStore(file).read())
    }
    @Test fun onlyKnownRefusalsAreKept() {
        assertEquals("quest changed",refusalCode("quest changed"))
        assertEquals("permission",refusalCode("permission penalty"))
        assertEquals("other",refusalCode("invalid input syntax for type uuid: \"Ola\""))
        assertEquals("other",refusalCode(""))
    }
    @Test fun aFailedRequestIsNotWrittenTwice() {
        Diagnostics.start(app)
        val problem=IOException("x")
        Diagnostics.request("/rest/v1/rpc/qh_board",JSONObject().put("op","list"),503,problem)
        Diagnostics.failure(Trace.UPDATE,problem)
        assertTrue("request qh_board list: 503" in Diagnostics.read())
        assertFalse("failed update" in Diagnostics.read())
    }
    @Test fun repeatsShareOneLine() {
        var minute=0
        val log=store { Instant.parse("2026-01-01T10:00:00Z").plusSeconds(60L*minute++) }
        repeat(4) { log.add("no connection") }
        assertEquals("2026-01-01T10:00:00Z no connection\n  … 3 more, the last at 2026-01-01T10:03:00Z\n",log.read())
        log.add("screen chat")
        assertEquals(3,log.read().trim().lines().size)
        assertTrue(log.read().endsWith("10:04:00Z screen chat\n"))
    }
    @Test fun theOldestLinesGoWhenTheLogIsFull() {
        val log=store(limit=4000)
        repeat(1000) { log.add("line $it") }
        val lines=log.read().trim().lines()
        assertTrue(log.read().length<=4000)
        assertTrue(lines.last().endsWith("line 999"))
        assertTrue(lines.size>20)
        assertTrue(lines.all { it.matches(Regex("2026-01-01T10:00:00Z line \\d+")) })
    }
}
