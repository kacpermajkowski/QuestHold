# QuestHold

Work in English. Run `.\q check` and inspect the relevant diff first. Read [STATUS](STATUS.md) for active work. New user instructions take priority.

- **Do not start emulators or ADB.** Avoid launch and review scripts. Mark device checks unverified.
- **Do not archive APKs.** Never add to `checkpoints/`. Mark versions with Git tags and use the APKs in `app/build/outputs/apk/debug/`.
- Before editing, claim the task and files in STATUS. Preserve others’ changes and stage only your own work. Coordinate versions, builds, tags and migrations. Run one build at a time. Keep credentials and service keys out of Git.
- Finish usable flows before polish, normal tests and edge cases. Preserve access checks. Defer encryption redesign.
- Read only the relevant [requirements](SPEC.md), [permissions](UPRAWNIENIA.md) or [UI rules](design/PLAN-UI.md). Keep UI compact and bilingual.
- At handoff, replace your claim with changes, checks run, gaps and next step. Keep [backlog](BACKLOG.md) items separate from [open questions](AMBIGUITIES.md). Continue independent work before reviewing questions together.

Run `.\q` for help. Local checks include `.\q test`, `.\q integration`, `.\q sql all` and `.\q build`. Logs are in `.tools/`.
