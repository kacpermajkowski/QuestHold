# QuestHold

Work in English. Run `.\q check` and inspect the relevant diff first. Read [STATUS](STATUS.md) for active work. New user instructions take priority.

- **Speed and UX come before stability.** Follow [WORKFLOW](WORKFLOW.md): ship a small version, show a picture, continue without waiting for approval.
- **Implement features without a device.** Start an emulator, use ADB or upload to the phone (`.\q install`, launch and review scripts) only when the user asks for it in that request. One request covers one run or upload, not later versions. Do not offer it after each change. Mark device checks unverified.
- **Do not archive APKs.** Never add to `checkpoints/`. Mark versions with Git tags and use the APKs in `app/build/outputs/apk/debug/`.
- Before editing, claim the task and files with `.\q claim`. Preserve others’ changes and stage only your own work. Coordinate versions, builds, tags and migrations. Run one build at a time. Keep credentials and service keys out of Git.
- Finish usable flows before polish, normal tests and edge cases. Preserve access checks. Defer encryption redesign.
- Read only the relevant [requirements](SPEC.md), [permissions](UPRAWNIENIA.md) or [UI rules](design/PLAN-UI.md). Keep UI compact and bilingual.
- At handoff, replace your claim with changes, checks run, gaps and next step. Keep [backlog](BACKLOG.md) items separate from [open questions](AMBIGUITIES.md). Continue independent work before reviewing questions together.

Run `.\q` for help. WORKFLOW says which checks each change needs. When you repeat something by hand, add it to `q.ps1`. Logs are in `.tools/`.
