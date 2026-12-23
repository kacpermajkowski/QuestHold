package app.questhold

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ChatComposerTest {
    private fun access(me:String="me",member:Boolean=true,rights:Set<String> = setOf("send","sendRole","attach"))=ChatAccess(JSONObject()
        .put("keeper","boss").put("rights",JSONObject().apply { rights.forEach { put(it,0) } })
        .put("roles",JSONArray().put(role("team",2)).put(role("other",1)).put(role("default",0)))
        .put("members",JSONArray().put(JSONObject().put("person","me").put("roles",JSONArray(if(member)listOf("team") else emptyList<String>())))),me)
    private fun role(id:String,priority:Int)=JSONObject().put("id",id).put("title",id).put("priority",priority)
    private fun letter(id:String,role:String="",text:String?="hello",reply:String="")=Letter(JSONObject().put("id",id).put("role",role)
        .put("author","me").put("sent","2026-01-01T00:00:00Z"),text?.let { JSONObject().put("text",it).put("reply",reply) },null)
    private fun ChatComposer.now(letters:List<Letter> = emptyList(),access:ChatAccess=access(),opened:Set<String> = emptySet())=state(letters,access,opened)

    @Test fun typingFollowsTheCurrentAudience() {
        val composer=ChatComposer("team")
        assertNull(composer.now().typingTarget)
        composer.draft="Hi"
        assertEquals("team",composer.now().typingTarget)
        composer.audience=""
        assertEquals("",composer.now().typingTarget)
        composer.audience="team"
        assertNull(composer.now(access=access(member=false)).typingTarget)
        assertNull(composer.now(access=access(rights=setOf("sendRole"))).typingTarget)
        composer.audience="other"
        assertNull(composer.now().typingTarget)
    }

    @Test fun replyKeepsTheOriginalAudience() {
        val composer=ChatComposer("").apply { draft="Hi" }
        val source=letter("m","team")
        composer.replyTo(source)
        val message=composer.now(listOf(source)).message!!
        assertEquals("team",message.role)
        assertEquals("m",message.reply)
        // Never fall back to the wider audience when the source or the role is gone.
        assertNull(composer.now().message)
        assertNull(composer.now(listOf(letter("m","team",null))).message)
        assertNull(composer.now(listOf(source),access(member=false)).message)
        assertNull(composer.now(listOf(source),access(me="boss")).message)
        assertNotNull(composer.now(listOf(source),access(me="boss"),setOf("team")).message)
        composer.cancelContext()
        assertEquals("Hi",composer.draft)
        assertEquals("",composer.now().message!!.role)
    }

    @Test fun editKeepsAudienceAndReply() {
        val composer=ChatComposer("other")
        val source=letter("m","team","old","parent")
        composer.edit(source)
        composer.draft="new"
        val message=composer.now(listOf(source)).message!!
        assertEquals(listOf("team","m","parent","new"),listOf(message.role,message.edit,message.reply,message.text))
        composer.pause()
        assertEquals("",composer.draft+composer.edit)
    }

    @Test fun leavingAtTheNewestMessageForgetsOlderPages() {
        val composer=ChatComposer("")
        composer.leaveAt("m",180)
        assertEquals("m" to 180,composer.place to composer.depth)
        composer.leaveAt("",180)
        assertEquals("" to CHAT_WINDOW,composer.place to composer.depth)
    }

    @Test fun storedMessageKeepsItsAudience() {
        val composer=ChatComposer("other")
        assertNull(composer.store("h"))
        composer.draft="Hi"
        composer.replyTo(letter("m","team"))
        val resumed=ChatComposer("").apply { restore(JSONObject(composer.store("h").toString())) }
        assertEquals("team",resumed.now(listOf(letter("m","team"))).message!!.role)
        assertNull(resumed.now(listOf(letter("m","team")),access(member=false)).message)
        composer.edit(letter("m","team"))
        assertNull(composer.store("h"))
    }

    @Test fun attachmentsNeedPermission() {
        val composer=ChatComposer("").apply { attach(JSONObject().put("id","f")) }
        assertNotNull(composer.now().message)
        assertNull(composer.now(access=access(rights=setOf("send"))).message)
        composer.attach(null)
        assertNull(composer.now().message)
    }
}
