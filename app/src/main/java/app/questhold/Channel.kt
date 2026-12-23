package app.questhold

import org.json.JSONObject
import java.util.UUID

data class Letter(val raw:JSONObject,val payload:JSONObject?,val key:ByteArray?) {
    val id=raw.getString("id")
    internal val sticker=Sticker.find(payload?.value("sticker"))
    val text=payload?.value("text").orEmpty()
    val caption=if(sticker!=null) payload?.value("caption").orEmpty() else text
    fun summary(pl:Boolean):String=caption.ifBlank {
        sticker?.label(pl) ?: payload?.optJSONObject("file")?.value("name").orEmpty()
    }
    val role=raw.value("role").takeUnless {raw.optBoolean("defaultAudience")}.orEmpty()
    val receipts=raw.rows("receipts")
    val author=raw.value("author")
}

internal const val CHAT_WINDOW=60

class Channel(val h:String,val crypto:ChatCrypto,val me:String,val rpc:(String,String,JSONObject)->JSONObject) {
    fun action(op:String,id:String="",args:JSONObject=JSONObject()):JSONObject {
        if(id.isNotBlank()) args.put("id",id)
        return rpc("chat",op,args)
    }
    fun directory(limit:Int=1)=action("list",args=JSONObject().put("limit",limit))
    // Chat and background sync share one cached page. A smaller read would shorten offline history.
    fun recent()=directory(CHAT_WINDOW)
    fun send(scope:String,text:String,reply:String,edit:String,file:JSONObject?=null,sticker:String?=null) {
        val directory=directory()
        val targets=crypto.recipients(directory,scope)
        val routed=file?.let { JSONObject(it.toString()).put("routed",true) }
        val data=crypto.encrypt(h,scope,edit.ifEmpty{UUID.randomUUID().toString()},text,reply,targets,routed,
            directory.value("epoch"),sticker)
        if(file!=null) data.put("fileId",file.getString("id"))
        action(if(edit.isBlank()) "send" else "edit",args=data)
    }
    fun inbox(previous:List<Letter>,limit:Int,opened:Set<String>,visible:Set<String>,
              before:ChatCursor?=null,expectedEpoch:String?=null):List<Letter> {
        val data=if(before==null) directory(limit) else olderPage(before,limit)
        if(expectedEpoch!=null) check(data.value("epoch")==expectedEpoch) { "History changed" }
        val old=previous.associateBy { it.id }
        val states=JSONObject()
        var budget=8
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
            val receipt=row.rows("receipts").find { it.value("id")==me }
            if(allowed && receipt==null) states.put(id,"delivered")
            if(!allowed || hidden) return@map Letter(row,null,null)
            val (key,body)=if(prior?.key!=null && prior.raw.value("signature")==row.value("signature"))
                prior.key to prior.payload else runCatching { crypto.open(h,row) }.getOrNull() ?: return@map Letter(row,null,null)
            if(row.value("author")==me && (prior?.raw?.value("signature")!=row.value("signature") ||
                    !prior.raw.optBoolean("fileLinked"))) {
                body?.optJSONObject("file")?.takeUnless { it.optBoolean("routed") }?.let {
                    legacy.add("chat",id,row.value("signature"),it.value("id"))
                }
            }
            if(id in visible && prior?.payload!=null && prior.raw.value("signature")==row.value("signature")
                && receipt?.optBoolean("seen")!=true) states.put(id,"read")
            if(budget>0) {
                val covered=row.strings("covered")
                val missing=crypto.recipients(data,role).filter { it.value("id") !in covered }
                if(missing.isNotEmpty()) {
                    val signature=row.getString("signature")
                    action("share",id,JSONObject().put("signature",signature).put("packets",crypto.wrap(missing,key,signature)))
                    budget--
                }
            }
            Letter(row,body,key)
        }
        if(states.length()>0) {
            val versions=JSONObject()
            for(row in rows) {
                val id=row.getString("id")
                if(states.has(id)) versions.put(id,row.getString("signature"))
            }
            action("receipts",args=JSONObject().put("states",states).put("versions",versions))
        }
        if(legacy.register(this)) {
            messages.filter { it.author==me && it.payload?.has("file")==true }.forEach { it.raw.put("fileLinked",true) }
        }
        return messages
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
