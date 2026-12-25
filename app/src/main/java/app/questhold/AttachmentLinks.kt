package app.questhold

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
