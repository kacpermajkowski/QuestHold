package app.questhold

import org.json.JSONObject

// Which Hold controls to offer. The server checks every command again.
internal class HoldAccess(private val g:JSONObject?,val me:String) {
    private val rights=g?.optJSONObject("rights") ?: JSONObject()
    private val keeper=g?.value("keeper").orEmpty()
    // The Keeper, unless Host mode is off.
    val boss=g?.hosting(me)==true
    val members=g?.rows("members").orEmpty()
    val active=members.filter { it.value("status")=="active" }
    val waiting=members.filter { it.value("status")=="pending" }
    val roles=g?.rows("roles").orEmpty()
    // The server deletes links that stop working. A saved list from before may still have them.
    val links=g?.rows("invites").orEmpty().filter { it.optBoolean("authorized",true) }
    private val mine=active.find { it.value("person")==me }?.strings("roles").orEmpty()

    // The priority of the role that granted the permission. Only lower roles can be changed.
    fun level(key:String)=rights.optInt(key,-1)
    fun can(key:String)=level(key)>=0
    private fun outranks(key:String,role:JSONObject)=role.optInt("priority") in 1 until level(key)

    // Nobody grants or removes a permission they lack. A null grant checks both answers.
    fun permitted(role:JSONObject,grant:Boolean?=null):Boolean {
        if(boss) return true
        val rules=role.optJSONObject("rules") ?: return true
        return rules.keys().asSequence().all { (grant!=null && rules.optBoolean(it)!=grant) || can(it) }
    }
    fun canAssign(role:JSONObject,person:String,enabled:Boolean)=outranks("assign",role) && permitted(role,enabled) &&
        (boss || person!=me && person!=keeper && role.value("id") !in mine)
    fun canMoveUp(role:JSONObject,above:JSONObject)=role.optInt("priority")>0 && above.optInt("priority")<level("reorder") &&
        permitted(above) && permitted(role) && (boss || role.value("id") !in mine && above.value("id") !in mine)
    // The places a role can take, passing one neighbor at a time.
    fun reach(list:List<JSONObject>,at:Int):IntRange {
        var first=at
        var last=at
        while(first>0 && canMoveUp(list[at],list[first-1])) first--
        while(last<list.lastIndex && canMoveUp(list[last+1],list[at])) last++
        return first..last
    }
    fun canChange(role:JSONObject)=boss || role.optInt("priority")>0 && role.value("id") !in mine
    fun canEdit(role:JSONObject)=outranks("editRole",role) && canChange(role)
    fun canDelete(role:JSONObject)=outranks("deleteRole",role) && canChange(role) && permitted(role,false)
    fun canSetRule(role:JSONObject,key:String)=canChange(role) && level("rules")>role.optInt("priority") && (boss || can(key))
    val inviteRoles get()=if(can("inviteRole")) roles.filter { outranks("assign",it) && permitted(it,true) } else emptyList()
    fun canRevoke(invite:JSONObject)=can("manageInvites") || can("cancelInvite") && invite.value("creator")==me
    fun actions(member:JSONObject):List<String> {
        val person=member.value("person")
        return when {
            member.value("status")=="banned" -> listOf("unban").filter(::can)
            person==me || person==keeper -> emptyList()
            else -> listOf("kick","ban").filter(::can)+listOf("transfer").filter { boss }
        }
    }
}

internal data class HoldForm(val title:String,val icon:String,val description:String,val capacity:String) {
    val valid=title.isNotBlank() && (capacity.toIntOrNull() ?: 0) in SEATS
    fun args()=JSONObject().put("title",title.trim()).put("icon",icon).put("description",description)
        .put("capacity",capacity.toInt())
    // The server refuses any other number, so change both together.
    companion object { val SEATS=8..32 }
}
internal data class InviteForm(val uses:String,val days:String,val review:Boolean,val role:String) {
    val valid=(uses.isEmpty() || (uses.toIntOrNull() ?: 0) in 1..32) && (days.isEmpty() || (days.toIntOrNull() ?: 0) in 1..30)
    // No number of uses means unlimited.
    fun args()=JSONObject().put("uses",uses.toIntOrNull() ?: -1).put("days",days.toIntOrNull())
        .put("review",review).put("role",role.ifEmpty { null })
}
