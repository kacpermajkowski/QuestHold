# QuestHold product rules

What the user decided and the code alone does not explain. Undecided points are in the [backlog](BACKLOG.md).

## Holds and devices

- No registration or passwords. A linked device approves another with a one-time QR code and a matching code. People see and revoke only their own devices, and nobody sees how many others have.
- A Hold starts with 8 seats and can grow to 1,024, with at most 256 active invites. People who leave can return to their assignments unless banned.
- A link disappears for good when its creator loses a permission it needs. A request uses up an invite even if rejected. When the inviter can no longer grant the requested role, only the Keeper can accept or decline.

## Permissions

- The Keeper has every permission and belongs to Default. Default includes everyone, is always lowest and has only Yes or No. Neither can be assigned, taken away or deleted.
- Custom roles start with everything unset. The first explicit Yes or No from the top wins. A role includes chosen people, or everyone except those excluded.
- [Permissions.kt](app/src/main/java/app/questhold/Permissions.kt) lists every permission with its default. The Keeper can change the defaults.
- Delegated rights reach only roles below the one that grants the right. Nobody can change their own roles, grant rights they lack, or get around this through order, exclusions, invites or deleting a role. Moderation reaches only people whose highest role is lower.
- Only the Keeper transfers or deletes the Hold, changes Default, decides about repeated claims after an objection and chooses the notifications. Leaving and one’s own devices do not depend on roles.
- Extended invite options also need the right to create invites. Granting a role through one also needs the right to assign it.
- “Own” quests, for failing and deleting, are those the person created.
- Without the right to send, chat is read-only: no reactions, replies or edits. A role may accept messages from outside, but the sender does not see its other messages. Moderation reveals no content.

## Quests

- The giver, the Keeper and the audience see a quest. A delegated creator gets no extra visibility. The questee must be able to see it. Never silently widen an audience.
- Only the giver edits, moves, hands over or cancels an active quest, not even the Keeper. Choosing the questee also needs its permission. Ask first when someone already has the quest, when people volunteered for it, or when it becomes personal and loses its reward and penalty.
- Anyone who sees a quest for anyone can volunteer. That only tells others they intend to do it: it is reversible, reserves nothing and never looks like being assigned. Changing the questee removes all volunteers. An assigned quest has no volunteers. The assignee completes it, or anyone who sees it when nobody is assigned. The first completion counts.
- For 24 hours only the person who marked it done or its creator can undo that. Undoing withdraws the reward unless redeemed, keeps a penalty and applies a passed deadline.
- An overdue quest loses its reward. Its penalty needs a deadline and an assignee and applies once. The quest then stays open or fails, as chosen.
- Handing a quest over removes a penalty already given for it, and the new questee gets none for the missed deadline. The reward stays lost. Undoing the handover returns the penalty. Other edits do neither.
- Repeating quests renew on a schedule or after closure, keep their calendar day and time zone, and settle separately.
- A quest with a fixed schedule shows on every later day at once, for everyone who sees it. An upcoming day can be completed up to a year early, and its giver can skip it. Reminders and penalties begin when the day becomes current. One that renews after closure shows no later days, because they depend on when it is closed.
- Moving a repeating quest moves only that day. Its form changes the whole series.
- Nobody can give themselves a reward, also not through delegated or open quests. Personal quests have no reward or penalty.

## Rewards and penalties

- They are descriptions in free text, without suggestions. Each lasts 1 to 30 days or has no end. Those from a quest inherit its audience. Those given by hand start private, and such a penalty needs a reason.
- Each says who starts it:
  - **Right away** — When it is given.
  - **The recipient** — Nobody else can, and a penalty needs no review. A reward must be redeemed within its own time limit, and then runs for its duration.
  - **The giver** — Or the Keeper, unless they are the recipient. The recipient may ask.
- The recipient, the giver or the Keeper can end a running reward, which counts as redeemed. Only the giver or the Keeper can shorten, end, cancel or delete a penalty. Never extend it or rewrite its reason.
- A giver reporting delivery of a reward starts 14 days for objection. An objection restores the previous state. A claim made in time stays under review until resolved. No role can skip the 14 days for someone.
- Entries of older versions have no start choice and keep their earlier rules: the recipient redeems, and a penalty starts at once by the giver, or on the recipient’s request after approval or 14 days without objection.

## Chat, notifications and data

- One chat per Hold. A message goes to the whole Hold or one role, never to a list of people. Others see only which role it is for. The Keeper reads every role’s messages at once, and the sender sees that they did.
- Count a read only when decrypted content was visible. Previews, quotes, search and history keep the audience’s limits.
- A recording is its own message, not an attachment. Dictation writes into the field. Say when speech is recognized outside the phone.
- New members can read the history. Removal revokes access and rotates keys.
- Reminders go only to the audience or the assignee. Looping sound needs its permission. Overdue quests that are still open keep their reminders.
- The Keeper chooses which notifications a Hold sends, for everyone. Members cannot turn them off for themselves. Never notify the person who acted or someone who cannot see the item.
- The server never gets titles or text, and push only says that something changed. The server rechecks access for every queued change and accepts it once. Lost access removes the local data.

## Board

- Three sections: Quests, Rewards and Penalties. There is no separate Outcomes tab.
- The people bar starts on You and offers Everyone. In Quests, By you shows assigned quests you created, including those assigned to yourself. These appear only there. Other assigned quests appear under their assignee and Everyone. Quests open to anyone appear only under You and Everyone, whoever created them. Rewards and penalties show what the selected person gets and gives. The bar also shows the number of overdue quests.
- Quests have three views, and the last one used is remembered:
  - **Day** — One day. A swipe or the arrows change it. Today also has the overdue quests first and those without a deadline last.
  - **Month** — A calendar with a ring for each day, split by the number of its quests that are done (green), overdue or failed (red) and still to do (pale yellow), and the quests of the chosen day only, without a list of overdue ones. A swipe over the calendar changes the month, over the quests the day.
  - **All** — Overdue, Today, Tomorrow, Later and No deadline in one list, then Done with an archive by month.
- There is no week view.
- A missed quest stays overdue until its giver moves it, and still counts as overdue afterwards.
- A closed quest stays on its day, or in place until the view changes. It shows nothing about rewards and penalties.
- Rewards and Penalties list what needs this person’s decision, what runs and what waits, then what is over. For one person they narrow to Received or Given. A lock explains who can start an entry.
- The round + adds to the open section, for the chosen person and on the chosen day, or today when that day has passed. With Everyone chosen it adds only quests, for anyone. A reward or penalty needs another person, so + then asks to pick one.
- The giver drags a quest to a person, a day of the calendar or a day in the panel, or uses Move. The time of day stays, otherwise the quest is due at the end of the day. Dropping it elsewhere changes nothing. Every move offers Undo.

## Interface

- Compact, in Polish and English, light and dark, with the components, colors and text sizes of `Design.kt`. Works at 320 dp and with 200% text. Touch areas are at least 48 dp, text contrast 4.5:1.
- Show saved content at once and refresh in the background. A loading bar appears only when nothing is saved. Show the result of an action at once, and after a refusal restore the entry and say why.
- One filled button for the main action, tinted ones for useful actions, plain text for rare and destructive ones. A dashed outline is an empty place to fill.
- Rewards are gold and penalties red, always with a sign too. Overdue also has text or a clock, never color alone.
- Each person has one color, the same on every device.
- Explain the effect before confirming. Ask only when the action has one that is not obvious. Warn before unsaved changes are lost.
- Back closes the keyboard, panel and details first, then returns the board to Quests, Today and this person.
- The form looks like the finished card. Changing the kind or person keeps what was typed and never widens the audience.
- Holding Send chooses the audience without sending. A limited audience stays visible while writing and is remembered. After losing the right to it, the person must choose again.
- Every gesture also works without dragging and in TalkBack.
