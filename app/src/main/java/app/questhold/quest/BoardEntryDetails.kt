package app.questhold

import androidx.compose.runtime.Composable
import org.json.JSONObject

@Composable
internal fun BoardEntryDetails(
    scene: BoardScene,
    e: Entry,
    outdated: Boolean,
    editing: Boolean,
    busy: () -> Boolean,
    can: (String) -> Boolean,
    close: () -> Unit,
    confirm: (Confirmation) -> Unit,
    edit: () -> Unit,
    move: () -> Unit,
    change: (String, JSONObject) -> Unit,
    undo: () -> Unit,
    volunteer: () -> Unit,
) {
    val pl = scene.pl
    val me = scene.me
    fun t(p: String, e: String) = scene.t(p, e)
    fun act(operation: String, args: JSONObject = JSONObject()) = change(operation, args)
    fun ask(op:String,title:String){confirm(Confirmation("$title · "+e.title+"?",e.effect(op,pl)) { close();act(op) })}
    fun run(block:()->Unit)={ close();block() }
    val idle=scene.idle(e)
    val own=scene.edits(e)
    val readable=e.clear!=null
    val actions=buildList {
        fun change() {
            add(CardAction(if(editing)t("Zapisywanie…","Saving…") else t("Edytuj","Edit"),!editing && !outdated,side=true,run=run(edit)))
            add(CardAction(t("Przenieś","Move"),!editing && !busy() && !outdated,side=true,run=run(move)))
        }
        if(e.upcoming.isNotEmpty()) {
            if(own && readable)change()
            if(scene.completes(e))add(CardAction(t("Wykonaj","Mark done"),idle,main=true,run=run { act("complete") }))
            if(own && scene.completes(e))add(CardAction(t("Pomiń ten dzień","Skip this day"),idle) {
                confirm(Confirmation(t("Pomiń ten dzień","Skip this day")+" · "+e.title+"?",
                    t("Zadanie nie pojawi się tego dnia. Pozostałe dni zostają.","The quest will not appear on this day. The other days stay.")) { close();act("cancel") })
            })
        } else if(!e.closed) {
            if(own && readable)change()
            // Until this person volunteers, that is the main button of a quest for anyone.
            val main=!scene.volunteers(e) || me in e.volunteers(me)
            if(scene.completes(e))add(CardAction(t("Wykonaj","Mark done"),idle,main=main,side=!main,run=run { act("complete") }))
            if(own)add(CardAction(t("Anuluj zadanie","Cancel quest"),idle){ask("cancel",t("Anuluj zadanie","Cancel quest"))})
            if(can(if(e.row.value("creator")==me)"failOwn" else "failAll"))add(CardAction(t("Porażka","Fail"),idle){ask("fail",t("Porażka","Fail"))})
        }
        if(scene.undoable(e))add(CardAction(t("Cofnij","Undo"),main=true,run=run(undo)))
        if(can(if(e.row.value("creator")==me)"deleteOwn" else "deleteAll"))add(CardAction(t("Usuń","Delete"),idle,danger=true) {
            if(!e.repeats)ask("remove",t("Usuń","Delete"))
            else confirm(Confirmation(t("Usuń","Delete")+" · "+e.title+"?",t("To zadanie się powtarza. Zniknie wszystkim, a zdarzenia na czacie pozostaną.","This quest repeats. It disappears for everyone, and chat events remain."),
                choices=Span.values().map { span -> Choice(span.label(pl),span.effect(e,pl)) { close();act("remove",JSONObject().put("scope",span.key)) } }) {})
        })
    }
    EntrySheet(scene,e,actions,close,if(scene.volunteers(e))volunteer else null)
}
