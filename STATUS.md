# QuestHold · v0.8.66

Released versions are on `main`, finished features on `dev`, and each request has its own `feature/` branch. Older notes are in Git, for example `git show v0.8.37:STATUS.md`.

**Current work** — None claimed.

## Last change: only quests in Done (v0.8.66)

- Done shows only quests, without their rewards and penalties. Its counts and status filter follow. A filter for rewards or penalties does not apply there.
- A closed reward or penalty keeps its place until the column or view changes and then leaves the board. Search still finds it, and notifications and chat events open its card over the current column.
- Compiled only. Not tested or seen on a screen.

## Earlier: participant capsules (v0.8.65)

- Active quest cards show the assignee or volunteers in a compact capsule. Tap the card for the full list and the existing take or withdraw action.
- The deadline stays separate. Large text and long dates put it below the capsule.
- No local tests or screen review. Next, check a shared quest with three or more volunteers.

## Earlier: Outcomes tab (v0.8.64)

- Received and Given separate active rewards and penalties. Open either drawer, tap play to activate, the lock for an explanation or info for the full title and source. The board keeps shared entries.
- New recipient-started rewards default to seven days to redeem and one day of use. Each timer can be unlimited. Existing entries keep their rules.
- Cloud migration 202612240002 applied. APK assembly succeeded during development. No tests requested or run. Next, review the drawers on the emulator before release.

## Earlier: X1 quest board (v0.8.63)

- Type a quest in a day column or tap a person to open the form. The giver can drag a quest to a new recipient. Handing it over takes back the penalty and leaves an overdue reward unavailable.
- Rewards and penalties can start immediately, when the recipient starts them, or when the giver starts them.
- The merged app and test sources compiled. No local tests ran during integration. Next, check the release workflow and launch on the Android 13 emulator.

## Earlier: role chips and a new role menu (v0.8.62)

- The member list shows each person’s roles as colored chips, at most three and then “+2”. Someone without a role shows “Give a role” to those who can give one.
- Tapping a person opens a bottom menu of roles with check circles. A role’s page uses the same menu to choose its people. Default is left out, because everyone has it.
- A tap shows at once. Taps are sent one after another, also after the menu closes, and go back if the server refuses.
- Gaps: installed, but not seen on a screen.

## Earlier: simpler member list and member window (v0.8.61)

- The number of devices is gone from the member list and the member window. The server still returns `deviceCounts`, unused.
- “View permissions” is gone from the member window, which now shows only the roles. The permissions of a role are still on the role’s own page.
- Gaps: built in v0.8.62, but not seen on a screen.

## Earlier: the Keeper reads role messages at once (v0.8.60)

- The Keeper no longer taps three times. Messages for every role show like the rest, also in search, pinned messages and saved content.
- A role message now counts as read by the Keeper, with the shield, as soon as it is on the Keeper’s screen. Before, that needed the three taps.
- Only the app changed. The server already gave the Keeper access.
- Gaps: built in v0.8.62, but not seen on a screen. The changed screen and integration tests have not run.

## Earlier: revoking a link without a question (v0.8.59)

- The bin on a link card revokes the link at once and shows “Link revoked”. It cannot be undone.
- Gaps: built in v0.8.62, but not seen on a screen.

## Earlier: startup crash in profile pictures (v0.8.58)

- The first frame could read the picture list while the repository was still being created in the background. The app then closed at startup. It was in every version since v0.8.51 and was seen once, on the emulator. The fixed version started 15 times in a row there.

## Earlier: role drop-down in the New link form (v0.8.56)

- The extra role opens a small menu at its row, with role colors, a check and the number of people. Before, a list replaced the form.
- No limit for invites is the last place on the slider (∞), like no end for the duration. The chip is gone.
- Since v0.8.57 the boxes take the same numbers as the sliders: 1 to 32 people and 1 to 30 days. A larger number becomes the largest one.
- Gaps: the role menu and the invites slider were not seen on a screen, because the emulator account may not use them.

## Earlier: sliders in the New link form (v0.8.55)

- Sliders replace the preset buttons, each with a small number box. Invites go from 1 to 32 and start at 1. The duration goes from 1 to 30 days, then no end (∞), and starts at 7 days.
- An empty box blocks creating.
- The duration slider, ∞ and the limit of 30 were seen on the emulator in the dark theme.

## Earlier: clearer links, no words, no dead links (v0.8.52)

- A link disappears for good when its creator loses any permission it needs, also when a role or the Keeper changes. Triggers call `prune_invites`. Getting the permission back does not restore it. Requests already sent stay.
- The 16 words are gone, also for joining. `InviteLink` reads a link, a QR code or the bare code. Without the words the card has a Revoke button instead of the dots.
- In the light theme link cards have an outline and darker lines, because the fill alone was too faint on white.
- v0.8.53 shows the real initials on your own link, not those of “You”. Seen on the emulator as a member: the link card in both themes, the QR sheet and the limited New link form.
- Gaps: the Requests tab, the full New link form, revoking and Polish were not seen.

## Earlier: Invitations with tabs and profile pictures (v0.8.51)

- Invitations has the tabs Requests and Links. A link is a card with its creator, the number of invites left and Share, Copy and QR. A sheet creates a new link.
- Everyone in a Hold sees the profile pictures of its members, also in chat, on the board and in the member list. Someone who waits is seen only by those who can review requests. The server stores ciphertext and one key packet for each device.
- A picture reaches a new member or device when a device of its owner next syncs. Until then initials show. A person whose devices all run an older version also shows initials.
- When the inviter can no longer give the requested role, only the Keeper can accept or decline. The server refuses others, also from older versions.
- Gaps: built in v0.8.53, but not seen on a screen. Notifications still show an initial. No app test covers picture sharing, only the SQL suite `faces`.

## Earlier: only the Keeper chooses notifications (v0.8.50)

- The Keeper’s choices for a Hold apply to every member. The notification page in the profile and “For me” in the Hold are gone. Members see the Hold’s page with inactive switches.
- The server ignores personal choices made earlier. Versions before 0.8.50 still show the personal switches, but the server refuses them. The table `notice_choices` stays, unused.
- Android’s own notification settings and muting a persistent reminder for 15 minutes still work for each person.
- Gaps: built in v0.8.53, but not seen on a screen.

## Earlier: drag roles to reorder them (v0.8.49)

- Holding a role lifts it, and dragging moves it. The roles that can be moved wiggle slightly, the others make room with a soft spring. The arrows remain and use the same animation.
- A role stops where the person’s permissions end. The new order shows at once and slides back if the server refuses.
- `qh_hold reorder` accepts `others`, the passed roles nearest first. All swaps succeed or none, and each is checked as before. Older versions still send `other`.
- Gaps: built in v0.8.53, but not seen on a screen. The list does not scroll by itself during a drag.

## Earlier: role creation and any role color (v0.8.48)

- Creating a role works again. The app sent an empty role ID, which the server refused as an invalid UUID, so every attempt showed “Not saved”. Seen on the Galaxy S21.
- The palette has 23 colors instead of 6. The rainbow circle opens the full range with a color field, a hue slider and a hex code.
- Checked on the Galaxy S21 in the dark theme: the palette, the custom color and creating a role in the cloud Hold. Gaps: not seen in the light theme, in English, at 320 dp or with large text.

## Earlier: custom notification layout (v0.8.46)

- Notifications use own layouts inside the system frame: a colored label, the item in larger text and the Hold icon. Unfolded, they also show the person with an initial. Rewards are gold, penalties and missed quests red.
- Reminders count down to the deadline when less than 24 hours remain. Alarms now store it as `due`. A persistent reminder is replaced silently when the deadline changes.
- `minSdk` stays 28, because nothing here needs a newer Android.
- v0.8.47 fixes the private text styles that stopped the build, and the Hold picture's background follows the dark theme. Sample notifications were checked on the Android 13 emulator in both themes.
- Gaps: not checked with a real event, on Samsung or with large text. The unfolded reward, penalty and reminder were not seen. A countdown left on screen goes below zero after the deadline.

## Earlier: clearer notifications (v0.8.45)

- The title says what happened, the text names the item and the person, and the header names the Hold. The Hold icon is the large picture. Each kind has its own white outline as the small icon, because Android drew the full logo as a white block.
- Notifications of one Hold fold into a group. Reminders use the same look, without the Hold name and picture.
- The settings pages have icons for the groups and shorter names with a description.
- Gaps: not compiled, built or seen on a screen.

## Earlier: one board for quests, rewards and penalties (v0.8.44)

- The bottom bar is Board, Chat, Hold. The board shows all three kinds in one list: decisions first, then quests by deadline, open penalties, rewards to redeem and the rest. The Quests, Rewards and Penalties filters narrow it with one tap, and another tap shows everything again.
- The views Active, For me, From me and Archive exist once. The extra views behind the filter icon are gone, because the sections show the same. “My archive” is “Only for me” in the archive, now also for quests.
- “Add” opens a quest, or the filtered kind. A new entry can change its kind in the form. The name and person move along, and the other fields return when switching back.
- Taps on notifications and chat events open the board. The app remembers one filter for all Holds, but the view and position for each.
- Gaps: no screen of it has been checked, and the changed screen tests have not run. At 320 dp the English filters may take two lines.

## Earlier: configurable notifications (v0.8.43)

- 16 types cover quests, rewards, penalties, chat, members and own access. Before, only new messages and quest reminders notified.
- The Keeper chooses what a Hold sends, and everything starts on. Personal choices existed until v0.8.50.
- The server records events and applies the choices and access in `qh_notify list`. The app adds decrypted titles. Quest reminders are still local alarms, so the app applies the choices to them. Turning reminders back on can repeat one already shown.
- Every linked device now notifies about messages. Before, only the first one did. The first sync after the update shows no older events.
- `deliver` did not change. Changing a choice needs a connection.
- Gaps: no screen of it has been checked. Deleting a role, changing its permissions and editing Hold settings do not notify.

## Earlier: completed quests stay and can be undone (v0.8.42)

- A completed quest keeps its place until the person changes the view, tab or Hold. For an hour it is then below the unfinished quests of its section, later in the archive. The hour is only in the app, in `Entry.justCompleted`.
- `undo` works for 24 hours for the person who marked the quest (`done_by`) or its `creator`. The server checks both. `completed_by` is still the questee, also when the Keeper marks the quest.
- Undoing deletes the reward unless it was redeemed. Penalties stay. After a missed deadline the quest returns overdue or fails at once, and the app asks first. A repetition that already appeared stays. The completion event disappears from chat.
- Gaps: no screen of it has been checked, and the changed screen tests have not run. For assigned quests completed before the migration only the creator can undo.

## Earlier: Hold icon from any emoji or a cropped photo (v0.8.41)

- Create and Settings open the AndroidX emoji picker, or a photo with a square crop. A photo becomes a 192 px WebP of at most 15 kB inside the `icon` field.
- The server can read the picture, like the Hold name, because invites show it before joining.
- Gaps: no screen of it has been checked. The picker has no search. Versions before 0.8.41 show a picture as text.

## Earlier: saved content without a loading bar (v0.8.38)

- Chat, quests, rewards and penalties start from the last content and refresh in the background, after a tab change, a return to the app, a restart and offline. A bar appears only when nothing is saved. The header bar at startup follows the same rule.
- `DeviceRepository.shown` keeps the decrypted lists of each Hold in memory, and screens read it without `Sync.lock`. Revocation, a lost Hold and any change of roles, members or Keeper clear it.
- `openSaved` decrypts the saved lists at startup, before the first request, and sends nothing.
- Read receipts, “unavailable” errors, empty-list texts and the access check for an open edit still wait for the server.
- Gaps: not checked on a device. Three cases still show a bar: the first chat after an access change, “Back to latest”, and a start while background sync holds the lock. A tab whose saved list is empty stays blank until the server answers.

## State

- **Specification** — No missing requirement is known. Phone verification waits until before Google Play. [Open questions](AMBIGUITIES.md) keep their current behavior.
- **Tests** — v0.8.62 passes the build, 113 quick JVM tests and all 24 of `RepositoryJourneyTest`. The full integration run and the English screens last passed on v0.8.38. The Polish tour last ran before v0.8.37. All eleven earlier SQL suites pass with migration `202612230008`. All twelve suites also pass with `202612230011`.
- **Cloud** — Every migration is deployed, the last being `202612240002_reward_duration.sql`. Migrations are deployed with the change that needs them, without asking, also when they delete or rewrite data.
- **Release** — v0.8.63 is on main. v0.8.62 is the first [GitHub release](https://github.com/kacpermajkowski/QuestHold/releases). GitHub signs with the same key as this computer.
- **Devices** — v0.8.62 is on the user’s Galaxy S21 (Android 15) and on one Android 13 emulator. The phone gets new versions through Obtainium, not ADB. The emulator is signed in as “Tester A”, a member of a cloud Hold with other people. Only look there unless the user says otherwise.

## Worth knowing

- Quest, reward, penalty and chat actions show at once through [LocalChange](app/src/main/java/app/questhold/LocalChange.kt), which mirrors the server rules. Change both together. Closing the app right after a tap can lose the action. Hold administration and the profile still wait for the server.
- Parse server times with `instant()` from `Json.kt`. `Instant.parse` crashes on Android 13 and earlier.
- Every request carries the version code in `X-QuestHold-Version`, and `qh_check_app` checks it before PostgREST runs the request. A version below `qh_private.minimum_app()` gets HTTP 426. The app then stops all traffic, keeps saved content readable, refuses new changes and asks for an update. Already queued work waits. Versions before 0.8.40 count as 0 and only show errors.
- **A migration or function change that breaks older versions must redefine `minimum_app()`** with the version code that `.\q ship` will give the new app. The minimum is 0 now, so every version works. Compatible changes leave it alone.
- Any saved change rewrites the whole vault. Unchanged polls must save nothing, which `RepositoryJourneyTest` checks. Offline chat keeps the newest 60 messages.
- Voice messages are files with `voice`, `ms` and `levels` inside the encrypted message. Versions before 0.8.36 show them as attachments.
- Screen tests have no keyboard, system bars, real media or push. A text field in a dialog settles only at 320 dp. `Review.ps1` and `TestLaunch.ps1` are manual tools.
