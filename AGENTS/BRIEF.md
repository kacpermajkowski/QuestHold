# Ganek brief

Android app (Kotlin, Compose, one module) for shared quests and chat, on Supabase with Firebase push. Content is end-to-end encrypted, so the server sees only metadata.

The app is called **Ganek**. Only technical names still say QuestHold: the repo, the package, links, headers, the server and file names. In Polish: „w Ganku”, „do Ganku”.

A **House** (in Polish „Dom”) is a group and its owner is the **Host** („Gospodarz”). The code and the server call them hold and keeper. An **entry** is a quest, in the table `entries` and the class `Entry`. A person (`owner`) can have several devices. **Default** is the role everyone has.

## Test coverage

- [TESTS](TESTS.md) maps each specification and app file to behavioral tests and to the checks that need integration or devices.
- `InputBoundaryTest` covers invite fields, QR types, crops and `TextInput`. Use `limitText` for text fields and filenames and `initial` for avatars so cuts preserve supplementary characters.
- `BlobCacheTest` and `MediaTest` check that unchecked uploads survive pressure and incomplete file checks. `RepeatsTest` checks `LocalChange` against existing slots and recalculated schedules. `BoardColumnTest` checks that the board, badge and calendar share the scene clock.

- Run `.\q coverage` for JUnit, Robolectric and integration tests with a temporary local relay. `.\q coverage screens` adds automated screen journeys without saving preview images. Both print line and branch coverage and write JaCoCo HTML and XML to `app/build/reports/coverage/test/debug/`. The report measures Android app code only. Run SQL suites separately with `.\q sql all`.
- `q.ps1` prints totals, `scripts/Integration.ps1` starts the relay, `scripts/Dev.ps1` selects the report task and `app/build.gradle.kts` instruments debug tests including Robolectric classes. See [DEVELOPMENT](DEVELOPMENT.md) for the first dependency download.
- Begin each test file with a brief comment naming untested behavior and why. Tests live under `app/src/test/java/app/questhold/` and `tests/`.
- `RepositoryProtocolTest` uses an in-memory store, clock and HTTP connections for malformed responses, pairing, cache and retry cases. `SyncCoordinatorTest` controls overlapping and cancelled refreshes and history sharing. `OutboxTest` checks queue retention and redaction.
- `QuestWorkflowTest` checks board actions, series scope and stale changes. `ScheduleBoundaryTest` compares the form and calendar across time zones and clock changes. `EntrySearchTest` checks private search and local archive ordering. `EntryDraftTest` checks account changes and conflict review. `ReminderScheduleTest` checks delivery and reminder editing.
- `ChatCryptoTest` checks packet audiences, attachment-only messages, faces and history transfer across epochs. `TransferTest` checks vault payloads and pairing envelopes. `ChatComposerTest` and `HostModeTest` check role changes. `IntroductionTest` and `GuidesTest` check on-device progress.
- For interrupted paging, epoch changes, Unicode previews and search retries see `ChannelPagingTest` and `HistorySearchTest`. `MediaTest` covers links, attachment limits and recovery. `FeedbackTest` covers draft retention during delivery.
- `LocalChangeTest` checks queued changes and undo, `QuestMovesTest` checks schedule changes, and `EffectsTest` checks confirmation text. `HoldAccessTest` checks delegated permissions and `RoleOrderTest` checks drag gestures. `NoticesTest` and `NotificationTrayTest` check eligibility and withdrawal.
- `ChatSendingTest` checks text edits and voice retries, `ChatTimelineTest` checks cache and refresh transitions, `BoardQuestsTest` checks grouped and filtered quest projections, and `RepositoryOutboxTest` checks partial replay and receipts across Houses.

## Previews

Use real Compose screens in dark mode. Batch the requested views and share the printed PNG or gallery.

- `.\q preview "board; chat"` defaults to English. Use `"board > Calendar|Kalendarz"` for a bilingual tap. `create` and `join` start from the House list. Missing screens across variants share a test run.
- `.\q preview "guide COLORS,MOVE" "en-dark,pl-dark-large-narrow"` renders selected tips. Use `"guide list"` for names or `"guide all"` for every tip.
- Screens and guides use `en` or `pl`, optional `-dark` (always dark), then optional text scale and size in dp. Try `"en,en-font125-412x915,pl-800x360"` for a 360 × 800 phone at 100%, a taller phone at 125%, and landscape. Use `-font85` through `-font200` and 320–1280 dp per side. `-large` means `-font200` and `-narrow` means `-320x800`.
- `-Copy <path>` overrides guide wording across sizes for one language, e.g. `{"COLORS":"…"}`. Use `-Refresh` to recapture the app. Full galleries embed original PNGs. Add `-Inline <thread visualization folder>` for a chat gallery, labeled when compressed.
- `scripts/Preview.mjs` batches missing captures and overlay edits, checks xhdpi dimensions, and keys images on app, test and relay inputs including migrations. `ScreenTest.look` and `renderGuidePreviews` draw the real screens with `GuidePreviews.kt` device settings and cached backgrounds. `scripts/PreviewGallery.mjs` and `PreviewGallery.html` preserve relative widths across devices and reuse unchanged full galleries.

## App

Android sources are in `app/src/main/java/app/questhold/`. Feature folders include `account`, `chat`, `feedback`, `house`, `intro`, `media`, `profile`, `quest`, `repository`, `sync` and `ui`. `.\q find <regex> [class, file, app, tests or db]` searches and `.\q read <Class> [from] [to]` resolves file names inside feature folders. Use a relative path if names are ambiguous.

| Task | Files |
|---|---|
| Android lifecycle and app shell | `MainActivity` (lifecycle), `QuestHold` (screen routing and overlays), `AppTopBar`, `DeviceLinkContent` |
| Account state, drafts and local changes | `AccountModel` (view model and background work), `account/AccountDrafts` (quest drafts and chat composers), `account/QuestChanges` (quest commands and pending revisions), `account/ChatSending` (message and voice submission) |
| First start, and the cover while notifications are off (`vm.introCard`) | `Introduction` (steps and rules), `IntroCards`, `IntroNotificationSamples`, `IntroPractice` (practice on sample quests) |
| Tips the first time a place is opened | `Guides`: `Tip` has the places, order and texts, and the control marks itself with `Modifier.guide(Tip.X)`. Edit the card and spotlight in `GuideOverlay.kt` to reuse cached backgrounds. **A new function that is not self-explanatory gets a step.** What must not be interrupted calls `PauseGuides` |
| Own profile, language, devices | `ProfilePanel` (profile and settings), `ProfileDevices` (linked devices), `DeviceLinkContent` (linking flow) |
| Reporting bugs and ideas, the offer after a screenshot | `Feedback` owns the draft and `reportBody`. `FeedbackUi` listens for screenshots and shows the form and “What is shared.” Keep `SharedSheet` in sync with `reportBody`. `FeedbackPictures` captures and annotates pictures, and `FeedbackExamples` shows how to reopen reporting. `FEEDBACK` turns reporting off. |
| Log for reports, kept on the phone: `Trace` has the only words it may hold. Never log a message of an exception, a URL, a body or an ID | `Diagnostics` |
| Server requests, storage, offline queue | `DeviceRepository` coordinates sessions, access and profiles. `RepositoryHttp` handles requests and version refusals, `DeviceVault` stores private data, and `RepositoryLists` validates and caches tagged lists. `RepositoryOutbox` sends or queues commands, `Outbox` owns saved edits and refusals, and `Shown` holds display-ready content. House calls use `Channel` and `Entries`. |
| Instant results before the server answers | `LocalChange` checks deletion scope, current giver and assignee. `Repeats` applies local edits to repeating quests and identifies their occurrences. |
| Background sync, push, reminders | `Sync` and `SyncCoordinator` coordinate refreshes, `SyncTriggers` starts them from jobs and push, and `Reminders` manages Android alarms. `Entry.concerns` in `Entries` determines who gets notifications. `stillNews` in `Notices` and `matchReminders` in `ReminderSchedule` determine which notifications stay. |
| Chat | `ChatView` draws the conversation, `ChatTimeline` manages live pages and polling, `ChatMessageDetails` shows actions and receipts, `ChatComposer` checks edit rights, and `HistorySearch` searches older pages. `ChatSpeech` routes microphone permission, and `Dictation` and `DictationText` handle recognition and draft text. `EmojiPanel` uses `EmojiGrid` in `HoldIcons`. `EventFeed` prepares quest events and `EventLine` draws them. |
| Attachments and recordings | `Media` picks and previews attachments, `AttachmentStorage` transfers and caches files, and `VoiceRecorder`, `VoicePlayer` and `Voice` handle recording, playback and controls. |
| Board selection and quest actions (`CardAction`) | `EntryView` coordinates state and commands, `BoardEntryDetails` presents actions, `AddField` draws the new quest bar, `BoardBar` draws tabs and the month heading, and `PeopleBar` labels filters in `barLabel`. |
| Board groups, search, archive and calendar | `BoardQuests` (filtering and grouping), `BoardQuestLists` (list UI), `BoardCalendarPage` (month and day pager), `BoardCalendarScroll` (`UnderScroll` scrolls the calendar and quests together), `BoardMonth`, `BoardLegend` (calendar and quest progress legends) |
| Dragging quests | `BoardDrag` (gesture and hover state), `MovePanel` (drop targets and actions), `EntryView` (move and handover checks) |
| Row on the board, opened card | `EntryCard`, `EntrySheet`, `QuestDetails` |
| Repeating, moving, handing over | `Repeats` (local mutations), `Upcoming` (occurrence projection), `QuestMoves` (rules), `MovePanel` (interface) |
| Board column, what an action explains before confirming | `BoardColumns`, `Effects` |
| Entry form | `EntryEditor` (screen), `EntryAudiencePicker` (people and visibility), `EntryDue` (deadline, repeating and reminder rules), `DueWheels` and `ReminderPicker` (their choices), `EntryDraft` (form data), `EntryDrafts` (draft collection), `EntryForm` (checks and command) |
| What the Host may do with Host mode off and on | `HostMode` (`vm.houses` has the rights to show now, `vm.groups` always the full ones) |
| Houses, members, roles and invitations | `Holds` routes to `HouseForms`, `HouseMembers` and `HouseRoles`. `Invites` shows links and uses `JoinRequests` and `InviteFormSheet`. Access and commands use `HoldAccess`, `HoldCommand`, `RoleAccess` and `Permissions`. |
| Encryption, linking devices | `ChatCrypto`, `SignalSessions`, `Transfer`, `HistoryTransfer` |
| Theme and shared components (use them instead of plain Material ones), refusal texts | `Design` (theme and shared controls), `HoldInputs` (fields, switches and sliders), `Glyph` (icons), `HoldTabs` (main navigation), `Problems` |
| Color of a person (`personColor`), avatars | `Faces` |
| Swipe down to refresh, and when it may start (`PullRule`) | `PullToRefresh`. An open form inside it calls `PausePull` |
| Logo | `drawable/mark` (in the app and the launcher icon `mipmap-anydpi/launcher`), `mark_plain` (the same cat in one color, for themed icons). Change both together |

## Server

`supabase/migrations/` in filename order. The app calls only `public.qh_*`, the rest is in `qh_private`. The last definition of a function wins: `.\q find "function .*qh_chat" db`.

Optional: [SERVER](SERVER.md) says what each function does and what to touch for a new RPC, permission, notification or entry field. Open it only when you change SQL.

## Traps

- Never edit a deployed migration, add one with the next number. While the status in [AGENTS](../AGENTS.md) is ACTIVE DEVELOPMENT, let it delete old data instead of converting it, and do not support older app versions. **If it breaks them, it must also redefine `qh_private.minimum_app()`** with the version code that `.\q ship` will give the new app, so they ask for an update, and ship as `major`.
- Changes go through `vm.change(LocalChange(…), { … })`, which shows the result at once and queues it offline. `LocalChange` mirrors the server’s rules, so change both together.
- To change a quest without its form, build an `EntryDraft` and pass its command to `vm.revise`, as `QuestMoves` does.
- Texts are inline pairs, always both: `t("Polski","English")`. Give each new refusal code its own text in `problemText`.
- Parse server times with `instant()`, because `Instant.parse` crashes on Android 13 and earlier.
- Every saved change rewrites the whole vault, so an unchanged poll must save nothing.
- Repository state may be read before it is ready at startup. This has crashed the app once.

Skip `build/` and `.tools/`. They are generated.
