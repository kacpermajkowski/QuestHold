# Building and testing

You need JDK 21, Android SDK Platform 35, Build Tools 36.0.0 and `ANDROID_HOME` or `sdk.dir`. Run the commands in PowerShell from the project folder.

## Build

- **Without a cloud** — `.\gradlew.bat -PquestHoldLocal=true :app:testDebugUnitTest :app:assembleDebug`. The local Node and PGlite server uses port 17841 and `.tools/relay-data`. A phone without the server can only use its local profile.
- **With a cloud** — Set up [Supabase and Firebase](../supabase/README.md), then run `.\q build`. It uses the Gradle cache offline. The first time, download the dependencies with `.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug`.

APKs for arm64-v8a, armeabi-v7a and x86_64 are written to `app/build/outputs/apk/debug/`. An update without losing data needs the same signing key.

## Releases

`.\q release` moves `main` to `dev` and pushes it. A new `versionName` on `main` starts [the release workflow](../.github/workflows/release.yml). It runs the quick tests, builds and signs the APKs, creates the tag `v<version>` if it is missing, and publishes the release that Obtainium installs. A push without a new version releases nothing.

The repository needs two Actions secrets:

| Secret | Content |
|---|---|
| `CLIENT_PROPERTIES` | The six client values of `local.properties`. They are part of every APK, so they are not confidential. |
| `SIGNING_KEYSTORE` | The signing keystore in Base64. **Confidential.** Keep a backup, because updates cannot be installed without this key. |

The workflow stops when the certificate is not the expected one.

## Tests

SQL and integration tests need Node.js. Install PGlite with `npm.cmd install --prefix .tools --ignore-scripts --no-save @electric-sql/pglite@0.6.3`.

| Command | What it runs |
|---|---|
| `.\q test` | JVM tests without integration, with the cloud settings |
| `.\q integration` | All JVM tests with a temporary database in memory |
| `.\q screens [options]` | Pictures of the real screens without a device, in `.tools/screens`. Join options with a hyphen: `en`, `dark`, `large` (200% text), `narrow` (320 dp), `instant` (only checks instant results). The first run downloads Robolectric with `.\gradlew.bat :app:testDebugUnitTest -Pscreens=all`. |
| `.\q sql all` | All SQL suites except `concurrency` |
| `.\q sql concurrency` | Simultaneous actions in a real Postgres. Needs Docker and the image `postgres:17`. |
| `.\q sql <name>` | One suite, for example `.\q sql polling` |
| `.\q one <class or class.test>` | One class or test with a temporary database |
| `.\q look "chat; quest" [en,pl-dark]` | Chosen screens in one picture, `.tools/look/sheet.png`. See the [workflow](../WORKFLOW.md). |
| `.\q results` | The last JVM report without compiling |

## Testing by hand

Use [QuestHold.cmd](../QuestHold.cmd) for one emulator or `.\scripts\Emulators.ps1` for two. Both use the APK of the last `.\q build` and reinstall it only when it differs. The cloud pair needs Google APIs. `-ColdBoot` skips the snapshot, and `-Reinstall` installs again without clearing data.

1. Create two profiles. On A, create a Hold and invite B. On B, join with the link or QR code. On A, accept the request.
2. Give B a role. Check that B sees the right quests and messages before and after a permission change. Give B a quest, complete it on B and check the archive.
3. Test device linking separately. On a clean B, choose “I already have a profile”. Scan the confidential QR code of A within five minutes and compare the codes. Then unlink B and check that the QR code cannot be used again.

## Known limits

Older messages need an available device that has their keys. Unlinking a device does not delete its offline copies. Attachments are limited to 8 MiB and should be kept for 30 days. Older chat pages and files outside the cache need a connection. Android may delay reminders.
