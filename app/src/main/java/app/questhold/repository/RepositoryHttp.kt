package app.questhold

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

internal class RepositoryHttp(
    private val endpoint: String,
    private val version: Int,
    private val openConnection: (URL) -> HttpURLConnection,
    private val connected: () -> Boolean,
    private val local: JSONObject,
    private val save: () -> Unit,
) {
    // After a refusal nothing more is sent. The next start asks once again.
    private var frozen=false
    val outdated get()=frozen || local.has("refused") && local.optInt("refused")==version
    fun post(path:String, body:JSONObject, token:String? = null): JSONObject {
        if(frozen) throw UpdateRequired().also(Diagnostics::skip)
        if(!connected()) {
            Diagnostics.note(Trace.OFFLINE)
            throw IOException("Offline").also(Diagnostics::skip)
        }
        var status=0
        val url = URL(endpoint + path)
        val conn = openConnection(url)
        try {
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 10000
            conn.readTimeout = 15000
            conn.requestMethod = "POST"
            conn.setRequestProperty("apikey",BuildConfig.SUPABASE_PUBLISHABLE_KEY)
            conn.setRequestProperty("Content-Type","application/json")
            conn.setRequestProperty("X-QuestHold-Version",version.toString())
            if(token != null) conn.setRequestProperty("Authorization","Bearer $token")
            conn.doOutput = true
            conn.outputStream.use { it.write(body.toString().toByteArray()) }
            status=conn.responseCode
            if(conn.responseCode==426) {
                frozen=true
                local.put("refused",version)
                save()
                throw UpdateRequired()
            }
            if(conn.responseCode>=500 || conn.responseCode in setOf(408,429)) throw IOException("Temporary failure")
            if(conn.responseCode==401 && token!=null) {
                // Refresh the session before the next request.
                local.put("until",0)
                save()
                throw SessionExpired()
            }
            if(conn.responseCode !in 200..299) {
                val message = conn.errorStream?.bufferedReader()?.use { it.readText() }
                throw IllegalStateException(runCatching { JSONObject(message ?: "{}").optString("message") }.getOrDefault(""))
            }
            // Signing in does not check the version.
            if(local.has("refused") && path.startsWith("/rest/")) { local.remove("refused");save() }
            return JSONObject(conn.inputStream.bufferedReader().use { it.readText() }.ifBlank { "{}" })
        } catch(e:Exception) {
            Diagnostics.request(path,body,status,e)
            throw e
        } finally { conn.disconnect() }
    }
}
