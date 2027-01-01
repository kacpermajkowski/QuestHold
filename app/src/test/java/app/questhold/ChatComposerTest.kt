// Server delivery is covered in RepositoryJourneyTest. These checks stop at composer state.
package app.questhold

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ChatComposerTest {
    private fun access(me:String="me",member:Boolean=true,rights:Set<String> = setOf("send","sendRole","attach","editMessage"))=ChatAccess(JSONObject()
        .put("keeper","boss").put("rights",JSONObject().apply { rights.forEach { put(it,0) } })
        .put("roles",JSONArray().put(role("team",2)).put(role("other",1)).put(role("default",0)))
        .put("members",JSONArray().put(JSONObject().put("person","me").put("roles",JSONArray(if(member)listOf("team") else emptyList<String>())))),me)
    private fun role(id:String,priority:Int)=JSONObject().put("id",id).put("title",id).put("priority",priority)
    private fun letter(id:String,role:String="",text:String?="hello",reply:String="")=Letter(JSONObject().put("id",id).put("role",role)
        .put("author","me").put("sent","2026-01-01T00:00:00Z"),text?.let { JSONObject().put("text",it).put("reply",reply) },null)
    private fun ChatComposer.now(letters:List<Letter> = emptyList(),access:ChatAccess=access())=state(letters,access)

    @Test fun anEditRequiresContinuedOwnershipAndPermissionEvenForTheHost() {
        val source=letter("m","team","Original")
        val composer=ChatComposer("default").apply { edit(source);draft="Change" }
        for(rights in listOf(access(me="boss"),access(rights=setOf("send","sendRole")))) {
            val blocked=composer.now(listOf(source),rights)
            assertNull(blocked.typingTarget)
            assertNull(blocked.message)
            assertEquals("Change",composer.draft)
            assertNull(composer.store("h"))
        }
        assertEquals("Change",composer.now(listOf(source)).message!!.text)
        assertEquals("Original",source.text)
    }

    @Test fun attachmentOnlyDraftSurvivesRestartButCannotBeSentAfterRoleLoss() {
        val file=JSONObject().put("id","file").put("name","żółw.jpg")
        val draft=ChatComposer("team").apply { attach(file) }
        val restored=ChatComposer("").apply { restore(JSONObject(draft.store("h").toString())) }
        assertNull(restored.now(access=access(member=false)).message)
        assertNull(restored.now().typingTarget)
        assertEquals("team",restored.now().message!!.role)
        assertEquals("żółw.jpg",restored.now().message!!.file!!.value("name"))
        restored.clear()
        assertNull(restored.store("h"))
        assertSame(file,draft.file)
    }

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
        assertNotNull(composer.now(listOf(source),access(me="boss")).message)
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

    @Test fun outsidePostingCanBeRevokedWithoutBroadeningAStoredAudience() {
        val team=role("team",1).put("outside",true)
        val group=JSONObject().put("roles",JSONArray().put(team))
            .put("rights",JSONObject().put("sendRole",2).put("send",0))
        val composer=ChatComposer("team").apply { draft="  Zażółć 🌟  " }
        fun state()=composer.now(access=ChatAccess(group,"outsider"))
        assertEquals("team",state().message!!.role)
        assertEquals("Zażółć 🌟",state().message!!.text)
        team.put("outside",false)
        assertNull(state().message)
        assertNull(state().typingTarget)
        assertEquals("team",composer.store("h")!!.value("audience"))
        composer.audience=""
        assertEquals("",state().message!!.role)
    }

    @Test fun losingSendDuringAnEditOrReplyStopsBothTypingAndSubmission() {
        val original=letter("m","team")
        val composer=ChatComposer("team")
        val reader=access(rights=setOf("attach","sendRole","editMessage","react"))
        for(editing in listOf(false,true)) {
            if(editing)composer.edit(original) else composer.replyTo(original)
            composer.draft="Reply"
            val state=composer.now(listOf(original),reader)
            assertNull(state.message)
            assertNull(state.typingTarget)
            assertEquals("Reply",composer.draft)
            composer.cancelContext()
            assertEquals(if(editing)"" else "Reply",composer.draft)
        }
    }

    @Test fun attachmentsNeedPermission() {
        val composer=ChatComposer("").apply { attach(JSONObject().put("id","f")) }
        assertNotNull(composer.now().message)
        assertNull(composer.now(access=access(rights=setOf("send"))).message)
        composer.attach(null)
        assertNull(composer.now().message)
    }
}
