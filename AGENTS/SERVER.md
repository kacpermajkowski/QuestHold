# Server

Open this only when you change SQL or what the app sends to it.

| Function | Handles |
|---|---|
| `qh_device`, `qh_cancel_pairing`, `qh_profile` | Devices, linking, encrypted profile |
| `qh_board`, `qh_hold` | Listing, joining and administering Houses |
| `qh_faces` | Encrypted profile pictures. `qh_board` says when to fetch or share them. |
| `qh_chat`, `qh_history`, `qh_events` | Messages, keys for older messages, timeline |
| `qh_game` | Quests, see below |
| `qh_sync` | Queued writes, each accepted once |
| `qh_files`, `qh_media`, `qh_blob` | Attachments. Function `media` moves the bytes, `qh_blob` is only for the test server. |
| `qh_notify` | Triggers `note_*` record events in `notices`, `sends` applies the Host’s choices. `concerned` says who hears about a quest. `Entry.concerns` in the app mirrors it for reminders, so change both together. |
| `qh_register_push`, `qh_dispatch`, `qh_expired_objects` | Push and file cleanup, run every minute by function `deliver` |
| `qh_report`, `qh_report_cleanup` | **Temporary.** Reports of bugs and ideas in the schema and private bucket `feedback`, readable only in the dashboard. Function `report` receives them, `deliver` removes old ones. The migration `feedback` says how to delete it all. |
| `qh_check_app` | Refuses app versions that are too old, before every request |

An unchanged list returns only its `tag`. In roles, the first explicit Yes or No from the top role down wins. Tests are in `tests/*.mjs`, and `tests/relay.mjs` is the local server.

## Quests

- The Keeper may do everything with any quest. An edit always keeps the giver. The server does not know Host mode, only the app does. `hostReview` in `qh_board` marks requests that need it.
- The public `qh_game` adds `undo`, edits and the rows of upcoming days. The rest is in `qh_private.qh_game`. Volunteering is the command `take`.
- With `occurrence`, an action creates the row of an upcoming day (`series_day`). `once` changes one day of a series, and `rest` is the id of the `removed` row that then continues it with the old content. `edit` with `scope` changes a day and the later ones (`edit_ahead`, with `start` when the schedule begins earlier than the day is due), `remove` with `scope` deletes one, the later ones or all (`remove_days`). `restore` takes back the last such edit from the copy in `series_edits` (`restore_series`). `Repeats` in the app mirrors this, so change both together.
- `series_end` ends a part of a series where an edit or deletion began. A deleted day keeps a row in the state `removed` while its schedule needs it.
- `tick` settles deadlines and continues each series from its only row that is not `renewed`.

## What to touch

- **Action on a quest or message** — A migration, a branch in `LocalChange`, the button (`CardAction` in `EntryView` for a quest), `commandLabel`, `problemText`.
- **Field in a quest** — Private text goes into the encrypted `payload` (`clear` in the app), what the server acts on into `config` or a column.
- **Permission** — `Permissions.kt`, its group in `RoleAccess.kt` and the check in SQL.
- **Notification** — `qh_private.note` in a trigger and `noticeText`. A new type also needs `notice_types()` and `NoticeType`, a new quest event its condition in `stillNews`.
- **RPC** — A migration with its grant, `DeviceRepository` and the list in `tests/relay.mjs`.
