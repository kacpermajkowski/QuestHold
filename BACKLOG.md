# QuestHold backlog

Use [STATUS](STATUS.md) for the next task and [SPEC](SPEC.md) for expected behavior. Within a priority, start with small changes unless a dependency blocks a complete user journey. Remove finished items. Record any remaining checks separately.

## Check v0.8.37 on devices

Postponed by the user on 2026-12-23.

- Close the app from the system while a quest form and a chat draft are open. Check both return, and that a lost role or Hold removes them.
- Send messages, complete quests and change roles offline. Change the audience from another device before reconnecting. Check the queue, rejection reasons and returning a message to the composer.
- Interrupt uploads, exceed 8 MB and deny the microphone. Leave the chat during an upload. Check retry.
- Choose a role by holding Send, also with many roles, at 200% text and with TalkBack.
- Record, send and play a voice message between two phones, also with a call coming in and without a connection. Dictate in Polish and English, with pauses, while editing and offline.
- Swipe away persistent reminders on Android 14 and later. Check they return silently, and that muting and closing the quest still remove them.
- Review the new confirmations and labels in both languages at 320–412 dp and 200% text. Check the Keeper action and role colors with TalkBack.
- Check the redesigned forms with the keyboard open, the unit menu in duration fields and the Shorten penalty dialog at 360 dp and wider.
- Switch between Holds and leave the app while reading older messages, quests and rewards. Check every list returns to its place. Check five quests fit on 360 × 800 dp.

## Verify existing behavior

**Holds and devices**

- Test role delegation, reordering, exclusions, bans, role deletion, departures, rejoining and stale offline actions.
- Exercise linking, history transfer, interrupted scans, restart, device removal during sync and upgrades. Check revocation stops delivery and removes inaccessible local data.

**Quests and obligations**

- Verify delegated creation, private visibility, lost roles, departed participants, and archive navigation. Cover nonexclusive Take, giver cancellation, exact deadlines, late rewards, one penalty and self-grant prevention.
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

- Preserve send order and deduplicate retries after reconnect. Test restart, stale access, conflicts and prolonged disconnection. Implement encrypted Room storage, incremental sync, active-view Realtime and durable WorkManager retries.
- Review key rotation after membership, ban and device changes, obsolete keys, legacy formats and custom encryption. Review backend permissions, unattended schedules, FCM refresh, stale tokens and outages.
- Measure contention, indexes, free-tier usage, traffic, battery, database growth and load.
- Before release, run JVM integration and current SQL suites. Review security, backups, logs, debug paths, licenses, dependencies and APK size. Verify release signing, upgrades and migrations.
- Resolve [open decisions](AMBIGUITIES.md) together after independent work. Phone verification precedes the later Google Play release.
