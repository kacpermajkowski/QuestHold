package app.questhold

import java.time.Instant

internal enum class ObligationSection {
    DECIDE, REQUESTED, RUNNING, WAITING, RECEIVED, GIVEN, OTHER
}

internal fun Entry.obligationSection(me:String):ObligationSection = when {
    state=="review" -> if((if(kind=="reward") recipient else giver)==me)
        ObligationSection.DECIDE else ObligationSection.WAITING
    state=="running" -> ObligationSection.RUNNING
    kind=="reward" && giver==me && row.optBoolean("requested") -> ObligationSection.REQUESTED
    recipient==me -> ObligationSection.RECEIVED
    giver==me -> ObligationSection.GIVEN
    else -> ObligationSection.OTHER
}

internal fun Entry.obligationTime():Instant {
    val time=if(state=="running" || state=="review") row.value("finish") else row.value("deadline")
    return if(time.isBlank()) Instant.MAX else Instant.parse(time)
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
