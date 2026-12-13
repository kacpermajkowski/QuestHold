package app.questhold

import org.json.JSONObject
import java.util.UUID

data class Letter(val raw:JSONObject,val payload:JSONObject?,val key:ByteArray?) {
    val id=raw.getString("id")
    val text=payload?.value("text").orEmpty()
    val role=raw.value("role")
    val receipts=raw.rows("receipts")
    val author=raw.value("author")
}

class Channel(val h:String,val crypto:ChatCrypto,val me:String,val rpc:(String,String,JSONObject)->JSONObject) {
    fun action(op:String,id:String="",args:JSONObject=JSONObject()):JSONObject {
        if(id.isNotBlank()) args.put("id",id)
        return rpc("chat",op,args)
    }
    fun directory(limit:Int=1)=action("list",args=JSONObject().put("limit",limit))
    fun send(scope:String,text:String,reply:String,edit:String,file:JSONObject?=null) {
        val targets=crypto.recipients(directory(),scope)
        val data=crypto.encrypt(h,scope,edit.ifEmpty{UUID.randomUUID().toString()},text,reply,targets,file)
        action(if(edit.isBlank()) "send" else "edit",args=data)
    }
    fun inbox(previous:List<Letter>,limit:Int,opened:Set<String>,visible:Set<String>):List<Letter> {
        val data=directory(limit)
        val old=previous.associateBy { it.id }
        val states=JSONObject()
        var budget=8
        val messages=data.rows("items").map { row ->
            val id=row.getString("id")
            val role=row.value("role")
            val prior=old[id]
            val allowed=row.optBoolean("access") && row.value("packet").isNotBlank()
            val hidden=role.isNotEmpty() && data.value("keeper")==me && role !in opened
            val receipt=row.rows("receipts").find { it.value("id")==me }
            if(allowed && receipt==null) states.put(id,"delivered")
            if(!allowed || hidden) return@map Letter(row,null,null)
            val (key,body)=if(prior?.key!=null && prior.raw.value("signature")==row.value("signature"))
                prior.key to prior.payload else runCatching { crypto.open(h,row) }.getOrNull() ?: return@map Letter(row,null,null)
            if(id in visible && receipt?.optBoolean("seen")!=true) states.put(id,"read")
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
        if(states.length()>0) action("receipts",args=JSONObject().put("states",states))
        return messages
    }
}
