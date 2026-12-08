# Meet Social Media — Push Provider Edge Functions Setup

This project uses **Supabase Edge Functions + Supabase Postgres** to manage mutually exclusive push notification providers (**Firebase FCM** or **OneSignal**) and store `ONESIGNAL_REST_API_KEY` server-side only.

> **Important:** Always run Supabase CLI commands from the **repository root** (the folder containing `supabase/`) and pass `--use-api` if Docker is not running locally. Deploying `push-provider-config/index.ts` in isolation in the Dashboard web editor cannot resolve `../_shared/firebaseAuth.ts` unless deployed via the CLI from the project root.

## 1. Link & Push Database Migration

```bash
export SUPABASE_ACCESS_TOKEN="sbp_your_token"
npx supabase@latest link --project-ref srbciqrrarvxrtjuyezd
npx supabase@latest db push --remote=srbciqrrarvxrtjuyezd
```

## 2. Configure Supabase Edge Function Secrets

Never place `ONESIGNAL_REST_API_KEY` or Firebase Service Account keys in Android `.env`, `BuildConfig`, `SharedPreferences`, or Firebase Realtime Database.

```bash
# Required for OneSignal provider & Test Push
npx supabase@latest secrets set --remote=srbciqrrarvxrtjuyezd \
  ONESIGNAL_REST_API_KEY="os_v2_app_your_rest_api_key" \
  FIREBASE_SERVICE_ACCOUNT_JSON="$(cat /path/to/service-account.json)"
```

## 3. Deploy Edge Functions

`supabase/config.toml` disables Supabase's gateway JWT filter (`verify_jwt = false`) because admin authentication verifies the signed-in admin's **Firebase RS256 ID Token** cryptographically inside `_shared/firebaseAuth.ts`.

```bash
npx supabase@latest functions deploy push-provider-config --remote=srbciqrrarvxrtjuyezd --no-verify-jwt --use-api
npx supabase@latest functions deploy send-test-push --remote=srbciqrrarvxrtjuyezd --no-verify-jwt --use-api
```

Or run the automated deploy & probe script from repo root:
```bash
bash supabase/deploy_and_verify.sh
```
