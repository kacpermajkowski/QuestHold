# Server

Open this only when you change SQL or what the app sends to it.

| Function | Handles |
|---|---|
| `qh_device`, `qh_cancel_pairing`, `qh_profile` | Devices, linking, encrypted profile |
| `qh_board`, `qh_hold` | Listing, joining and administering Holds |
| `qh_faces` | Encrypted profile pictures. `qh_board` says when to fetch or share them. |
| `qh_chat`, `qh_history`, `qh_events` | Messages, keys for older messages, timeline |
| `qh_game` | Entries, see below |
| `qh_sync` | Queued writes, each accepted once |
| `qh_files`, `qh_media`, `qh_blob` | Attachments. Function `media` moves the bytes, `qh_blob` is only for the test server. |
| `qh_notify` | Triggers `note_*` record events in `notices`, `sends` applies the Keeper’s choices. |
| `qh_register_push`, `qh_dispatch`, `qh_expired_objects` | Push and file cleanup, run every minute by function `deliver` |
| `qh_check_app` | Refuses app versions that are too old, before every request |

An unchanged list returns only its `tag`. In roles, the first explicit Yes or No from the top role down wins. Tests are in `tests/*.mjs`, and `tests/relay.mjs` is the local server.

## Entries

- The public `qh_game` adds `undo`, start choices and handover (`withdrawn` keeps the penalty taken back). The rest is in `qh_private.qh_game`. Volunteering is the command `take`.
- `complete` and `cancel` with `occurrence` create the row of an upcoming day, `once` moves one day of a series. `Repeats` in the app mirrors this.
- `tick` settles deadlines and continues each series from its only row that is not `renewed`.
- `award` creates outcomes, the triggers `begin_outcome` and `redeem_duration` start them.
- `config.rewardStart` and `penaltyStart` are `now`, `them` (recipient) or `me` (giver). The server refuses a reward or penalty without its choice. `validDays` is the time to redeem, `rewardDays` the time after it (zero for unlimited, missing for one-time).

## What to touch

- **Action on an entry or message** — A migration, a branch in `LocalChange`, the button (`CardAction` in `EntryView` for an entry), `commandLabel`, `problemText`.
- **Field in an entry** — Private text goes into the encrypted `payload` (`clear` in the app), what the server acts on into `config` or a column.
- **Permission** — `Permissions.kt`, its group in `RoleAccess.kt` and the check in SQL.
- **Notification** — `qh_private.note` in a trigger and `noticeText`. A new type also needs `notice_types()` and `NoticeType`.
- **RPC** — A migration with its grant, `DeviceRepository` and the list in `tests/relay.mjs`.
