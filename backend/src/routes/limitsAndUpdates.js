import express from 'express';
import crypto from 'node:crypto';
import { getRtdb } from '../services/firebaseAdmin.js';
import { requireAuth, requireAdmin } from '../middleware/auth.js';
import { resolveSupabaseRuntime, sendNotificationToUid } from './adminAndStorage.js';

const router = express.Router();

const DEFAULT_TIER_LIMITS = {
  NORMAL: {
    tier: 'NORMAL',
    unlimited: false,
    limitsEnabled: true,
    dailyPosts: 10,
    dailyTextPosts: 10,
    dailyImagePosts: 8,
    dailyVideoPosts: 4,
    dailyMultiImagePosts: 4,
    dailyScheduledPosts: 2,
    dailyReels: 5,
    weeklyReels: 25,
    monthlyReels: 80,
    maxReelDurationSeconds: 90,
    maxReelUploadMb: 120,
    dailyStories: 12,
    dailyStoryVideos: 6,
    dailyStoryImages: 10,
    maxStoryDurationSeconds: 30,
    maxImagesPerPost: 6,
    maxVideoSizeMb: 100,
    maxMediaUploadSizeMb: 120,
    dailyTotalMediaUploads: 25,
  },
  VERIFIED: {
    tier: 'VERIFIED',
    unlimited: false,
    limitsEnabled: true,
    dailyPosts: 25,
    dailyTextPosts: 25,
    dailyImagePosts: 20,
    dailyVideoPosts: 10,
    dailyMultiImagePosts: 10,
    dailyScheduledPosts: 8,
    dailyReels: 12,
    weeklyReels: 60,
    monthlyReels: 200,
    maxReelDurationSeconds: 180,
    maxReelUploadMb: 200,
    dailyStories: 25,
    dailyStoryVideos: 15,
    dailyStoryImages: 20,
    maxStoryDurationSeconds: 60,
    maxImagesPerPost: 10,
    maxVideoSizeMb: 200,
    maxMediaUploadSizeMb: 220,
    dailyTotalMediaUploads: 60,
  },
  CREATOR: {
    tier: 'CREATOR',
    unlimited: false,
    limitsEnabled: true,
    dailyPosts: 40,
    dailyTextPosts: 40,
    dailyImagePosts: 35,
    dailyVideoPosts: 20,
    dailyMultiImagePosts: 15,
    dailyScheduledPosts: 15,
    dailyReels: 20,
    weeklyReels: 100,
    monthlyReels: 350,
    maxReelDurationSeconds: 300,
    maxReelUploadMb: 250,
    dailyStories: 40,
    dailyStoryVideos: 25,
    dailyStoryImages: 30,
    maxStoryDurationSeconds: 60,
    maxImagesPerPost: 12,
    maxVideoSizeMb: 250,
    maxMediaUploadSizeMb: 250,
    dailyTotalMediaUploads: 100,
  },
  PREMIUM: {
    tier: 'PREMIUM',
    unlimited: false,
    limitsEnabled: true,
    dailyPosts: 50,
    dailyTextPosts: 50,
    dailyImagePosts: 40,
    dailyVideoPosts: 25,
    dailyMultiImagePosts: 20,
    dailyScheduledPosts: 20,
    dailyReels: 25,
    weeklyReels: 140,
    monthlyReels: 450,
    maxReelDurationSeconds: 300,
    maxReelUploadMb: 250,
    dailyStories: 50,
    dailyStoryVideos: 30,
    dailyStoryImages: 40,
    maxStoryDurationSeconds: 60,
    maxImagesPerPost: 15,
    maxVideoSizeMb: 250,
    maxMediaUploadSizeMb: 250,
    dailyTotalMediaUploads: 150,
  },
  BUSINESS: {
    tier: 'BUSINESS',
    unlimited: false,
    limitsEnabled: true,
    dailyPosts: 60,
    dailyTextPosts: 60,
    dailyImagePosts: 50,
    dailyVideoPosts: 30,
    dailyMultiImagePosts: 25,
    dailyScheduledPosts: 30,
    dailyReels: 30,
    weeklyReels: 160,
    monthlyReels: 500,
    maxReelDurationSeconds: 300,
    maxReelUploadMb: 300,
    dailyStories: 60,
    dailyStoryVideos: 35,
    dailyStoryImages: 50,
    maxStoryDurationSeconds: 60,
    maxImagesPerPost: 15,
    maxVideoSizeMb: 300,
    maxMediaUploadSizeMb: 300,
    dailyTotalMediaUploads: 200,
  },
};

function getUtcDateKeys(nowMs) {
  const d = new Date(nowMs);
  const year = d.getUTCFullYear();
  const month = String(d.getUTCMonth() + 1).padStart(2, '0');
  const day = String(d.getUTCDate()).padStart(2, '0');
  const tomorrow = Date.UTC(year, d.getUTCMonth(), d.getUTCDate() + 1, 0, 0, 0, 0);
  return {
    dayKey: `${year}-${month}-${day}`,
    monthKey: `${year}-${month}`,
    resetAtMillis: tomorrow,
  };
}

async function resolveUserTierAndLimits(rtdb, uid) {
  const [userSnap, userLimitSnap, globalLimitsSnap, creatorSnap, subSnap] = await Promise.all([
    rtdb.ref(`users/${uid}`).get(),
    rtdb.ref(`user_limits/${uid}`).get(),
    rtdb.ref('global_limits').get(),
    rtdb.ref(`creator_accounts/${uid}`).get(),
    rtdb.ref(`subscriptions/${uid}`).get(),
  ]);

  const user = userSnap.val() || {};
  const badgeType = String(user.badgeType || (user.verified ? 'BLUE' : 'NONE')).toUpperCase();
  const sub = subSnap.val() || {};
  const creator = creatorSnap.val() || {};

  let tier = 'NORMAL';
  if (badgeType === 'BUSINESS' || user.accountType === 'BUSINESS') tier = 'BUSINESS';
  else if (sub.active === true || badgeType === 'GOLD') tier = 'PREMIUM';
  else if (creator.approved === true || user.isCreator === true) tier = 'CREATOR';
  else if (user.verified === true || badgeType === 'BLUE' || badgeType === 'OFFICIAL') tier = 'VERIFIED';

  const globalMap = globalLimitsSnap.val() || {};
  const tierConfig = { ...DEFAULT_TIER_LIMITS[tier], ...(globalMap[tier] || {}) };
  const userOverride = userLimitSnap.val() || {};
  const effective = { ...tierConfig, ...userOverride, tier: userOverride.tier || tier };
  return effective;
}

// Fetch user's current limits, usage, and reset timestamp
router.get('/limits/status', requireAuth, async (req, res) => {
  try {
    const rtdb = getRtdb();
    const uid = req.user.uid;
    const now = Date.now();
    const { dayKey, resetAtMillis } = getUtcDateKeys(now);
    const [effective, usageSnap] = await Promise.all([
      resolveUserTierAndLimits(rtdb, uid),
      rtdb.ref(`daily_usage/${uid}/${dayKey}`).get(),
    ]);
    const usage = usageSnap.val() || {};
    const usedTotalPosts = Number(usage.totalPosts || 0);
    const maxPosts = Number(effective.dailyPosts || 10);
    return res.json({
      dayKey,
      resetAtMillis,
      limits: effective,
      usage,
      remainingPosts: effective.unlimited || !effective.limitsEnabled ? 9999 : Math.max(0, maxPosts - usedTotalPosts),
    });
  } catch {
    return res.status(500).json({ error: 'Failed to load daily usage limits' });
  }
});

// Atomic backend enforcement before creating Post, Reel, or Story
router.post('/limits/consume', requireAuth, async (req, res) => {
  try {
    const rtdb = getRtdb();
    const uid = req.user.uid;
    const now = Date.now();
    const { dayKey, resetAtMillis } = getUtcDateKeys(now);
    const {
      actionType = 'POST', // POST | REEL | STORY
      postSubType = 'TEXT', // TEXT | IMAGE | VIDEO | MULTI_IMAGE
      isScheduled = false,
      imageCount = 0,
      mediaCount = 0,
      mediaSizeMb = 0,
      durationSeconds = 0,
    } = req.body || {};

    const effective = await resolveUserTierAndLimits(rtdb, uid);
    if (effective.unlimited === true || effective.limitsEnabled === false) {
      return res.json({ allowed: true, unlimited: true, dayKey, resetAtMillis });
    }

    // Validate media constraints first
    if (Number(imageCount) > Number(effective.maxImagesPerPost || 10)) {
      return res.status(429).json({
        allowed: false,
        error: `Maximum ${effective.maxImagesPerPost} images allowed per post.`,
        used: Number(imageCount),
        limit: Number(effective.maxImagesPerPost),
        remaining: 0,
        resetAtMillis,
      });
    }
    if (Number(mediaSizeMb) > Number(effective.maxMediaUploadSizeMb || 250)) {
      return res.status(429).json({
        allowed: false,
        error: `Upload exceeds your ${effective.maxMediaUploadSizeMb} MB limit.`,
        used: Number(mediaSizeMb),
        limit: Number(effective.maxMediaUploadSizeMb),
        remaining: 0,
        resetAtMillis,
      });
    }
    if (actionType === 'REEL' && Number(durationSeconds) > Number(effective.maxReelDurationSeconds || 300)) {
      return res.status(429).json({
        allowed: false,
        error: `Reel exceeds max ${effective.maxReelDurationSeconds}s duration limit.`,
        used: Number(durationSeconds),
        limit: Number(effective.maxReelDurationSeconds),
        remaining: 0,
        resetAtMillis,
      });
    }
    if (actionType === 'STORY' && Number(durationSeconds) > Number(effective.maxStoryDurationSeconds || 60)) {
      return res.status(429).json({
        allowed: false,
        error: `Story exceeds max ${effective.maxStoryDurationSeconds}s duration limit.`,
        used: Number(durationSeconds),
        limit: Number(effective.maxStoryDurationSeconds),
        remaining: 0,
        resetAtMillis,
      });
    }

    let deniedPayload = null;
    const usageRef = rtdb.ref(`daily_usage/${uid}/${dayKey}`);
    const txResult = await usageRef.transaction((current) => {
      const next = { ...(current || {}) };
      const totalMediaUsed = Number(next.mediaUploads || 0);
      if (totalMediaUsed + Number(mediaCount || 0) > Number(effective.dailyTotalMediaUploads || 50)) {
        deniedPayload = {
          used: totalMediaUsed,
          limit: Number(effective.dailyTotalMediaUploads || 50),
          category: 'Daily Media Uploads',
        };
        return undefined; // abort
      }

      if (actionType === 'POST') {
        const postsUsed = Number(next.totalPosts || 0);
        if (postsUsed + 1 > Number(effective.dailyPosts || 10)) {
          deniedPayload = { used: postsUsed, limit: Number(effective.dailyPosts || 10), category: 'Daily Posts' };
          return undefined;
        }
        next.totalPosts = postsUsed + 1;
        if (postSubType === 'TEXT') {
          const u = Number(next.textPosts || 0);
          if (u + 1 > Number(effective.dailyTextPosts || 10)) {
            deniedPayload = { used: u, limit: Number(effective.dailyTextPosts || 10), category: 'Daily Text Posts' };
            return undefined;
          }
          next.textPosts = u + 1;
        } else if (postSubType === 'IMAGE') {
          const u = Number(next.imagePosts || 0);
          if (u + 1 > Number(effective.dailyImagePosts || 10)) {
            deniedPayload = { used: u, limit: Number(effective.dailyImagePosts || 10), category: 'Daily Image Posts' };
            return undefined;
          }
          next.imagePosts = u + 1;
        } else if (postSubType === 'MULTI_IMAGE') {
          const u = Number(next.multiImagePosts || 0);
          if (u + 1 > Number(effective.dailyMultiImagePosts || 5)) {
            deniedPayload = { used: u, limit: Number(effective.dailyMultiImagePosts || 5), category: 'Daily Multi-Image Posts' };
            return undefined;
          }
          next.multiImagePosts = u + 1;
        } else if (postSubType === 'VIDEO') {
          const u = Number(next.videoPosts || 0);
          if (u + 1 > Number(effective.dailyVideoPosts || 5)) {
            deniedPayload = { used: u, limit: Number(effective.dailyVideoPosts || 5), category: 'Daily Video Posts' };
            return undefined;
          }
          next.videoPosts = u + 1;
        }
        if (isScheduled) {
          const su = Number(next.scheduledPosts || 0);
          if (su + 1 > Number(effective.dailyScheduledPosts || 2)) {
            deniedPayload = { used: su, limit: Number(effective.dailyScheduledPosts || 2), category: 'Daily Scheduled Posts' };
            return undefined;
          }
          next.scheduledPosts = su + 1;
        }
      } else if (actionType === 'REEL') {
        const ru = Number(next.reels || 0);
        if (ru + 1 > Number(effective.dailyReels || 5)) {
          deniedPayload = { used: ru, limit: Number(effective.dailyReels || 5), category: 'Daily Reels' };
          return undefined;
        }
        next.reels = ru + 1;
      } else if (actionType === 'STORY') {
        const stu = Number(next.stories || 0);
        if (stu + 1 > Number(effective.dailyStories || 12)) {
          deniedPayload = { used: stu, limit: Number(effective.dailyStories || 12), category: 'Daily Stories' };
          return undefined;
        }
        next.stories = stu + 1;
        if (postSubType === 'VIDEO') {
          const svu = Number(next.storyVideos || 0);
          if (svu + 1 > Number(effective.dailyStoryVideos || 6)) {
            deniedPayload = { used: svu, limit: Number(effective.dailyStoryVideos || 6), category: 'Daily Story Videos' };
            return undefined;
          }
          next.storyVideos = svu + 1;
        } else {
          const siu = Number(next.storyImages || 0);
          if (siu + 1 > Number(effective.dailyStoryImages || 10)) {
            deniedPayload = { used: siu, limit: Number(effective.dailyStoryImages || 10), category: 'Daily Story Images' };
            return undefined;
          }
          next.storyImages = siu + 1;
        }
      }

      next.mediaUploads = totalMediaUsed + Number(mediaCount || 0);
      next.updatedAt = now;
      return next;
    });

    if (!txResult.committed || deniedPayload) {
      const used = deniedPayload?.used || 0;
      const limit = deniedPayload?.limit || 0;
      return res.status(429).json({
        allowed: false,
        error: 'You have reached your daily posting limit.',
        category: deniedPayload?.category || 'Daily Limit',
        used,
        limit,
        remaining: Math.max(0, limit - used),
        resetAtMillis,
      });
    }

    return res.json({
      allowed: true,
      dayKey,
      resetAtMillis,
      usage: txResult.snapshot.val(),
      limits: effective,
    });
  } catch {
    return res.status(500).json({ error: 'Failed to enforce daily limit' });
  }
});

// Admin Limit Builder CRUD
router.get('/admin/limits', requireAuth, requireAdmin, async (_req, res) => {
  try {
    const snap = await getRtdb().ref('global_limits').get();
    return res.json({ tiers: { ...DEFAULT_TIER_LIMITS, ...(snap.val() || {}) } });
  } catch {
    return res.status(500).json({ error: 'Failed to load limits configuration' });
  }
});

router.post('/admin/limits', requireAuth, requireAdmin, async (req, res) => {
  try {
    const { targetUid, tier = 'NORMAL', config } = req.body || {};
    if (!config || typeof config !== 'object') {
      return res.status(400).json({ error: 'config object required' });
    }
    const rtdb = getRtdb();
    const payload = { ...config, updatedAt: Date.now(), updatedBy: req.user.uid };
    if (targetUid) {
      await rtdb.ref(`user_limits/${targetUid}`).set(payload);
    } else {
      await rtdb.ref(`global_limits/${tier}`).set(payload);
    }
    await rtdb.ref('admin_audit_logs').push({
      adminUid: req.user.uid,
      action: 'LIMIT_CONFIG_UPDATE',
      targetPath: targetUid ? `user_limits/${targetUid}` : `global_limits/${tier}`,
      details: JSON.stringify(payload).slice(0, 240),
      createdAt: Date.now(),
    });
    return res.json({ saved: true, targetUid: targetUid || null, tier, config: payload });
  } catch {
    return res.status(500).json({ error: 'Failed to update limits configuration' });
  }
});

// Remote App Update check & Admin APK upload/publish
router.get('/app-update/latest', async (req, res) => {
  try {
    const currentVersionCode = Number(req.query.versionCode || 0);
    const uid = String(req.query.uid || '');
    const snap = await getRtdb().ref('app_update_config').get();
    const cfg = snap.val() || {};
    const now = Date.now();
    const scheduledAt = Number(cfg.scheduledAt || 0);
    const targetUids = Array.isArray(cfg.targetUids) ? cfg.targetUids : [];
    const targetedOk = targetUids.length === 0 || (uid && targetUids.includes(uid));
    const scheduleOk = scheduledAt <= now;
    const available =
      Boolean(cfg.enabled) &&
      Number(cfg.latestVersionCode || 0) > currentVersionCode &&
      targetedOk &&
      scheduleOk;
    const mandatory =
      available &&
      (Boolean(cfg.forceUpdate) || currentVersionCode < Number(cfg.minSupportedVersionCode || 0));

    return res.json({
      updateAvailable: available,
      forceUpdate: mandatory,
      config: cfg,
    });
  } catch {
    return res.status(500).json({ error: 'Failed to check app updates' });
  }
});

router.post('/admin/app-update/publish', requireAuth, requireAdmin, async (req, res) => {
  try {
    const cfg = req.body || {};
    if (!cfg.latestVersionCode || !cfg.latestVersionName || !cfg.downloadUrl) {
      return res.status(400).json({
        error: 'latestVersionCode, latestVersionName, and downloadUrl are required',
      });
    }
    const rtdb = getRtdb();
    const record = {
      enabled: cfg.enabled !== false,
      latestVersionCode: Number(cfg.latestVersionCode),
      latestVersionName: String(cfg.latestVersionName),
      minSupportedVersionCode: Number(cfg.minSupportedVersionCode || 1),
      forceUpdate: Boolean(cfg.forceUpdate),
      title: String(cfg.title || 'Meet Social Media Update Available'),
      description: String(cfg.description || ''),
      changelog: String(cfg.changelog || ''),
      apkSizeLabel: String(cfg.apkSizeLabel || ''),
      sha256Checksum: String(cfg.sha256Checksum || '').trim().toLowerCase(),
      downloadUrl: String(cfg.downloadUrl).trim(),
      scheduledAt: Number(cfg.scheduledAt || 0),
      targetUids: Array.isArray(cfg.targetUids) ? cfg.targetUids : [],
      updatedAt: Date.now(),
      updatedBy: req.user.uid,
    };

    await Promise.all([
      rtdb.ref('app_update_config').set(record),
      rtdb.ref(`app_versions/v_${record.latestVersionCode}`).set(record),
      rtdb.ref('admin_audit_logs').push({
        adminUid: req.user.uid,
        action: 'APP_UPDATE_PUBLISH',
        targetPath: 'app_update_config',
        details: `Published ${record.latestVersionName} (${record.latestVersionCode}) force=${record.forceUpdate}`,
        createdAt: Date.now(),
      }),
    ]);

    if (cfg.notifyUsers === true) {
      const tokensRoot = await rtdb.ref('fcm_tokens').get();
      const uids = record.targetUids.length > 0 ? record.targetUids : Object.keys(tokensRoot.val() || {});
      for (const uid of uids.slice(0, 500)) {
        sendNotificationToUid(rtdb, uid, req.user.uid, {
          type: record.forceUpdate ? 'FORCED_UPDATE' : 'APP_UPDATE',
          title: record.title,
          body: `Version ${record.latestVersionName} is available. ${record.changelog}`.slice(0, 220),
          deepLink: 'meetsocial://update',
        }).catch(() => {});
      }
    }

    return res.json({ published: true, config: record });
  } catch {
    return res.status(500).json({ error: 'Failed to publish app update' });
  }
});

// Direct APK upload helper via base64 JSON for small/medium builds or SHA256 signing-prep
router.post('/admin/app-update/upload-apk', requireAuth, requireAdmin, async (req, res) => {
  try {
    const { url: supabaseUrl, serviceRoleKey } = await resolveSupabaseRuntime();
    if (!supabaseUrl || !serviceRoleKey) {
      return res.status(503).json({ error: 'Supabase service credentials not configured' });
    }
    const { fileName, base64Data } = req.body || {};
    if (!fileName || !String(fileName).endsWith('.apk') || !base64Data) {
      return res.status(400).json({ error: 'Valid .apk fileName and base64Data required' });
    }
    const buffer = Buffer.from(base64Data, 'base64');
    if (buffer.length < 1024) {
      return res.status(400).json({ error: 'Invalid APK binary payload' });
    }
    const sha256Checksum = crypto.createHash('sha256').update(buffer).digest('hex');
    const safeName = `${Date.now()}_${String(fileName).replace(/[^A-Za-z0-9._-]/g, '_')}`;
    const cleanKey = serviceRoleKey;
    const isJwt = !cleanKey.startsWith('sb_') && cleanKey.split('.').length === 3;
    const uploadResp = await fetch(`${supabaseUrl}/storage/v1/object/app-releases/${safeName}`, {
      method: 'POST',
      headers: {
        apikey: cleanKey,
        ...(isJwt ? { Authorization: `Bearer ${cleanKey}` } : {}),
        'Content-Type': 'application/vnd.android.package-archive',
        'x-upsert': 'true',
      },
      body: buffer,
    });
    if (!uploadResp.ok) {
      const errText = await uploadResp.text();
      return res.status(uploadResp.status).json({ error: errText || 'Supabase APK upload failed' });
    }
    return res.json({
      downloadUrl: `${supabaseUrl}/storage/v1/object/public/app-releases/${safeName}`,
      sha256Checksum,
      sizeBytes: buffer.length,
    });
  } catch {
    return res.status(500).json({ error: 'Failed to upload APK release' });
  }
});

export default router;
