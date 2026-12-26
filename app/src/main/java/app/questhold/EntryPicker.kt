package app.questhold

import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.sp
import org.json.JSONObject

internal class EntryAudience(group:JSONObject) {
    private val members=group.rows("members").filter { it.value("status")=="active" }
    private val keeper=group.value("keeper")
    val people=members.associate { it.value("person") to it.value("nickname") }
    val roles=group.rows("roles").filter { it.optInt("priority")>0 }.associate { it.value("id") to it.value("title") }
    val colors=group.rows("roles").associate { it.value("id") to roleColor(it) }
    fun questees(role:String):Map<String,String> {
        if(role.isBlank())return people
        if(role !in roles)return emptyMap()
        return members.filter { it.value("person")==keeper || role in it.strings("roles") }
            .associate { it.value("person") to it.value("nickname") }
    }
}

internal fun matchingChoices(values:Map<String,String>,current:String,query:String):List<String> {
    val term=query.trim()
    return values.keys.filter { values.getValue(it).contains(term,ignoreCase=true) }
        .sortedBy { when(it) { current -> 0; "" -> 1; else -> 2 } }
}

@Composable
internal fun FieldProblem(message:String) {
    Text(message,fontSize=13.sp,lineHeight=18.sp,color=MaterialTheme.colorScheme.error)
}
