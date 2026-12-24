package app.questhold

import android.annotation.SuppressLint
import android.app.*
import android.content.Context
import android.content.Intent
import android.net.Uri
import org.json.JSONObject

internal enum class NoticeGroup(val symbol:String,val pl:String,val en:String) {
    QUESTS("task","Zadania","Quests"),
    OUTCOMES("gift","Nagrody i kary","Rewards and penalties"),
    CHAT("chat","Czat","Chat"),
    PEOPLE("people","Hold i członkowie","Hold and members")
}

// The keys match qh_private.notice_types() on the server.
internal enum class NoticeType(val key:String,val group:NoticeGroup,val pl:String,val en:String,val plNote:String="",val enNote:String="") {
    ASSIGNED("quest_assigned",NoticeGroup.QUESTS,"Przydzielone zadania","Assigned quests","Dla osoby, która je dostała","For the person who got them"),
    NEW("quest_new",NoticeGroup.QUESTS,"Inne nowe zadania","Other new quests"),
    CHANGED("quest_changed",NoticeGroup.QUESTS,"Zmiany zadań","Quest changes","Edycja, zgłoszenia i anulowanie","Edits, volunteers and cancellations"),
    DONE("quest_done",NoticeGroup.QUESTS,"Wykonane zadania","Completed quests"),
    MISSED("quest_missed",NoticeGroup.QUESTS,"Niewykonane zadania","Missed quests","Po terminie lub nieudane","Past the deadline or failed"),
    REMINDER("reminder",NoticeGroup.QUESTS,"Przypomnienia","Reminders","Ustawione w zadaniach","Set in quests"),
    REWARD("reward_new",NoticeGroup.OUTCOMES,"Nowe nagrody","New rewards"),
    REWARD_PROGRESS("reward_progress",NoticeGroup.OUTCOMES,"Przebieg nagród","Reward progress","Prośby, rozpoczęcie, odbiór i koniec","Requests, start, redemption and end"),
    PENALTY("penalty_new",NoticeGroup.OUTCOMES,"Nowe kary","New penalties"),
    PENALTY_PROGRESS("penalty_progress",NoticeGroup.OUTCOMES,"Przebieg kar","Penalty progress","Prośby, rozpoczęcie, zmiany i koniec","Requests, start, changes and end"),
    MESSAGE("message",NoticeGroup.CHAT,"Nowe wiadomości","New messages"),
    REACTION("reaction",NoticeGroup.CHAT,"Reakcje","Reactions","Dla autora wiadomości","For the message author"),
    PIN("pin",NoticeGroup.CHAT,"Przypięte wiadomości","Pinned messages"),
    REQUEST("request",NoticeGroup.PEOPLE,"Prośby o dołączenie","Join requests","Dla osób, które mogą je przyjąć","For people who can approve them"),
    MEMBER("member",NoticeGroup.PEOPLE,"Członkowie","Members","Dołączenia, odejścia i nowy Keeper","Joining, leaving and a new Keeper"),
    ACCESS("access",NoticeGroup.PEOPLE,"Dostęp do Holdu","Hold access","Dla osoby, której zmieniono członkostwo lub role","For the person whose membership or roles changed")
}

// Only the Keeper turns types off, for everyone in the Hold.
internal fun holdSends(groups:JSONObject,h:String,type:NoticeType)=
    type.key !in groups.rows("holds").find { it.value("id")==h }?.strings("silenced").orEmpty()

// "starts" is the choice of who starts the reward. One that runs is started and ended, not redeemed.
internal fun noticeLabel(type:String,event:String,pl:Boolean,starts:String=""):String {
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
        "reward_new/new" -> t("Nowa nagroda","New reward")
        "reward_progress/requested" -> if(starts=="me")t("Prośba o rozpoczęcie nagrody","Request to start a reward")
            else t("Prośba o realizację nagrody","Reward redemption requested")
        "reward_progress/review" -> t("Nagroda oznaczona jako przekazana","Reward marked as delivered")
        "reward_progress/started" -> t("Nagroda rozpoczęta","Reward started")
        "reward_progress/redeemed" -> if(starts=="me" || starts=="now")t("Nagroda zakończona","Reward ended") else t("Nagroda zrealizowana","Reward redeemed")
        "reward_progress/contested" -> t("Sprzeciw w sprawie nagrody","Reward objection")
        "reward_progress/expired" -> t("Nagroda wygasła","Reward expired")
        "reward_progress/removed" -> t("Usunięto nagrodę","Reward deleted")
        "penalty_new/new" -> t("Nowa kara","New penalty")
        "penalty_progress/review" -> t("Prośba o rozpoczęcie kary","Request to start a penalty")
        "penalty_progress/requested" -> t("Prośba o rozpoczęcie kary","Request to start a penalty")
        "penalty_progress/started" -> t("Kara rozpoczęta","Penalty started")
        "penalty_progress/finished" -> t("Kara zakończona","Penalty finished")
        "penalty_progress/cancelled" -> t("Anulowano karę","Penalty cancelled")
        "penalty_progress/shortened" -> t("Skrócono karę","Penalty shortened")
        "penalty_progress/contested" -> t("Sprzeciw w sprawie kary","Penalty objection")
        "penalty_progress/removed" -> t("Usunięto karę","Penalty deleted")
        "message/new" -> t("Nowa wiadomość","New message")
        "reaction/new" -> t("Reakcja na Twoją wiadomość","Reaction to your message")
        "pin/pinned" -> t("Przypięto wiadomość","Message pinned")
        "request/new" -> t("Prośba o dołączenie","Join request")
        "member/joined" -> t("Nowa osoba w Holdzie","New member")
        "member/left" -> t("Odejście z Holdu","Left the Hold")
        "member/removed" -> t("Usunięcie z Holdu","Removed from the Hold")
        "member/keeper" -> t("Nowy Keeper","New Keeper")
        "access/accepted" -> t("Przyjęto Twoją prośbę o dołączenie","Your join request was approved")
        "access/declined" -> t("Odrzucono Twoją prośbę o dołączenie","Your join request was declined")
        "access/removed" -> t("Nie należysz już do tego Holdu","You are no longer in this Hold")
        "access/deleted" -> t("Hold został usunięty","The Hold was deleted")
        "access/keeper" -> t("Jesteś teraz Keeperem","You are now the Keeper")
        "access/role_added" -> t("Masz nową rolę","You have a new role")
        "access/role_removed" -> t("Odebrano Ci rolę","A role was taken from you")
        else -> t("Nowe zdarzenie","New activity")
    }
}

internal object Notices {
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
                else -> {
                    target.putExtra("page",type.key.substringBefore('_'))
                    if(entry!=null) target.putExtra("entry",id)
                }
            }
            val symbol=when {
                type.group==NoticeGroup.CHAT -> R.drawable.notice_chat
                type.group==NoticeGroup.PEOPLE -> R.drawable.notice_people
                type==NoticeType.REWARD || type==NoticeType.REWARD_PROGRESS -> R.drawable.notice_reward
                type==NoticeType.PENALTY || type==NoticeType.PENALTY_PROGRESS -> R.drawable.notice_penalty
                else -> R.drawable.notice_quest
            }
            val tone=when(symbol) {
                R.drawable.notice_reward -> NoticeTone.REWARD
                R.drawable.notice_penalty -> NoticeTone.PENALTY
                else -> if(type==NoticeType.MISSED)NoticeTone.PENALTY else NoticeTone.PLAIN
            }
            // A newer event about the same item replaces the older one.
            poster.show(id.ifBlank { item.value("event")+item.value("subject") },type.group,symbol,tone,noticeLabel(type.key,item.value("event"),pl,entry?.starts().orEmpty()),
                entry?.title.orEmpty().ifBlank { role },person,target)
        }
    }
    private fun open(ctx:Context,h:String)=Intent(ctx,MainActivity::class.java).putExtra("hold",h)

    // Notifications of one Hold share its name and picture and fold into one group.
    private class Poster(private val ctx:Context,private val h:String,private val name:String,icon:String) {
        private val badge by lazy { holdBadge(icon) }

        @SuppressLint("MissingPermission")
        fun show(item:String,group:NoticeGroup,symbol:Int,tone:NoticeTone,label:String,text:String,person:String,target:Intent) {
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
                .setSubText(name.takeIf { it.isNotBlank() && it!=body }).setShowWhen(true).setContentIntent(tap)
            if(group==NoticeGroup.CHAT) news.setCategory(Notification.CATEGORY_MESSAGE)
            nm.notify(tag,24,news.build())
            // Android needs a silent summary to fold the group. It disappears with the last notification.
            nm.notify(h,25,builder().setSmallIcon(symbol).setColor(ctx.getColor(NoticeTone.PLAIN.ink)).setSubText(name.takeIf { it.isNotBlank() }).setGroupSummary(true)
                .setGroupAlertBehavior(Notification.GROUP_ALERT_CHILDREN).build())
        }
    }
}
