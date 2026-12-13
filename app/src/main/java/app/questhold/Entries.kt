package app.questhold

import org.json.JSONObject
import java.util.UUID

data class Entry(val row:JSONObject,val clear:JSONObject?,val secret:ByteArray?) {
    val id=row.getString("id")
    val kind=row.getString("kind")
    val state=row.getString("state")
    val closed=state !in listOf("active","review","running")
    val giver=row.value("giver")
    val recipient=row.value("recipient")
    val cfg=row.getJSONObject("config")
    val title=clear?.value(if(row.value("parent").isBlank())"title" else kind).orEmpty()
}
fun Channel.game(op:String,id:String="",args:JSONObject=JSONObject()):JSONObject {
    if(id.isNotBlank()) args.put("id",id)
    return rpc("game",op,args)
}
fun Channel.storeEntry(args:JSONObject,clear:JSONObject,id:String) {
    val ref=id.ifBlank {UUID.randomUUID().toString()}
    val visibility=args.value("visibility")
    val group=directory()
    val audience=args.value("role")
    val keep=setOf(group.value("keeper"),args.value("giver"),args.value("recipient"))
    val targets=group.rows("devices").filter {
        visibility=="all" || it.value("owner") in keep || (visibility=="role" && audience in it.strings("roles"))
    }
    val source=JSONObject(crypto.bundle)
    val payload=crypto.encrypt(h,"entry",ref,clear.toString(),"",targets)
        .put("ref",ref).put("source",source.value("device")).put("key",source.value("identity"))
    val packets=payload.getJSONObject("packets")
    for(recipient in targets) {
        val key=recipient.value("id")
        packets.put(key,JSONObject().put("packet",packets.getString(key)).put("origin",source.value("device")).put("originKey",source.value("identity")))
    }
    game(if(id.isBlank())"new" else "edit",ref,args.put("payload",payload))
}
fun Channel.entries(previous:List<Entry>):List<Entry> {
    val old=previous.associateBy {it.id}
    val directory by lazy {directory().rows("devices")}
    var budget=8
    return game("list").rows("entries").map { row ->
        val data=row.getJSONObject("data")
        val prior=old[row.value("id")]
        val missing=row.strings("missing")
        val same=prior!=null && prior.row.getJSONObject("data").value("signature")==data.value("signature")
        val result=when {
            data.value("packet").isEmpty() -> Entry(row,null,null)
            same && prior?.secret!=null -> Entry(row,prior.clear,prior.secret)
            else -> runCatching {
                val (key,body)=crypto.open(h,data)
                Entry(row,JSONObject(body.getString("text")),key)
            }.getOrElse { Entry(row,null,null) }
        }
        if(result.secret!=null && missing.isNotEmpty() && budget>0) {
            val sig=data.getString("signature")
            val packets=crypto.wrap(directory.filter{it.value("id") in missing},result.secret,sig)
            game("share",result.id,JSONObject().put("signature",sig).put("packets",packets))
            budget--
        }
        result
    }
}
