# Permissions

- The Host belongs to Default and normally has only what their roles allow, like any member. In Host mode they have every permission, and can also do everything with anyone’s quest. Nobody rewrites other people’s messages. Default includes everyone, is always lowest and has only Yes or No. Neither can be assigned, taken away or deleted.
- Custom roles start with everything unset. The first explicit Yes or No from the top wins. A role includes chosen people, or everyone except those excluded.
- [Permissions.kt](../../app/src/main/java/app/questhold/Permissions.kt) lists every permission with its default. The Host can change the defaults.
- Delegated rights reach only roles below the one that grants the right. Nobody can change their own roles, grant rights they lack, or get around this through order, exclusions, invites or deleting a role. Moderation reaches only people whose highest role is lower.
- Host mode is a shield in the top bar, shown only to the Host in their House and lit while the mode is on. Another tap, opening another House, losing the House or a restart turns it off. It guards against accidents and is no boundary: the server always accepts the Host. What the Host can read does not depend on it.
- Only the Host transfers or deletes the House, changes Default and chooses the notifications, all in Host mode. Leaving and one’s own devices do not depend on roles.
- Extended invite options also need the right to create invites. Granting a role through one also needs the right to assign it.
- “Own” quests, for failing and deleting, are those the person created.
- Without the right to send, chat is read-only: no reactions, replies or edits. A role may accept messages from outside, but the sender does not see its other messages. Moderation reveals no content.
