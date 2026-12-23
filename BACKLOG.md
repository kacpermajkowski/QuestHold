# QuestHold detailed backlog

Detailed inventory from the progress report. Use [MVP.md](MVP.md) for execution order. Items include verification of existing code.

## Identity and Holds
- [x] Verify three-device authorization, restart recovery, ticket expiry and cancellation with JVM and SQL tests.
- [ ] Verify QR scanning, interruption and identity preservation across upgrades on Android.
- [ ] Transfer history to new devices, revoke during sync, stop delivery and purge protected local data.
- [x] Verify 1,024 members including Keeper, 256 invitations and failed join rollback locally with `.\q sql holds`.
- [ ] Verify simultaneous claims on the final seat and limited-use invites with separate database sessions.
- [ ] Exercise the full permission matrix, delegation, reordering, blacklist joins, live updates and stale offline actions.
- [ ] Handle deleted roles in quests, invitations and messages, departures and rejoining.

## Quests and obligations
- [ ] Validate configuration combinations, delegated creation, private visibility, lost roles, departed givers and assignees.
- [ ] Check concurrent completion, nonexclusive Take, giver cancellation without consequences, exact deadline, late reward exclusion, one penalty, self-grant prevention.
- [x] Add archive search, outcome filters and local month groups for quests and obligations.
- [ ] Improve multimedia editing and verify history navigation with large archives on Android.
- [x] Local database checks for interval bounds, month ends, leap days, DST, fixed and after-close renewal, late and failed outcomes and regenerated reminders.
- [ ] Check zone changes, concurrent and offline renewal and real notification delivery for repeated quests.
- [ ] Verify redemption versus expiry, disputes crossing expiry, 14-day resolution, state restoration and retry settings.
- [ ] Verify immediate giver starts, delayed receiver starts, cancellation races, immutable descriptions, shortening only and links to source quests.

## Chat
- [ ] Navigate multiple pins, replies and originals, search older pages, expand reactions, selection and contextual actions.
- [x] Verify merged receipts across three linked devices, Keeper read markers and rejection of stale revisions in the local integration suite.
- [ ] Check queued and failed messages, preserve order on reconnect, test typing, background reads and Hold-specific audience persistence.
- [ ] Check previews, replies, results, notifications and pins for leaks, Keeper inspection sessions, indicators and receipt details.
- [ ] Persist creation, lost reward, penalty, completion, cancellation, failure and custom reminders across edits and deletion. Include restricted placeholders and entry navigation.

## Encryption and attachments
- [ ] Automate role history handoff in background, show pending keys, retry interrupted transfers and handle unavailable source devices.
- [ ] Verify rotation on role, blacklist and device changes, obsolete key removal, mixed device histories and legacy formats. Review custom crypto.
- [ ] Enforce parent visibility for downloads and recovery in cloud and relay. Purge inaccessible cached media and sounds.
- [ ] Recover expired files from multiple sender devices, show waiting and permanent loss, retry interrupted uploads.
- [ ] Review 8 MB cap and storage costs, add compression, thumbnails, GIF, audio, video and file previews, downloads and metadata protection. Verify Storage lifecycle.

## Notifications
- [ ] Check closed app, reboot, battery restrictions, upgrade and permission onboarding.
- [ ] Exercise overlapping rules and Holds, immediate periodic and pre-deadline alerts, remote sounds, looping disabled by default and 15-minute mute restoration.
- [ ] Retain actionable overdue alerts, clear terminal or inaccessible ones, deduplicate local and FCM delivery, check Android persistence restrictions.

## Sync and backend
- [ ] Migrate encrypted snapshots to Room, implement incremental updates, active-view Realtime and durable WorkManager retries.
- [ ] Expand offline queue, persist across restarts, deduplicate retries, explain conflicts and reconcile changed access after extended disconnection across devices.
- [ ] Review all resource permissions, schedules without clients, FCM refresh, stale tokens, revocation and outage handling.
- [ ] Measure indexes, concurrency, storage, database growth, traffic, battery and Realtime limits on free tier. Clean expired and orphaned data.

## Design and language
- [x] Add searchable large member and role pickers, a single editing header, draft discard protection and quick deadlines for entry creation.
- [x] Retain in-memory entry drafts in the account ViewModel and unit test scope and revision checks.
- [x] Apply and unit test discard protection while an edit is waiting for access checks. Add an explicit action to reload a conflicting revision.
- [ ] Check rotation, upload interruptions, conflict dialogs and keyboard focus on Android. Evaluate protected recovery after process death.
- [ ] Apply [design plan](design/PLAN-UI.md) to Hold switcher, feed, quick and advanced creation, calendar, obligations, archives, chat, previews, reminders, roles, permissions, members, invites and devices.
- [ ] Replace generic styling, unify spacing, type, icons and menus, reduce scrolling, taps and redundant labels. Refine hierarchy, feedback, transitions, empty, loading and error states.
- [ ] Complete English and Polish UI, errors, dates, time units, plurals, notifications and events. Check long strings.
- [ ] Verify themes, small and large displays, orientation, font scaling, keyboard, touch targets and accessibility labels.

## Verification and release
- [ ] Run full JVM integration and current migration suites. Extend concurrency, permissions, encryption, history, file, sync, recurrence, reminder, dispute and load tests.
- [ ] Once ADB is explicitly authorized, exercise two-device journeys, three-device pairing, background FCM, sounds, reboot, camera, QR, recovery, live role changes, reconnect and visual checks.
- [ ] Review production security, debug paths, permissions, backups, logs, licenses and dependencies. Configure release signing, verify upgrades and migrations, optimize size, document installation and recovery and archive final APK.
- [ ] Keep phone verification and Google Play publication for the agreed later milestone. Track open scope in [AMBIGUITIES.md](AMBIGUITIES.md).
