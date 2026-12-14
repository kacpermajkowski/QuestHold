package app.questhold

import org.json.JSONObject

internal enum class PermissionGroup(val pl:String,val en:String) {
    PEOPLE("Hold i członkowie","Hold and members"),
    ROLES("Role","Roles"),
    INVITES("Zaproszenia","Invitations"),
    QUESTS("Zadania","Quests"),
    ALERTS("Powiadomienia","Notifications"),
    OUTCOMES("Nagrody i kary","Rewards and penalties"),
    CHAT("Czat","Chat")
}

internal val Permission.group:PermissionGroup get()=when(key) {
    "edit","limit","kick","ban","unban" -> PermissionGroup.PEOPLE
    "createRole","editRole","rules","reorder","deleteRole","assign" -> PermissionGroup.ROLES
    "invite","multi","instant","inviteRole","cancelInvite","manageInvites","review" -> PermissionGroup.INVITES
    "notify","lasting","sound","loop" -> PermissionGroup.ALERTS
    "giveReward","otherGiver","removeReward","removeAnyReward","givePenalty" -> PermissionGroup.OUTCOMES
    "send","sendRole","attach","react","editMessage","removeMessage","moderate","pin" -> PermissionGroup.CHAT
    else -> PermissionGroup.QUESTS
}

internal fun permissionGroups(search:String):Map<PermissionGroup,List<Permission>> {
    val term=search.trim()
    return permissions.filter { p ->
        listOf(p.pl,p.en,p.group.pl,p.group.en).any { it.contains(term,true) }
    }.groupBy { it.group }
}

internal data class PermissionSource(val allowed:Boolean,val name:String)

internal class MemberAccess(roles:List<JSONObject>,member:JSONObject,private val keeper:Boolean) {
    private val ids=member.strings("roles").toSet()
    private val stack=roles.filter { it.optInt("priority")==0 || it.value("id") in ids }
        .sortedByDescending { it.optInt("priority") }

    fun resolve(key:String):PermissionSource {
        if(keeper)return PermissionSource(true,"Keeper")
        val role=stack.firstOrNull { it.optJSONObject("rules")?.has(key)==true }
            ?: return PermissionSource(false,"—")
        return PermissionSource(role.getJSONObject("rules").optBoolean(key),role.value("title"))
    }
}

internal fun JSONObject.matchesMember(query:String):Boolean =
    value("nickname").contains(query.trim(),ignoreCase=true)
