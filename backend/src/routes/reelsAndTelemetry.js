import express from 'express';
import { getRtdb } from '../services/firebaseAdmin.js';
import { requireAuth } from '../middleware/auth.js';

const router = express.Router();

const viewRateBucket = new Map();

function checkReelRateLimit(uid, maxPerMinute) {
  const now = Date.now();
  const windowStart = now - 60_000;
  const timestamps = (viewRateBucket.get(uid) || []).filter((ts) => ts >= windowStart);
  if (timestamps.length >= maxPerMinute) {
    return false;
  }
  timestamps.push(now);
  viewRateBucket.set(uid, timestamps);
  return true;
}

// Anti-spam validated Reel view tracking (min watch time + per-user cooldown + rate limit)
router.post('/reels/:reelId/view', requireAuth, async (req, res) => {
  try {
    const reelId = String(req.params.reelId || '').trim();
    const uid = req.user.uid;
    const watchedMs = Number(req.body?.watchedMs || 0);
    if (!reelId) {
      return res.status(400).json({ counted: false, reason: 'Missing reelId', views: 0 });
    }

    const rtdb = getRtdb();
    const [settingsSnap, reelSnap] = await Promise.all([
      rtdb.ref('reel_view_settings').get(),
      rtdb.ref(`reels/${reelId}`).get(),
    ]);

    if (!reelSnap.exists()) {
      return res.status(404).json({ counted: false, reason: 'Reel not found', views: 0 });
    }

    const reelData = reelSnap.val() || {};
    const currentViews = Number(reelData.views || 0);
    const cfg = settingsSnap.val() || {};
    const minWatchMs = Math.max(1000, Number(cfg.minWatchMs || 3000));
    const cooldownHours = Math.max(1, Number(cfg.cooldownHours || 12));
    const rateLimitPerMinute = Math.max(5, Number(cfg.rateLimitPerMinute || 20));

    if (watchedMs < minWatchMs) {
      return res.json({
        counted: false,
        reason: `Minimum watch duration (${minWatchMs}ms) not reached`,
        views: currentViews,
      });
    }

    if (!checkReelRateLimit(uid, rateLimitPerMinute)) {
      return res.status(429).json({
        counted: false,
        reason: 'Rate limit exceeded for view tracking',
        views: currentViews,
      });
    }

    const viewerRef = rtdb.ref(`reel_views_log/${reelId}/${uid}`);
    const lastViewSnap = await viewerRef.get();
    const now = Date.now();
    const cooldownMs = cooldownHours * 3600 * 1000;
    const lastViewedAt = Number(lastViewSnap.val()?.lastViewedAt || 0);
    if (lastViewedAt > 0 && now - lastViewedAt < cooldownMs) {
      return res.json({
        counted: false,
        reason: 'Cooldown active for this viewer',
        views: currentViews,
      });
    }

    const tx = await rtdb.ref(`reels/${reelId}/views`).transaction((cur) => Number(cur || 0) + 1);
    const updatedViews = Number(tx.snapshot?.val() || currentViews + 1);

    await viewerRef.set({
      uid,
      lastViewedAt: now,
      watchedMs,
      viewCount: Number(lastViewSnap.val()?.viewCount || 0) + 1,
    });

    if (reelData.authorId) {
      await rtdb.ref(`creator_accounts/${reelData.authorId}/eligibleReelViews`).transaction((cur) => Number(cur || 0) + 1);
    }

    return res.json({
      counted: true,
      reason: 'VALIDATED',
      views: updatedViews,
    });
  } catch (err) {
    return res.status(500).json({
      counted: false,
      reason: err?.message || 'Failed to record reel view',
      views: 0,
    });
  }
});

// Client performance telemetry ingestion (startup latency, feed load, upload timings)
router.post('/telemetry/client-event', requireAuth, async (req, res) => {
  try {
    const uid = req.user.uid;
    const {
      category = 'GENERAL',
      name = 'event',
      durationMs = 0,
      success = true,
      detail = '',
      appVersion = '',
    } = req.body || {};

    const rtdb = getRtdb();
    const ref = rtdb.ref('performance_metrics').push();
    const payload = {
      eventId: ref.key,
      uid,
      category: String(category).slice(0, 40),
      name: String(name).slice(0, 64),
      durationMs: Math.max(0, Number(durationMs || 0)),
      success: Boolean(success),
      detail: String(detail || '').slice(0, 240),
      appVersion: String(appVersion || '').slice(0, 32),
      createdAt: Date.now(),
    };
    await ref.set(payload);
    return res.json({ recorded: true, eventId: ref.key });
  } catch {
    return res.status(500).json({ error: 'Failed to record telemetry event' });
  }
});

// Sanitized client crash/non-fatal report ingestion
router.post('/telemetry/crash', requireAuth, async (req, res) => {
  try {
    const uid = req.user.uid;
    const {
      screen = 'Unknown',
      exceptionType = 'Throwable',
      message = '',
      stackTrace = '',
      appVersion = '',
      deviceModel = '',
    } = req.body || {};

    const rtdb = getRtdb();
    const ref = rtdb.ref('crash_reports').push();
    const payload = {
      crashId: ref.key,
      uid,
      screen: String(screen).slice(0, 80),
      exceptionType: String(exceptionType).slice(0, 80),
      message: String(message).slice(0, 400),
      stackTrace: String(stackTrace).slice(0, 2500),
      appVersion: String(appVersion).slice(0, 32),
      deviceModel: String(deviceModel).slice(0, 80),
      createdAt: Date.now(),
    };
    await ref.set(payload);
    return res.json({ recorded: true, crashId: ref.key });
  } catch {
    return res.status(500).json({ error: 'Failed to store crash report' });
  }
});

export default router;
