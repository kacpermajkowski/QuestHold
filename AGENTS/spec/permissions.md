# Permissions

- The Keeper has every permission and belongs to Default. Default includes everyone, is always lowest and has only Yes or No. Neither can be assigned, taken away or deleted.
- Custom roles start with everything unset. The first explicit Yes or No from the top wins. A role includes chosen people, or everyone except those excluded.
- [Permissions.kt](../../app/src/main/java/app/questhold/Permissions.kt) lists every permission with its default. The Keeper can change the defaults.
- Delegated rights reach only roles below the one that grants the right. Nobody can change their own roles, grant rights they lack, or get around this through order, exclusions, invites or deleting a role. Moderation reaches only people whose highest role is lower.
- Only the Keeper transfers or deletes the Hold, changes Default, decides about repeated claims after an objection and chooses the notifications. Leaving and one’s own devices do not depend on roles.
- Extended invite options also need the right to create invites. Granting a role through one also needs the right to assign it.
- “Own” quests, for failing and deleting, are those the person created.
- Without the right to send, chat is read-only: no reactions, replies or edits. A role may accept messages from outside, but the sender does not see its other messages. Moderation reveals no content.
