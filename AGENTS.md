# QuestHold handoff

Read [STATUS.md](STATUS.md) for the current checkpoint, work in progress, next tasks and verification. [SPEC.md](SPEC.md) consolidates the original requirements and user corrections. Later user messages take priority.

- Work in English. Ship usable features first, then improve UI, test normal flows, handle edge cases and test them. Encryption redesign is secondary. Preserve existing access checks.
- **Do not start emulators or ADB.** Avoid launch, review and package scripts. Use the local checks below. Keep device-only work marked unverified.
- Two agents may share this checkout. Run `.\q check` and inspect the relevant diff first. Record your task and files in STATUS before editing. Pick separate files, preserve other changes and stage only your own paths or hunks. Coordinate version bumps, builds, tags and migrations. Gradle output, logs and APK archives are shared.
- Follow [design/PLAN-UI.md](design/PLAN-UI.md). Keep interactions compact, easy to reach and bilingual. Log unresolved product questions in [AMBIGUITIES.md](AMBIGUITIES.md) for a single later review. Continue independent work.
- Update STATUS at handoff with changed behavior, tests actually run, unfinished work and next step. Keep older checkpoint details in [MVP.md](MVP.md). [BACKLOG.md](BACKLOG.md) includes verification tasks for features that already exist.

## Short PowerShell commands

| Command | Use |
|---|---|
| `.\q status` or `.\q check` | Read progress with live Git status or check the diff |
| `.\q find "pattern"` or `.\q read EntryView 80 110` | Locate code or read a range |
| `.\q sql all` or `.\q sql game` | All six local PGlite suites or one of holds, devices, game, alerts, chat, storage |
| `.\q integration` | Full JVM suite with loopback database |
| `.\q build` | Offline build and JVM tests excluding integration |
| `.\q archive <version>` | Check signatures and archive the three APKs once |

Use one build at a time. Check `.tools/integration.log` and `.tools/build.log` on failure. Each app checkpoint has a Git tag, tracked SHA256SUMS.txt and ignored APKs in `checkpoints/<version>/`. Keep credentials and service keys out of Git.
