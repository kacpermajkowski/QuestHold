# QuestHold · v0.8.26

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
- Dates and durations follow the selected language. TalkBack can reveal restricted messages for the Keeper by role name.

**Verification** — 114 JVM tests, including integration, pass against the local relay. All nine SQL suites and the debug build pass. Without the latest migration, only the test for queued administration fails, so the app still works with the previous schema. Nothing in this version has run on a device. Real push, cloud load, TalkBack, layouts and concurrent database sessions are unverified.

**Not deployed** — `202612230001_polling.sql` and `202612230002_offline_admin.sql` are not in the cloud. Until then the cloud server sends full lists, and conflicting offline administration is not detected.

**Next** — With approval, deploy both migrations in order. Then run the [device checks](BACKLOG.md), starting with the changes above.
