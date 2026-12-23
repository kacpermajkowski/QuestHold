package app.questhold

import org.json.JSONObject

internal data class Place(val hold:String,val detail:String)

// Fixes the target when the person confirms. Work may wait behind a sync while they open another Hold.
internal class HoldCommand(val op:String,args:JSONObject,private val from:Place,private val groups:JSONObject) {
    val args=JSONObject(args.toString()).also { if(from.hold.isNotBlank() && !it.has("h")) it.put("h",from.hold) }
    private val target=this.args.value("h")
    private fun roles(data:JSONObject)=data.rows("holds").find { it.value("id")==target }?.rows("roles").orEmpty().map { it.value("id") }

    // Null leaves the person where they are.
    fun destination(result:JSONObject,now:Place):Place? {
        if(op=="leave" || op=="delete") return Place("","").takeIf { now.hold==target }
        if(now!=from) return null
        return when(op) {
            "create","join" -> Place(if(result.optBoolean("pending"))"" else result.getString("selected"),"")
            "settings","transfer" -> Place(from.hold,"")
            "deleteRole" -> Place(from.hold,"roles")
            "createRole" -> Place(from.hold,(roles(result)-roles(groups).toSet()).firstOrNull()?.let { "role:$it" } ?: "roles")
            "invite" -> Place(target,"invites") // Closes the form.
            else -> null
        }
    }
}
