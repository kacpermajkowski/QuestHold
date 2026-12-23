# QuestHold MVP queue

Current user instruction: do not run emulators or ADB. Use local JVM tests, SQL fixtures and offline builds. Keep device checks listed as unverified.

Use `.\q` from the repository root for short PowerShell commands. Run it without arguments for help. None of these commands starts ADB.

| Command | Purpose |
|---|---|
| `.\q check` | Latest commit, whitespace checks and changed files |
| `.\q find 'fun inbox'` | Search Android code. Append a class name, `tests` or `db` to narrow the search |
| `.\q read Channel 32 40` | Read a numbered line range by class name or file path |
| `.\q results` | Summarize the last JVM reports without starting Gradle |
| `.\q integration` | Run JVM tests with all migrations on an isolated in-memory loopback server |
| `.\q test` or `.\q build` | Offline JVM tests, optionally with APKs. Full logs stay under `.tools/` |
| `.\q sql chat` | Run the local chat SQL fixture |
| `.\q package 0.8.14` | Build cloud APKs, check tests and signatures, archive once and preview the emulator selection |
| `.\q archive 0.8.8` | Verify signatures and archive an already built version once |

Use [the full backlog](BACKLOG.md) for acceptance details and [the approved design research](design/PLAN-UI.md) for every screen. Follow this order over the earlier encryption-first sequence in [PLAN.md](PLAN.md). Work top to bottom, then left to right within each priority. S means a local change, M spans a flow and L crosses systems. Move a dependency forward only when it blocks a normal user action.

## What counts as a working first version

Give each agreed feature a usable path from the initiating user to the intended result. A control on the sender's screen alone is insufficient. Reuse existing paths and fill gaps before polishing any one subsystem. Record untested paths separately from missing ones.

- A new user creates a Hold. Another joins through an invitation, gets the intended role and can act with those permissions. An existing device can link another device.
- A giver creates a quest. The right people see it, can declare intent and can complete it. The result appears in the archive and the right person receives the reward or penalty. Include late completion, recurrence, cancellation and personal quests.
- Members can give, redeem, dispute and track obligations. Timers, reminders and chat events reflect the action and open the relevant item.
- Members can send to Default or a role, see receipts, open files and find older messages. Joining a role makes its history accessible. Losing it removes access. Keeper inspection follows the agreed interaction.

**Encryption is secondary to working features.** For new flows use the simplest implementation that preserves the audience rules. Use existing encryption where bypassing it would take longer or require a second data format. Fix a key handoff when it prevents an intended recipient from reading an item. Defer general cryptographic redesign, exhaustive key recovery and the full storage and sync rewrite until the normal flows work. Retain the release review and outstanding work in BACKLOG.md.

| Priority | S | M | L |
|---|---|---|---|
| 1. Rough feature coverage | Open the source quest from a reward or penalty when visible. Show the related details in chat events | Complete missing action paths across Holds, quests, reminders, rewards and penalties. Find older messages and pins without manual page loading | Make events survive edits and deletion. Deliver accessible history and recover files for eligible recipients using the current backend |
| 2. Core UX | Spacing, labels, icons, explicit audiences | Quick creation, feed, calendar, obligations, chat, administration, device flows | Consistent custom components, bilingual and accessible layouts |
| 3. Normal journeys | Unit checks | Current SQL and JVM integration, notifications | Cross-device cloud journeys and visual review when permitted |
| 4. New feature exceptions | Empty results, unavailable originals | Lost access, cache cleanup, missing files, retry states | Interrupted transfers, revoked devices, offline conflicts |
| 5. Exception tests | Boundary fixtures | Recovery, authorization and duplicate tests | Network loss and key redistribution across devices |
| 6. Exception UX | Localized errors | Waiting, retry and conflict actions | Accessible recovery across screens, themes and sizes |
| 7. Existing feature exceptions | Deadline and dispute boundaries | Deleted roles, departures, recurrence, Android lifecycle | Contention, large Holds, incremental offline sync, encryption hardening, migration and performance tests |
| 8. Resolve ambiguities | Review [decision log](AMBIGUITIES.md) | Ask outstanding questions together after independent work | Implement and verify agreed choices |

Before distribution complete the release checks in BACKLOG.md. Keep emulator and ADB checks on hold. Prefer short scripts and concise output.

## Implementation notes for 0.8.25

- Back and Close use the same draft protection while waiting to recheck access and when editing. A changed reminder control or pending upload also triggers the warning. An active submission keeps the editor locked until the request resolves.
- If another device changes a quest, Reload offers the latest readable revision and asks before replacing local edits. Archived quests explain why saving is disabled. A user who loses edit access cannot reopen the contents.

## Implementation notes for 0.8.24

- Entry drafts live in the account ViewModel, separated by person, Hold and item type. Reopening an existing edit waits for the entry list, checks the giver or Keeper and compares the original revision. Losing the Hold or account removes its drafts.
- Submission runs in the ViewModel so recreating a screen does not initiate a second save. A failed submission returns to the editor. Temporary draft text and file references stay in memory and disappear on process death.
- JVM tests cover retained content, access changes, stale revisions and cleanup. Actual Android rotation, interruption during an upload, and process termination still require separate testing.

## Implementation notes for 0.8.23

- Quest details distinguish a lost reward from a future one, show the selected audience, localized recurrence and reminder rules, and link only readable outcomes. Archived quests show the original deadline alongside their final timestamp.
- Local game tests cover recurrence bounds, calendar anchors, DST, renewed alarm times, closure-based renewal, cancellation and late reward exclusion. The six PGlite suites run sequentially with `.\q sql all`.
- Use `.\q status` for the working tree and [handoff](STATUS.md). See [SPEC.md](SPEC.md) for consolidated requirements and [AGENTS.md](AGENTS.md) for parallel work.

## Implementation notes for 0.8.22

- The editor has one header and warns before discarding changes via Back or Close. This covers leaving a live form, not process death. Add reminders before saving a quest with an unfinished reminder message.
- Long lists have a searchable picker with the current choice first. Role-only quests show eligible people including the Keeper. An incompatible selection stays visible with guidance and blocks saving. The app never broadens visibility to resolve a conflict.
- One tap sets a date one hour ahead or at the same local time tomorrow, rounded to the minute. Tap the date to adjust it. Unit tests cover the spring DST transition, 1,024 options, role removal and delegated givers.

## Implementation notes for 0.8.21

- Search active and archived quests, rewards and penalties by title, participant, description or filename. A linked obligation searches the current readable quest title. Search never uses a hidden source or the older quest description embedded in a generated obligation.
- Archives group results by local month with the latest changes first. Filter by outcome within the Hold or personal archive. Opening an entry from another screen clears conflicting filters.
- Local tests cover Polish text, readable sources, role loss and timestamp ordering across a month boundary. Keyboard behavior and the layout at larger text sizes still need a device check.

## Implementation notes for 0.8.20

- The composer shows the active audience and grows to five lines. Replies use the original audience and never change the saved audience. An unavailable original disables sending. Chat dates use the local day.
- Read receipts follow visible message revisions. A tap opens the reader list. Long press separates readers from delivered-only recipients and offers name search for more than eight people. Keeper reads carry a shield.
- The navigation bar uses measured text widths to decide when to collapse. The compact dropdown identifies the current section. Verify typography, gestures, keyboard and screen-reader behavior separately when device checks are permitted.
- The chat SQL suite uses all migrations. The integration suite checks revision changes, encrypted role messages, Keeper inspection and receipt deduplication across linked devices.

## Implementation notes for 0.8.19

- Reminder schedules distinguish the next delivery from the automatic failure cutoff. Already delivered one-shots remain silent on delayed broadcasts. Muting preserves the original 15-minute window across restarts. Android can delay inexact alarms during power saving.
- App updates and boot restore known alarms. Resuming the app retries deliveries blocked by the Android notification permission. The editor shows the audience, interval, sound and loop status.
- `.\q sql alerts` runs all migrations and checks authorization before, during and after a role grant. JVM tests cover scheduling decisions. Actual tray behavior, FCM delivery, sound playback, Doze and permission prompts need Android checks.

## Implementation notes for 0.8.18

- A joining phone keeps its five-minute QR and one-time transfer state in the Android Keystore-backed vault. Foreground checks pick up approval without another tap. The signed-in device still needs to compare and confirm the code.
- Cancellation discards local transfer keys first and attempts to remove that ticket from Supabase. If disconnected, the server ticket times out. Approved transfers awaiting a response retry acceptance before permitting a new profile.
- The in-memory integration suite covers secondary authorization, interrupted approval, lost acceptance responses and cancellation. `.\q sql devices` checks ticket replacement, expiry, ownership and replay using all migrations. Real camera scans, process death on Android and APK upgrades still need device tests.

## Implementation notes for 0.8.17

- Invite preview uses the existing authenticated board RPC and never replaces the local Hold list. Opening a link, scanning its QR or entering the same 16 words checks availability without consuming a use. Only the join action submits a request.
- Pending requests stay on the Hold list across restarts. A full Hold permits requests that require approval, while instant joins need a vacant seat. The server rechecks membership and availability at submission.
- Invitation management shows the assigned role and expiry and asks before revocation. Check actual Android link dispatch, camera scan, clipboard and system share sheet on devices.

## Implementation notes for 0.8.16

- Open a member to assign eligible roles or see effective permissions and their source. Role details now separate membership from permission groups. Inherit shows the Default value, while the member preview resolves all assigned roles in priority order.
- Member results are shown 24 at a time. Role membership uses a searchable scrolling dialog. Permission search includes both languages and group names.
- `.\q sql holds` uses all migrations. It checks role overrides, automatic inclusion and exclusions, and uses synthetic bulk rows for capacity tests. The last join and invite go through the public functions. Concurrent joins and on-device large lists still need verification.

## Implementation notes for 0.8.15

- Rewards and penalties show decisions and redemption requests first. Items within each section use the next deadline or finish time, with undated items last. Collapsed rows show a short countdown and expanded rows include the timestamp and seconds.
- Primary actions follow the giver and recipient rules even for a participating Keeper. Open a review to choose approval or objection. A brief guard after a successful refresh prevents an immediate second tap from affecting the next item.
- `.\q sql game` now applies all migrations and exercises both settings for repeated claims after an objection. Pending device checks include narrow screens, large text, changing Hold membership and background timer resumption.

## Implementation notes for 0.8.14

- Chat and quest descriptions offer a resized still JPEG or the original file. JPEGs use a maximum long edge of 1920 pixels and quality 85. Originals keep animation and transparency. The encrypted attachment flow still accepts up to 8 MiB of source bytes.
- Tap an image name to open a full-screen preview. Double tap or pinch to zoom and drag to pan. Save is available directly on attachments and in the viewer.
- Device checks pending for JPEG orientation, GIF playback, large photos, zoom, TalkBack and the document picker including when the sender restores a missing file.

## Implementation notes for 0.8.13

- Double-click QuestHold.cmd for one visible Cloud A emulator. Run `.\QuestHold.cmd -Preview` to check version and checksum without launching. Timeout recovery is covered by `.\scripts\TestLaunch.ps1`.
- For temporary UI checks use `.\scripts\Review.ps1 start`, then `screen`, `tap X Y` or `back`, and finish with `stop`. The hidden read-only AVD discards local changes on exit. Network writes to Supabase are real.
- Reviewed the previous feed and editor on a 360 dp screen. Compact dates, combined volunteer actions, shorter editor controls and contextual notification prompts need a follow-up visual check in both languages.

## Implementation notes for 0.8.12

- The background sync checks for missing history after changes to membership, roles and linked devices. A device with access can forward message keys without opening the chat or recording a read.
- Transfers use bounded batches. If no eligible source is online, the recipient waits for one to sync. Large histories can span multiple sync cycles.
- The integration fixture checks a 13-message role handoff, revocation, stale access and a third device authorized by the second. Real background push delivery still needs a device check.

## Implementation notes for 0.8.11

- Downloads and recovery requests require a visible message or quest referencing the file. The server checks the current audience, including after edits, reassignments and role changes.
- On older uploads, the sender's updated client registers the encrypted file's ID when it next reads the relevant message or quest. Until then other devices may be unable to fetch uncached copies. Both users should upgrade before testing new transfers.
- Returning to the app clears temporary external previews. Reminder reconciliation removes unused sound files. These Android behaviors still need device verification.
- Run `.\q sql storage` for the private bucket fixture, including role changes, link removal and recurrence. Run `.\q integration` for the Android repository and loopback RPCs.

## Implementation notes for 0.8.10

- Quest and penalty events keep their original content after edits and deletion. Existing entries start with the version present at migration. Earlier deleted data cannot be reconstructed.
- Repeated reminders use the schedule in effect at the time. Replacing or deleting the schedule stops subsequent occurrences from that revision.
- Event details require access to both the historical and latest audience. Hidden role events show a placeholder. Deleted items open their historical event instead of a broken link.
- The database shortcut `.\scripts\Database.ps1 202612140012_timeline` previews a single migration against the linked project. Deployment requires the explicit `-Apply` switch.

## Implementation notes for 0.8.9

- Open a visible source quest from a reward or penalty and follow links back to the issued items. Chat events include recipient, deadline, completion or reason details where relevant.
- Open chat search to search older pages or toggle Pinned. Tap an older preview to reopen its page, then Back to latest to return. Searches use local content, with network access required for earlier pages.

## Implementation notes for 0.8.8

- Loaded messages support multiple pins, reply navigation, text selection and 20 reactions. Search and pins beyond the loaded pages remain open.
- The outbox lists queued sends and edits. Failed queued items can be retried or discarded. Retry preserves the job ID.
- Audio and video use an in-memory player. Sender recovery checks after 5, 10, 20 and 40 second intervals while open. Recovered audio and video wait for a tap.
- Device verification is pending.
