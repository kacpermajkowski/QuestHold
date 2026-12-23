# QuestHold · v0.8.27

Branch `docs/bloat-audit`, from `codex/holds` · APKs in `app/build/outputs/apk/debug/` · Latest migration `202612230002_offline_admin.sql`

**Current work** — None claimed.

**Last app change** — The [refactoring plan](REFACTOR.md) and the remaining [specification](SPEC.md) gaps are implemented.

- Hold administration queues offline. The server applies each command once, rechecks access and rejects it if the replaced value has changed.
- Quest forms and chat drafts return after the system closes the app. They stay in the encrypted vault.
- Queued messages show their text. If the audience's keys change while a message waits, the app encrypts it again for the same role. Rejected messages can return to the composer.
- Rejected changes name the action, Hold and reason. Entries with a queued action are marked and locked.
- Failed uploads show the reason and can be retried. Uploads continue when leaving the chat.
- Confirmations explain the effect of obligations, cancellations, deletion, leaving, bans and transfers. Unlinking warns when one device remains.
- Persistent reminders return silently after being swiped away on Android 14 and later.
- Completing a quest is the first control in its row. Taking it is in the details. Overdue quests show a clock. Obligation actions are stacked.
- Chat returns to its last position in each Hold, also after leaving the app.
- Dates and durations follow the selected language. TalkBack can reveal restricted messages for the Keeper by role name.

**Verification** — 115 JVM tests, including integration, pass against the local relay. All ten SQL suites and the debug build pass. The new [rules suite](tests/rules.mjs) covers specified behavior that had no direct test, including refusing a revoked device on every endpoint. Without the last two migrations, 112 of the 115 JVM tests pass. The other three test what the migrations add. The app then loads full lists, keeps cached files and sends administration directly. Nothing in this version has run on a device. Real push, cloud load, TalkBack, layouts and concurrent database sessions are unverified.

**Simultaneous actions** — Reviewed in code only. Joins, approvals, administration, quest actions and settlement lock the Hold before reading its state, so the last seat, a limited invite and the first completion are decided one at a time. `qh_dispatch` can deadlock with an action because it locks several Holds in one transaction. PostgREST reports a deadlock as HTTP 500, which keeps a queued action for retry, and its job ID prevents applying it twice.

**Specification** — No unimplemented requirement is known. Phone verification is deferred until before Google Play, as specified. [Open decisions](AMBIGUITIES.md) keep their current behavior. What remains needs a device, the cloud or separate database sessions.

**Cloud** — All migrations are deployed, the last two on 2026-12-23. Checked afterwards: functions, access rights, unchanged row counts, refusal without a session, and the scheduled push job. Not checked: signed-in requests from the app.

**Next** — Device checks are postponed at the user’s request (2026-12-23) and stay unverified in the [backlog](BACKLOG.md). With approval to use Docker and download a Postgres image, test simultaneous actions in separate database sessions.
