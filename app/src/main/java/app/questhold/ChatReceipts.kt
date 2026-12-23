package app.questhold

import org.json.JSONObject

internal data class ReceiptGroups(val seen:List<JSONObject>,val deliveredOnly:List<JSONObject>)

internal data class ReplyTarget(val id:String,val role:String) {
    fun source(letters:List<Letter>,keeper:Boolean,opened:Set<String>):Letter? =
        letters.firstOrNull { it.id==id && it.role==role && it.payload!=null &&
            (!keeper || role.isBlank() || role in opened) }
}

internal fun Letter.receiptGroups(query:String):ReceiptGroups {
    val term=query.trim()
    val (seen,delivered)=receipts.filter { it.value("name").contains(term,ignoreCase=true) }
        .sortedWith(compareByDescending<JSONObject> { it.optBoolean("keeper") }
            .thenBy { it.value("name").lowercase() }.thenBy { it.value("id") })
        .partition { it.optBoolean("seen") }
    return ReceiptGroups(seen,delivered)
}

// Match the visible row to its rendered revision, never to a later network response.
internal fun Letter.readVersion(me:String,keeper:Boolean,opened:Set<String>):String? {
    if(payload==null || raw.optBoolean("system") || !raw.optBoolean("access")) return null
    if(keeper && role.isNotBlank() && role !in opened) return null
    if(receipts.any { it.value("id")==me && it.optBoolean("seen") }) return null
    return raw.value("signature").takeIf { it.isNotBlank() }
}

internal fun Channel.acknowledgeReads(reads:Map<String,String>) {
    if(reads.isEmpty())return
    val states=JSONObject()
    val versions=JSONObject()
    reads.forEach { (id,signature) ->
        states.put(id,"read")
        versions.put(id,signature)
    }
    action("receipts",args=JSONObject().put("states",states).put("versions",versions))
}
