# QuestHold brief

Find the row for your task and open only those files.

An Android app (Kotlin, Compose, one module, one activity, `minSdk` 28) for shared quests, rewards, penalties and chat. The backend is Supabase (Postgres functions, anonymous sign-in, private storage, two Edge Functions) with Firebase push. Content is end-to-end encrypted, so the server sees only metadata.

- **Hold** — A group. Its owner is the **Keeper**, who has every permission.
- **Entry** — A quest, reward or penalty. All three share one table and class.
- **Person, device** — A person (`owner`) has one or more devices, each signed in separately.
- **Default** — The role everyone has. The first explicit Yes or No from the top role down wins.
- **Audience** — Who sees an entry or message: the Hold, one role, or only the people involved.

## App

Flat in `app/src/main/java/app/questhold/`. `.\q read <Class> [from] [to]` prints lines, `.\q find <regex> [class, file, app, tests or db]` searches.

| Task | Files |
|---|---|
| App shell, header, first start, linking this device | `MainActivity` (`AccountModel` is the only view model, `QuestHold` the root screen) |
| Profile: name, photo, language, look, own devices | `ProfilePanel`, over the open screen (`vm.openPanel`, `vm.panelPage`), opened with the picture in the header |
| Server requests, storage, sign-in, offline queue, saved lists | `DeviceRepository` (`Vault` is the encrypted file), `Outbox`, `Shown` |
| Calls for one Hold | `Channel` for chat, `Entries` for entries and timeline |
| Instant results before the server answers | `LocalChange` |
| Background sync, push, reminders | `Reminders` (also `Sync`), `SyncCoordinator`, `ReminderSchedule`, `NotificationPrompt` |
| Notification types, texts, settings, look | `Notices`, `NoticeSettings`, `NoticeLook`, `res/layout/notice_*`, `res/values*/notices.xml` |
| Chat | `ChatView`, `ChatComposer`, `Audience`, `ChatReceipts`, `HistorySearch`, `EventFeed`, `Stickers` |
| Voice messages, dictation | `Voice`, `MicButton`, `Dictation` |
| Files, photos, playback | `Media`, `Upload`, `PhotoUpload`, `ImagePreview`, `Playback`, `BlobCache`, `AttachmentLinks` |
| Board: sections, days, dragging, archive, actions of an entry | `EntryView`, `PeopleBar` (By you, members and `inQuestFilter`), `BoardBar` (section tabs, colored strip, views), `EntrySearch` |
| Month calendar | `BoardMonth` (month paging), `UnderCalendar` in `EntryView` (vertical scrolling) |
| Rewards and Penalties sections | `OutcomeList` |
| Cards, entry colors, volunteers | `EntryCard` (`BoardScene` holds what the parts need). Volunteering is the server command `take`. |
| The opened card | `EntrySheet` (its buttons are `CardAction`s from `EntryView`), `QuestDetails` |
| Upcoming days of repeating quests | `Repeats` (`Upcoming` works them out, `occurrence` and `rescheduled` mirror the server) |
| Moving a quest or handing it over | `QuestMoves` (the rules), `MovePanel` (the interface) |
| Which column, who starts an outcome, status and effect texts | `Obligations` (`BoardColumn`, `primaryAction`), `Effects` |
| Entry form | `EntryEditor` (screen), `EntryDraft` (state), `EntryForm` (checks and command), `EntryPicker`, `Description`, `SavedEdits` |
| Holds, members, roles | `Holds`, `HoldAccess`, `HoldCommand`, `RoleAccess`, `Permissions`, `MemberRoles`, `RoleOrder`, `ColorPicker`, `HoldIcons` |
| Invitations | `Invites`, `InviteLink`, `Scanner` |
| Profile pictures of others | `Faces`, `syncFaces` in `DeviceRepository`, `sealFace` in `ChatCrypto` |
| Encryption and linking | `ChatCrypto`, `SignalSessions`, `Transfer`, `HistoryTransfer` |
| Shared look, error texts, dates, JSON | `Design` (theme and glyphs including the By you pen), `ConfirmDialog`, `Problems`, `Json` |

## Server

`supabase/migrations/` in filename order. The app calls only `public.qh_*`, the rest is in `qh_private`. A later migration can replace or wrap a function, so the last definition wins: `.\q find "function .*qh_chat" db`.

| Function | Handles |
|---|---|
| `qh_device`, `qh_cancel_pairing`, `qh_profile` | Devices, linking, encrypted profile |
| `qh_board`, `qh_hold` | Listing, joining and administering Holds |
| `qh_faces` | Encrypted profile pictures. `qh_board` says when to fetch or share them. |
| `qh_chat`, `qh_history`, `qh_events` | Messages, keys for older messages, timeline |
| `qh_game` | Entries. The public wrapper adds `undo`, start choices and handover (`withdrawn` keeps the penalty taken back), the rest is in `qh_private.qh_game`. `complete` and `cancel` with `occurrence` create the row of an upcoming day, `once` moves one day of a series. `tick` settles deadlines and continues each series from its only row that is not `renewed`, `award` creates outcomes, the triggers `begin_outcome` and `redeem_duration` start them. |
| `qh_sync` | Queued writes, each accepted once |
| `qh_files`, `qh_media`, `qh_blob` | Attachments. Function `media` moves the bytes, `qh_blob` is only for the test server. |
| `qh_notify` | Triggers `note_*` record events in `notices`, `sends` applies the Keeper’s choices. |
| `qh_register_push`, `qh_dispatch`, `qh_expired_objects` | Push and file cleanup, run every minute by function `deliver` |
| `qh_check_app` | Refuses app versions that are too old, before every request |

Tests are in `app/src/test/` (JVM) and `tests/*.mjs` (SQL). `tests/relay.mjs` is the local server.

## How a change travels

1. A screen calls `vm.change(LocalChange(…), { … })`. The result shows at once.
2. `AccountModel.channel` takes the one shared lock (`Sync.lock`) and runs the call in the background.
3. `DeviceRepository.offlineCall` sends it as `qh_sync commit`, or keeps it in `pendingOps` without a connection.
4. The server checks access again. `problemText` turns a refusal code into a sentence.
5. The next list replaces the local change. An unchanged list returns only its `tag`.

## Recipes

- **Action on an entry or message** — A migration, a branch in `LocalChange`, the button (`CardAction` in `EntryView` for an entry), `commandLabel`, `problemText`.
- **Change a quest without its form** — Build an `EntryDraft`, check it and pass its command to `vm.revise`, as `QuestMoves` does.
- **Field in an entry** — Private text goes into the encrypted `payload` (`clear` in the app), what the server acts on into `config` or a column.
- **Permission** — `Permissions.kt`, its group in `RoleAccess.kt` and the check in SQL.
- **Notification** — `qh_private.note` in a trigger and `noticeText`. A new type also needs `notice_types()` and `NoticeType`.
- **RPC** — A migration with its grant, `DeviceRepository` and the list in `tests/relay.mjs`.
- **Migration** — A new file with the next number. Never edit a deployed one. **If it breaks older app versions, it must also redefine `qh_private.minimum_app()`** with the version code that `.\q ship` will give the new app. Older versions then pause and ask for an update.

## Conventions and traps

- Texts are inline pairs, always both: `t("Polski","English")`.
- JSON is `org.json` with the helpers in `Json.kt`. Parse server times with `instant()`, because `Instant.parse` crashes on Android 13 and earlier.
- Use the components in `Design.kt`.
- `vm.detail` is `board`, `chat` or empty for the Hold, and `vm.entryKind` is the section of the board. Open entries with `vm.openBoard` or `vm.openEntry`.
- `config.rewardStart` and `penaltyStart` are `now`, `them` (recipient) or `me` (giver), and missing in older entries. Read them with `Entry.starts`, the duration with `Entry.lasts`. `validDays` is the time to redeem, `rewardDays` the time after it (zero for unlimited, missing for one-time).
- Controls check `can(key)`, but the server decides. `LocalChange` mirrors the server’s rules, so change both together.
- Give each new refusal code its own text.
- Every saved change rewrites the whole vault, so an unchanged poll must save nothing.
- Repository state may be read before it is ready at startup. This has crashed the app once.

Skip `build/`, `.tools/`, `checkpoints/`, `docs/original-brief.txt` and `design/`. They are generated, archived or outdated.
