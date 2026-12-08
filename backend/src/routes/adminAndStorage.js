import express from 'express';
import { getRtdb, getMessaging } from '../services/firebaseAdmin.js';
import { requireAuth, requireAdmin } from '../middleware/auth.js';
import { getMetricsSnapshot, clearAllCache } from '../services/cacheService.js';

const router = express.Router();

const ALL_BUCKETS = [
  'profile-images', 'cover-images', 'posts-images', 'posts-videos',
  'stories-images', 'stories-videos', 'chat-media', 'reels-videos',
  'group-media', 'page-media', 'gift-assets',
  'advertisement-media', 'identity-verification-docs', 'app-releases',
];

function buildSupabaseHeaders(key, extra = {}) {
  const clean = String(key || '').trim();
  const isJwt = !clean.startsWith('sb_') && clean.split('.').length === 3;
  return {
    apikey: clean,
    ...(isJwt ? { Authorization: `Bearer ${clean}` } : {}),
    ...extra,
  };
}

let inMemoryServiceRoleKey = '';
let inMemoryOneSignalRestApiKey = '';

export async function resolveSupabaseRuntime() {
  const rtdb = getRtdb();
  const snap = await rtdb.ref('supabase_config_public').get();
  const cfg = snap.val() || {};
  const url = String(cfg.projectUrl || process.env.SUPABASE_URL || '')
    .trim()
    .replace(/\/+$/, '');
  const publishableKey = String(
    cfg.publishableKey || process.env.SUPABASE_ANON_KEY || ''
  ).trim();
  const serviceRoleKey = String(
    inMemoryServiceRoleKey || process.env.SUPABASE_SERVICE_ROLE_KEY || ''
  ).trim();
  return {
    url,
    publishableKey,
    serviceRoleKey,
    buckets: Array.isArray(cfg.buckets) && cfg.buckets.length > 0 ? cfg.buckets : ALL_BUCKETS,
    updatedAt: cfg.updatedAt || 0,
    healthStatus: cfg.healthStatus || 'UNKNOWN',
  };
}

async function testSupabaseHealth(url, keyToUse) {
  if (!url || !keyToUse) {
    return { ok: false, status: 400, error: 'Supabase URL or API key is missing', buckets: [] };
  }
  try {
    const resp = await fetch(`${url}/storage/v1/bucket`, {
      method: 'GET',
      headers: buildSupabaseHeaders(keyToUse),
    });
    const text = await resp.text();
    let parsed = [];
    try {
      parsed = JSON.parse(text);
    } catch {
      parsed = [];
    }
    if (!resp.ok) {
      return {
        ok: false,
        status: resp.status,
        error: parsed?.message || parsed?.error || `HTTP ${resp.status}`,
        buckets: [],
      };
    }
    const buckets = Array.isArray(parsed)
      ? parsed.map((b) => ({ id: b.id, name: b.name, public: Boolean(b.public) }))
      : [];
    return { ok: true, status: resp.status, error: '', buckets };
  } catch (err) {
    return { ok: false, status: 502, error: err?.message || 'Connection error', buckets: [] };
  }
}

// Generate Supabase Signed URL for private buckets without exposing service_role key
router.post('/storage/signed-url', requireAuth, async (req, res) => {
  try {
    const { url: supabaseUrl, serviceRoleKey } = await resolveSupabaseRuntime();
    if (!supabaseUrl || !serviceRoleKey) {
      return res.status(503).json({ error: 'Supabase service credentials not configured' });
    }
    const { bucket, objectPath, expiresInSeconds = 3600 } = req.body || {};
    const allowedPrivateBuckets = ['chat-media', 'identity-verification-docs', 'app-releases'];
    if (!allowedPrivateBuckets.includes(bucket) || !objectPath || objectPath.includes('..')) {
      return res.status(400).json({ error: 'Invalid bucket or object path' });
    }

    if (bucket === 'identity-verification-docs') {
      const adminSnap = await getRtdb().ref(`admins/${req.user.uid}`).get();
      const isBootstrap =
        req.user.email?.toLowerCase() === 'slstrmstechnologies@gmail.com' &&
        req.user.email_verified === true;
      const isAdmin = adminSnap.exists() || isBootstrap;
      if (!isAdmin && !objectPath.startsWith(`${req.user.uid}/`)) {
        return res.status(403).json({ error: 'Forbidden: private identity document access denied' });
      }
    }

    const encodedPath = objectPath.split('/').map(encodeURIComponent).join('/');
    const response = await fetch(
      `${supabaseUrl}/storage/v1/object/sign/${bucket}/${encodedPath}`,
      {
        method: 'POST',
        headers: buildSupabaseHeaders(serviceRoleKey, { 'Content-Type': 'application/json' }),
        body: JSON.stringify({ expiresIn: Math.min(Number(expiresInSeconds) || 3600, 86400) }),
      }
    );
    const data = await response.json();
    if (!response.ok) {
      return res.status(response.status).json(data);
    }
    return res.json({ signedUrl: `${supabaseUrl}/storage/v1${data.signedURL}` });
  } catch {
    return res.status(500).json({ error: 'Failed to generate signed URL' });
  }
});

// Generate Supabase Signed Upload URL for Firebase-authenticated Android uploads
router.post('/storage/signed-upload-url', requireAuth, async (req, res) => {
  try {
    const { url: supabaseUrl, serviceRoleKey } = await resolveSupabaseRuntime();
    if (!supabaseUrl || !serviceRoleKey) {
      return res.status(503).json({ error: 'Supabase service credentials not configured' });
    }
    const { bucket, objectPath } = req.body || {};
    const allowedBuckets = [
      'profile-images', 'cover-images', 'posts-images', 'posts-videos',
      'stories-images', 'stories-videos', 'chat-media', 'reels-videos',
      'group-media', 'page-media', 'advertisement-media',
      'identity-verification-docs', 'app-releases',
    ];
    if (!allowedBuckets.includes(bucket) || !objectPath || objectPath.includes('..')) {
      return res.status(400).json({ error: 'Invalid bucket or object path' });
    }

    if (bucket === 'app-releases') {
      const adminSnap = await getRtdb().ref(`admins/${req.user.uid}`).get();
      const isBootstrap =
        req.user.email?.toLowerCase() === 'slstrmstechnologies@gmail.com' &&
        req.user.email_verified === true;
      if (!adminSnap.exists() && !isBootstrap) {
        return res.status(403).json({ error: 'Only admins can upload app releases' });
      }
    } else if (!objectPath.startsWith(`${req.user.uid}/`)) {
      return res.status(400).json({ error: 'Object path must be scoped under caller uid' });
    }

    const encodedPath = objectPath.split('/').map(encodeURIComponent).join('/');
    const response = await fetch(
      `${supabaseUrl}/storage/v1/object/upload/sign/${bucket}/${encodedPath}`,
      {
        method: 'POST',
        headers: buildSupabaseHeaders(serviceRoleKey, { 'Content-Type': 'application/json' }),
        body: JSON.stringify({ upsert: true }),
      }
    );
    const data = await response.json();
    if (!response.ok) {
      return res.status(response.status).json(data);
    }
    const signedPath = data.url || data.signedURL || '';
    const fullSignedUrl = signedPath.startsWith('http')
      ? signedPath
      : `${supabaseUrl}/storage/v1${signedPath.startsWith('/') ? '' : '/'}${signedPath}`;
    return res.json({
      signedUploadUrl: fullSignedUrl,
      token: data.token || '',
      publicUrl:
        bucket === 'identity-verification-docs' || bucket === 'chat-media'
          ? ''
          : `${supabaseUrl}/storage/v1/object/public/${bucket}/${encodedPath}`,
      objectPath,
    });
  } catch {
    return res.status(500).json({ error: 'Failed to create signed upload URL' });
  }
});

// Admin Storage Configuration: read, update remotely, test health & bucket usage
router.get('/admin/storage/config', requireAuth, requireAdmin, async (_req, res) => {
  try {
    const runtime = await resolveSupabaseRuntime();
    const health = await testSupabaseHealth(
      runtime.url,
      runtime.publishableKey || runtime.serviceRoleKey
    );
    return res.json({
      projectUrl: runtime.url,
      publishableKey: runtime.publishableKey,
      hasServiceRoleKey: Boolean(runtime.serviceRoleKey),
      buckets: runtime.buckets,
      detectedBuckets: health.buckets,
      connectionOk: health.ok,
      healthStatus: health.ok ? 'CONNECTED' : 'ERROR',
      error: health.error,
      updatedAt: runtime.updatedAt,
    });
  } catch {
    return res.status(500).json({ error: 'Failed to fetch storage configuration' });
  }
});

router.post('/admin/storage/test', requireAuth, requireAdmin, async (req, res) => {
  try {
    const runtime = await resolveSupabaseRuntime();
    const testUrl = String(req.body?.projectUrl || runtime.url || '')
      .trim()
      .replace(/\/+$/, '');
    const testKey = String(
      req.body?.publishableKey || runtime.publishableKey || runtime.serviceRoleKey || ''
    ).trim();
    const health = await testSupabaseHealth(testUrl, testKey);

    await getRtdb().ref('supabase_config_public').update({
      healthStatus: health.ok ? 'CONNECTED' : 'ERROR',
      lastCheckedAt: Date.now(),
      lastError: health.error || '',
    });

    return res.status(health.ok ? 200 : 502).json(health);
  } catch {
    return res.status(500).json({ ok: false, error: 'Failed to run connection test' });
  }
});

router.post('/admin/storage/config', requireAuth, requireAdmin, async (req, res) => {
  try {
    const { projectUrl, publishableKey, buckets, serviceRoleKey } = req.body || {};
    const cleanUrl = String(projectUrl || '').trim().replace(/\/+$/, '');
    const cleanKey = String(publishableKey || '').trim();
    if (!cleanUrl.startsWith('https://') || !cleanKey) {
      return res.status(400).json({ error: 'Valid HTTPS Supabase URL and publishable key are required' });
    }
    if (serviceRoleKey && String(serviceRoleKey).trim().length > 12) {
      // Kept in-memory server-side ONLY; NEVER written to public RTDB
      inMemoryServiceRoleKey = String(serviceRoleKey).trim();
    }

    const health = await testSupabaseHealth(cleanUrl, cleanKey);
    const payload = {
      projectUrl: cleanUrl,
      publishableKey: cleanKey,
      buckets: Array.isArray(buckets) && buckets.length > 0 ? buckets : ALL_BUCKETS,
      healthStatus: health.ok ? 'CONNECTED' : 'ERROR',
      lastError: health.error || '',
      updatedAt: Date.now(),
      updatedBy: req.user.uid,
    };

    const rtdb = getRtdb();
    await rtdb.ref('supabase_config_public').set(payload);
    await rtdb.ref('admin_audit_logs').push({
      adminUid: req.user.uid,
      action: 'SUPABASE_CONFIG_UPDATE',
      targetPath: 'supabase_config_public',
      details: `Updated Supabase URL to ${cleanUrl} (health=${payload.healthStatus})`,
      createdAt: Date.now(),
    });

    return res.json({
      saved: true,
      ...payload,
      detectedBuckets: health.buckets,
      connectionOk: health.ok,
    });
  } catch {
    return res.status(500).json({ error: 'Failed to save Supabase configuration' });
  }
});

async function resolvePushProviderConfig(rtdb) {
  const snap = await rtdb.ref('push_provider_config').get();
  const cfg = snap.val() || {};
  const activeProvider = cfg.activeProvider === 'ONESIGNAL' ? 'ONESIGNAL' : 'FIREBASE';
  const oneSignalAppId = String(cfg.oneSignalAppId || process.env.ONESIGNAL_APP_ID || '').trim();
  const oneSignalRestKey = String(inMemoryOneSignalRestApiKey || process.env.ONESIGNAL_REST_API_KEY || '').trim();
  return {
    activeProvider,
    oneSignalAppId,
    oneSignalRestKey,
    updatedAt: cfg.updatedAt || 0,
  };
}

async function logPushDelivery(rtdb, entry) {
  try {
    await rtdb.ref('push_delivery_logs').push({
      ...entry,
      createdAt: Date.now(),
    });
  } catch {
    // non-fatal telemetry
  }
}

export async function sendNotificationToUid(rtdb, targetUid, actorUid, payload) {
  const { title, body, deepLink = '', type = 'GENERAL', notificationId } = payload;
  if (!targetUid || !title || !body) return { delivered: 0, failed: 0 };

  const prefsSnap = await rtdb.ref(`notification_preferences/${targetUid}`).get();
  const prefs = prefsSnap.val() || {};
  const prefKey = `disable_${String(type || 'GENERAL').toLowerCase()}`;
  if (prefs[prefKey] === true || prefs.muteAll === true) {
    return { delivered: 0, failed: 0, muted: true };
  }

  const notifRef = notificationId
    ? rtdb.ref(`notifications/${targetUid}/${String(notificationId).replace(/[^A-Za-z0-9_-]/g, '_')}`)
    : rtdb.ref(`notifications/${targetUid}`).push();
  const existingSnap = notificationId ? await notifRef.get() : null;
  if (!existingSnap || !existingSnap.exists()) {
    await notifRef.set({
      notificationId: notifRef.key,
      actorUid: actorUid || 'system',
      type: type || 'GENERAL',
      title: String(title).slice(0, 120),
      body: String(body).slice(0, 300),
      deepLink: String(deepLink || ''),
      read: false,
      createdAt: Date.now(),
    });
  }

  const pushCfg = await resolvePushProviderConfig(rtdb);
  if (pushCfg.activeProvider === 'ONESIGNAL') {
    if (!pushCfg.oneSignalAppId || !pushCfg.oneSignalRestKey) {
      await logPushDelivery(rtdb, {
        provider: 'ONESIGNAL',
        targetUid,
        type,
        status: 'ERROR',
        error: 'OneSignal App ID or REST API key not configured',
      });
      return { delivered: 0, failed: 1, provider: 'ONESIGNAL' };
    }
    try {
      const resp = await fetch('https://api.onesignal.com/notifications', {
        method: 'POST',
        headers: {
          Authorization: `Key ${pushCfg.oneSignalRestKey}`,
          'Content-Type': 'application/json',
        },
        body: JSON.stringify({
          app_id: pushCfg.oneSignalAppId,
          include_aliases: { external_id: [String(targetUid)] },
          target_channel: 'push',
          headings: { en: String(title).slice(0, 120) },
          contents: { en: String(body).slice(0, 300) },
          data: {
            deepLink: String(deepLink || ''),
            type: String(type || 'GENERAL'),
          },
        }),
      });
      const json = await resp.json().catch(() => ({}));
      const ok = resp.ok && !json.errors;
      await logPushDelivery(rtdb, {
        provider: 'ONESIGNAL',
        targetUid,
        type,
        status: ok ? 'SENT' : 'ERROR',
        error: ok ? '' : JSON.stringify(json.errors || resp.status).slice(0, 180),
      });
      return { delivered: ok ? 1 : 0, failed: ok ? 0 : 1, provider: 'ONESIGNAL' };
    } catch (err) {
      await logPushDelivery(rtdb, {
        provider: 'ONESIGNAL',
        targetUid,
        type,
        status: 'ERROR',
        error: String(err?.message || 'OneSignal network error').slice(0, 180),
      });
      return { delivered: 0, failed: 1, provider: 'ONESIGNAL' };
    }
  }

  const tokensSnap = await rtdb.ref(`fcm_tokens/${targetUid}`).get();
  const tokensMap = tokensSnap.val() || {};
  const entries = Object.entries(tokensMap);
  if (entries.length === 0) return { delivered: 0, failed: 0, provider: 'FIREBASE' };

  const tokens = entries.map(([, val]) => val?.token).filter(Boolean);
  if (tokens.length === 0) return { delivered: 0, failed: 0, provider: 'FIREBASE' };

  const channelId =
    type === 'MESSAGE' || type === 'GROUP_CHAT'
      ? 'meet_social_messages'
      : type === 'APP_UPDATE' || type === 'FORCED_UPDATE' || type === 'ADMIN_ANNOUNCEMENT'
        ? 'meet_social_updates'
        : 'meet_social_alerts';

  const result = await getMessaging().sendEachForMulticast({
    tokens,
    notification: { title: String(title), body: String(body) },
    data: {
      deepLink: String(deepLink || ''),
      type: String(type || 'GENERAL'),
      title: String(title),
      body: String(body),
    },
    android: {
      priority: 'high',
      notification: { channelId },
    },
  });

  const cleanupPromises = [];
  result.responses.forEach((resp, idx) => {
    if (!resp.success && resp.error?.code === 'messaging/registration-token-not-registered') {
      const [deviceId] = entries[idx];
      cleanupPromises.push(rtdb.ref(`fcm_tokens/${targetUid}/${deviceId}`).remove());
    }
  });
  await Promise.all(cleanupPromises);
  await logPushDelivery(rtdb, {
    provider: 'FIREBASE',
    targetUid,
    type,
    status: result.successCount > 0 ? 'SENT' : 'ERROR',
    delivered: result.successCount,
    failed: result.failureCount,
  });
  return { delivered: result.successCount, failed: result.failureCount, provider: 'FIREBASE' };
}

// Send FCM Push Notification to all registered user tokens + automatic stale token cleanup
router.post('/notifications/dispatch', requireAuth, async (req, res) => {
  try {
    const { targetUid, title, body, deepLink, type, notificationId } = req.body || {};
    if (!targetUid || !title || !body) {
      return res.status(400).json({ error: 'targetUid, title, and body are required' });
    }
    const result = await sendNotificationToUid(getRtdb(), targetUid, req.user.uid, {
      title,
      body,
      deepLink,
      type,
      notificationId,
    });
    return res.json(result);
  } catch {
    return res.status(500).json({ error: 'Failed to dispatch notification' });
  }
});

// Admin broadcast FCM HTTP v1 notification (announcements, updates, monetization, security)
router.post('/admin/notifications/broadcast', requireAuth, requireAdmin, async (req, res) => {
  try {
    const { title, body, type = 'ADMIN_ANNOUNCEMENT', deepLink = '', targetUids } = req.body || {};
    if (!title || !body) {
      return res.status(400).json({ error: 'title and body are required' });
    }
    const rtdb = getRtdb();
    let uids = Array.isArray(targetUids) && targetUids.length > 0 ? targetUids : null;
    if (!uids) {
      const tokensRoot = await rtdb.ref('fcm_tokens').get();
      uids = Object.keys(tokensRoot.val() || {});
    }
    let delivered = 0;
    let failed = 0;
    for (const uid of uids.slice(0, 500)) {
      const r = await sendNotificationToUid(rtdb, uid, req.user.uid, {
        title,
        body,
        deepLink,
        type,
      });
      delivered += r.delivered || 0;
      failed += r.failed || 0;
    }
    await rtdb.ref('admin_audit_logs').push({
      adminUid: req.user.uid,
      action: 'ADMIN_BROADCAST_FCM',
      targetPath: 'notifications',
      details: `${type}: ${title} (delivered=${delivered}, failed=${failed})`,
      createdAt: Date.now(),
    });
    return res.json({ recipients: uids.length, delivered, failed });
  } catch {
    return res.status(500).json({ error: 'Failed to broadcast notifications' });
  }
});

// Admin Overview Analytics & Moderation
router.get('/admin/overview', requireAuth, requireAdmin, async (_req, res) => {
  try {
    const rtdb = getRtdb();
    const [users, posts, stories, reels, ads, reports, presence] = await Promise.all([
      rtdb.ref('users').get(),
      rtdb.ref('posts').get(),
      rtdb.ref('stories').get(),
      rtdb.ref('reels').get(),
      rtdb.ref('advertisements').get(),
      rtdb.ref('reports').get(),
      rtdb.ref('user_presence').get(),
    ]);

    let onlineUsers = 0;
    presence.forEach((c) => {
      if (c.val()?.online) onlineUsers += 1;
    });

    let totalViews = 0;
    reels.forEach((c) => {
      totalViews += Number(c.val()?.views || 0);
    });

    return res.json({
      totalUsers: users.numChildren(),
      onlineUsers,
      totalPosts: posts.numChildren(),
      totalStories: stories.numChildren(),
      totalReels: reels.numChildren(),
      totalVideoViews: totalViews,
      activeAds: ads.numChildren(),
      openReports: reports.numChildren(),
    });
  } catch {
    return res.status(500).json({ error: 'Failed to fetch admin overview' });
  }
});

router.post('/admin/users/:uid/status', requireAuth, requireAdmin, async (req, res) => {
  try {
    const { uid } = req.params;
    const { status, verified, badgeType } = req.body || {};
    const updates = {};
    if (status && ['ACTIVE', 'SUSPENDED', 'BANNED'].includes(status)) updates.status = status;
    if (typeof verified === 'boolean') updates.verified = verified;
    if (badgeType && ['NONE', 'BLUE', 'GOLD', 'BUSINESS', 'OFFICIAL'].includes(badgeType)) {
      updates.badgeType = badgeType;
      updates.verified = badgeType !== 'NONE';
    }
    await getRtdb().ref(`users/${uid}`).update(updates);
    await getRtdb().ref('admin_audit_logs').push({
      adminUid: req.user.uid,
      action: 'USER_STATUS_UPDATE',
      targetPath: `users/${uid}`,
      details: JSON.stringify(updates),
      createdAt: Date.now(),
    });
    return res.json({ updated: true });
  } catch {
    return res.status(500).json({ error: 'Failed to update user status' });
  }
});

router.get('/admin/metrics', requireAuth, requireAdmin, async (_req, res) => {
  try {
    const snapshot = getMetricsSnapshot();
    await getRtdb().ref('system_metrics/latest').set({
      ...snapshot,
      updatedAt: Date.now(),
    });
    return res.json(snapshot);
  } catch {
    return res.status(500).json({ error: 'Failed to load server metrics' });
  }
});

router.post('/admin/metrics/cache-clear', requireAuth, requireAdmin, async (req, res) => {
  try {
    const result = await clearAllCache();
    await getRtdb().ref('admin_audit_logs').push({
      adminUid: req.user.uid,
      action: 'CACHE_CLEAR',
      targetPath: 'server_cache',
      details: `Cleared ${result.clearedEntries} entries`,
      createdAt: Date.now(),
    });
    return res.json({ ok: true, ...result });
  } catch {
    return res.status(500).json({ error: 'Failed to clear cache' });
  }
});

router.post('/admin/audit', requireAuth, requireAdmin, async (req, res) => {
  try {
    const { action, targetPath, details } = req.body || {};
    if (!action) return res.status(400).json({ error: 'action is required' });
    const ref = getRtdb().ref('admin_audit_logs').push();
    const record = {
      logId: ref.key,
      adminUid: req.user.uid,
      action: String(action),
      targetPath: String(targetPath || ''),
      details: String(details || ''),
      createdAt: Date.now(),
    };
    await ref.set(record);
    return res.json(record);
  } catch {
    return res.status(500).json({ error: 'Failed to record audit log' });
  }
});

// Admin Push Notification Provider Configuration (Firebase FCM vs OneSignal Fallback - single active provider)
router.get('/admin/push/config', requireAuth, requireAdmin, async (_req, res) => {
  try {
    const cfg = await resolvePushProviderConfig(getRtdb());
    return res.json({
      activeProvider: cfg.activeProvider,
      oneSignalAppId: cfg.oneSignalAppId,
      hasOneSignalRestKey: Boolean(cfg.oneSignalRestKey),
      updatedAt: cfg.updatedAt,
    });
  } catch {
    return res.status(500).json({ error: 'Failed to load push provider settings' });
  }
});

router.post('/admin/push/config', requireAuth, requireAdmin, async (req, res) => {
  try {
    const { activeProvider = 'FIREBASE', oneSignalAppId = '', oneSignalRestApiKey = '' } = req.body || {};
    const provider = activeProvider === 'ONESIGNAL' ? 'ONESIGNAL' : 'FIREBASE';
    const cleanAppId = String(oneSignalAppId || '').trim();
    if (oneSignalRestApiKey && String(oneSignalRestApiKey).trim().length > 8) {
      inMemoryOneSignalRestApiKey = String(oneSignalRestApiKey).trim();
    }
    const rtdb = getRtdb();
    const payload = {
      activeProvider: provider,
      oneSignalAppId: cleanAppId,
      updatedAt: Date.now(),
      updatedBy: req.user.uid,
    };
    await rtdb.ref('push_provider_config').set(payload);
    await rtdb.ref('admin_audit_logs').push({
      adminUid: req.user.uid,
      action: 'PUSH_PROVIDER_UPDATE',
      targetPath: 'push_provider_config',
      details: `Active push provider set to ${provider}`,
      createdAt: Date.now(),
    });
    return res.json({ saved: true, ...payload });
  } catch {
    return res.status(500).json({ error: 'Failed to update push provider settings' });
  }
});

router.post('/admin/push/test', requireAuth, requireAdmin, async (req, res) => {
  try {
    const targetUid = String(req.body?.targetUid || req.user.uid).trim();
    const result = await sendNotificationToUid(getRtdb(), targetUid, req.user.uid, {
      title: 'Meet Social Test Push',
      body: `Test push dispatched at ${new Date().toISOString()}`,
      type: 'ADMIN_ANNOUNCEMENT',
      deepLink: 'meetsocial://notifications',
    });
    return res.json(result);
  } catch {
    return res.status(500).json({ error: 'Failed to send test push' });
  }
});

router.get('/admin/reels/view-settings', requireAuth, requireAdmin, async (_req, res) => {
  try {
    const snap = await getRtdb().ref('reel_view_settings').get();
    const cfg = snap.val() || {};
    return res.json({
      minWatchMs: Number(cfg.minWatchMs || 3000),
      cooldownHours: Number(cfg.cooldownHours || 12),
      rateLimitPerMinute: Number(cfg.rateLimitPerMinute || 20),
      updatedAt: cfg.updatedAt || 0,
    });
  } catch {
    return res.status(500).json({ error: 'Failed to load reel view settings' });
  }
});

router.post('/admin/reels/view-settings', requireAuth, requireAdmin, async (req, res) => {
  try {
    const minWatchMs = Math.max(1000, Math.min(30000, Number(req.body?.minWatchMs || 3000)));
    const cooldownHours = Math.max(1, Math.min(168, Number(req.body?.cooldownHours || 12)));
    const rateLimitPerMinute = Math.max(5, Math.min(120, Number(req.body?.rateLimitPerMinute || 20)));
    const payload = { minWatchMs, cooldownHours, rateLimitPerMinute, updatedAt: Date.now() };
    await getRtdb().ref('reel_view_settings').set(payload);
    return res.json({ saved: true, ...payload });
  } catch {
    return res.status(500).json({ error: 'Failed to save reel view settings' });
  }
});

export default router;
