const { onValueCreated, onValueUpdated } = require('firebase-functions/v2/database');
const { onSchedule } = require('firebase-functions/v2/scheduler');
const admin = require('firebase-admin');

admin.initializeApp();

const INVALID_FCM_ERROR_CODES = new Set([
  'messaging/registration-token-not-registered',
  'messaging/invalid-registration-token',
  'messaging/mismatched-credential',
]);

function resolveChannelId(type) {
  const normalized = String(type || 'GENERAL').trim().toUpperCase();
  if (normalized === 'MESSAGE' || normalized === 'GROUP_CHAT') return 'meet_social_messages';
  if (
    normalized === 'APP_UPDATE' ||
    normalized === 'FORCED_UPDATE' ||
    normalized === 'ADMIN_ANNOUNCEMENT' ||
    normalized === 'SECURITY_ALERT' ||
    normalized === 'SYSTEM'
  ) {
    return 'meet_social_updates';
  }
  return 'meet_social_alerts';
}

function shouldSendForPreferences(prefs, type) {
  if (!prefs || typeof prefs !== 'object') return true;
  const normalized = String(type || 'GENERAL').trim().toUpperCase();
  if (normalized === 'FORCED_UPDATE' || normalized === 'SECURITY_ALERT') return true;
  if (prefs.muteAll === true) return false;
  switch (normalized) {
    case 'FRIEND_REQUEST':
    case 'FRIEND_ACCEPTED':
    case 'FOLLOW':
      return prefs.disable_friend_request !== true;
    case 'LIKE':
    case 'REACTION':
      return prefs.disable_like !== true;
    case 'COMMENT':
    case 'REPLY':
    case 'MENTION':
    case 'TAG':
      return prefs.disable_comment !== true;
    case 'MESSAGE':
    case 'GROUP_CHAT':
      return prefs.disable_message !== true;
    case 'GROUP':
    case 'GROUP_JOIN':
    case 'GROUP_POST':
      return prefs.disable_group_invite !== true;
    case 'PAGE':
    case 'PAGE_FOLLOW':
    case 'PAGE_REVIEW':
      return prefs.disable_page_update !== true;
    case 'EVENT':
    case 'EVENT_REMINDER':
      return prefs.disable_event_reminder !== true;
    case 'VERIFICATION_UPDATE':
      return prefs.disable_verification_status !== true;
    case 'PAYMENT_UPDATE':
    case 'MONETIZATION_ELIGIBLE':
      return prefs.disable_monetization_eligible !== true;
    case 'ADMIN_ANNOUNCEMENT':
    case 'SYSTEM':
      return prefs.disable_admin_announcement !== true;
    case 'APP_UPDATE':
      return prefs.disable_app_update !== true;
    default:
      return true;
  }
}

async function recordPushLog(db, entry) {
  try {
    const logRef = db.ref('push_delivery_logs').push();
    await logRef.set({
      id: logRef.key,
      provider: entry.provider || 'FIREBASE',
      targetUid: entry.targetUid || '',
      type: entry.type || 'GENERAL',
      title: entry.title || '',
      status: entry.status || 'SENT',
      deliveredCount: Number(entry.deliveredCount || 0),
      failedCount: Number(entry.failedCount || 0),
      error: String(entry.error || '').slice(0, 300),
      createdAt: Date.now(),
    });
  } catch {
    // Non-blocking audit log write
  }
}

async function dispatchFcmToUser(
  targetUid,
  title,
  body,
  type,
  deepLink,
  deterministicId = null,
  actorUid = '',
  extraData = {}
) {
  if (!targetUid) return;
  const db = admin.database();
  const notifRef = deterministicId
    ? db.ref(`notifications/${targetUid}/${deterministicId}`)
    : db.ref(`notifications/${targetUid}`).push();

  const existing = deterministicId ? await notifRef.get() : null;
  if (!existing || !existing.exists()) {
    await notifRef.set({
      notificationId: notifRef.key,
      actorUid,
      type,
      title,
      body,
      deepLink,
      read: false,
      createdAt: Date.now(),
    });
  }

  const prefsSnap = await db.ref(`notification_preferences/${targetUid}`).get().catch(() => null);
  const userPrefs = prefsSnap && prefsSnap.exists() ? prefsSnap.val() : null;
  if (!shouldSendForPreferences(userPrefs, type)) {
    return;
  }

  const providerSnap = await db.ref('push_provider_config').get().catch(() => null);
  const providerCfg = providerSnap && providerSnap.exists() ? providerSnap.val() : {};
  const activeProvider = providerCfg?.activeProvider === 'ONESIGNAL' ? 'ONESIGNAL' : 'FIREBASE';

  const dataPayload = {
    notificationId: String(notifRef.key || ''),
    type: String(type || 'GENERAL'),
    deepLink: String(deepLink || ''),
    actorUid: String(actorUid || ''),
    targetId: String(extraData.targetId || ''),
    chatId: String(extraData.chatId || ''),
    title: String(title || ''),
    body: String(body || ''),
  };

  if (activeProvider === 'ONESIGNAL' && providerCfg?.oneSignalAppId && process.env.ONESIGNAL_REST_API_KEY) {
    try {
      const osResp = await fetch('https://api.onesignal.com/notifications', {
        method: 'POST',
        headers: {
          Authorization: `Key ${process.env.ONESIGNAL_REST_API_KEY}`,
          'Content-Type': 'application/json',
        },
        body: JSON.stringify({
          app_id: providerCfg.oneSignalAppId,
          include_aliases: { external_id: [targetUid] },
          target_channel: 'push',
          headings: { en: title },
          contents: { en: body },
          data: dataPayload,
        }),
      });
      const osJson = await osResp.json().catch(() => ({}));
      const ok = osResp.ok && !osJson?.errors && Boolean(osJson?.id);
      await recordPushLog(db, {
        provider: 'ONESIGNAL',
        targetUid,
        type,
        title,
        status: ok ? 'SENT' : 'ERROR',
        deliveredCount: ok ? 1 : 0,
        failedCount: ok ? 0 : 1,
        error: ok ? '' : JSON.stringify(osJson?.errors || `HTTP ${osResp.status}`),
      });
      return;
    } catch (err) {
      await recordPushLog(db, {
        provider: 'ONESIGNAL',
        targetUid,
        type,
        title,
        status: 'ERROR',
        deliveredCount: 0,
        failedCount: 1,
        error: err instanceof Error ? err.message : String(err),
      });
      return;
    }
  }

  const tokensSnap = await db.ref(`fcm_tokens/${targetUid}`).get();
  if (!tokensSnap.exists()) return;
  const entries = Object.entries(tokensSnap.val() || {});
  const validEntries = entries.filter(([, v]) => Boolean(v && v.token));
  const tokens = validEntries.map(([, v]) => v.token);
  if (!tokens.length) return;

  const channelId = resolveChannelId(type);
  const response = await admin.messaging().sendEachForMulticast({
    tokens,
    notification: { title, body },
    data: dataPayload,
    android: {
      priority: 'high',
      notification: { channelId },
    },
  });

  let deliveredCount = 0;
  let failedCount = 0;
  let firstError = '';
  const cleanup = [];
  response.responses.forEach((res, idx) => {
    if (res.success) {
      deliveredCount += 1;
    } else {
      failedCount += 1;
      if (!firstError && res.error?.message) {
        firstError = res.error.message;
      }
      if (INVALID_FCM_ERROR_CODES.has(res.error?.code)) {
        cleanup.push(db.ref(`fcm_tokens/${targetUid}/${validEntries[idx][0]}`).remove());
      }
    }
  });
  await Promise.all(cleanup);
  await recordPushLog(db, {
    provider: 'FIREBASE',
    targetUid,
    type,
    title,
    status: deliveredCount > 0 ? 'SENT' : 'ERROR',
    deliveredCount,
    failedCount,
    error: deliveredCount > 0 ? '' : firstError,
  });
}

// 1. Friend Request Trigger
exports.onFriendRequestCreated = onValueCreated('/friend_requests/{targetUid}/{requestId}', async (event) => {
  const data = event.data.val();
  if (!data) return;
  const fromUid = data.fromUid || event.params.requestId;
  if (!fromUid || fromUid === event.params.targetUid) return;
  await dispatchFcmToUser(
    event.params.targetUid,
    'New Friend Request',
    `${data.fromName || 'Someone'} sent you a friend request on Meet Social.`,
    'FRIEND_REQUEST',
    'https://meetsocial.app/friends',
    `fr_${fromUid}_${event.params.targetUid}`,
    fromUid
  );
});

// 2. Friend Accepted Trigger
exports.onFriendAdded = onValueCreated('/friends/{uid}/{friendUid}', async (event) => {
  const uid = event.params.uid;
  const friendUid = event.params.friendUid;
  if (!uid || !friendUid || uid === friendUid) return;
  const db = admin.database();
  // Notify friendUid when uid accepts their sent request
  const sentSnap = await db.ref(`sent_friend_requests/${friendUid}/${uid}`).get().catch(() => null);
  if (!sentSnap || !sentSnap.exists()) return;
  const accepterName = (await db.ref(`users/${uid}/fullName`).get().catch(() => null))?.val() || 'Someone';
  await dispatchFcmToUser(
    friendUid,
    'Friend Request Accepted',
    `${accepterName} accepted your friend request on Meet Social.`,
    'FRIEND_ACCEPTED',
    `https://meetsocial.app/profile/${uid}`,
    `fr_acc_${uid}_${friendUid}`,
    uid
  );
});

// 3. Follow Trigger
exports.onFollowerCreated = onValueCreated('/followers/{targetUid}/{followerUid}', async (event) => {
  const targetUid = event.params.targetUid;
  const followerUid = event.params.followerUid;
  if (!targetUid || !followerUid || targetUid === followerUid) return;
  const followerNameSnap = await admin.database().ref(`users/${followerUid}/fullName`).get();
  const followerName = followerNameSnap.val() || 'Someone';
  await dispatchFcmToUser(
    targetUid,
    'New Follower',
    `${followerName} started following you.`,
    'FOLLOW',
    `https://meetsocial.app/profile/${followerUid}`,
    `follow_${followerUid}_${targetUid}`,
    followerUid
  );
});

// 4. Verified Badge Grant Trigger
exports.onVerificationUpdated = onValueUpdated('/users/{uid}/verified', async (event) => {
  const before = Boolean(event.data.before.val());
  const after = Boolean(event.data.after.val());
  if (!before && after) {
    await dispatchFcmToUser(
      event.params.uid,
      'Verified Badge Approved',
      'Congratulations! Your blue verified badge is now active on Meet Social Media.',
      'VERIFICATION_UPDATE',
      `https://meetsocial.app/profile/${event.params.uid}`,
      `verify_${event.params.uid}_APPROVED`,
      event.params.uid
    );
  }
});

async function getConfiguredShareDomain(db) {
  try {
    const snap = await db.ref('share_config/baseDomain').get();
    const val = String(snap?.val() || '').trim().replace(/\/+$/, '');
    if (val.startsWith('https://')) return val;
  } catch {
    // fallback
  }
  return 'https://meetsocial.app';
}

// 5. Post Reaction / Like Trigger
exports.onPostReactionCreated = onValueCreated('/post_reactions/{postId}/{uid}', async (event) => {
  const postId = event.params.postId;
  const actorUid = event.params.uid;
  const reaction = event.data.val();
  if (!postId || !actorUid || !reaction) return;
  const db = admin.database();
  const postSnap = await db.ref(`posts/${postId}/authorId`).get().catch(() => null);
  const authorId = postSnap?.val();
  if (!authorId || authorId === actorUid) return;
  const [actorNameSnap, domain] = await Promise.all([
    db.ref(`users/${actorUid}/fullName`).get().catch(() => null),
    getConfiguredShareDomain(db),
  ]);
  const actorName = actorNameSnap?.val() || 'Someone';
  await dispatchFcmToUser(
    authorId,
    'New Reaction',
    `${actorName} reacted to your post.`,
    'LIKE',
    `${domain}/p/${postId}`,
    `like_${postId}_${actorUid}`,
    actorUid,
    { targetId: postId }
  );
});

// 6. Post Comment, Reply & Mention Trigger
exports.onCommentCreated = onValueCreated('/comments/{postId}/{commentId}', async (event) => {
  const comment = event.data.val();
  if (!comment) return;
  const db = admin.database();
  const postId = event.params.postId;
  const commentId = event.params.commentId;
  const actorUid = comment.authorId || '';
  const actorName = comment.authorName || 'Someone';
  const snippet = (comment.text || '').slice(0, 80);
  const notified = new Set();

  const domain = await getConfiguredShareDomain(db);

  // Notify post author
  const postSnap = await db.ref(`posts/${postId}/authorId`).get().catch(() => null);
  const postAuthorId = postSnap?.val();
  if (postAuthorId && postAuthorId !== actorUid) {
    notified.add(postAuthorId);
    await dispatchFcmToUser(
      postAuthorId,
      'New Comment',
      `${actorName} commented: ${snippet}`,
      'COMMENT',
      `${domain}/p/${postId}`,
      `cmt_${postId}_${commentId}_${postAuthorId}`,
      actorUid,
      { targetId: postId }
    );
  }

  // Notify parent comment author on reply
  if (comment.parentCommentId) {
    const parentAuthorSnap = await db
      .ref(`comments/${postId}/${comment.parentCommentId}/authorId`)
      .get()
      .catch(() => null);
    const parentAuthorId = parentAuthorSnap?.val();
    if (parentAuthorId && parentAuthorId !== actorUid && !notified.has(parentAuthorId)) {
      notified.add(parentAuthorId);
      await dispatchFcmToUser(
        parentAuthorId,
        'New Reply',
        `${actorName} replied to your comment: ${snippet}`,
        'REPLY',
        `${domain}/p/${postId}`,
        `reply_${postId}_${commentId}_${parentAuthorId}`,
        actorUid,
        { targetId: postId }
      );
    }
  }

  // Notify @mentioned users in comment text
  const mentions = String(comment.text || '').match(/@([A-Za-z0-9_.]{2,30})/g) || [];
  for (const rawMention of mentions.slice(0, 5)) {
    const username = rawMention.slice(1).toLowerCase();
    const uidSnap = await db.ref(`usernames/${username}`).get().catch(() => null);
    const mentionedUid = uidSnap?.val();
    if (mentionedUid && mentionedUid !== actorUid && !notified.has(mentionedUid)) {
      notified.add(mentionedUid);
      await dispatchFcmToUser(
        mentionedUid,
        'New Mention',
        `${actorName} mentioned you in a comment: ${snippet}`,
        'MENTION',
        `${domain}/p/${postId}`,
        `mention_${postId}_${commentId}_${mentionedUid}`,
        actorUid,
        { targetId: postId }
      );
    }
  }
});

// 7. Messenger Direct Message Trigger
exports.onChatMessageCreated = onValueCreated('/chats/{chatId}/messages/{messageId}', async (event) => {
  const msg = event.data.val();
  if (!msg) return;
  const membersSnap = await admin.database().ref(`chat_members/${event.params.chatId}`).get();
  const members = Object.keys(membersSnap.val() || {}).filter((uid) => uid !== msg.senderUid);
  const deepLink = `https://meetsocial.app/chat/${event.params.chatId}?peerUid=${encodeURIComponent(msg.senderUid || '')}`;
  await Promise.all(
    members.map((uid) =>
      dispatchFcmToUser(
        uid,
        msg.senderName || 'New Message',
        msg.type === 'TEXT' ? (msg.text || '').slice(0, 100) : `Sent a ${String(msg.type || 'media').toLowerCase()}`,
        'MESSAGE',
        deepLink,
        `msg_${event.params.chatId}_${event.params.messageId}_${uid}`,
        msg.senderUid || '',
        { chatId: event.params.chatId, targetId: event.params.chatId }
      )
    )
  );
});

// 8. Group Chat Message Trigger
exports.onGroupChatMessageCreated = onValueCreated('/group_chats/{chatId}/messages/{messageId}', async (event) => {
  const msg = event.data.val();
  if (!msg) return;
  const db = admin.database();
  const [membersSnap, roomSnap] = await Promise.all([
    db.ref(`group_chat_members/${event.params.chatId}`).get().catch(() => null),
    db.ref(`group_chats/${event.params.chatId}/name`).get().catch(() => null),
  ]);
  const roomName = roomSnap?.val() || 'Group Chat';
  const members = Object.keys(membersSnap?.val() || {}).filter((uid) => uid !== msg.senderUid).slice(0, 100);
  await Promise.all(
    members.map((uid) =>
      dispatchFcmToUser(
        uid,
        `${msg.senderName || 'Member'} • ${roomName}`,
        msg.text ? String(msg.text).slice(0, 100) : 'Sent media in group chat',
        'GROUP_CHAT',
        `https://meetsocial.app/group-chat/${event.params.chatId}`,
        `gmsg_${event.params.chatId}_${event.params.messageId}_${uid}`,
        msg.senderUid || '',
        { chatId: event.params.chatId, targetId: event.params.chatId }
      )
    )
  );
});

// 9. Group Join Request Trigger
exports.onGroupJoinRequestCreated = onValueCreated('/group_join_requests/{groupId}/{uid}', async (event) => {
  const req = event.data.val();
  if (!req) return;
  const db = admin.database();
  const groupSnap = await db.ref(`groups/${event.params.groupId}`).get().catch(() => null);
  const group = groupSnap?.val();
  if (!group || !group.ownerId || group.ownerId === event.params.uid) return;
  await dispatchFcmToUser(
    group.ownerId,
    'Group Join Request',
    `${req.fullName || 'Someone'} requested to join ${group.name || 'your group'}.`,
    'GROUP_JOIN',
    'https://meetsocial.app/groups',
    `grp_join_${event.params.groupId}_${event.params.uid}`,
    event.params.uid,
    { targetId: event.params.groupId }
  );
});

// 10. Group Post Trigger
exports.onGroupPostCreated = onValueCreated('/posts/{postId}', async (event) => {
  const post = event.data.val();
  if (!post || !post.groupId) return;
  const db = admin.database();
  const [membersSnap, groupSnap] = await Promise.all([
    db.ref(`group_members/${post.groupId}`).get().catch(() => null),
    db.ref(`groups/${post.groupId}/name`).get().catch(() => null),
  ]);
  const groupName = groupSnap?.val() || 'Group';
  const members = Object.keys(membersSnap?.val() || {})
    .filter((uid) => uid && uid !== post.authorId)
    .slice(0, 100);
  await Promise.all(
    members.map((uid) =>
      dispatchFcmToUser(
        uid,
        `New post in ${groupName}`,
        `${post.authorName || 'A member'}: ${(post.text || 'Shared a post').slice(0, 90)}`,
        'GROUP_POST',
        'https://meetsocial.app/groups',
        `grp_post_${event.params.postId}_${uid}`,
        post.authorId || '',
        { targetId: post.groupId }
      )
    )
  );
});

// 11. Page Follower & Review Triggers
exports.onPageFollowerCreated = onValueCreated('/page_followers/{pageId}/{followerUid}', async (event) => {
  const db = admin.database();
  const pageSnap = await db.ref(`pages/${event.params.pageId}`).get().catch(() => null);
  const page = pageSnap?.val();
  if (!page || !page.ownerId || page.ownerId === event.params.followerUid) return;
  const nameSnap = await db.ref(`users/${event.params.followerUid}/fullName`).get().catch(() => null);
  await dispatchFcmToUser(
    page.ownerId,
    'New Page Follower',
    `${nameSnap?.val() || 'Someone'} followed your page ${page.name || ''}`.trim(),
    'PAGE_FOLLOW',
    'https://meetsocial.app/pages',
    `pg_follow_${event.params.pageId}_${event.params.followerUid}`,
    event.params.followerUid,
    { targetId: event.params.pageId }
  );
});

exports.onPageReviewCreated = onValueCreated('/page_reviews/{pageId}/{reviewId}', async (event) => {
  const review = event.data.val();
  if (!review) return;
  const db = admin.database();
  const pageSnap = await db.ref(`pages/${event.params.pageId}`).get().catch(() => null);
  const page = pageSnap?.val();
  if (!page || !page.ownerId || page.ownerId === review.reviewerUid) return;
  await dispatchFcmToUser(
    page.ownerId,
    `New Review on ${page.name || 'your Page'}`,
    `${review.reviewerName || 'Someone'} left a ${review.rating || 5}★ review.`,
    'PAGE_REVIEW',
    'https://meetsocial.app/pages',
    `pg_rev_${event.params.pageId}_${event.params.reviewId}`,
    review.reviewerUid || '',
    { targetId: event.params.pageId }
  );
});

// 12. Admin Notice Topic Broadcast Trigger
exports.onAdminNoticeCreated = onValueCreated('/admin_notices/{noticeId}', async (event) => {
  const notice = event.data.val();
  if (!notice || notice.enabled === false) return;
  const db = admin.database();
  const title = notice.title || 'Meet Social Announcement';
  const body = notice.body || '';
  try {
    await admin.messaging().send({
      topic: 'meet_announcements',
      notification: { title, body },
      data: {
        notificationId: `notice_${event.params.noticeId}`,
        type: 'ADMIN_ANNOUNCEMENT',
        deepLink: 'https://meetsocial.app/notifications',
        title,
        body,
      },
      android: {
        priority: 'high',
        notification: { channelId: 'meet_social_updates' },
      },
    });
    await recordPushLog(db, {
      provider: 'FIREBASE',
      targetUid: 'topic:meet_announcements',
      type: 'ADMIN_ANNOUNCEMENT',
      title,
      status: 'SENT',
      deliveredCount: 1,
      failedCount: 0,
    });
  } catch (err) {
    await recordPushLog(db, {
      provider: 'FIREBASE',
      targetUid: 'topic:meet_announcements',
      type: 'ADMIN_ANNOUNCEMENT',
      title,
      status: 'ERROR',
      deliveredCount: 0,
      failedCount: 1,
      error: err instanceof Error ? err.message : String(err),
    });
  }
});

// 13. Scheduled 24-Hour Story Expiration Archiver (runs every hour)
exports.archiveExpiredStories = onSchedule('every 60 minutes', async () => {
  const db = admin.database();
  const now = Date.now();
  const storiesSnap = await db.ref('stories').get();
  if (!storiesSnap.exists()) return;

  const updates = {};
  storiesSnap.forEach((userStories) => {
    const uid = userStories.key;
    userStories.forEach((storySnap) => {
      const story = storySnap.val();
      if (story && story.expiresAt && story.expiresAt <= now && !story.archived) {
        updates[`stories/${uid}/${storySnap.key}/archived`] = true;
      }
    });
  });
  if (Object.keys(updates).length > 0) {
    await db.ref().update(updates);
  }
});
