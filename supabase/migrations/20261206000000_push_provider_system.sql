-- Meet Social Media - Push Provider Configuration & Delivery Logs Schema
-- Run via Supabase CLI (`supabase db push`) or Supabase SQL Editor. Idempotent.

CREATE EXTENSION IF NOT EXISTS pgcrypto;

-- Private schema never exposed through PostgREST Data API
CREATE SCHEMA IF NOT EXISTS private;
REVOKE ALL ON SCHEMA private FROM PUBLIC, anon, authenticated;

-- 1. Single-row mutually exclusive Push Notification Provider Configuration
CREATE TABLE IF NOT EXISTS public.push_provider_config (
  id INTEGER PRIMARY KEY DEFAULT 1 CHECK (id = 1),
  active_provider TEXT NOT NULL DEFAULT 'FIREBASE' CHECK (active_provider IN ('FIREBASE', 'ONESIGNAL')),
  firebase_enabled BOOLEAN GENERATED ALWAYS AS (active_provider = 'FIREBASE') STORED,
  onesignal_enabled BOOLEAN GENERATED ALWAYS AS (active_provider = 'ONESIGNAL') STORED,
  onesignal_app_id TEXT NOT NULL DEFAULT '',
  updated_by_uid TEXT NOT NULL DEFAULT '',
  updated_by_email TEXT NOT NULL DEFAULT '',
  updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- Seed default single active row (Firebase FCM active by default)
INSERT INTO public.push_provider_config (id, active_provider, onesignal_app_id)
VALUES (1, 'FIREBASE', '')
ON CONFLICT (id) DO NOTHING;

-- Private server-only table for optional Edge Function secret fallback (service_role only, never PostgREST-exposed)
CREATE TABLE IF NOT EXISTS private.push_provider_secrets (
  provider TEXT PRIMARY KEY CHECK (provider IN ('ONESIGNAL')),
  secret_value TEXT NOT NULL,
  updated_by_uid TEXT NOT NULL DEFAULT '',
  updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
REVOKE ALL ON TABLE private.push_provider_secrets FROM PUBLIC, anon, authenticated;

-- SECURITY DEFINER RPC helpers callable exclusively by service_role
CREATE OR REPLACE FUNCTION public.get_push_provider_secret(p_provider TEXT)
RETURNS TEXT
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = private, pg_temp
AS $$
DECLARE
  v_secret TEXT;
BEGIN
  SELECT secret_value
    INTO v_secret
    FROM private.push_provider_secrets
   WHERE provider = UPPER(TRIM(COALESCE(p_provider, '')));
  RETURN COALESCE(v_secret, '');
END;
$$;

CREATE OR REPLACE FUNCTION public.upsert_push_provider_secret(
  p_provider TEXT,
  p_secret_value TEXT,
  p_admin_uid TEXT DEFAULT ''
)
RETURNS VOID
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = private, pg_temp
AS $$
BEGIN
  INSERT INTO private.push_provider_secrets (provider, secret_value, updated_by_uid, updated_at)
  VALUES (UPPER(TRIM(p_provider)), p_secret_value, COALESCE(p_admin_uid, ''), NOW())
  ON CONFLICT (provider) DO UPDATE SET
    secret_value = EXCLUDED.secret_value,
    updated_by_uid = EXCLUDED.updated_by_uid,
    updated_at = NOW();
END;
$$;

REVOKE ALL ON FUNCTION public.get_push_provider_secret(TEXT) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.get_push_provider_secret(TEXT) TO service_role;

REVOKE ALL ON FUNCTION public.upsert_push_provider_secret(TEXT, TEXT, TEXT) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.upsert_push_provider_secret(TEXT, TEXT, TEXT) TO service_role;

-- 2. Push Notification Delivery Attempts & Results Log
CREATE TABLE IF NOT EXISTS public.push_delivery_logs (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  provider TEXT NOT NULL CHECK (provider IN ('FIREBASE', 'ONESIGNAL')),
  target_uid TEXT NOT NULL DEFAULT '',
  actor_uid TEXT NOT NULL DEFAULT '',
  type TEXT NOT NULL DEFAULT 'GENERAL',
  title TEXT NOT NULL DEFAULT '',
  status TEXT NOT NULL CHECK (status IN ('SENT', 'ERROR', 'SKIPPED')),
  delivered_count INTEGER NOT NULL DEFAULT 0,
  failed_count INTEGER NOT NULL DEFAULT 0,
  error TEXT NOT NULL DEFAULT '',
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_push_delivery_logs_created_at
  ON public.push_delivery_logs (created_at DESC);

-- 3. Admin allowlist mirror table (used alongside Firebase Admins / verified bootstrap admin email)
CREATE TABLE IF NOT EXISTS public.admin_users (
  uid TEXT PRIMARY KEY,
  email TEXT NOT NULL DEFAULT '',
  role TEXT NOT NULL DEFAULT 'ADMIN',
  active BOOLEAN NOT NULL DEFAULT TRUE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

INSERT INTO public.admin_users (uid, email, role, active)
VALUES ('bootstrap_slstrms', 'slstrmstechnologies@gmail.com', 'SUPER_ADMIN', TRUE)
ON CONFLICT (uid) DO UPDATE SET
  email = EXCLUDED.email,
  active = TRUE;

-- 4. Lock down Row Level Security: only Edge Functions using service_role (after Firebase Admin auth) may write
ALTER TABLE public.push_provider_config ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.push_delivery_logs ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.admin_users ENABLE ROW LEVEL SECURITY;
ALTER TABLE private.push_provider_secrets ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS "No direct anon/auth writes on push_provider_config" ON public.push_provider_config;
CREATE POLICY "No direct anon/auth writes on push_provider_config"
  ON public.push_provider_config
  FOR ALL
  TO anon, authenticated
  USING (false)
  WITH CHECK (false);

DROP POLICY IF EXISTS "No direct anon/auth access on push_delivery_logs" ON public.push_delivery_logs;
CREATE POLICY "No direct anon/auth access on push_delivery_logs"
  ON public.push_delivery_logs
  FOR ALL
  TO anon, authenticated
  USING (false)
  WITH CHECK (false);

DROP POLICY IF EXISTS "No direct anon/auth access on admin_users" ON public.admin_users;
CREATE POLICY "No direct anon/auth access on admin_users"
  ON public.admin_users
  FOR ALL
  TO anon, authenticated
  USING (false)
  WITH CHECK (false);
