import express from 'express';
import { getRtdb } from '../services/firebaseAdmin.js';
import { requireAuth } from '../middleware/auth.js';
import {
  getCachedValue,
  setCachedValue,
  recordFeedMetric,
  recordDbLatency,
} from '../services/cacheService.js';

const router = express.Router();

function computePostRankScore(post, context, now, config) {
  const ageHours = Math.max(0.1, (now - Number(post.createdAt || now)) / (1000 * 60 * 60));
  const freshnessWeight = Number(config.freshnessWeight || 2.2);
  const recencyScore = Math.max(0, 120 - ageHours * freshnessWeight);
  const engagementScore =
    Number(post.commentsCount || 0) * 3 +
    Number(post.sharesCount || 0) * 4 +
    Number(post.watchSecondsAvg || 0) * 0.4 +
    (post.reactions ? Object.keys(post.reactions).length * 2 : 0);

  let affinityBoost = 0;
  if (post.authorId === context.uid) affinityBoost += 40;
  if (context.friendIds.has(post.authorId)) affinityBoost += 52;
  if (context.followingIds.has(post.authorId)) affinityBoost += 36;
  if (context.closeFriendIds.has(post.authorId)) affinityBoost += 46;
  if (context.favoriteIds.has(post.authorId)) affinityBoost += 42;
  if (post.pageId && context.followedPageIds.has(post.pageId)) affinityBoost += 38;
  if (post.groupId && context.joinedGroupIds.has(post.groupId)) affinityBoost += 36;
  if (context.seenPostIds.has(post.postId)) affinityBoost -= 300; // strongly demote already seen

  const qualityBoost = (post.mediaUrl || (post.mediaUrls && post.mediaUrls.length > 0)) ? 12 : 0;
  return recencyScore + Math.min(engagementScore, 140) + affinityBoost + qualityBoost;
}

function isPostVisibleToUser(post, context, now) {
  if (!post || !post.postId) return false;
  if (post.scheduledAt && Number(post.scheduledAt) > now && post.authorId !== context.uid) {
    return false;
  }
  if (context.hiddenPostIds.has(post.postId)) return false;
  if (context.blockedUserIds.has(post.authorId)) return false;
  const snoozeUntil = context.snoozedUntilMap[post.authorId];
  if (snoozeUntil && Number(snoozeUntil) > now) return false;

  const privacy = String(post.privacy || 'PUBLIC').toUpperCase();
  if (post.authorId === context.uid) return true;
  if (privacy === 'PRIVATE' || privacy === 'ONLY_ME') return false;
  if (privacy === 'FRIENDS') return context.friendIds.has(post.authorId);
  if (privacy === 'FRIENDS_EXCEPT') {
    const excluded = new Set(post.excludedAudienceUids || []);
    return context.friendIds.has(post.authorId) && !excluded.has(context.uid);
  }
  if (privacy === 'SPECIFIC_FRIENDS' || privacy === 'CUSTOM') {
    const allowed = new Set(post.allowedAudienceUids || []);
    return allowed.has(context.uid);
  }
  return true;
}

function applyCreatorAndTypeDiversity(sortedPosts) {
  const pool = [...sortedPosts];
  const ordered = [];
  while (pool.length > 0) {
    const lastAuthor = ordered.length > 0 ? ordered[ordered.length - 1].authorId : null;
    const lastType = ordered.length > 0 ? ordered[ordered.length - 1].type : null;
    let pickIdx = pool.findIndex(
      (p) => p.authorId !== lastAuthor && p.type !== lastType
    );
    if (pickIdx < 0) {
      pickIdx = pool.findIndex((p) => p.authorId !== lastAuthor);
    }
    if (pickIdx < 0) pickIdx = 0;
    ordered.push(pool.splice(pickIdx, 1)[0]);
  }
  return ordered;
}

// Ranked, deduplicated, cursor-paginated Home Feed with Sponsored & Admin Notices injection
router.get('/feed', requireAuth, async (req, res) => {
  const startMs = Date.now();
  try {
    const uid = req.user.uid;
    const cursor = req.query.cursor ? Number(req.query.cursor) : null;
    const limit = Math.min(Math.max(Number(req.query.limit) || 20, 5), 50);
    const excludeSeen = req.query.excludeSeen !== 'false';
    const cacheKey = `feed_v2:${uid}:${cursor || 0}:${limit}:${excludeSeen ? '1' : '0'}`;

    const cached = await getCachedValue(cacheKey);
    if (cached) {
      const elapsed = Date.now() - startMs;
      recordFeedMetric(elapsed);
      return res.json({
        items: cached.items,
        sponsoredPosts: cached.sponsoredPosts || [],
        adminNotices: cached.adminNotices || [],
        nextCursor: cached.nextCursor,
        cacheHit: true,
        queryTimeMs: elapsed,
      });
    }

    const rtdb = getRtdb();
    const dbStart = Date.now();
    const [
      postsSnap,
      friendsSnap,
      followingSnap,
      prefsSnap,
      pageFollowSnap,
      seenSnap,
      feedConfigSnap,
      sponsoredSnap,
      noticesSnap,
    ] = await Promise.all([
      rtdb.ref('posts').orderByChild('createdAt').limitToLast(250).get(),
      rtdb.ref(`friends/${uid}`).get(),
      rtdb.ref(`following/${uid}`).get(),
      rtdb.ref(`feed_preferences/${uid}`).get(),
      rtdb.ref('page_followers').get(),
      rtdb.ref(`feed_seen/${uid}`).get(),
      rtdb.ref('feed_config').get(),
      rtdb.ref('sponsored_posts').get(),
      rtdb.ref('admin_notices').get(),
    ]);
    recordDbLatency(Date.now() - dbStart);

    const prefs = prefsSnap.val() || {};
    const feedConfig = feedConfigSnap.val() || {};
    const friendIds = new Set(Object.keys(friendsSnap.val() || {}));
    const followingIds = new Set(Object.keys(followingSnap.val() || {}));
    const hiddenPostIds = new Set(Object.keys(prefs.hiddenPostIds || {}));
    const blockedUserIds = new Set(Object.keys(prefs.blockedUserIds || {}));
    const closeFriendIds = new Set(Object.keys(prefs.closeFriendIds || {}));
    const favoriteIds = new Set(Object.keys(prefs.favoriteUserIds || {}));
    const snoozedUntilMap = prefs.snoozedUsers || {};
    const seenPostIds = new Set(Object.keys(seenSnap.val() || {}));

    const followedPageIds = new Set();
    pageFollowSnap.forEach((pageNode) => {
      if (pageNode.child(uid).exists()) {
        followedPageIds.add(pageNode.key);
      }
    });

    const now = Date.now();
    const context = {
      uid,
      friendIds,
      followingIds,
      hiddenPostIds,
      blockedUserIds,
      closeFriendIds,
      favoriteIds,
      followedPageIds,
      joinedGroupIds: new Set(),
      snoozedUntilMap,
      seenPostIds,
    };

    const visiblePosts = [];
    const seenFallback = [];
    postsSnap.forEach((child) => {
      const post = child.val();
      if (!post) return;
      if (cursor && Number(post.createdAt || 0) >= cursor) return;
      if (isPostVisibleToUser(post, context, now)) {
        const ranked = {
          ...post,
          _rankScore: computePostRankScore(post, context, now, feedConfig),
        };
        if (excludeSeen && seenPostIds.has(post.postId)) {
          seenFallback.push(ranked);
        } else {
          visiblePosts.push(ranked);
        }
      }
    });

    const sortFn = (a, b) => {
      if (b._rankScore !== a._rankScore) return b._rankScore - a._rankScore;
      return Number(b.createdAt || 0) - Number(a.createdAt || 0);
    };
    visiblePosts.sort(sortFn);
    const pool = visiblePosts.length >= 4 ? visiblePosts : [...visiblePosts, ...seenFallback.sort(sortFn)];
    const diversified = applyCreatorAndTypeDiversity(pool);
    const pageItems = diversified.slice(0, limit).map(({ _rankScore, ...clean }) => clean);
    const nextCursor =
      diversified.length > limit && pageItems.length > 0
        ? Math.min(...pageItems.map((p) => Number(p.createdAt || 0)))
        : null;

    // Active Sponsored Posts (capped by frequency)
    const maxSponsoredPerFetch = Math.max(1, Number(feedConfig.maxSponsoredPerFetch || 2));
    const sponsoredPosts = [];
    sponsoredSnap.forEach((child) => {
      const sp = child.val();
      if (!sp || !sp.active) return;
      if (sp.startsAt && Number(sp.startsAt) > now) return;
      if (sp.endsAt && Number(sp.endsAt) < now) return;
      sponsoredPosts.push(sp);
    });
    sponsoredPosts.sort((a, b) => Number(b.priority || 0) - Number(a.priority || 0));

    // Active Admin Notices
    const adminNotices = [];
    noticesSnap.forEach((child) => {
      const notice = child.val();
      if (!notice || !notice.enabled) return;
      if (notice.startsAt && Number(notice.startsAt) > now) return;
      if (notice.endsAt && Number(notice.endsAt) < now) return;
      adminNotices.push(notice);
    });
    adminNotices.sort((a, b) => {
      if (Boolean(b.pinned) !== Boolean(a.pinned)) return b.pinned ? 1 : -1;
      return Number(b.priority || 0) - Number(a.priority || 0);
    });

    const payload = {
      items: pageItems,
      sponsoredPosts: sponsoredPosts.slice(0, maxSponsoredPerFetch),
      adminNotices: adminNotices.slice(0, 3),
      nextCursor,
    };

    await setCachedValue(cacheKey, payload, 20_000);

    rtdb
      .ref(`feed_cache/${uid}`)
      .set({ updatedAt: now, cachedCount: pageItems.length, nextCursor })
      .catch(() => {});

    const elapsed = Date.now() - startMs;
    recordFeedMetric(elapsed);
    return res.json({
      ...payload,
      cacheHit: false,
      queryTimeMs: elapsed,
    });
  } catch {
    return res.status(500).json({ error: 'Failed to build ranked feed' });
  }
});

// Mark posts as seen for deduplication across reloads
router.post('/feed/seen', requireAuth, async (req, res) => {
  try {
    const { postIds = [] } = req.body || {};
    if (!Array.isArray(postIds) || postIds.length === 0) {
      return res.json({ updated: 0 });
    }
    const now = Date.now();
    const updates = {};
    postIds.slice(0, 50).forEach((id) => {
      if (typeof id === 'string' && id.trim()) {
        updates[id.trim()] = now;
      }
    });
    await getRtdb().ref(`feed_seen/${req.user.uid}`).update(updates);
    return res.json({ updated: Object.keys(updates).length });
  } catch {
    return res.status(500).json({ error: 'Failed to mark seen posts' });
  }
});

// Track sponsored / notice / post impressions
router.post('/feed/impression', requireAuth, async (req, res) => {
  try {
    const { itemId, itemType = 'POST' } = req.body || {};
    if (!itemId) return res.status(400).json({ error: 'itemId is required' });
    const rtdb = getRtdb();
    const now = Date.now();
    await rtdb.ref(`feed_impressions/${req.user.uid}/${itemId}`).set({
      itemId,
      itemType,
      timestamp: now,
    });
    if (itemType === 'SPONSORED') {
      await rtdb.ref(`sponsored_posts/${itemId}/impressions`).transaction((v) => Number(v || 0) + 1);
    } else if (itemType === 'NOTICE') {
      await rtdb.ref(`admin_notices/${itemId}/impressions`).transaction((v) => Number(v || 0) + 1);
    }
    return res.json({ recorded: true });
  } catch {
    return res.status(500).json({ error: 'Failed to record impression' });
  }
});

router.post('/metrics/client', requireAuth, async (req, res) => {
  try {
    const { feedLoadTimeMs, screen } = req.body || {};
    if (typeof feedLoadTimeMs === 'number' && feedLoadTimeMs >= 0) {
      recordFeedMetric(feedLoadTimeMs);
    }
    await getRtdb()
      .ref('feed_metrics')
      .push({
        uid: req.user.uid,
        clientLoadTimeMs: Number(feedLoadTimeMs || 0),
        screen: String(screen || 'home').slice(0, 40),
        createdAt: Date.now(),
      });
    return res.json({ recorded: true });
  } catch {
    return res.status(500).json({ error: 'Failed to record client metric' });
  }
});

export default router;
