# QuestHold · before the next feature

Make the cuts below, then complete the five numbered changes in order, one reviewable change at a time. Start each with a regression test. Keep the existing Android module, encrypted storage format, Signal integration and server-side authorization. Use additive migrations for API changes. Older APKs must keep working.

Reviewed v0.8.25. Findings are based on source, local tests and the probe described below. Timing and device-specific failures have not been reproduced on Android. Kotlin paths below start in [app/questhold](app/src/main/java/app/questhold/).

## First: cut redundant work

Small, independent cuts that shrink the code steps 3–5 touch. The first three are done. Before those fixes, a temporary probe counted `StateStore.save` calls in the compiled v0.8.25 classes against an in-memory relay, with 30 messages and one quest. Each figure covers five unchanged calls after two warm-up calls. Each save re-encrypts and rewrites the whole vault, about 130 KB of JSON here.

| Unchanged call | Saves |
|---|---|
| `inbox(60)`, the open chat's poll | 5 of 5 |
| Raw chat list with the same 60-row limit, as a control | 0 of 5 |
| Raw 25-row list, then raw 60-row list | 10 in 5 pairs |
| `DeviceRepository.sync()`, the 30-second device check | 5 of 5 |
| Hold, quest and event lists | 0 of 5 each |

- [x] **Stop chat polls rewriting the vault.** `Channel.inbox` annotated the rows that `offlineCall` had cached by reference, so an unchanged response never matched. It now annotates copies.
- [x] **Keep the full offline chat.** Background sync cached 25 rows over the chat’s 60, so offline chat showed 25 of 30 messages. Both now use `CHAT_WINDOW`. Background sync therefore downloads up to 60 rows per Hold until step 4 reduces polling.
- [x] **Stop device checks rewriting the vault.** `DeviceRepository.sync` now saves only when the owner or a device field other than the last-seen time changes. Pairing and revocation still always save.
- [ ] **Delete `RoleKeys`** (`Transfer.kt:96–117`), a prototype used only by `TransferTest.historyAndRotation`. `ChatCrypto.senderKey` does this job in production. Keep that test's check that a transfer envelope cannot be received twice.
- [ ] **Delete the `visible` parameter of `Channel.inbox`** and its read-marking branch (`Channel.kt:77–78`). Both app callers pass `emptySet()`. The two test calls that pass IDs never reach the branch. `acknowledgeReads` marks messages as read.
- [ ] **Build receipts in one place.** `Channel.kt:90–97`, `ChatReceipts.kt:30–39`, `HistorySearch.kt:83–86` and `Reminders.kt:106–112` assemble the same `states` and `versions` request. Extend `acknowledgeReads` to accept the state. Do this after removing `visible`.
- [ ] **Tidy up.** Use `localTime` for the device date in `MainActivity.kt:565–566`. Remove unused imports: `CircleShape` in `EntryView`, `BackHandler` in `Holds`, `Color` and `Mutex` in `MainActivity`.
- **Done when** the existing receipt and transfer tests pass after the remaining cuts. `RepositoryJourneyTest` covers the three finished fixes: unchanged polls and device checks save nothing, new messages and newly linked devices are saved, and offline chat keeps all 30 messages after a background read.

Keep `LegacyFiles`, the one-time `Transfer` packets and superseded SQL functions, which support older APKs or applied migrations. `Review.ps1` and `TestLaunch.ps1` have no callers but are manual tools. The one-line `t()` helpers are not worth sharing. APK size stays in the backlog's release review.

## 1. Preserve offline edits through rejection

`DeviceRepository.kt:261–295` returns a queued result on I/O failure. `Entries.kt:94–113` drops it and `MainActivity.kt:104–116` closes the draft. On replay, `Outbox.kt:18–22` preserves failed chat sends and edits. Failed quest edits leave only a count.

- [ ] Extend [RepositoryJourneyTest](app/src/test/java/app/questhold/RepositoryJourneyTest.kt) with an offline edit, restart, competing revision and reconnect. Return committed, queued or rejected outcomes with a stable job ID. Retain recoverable edits in protected storage. Distinguish temporary transport failures, conflicts and lost access.
- **Pass when** retrying after a lost response reuses the job ID without duplicate effects, a stale edit can be reviewed against the current revision, and revoked users cannot reopen it. A revised submission gets a new ID.

## 2. Bind actions to the intended Hold and audience

`AccountModel.hold` reads the active Hold inside a deferred task after taking the shared lock. Some callers omit the Hold ID, including leave and delete in `Holds.kt:98`. In `ChatView.kt:105–154`, the typing loop captures the target and validity but an audience change at line 426 does not restart it.

- [ ] Capture immutable command arguments at confirmation. Discard obsolete navigation results. Use the latest validated audience for each typing update, including replies and edits.
- **Pass when** switching from A to B while a command waits cannot redirect it or navigate away from B. Switching roles or losing permission never sends typing to a previous or wider audience.

## 3. Give sync one owner

`MainActivity.kt:142–180` and `Reminders.kt:54–95` both list Holds and restore files. The same mutex guards interactive work and the entire background Hold loop. A failed list or timeline request can skip later Holds. Background sync also decrypts every visible entry on each run because `Reminders.kt:71–74` discards the previous entries. With 60 quests on a desktop JVM and the local relay, a refresh took 66–81 ms this way and about 25 ms when they were reused.

- [ ] Extract a sync coordinator from reminders. Merge overlapping triggers, isolate failures per Hold and yield between batches. Keep session, outbox and vault mutations serialized. Recheck access before applying delayed responses. Reuse decrypted entries between runs, dropping them on role loss or revocation.
- **Pass when** concurrent refresh and push share one in-flight refresh per Hold, a failing Hold cannot block the next, and a user action can run between batches. Verify with a delayed fake transport and call counts.

## 4. Bound history and cache growth

Cloud chat polls every six seconds. [qh_events](supabase/migrations/202612140012_timeline.sql) includes live entries and all visible revisions. `Vault.save` rewrites the full snapshot, so any real change still costs a full write after the cuts above. `Media.kt:46–102` stores encrypted blobs without an eviction path.

- [ ] Measure response bytes, vault writes and cache size with 100 and 1,000 revisions. Page historical events with a stable cursor. Keep live reminders complete and apply historical and current visibility checks on every page. Index blobs by account, Hold and parent. Cap the replaceable cache. Evict inaccessible copies and protect eligible sender recovery copies.
- **Pass when** unchanged polls stop retransmitting the archive, every event appears exactly once across pages, and role loss removes inaccessible files after reconciliation. Test edits, deletions and shared references.

## 5. Separate screen state from transport

`EntryView`, `ChatView`, `Holds` and `MainActivity` contain 2,478 of 5,675 production Kotlin lines. Start with `EntryView.kt:185–241`, where Compose validates business rules and builds JSON.

- [ ] Extract pure entry validation and command mapping. Give chat and Hold administration their own state and action handlers. Apply the same pattern to the entry editor. Keep navigation in the app shell. Move shared JSON helpers out of `Holds.kt` and replace its private `str` and `hasRole` with `value` and `strings`. On Android, `str` turns a JSON null into the text "null". Share the identical confirmation dialog in `Holds` and `EntryView`. Use typed inputs and outcomes at these boundaries.
- **Pass when** entry validation, targeting and retry decisions run in JVM tests without Compose. Screens render state and emit actions. Existing bilingual labels and permission checks remain intact.

## Resume feature work

Run `.\q integration`, `.\q sql all`, `.\q build` and `.\q check` sequentially. Include the new regressions. Use all migrations for new SQL coverage. The standalone [sync](tests/sync.mjs) and [blobs](tests/blobs.mjs) fixtures use older subsets. Record results and outstanding device checks in [STATUS](STATUS.md), then return to the [backlog](BACKLOG.md). Defer broader storage, framework and module changes until measurements justify them.
