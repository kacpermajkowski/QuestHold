# QuestHold · v0.8.28

Branch `docs/bloat-audit`, from `codex/holds` · APKs in `app/build/outputs/apk/debug/` · Latest migration `202612230003_dispatch.sql`

**Current work** — None claimed.

**Last app change** — A review of the real screens led to a redesign of the weak ones. Behavior, permissions and server calls are unchanged.

- Open quests have an outlined tick. The filled one looked finished. The due time, people and volunteers share one line under the title.
- The usual views sit above every list. Rewards and penalties keep the rarer ones behind an icon. Their rows hold the countdown and one action.
- Details list facts first, then ranked actions. Fill marks the main one, tone the useful ones and plain text the rare or destructive ones. Shortening a penalty opens a dialog.
- Durations and reminders take minutes, hours or days. Stored values stay in minutes.
- More options and Reminders open in place and say what they hold. An empty list offers the first entry.
- Roles, members, invitations and requests share one row layout. Roles say how priority works. Members no longer repeat the default role.
- The header shows the Hold’s icon. The profile has a language choice. Fields, buttons and headings look the same everywhere.
- Dark dialogs and menus no longer use Material purple. At 200% text, icons no longer cover names, initials stay in their circles and labels wrap between words.

**Verification** — 118 JVM tests, including integration, pass against the local relay. All ten SQL suites and the debug build pass. `.\q screens` opens the real app without a device, fills a Hold and saves about 30 [screens](app/src/test/java/app/questhold/ScreenTest.kt) to `.tools/screens`. Reviewed in Polish at 360 dp with 100% and 200% text in the light theme, and in English at 320 dp in the dark theme. The tour does not show the keyboard, system bars, pickers, media or offline states. The shortening dialog renders only at 320 dp, because a Material text field in a dialog never settles in this test environment on wider screens. Nothing in this version has run on a device. Real push, cloud load and TalkBack are unverified.

**Simultaneous actions** — [Parallel sessions](tests/concurrency.mjs) in real Postgres 17 confirm one winner for the last seat, limited invites, first completion, edits and administration. Retries run once and deadlines settle once. In one forced order the push job made Postgres cancel a person’s action. `202612230003_dispatch.sql` fixes this by skipping Holds in use.

**Specification** — No unimplemented requirement is known. Phone verification is deferred until before Google Play, as specified. [Open decisions](AMBIGUITIES.md) keep their current behavior. What remains needs a device or the cloud.

**Cloud** — Every migration except `202612230003_dispatch.sql` is deployed, the last two on 2026-12-23. Checked afterwards: functions, access rights, unchanged row counts, refusal without a session, and the scheduled push job. Not checked: signed-in requests from the app.

**Next** — Device checks are postponed at the user’s request (2026-12-23) and stay unverified in the [backlog](BACKLOG.md). With approval, deploy `202612230003_dispatch.sql`.
