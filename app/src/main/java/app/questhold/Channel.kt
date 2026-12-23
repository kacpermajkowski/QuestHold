package app.questhold

import org.json.JSONObject
import java.util.UUID

data class Letter(val raw:JSONObject,val payload:JSONObject?,val key:ByteArray?) {
    val id=raw.getString("id")
    internal val sticker=Sticker.find(payload?.value("sticker"))
    val text=payload?.value("text").orEmpty()
    val caption=if(sticker!=null) payload?.value("caption").orEmpty() else text
    fun summary(pl:Boolean):String=caption.ifBlank {
        sticker?.label(pl) ?: payload?.optJSONObject("file")?.let { fileTitle(it,pl) }.orEmpty()
    }
    val role=raw.value("role").takeUnless {raw.optBoolean("defaultAudience")}.orEmpty()
    val receipts=raw.rows("receipts")
    val author=raw.value("author")
    internal val sentAt by lazy { java.time.OffsetDateTime.parse(raw.getString("sent")).toInstant() }
}

internal const val CHAT_WINDOW=60

class Channel(val h:String,val crypto:ChatCrypto,val me:String,
              internal val submit:(String,String,JSONObject,JSONObject)->JSONObject,
              // Reads the lists on this device. Shares no keys and registers no files.
              internal val saved:Boolean=false,val rpc:(String,String,JSONObject)->JSONObject) {
    fun action(op:String,id:String="",args:JSONObject=JSONObject()):JSONObject {
        if(id.isNotBlank()) args.put("id",id)
        return rpc("chat",op,args)
    }
    fun directory(limit:Int=1)=action("list",args=JSONObject().put("limit",limit))
    // Chat and background sync share one cached page. A smaller read would shorten offline history.
    fun recent()=directory(CHAT_WINDOW)
    fun send(scope:String,text:String,reply:String,edit:String,file:JSONObject?=null,sticker:String?=null)=
        send(edit.ifEmpty { UUID.randomUUID().toString() },edit.isNotEmpty(),
            JSONObject().put("role",scope).put("text",text).put("reply",reply).put("file",file).put("sticker",sticker))
    fun send(id:String,edit:Boolean,note:JSONObject)=submit("chat",if(edit)"edit" else "send",compose(id,note),note)
    // Encrypts for the current audience. A queued message repeats this if the audience changed while it waited.
    internal fun compose(id:String,note:JSONObject):JSONObject {
        val scope=note.value("role")
        val file=note.optJSONObject("file")
        val directory=directory()
        val targets=crypto.recipients(directory,scope)
        val routed=file?.let { JSONObject(it.toString()).put("routed",true) }
        val data=crypto.encrypt(h,scope,id,note.value("text"),note.value("reply"),targets,routed,
            directory.value("epoch"),note.value("sticker").ifEmpty { null })
        if(file!=null) data.put("fileId",file.getString("id"))
        return data
    }
    fun inbox(previous:List<Letter>,limit:Int,opened:Set<String>,
              before:ChatCursor?=null,expectedEpoch:String?=null):List<Letter> {
        val data=if(before==null) directory(limit) else olderPage(before,limit)
        if(expectedEpoch!=null) check(data.value("epoch")==expectedEpoch) { "History changed" }
        val old=previous.associateBy { it.id }
        val delivered=mutableMapOf<String,String>()
        var budget=if(saved) 0 else 8
        val rows=data.rows("items").toMutableList()
        while(rows.size>=500 && rows.size<limit) {
            val cursor=rows.last()
            val count=minOf(500,limit-rows.size)
            val page=olderPage(ChatCursor(cursor),count).rows("items")
            if(page.isEmpty() || page.first().value("id")==rows.first().value("id")) break
            rows.addAll(page)
            if(page.size<count) break
        }
        val legacy=LegacyFiles()
        val messages=rows.map { source ->
            // The repository caches these rows. Annotate copies so an unchanged response still matches.
            val row=JSONObject(source,source.keys().asSequence().toList().toTypedArray())
            val id=row.getString("id")
            row.put("epoch",data.value("epoch"))
            val role=row.value("role")
            val prior=old[id]
            val allowed=row.optBoolean("access") && row.value("packet").isNotBlank()
            val defaultAudience=role.isNotEmpty() && role==data.value("defaultRole")
            if(defaultAudience) row.put("defaultAudience",true)
            val hidden=role.isNotEmpty() && !defaultAudience && data.value("keeper")==me && role !in opened
            if(allowed && row.rows("receipts").none { it.value("id")==me }) delivered[id]=row.getString("signature")
            if(!allowed || hidden) return@map Letter(row,null,null)
            val (key,body)=if(prior?.key!=null && prior.raw.value("signature")==row.value("signature"))
                prior.key to prior.payload else runCatching { crypto.open(h,row) }.onFailure { reportLost(row,it) }.getOrNull() ?: return@map Letter(row,null,null)
            if(row.value("author")==me && (prior?.raw?.value("signature")!=row.value("signature") ||
                    !prior.raw.optBoolean("fileLinked"))) {
                body?.optJSONObject("file")?.takeUnless { it.optBoolean("routed") }?.let {
                    legacy.add("chat",id,row.value("signature"),it.value("id"))
                }
            }
            if(budget>0) {
                val covered=row.strings("covered")
                val missing=crypto.recipients(data,role).filter { it.value("id") !in covered }
                if(missing.isNotEmpty()) {
                    if(row.value("source")==crypto.device) crypto.renewSessions(h,role,missing.map { it.value("id") }.toSet())
                    val signature=row.getString("signature")
                    action("share",id,JSONObject().put("signature",signature).put("packets",crypto.wrap(missing,key,signature)))
                    budget--
                }
            }
            Letter(row,body,key)
        }
        sendReceipts("delivered",delivered)
        if(!saved && legacy.register(this)) {
            messages.filter { it.author==me && it.payload?.has("file")==true }.forEach { it.raw.put("fileLinked",true) }
        }
        return messages
    }

    // The server counts a stored packet as delivered. Discard one that does not open, so the key is shared again.
    private fun reportLost(row:JSONObject,problem:Throwable) {
        val packet=row.value("packet")
        if(problem !is Exception || !packet.startsWith("qh2.") || packet in crypto.reported) return
        try {
            action("lost",row.getString("id"),JSONObject().put("signature",row.getString("signature")))
            crypto.reported.add(packet)
        } catch(_:java.io.IOException) {
        } catch(_:IllegalStateException) { crypto.reported.add(packet) }
    }

    private fun olderPage(cursor:ChatCursor,count:Int):JSONObject {
        val page=action("list",args=JSONObject().put("limit",count)
            .put("before",cursor.sent).put("beforeId",cursor.id))
        if(!page.has("items")) throw java.io.IOException("History requires a connection")
        return page
    }
}

data class ChatCursor(val sent:String,val id:String) {
    constructor(row:JSONObject):this(row.getString("sent"),row.getString("id"))
}
