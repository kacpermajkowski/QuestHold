package app.questhold

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import java.util.Locale

@Composable
fun QuestHold(vm: AccountModel) {
    val profile = vm.state
    val pl = profile?.lang.orEmpty().ifEmpty { Locale.getDefault().language } == "pl"
    val scan = rememberLauncherForActivityResult(ScanCode(pl)) { it?.let(vm::scan) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { it?.let(vm::avatar) }
    var asking by remember { mutableStateOf<Confirmation?>(null) }
    fun leavePanel(leave: () -> Unit) {
        if (vm.unsaved) {
            asking = Confirmation(
                if (pl) "Odrzucić zmiany?" else "Discard changes?",
                yes = if (pl) "Odrzuć" else "Discard",
                danger = true,
                action = leave,
            )
        } else {
            leave()
        }
    }

    val intro = vm.introCard
    LaunchedEffect(vm.active, vm.detail, vm.panel, intro != null) {
        Diagnostics.note(if (intro != null) Trace.INTRO else screenTrace(vm.active, vm.detail, vm.panel))
    }
    val invitation = vm.qr
    BackHandler(enabled = invitation != null && !vm.busy) { vm.cancelLink() }
    // Outside a House, use the first House so the person's own color stays consistent.
    val people = remember(vm.groups, vm.active) {
        val houses = vm.groups.rows("holds")
        val house = houses.find { it.value("id") == vm.active } ?: houses.firstOrNull()
        peopleColors(house?.let { EntryAudience(it).people.keys }.orEmpty())
    }

    CompositionLocalProvider(LocalFaces provides vm.faces, LocalPeople provides people, LocalGuides provides vm.guides) {
        MaterialTheme(colorScheme = holdColors, shapes = holdShapes, typography = holdType) {
            Surface(color = holdColors.background, modifier = Modifier.fillMaxSize().guideTouch(vm.guides)) {
                val scroll = rememberScrollState()
                val ready = profile != null && profile.name.isNotBlank() && invitation == null && intro == null
                val pauseGuides = !ready || vm.outdated || vm.entryTarget != null ||
                    vm.feedback.page != null || vm.confirm != null || asking != null
                GuideHost(vm.guides, pl, pauseGuides, vm.busy && !vm.quiet) { (it == GuidePlace.PROFILE) == vm.panel }

                val showBack = ready && vm.online && (vm.active.isNotEmpty() || vm.detail.isNotEmpty())
                BackHandler(enabled = showBack) { vm.back() }
                LaunchedEffect(vm.active, vm.detail, profile?.name) { scroll.scrollTo(0) }

                val introducing = profile != null && intro != null
                if (profile != null && intro != null) Box(Modifier.safeDrawingPadding().imePadding()) {
                    IntroCards(vm, profile, pl, intro) { picker.launch("image/*") }
                }
                // The introduction opens as soon as the saved profile becomes available.
                val showApp = !introducing && (profile != null || vm.error || vm.intro.step == IntroStep.DONE && vm.notified)
                AppScreens(
                    vm, profile, invitation, pl, ready, showBack, showApp, scroll,
                    pickPhoto = { picker.launch("image/*") },
                    scanDevice = { scan.launch(ScanKind.DEVICE) },
                    leavePanel = ::leavePanel,
                )
            }
            AppDialogs(vm, pl, showUpdate = profile != null && intro == null)
            ConfirmDialog(asking, pl) { asking = null }
        }
    }
}

@Composable
private fun AppScreens(
    vm: AccountModel,
    profile: Snapshot?,
    invitation: Invitation?,
    pl: Boolean,
    ready: Boolean,
    showBack: Boolean,
    visible: Boolean,
    scroll: ScrollState,
    pickPhoto: () -> Unit,
    scanDevice: () -> Unit,
    leavePanel: (() -> Unit) -> Unit,
) {
    // The top bar and overlays use the same search and edit state as the active screen.
    val chosen = vm.houses.find { it.value("id") == vm.active }
    val root = ready && chosen != null && vm.detail in sections
    var search by remember(vm.active, vm.detail) { mutableStateOf(false) }
    var editingEntry by remember(vm.active, vm.detail) { mutableStateOf(false) }
    val emojis = remember(vm.active, vm.detail) { EmojiPanelState() }
    val states = rememberSaveableStateHolder()
    if (!visible) return

    // Under the open panel nothing can be tapped or read aloud.
    val covered = if (vm.panel) Modifier.clearAndSetSemantics {} else Modifier

    Column(Modifier.safeDrawingPadding().imePadding()) {
        if (vm.revoked) {
            Text(
                if (pl) "To urządzenie zostało odłączone. Aby połączyć je ponownie, wyczyść dane aplikacji i zeskanuj nowy kod QR."
                else "This device has been unlinked. Clear app data and scan a new QR code to link again.",
                Modifier.padding(22.dp),
            )
            return@Column
        }
        if (!editingEntry) {
            AppTopBar(
                vm, profile, chosen, pl, ready, root, showBack, covered, search,
                toggleSearch = { search = !search },
                closePanel = { leavePanel { vm.closePanel() } },
            )
        }
        ConnectionStatus(vm, pl)

        Box(Modifier.weight(1f).fillMaxWidth()) {
            Column(Modifier.fillMaxSize().then(covered)) {
                Column(Modifier.weight(1f)) {
                    ChangeStatus(vm, pl, showUnsaved = ready && !editingEntry)
                    when {
                        ready && vm.detail == "board" -> {
                            if (chosen != null) states.SaveableStateProvider(vm.active + vm.detail) {
                                EntryView(vm, chosen, pl, search, { search = false }) { editingEntry = it }
                            }
                        }
                        ready && vm.detail == "chat" -> {
                            if (chosen != null) key(vm.active) {
                                ChatView(vm, chosen, pl, emojis, search) { search = false }
                            }
                        }
                        ready && vm.online && vm.detail in setOf("invites", "invite") -> {
                            if (chosen != null) Invites(vm, chosen, pl)
                        }
                        else -> HouseContent(vm, profile, invitation, pl, ready, scroll)
                    }
                }
                if (root && !editingEntry && !emojis.open) {
                    HoldTabs(vm, pl, Modifier.underKeyboard(if (vm.detail == "board") 6.dp else 0.dp))
                }
            }
            if (profile != null && ready) {
                ProfilePanel(vm, profile, pl, editingEntry, pickPhoto, scanDevice, leavePanel)
                if (FEEDBACK) FeedbackLayer(vm, profile, pl, root)
            }
        }
    }
}

@Composable
private fun HouseContent(
    vm: AccountModel,
    profile: Snapshot?,
    invitation: Invitation?,
    pl: Boolean,
    ready: Boolean,
    scroll: ScrollState,
) {
    fun t(p: String, e: String) = if (pl) p else e
    val colors = MaterialTheme.colorScheme
    val canRefresh = ready && vm.online && !vm.finishingLink &&
        (vm.detail in setOf("", "members", "roles", "notices") || vm.detail.startsWith("role:"))
    PullToRefresh(pl, vm::reload, enabled = canRefresh) {
        Column(
            Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (vm.error && !vm.panel && !vm.finishingLink && invitation == null) {
                val problem = if (profile == null) {
                    t("Nie udało się otworzyć profilu. Jeśli trwało parowanie, sprawdź połączenie.",
                        "Cannot open profile. If linking was in progress, check your connection.")
                } else {
                    problemText(vm.notice, pl)
                }
                Text(problem, color = colors.error)
                if (profile == null) Action(t("Spróbuj ponownie", "Retry"), click = vm::load)
            }
            if (!vm.panel) when (vm.notice) {
                "queued" -> Detail(t("Zapisano na tym urządzeniu. Zmiana zostanie wysłana po odzyskaniu sieci.",
                    "Saved on this device. The change will be sent when you’re back online."), color = LocalContentColor.current)
                "update" -> Detail(t("Nie zapisano. Najpierw zaktualizuj aplikację.",
                    "Not saved. Update the app first."), color = colors.error)
                "offline" -> Detail(t("Nie zapisano. Ta zmiana wymaga połączenia.",
                    "Not saved. This change needs a connection."), color = colors.error)
            }
            if (profile == null) return@Column
            when {
                vm.finishingLink || invitation != null -> DeviceLinkContent(vm, invitation, pl)
                vm.online -> Holds(vm, pl)
                else -> ServerNote(vm, pl)
            }
        }
    }
}

@Composable
private fun ConnectionStatus(vm: AccountModel, pl: Boolean) {
    fun t(p: String, e: String) = if (pl) p else e
    val colors = MaterialTheme.colorScheme
    if (vm.busy && !vm.quiet) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
    else Spacer(Modifier.height(2.dp))

    if (vm.outdated) {
        Banner(colors.primaryContainer, Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
            Column {
                Detail(t("Zaktualizuj Ganek", "Update Ganek"), color = colors.onPrimaryContainer, strong = true)
                Note(t("Ta wersja jest za stara, więc wysyłanie i odświeżanie wstrzymano. Możesz przeglądać zapisane dane.",
                    "This version is too old, so sending and refreshing are paused. You can still browse saved content."),
                    color = colors.onPrimaryContainer)
            }
        }
    }

    val connection = listOfNotNull(
        if (vm.offline && !vm.outdated) t("Offline · ostatnie zapisane dane", "Offline · cached data") else null,
        if (vm.pendingCount > 0) t("Oczekujące zmiany: ", "Pending changes: ") + vm.pendingCount else null,
    )
    if (connection.isNotEmpty()) Note(
        connection.joinToString(" · "),
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
            .background(colors.surfaceContainer, fieldShape).padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
private fun ChangeStatus(vm: AccountModel, pl: Boolean, showUnsaved: Boolean) {
    fun t(p: String, e: String) = if (pl) p else e
    val colors = MaterialTheme.colorScheme
    if (vm.rejected > 0) RejectedChanges(vm, pl)
    vm.refusal?.let { item ->
        Banner(colors.errorContainer, Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            { vm.refusal = null }, t("Zamknij", "Close")) {
            Column(Modifier.weight(1f)) {
                val change = listOf(commandLabel(item.kind, item.command, pl), item.title)
                    .filter { it.isNotBlank() }.joinToString(" · ")
                Detail(t("Cofnięto", "Undone") + " · " + change, color = colors.onErrorContainer, strong = true)
                Note(problemText(item.reason, pl), color = colors.onErrorContainer)
            }
            Glyph("close", 18, colors.onErrorContainer)
        }
    }
    val elsewhere = vm.savedEdits.filter { it.failed && (it.hold != vm.active || vm.detail != "board") }
    if (showUnsaved && elsewhere.isNotEmpty()) Action(
        t("Niezapisane zmiany do sprawdzenia: ", "Unsaved edits to review: ") + elsewhere.size,
        weight = Weight.TONE, danger = true, modifier = Modifier.padding(horizontal = 12.dp),
    ) { vm.openBoard(elsewhere.first().hold) }
}

@Composable
private fun AppDialogs(vm: AccountModel, pl: Boolean, showUpdate: Boolean) {
    fun t(p: String, e: String) = if (pl) p else e
    var prompted by rememberSaveable { mutableStateOf(false) }
    if (vm.outdated && !prompted && showUpdate) AlertDialog(
        onDismissRequest = { prompted = true },
        title = { Text(t("Zaktualizuj Ganek", "Update Ganek")) },
        text = { Text(t(
            "Serwer wymaga nowszej wersji aplikacji. Do czasu aktualizacji możesz przeglądać zapisane dane, ale nic nie zostanie wysłane ani odświeżone.",
            "The server needs a newer version of the app. Until you update, you can browse saved content, but nothing is sent or refreshed.",
        )) },
        confirmButton = { MainAnswer("OK") { prompted = true } },
    )
    vm.confirm?.let { data ->
        AlertDialog(
            onDismissRequest = { vm.confirm = null },
            title = { Text(data.label) },
            text = { Text(t("Potwierdź tylko wtedy, gdy oba urządzenia pokazują ten sam kod.",
                "Confirm only if both devices show the same code.") + "\n\n" + data.code) },
            confirmButton = { MainAnswer(t("Połącz", "Link"), !vm.busy) { vm.approve(data) } },
            dismissButton = { OtherAnswer(t("Anuluj", "Cancel")) { vm.confirm = null } },
        )
    }
}
