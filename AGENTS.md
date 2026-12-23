# QuestHold

**Start here, in this order:**

1. [BRIEF](BRIEF.md) — what the app is, which file does what, how a change travels. Read it instead of exploring the code.
2. [STATUS](STATUS.md) — active work, what is deployed, known traps.
3. [WORKFLOW](WORKFLOW.md) — how to branch, write, commit, migrate and release.

Then run `.\q check`, inspect the relevant diff and open only the files BRIEF names for your task. Work in English. New user instructions take priority.

- **Speed and UX come before stability.** Follow [WORKFLOW](WORKFLOW.md): write the change, migrate the cloud if needed, commit it as a new version, and continue with the next task.
- **One feature branch for each request**, with all its tweaks and fixes: `.\q start <name>`. When it is done, merge it into `dev` with `.\q finish`, without asking. Push every commit on every branch.
- **Merge into `main` only when the user says so**, with `.\q release`. GitHub Actions then publishes the version and Obtainium installs it. One request covers one release. Do not offer it after each change.
- **Build only before a release or when the user asks.** Until then, no Gradle, picture or emulator. Say that the change is not built. Do not use ADB on the user’s phone.
- **App data is disposable for now.** There are no actual users, so changes and migrations may delete or rewrite it without asking.
- **Commit actively.** Every finished change gets its own commit and version with `.\q ship`, which does not build.
- **Do not archive APKs.** Never add to `checkpoints/`. Mark versions with Git tags and use the APKs in `app/build/outputs/apk/debug/`.
- Before editing, claim the task and files with `.\q claim`. Preserve others’ changes and stage only your own work. Coordinate versions, builds, tags and migrations. Run one build at a time. Keep credentials and service keys out of Git.
- Finish usable flows before polish, normal tests and edge cases. Preserve access checks. Defer encryption redesign.
- Read only the relevant [requirements](SPEC.md), [permissions](UPRAWNIENIA.md) or [UI rules](design/PLAN-UI.md). Keep UI compact and bilingual.
- At handoff, replace your claim with changes, checks run, gaps and next step. Keep [backlog](BACKLOG.md) items separate from [open questions](AMBIGUITIES.md). Continue independent work before reviewing questions together.
- Keep [BRIEF](BRIEF.md) true. A commit that adds, renames or removes a file, RPC or convention also updates its row there.

Run `.\q` for help. WORKFLOW says when each command is allowed. When you repeat something by hand, add it to `q.ps1`. Logs are in `.tools/`.
