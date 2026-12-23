# From idea to change on the phone

New to the project? Read [BRIEF](BRIEF.md) first.

Speed and UX come first. Write the change, migrate the cloud if it needs it, commit it, and stop. **Build only when the user asks to deploy to the phone or emulator.**

## Every change

| Step | What |
|---|---|
| 1. Ask | The user sends one or two sentences or a screenshot. No specification needed. |
| 2. Claim | `.\q claim "task and files"` |
| 3. Write | Find the files in [BRIEF](BRIEF.md). Make the main path work first. Read the diff once. |
| 4. Migrate | If the change needs SQL: `.\q sql <suite>`, then `.\scripts\Database.ps1 <migration name> -Apply` deploys it to the cloud. No separate yes needed. |
| 5. Commit | `.\q claim`, `git add` your files, `.\q ship "What changed for the user"`. It commits, raises the version and tags it, without a build. |
| 6. Report | At most three sentences: what changed, whether the cloud was migrated, and that it is not built. |

Then start the next task. Do not run `compile`, `one`, `look`, `before`, `test`, `integration`, `screens` or `build` in this loop, because each one builds the app. Do not offer a deployment after every change.

**Work on a feature branch**, such as `feature/quest-board`, and merge it into `main` when the user asks to release. A push to `main` with a new version makes GitHub Actions test, build, tag and publish it, and Obtainium then installs it on every device. See [releases](docs/DEVELOPMENT.md#releases).

**Use version control actively.** Commit every finished change on its own, and larger work in steps that make sense alone. Commit parts with plain `git commit` and finish with `.\q ship`. Do not leave finished work uncommitted. Undo with `git revert`, not by rewriting history.

**App data is disposable for now.** The app has no actual users (user’s decision, 2026-12-23). Migrations and changes may delete or rewrite any app data, in the cloud and on devices, without asking. Choose the simpler design over preserving old data, and mention in the report what was lost. If older versions stop working, the same migration raises `qh_private.minimum_app()`, so they pause and ask for an update. This ends when the user says the app has users.

## Only when the user asks to deploy

1. `.\q build` runs the quick tests and builds the current version. Fix what fails and ship the fix as a new version.
2. `.\q install` for the phone, or the emulator scripts, whichever the user named.
3. Do not open, tap through or photograph screens unless the user asks (user’s decision, 2026-12-23).
4. Say what is installed and what to try. After “ok”, run `.\q approve`.

One request covers one deployment. A finished feature or an “ok” is not a request.

**Choose, do not ask.** Pick the simplest option that feels good and name it in the report. Ask first only when the choice is expensive to undo.

## What needs a yes first

| Change | Rule |
|---|---|
| Look, texts, layout, new screens, app logic | Write it |
| Cloud migration for a change the user asked for, also one that deletes or rewrites app data | Deploy it |
| Version number, commit and tag | Do it for every change |
| Rules in [SPEC](SPEC.md) or [permissions](UPRAWNIENIA.md) | Describe in one sentence and wait |
| Build, emulator, ADB, phone | Only when the user asks to deploy, every time |
| Push to a remote. Pushing `main` with a new version releases it to all devices. | Wait for a yes every time |
| Deleting credentials, signing keys, Git history or uncommitted work | Wait for a yes every time |

## How much to test

Speed of development comes first. The user points out bugs and missing features, so do not search for them.

- **While writing** — Nothing that builds. Only `.\q sql <suite>` before a migration.
- **When deploying** — What `.\q build` runs. If saving, sending, sync or access changed, add `.\q one RepositoryJourneyTest`.
- **`look`, `integration` and `screens`** — Only when the user asks.
- **No advanced edge cases** — Do not test, simulate or handle rare situations in advance. Write a test only for a bug that came back.
- **Tools** — Do not test scripts separately. Use them in real work and fix them when they fail.
- **Slow means broken** — Stuck tests end after 2 minutes, full screens after 4. If a command takes longer than the table says, make it faster. Never raise the limit or wait it out.

Access checks must still work after every change.

## Commands

| Command | Use | Time |
|---|---|---|
| `.\q compile` | Compile the app and tests | 10 s |
| `.\q one RepositoryJourneyTest.saved*` | One class or test, with a temporary server | 10 s to 1 min |
| `.\q look "chat; quest > Add\|Dodaj" en,pl-dark` | Draw screens, tap labels on the way, join them into one picture | 30 s, or 50 s in two variants |
| `.\q before …` | The same screens before the change. `look` then pairs them. | the same |
| `.\q ship "message"` | Commit, next version and tag, without a build. If the app did not change, only a commit. | instant |
| `.\q build` | Only to deploy: quick tests and the APKs | 30 s |
| `.\q waiting`, `.\q approve [v0.8.39]` | Versions the user has not approved, and marking them approved | instant |
| `.\q claim ["text"]` | Set or clear the current work in STATUS | instant |
| `.\q install` | Only when the user asks: put the last build on the connected phone, keeping its data | not timed |
| `.\q stop` | End a stuck test and its temporary server. Tests also end by themselves after 2 minutes, full screens after 4. | instant |

- **Screens for `look`** — `holds`, `hold`, `board`, `quest`, `reward`, `penalty`, `chat`, `members`, `roles`, `role`, `invites`, `invite`, `settings`, `join`, `createRole`, `profile`. Separate screens with `;` and taps with `>`. Give both languages as `Add|Dodaj`, or draw only `en`.
- **Variants** — Join options with `-`: `en` or `pl`, `dark`, `large`, `narrow`. Separate variants with a comma.
- **`ship`** — A failed commit restores the version. The message may have several lines, ending with any attribution lines.
- **Undo a version** — `git revert -n v0.8.39`, `git checkout HEAD -- app/build.gradle.kts STATUS.md` to keep the current number, then ship.
- **One Gradle command at a time.** Write documents or review the diff while it runs.

When you do something by hand for the second time, add it to `q.ps1`.
