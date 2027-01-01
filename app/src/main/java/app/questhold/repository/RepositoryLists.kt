package app.questhold

import org.json.JSONObject

// Keeps the tagged quest, event and chat snapshots shared by online reads and offline storage.
internal class RepositoryLists(
    private val local: JSONObject,
    private val save: () -> Unit,
    private val call: (String, String, JSONObject) -> JSONObject,
    private val dropLostEdits: (String, JSONObject) -> Unit,
) {
    // Counts lists that came from the server, not from the copy on this device.
    internal var refreshes=0L
        private set
    // The same for quest lists alone.
    internal var questLists=0L
        private set

    fun clear() = lists.clear()

    fun forget(hold: String) {
        lists.keys.removeAll { it.startsWith("$hold:") }
    }

    fun saved(h:String,name:String):JSONObject? {
        val saved=local.optJSONObject("cached:$h:$name") ?: return null
        return if(saved.has("history")) saved.withLive(local.optJSONObject("cached:$h:game") ?: return null) else saved
    }
    // The latest answer for each list. Its tag lets the server skip an unchanged list.
    private val lists=object:LinkedHashMap<String,JSONObject>(16,.75f,true) {
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<String,JSONObject>)=size>32
    }
    // The saved chat may have another size. Quests and events always use the same request.
    private fun known(h:String,name:String,limit:Int=0)=
        lists["$h:$name:$limit"] ?: local.optJSONObject("cached:$h:$name")?.takeIf { name!="chat" }
    private fun JSONObject.withLive(live:JSONObject)=
        JSONObject(this,keys().asSequence().toList().toTypedArray()).put("live",live)

    fun refresh(h:String,name:String,args:JSONObject):JSONObject {
        val limit=args.optInt("limit")
        val prior=known(h,name,limit)
        args.put("tag",prior?.value("tag").orEmpty())
        val quests=if(name=="events") known(h,"game") else null
        if(name=="events") args.put("liveTag",quests?.value("tag").orEmpty())
        val answer=call(name,"list",args)
        refreshes++
        if(name=="game") questLists++
        // Events carry the complete quest list. Keep it once, shared with the quest screen.
        val live=answer.remove("live") as? JSONObject
        val data=if(answer.optBoolean("unchanged")) checkNotNull(prior) else answer
        if(name=="chat" && data!==prior) {
            val items=data.getJSONArray("items")
            for(i in 0 until items.length()) {
                val message=items.getJSONObject(i)
                message.getString("id")
                instant(message.getString("sent"))
            }
        }
        // Check the whole snapshot before caching either half or dropping inaccessible drafts.
        if(name=="events" && live==null) throw org.json.JSONException("Missing live quests")
        if(name=="events" && data!==prior) {
            data.getJSONArray("history")
            for(row in data.rows("history")) {
                row.getJSONObject("data")
                Entry(row,null,null)
            }
            if(data.has("hidden")) {
                data.getJSONArray("hidden")
                for(row in data.rows("hidden")) {
                    row.getString("id")
                    instant(row.getString("sent"))
                }
            }
            if(data.optBoolean("more")) {
                val cursor=data.getJSONObject("cursor")
                instant(cursor.getString("before"))
                cursor.getString("beforeId")
            }
        }
        val entries=if(live?.optBoolean("unchanged")==true) checkNotNull(quests) else live
        val game=if(name=="game") data else entries
        if(game!=null && game!==(if(name=="game")prior else quests)) {
            game.getJSONArray("entries")
            for(row in game.rows("entries")) {
                row.getString("giver")
                row.getJSONObject("data")
                Entry(row,null,null)
            }
        }
        var changed=remember(h,name,limit,data)
        if(entries==null) {
            if(changed) save()
            if(name=="game") dropLostEdits(h,data)
            return data
        }
        if(remember(h,"game",0,entries)) changed=true
        if(changed) save()
        dropLostEdits(h,entries)
        return data.withLive(entries)
    }
    private fun remember(h:String,name:String,limit:Int,data:JSONObject):Boolean {
        lists["$h:$name:$limit"]=data
        val key="cached:$h:$name"
        // Keep one bounded chat page offline. A one-row read or a longer scroll must not replace it.
        if(name=="chat" && limit !in 2..CHAT_WINDOW && local.has(key)) return false
        val saved=local.optJSONObject(key)
        if(saved===data || saved?.toString()==data.toString()) return false
        local.put(key,data)
        return true
    }
}
