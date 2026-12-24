package app.questhold

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import org.json.JSONArray
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import kotlinx.coroutines.runBlocking
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

// Opens the real app against the temporary relay and saves screenshots to .tools/screens.
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
class ScreenTest {
    @get:Rule val compose=createEmptyComposeRule()
    private class State:StateStore {
        var data="{}"
        override fun read()=JSONObject(data)
        override fun save(state:JSONObject){ data=state.toString() }
    }
    private val out=File("../.tools/screens").apply { mkdirs() }
    private val wanted=System.getenv("QH_SCREENS").orEmpty()
    private lateinit var vm:AccountModel
    private lateinit var scenario:ActivityScenario<MainActivity>

    private fun json(vararg pairs:Pair<String,Any?>)=JSONObject().also { for((k,v) in pairs) it.put(k,v) }
    // Only the phone under test. A request waits while its connection is stalled, and fails while it is offline.
    @Volatile private var stalled=false
    @Volatile private var offline=false
    private var store=State()
    private fun phone(store:State)=DeviceRepository(store,"Pixel 8","ranchu") {
        val own=store===this.store
        val end=System.currentTimeMillis()+60000
        while(own && stalled && System.currentTimeMillis()<end) Thread.sleep(20)
        !own || !offline && !stalled
    }
    private fun user(name:String,store:State=State())=phone(store).apply {
        profile(name,"");sync();holds("list",JSONObject())
    }
    private fun DeviceRepository.hold(op:String,vararg pairs:Pair<String,Any?>)=holds(op,json(*pairs))
    private fun Channel.add(kind:String,title:String,recipient:String="",due:Duration?=null,config:JSONObject=JSONObject(),
                            extra:JSONObject=JSONObject(),visibility:String="all",role:String?=null):String {
        val clear=json("title" to title)
        extra.keys().forEach { clear.put(it,extra.get(it)) }
        val args=json("kind" to kind,"visibility" to visibility,"role" to role,"giver" to me,"recipient" to recipient.ifBlank { null },
            "deadline" to due?.let { Instant.now().plus(it).toString() },"config" to config)
        val before=entries(emptyList()).map { it.id }.toSet()
        storeEntry(args,clear,"")
        return entries(emptyList()).first { it.id !in before }.id
    }

    private lateinit var h:String
    private lateinit var mine:DeviceRepository
    private lateinit var members:List<DeviceRepository>
    private fun seed(lang:String) {
        val pl=lang=="pl"
        fun t(p:String,e:String)=if(pl)p else e
        mine=user("Kacper",store)
        mine.preferences(lang,1)
        val group=mine.hold("create","title" to t("Dom na Zielonej","Green Street Home"),"icon" to "🏡","description" to t("Wspólne sprawy domowe","Shared household tasks"))
        h=group.value("selected")
        val code=mine.hold("invite","h" to h,"uses" to -1,"review" to false).value("code")
        members=listOf("Ola","Marek","Aleksandra Wiśniewska-Nowakowska").map { user(it).apply { hold("join","code" to code) } }
        val (ola,marek)=members
        val board=mine.holds("list",JSONObject())
        val people=board.rows("holds").single().rows("members").associate { it.value("nickname") to it.value("person") }
        val me=people.getValue("Kacper")
        fun role(title:String,color:Int)=mine.hold("createRole","h" to h,"title" to title,"color" to color).rows("holds").single()
            .rows("roles").first { it.value("title")==title }.value("id")
        val parents=role(t("Rodzice","Parents"),0x865ac0)
        val cooks=role(t("Kuchnia","Kitchen"),0xbe6423)
        mine.hold("assign","h" to h,"role" to cooks,"person" to people.getValue("Ola"),"enabled" to true)
        mine.hold("assign","h" to h,"role" to parents,"person" to people.getValue("Marek"),"enabled" to true)
        for(repo in members) repo.holds("list",JSONObject())
        fun hours(n:Long)=Duration.ofHours(n)
        // Still today, also when the test runs just before midnight.
        val soon=minOf(Duration.ofMinutes(50),Duration.between(LocalTime.now(),LocalTime.MAX))
        val home=mine.channel(h)
        home.add("quest",t("Oddać książki do biblioteki","Return the library books"),me,hours(-20))
        home.add("quest",t("Wynieść śmieci","Take out the rubbish"),people.getValue("Ola"),soon,
            json("reward" to true,"penalty" to true,"minutes" to 60),json("reward" to t("Wybór filmu","Pick the film"),"penalty" to t("Zmywanie","Washing up")))
        val shop=home.add("quest",t("Zrobić zakupy na weekend","Do the weekend shopping"),"",hours(26),json("reward" to true),
            json("reward" to t("Deser","Dessert"),"bubbles" to JSONArray(listOf(json("text" to t("Chleb, masło, jajka i pomidory","Bread, butter, eggs and tomatoes")),json("text" to t("Rachunek wrzuć na czat","Post the receipt in chat"))))))
        ola.channel(h).add("quest",t("Umówić przegląd pieca i sprawdzić, czy gwarancja jeszcze obowiązuje","Book the boiler service and check whether the warranty still applies"),me,hours(24*6),
            json("repeat" to true,"unit" to "month","every" to 6,"schedule" to "fixed"))
        home.add("quest",t("Posprzątać garaż","Tidy the garage"))
        val done=marek.channel(h).add("quest",t("Podlać kwiaty","Water the plants"),me,hours(5),json("reward" to true),json("reward" to t("Kawa do łóżka","Coffee in bed")))
        home.game("complete",done)
        ola.channel(h).game("take",shop)
        home.game("complete",home.add("quest",t("Oddać kurtkę do pralni","Take the coat to the cleaners"),"",hours(-30)))
        home.game("cancel",home.add("quest",t("Zamówić pizzę","Order pizza")))
        home.game("fail",home.add("quest",t("Kupić bilety","Buy the tickets"),"",hours(-3)))
        ola.channel(h).add("reward",t("Wieczór bez obowiązków","An evening off"),me,hours(24*9),visibility="private")
        home.add("reward",t("Wspólne wyjście do kina","A trip to the cinema"),people.getValue("Ola"),hours(24*3),visibility="private")
        val asked=home.add("reward",t("Masaż","Massage"),people.getValue("Marek"),visibility="private")
        marek.channel(h).game("request",asked)
        val given=home.add("reward",t("Śniadanie","Breakfast"),people.getValue("Ola"),visibility="private")
        home.game("start",given)
        val mean=marek.channel(h).add("penalty",t("Zakaz konsoli","No console"),me,config=json("minutes" to 1440),extra=json("desc" to t("Głośna gra po 22:00","Loud games after 10 pm")),visibility="private")
        home.game("start",mean)
        val chores=home.add("penalty",t("Odkurzanie salonu","Vacuum the living room"),people.getValue("Marek"),config=json("minutes" to 90),extra=json("desc" to t("Buty na dywanie","Shoes on the carpet")),visibility="private")
        home.game("start",chores)
        val asks=home.add("penalty",t("Mycie auta","Wash the car"),people.getValue("Ola"),extra=json("desc" to t("Pusty bak","Empty tank")),visibility="private")
        ola.channel(h).game("start",asks)
        home.recent()
        ola.channel(h).send("",t("Kto dziś gotuje?","Who’s cooking tonight?"),"","")
        marek.channel(h).send("",t("Mogę zrobić makaron. Będę około 18:30, tylko muszę jeszcze odebrać paczkę.","I can make pasta. I’ll be home around 6:30, I just need to collect a parcel first."),"","")
        val letters=home.inbox(emptyList(),60)
        val first=letters.last().id
        home.send("",t("Super, kupię parmezan","Great, I’ll get parmesan"),first,"")
        home.send("",t("I coś na deser 🍰","And something for dessert 🍰"),"","")
        marek.channel(h).send(parents,t("Prezent dla Oli schowałem w szafie","Ola’s present is hidden in the wardrobe"),"","")
        for(repo in members) {
            val channel=repo.channel(h)
            channel.recent()
            val seen=channel.inbox(emptyList(),60)
            channel.sendReceipts("read",seen.mapNotNull { m -> m.raw.value("signature").takeIf { m.payload!=null }?.let { m.id to it } }.toMap())
        }
        mine.hold("invite","h" to h,"uses" to 1,"review" to true,"days" to 7)
        val asking=user(t("Sąsiad Tomek","Tom next door"))
        val request=mine.hold("invite","h" to h,"uses" to 1,"review" to true).value("code")
        asking.hold("join","code" to request)
        mine.holds("list",JSONObject())
    }

    private fun settle(ms:Long=900) {
        // Requests run on other threads. Give them time, then let Compose draw the result.
        val end=System.currentTimeMillis()+ms
        while(System.currentTimeMillis()<end) {
            Thread.sleep(60)
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            compose.waitForIdle()
        }
    }
    private fun shot(name:String,page:ActivityScenario<out android.app.Activity> = scenario,folder:File=out) {
        settle(300)
        // Dialogs and menus are separate windows above the activity.
        val global=Class.forName("android.view.WindowManagerGlobal")
        val manager=global.getMethod("getInstance").invoke(null)
        lateinit var result:Bitmap
        page.onActivity { activity ->
            val base=activity.window.decorView
            result=Bitmap.createBitmap(base.width,base.height,Bitmap.Config.ARGB_8888)
            val canvas=Canvas(result)
            @Suppress("UNCHECKED_CAST")
            val views=global.getDeclaredField("mViews").apply { isAccessible=true }.get(manager) as List<android.view.View>
            for(view in views) {
                val params=view.layoutParams as? android.view.WindowManager.LayoutParams
                if(view!==base && params!=null && params.flags and android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND!=0) canvas.drawColor(0x66000000)
                val place=IntArray(2).also(view::getLocationOnScreen)
                val centred=view!==base && params?.gravity==android.view.Gravity.CENTER
                canvas.save()
                canvas.translate((if(centred)(base.width-view.width)/2 else place[0]).toFloat(),(if(centred)(base.height-view.height)/2 else place[1]).toFloat())
                view.draw(canvas)
                canvas.restore()
            }
        }
        File(folder,"$name.png").outputStream().use { result.compress(Bitmap.CompressFormat.PNG,100,it) }
        println("SHOT $name ${result.width}x${result.height}")
    }
    // "quest", "reward" and "penalty" open the board with only that kind.
    private fun open(detail:String,home:Boolean=true) {
        val kind=detail.takeIf { it in entryKinds }
        scenario.onActivity { vm.home=home;vm.active=if(home) h else vm.active;vm.detail=if(kind!=null)"board" else detail;vm.entryKind=kind.orEmpty();vm.notice="";vm.error=false }
        settle()
    }
    private fun launch(lang:String,theme:Int,qualifiers:String,font:Float) {
        RuntimeEnvironment.setQualifiers(qualifiers)
        RuntimeEnvironment.setFontScale(font)
        mine.preferences(lang,theme)
        Sync::class.java.getDeclaredField("instance").apply { isAccessible=true }.set(Sync,mine)
        scenario=ActivityScenario.launch(MainActivity::class.java)
        scenario.onActivity { vm=ViewModelProvider(it)[AccountModel::class.java] }
        settle(2500)
    }

    // Holding the lock stands in for a slow connection. Nothing reaches the server until it is released.
    private fun <T> slowly(block:()->T):T {
        runBlocking { Sync.lock.lock() }
        return try { block() } finally { Sync.lock.unlock() }
    }
    private fun gone(text:String)=compose.onAllNodesWithText(text).fetchSemanticsNodes().isEmpty()
    private fun tap(label:String,ms:Long=500) { compose.onNode((hasText(label) or hasContentDescription(label)) and hasClickAction()).performClick();settle(ms) }
    // A tap next to an opened card closes it.
    private fun closeCard() {
        val action=androidx.compose.ui.semantics.SemanticsActions.OnClick
        compose.onNode(SemanticsMatcher("closes the card") { it.config.getOrNull(action)?.label in setOf("Close","Zamknij") }).performSemanticsAction(action);settle(400)
    }
    // Moves the board to a column through the edges of its neighbors, which name them.
    private fun column(to:BoardColumn,pl:Boolean=false) {
        val all=BoardColumn.values()
        fun side(before:Boolean,at:BoardColumn)=(if(before)(if(pl)"Poprzednia kolumna: " else "Previous column: ") else if(pl)"Następna kolumna: " else "Next column: ")+at.label(pl)
        fun shown(label:String)=compose.onAllNodesWithContentDescription(label).fetchSemanticsNodes().isNotEmpty()
        repeat(all.size) {
            val here=all.first { at -> (at==all.first() || shown(side(true,all[at.ordinal-1]))) && (at==all.last() || shown(side(false,all[at.ordinal+1]))) }
            if(here==to)return
            tap(side(to<here,all[here.ordinal+if(to<here)-1 else 1]))
        }
        error("Column not reached: $to")
    }
    // Brings the card of an entry on screen, in whichever column it is.
    private fun reveal(title:String,pl:Boolean=false):SemanticsNodeInteraction {
        if(gone(title)) {
            val e=vm.shown(h)!!.entries!!.first { it.title==title }
            column(if(e.closed)BoardColumn.DONE else e.column(vm.groups.value("me"),LocalDate.now(),ZoneId.systemDefault()),pl)
        }
        compose.onNode(hasScrollToNodeAction() and SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.VerticalScrollAxisRange)).performScrollToNode(hasText(title))
        return compose.onNodeWithText(title)
    }

    @Test fun resultsAppearBeforeTheServerAnswers() {
        seed("en")
        launch("en",1,"w360dp-h800dp-xhdpi",1f)
        fun server(title:String)=members.first().channel(h).entries(emptyList()).first { it.title==title }
        open("quest")
        slowly {
            reveal("Tidy the garage")
            compose.onNodeWithContentDescription("Complete · Tidy the garage").performClick()
            compose.waitForIdle()
            compose.onNodeWithContentDescription("Undo completion · Tidy the garage").assertExists();shot("instant-01-ticked")
            assertEquals("active",server("Tidy the garage").state)
            compose.onNodeWithContentDescription("New quest in No deadline").performTextInput("Call the plumber")
            tap("Continue")
            compose.onNodeWithContentDescription("Title").assertTextEquals("Call the plumber")
            tap("Save")
            compose.onNodeWithText("Added to No deadline").assertExists()
            reveal("Call the plumber")
            shot("instant-02-added")
        }
        settle(2500)
        assertEquals("done",server("Tidy the garage").state)
        assertEquals("active",server("Call the plumber").state)
        compose.onNodeWithContentDescription("Undo completion · Tidy the garage").assertExists()
        compose.onNodeWithText("Call the plumber").assertExists()
        assertTrue(vm.changes.isEmpty())

        // Someone else is faster. The quest returns with a reason, then the list shows what really happened.
        slowly {
            reveal("Do the weekend shopping")
            compose.onNodeWithContentDescription("Complete · Do the weekend shopping").performClick()
            compose.waitForIdle()
            compose.onNodeWithContentDescription("Undo completion · Do the weekend shopping").assertExists()
            members.first().channel(h).game("complete",server("Do the weekend shopping").id)
        }
        settle(2500)
        compose.onNodeWithText("Undone · Completing a quest · Do the weekend shopping").assertExists()
        shot("instant-03-refused")
        assertTrue(vm.changes.isEmpty())

        open("chat");settle(1500)
        slowly {
            compose.onNodeWithContentDescription("Message").performTextInput("On my way")
            compose.onNodeWithContentDescription("Send").performClick();settle(400)
            shot("instant-04-sending")
            compose.onNodeWithText("On my way",useUnmergedTree=true).assertExists()
            compose.onNodeWithContentDescription("Message").performTextInput("Next one")
        }
        settle(2500)
        assertEquals(1,compose.onAllNodesWithText("On my way",useUnmergedTree=true).fetchSemanticsNodes().size)
        assertTrue(vm.changes.isEmpty())
        members.last().channel(h).send("","See you soon","","")
        scenario.onActivity { vm.sendMessage(h,ChatMessage("","Bye","","",null,null)) }
        settle(2500)
        compose.onNodeWithText("See you soon",useUnmergedTree=true).assertExists()
        compose.onNodeWithText("Bye",useUnmergedTree=true).assertExists()
        shot("instant-05-sent")
        scenario.close()
    }

    @Test fun savedContentOpensWithoutALoadingBar() {
        seed("en")
        launch("en",1,"w360dp-h800dp-xhdpi",1f)
        val tabs=listOf("board" to "Take out the rubbish","quest" to "Take out the rubbish","reward" to "Massage","penalty" to "Wash the car","chat" to "Who’s cooking tonight?")
        fun bars()=compose.onAllNodes(hasProgressBarRangeInfo(androidx.compose.ui.semantics.ProgressBarRangeInfo.Indeterminate),true).fetchSemanticsNodes().size
        fun visible(text:String)=!gone(text) || compose.onAllNodesWithText(text,useUnmergedTree=true).fetchSemanticsNodes().isNotEmpty()
        fun check(stage:String) {
            for((tab,text) in tabs) {
                open(tab)
                assertTrue("$stage: $text",visible(text))
                assertEquals("$stage: $tab",0,bars())
                shot("saved-$stage-$tab")
            }
        }
        for((tab,_) in tabs) { open(tab);settle(1500) }
        slowly { check("tabs") }

        // The Keeper reads a role message at once, also after returning to the app.
        open("chat");settle(1500)
        val secret="Ola’s present is hidden in the wardrobe"
        assertTrue(visible(secret))
        slowly {
            scenario.moveToState(androidx.lifecycle.Lifecycle.State.STARTED)
            scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
            settle()
            assertTrue(visible("Who’s cooking tonight?") && visible(secret))
            assertEquals(0,bars())
            shot("saved-return")
        }
        settle(2500)
        scenario.close()

        // A new process has only the encrypted copy. The connection does not answer yet.
        fun restart() {
            mine=phone(store)
            val requests=mine.refreshes
            launch("en",1,"w360dp-h800dp-xhdpi",1f)
            assertEquals(0,bars())
            assertEquals(requests,mine.refreshes)
        }
        stalled=true
        restart()
        check("restart")
        members.first().channel(h).send("","Pasta it is","","")
        assertFalse(visible("Pasta it is"))
        stalled=false
        settle(4000)
        assertTrue(visible("Pasta it is"))
        assertEquals(0,bars())
        scenario.close()

        offline=true
        restart()
        check("offline")
        scenario.close()
    }

    @Test fun questsChangeDayAndPerson() {
        seed("en")
        val home=mine.channel(h)
        val people=mine.cachedHolds().rows("holds").single().rows("members").associate { it.value("nickname") to it.value("person") }
        val (ola,marek)=listOf("Ola","Marek").map(people::getValue)
        home.add("quest","Fix the gate",marek,Duration.ofHours(-30),json("reward" to true,"penalty" to true,"minutes" to 1440,"rewardStart" to "them","penaltyStart" to "me"),
            json("reward" to "Ice cream","penalty" to "No dessert"))
        launch("en",1,"w360dp-h800dp-xhdpi",1f)
        fun server()=members.first().channel(h).entries(emptyList())
        fun server(title:String)=server().first { it.title==title }
        fun due(title:String)=instant(server(title).row.value("deadline")).atZone(ZoneId.systemDefault()).toLocalDate()
        val today=LocalDate.now()
        open("board")

        // Hold and drop on a person. Nobody had the quest, so there is no question.
        reveal("Tidy the garage")
        val card=compose.onNodeWithText("Tidy the garage")
        val from=card.fetchSemanticsNode().positionOnScreen
        val to=compose.onNodeWithContentDescription("New quest for Ola").fetchSemanticsNode().let { it.positionOnScreen+androidx.compose.ui.geometry.Offset(it.size.width/2f,it.size.height/2f) }
        card.performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(700);settle(200)
        compose.onNodeWithText("Drop it on a person or a day").assertExists()
        card.performTouchInput { moveBy(androidx.compose.ui.geometry.Offset(0f,-60f));moveTo(to-from) }
        settle(200);shot("move-1-drag")
        card.performTouchInput { up() }
        settle(2500)
        compose.onNodeWithText("Given to Ola").assertExists()
        assertEquals(ola,server("Tidy the garage").recipient)

        // A hold on the check only lifts the card.
        reveal("Tidy the garage")
        val check=compose.onNodeWithContentDescription("Complete · Tidy the garage")
        check.performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(700);settle(200)
        check.performTouchInput { up() }
        settle()
        compose.onNodeWithText("Drop it on a person or a day").assertExists()
        assertTrue(vm.changes.isEmpty())
        tap("Cancel")

        // The same without dragging, first to a day and back.
        reveal("Tidy the garage").performClick();settle()
        tap("Move")
        tap("Move to Tomorrow",2500)
        compose.onNodeWithText("Moved to tomorrow").assertExists()
        compose.onNodeWithText("Tidy the garage").assertExists()
        assertEquals(today.plusDays(1),due("Tidy the garage"))
        tap("Undo",2500)
        assertEquals("",server("Tidy the garage").row.value("deadline"))

        // Only the giver moves a quest.
        reveal("Book the boiler service and check whether the warranty still applies").performClick();settle()
        compose.onNodeWithText("Move").assertDoesNotExist()
        compose.onNodeWithText("Take quest").assertExists()
        closeCard()

        // Someone already missed it. The question says what goes away, and the penalty is then gone.
        assertTrue(server().any { it.kind=="penalty" && it.title=="No dessert" })
        reveal("Fix the gate").performClick();settle()
        tap("Move")
        tap("Give to Ola")
        compose.onNodeWithText("Give it to Ola instead?").assertExists()
        compose.onNodeWithText("Marek’s penalty is removed: No dessert").assertExists()
        compose.onNodeWithText("The reward stays unavailable: Ice cream").assertExists()
        shot("move-2-handover")
        tap("Cancel")
        assertEquals(marek,server("Fix the gate").recipient)
        reveal("Fix the gate").performClick();settle()
        tap("Move")
        tap("Give to Ola")
        tap("Reassign",2500)
        assertEquals(ola,server("Fix the gate").recipient)
        assertFalse(server().any { it.kind=="penalty" && it.title=="No dessert" })
        assertTrue(vm.changes.isEmpty())

        // Completing keeps the card in place, and Undo brings it back.
        reveal("Tidy the garage")
        tap("Complete · Tidy the garage",2500)
        assertEquals("done",server("Tidy the garage").state)
        tap("Undo completion · Tidy the garage",2500)
        assertEquals("active",server("Tidy the garage").state)

        tap("Done")
        reveal("Order pizza").performClick();settle()
        compose.onNodeWithText("Close").performClick();settle()
        tap("Search")
        compose.onNodeWithContentDescription("Title, description or person").performTextInput("receipt in chat");settle()
        compose.onNodeWithText("Do the weekend shopping").performClick();settle()
        compose.onNodeWithText("Post the receipt in chat").assertExists()
        scenario.close()
    }

    @Test fun formGivesQuestRewardAndPenalty() {
        seed("en")
        launch("en",1,"w360dp-h800dp-xhdpi",1f)
        val people=mine.cachedHolds().rows("holds").single().rows("members").associate { it.value("nickname") to it.value("person") }
        fun server(title:String)=members.first().channel(h).entries(emptyList()).first { it.title==title }
        fun type(label:String,text:String) { compose.onNodeWithContentDescription(label).performTextReplacement(text);settle(300) }
        open("board")
        tap("New quest for Marek")
        compose.onNodeWithContentDescription("Who: Marek").assertExists()
        type("Title","Paint the fence")
        tap("Add reward")
        type("Reward text","Pizza night")
        type("Number of days","3")
        tap("Start: Right away")
        tap("Add penalty")
        type("Penalty text","No phone")
        tap("Start: Marek chooses")
        shot("form-1-penalty")
        tap("When")
        tap("18:00")
        tap("Tomorrow")
        tap("Set repeat")
        tap("Every week")
        tap("Set reminder")
        tap("1 hour before")
        compose.onNodeWithContentDescription("1 hour before").assertIsSelected()
        // Alarms need the key store of a real device, so the saved quest has no reminder.
        tap("1 hour before")
        tap("Hide choices")
        tap("Save",2500)
        compose.onNodeWithText("Added to Tomorrow").assertExists()
        val quest=server("Paint the fence")
        assertEquals(people.getValue("Marek"),quest.recipient)
        assertEquals(LocalDate.now().plusDays(1).atTime(18,0),instant(quest.row.value("deadline")).atZone(ZoneId.systemDefault()).toLocalDateTime())
        assertEquals(listOf("now","3","them","1440","week"),listOf("rewardStart","validDays","penaltyStart","minutes","unit").map(quest.cfg::value))
        assertEquals("Pizza night" to "No phone",quest.clear!!.value("reward") to quest.clear!!.value("penalty"))
        reveal("Paint the fence").performClick();settle()
        compose.onNodeWithText("Valid for 3 days. Starts right away").assertExists()
        compose.onNodeWithText("Lasts 1 day. Marek chooses when").assertExists()
        shot("form-2-card")
        tap("Edit")
        type("Title","Paint the whole fence")
        tap("Save",2500)
        assertEquals(quest.id,server("Paint the whole fence").id)

        // The person moves along to the other kinds.
        tap("New quest for Ola")
        type("Title","Breakfast in bed")
        // The card of the quest has a part with the same name.
        fun kind(name:String) { compose.onAllNodesWithText(name).onLast().performScrollTo().performClick();settle() }
        kind("Reward")
        compose.onNodeWithContentDescription("Who: Ola").assertExists()
        tap("Save",2500)
        assertEquals(listOf("reward","active","them"),server("Breakfast in bed").let { listOf(it.kind,it.state,it.cfg.value("rewardStart")) })
        tap("New quest for Ola")
        type("Title","No sweets")
        kind("Penalty")
        type("Reason","Empty jar")
        tap("Start: You choose")
        tap("Save",2500)
        reveal("No sweets")
        tap("Start now · No sweets")
        tap("Confirm",2500)
        assertEquals("running",server("No sweets").state)
        assertTrue(vm.changes.isEmpty())
        scenario.close()
    }

    @Test fun audienceOnTheSendButton() {
        seed("en")
        org.robolectric.Shadows.shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(android.Manifest.permission.RECORD_AUDIO)
        launch("en",1,"w360dp-h800dp-xhdpi",1f)
        open("chat")
        settle(1500)
        val composer=vm.composer(h) { error("missing") }
        fun send()=compose.onNodeWithContentDescription("Send")
        fun latest()=members[1].channel(h).inbox(emptyList(),5).first()
        fun hold() { send().performTouchInput { down(center) };compose.mainClock.advanceTimeBy(600);settle(300) }
        compose.onNodeWithContentDescription("Message").performTextInput("Shall we buy the bike?")
        settle(300)
        shot("audience-1-hint")
        hold()
        shot("audience-2-open")
        // Sliding to a row and letting go chooses it. Nothing is sent yet.
        val parents=compose.onNodeWithText("Parents",useUnmergedTree=true).fetchSemanticsNode().positionOnScreen
        val button=send().fetchSemanticsNode().positionOnScreen
        send().performTouchInput { moveTo(parents-button+androidx.compose.ui.geometry.Offset(4f,4f)) }
        settle(300)
        shot("audience-3-slide")
        send().performTouchInput { up() }
        compose.mainClock.advanceTimeBy(300);settle(300)
        assertTrue(composer.audience.isNotEmpty())
        assertEquals("Shall we buy the bike?",composer.draft)
        compose.onNodeWithText("Only: Parents").assertExists()
        shot("audience-4-chosen")
        send().performClick();settle(2500)
        assertEquals("Shall we buy the bike?",latest().text)
        val chosen=composer.audience
        assertEquals(chosen,latest().role)
        // The tag stays, opens the choice and returns to the entire Hold.
        compose.onNodeWithText("Only: Parents").performClick()
        compose.mainClock.advanceTimeBy(300);settle(300)
        compose.onNodeWithText("Entire Hold",useUnmergedTree=true).performClick()
        compose.mainClock.advanceTimeBy(300);settle(300)
        assertEquals("",composer.audience)
        compose.onNodeWithText("Only: Parents").assertDoesNotExist()
        compose.onNodeWithContentDescription("Message").performTextInput("Hi all")
        settle(300)
        send().performClick();settle(2500)
        assertEquals("Hi all",latest().text)
        assertNotEquals(chosen,latest().role)
    }

    @Test fun voiceMessagesAndDictation() {
        seed("en")
        val app=RuntimeEnvironment.getApplication()
        org.robolectric.Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.RECORD_AUDIO)
        org.robolectric.shadows.ShadowSpeechRecognizer.setIsOnDeviceRecognitionAvailable(true)
        launch("en",1,"w360dp-h800dp-xhdpi",1f)
        open("chat")
        settle(1500)
        fun mic()=compose.onNodeWithContentDescription("Voice")
        val dp=2f
        mic().performTouchInput { down(center);moveBy(androidx.compose.ui.geometry.Offset(0f,22*dp)) }
        compose.mainClock.advanceTimeBy(300)
        shot("voice-1-open")
        mic().performTouchInput { moveBy(androidx.compose.ui.geometry.Offset(0f,30*dp));up() }
        settle()
        val voice=vm.composer(h) { error("missing") }.voice
        assertEquals(VoiceRecorder.Phase.RUNNING,voice.phase)
        compose.onNodeWithContentDescription("Message").assertDoesNotExist()
        scenario.onActivity { for(i in 0..90) voice.levels.add((kotlin.math.abs(kotlin.math.sin(i*.35)*kotlin.math.cos(i*.11))).toFloat()) }
        shot("voice-2-recording")
        compose.onNodeWithContentDescription("Pause").performClick()
        settle(300)
        assertEquals(VoiceRecorder.Phase.PAUSED,voice.phase)
        shot("voice-3-paused")
        compose.onNodeWithContentDescription("Continue recording").performClick()
        settle()
        // The simulated recorder writes no file.
        (VoiceRecorder::class.java.getDeclaredField("file").apply { isAccessible=true }.get(voice) as java.io.File).writeBytes(ByteArray(900) { it.toByte() })
        slowly {
            compose.onNodeWithContentDescription("Finish and send").performClick()
            settle()
            compose.onNodeWithContentDescription("Message").assertExists()
            compose.onNodeWithContentDescription("Play voice message",substring=true).assertExists()
            shot("voice-4-sending")
        }
        settle(3000)
        val sent=members.first().channel(h).inbox(emptyList(),5).first()
        val file=sent.payload!!.getJSONObject("file")
        assertTrue(file.isVoice() && file.getString("levels").length>20 && sent.text.isEmpty())
        assertEquals(900,members.first().channel(h).download(app,file).size)
        assertTrue(app.cacheDir.listFiles()!!.none { it.name.startsWith("voice-") })

        // A tap keeps the choices open.
        mic().performClick()
        settle(300)
        compose.mainClock.advanceTimeBy(300)
        compose.onNodeWithText("Dictate",useUnmergedTree=true).performClick()
        settle()
        val composer=vm.composer(h) { error("missing") }
        fun heard(text:String,final:Boolean=false) {
            val shadow=org.robolectric.Shadows.shadowOf(org.robolectric.shadows.ShadowSpeechRecognizer.getLatestSpeechRecognizer())
            val result=android.os.Bundle().apply { putStringArrayList(android.speech.SpeechRecognizer.RESULTS_RECOGNITION,arrayListOf(text)) }
            if(final) shadow.triggerOnResults(result) else shadow.triggerOnPartialResults(result)
            settle(300)
        }
        heard("i will be")
        assertEquals("I will be",composer.draft)
        heard("i will be home at six")
        compose.onNodeWithContentDescription("Send").assertDoesNotExist()
        shot("voice-5-dictating")
        heard("i will be home at six",true)
        heard("start without me")
        compose.onNodeWithContentDescription("Stop dictating").performClick()
        settle(300)
        heard("start without me",true)
        assertEquals("I will be home at six start without me",composer.draft)
        compose.onNodeWithContentDescription("Send").assertExists()
    }

    @Test fun notificationPromptLeavesOnceAllowed() {
        seed("en")
        val system=org.robolectric.Shadows.shadowOf(RuntimeEnvironment.getApplication().getSystemService(android.app.NotificationManager::class.java))
        system.setNotificationsEnabled(false)
        launch("en",1,"w360dp-h800dp-xhdpi",1f)
        open("",home=false)
        compose.onNodeWithText("Enable notifications").assertExists()
        // The permission dialog covers the app, which then returns to the same screen.
        scenario.moveToState(androidx.lifecycle.Lifecycle.State.STARTED)
        system.setNotificationsEnabled(true)
        scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
        settle()
        compose.onNodeWithText("Enable notifications").assertDoesNotExist()
    }

    @Test fun scannerAcceptsOnlyMatchingCodes() {
        for((lang,font) in listOf("en" to 1f,"pl" to 2f)) {
            val pl=lang=="pl"
            RuntimeEnvironment.setQualifiers("w360dp-h800dp-xhdpi")
            RuntimeEnvironment.setFontScale(font)
            val app=RuntimeEnvironment.getApplication()
            org.robolectric.Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.CAMERA)
            org.robolectric.Shadows.shadowOf(app.packageManager).setSystemFeature(android.content.pm.PackageManager.FEATURE_CAMERA_FLASH,true)
            val page=ActivityScenario.launchActivityForResult<ScanActivity>(ScanCode(pl).createIntent(app,ScanKind.INVITE))
            settle()
            page.onActivity { it.problem=ScanProblem.BLOCKED }
            shot("scan-$lang-3-blocked",page)
            // There is no camera here, so the picture stays black.
            page.onActivity { it.problem=null }
            shot("scan-$lang-1",page)
            page.onActivity { it.found("https://example.com");assertFalse(it.isFinishing) }
            shot("scan-$lang-2-wrong",page)
            compose.onNodeWithText(if(pl)"To nie jest zaproszenie QuestHold." else "This isn’t a QuestHold invite.").assertExists()
            val link=InviteLink.of("0123456789abcdef".repeat(2))
            page.onActivity { it.found(link);assertTrue(it.isFinishing) }
            assertEquals(link,ScanCode(pl).parseResult(page.result.resultCode,page.result.resultData))
            page.close()
        }
    }

    // Draws only the screens named in QH_LOOK, each followed by the labels to tap: "chat; board > New quest for Ola|Nowe zadanie: Ola".
    @Test fun look() {
        val paths=System.getenv("QH_LOOK").orEmpty().split(';').map { path -> path.split('>').map { it.trim() } }.filter { it[0].isNotEmpty() }
        Assume.assumeTrue(paths.isNotEmpty())
        val folder=File(System.getenv("QH_LOOK_OUT"))
        for(variant in wanted.split('_').filter { it.isNotEmpty() }) {
            val options=variant.split('-')
            val lang=if("pl" in options) "pl" else "en"
            store=State()
            seed(lang)
            launch(lang,if("dark" in options) 2 else 1,"w${if("narrow" in options) 320 else 360}dp-h800dp-xhdpi",if("large" in options) 2f else 1f)
            paths.forEachIndexed { index,path ->
                when(val name=path[0]) {
                    "holds" -> { scenario.onActivity { vm.active="" };open("",home=false);scenario.onActivity { vm.home=true };settle() }
                    "profile" -> open("",home=false)
                    "hold" -> open("")
                    "role" -> open("role:"+vm.groups.rows("holds").first { it.value("id")==h }.rows("roles").first { it.optInt("priority")>0 }.value("id"))
                    else -> open(name)
                }
                if(path[0]=="chat") settle(1500)
                // The board remembers its view and column, also from the previous path.
                if(vm.detail=="board" && path[0]=="board") for(label in if(lang=="pl")listOf("Wszystko","Dziś") else listOf("All","Today")) { compose.onNodeWithText(label).performClick();settle(400) }
                for(label in path.drop(1)) {
                    val found=listOf(false,true).flatMap { part -> label.split('|').map { hasText(it,part) or hasContentDescription(it,part) } }
                        .firstOrNull { compose.onAllNodes(it and hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
                    val node=compose.onAllNodes(checkNotNull(found) { "Nothing to tap: $label in $variant" } and hasClickAction()).onFirst()
                    runCatching { node.performScrollTo() }
                    node.performClick()
                    settle(600)
                }
                val file="$variant-${index+1}-"+path.joinToString("-").replace(Regex("[^\\p{L}\\d]+"),"-").take(40)
                shot(file,folder=folder)
                // Leaves forms and menus, so the next path starts from a clean screen.
                scenario.onActivity { vm.drafts.retain(JSONObject());vm.active="";vm.detail="" }
                settle(300)
            }
            scenario.close()
        }
    }

    @Test fun tour() {
        Assume.assumeFalse(wanted.contains("instant"))
        val pl=!wanted.contains("en")
        val lang=if(pl)"pl" else "en"
        fun t(p:String,e:String)=if(pl)p else e
        seed(lang)
        val dark=wanted.contains("dark")
        val large=wanted.contains("large")
        val narrow=wanted.contains("narrow")
        val tag=listOf(lang,if(dark)"dark" else "light",if(large)"200" else "100").joinToString("-")
        val size="w${if(narrow)320 else 360}dp-h800dp-xhdpi"
        val scale=if(large)2f else 1f
        launch(lang,if(dark)2 else 1,size,scale)
        fun save(name:String)=shot("$tag-$name")
        save("01-holds")
        open("board");save("02-board")
        open("quest");save("31-quests")
        reveal(t("Zrobić zakupy na weekend","Do the weekend shopping"),pl).performClick();settle(400);save("03-quest-open")
        tap(t("Edytuj","Edit"));save("04-quest-edit")
        tap(t("Więcej opcji","More options"));save("05-quest-more")
        tap(t("Ukryj wybór","Hide choices"))
        for((label,name) in listOf(t("Kiedy","When") to "32-quest-when",t("Ustaw powtarzanie","Set repeat") to "33-quest-repeat",t("Ustaw przypomnienie","Set reminder") to "06-quest-reminders",t("Dodaj nagrodę","Add reward") to "34-quest-reward")) {
            compose.onNodeWithContentDescription(label).performScrollTo().performClick();settle(400);save(name)
        }
        tap(t("Anuluj","Cancel"))
        tap(t("Gotowe","Done"));save("21-done")
        tap(t("Szukaj","Search"));save("30-search")
        tap(t("Zamknij wyszukiwanie","Close search"))
        open("reward");save("07-rewards")
        open("penalty");save("08-penalties")
        reveal(t("Odkurzanie salonu","Vacuum the living room"),pl).performClick();settle(400);save("09-penalty-open")
        // Without a device, a Material text field inside a dialog never settles on wider screens.
        if(narrow) {
            tap(t("Więcej działań","More actions"))
            tap(t("Skróć","Shorten"));save("22-shorten")
            tap(t("Wróć","Go back"))
        } else { closeCard() }
        compose.onNodeWithContentDescription(t("Nowe zadanie: ","New quest for ")+"Ola").performClick();settle();save("23-penalty-new")
        tap(t("Anuluj","Cancel"))
        open("chat");settle(1500);save("10-chat")
        compose.onNodeWithText(t("Super, kupię parmezan","Great, I’ll get parmesan"),useUnmergedTree=true).performTouchInput { longClick() };settle(500);save("11-message")
        compose.onNodeWithContentDescription(t("Zamknij","Close")).performClick()
        open("");save("12-hold")
        open("members");save("13-members")
        compose.onNodeWithText("Marek").performClick();settle(400);save("28-member")
        open("roles");save("14-roles")
        val role=vm.groups.rows("holds").single().rows("roles").first { it.optInt("priority")>0 }.value("id")
        open("role:$role");save("15-role")
        open("invites");save("16-invites")
        compose.onNode(hasText(t("Linki","Links"),substring=true) and hasClickAction()).performClick();settle(400)
        compose.onAllNodesWithText("QR")[0].performClick();settle(500);save("29-qr")
        open("invite");save("17-invite")
        open("settings");save("18-settings")
        open("join");save("19-join")
        open("createRole");save("24-role-new")
        scenario.onActivity { vm.active="" };open("create",home=false)
        scenario.onActivity { vm.home=true };settle();save("25-hold-new")
        open("",home=false);save("20-profile")
        mine.hold("create","title" to t("Pusty","Empty"),"icon" to "🧪")
        scenario.close()
        launch(lang,if(dark)2 else 1,size,scale)
        val empty=mine.cachedHolds().rows("holds").first { it.value("id")!=h }.value("id")
        scenario.onActivity { vm.active=empty;vm.detail="board" };settle(1500);save("26-quests-empty")
        scenario.close()
        mine=DeviceRepository(State(),"Pixel 8","ranchu")
        launch(lang,if(dark)2 else 1,size,scale);save("27-first-start")
        scenario.close()
    }
}
