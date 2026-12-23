# QuestHold · v0.8.25

Branch `docs/bloat-audit`, from `codex/holds` · APKs in `app/build/outputs/apk/debug/` · Latest migration `202612140016_cancel_pairing.sql`

**Current work** — None claimed. Refactoring step 1 is committed after v0.8.25, without a new version, tag or migration.

**Last app change** — Rejected offline quests, rewards and penalties keep their content. Review them from the list, compare with the latest version, then save again or discard. Expired sessions no longer reject queued work. Text in an open form still remains in memory only.

**Verification** — All 79 JVM tests (17 integration) and the debug build pass on this change. The six SQL suites last passed in the v0.8.25 review. No SQL has changed since. Device behavior, real push, cloud load and concurrent database sessions remain unverified.

**APK archiving stopped** — `.\q archive`, `.\q package` and `Checkpoint.ps1` are gone. The launchers use the last `.\q build` and compare APK hashes before installing. `TestLaunch.ps1` covers this with a fake ADB. It has not run on an emulator. All archived APKs were deleted. `checkpoints/` keeps only the checksums. Emulators for versions before 0.7.1 were removed.

**Next** — Check the review screen on a device. Continue with [refactoring step 2](REFACTOR.md), binding actions to the intended Hold and audience. Resume the [backlog](BACKLOG.md) after the checks pass.
