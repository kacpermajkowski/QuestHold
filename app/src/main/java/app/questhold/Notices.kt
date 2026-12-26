package app.questhold

import android.annotation.SuppressLint
import android.app.*
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import org.json.JSONObject
import java.time.Instant

internal enum class NoticeGroup(val symbol:String,val pl:String,val en:String) {
    QUESTS("task","Zadania","Quests"),
    CHAT("chat","Czat","Chat"),
    PEOPLE("people","Dom i członkowie","House and members")
}

// The keys match qh_private.notice_types() on the server.
internal enum class NoticeType(val key:String,val group:NoticeGroup,val pl:String,val en:String,val plNote:String="",val enNote:String="") {
    ASSIGNED("quest_assigned",NoticeGroup.QUESTS,"Przydzielone zadania","Assigned quests","Dla osoby, która je dostała","For the person who got them"),
    NEW("quest_new",NoticeGroup.QUESTS,"Inne nowe zadania","Other new quests","Bez przydzielonej osoby","Not assigned to anyone"),
    CHANGED("quest_changed",NoticeGroup.QUESTS,"Zmiany zadań","Quest changes","Edycja, zgłoszenia i anulowanie","Edits, volunteers and cancellations"),
    DONE("quest_done",NoticeGroup.QUESTS,"Wykonane zadania","Completed quests"),
    MISSED("quest_missed",NoticeGroup.QUESTS,"Niewykonane zadania","Missed quests","Po terminie lub nieudane","Past the deadline or failed"),
    REMINDER("reminder",NoticeGroup.QUESTS,"Przypomnienia","Reminders","Ustawione w zadaniach","Set in quests"),
    MESSAGE("message",NoticeGroup.CHAT,"Nowe wiadomości","New messages"),
    REACTION("reaction",NoticeGroup.CHAT,"Reakcje","Reactions","Dla autora wiadomości","For the message author"),
    PIN("pin",NoticeGroup.CHAT,"Przypięte wiadomości","Pinned messages"),
    REQUEST("request",NoticeGroup.PEOPLE,"Prośby o dołączenie","Join requests","Dla osób, które mogą je przyjąć","For people who can approve them"),
    MEMBER("member",NoticeGroup.PEOPLE,"Członkowie","Members","Dołączenia, odejścia i nowy Gospodarz","Joining, leaving and a new Host"),
    ACCESS("access",NoticeGroup.PEOPLE,"Dostęp do Domu","House access","Dla osoby, której zmieniono członkostwo lub role","For the person whose membership or roles changed")
}

// Only the Keeper turns types off, for everyone in the Hold.
internal fun holdSends(groups:JSONObject,h:String,type:NoticeType)=
    type.key !in groups.rows("holds").find { it.value("id")==h }?.strings("silenced").orEmpty()

private fun questNotice(type:String)=NoticeType.entries.any { it.key==type && it.group==NoticeGroup.QUESTS }
internal val JSONObject.aboutQuest get()=questNotice(value("type"))

// With the quest as it is now, would this person have received this news by now? "quest" is null when it is gone or hidden.
// The rules for who hears about what match qh_private.note_entry on the server.
internal fun stillNews(type:String,event:String,quest:Entry?,me:String,now:Instant=Instant.now()):Boolean {
    // That a quest was cancelled or deleted stays true without it.
    if(event=="cancelled" || event=="removed") return true
    if(quest==null || quest.removed) return false
    // This device cannot open it yet.
    if(quest.clear==null) return true
    val concerned=quest.concerns(me)
    val creator=quest.row.value("creator")==me
    return when("$type/$event") {
        "quest_assigned/new" -> quest.recipient==me
        "quest_new/new" -> concerned
        // The giver hears when the Keeper edits their quest.
        "quest_changed/edited" -> concerned || quest.giver==me
        "quest_changed/taken" -> concerned && (quest.row.strings("volunteers")-me).isNotEmpty()
        "quest_done/done" -> quest.completed && (concerned || creator) && quest.row.value("done_by")!=me
        "quest_done/undone" -> !quest.closed && concerned
        "quest_missed/overdue" -> quest.missedDeadline(now) && (concerned || creator)
        "quest_missed/failed" -> quest.state=="failed" && (concerned || creator)
        else -> true
    }
}
// The server keeps "overdue" when the deadline moves, so a moved one counts only once it has passed too.
private fun Entry.missedDeadline(now:Instant):Boolean {
    if(!row.optBoolean("overdue")) return false
    val due=row.value("deadline")
    return !postponed || due.isNotBlank() && instant(due)<=(if(closed)instant(row.value("changed")) else now)
}
// Leaves out news that was overtaken before this device could show it.
internal fun List<JSONObject>.current(entries:List<Entry>,me:String):List<JSONObject> {
    val quests=entries.associateBy { it.id }
    return filter { !it.aboutQuest || stillNews(it.value("type"),it.value("event"),quests[it.value("item")],me) }
}

internal fun noticeLabel(type:String,event:String,pl:Boolean):String {
    fun t(p:String,e:String)=if(pl)p else e
    return when("$type/$event") {
        "quest_assigned/new" -> t("Zadanie dla Ciebie","Quest for you")
        "quest_new/new" -> t("Nowe zadanie","New quest")
        "quest_changed/edited" -> t("Zmieniono zadanie","Quest edited")
        "quest_changed/taken" -> t("Ktoś zgłosił się do zadania","Someone volunteered for a quest")
        "quest_changed/cancelled" -> t("Anulowano zadanie","Quest cancelled")
        "quest_changed/removed" -> t("Usunięto zadanie","Quest deleted")
        "quest_done/done" -> t("Wykonano zadanie","Quest completed")
        "quest_done/undone" -> t("Cofnięto wykonanie zadania","Quest completion undone")
        "quest_missed/overdue" -> t("Minął termin zadania","Quest deadline missed")
        "quest_missed/failed" -> t("Zadanie nieudane","Quest failed")
        "message/new" -> t("Nowa wiadomość","New message")
        "reaction/new" -> t("Reakcja na Twoją wiadomość","Reaction to your message")
        "pin/pinned" -> t("Przypięto wiadomość","Message pinned")
        "request/new" -> t("Prośba o dołączenie","Join request")
        "member/joined" -> t("Nowy członek Domu","New member")
        "member/left" -> t("Odejście członka","Member left")
        "member/removed" -> t("Usunięcie z Domu","Removed from the House")
        "member/keeper" -> t("Nowy Gospodarz","New Host")
        "access/accepted" -> t("Przyjęto Twoją prośbę o dołączenie","Your join request was approved")
        "access/declined" -> t("Odrzucono Twoją prośbę o dołączenie","Your join request was declined")
        "access/removed" -> t("Nie należysz już do tego Domu","You are no longer in this House")
        "access/deleted" -> t("Dom został usunięty","The House was deleted")
        "access/keeper" -> t("Jesteś teraz Gospodarzem","You are now the Host")
        "access/role_added" -> t("Masz nową rolę","You have a new role")
        "access/role_removed" -> t("Odebrano Ci rolę","A role was taken from you")
        else -> t("Nowe zdarzenie","New activity")
    }
}

internal object Notices {
    // What a notification about a quest says, kept in it so that it can be checked again later.
    private const val TYPE="qh.type"
    private const val EVENT="qh.event"
    private const val ITEM="qh.item"

    // Takes back news about quests that this person would not have received with the quests as they are now.
    fun revoke(ctx:Context,holds:JSONObject,h:String,entries:List<Entry>,me:String) {
        val quests=entries.associateBy { it.id }
        withdraw(ctx) { hold,news ->
            val type=news.getString(TYPE).orEmpty()
            hold==h && (NoticeType.entries.any { it.key==type && !holdSends(holds,h,it) } ||
                !stillNews(type,news.getString(EVENT).orEmpty(),quests[news.getString(ITEM).orEmpty()],me))
        }
    }
    // Takes back news about quests in every other Hold.
    fun retain(ctx:Context,holds:Set<String>)=withdraw(ctx) { hold,_ -> hold !in holds }

    private fun withdraw(ctx:Context,gone:(String,Bundle)->Boolean) {
        val nm=ctx.getSystemService(NotificationManager::class.java)
        fun hold(tag:String?)=tag.orEmpty().substringBefore('/')
        val (old,kept)=nm.activeNotifications.filter { it.id==24 }.partition { shown ->
            shown.notification.extras.let { it.containsKey(TYPE) && gone(hold(shown.tag),it) }
        }
        old.forEach { nm.cancel(it.tag,24) }
        // Android removes an empty group by itself only when the person dismisses its last notification.
        (old.map { hold(it.tag) }.toSet()-kept.map { hold(it.tag) }.toSet()).forEach { nm.cancel(it,25) }
    }

    // News about Holds this person lost. Their content is already gone, so only the name is shown.
    fun lost(ctx:Context,items:List<JSONObject>) {
        val pl=ctx.usesPolish()
        items.forEach { item ->
            Poster(ctx,item.value("h"),item.value("title"),"").show("lost",NoticeGroup.PEOPLE,R.drawable.notice_people,NoticeTone.PLAIN,
                noticeLabel(item.value("type"),item.value("event"),pl),"","",Intent(ctx,MainActivity::class.java))
        }
    }

    // The server already applied the settings and access. The titles come from entries this device can open.
    fun show(ctx:Context,hold:JSONObject,items:List<JSONObject>,entries:List<Entry>) {
        if(items.isEmpty()) return
        val pl=ctx.usesPolish()
        val h=hold.value("id")
        val poster=Poster(ctx,h,hold.value("title"),hold.value("icon"))
        val messages=items.filter { it.value("type")=="message" }
        if(messages.isNotEmpty() && Sync.openChat!=h) poster.show("",NoticeGroup.CHAT,R.drawable.notice_chat,NoticeTone.PLAIN,
            if(messages.size==1)noticeLabel("message","new",pl) else if(pl)"Nowe wiadomości: ${messages.size}" else "${messages.size} new messages",
            messages.map { it.value("actor") }.filter { it.isNotBlank() }.distinct().joinToString(", "),"",open(ctx,h).putExtra("chat",true))
        for(item in items) {
            val type=NoticeType.entries.find { it.key==item.value("type") } ?: continue
            if(type==NoticeType.MESSAGE || type.group==NoticeGroup.CHAT && Sync.openChat==h) continue
            val id=item.value("item")
            val entry=entries.find { it.id==id }
            val role=if(type==NoticeType.ACCESS) hold.rows("roles").find { it.value("id")==id }?.value("title").orEmpty() else ""
            val person=item.value("subject").ifBlank { item.value("actor") }.takeUnless { type==NoticeType.ACCESS }.orEmpty()
            val target=open(ctx,h)
            when(type.group) {
                NoticeGroup.CHAT -> target.putExtra("chat",true)
                NoticeGroup.PEOPLE -> target.putExtra("page",if(type==NoticeType.ACCESS)"" else "members")
                NoticeGroup.QUESTS -> if(entry!=null) target.putExtra("quest",id)
            }
            val symbol=when {
                type.group==NoticeGroup.CHAT -> R.drawable.notice_chat
                type.group==NoticeGroup.PEOPLE -> R.drawable.notice_people
                else -> R.drawable.notice_quest
            }
            val tone=if(type==NoticeType.MISSED)NoticeTone.ALERT else NoticeTone.PLAIN
            val origin=if(type.group==NoticeGroup.QUESTS) Bundle().apply {
                putString(TYPE,type.key);putString(EVENT,item.value("event"));putString(ITEM,id)
            } else Bundle.EMPTY
            // A newer event about the same item replaces the older one.
            poster.show(id.ifBlank { item.value("event")+item.value("subject") },type.group,symbol,tone,noticeLabel(type.key,item.value("event"),pl),
                entry?.title.orEmpty().ifBlank { role },person,target,origin)
        }
    }
    private fun open(ctx:Context,h:String)=Intent(ctx,MainActivity::class.java).putExtra("hold",h)

    // Notifications of one Hold share its name and picture and fold into one group.
    private class Poster(private val ctx:Context,private val h:String,private val name:String,icon:String) {
        private val badge by lazy { holdBadge(icon) }

        @SuppressLint("MissingPermission")
        fun show(item:String,group:NoticeGroup,symbol:Int,tone:NoticeTone,label:String,text:String,person:String,target:Intent,origin:Bundle=Bundle.EMPTY) {
            val nm=ctx.getSystemService(NotificationManager::class.java)
            if(!nm.areNotificationsEnabled()) return
            val channel=if(group==NoticeGroup.CHAT)"chat" else "notice-"+group.name.lowercase()
            nm.createNotificationChannel(NotificationChannel(channel,if(ctx.usesPolish())group.pl else group.en,NotificationManager.IMPORTANCE_DEFAULT))
            val tag=if(item.isBlank())h else "$h/$item"
            // The address only keeps the intents of different notifications apart.
            target.setData(Uri.parse("qh-local://notice/$tag"))
            val tap=PendingIntent.getActivity(ctx,24,target,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            fun builder()=Notification.Builder(ctx,channel).setGroup("hold/$h")
                .setVisibility(Notification.VISIBILITY_PRIVATE).setAutoCancel(true)
            // The Hold's name is in the header, or in the text when there is nothing else to say.
            val body=text.ifBlank { person.ifBlank { name } }
            val news=builder().look(ctx,NoticeLook(symbol,tone,label,body,person.takeIf { text.isNotBlank() }.orEmpty(),badge))
                .setSubText(name.takeIf { it.isNotBlank() && it!=body }).setShowWhen(true).setContentIntent(tap).addExtras(origin)
            if(group==NoticeGroup.CHAT) news.setCategory(Notification.CATEGORY_MESSAGE)
            nm.notify(tag,24,news.build())
            // Android needs a silent summary to fold the group. It disappears with the last notification.
            nm.notify(h,25,builder().setSmallIcon(symbol).setColor(ctx.getColor(NoticeTone.PLAIN.ink)).setSubText(name.takeIf { it.isNotBlank() }).setGroupSummary(true)
                .setGroupAlertBehavior(Notification.GROUP_ALERT_CHILDREN).build())
        }
    }
}
