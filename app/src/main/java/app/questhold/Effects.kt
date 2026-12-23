package app.questhold

import java.time.Instant

// What will happen, shown before the person confirms.
internal fun ObligationAction.effect(minutes:Int,retry:Boolean,reward:Boolean,pl:Boolean,giver:Boolean=true):String {
    fun t(p:String,e:String)=if(pl)p else e
    val time=spanLabel(minutes.toLong(),pl)
    val objection=if(retry) "" else t(" Po sprzeciwie nie można zgłosić tego ponownie."," After an objection, this cannot be reported again.")
    return when(this) {
        ObligationAction.REDEEM -> t("Nagroda trafi do archiwum jako zrealizowana. Nie można tego cofnąć.",
            "The reward moves to the archive as redeemed. This cannot be undone.")
        ObligationAction.CLAIM_REWARD -> t("Odbiorca ma 14 dni na sprzeciw. Bez sprzeciwu nagroda zostanie uznana za zrealizowaną.",
            "The recipient has 14 days to object. Without an objection, the reward counts as redeemed.")+objection
        ObligationAction.CLAIM_PENALTY -> (if(minutes>0) t("Nakładający ma 14 dni na sprzeciw. Po jego zgodzie lub po 14 dniach ruszy licznik: $time.",
            "The giver has 14 days to object. After approval or 14 days, the timer starts: $time.")
            else t("Nakładający ma 14 dni na sprzeciw. Po jego zgodzie lub po 14 dniach kara zostanie uznana za wykonaną.",
                "The giver has 14 days to object. After approval or 14 days, the penalty counts as executed."))+objection
        ObligationAction.START -> when {
            reward && minutes>0 -> t("Nagroda rusza od razu i trwa: $time.","The reward starts now and lasts $time.")
            reward -> t("Nagroda rusza od razu i trwa, aż ktoś ją zakończy.","The reward starts now and lasts until someone ends it.")
            minutes<=0 -> t("Kara rusza od razu i trwa, aż zostanie zakończona.","The penalty starts now and lasts until it is ended.")
            giver -> t("Licznik ruszy od razu: $time. Możesz go potem skrócić lub zakończyć, ale nie wydłużyć.",
                "The timer starts now: $time. You can shorten or end it later, but not extend it.")
            else -> t("Licznik ruszy od razu: $time. Nie można go zatrzymać.","The timer starts now: $time. It cannot be paused.")
        }
        ObligationAction.FINISH -> t("Kara skończy się teraz i trafi do archiwum jako wykonana.","The penalty ends now and moves to the archive as executed.")
        ObligationAction.EXECUTE -> t("Kara trafi do archiwum jako wykonana. Nie można tego cofnąć.",
            "The penalty moves to the archive as executed. This cannot be undone.")
        ObligationAction.APPROVE -> when {
            reward -> t("Potwierdzasz otrzymanie. Nagroda trafi do archiwum jako zrealizowana.","You confirm receipt. The reward moves to the archive as redeemed.")
            minutes>0 -> t("Kara rozpocznie się od razu: $time.","The penalty starts now: $time.")
            else -> t("Kara trafi do archiwum jako wykonana.","The penalty moves to the archive as executed.")
        }
    }
}

internal fun Entry.effect(op:String,retry:Boolean,pl:Boolean):String {
    fun t(p:String,e:String)=if(pl)p else e
    val series=kind=="quest" && cfg.value("unit").isNotEmpty()
    val next=if(series) t(" Kolejne powtórzenie i tak się pojawi. Aby je zatrzymać, najpierw wyłącz powtarzanie w edycji.",
        " The next repetition will still appear. To stop it, turn off repetition in the editor first.") else ""
    return when(op) {
        "cancel" -> if(kind=="quest") t("Zadanie trafi do archiwum bez nowej nagrody i kary. Kara już naliczona pozostanie.",
            "The quest moves to the archive without a new reward or penalty. A penalty already given remains.")+next
            else t("Kara trafi do archiwum jako anulowana. Nie można tego cofnąć.","The penalty moves to the archive as cancelled. This cannot be undone.")
        "fail" -> t("Zadanie trafi do archiwum jako nieudane, bez nagrody. Kara już naliczona pozostanie.",
            "The quest moves to the archive as failed, without a reward. A penalty already given remains.")+next
        "finish" -> if(kind=="reward") t("Nagroda skończy się teraz i trafi do archiwum jako zrealizowana.","The reward ends now and moves to the archive as redeemed.")
            else t("Kara skończy się teraz i trafi do archiwum jako wykonana.","The penalty ends now and moves to the archive as executed.")
        "contest" -> t("Wróci poprzedni stan. ","The previous state returns. ")+if(retry)
            t("Druga osoba będzie mogła zgłosić to ponownie.","The other person can report it again.")
            else t("W tym Holdzie nie można zgłosić tego ponownie.","This Hold does not allow reporting it again.")
        "remove" -> when(kind) {
            "quest" -> t("Zadanie zniknie wszystkim. Przyznane już nagrody i kary oraz zdarzenia na czacie pozostaną.",
                "The quest disappears for everyone. Rewards and penalties already given and chat events remain.")+
                if(series && !row.optBoolean("renewed")) t(" Powtarzanie też się skończy."," Its repetition ends too.") else ""
            "reward" -> t("Nagroda zniknie wszystkim i nie będzie można jej odebrać.","The reward disappears for everyone and can no longer be redeemed.")
            else -> t("Kara zniknie wszystkim. Zdarzenie na czacie pozostanie.","The penalty disappears for everyone. Its chat event remains.")
        }
        else -> ""
    }
}

// Empty when undoing simply restores the previous state, so no question is needed.
internal fun Entry.undoEffect(reward:Entry?,now:Instant,pl:Boolean):String {
    fun t(p:String,e:String)=if(pl)p else e
    val missed=state=="done" && row.value("deadline").let { it.isNotBlank() && instant(it)<=now }
    return listOfNotNull(
        if(!missed) null
        else if(cfg.optBoolean("autoFail")) t("Termin już minął, więc zadanie od razu zakończy się porażką.","The deadline has passed, so the quest fails at once.")
        else t("Termin już minął, więc zadanie wróci jako zaległe.","The deadline has passed, so the quest returns as overdue."),
        if(missed && cfg.optBoolean("penalty") && recipient.isNotBlank()) t("Zostanie naliczona kara.","Its penalty is given.") else null,
        if(reward?.state=="redeemed") t("Odebrana nagroda pozostanie. Ponowne wykonanie nie da kolejnej.",
            "The redeemed reward stays. Completing the quest again gives no other.") else null
    ).joinToString(" ")
}

internal fun memberEffect(op:String,pl:Boolean):String {
    fun t(p:String,e:String)=if(pl)p else e
    return when(op) {
        "leave" -> t("Stracisz dostęp do zadań, nagród, kar i czatu na wszystkich swoich urządzeniach. Do powrotu potrzebujesz zaproszenia. Przypisane role wrócą razem z Tobą.",
            "You lose access to quests, rewards, penalties and chat on all your devices. You need an invite to return. Your assigned roles come back with you.")
        "delete" -> t("Zadania, nagrody, kary, czat i pliki znikną wszystkim. Tego nie można cofnąć. Aby odejść bez usuwania, najpierw przekaż Hold innej osobie.",
            "Quests, rewards, penalties, chat and files disappear for everyone. This cannot be undone. To leave without deleting, transfer the Hold first.")
        "kick" -> t("Osoba straci dostęp, a jej zaproszenia przestaną działać. Może wrócić z nowym zaproszeniem.",
            "This person loses access and their invites stop working. They can return with a new invite.")
        "ban" -> t("Osoba straci dostęp i nie wróci, dopóki jej nie odblokujesz.","This person loses access and cannot return until unbanned.")
        "unban" -> t("Osoba nie wraca od razu. Będzie mogła dołączyć z nowym zaproszeniem.","This person does not return right away. They can join with a new invite.")
        "transfer" -> t("Ta osoba zostanie Keeperem z pełnym dostępem. Ty zostaniesz zwykłym członkiem. Tylko nowy Keeper może to odwrócić.",
            "This person becomes the Keeper with full access. You become a regular member. Only the new Keeper can reverse this.")
        else -> ""
    }
}
