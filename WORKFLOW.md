# From idea to change on the phone

Speed and UX come first. Write the change, migrate the cloud if it needs it, and stop. **Build only when the user asks to deploy to the phone or emulator.**

## Every change

| Step | What |
|---|---|
| 1. Ask | The user sends one or two sentences or a screenshot. No specification needed. |
| 2. Claim | `.\q claim "task and files"` |
| 3. Write | Make the main path work first. Read the diff once. |
| 4. Migrate | If the change needs SQL: `.\q sql <suite>`, then `.\scripts\Database.ps1 <migration name> -Apply` deploys it to the cloud. No separate yes needed. |
| 5. Commit | `.\q claim`, then a plain `git commit` of your own files. No version, tag or build. |
| 6. Report | At most three sentences: what changed, whether the cloud was migrated, and that it is not built. |

Then start the next task. Do not run `compile`, `one`, `look`, `before`, `test`, `integration`, `screens`, `build` or `ship` in this loop, because each one builds the app. Do not offer a deployment after every change.

## Only when the user asks to deploy

1. `.\q ship "What changed for the user"` puts all commits since the last version into one new version, runs the quick tests, builds and tags. Fix what fails.
2. `.\q install` for the phone, or the emulator scripts, whichever the user named.
3. Say what is installed and what to try. After “ok”, run `.\q approve`.

One request covers one deployment. A finished feature or an “ok” is not a request.

**Choose, do not ask.** Pick the simplest option that feels good and name it in the report. Ask first only when the choice is expensive to undo.

## What needs a yes first

| Change | Rule |
|---|---|
| Look, texts, layout, new screens, app logic | Write it |
| Migration that only adds, for a change the user asked for | Deploy it to the cloud |
| Migration that deletes or rewrites data | Wait for a yes every time |
| Rules in [SPEC](SPEC.md) or [permissions](UPRAWNIENIA.md) | Describe in one sentence and wait |
| Build, new version, emulator, ADB, phone | Only when the user asks to deploy, every time |
| Push to a remote | Wait for a yes every time |
| Deleting data, keys or saved changes | Wait for a yes every time |

## How much to test

Speed of development comes first. The user points out bugs and missing features, so do not search for them.

- **While writing** — Nothing that builds. Only `.\q sql <suite>` before a migration.
- **When deploying** — What `.\q ship` runs. If saving, sending, sync or access changed, add `.\q one RepositoryJourneyTest`.
- **`look`, `integration` and `screens`** — Only when the user asks.
- **No advanced edge cases** — Do not test, simulate or handle rare situations in advance. Write a test only for a bug that came back.
- **Tools** — Do not test scripts separately. Use them in real work and fix them when they fail.
- **Slow means broken** — Stuck tests end after 2 minutes, full screens after 4. If a command takes longer than the table says, make it faster. Never raise the limit or wait it out.

Access checks, messages and keys must still survive every change.

## Commands

| Command | Use | Time |
|---|---|---|
| `.\q compile` | Compile the app and tests | 10 s |
| `.\q one RepositoryJourneyTest.saved*` | One class or test, with a temporary server | 10 s to 1 min |
| `.\q look "chat; quest > Add\|Dodaj" en,pl-dark` | Draw screens, tap labels on the way, join them into one picture | 30 s, or 50 s in two variants |
| `.\q before …` | The same screens before the change. `look` then pairs them. | the same |
| `.\q ship "message"` | Only to deploy: one version from all commits since the last one, with tests, build and tag | 40 s |
| `.\q waiting`, `.\q approve [v0.8.39]` | Versions the user has not approved, and marking them approved | instant |
| `.\q claim ["text"]` | Set or clear the current work in STATUS | instant |
| `.\q install` | Only when the user asks: put the last build on the connected phone, keeping its data | not timed |
| `.\q stop` | End a stuck test and its temporary server. Tests also end by themselves after 2 minutes, full screens after 4. | instant |

- **Screens for `look`** — `holds`, `hold`, `quest`, `reward`, `penalty`, `chat`, `members`, `roles`, `role`, `invites`, `invite`, `settings`, `join`, `createRole`, `profile`. Separate screens with `;` and taps with `>`. Give both languages as `Add|Dodaj`, or draw only `en`.
- **Variants** — Join options with `-`: `en` or `pl`, `dark`, `large`, `narrow`. Separate variants with a comma.
- **`ship`** — Stops if other app files are changed, because the build would include them. A failed build restores the version. Undo or finish the change, then run it again. The message may have several lines, ending with any attribution lines.
- **Undo a version** — `git revert v0.8.39`, then ship the revert.
- **One Gradle command at a time.** Write documents or review the diff while it runs.

When you do something by hand for the second time, add it to `q.ps1`.
