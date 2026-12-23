# QuestHold · v0.8.37

Branch `docs/bloat-audit`, from `codex/holds` · APKs in `app/build/outputs/apk/debug/` · Latest migration `202612230004_lost_keys.sql`, deployed

**Current work** — None claimed.

**Audience in v0.8.37** — Holding Send opens [the audience](app/src/main/java/app/questhold/Audience.kt) above the button: each role with its color and members, then the entire Hold. Sliding to a row and letting go chooses it, or the finger lifts and taps. Choosing never sends. The row above the message field is gone.

- While the audience is a role, “Only: role” stays in the field. Tapping it opens the choice, and its ✕ returns to the entire Hold. Replies and edits show it locked.
- The same works on Send while recording. TalkBack has the choice as a long press. A hint appears above the field until the panel was opened once.
- The list adds “+ Keeper” to roles the Keeper is not in, because the Keeper can open those messages. Without other roles the panel says how to add one.
- The screen test covers choosing by sliding, sending to a role and returning to the entire Hold. On emulator A the panel opened above the keyboard. That Hold has no roles, so choosing one was not checked on a device.

**Voice in v0.8.36** — Touching the microphone opens it up and down. Dragging down records, dragging up dictates. A tap leaves both choices open, and TalkBack offers them as actions.

- [Recording](app/src/main/java/app/questhold/Voice.kt) replaces the message field with a live level display, time, discard, pause and send. It pauses when the person leaves the app or a call takes the sound, and stops at 15 minutes.
- A recording is its own message with a player in the bubble. The server is unchanged: length and levels travel inside the encrypted message. Versions before 0.8.36 show it as a file, and their recordings get the new player here. If the upload fails, the recording waits above the field with Retry. It is lost if the app closes first.
- [Dictation](app/src/main/java/app/questhold/Dictation.kt) writes words into the field during speech and keeps text typed before or meanwhile. It uses on-device recognition when the phone has the language. Otherwise it uses the phone’s speech service and says that audio may go online. It ends after four silent rounds, about 40 seconds on the emulator.
- Checked on emulator A: opening, recording, pause, discard, starting dictation in Polish, stopping it and its end after silence. The screen test covers sending and recognized words with a simulated microphone and recognizer. The user’s phone has since sent recordings and a longer Polish message to the test Hold. Playback was not checked.

**Notification button in v0.8.35** — “Enable notifications” disappears as soon as they are allowed, in the profile and in the quest form. Before, it stayed until the screen was opened again. If Android no longer shows the permission dialog, the button opens the notification settings. Allowing was checked with the real dialog on emulator A. The settings path was not checked.

**QR scanner in v0.8.34** — Joining a Hold and adding a device open [our own scanner](app/src/main/java/app/questhold/Scanner.kt), upright and in the app’s style. It has a flashlight button, ignores codes of the wrong kind with a message, and explains missing camera access. The library’s sideways screen is gone. Checked with a live camera picture on emulator A and in `.\q screens`. Reading a real QR code was not checked.

**Phone install** — v0.8.33 was installed fresh, later updated up to v0.8.37. v0.8.33 opened without a crash on a Galaxy S21 with Android 15, over wireless debugging. Nothing else was checked there.

**Unreadable replies fixed in v0.8.33** — A reply could stay on “Waiting for the key” forever. Seen between the two emulators.

- Cause: one device lost its encryption session and opened a new one. The other read the new message first and an older one after it, which made the old session current again, so its replies used a session that no longer existed. Packet headers from the cloud and a test confirm this. How the emulator lost its session is not confirmed. Starting from an older snapshot is likely.
- Reading older messages no longer changes the session used for replies.
- A device discards a packet it cannot open (`lost`). Devices with access share the key again, and the sender opens a new session. The migration was deployed on 23 December 2026. The function matches the file, and access rights and row counts did not change.
- On the emulators, the locked message opened on A after an app restart and B showed it as read. New replies after the recovery were not sent there. The integration test covers them.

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

**Verification** — 134 JVM tests, including integration, pass against the local relay. All ten SQL suites and the debug build pass. `.\q screens` opens the real app without a device, fills a Hold and saves about 30 [screens](app/src/test/java/app/questhold/ScreenTest.kt) to `.tools/screens`. Reviewed in Polish at 360 dp with 100% and 200% text in the light theme, and in English at 320 dp in the dark theme. The tour does not show the keyboard, system bars, pickers, media or offline states. The shortening dialog renders only at 320 dp, because a Material text field in a dialog never settles in this test environment on wider screens. One test compares the predicted result of every quest, reward and penalty action with the server. `.\q screens en-instant` holds the connection and checks completing, adding, refusal and chat in the real screens. On two Android 13 emulators, signed in to the cloud, v0.8.29 opened the Hold that crashed, its quest details, and empty rewards, penalties and archive. Rewards, penalties and archived entries with data, real push, cloud load, TalkBack and physical phones are unverified.

**Simultaneous actions** — [Parallel sessions](tests/concurrency.mjs) in real Postgres 17 confirm one winner for the last seat, limited invites, first completion, edits and administration. Retries run once and deadlines settle once. In one forced order the push job made Postgres cancel a person’s action. `202612230003_dispatch.sql` fixes this by skipping Holds in use.

**Specification** — No unimplemented requirement is known. Phone verification is deferred until before Google Play, as specified. [Open decisions](AMBIGUITIES.md) keep their current behavior. What remains needs a device or the cloud.

**Cloud** — Every migration is deployed, the last three on 2026-12-23. Checked afterwards: functions, access rights, unchanged row counts, refusal without a session (first two), and the scheduled push job. Signed-in reading works in the app. Not checked: signed-in changes.

**Next** — The user is testing on two emulators, started at their request on 2026-12-23. The remaining device checks are in the [backlog](BACKLOG.md).
