package app.questhold

import android.annotation.SuppressLint
import android.app.*
import android.content.Context
import android.content.Intent
import android.net.Uri
import org.json.JSONObject

internal enum class NoticeGroup(val pl:String,val en:String) {
    QUESTS("Zadania","Quests"),
    OUTCOMES("Nagrody i kary","Rewards and penalties"),
    CHAT("Czat","Chat"),
    PEOPLE("Hold i członkowie","Hold and members")
}

// The keys match qh_private.notice_types() on the server.
internal enum class NoticeType(val key:String,val group:NoticeGroup,val pl:String,val en:String) {
    ASSIGNED("quest_assigned",NoticeGroup.QUESTS,"Zadania dla mnie","Quests for me"),
    NEW("quest_new",NoticeGroup.QUESTS,"Inne nowe zadania","Other new quests"),
    CHANGED("quest_changed",NoticeGroup.QUESTS,"Zmiany, podjęcie i anulowanie","Changes, takers and cancellations"),
    DONE("quest_done",NoticeGroup.QUESTS,"Wykonane zadania","Completed quests"),
    MISSED("quest_missed",NoticeGroup.QUESTS,"Przekroczone terminy i porażki","Missed deadlines and failures"),
    REMINDER("reminder",NoticeGroup.QUESTS,"Przypomnienia ustawione w zadaniach","Reminders set in quests"),
    REWARD("reward_new",NoticeGroup.OUTCOMES,"Nowe nagrody","New rewards"),
    REWARD_PROGRESS("reward_progress",NoticeGroup.OUTCOMES,"Prośby, odbiór i wygaśnięcie nagród","Reward requests, redemption and expiry"),
    PENALTY("penalty_new",NoticeGroup.OUTCOMES,"Nowe kary","New penalties"),
    PENALTY_PROGRESS("penalty_progress",NoticeGroup.OUTCOMES,"Przebieg i zakończenie kar","Penalty progress and completion"),
    MESSAGE("message",NoticeGroup.CHAT,"Nowe wiadomości","New messages"),
    REACTION("reaction",NoticeGroup.CHAT,"Reakcje na moje wiadomości","Reactions to my messages"),
    PIN("pin",NoticeGroup.CHAT,"Przypięte wiadomości","Pinned messages"),
    REQUEST("request",NoticeGroup.PEOPLE,"Prośby o dołączenie, które mogę przyjąć","Join requests I can approve"),
    MEMBER("member",NoticeGroup.PEOPLE,"Dołączenia, odejścia i nowy Keeper","People joining or leaving, new Keeper"),
    ACCESS("access",NoticeGroup.PEOPLE,"Moje członkostwo i role","My membership and roles")
}

// Reads the Holds list, which carries every choice. All three must allow a type.
internal class NoticeChoices(private val groups:JSONObject,private val h:String="") {
    private val hold=groups.rows("holds").find { it.value("id")==h }
    fun profile(key:String)=key !in groups.strings("muted")
    fun here(key:String)=key !in (groups.optJSONObject("mutedHolds")?.strings(h) ?: emptySet())
    fun sent(key:String)=key !in (hold?.strings("silenced") ?: emptySet())
    fun arrives(key:String)=sent(key) && profile(key) && here(key)
}

internal fun noticeText(type:String,event:String,subject:String,role:String,title:String,pl:Boolean):String {
    fun t(p:String,e:String)=if(pl)p else e
    val label=when("$type/$event") {
        "quest_assigned/new" -> t("Zadanie dla Ciebie","Quest for you")
        "quest_new/new" -> t("Nowe zadanie","New quest")
        "quest_changed/edited" -> t("Zmieniono zadanie","Quest edited")
        "quest_changed/taken" -> t("Podjęto zadanie","Quest taken")
        "quest_changed/cancelled" -> t("Anulowano zadanie","Quest cancelled")
        "quest_changed/removed" -> t("Usunięto zadanie","Quest deleted")
        "quest_done/done" -> t("Wykonano zadanie","Quest completed")
        "quest_done/undone" -> t("Cofnięto wykonanie zadania","Quest completion undone")
        "quest_missed/overdue" -> t("Minął termin zadania","Quest deadline missed")
        "quest_missed/failed" -> t("Zadanie nieudane","Quest failed")
        "reward_new/new" -> t("Nowa nagroda","New reward")
        "reward_progress/requested" -> t("Prośba o realizację nagrody","Reward redemption requested")
        "reward_progress/review" -> t("Nagroda oznaczona jako przekazana","Reward marked as delivered")
        "reward_progress/redeemed" -> t("Nagroda zrealizowana","Reward redeemed")
        "reward_progress/contested" -> t("Sprzeciw w sprawie nagrody","Reward objection")
        "reward_progress/expired" -> t("Nagroda wygasła","Reward expired")
        "reward_progress/removed" -> t("Usunięto nagrodę","Reward deleted")
        "penalty_new/new" -> t("Nowa kara","New penalty")
        "penalty_progress/review" -> t("Prośba o rozpoczęcie kary","Request to start a penalty")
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
    val detail=title.ifBlank { role }
    return listOf(if(detail.isBlank())label else "$label: $detail",subject).filter { it.isNotBlank() }.joinToString(" · ")
}

internal object Notices {
    // News about Holds this person lost. Their content is already gone, so only the name is shown.
    fun lost(ctx:Context,items:List<JSONObject>) {
        val pl=ctx.usesPolish()
        items.forEach { item ->
            show(ctx,item.value("h")+"/lost",NoticeGroup.PEOPLE,item.value("title"),
                noticeText(item.value("type"),item.value("event"),"","","",pl),Intent(ctx,MainActivity::class.java))
        }
    }

    // The server already applied the settings and access. The titles come from entries this device can open.
    fun show(ctx:Context,hold:JSONObject,items:List<JSONObject>,entries:List<Entry>) {
        val pl=ctx.usesPolish()
        val h=hold.value("id")
        val name=hold.value("title")
        val messages=items.count { it.value("type")=="message" }
        if(messages>0 && Sync.openChat!=h) show(ctx,h,NoticeGroup.CHAT,name,
            if(messages==1)noticeText("message","new","","","",pl) else if(pl)"Nowe wiadomości: $messages" else "New messages: $messages",
            open(ctx,h).putExtra("chat",true))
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
            // A newer event about the same item replaces the older one.
            show(ctx,h+"/"+id.ifBlank { item.value("event")+item.value("subject") },type.group,name,
                noticeText(type.key,item.value("event"),person,role,entry?.title.orEmpty(),pl),target)
        }
    }
    private fun open(ctx:Context,h:String)=Intent(ctx,MainActivity::class.java).putExtra("hold",h)

    @SuppressLint("MissingPermission")
    private fun show(ctx:Context,tag:String,group:NoticeGroup,title:String,text:String,target:Intent) {
        val nm=ctx.getSystemService(NotificationManager::class.java)
        if(!nm.areNotificationsEnabled()) return
        val channel=if(group==NoticeGroup.CHAT)"chat" else "notice-"+group.name.lowercase()
        nm.createNotificationChannel(NotificationChannel(channel,if(ctx.usesPolish())group.pl else group.en,NotificationManager.IMPORTANCE_DEFAULT))
        // The address only keeps the intents of different notifications apart.
        target.setData(Uri.parse("qh-local://notice/$tag"))
        val tap=PendingIntent.getActivity(ctx,24,target,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        nm.notify(tag,24,Notification.Builder(ctx,channel).setSmallIcon(R.drawable.mark).setContentTitle(title.ifBlank { "QuestHold" })
            .setContentText(text).setStyle(Notification.BigTextStyle().bigText(text)).setVisibility(Notification.VISIBILITY_PRIVATE)
            .setAutoCancel(true).setContentIntent(tap).build())
    }
}
