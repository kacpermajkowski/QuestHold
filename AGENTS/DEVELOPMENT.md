# Setup, build and release

## Computer

Windows with PowerShell, JDK 21, Android SDK Platform 35, Build Tools 36.0.0 and `ANDROID_HOME` or `sdk.dir`. SQL and integration tests also need Node.js and `npm.cmd install --prefix .tools --ignore-scripts --no-save @electric-sql/pglite@0.6.3`.

Previews need PowerShell 7 (`pwsh`) and Node.js 20.12+. Large inline galleries also need FFmpeg with WebP support on `PATH`.

Download the dependencies once with `.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug`. After that `.\q` works offline: `.\q compile`, `.\q build` for APKs in `app/build/outputs/apk/debug/`, `.\q test`, `.\q sql all`. [QuestHold.cmd](../QuestHold.cmd) opens the last build in an emulator.

For coverage, also cache JaCoCo once with `.\gradlew.bat -PquestHoldLocal=true -Pcoverage=jvm :app:createDebugUnitTestCoverageReport`. The usual `.\q coverage` command uses the temporary Node.js relay and works offline. If you have a project-local `.tools/gradle` cache, set `$env:GRADLE_USER_HOME="$PWD\.tools\gradle"` before downloading dependencies.

To build without a cloud, add `-PquestHoldLocal=true` to the Gradle command. The app then uses a local test server on port 17841.

## Cloud

1. In Supabase, enable Anonymous Sign-Ins and Storage, and link the project with the Supabase CLI. Apply the [migrations](../supabase/migrations/) in filename order. For your own project, change the project ID in [Database.ps1](../scripts/Database.ps1), which deploys one pending migration at a time.
2. Register `app.questhold` in Firebase. Put the client values into `local.properties`, which Git ignores:

   ```properties
   SUPABASE_URL=https://PROJECT_REF.supabase.co
   SUPABASE_PUBLISHABLE_KEY=sb_publishable_...
   FIREBASE_APP_ID=...
   FIREBASE_PROJECT_ID=...
   FIREBASE_SENDER_ID=...
   FIREBASE_API_KEY=...
   ```

3. Deploy the Edge Function [media](../supabase/functions/media/index.ts) for attachments. They use the private bucket `questhold-private`, which a [migration](../supabase/migrations/202612130009_storage.sql) creates only when Storage is already enabled.
4. Deploy [deliver](../supabase/functions/deliver/index.ts) for push and cleanup, with the secrets `FCM_SERVICE_ACCOUNT` (service account JSON) and `QUESTHOLD_CRON_SECRET` (at least 32 characters). Schedule `questhold-deliver` every minute in Supabase Cron, as a POST with the Vault secret in the header `x-questhold-cron`.

5. Deploy [report](../supabase/functions/report/index.ts) for reports of bugs and ideas. It is temporary and needs no secrets.

Keep server credentials, service role keys and local CLI state out of Git and the APK.

## Releases

A push to `main` with a new `versionName` starts [the workflow](../.github/workflows/release.yml), which tests, builds, signs, tags and publishes the APKs. It stops when the signing certificate is not the expected one. It needs two Actions secrets:

- `CLIENT_PROPERTIES` — The six values above. They are in every APK, so they are not confidential.
- `SIGNING_KEYSTORE` — The keystore in Base64. **Confidential.** Keep a backup, because updates cannot be installed without this key.
