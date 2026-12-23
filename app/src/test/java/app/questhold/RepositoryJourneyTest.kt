package app.questhold

import org.json.JSONObject
import org.junit.Test
import org.junit.Assert.*
import org.junit.Assume.assumeTrue

class RepositoryJourneyTest {
    @Test fun phraseIsLossless(){
        for(i in 0..255 step 16) {
            val token=(i until i+16).joinToString(""){it.toString(16).padStart(2,'0')}
            assertEquals(token,InvitePhrase.decode(InvitePhrase.encode(token)))
            assertEquals(token,InvitePhrase.decode(InvitePhrase.link(token)))
            assertEquals(token,InvitePhrase.decode(token.chunked(4).joinToString("-")))
        }
        assertEquals("",InvitePhrase.decode("https://example.com/"+"a".repeat(32)))
        assertEquals("",InvitePhrase.decode("apple ".repeat(15)))
        assertEquals("",InvitePhrase.decode("questhold://join/extra/"+"a".repeat(32)))
    }
    private class State:StateStore {
        var data="{}"
        var saves=0
        override fun read()=JSONObject(data)
        override fun save(state:JSONObject){ data=state.toString();saves++ }
    }
    private fun user(name:String)=DeviceRepository(State(),name,"ranchu").apply {
        profile(name,"");sync();holds("list",JSONObject())
    }
    @Test fun previewJoinAndRestorePendingRequest() {
        assumeTrue(System.getenv("QH_INTEGRATION")=="1")
        val keeper=user("Keeper")
        val store=State()
        fun phone()=DeviceRepository(store,"Phone","ranchu")
        val guest=phone().apply {profile("Guest","");sync()}
        val h=keeper.holds("create",JSONObject().put("title","Preview")).value("selected")
        val own=guest.holds("create",JSONObject().put("title","Home")).value("selected")
        try {
            val role=keeper.holds("createRole",JSONObject().put("h",h).put("title","Helper").put("color",10))
                .rows("holds").single().rows("roles").first { it.value("title")=="Helper" }.value("id")
            val token=keeper.holds("invite",JSONObject().put("h",h).put("uses",1).put("review",true).put("role",role)).value("code")
            for(input in listOf(InvitePhrase.link(token),InvitePhrase.encode(token),token)) {
                val info=guest.previewInvite(InvitePhrase.decode(input))
                assertEquals("Preview",info.value("title"))
                assertEquals("Helper",info.value("role"))
                assertTrue(info.getBoolean("review"))
                assertEquals(1,info.getInt("remaining"))
                assertFalse(info.has("members"))
                assertEquals(own,guest.cachedHolds().rows("holds").single().value("id"))
            }
            val joined=guest.holds("join",JSONObject().put("code",token))
            assertTrue(joined.getBoolean("pending"))
            val restarted=phone()
            assertEquals("Helper",restarted.cachedHolds().rows("requests").single().value("role"))
            assertEquals("Preview",restarted.holds("list",JSONObject()).rows("requests").single().value("title"))
            assertEquals(0,restarted.previewInvite(token).length())
            keeper.holds("approve",JSONObject().put("h",h).put("person",joined.value("me")))
            val approved=restarted.holds("list",JSONObject())
            assertTrue(approved.rows("requests").isEmpty())
            val member=approved.rows("holds").single{it.value("id")==h}.rows("members").single{it.value("person")==joined.value("me")}
            assertTrue(role in member.strings("roles"))
        } finally {
            keeper.holds("delete",JSONObject().put("h",h))
            phone().holds("delete",JSONObject().put("h",own))
        }
    }

    @Test fun replayAfterRestartAndConflict() {
        assumeTrue(System.getenv("QH_INTEGRATION")=="1")
        var online=true
        val owner=user("Keeper")
        val store=State()
        fun client()=DeviceRepository(store,"Phone","ranchu"){online}
        val member=client().apply {profile("Member","");sync()}
        val group=owner.holds("create",JSONObject().put("title","Offline check"))
        val h=group.value("selected")
        try {
            val invite=owner.holds("invite",JSONObject().put("h",h).put("uses",1).put("review",false))
            member.holds("join",JSONObject().put("code",invite.value("code")))
            val a=owner.channel(h)
            val b=member.channel(h)
            a.storeEntry(JSONObject().put("giver",a.me).put("kind","quest").put("visibility","all")
                .put("config",JSONObject().put("reward",true)),JSONObject().put("title","Do it").put("reward","Prize"),"")
            val id=b.entries(emptyList()).single().id
            b.inbox(emptyList(),60,emptySet())
            online=false
            val disconnected=client()
            assertEquals("Do it",disconnected.channel(h).entries(emptyList()).single().title)
            disconnected.channel(h).send("","Pending message","","")
            disconnected.channel(h).game("complete",id,title="Do it")
            assertEquals(2,disconnected.queued)
            assertFalse(JSONObject(store.data).getJSONArray("pendingOps").toString().contains("Pending message"))
            assertEquals("Pending message",disconnected.outgoing.single().content!!.value("text"))
            assertEquals(mapOf(id to "complete"),disconnected.waitingEntries)
            // The key changes while the message waits. It is encrypted again for the same audience.
            val role=owner.holds("createRole",JSONObject().put("h",h).put("title","New").put("color",1))
                .rows("holds").single().rows("roles").first { it.value("title")=="New" }.value("id")
            owner.holds("assign",JSONObject().put("h",h).put("role",role).put("person",a.me).put("enabled",true))
            a.game("complete",id)
            online=true
            val resumed=client()
            resumed.holds("list",JSONObject())
            assertEquals(0,resumed.queued)
            assertEquals(1,resumed.rejected)
            assertEquals("closed",resumed.rejections.single().reason)
            assertTrue(resumed.outgoing.isEmpty() && resumed.waitingEntries.isEmpty())
            assertFalse(store.data.contains("Pending message"))
            assertEquals("Pending message",a.inbox(emptyList(),60,emptySet()).single().text)
            assertEquals(0,a.entries(emptyList()).count {it.kind=="reward"})
        } finally {owner.holds("delete",JSONObject().put("h",h))}
    }
    @Test fun pairingCountdownRoundsUpAndStopsAtZero() {
        val invite=Invitation("qr",expiresAt=400000L)
        assertEquals(300L,invite.secondsLeft(100000L))
        assertEquals(1L,invite.secondsLeft(399999L))
        assertEquals(0L,invite.secondsLeft(400000L))
        assertEquals(0L,invite.secondsLeft(400001L))
    }

    @Test fun resumePairingAfterRestartAndNetworkLoss(){
        assumeTrue(System.getenv("QH_INTEGRATION")=="1")
        val first=user("First")
        val state=State()
        var stopBeforeAccept=false
        fun phone()=DeviceRepository(state,"Second","ranchu"){!stopBeforeAccept || !state.read().has("pending")}
        val invite=phone().begin()
        assertEquals(invite,phone().resumePairing())
        assertFalse(phone().collect())
        first.grant(first.inspect(invite.qr))
        stopBeforeAccept=true
        assertThrows(java.io.IOException::class.java){phone().collect()}
        assertTrue(phone().pending())
        assertNull(phone().resumePairing())
        assertThrows(IllegalStateException::class.java){phone().begin()}
        assertThrows(IllegalStateException::class.java){phone().profile("Replacement","")}
        val savedBeforeAccept=state.data
        stopBeforeAccept=false
        assertTrue(phone().collect())
        // Simulate process death after server acceptance but before the vault update.
        state.data=savedBeforeAccept
        val resumed=phone()
        assertTrue(resumed.collect())
        resumed.sync()
        assertEquals("First",resumed.snapshot().name)
        assertEquals(2,resumed.snapshot().devices.size)
        assertFalse(resumed.pending())
        assertFalse(state.read().has("pairing"))
    }

    @Test fun expiredCancelledAndReplacedPairingCodesCannotLink(){
        assumeTrue(System.getenv("QH_INTEGRATION")=="1")
        val first=user("First")
        val state=State()
        fun phone()=DeviceRepository(state,"Second","ranchu")
        val expired=phone().begin()
        assertNull(phone().resumePairing(expired.expiresAt))
        assertThrows(PairingExpired::class.java){phone().collect()}
        val cancelled=phone().begin()
        phone().cancelPairing()
        assertNull(phone().resumePairing())
        assertThrows(IllegalStateException::class.java){first.inspect(cancelled.qr)}
        val current=phone().begin()
        assertThrows(IllegalStateException::class.java){first.inspect(cancelled.qr)}
        first.grant(first.inspect(current.qr))
        assertTrue(phone().collect())
    }

    @Test fun pairAndRevoke(){
        assumeTrue(System.getenv("QH_INTEGRATION")=="1")
        val first=user("First")
        val next=DeviceRepository(State(),"Second","ranchu")
        val invite=next.begin()
        val scanned=first.inspect(invite.qr)
        assertEquals(invite.code,scanned.code)
        first.grant(scanned)
        assertTrue(next.collect())
        next.sync()
        assertEquals(first.snapshot().name,next.snapshot().name)
        assertEquals(2,next.snapshot().devices.size)
        next.profile("Changed","avatar")
        next.sync()
        first.sync()
        assertEquals("Changed",first.snapshot().name)
        assertEquals("avatar",first.snapshot().avatar)
        first.revoke(next.snapshot().id)
        assertThrows(IllegalStateException::class.java){next.sync()}
        assertTrue(next.revoked)
        assertEquals(0,next.cachedHolds().length())
        assertThrows(IllegalStateException::class.java){next.channel("previous")}
    }

    @Test fun secondaryPhoneCanApproveAndSupplyHistoryToAThirdPhone(){
        assumeTrue(System.getenv("QH_INTEGRATION")=="1")
        val first=user("First")
        val h=first.holds("create",JSONObject().put("title","Multi")).getString("selected")
        fun linked(parent:DeviceRepository,label:String):DeviceRepository {
            val phone=DeviceRepository(State(),label,"ranchu")
            val ticket=phone.begin()
            val invitation=parent.inspect(ticket.qr)
            assertEquals(ticket.code,invitation.code)
            parent.grant(invitation)
            assertTrue(phone.collect())
            phone.sync()
            phone.holds("list",JSONObject())
            return phone
        }
        try {
            val author=first.channel(h)
            author.send("","Before pairing","","")
            val second=linked(first,"Second")
            val relay=second.channel(h)
            assertNull(relay.directory().rows("items").single().opt("packet").takeUnless { it==JSONObject.NULL })
            assertFalse(HistoryTransfer().step(author,author.directory()))
            val third=linked(second,"Third")
            assertFalse(HistoryTransfer().step(relay,relay.directory()))
            val reader=third.channel(h)
            val shared=reader.inbox(emptyList(),10,emptySet()).single()
            assertEquals("Before pairing",shared.text)
            reader.sendReceipts("read",mapOf(shared.id to shared.raw.value("signature")))
            relay.action("receipts",args=JSONObject()
                .put("states",JSONObject().put(shared.id,"delivered"))
                .put("versions",JSONObject().put(shared.id,shared.raw.value("signature"))))
            val receipt=author.directory().rows("items").single().rows("receipts").single()
            assertEquals(author.me,receipt.value("id"))
            assertTrue(receipt.getBoolean("seen"))
            assertTrue(receipt.getBoolean("keeper"))
            assertEquals(3,third.snapshot().devices.size)
            second.revoke(third.snapshot().id)
            assertThrows(IllegalStateException::class.java){reader.directory()}
        } finally { first.holds("delete",JSONObject().put("h",h)) }
    }

    @Test fun unchangedPollsDoNotRewriteTheVault() {
        assumeTrue(System.getenv("QH_INTEGRATION")=="1")
        val store=State()
        val owner=DeviceRepository(store,"Phone","ranchu").apply {profile("Keeper","");sync()}
        val h=owner.holds("create",JSONObject().put("title","Quiet")).value("selected")
        try {
            val chat=owner.channel(h)
            chat.send("","first","","")
            var letters=emptyList<Letter>()
            fun poll(){letters=chat.inbox(letters,60,emptySet())}
            fun savesDuring(action:()->Unit):Int {
                val before=store.saves
                repeat(3){action()}
                return store.saves-before
            }
            repeat(2){poll()}
            assertEquals(0,savesDuring(::poll))
            assertTrue(letters.single().raw.value("epoch").isNotBlank())
            chat.send("","second","","")
            assertTrue(savesDuring(::poll)>0)
            assertEquals(0,savesDuring(::poll))
            assertEquals(listOf("second","first"),letters.map { it.text })

            owner.sync()
            val seen=owner.snapshot().devices.single().seen
            assertEquals(0,savesDuring(owner::sync))
            assertNotEquals(seen,owner.snapshot().devices.single().seen)
            val next=DeviceRepository(State(),"Second","ranchu")
            owner.grant(owner.inspect(next.begin().qr))
            assertTrue(next.collect())
            assertTrue(savesDuring(owner::sync)>0)
            assertEquals(2,DeviceRepository(store,"Phone","ranchu").snapshot().devices.size)
            assertEquals(0,savesDuring(owner::sync))
        } finally {owner.holds("delete",JSONObject().put("h",h))}
    }

    @Test fun backgroundRefreshKeepsTheOfflineChat() {
        assumeTrue(System.getenv("QH_INTEGRATION")=="1")
        var online=true
        val store=State()
        fun phone()=DeviceRepository(store,"Phone","ranchu"){online}
        val owner=phone().apply {profile("Keeper","");sync()}
        val h=owner.holds("create",JSONObject().put("title","Offline chat")).value("selected")
        try {
            val chat=owner.channel(h)
            repeat(30){chat.send("","message $it","","")}
            chat.inbox(emptyList(),60,emptySet())
            chat.recent()
            online=false
            val offline=phone().channel(h).inbox(emptyList(),60,emptySet())
            assertEquals((29 downTo 0).map { "message $it" },offline.map { it.text })
        } finally {
            online=true
            owner.holds("delete",JSONObject().put("h",h))
        }
    }

    @Test fun unchangedListsAreNeitherSentNorSavedAgain() {
        assumeTrue(System.getenv("QH_INTEGRATION")=="1")
        var online=true
        val store=State()
        fun phone()=DeviceRepository(store,"Phone","ranchu"){online}
        val owner=phone().apply {profile("Keeper","");sync()}
        val h=owner.holds("create",JSONObject().put("title","Polling")).value("selected")
        try {
            val chat=owner.channel(h)
            chat.send("","hello","","")
            chat.save("Version 0")
            val id=chat.entries(emptyList()).single().id
            for(i in 1..60) chat.save("Version $i",id)
            owner.holds("list",JSONObject())
            chat.recent()
            chat.directory()
            val feed=chat.timeline(EventFeed())
            assertEquals(1,feed.pages)
            assertNotNull(feed.cursor)
            val saves=store.saves
            val letters=chat.recent()
            repeat(3) {
                owner.holds("list",JSONObject())
                assertSame(letters,chat.recent())
                chat.entries(feed.entries)
                assertSame(feed,chat.timeline(feed))
            }
            assertEquals(saves,store.saves)

            // The remaining revisions follow once, and stay complete after another edit.
            fun EventFeed.titles()=entries.map { it.title }
            val all=chat.timeline(feed,java.time.Instant.EPOCH)
            assertNull(all.cursor)
            assertEquals((0..60).map { "Version $it" }.toSet(),all.titles().toSet())
            assertEquals(61,all.entries.size)
            chat.save("Version 61",id)
            val edited=chat.timeline(all)
            assertEquals(62,edited.entries.size)
            assertEquals(62,edited.titles().toSet().size)
            assertTrue(chat.timeline(feed,edited.entries.first().row.value("created").let(java.time.Instant::parse)).covers(null))

            // After a restart, offline events still include the current quest and the newest revisions.
            online=false
            val offline=phone().channel(h).timeline(EventFeed())
            assertEquals("Version 61",offline.titles().first())
            assertEquals(51,offline.entries.size)
        } finally {
            online=true
            owner.holds("delete",JSONObject().put("h",h))
        }
    }

    @Test fun offlineAdministrationIsSentOnceAndNeverOverwritesNewerChanges() {
        assumeTrue(System.getenv("QH_INTEGRATION")=="1")
        var online=true
        val store=State()
        fun phone()=DeviceRepository(store,"Phone","ranchu"){online}
        val keeper=phone().apply {profile("Keeper","");sync()}
        val member=user("Member")
        val h=keeper.holds("create",JSONObject().put("title","Admin")).value("selected")
        try {
            val token=keeper.holds("invite",JSONObject().put("h",h).put("uses",1).put("review",false)).value("code")
            val person=member.holds("join",JSONObject().put("code",token)).value("me")
            val roles=keeper.holds("createRole",JSONObject().put("h",h).put("title","Team").put("color",1)).rows("holds").single().rows("roles")
            val role=roles.first { it.value("title")=="Team" }.value("id")
            fun args()=JSONObject().put("h",h).put("role",role)
            keeper.saveDrafts(listOf(JSONObject().put("h",h).put("kind","chat").put("text","Later")))
            online=false
            assertTrue(keeper.holds("assign",args().put("person",person).put("enabled",true)).getBoolean("queued"))
            assertTrue(keeper.holds("rules",args().put("key","pin").put("value","yes").put("was",JSONObject().put("value","unset"))).getBoolean("queued"))
            assertThrows(java.io.IOException::class.java) { keeper.holds("transfer",JSONObject().put("h",h).put("person",person)) }
            assertEquals(2,phone().queued)
            online=true
            // The first command reached the server, but the connection dropped before the answer.
            val resumed=phone()
            resumed.call("sync","commit",JSONObject(store.data).rows("pendingOps").first())
            resumed.call("hold","rules",args().put("key","pin").put("value","no").put("nick","Keeper"))
            val group=resumed.holds("list",JSONObject()).rows("holds").single()
            assertEquals(0,resumed.queued)
            assertEquals(1,resumed.rejected)
            assertTrue(role in group.rows("members").single { it.value("person")==person }.strings("roles"))
            assertFalse(group.rows("roles").single { it.value("id")==role }.getJSONObject("rules").getBoolean("pin"))
            assertEquals("Later",resumed.drafts.single().value("text"))
            resumed.holds("delete",JSONObject().put("h",h))
            assertTrue(phone().drafts.isEmpty())
        } finally {
            online=true
            runCatching { phone().holds("delete",JSONObject().put("h",h)) }
        }
    }

    @Test fun roleLossRemovesFilesAndOlderEvents() {
        assumeTrue(System.getenv("QH_INTEGRATION")=="1")
        val keeper=user("Keeper")
        val member=user("Member")
        val h=keeper.holds("create",JSONObject().put("title","Files")).value("selected")
        val roots=List(2) { kotlin.io.path.createTempDirectory("blobs").toFile() }
        try {
            val token=keeper.holds("invite",JSONObject().put("h",h).put("uses",1).put("review",false)).value("code")
            val person=member.holds("join",JSONObject().put("code",token)).value("me")
            val role=keeper.holds("createRole",JSONObject().put("h",h).put("title","Team").put("color",1))
                .rows("holds").single().rows("roles").first { it.value("title")=="Team" }.value("id")
            fun assign(enabled:Boolean)=keeper.holds("assign",JSONObject().put("h",h).put("role",role).put("person",person).put("enabled",enabled))
            assign(true)
            val author=keeper.channel(h)
            val reader=member.channel(h)
            fun upload():String {
                val id=java.util.UUID.randomUUID().toString()
                author.rpc("blob","put",JSONObject().put("id",id).put("cipher","c".repeat(60)))
                return id
            }
            fun meta(id:String)=JSONObject().put("id",id).put("name","a").put("mime","text/plain").put("key","k")
            val shared=upload()
            val edited=upload()
            val deleted=upload()
            author.send(role,"team","","",meta(shared))
            author.send("","everyone","","",meta(edited))
            author.send("","short","","",meta(deleted))
            author.send("","again","","",meta(deleted))
            val (own,copy)=roots.map { BlobCache(it) }
            for(id in listOf(shared,edited,deleted)) for(cache in listOf(own,copy)) cache.write(h,id,ByteArray(8))
            fun sweep() { author.sweepFiles(own);reader.sweepFiles(copy) }
            fun BlobCache.kept()=listOf(shared,edited,deleted).filter { read(h,it)!=null }
            sweep()
            assertEquals(listOf(shared,edited,deleted),copy.kept())
            fun message(text:String)=author.inbox(emptyList(),20,setOf(role)).first { it.text==text }.id
            // Two messages share this file. Deleting one keeps it.
            author.action("delete",message("short"))
            author.send("","no file","",message("everyone"))
            sweep()
            assertEquals(listOf(shared,deleted),copy.kept())
            author.action("delete",message("again"))
            sweep()
            assertEquals(listOf(shared),copy.kept())
            assign(false)
            sweep()
            assertTrue(copy.kept().isEmpty())
            // The sender can still answer a recovery request.
            assertTrue(shared in own.kept())
        } finally {
            roots.forEach { it.deleteRecursively() }
            keeper.holds("delete",JSONObject().put("h",h))
        }
    }

    private class Shared(val keeper:DeviceRepository,val h:String,val store:State,val phone:()->DeviceRepository,val quest:String) {
        var online=true
    }
    // The member gives a quest while online. Both people can edit it.
    private fun withQuest(test:Shared.()->Unit) {
        assumeTrue(System.getenv("QH_INTEGRATION")=="1")
        val keeper=user("Keeper")
        val store=State()
        lateinit var shared:Shared
        var ready=false
        fun phone()=DeviceRepository(store,"Phone","ranchu"){!ready || shared.online}
        val member=phone().apply {profile("Member","");sync()}
        val h=keeper.holds("create",JSONObject().put("title","Edits")).value("selected")
        try {
            val invite=keeper.holds("invite",JSONObject().put("h",h).put("uses",1).put("review",false))
            member.holds("join",JSONObject().put("code",invite.value("code")))
            keeper.holds("list",JSONObject())
            val channel=member.channel(h)
            channel.save("Original")
            channel.recent()
            shared=Shared(keeper,h,store,::phone,channel.entries(emptyList()).single().id)
            ready=true
            shared.test()
        } finally { keeper.holds("delete",JSONObject().put("h",h)) }
    }
    private fun Channel.save(title:String,id:String="",replaces:String?=null,args:JSONObject=JSONObject()):Submission {
        val current=if(id.isBlank())null else entries(emptyList()).single { it.id==id }
        val base=current?.row?.getJSONObject("data")?.value("signature")
        for((key,value) in listOf("kind" to "quest","visibility" to "all","giver" to (current?.giver ?: me))) if(!args.has(key)) args.put(key,value)
        return storeEntry(args.put("config",JSONObject()),JSONObject().put("title",title),id,base,replaces)
    }
    private fun Channel.titles()=entries(emptyList()).map { it.title }.sorted()

    @Test fun rejectedQuestEditSurvivesRestartAndCanBeResubmitted()=withQuest {
        online=false
        val sent=phone().channel(h).save("Offline version",quest)
        assertTrue(sent.queued)
        val waiting=phone().savedEdits.single()
        assertEquals(sent.job,waiting.job)
        assertFalse(waiting.failed)
        // The queued command holds only ciphertext.
        assertFalse(JSONObject(store.data).getJSONArray("pendingOps").toString().contains("Offline version"))
        keeper.channel(h).save("Keeper version",quest)
        online=true
        phone().holds("list",JSONObject())
        val resumed=phone()
        assertEquals(0,resumed.queued)
        assertEquals(0,resumed.rejected)
        val rejected=resumed.savedEdits.single()
        assertEquals(sent.job,rejected.job)
        assertTrue(rejected.failed)
        assertTrue(rejected.conflict)
        assertEquals("Offline version",rejected.title)
        assertEquals(quest,rejected.entry)
        val channel=resumed.channel(h)
        assertEquals(listOf("Keeper version"),channel.titles())
        assertEquals(1,resumed.savedEdits.size)
        val revised=channel.save("Merged version",quest,rejected.job)
        assertFalse(revised.queued)
        assertNotEquals(sent.job,revised.job)
        assertTrue(phone().savedEdits.isEmpty())
        assertEquals(listOf("Merged version"),keeper.channel(h).titles())
    }

    @Test fun revisedEditCanBeQueuedAgain()=withQuest {
        online=false
        phone().channel(h).save("First try",quest)
        keeper.channel(h).save("Keeper version",quest)
        online=true
        val resumed=phone()
        resumed.holds("list",JSONObject())
        resumed.channel(h).titles()
        val rejected=resumed.savedEdits.single().job
        online=false
        val revised=resumed.channel(h).save("Second try",quest,rejected)
        val waiting=phone().savedEdits.single()
        assertEquals(revised.job,waiting.job)
        assertFalse(waiting.failed)
        online=true
        phone().holds("list",JSONObject())
        assertTrue(phone().savedEdits.isEmpty())
        assertEquals(0,phone().rejected)
        assertEquals(listOf("Second try"),keeper.channel(h).titles())
    }

    @Test fun lostResponseAndExpiredSessionDoNotRejectOrRepeatQueuedWork()=withQuest {
        online=false
        phone().channel(h).save("Changed offline",quest)
        phone().channel(h).save("New offline")
        assertEquals(2,phone().queued)
        online=true
        // The server refuses the access token before it reads the queued command.
        store.data=JSONObject(store.data).put("access","expired").toString()
        assertThrows(SessionExpired::class.java){phone().holds("list",JSONObject())}
        assertEquals(2,phone().queued)
        assertTrue(phone().savedEdits.none { it.failed })
        val beforeResponse=store.data
        phone().holds("list",JSONObject())
        assertTrue(phone().savedEdits.isEmpty())
        // Simulate process death after the server committed but before the vault was updated.
        store.data=JSONObject(beforeResponse).put("until",0).toString()
        phone().holds("list",JSONObject())
        assertEquals(0,phone().queued)
        assertEquals(0,phone().rejected)
        assertTrue(phone().savedEdits.isEmpty())
        assertEquals(listOf("Changed offline","New offline"),keeper.channel(h).titles())
    }

    @Test fun rejectedEditIsRemovedWhenQuestAccessIsLost()=withQuest {
        online=false
        phone().channel(h).save("Private text",quest)
        keeper.channel(h).run {save("Hidden",quest,args=JSONObject().put("visibility","private").put("recipient",me).put("giver",me))}
        online=true
        val resumed=phone()
        resumed.holds("list",JSONObject())
        assertTrue(resumed.channel(h).titles().isEmpty())
        assertTrue(phone().savedEdits.isEmpty())
        assertEquals(1,phone().rejected)
        assertFalse(store.data.contains("Private text"))
    }

    @Test fun rejectedEditIsRemovedWithHoldMembership()=withQuest {
        val member=JSONObject(store.data).value("owner")
        online=false
        phone().channel(h).save("Private text",quest)
        phone().channel(h).save("New private text")
        keeper.holds("kick",JSONObject().put("h",h).put("person",member))
        online=true
        phone().holds("list",JSONObject())
        assertTrue(phone().savedEdits.isEmpty())
        assertEquals(2,phone().rejected)
        assertFalse(store.data.contains("rivate text"))
    }
}
