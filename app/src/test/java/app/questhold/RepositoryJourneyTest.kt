package app.questhold

import org.json.JSONObject
import org.junit.Test
import org.junit.Assert.*
import org.junit.Assume.assumeTrue

class RepositoryJourneyTest {
    @Test fun inviteLinkIsLossless(){
        for(i in 0..255 step 16) {
            val token=(i until i+16).joinToString(""){it.toString(16).padStart(2,'0')}
            assertEquals(token,InviteLink.code(InviteLink.of(token)))
            assertEquals(token,InviteLink.code(token))
        }
        assertEquals("",InviteLink.code("https://example.com/"+"a".repeat(32)))
        assertEquals("",InviteLink.code("apple ".repeat(16)))
        assertEquals("",InviteLink.code("questhold://join/extra/"+"a".repeat(32)))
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
            for(input in listOf(InviteLink.of(token),token)) {
                val info=guest.previewInvite(InviteLink.code(input))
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

    @Test fun outdatedVersionKeepsSavedContentAndSendsNothing() {
        assumeTrue(System.getenv("QH_INTEGRATION")=="1")
        val store=State()
        val current=DeviceRepository(store,"Phone","ranchu").apply { profile("Keeper","");sync() }
        val h=current.holds("create",JSONObject().put("title","Old app")).value("selected")
        try {
            val chat=current.channel(h)
            chat.send("","Saved message","","")
            chat.inbox(emptyList(),60)
            // The server accepts 0 and later, so this version counts as too old.
            val old=DeviceRepository(store,"Phone","ranchu",version=-1)
            assertFalse(old.outdated)
            assertThrows(UpdateRequired::class.java) { old.sync() }
            assertTrue(old.outdated)
            assertEquals("Saved message",old.channel(h).inbox(emptyList(),60).single().text)
            assertThrows(UpdateRequired::class.java) { old.channel(h).send("","Too old","","") }
            assertThrows(UpdateRequired::class.java) { old.holds("settings",JSONObject().put("h",h)) }
            assertEquals(0,old.queued)
            // Remembered after a restart without a connection.
            val offline=DeviceRepository(store,"Phone","ranchu",-1){false}
            assertTrue(offline.outdated)
            assertThrows(UpdateRequired::class.java) { offline.channel(h).send("","Too old","","") }
            // The updated app continues at once.
            val updated=DeviceRepository(store,"Phone","ranchu")
            assertFalse(updated.outdated)
            updated.sync()
            updated.channel(h).send("","Updated","","")
            assertEquals(2,updated.channel(h).inbox(emptyList(),60).size)
        } finally { DeviceRepository(store,"Phone","ranchu").holds("delete",JSONObject().put("h",h)) }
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
            b.inbox(emptyList(),60)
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
            assertEquals("Pending message",a.inbox(emptyList(),60).single().text)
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

    private fun linked(parent:DeviceRepository,label:String):DeviceRepository {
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
    @Test fun secondaryPhoneCanApproveAndSupplyHistoryToAThirdPhone(){
        assumeTrue(System.getenv("QH_INTEGRATION")=="1")
        val first=user("First")
        val h=first.holds("create",JSONObject().put("title","Multi")).getString("selected")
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
            val shared=reader.inbox(emptyList(),10).single()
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
            fun poll(){letters=chat.inbox(letters,60)}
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
            chat.inbox(emptyList(),60)
            chat.recent()
            online=false
            val offline=phone().channel(h).inbox(emptyList(),60)
            assertEquals((29 downTo 0).map { "message $it" },offline.map { it.text })
        } finally {
            online=true
            owner.holds("delete",JSONObject().put("h",h))
        }
    }

    @Test fun savedListsOpenWithoutARequestUntilAccessChanges() {
        assumeTrue(System.getenv("QH_INTEGRATION")=="1")
        var requests=0
        fun phone(store:State,name:String)=DeviceRepository(store,name,"ranchu"){requests++;true}
        val (first,second)=List(2) { State() }
        val keeper=phone(first,"Keeper").apply {profile("Keeper","");sync()}
        val member=phone(second,"Member").apply {profile("Member","");sync()}
        val h=keeper.holds("create",JSONObject().put("title","Saved")).value("selected")
        try {
            val token=keeper.holds("invite",JSONObject().put("h",h).put("uses",1).put("review",false)).value("code")
            val person=member.holds("join",JSONObject().put("code",token)).value("me")
            val role=keeper.holds("createRole",JSONObject().put("h",h).put("title","Team").put("color",1))
                .rows("holds").single().rows("roles").first { it.value("title")=="Team" }.value("id")
            fun assign(enabled:Boolean)=keeper.holds("assign",JSONObject().put("h",h).put("role",role).put("person",person).put("enabled",enabled))
            assign(true)
            member.holds("list",JSONObject())
            val author=keeper.channel(h)
            author.send("","everyone","","")
            author.send(role,"team","","")
            author.save("Open quest")
            author.save("Team quest",args=JSONObject().put("visibility","role").put("role",role))
            fun DeviceRepository.read()=channel(h).run { keepChat(h,inbox(emptyList(),60),timeline(EventFeed())) }
            fun DeviceRepository.texts()=shown[h]?.letters?.map { it.text }
            member.read()
            // The Keeper is not in the role, but reads its messages at once.
            keeper.read()
            assertEquals(listOf("team","everyone"),keeper.texts())

            val saves=first.saves+second.saves
            requests=0
            val restarted=phone(second,"Member")
            val boss=phone(first,"Keeper")
            for(repo in listOf(restarted,boss)) {
                assertNull(repo.shown[h])
                repo.openSaved(h)
                assertEquals(setOf("Open quest","Team quest"),repo.shown.getValue(h).entries!!.map { it.title }.toSet())
                assertEquals(setOf("Open quest","Team quest"),repo.shown.getValue(h).events.entries.map { it.title }.toSet())
            }
            assertEquals(listOf("team","everyone"),restarted.texts())
            assertEquals(listOf("team","everyone"),boss.texts())
            assertEquals(0,requests)
            assertEquals(saves,first.saves+second.saves)
            // Nothing changed on the server, so the opened copy stays valid.
            val events=restarted.shown.getValue(h).events
            assertSame(events,restarted.channel(h).timeline(events))

            assign(false)
            restarted.holds("list",JSONObject())
            assertNull(restarted.shown[h])
            assertTrue(h in restarted.accessChanged)
            restarted.openSaved(h)
            assertNull(restarted.shown[h])
            restarted.read()
            assertFalse("team" in restarted.texts()!!)
            keeper.holds("kick",JSONObject().put("h",h).put("person",person))
            restarted.holds("list",JSONObject())
            assertNull(restarted.shown[h])
        } finally { keeper.holds("delete",JSONObject().put("h",h)) }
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
            fun message(text:String)=author.inbox(emptyList(),20).first { it.text==text }.id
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
    // The member gives a quest while online. Only the member can edit it, on any linked device.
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

    // The app shows its own prediction before the server answers, so both must agree on every action.
    @Test fun predictedResultsMatchTheServer() {
        assumeTrue(System.getenv("QH_INTEGRATION")=="1")
        val owner=user("Keeper")
        val other=user("Member")
        val h=owner.holds("create",JSONObject().put("title","Prediction")).value("selected")
        try {
            other.holds("join",JSONObject().put("code",owner.holds("invite",JSONObject().put("h",h).put("uses",1).put("review",false)).value("code")))
            owner.holds("list",JSONObject())
            val boss=owner.channel(h)
            val guest=other.channel(h)
            fun JSONObject.facts()=(listOf("state","giver","recipient","visibility","completed_by","done_by").associateWith { value(it) }+
                listOf("overdue","requested","disputed").associateWith { optBoolean(it) }+mapOf("volunteers" to strings("volunteers"),
                "minutes" to getJSONObject("config").optInt("minutes"),"closed" to (value("state") !in listOf("active","review","running")),
                "times" to listOf("finish","deadline").filter { value(it).isNotBlank() }))
            fun same(what:String,expected:JSONObject?,actual:JSONObject?) {
                assertEquals(what,expected?.facts(),actual?.facts())
                // Both clocks take part, so allow a few seconds.
                if(expected!=null && actual!=null) for(key in listOf("finish","deadline")) if(expected.value(key).isNotBlank())
                    assertEquals("$what: $key",instant(expected.value(key)).epochSecond.toDouble(),instant(actual.value(key)).epochSecond.toDouble(),20.0)
            }
            fun Channel.check(op:String,id:String,args:JSONObject=JSONObject()) {
                val change=LocalChange(h,"game",op,id,args)
                val expected=entries(emptyList()).with(listOf(change),me,me==boss.me).find { it.id==id }
                game(op,id,args)
                val actual=entries(emptyList()).find { it.id==id }
                same("$op as "+(if(me==boss.me)"keeper" else "member"),expected?.row,actual?.row)
            }
            fun Channel.refused(op:String,id:String) {
                val before=entries(emptyList())
                assertThrows(IllegalStateException::class.java){game(op,id)}
                same("$op refused",before.with(listOf(LocalChange(h,"game",op,id)),me,me==boss.me).single { it.id==id }.row,before.single { it.id==id }.row)
            }
            fun Channel.make(kind:String,recipient:String="",config:JSONObject=JSONObject(),deadline:String=""):String {
                val id=java.util.UUID.randomUUID().toString()
                val args=JSONObject().put("kind",kind).put("giver",me).put("visibility","all").put("recipient",recipient.ifBlank { null })
                    .put("config",config).put("deadline",deadline.ifBlank { null })
                val clear=JSONObject().put("title","Entry")
                val change=LocalChange(h,"game","new",id,args,clear)
                val expected=emptyList<Entry>().with(listOf(change),me,me==boss.me).single()
                storeEntry(args,clear,"",ref=id)
                val actual=entries(emptyList()).single { it.id==id }
                same("new $kind $config",expected.row,actual.row)
                assertEquals(expected.title,actual.title)
                // A change that already reached the list never adds a second row.
                assertEquals(1,entries(emptyList()).with(listOf(change),me,me==boss.me).count { it.id==id })
                return id
            }
            val soon=java.time.Instant.now().plusSeconds(3600).toString()
            val past=java.time.Instant.now().minusSeconds(3600).toString()
            guest.make("quest",deadline=soon).let { guest.check("take",it,JSONObject().put("on",true));boss.check("take",it,JSONObject().put("on",true))
                guest.check("take",it,JSONObject().put("on",false));guest.check("complete",it);guest.check("undo",it);guest.check("complete",it) }
            val old=boss.make("quest",guest.me)
            val edit=JSONObject().put("kind","quest").put("giver",boss.me).put("visibility","all").put("recipient",guest.me).put("deadline",past).put("config",JSONObject())
            boss.entries(emptyList()).single { it.id==old }.let { item ->
                val expected=listOf(item).with(listOf(LocalChange(h,"game","edit",old,edit,JSONObject().put("title","New name"))),boss.me,true).single()
                boss.storeEntry(edit,JSONObject().put("title","New name"),old,item.row.getJSONObject("data").value("signature"))
                assertEquals("New name",expected.title)
                assertEquals("New name",boss.entries(emptyList()).single { it.id==old }.title)
            }
            boss.check("complete",old);boss.check("undo",old)
            boss.check("cancel",boss.make("quest"));boss.check("fail",boss.make("quest"));boss.check("remove",boss.make("quest"))
            val reward=boss.make("reward",guest.me)
            guest.check("request",reward);boss.check("start",reward);guest.check("contest",reward);guest.check("start",reward)
            boss.make("reward",guest.me).let { boss.check("start",it);guest.check("start",it) }
            for(minutes in listOf(0,90)) {
                val timed=JSONObject().put("minutes",minutes)
                boss.check("start",boss.make("penalty",guest.me,timed))
                boss.make("penalty",guest.me,timed).let { guest.check("start",it);boss.check("contest",it);boss.check("start",it) }
            }
            val running=boss.make("penalty",guest.me,JSONObject().put("minutes",90))
            boss.check("shorten",running,JSONObject().put("minutes",60));boss.check("start",running)
            boss.check("shorten",running,JSONObject().put("minutes",30));boss.check("finish",running)
            boss.check("cancel",boss.make("penalty",guest.me))
            // Giver and recipient are both other people. The Keeper decides at once.
            val third=user("Third")
            third.holds("join",JSONObject().put("code",owner.holds("invite",JSONObject().put("h",h).put("uses",1).put("review",false)).value("code")))
            val toKeeper=boss.make("reward",third.channel(h).me)
            boss.check("start",toKeeper)

            // Every choice of who starts a reward or penalty, with and without an end.
            for(kind in listOf("reward","penalty")) for(days in listOf(0,3)) {
                val reward=kind=="reward"
                fun given(mode:String)=boss.make(kind,guest.me,JSONObject().put(kind+"Start",mode).apply {
                    if(days>0) { if(reward) put("validDays",days) else put("minutes",days*1440) }
                })
                given("now").let {
                    guest.refused("start",it)
                    if(!reward && days>0) boss.check("shorten",it,JSONObject().put("minutes",1440))
                    (if(reward)guest else boss).check("finish",it)
                }
                given("me").let { guest.refused("start",it);guest.check("request",it);boss.check("start",it);boss.check("finish",it) }
                given("them").let {
                    if(reward) { guest.check("request",it);boss.check("start",it);guest.check("contest",it);guest.check("start",it) }
                    else {
                        boss.refused("start",it);guest.refused("request",it);guest.check("start",it)
                        // Shorter than the time already served.
                        if(days>0) boss.check("shorten",it,JSONObject().put("minutes",0)) else boss.check("cancel",it)
                    }
                }
            }
            val outsider=third.channel(h).me
            for(kind in listOf("reward","penalty")) {
                boss.check("start",guest.make(kind,outsider,JSONObject().put(kind+"Start","me")))
                boss.refused("start",guest.make(kind,boss.me,JSONObject().put(kind+"Start","me")))
            }

            // Handing over an overdue quest takes its penalty back, and undoing returns the same one. The reward stays lost.
            val stakes=JSONObject().put("reward",true).put("penalty",true).put("rewardStart","them").put("penaltyStart","now").put("minutes",1440).put("validDays",7)
            val passed=java.util.UUID.randomUUID().toString()
            fun terms(person:String,restore:Boolean=false)=JSONObject().put("kind","quest").put("giver",boss.me).put("visibility","all")
                .put("recipient",person.ifBlank { null }).put("deadline",past).put("config",if(person.isBlank())JSONObject() else JSONObject(stakes.toString())).apply { if(restore)put("restore",true) }
            val text=JSONObject().put("title","Passed on").put("reward","Prize").put("penalty","Dishes")
            boss.storeEntry(terms(guest.me),text,"",ref=passed)
            fun family(list:List<Entry>)=list.filter { it.id==passed || it.row.value("parent")==passed }.sortedBy { it.kind }
            fun hand(vararg steps:LocalChange):List<Entry> {
                val before=boss.entries(emptyList())
                val expected=family(before.with(steps.toList(),boss.me,true))
                var base=before.single { it.id==passed }.row.getJSONObject("data").value("signature")
                for(step in steps) base=boss.storeEntry(JSONObject(step.args.toString()),text,passed,base).signature
                val actual=family(boss.entries(emptyList()))
                assertEquals(expected.map { it.id },actual.map { it.id })
                expected.zip(actual).forEach { (one,two) -> same("handed over: "+one.kind,one.row,two.row) }
                return actual
            }
            fun step(person:String,former:Entry?=null,restore:Boolean=false)=LocalChange(h,"game","edit",passed,terms(person,restore),text,former=former)
            val penalty=family(boss.entries(emptyList())).single { it.kind=="penalty" }
            assertEquals("running",penalty.state)
            assertEquals(1,hand(step(outsider)).size)
            assertEquals(penalty.id,hand(step(guest.me,penalty,true)).single { it.kind=="penalty" }.id)
            // Both still on their way.
            assertEquals(penalty.id,hand(step(outsider),step(guest.me,restore=true)).single { it.kind=="penalty" }.id)
            assertEquals(1,hand(step(outsider),step(""),step(outsider,restore=true)).size)
            boss.check("complete",passed)
            assertEquals("late",family(boss.entries(emptyList())).single().state)
        } finally { owner.holds("delete",JSONObject().put("h",h)) }
    }

    // The phone goes back to an older copy of its data, as after restoring a snapshot.
    @Test fun messageRecoversAfterThePhoneLosesItsSession()=withQuest {
        fun Channel.texts()=inbox(emptyList(),20).map { it.text }
        val before=store.data
        phone().channel(h).send("","from the phone","","")
        assertTrue("from the phone" in keeper.channel(h).texts())
        store.data=before
        keeper.channel(h).send("","reply","","")
        assertFalse("reply" in phone().channel(h).texts())
        keeper.channel(h).texts()
        assertTrue("reply" in phone().channel(h).texts())
        keeper.channel(h).send("","next reply","","")
        assertTrue("next reply" in phone().channel(h).texts())
    }

    @Test fun refusedMessageCanBeSentAgainAfterRestart()=withQuest {
        val note=JSONObject().put("role","").put("text","Refused once").put("reply","")
        val change=LocalChange(h,"chat","send",java.util.UUID.randomUUID().toString(),content=note)
        phone().keepUnsent(change,"read only")
        val restarted=phone()
        val failed=restarted.outgoing.single()
        assertTrue(failed.failed)
        assertEquals("read only",failed.reason)
        restarted.resolveSend(failed.job,true)
        assertTrue(restarted.outgoing.isEmpty())
        assertEquals(1,keeper.channel(h).inbox(emptyList(),60).count { it.text=="Refused once" })
    }

    @Test fun queuedChangesShowTheirResultAfterRestart()=withQuest {
        online=false
        val channel=phone().channel(h)
        val fresh=channel.save("Added offline")
        channel.game("complete",quest,title="Original")
        channel.send("","Written offline","","")
        val restarted=phone()
        val again=restarted.channel(h)
        val shown=again.entries(emptyList()).with(restarted.queuedChanges.filter { it.kind=="game" },again.me,false)
        assertEquals("done",shown.single { it.id==quest }.state)
        assertEquals("Added offline",shown.single { it.id!=quest }.title)
        val letters=emptyList<Letter>().with(restarted.queuedChanges.filter { it.kind=="chat" },again.me,"Member",null,true)
        assertEquals("Written offline",letters.single().text)
        assertTrue(fresh.queued)
        // Lists read from this device do not count as an answer from the server.
        assertEquals(0L,restarted.refreshes)
    }

    @Test fun rejectedQuestEditSurvivesRestartAndCanBeResubmitted()=withQuest {
        val tablet=linked(phone(),"Tablet").channel(h)
        assertEquals("edit",assertThrows(IllegalStateException::class.java){keeper.channel(h).save("Keeper version",quest)}.message)
        online=false
        val sent=phone().channel(h).save("Offline version",quest)
        assertTrue(sent.queued)
        val waiting=phone().savedEdits.single()
        assertEquals(sent.job,waiting.job)
        assertFalse(waiting.failed)
        // The queued command holds only ciphertext.
        assertFalse(JSONObject(store.data).getJSONArray("pendingOps").toString().contains("Offline version"))
        tablet.save("Tablet version",quest)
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
        assertEquals(listOf("Tablet version"),channel.titles())
        assertEquals(1,resumed.savedEdits.size)
        val revised=channel.save("Merged version",quest,rejected.job)
        assertFalse(revised.queued)
        assertNotEquals(sent.job,revised.job)
        assertTrue(phone().savedEdits.isEmpty())
        assertEquals(listOf("Merged version"),keeper.channel(h).titles())
    }

    @Test fun revisedEditCanBeQueuedAgain()=withQuest {
        val tablet=linked(phone(),"Tablet").channel(h)
        online=false
        phone().channel(h).save("First try",quest)
        tablet.save("Tablet version",quest)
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

    // Every move is a full edit based on the version before it, as in AccountModel.revise.
    @Test fun movesFollowEachOtherAndAConflictGoesBack()=withQuest {
        val tablet=linked(phone(),"Tablet").channel(h)
        fun Channel.version()=entries(emptyList()).single().row.getJSONObject("data").value("signature")
        fun Channel.move(title:String,base:String)=storeEntry(JSONObject().put("kind","quest").put("visibility","all").put("giver",me)
            .put("config",JSONObject()),JSONObject().put("title",title),quest,base)
        val first=phone().channel(h)
        val start=first.version()
        val second=first.move("Second",first.move("First",start).signature)
        assertEquals(listOf("Second"),keeper.channel(h).titles())
        assertEquals("quest changed",assertThrows(IllegalStateException::class.java){first.move("Stale",start)}.message)
        // Two moves without a connection, sent after a restart.
        assertEquals(second.signature,first.version())
        online=false
        val fourth=phone().channel(h).run { move("Fourth",move("Third",second.signature).signature) }
        assertTrue(fourth.queued)
        val waiting=phone()
        assertEquals("Fourth",waiting.channel(h).entries(emptyList()).with(waiting.queuedChanges,first.me,false).single().title)
        online=true
        phone().holds("list",JSONObject())
        assertEquals(0,phone().queued)
        assertTrue(phone().savedEdits.isEmpty())
        assertEquals(listOf("Fourth"),keeper.channel(h).titles())
        // Someone else's edit wins over both waiting moves. They stay readable and the list goes back.
        assertEquals(fourth.signature,phone().channel(h).version())
        online=false
        phone().channel(h).run { move("Sixth",move("Fifth",fourth.signature).signature) }
        tablet.save("Tablet version",quest)
        online=true
        val back=phone()
        back.holds("list",JSONObject())
        assertEquals(listOf("Fifth","Sixth"),back.savedEdits.map { it.title })
        assertTrue(back.savedEdits.all { it.failed && it.conflict })
        assertTrue(back.queuedChanges.isEmpty())
        val channel=back.channel(h)
        assertEquals(listOf("Tablet version"),channel.titles())
        val saves=store.saves
        repeat(3) { channel.titles() }
        assertEquals("An unchanged poll must save nothing",saves,store.saves)
    }

    @Test fun rejectedEditIsRemovedWhenQuestAccessIsLost()=withQuest {
        online=false
        phone().channel(h).save("Private text",quest)
        keeper.channel(h).game("remove",quest)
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
