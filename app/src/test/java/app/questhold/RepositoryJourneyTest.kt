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
            assertEquals(token,InvitePhrase.decode("questhold://join/"+token))
        }
        assertEquals("",InvitePhrase.decode("https://example.com/"+"a".repeat(32)))
        assertEquals("",InvitePhrase.decode("apple ".repeat(15)))
    }
    private class State:StateStore {
        var data="{}"
        override fun read()=JSONObject(data)
        override fun save(state:JSONObject){ data=state.toString() }
    }
    private fun user(name:String)=DeviceRepository(State(),name,"ranchu").apply {
        profile(name,"");sync();holds("list",JSONObject())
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
            b.inbox(emptyList(),60,emptySet(),emptySet())
            online=false
            val disconnected=client()
            assertEquals("Do it",disconnected.channel(h).entries(emptyList()).single().title)
            disconnected.channel(h).send("","Pending message","","")
            disconnected.channel(h).game("complete",id)
            assertEquals(2,disconnected.queued)
            assertFalse(store.data.contains("Pending message"))
            a.game("complete",id)
            online=true
            val resumed=client()
            resumed.holds("list",JSONObject())
            assertEquals(0,resumed.queued)
            assertEquals(1,resumed.rejected)
            assertEquals("Pending message",a.inbox(emptyList(),60,emptySet(),emptySet()).single().text)
            assertEquals(0,a.entries(emptyList()).count {it.kind=="reward"})
        } finally {owner.holds("delete",JSONObject().put("h",h))}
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
}
