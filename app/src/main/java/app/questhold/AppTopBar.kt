package app.questhold

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject

@Composable
internal fun AppTopBar(
    vm: AccountModel,
    profile: Snapshot?,
    chosen: JSONObject?,
    pl: Boolean,
    ready: Boolean,
    root: Boolean,
    showBack: Boolean,
    covered: Modifier,
    search: Boolean,
    toggleSearch: () -> Unit,
    closePanel: () -> Unit,
) {
    fun t(p: String, e: String) = if (pl) p else e
    val typing = if (vm.detail == "board") Modifier.endsTyping() else Modifier
    Row(
        typing.fillMaxWidth().padding(horizontal = 6.dp).heightIn(min = 50.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f)) {
            Row(Modifier.fillMaxWidth().then(covered), verticalAlignment = Alignment.CenterVertically) {
                if (root && chosen != null) {
                    HouseSwitcher(vm, chosen, pl, Modifier.weight(1f))
                    HostSwitch(vm, chosen, pl)
                    if (vm.detail.isNotBlank()) {
                        RoundIcon(
                            if (search) "close" else "search",
                            if (search) t("Zamknij wyszukiwanie", "Close search") else t("Szukaj", "Search"),
                            if (search) 17 else 19,
                            click = toggleSearch,
                        )
                    }
                } else {
                    if (showBack) {
                        RoundIcon("left", t("Wstecz", "Back"), click = vm::back)
                    } else {
                        Image(painterResource(R.drawable.mark), null, Modifier.padding(horizontal = 7.dp).size(30.dp))
                    }
                    if (ready && vm.online && chosen != null) {
                        Spacer(Modifier.width(4.dp))
                        HoldIcon(chosen.value("icon"), 30)
                        Spacer(Modifier.width(8.dp))
                    }
                    val title = if (ready && chosen != null) chosen.optString("title") else "Ganek"
                    Text(
                        title, Modifier.weight(1f), fontWeight = FontWeight.Bold,
                        fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    if (ready && vm.online) HostSwitch(vm, chosen, pl)
                }
                if (profile != null && !ready) {
                    Action(if (pl) "English" else "Polski", enabled = !vm.busy, weight = Weight.TONE) {
                        vm.prefs(if (pl) "en" else "pl")
                    }
                } else if (profile != null && vm.online && !root) {
                    RoundIcon("refresh", t("Odśwież", "Refresh"), 18, !vm.busy) { vm.hold("list") }
                }
            }
            if (vm.panel) Box(Modifier.matchParentSize().tapOutside(closePanel))
        }
        if (profile != null && ready) ProfileButton(vm, profile, pl, closePanel)
    }
}

@Composable
private fun HouseSwitcher(vm: AccountModel, chosen: JSONObject, pl: Boolean, modifier: Modifier) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        Row(
            Modifier.heightIn(min = 50.dp).clip(rowShape).clickable { open = true }.padding(start = 8.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            HoldIcon(chosen.value("icon"))
            Text(
                chosen.value("title"), Modifier.weight(1f, false), maxLines = 1,
                overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold,
            )
            Glyph("down", 16)
        }
        HoldMenu(open, { open = false }) {
            vm.groups.rows("holds").forEach { group ->
                val id = group.value("id")
                DropdownMenuItem(
                    text = { Text(group.value("title"), maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    leadingIcon = { HoldIcon(group.value("icon"), 28) },
                    trailingIcon = { if (id == vm.active) ChosenMark() },
                    onClick = {
                        open = false
                        vm.active = id
                        vm.notice = ""
                        vm.error = false
                    },
                )
            }
            HorizontalDivider()
            DropdownMenuItem(text = { Text(if (pl) "Wszystkie Domy" else "All Houses") }, onClick = {
                open = false
                vm.back()
            })
            DropdownMenuItem(text = { Text(if (pl) "Odśwież" else "Refresh") }, onClick = {
                open = false
                vm.hold("list")
            })
        }
    }
}

@Composable
private fun HostSwitch(vm: AccountModel, chosen: JSONObject?, pl: Boolean) {
    val person = vm.groups.value("me")
    if (chosen?.keptBy(person) != true) return
    val on = chosen.hosting(person)
    val colors = MaterialTheme.colorScheme
    Box(Modifier.guide(Tip.HOST)) {
        RoundIcon(
            "shield", if (pl) "Tryb Gospodarza" else "Host mode",
            fill = if (on) colors.primary else colors.surfaceContainerHighest,
            ink = if (on) colors.onPrimary else colors.onSurface,
            on = on, click = vm::switchHost,
        )
    }
}

@Composable
private fun ProfileButton(vm: AccountModel, profile: Snapshot, pl: Boolean, closePanel: () -> Unit) {
    val focus = LocalFocusManager.current
    val press = remember { MutableInteractionSource() }
    val label = when {
        vm.panel -> if (pl) "Zamknij" else "Close"
        else -> if (pl) "Profil" else "Profile"
    }
    Box(
        Modifier.size(48.dp).clickable(press, null, role = Role.Button) {
            if (vm.panel) closePanel()
            else {
                focus.clearFocus()
                vm.openPanel()
            }
        }.semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        // Only the picture shows the press. A round button would cut its corners.
        val colors = MaterialTheme.colorScheme
        Box(Modifier.size(36.dp).clip(if (vm.panel) CircleShape else personShape(36)).indication(press, ripple())) {
            if (vm.panel) Disc(36, colors.primaryContainer) { Glyph("close", 17, colors.quiet, true) }
            else Avatar(profile.name, profile.avatar, 36, personColor(vm.groups.value("me")))
        }
    }
}
