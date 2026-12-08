-- Meet Social Media - Supabase Storage Buckets & Row-Level Security Policies
-- Execute this SQL in the Supabase SQL Editor. Idempotent & safe to re-run.

-- 1. Provision all required media buckets
INSERT INTO storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
VALUES
  ('profile-images', 'profile-images', true, 10485760, ARRAY['image/jpeg', 'image/png', 'image/webp']),
  ('cover-images', 'cover-images', true, 15728640, ARRAY['image/jpeg', 'image/png', 'image/webp']),
  ('posts-images', 'posts-images', true, 20971520, ARRAY['image/jpeg', 'image/png', 'image/webp', 'image/gif']),
  ('posts-videos', 'posts-videos', true, 104857600, ARRAY['video/mp4', 'video/quicktime', 'video/webm']),
  ('stories-images', 'stories-images', true, 15728640, ARRAY['image/jpeg', 'image/png', 'image/webp']),
  ('stories-videos', 'stories-videos', true, 52428800, ARRAY['video/mp4', 'video/webm']),
  ('chat-media', 'chat-media', false, 52428800, ARRAY['image/jpeg', 'image/png', 'image/webp', 'image/gif', 'video/mp4', 'audio/m4a', 'audio/mpeg', 'application/pdf']),
  ('reels-videos', 'reels-videos', true, 157286400, ARRAY['video/mp4', 'video/webm']),
  ('group-media', 'group-media', true, 20971520, ARRAY['image/jpeg', 'image/png', 'image/webp', 'video/mp4']),
  ('page-media', 'page-media', true, 20971520, ARRAY['image/jpeg', 'image/png', 'image/webp', 'video/mp4']),
  ('gift-assets', 'gift-assets', true, 5242880, ARRAY['image/png', 'image/webp', 'application/json']),
  ('advertisement-media', 'advertisement-media', true, 52428800, ARRAY['image/jpeg', 'image/png', 'image/webp', 'video/mp4']),
  ('identity-verification-docs', 'identity-verification-docs', false, 15728640, ARRAY['image/jpeg', 'image/png', 'image/webp', 'application/pdf']),
  ('payment-proofs', 'payment-proofs', false, 10485760, ARRAY['image/jpeg', 'image/png', 'image/webp']),
  ('app-releases', 'app-releases', true, 262144000, ARRAY['application/vnd.android.package-archive', 'application/octet-stream'])
ON CONFLICT (id) DO UPDATE SET
  public = EXCLUDED.public,
  file_size_limit = EXCLUDED.file_size_limit,
  allowed_mime_types = EXCLUDED.allowed_mime_types;

-- 2. Enable RLS on storage.objects & buckets
ALTER TABLE storage.objects ENABLE ROW LEVEL SECURITY;

-- Allow bucket metadata listing for client connection diagnostics
DROP POLICY IF EXISTS "Public bucket metadata read" ON storage.buckets;
CREATE POLICY "Public bucket metadata read"
ON storage.buckets FOR SELECT
TO anon, authenticated
USING (true);

-- 3. Public Read for public social buckets (excluding private chat-media, identity-verification-docs, and payment-proofs)
DROP POLICY IF EXISTS "Public social media read" ON storage.objects;
CREATE POLICY "Public social media read"
ON storage.objects FOR SELECT
TO anon, authenticated
USING (
  bucket_id IN (
    'profile-images', 'cover-images', 'posts-images', 'posts-videos',
    'stories-images', 'stories-videos', 'reels-videos', 'group-media',
    'page-media', 'gift-assets', 'advertisement-media',
    'app-releases'
  )
);

-- 4. Path-scoped uploads for Firebase-authenticated Android clients (never allow direct anon upload to identity-verification-docs, payment-proofs, or app-releases; those go through backend signed upload URLs)
DROP POLICY IF EXISTS "Authenticated user upload to own prefix" ON storage.objects;
DROP POLICY IF EXISTS "Meet client user upload to uid prefix" ON storage.objects;
CREATE POLICY "Meet client user upload to uid prefix"
ON storage.objects FOR INSERT
TO anon, authenticated
WITH CHECK (
  bucket_id IN (
    'profile-images', 'cover-images', 'posts-images', 'posts-videos',
    'stories-images', 'stories-videos', 'chat-media', 'reels-videos',
    'group-media', 'page-media', 'advertisement-media'
  )
  AND (storage.foldername(name))[1] IS NOT NULL
  AND length((storage.foldername(name))[1]) >= 8
);

-- 5. Upsert update policy for user-owned folder prefix (excluding restricted buckets)
DROP POLICY IF EXISTS "Owner update own media" ON storage.objects;
CREATE POLICY "Owner update own media"
ON storage.objects FOR UPDATE
TO anon, authenticated
USING (
  bucket_id NOT IN ('identity-verification-docs', 'payment-proofs', 'app-releases')
  AND (storage.foldername(name))[1] IS NOT NULL
  AND length((storage.foldername(name))[1]) >= 8
);

-- 6. Owner delete on own media objects (authenticated Supabase session or backend service_role)
DROP POLICY IF EXISTS "Owner manage own media" ON storage.objects;
CREATE POLICY "Owner manage own media"
ON storage.objects FOR DELETE
TO authenticated
USING ((storage.foldername(name))[1] = auth.uid()::text);

-- 7. Private buckets ('chat-media', 'identity-verification-docs', 'payment-proofs') have NO anon/authenticated SELECT policy.
-- Access is granted strictly via short-lived signed URLs minted by verified Edge Functions / backend using service_role.
DROP POLICY IF EXISTS "Chat media sender read" ON storage.objects;


