// Robolectric records posted notifications. Lock-screen rendering and push delivery need an Android device.
package app.questhold

import android.app.Notification
import android.app.NotificationManager
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
class NotificationTrayTest {
    private val context get()=RuntimeEnvironment.getApplication()
    private val manager get()=context.getSystemService(NotificationManager::class.java)
    private fun house(id:String)=JSONObject().put("id",id).put("title","Home")
    private fun item(id:String,type:String="quest_assigned",event:String="new")=
        JSONObject().put("item",id).put("type",type).put("event",event).put("actor","Ada")
    private fun tags()=manager.activeNotifications.map { it.tag to it.id }.toSet()

    @Test fun losingAccessClearsOnlyQuestNewsFromThatHouseAndItsEmptySummary() {
        val news=listOf(item("q"))
        for(h in listOf("a","b")) Notices.show(context,house(h),news,emptyList())
        assertEquals(4,tags().size)
        Notices.retain(context,setOf("b"))
        assertEquals(setOf("b/q" to 24,"b" to 25),tags())
        Notices.revoke(context,JSONObject(),"b",emptyList(),"me")
        assertTrue(tags().isEmpty())
    }

    @Test fun aNewerEventReplacesTheOldOneAndSilencingPreservesOtherNews() {
        val hold=house("a")
        Notices.show(context,hold,listOf(item("q"),item("q","quest_changed","cancelled"),
            item("p","member","joined")),emptyList())
        assertEquals(setOf("a/q" to 24,"a/p" to 24,"a" to 25),tags())
        Notices.revoke(context,JSONObject(),"a",emptyList(),"me")
        assertEquals(3,tags().size)
        val muted=JSONObject("""{"holds":[{"id":"a","silenced":["quest_changed"]}]}""")
        Notices.revoke(context,muted,"a",emptyList(),"me")
        assertEquals(setOf("a/p" to 24,"a" to 25),tags())
    }

    @Test fun groupedMessagesNameEachSenderOnceAndKeepTextPrivate() {
        val news=listOf("Ada","Ada","Bo").map { item("m","message").put("actor",it) }
        Notices.show(context,house("a"),news,emptyList())
        val message=manager.activeNotifications.single { it.id==24 }.notification
        assertEquals(Notification.VISIBILITY_PRIVATE,message.visibility)
        assertEquals(Notification.CATEGORY_MESSAGE,message.category)
        assertEquals("Ada, Bo",message.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertEquals(2,tags().size)
    }

    @Test fun onlyApproachingDeadlinesShowACountdownAndInitialsKeepWholeCodePoints() {
        val now=System.currentTimeMillis()
        for(due in listOf(0L,now-60000,now+60000,now+172800000)) {
            val look=NoticeLook(R.drawable.notice_quest,NoticeTone.ALERT,"Due","Call","🐱 Ada",due=due)
            val notice=Notification.Builder(context,"reminders").look(context,look).build()
            val view=notice.bigContentView.apply(context,FrameLayout(context))
            assertEquals("🐱",view.findViewById<TextView>(R.id.notice_initial).text.toString())
            assertEquals(due>0,view.findViewById<View>(R.id.notice_due).visibility==View.VISIBLE)
            assertEquals(due==now+60000,view.findViewById<View>(R.id.notice_timer).visibility==View.VISIBLE)
        }
    }

    @Test fun reassignmentAndWithdrawalRemoveOnlyOutdatedNewsAndNeverRepostIt() {
        val hold=house("a")
        Notices.show(context,hold,listOf(item("q"),item("r","quest_new")),emptyList())
        val assigned=Entry(JSONObject("""{"id":"q","state":"active","config":{},"recipient":"someone"}"""),JSONObject(),null)
        val open=Entry(JSONObject("""{"id":"r","state":"active","config":{},"volunteers":["me","other"]}"""),JSONObject(),null)
        fun refresh(quest:Entry)=Notices.revoke(context,JSONObject(),"a",listOf(assigned,quest),"me")
        refresh(open)
        assertEquals(setOf("a/r" to 24,"a" to 25),tags())
        refresh(open.copy(row=open.row.with("volunteers" to org.json.JSONArray().put("other"))))
        assertTrue(tags().isEmpty())
        refresh(open)
        assertTrue(tags().isEmpty())
    }
}
