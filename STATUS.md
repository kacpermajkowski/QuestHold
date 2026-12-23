# QuestHold · v0.8.32

Branch `docs/bloat-audit`, from `codex/holds` · APKs in `app/build/outputs/apk/debug/` · Latest migration `202612230003_dispatch.sql`

**Current work** — None claimed.

**Keyboard layout in v0.8.32** — The chat field sits directly above the keyboard and the header stays visible. Before, Android moved the window up and the app also made room, which left a large gap. Checked on the Android 13 emulators in chat and in the new quest form. JVM screen tests have no keyboard, so they cannot catch this.

**Archive icons in v0.8.31** — A tick means done on time, a clock with a small tick done late, and a clock with a small ✕ cancelled or failed.

**Immediate results in v0.8.30** — Quest, reward, penalty, form and chat actions show their result when tapped. Before, they waited for the server and for background sync.

- [LocalChange](app/src/main/java/app/questhold/LocalChange.kt) mirrors the server rules on top of the last list. A change goes away with the first server list that includes it, so nothing flickers back.
- If the server refuses, the entry returns and a banner gives the reason. A refused form reopens. A refused message moves to “Not sent”, where it can be corrected or sent again.
- Changes waiting for a connection show their result too, also after a restart. They keep their “Waiting for a connection” label, and unsent messages have a clock.
- Sending continues after leaving the screen. Closing the app within that moment can still lose the action.
- Chat follows new messages when it is at the bottom. Before, they arrived just out of view.
- Hold administration and the profile still wait for the server.

**Fixed in v0.8.29** — On Android 13 and earlier, opening a Hold with two or more quests in one deadline group closed the app. The server writes `+00:00` in times, and `Instant.parse` there accepts only `Z`. Rewards, penalties, the archive, reminders in chat and the date picker had the same fault. All of them now use `instant()` in `Json.kt`. Java on the computer accepts both forms, so tests passed. [TimeTest](app/src/test/java/app/questhold/TimeTest.kt) rejects the old call in the source.

**Redesign in v0.8.28** — A review of the real screens led to a redesign of the weak ones. Behavior, permissions and server calls are unchanged.

- Open quests have an outlined tick. The filled one looked finished. The due time, people and volunteers share one line under the title.
- The usual views sit above every list. Rewards and penalties keep the rarer ones behind an icon. Their rows hold the countdown and one action.
- Details list facts first, then ranked actions. Fill marks the main one, tone the useful ones and plain text the rare or destructive ones. Shortening a penalty opens a dialog.
- Durations and reminders take minutes, hours or days. Stored values stay in minutes.
- More options and Reminders open in place and say what they hold. An empty list offers the first entry.
- Roles, members, invitations and requests share one row layout. Roles say how priority works. Members no longer repeat the default role.
- The header shows the Hold’s icon. The profile has a language choice. Fields, buttons and headings look the same everywhere.
- Dark dialogs and menus no longer use Material purple. At 200% text, icons no longer cover names, initials stay in their circles and labels wrap between words.

**Verification** — 127 JVM tests, including integration, pass against the local relay. All ten SQL suites and the debug build pass. `.\q screens` opens the real app without a device, fills a Hold and saves about 30 [screens](app/src/test/java/app/questhold/ScreenTest.kt) to `.tools/screens`. Reviewed in Polish at 360 dp with 100% and 200% text in the light theme, and in English at 320 dp in the dark theme. The tour does not show the keyboard, system bars, pickers, media or offline states. The shortening dialog renders only at 320 dp, because a Material text field in a dialog never settles in this test environment on wider screens. One test compares the predicted result of every quest, reward and penalty action with the server. `.\q screens en-instant` holds the connection and checks completing, adding, refusal and chat in the real screens. On two Android 13 emulators, signed in to the cloud, v0.8.29 opened the Hold that crashed, its quest details, and empty rewards, penalties and archive. Rewards, penalties and archived entries with data, real push, cloud load, TalkBack and physical phones are unverified.

**Simultaneous actions** — [Parallel sessions](tests/concurrency.mjs) in real Postgres 17 confirm one winner for the last seat, limited invites, first completion, edits and administration. Retries run once and deadlines settle once. In one forced order the push job made Postgres cancel a person’s action. `202612230003_dispatch.sql` fixes this by skipping Holds in use.

**Specification** — No unimplemented requirement is known. Phone verification is deferred until before Google Play, as specified. [Open decisions](AMBIGUITIES.md) keep their current behavior. What remains needs a device or the cloud.

**Cloud** — Every migration is deployed, the last three on 2026-12-23. Checked afterwards: functions, access rights, unchanged row counts, refusal without a session (first two), and the scheduled push job. Signed-in reading works in the app. Not checked: signed-in changes.

**Next** — The user is testing on two emulators, started at their request on 2026-12-23. The remaining device checks are in the [backlog](BACKLOG.md).
