package app.questhold

import org.json.JSONObject

// A missing or null field reads as an empty string.
internal fun JSONObject.value(key:String)=if(isNull(key)) "" else getString(key)
internal fun JSONObject.strings(key:String):Set<String> {
    val array=optJSONArray(key) ?: return emptySet()
    return (0 until array.length()).map { array.getString(it) }.toSet()
}
internal fun JSONObject.rows(key:String):List<JSONObject> {
    val items=optJSONArray(key) ?: return emptyList()
    return List(items.length()) { items.getJSONObject(it) }
}
internal fun JSONObject.pick(vararg keys:String)=JSONObject().also { copy -> keys.forEach { copy.put(it,get(it)) } }
