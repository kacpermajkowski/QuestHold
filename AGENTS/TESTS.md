# Behavioral test map

Read each row from the [product rule](SPEC.md) through its Android implementation to the closest executable example. Source names omit .kt. Test names omit Test.kt under app/src/test/java/app/questhold. Evidence applies only to the behavior named. The final column separates remaining risks and the layer needed to check them. SQL names refer to tests/*.mjs. RepositoryJourney and LocalIntegration require the local relay. ScreenTest is an opt-in Compose journey.

## Failure and recovery examples

- RepositoryProtocolTest.brokenEventWindowsCannotAdvanceEitherListOrDropAnEditableDraft checks both cache tags, saved bytes and draft retention, then reads a valid unchanged reply.
- RepeatsTest.queuedOccurrenceNeedsACurrentScheduleAndUsesTheRecalculatedTime compares the local projection with the schedule limits in qh_private.series_day. The database still decides which row wins a race.
- EntryDueTest.choosingMinutesInTheSecondAutumnHourCannotPutTheDeadlineInThePast checks both offsets, the resulting instant and remaining reminder time.
- ChatCryptoTest.cachedQuestKeysGoOnlyToMissingDevicesAndSharingHasABudget checks live and retired rows, packet recipients, recovered key bytes and the absence of offline writes.
- BlobCacheTest.secondBatchFailureNeverCommitsPartialAccessLoss checks that a successful first batch cannot delete copies when a later batch fails.
- SyncCoordinatorTest.interruptionDuringHistorySharingReleasesTheLockAndDiscardsOldWork checks cancellation while holding the lock and the next membership refresh.

## Every feature and interface

| Production | Rule, boundary or recovery | Unit evidence | Further verification |
|---|---|---|---|
| AccountModel, QuestHold, Shown, DeviceRepository, RepositoryHttp, RepositoryLists, DeviceVault, Json | Read before registration, show saved lists after restart, preserve prior tags on incomplete data, no write on unchanged polling, invalidate lost access | RepositoryProtocol, Time | ScreenTest for loading and refusal UI, Android for process death, AtomicFile and Keystore |
| RepositoryOutbox, Outbox, SavedEdits, LocalChange | Preserve order, IDs and readable drafts through partial replay and audience retries. Keep receipt versions separate by House. Redact lost Houses | RepositoryOutbox, Outbox, LocalChange, RepositoryProtocol, EntryDraft | RepositoryJourney and sync for exactly-once server commits and stale write conflicts |
| Sync, SyncCoordinator, SyncTriggers, Reminders | Coalesce triggers, snapshot membership, release lock on cancellation, bound sharing and skip failed Houses | SyncCoordinator | Android scheduling, wakeups and concurrent processes |
| Feedback, FeedbackUi, FeedbackPictures, Diagnostics | Explicit submission, photo-only draft, annotation replacement, interrupted send, bounded and redacted logs | Feedback, Diagnostics, RepositoryProtocol | feedback for access and retention, Android screenshot callbacks |
| Design, HoldInputs, Glyph, TextInput, ColorPicker, Faces, HoldIcons | Preserve whole code points at field limits and in initials. Stable person colors, constrained crop, private avatars | InputBoundary, QuestMoves, ChatCrypto, EntryDue | Visual contrast, custom shade controls, dark theme, icons, translated layout, 48 dp targets and screen readers require rendering |
| PullToRefresh, ConfirmDialog, Effects, Problems | One unused gesture at the top, explain destructive effects, hide arbitrary error details | PullToRefresh, Effects, Problems | Compose focus, dismissal order, accessible alternatives and swipe conflicts |
| ProfilePanel, HoldCommand | No navigation into the wrong House after asynchronous commands. Retain account data on failed profile changes | HoldCommand, RepositoryProtocol | Activity Back order, language changes and device navigation |
| ChatSending | Preserve text and edit identity, retain a recording after upload failure, and retain uploaded metadata after send refusal | ChatSending | Android picker, recorder and live blob transport |
| ChatTimeline | Restore the live cache, isolate history windows, discard stale refresh results and recover after failures | ChatTimeline | ScreenTest for lifecycle-driven polling and rendering |
| BoardQuests | Order quests, retain recently closed cards, project repeating days, and apply the same person filter to list views | BoardQuests | ScreenTest for drag, calendar and search interaction |

## Houses and permissions

| Production | Rule, boundary or recovery | Unit evidence | Further verification |
|---|---|---|---|
| InviteLink, Invites, InviteFormSheet, JoinRequests, Scanner | Whole invitation links and codes, pairing separation, unlimited versus finite uses, local expiry across New Year | InputBoundary, HoldAccess | Camera and share sheet, holds and rules for single use, revoked links, host review and invite cap |
| Holds, HouseForms, HouseMembers, HouseRoles, HoldAccess, HostMode | Seat limits, pending and banned members, restricted Host controls, ordinary rights without Host mode | HoldAccess, HostMode, HoldCommand | holds and removal for transfer, bans and returning assignments. ScreenTest for shield reset |
| MemberRoles, RoleAccess, Permissions, RoleOrder | Highest explicit rule wins independent of transport order. Reject self-delegation, protect Default and restrict drag range | HostMode, HoldAccess, RoleOrder, RoleAccess | rules for exclusions, moderation rank, role deletion and invite bypass. Compose for simultaneous menu taps |
| Transfer, DeviceRepository | Confirm sender, reject malformed or reused envelopes, recover after restart, preserve a pending link on bad replies, refresh only for the same account | Transfer, RepositoryProtocol | devices and RepositoryJourney for simultaneous approval, one-time QR, remote revocation and multiple phones |

## Quests and board

| Production | Rule, boundary or recovery | Unit evidence | Further verification |
|---|---|---|---|
| Entries, EntryForm, EntryPicker | Distinguish creator, giver, Host, volunteers and assignee. Limit audience, reject missing people, stale role or revision. Separate private content | QuestWorkflow, EntryForm, EntryPicker, EntryFilter, ChatCrypto | game and rules for authorization, creator-only failure and deletion rights |
| LocalChange, QuestMoves, MovePanel | Assign, withdraw, complete once, undo within 24 hours, move without losing lateness, keep giver and wall time | LocalChange, QuestWorkflow, QuestMoves, EntryDue | game and series for deadline settlement after undo and concurrent actions. Compose drop hit testing |
| Repeats | Fixed versus closure-based schedules, exclusive end, removed days, split and restore, stale or duplicate occurrence actions, skipped hours and leap years | Repeats, ScheduleBoundary, QuestWorkflow | series for concurrent SQL rows, server time zones and recurrence renewal. UI completion cutoff is under 365 days while SQL rejects beyond 366 |
| EntryDraft, EntryDrafts, EntryEditor, EntryAudiencePicker, EntryDue, DueWheels, ReminderPicker | Keep typed fields across scope changes, resolve conflicting edits, recover parked reminders, select valid times in the repeated hour | EntryDraft, EntryEditor, EntryDue, ReminderSchedule | ScreenTest for full form navigation and keyboard behavior |
| AddField, EntryView, BoardBar, PeopleBar, BoardDrag, BoardCalendarScroll | Preserve House-specific names, distinguish Everyone and Anyone, filter Given by giver, maintain drag labels, route scrolls | AddField, EntryDraft, QuestMoves, PeopleBar, CalendarScroll | ScreenTest for tab restoration, Back, default person and day, and keeping closed cards in place |
| BoardQuests, BoardQuestLists, BoardColumns, BoardCalendarPage, BoardMonth, BoardLegend, EntryCard | Align badges, rings and columns at the deadline, separate failures and overdue, navigate month boundaries | BoardColumn, BoardMonth, QuestMoves, QuestDueLabel | Render ring order, shapes, legend persistence, swipe direction and year labels |
| EntrySheet, QuestDetails, EntrySearch | Private search, local archive months and tied timestamps, localized status and recurrence details | EntrySearch, QuestDetails, Effects, QuestWorkflow | Full action menus and undo affordances on narrow screens |

## Chat and attachments

| Production | Rule, boundary or recovery | Unit evidence | Further verification |
|---|---|---|---|
| Audience, ChatComposer, ChatView | Hold to choose a role. Preserve private replies and drafts. Block sending and typing after losing audience, send or edit rights | ChatComposer, LocalChange, HostMode | ScreenTest for long press and accessible picker, chat for moderation and outside senders |
| Channel, ChatReceipts, HistorySearch | Distinguish delivery and visible readable revisions. Reject changed epochs. Resume pagination after failures, cancellation, overlap or repeated cursor | ChannelPaging, ChatReceipts, HistorySearch | LocalIntegration for live key changes and receipts, UI viewport visibility |
| ChatCrypto, SignalSessions, HistoryTransfer | Round trips across restart, reordered packets, audience rotation, invalid inputs, partial sharing and cursor reset | ChatCrypto, Transfer, ChannelPaging | Multi-device interoperability, remote revocation and server-side history authorization |
| EventFeed, EventLine | Keep revision facts, deleted and overdue events in order. Withhold locked content | EventFeed, ChannelPaging, RepositoryProtocol | LocalIntegration for SQL timeline retention and role changes. Compose for details |
| EmojiPanel, Voice, Dictation, MicButton | Selection replacement, joined emoji deletion, transcript correction and limits, gesture cancellation, voice levels | EmojiPanel, Voice, InputBoundary, MicButton | IME, microphone, speech service disclosure, codecs and actual recognition |
| Upload, PhotoUpload, ImagePreview, Playback, Media, BlobCache | Empty to exact maximum size, inaccessible files, incomplete visibility, recovery uploads under pressure, cancel/retry, scaling, zoom and EOF | Media, BlobCache, ImageTransform, PhotoUpload, Playback, Problems | Android providers, external file grants and codecs. blobs and storage for server cleanup |

## Introduction, guides and notifications

| Production | Rule, boundary or recovery | Unit evidence | Further verification |
|---|---|---|---|
| Introduction, IntroCards, IntroPractice | Persist steps, Back and skip, mandatory notifications, optional devices, first House and pending invitation | Introduction | ScreenTest for existing profile and practice. Device for permission changes and TalkBack |
| Guides, GuideOverlay | Only eligible visible steps, place-local skip, interruption, reset, bilingual text, card placement | Guides | ScreenTest for actual controls. Device for focus, overlay touch blocking, menus and keyboard conflicts |
| Notices, NoticeLook, NoticeSettings | Re-evaluate current assignee, volunteers, creator and giver. Suppress stale or muted news, retain cancellation and deletion, update grouped tray privately | Notices, NotificationTray, RepositoryProtocol | notices and alerts for Host configuration and server selection. Real Android for FCM delivery, silent updates and lock screen |
| ReminderSchedule, Reminders | Match replacement rules, avoid replay after dismissal, obey cutoff and blocked permission recovery | ReminderSchedule, EntryDue, NotificationTray | reminders for server validation. AlarmManager, reboot, device sleep and clock changes require OS tests |
