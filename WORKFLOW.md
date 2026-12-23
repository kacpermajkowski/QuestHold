# From idea to approved change

Speed and UX come first. Show a picture early, ship small versions, and fix forward. Everything is local until the user installs it, so a mistake costs one more version.

## The loop

| Step | Who | What |
|---|---|---|
| 1. Ask | User | One or two sentences, or a marked screenshot. No specification needed. |
| 2. Claim | Agent | `.\q claim "task and files"` |
| 3. Before | Agent | `.\q before "chat"` saves the current look. Skip it if nothing visible changes. |
| 4. Build | Agent | Make the main path work first. Use `.\q compile` for quick errors. |
| 5. Look | Agent | `.\q look "chat" en`, check the picture, improve, repeat. Draw both variants once at the end. |
| 6. Ship | Agent | `.\q claim`, `git add` your files, `.\q ship "What changed for the user"` |
| 7. Show | Agent | Send `.tools/look/sheet.png` with at most three sentences: what changed, what to try, what is missing. |
| 8. Approve | User | “ok”, or what to change. |
| 9. Record | Agent | After “ok”: `.\q approve`. After feedback: back to step 3 as a new version. |

**Do not wait for approval.** Ship, show, and start the next independent task. `.\q waiting` lists what the user has not approved. One “ok” approves everything up to the version shown.

**No emulator or phone unless asked.** The loop ends with a shipped build and a picture. Run the emulator or upload to the phone only when the user asks for it, once per request. A finished feature, a new version or an “ok” is not a request.

**Choose, do not ask.** Pick the simplest option that feels good and name it when you show the picture. Ask first only when the choice is expensive to undo. If two designs are close, show both pictures.

## What needs a yes first

| Change | Rule |
|---|---|
| Look, texts, layout, new screens, app logic | Ship, then show |
| Rules in [SPEC](SPEC.md) or [permissions](UPRAWNIENIA.md) | Describe in one sentence and wait |
| Database migration, cloud deployment, push to a remote | Wait for a yes every time |
| Running an emulator, ADB, uploading to the phone | Only when the user asks, every time |
| Deleting data, keys or saved changes | Wait for a yes every time |

## How much to test

Speed of development comes first. The user points out bugs and missing features, so do not search for them.

- **Enough for most changes** — `.\q ship`, which runs the quick JVM tests and the build. For a visible change, add one `.\q look`.
- **Saving, sending, sync or access** — Add `.\q one RepositoryJourneyTest`. For SQL, add `.\q sql <suite>`.
- **Full `integration` and `screens`** — Only when the user asks or a change touches most of the app.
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
| `.\q ship "message"` | Next version, tests, build, commit and tag. Without app changes, only a commit. | 40 s |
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
