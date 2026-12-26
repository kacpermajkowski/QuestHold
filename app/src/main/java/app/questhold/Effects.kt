package app.questhold

import java.time.Instant

// What will happen, shown before the person confirms.
internal fun Entry.effect(op:String,pl:Boolean):String {
    fun t(p:String,e:String)=if(pl)p else e
    val series=cfg.value("unit").isNotEmpty()
    val next=if(series) t(" Kolejne powtórzenie i tak się pojawi. Aby je zatrzymać, najpierw wyłącz powtarzanie w edycji.",
        " The next repetition will still appear. To stop it, turn off repetition in the editor first.") else ""
    return when(op) {
        "cancel" -> t("Zadanie trafi do archiwum jako anulowane.","The quest moves to the archive as cancelled.")+next
        "fail" -> t("Zadanie trafi do archiwum jako nieudane.","The quest moves to the archive as failed.")+next
        "remove" -> t("Zadanie zniknie wszystkim. Zdarzenia na czacie pozostaną.","The quest disappears for everyone. Chat events remain.")
        else -> ""
    }
}

internal fun Span.label(pl:Boolean)=when(this) {
    Span.ONE -> if(pl)"Tylko to" else "Only this one"
    Span.FUTURE -> if(pl)"To i następne" else "This and later ones"
    Span.ALL -> if(pl)"Wszystkie" else "All of them"
}
internal fun Span.effect(quest:Entry,pl:Boolean)=when(this) {
    Span.ONE -> if(quest.cfg.value("schedule")!="after")if(pl)"Pozostałe dni zostają" else "The other days stay"
        else if(pl)"Następne pojawi się o swoim czasie" else "The next one appears in its time"
    Span.FUTURE -> if(pl)"Także wykonane wcześniej. Poprzednie zostają" else "Also those done early. Previous ones stay"
    Span.ALL -> if(pl)"Także poprzednie i wykonane" else "Also previous and finished ones"
}

// Empty when undoing simply restores the previous state, so no question is needed.
internal fun Entry.undoEffect(now:Instant,pl:Boolean):String {
    val missed=state=="done" && row.value("deadline").let { it.isNotBlank() && instant(it)<=now }
    return when {
        !missed -> ""
        cfg.optBoolean("autoFail") -> if(pl)"Termin już minął, więc zadanie od razu zakończy się porażką." else "The deadline has passed, so the quest fails at once."
        else -> if(pl)"Termin już minął, więc zadanie wróci jako zaległe." else "The deadline has passed, so the quest returns as overdue."
    }
}

internal fun memberEffect(op:String,pl:Boolean):String {
    fun t(p:String,e:String)=if(pl)p else e
    return when(op) {
        "leave" -> t("Stracisz dostęp do zadań i czatu na wszystkich swoich urządzeniach. Do powrotu potrzebujesz zaproszenia. Przypisane role wrócą razem z Tobą.",
            "You lose access to quests and chat on all your devices. You need an invite to return. Your assigned roles come back with you.")
        "delete" -> t("Zadania, czat i pliki znikną wszystkim. Tego nie można cofnąć. Aby odejść bez usuwania, najpierw przekaż Dom innej osobie.",
            "Quests, chat and files disappear for everyone. This cannot be undone. To leave without deleting, transfer the House first.")
        "kick" -> t("Osoba straci dostęp, a jej zaproszenia przestaną działać. Może wrócić z nowym zaproszeniem.",
            "This person loses access and their invites stop working. They can return with a new invite.")
        "ban" -> t("Osoba straci dostęp i nie wróci, dopóki jej nie odblokujesz.","This person loses access and cannot return until unbanned.")
        "unban" -> t("Osoba nie wraca od razu. Będzie mogła dołączyć z nowym zaproszeniem.","This person does not return right away. They can join with a new invite.")
        "transfer" -> t("Ta osoba zostanie Gospodarzem z pełnym dostępem. Ty zostaniesz zwykłym członkiem. Tylko nowy Gospodarz może to odwrócić.",
            "This person becomes the Host with full access. You become a regular member. Only the new Host can reverse this.")
        else -> ""
    }
}
