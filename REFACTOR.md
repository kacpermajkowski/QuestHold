# QuestHold · before the next feature

All steps are done. None of the screens has been checked on a device. Keep the existing Android module, encrypted storage format, Signal integration and server-side authorization. Use additive migrations for API changes. Older APKs must keep working.

Reviewed v0.8.25. Findings are based on source, local tests and the probe described below. Timing and device-specific failures have not been reproduced on Android. Kotlin files are in [app/questhold](app/src/main/java/app/questhold/).

## Done: redundant work

Before the first three fixes, a temporary probe counted `StateStore.save` calls in the compiled v0.8.25 classes against an in-memory relay, with 30 messages and one quest. Each figure covers five unchanged calls after two warm-up calls. Each save re-encrypts and rewrites the whole vault, about 130 KB of JSON here.

| Unchanged call | Saves |
|---|---|
| `inbox(60)`, the open chat's poll | 5 of 5 |
| Raw chat list with the same 60-row limit, as a control | 0 of 5 |
| Raw 25-row list, then raw 60-row list | 10 in 5 pairs |
| `DeviceRepository.sync()`, the 30-second device check | 5 of 5 |
| Hold, quest and event lists | 0 of 5 each |

- [x] **Stop chat polls rewriting the vault.** `Channel.inbox` annotated the rows that `offlineCall` had cached by reference, so an unchanged response never matched. It now annotates copies.
- [x] **Keep the full offline chat.** Background sync cached 25 rows over the chat’s 60, so offline chat showed 25 of 30 messages. Both now use `CHAT_WINDOW`.
- [x] **Stop device checks rewriting the vault.** `DeviceRepository.sync` now saves only when the owner or a device field other than the last-seen time changes. Pairing and revocation still always save.
- [x] **Delete `RoleKeys`**, a prototype used only by a test. `ChatCrypto.senderKey` does this job in production. `TransferTest.envelopeCannotBeReceivedTwice` keeps the replay check.
- [x] **Delete the `visible` parameter of `Channel.inbox`** and its unused read-marking branch.
- [x] **Build receipts in one place.** `sendReceipts` in `ChatReceipts.kt` replaces `acknowledgeReads` and three copies of the same request.
- [x] **Tidy up.** The device list uses `localTime`. Unused imports are gone.

`RepositoryJourneyTest` checks that unchanged polls and device checks save nothing, new messages and newly linked devices are saved, and offline chat keeps all 30 messages after a background read.

Keep `LegacyFiles`, the one-time `Transfer` packets and superseded SQL functions, which support older APKs or applied migrations. `Review.ps1` and `TestLaunch.ps1` have no callers but are manual tools. The one-line `t()` helpers are not worth sharing. APK size stays in the backlog's release review.

## 1. Preserve offline edits through rejection

A rejected offline quest edit used to leave only a count. An expired session also rejected everything in the queue.

- [x] **Keep the content.** `Outbox` stores a copy of each queued quest, reward or penalty in the vault, apart from the encrypted command. A rejection keeps the copy with its job ID and reason. `storeEntry` returns the job ID and whether it was queued. A rejection while online still throws and leaves the form open.
- [x] **Separate the causes.** Connection problems, HTTP 408 and expired sessions leave the queue intact. Conflicts and other rejections stay available for review. Losing the Hold, or the right to edit the quest, removes the copy at the next sync and leaves only a count.
- [x] **Review and resubmit.** The editor reopens the saved version and lists each value it would replace in the latest one. Saving uses the latest revision and a new job ID. Edit is disabled while an earlier change to the same quest is waiting.

Five `RepositoryJourneyTest` cases cover restart, competing revisions, a lost response, an expired session, resubmission online and offline, and lost quest or Hold access. The review screen has not been checked on a device.

## 2. Bind actions to the intended Hold and audience

- [x] `HoldCommand` fixes the Hold and arguments at confirmation. Its result changes the screen only while the person is still where the command began. Each typing update uses the latest valid audience, including replies and edits.

## 3. Give sync one owner

- [x] `SyncCoordinator` runs all background work. Overlapping triggers share one refresh per Hold, a failing Hold does not stop the next, and the lock is free between Holds. Access is rechecked before each step. Decrypted entries are reused until access changes. Tests use a delayed fake transport and call counts.

## 4. Bound history and cache growth

- [x] **Unchanged lists.** [The polling migration](supabase/migrations/202612230001_polling.sql) adds a tag to Hold, chat, quest and event lists. An unchanged list returns only its tag and saves nothing. Requests without a tag behave as before for older APKs.
- [x] **Event pages.** Retired revisions arrive in pages with a stable cursor. The first page always carries the complete live list. Every page checks historical and current access. A role, member or device change refreshes all loaded pages. Chat loads the pages next to the visible messages.
- [x] **Files.** `BlobCache` keeps encrypted copies per Hold. The server reports which ones are still visible or may be requested from this sender. Others are deleted after an access change and hourly. Replaceable copies are capped at 200 MB.

| Event response | 100 revisions | 1,000 revisions |
|---|---|---|
| Before, every poll | 215 KB | 2.1 MB |
| First page | 67 KB | 67 KB |
| Unchanged poll | 126 bytes | 126 bytes |

A real change still rewrites the whole vault. Offline chat keeps the newest 60 messages.

## 5. Separate screen state from transport

- [x] `EntryForm.kt` validates forms and builds commands. `ChatComposer.kt` decides audience, reply, edit and typing. `HoldAccess.kt` decides which administration controls to offer. All run in JVM tests without Compose.
- [x] JSON helpers live in `Json.kt`. `Holds` and `EntryView` share `ConfirmDialog`.

Loading and polling still live in the screens.

## Resume feature work

Use all migrations for new SQL coverage. The [sync](tests/sync.mjs) and [blobs](tests/blobs.mjs) fixtures use older subsets. Results and outstanding device checks are in [STATUS](STATUS.md), further work in the [backlog](BACKLOG.md). Defer broader storage, framework and module changes until measurements justify them.
