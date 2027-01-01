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

## Previews

Use real Compose screens in dark mode. Batch the requested views and share the printed PNG or gallery.

- `.\q preview "board; chat"` defaults to English. Use `"board > Calendar|Kalendarz"` for a bilingual tap. `create` and `join` start from the House list. Missing screens across variants share a test run.
- `.\q preview "guide COLORS,MOVE" "en-dark,pl-dark-large-narrow"` renders selected tips. Use `"guide list"` for names or `"guide all"` for every tip.
- Screens and guides use `en` or `pl`, optional `-dark` (always dark), then optional text scale and size in dp. Try `"en,en-font125-412x915,pl-800x360"` for a 360 × 800 phone at 100%, a taller phone at 125%, and landscape. Use `-font85` through `-font200` and 320–1280 dp per side. `-large` means `-font200` and `-narrow` means `-320x800`.
- `-Copy <path>` overrides guide wording across sizes for one language, e.g. `{"COLORS":"…"}`. Use `-Refresh` to recapture the app. Full galleries embed original PNGs. Add `-Inline <thread visualization folder>` for a chat gallery, labeled when compressed.
- `scripts/Preview.mjs` batches missing captures and overlay edits, checks xhdpi dimensions, and keys images on app, test and relay inputs including migrations. `ScreenTest.look` and `renderGuidePreviews` draw the real screens with `GuidePreviews.kt` device settings and cached backgrounds. `scripts/PreviewGallery.mjs` and `PreviewGallery.html` preserve relative widths across devices and reuse unchanged full galleries.

## App

Most files are in `app/src/main/java/app/questhold/`. Account view model collaborators are in `app/questhold/account/`. `.\q find <regex> [class, file, app, tests or db]` searches, `.\q read <Class> [from] [to]` prints lines. For account collaborators use `account/<Class>`. Where the name is not enough:

| Task | Files |
|---|---|
| Android lifecycle and app shell | `MainActivity` (lifecycle), `QuestHold` (screen routing and overlays), `AppTopBar`, `DeviceLinkContent` |
| Account state, drafts, quest changes | `AccountModel` (view model and background work), `account/AccountDrafts` (quest drafts and chat composers), `account/QuestChanges` (quest commands and pending revisions) |
| First start, and the cover while notifications are off (`vm.introCard`) | `Introduction` (steps and rules), `IntroCards` (the cards), `IntroPractice` (practice on sample quests) |
| Tips the first time a place is opened | `Guides`: `Tip` has the places, order and texts, and the control marks itself with `Modifier.guide(Tip.X)`. Edit the card and spotlight in `GuideOverlay.kt` to reuse cached backgrounds. **A new function that is not self-explanatory gets a step.** What must not be interrupted calls `PauseGuides` |
| Own profile, language, devices | `ProfilePanel` |
| Reporting bugs and ideas, the offer after a screenshot. `Feedback` keeps the draft during delivery, including a picture alone. `FEEDBACK` turns reporting off. `reportBody` is all that is sent, and the page “What is shared” (`SharedSheet`) must say the same | `Feedback` |
| Log for reports, kept on the phone: `Trace` has the only words it may hold. Never log a message of an exception, a URL, a body or an ID | `Diagnostics` |
| Server requests, storage, offline queue | `DeviceRepository` (injectable clock and HTTP connection, snapshots queued jobs, validates sessions, profiles, rosters, timelines and notification batches before saving), `Outbox`, `Shown`. Calls for one House: `Channel` (chat, checks page epochs), `Entries` |
| Instant results before the server answers | `LocalChange` checks deletion scope, current giver and assignee. `Repeats` matches existing days and checks the latest schedule before predicting a new occurrence |
| Background sync, push, reminders | `Reminders` (also `Sync`), `ReminderSchedule`, `SyncCoordinator`, `Notices`. Who gets them: `Entry.concerns` in `Entries`. Whether a shown one stays: `stillNews` in `Notices`, `matchReminders` in `ReminderSchedule` |
| Chat | `ChatView`, `ChatComposer` (rechecks edit rights), `HistorySearch` (overlapping pages and Unicode previews), `EmojiPanel` (emoji in place of the keyboard, its grid is `EmojiGrid` in `HoldIcons`). Lines about quests: `EventFeed` (content, facts in the details), `EventLine` (drawing, details) |
| Board selection and quest actions (`CardAction`) | `EntryView`, `AddField` (the new quest bar), `BoardBar` (tabs and month heading), `PeopleBar` (labels in `barLabel`) |
| Board groups, search, archive and calendar | `BoardQuests` (filtering and grouping), `BoardQuestLists` (list UI), `BoardCalendarPage` (month and day pager), `BoardCalendarScroll` (`UnderScroll` scrolls the calendar and quests together), `BoardMonth`, `BoardLegend` (calendar and quest progress legends) |
| Dragging quests | `BoardDrag` (gesture and hover state), `MovePanel` (drop targets and actions), `EntryView` (move and handover checks) |
| Row on the board, opened card | `EntryCard`, `EntrySheet`, `QuestDetails` |
| Repeating, moving, handing over | `Repeats`, `QuestMoves` (rules), `MovePanel` (interface) |
| Board column, what an action explains before confirming | `BoardColumns`, `Effects` |
| Entry form | `EntryEditor` (screen), `EntryDue` (deadline, repeating and reminder rules), `DueWheels` and `ReminderPicker` (their choices), `EntryDraft` (state, drafts put away), `EntryForm` (checks and command) |
| What the Host may do with Host mode off and on | `HostMode` (`vm.houses` has the rights to show now, `vm.groups` always the full ones) |
| Houses, members, roles | `Holds`, `HoldAccess`, `HoldCommand`, `RoleAccess`, `Permissions` |
| Encryption, linking devices | `ChatCrypto`, `SignalSessions`, `Transfer`, `HistoryTransfer` |
| Theme and shared components (use them instead of plain Material ones), refusal texts | `Design`, `Problems` |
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
