// Camera recognition, IME placement and permission dialogs require an Android device.
package app.questhold

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class InputBoundaryTest {
    @Test fun avatarsAndFieldLimitsUseWholeCodePoints() {
        assertEquals("", "   ".initial())
        assertEquals("Ł", " łukasz".initial())
        assertEquals("🦉", " 🦉 owl".initial())
        for(limit in listOf(1,40,60,80,100,120,256,500,4000,5000)) {
            val prefix="ź".repeat(limit-1)
            assertEquals(prefix,(prefix+"🦉").limitText(limit))
            assertEquals(prefix+"!",(prefix+"!🦉").limitText(limit))
        }
    }
    @Test fun boardNamesKeepWholeCharactersAtTheLimit() {
        assertEquals("Żółć 🌧",titleText("Żółć\n🌧"))
        val short="x".repeat(TITLE_LIMIT-2)
        assertEquals(short+"🌧",titleText(short+"🌧!"))
        assertEquals(short+"x",titleText(short+"x🌧"))
    }

    @Test fun dictationDoesNotLeaveHalfAnEmojiAtTheBoundary() {
        val base="x".repeat(MESSAGE_LIMIT-2)
        val input=DictationText(base)
        val partial=input.hear(base,"🐈",false)
        assertEquals("$base ",partial)
        assertEquals("$base z",input.hear(partial,"z",true))
    }

    @Test fun inviteReaderAcceptsOnlyTheWholeCodeAndDistinguishesPairing() {
        val token="abcdef0123456789".repeat(2)
        val link=InviteLink.of(token)
        for(input in listOf(token,link," \t"+link.uppercase()+"\n")) {
            assertEquals(token,InviteLink.code(input))
            assertTrue(ScanKind.INVITE.fits(input))
            assertFalse(ScanKind.DEVICE.fits(input))
        }
        for(input in listOf("",token.drop(1),token+"f",link+"?a",link+"/","qh1:$token","https://join/$token",
            token.replace("a","а"),token.replace("0","０"),"questhold://join/$link")) {
            assertFalse(input,ScanKind.INVITE.fits(input))
            assertThrows(IllegalArgumentException::class.java) { InviteLink.of(input) }
        }
        assertTrue(ScanKind.DEVICE.fits("qh1:$token"))
    }

    @Test fun finiteInvitesNeverFallBackToUnlimitedWhenInputIsInvalid() {
        for(value in listOf("0","-1"," ","abc","1.5","2147483648")) {
            assertFalse(value,InviteForm(value,"1",false,"").valid)
            assertFalse(value,InviteForm("1",value,false,"").valid)
        }
        val form=InviteForm("32","30",true,"team")
        assertFalse(form.copy(uses="33").valid)
        assertFalse(form.copy(days="31").valid)
        assertTrue(form.valid)
        with(form.args()) {
            assertEquals(32,getInt("uses"))
            assertEquals(30,getInt("days"))
            assertTrue(getBoolean("review"))
            assertEquals("team",getString("role"))
        }
    }

    @Test fun invitationExpiryUsesTheViewerCalendarEvenAtNewYear() {
        val today=LocalDate.of(2028,12,31)
        val end="2029-01-01T04:30:00Z"
        assertEquals("Until 23:30",inviteEnd(end,false,today,ZoneId.of("America/New_York")))
        assertEquals("Do jutra",inviteEnd(end,true,today,ZoneId.of("Europe/Warsaw")))
        assertEquals("Until 1 Jan 2029",inviteEnd(end,false,today.minusDays(1),ZoneId.of("UTC")))
        assertEquals("Bez terminu",inviteEnd("",true,today,ZoneId.of("UTC")))
        assertEquals("No limit",usesLeft(-1,false))
        assertEquals("1 invite left",usesLeft(1,false))
        assertEquals("2 invites left",usesLeft(2,false))
    }

    @Test fun croppingKeepsTheFocusFixedAndCannotPanOutsideThePhoto() {
        val landscape=Crop(1f,400f,200f)
        val zoom=landscape.move(800,400,2f,.25f,.75f)
        assertEquals(Crop(2f,350f,250f),zoom)
        assertEquals(Crop(5f,40f,360f),zoom.move(800,400,10f,panX=2f,panY=-2f))
        assertEquals(Crop(1f,200f,600f),Crop(5f,40f,760f).move(400,800,.01f))
        assertEquals("🏡",iconText("🏡"))
        assertEquals("",iconText("img:invalid"))
    }
}
