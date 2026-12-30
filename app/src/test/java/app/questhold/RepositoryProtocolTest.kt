// Scripted HTTP streams exercise client behavior. Real relay, Android Keystore and disk durability need integration tests.
package app.questhold

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

// A disconnected phone. Only the HTTP streams and durable storage are faked.
private class Phone(initial:JSONObject=JSONObject()) : StateStore {
    var now=1_800_000_000_000L
    var online=true
    var saves=0
    var data=initial.toString()
    val invalidations=mutableListOf<Boolean>()
    override fun read()=JSONObject(data)
    override fun save(state:JSONObject) { data=state.toString();saves++ }
    override fun invalidateFiles(revoked:Boolean) { invalidations.add(revoked) }
    val calls=mutableListOf<Request>()
    private val replies=ArrayDeque<Triple<String,Int,String>>()
    fun reply(path:String,response:Any="{}",status:Int=200) { replies.addLast(Triple(path,status,response.toString())) }
    fun open(version:Int=1)=DeviceRepository(this,"Phone","ranchu",version,::Request,{ now }) { online }
    inner class Request(url:URL):HttpURLConnection(url) {
        private val bytes=ByteArrayOutputStream()
        val body get()=JSONObject(bytes.toString("UTF-8"))
        val args get()=body.getJSONObject("args")
        var closed=false
        private val reply=replies.removeFirst()
        init {
            assertTrue("Expected ${reply.first}, got ${url.path}",url.path.endsWith("/"+reply.first))
            calls.add(this)
        }
        override fun connect() {}
        override fun usingProxy()=false
        override fun disconnect() { closed=true }
        override fun getOutputStream()=bytes
        override fun getResponseCode()=reply.second
        override fun getInputStream()=reply.third.byteInputStream()
        override fun getErrorStream()=inputStream
    }
}

class RepositoryProtocolTest {
    private val id="00000000-0000-4000-8000-000000000001"
    private val me="owner"
    private fun session(device:String=id)=JSONObject().put("user",JSONObject().put("id",device))
        .put("access_token","test").put("refresh_token","next").put("expires_in",3600)
    private fun linked()=Phone(JSONObject().put("id",id).put("name","Ada").put("owner",me)
        .put("publishedRatchet",true).put("access","old").put("refresh","previous").put("until",Long.MAX_VALUE)
        .put("profileRev","v1").put("profileKey",ByteArray(32).b64())
        .put("holds",JSONObject("""{"me":"owner","tag":"old","holds":[{"id":"h"},{"id":"other"}]}""")))
    private fun DeviceRepository.ping()=call("notify","list",JSONObject())
    private val unchanged="""{"unchanged":true}"""

    @Test fun startupReadsBeforeRegistrationAreEmptyAndDoNotCreateAnIdentity() {
        val store=Phone()
        val phone=store.open()
        repeat(2) {
            assertFalse(phone.snapshot().linked)
            assertEquals(Device("","Phone",""),phone.snapshot().devices.single())
            assertEquals(0,phone.cachedHolds().length())
            phone.openSaved("h")
            assertTrue(phone.shown.isEmpty() && phone.drafts.isEmpty() && phone.queuedChanges.isEmpty())
            assertTrue(phone.outgoing.isEmpty() && phone.savedEdits.isEmpty() && phone.faces.isEmpty())
            assertFalse(phone.pending() || phone.revoked || phone.outdated)
        }
        assertThrows(IllegalStateException::class.java) { phone.sync() }
        assertTrue(store.calls.isEmpty())
        assertEquals(0,store.saves)
    }

    @Test fun profileLimitsApplyAfterTrimmingAndInvalidInputLeavesTheAccountIntact() {
        val store=Phone()
        val phone=store.open()
        val name="Ł🌿界".repeat(10)
        phone.profile("  $name\t","picture")
        phone.preferences("pl")
        val saved=store.data
        for(invalid in listOf(""," \n\t\u2003",name+"a")) {
            assertThrows(IllegalArgumentException::class.java) { phone.profile(invalid,"lost") }
            assertEquals(saved,store.data)
            assertEquals(name,phone.snapshot().name)
        }
        assertEquals(phone.snapshot(),store.open().snapshot())
        val key=store.read().getString("profileKey")
        phone.profile("A","")
        assertEquals(key,store.read().getString("profileKey"))
        assertEquals("pl",store.open().snapshot().lang)
        assertTrue(store.calls.isEmpty())
    }

    @Test fun sessionRefreshHasAMinuteOfHeadroomAndNeverSwitchesAccounts() {
        val store=Phone()
        val phone=store.open()
        store.reply("signup",session())
        store.reply("qh_notify")
        phone.ping()
        store.now+=3540000
        store.reply("qh_notify")
        phone.ping()
        assertEquals(1,store.saves)
        store.now++
        store.reply("token",session("someone-else"))
        assertThrows(IllegalArgumentException::class.java) { phone.ping() }
        assertEquals(id,phone.snapshot().id)
        assertEquals(1,store.saves)
        store.reply("token",session())
        store.reply("qh_notify")
        phone.ping()
        assertEquals("next",store.calls[4].body.getString("refresh_token"))
        assertEquals(2,store.saves)
        assertTrue(store.calls.all { it.closed && !it.instanceFollowRedirects && it.requestMethod=="POST" })
    }

    @Test fun incompleteSignInCannotBindTheNextProfileToAHalfLoadedAccount() {
        for(field in listOf("user","refresh_token","expires_in","access_token")) {
            val store=Phone()
            val phone=store.open()
            store.reply("signup",session().apply { remove(field) })
            assertThrows(JSONException::class.java) { phone.ping() }
            assertEquals(field,"",phone.snapshot().id)
            phone.preferences("en")
            for(key in listOf("id","access","refresh","until")) assertFalse(key,store.read().has(key))
        }
    }

    @Test fun transientResponsesAndMalformedJsonDoNotReplaceLastGoodQuestList() {
        val store=linked()
        val channel=store.open().channel("h")
        store.reply("qh_game","""{"tag":"known","entries":[]}""")
        channel.game("list")
        val saves=store.saves
        for(status in listOf(408,429,500,502,503,504)) {
            store.reply("qh_game","unavailable",status)
            assertEquals("known",channel.game("list").getString("tag"))
        }
        store.reply("qh_game","{")
        assertThrows(JSONException::class.java) { channel.game("list") }
        store.reply("qh_game",unchanged)
        assertEquals("known",channel.game("list").getString("tag"))
        assertTrue(store.calls.drop(1).all { it.closed && it.args.getString("tag")=="known" })
        assertEquals(saves,store.saves)
    }

    @Test fun anUpdateRefusalFreezesRequestsOnlyUntilRestartAndIsScopedToTheVersion() {
        val store=linked()
        val phone=store.open()
        store.reply("qh_notify","",426)
        repeat(2) { assertThrows(UpdateRequired::class.java) { phone.ping() } }
        assertTrue(phone.outdated)
        assertEquals(1,store.calls.size)
        assertFalse(store.open(2).outdated)
        val again=store.open()
        assertTrue(again.outdated)
        store.reply("qh_notify")
        again.ping()
        assertFalse(store.open().outdated)
        assertEquals("old",again.cachedHolds().value("tag"))
    }

    @Test fun interruptedQueueCommitsKeepOrderAndJobIdentityAcrossRefreshAndRestart() {
        val store=linked()
        val phone=store.open()
        val channel=phone.channel("h")
        store.online=false
        val first=channel.game("complete","a",title="Secret 🌿").getString("job")
        val second=channel.game("cancel","b").getString("job")
        assertEquals(listOf(first,second),phone.queuedChanges.map { it.job })
        store.online=true
        store.reply("qh_sync")
        store.reply("qh_sync","",401)
        assertThrows(SessionExpired::class.java) { phone.holds("list",JSONObject()) }
        assertEquals(setOf(second),store.open().queuedJobs)
        assertEquals(0L,store.read().getLong("until"))
        assertFalse(store.data.contains("Secret"))
        store.reply("token",session())
        store.reply("qh_sync","timeout",504)
        assertThrows(IOException::class.java) { store.open().holds("list",JSONObject()) }
        val again=store.open()
        assertEquals(setOf(second),again.queuedJobs)
        store.reply("qh_sync","""{"message":"quest changed"}""",409)
        store.reply("qh_profile")
        store.reply("qh_board",unchanged)
        again.holds("list",JSONObject())
        assertEquals(listOf(first,second,second,second),store.calls.filter { it.url.path.endsWith("qh_sync") }.map { it.args.getString("job") })
        assertEquals(0,again.queued)
        assertEquals(Rejection("h","game","cancel","quest changed",""),again.rejections.single())
        again.acknowledge()
        assertEquals(0,store.open().rejected)
    }

    @Test fun aCommittedHouseChangeIsNotQueuedAgainWhenTheFollowingRefreshFails() {
        val store=linked()
        store.reply("qh_sync")
        store.reply("qh_profile")
        store.reply("qh_board","",503)
        val board=store.open().holds("settings",JSONObject().put("h","h"))
        assertEquals("old",board.value("tag"))
        assertEquals(0,store.open().queued)
        assertEquals("settings",store.calls.first().args.value("command"))
    }

    @Test fun unchangedPollsAndLastSeenUpdatesNeverRewriteTheVault() {
        val store=linked()
        val phone=store.open()
        fun poll(seen:String,label:String) {
            store.reply("qh_device","""{"owner":"owner","devices":[{"device":"$id","seen":"$seen","label":"$label"}]}""")
            store.reply("qh_profile")
            phone.sync()
            store.reply("qh_board",unchanged)
            phone.holds("list",JSONObject())
            assertEquals("old",store.calls.last().args.value("tag"))
            assertEquals(seen,phone.snapshot().devices.single().seen)
        }
        poll("a","One")
        val saves=store.saves
        poll("b","One")
        assertEquals(saves,store.saves)
        poll("c","Two")
        assertEquals(saves+1,store.saves)
        assertEquals("Two",store.open().snapshot().devices.single().name)
    }

    @Test fun missingProfilePicturesDoNotBlockMembershipOrRetryBeforeOneMinute() {
        val store=linked()
        val phone=store.open()
        val board=phone.cachedHolds().with("faces" to JSONObject().put("person","portrait"))
        store.reply("qh_profile")
        store.reply("qh_board",board)
        store.reply("qh_faces","",503)
        assertEquals(2,phone.holds("list",JSONObject()).rows("holds").size)
        assertTrue(phone.faces.isEmpty())
        store.now+=59999
        store.reply("qh_profile")
        store.reply("qh_board",unchanged)
        phone.holds("list",JSONObject())
        assertEquals(1,store.calls.count { it.url.path.endsWith("qh_faces") })
        store.now++
        store.reply("qh_board",unchanged)
        store.reply("qh_faces","""{"items":[{"person":"person","id":"portrait","body":"broken"}]}""")
        phone.holds("list",JSONObject())
        assertTrue(phone.faces.isEmpty())
        assertEquals(2,store.calls.count { it.url.path.endsWith("qh_faces") })
        store.now+=60000
        store.reply("qh_profile")
        store.reply("qh_board",unchanged)
        phone.holds("list",JSONObject())
        assertEquals(2,store.calls.count { it.url.path.endsWith("qh_faces") })
    }

    @Test fun missingMembershipDataCannotBeMistakenForAccessLoss() {
        val store=linked()
        val phone=store.open()
        phone.saveDrafts(listOf(JSONObject().put("h","h").put("title","Keep me")))
        phone.keepEntries("h",emptyList())
        val before=store.data
        store.reply("qh_profile")
        for(broken in listOf("{}", """{"holds":null}""", """{"holds":[{}]}""")) {
            store.reply("qh_board",broken)
            assertThrows(JSONException::class.java) { phone.holds("list",JSONObject()) }
            assertEquals(before,store.data)
            assertTrue("h" in phone.shown.keys && store.invalidations.isEmpty())
        }
        store.reply("qh_board","""{"holds":[{"id":"other"}]}""")
        phone.holds("list",JSONObject())
        assertEquals(setOf("h"),phone.accessChanged)
        assertTrue(phone.shown.isEmpty() && store.open().drafts.isEmpty())
        assertEquals(listOf(false),store.invalidations)
    }

    @Test fun shortDirectoryReadsCannotEvictOfflineChatAndTagsArePerHouseAndWindow() {
        val store=linked()
        val phone=store.open()
        val chat=phone.channel("h")
        for((limit,tag) in listOf(CHAT_WINDOW to "full",1 to "small",CHAT_WINDOW+1 to "long")) {
            store.reply("qh_chat",JSONObject().put("tag",tag).put("items",JSONArray()))
            chat.directory(limit)
            assertEquals("",store.calls.last().args.value("tag"))
            store.reply("qh_chat",unchanged)
            assertEquals(tag,chat.directory(limit).value("tag"))
            assertEquals(tag,store.calls.last().args.value("tag"))
        }
        store.reply("qh_chat","""{"tag":"other","items":[]}""")
        phone.channel("other").recent()
        assertEquals("",store.calls.last().args.value("tag"))
        store.online=false
        val again=store.open()
        assertEquals("full",again.channel("h").recent().value("tag"))
        assertEquals("other",again.channel("other").recent().value("tag"))
        assertThrows(IOException::class.java) { again.channel("missing").recent() }
    }

    @Test fun malformedQuestListsCannotEraseDraftsOrReplaceEitherHalfOfTheTimeline() {
        val store=linked()
        val phone=store.open()
        val channel=phone.channel("h")
        val draft=JSONObject().put("h","h").put("entry","q").put("title","Unsaved")
        phone.saveDrafts(listOf(draft))
        store.reply("qh_events","""{"tag":"history","history":[],"live":{"tag":"v1","entries":[{"id":"q","giver":"owner"}]}}""")
        channel.rpc("events","list",JSONObject())
        val before=store.data
        for(broken in listOf("{}", """{"entries":null}""", """{"entries":[{"id":"q"}]}""")) {
            store.reply("qh_game",broken)
            assertThrows(JSONException::class.java) { channel.game("list") }
            store.reply("qh_events","""{"tag":"broken","history":[],"live":$broken}""")
            assertThrows(JSONException::class.java) { channel.rpc("events","list",JSONObject()) }
            assertEquals("history",store.calls.last().args.value("tag"))
            assertEquals("v1",store.calls.last().args.value("liveTag"))
            assertEquals(before,store.data)
            assertEquals("Unsaved",phone.drafts.single().value("title"))
        }
        store.reply("qh_game","""{"tag":"v2","entries":[]}""")
        channel.game("list")
        assertTrue(store.open().drafts.isEmpty())
    }

    @Test fun aChangedLiveListAndUnchangedHistoryAreSavedTogetherOnlyOnce() {
        val store=linked()
        val phone=store.open()
        val channel=phone.channel("h")
        fun poll(answer:String):JSONObject {
            store.reply("qh_events",answer)
            return channel.rpc("events","list",JSONObject())
        }
        poll("""{"tag":"history","history":[],"live":{"tag":"v1","entries":[]}}""")
        val saves=store.saves
        poll("""{"unchanged":true,"live":{"unchanged":true}}""")
        assertEquals(saves,store.saves)
        val combined=poll("""{"unchanged":true,"live":{"tag":"v2","entries":[]}}""")
        assertEquals("v1",store.calls.last().args.value("liveTag"))
        assertEquals("v2",combined.getJSONObject("live").value("tag"))
        assertEquals(saves+1,store.saves)
        assertFalse(store.read().getJSONObject("cached:h:events").has("live"))
        store.online=false
        val saved=store.open().channel("h").rpc("events","list",JSONObject())
        assertEquals("history",saved.value("tag"))
        assertEquals("v2",saved.getJSONObject("live").value("tag"))
    }

    @Test fun revocationForgetsCachedContentAndRejectsFutureWrites() {
        val store=linked()
        val phone=store.open()
        phone.saveDrafts(listOf(JSONObject().put("h","h").put("title","secret")))
        phone.keepEntries("h",emptyList())
        val channel=phone.channel("h")
        store.reply("qh_game","""{"entries":[],"tag":"cache"}""")
        channel.game("list")
        store.online=false
        channel.game("complete","q",title="secret")
        store.online=true
        store.reply("qh_device","""{"message":"Device revoked"}""",403)
        assertThrows(IllegalStateException::class.java) { phone.sync() }
        assertTrue(phone.shown.isEmpty())
        assertEquals(listOf(true),store.invalidations)
        val again=store.open()
        assertTrue(again.revoked)
        assertTrue(again.drafts.isEmpty() && again.queuedChanges.isEmpty())
        assertFalse(store.data.contains("secret") || store.read().has("cached:h:game"))
        assertThrows(IllegalStateException::class.java) { again.channel("h") }
        assertThrows(IllegalStateException::class.java) { again.holds("list",JSONObject()) }
        again.saveDrafts(listOf(JSONObject().put("title","secret")))
        assertTrue(again.drafts.isEmpty())
    }

    @Test fun receiptQueueNeverDowngradesReadExceptWhenTheRevisionChanges() {
        val store=linked()
        val channel=store.open().channel("h")
        store.online=false
        channel.sendReceipts("read",mapOf("a" to "v1","b" to "v1"))
        val saves=store.saves
        channel.sendReceipts("delivered",mapOf("a" to "v1"))
        assertEquals(saves,store.saves)
        channel.sendReceipts("delivered",mapOf("b" to "v2"))
        store.online=true
        store.reply("qh_chat","",503)
        assertThrows(IOException::class.java) { store.open().holds("list",JSONObject()) }
        val failed=store.calls.single().args
        assertEquals("read",failed.getJSONObject("states").value("a"))
        assertEquals("delivered",failed.getJSONObject("states").value("b"))
        assertEquals("v2",failed.getJSONObject("versions").value("b"))
        store.reply("qh_chat")
        store.reply("qh_profile")
        store.reply("qh_board",unchanged)
        store.open().holds("list",JSONObject())
        assertEquals(failed.toString(),store.calls[1].args.toString())
        assertEquals(0,store.read().getJSONObject("receipts").length())
    }

    @Test fun notificationCursorsAreIndependentAndAdvanceOnlyOnce() {
        val store=linked()
        val phone=store.open()
        for(h in listOf("","h","other")) {
            store.reply("qh_notify","""{"latest":11,"items":[{"id":"news"}]}""")
            assertEquals("news",phone.notices(h).single().value("id"))
            assertFalse(store.calls.last().args.has("after"))
        }
        val saves=store.saves
        store.reply("qh_notify","""{"latest":11,"items":[]}""")
        assertTrue(store.open().notices("h").isEmpty())
        assertEquals(11,store.calls.last().args.getInt("after"))
        assertEquals(saves,store.saves)
        store.reply("qh_notify","",503)
        assertThrows(IOException::class.java) { phone.notices("h") }
        assertEquals(saves,store.saves)
    }

    @Test fun pairedPhoneCanResumeAfterLosingTheAcceptanceResponseWithoutReusingTheQr() {
        val recipient="00000000-0000-4000-8000-000000000002"
        val fresh=Phone()
        fresh.reply("signup",session(recipient))
        fresh.reply("qh_device","""{"ticket":"$id"}""")
        val invite=fresh.open().begin()
        val bundle=fresh.calls.last().args.getString("bundle")
        val sender=linked()
        val owner=sender.open()
        sender.reply("qh_device",JSONObject().put("bundle",bundle).put("label","Tablet"))
        val inspected=owner.inspect(invite.qr)
        assertEquals(invite.code,inspected.code)
        assertEquals("Tablet",inspected.label)
        val roster=JSONObject().put("owner",me).put("devices",JSONArray())
        sender.reply("qh_device",roster)
        owner.grant(inspected)
        assertThrows(IllegalStateException::class.java) { owner.grant(inspected) }
        val grant=sender.calls.last().args
        assertFalse(grant.has("proof") || grant.has("profileKey") || grant.has("name"))
        fresh.reply("qh_device",grant.put("sender",id))
        fresh.reply("qh_device","",503)
        assertThrows(IOException::class.java) { fresh.open().collect() }
        val again=fresh.open()
        assertTrue(again.pending())
        assertNull(again.resumePairing())
        fresh.reply("qh_device",roster)
        assertTrue(again.collect())
        assertEquals(listOf("start","poll","accept","accept"),fresh.calls.drop(1).map { it.body.value("op") })
        assertEquals("Ada",fresh.open().snapshot().name)
        assertTrue(fresh.open().snapshot().linked)
        assertFalse(fresh.open().pending())
        assertThrows(PairingExpired::class.java) { fresh.open().collect() }
    }

    @Test fun aPendingPairingRejectsProfileReplacementAndMismatchedAccounts() {
        val store=Phone(JSONObject().put("id",id).put("access","old").put("until",Long.MAX_VALUE)
            .put("pending",JSONObject().put("ticket",id).put("owner",me).put("name","Ada").put("profileKey","test")))
        val phone=store.open()
        assertThrows(IllegalStateException::class.java) { phone.profile("Different","") }
        store.reply("qh_device","""{"owner":"different","devices":[]}""")
        assertThrows(IllegalArgumentException::class.java) { phone.collect() }
        assertTrue(phone.pending())
        assertFalse(phone.snapshot().linked)
        assertEquals("",phone.snapshot().name)
        store.reply("qh_device","""{"message":"Sender revoked"}""",403)
        assertThrows(PairingExpired::class.java) { store.open().collect() }
        assertFalse(store.open().pending())
    }

    @Test fun malformedLinksAndUnknownPairingsNeverReachTheNetwork() {
        val store=linked()
        val phone=store.open()
        for(input in listOf(""," ","a".repeat(31),"a".repeat(33),"Ｇ".repeat(32),"a".repeat(32)+"\n")) {
            assertThrows(IllegalArgumentException::class.java) { phone.previewInvite(input) }
            assertThrows(IllegalArgumentException::class.java) { phone.inspect(input) }
        }
        assertThrows(IllegalStateException::class.java) { phone.grant(Invitation("not inspected")) }
        assertThrows(IllegalStateException::class.java) { phone.begin() }
        assertTrue(store.calls.isEmpty())
        assertEquals(0,store.saves)
    }

    @Test fun pairingResumesUntilTheExactExpiryAndAnOfflineCancellationIsPermanent() {
        val store=Phone()
        store.reply("signup",session())
        store.reply("qh_device","""{"ticket":"$id"}""")
        val phone=store.open()
        val invite=phone.begin()
        assertEquals(invite,store.open().resumePairing())
        store.now+=299999
        assertEquals(invite,phone.resumePairing())
        store.now++
        assertNull(phone.resumePairing())
        assertNull(store.open().resumePairing())
        store.reply("qh_device","""{"ticket":"$id"}""")
        val again=phone.begin()
        assertEquals(300L,again.secondsLeft(store.now))
        store.online=false
        phone.cancelPairing()
        val saves=store.saves
        phone.cancelPairing()
        assertEquals(saves,store.saves)
        assertThrows(PairingExpired::class.java) { store.open().collect() }
    }
}
