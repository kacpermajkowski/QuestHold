# QuestHold product rules

What the user decided and the code alone does not explain. Undecided points are in the [backlog](BACKLOG.md).

The files below are optional. Open only the one for the feature you are changing, and none if the task does not depend on the rules.

- [Holds](spec/holds.md) — Linking devices, seats, invites, returning members.
- [Permissions](spec/permissions.md) — Keeper, Default, custom roles, delegated rights, read-only chat.
- [Quests](spec/quests.md) — Who sees, edits and completes one, volunteers, undo, overdue, handover, repeating.
- [Rewards and penalties](spec/rewards-and-penalties.md) — Who starts and ends one, duration, review and objection.
- [Chat](spec/chat.md) — Audience of a message, read receipts, recordings, history for new members.
- [Notifications](spec/notifications.md) — Who gets reminders and notifications, and who chooses them.
- [Board](spec/board.md) — Sections, people bar, day, month and list views, adding, dragging.
- [Interface](spec/interface.md) — Look, colors, accessibility, loading, confirmations, Back, the entry form.

## Every feature

- The server never gets titles or text, and push only says that something changed. The server rechecks access for every queued change and accepts it once. Lost access removes the local data.
