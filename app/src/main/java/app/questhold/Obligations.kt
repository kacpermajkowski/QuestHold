package app.questhold

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

// The columns of the board, from left to right.
internal enum class BoardColumn(private val pl:String,private val en:String) {
    OVERDUE("Zaległe","Overdue"),
    TODAY("Dzisiaj","Today"),
    TOMORROW("Jutro","Tomorrow"),
    LATER("Później","Later"),
    UNDATED("Bez terminu","No deadline"),
    DONE("Gotowe","Done");
    fun label(polish:Boolean)=if(polish)pl else en
    // The day a quest gets when it is added here. Null means no deadline.
    fun day(today:LocalDate):LocalDate? = when(this) {
        TOMORROW -> today.plusDays(1)
        LATER -> today.plusDays(2)
        UNDATED -> null
        else -> today
    }
}

// The giver can move a missed quest to a later day. It still counts as overdue for its reward and penalty.
internal val Entry.postponed get()=row.optBoolean("overdue") && row.value("overdue_at").let { missed ->
    val due=row.value("deadline")
    missed.isNotBlank() && (due.isBlank() || instant(due)>instant(missed))
}

// The person has to decide something about this reward or penalty.
internal fun Entry.awaits(me:String)=when(state) {
    "review" -> (if(kind=="reward") recipient else giver)==me
    "active" -> kind!="quest" && giver==me && row.optBoolean("requested")
    else -> false
}

// Rewards and penalties go by the day they expire or end. What waits for this person is always in Today.
internal fun Entry.column(me:String,today:LocalDate,zone:ZoneId,now:Instant=Instant.now()):BoardColumn {
    val quest=kind=="quest"
    if(awaits(me))return BoardColumn.TODAY
    val time=if(quest) row.value("deadline").takeIf { it.isNotBlank() }?.let(::instant) else obligationTime().takeIf { it!=Instant.MAX }
    if(time==null)return BoardColumn.UNDATED
    if(quest && state!="done" && (time<=now || row.optBoolean("overdue") && !postponed))return BoardColumn.OVERDUE
    val date=time.atZone(zone).toLocalDate()
    return when {
        // Completed on time just before midnight, or an outcome the server has not settled yet.
        date<=today -> BoardColumn.TODAY
        date==today.plusDays(1) -> BoardColumn.TOMORROW
        else -> BoardColumn.LATER
    }
}

internal fun Entry.obligationTime():Instant {
    val time=if(state=="running" || state=="review") row.value("finish") else row.value("deadline")
    return if(time.isBlank()) Instant.MAX else instant(time)
}

// Who starts a reward or penalty: "now", "them" for the recipient, "me" for the giver. Empty in older entries.
internal fun Entry.starts(of:String=kind)=cfg.value(of+"Start")
internal fun Entry.timedReward(of:String=kind)=of=="reward" && starts(of)=="them" && cfg.has("rewardDays")
// Older recipient rewards use validDays only as their redemption window.
internal fun Entry.lasts(of:String=kind)=if(of=="reward") cfg.optInt(if(timedReward(of))"rewardDays" else "validDays")*DAY.toInt() else cfg.optInt("minutes")

internal enum class ObligationAction { REDEEM, CLAIM_REWARD, CLAIM_PENALTY, START, EXECUTE, APPROVE, FINISH;
    val command get()=if(this==FINISH)"finish" else "start"
}

internal fun Entry.primaryAction(me:String,keeper:Boolean,retry:Boolean):ObligationAction? {
    if(clear==null || kind=="quest" || closed) return null
    val reward=kind=="reward"
    val leads=giver==me || keeper && recipient!=me
    if(state=="running") return if(!reward && (giver==me || keeper)) ObligationAction.FINISH else null
    if(state=="active") when(starts()) {
        "me","now" -> return if(leads) ObligationAction.START else null
        "them" -> if(!reward) return if(recipient==me) ObligationAction.START else null
    }
    val immediate=if(reward) recipient==me else leads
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

// The recipient may ask for a reward, and for a penalty only when the giver chooses its start.
internal fun Entry.canRequest(me:String)=state=="active" && recipient==me && clear!=null && !row.optBoolean("requested") &&
    (kind=="reward" || kind=="penalty" && starts()=="me")

internal fun ObligationAction.label(pl:Boolean):String = when(this) {
    ObligationAction.REDEEM -> if(pl)"Odbierz" else "Redeem"
    ObligationAction.CLAIM_REWARD -> if(pl)"Zgłoś realizację" else "Report delivery"
    ObligationAction.CLAIM_PENALTY -> if(pl)"Zgłoś rozpoczęcie" else "Request start"
    ObligationAction.START -> if(pl)"Rozpocznij" else "Start now"
    ObligationAction.EXECUTE -> if(pl)"Oznacz jako wykonaną" else "Mark executed"
    ObligationAction.APPROVE -> if(pl)"Zatwierdź" else "Approve"
    ObligationAction.FINISH -> if(pl)"Zakończ" else "Finish"
}

internal fun obligationCountdown(kind:String,left:Long,pl:Boolean,exact:Boolean):String {
    if(left<=0) return if(pl)"Oczekiwanie na aktualizację" else "Awaiting update"
    val days=left/86400
    val hours=left/3600%24
    val minutes=left/60%60
    val prefix=when(kind) {
        "review" -> if(pl)"Czas na sprzeciw" else "Time to object"
        "reward" -> if(pl)"Do końca nagrody" else "Reward remaining"
        else -> if(pl)"Do końca kary" else "Penalty remaining"
    }
    val duration=when {
        exact -> (if(days>0)"$days d " else "")+"%02d:%02d:%02d".format(hours,minutes,left%60)
        days>0 -> "$days d $hours h"
        hours>0 -> "$hours h $minutes min"
        minutes>0 -> "$minutes min"
        else -> "< 1 min"
    }
    return "$prefix · $duration"
}

internal fun daysLabel(days:Long,pl:Boolean)=if(pl)(if(days==1L)"1 dzień" else "$days dni") else if(days==1L)"1 day" else "$days days"
internal fun spanLabel(minutes:Long,pl:Boolean)=if(minutes>0 && minutes%DAY==0L)daysLabel(minutes/DAY,pl) else durationLabel(minutes)

// Rounded to the nearest unit, so two days that just started are not "1 day".
internal fun roughly(minutes:Long,pl:Boolean)=when {
    minutes>=DAY-HOUR/2 -> daysLabel((minutes+DAY/2)/DAY,pl)
    minutes>=HOUR -> "${(minutes+HOUR/2)/HOUR} h"
    minutes>0 -> "$minutes min"
    else -> "< 1 min"
}

// A running reward or penalty without an end.
internal fun Entry.endlessNote(me:String,pl:Boolean)=when {
    kind=="reward" -> if(pl)"Trwa, aż ktoś ją zakończy" else "Lasts until someone ends it"
    giver==me -> if(pl)"Trwa, aż ją zakończysz" else "Lasts until you end it"
    else -> if(pl)"Trwa do odwołania" else "Lasts until ended"
}

// The state of a reward or penalty in a few words, for its card.
internal fun Entry.outcomeStatus(me:String,giverName:String,now:Instant,today:LocalDate,zone:ZoneId,pl:Boolean):String {
    fun t(p:String,e:String)=if(pl)p else e
    val left=java.time.Duration.between(now,obligationTime().takeIf { it!=Instant.MAX } ?: now).toMinutes()
    val remaining=roughly(left,pl)
    return when {
        kind=="quest" || closed -> ""
        state=="running" -> if(obligationTime()==Instant.MAX)t("Bez końca","No end") else t("Jeszcze $remaining","$remaining left")
        state=="review" -> if(awaits(me))t("Czeka na Ciebie","Waiting for you") else t("Czas na sprzeciw","Time to object")
        row.optBoolean("requested") -> t("Prośba o rozpoczęcie","Start requested").takeIf { starts()=="me" } ?: t("Prośba o realizację","Requested")
        starts()=="me" -> if(giver==me)t("Ty zaczynasz","Waiting for you") else t("Zaczyna $giverName","$giverName starts it")
        kind=="penalty" && starts()=="them" -> if(recipient==me)t("Czeka na Ciebie","Waiting for you") else t("Nie zaczęta","Not started yet")
        row.value("deadline").isNotBlank() -> t("Do: ","Until ")+dueLabel(row.value("deadline"),today,pl,zone)
        kind=="penalty" -> if(lasts()>0)spanLabel(lasts().toLong(),pl) else t("Jednorazowa","One-time")
        else -> ""
    }
}

// When and for how long the reward or penalty of a quest will run.
internal fun Entry.stakeNote(of:String,me:String,names:(String)->String,pl:Boolean):String {
    fun t(p:String,e:String)=if(pl)p else e
    val reward=of=="reward"
    val mode=starts(of).ifEmpty { if(reward)"them" else "me" }
    val span=lasts(of).toLong()
    val expiry=row.value("deadline").takeIf { reward && kind=="reward" }.orEmpty()
    val length=when {
        timedReward(of) -> (if(expiry.isNotEmpty())t("Odbierz do ","Redeem by ")+localTime(expiry,pl)
            else if(cfg.optInt("validDays")>0)t("Na odbiór: ","Redeem within ")+daysLabel(cfg.optLong("validDays"),pl)
            else t("Bez terminu odbioru","No redemption deadline"))+
            if(span>0)t(". Po odbiorze: ",". Once redeemed: ")+spanLabel(span,pl) else t(". Trwa do zakończenia",". Lasts until ended")
        expiry.isNotEmpty() -> t("Ważna do ","Valid until ")+localTime(expiry,pl)
        span>0 -> if(reward)t("Ważna ","Valid for ")+spanLabel(span,pl) else t("Trwa ","Lasts ")+spanLabel(span,pl)
        reward -> t("Ważna bezterminowo","Valid forever")
        starts(of).isEmpty() -> t("Jednorazowa","One-time")
        else -> if(giver==me)t("Trwa, aż ją zakończysz","Lasts until you end it") else t("Trwa do odwołania","Lasts until ended")
    }
    val person=if(mode=="them")recipient else giver
    val start=when {
        mode=="now" -> t("Zaczyna się od razu","Starts right away")
        person==me -> t("Ty wybierasz, kiedy","You choose when")
        person.isBlank() -> t("Wykonawca wybiera, kiedy","They choose when")
        else -> names(person)+t(" wybiera, kiedy"," chooses when")
    }
    return "$length. $start"
}

// What a quest still promises. A lost reward stays visible, crossed out. A penalty already given shows its own entry.
internal class Stake(val text:String,val lost:Boolean,val issued:Entry?)
internal fun Entry.stake(of:String,links:EntryLinks):Stake? {
    if(kind!="quest" || clear==null) return null
    val issued=links.outcome(this,of)
    val text=clear.value(of)
    val missed=row.optBoolean("overdue") || state=="late" || state=="active" && row.value("deadline").let { it.isNotBlank() && instant(it)<=Instant.now() }
    return when {
        issued!=null -> Stake(issued.title,false,issued)
        text.isBlank() -> null
        of=="reward" && missed -> Stake(text,true,null)
        closed || row.optBoolean("overdue") -> null
        else -> Stake(text,false,null)
    }
}
