package app.questhold

import org.json.JSONArray
import org.json.JSONObject

// The Keeper normally has only what their roles allow. Host mode adds the rest, until it is turned off, another House
// is opened or the app restarts. It guards against accidents. The server always gives the Keeper full rights.
private const val RESTING="resting"

internal fun JSONObject.keptBy(me:String)=me.isNotEmpty() && value("keeper")==me
// Whether this person may do now what only the Keeper can.
internal fun JSONObject.hosting(me:String)=keptBy(me) && !optBoolean(RESTING)

// The House as its Keeper sees it with the mode on or off. Others get it unchanged.
internal fun JSONObject.inMode(me:String,on:Boolean):JSONObject {
    if(on || !keptBy(me)) return this
    val rights=ordinaryRights(me)
    fun can(key:String)=rights.optInt(key,-1)>=0
    val members=rows("members").filter { when(it.value("status")) {
        "pending" -> can("review")
        "banned" -> can("unban")
        else -> true
    } }.map { if(it.optBoolean("hostReview"))it.with("keeperReview" to true) else it }
    val invites=rows("invites").filter { it.value("creator")==me || can("manageInvites") }
    return with(RESTING to true,"rights" to rights,"members" to JSONArray(members),"invites" to JSONArray(invites))
}

// What the roles alone give a person: the highest role with a Yes or No decides. Mirrors access_level without its exception for the Keeper.
internal fun JSONObject.ordinaryRights(person:String):JSONObject {
    val mine=rows("members").find { it.value("person")==person }?.strings("roles").orEmpty()
    val result=JSONObject()
    for(role in rows("roles").filter { it.value("id") in mine }.sortedByDescending { it.optInt("priority") }) {
        val rules=role.optJSONObject("rules") ?: continue
        for(key in rules.keys()) if(!result.has(key)) result.put(key,if(rules.optBoolean(key))role.optInt("priority") else -1)
    }
    return result
}
