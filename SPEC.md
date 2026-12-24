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

## Board

- Outcomes separates Received and Given, each with reward and penalty drawers. Limit titles to four lines there. The info button shows the full title and the readable source quest. A lock explains who can start the entry.
- Show quests, rewards and penalties in columns by day: Overdue, Today, Tomorrow, Later, No deadline and Done. Later starts the day after tomorrow. Below the quests of a column show its rewards and penalties, except in Done.
- A quest goes by its deadline. A missed quest is in Overdue until its giver moves it to a later day. It still counts as overdue for its reward and penalty.
- A reward or penalty goes by the day it expires or ends, and without one to No deadline. It is never in Overdue. One that needs this person’s decision is always in Today.
- A closed entry stays in its column until the person changes the column or the filter. Then a quest is in Done, and a reward or penalty leaves the board and is found with search. Done shows only quests, without their rewards and penalties: what closed today and, under Earlier, the archive by month with a state filter.
- All, For me and From me narrow every column. A quest for anyone is also for me. Search covers all entries, also closed ones.
- A new quest is typed in its column, in every column except Overdue and Done. The full form then opens with the title and day filled in. Later means the day after tomorrow.
- The people bar starts with Anyone, then this person and the other members. It shows each one’s quests due today and the number overdue. Tapping a person opens the form for a new quest with that person as questee and the day of the column. In Overdue and Done the day is today. The bar does not filter.
- The giver moves a quest by dragging it to a day or person, or with Move on the opened card. A new day keeps the time of day. Without one, or when it has already passed, the quest is due by the end of that day. A message offers to undo the move.

## Quests and obligations

- Require title, giver and audience. Choose Hold, role or assigned questee. Allow optional assignee, deadline, text and media bubbles, links, reward, penalty, reminders and recurrence. Delegated giver selection requires permission.
- Only the giver edits, moves or hands over an active quest, not even the Keeper. Choosing the questee also requires its permission. Ask the giver first when someone already has the quest, or when it becomes a personal quest and loses its reward and penalty.
- Take is reversible and nonexclusive. The assignee or, when unassigned, anyone with visibility may complete. Accept the first valid completion only. Only the giver can cancel without new consequences. Archive done, late, failed and cancelled separately.
- For 24 hours only the person who marked it done or its creator can undo a completion. Undoing withdraws the reward unless it was redeemed, keeps a penalty already given, and applies a deadline that has passed.
- Award a reward on time or without a deadline. An overdue quest loses its reward. A configured penalty requires a deadline and assignee and applies once on passing the deadline. The quest either remains actionable or automatically fails.
- Handing a quest to someone else, or to anyone, removes a penalty already given for it, whatever its state. The new questee gets no penalty for the missed deadline. The reward stays lost. Undoing the handover from the message returns the penalty. Other edits neither remove nor repeat it.
- Renew on a fixed schedule or after closure. Intervals are 1–167 hours, 1–30 days, 1–53 weeks, 1–11 months or yearly. Preserve the calendar anchor and schedule zone. Settle each instance separately.
- Rewards and penalties are descriptive obligations. Prevent self-grants including delegated and open quests. Personal quests are allowed without rewards. Personal penalties are suppressed too, which is an [open question](AMBIGUITIES.md). Generated items inherit visibility. Manual grants default to private.
- Reward and penalty texts are free, without suggestions. Each lasts 1 to 30 days or has no end.
- Each reward and penalty says who starts it. The choice is separate for the two:
  - **Right away** — It runs from the moment it is given: when the quest is completed, when the deadline passes, or when it is granted by hand.
  - **The recipient** — A reward is redeemed within its duration, or expires. Without an end it never expires. New rewards with this choice run for a separate 1 to 30 days or until ended after redemption. Older ones are used once. A penalty starts when the recipient wants, without a review. Nobody else can start it.
  - **The giver** — The giver starts it later. The Keeper can do so too, unless they are the recipient. The recipient may ask for the start.
- A running reward or penalty ends when its time is up. The recipient, the giver or the Keeper can end a running reward earlier, and it then counts as redeemed. Only the giver or the Keeper can end a penalty. Without an end it runs until then.
- When the recipient decides about a reward, they can redeem it immediately or request redemption. A giver reporting delivery starts a 14-day objection window. A timely claim stays under review until resolved. Recheck expiry on objection.
- Penalties given by hand require a reason. The giver can shorten, finish early or cancel, never extend or rewrite the reason. Objection restores the previous state. The Hold controls repeat claims.
- Entries without a start choice, made by older versions, keep the earlier rules. The recipient redeems the reward. The giver starts the penalty at once, and a request from the recipient waits for approval or 14 days without objection. Such a penalty without a duration is executed once.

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
