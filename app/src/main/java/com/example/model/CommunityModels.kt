package com.example.model

import androidx.annotation.Keep
import com.google.firebase.database.IgnoreExtraProperties as RtdbIgnoreExtra

@Keep
@RtdbIgnoreExtra
data class PageReview(
    val reviewId: String = "",
    val pageId: String = "",
    val authorUid: String = "",
    val authorName: String = "",
    val rating: Int = 5,
    val recommends: Boolean = true,
    val text: String = "",
    val createdAt: Long = 0L
)

@Keep
@RtdbIgnoreExtra
data class PageRoleEntry(
    val uid: String = "",
    val role: String = "EDITOR", // ADMIN, EDITOR, MODERATOR, ANALYST
    val assignedBy: String = "",
    val assignedAt: Long = 0L
)

@Keep
@RtdbIgnoreExtra
data class BusinessProfile(
    val businessId: String = "",
    val ownerId: String = "",
    val name: String = "",
    val category: String = "Retail & Commerce",
    val description: String = "",
    val logoUrl: String = "",
    val coverUrl: String = "",
    val phone: String = "",
    val email: String = "",
    val address: String = "",
    val websiteUrl: String = "",
    val verified: Boolean = false,
    val followersCount: Int = 0,
    val profileVisits: Long = 0L,
    val postReach: Long = 0L,
    val engagementCount: Long = 0L,
    val leadsCount: Int = 0,
    val ratingAverage: Double = 0.0,
    val reviewsCount: Int = 0,
    val createdAt: Long = 0L
)

@Keep
@RtdbIgnoreExtra
data class BusinessProduct(
    val productId: String = "",
    val businessId: String = "",
    val type: String = "PRODUCT", // PRODUCT, SERVICE
    val title: String = "",
    val description: String = "",
    val priceInr: Double = 0.0,
    val mediaUrl: String = "",
    val isVideo: Boolean = false,
    val createdAt: Long = 0L
)

@Keep
@RtdbIgnoreExtra
data class BusinessReview(
    val reviewId: String = "",
    val businessId: String = "",
    val authorUid: String = "",
    val authorName: String = "",
    val rating: Int = 5,
    val comment: String = "",
    val createdAt: Long = 0L
)

@Keep
@RtdbIgnoreExtra
data class EventItem(
    val eventId: String = "",
    val organizerUid: String = "",
    val organizerName: String = "",
    val title: String = "",
    val description: String = "",
    val coverUrl: String = "",
    val eventDate: String = "",
    val startTime: String = "",
    val endTime: String = "",
    val startAtMillis: Long = 0L,
    val location: String = "",
    val onlineUrl: String = "",
    val visibility: String = "PUBLIC", // PUBLIC, PRIVATE
    val groupId: String = "",
    val coHostUids: List<String> = emptyList(),
    val goingCount: Int = 0,
    val interestedCount: Int = 0,
    val createdAt: Long = 0L
)

@Keep
@RtdbIgnoreExtra
data class GroupJoinRequest(
    val uid: String = "",
    val fullName: String = "",
    val username: String = "",
    val avatarUrl: String = "",
    val createdAt: Long = 0L
)

@Keep
@RtdbIgnoreExtra
data class GroupChatRoom(
    val chatId: String = "",
    val name: String = "",
    val avatarUrl: String = "",
    val creatorUid: String = "",
    val lastMessage: String = "",
    val lastMessageAt: Long = 0L,
    val pinnedMessageId: String = "",
    val pinnedMessageText: String = "",
    val memberCount: Int = 1,
    val createdAt: Long = 0L
)

@Keep
@RtdbIgnoreExtra
data class MonetizationProgram(
    val programId: String = "",
    val name: String = "",
    val description: String = "",
    val methodType: String = "REELS_ADS", // REELS_ADS, IN_STREAM, SUBSCRIPTIONS, GIFTS, BRAND_COLLABS
    val enabled: Boolean = true,
    val operator: String = "AND", // AND, OR
    val allowedCountries: List<String> = listOf("IN", "US", "GB", "CA", "AU", "SG"),
    val allowedAccountTypes: List<String> = listOf("CREATOR", "BUSINESS", "PERSONAL"),
    val creatorSharePercent: Int = 55,
    val minWithdrawalInr: Double = 500.0,
    val updatedAt: Long = 0L
)

@Keep
@RtdbIgnoreExtra
data class MonetizationRule(
    val ruleId: String = "",
    val programId: String = "default_creator",
    val title: String = "",
    val metricKey: String = "followersCount", // followersCount, totalViews, totalWatchMinutes, accountAgeDays, originalContent, policyCompliant
    val comparator: String = ">=", // >=, ==
    val minValue: Long = 0L,
    val requiredFlag: Boolean = true,
    val enabled: Boolean = true,
    val updatedAt: Long = 0L
)

@Keep
@RtdbIgnoreExtra
data class FeedPreferences(
    val blockedUids: Map<String, Boolean> = emptyMap(),
    val snoozedUntil: Map<String, Long> = emptyMap(),
    val hiddenPostIds: Map<String, Boolean> = emptyMap(),
    val closeFriendUids: Map<String, Boolean> = emptyMap(),
    val favoriteUids: Map<String, Boolean> = emptyMap(),
    val restrictedUids: Map<String, Boolean> = emptyMap(),
    val interests: List<String> = emptyList()
)

@Keep
@RtdbIgnoreExtra
data class MarketplaceListing(
    val listingId: String = "",
    val sellerUid: String = "",
    val sellerName: String = "",
    val title: String = "",
    val category: String = "Electronics",
    val priceInr: Double = 0.0,
    val location: String = "",
    val description: String = "",
    val imageUrl: String = "",
    val status: String = "AVAILABLE",
    val createdAt: Long = 0L
)

@Keep
@RtdbIgnoreExtra
data class JobPosting(
    val jobId: String = "",
    val posterUid: String = "",
    val companyName: String = "",
    val title: String = "",
    val location: String = "",
    val jobType: String = "Full-time",
    val salaryRange: String = "",
    val description: String = "",
    val contactEmail: String = "",
    val createdAt: Long = 0L
)

@Keep
@RtdbIgnoreExtra
data class FundraiserCampaign(
    val fundraiserId: String = "",
    val organizerUid: String = "",
    val organizerName: String = "",
    val title: String = "",
    val category: String = "Community",
    val description: String = "",
    val goalAmountInr: Double = 10000.0,
    val raisedAmountInr: Double = 0.0,
    val coverUrl: String = "",
    val donorsCount: Int = 0,
    val createdAt: Long = 0L
)

@Keep
@RtdbIgnoreExtra
data class ActivityLogItem(
    val logId: String = "",
    val action: String = "",
    val detail: String = "",
    val createdAt: Long = 0L
)

@Keep
@RtdbIgnoreExtra
data class SystemMetricsSnapshot(
    val apiResponseTimeMs: Long = 0L,
    val feedLoadTimeMs: Long = 0L,
    val dbLatencyMs: Long = 0L,
    val activeConnections: Int = 0,
    val errorRatePercent: Double = 0.0,
    val cacheHitRatioPercent: Double = 0.0,
    val cacheEntries: Int = 0,
    val redisEnabled: Boolean = false,
    val uptimeSeconds: Long = 0L,
    val requestCount: Long = 0L,
    val storageUsageMb: Double = 0.0,
    val timestamp: Long = 0L
)

@Keep
@RtdbIgnoreExtra
data class AdminAuditLog(
    val logId: String = "",
    val adminUid: String = "",
    val adminEmail: String = "",
    val action: String = "",
    val target: String = "",
    val details: String = "",
    val createdAt: Long = 0L
)
