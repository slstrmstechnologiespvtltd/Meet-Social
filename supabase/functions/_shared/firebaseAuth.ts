import { createClient, SupabaseClient } from 'https://esm.sh/@supabase/supabase-js@2.49.1';

const FIREBASE_PROJECT_ID =
  Deno.env.get('FIREBASE_PROJECT_ID')?.trim() || 'meet-social-media-india';
const FIREBASE_RTDB_URL = (
  Deno.env.get('FIREBASE_RTDB_URL')?.trim() ||
  'https://meet-social-media-india-default-rtdb.firebaseio.com'
).replace(/\/+$/, '');

const BOOTSTRAP_ADMIN_EMAILS = new Set(
  [
    'slstrmstechnologies@gmail.com',
    ...(Deno.env.get('ADMIN_EMAILS') || '').split(','),
  ]
    .map((e) => e.trim().toLowerCase())
    .filter(Boolean)
);

const GOOGLE_JWKS_URL =
  'https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com';

let jwksCache: { keys: JsonWebKey[]; expiresAt: number } | null = null;
let googleOAuthCache: { token: string; expiresAt: number; projectId: string } | null = null;

export function buildCorsHeaders(req: Request): Record<string, string> {
  const origin = req.headers.get('origin') || '';
  const allowList = (Deno.env.get('ALLOWED_ORIGINS') || '')
    .split(',')
    .map((s) => s.trim())
    .filter(Boolean);

  const isLocal =
    origin.startsWith('http://localhost:') ||
    origin.startsWith('http://127.0.0.1:');
  const isHostedApp =
    origin.startsWith('https://') &&
    (origin.endsWith('.run.app') ||
      origin.endsWith('.web.app') ||
      origin.endsWith('.firebaseapp.com') ||
      allowList.includes(origin));

  const headers: Record<string, string> = {
    'Access-Control-Allow-Headers':
      'authorization, x-client-info, apikey, content-type, x-firebase-auth',
    'Access-Control-Allow-Methods': 'GET, POST, OPTIONS',
    Vary: 'Origin',
  };
  if (origin && (isLocal || isHostedApp || allowList.includes(origin))) {
    headers['Access-Control-Allow-Origin'] = origin;
  }
  return headers;
}

export function jsonResponse(
  req: Request,
  status: number,
  body: Record<string, unknown>
): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      ...buildCorsHeaders(req),
      'Content-Type': 'application/json',
    },
  });
}

export function getSupabaseAdmin(): SupabaseClient {
  const url = Deno.env.get('SUPABASE_URL')?.trim();
  const serviceKey = Deno.env.get('SUPABASE_SERVICE_ROLE_KEY')?.trim();
  if (!url || !serviceKey) {
    throw new Error('SUPABASE_URL or SUPABASE_SERVICE_ROLE_KEY is missing in Edge Function environment.');
  }
  return createClient(url, serviceKey, {
    auth: { persistSession: false, autoRefreshToken: false },
  });
}

function decodeBase64UrlToBytes(input: string): Uint8Array<ArrayBuffer> {
  const padded = input.replace(/-/g, '+').replace(/_/g, '/') +
    '='.repeat((4 - (input.length % 4)) % 4);
  const bin = atob(padded);
  const buffer = new ArrayBuffer(bin.length);
  const bytes = new Uint8Array(buffer);
  for (let i = 0; i < bin.length; i++) {
    bytes[i] = bin.charCodeAt(i);
  }
  return bytes;
}

function encodeBytesToBase64Url(bytes: Uint8Array): string {
  let bin = '';
  for (let i = 0; i < bytes.length; i++) {
    bin += String.fromCharCode(bytes[i]);
  }
  return btoa(bin).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

async function fetchGoogleJwks(): Promise<(JsonWebKey & { kid?: string })[]> {
  const now = Date.now();
  if (jwksCache && jwksCache.expiresAt > now) {
    return jwksCache.keys as (JsonWebKey & { kid?: string })[];
  }
  const resp = await fetch(GOOGLE_JWKS_URL);
  if (!resp.ok) {
    throw new Error(`Failed to fetch Firebase public keys (HTTP ${resp.status})`);
  }
  const data = await resp.json();
  const keys = Array.isArray(data?.keys) ? data.keys : [];
  jwksCache = { keys, expiresAt: now + 60 * 60 * 1000 };
  return keys;
}

export interface VerifiedFirebaseUser {
  uid: string;
  email: string;
  emailVerified: boolean;
}

export async function verifyFirebaseIdToken(req: Request): Promise<VerifiedFirebaseUser> {
  const rawHeader =
    req.headers.get('x-firebase-auth') ||
    req.headers.get('authorization') ||
    '';
  const token = rawHeader.replace(/^Bearer\s+/i, '').trim();
  if (!token) {
    throw new HttpAuthError(401, 'Missing Firebase authentication token.');
  }
  const parts = token.split('.');
  if (parts.length !== 3) {
    throw new HttpAuthError(401, 'Malformed Firebase ID token.');
  }

  let header: { alg?: string; kid?: string };
  let payload: {
    iss?: string;
    aud?: string;
    sub?: string;
    exp?: number;
    iat?: number;
    email?: string;
    email_verified?: boolean;
  };
  try {
    header = JSON.parse(new TextDecoder().decode(decodeBase64UrlToBytes(parts[0])));
    payload = JSON.parse(new TextDecoder().decode(decodeBase64UrlToBytes(parts[1])));
  } catch {
    throw new HttpAuthError(401, 'Invalid Firebase ID token encoding.');
  }

  if (header.alg !== 'RS256' || !header.kid) {
    throw new HttpAuthError(401, 'Unsupported Firebase token algorithm or missing key ID.');
  }

  const nowSec = Math.floor(Date.now() / 1000);
  const expectedIssuer = `https://securetoken.google.com/${FIREBASE_PROJECT_ID}`;
  if (payload.iss !== expectedIssuer || payload.aud !== FIREBASE_PROJECT_ID) {
    throw new HttpAuthError(401, 'Firebase token project mismatch.');
  }
  if (!payload.sub || typeof payload.sub !== 'string') {
    throw new HttpAuthError(401, 'Firebase token missing user subject.');
  }
  if (!payload.exp || payload.exp <= nowSec) {
    throw new HttpAuthError(401, 'Firebase session expired. Please sign in again.');
  }
  if (payload.iat && payload.iat > nowSec + 300) {
    throw new HttpAuthError(401, 'Firebase token issued-at time is invalid.');
  }

  let keys = await fetchGoogleJwks();
  let matchingKey = keys.find((k) => k.kid === header.kid);
  if (!matchingKey) {
    jwksCache = null;
    keys = await fetchGoogleJwks();
    matchingKey = keys.find((k) => k.kid === header.kid);
  }
  if (!matchingKey) {
    throw new HttpAuthError(401, 'Firebase signing key not recognized.');
  }

  const cryptoKey = await crypto.subtle.importKey(
    'jwk',
    matchingKey,
    { name: 'RSASSA-PKCS1-v1_5', hash: 'SHA-256' },
    false,
    ['verify']
  );

  const signingBytes = new TextEncoder().encode(`${parts[0]}.${parts[1]}`);
  const signingBuffer = new ArrayBuffer(signingBytes.byteLength);
  new Uint8Array(signingBuffer).set(signingBytes);
  const signatureBytes = decodeBase64UrlToBytes(parts[2]);
  const valid = await crypto.subtle.verify(
    'RSASSA-PKCS1-v1_5',
    cryptoKey,
    signatureBytes,
    signingBuffer
  );
  if (!valid) {
    throw new HttpAuthError(401, 'Invalid Firebase ID token signature.');
  }

  return {
    uid: payload.sub,
    email: String(payload.email || '').trim().toLowerCase(),
    emailVerified: payload.email_verified === true,
  };
}

export class HttpAuthError extends Error {
  status: number;
  constructor(status: number, message: string) {
    super(message);
    this.status = status;
  }
}

export interface FirebaseServiceAccount {
  project_id: string;
  client_email: string;
  private_key: string;
}

export function getFirebaseServiceAccount(): FirebaseServiceAccount | null {
  const raw = Deno.env.get('FIREBASE_SERVICE_ACCOUNT_JSON')?.trim();
  if (!raw) return null;
  try {
    const parsed = JSON.parse(raw);
    if (parsed?.project_id && parsed?.client_email && parsed?.private_key) {
      return parsed as FirebaseServiceAccount;
    }
    return null;
  } catch {
    return null;
  }
}

function pemToArrayBuffer(pem: string): ArrayBuffer {
  const clean = pem
    .replace(/-----BEGIN PRIVATE KEY-----/g, '')
    .replace(/-----END PRIVATE KEY-----/g, '')
    .replace(/\\n/g, '')
    .replace(/\s+/g, '');
  const bin = atob(clean);
  const buffer = new ArrayBuffer(bin.length);
  const bytes = new Uint8Array(buffer);
  for (let i = 0; i < bin.length; i++) {
    bytes[i] = bin.charCodeAt(i);
  }
  return buffer;
}

export async function getGoogleAccessToken(): Promise<{ token: string; projectId: string } | null> {
  const sa = getFirebaseServiceAccount();
  if (!sa) return null;

  const now = Date.now();
  if (googleOAuthCache && googleOAuthCache.expiresAt > now && googleOAuthCache.projectId === sa.project_id) {
    return { token: googleOAuthCache.token, projectId: googleOAuthCache.project_id };
  }

  const nowSec = Math.floor(now / 1000);
  const headerB64 = encodeBytesToBase64Url(
    new TextEncoder().encode(JSON.stringify({ alg: 'RS256', typ: 'JWT' }))
  );
  const claimB64 = encodeBytesToBase64Url(
    new TextEncoder().encode(
      JSON.stringify({
        iss: sa.client_email,
        scope:
          'https://www.googleapis.com/auth/firebase.database https://www.googleapis.com/auth/userinfo.email https://www.googleapis.com/auth/firebase.messaging',
        aud: 'https://oauth2.googleapis.com/token',
        iat: nowSec,
        exp: nowSec + 3600,
      })
    )
  );
  const signingInput = `${headerB64}.${claimB64}`;
  const key = await crypto.subtle.importKey(
    'pkcs8',
    pemToArrayBuffer(sa.private_key),
    { name: 'RSASSA-PKCS1-v1_5', hash: 'SHA-256' },
    false,
    ['sign']
  );
  const signBytes = new TextEncoder().encode(signingInput);
  const signBuffer = new ArrayBuffer(signBytes.byteLength);
  new Uint8Array(signBuffer).set(signBytes);
  const sig = new Uint8Array(
    await crypto.subtle.sign('RSASSA-PKCS1-v1_5', key, signBuffer)
  );
  const assertion = `${signingInput}.${encodeBytesToBase64Url(sig)}`;

  const resp = await fetch('https://oauth2.googleapis.com/token', {
    method: 'POST',
    headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
    body: new URLSearchParams({
      grant_type: 'urn:ietf:params:oauth:grant-type:jwt-bearer',
      assertion,
    }),
  });
  if (!resp.ok) {
    throw new Error(`Failed to obtain Firebase service account token (HTTP ${resp.status})`);
  }
  const data = await resp.json();
  const token = String(data.access_token || '');
  const expiresIn = Number(data.expires_in || 3600);
  googleOAuthCache = {
    token,
    projectId: sa.project_id,
    expiresAt: now + Math.max(60, expiresIn - 300) * 1000,
  };
  return { token, projectId: sa.project_id };
}

export async function rtdbGet<T = unknown>(path: string): Promise<T | null> {
  const oauth = await getGoogleAccessToken();
  if (!oauth) return null;
  const cleanPath = path.replace(/^\/+/, '');
  const resp = await fetch(`${FIREBASE_RTDB_URL}/${cleanPath}.json`, {
    headers: { Authorization: `Bearer ${oauth.token}` },
  });
  if (!resp.ok) return null;
  return await resp.json();
}

export async function rtdbPut(path: string, value: unknown): Promise<boolean> {
  const oauth = await getGoogleAccessToken();
  if (!oauth) return false;
  const cleanPath = path.replace(/^\/+/, '');
  const resp = await fetch(`${FIREBASE_RTDB_URL}/${cleanPath}.json`, {
    method: 'PUT',
    headers: {
      Authorization: `Bearer ${oauth.token}`,
      'Content-Type': 'application/json',
    },
    body: JSON.stringify(value),
  });
  return resp.ok;
}

export async function rtdbPost(path: string, value: unknown): Promise<boolean> {
  const oauth = await getGoogleAccessToken();
  if (!oauth) return false;
  const cleanPath = path.replace(/^\/+/, '');
  const resp = await fetch(`${FIREBASE_RTDB_URL}/${cleanPath}.json`, {
    method: 'POST',
    headers: {
      Authorization: `Bearer ${oauth.token}`,
      'Content-Type': 'application/json',
    },
    body: JSON.stringify(value),
  });
  return resp.ok;
}

export async function rtdbDelete(path: string): Promise<boolean> {
  const oauth = await getGoogleAccessToken();
  if (!oauth) return false;
  const cleanPath = path.replace(/^\/+/, '');
  const resp = await fetch(`${FIREBASE_RTDB_URL}/${cleanPath}.json`, {
    method: 'DELETE',
    headers: { Authorization: `Bearer ${oauth.token}` },
  });
  return resp.ok;
}

export async function requireFirebaseAdmin(
  req: Request,
  supabase: SupabaseClient
): Promise<VerifiedFirebaseUser> {
  const user = await verifyFirebaseIdToken(req);

  // 1. Verified bootstrap admin email
  if (user.emailVerified && user.email && BOOTSTRAP_ADMIN_EMAILS.has(user.email)) {
    return user;
  }

  // 2. Supabase admin_users table check
  const { data: adminByUid } = await supabase
    .from('admin_users')
    .select('uid, active')
    .eq('uid', user.uid)
    .eq('active', true)
    .maybeSingle();
  if (adminByUid) return user;

  if (user.emailVerified && user.email) {
    const { data: adminByEmail } = await supabase
      .from('admin_users')
      .select('uid, active')
      .eq('email', user.email)
      .eq('active', true)
      .maybeSingle();
    if (adminByEmail) return user;
  }

  // 3. Firebase RTDB /admins/{uid} check (when service account is configured)
  const rtdbAdmin = await rtdbGet(`admins/${user.uid}`);
  if (rtdbAdmin !== null && rtdbAdmin !== false) {
    return user;
  }

  throw new HttpAuthError(403, 'Admin authorization required to manage push providers.');
}

export async function resolveOneSignalSecret(
  supabase: SupabaseClient
): Promise<{ key: string; source: 'SUPABASE_SECRET' | 'SERVER_VAULT' | 'NONE' }> {
  const envSecret = Deno.env.get('ONESIGNAL_REST_API_KEY')?.trim() || '';
  if (envSecret.length > 0) {
    return { key: envSecret, source: 'SUPABASE_SECRET' };
  }

  const { data: rpcSecret, error: rpcErr } = await supabase.rpc('get_push_provider_secret', {
    p_provider: 'ONESIGNAL',
  });
  if (!rpcErr) {
    const cleanRpc = String(rpcSecret || '').trim();
    if (cleanRpc.length > 0) {
      return { key: cleanRpc, source: 'SERVER_VAULT' };
    }
  }

  return { key: '', source: 'NONE' };
}

export async function storeOneSignalSecret(
  supabase: SupabaseClient,
  rawSecret: string,
  adminUid: string
): Promise<'SUPABASE_SECRET' | 'SERVER_VAULT'> {
  const clean = rawSecret.trim();
  let source: 'SUPABASE_SECRET' | 'SERVER_VAULT' = 'SERVER_VAULT';

  // If SUPABASE_ACCESS_TOKEN management credential is configured as a server secret,
  // sync the secret directly to Supabase Edge Function Secrets via Management API.
  const mgmtToken = Deno.env.get('SUPABASE_ACCESS_TOKEN')?.trim();
  const projectRef =
    Deno.env.get('SUPABASE_PROJECT_REF')?.trim() ||
    (Deno.env.get('SUPABASE_URL') || '').match(/^https:\/\/([a-z0-9-]+)\.supabase\.co/i)?.[1] ||
    '';

  if (mgmtToken && projectRef) {
    const resp = await fetch(`https://api.supabase.com/v1/projects/${projectRef}/secrets`, {
      method: 'POST',
      headers: {
        Authorization: `Bearer ${mgmtToken}`,
        'Content-Type': 'application/json',
      },
      body: JSON.stringify([{ name: 'ONESIGNAL_REST_API_KEY', value: clean }]),
    });
    if (resp.ok) {
      source = 'SUPABASE_SECRET';
    }
  }

  // Always persist in service_role-only private schema via SECURITY DEFINER RPC
  const { error } = await supabase.rpc('upsert_push_provider_secret', {
    p_provider: 'ONESIGNAL',
    p_secret_value: clean,
    p_admin_uid: adminUid,
  });

  if (error) {
    throw new Error(`Failed to store server-side key: ${error.message}`);
  }

  return source;
}

export async function recordPushDeliveryLog(
  supabase: SupabaseClient,
  entry: {
    provider: 'FIREBASE' | 'ONESIGNAL';
    targetUid: string;
    actorUid: string;
    type: string;
    title: string;
    status: 'SENT' | 'ERROR' | 'SKIPPED';
    deliveredCount: number;
    failedCount: number;
    error?: string;
  }
) {
  const nowIso = new Date().toISOString();
  const nowMs = Date.now();
  const { data } = await supabase
    .from('push_delivery_logs')
    .insert({
      provider: entry.provider,
      target_uid: entry.targetUid,
      actor_uid: entry.actorUid,
      type: entry.type,
      title: entry.title,
      status: entry.status,
      delivered_count: entry.deliveredCount,
      failed_count: entry.failedCount,
      error: (entry.error || '').slice(0, 300),
      created_at: nowIso,
    })
    .select('id, provider, target_uid, type, status, delivered_count, failed_count, error, created_at')
    .maybeSingle();

  await rtdbPost('push_delivery_logs', {
    id: data?.id || `log_${nowMs}`,
    provider: entry.provider,
    targetUid: entry.targetUid,
    type: entry.type,
    title: entry.title,
    status: entry.status,
    deliveredCount: entry.deliveredCount,
    failedCount: entry.failedCount,
    error: (entry.error || '').slice(0, 200),
    createdAt: nowMs,
  }).catch(() => false);

  return data;
}
