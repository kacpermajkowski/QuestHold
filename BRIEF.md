# QuestHold brief

Everything a new agent needs before opening code. Find the row for your task, open only those files, and trust this map instead of exploring. The rules are in [AGENTS](AGENTS.md), the current state in [STATUS](STATUS.md).

## What it is

An Android app for shared quests, rewards, penalties and chat in groups called Holds. Kotlin, Compose, one Gradle module, one activity, Android 9+ (`minSdk` 28). The backend is Supabase (Postgres functions, anonymous sign-in, private storage, two Edge Functions) with Firebase push. Content is end-to-end encrypted, so the server sees only metadata. The interface is Polish and English.

| Word | Meaning |
|---|---|
| Hold | A group. Its owner is the **Keeper**, who has every permission. |
| Entry | A quest, reward or penalty. All three share one table and class. The board shows all entries. Outcomes groups your active rewards and penalties. |
| Giver, recipient | Who set the entry, and who does or receives it |
| Person, device | A person (`owner`) has one or more linked devices. Each device signs in separately. |
| Default | The system role everyone has. Custom roles are above it, and the first explicit Yes or No wins. |
| Audience | Who can see an entry or message: the Hold, one role, or only the people involved |

## Where things are

App code is flat in `app/src/main/java/app/questhold/`. `.\q read <Class> [from] [to]` prints part of a file, `.\q find <regex> [class, file, app, tests or db]` searches.

| Task | Files |
|---|---|
| App shell, header, banners, profile, device linking screens | `MainActivity` (`AccountModel` is the only view model, `QuestHold` the root screen) |
| Server requests, local storage, sign-in, offline queue, saved lists | `DeviceRepository` (`Vault` is the encrypted file), `Outbox`, `Shown` |
| Calls for one Hold | `Channel` for chat, `Entries` for quests, rewards, penalties and timeline |
| Instant results before the server answers | `LocalChange` |
| Background sync, push, notifications | `Reminders` (also holds `Sync`), `SyncCoordinator`, `ReminderSchedule`, `NotificationPrompt` |
| Notification types, texts, settings screens | `Notices`, `NoticeSettings` |
| How notifications look on the phone | `NoticeLook`, `res/layout/notice_*`, `res/values*/notices.xml` |
| Chat screen and composer | `ChatView`, `ChatComposer`, `Audience`, `ChatReceipts`, `HistorySearch`, `EventFeed`, `Stickers` |
| Voice messages and dictation | `Voice`, `MicButton`, `Dictation` |
| Files, photos, playback | `Media`, `Upload`, `PhotoUpload`, `ImagePreview`, `Playback`, `BlobCache`, `AttachmentLinks` |
| Board: columns, tabs, typing a quest, dragging, archive, actions | `EntryView` (the screen, and the actions each entry offers) |
| Outcomes tab, Received and Given, reward and penalty drawers, activation and remaining time | `OutcomeDrawers` uses `EntryView` for sync and actions and `EntrySheet` for the readable source quest |
| Cards, participant capsules, archive rows, person and board colors | `EntryCard` (`BoardScene` holds what the parts need to draw an entry) |
| The opened card | `EntrySheet` (its buttons are `CardAction`s from `EntryView`), `QuestDetails` |
| People bar above the columns | `PeopleBar` |
| Moving a quest or handing it over | `QuestMoves` (the new draft and what stops it), `MovePanel` (days, drop targets, question before a handover, message with Undo) |
| Which column, who starts a reward or penalty, status texts | `Obligations` (`BoardColumn`, `primaryAction`) |
| Search, texts that explain an action | `EntrySearch`, `Effects` |
| Quest, reward and penalty form | `EntryEditor` (the screen and its trays), `EntryDraft` (its state), `EntryForm` (checks and the command to send), `EntryPicker` (who can be chosen, `Choice`), `Description`, `SavedEdits` |
| Holds, members, roles | `Holds`, `HoldAccess`, `HoldCommand`, `RoleAccess`, `Permissions`, `Scanner` |
| Invitations: requests, links, form for a new link | `Invites` (`Requests` is also used on the Hold and member screens), `InviteLink` |
| Profile pictures of other people | `Faces` (`Face` draws one by person ID), `syncFaces` in `DeviceRepository`, `sealFace` in `ChatCrypto` |
| Hold icon: emoji picker, photo crop | `HoldIcons` (an emoji, or `img:` and base64 in the same `icon` field) |
| Role chips in the member list, menu for giving roles | `MemberRoles` (`PickSheet` also chooses the people of a role) |
| Role color: palette and custom color | `ColorPicker` |
| Dragging roles to reorder them | `RoleOrder` (`HoldAccess.reach` limits the places) |
| Encryption and linking | `ChatCrypto`, `SignalSessions`, `Transfer`, `HistoryTransfer` |
| Shared look, error texts, dates, JSON | `Design`, `ConfirmDialog`, `Problems`, `Json` |

**Server** — `supabase/migrations/` in filename order. Tables and helpers are in schema `qh_private`, and the app calls only `public.qh_*`. A later migration can replace a function or move the old one to `qh_private` and wrap it, so the last definition wins: `.\q find "function .*qh_chat" db`.

| Function | Handles |
|---|---|
| `qh_device`, `qh_cancel_pairing`, `qh_profile` | Devices, linking, encrypted profile |
| `qh_board`, `qh_hold` | List, create, join and preview Holds, and administration |
| `qh_faces` | Encrypted profile pictures. `qh_board` returns `faces` and `faceWaiting`, so the app knows when to fetch or share. |
| `qh_chat`, `qh_history`, `qh_events` | Messages, key sharing for older messages, timeline |
| `qh_game` | Quests, rewards and penalties. The public wrapper adds `undo`, the start choices and the removal of a penalty when a quest is handed over. `qh_private.withdrawn` keeps the last penalty taken back per quest for `restore`. The rest is in `qh_private.qh_game`. `qh_private.tick` settles deadlines, `award` creates outcomes, and the trigger `begin_outcome` starts them or sets their expiry. The trigger `redeem_duration` starts timed rewards on redemption. |
| `qh_sync` | Queued writes, each accepted once |
| `qh_files`, `qh_media`, `qh_blob` | Attachment access. Function `media` moves the bytes, `qh_blob` serves only the test server. |
| `qh_notify` | Notification events and the Keeper’s choices. Triggers `note_*` record events in `notices`, `sends` applies the Keeper’s choices, which `qh_board` returns as `silenced` in each Hold. |
| `qh_register_push`, `qh_dispatch`, `qh_expired_objects` | Push and file cleanup. Function `deliver` runs them every minute. |
| `qh_check_app` | Refuses app versions that are too old, before every request |

**Tests** — `app/src/test/` is JVM only. `RepositoryJourneyTest` covers the repository against a real temporary server, `ScreenTest` draws the real screens. `tests/*.mjs` are the SQL suites, and `tests/relay.mjs` is that local server, which lists the RPCs it allows.

## How a change travels

1. A screen calls `vm.change(LocalChange(…), { … })`. The result shows at once.
2. `AccountModel.channel` takes the one shared lock (`Sync.lock`) and runs the call on a background thread.
3. `DeviceRepository.offlineCall` sends it as `qh_sync commit`. Without a connection it goes to `pendingOps` and is sent later.
4. The server checks access again. A refusal returns a short code, which `problemText` turns into a sentence.
5. The next list replaces the local change. An unchanged list returns only its `tag`.

## Recipes

- **New action on an entry or message** — SQL in a new migration, a branch in `LocalChange`, the button in the view (`CardAction` in `EntryView` for an entry), `commandLabel` and `problemText` for refusals.
- **Change a quest without its form** — Build an `EntryDraft`, check it and pass its command to `vm.revise`, as `QuestMoves` and `EntryView` do. The content is encrypted again, so it is a full edit.
- **New field in an entry** — Private text goes into the encrypted `payload` (`clear` in the app). Anything the server must act on goes into `config` or a column.
- **New permission** — `Permissions.kt`, the group in `RoleAccess.kt`, the check in SQL and [UPRAWNIENIA](UPRAWNIENIA.md).
- **New notification** — A `qh_private.note` call in a trigger and a text in `noticeText`. A new type also goes into `notice_types()` and `NoticeType`.
- **New RPC** — The migration with its grant, `DeviceRepository`, and the list in `tests/relay.mjs`.
- **Migration** — A new file with the next number, never an edit of a deployed one. Test, deploy and version rules are in [WORKFLOW](WORKFLOW.md).

## Conventions

- Texts are inline pairs: `t("Polski","English")`. There are no string resources. Write both every time.
- JSON is `org.json` with the helpers `value`, `rows`, `strings` and `bytes`. Parse server times with `instant()`.
- Use the components in `Design.kt`. Sizes, colors and spacing are in the [UI rules](design/PLAN-UI.md).
- The root screens in `vm.detail` are `board`, `outcomes`, `chat` and empty for the Hold. Open the board with `vm.openBoard` or `vm.openEntry`. `vm.entryKind` narrows it to one kind.
- `BoardColumn` in `Obligations` holds the order and titles of the board’s columns, and `Entry.column` places an entry.
- `config.rewardStart` and `config.penaltyStart` are `now`, `them` (recipient) or `me` (giver). Older entries have neither. Read them with `Entry.starts`, and the duration with `Entry.lasts`. For recipient-started rewards, `validDays` sets the redemption window and `rewardDays` the duration after redemption (zero for unlimited, absent for one-time).
- Controls check permissions with `can(key)`. The server decides.
- Unknown server codes show a generic sentence, so give a new refusal its own text.
- Traps found so far are in “Worth knowing” in [STATUS](STATUS.md).

## Which document answers what

| Question | File |
|---|---|
| How do I branch, work, test, commit and release? | [WORKFLOW](WORKFLOW.md) |
| What is happening now, what is released? | [STATUS](STATUS.md) |
| What should the app do? | [SPEC](SPEC.md), [permissions](UPRAWNIENIA.md) |
| What is left, what is undecided? | [BACKLOG](BACKLOG.md), [open questions](AMBIGUITIES.md) |
| How do I build, test or release, and set up the computer or the cloud? | [DEVELOPMENT](docs/DEVELOPMENT.md), [supabase/README](supabase/README.md) |
| What do users read first? | [README](README.md) |

Skip `build/`, `.tools/`, `checkpoints/`, `docs/original-brief.txt` and `design/preview.html`. They are generated, archived or outdated.

**Keep this file true.** A commit that adds, renames or removes a file, RPC or convention also updates its row here. Leave out versions, progress and history.
