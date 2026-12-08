# Meet Social Media — Database & Storage Architecture

## 1. Firebase Realtime Database Schema (`database.rules.json`)

| Path | Purpose | Indexes | Access Control |
|---|---|---|---|
| `/users/{uid}` | Public profile (name, username, bio, avatar, cover, verified, status) | `username`, `fullName` | Signed-in read; owner write |
| `/users_private/{uid}` | Private PII (email, phone, accountPrivate, consents) | — | Owner or Admin only |
| `/usernames/{username}` | Atomic unique `@username` lock | — | Signed-in read; claim/release by owner |
| `/posts/{postId}` | Text, photos, video, poll, background, check-in, audience | `authorId`, `createdAt`, `audience`, `groupId`, `pageId` | Signed-in read; author/admin write |
| `/post_reactions/{postId}/{uid}` | `LIKE`, `LOVE`, `HAHA`, `WOW`, `SAD`, `ANGRY` | — | Signed-in read; owner write |
| `/comments/{postId}/{commentId}` | Threaded comments & replies | `createdAt`, `parentCommentId` | Signed-in read; author/admin write |
| `/friends/{uid}/{friendUid}` | Accepted friendships | — | Signed-in read; participant write |
| `/friend_requests/{uid}/{requestId}` | Incoming friend requests | — | Recipient read; sender/recipient write |
| `/followers/{uid}/{followerUid}` | Follower graph | — | Signed-in read; follower write |
| `/following/{uid}/{followingUid}` | Following graph | — | Signed-in read; owner write |
| `/stories/{uid}/{storyId}` | 24-hour image/video/text stories + highlights | `expiresAt`, `createdAt` | Signed-in read; owner/admin write |
| `/story_views/{storyId}/{viewerUid}` | Story viewer receipts & reactions | — | Signed-in read; viewer write |
| `/chats/{chatId}/messages/{messageId}` | Real-time 1:1 & group messages + typing indicator | `createdAt` | Chat members only |
| `/chat_members/{chatId}/{uid}` | Chat membership & unread counts | — | Chat members only |
| `/notifications/{uid}/{notificationId}` | Notification history & read state | `createdAt`, `read` | Recipient only |
| `/fcm_tokens/{uid}/{deviceId}` | Multi-device FCM registration tokens | — | Owner only |
| `/groups/{groupId}` | Public/private communities, rules, announcements | `ownerId`, `privacy` | Signed-in read; owner/admin write |
| `/group_members/{groupId}/{uid}` | Group member roles (`ADMIN`, `MOD`, `MEMBER`, `PENDING`) | — | Signed-in read; owner/member write |
| `/pages/{pageId}` | Business pages, insights, contact CTA | `ownerId`, `category` | Signed-in read; owner/admin write |
| `/reels/{reelId}` | Short-form vertical videos, audio metadata, view counts | `authorId`, `createdAt`, `views` | Signed-in read; author/admin write |
| `/saved_posts/{uid}/{postId}` | Saved bookmarks | — | Owner only |
| `/creator_accounts/{uid}` | Creator balance ledger (`available`, `pending`, `withdrawn`, `lifetime`) | — | Owner/Admin read; **server-only write** |
| `/creator_earnings/{uid}/{transactionId}` | Immutable verified ad & gift revenue ledger | — | Owner/Admin read; **server-only write** |
| `/withdrawals/{uid}/{withdrawalId}` | UPI & bank withdrawal requests & receipts | — | Owner/Admin read; **server-only write** |
| `/advertisements/{adId}` | Approved ads with impression/click counters | — | Signed-in read; Admin write |
| `/ad_campaigns/{campaignId}` | Advertiser campaigns pending approval / active | — | Signed-in read; creator submit / Admin approve |
| `/subscriptions/{uid}/{subscriptionId}` | Verified monthly creator subscriptions | — | Owner/Admin read; **server-only write** |
| `/virtual_gifts/{giftId}` | Gift catalog & pricing | — | Signed-in read; Admin write |
| `/gift_transactions/{transactionId}` | Verified virtual gift transactions | — | Admin read; **server-only write** |
| `/live_streams/{streamId}` | Live broadcast state, viewer count, replay URL | `hostUid`, `status` | Signed-in read; host/admin write |
| `/reports/{reportId}` | User/content moderation reports | — | Admin read; any signed-in create |
| `/admin_settings/{settingId}` | Eligibility thresholds, maintenance mode, announcements | — | Signed-in read; Admin write |
| `/user_presence/{uid}` | Online status & lastSeen timestamp | — | Signed-in read; owner write |

## 2. Supabase Storage Buckets (`supabase/storage_policies.sql`)

All 13 media buckets enforce strict MIME-type allowlists, size limits, and path-prefix ownership (`/{uid}/...`):
`profile-images`, `cover-images`, `posts-images`, `posts-videos`, `stories-images`, `stories-videos`, `chat-media` (private + signed URLs), `reels-videos`, `group-media`, `page-media`, `live-thumbnails`, `gift-assets`, `advertisement-media`.
