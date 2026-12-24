# QuestHold backlog

Remove finished items.

## Open questions

The current behavior stays until the user decides.

- **Role requests** — If the inviter loses authority after a request was sent, only the Keeper can decide on it. Should reviewers be able to admit the person with Default alone?
- **Permission defaults** — The user has not confirmed the defaults and the limits of delegation, including that everyone can give penalties. Are they right?
- **Chat scope** — Does the first public release need private threads, calls, disappearing messages or view-once media?
- **Personal quests** — They give no reward or penalty, also when someone else is the giver. Should a deliberate deadline penalty be possible?
- **History after deletion** — Chat keeps the event and its encrypted revision after a quest or penalty is deleted. Only a penalty taken back by a handover leaves none. Should deletion purge it and leave a generic notice?
- **Edits to a deleted quest** — The app cannot tell a deleted quest from a hidden one, so it removes the saved edit. Should the server report deletions so the author can reuse the text?

## Known gaps

- Deleting a role, changing its permissions and editing Hold settings send no notification.
- The role list does not scroll during a drag. The emoji picker has no search.
- A reminder countdown left on screen goes below zero after the deadline.

## Before Google Play

- Check on real devices, which the user postponed: push, reboot, battery limits and reminders, device linking and revocation, offline work, voice and dictation, TalkBack, large text and 320 dp.
- Add phone verification.
- Review encryption and key rotation, server permissions, security, backups, logs, licenses and dependencies.
- Measure load, free-tier usage, battery and database growth. Change the architecture only if the results justify it.
