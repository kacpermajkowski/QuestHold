package app.questhold

import java.io.IOException
import java.time.LocalDate
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

// Turns a server answer into something the person can act on. Unknown codes stay generic.
internal fun problemText(code:String,pl:Boolean):String {
    fun t(p:String,e:String)=if(pl)p else e
    return when(code) {
        "full" -> t("Brak wolnych miejsc w Holdzie.","The Hold is full.")
        "unavailable" -> t("Nie możesz dołączyć ponownie.","You cannot join again.")
        "invite limit" -> t("Hold ma już 256 aktywnych zaproszeń. Cofnij któreś z nich.","This Hold already has 256 active invites. Revoke one first.")
        "invite no longer authorized" -> t("Zaproszenie straciło ważność. Poproś o nowe.","This invite is no longer valid. Ask for a new one.")
        "role sponsorship expired" -> t("Zapraszający stracił prawo do nadania tej roli. Prośbę może przyjąć lub odrzucić tylko Keeper.",
            "The inviter can no longer grant this role. Only the Keeper can accept or decline the request.")
        "changed","quest changed","stale" -> t("Ktoś zmienił to w międzyczasie. Sprawdź aktualny stan i spróbuj ponownie.",
            "Someone changed this in the meantime. Check the current state, then try again.")
        "audience changed" -> t("Zmienił się skład odbiorców. Wyślij ponownie.","The audience changed. Send it again.")
        "start" -> t("Teraz nie możesz tego rozpocząć ani zgłosić. Sprawdź aktualny stan.","You can’t start or report this now. Check its current state.")
        "edit" -> t("Nie możesz tego edytować. Zadanie zmienia tylko osoba, która je daje, dopóki jest aktywne.",
            "You can’t edit this. Only the person who gives a quest can change it, while it is active.")
        "closed","quest action","invalid action" -> t("Stan zmienił się wcześniej. Ta czynność nie jest już możliwa.",
            "The state changed first. This action is no longer possible.")
        "occurrence" -> t("Harmonogram zmienił się w międzyczasie albo ten dzień jest zbyt odległy.","The schedule has changed in the meantime, or this day is too far ahead.")
        "undo person" -> t("Wykonanie może cofnąć tylko osoba, która je oznaczyła, albo twórca zadania.",
            "Only the person who marked the quest done or its creator can undo this.")
        "undo time" -> t("Minęły 24 godziny od wykonania. Nie można go już cofnąć.","24 hours have passed since completion. It can no longer be undone.")
        "read only" -> t("Możesz tylko czytać ten czat.","You can only read this chat.")
        "role","audience" -> t("Nie masz już dostępu do wybranej roli.","You no longer have access to the selected role.")
        "membership","not member","not a member" -> t("Nie należysz już do tego Holdu.","You are no longer in this Hold.")
        "member","recipient","target","invalid target","invalid recipient" -> t("Wybrana osoba nie może tego otrzymać. Sprawdź członkostwo i rolę.",
            "The selected person cannot receive this. Check their membership and role.")
        "attachment denied","attachment owner","attachment unavailable" -> t("Załącznik jest niedostępny. Dodaj go ponownie.","The attachment is unavailable. Add it again.")
        "start mode","duration" -> t("Sprawdź czas trwania i początek nagrody lub kary.","Check how long the reward or penalty lasts and when it starts.")
        "period","schedule","timezone","alarm","penalty" -> t("Sprawdź termin, powtarzanie i przypomnienia.","Check the deadline, repetition and reminders.")
        "rank","denied","self role","self order","self assignment","rule","remove","delete","create","giver","scope",
        "protected denial","protected order","protected assignment","invite denied","role denied" ->
            t("Nie masz uprawnień do tej zmiany.","You don’t have permission for this change.")
        "update" -> t("Najpierw zaktualizuj aplikację.","Update the app first.")
        "offline" -> t("Brak połączenia. Spróbuj ponownie.","No connection. Try again.")
        "Session expired" -> t("Sesja wygasła. Spróbuj ponownie.","The session expired. Try again.")
        else -> when {
            code.startsWith("permission") -> t("Nie masz uprawnień do użytej opcji.","You don’t have permission for one of the options used.")
            code.contains("no rows") -> t("Ten element już nie istnieje lub nie masz do niego dostępu.","This item no longer exists, or you can’t access it.")
            else -> t("Nie zapisano. Sprawdź uprawnienia i aktualny stan.","Not saved. Check your permissions and the current state.")
        }
    }
}

internal val Exception.reason get()=if(this is UpdateRequired)"update" else if(this is IOException)"offline" else message.orEmpty()
internal fun problemText(e:Exception,pl:Boolean)=problemText(e.reason,pl)

internal fun commandLabel(kind:String,command:String,pl:Boolean):String {
    fun t(p:String,e:String)=if(pl)p else e
    return when("$kind/$command") {
        "game/new" -> t("Dodanie","Adding")
        "game/edit" -> t("Edycja","Editing")
        "game/take" -> t("Zgłoszenie się do zadania","Volunteering for a quest")
        "game/complete" -> t("Wykonanie zadania","Completing a quest")
        "game/undo" -> t("Cofnięcie wykonania","Undoing a completion")
        "game/start" -> t("Realizacja lub rozpoczęcie","Redeeming or starting")
        "game/contest" -> t("Sprzeciw","Objection")
        "game/request" -> t("Prośba o realizację lub rozpoczęcie","Request to redeem or start")
        "game/cancel" -> t("Anulowanie","Cancelling")
        "game/shorten" -> t("Skrócenie kary","Shortening a penalty")
        "game/finish" -> t("Zakończenie nagrody lub kary","Ending a reward or penalty")
        "game/fail" -> t("Oznaczenie porażki","Marking as failed")
        "game/remove","chat/delete" -> t("Usunięcie","Deleting")
        "chat/react" -> t("Reakcja","Reaction")
        "chat/pin" -> t("Przypięcie","Pinning")
        "hold/settings" -> t("Ustawienia Holdu","Hold settings")
        "hold/leave" -> t("Opuszczenie Holdu","Leaving the Hold")
        "hold/kick","hold/ban","hold/unban" -> t("Zmiana członkostwa","Membership change")
        "hold/cancel" -> t("Cofnięcie zaproszenia","Revoking an invite")
        "hold/approve","hold/reject" -> t("Decyzja o prośbie","Join request decision")
        "hold/rules","hold/editRole","hold/deleteRole" -> t("Zmiana roli","Role change")
        "hold/assign" -> t("Przypisanie roli","Role assignment")
        else -> t("Zmiana","Change")
    }
}

internal fun localTime(s:String,pl:Boolean,zone:ZoneId=ZoneId.systemDefault()):String=if(s.isBlank())"" else
    OffsetDateTime.parse(s).atZoneSameInstant(zone).format(if(pl)DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")
        else DateTimeFormatter.ofPattern("d MMM yyyy HH:mm",Locale.ENGLISH))

// A quest due at any time of a day ends with its last minute, which no label shows.
internal val ANY_TIME:LocalTime=LocalTime.of(23,59)

internal fun dayLabel(date:LocalDate,today:LocalDate,pl:Boolean):String {
    val locale=if(pl)Locale.forLanguageTag("pl") else Locale.ENGLISH
    fun text(pattern:String)=date.format(DateTimeFormatter.ofPattern(pattern,locale))
    val days=today.until(date,java.time.temporal.ChronoUnit.DAYS)
    return when {
        days==-1L -> if(pl)"Wczoraj" else "Yesterday"
        days==0L -> if(pl)"Dzisiaj" else "Today"
        days==1L -> if(pl)"Jutro" else "Tomorrow"
        days in -6..6 -> text("EEE d").replaceFirstChar { it.titlecase(locale) }
        date.year==today.year -> text("d MMM")
        else -> text("d MMM yyyy")
    }
}

// The headings of Today and Tomorrow already name the day, so only the time remains there.
internal fun dueLabel(due:String,today:LocalDate,pl:Boolean,zone:ZoneId=ZoneId.systemDefault(),timeOnly:Boolean=false):String {
    if(due.isBlank()) return ""
    val date=OffsetDateTime.parse(due).atZoneSameInstant(zone)
    val time=if(date.toLocalTime().withSecond(0).withNano(0)==ANY_TIME) "" else date.format(DateTimeFormatter.ofPattern("HH:mm"))
    return listOf(if(timeOnly) "" else dayLabel(date.toLocalDate(),today,pl),time).filter { it.isNotEmpty() }.joinToString(", ")
}

internal fun durationLabel(minutes:Long):String=listOf(minutes/1440 to "d",minutes/60%24 to "h",minutes%60 to "min")
    .filter { it.first>0 }.joinToString(" ") { "${it.first} ${it.second}" }.ifEmpty { "0 min" }
