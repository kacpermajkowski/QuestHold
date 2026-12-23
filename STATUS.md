# QuestHold · v0.8.25

Branch `docs/bloat-audit`, from `codex/holds` · APKs in `app/build/outputs/apk/debug/` · Latest migration `202612140016_cancel_pairing.sql`

**Current work** — None claimed. All seven redundant-work cuts and the removal of APK archiving are committed after v0.8.25, without a new version or tag.

**Last app change** — Unchanged chat polls and device checks no longer rewrite the vault. Background sync no longer shortens the offline chat cache. Chat receipts are sent from one place, and the unused `RoleKeys` prototype is gone. Drafts still remain in memory only.

**Verification** — All 71 JVM tests (12 integration) and the debug build pass on this change. The six SQL suites last passed in the v0.8.25 review. No SQL has changed since. Device behavior, real push, cloud load and concurrent database sessions remain unverified.

**APK archiving stopped** — `.\q archive`, `.\q package` and `Checkpoint.ps1` are gone. The launchers use the last `.\q build` and compare APK hashes before installing. `TestLaunch.ps1` covers this with a fake ADB. It has not run on an emulator. All archived APKs were deleted. `checkpoints/` keeps only the checksums. Emulators for versions before 0.7.1 were removed.

**Next** — Complete the five [refactoring steps](REFACTOR.md) before new features, beginning with an offline quest edit rejected after restart. Resume the [backlog](BACKLOG.md) after the checks pass.
