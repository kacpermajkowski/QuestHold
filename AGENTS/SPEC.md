# Ganek product rules

What the user decided and the code alone does not explain. Undecided points are in the [backlog](BACKLOG.md).

The files below are optional. Open only the one for the feature you are changing, and none if the task does not depend on the rules.

- [Houses](spec/holds.md) — Linking devices, seats, invites, returning members.
- [Permissions](spec/permissions.md) — Host, Default, custom roles, delegated rights, read-only chat.
- [Quests](spec/quests.md) — Who sees, edits and completes one, volunteers, undo, overdue, handover, repeating.
- [Chat](spec/chat.md) — Audience of a message, read receipts, recordings, history for new members.
- [Introduction](spec/introduction.md) — The first start: profile, notifications, practice and the first House.
- [Guides](spec/guides.md) — Tips on the real screens the first time a place is opened.
- [Notifications](spec/notifications.md) — Who gets reminders and notifications, and who chooses them.
- [Board](spec/board.md) — People bar, the tabs Quests, Calendar, Given and Archive, adding, dragging.
- [Interface](spec/interface.md) — Look, colors, accessibility, loading, confirmations, Back, the quest form.

## Every feature

- The one exception to encryption is a report from “Help improve Ganek”, for now. It leaves the phone only when the person taps Send, only the maker of Ganek can read it, and it is deleted after 30 days. Its logs never hold titles, messages, names, photos, keys or invite codes.
- The server never gets titles or text, and push only says that something changed. The server rechecks access for every queued change and accepts it once. Lost access removes the local data.
