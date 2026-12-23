# QuestHold backlog

Use [STATUS](STATUS.md) for the next task and [SPEC](SPEC.md) for expected behavior. Within a priority, start with small changes unless a dependency blocks a complete user journey. Remove finished items. Record any remaining checks separately.

## Complete the main flows

- Evaluate protected draft recovery after process death. Improve multimedia editing and apply the [UI rules](design/PLAN-UI.md) to member and invite forms.
- Make queued sends, failed uploads, pending keys and missing files understandable in both languages. Offer retry or recovery where possible. Handle unavailable sender devices and permanent loss.
- Review quick creation, calendar, archives, chat, administration, devices and notifications for missing actions. Complete localized errors, dates, plurals, time units and accessibility labels.

## Verify existing behavior

**Holds and devices**

- Check simultaneous claims on the last seat and limited invites in separate database sessions. Test role delegation, reordering, exclusions, bans, role deletion, departures, rejoining and stale offline actions.
- Exercise linking, history transfer, interrupted scans, restart, device removal during sync and upgrades. Check revocation stops delivery and removes inaccessible local data.

**Quests and obligations**

- Verify delegated creation, private visibility, lost roles, departed participants, archive navigation and concurrent completion. Cover nonexclusive Take, giver cancellation, exact deadlines, late rewards, one penalty and self-grant prevention.
- Test renewal across zone changes, concurrent edits, offline periods and real notification delivery. Check redemption, expiry, disputes crossing expiry, 14-day decisions, retry settings and state restoration.
- Check immediate and delayed penalty starts, cancellation races, immutable reasons, shortening and links between visible quests and outcomes.

**Chat and files**

- Exercise older-page search, pins, replies, originals, selection, reactions, typing and audience persistence. Check leaks through previews, notifications, results and receipts. Verify Keeper inspection and read markers.
- Check events and reminders across edits and deletion, including restricted placeholders and navigation. Verify background history transfers, pending keys, retries and role changes across linked devices.
- Verify download and recovery permissions in cloud and relay. Test interrupted uploads, multiple sender devices, expired files, loss of access, cached media and sound removal, metadata, previews and Storage cleanup.

**Android and notifications**

- Run two-device journeys and three-device pairing. Check real FCM, duplicate local alerts, reboot, upgrades, battery restrictions, permission prompts and overlapping rules across Holds.
- Test periodic, pre-deadline, persistent and overdue reminders, remote sounds, looping, mute restoration and cancellation. Check camera, keyboard, rotation, uploads, background timers, large lists and [visual acceptance](design/PLAN-UI.md).

## Recovery and release

- Preserve send order and deduplicate retries after reconnect. Test restart, stale access, conflicts and prolonged disconnection. Expand the offline queue and implement encrypted Room storage, incremental sync, active-view Realtime and durable WorkManager retries.
- Review key rotation after membership, ban and device changes, obsolete keys, legacy formats and custom encryption. Review backend permissions, unattended schedules, FCM refresh, stale tokens and outages.
- Measure contention, indexes, free-tier usage, traffic, battery, database growth and load. Clean expired and orphaned data.
- Before release, run JVM integration and current SQL suites. Review security, backups, logs, debug paths, licenses, dependencies and APK size. Verify release signing, upgrades and migrations. Document installation and recovery.
- Resolve [open decisions](AMBIGUITIES.md) together after independent work. Phone verification precedes the later Google Play release.
