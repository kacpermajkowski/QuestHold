# QuestHold

Shared quests, rewards, penalties and chat for families, couples and friends. An Android app in English and Polish.

You form a group called a **Hold**. Its members give each other quests with deadlines, promise rewards, set penalties for missed ones and talk about it all in one chat, with voice messages, photos and files. The Hold’s owner, the Keeper, decides with roles who can do what. The app also works offline and needs no email, phone number or password.

> **Early test version.** An update may delete app data. Do not rely on it for anything important yet.

## Install

You need Android 9 or newer. Add this address in [Obtainium](https://github.com/ImranR98/Obtainium), which also installs updates:

```
https://github.com/kacpermajkowski/QuestHold
```

Or download the APK from [Releases](https://github.com/kacpermajkowski/QuestHold/releases/latest). Most phones need `arm64-v8a`.

- **Install updates over the old version.** Uninstalling or clearing data deletes your keys and unsent changes.
- **Link a second device early.** If you lose all your devices, your profile cannot be recovered.
- **A Keeper should transfer the Hold** before leaving or changing phones without linking them. Nobody else can take it over.

## Privacy

Titles, descriptions, messages, files and profile pictures are encrypted on the device, using [libsignal](https://github.com/signalapp/libsignal) between devices. The code has not had an independent security audit.

The server still sees metadata: nicknames, Hold names and icons, roles, who gave a quest to whom, deadlines and times. Push notifications go through Firebase without message content. If the phone cannot recognize your language offline, dictation may send audio to its speech service. Unlinking a device does not delete its offline copies.

Releases connect to the author’s server. You can [build the app and run your own](AGENTS/DEVELOPMENT.md).

## Development

Kotlin and Jetpack Compose, Supabase and Firebase Cloud Messaging. See the [project map](AGENTS/BRIEF.md), the [product rules](AGENTS/SPEC.md) and the [backlog](AGENTS/BACKLOG.md).

## License

[GNU AGPL 3.0](LICENSE). If you run a changed version for others, you must offer them its source code.
