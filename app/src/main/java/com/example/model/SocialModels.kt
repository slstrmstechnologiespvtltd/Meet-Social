package com.example.model

import androidx.annotation.Keep
import com.google.firebase.database.IgnoreExtraProperties as RtdbIgnoreExtra

@Keep
@RtdbIgnoreExtra
data class UserProfile(
    val uid: String = "",
    val fullName: String = "",
    val username: String = "",
    val bio: String = "",
    val avatarUrl: String = "",
    val coverUrl: String = "",
    val gender: String = "",
    val birthday: String = "",
    val location: String = "",
    val education: String = "",
    val workplace: String = "",
    val website: String = "",
    val phoneNumber: String = "",
    val relationshipStatus: String = "",
    val verified: Boolean = false,
    val badgeType: String = "NONE", // NONE, BLUE, GOLD, BUSINESS, OFFICIAL
    val accountType: String = "PERSONAL", // PERSONAL, CREATOR, BUSINESS
    val isCreator: Boolean = false,
    val profileCompleted: Boolean = false,
    val profileSkipped: Boolean = false,
    val accountPrivate: Boolean = false,
    val status: String = "ACTIVE",
    val countryCode: String = "IN",
    val friendsCount: Int = 0,
    val followersCount: Int = 0,
    val followingCount: Int = 0,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L
)

enum class ReactionType(val label: String, val emoji: String) {
    LIKE("Like", "👍"),
    LOVE("Love", "❤️"),
    HAHA("Haha", "😂"),
    WOW("Wow", "😮"),
    SAD("Sad", "😢"),
    ANGRY("Angry", "😡");

    companion object {
        fun fromRaw(raw: String?): ReactionType? =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) }
    }
}

@Keep
@RtdbIgnoreExtra
data class PostItem(
    val postId: String = "",
    val authorId: String = "",
    val authorName: String = "",
    val authorUsername: String = "",
    val authorAvatarUrl: String = "",
    val authorVerified: Boolean = false,
    val authorBadgeType: String = "NONE",
    val type: String = "TEXT", // TEXT, IMAGE, MULTI_IMAGE, VIDEO, BACKGROUND_TEXT, CHECKIN, FEELING, POLL, LINK
    val text: String = "",
    val caption: String = "",
    val mediaUrls: List<String> = emptyList(),
    val mediaTypes: List<String> = emptyList(), // IMAGE, VIDEO
    val videoThumbnailUrl: String = "",
    val backgroundColorHex: String = "",
    val textBold: Boolean = false,
    val feelingActivity: String = "",
    val checkInLocation: String = "",
    val musicTitle: String = "",
    val linkUrl: String = "",
    val pollOptions: List<String> = emptyList(),
    val pollVotes: Map<String, Int> = emptyMap(),
    val taggedUids: List<String> = emptyList(),
    val mentionedUids: List<String> = emptyList(),
    val hashtags: List<String> = emptyList(),
    val audience: String = "PUBLIC", // PUBLIC, FRIENDS, FRIENDS_EXCEPT, SPECIFIC_FRIENDS, PRIVATE, CUSTOM
    val customAudienceUids: List<String> = emptyList(),
    val allowComments: Boolean = true,
    val allowSharing: Boolean = true,
    val scheduledAt: Long = 0L,
    val pinned: Boolean = false,
    val featured: Boolean = false,
    val groupId: String = "",
    val pageId: String = "",
    val eventId: String = "",
    val businessId: String = "",
    val commentsCount: Int = 0,
    val sharesCount: Int = 0,
    val clientRequestId: String = "",
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L
)

@Keep
@RtdbIgnoreExtra
data class CommentItem(
    val commentId: String = "",
    val postId: String = "",
    val authorId: String = "",
    val authorName: String = "",
    val authorAvatarUrl: String = "",
    val authorVerified: Boolean = false,
    val authorBadgeType: String = "NONE",
    val text: String = "",
    val parentCommentId: String = "",
    val createdAt: Long = 0L
)

@Keep
@RtdbIgnoreExtra
data class StoryItem(
    val storyId: String = "",
    val authorId: String = "",
    val authorName: String = "",
    val authorAvatarUrl: String = "",
    val mediaType: String = "TEXT", // IMAGE, VIDEO, TEXT
    val mediaUrl: String = "",
    val overlayText: String = "",
    val backgroundHex: String = "#0866FF",
    val musicTitle: String = "",
    val privacy: String = "FRIENDS",
    val groupId: String = "",
    val pageId: String = "",
    val archived: Boolean = false,
    val highlightTitle: String = "",
    val viewCount: Int = 0,
    val createdAt: Long = 0L,
    val expiresAt: Long = 0L
)

@Keep
@RtdbIgnoreExtra
data class ReelItem(
    val reelId: String = "",
    val authorId: String = "",
    val authorName: String = "",
    val authorUsername: String = "",
    val authorAvatarUrl: String = "",
    val authorVerified: Boolean = false,
    val authorBadgeType: String = "NONE",
    val videoUrl: String = "",
    val thumbnailUrl: String = "",
    val description: String = "",
    val musicTitle: String = "Original Audio",
    val hashtags: List<String> = emptyList(),
    val pageId: String = "",
    val groupId: String = "",
    val likesCount: Int = 0,
    val commentsCount: Int = 0,
    val sharesCount: Int = 0,
    val views: Long = 0L,
    val watchTimeMinutes: Long = 0L,
    val createdAt: Long = 0L
)

@Keep
@RtdbIgnoreExtra
data class ChatMessage(
    val messageId: String = "",
    val senderUid: String = "",
    val senderName: String = "",
    val type: String = "TEXT", // TEXT, IMAGE, VIDEO, VOICE, FILE, GIF
    val text: String = "",
    val mediaUrl: String = "",
    val mediaBucketPath: String = "",
    val fileName: String = "",
    val replyToMessageId: String = "",
    val replyPreview: String = "",
    val forwardedFrom: String = "",
    val pinned: Boolean = false,
    val reactions: Map<String, String> = emptyMap(),
    val edited: Boolean = false,
    val deleted: Boolean = false,
    val deliveredAt: Long = 0L,
    val seenBy: Map<String, Long> = emptyMap(),
    val createdAt: Long = 0L
)

@Keep
@RtdbIgnoreExtra
data class ChatThread(
    val chatId: String = "",
    val title: String = "",
    val isGroup: Boolean = false,
    val peerUid: String = "",
    val peerAvatarUrl: String = "",
    val lastMessage: String = "",
    val lastMessageAt: Long = 0L,
    val unreadCount: Int = 0
)

@Keep
@RtdbIgnoreExtra
data class FriendRequestItem(
    val requestId: String = "",
    val fromUid: String = "",
    val fromName: String = "",
    val fromUsername: String = "",
    val fromAvatarUrl: String = "",
    val createdAt: Long = 0L
)

@Keep
@RtdbIgnoreExtra
data class GroupItem(
    val groupId: String = "",
    val name: String = "",
    val description: String = "",
    val category: String = "Community",
    val iconUrl: String = "",
    val coverUrl: String = "",
    val ownerId: String = "",
    val privacy: String = "PUBLIC", // PUBLIC, PRIVATE
    val hidden: Boolean = false,
    val requireApproval: Boolean = false,
    val rules: String = "",
    val announcement: String = "",
    val pinnedPostId: String = "",
    val memberCount: Int = 1,
    val createdAt: Long = 0L
)

@Keep
@RtdbIgnoreExtra
data class PageItem(
    val pageId: String = "",
    val name: String = "",
    val username: String = "",
    val category: String = "Creator",
    val bio: String = "",
    val logoUrl: String = "",
    val coverUrl: String = "",
    val ownerId: String = "",
    val websiteUrl: String = "",
    val contactEmail: String = "",
    val phone: String = "",
    val address: String = "",
    val verified: Boolean = false,
    val likesCount: Int = 0,
    val followersCount: Int = 0,
    val totalViews: Long = 0L,
    val ratingAverage: Double = 0.0,
    val reviewsCount: Int = 0,
    val createdAt: Long = 0L
)

@Keep
@RtdbIgnoreExtra
data class NotificationItem(
    val notificationId: String = "",
    val actorUid: String = "",
    val type: String = "GENERAL",
    val title: String = "",
    val body: String = "",
    val deepLink: String = "",
    val read: Boolean = false,
    val createdAt: Long = 0L
)

@Keep
@RtdbIgnoreExtra
data class CreatorAccount(
    val uid: String = "",
    val monetizationEnabled: Boolean = false,
    val availableBalance: Double = 0.0,
    val pendingBalance: Double = 0.0,
    val withdrawnBalance: Double = 0.0,
    val lifetimeEarnings: Double = 0.0,
    val updatedAt: Long = 0L
)

@Keep
@RtdbIgnoreExtra
data class CreatorEarning(
    val transactionId: String = "",
    val uid: String = "",
    val sourceType: String = "",
    val grossAmountInr: Double = 0.0,
    val creatorAmountInr: Double = 0.0,
    val status: String = "",
    val createdAt: Long = 0L
)

@Keep
@RtdbIgnoreExtra
data class WithdrawalRecord(
    val withdrawalId: String = "",
    val uid: String = "",
    val amountInr: Double = 0.0,
    val method: String = "UPI",
    val maskedDestination: String = "",
    val status: String = "PENDING_ADMIN_APPROVAL",
    val receiptRef: String = "",
    val rejectionReason: String = "",
    val createdAt: Long = 0L
)

@Keep
@RtdbIgnoreExtra
data class VirtualGift(
    val giftId: String = "",
    val name: String = "",
    val emoji: String = "🎁",
    val priceInr: Double = 10.0,
    val starCost: Int = 10,
    val iconUrl: String = "",
    val animationType: String = "PULSE",
    val category: String = "REELS",
    val active: Boolean = true
)

@Keep
@RtdbIgnoreExtra
data class ShareUrlConfig(
    val baseDomain: String = "https://meetsocial.app",
    val sharingEnabled: Boolean = true,
    val updatedByUid: String = "",
    val updatedAt: Long = 0L
)

@Keep
@RtdbIgnoreExtra
data class StarPackage(
    val packageId: String = "",
    val title: String = "",
    val starsAmount: Int = 0,
    val bonusStars: Int = 0,
    val priceInr: Double = 0.0,
    val badgeLabel: String = "",
    val active: Boolean = true,
    val sortOrder: Int = 0
)

@Keep
@RtdbIgnoreExtra
data class StarsWallet(
    val uid: String = "",
    val balanceStars: Int = 0,
    val totalPurchasedStars: Int = 0,
    val totalGiftedStars: Int = 0,
    val totalReceivedStars: Int = 0,
    val updatedAt: Long = 0L
)

@Keep
@RtdbIgnoreExtra
data class StarTransaction(
    val id: String = "",
    val uid: String = "",
    val txType: String = "MANUAL_PURCHASE",
    val starsDelta: Int = 0,
    val balanceAfter: Int = 0,
    val referenceId: String = "",
    val description: String = "",
    val createdAt: Long = 0L
)

@Keep
@RtdbIgnoreExtra
data class ManualPaymentSettings(
    val upiId: String = "",
    val payeeName: String = "Meet Social Media",
    val qrCodeUrl: String = "",
    val instructions: String = "Pay exact INR amount via UPI, attach screenshot, enter UTR/Transaction ID, and submit for approval.",
    val manualUpiEnabled: Boolean = true,
    val allowManualUpiInApp: Boolean = true,
    val playBillingNotice: String = "Google Play policy: Play-distributed digital currency uses Play Billing / User Choice Billing. Manual UPI review applies to verified internal/admin builds.",
    val updatedAt: Long = 0L
)

@Keep
@RtdbIgnoreExtra
data class ManualPaymentRequest(
    val requestId: String = "",
    val uid: String = "",
    val userName: String = "",
    val packageId: String = "",
    val packageTitle: String = "",
    val starsCredited: Int = 0,
    val amountInr: Double = 0.0,
    val utrNumber: String = "",
    val proofStoragePath: String = "",
    val proofSignedUrl: String = "",
    val note: String = "",
    val status: String = "PENDING",
    val rejectionReason: String = "",
    val reviewedByUid: String = "",
    val reviewedAt: Long = 0L,
    val createdAt: Long = 0L
)

@Keep
@RtdbIgnoreExtra
data class ReelGiftTransaction(
    val transactionId: String = "",
    val reelId: String = "",
    val senderUid: String = "",
    val senderName: String = "",
    val recipientUid: String = "",
    val recipientName: String = "",
    val giftId: String = "",
    val giftName: String = "",
    val giftEmoji: String = "🎁",
    val starCost: Int = 0,
    val creatorShareInr: Double = 0.0,
    val createdAt: Long = 0L
)

@Keep
@RtdbIgnoreExtra
data class AdCampaign(
    val campaignId: String = "",
    val advertiserUid: String = "",
    val title: String = "",
    val placement: String = "FEED", // FEED, STORIES, REELS
    val mediaUrl: String = "",
    val targetLocation: String = "India",
    val dailyBudgetInr: Double = 100.0,
    val totalBudgetInr: Double = 1000.0,
    val status: String = "PENDING_APPROVAL",
    val impressions: Long = 0L,
    val clicks: Long = 0L,
    val createdAt: Long = 0L
)

@Keep
@RtdbIgnoreExtra
data class UserPresence(
    val online: Boolean = false,
    val lastSeen: Long = 0L
)

@Keep
@RtdbIgnoreExtra
data class VerificationRequest(
    val requestId: String = "",
    val uid: String = "",
    val fullName: String = "",
    val username: String = "",
    val avatarUrl: String = "",
    val category: String = "Creator",
    val reason: String = "",
    val referenceUrl: String = "",
    val status: String = "PENDING", // PENDING, APPROVED, REJECTED
    val reviewNote: String = "",
    val reviewedBy: String = "",
    val reviewedAt: Long = 0L,
    val createdAt: Long = 0L
)

@Keep
@RtdbIgnoreExtra
data class ReelViewSettings(
    val minWatchMs: Long = 3000L,
    val cooldownHours: Int = 12,
    val rateLimitPerMinute: Int = 20,
    val updatedAt: Long = 0L
)

@Keep
@RtdbIgnoreExtra
data class PushProviderConfig(
    val activeProvider: String = "FIREBASE",
    val firebaseEnabled: Boolean = activeProvider != "ONESIGNAL",
    val oneSignalEnabled: Boolean = activeProvider == "ONESIGNAL",
    val oneSignalAppId: String = "",
    val hasOneSignalSecret: Boolean = false,
    val oneSignalSecretSource: String = "none",
    val hasFirebaseServiceAccount: Boolean = false,
    val updatedByEmail: String = "",
    val updatedAt: Long = 0L
)

@Keep
@RtdbIgnoreExtra
data class PushDeliveryLog(
    val id: String = "",
    val provider: String = "FIREBASE",
    val targetUid: String = "",
    val type: String = "GENERAL",
    val title: String = "",
    val status: String = "SENT",
    val deliveredCount: Int = 0,
    val failedCount: Int = 0,
    val error: String = "",
    val createdAt: Long = 0L
)

@Keep
@RtdbIgnoreExtra
data class CrashReportItem(
    val crashId: String = "",
    val uid: String = "",
    val screen: String = "",
    val exceptionType: String = "",
    val message: String = "",
    val stackTrace: String = "",
    val appVersion: String = "",
    val deviceModel: String = "",
    val createdAt: Long = 0L
)

@Keep
@RtdbIgnoreExtra
data class PerformanceMetricItem(
    val eventId: String = "",
    val uid: String = "",
    val category: String = "",
    val name: String = "",
    val durationMs: Long = 0L,
    val success: Boolean = true,
    val detail: String = "",
    val createdAt: Long = 0L
)
