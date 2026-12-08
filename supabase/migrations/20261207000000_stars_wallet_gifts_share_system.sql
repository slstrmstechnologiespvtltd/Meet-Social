-- Meet Social Media: Share Config, Stars Wallet, Virtual Gifts & Manual UPI Payment System
-- Idempotent migration for production PostgreSQL (Supabase).

CREATE TABLE IF NOT EXISTS public.platform_share_config (
  id INTEGER PRIMARY KEY CHECK (id = 1),
  base_domain TEXT NOT NULL DEFAULT 'https://meetsocial.app',
  sharing_enabled BOOLEAN NOT NULL DEFAULT true,
  android_sha256_fingerprints JSONB NOT NULL DEFAULT '[]'::jsonb,
  updated_by_uid TEXT NOT NULL DEFAULT '',
  updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

INSERT INTO public.platform_share_config (id, base_domain, sharing_enabled)
VALUES (1, 'https://meetsocial.app', true)
ON CONFLICT (id) DO NOTHING;

CREATE TABLE IF NOT EXISTS public.star_packages (
  id TEXT PRIMARY KEY,
  title TEXT NOT NULL,
  stars_amount INTEGER NOT NULL CHECK (stars_amount > 0),
  bonus_stars INTEGER NOT NULL DEFAULT 0 CHECK (bonus_stars >= 0),
  price_inr NUMERIC(10, 2) NOT NULL CHECK (price_inr > 0),
  badge_label TEXT NOT NULL DEFAULT '',
  active BOOLEAN NOT NULL DEFAULT true,
  sort_order INTEGER NOT NULL DEFAULT 0,
  updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

INSERT INTO public.star_packages (id, title, stars_amount, bonus_stars, price_inr, badge_label, active, sort_order)
VALUES
  ('pack_starter', 'Starter Pack', 50, 0, 49.00, '', true, 1),
  ('pack_popular', 'Popular Pack', 120, 15, 99.00, 'Popular', true, 2),
  ('pack_creator', 'Creator Pack', 350, 50, 249.00, 'Best Value', true, 3),
  ('pack_superfan', 'Superfan Pack', 1000, 150, 649.00, 'Pro', true, 4),
  ('pack_vip', 'VIP Vault', 2500, 500, 1499.00, 'VIP', true, 5)
ON CONFLICT (id) DO NOTHING;

CREATE TABLE IF NOT EXISTS public.virtual_gifts (
  id TEXT PRIMARY KEY,
  name TEXT NOT NULL,
  emoji TEXT NOT NULL DEFAULT '🎁',
  icon_url TEXT NOT NULL DEFAULT '',
  star_cost INTEGER NOT NULL CHECK (star_cost > 0),
  animation_type TEXT NOT NULL DEFAULT 'PULSE',
  category TEXT NOT NULL DEFAULT 'REELS',
  active BOOLEAN NOT NULL DEFAULT true,
  sort_order INTEGER NOT NULL DEFAULT 0,
  updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

INSERT INTO public.virtual_gifts (id, name, emoji, star_cost, animation_type, category, active, sort_order)
VALUES
  ('gift_rose', 'Rose', '🌹', 5, 'FLOAT_UP', 'REELS', true, 1),
  ('gift_fire_heart', 'Fire Heart', '❤️‍🔥', 15, 'PULSE', 'REELS', true, 2),
  ('gift_crown', 'Royal Crown', '👑', 50, 'BURST', 'REELS', true, 3),
  ('gift_trophy', 'Diamond Trophy', '🏆', 150, 'CONFETTI', 'REELS', true, 4),
  ('gift_rocket', 'Super Rocket', '🚀', 300, 'ROCKET', 'REELS', true, 5)
ON CONFLICT (id) DO NOTHING;

CREATE TABLE IF NOT EXISTS public.stars_wallets (
  uid TEXT PRIMARY KEY,
  balance_stars INTEGER NOT NULL DEFAULT 0 CHECK (balance_stars >= 0),
  total_purchased_stars INTEGER NOT NULL DEFAULT 0 CHECK (total_purchased_stars >= 0),
  total_gifted_stars INTEGER NOT NULL DEFAULT 0 CHECK (total_gifted_stars >= 0),
  total_received_stars INTEGER NOT NULL DEFAULT 0 CHECK (total_received_stars >= 0),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS public.star_transactions (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  uid TEXT NOT NULL,
  tx_type TEXT NOT NULL CHECK (tx_type IN ('MANUAL_PURCHASE', 'GIFT_SENT', 'GIFT_RECEIVED', 'ADMIN_CREDIT', 'ADMIN_DEBIT')),
  stars_delta INTEGER NOT NULL,
  balance_after INTEGER NOT NULL CHECK (balance_after >= 0),
  reference_id TEXT NOT NULL DEFAULT '',
  description TEXT NOT NULL DEFAULT '',
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_star_transactions_uid_created
  ON public.star_transactions (uid, created_at DESC);

CREATE TABLE IF NOT EXISTS public.manual_payment_settings (
  id INTEGER PRIMARY KEY CHECK (id = 1),
  upi_id TEXT NOT NULL DEFAULT '',
  payee_name TEXT NOT NULL DEFAULT 'Meet Social Media',
  qr_code_url TEXT NOT NULL DEFAULT '',
  instructions TEXT NOT NULL DEFAULT 'Pay exact INR amount via UPI, capture the payment confirmation screenshot, enter your 12-digit UTR/Transaction ID, and submit for admin verification.',
  manual_upi_enabled BOOLEAN NOT NULL DEFAULT true,
  allow_manual_upi_in_app BOOLEAN NOT NULL DEFAULT true,
  play_billing_notice TEXT NOT NULL DEFAULT 'Google Play policy: For Play Store distribution in India, use Play Billing / User Choice Billing for digital Stars. Manual UPI review is intended for verified admin/direct builds.',
  updated_by_uid TEXT NOT NULL DEFAULT '',
  updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

INSERT INTO public.manual_payment_settings (id)
VALUES (1)
ON CONFLICT (id) DO NOTHING;

CREATE TABLE IF NOT EXISTS public.manual_payment_requests (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  uid TEXT NOT NULL,
  user_name TEXT NOT NULL DEFAULT '',
  package_id TEXT NOT NULL REFERENCES public.star_packages(id),
  package_title TEXT NOT NULL,
  stars_credited INTEGER NOT NULL CHECK (stars_credited > 0),
  amount_inr NUMERIC(10, 2) NOT NULL CHECK (amount_inr > 0),
  utr_number TEXT NOT NULL,
  normalized_utr TEXT NOT NULL,
  proof_storage_path TEXT NOT NULL,
  note TEXT NOT NULL DEFAULT '',
  status TEXT NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED')),
  rejection_reason TEXT NOT NULL DEFAULT '',
  reviewed_by_uid TEXT NOT NULL DEFAULT '',
  reviewed_at TIMESTAMPTZ,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_manual_payment_requests_status_created
  ON public.manual_payment_requests (status, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_manual_payment_requests_uid_created
  ON public.manual_payment_requests (uid, created_at DESC);

CREATE UNIQUE INDEX IF NOT EXISTS idx_manual_payment_unique_active_utr
  ON public.manual_payment_requests (normalized_utr)
  WHERE status IN ('PENDING', 'APPROVED');

CREATE TABLE IF NOT EXISTS public.gift_transactions (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  idempotency_key TEXT NOT NULL UNIQUE,
  reel_id TEXT NOT NULL,
  sender_uid TEXT NOT NULL,
  sender_name TEXT NOT NULL DEFAULT '',
  recipient_uid TEXT NOT NULL,
  recipient_name TEXT NOT NULL DEFAULT '',
  gift_id TEXT NOT NULL REFERENCES public.virtual_gifts(id),
  gift_name TEXT NOT NULL,
  gift_emoji TEXT NOT NULL DEFAULT '🎁',
  star_cost INTEGER NOT NULL CHECK (star_cost > 0),
  creator_share_inr NUMERIC(10, 2) NOT NULL DEFAULT 0,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_gift_transactions_sender_created
  ON public.gift_transactions (sender_uid, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_gift_transactions_recipient_created
  ON public.gift_transactions (recipient_uid, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_gift_transactions_reel
  ON public.gift_transactions (reel_id, created_at DESC);

-- Enable strict Row-Level Security (all client mutations mediated by Edge Functions with service_role + Firebase Admin verification)
ALTER TABLE public.platform_share_config ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.star_packages ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.virtual_gifts ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.stars_wallets ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.star_transactions ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.manual_payment_settings ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.manual_payment_requests ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.gift_transactions ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS "Public share config read" ON public.platform_share_config;
CREATE POLICY "Public share config read"
  ON public.platform_share_config FOR SELECT
  TO anon, authenticated
  USING (true);

DROP POLICY IF EXISTS "Public active star packages read" ON public.star_packages;
CREATE POLICY "Public active star packages read"
  ON public.star_packages FOR SELECT
  TO anon, authenticated
  USING (active = true);

DROP POLICY IF EXISTS "Public active virtual gifts read" ON public.virtual_gifts;
CREATE POLICY "Public active virtual gifts read"
  ON public.virtual_gifts FOR SELECT
  TO anon, authenticated
  USING (active = true);

-- Deny direct client reads/writes on sensitive tables (mediated by verified Edge Functions using service_role)
REVOKE ALL ON public.stars_wallets FROM anon, authenticated;
REVOKE ALL ON public.star_transactions FROM anon, authenticated;
REVOKE ALL ON public.manual_payment_settings FROM anon, authenticated;
REVOKE ALL ON public.manual_payment_requests FROM anon, authenticated;
REVOKE ALL ON public.gift_transactions FROM anon, authenticated;

-- Private Storage Bucket for payment proof screenshots
INSERT INTO storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
VALUES
  ('payment-proofs', 'payment-proofs', false, 10485760, ARRAY['image/jpeg', 'image/png', 'image/webp'])
ON CONFLICT (id) DO UPDATE SET
  public = false,
  file_size_limit = EXCLUDED.file_size_limit,
  allowed_mime_types = EXCLUDED.allowed_mime_types;

-- Atomic server-side RPCs
CREATE OR REPLACE FUNCTION public.credit_approved_payment(
  p_request_id UUID,
  p_admin_uid TEXT
)
RETURNS TABLE(
  request_id UUID,
  target_uid TEXT,
  stars_added INTEGER,
  new_balance INTEGER,
  package_title TEXT
)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_temp
AS $$
DECLARE
  v_req public.manual_payment_requests%ROWTYPE;
  v_balance INTEGER;
BEGIN
  IF COALESCE(TRIM(p_admin_uid), '') = '' THEN
    RAISE EXCEPTION 'Admin UID required';
  END IF;

  SELECT * INTO v_req
  FROM public.manual_payment_requests
  WHERE id = p_request_id
  FOR UPDATE;

  IF NOT FOUND THEN
    RAISE EXCEPTION 'Payment request not found';
  END IF;

  IF v_req.status <> 'PENDING' THEN
    RAISE EXCEPTION 'Payment request already reviewed (%)', v_req.status;
  END IF;

  IF v_req.uid = p_admin_uid THEN
    RAISE EXCEPTION 'Self-approval of payment requests is forbidden';
  END IF;

  INSERT INTO public.stars_wallets (uid, balance_stars, total_purchased_stars, updated_at)
  VALUES (v_req.uid, v_req.stars_credited, v_req.stars_credited, NOW())
  ON CONFLICT (uid) DO UPDATE
  SET balance_stars = public.stars_wallets.balance_stars + v_req.stars_credited,
      total_purchased_stars = public.stars_wallets.total_purchased_stars + v_req.stars_credited,
      updated_at = NOW()
  RETURNING balance_stars INTO v_balance;

  UPDATE public.manual_payment_requests
  SET status = 'APPROVED',
      rejection_reason = '',
      reviewed_by_uid = p_admin_uid,
      reviewed_at = NOW()
  WHERE id = p_request_id;

  INSERT INTO public.star_transactions (
    uid, tx_type, stars_delta, balance_after, reference_id, description
  ) VALUES (
    v_req.uid,
    'MANUAL_PURCHASE',
    v_req.stars_credited,
    v_balance,
    p_request_id::text,
    'Approved UPI purchase: ' || v_req.package_title || ' (UTR ' || v_req.utr_number || ')'
  );

  RETURN QUERY SELECT v_req.id, v_req.uid, v_req.stars_credited, v_balance, v_req.package_title;
END;
$$;

CREATE OR REPLACE FUNCTION public.reject_manual_payment(
  p_request_id UUID,
  p_admin_uid TEXT,
  p_reason TEXT
)
RETURNS TABLE(
  request_id UUID,
  target_uid TEXT,
  package_title TEXT,
  rejection_reason TEXT
)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_temp
AS $$
DECLARE
  v_req public.manual_payment_requests%ROWTYPE;
  v_clean_reason TEXT;
BEGIN
  v_clean_reason := COALESCE(NULLIF(TRIM(p_reason), ''), 'Payment could not be verified');
  SELECT * INTO v_req
  FROM public.manual_payment_requests
  WHERE id = p_request_id
  FOR UPDATE;

  IF NOT FOUND THEN
    RAISE EXCEPTION 'Payment request not found';
  END IF;

  IF v_req.status <> 'PENDING' THEN
    RAISE EXCEPTION 'Payment request already reviewed (%)', v_req.status;
  END IF;

  UPDATE public.manual_payment_requests
  SET status = 'REJECTED',
      rejection_reason = v_clean_reason,
      reviewed_by_uid = p_admin_uid,
      reviewed_at = NOW()
  WHERE id = p_request_id;

  RETURN QUERY SELECT v_req.id, v_req.uid, v_req.package_title, v_clean_reason;
END;
$$;

CREATE OR REPLACE FUNCTION public.send_reel_gift(
  p_idempotency_key TEXT,
  p_sender_uid TEXT,
  p_sender_name TEXT,
  p_recipient_uid TEXT,
  p_recipient_name TEXT,
  p_reel_id TEXT,
  p_gift_id TEXT
)
RETURNS TABLE(
  gift_tx_id UUID,
  duplicate BOOLEAN,
  sender_new_balance INTEGER,
  recipient_new_balance INTEGER,
  star_cost INTEGER,
  gift_name TEXT,
  gift_emoji TEXT,
  creator_share_inr NUMERIC
)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_temp
AS $$
DECLARE
  v_existing public.gift_transactions%ROWTYPE;
  v_gift public.virtual_gifts%ROWTYPE;
  v_sender_wallet public.stars_wallets%ROWTYPE;
  v_sender_bal INTEGER;
  v_recip_bal INTEGER;
  v_share_inr NUMERIC(10, 2);
  v_tx_id UUID;
BEGIN
  IF COALESCE(TRIM(p_idempotency_key), '') = '' THEN
    RAISE EXCEPTION 'Idempotency key is required';
  END IF;
  IF COALESCE(TRIM(p_sender_uid), '') = '' OR COALESCE(TRIM(p_recipient_uid), '') = '' THEN
    RAISE EXCEPTION 'Sender and recipient are required';
  END IF;
  IF p_sender_uid = p_recipient_uid THEN
    RAISE EXCEPTION 'You cannot send a gift to your own reel';
  END IF;

  SELECT * INTO v_existing
  FROM public.gift_transactions
  WHERE idempotency_key = p_idempotency_key;

  IF FOUND THEN
    SELECT balance_stars INTO v_sender_bal FROM public.stars_wallets WHERE uid = p_sender_uid;
    SELECT balance_stars INTO v_recip_bal FROM public.stars_wallets WHERE uid = p_recipient_uid;
    RETURN QUERY SELECT
      v_existing.id,
      true,
      COALESCE(v_sender_bal, 0),
      COALESCE(v_recip_bal, 0),
      v_existing.star_cost,
      v_existing.gift_name,
      v_existing.gift_emoji,
      v_existing.creator_share_inr;
    RETURN;
  END IF;

  SELECT * INTO v_gift
  FROM public.virtual_gifts
  WHERE id = p_gift_id AND active = true;

  IF NOT FOUND THEN
    RAISE EXCEPTION 'Selected gift is unavailable';
  END IF;

  INSERT INTO public.stars_wallets (uid)
  VALUES (p_sender_uid)
  ON CONFLICT (uid) DO NOTHING;

  SELECT * INTO v_sender_wallet
  FROM public.stars_wallets
  WHERE uid = p_sender_uid
  FOR UPDATE;

  IF v_sender_wallet.balance_stars < v_gift.star_cost THEN
    RAISE EXCEPTION 'INSUFFICIENT_STARS: Need % Stars (current balance: %)', v_gift.star_cost, v_sender_wallet.balance_stars;
  END IF;

  v_share_inr := ROUND((v_gift.star_cost * 0.70)::numeric, 2);

  UPDATE public.stars_wallets
  SET balance_stars = balance_stars - v_gift.star_cost,
      total_gifted_stars = total_gifted_stars + v_gift.star_cost,
      updated_at = NOW()
  WHERE uid = p_sender_uid
  RETURNING balance_stars INTO v_sender_bal;

  INSERT INTO public.stars_wallets (uid, balance_stars, total_received_stars, updated_at)
  VALUES (p_recipient_uid, v_gift.star_cost, v_gift.star_cost, NOW())
  ON CONFLICT (uid) DO UPDATE
  SET balance_stars = public.stars_wallets.balance_stars + v_gift.star_cost,
      total_received_stars = public.stars_wallets.total_received_stars + v_gift.star_cost,
      updated_at = NOW()
  RETURNING balance_stars INTO v_recip_bal;

  INSERT INTO public.gift_transactions (
    idempotency_key, reel_id, sender_uid, sender_name, recipient_uid, recipient_name,
    gift_id, gift_name, gift_emoji, star_cost, creator_share_inr
  ) VALUES (
    p_idempotency_key, p_reel_id, p_sender_uid, p_sender_name, p_recipient_uid, p_recipient_name,
    v_gift.id, v_gift.name, v_gift.emoji, v_gift.star_cost, v_share_inr
  )
  RETURNING id INTO v_tx_id;

  INSERT INTO public.star_transactions (
    uid, tx_type, stars_delta, balance_after, reference_id, description
  ) VALUES
    (p_sender_uid, 'GIFT_SENT', -v_gift.star_cost, v_sender_bal, v_tx_id::text, 'Sent ' || v_gift.emoji || ' ' || v_gift.name || ' on Reel'),
    (p_recipient_uid, 'GIFT_RECEIVED', v_gift.star_cost, v_recip_bal, v_tx_id::text, 'Received ' || v_gift.emoji || ' ' || v_gift.name || ' from ' || COALESCE(NULLIF(p_sender_name, ''), 'Fan'));

  RETURN QUERY SELECT v_tx_id, false, v_sender_bal, v_recip_bal, v_gift.star_cost, v_gift.name, v_gift.emoji, v_share_inr;
END;
$$;

CREATE OR REPLACE FUNCTION public.admin_adjust_stars(
  p_target_uid TEXT,
  p_delta INTEGER,
  p_reason TEXT,
  p_admin_uid TEXT
)
RETURNS TABLE(
  target_uid TEXT,
  new_balance INTEGER,
  stars_delta INTEGER
)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_temp
AS $$
DECLARE
  v_cur INTEGER;
  v_next INTEGER;
BEGIN
  IF p_delta = 0 THEN
    RAISE EXCEPTION 'Star adjustment delta cannot be zero';
  END IF;

  INSERT INTO public.stars_wallets (uid)
  VALUES (p_target_uid)
  ON CONFLICT (uid) DO NOTHING;

  SELECT balance_stars INTO v_cur
  FROM public.stars_wallets
  WHERE uid = p_target_uid
  FOR UPDATE;

  v_next := v_cur + p_delta;
  IF v_next < 0 THEN
    RAISE EXCEPTION 'Resulting balance cannot be negative';
  END IF;

  UPDATE public.stars_wallets
  SET balance_stars = v_next,
      updated_at = NOW()
  WHERE uid = p_target_uid;

  INSERT INTO public.star_transactions (
    uid, tx_type, stars_delta, balance_after, reference_id, description
  ) VALUES (
    p_target_uid,
    CASE WHEN p_delta > 0 THEN 'ADMIN_CREDIT' ELSE 'ADMIN_DEBIT' END,
    p_delta,
    v_next,
    p_admin_uid,
    COALESCE(NULLIF(TRIM(p_reason), ''), 'Admin wallet adjustment')
  );

  RETURN QUERY SELECT p_target_uid, v_next, p_delta;
END;
$$;

REVOKE ALL ON FUNCTION public.credit_approved_payment(UUID, TEXT) FROM PUBLIC, anon, authenticated;
REVOKE ALL ON FUNCTION public.reject_manual_payment(UUID, TEXT, TEXT) FROM PUBLIC, anon, authenticated;
REVOKE ALL ON FUNCTION public.send_reel_gift(TEXT, TEXT, TEXT, TEXT, TEXT, TEXT, TEXT) FROM PUBLIC, anon, authenticated;
REVOKE ALL ON FUNCTION public.admin_adjust_stars(TEXT, INTEGER, TEXT, TEXT) FROM PUBLIC, anon, authenticated;

GRANT EXECUTE ON FUNCTION public.credit_approved_payment(UUID, TEXT) TO service_role;
GRANT EXECUTE ON FUNCTION public.reject_manual_payment(UUID, TEXT, TEXT) TO service_role;
GRANT EXECUTE ON FUNCTION public.send_reel_gift(TEXT, TEXT, TEXT, TEXT, TEXT, TEXT, TEXT) TO service_role;
GRANT EXECUTE ON FUNCTION public.admin_adjust_stars(TEXT, INTEGER, TEXT, TEXT) TO service_role;
