# QuestHold · v0.8.37

Branch `docs/bloat-audit`, no remote. It contains all work so far; `master` is still 0.1.0. Older notes are in Git, for example `git show v0.8.37:STATUS.md`.

**Current work** — None claimed. Next is the brief below.

## Next: open screens without a loading bar

The user asked on 2026-12-23 that the app remember the last messages, quests, rewards and penalties, because a loading bar appears every time. No code has been written for this yet.

**Why it happens**

- The last server lists are already saved in the encrypted vault as `cached:<hold>:chat`, `game` and `events`. `DeviceRepository.offlineCall` reads them only when the network fails.
- `ChatView` and `EntryView` keep their lists in `remember`, so every tab change starts empty and waits for the server.
- `ChatView` also clears its lists on `ON_PAUSE`, so returning to the app shows the bar again.
- `AccountModel.load()` syncs the device and Holds at startup through `task`. That sets `vm.busy`, which draws the bar under the header.

**Suggested approach**

1. Keep decrypted messages, events and entries per Hold in memory, beside `DeviceRepository.decrypted`. Clear them in the same places: revocation, a lost Hold, and any change of roles, members or Keeper.
2. Make them readable without `Sync.lock`. The lock is held during network calls, so a read behind it would still wait.
3. After a restart, decode the saved lists before the first network call. This needs a read-only path, because `inbox`, `timeline` and `decodeEntries` also send receipts, share keys and register files. Opening a saved message again is safe: `SignalSessions.receive` stores the key.
4. Start each screen from that copy and refresh in the background. Show a bar only when nothing is saved. Do the same for the header bar at startup.

**Take care**

- `loading` and `loaded` also control read receipts, jumping to a message, the “unavailable” errors, the empty-list text and saving the scroll position. Those must keep waiting for the server where a stale list would give a wrong answer.
- After a pause, messages of roles the Keeper opened with three taps must be hidden again, and edited text must be gone.
- `AccountModel.fetch` drops a local change only after a list from the server. Do not send saved lists through it.

**Done when** all four tabs show their last content at once after a tab change, a return to the app, a restart and offline, and lost access still removes it. `slowly {}` in `ScreenTest` holds the connection for such tests.

After that, take the device checks and the rest of the [backlog](BACKLOG.md).

## State

- **Specification** — Apart from the task above, no missing requirement is known. Phone verification waits until before Google Play. [Open questions](AMBIGUITIES.md) keep their current behavior.
- **Tests** — v0.8.37 passes 134 JVM tests including integration, the English quick screens and the build. The Polish tour passed just before the last small chat change. All ten SQL suites passed on v0.8.33, which has the latest migration.
- **Cloud** — Every migration is deployed, the last being `202612230004_lost_keys.sql`. Each deployment needs the user’s approval.
- **Devices** — v0.8.37 is on the user’s Galaxy S21 (Android 15) and one Android 13 emulator, both signed in to the real cloud Hold “QuestHold Cloud Test”. Do not send messages or change data there without need. The user asked for these installs. The rule in [AGENTS](AGENTS.md) still applies to new ones.

## Worth knowing

- Quest, reward, penalty and chat actions show at once through [LocalChange](app/src/main/java/app/questhold/LocalChange.kt), which mirrors the server rules. Change both together. Closing the app right after a tap can lose the action. Hold administration and the profile still wait for the server.
- Parse server times with `instant()` from `Json.kt`. `Instant.parse` crashes on Android 13 and earlier.
- Older APKs must keep working. Keep `LegacyFiles`, one-time `Transfer` packets and superseded SQL functions. Migrations only add.
- Any saved change rewrites the whole vault. Unchanged polls must save nothing, which `RepositoryJourneyTest` checks. Offline chat keeps the newest 60 messages.
- Voice messages are files with `voice`, `ms` and `levels` inside the encrypted message. Versions before 0.8.36 show them as attachments.
- Screen tests have no keyboard, system bars, real media or push. A text field in a dialog settles only at 320 dp. `Review.ps1` and `TestLaunch.ps1` are manual tools.
