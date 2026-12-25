# QuestHold rules

[BRIEF](BRIEF.md) maps tasks to files: use it instead of exploring. [STATUS](STATUS.md) has the current work. Read [SPEC](SPEC.md), an index of the rules in `spec/`, for what the app should do and [DEVELOPMENT](docs/DEVELOPMENT.md) for setup, only when needed. Work in English. New user instructions take priority.

Speed and UX come before stability. Make the main path work first and pick the simplest option that feels good. Ask first only when a choice is expensive to undo.

## Every request

**Delegate every request to a subagent** instead of doing it directly in the main session. The subagent does all the steps below itself and does not delegate further. The main session passes on the full request, asks the user whatever needs a yes, and relays the report. Questions that need no change are answered directly.

1. `.\q start <name>` makes `feature/<name>` from `dev`. A tweak of an earlier request uses the same name again.
2. Write the change. Do not compile it: GitHub Actions does that on release. Run `.\q compile` only when the user asks to run the app in the emulator. No tests, screens, pictures or APK builds unless the user asks.
3. If it needs SQL, deploy the migration without asking: `.\scripts\Database.ps1 <migration name>` previews it, `-Apply` deploys it.
4. `git add` your files, then `.\q ship "What changed for the user"` commits, raises the version, tags and pushes. Push every commit on every branch.
5. `.\q finish` merges into `dev`, without asking. Report in at most three sentences.

Never commit directly to `dev` or `main`. Keep merged branches. Undo with `git revert`.

## Release

**Merge into `main` only when the user says so**, every time. “Deploy”, “release” and “merge to main” mean the same. Do not offer it. `.\q release` pushes `dev` to `main`, GitHub Actions publishes the version and Obtainium installs it. Then stop: do not wait for the release or watch it. The user says if it fails.

## Wait for a yes

- Merging into `main`
- Changing a rule or permission in [SPEC](SPEC.md) or `spec/`: describe it in one sentence first
- Force push, or deleting a remote branch, tag or release
- Deleting credentials, signing keys, Git history or uncommitted work

## Always

- App data is disposable until the user says the app has users. Changes and migrations may delete or rewrite it without asking. Say what was lost.
- Preserve access checks. Do not redesign the encryption for now.
- Preserve others’ changes and stage only your own. Other agents may share the folder, so run one Gradle command at a time.
- Keep credentials and service keys out of Git.
- No ADB on the user’s phone. The emulator is signed in to a cloud Hold with other people, so only look there unless the user says otherwise.
- Do not archive APKs or add to `checkpoints/`.
- When a file, RPC or convention changes, update its line in [BRIEF](BRIEF.md). Do not write history, test counts or progress into documents.

`.\q` lists all commands.
