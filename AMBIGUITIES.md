# QuestHold open questions

Each keeps its current behavior until the user decides.

- **Pending role requests.** If the inviter loses authority after a request was sent, only the Keeper can approve the requested role. Should reviewers be able to admit the person with Default alone?
- **Permission defaults.** The [defaults](UPRAWNIENIA.md) and the limits of delegation were proposed and built. No approval is recorded. This includes everyone being able to give penalties. Are they right?
- **Signal scope.** Private threads, calls, disappearing messages and view-once media are not built. Does the first APK release need any of them?
- **Personal quests.** Self-assigned quests give no reward or penalty, also when someone else is named as giver. Should they allow a deliberately chosen deadline penalty?
- **Keeper visibility.** The Keeper needs three taps to open messages for a role, even as a member of it. Should membership open them at once?
- **History after deletion.** Chat keeps the original event and its encrypted revision after a quest or penalty is deleted. Both the old and the latest audience rules must allow access. Should deletion purge it and leave a generic notice?
- **Rejected edits to a deleted quest.** The app cannot tell a deleted quest from a hidden one, so it removes the saved edit in both cases. Should the server report deletions so the author can reuse the text?
