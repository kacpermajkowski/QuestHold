# QuestHold

Shared quests, rewards, penalties and chat for families, couples and friends. An Android app in English and Polish.

You form a group called a **Hold**. Its members give each other quests with deadlines, promise rewards, set penalties for missed ones and talk about it all in one chat.

> **Early test version.** Things change quickly, and app data may be deleted by an update. Do not rely on it for anything important yet.

## What it does

- **Quests** with a person, deadline, reward, penalty, reminders and repetition. A completed quest can be undone for 24 hours.
- **Rewards and penalties** that come from quests or are given directly, with time to object.
- **Chat** for the whole Hold or for one role, with voice messages, photos, files, reactions, replies and dictation.
- **Roles** with their own colors and permissions. The Hold’s owner, the Keeper, decides who can do what.
- **Invite links** and QR codes with a limit, an end date and optional approval.
- **Offline use.** Saved content stays readable, and changes are sent when the connection returns.
- **No registration.** No email, phone number or password.

## Install

You need Android 9 or newer.

**With [Obtainium](https://github.com/ImranR98/Obtainium)**, which also installs updates: choose *Add App* and paste

```
https://github.com/kacpermajkowski/QuestHold
```

**By hand:** download the APK from [Releases](https://github.com/kacpermajkowski/QuestHold/releases/latest). Most phones need `arm64-v8a`.

Before you start:

- **Do not uninstall the app or clear its data to update it.** That deletes your keys and changes that were not sent yet. Install the new version over the old one.
- **Link a second device early.** There is no password and no recovery through the server. If you lose all your devices, your profile is gone.
- **A Keeper should transfer the Hold** before leaving or changing phones without linking them. Nobody else can take it over.

## Privacy

Titles, descriptions, messages, files and profile pictures are encrypted on the device, using [libsignal](https://github.com/signalapp/libsignal) between devices. The code has not had an independent security audit.

The server still sees metadata: nicknames, Hold names and icons, roles, who gave a quest to whom, deadlines and times. Push notifications go through Firebase without message content. If the phone cannot recognize your language offline, dictation may send audio to its speech service.

Releases connect to the author’s server. To run your own, see the [cloud setup](supabase/README.md).

## Built with

Kotlin and Jetpack Compose in one Gradle module. Supabase for the database, sign-in, storage and Edge Functions. Firebase Cloud Messaging for push.

- [Building and testing](docs/DEVELOPMENT.md)
- [Project map](BRIEF.md) and [workflow](WORKFLOW.md)
- [What the app should do](SPEC.md) and [what is left](BACKLOG.md)

## License

[GNU AGPL 3.0](LICENSE). If you run a changed version for others, you must offer them its source code.
