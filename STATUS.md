# QuestHold progress

**Latest app checkpoint** · v0.8.25 on `codex/holds`. APKs in `checkpoints/0.8.25/`. This is a working candidate with device checks outstanding. No emulator or ADB runs. Read [SPEC.md](SPEC.md) and [AGENTS.md](AGENTS.md) before resuming.

## Current work

- Primary agent completed draft protection during access checks and conflict reloads. No active file claim at this checkpoint.
- For parallel work, record an agent name, task and files here. Check `.\q status` for uncommitted changes. Coordinate edits to shared screens, migrations and version files.

## Implemented paths

| Area | Where to start in app/src/main/java/app/questhold |
|---|---|
| Device linking, cancellation, revocation, offline queue | DeviceRepository, Transfer, Outbox |
| Holds, join preview, approvals and role permissions | Holds, InvitePhrase, RoleAccess, Permissions |
| Quests, archive search, editing and obligations | EntryView, EntryDraft, EntryPicker, EntrySearch, QuestDetails, Entries, Obligations |
| Chat, audience, receipts, search and events | ChatView, ChatReceipts, HistorySearch, HistoryTransfer, EventFeed |
| Media, recovery, local notifications and push | Media, AttachmentLinks, Playback, Reminders, ReminderSchedule |
| Navigation and shared UI | MainActivity, Design |

Backend code lives in `supabase/`. Latest local migration is `202612140016_cancel_pairing.sql`. No backend changes in v0.8.20–25. See [MVP.md](MVP.md) for per-version notes.

## Verified at v0.8.25

- `.\q integration` passed 69 JVM tests including 10 integration tests. `.\q build` passed the 59 non-integration tests and built three APKs. Signatures and archived SHA-256 sums checked.
- `.\q sql all` at v0.8.23 passed devices, holds, game, chat, alerts and storage against local PGlite. These fixtures do not verify live FCM delivery, cloud load or concurrent database sessions.
- No visual sign-off. Keyboard, layout, camera, media, real push delivery, background behavior, upgrades and accessibility need authorized device testing.

## Next independent tasks

1. **Editor and UX** · Drafts are in memory only. Evaluate protected recovery after process death. Check member and invite forms against the [UI plan](design/PLAN-UI.md).
2. **Sync and recovery** · Exercise queued chat after reconnect, stale permissions and media recovery across multiple sender devices. Improve pending and failed states in both languages.
3. **Data and release** · Check concurrent last-seat claims and quest completion. Track incremental sync, encrypted storage, key revocation, performance and release signing in [BACKLOG.md](BACKLOG.md).
4. Review [unresolved decisions](AMBIGUITIES.md) with the user only after completing independent work.
