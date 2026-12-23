# QuestHold cloud setup

Enable Anonymous Sign-Ins and Storage. Apply [migrations](migrations/) in filename order. For the linked project, `.\scripts\Database.ps1 <migration_name>` previews one pending migration without the `.sql` suffix. Only `-Apply` deploys it.

Register `app.questhold` in Firebase. The cloud build requires all six client values in the repository’s ignored `local.properties`.

```properties
SUPABASE_URL=https://PROJECT_REF.supabase.co
SUPABASE_PUBLISHABLE_KEY=sb_publishable_...
FIREBASE_APP_ID=...
FIREBASE_PROJECT_ID=...
FIREBASE_SENDER_ID=...
FIREBASE_API_KEY=...
```

- Deploy [media](functions/media/index.ts) for attachments. The [storage migration](migrations/202612130009_storage.sql) creates the private `questhold-private` bucket when Storage is available.
- Deploy [deliver](functions/deliver/index.ts) with `FCM_SERVICE_ACCOUNT` (service account JSON) and `QUESTHOLD_CRON_SECRET` (at least 32 characters). Schedule `questhold-deliver` every minute via Supabase Cron. POST with the Vault secret in `x-questhold-cron`. The function sends sync signals without message content and handles scheduled cleanup.

Keep server credentials, service role keys and local CLI state out of Git and the APK.
