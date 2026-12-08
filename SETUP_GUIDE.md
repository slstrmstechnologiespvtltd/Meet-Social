# Meet Social Media — Production Setup Guide

## 1. Prerequisites
- Android Studio / JDK 17+
- Node.js 20+ (for `backend/`, `functions/`, and `admin-dashboard/`)
- A Firebase project (`com.slstrms.meetsocial`)
- A Supabase project for media storage
- Optional for live monetization/streaming: Razorpay, Agora, and Google AdMob accounts

## 2. Firebase Configuration
1. In the Firebase Console, register Android app **`com.slstrms.meetsocial`** with your debug & release SHA-1 / SHA-256 certificates.
2. Enable **Authentication -> Google Sign-In** (and optionally Phone/Email in Console).
3. Create a **Firebase Realtime Database** and deploy `database.rules.json`:
   ```bash
   firebase deploy --only database,firestore:rules,functions
   ```
4. Download `google-services.json` into `app/google-services.json` (never commit private service account JSON into `app/`).
5. Place your Firebase Admin service account JSON (`example-project-firebase-adminsdk-fbsvc-4b2fbc31ca.json`) in `backend/secrets/` (gitignored).

## 3. Supabase Storage Setup
1. Open the Supabase SQL Editor and run `supabase/storage_policies.sql` to create all 13 buckets and RLS policies.
2. Copy your Supabase Project URL and Anon Key into AI Studio **Secrets** (`.env` locally).
3. Put `SUPABASE_SERVICE_ROLE_KEY` **only** in `backend/.env` (never in Android).

## 4. Secrets Configuration (Android & Backend)
- In AI Studio **Secrets panel** (or root `.env` matching `.env.example`), configure:
  - `GOOGLE_WEB_CLIENT_ID`
  - `FIREBASE_RTDB_URL`
  - `FIRESTORE_DATABASE_ID`
  - `SUPABASE_URL`
  - `SUPABASE_ANON_KEY`
  - `BACKEND_API_BASE_URL`
  - `RAZORPAY_KEY_ID`
  - `AGORA_APP_ID`
  - `ADMOB_APP_ID`
- Copy `backend/.env.example` to `backend/.env` and fill in server-only secrets (`RAZORPAY_KEY_SECRET`, `RAZORPAY_WEBHOOK_SECRET`, `AGORA_APP_CERTIFICATE`, `AD_NETWORK_CALLBACK_SECRET`, `SUPABASE_SERVICE_ROLE_KEY`, plus optional `REDIS_REST_URL` / `REDIS_REST_TOKEN` for distributed feed caching).

## 5. Run Backend & Admin Dashboard
```bash
# Backend API (includes ranked /api/feed cache, dynamic monetization rules engine & /api/admin/metrics)
cd backend && npm install && npm start

# Admin Web Console
cd admin-dashboard && npm install && npm run dev
```

## 6. Build Android APKs & Release AAB
```bash
gradle :app:assembleRelease
gradle :app:bundleRelease
gradle :app:assembleRelease -PMEET_ADMIN_MODE=true
```
Outputs:
- `output/release.apk`
- `output/release.aab`
- `output/admin.apk`
