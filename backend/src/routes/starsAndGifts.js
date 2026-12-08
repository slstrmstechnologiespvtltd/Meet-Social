import express from 'express';
import { getRtdb } from '../services/firebaseAdmin.js';
import { requireAdmin, requireAuth } from '../middleware/auth.js';

const router = express.Router();

// Reel persistent like toggle with 1-like-per-user guarantee
router.post('/reels/:reelId/like', requireAuth, async (req, res) => {
  try {
    const reelId = String(req.params.reelId || '').trim();
    const uid = req.user.uid;
    if (!reelId || /[.#$[\]/]/.test(reelId)) {
      return res.status(400).json({ error: 'Valid reelId required' });
    }
    const rtdb = getRtdb();
    const likeRef = rtdb.ref(`reel_likes/${reelId}/${uid}`);
    const existingSnap = await likeRef.get();
    const shouldLike = req.body?.liked !== undefined ? Boolean(req.body.liked) : !existingSnap.exists();
    if (shouldLike) {
      await likeRef.set(Date.now());
    } else {
      await likeRef.remove();
    }
    const allLikesSnap = await rtdb.ref(`reel_likes/${reelId}`).get();
    const count = allLikesSnap.exists() ? Object.keys(allLikesSnap.val() || {}).length : 0;
    await rtdb.ref(`reels/${reelId}/likesCount`).set(count);
    return res.json({ ok: true, reelId, liked: shouldLike, likesCount: count });
  } catch (err) {
    return res.status(500).json({ error: 'Failed to toggle reel like' });
  }
});

// Symmetric friend count synchronization after accept / unfriend
router.post('/friends/sync-counts', requireAuth, async (req, res) => {
  try {
    const uid = req.user.uid;
    const peerUid = String(req.body?.peerUid || '').trim();
    if (!peerUid || /[.#$[\]/]/.test(peerUid)) {
      return res.status(400).json({ error: 'Valid peerUid required' });
    }
    const rtdb = getRtdb();
    const [myFriendsSnap, peerFriendsSnap] = await Promise.all([
      rtdb.ref(`friends/${uid}`).get(),
      rtdb.ref(`friends/${peerUid}`).get(),
    ]);
    const myCount = myFriendsSnap.exists() ? Object.keys(myFriendsSnap.val() || {}).length : 0;
    const peerCount = peerFriendsSnap.exists() ? Object.keys(peerFriendsSnap.val() || {}).length : 0;
    await Promise.all([
      rtdb.ref(`users/${uid}/friendsCount`).set(myCount),
      rtdb.ref(`users/${peerUid}/friendsCount`).set(peerCount),
    ]);
    return res.json({ ok: true, myFriendsCount: myCount, peerFriendsCount: peerCount });
  } catch (err) {
    return res.status(500).json({ error: 'Failed to sync friend counts' });
  }
});

// Admin Share URL config endpoint
router.post('/admin/share-config', requireAuth, requireAdmin, async (req, res) => {
  try {
    const rawDomain = String(req.body?.baseDomain || 'https://meetsocial.app').trim().replace(/\/+$/, '');
    const withScheme = /^https?:\/\//i.test(rawDomain) ? rawDomain : `https://${rawDomain}`;
    const parsed = new URL(withScheme);
    if (parsed.protocol !== 'https:' || !parsed.hostname.includes('.')) {
      return res.status(400).json({ error: 'Valid HTTPS share domain is required' });
    }
    const normalized = `https://${parsed.hostname.toLowerCase()}${parsed.port ? `:${parsed.port}` : ''}`;
    const sharingEnabled = req.body?.sharingEnabled !== false;
    await getRtdb().ref('share_config').set({
      baseDomain: normalized,
      sharingEnabled,
      updatedByUid: req.user.uid,
      updatedAt: Date.now(),
    });
    return res.json({ ok: true, baseDomain: normalized, sharingEnabled });
  } catch (err) {
    return res.status(400).json({ error: 'Invalid share base domain URL' });
  }
});

export default router;
