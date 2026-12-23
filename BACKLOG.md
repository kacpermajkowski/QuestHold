# QuestHold backlog

[STATUS](STATUS.md) has the next task, [SPEC](SPEC.md) the expected behavior. Remove finished items.

## Check on devices

Automated tests cover the logic of most items. These need real devices, two of them for sharing and three for linking. The user postponed systematic phone checks on 2026-12-23.

**Recent changes**

- Open the board, each of its columns and views, and the chat after a tab change, a return to the app, a restart and offline. The last content must appear at once, without a loading bar, also with a long chat and several Holds.
- Use the board with many people, quests, rewards and penalties at 320 dp and with large text. Type a quest in each column. Switch the kind in the form. Open entries from notifications and chat.
- Drag a quest to a person, a day and the edge of a long people bar, and drop it nowhere. Move one with TalkBack. Hand over an overdue quest with a penalty and undo it.
- Start rewards and penalties in all three ways, also without an end, as the giver, the recipient and the Keeper.
- Hold Send to choose a role, also with many roles. The test Hold has none.
- Play a voice message on another phone. Record during a call and without a connection. Dictate in Polish and English, with pauses, while editing and offline.
- Scan a real QR invite and a device code. Open notification settings from “Enable notifications” after a refusal.
- Reply in both directions after a lost key was recovered.
- Use the forms with the keyboard open, the unit menu in duration fields, and the Shorten penalty dialog at 360 dp and wider.

**Holds and devices**

- Delegate, reorder and delete roles. Try exclusions, bans, departures and rejoining.
- Link a device, interrupt a scan, transfer history, upgrade and remove a device during sync. Revocation must stop delivery and remove local data.

**Quests and obligations**

- Delegated creation, private visibility, lost roles, departed people, Take, exact deadlines and late rewards.
- Renewal across a time zone change. Redemption, expiry, objections, 14-day decisions and penalty timers.

**Chat and files**

- Older-page search, pins, quotes, reactions, typing and read markers, including Keeper inspection. Nothing restricted may appear in previews, notifications or results.
- Interrupt uploads, exceed 8 MB, deny the microphone and leave during an upload. Request expired files from several sender devices.

**Android**

- Close the app from the system with a quest form and a chat draft open. Work offline, change roles from another device, then reconnect. Check the queue and refusal reasons.
- Real push, reboot, battery limits and every reminder type, including looping, muting and swiping away persistent ones on Android 14 and later.
- TalkBack, rotation, large lists and the [visual checks](design/PLAN-UI.md).

## Before release

- Review key rotation after membership and device changes, custom encryption, backend permissions, stale push tokens and outages.
- Measure load, indexes, free-tier usage, battery and database growth. Move to Room, WorkManager, Realtime or incremental sync only if the results justify it.
- Review security, backups, logs, debug paths, licenses, dependencies and APK size. Verify signing, upgrades and migrations.
- Settle the [open questions](AMBIGUITIES.md) with the user. Add phone verification before Google Play.
