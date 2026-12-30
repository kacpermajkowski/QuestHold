// Physical scanners, microphones and system dialogs need a device and are simulated in Robolectric.
package app.questhold

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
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
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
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
    private fun Channel.add(title:String,recipient:String="",due:Duration?=null,config:JSONObject=JSONObject(),
                            extra:JSONObject=JSONObject(),visibility:String="all",role:String?=null):String {
        val clear=json("title" to title)
        extra.keys().forEach { clear.put(it,extra.get(it)) }
        val args=json("visibility" to visibility,"role" to role,"giver" to me,"recipient" to recipient.ifBlank { null },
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
        mine.preferences(lang)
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
        home.add(t("Oddać książki do biblioteki","Return the library books"),me,hours(-20))
        home.add(t("Wynieść śmieci","Take out the rubbish"),people.getValue("Ola"),soon)
        val shop=home.add(t("Zrobić zakupy na weekend","Do the weekend shopping"),"",hours(26),extra=json("desc" to t("Chleb, masło, jajka i pomidory\nRachunek wrzuć na czat","Bread, butter, eggs and tomatoes\nPost the receipt in chat")))
        ola.channel(h).add(t("Umówić przegląd pieca i sprawdzić, czy gwarancja jeszcze obowiązuje","Book the boiler service and check whether the warranty still applies"),me,hours(24*6),
            json("repeat" to true,"unit" to "month","every" to 6,"schedule" to "fixed"))
        home.add(t("Posprzątać garaż","Tidy the garage"))
        val done=marek.channel(h).add(t("Podlać kwiaty","Water the plants"),me,hours(5))
        home.game("complete",done)
        ola.channel(h).game("take",shop)
        home.game("complete",home.add(t("Oddać kurtkę do pralni","Take the coat to the cleaners"),"",hours(-30)))
        home.game("cancel",home.add(t("Zamówić pizzę","Order pizza")))
        home.game("fail",home.add(t("Kupić bilety","Buy the tickets"),"",hours(-3)))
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
        // Coverage waits for Compose below but needs no extra time for screenshot frames.
        val end=System.currentTimeMillis()+if(wanted=="coverage") ms/4 else ms
        while(System.currentTimeMillis()<end) {
            Thread.sleep(60)
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            compose.waitForIdle()
        }
    }
    private fun shot(name:String,page:ActivityScenario<out android.app.Activity> = scenario,folder:File=out,preview:GuidePreviews?=null) {
        if(wanted=="coverage") return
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

                val place=IntArray(2).also(view::getLocationOnScreen)
                val centred=view!==base && params?.gravity==android.view.Gravity.CENTER
                val x=if(centred)(base.width-view.width)/2 else place[0]
                val y=if(centred)(base.height-view.height)/2 else place[1]
                if(preview!=null && view===views.last()) {
                    check(view!==base) { "The guide did not open a window" }
                    preview.cache(name,result,vm.guides,view,x,y)
                }
                if(view!==base && params!=null && params.flags and android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND!=0) canvas.drawColor(0x66000000)
                canvas.save()
                canvas.translate(x.toFloat(),y.toFloat())
                view.draw(canvas)
                canvas.restore()
            }
        }
        File(folder,"$name.png").outputStream().use { result.compress(Bitmap.CompressFormat.PNG,100,it) }
        println("SHOT $name ${result.width}x${result.height}")
    }
    private fun open(detail:String) {
        scenario.onActivity { vm.closePanel();vm.active=h;vm.detail=detail;vm.notice="";vm.error=false }
        settle()
    }
    private fun openProfile() { open("");scenario.onActivity { vm.openPanel() };settle() }
    private fun openHolds(detail:String="") {
        scenario.onActivity { vm.closePanel();if(detail=="join")vm.incoming="";vm.active="";vm.detail=detail }
        settle()
    }
    // The introduction is over, unless a step is given, and the guides were seen.
    private fun launch(lang:String,qualifiers:String,font:Float,intro:IntroStep=IntroStep.DONE,guided:Boolean=false) {
        RuntimeEnvironment.setQualifiers(qualifiers)
        RuntimeEnvironment.setFontScale(font)
        RuntimeEnvironment.getApplication().getSharedPreferences("ui",0).edit().putString(Introduction.STEP,intro.name)
            .putStringSet(Guides.SEEN,if(guided)emptySet() else Guides.all).commit()
        mine.preferences(lang)
        Sync::class.java.getDeclaredField("instance").apply { isAccessible=true }.set(Sync,mine)
        // The factory of view models would keep the application, and with it the settings, of the test before.
        val factory=ViewModelProvider.AndroidViewModelFactory::class.java
        factory.declaredFields.filter { java.lang.reflect.Modifier.isStatic(it.modifiers) && it.type==factory }.forEach { it.isAccessible=true;it.set(null,null) }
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
    // Starts a quest for a person, who stays chosen.
    private fun add(person:String) {
        tap("Show quests for "+if(person=="anyone")"everyone" else person)
        tap("New quest for $person")
        tap("Open the quest form")
    }
    // Brings the card of a quest on screen, for everyone if needed.
    private fun reveal(title:String,pl:Boolean=false):SemanticsNodeInteraction {
        val list=hasScrollToNodeAction() and SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.VerticalScrollAxisRange)
        fun found()=runCatching { compose.onNode(list).performScrollToNode(hasText(title)) }.isSuccess
        if(!found()) { tap(if(pl)"Pokaż zadania dla wszystkich" else "Show quests for everyone");found() }
        return compose.onNodeWithText(title)
    }

    @Test fun resultsAppearBeforeTheServerAnswers() {
        seed("en")
        launch("en","w360dp-h800dp-xhdpi",1f)
        fun server(title:String)=members.first().channel(h).entries(emptyList()).first { it.title==title }
        open("board")
        slowly {
            reveal("Tidy the garage")
            compose.onNodeWithContentDescription("Complete · Tidy the garage").performClick()
            compose.waitForIdle()
            compose.onNodeWithContentDescription("Undo completion · Tidy the garage").assertExists();shot("instant-01-ticked")
            assertEquals("active",server("Tidy the garage").state)
            add("anyone")
            compose.onNodeWithContentDescription("Title").performTextInput("Call the plumber")
            tap("Save")
            compose.onNodeWithText("Added: Call the plumber").assertExists()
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
        scenario.onActivity { vm.sendMessage(h,ChatMessage("","Bye","","",null)) }
        settle(2500)
        compose.onNodeWithText("See you soon",useUnmergedTree=true).assertExists()
        compose.onNodeWithText("Bye",useUnmergedTree=true).assertExists()
        shot("instant-05-sent")
        scenario.close()
    }

    @Test fun savedContentOpensWithoutALoadingBar() {
        seed("en")
        launch("en","w360dp-h800dp-xhdpi",1f)
        val tabs=listOf("board" to "Return the library books","chat" to "Who’s cooking tonight?")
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
            launch("en","w360dp-h800dp-xhdpi",1f)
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
        home.add("Fix the gate",marek,Duration.ofHours(-30))
        launch("en","w360dp-h800dp-xhdpi",1f)
        fun server()=members.first().channel(h).entries(emptyList())
        fun server(title:String)=server().first { it.title==title }
        fun due(title:String)=instant(server(title).row.value("deadline")).atZone(ZoneId.systemDefault()).toLocalDate()
        val today=LocalDate.now()
        open("board")

        // Hold and drop on a person. Nobody had the quest, so there is no question.
        reveal("Tidy the garage")
        val card=compose.onNodeWithText("Tidy the garage")
        card.performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(700);settle(200)
        compose.onNodeWithText("Drop it on a person or a day").assertExists()
        // Lifting closes the chosen name and gives the list more room, so the people and the card have moved.
        val from=card.fetchSemanticsNode().positionOnScreen
        val to=compose.onNodeWithContentDescription("Give to Ola").fetchSemanticsNode().let { it.positionOnScreen+androidx.compose.ui.geometry.Offset(it.size.width/2f,it.size.height/2f) }
        card.performTouchInput { moveBy(androidx.compose.ui.geometry.Offset(0f,-60f));moveTo(to-from) }
        settle(200);shot("move-1-drag")
        card.performTouchInput { up() }
        settle(2500)
        compose.onNodeWithText("Given to Ola").assertExists()
        assertEquals(ola,server("Tidy the garage").recipient)

        // A hold on the check only lifts the card. The Host completes the quest of someone else only in Host mode.
        tap("Host mode")
        reveal("Tidy the garage")
        val check=compose.onNodeWithContentDescription("Complete · Tidy the garage")
        check.performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(700);settle(200)
        check.performTouchInput { up() }
        settle()
        compose.onNodeWithText("Drop it on a person or a day").assertExists()
        assertTrue(vm.changes.isEmpty())
        tap("Cancel")
        tap("Host mode")

        // The same without dragging, first to a day and back.
        reveal("Tidy the garage").performClick();settle()
        tap("Move")
        tap("Move to Tomorrow",2500)
        compose.onNodeWithText("Moved to tomorrow").assertExists()
        compose.onNodeWithText("Tidy the garage").assertExists()
        assertEquals(today.plusDays(1),due("Tidy the garage"))
        tap("Undo",2500)
        assertEquals("",server("Tidy the garage").row.value("deadline"))

        // Held over the arrow of the calendar, a quest gets to a day of another month.
        val spoken=java.time.format.DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy",java.util.Locale.ENGLISH)
        fun cell(day:LocalDate)=compose.onNode(hasContentDescription(day.format(spoken),substring=true) and hasClickAction())
        val planned=due("Do the weekend shopping")
        val later=planned.withDayOfMonth(1).plusMonths(1).plusDays(14)
        tap("Calendar")
        if(java.time.YearMonth.from(planned)!=java.time.YearMonth.from(today))tap("Next month")
        cell(planned).performClick();settle()
        step("hold Do the weekend shopping")
        step("over Next month")
        step("over "+later.format(spoken))
        checkNotNull(pressed).performTouchInput { up() };pressed=null
        settle(2500)
        assertEquals(later,due("Do the weekend shopping"))
        tap("Undo",2500)
        assertEquals(planned,due("Do the weekend shopping"))
        tap("Quests")

        // Only the giver moves a quest. The person who has it completes it, and one open to anyone takes volunteers.
        reveal("Book the boiler service and check whether the warranty still applies").performClick();settle()
        compose.onNodeWithText("Move").assertDoesNotExist()
        compose.onNodeWithText("Mark done",useUnmergedTree=true).assertExists()
        closeCard()
        reveal("Do the weekend shopping").performClick();settle()
        compose.onNodeWithText("Volunteer",useUnmergedTree=true).assertExists()
        closeCard()
        // The people bar shows only pictures, so a screen reader gets the names.
        for(name in listOf("Ola","Marek","Aleksandra Wiśniewska-Nowakowska")) compose.onNodeWithContentDescription("Show quests for $name").assertExists()

        // Someone already has it, so the app asks first.
        reveal("Fix the gate").performClick();settle()
        tap("Move")
        tap("Give to Ola")
        compose.onNodeWithText("Give it to Ola instead?").assertExists()
        shot("move-2-handover")
        tap("Cancel")
        assertEquals(marek,server("Fix the gate").recipient)
        reveal("Fix the gate").performClick();settle()
        tap("Move")
        tap("Give to Ola")
        tap("Reassign",2500)
        assertEquals(ola,server("Fix the gate").recipient)
        assertTrue(vm.changes.isEmpty())

        // Completing keeps the card in place, and Undo brings it back.
        tap("Host mode")
        reveal("Tidy the garage")
        tap("Complete · Tidy the garage",2500)
        assertEquals("done",server("Tidy the garage").state)
        tap("Undo completion · Tidy the garage",2500)
        assertEquals("active",server("Tidy the garage").state)

        tap("Show quests for everyone")
        tap("Archive")
        reveal("Order pizza").performClick();settle()
        tap("Close")
        tap("Search")
        compose.onNodeWithContentDescription("Title, description or person").performTextInput("receipt in chat");settle()
        compose.onNodeWithText("Do the weekend shopping").performClick();settle()
        compose.onNodeWithText("Post the receipt in chat",substring=true).assertExists()
        scenario.close()
    }

    @Test fun chosenPersonStaysInEveryTab() {
        seed("en")
        launch("en","w360dp-h800dp-xhdpi",1f)
        open("board")
        fun chosen(name:String,word:String="for")=compose.onNodeWithContentDescription("Show quests $word $name").assertIsSelected()
        val tabs=listOf("Calendar","Given","Archive","Quests")
        tap("Show quests for Ola")
        for(tab in tabs) { tap(tab);chosen("Ola",if(tab=="Given")"from" else "for") }
        // Given has no Everyone. It shows You until you leave it.
        tap("Show quests for everyone")
        tap("Given")
        compose.onNodeWithContentDescription("everyone",substring=true).assertDoesNotExist()
        chosen("you","from")
        for(tab in listOf("Quests","Given","Calendar")) { tap(tab);if(tab=="Given")chosen("you","from") else chosen("everyone") }
        // A new quest from Given is yours until you choose a person there, who then also stays.
        tap("Given")
        compose.onNodeWithContentDescription("New quest for you").assertExists()
        tap("Show quests from Marek")
        compose.onNodeWithContentDescription("New quest for Marek").assertExists()
        tap("Quests")
        chosen("Marek")
        scenario.close()
    }

    @Test fun aNameTypedOnTheBoardOpensTheFormOnlyWithThePlus() {
        seed("en")
        val other=mine.hold("create","title" to "Work","icon" to "🏢").value("selected")
        launch("en","w360dp-h800dp-xhdpi",1f)
        open("board")
        val field=hasContentDescription("New quest for you") and hasSetTextAction()
        fun typed()=compose.onNode(field).fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.EditableText].text
        fun house(id:String) { scenario.onActivity { vm.active=id;vm.detail="board" };settle() }
        tap("New quest for you")
        compose.onNode(field).assertIsFocused()
        compose.onNodeWithContentDescription("Title").assertDoesNotExist()
        // Hiding the keyboard ends typing.
        keyboard(true);settle()
        compose.onNode(field).assertIsFocused()
        keyboard(false);settle()
        compose.onNode(field).assertIsNotFocused()
        compose.onNodeWithContentDescription("Open the quest form").assertExists()
        compose.onNode(field).performTextInput("Buy milk");settle()
        // So does a tap elsewhere, which keeps the text.
        tap("Show quests for Ola")
        tap("Show quests for you")
        compose.onNode(field).assertIsNotFocused()
        scenario.recreate();settle(2500)
        assertEquals("Buy milk",typed())
        house(other)
        assertEquals("",typed())
        house(h)
        tap("Open the quest form")
        compose.onNodeWithContentDescription("Title").assertIsFocused()
        compose.onNodeWithContentDescription("Title").performTextInput(" today");settle()
        compose.onNodeWithContentDescription("Title").assertTextEquals("Buy milk today")
        tap("Cancel");tap("Discard")
        assertEquals("",typed())
        scenario.close()
    }

    @Test fun onlyTheHostGetsHostMode() {
        seed("en")
        val house=mine.cachedHolds().rows("holds").single()
        val people=house.rows("members").associate { it.value("nickname") to it.value("person") }
        val me=people.getValue("Kacper")
        val role=mine.hold("createRole","h" to h,"title" to "Everything","color" to 1).rows("holds").single().rows("roles").first { it.value("title")=="Everything" }.value("id")
        for(permission in permissions)mine.hold("rules","h" to h,"role" to role,"key" to permission.key,"value" to "yes")
        mine.hold("assign","h" to h,"role" to role,"person" to me,"enabled" to true)
        launch("en","w360dp-h800dp-xhdpi",1f)
        val pages=listOf("board","chat","","members","roles","role:$role","createRole","invites","invite","notices","settings")
        val shield=hasContentDescription("Host mode")
        fun check(host:Boolean)=pages.forEach { page ->
            open(page)
            assertEquals("Host mode on '$page'",if(host)1 else 0,compose.onAllNodes(shield).fetchSemanticsNodes().size)
        }
        check(true)
        // The mode is on while the House changes hands.
        open("board");tap("Host mode");compose.onNode(shield).assertIsOn()
        mine.hold("transfer","h" to h,"person" to people.getValue("Ola"))
        scenario.onActivity { vm.hold("list") };settle(2500)
        compose.onNode(shield).assertDoesNotExist()
        // The former Host still has the role with every permission.
        val now=vm.houses.first { it.value("id")==h }
        assertEquals(people.getValue("Ola"),now.value("keeper"))
        assertTrue(permissions.all { now.getJSONObject("rights").optInt(it.key,-1)>=0 })
        check(false)
        // And as a member without it.
        members.first().hold("assign","h" to h,"role" to role,"person" to me,"enabled" to false)
        scenario.onActivity { vm.hold("list") };settle(2500)
        assertTrue(vm.houses.first { it.value("id")==h }.getJSONObject("rights").optInt("ban",-1)<0)
        check(false)
        scenario.close()
    }

    @Test fun emojiPickerOpensAndCloses() {
        seed("en")
        launch("en","w360dp-h800dp-xhdpi",1f)
        // A draft kept from before gets the next character at its end.
        val composer=vm.composer(h) { ChatComposer("") }
        composer.draft="Hi "
        open("chat")
        fun shown(open:Boolean) {
            val back=compose.onNodeWithContentDescription("Delete")
            if(open) back.assertExists() else back.assertDoesNotExist()
        }
        shown(false)
        tap("Emoji");shown(true)
        tap("Delete")
        assertEquals("Hi",composer.draft)
        scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() };settle()
        shown(false)
        assertEquals("chat",vm.detail)
        tap("Emoji");shown(true)
        // It does not wait for the next visit.
        open("board");open("chat")
        shown(false)
        scenario.close()
    }

    @Test fun formCreatesAndEditsAQuest() {
        seed("en")
        launch("en","w360dp-h800dp-xhdpi",1f)
        val people=mine.cachedHolds().rows("holds").single().rows("members").associate { it.value("nickname") to it.value("person") }
        fun server(title:String)=members.first().channel(h).entries(emptyList()).first { it.title==title }
        fun type(label:String,text:String) { compose.onNodeWithContentDescription(label).performTextReplacement(text);settle(300) }
        open("board")
        add("Marek")
        compose.onNodeWithContentDescription("Who: Marek").assertExists()
        type("Title","Paint the fence")
        fun turn(wheel:String,value:Int) { compose.onNodeWithContentDescription(wheel).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetProgress) { it(value.toFloat()) };settle(400) }
        tap("When")
        turn("Day",LocalDate.now().plusDays(1).toEpochDay().toInt())
        turn("Hour",18)
        tap("Repeat?")
        turn("How many",1)
        compose.onNodeWithText("First repeat").assertExists()
        tap("Back to the deadline")
        compose.onNode(hasContentDescription("When") and hasText("Every week")).assertExists()
        tap("Add a reminder")
        compose.onNodeWithContentDescription("1 reminder").assertExists()
        // Alarms need the key store of a real device, so the saved quest has no reminder.
        tap("Remove reminder")
        tap("Save",2500)
        compose.onNodeWithText("Added: Paint the fence").assertExists()
        val quest=server("Paint the fence")
        assertEquals(people.getValue("Marek"),quest.recipient)
        assertEquals(LocalDate.now().plusDays(1).atTime(18,0),instant(quest.row.value("deadline")).atZone(ZoneId.systemDefault()).toLocalDateTime())
        assertEquals("week",quest.cfg.value("unit"))
        reveal("Paint the fence").performClick();settle()
        shot("form-1-card")
        tap("Edit")
        type("Title","Paint the whole fence")
        tap("Save",2500)
        assertEquals(quest.id,server("Paint the whole fence").id)

        assertTrue(vm.changes.isEmpty())
        scenario.close()
    }

    @Test fun audienceOnTheSendButton() {
        seed("en")
        org.robolectric.Shadows.shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(android.Manifest.permission.RECORD_AUDIO)
        launch("en","w360dp-h800dp-xhdpi",1f)
        open("chat")
        // The Host writes to roles they are not in only in Host mode.
        tap("Host mode")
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
        compose.onNodeWithText("Entire House",useUnmergedTree=true).performClick()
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
        launch("en","w360dp-h800dp-xhdpi",1f)
        open("chat")
        settle(1500)
        fun mic()=compose.onNodeWithContentDescription("Voice")
        val dp=2f
        // The microphone appears once the chat has loaded.
        repeat(10) { if(compose.onAllNodesWithContentDescription("Voice").fetchSemanticsNodes().isEmpty()) settle(500) }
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
        // Pass the minimum recording length independently of screenshot and rendering time.
        org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofSeconds(1))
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

        // The chat has already asked which languages work on the phone.
        fun speech()=org.robolectric.Shadows.shadowOf(org.robolectric.shadows.ShadowSpeechRecognizer.getLatestSpeechRecognizer())
        speech().triggerSupportResult(android.speech.RecognitionSupport.Builder().addInstalledOnDeviceLanguage("en-US").build())
        // A tap keeps the choices open.
        mic().performClick()
        settle(300)
        compose.mainClock.advanceTimeBy(300)
        compose.onNodeWithText("Dictate",useUnmergedTree=true).performClick()
        settle()
        val composer=vm.composer(h) { error("missing") }
        fun heard(text:String,final:Boolean=false) {
            val shadow=speech()
            val result=android.os.Bundle().apply { putStringArrayList(android.speech.SpeechRecognizer.RESULTS_RECOGNITION,arrayListOf(text)) }
            if(final) shadow.triggerOnResults(result) else shadow.triggerOnPartialResults(result)
            settle(300)
        }
        val request=speech().lastRecognizerIntent
        assertEquals("en-US",request.getStringExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE))
        assertTrue(request.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_BIASING_STRINGS)!!.isNotEmpty())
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

        // A speech service takes over when the phone cannot. It gets no names, and the person is told.
        val service=android.content.pm.ResolveInfo().apply { serviceInfo=android.content.pm.ServiceInfo().apply {
            packageName="com.google.android.tts";name="Speech";exported=true } }
        @Suppress("DEPRECATION")
        org.robolectric.Shadows.shadowOf(app.packageManager)
            .addResolveInfoForIntent(android.content.Intent(android.speech.RecognitionService.SERVICE_INTERFACE),service)
        composer.clear()
        settle(300)
        mic().performClick()
        settle(300)
        compose.mainClock.advanceTimeBy(300)
        compose.onNodeWithText("Dictate",useUnmergedTree=true).performClick()
        settle()
        val replaced=speech()
        compose.onNodeWithText("speech service",substring=true).assertDoesNotExist()
        replaced.triggerOnError(android.speech.SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE)
        settle(300)
        assertFalse(speech().lastRecognizerIntent.hasExtra(android.speech.RecognizerIntent.EXTRA_BIASING_STRINGS))
        compose.onNodeWithText("speech service",substring=true).assertExists()
        replaced.triggerOnPartialResults(android.os.Bundle().apply {
            putStringArrayList(android.speech.SpeechRecognizer.RESULTS_RECOGNITION,arrayListOf("too late")) })
        settle(300)
        assertEquals("",composer.draft)
        heard("on my way")
        assertEquals("On my way",composer.draft)
        // Leaving the app lets go of the microphone.
        scenario.moveToState(androidx.lifecycle.Lifecycle.State.STARTED)
        assertTrue(speech().isDestroyed)
        scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
        settle()
        compose.onNodeWithContentDescription("Stop dictating").assertDoesNotExist()
    }

    private val notifications get()=org.robolectric.Shadows.shadowOf(RuntimeEnvironment.getApplication().getSystemService(android.app.NotificationManager::class.java))
    // The settings cover the app, which then returns to the same screen.
    private fun changeNotifications(on:Boolean) {
        scenario.moveToState(androidx.lifecycle.Lifecycle.State.STARTED)
        notifications.setNotificationsEnabled(on)
        scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
        settle()
    }
    @Test fun appIsCoveredWhileNotificationsAreOff() {
        seed("en")
        launch("en","w360dp-h800dp-xhdpi",1f)
        open("board")
        changeNotifications(false)
        compose.onNodeWithText("Notifications are off").assertExists()
        compose.onNodeWithText("Open settings").assertExists()
        compose.onNodeWithContentDescription("Show quests for you").assertDoesNotExist()
        changeNotifications(true)
        compose.onNodeWithText("Notifications are off").assertDoesNotExist()
        compose.onNodeWithContentDescription("Show quests for you").assertExists()
    }

    private val built=File("../.tools/tutorial/built").apply { mkdirs() }
    // Someone new walks through every card with the real gestures, and the pictures are kept.
    // Every step of every guide, on the real screens.
    @Test fun guidesPointAtRealControls()=guides("en-dark")
    @Test fun guidesFitLargeText()=guides("pl-dark-large-narrow")
    @Test fun dailyColorsGuideShowsQuestLegend() {
        seed("en")
        launch("en","w360dp-h800dp-xhdpi",1f,guided=true)
        open("board")
        focusFront()
        repeat(3) { compose.mainClock.advanceTimeBy(700);settle(100) }
        assertEquals(Tip.PEOPLE,vm.guides.run?.tip)
        tap("Next")
        assertEquals(Tip.ADD_FOR,vm.guides.run?.tip)
        tap("Next")
        assertEquals(Tip.COLORS,vm.guides.run?.tip)
        for(status in listOf("Done","Failed","Overdue","To do"))compose.onNodeWithText(status).assertIsDisplayed()
        shot("quests-3-en-dark",folder=File("../.tools/guides/built").apply { mkdirs() })
        scenario.close()
    }

    @Test fun renderGuidePreviews() {
        val mode=System.getenv("QH_GUIDE_PREVIEW_MODE")
        Assume.assumeTrue("Run through the guide preview command",!mode.isNullOrEmpty())
        for(preview in GuidePreviews.read(checkNotNull(mode))) {
            if(preview.capture) {
                store=State()
                try {
                    guides(preview.variant,preview)
                    error("The selected guide steps were not reached")
                } catch (_: GuideCaptureFinished) {
                    // Stop the tour once the last selected guide is captured.
                } finally { if(::scenario.isInitialized)scenario.close() }
            }
            preview.renderCached(compose)
        }
    }

    private class GuideCaptureFinished:RuntimeException()

    private fun guides(variant:String,preview:GuidePreviews?=null) {
        val device=preview?.device ?: PreviewVariant(variant)
        val lang=device.lang
        val folder=preview?.output ?: File("../.tools/guides/built").apply { mkdirs() }
        val remaining=preview?.selected?.toMutableSet()
        val pl=lang=="pl"
        fun t(p:String,e:String)=if(pl)p else e
        seed(lang)
        launch(lang,device.qualifiers,device.fontScale,guided=true)
        fun appear() { settle(300);focusFront();repeat(3) { compose.mainClock.advanceTimeBy(700);settle(100) } }
        val counts=mutableMapOf<GuidePlace,Int>()
        // Walks through the guide that opened by itself.
        fun walk(place:GuidePlace,vararg tips:Tip) {
            // As if a finger had touched the screen, which ends the rest after a guide.
            scenario.onActivity { vm.guides.resting=null };appear()
            for(tip in tips) {
                assertEquals("$variant ${place.name}",tip,vm.guides.run?.tip)
                compose.mainClock.advanceTimeBy(400);settle(120)
                if(tip==Tip.COLORS && device.fontScale>1.3f) {
                    val labels=listOf(t("Zrobione","Done"),t("Nieudane","Failed"),t("Zaległe","Overdue"),t("Do zrobienia","To do"))
                    val rows=labels.map { compose.onNodeWithText(it).getUnclippedBoundsInRoot() }
                    assertTrue("Overlapping legend: $rows",rows.zipWithNext().all { (a,b) -> a.bottom<=b.top })
                }
                val number=counts.merge(place,1,Int::plus)
                if(remaining==null || remaining.remove(tip)) {
                    shot("${place.name.lowercase()}-$number-$variant",folder=folder,preview=preview)
                    if(remaining?.isEmpty()==true)throw GuideCaptureFinished()
                }
                tap(if(vm.guides.run!!.last)t("Gotowe","Done") else t("Dalej","Next"),200)
                compose.mainClock.advanceTimeBy(500);settle(120)
            }
            assertNull("$variant ${place.name}",vm.guides.run)
        }
        open("board")
        walk(GuidePlace.QUESTS,Tip.PEOPLE,Tip.ADD_FOR,Tip.COLORS,Tip.MOVE)
        appear();assertNull(vm.guides.run)
        // Which control comes first depends on how many rows fit.
        val hostFirst=vm.guides.spot(Tip.HAND)==null
        if(hostFirst)walk(GuidePlace.HOST,Tip.HOST)
        reveal(t("Zrobić zakupy na weekend","Do the weekend shopping"),pl)
        walk(GuidePlace.HAND,Tip.HAND)
        if(!hostFirst)walk(GuidePlace.HOST,Tip.HOST)
        tap(t("Kalendarz","Calendar"));walk(GuidePlace.CALENDAR,Tip.DAY,Tip.MONTH,Tip.LEGEND)
        tap(t("Zlecone","Given"));walk(GuidePlace.GIVEN,Tip.GIVEN_BY)
        tap(t("Archiwum","Archive"));walk(GuidePlace.ARCHIVE,Tip.PAST)
        tap(t("Zadania","Quests"));tap(t("Pokaż zadania dla Ciebie","Show quests for you"))
        reveal(t("Oddać książki do biblioteki","Return the library books"),pl).performClick()
        walk(GuidePlace.QUEST,Tip.DONE,Tip.CHANGE,Tip.MORE)
        closeCard()
        tap(t("Otwórz formularz zadania","Open the quest form"))
        walk(GuidePlace.FORM,Tip.WHO,Tip.DATE,Tip.REMIND,Tip.SEEN_BY)
        tap(t("Kiedy","When"));walk(GuidePlace.FORM,Tip.LATE)
        scenario.onActivity { it.onBackPressedDispatcher.onBackPressed();it.onBackPressedDispatcher.onBackPressed() };settle()
        open("chat");settle(1500)
        val eventVisible=vm.guides.run?.tips?.contains(Tip.EVENT) ?: (vm.guides.spot(Tip.EVENT)!=null)
        if(!eventVisible) {
            walk(GuidePlace.CHAT,Tip.WRITE,Tip.VOICE,Tip.MESSAGE)
            compose.onNode(hasScrollToNodeAction() and SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.VerticalScrollAxisRange)).performScrollToNode(hasText(t("Kupić bilety","Buy the tickets"),true));settle()
            walk(GuidePlace.CHAT,Tip.EVENT)
        } else walk(GuidePlace.CHAT,Tip.WRITE,Tip.VOICE,Tip.MESSAGE,Tip.EVENT)
        // The Host writes to every role only in Host mode.
        tap(t("Tryb Gospodarza","Host mode"))
        compose.onNodeWithContentDescription(t("Wiadomość","Message")).performTextInput(t("Już idę","On my way"))
        keyboard(true);scenario.onActivity { vm.guides.resting=null };appear();assertNull(vm.guides.run)
        keyboard(false);walk(GuidePlace.CHAT,Tip.AUDIENCE)
        compose.onNodeWithText(t("Już idę","On my way")).assertExists()
        open("");walk(GuidePlace.HOUSE,Tip.RIGHTS)
        open("members");walk(GuidePlace.MEMBERS,Tip.MEMBER,Tip.MANAGE)
        open("roles");walk(GuidePlace.ROLES,Tip.ROLE)
        val role=vm.groups.rows("holds").single().rows("roles").first { it.optInt("priority")>0 }.value("id")
        open("role:$role");walk(GuidePlace.ROLE,Tip.INHERIT)
        open("invites");walk(GuidePlace.INVITES,Tip.INVITE)
        tap(t("Nowy link","New link"));walk(GuidePlace.LINK,Tip.LIMITS)
        openProfile();walk(GuidePlace.PROFILE,Tip.DEVICES,Tip.REPORT)
        assertEquals(Tip.values().toSet(),vm.guides.seen)
        // The row in the profile brings them back, and Back skips a place.
        compose.onNodeWithText(t("Pokaż wskazówki ponownie","Show tips again")).performScrollTo().performClick();appear()
        assertEquals(Tip.DEVICES,vm.guides.run?.tip)
        leaveWindows();settle()
        assertNull(vm.guides.run)
        assertEquals(Tip.of(GuidePlace.PROFILE).toSet(),vm.guides.seen)
        assertTrue(vm.panel)
        scenario.close()
    }

    @Test fun introductionLeadsToTheFirstHouse() {
        val app=RuntimeEnvironment.getApplication()
        for((variant,lang) in listOf("en-dark" to "en","pl-dark-large-narrow" to "pl")) {
            val pl=lang=="pl"
            fun t(p:String,e:String)=if(pl)p else e
            fun save(name:String)=shot("$name-$variant",folder=built)
            fun hop(ms:Long=INTRO_RESULT+300) { compose.mainClock.advanceTimeBy(ms);settle(300) }
            store=State();mine=phone(store)
            notifications.setNotificationsEnabled(false)
            org.robolectric.Shadows.shadowOf(app).denyPermissions(android.Manifest.permission.CAMERA)
            org.robolectric.Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.RECORD_AUDIO)
            launch(lang,"w${if(pl)320 else 360}dp-h800dp-xhdpi",if(pl)2f else 1f,IntroStep.WELCOME)
            compose.onNode(hasSetTextAction()).performTextInput("Kacper");settle(300);save("1-welcome")
            compose.onNodeWithText(t("Mam już profil","I already have a profile")).assertExists()
            tap(t("Utwórz profil","Create profile"),2500)
            assertEquals("Kacper",vm.state?.name)
            save("2-notify")
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() };settle(300)
            // Now there is a profile, so the name stays and there is only one way on.
            compose.onNodeWithText("Kacper").assertExists()
            compose.onNodeWithText(t("Mam już profil","I already have a profile")).assertDoesNotExist()
            save("1-welcome-again")
            tap(t("Dalej","Continue"))
            scenario.onActivity { vm.intro.refused=true };save("3-refused")
            changeNotifications(true)
            save("4-devices")
            tap(t("Dalej","Continue"))
            save("5-finish")
            val board=t("Wykonaj · Podlać kwiaty","Complete · Water the plants")
            fun Float.px()=this*app.resources.displayMetrics.density
            // The heading of the sample is above the first row, whose height depends on the text.
            val row=listOf(230f,250f,270f,290f)
            val circle=compose.onNodeWithContentDescription(board)
            // A tap beside the circle does nothing.
            circle.performTouchInput { click(androidx.compose.ui.geometry.Offset(width*.6f,30f.px())) }
            circle.assertExists()
            for(y in row)if(compose.onAllNodesWithContentDescription(board).fetchSemanticsNodes().isNotEmpty())
                circle.performTouchInput { click(androidx.compose.ui.geometry.Offset(36f.px(),y.px())) }
            compose.onNodeWithContentDescription(t("Gotowe","Done")).assertExists()
            compose.mainClock.advanceTimeBy(600);save("5-finish-result")
            hop()
            val give=compose.onNodeWithContentDescription(t("Przekaż: Ola · Zrobić zakupy","Give to Ola · Do the shopping"))
            save("6-give-start")
            compose.mainClock.advanceTimeBy(1500);compose.mainClock.advanceTimeBy(1300);save("6-give")
            compose.mainClock.advanceTimeBy(2000)
            val from=androidx.compose.ui.geometry.Offset(150f.px(),(if(pl)400f else 300f).px())
            give.performTouchInput { down(from) }
            compose.mainClock.advanceTimeBy(700)
            val to=androidx.compose.ui.geometry.Offset(165f.px(),40f.px())
            give.performTouchInput { for(n in 1..10)moveTo(from+(to-from)*(n/10f)) }
            compose.mainClock.advanceTimeBy(500);save("6-give-held")
            give.performTouchInput { up() }
            compose.onNodeWithContentDescription(t("Przekazano: Ola","Given to Ola")).assertExists()
            compose.mainClock.advanceTimeBy(600);save("6-give-result")
            hop()
            save("7-add")
            // What a screen reader does.
            compose.onNodeWithContentDescription(t("Dodaj zadanie","Add a quest")).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
            compose.mainClock.advanceTimeBy(600);save("7-add-result")
            hop()
            save("8-start")
            tap(t("Dołącz z zaproszeniem","Join with an invite"))
            compose.onNodeWithText(t("Dołącz do Domu","Join a House")).assertExists()
            scenario.close()
        }
    }
    // Someone from before the introduction keeps their profile, and an invitation waits until the end.
    @Test fun introductionKeepsAnExistingProfile() {
        seed("en")
        launch("en","w360dp-h800dp-xhdpi",1f,IntroStep.WELCOME)
        val before=vm.groups.value("me")
        shot("1-welcome-existing-en-dark",folder=built)
        compose.onNodeWithText("Kacper").assertExists()
        compose.onNodeWithText("I already have a profile").assertDoesNotExist()
        shot("1-welcome-existing-en-dark",folder=built)
        tap("Continue")
        shot("2-notify-allowed-en-dark",folder=built)
        val link=InviteLink.of("0123456789abcdef".repeat(2))
        scenario.onActivity { vm.link(android.content.Intent(android.content.Intent.ACTION_VIEW,android.net.Uri.parse(link))) };settle(300)
        tap("Continue")
        compose.onNodeWithText("Camera and microphone").assertExists()
        tap("Continue")
        tap("Skip")
        compose.onNodeWithText("Join a House").assertExists()
        assertEquals(link,vm.incoming)
        assertEquals("Kacper" to before,vm.state?.name to vm.groups.value("me"))
        scenario.close()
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
            compose.onNodeWithText(if(pl)"To nie jest zaproszenie do Ganku." else "This isn’t a Ganek invite.").assertExists()
            val link=InviteLink.of("0123456789abcdef".repeat(2))
            page.onActivity { it.found(link);assertTrue(it.isFinishing) }
            assertEquals(link,ScanCode(pl).parseResult(page.result.resultCode,page.result.resultData))
            page.close()
        }
    }

    // Tells the app that a keyboard covers the lower part of the screen. Nothing draws it here.
    private fun keyboard(open:Boolean)=scenario.onActivity {
        val tall=if(open)(300*it.resources.displayMetrics.density).toInt() else 0
        val type=androidx.core.view.WindowInsetsCompat.Type.ime()
        // The windows of dialogs and sheets hear about it too.
        for(view in android.view.inspector.WindowInspector.getGlobalWindowViews()) androidx.core.view.ViewCompat.dispatchApplyWindowInsets(view,androidx.core.view.WindowInsetsCompat.Builder()
            .setInsets(type,androidx.core.graphics.Insets.of(0,0,0,tall)).setVisible(type,open).build())
    }
    // Robolectric gives the focus only to the first window. On a phone the window in front has it.
    private fun focusFront()=scenario.onActivity {
        val views=android.view.inspector.WindowInspector.getGlobalWindowViews()
        for(view in views)view.dispatchWindowFocusChanged(view===views.last())
    }
    // The same call that Android makes after a screenshot.
    private fun screenshot()=scenario.onActivity { activity ->
        fun part(owner:Any,type:Class<*>,name:String)=checkNotNull(type.getDeclaredField(name).apply { isAccessible=true }.get(owner)) { "No screenshot is listened for" }
        val handler=part(activity,android.app.Activity::class.java,"mScreenCaptureCallbackHandler")
        val observer=part(handler,handler.javaClass,"mObserver")
        observer.javaClass.getDeclaredMethod("onScreenCaptured").apply { isAccessible=true }.invoke(observer)
    }
    private var pressed:SemanticsNodeInteraction?=null
    // One step of a path: a label to tap, "Title=Text" to type, "hold Label" to press for long, "down" and "up" to scroll, "offline", "keyboard" to raise one over the bottom of the screen, "over Label" to drag the held card there, "pull" to hold a list pulled down, "screenshot" to tell the app that one was taken, "circle Label" to draw one on that picture, "during Label" to tap and stop in the middle of the animation that follows.
    private fun step(label:String) {
        fun find(names:String,action:SemanticsMatcher):SemanticsNodeInteraction {
            val found=listOf(false,true).flatMap { part -> names.split('|').map { hasText(it,part) or hasContentDescription(it,part) } }
                .firstOrNull { compose.onAllNodes(it and action).fetchSemanticsNodes().isNotEmpty() }
            return compose.onAllNodes(checkNotNull(found) { "Nothing here: $names" } and action).onFirst().also { runCatching { it.performScrollTo() } }
        }
        when {
            label=="offline" -> offline=true
            label=="keyboard" -> keyboard(true)
            label=="screenshot" -> screenshot()
            label.startsWith("circle ") -> find(label.drop(7),SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.ContentDescription)).performTouchInput {
                fun at(turn:Int)=(turn/20f*2*Math.PI-2.6).let { androidx.compose.ui.geometry.Offset(width*(.5f+.42f*Math.cos(it).toFloat()),height*(.42f+.07f*Math.sin(it).toFloat())) }
                down(at(0));for(turn in 1..21)moveTo(at(turn));up()
            }
            label=="down" -> compose.onAllNodes(hasScrollAction() and SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.VerticalScrollAxisRange)).onLast()
                .performTouchInput { swipeUp() }
            label=="up" -> compose.onAllNodes(hasScrollAction() and SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.VerticalScrollAxisRange)).onLast()
                .performTouchInput { swipeDown() }
            label=="pull" -> pressed=compose.onAllNodes(hasScrollAction() and SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.VerticalScrollAxisRange)).onLast()
                .apply { performTouchInput { down(center);repeat(20) { moveBy(androidx.compose.ui.geometry.Offset(0f,8*density)) } } }
            "=" in label -> find(label.substringBefore('='),hasSetTextAction()).performTextReplacement(label.substringAfter('='))
            label.startsWith("hold ") -> { pressed=find(label.drop(5),hasClickAction()).apply { performTouchInput { down(center) } };compose.mainClock.advanceTimeBy(700);settle(200) }
            label.startsWith("over ") -> {
                val card=checkNotNull(pressed) { "Hold a card first" }
                val from=card.fetchSemanticsNode().positionOnScreen
                val to=find(label.drop(5),hasClickAction()).fetchSemanticsNode().let { it.positionOnScreen+androidx.compose.ui.geometry.Offset(it.size.width/2f,it.size.height/2f) }
                card.performTouchInput { moveTo(to-from) }
                // Long enough for an arrow of the calendar to turn one month.
                compose.mainClock.advanceTimeBy(900)
            }
            label.startsWith("during ") -> find(label.drop(7),hasClickAction()).let { compose.mainClock.autoAdvance=false;it.performClick();repeat(9) { settle(60);compose.mainClock.advanceTimeByFrame() } }
            else -> find(label,hasClickAction()).performClick()
        }
        settle(600)
    }

    // Closes dialogs and menus, the newest first, as the Back key does.
    private fun leaveWindows() {
        val global=Class.forName("android.view.WindowManagerGlobal")
        @Suppress("UNCHECKED_CAST")
        val views=(global.getDeclaredField("mViews").apply { isAccessible=true }.get(global.getMethod("getInstance").invoke(null)) as List<android.view.View>).toList()
        for(view in views.drop(1).reversed()) for(action in listOf(android.view.KeyEvent.ACTION_DOWN,android.view.KeyEvent.ACTION_UP))
            view.dispatchKeyEvent(android.view.KeyEvent(action,android.view.KeyEvent.KEYCODE_BACK))
    }

    // Draws only the screens named in QH_LOOK, each followed by its steps: "chat; board > New quest for you|Nowe zadanie dla Ciebie > Open the quest form|Otwórz formularz zadania > Title=Milk".
    @Test fun look() {
        // Preview batches may need a different set of missing screens for each variant.
        val plan=System.getenv("QH_LOOK_PLAN")?.let { JSONObject(File(it).readText()) }
        val request=System.getenv("QH_LOOK").orEmpty()
        Assume.assumeTrue(plan!=null || request.isNotBlank())
        val folder=File(checkNotNull(System.getenv("QH_LOOK_OUT")))
        for(variant in wanted.split('_').filter { it.isNotEmpty() }) {
            val job=plan?.getJSONObject(variant)
            val paths=(job?.getString("paths") ?: request).split(';').map { path -> path.split('>').map { it.trim() } }.filter { it[0].isNotEmpty() }
            val device=PreviewVariant(variant,job?.getJSONObject("device"))
            val lang=device.lang
            store=State()
            seed(lang)
            launch(lang,device.qualifiers,device.fontScale)
            paths.forEachIndexed { index,path ->
                // A path that does not work is reported and drawn as far as it got, so the other pictures are still made.
                try {
                    when(val name=path[0]) {
                        "holds" -> openHolds()
                        "newHold" -> openHolds("create")
                        "create","join" -> openHolds(name)
                        "profile" -> openProfile()
                        "hold" -> open("")
                        "role" -> open("role:"+vm.groups.rows("holds").first { it.value("id")==h }.rows("roles").first { it.optInt("priority")>0 }.value("id"))
                        else -> open(name)
                    }
                    if(path[0]=="chat") settle(1500)
                    // The board remembers its tab and person.
                    if(path[0]=="board") { step("Quests|Zadania");step("Show quests for you|Pokaż zadania dla Ciebie") }
                    path.drop(1).forEach { step(it) }
                } catch(e:Throwable) {
                    if(plan!=null)throw AssertionError("LOOK $variant ${path.joinToString(" > ")}",e)
                    println("LOOK $variant ${path.joinToString(" > ")}: ${e.message?.lineSequence()?.first()}")
                }
                val file="$variant-%02d-".format(index+1)+path.joinToString("-") { it.substringBefore('|') }.replace(Regex("[^\\p{L}\\d]+"),"-").take(60)
                shot(if(plan==null)file else "$variant-${index+1}",folder=folder)
                // Leaves forms and menus, so the next path starts from a clean screen.
                offline=false
                keyboard(false)
                compose.mainClock.autoAdvance=true
                pressed?.let { runCatching { it.performTouchInput { up() } } }
                pressed=null
                scenario.onActivity { leaveWindows();vm.drafts.retain(JSONObject());vm.active="";vm.detail="" }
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
        val large=wanted.contains("large")
        val narrow=wanted.contains("narrow")
        val tag=listOf(lang,if(large)"200" else "100").joinToString("-")
        val size="w${if(narrow)320 else 360}dp-h800dp-xhdpi"
        val scale=if(large)2f else 1f
        launch(lang,size,scale)
        fun save(name:String)=shot("$tag-$name")
        save("01-holds")
        open("board");save("02-board")
        reveal(t("Zrobić zakupy na weekend","Do the weekend shopping"),pl).performClick();settle(400);save("03-quest-open")
        tap(t("Edytuj","Edit"));save("04-quest-edit")
        tap(t("Widzi: Wszyscy","Seen by: Everyone"));save("05-quest-seen-by")
        tap(t("Prywatne","Private"));tap(t("Widzi: Prywatne","Seen by: Private"))
        compose.onNode(hasText(t("Wszyscy","Everyone")) and hasClickAction() and hasAnyAncestor(isPopup())).performClick();settle(500)
        for((label,name) in listOf(t("Kiedy","When") to "32-quest-when",t("Dodaj przypomnienie","Add a reminder") to "06-quest-reminders")) {
            compose.onNodeWithContentDescription(label).performScrollTo().performClick();settle(400);save(name)
        }
        tap(t("Usuń przypomnienie","Remove reminder"))
        tap(t("Anuluj","Cancel"))
        tap(t("Szukaj","Search"));save("30-search")
        tap(t("Zamknij wyszukiwanie","Close search"))
        open("chat");settle(1500);save("10-chat")
        compose.onNodeWithText(t("Super, kupię parmezan","Great, I’ll get parmesan"),useUnmergedTree=true).performTouchInput { longClick() };settle(500);save("11-message")
        compose.onNodeWithContentDescription(t("Zamknij","Close")).performClick()
        open("");save("12-hold")
        tap(t("Tryb Gospodarza","Host mode"));save("31-host-mode")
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
        openHolds("create");save("25-hold-new")
        openProfile();save("20-profile")
        mine.hold("create","title" to t("Pusty","Empty"),"icon" to "🧪")
        scenario.close()
        launch(lang,size,scale)
        val empty=mine.cachedHolds().rows("holds").first { it.value("id")!=h }.value("id")
        scenario.onActivity { vm.active=empty;vm.detail="board" };settle(1500);save("26-quests-empty")
        scenario.close()
        mine=DeviceRepository(State(),"Pixel 8","ranchu")
        launch(lang,size,scale);save("27-first-start")
        scenario.close()
    }
}
