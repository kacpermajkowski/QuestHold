# QuestHold MVP queue

PowerShell shortcuts from the repository root use `.\scripts\Dev.ps1` for offline JVM tests. Append `check` for Git checks, `build` for tests and APKs or `archive 0.8.8` to verify and preserve that version after building it. None starts ADB.

Use [the full backlog](BACKLOG.md) for acceptance details and [the approved design research](design/PLAN-UI.md) for every screen. Work top to bottom. Within each priority, S means a local change, M spans a flow and L crosses systems. Start with the smallest available change. Preserve privacy and permission checks throughout. Build checks accompany changes.

| Priority | S | M | L |
|---|---|---|---|
| 1. Rough feature coverage | Multiple loaded pins, reaction choices, reply navigation | Selection, pending sends, media playback, recovery status, older search and pins | Durable system events, authorized attachment recovery, automatic key history, incremental offline sync |
| 2. Core UX | Spacing, labels, icons, explicit audiences | Quick creation, feed, calendar, obligations, chat, administration, device flows | Consistent custom components, bilingual and accessible layouts |
| 3. Normal journeys | Unit checks | Current SQL and JVM integration, notifications | Cross-device cloud journeys and visual review when permitted |
| 4. New feature exceptions | Empty results, unavailable originals | Lost access, cache cleanup, missing files, retry states | Interrupted transfers, revoked devices, offline conflicts |
| 5. Exception tests | Boundary fixtures | Recovery, authorization and duplicate tests | Network loss and key redistribution across devices |
| 6. Exception UX | Localized errors | Waiting, retry and conflict actions | Accessible recovery across screens, themes and sizes |
| 7. Existing feature exceptions | Deadline and dispute boundaries | Deleted roles, departures, recurrence, Android lifecycle | Contention, large Holds, migration and performance tests |
| 8. Resolve ambiguities | Review [decision log](AMBIGUITIES.md) | Ask outstanding questions together after independent work | Implement and verify agreed choices |

Before distribution complete the release checks in BACKLOG.md. Keep ADB off until explicitly requested.

## Implementation notes for 0.8.8

- Loaded messages support multiple pins, reply navigation, text selection and 20 reactions. Search and pins beyond the loaded pages remain open.
- The outbox lists queued sends and edits. Failed queued items can be retried or discarded. Retry preserves the job ID.
- Audio and video use an in-memory player. Sender recovery checks after 5, 10, 20 and 40 second intervals while open. Recovered audio and video wait for a tap.
- Device verification is pending. Run `.\scripts\Sql.ps1 chat` for the focused SQL fixture.
