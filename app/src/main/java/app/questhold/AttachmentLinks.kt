package app.questhold

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

// The routing manifest contains opaque IDs only. Use the same fallback as
// reminder playback and never publish sounds removed from the current rules.
internal fun JSONObject.questFiles(config:JSONObject):Set<String> = buildSet {
    fun include(file:JSONObject?) {
        val id=file?.value("id") ?: return
        if(runCatching { UUID.fromString(id).toString()==id }.getOrDefault(false)) add(id)
    }
    description().forEach { include(it.file) }
    for(rule in config.rows("alarms")) {
        if(rule.value("sound")=="custom")
            include(optJSONObject("sounds")?.optJSONObject(rule.value("id")) ?: optJSONObject("audio"))
    }
}

// Older builds sent the association only inside encrypted content. Batch the
// uploader's discoveries and let the server verify ownership and revision.
internal class LegacyFiles {
    private val pending=JSONArray()
    fun add(kind:String,parent:String,signature:String,file:String) {
        if(runCatching { UUID.fromString(file).toString()==file }.getOrDefault(false))
            pending.put(JSONObject().put("kind",kind).put("parent",parent)
                .put("signature",signature).put("file",file))
    }

    fun register(channel:Channel):Boolean {
        if(pending.length()==0) return true
        return try {
            channel.rpc("files","legacy",JSONObject().put("links",pending))
            true
        } catch(_:java.io.IOException) { false }
    }
}
