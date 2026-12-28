# Ganek rules

**Project status: ACTIVE DEVELOPMENT** (only the user changes this)

Rules marked ⚡ apply only under this status. Under any other, compile and test before merging into `dev`, keep user data and compatibility, and ask the user before deploying a migration or merging into `dev`. All other rules always apply.

[BRIEF](AGENTS/BRIEF.md) maps tasks to files: use it instead of exploring. Open [SPEC](AGENTS/SPEC.md) (what the app should do) and [DEVELOPMENT](AGENTS/DEVELOPMENT.md) (setup) only when needed. Work in English.

For UI previews use [`.\q preview`](AGENTS/BRIEF.md#previews).

⚡ Speed and UX come before stability: make the main path work first and pick the simplest option that feels good. Ask only when a choice is expensive to undo.

## Every request

**Delegate every change to a subagent** with a prompt of a few short sentences: what the user asked and what it can’t know. It does the steps below itself and does not delegate further. The main session answers plain questions, asks the user for any yes, and relays the report.

1. `.\q start <name>` makes `feature/<name>` from `dev`. A tweak of an earlier request reuses its name.
2. Write the change. You may write regular JUnit tests in `app/src/test` and run them with `.\q test`, or together with the APK in `.\q build`. ⚡ **No manual testing** (emulator, screens, tapping through the app) unless the user asks. Never improvise test scripts outside the framework.
3. ⚡ Deploy any migration without asking: `.\scripts\Database.ps1 <migration name>` previews it, `-Apply` deploys it.
4. `git add` only your own files, then `.\q ship "What changed for the user"` commits, raises the version, tags and pushes. Versions follow [SemVer](https://semver.org), so add the part after the message: `major` for an incompatible change (older app versions must update, or data is deleted), `minor` for new functionality that stays compatible, `patch` (default) for compatible fixes and small tweaks. Pick it yourself by these rules without asking, including for 1.0.0.
5. ⚡ `.\q finish` merges into `dev` without asking. If you deployed a migration or an Edge Function, run `.\q release` right after it, also without asking, and do not wait for or watch the release. Report in at most three sentences.

Never commit directly to `dev` or `main`. Keep merged branches. Undo with `git revert`.

## Wait for a yes

- Merging into `main` in every case except after a server deploy (step 5). “Deploy” and “release” mean the same. Do not offer it. On a yes run `.\q release`, then stop: do not wait for the release or watch it.
- Changing a rule or permission in [SPEC](AGENTS/SPEC.md) or `AGENTS/spec/`: describe it in one sentence first
- Force push, or deleting a remote branch, tag or release
- Deleting credentials, signing keys, Git history or uncommitted work

## Always

- ⚡ Spend no tokens on legacy support or workarounds for it. Delete old code completely, and let migrations delete old data instead of converting it. Say what was lost.
- Preserve access checks. Do not redesign the encryption for now.
- Other agents may share the folder: preserve their changes and run one Gradle command at a time.
- Keep credentials and service keys out of Git.
- No ADB on the user’s phone. The emulator is signed in to a cloud Hold with other people, so only look there unless the user says otherwise.
- When a file, RPC or convention changes, update its line in [BRIEF](AGENTS/BRIEF.md). Do not write history, test counts or progress into documents.
