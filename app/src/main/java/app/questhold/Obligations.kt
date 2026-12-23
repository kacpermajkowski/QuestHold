package app.questhold

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

// The order of the one list with quests, rewards and penalties. What waits for this person comes first.
internal enum class EntrySection(private val pl:String,private val en:String) {
    DECIDE("Twoja decyzja","Your decision"),
    REQUESTED("Prośby o realizację","Redemption requests"),
    OVERDUE("Po terminie","Overdue"),
    TODAY("Dzisiaj","Today"),
    TOMORROW("Jutro","Tomorrow"),
    LATER("Później","Later"),
    UNDATED("Bez terminu","No deadline"),
    RUNNING("Kary w toku","Penalties in progress"),
    PENALTIES("Oczekujące kary","Pending penalties"),
    REWARDS("Nagrody do odebrania","Rewards to redeem"),
    WAITING("Oczekują na decyzję","Awaiting a decision"),
    GIVEN("Przyznane przeze mnie","Given by me"),
    OTHER("Nagrody i kary innych","Other people’s rewards and penalties");
    fun label(polish:Boolean)=if(polish)pl else en
}

internal fun Entry.section(me:String,today:LocalDate,zone:ZoneId):EntrySection {
    if(kind=="quest") {
        val due=row.value("deadline")
        if(due.isBlank())return EntrySection.UNDATED
        if(row.optBoolean("overdue"))return EntrySection.OVERDUE
        val date=instant(due).atZone(zone).toLocalDate()
        return when {
            // Completed on time just before midnight, so not overdue.
            date<today -> if(state=="done")EntrySection.TODAY else EntrySection.OVERDUE
            date==today -> EntrySection.TODAY
            date==today.plusDays(1) -> EntrySection.TOMORROW
            else -> EntrySection.LATER
        }
    }
    val reward=kind=="reward"
    return when {
        state=="review" -> if((if(reward) recipient else giver)==me) EntrySection.DECIDE else EntrySection.WAITING
        state=="running" -> EntrySection.RUNNING
        reward && giver==me && row.optBoolean("requested") -> EntrySection.REQUESTED
        recipient==me -> if(reward) EntrySection.REWARDS else EntrySection.PENALTIES
        giver==me -> EntrySection.GIVEN
        else -> EntrySection.OTHER
    }
}

internal fun Entry.obligationTime():Instant {
    val time=if(state=="running" || state=="review") row.value("finish") else row.value("deadline")
    return if(time.isBlank()) Instant.MAX else instant(time)
}

internal enum class ObligationAction { REDEEM, CLAIM_REWARD, CLAIM_PENALTY, START, EXECUTE, APPROVE }

internal fun Entry.primaryAction(me:String,keeper:Boolean,retry:Boolean):ObligationAction? {
    if(clear==null || kind=="quest" || closed || state=="running") return null
    val reward=kind=="reward"
    val immediate=if(reward) recipient==me else giver==me || keeper && recipient!=me
    if(state=="review") return if(immediate) ObligationAction.APPROVE else null
    if(immediate) return when {
        reward -> ObligationAction.REDEEM
        cfg.optInt("minutes")>0 -> ObligationAction.START
        else -> ObligationAction.EXECUTE
    }
    if(row.optBoolean("disputed") && !retry) return null
    return when {
        reward && (me==giver || keeper) -> ObligationAction.CLAIM_REWARD
        !reward && me==recipient -> ObligationAction.CLAIM_PENALTY
        else -> null
    }
}

internal fun ObligationAction.label(pl:Boolean):String = when(this) {
    ObligationAction.REDEEM -> if(pl)"Odbierz" else "Redeem"
    ObligationAction.CLAIM_REWARD -> if(pl)"Zgłoś realizację" else "Report delivery"
    ObligationAction.CLAIM_PENALTY -> if(pl)"Zgłoś rozpoczęcie" else "Request start"
    ObligationAction.START -> if(pl)"Rozpocznij teraz" else "Start now"
    ObligationAction.EXECUTE -> if(pl)"Oznacz jako wykonaną" else "Mark executed"
    ObligationAction.APPROVE -> if(pl)"Zatwierdź" else "Approve"
}

internal fun obligationCountdown(review:Boolean,left:Long,pl:Boolean,exact:Boolean):String {
    if(left<=0) return if(pl)"Oczekiwanie na aktualizację" else "Awaiting update"
    val days=left/86400
    val hours=left/3600%24
    val minutes=left/60%60
    val prefix=if(review) (if(pl)"Czas na sprzeciw" else "Time to object")
        else if(pl)"Do końca kary" else "Penalty remaining"
    val duration=when {
        exact -> (if(days>0)"$days d " else "")+"%02d:%02d:%02d".format(hours,minutes,left%60)
        days>0 -> "$days d $hours h"
        hours>0 -> "$hours h $minutes min"
        minutes>0 -> "$minutes min"
        else -> "< 1 min"
    }
    return "$prefix · $duration"
}
