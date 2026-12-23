# QuestHold product specification

These requirements supersede the [original brief](docs/original-brief.txt). [STATUS](STATUS.md) says what is verified.

## Identity and Holds

- No registration or passwords. Global nickname, optional avatar that members of the shared Holds see, and separate anonymous device sessions. Any linked device can approve another by one-time QR and matching code. Owners can inspect and revoke their own devices. Nobody sees how many devices others have. Phone verification comes before Google Play.
- Create or join unlimited Holds. Each starts with 8 seats and can grow to 1,024 including the Keeper. Members can leave and return with existing assignments unless banned. The Keeper can transfer ownership or delete the Hold.
- Up to 256 active invites per Hold. Link and QR share a token. A link is deleted as soon as its creator loses a permission it needs. Support expiry, revocation, one, limited or unlimited uses, optional role and approval. Submitting a request spends a use even if rejected. When the inviter can no longer grant the requested role, only the Keeper can accept or decline. Recheck capacity on admission. Default can issue single-use, approval-required invites without a custom role.

## Access

- Keeper has immutable highest-priority Yes for every permission and belongs to Default. Default includes everyone and has only Yes or No. Neither system role can be removed or manually assigned.
- Custom roles have name, color, priority, inclusion list or automatic membership with exclusions. First explicit Yes or No wins. Unset falls through to Default. Delegated administration only applies to lower priorities. See [permission defaults](UPRAWNIENIA.md).
- Giver and Keeper see their quest. A delegated creator gets no extra visibility. A questee must be able to see the quest. Never silently widen a selected audience.

## Quests and obligations

- Require title, giver and audience. Choose Hold, role or assigned questee. Allow optional assignee, deadline, text and media bubbles, links, reward, penalty, reminders and recurrence. Giver edits active quests. Delegated giver selection requires permission.
- Take is reversible and nonexclusive. The assignee or, when unassigned, anyone with visibility may complete. Accept the first valid completion only. Only the giver can cancel without new consequences. Archive done, late, failed and cancelled separately.
- A completed quest stays where it is until the person leaves the list. For an hour it then stays in its usual section, below the unfinished quests, and afterwards moves to the archive. For 24 hours only the person who marked it done or its creator can undo this. Undoing withdraws the reward unless it was redeemed, keeps a penalty already given, and applies a deadline that has passed.
- Award a reward on time or without a deadline. An overdue quest loses its reward. A configured penalty requires a deadline and assignee and applies once on passing the deadline. Edits cannot remove or reapply an incurred penalty. The quest either remains actionable or automatically fails.
- Renew on a fixed schedule or after closure. Intervals are 1–167 hours, 1–30 days, 1–53 weeks, 1–11 months or yearly. Preserve the calendar anchor and schedule zone. Settle each instance separately.
- Rewards and penalties are descriptive obligations. Prevent self-grants including delegated and open quests. Personal quests are allowed without rewards. Personal penalties are suppressed too, which is an [open question](AMBIGUITIES.md). Generated items inherit visibility. Manual grants default to private. Show active, received, given and archived items.
- A recipient can redeem immediately or request redemption. A giver reporting delivery starts a 14-day objection window. Unused rewards expire. A timely claim stays under review until resolved. Recheck expiry on objection.
- Penalties require a reason. Giver starts immediately. A receiver request waits for approval or 14 days without objection before instant execution or the full timer. The giver can shorten, finish early or cancel, never extend or rewrite the reason. Objection restores the previous state. The Hold controls repeat claims.

## Chat, media and reminders

- One chat per Hold. Default means the entire Hold. A custom role requires membership or permission for outside senders. Holding Send chooses the audience. Remember it per Hold and keep a limited one visible while writing. No arbitrary recipient list. Hidden messages show the role requirement. The Keeper reads every role’s messages at once, like a member.
- Credit delivery once per person after a device receives the message. Count reads only for visible decrypted content. Indicate Keeper reads. Tap for readers, hold for full read and delivery details.
- Support replies, reactions, edits, deletion, pins, search, typing, voice, pictures, videos, files, GIFs and stickers. Preserve audience restrictions on previews, history and quotes. Show creation, completion, cancellation, failure, lost rewards, penalties and custom reminders in chat.
- A voice recording is sent as its own message, not as an attachment. Dictation writes words into the message field during speech.
- Use Signal-based device communication and role access controls. New members gain readable history. Revoke access and rotate keys on removal. Eligible recipients may request missing attachments from sender devices. Show waiting or unavailable states.
- Allow multiple immediate recurring, before-deadline and persistent notifications for the visible audience or assignee only. Silent, system or custom sound. Looping requires explicit permission, off by default. Mute for 15 minutes. Keep reminders for actionable overdue quests. Clear closed or inaccessible items.

## Notifications

- Notify about quests, rewards, penalties, chat, members and the person’s own access, in 16 types. Never notify the person who acted or anyone who cannot see the item.
- Only the Keeper chooses which types a Hold sends, for every member. Everything is on by default. Members see the choices but cannot change them or turn a type off for themselves.
- The server stores the event type and the people, never titles or text.

## Sync and storage

- Open chat, quests, rewards and penalties with the last saved content and refresh in the background. Show the result of an action at once.
- Queue offline writes. Recheck access on the server and accept the first valid transaction once. Surface conflicts. Block revoked sessions even with unexpired tokens.
- Encrypt content, files and sounds on devices. The server uses metadata for access, scheduling and settlement. Purge inaccessible local data on sync. Offline copies cannot be recalled remotely.
- Send only sync signals through FCM. Catch up on missed events when the app opens.

## Delivery

Kotlin and Compose, compact custom styling, Polish and English, light and dark themes. Follow the [UI rules](design/PLAN-UI.md). Supabase free tier and Firebase push. APK first, Play later. Keep [open decisions](AMBIGUITIES.md) separate from agreed requirements.
