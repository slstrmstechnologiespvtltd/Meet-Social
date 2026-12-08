package com.example.model

import androidx.annotation.Keep
import com.google.firebase.database.IgnoreExtraProperties as RtdbIgnoreExtra

enum class VerificationBadgeType(
    val label: String,
    val subtitle: String
) {
    NONE("Standard Account", "No verification badge"),
    BLUE("Blue Verified", "Public Figures & Creators"),
    GOLD("Gold Verified", "Premium Creators & Professionals"),
    BUSINESS("Business Verified", "Businesses & Organizations"),
    OFFICIAL("Official Seal", "Official Brands & Public Institutions");

    companion object {
        fun fromRaw(raw: String?, legacyVerified: Boolean = false): VerificationBadgeType {
            val match = entries.firstOrNull { it.name.equals(raw, ignoreCase = true) }
            if (match != null) return match
            return if (legacyVerified) BLUE else NONE
        }
    }
}

@Keep
@RtdbIgnoreExtra
data class SupabasePublicConfig(
    val projectUrl: String = "",
    val publishableKey: String = "",
    val buckets: List<String> = emptyList(),
    val healthStatus: String = "UNKNOWN",
    val lastError: String = "",
    val updatedAt: Long = 0L
)

@Keep
@RtdbIgnoreExtra
data class UsageLimitTier(
    val tier: String = "NORMAL",
    val unlimited: Boolean = false,
    val limitsEnabled: Boolean = true,
    val dailyPosts: Int = 10,
    val dailyTextPosts: Int = 10,
    val dailyImagePosts: Int = 8,
    val dailyVideoPosts: Int = 4,
    val dailyMultiImagePosts: Int = 4,
    val dailyScheduledPosts: Int = 2,
    val dailyReels: Int = 5,
    val weeklyReels: Int = 25,
    val monthlyReels: Int = 80,
    val maxReelDurationSeconds: Int = 90,
    val maxReelUploadMb: Int = 120,
    val dailyStories: Int = 12,
    val dailyStoryVideos: Int = 6,
    val dailyStoryImages: Int = 10,
    val maxStoryDurationSeconds: Int = 30,
    val maxImagesPerPost: Int = 6,
    val maxVideoSizeMb: Int = 100,
    val maxMediaUploadSizeMb: Int = 120,
    val dailyTotalMediaUploads: Int = 25
)

@Keep
@RtdbIgnoreExtra
data class DailyUsageSnapshot(
    val totalPosts: Int = 0,
    val textPosts: Int = 0,
    val imagePosts: Int = 0,
    val videoPosts: Int = 0,
    val multiImagePosts: Int = 0,
    val scheduledPosts: Int = 0,
    val reels: Int = 0,
    val stories: Int = 0,
    val storyVideos: Int = 0,
    val storyImages: Int = 0,
    val mediaUploads: Int = 0,
    val updatedAt: Long = 0L
)

data class LimitStatusInfo(
    val dayKey: String = "",
    val resetAtMillis: Long = 0L,
    val limits: UsageLimitTier = UsageLimitTier(),
    val usage: DailyUsageSnapshot = DailyUsageSnapshot(),
    val remainingPosts: Int = 10
)

data class LimitExceededState(
    val message: String = "You have reached your daily posting limit.",
    val category: String = "Daily Posts",
    val used: Int = 0,
    val limit: Int = 0,
    val remaining: Int = 0,
    val resetAtMillis: Long = 0L
)

@Keep
@RtdbIgnoreExtra
data class SplashConfig(
    val enabled: Boolean = true,
    val animationEnabled: Boolean = true,
    val appName: String = "Meet Social Media",
    val tagline: String = "Connect. Share. Inspire.",
    val logoUrl: String = "",
    val backgroundHex: String = "#0A192F",
    val gradientEndHex: String = "#0866FF",
    val backgroundImageUrl: String = "",
    val animationType: String = "ZOOM", // FADE, ZOOM, ROTATION, SCALE, LOTTIE_PULSE
    val animationSpeed: Float = 1.0f,
    val showLoadingIndicator: Boolean = true,
    val minDurationMs: Long = 1600L,
    val updatedAt: Long = 0L
)

@Keep
@RtdbIgnoreExtra
data class OnboardingSlide(
    val id: String = "",
    val order: Int = 0,
    val title: String = "",
    val description: String = "",
    val imageUrl: String = "",
    val animationType: String = "SLIDE_SCALE",
    val accentHex: String = "#0866FF",
    val iconKey: String = "CONNECT"
)

@Keep
@RtdbIgnoreExtra
data class OnboardingConfig(
    val enabled: Boolean = true,
    val slides: List<OnboardingSlide> = defaultOnboardingSlides(),
    val updatedAt: Long = 0L
)

fun defaultOnboardingSlides(): List<OnboardingSlide> = listOf(
    OnboardingSlide("slide_1", 1, "Welcome to Meet Social Media", "A vibrant, fast community built for meaningful connections and rich stories.", animationType = "ZOOM", accentHex = "#0866FF", iconKey = "WELCOME"),
    OnboardingSlide("slide_2", 2, "Connect with Friends", "Find friends, accept requests, and stay close through real-time updates.", animationType = "SLIDE_SCALE", accentHex = "#00A400", iconKey = "FRIENDS"),
    OnboardingSlide("slide_3", 3, "Share Photos and Videos", "Capture everyday moments with multi-photo albums, filters, and HD video posts.", animationType = "FADE", accentHex = "#1877F2", iconKey = "MEDIA"),
    OnboardingSlide("slide_4", 4, "Discover Reels and Creators", "Watch vertical reels and follow trending creators across interests.", animationType = "ZOOM", accentHex = "#E4405F", iconKey = "REELS"),
    OnboardingSlide("slide_5", 5, "Join Groups and Communities", "Participate in topic-based groups and collaborate with peers worldwide.", animationType = "SLIDE_SCALE", accentHex = "#7C3AED", iconKey = "GROUPS"),
    OnboardingSlide("slide_6", 6, "Create Pages and Events", "Launch official brand pages, host local events, and grow your audience.", animationType = "FADE", accentHex = "#EA580C", iconKey = "PAGES"),
    OnboardingSlide("slide_7", 7, "Earn Through Creator Monetization", "Unlock creator payouts, virtual gifts, and verified business tools.", animationType = "ZOOM", accentHex = "#D97706", iconKey = "CREATOR")
)

@Keep
@RtdbIgnoreExtra
data class AppUpdateConfig(
    val enabled: Boolean = false,
    val latestVersionCode: Int = 1,
    val latestVersionName: String = "1.0.0",
    val minSupportedVersionCode: Int = 1,
    val forceUpdate: Boolean = false,
    val title: String = "Meet Social Media Update Available",
    val description: String = "A newer release of Meet Social Media is ready to install.",
    val changelog: String = "",
    val apkSizeLabel: String = "",
    val sha256Checksum: String = "",
    val downloadUrl: String = "",
    val scheduledAt: Long = 0L,
    val targetUids: List<String> = emptyList(),
    val updatedAt: Long = 0L
)

@Keep
@RtdbIgnoreExtra
data class SponsoredPostItem(
    val sponsoredId: String = "",
    val sponsorName: String = "",
    val sponsorAvatarUrl: String = "",
    val sponsorBadgeType: String = "BUSINESS",
    val category: String = "BUSINESS", // IMAGE, VIDEO, REEL, BUSINESS, PAGE, CREATOR
    val title: String = "",
    val body: String = "",
    val mediaUrl: String = "",
    val ctaLabel: String = "Learn More",
    val destinationUrl: String = "",
    val active: Boolean = true,
    val priority: Int = 5,
    val impressions: Long = 0L,
    val clicks: Long = 0L,
    val startsAt: Long = 0L,
    val endsAt: Long = 0L,
    val createdAt: Long = 0L
)

@Keep
@RtdbIgnoreExtra
data class AdminNoticeItem(
    val noticeId: String = "",
    val title: String = "",
    val message: String = "",
    val category: String = "ANNOUNCEMENT", // ANNOUNCEMENT, UPDATE, MAINTENANCE, MONETIZATION, COMMUNITY, SECURITY
    val imageUrl: String = "",
    val linkUrl: String = "",
    val priority: Int = 10,
    val pinned: Boolean = false,
    val enabled: Boolean = true,
    val impressions: Long = 0L,
    val startsAt: Long = 0L,
    val endsAt: Long = 0L,
    val createdAt: Long = 0L
)

@Keep
@RtdbIgnoreExtra
data class IdentityVerificationApplication(
    val uid: String = "",
    val legalFullName: String = "",
    val dateOfBirth: String = "",
    val country: String = "",
    val address: String = "",
    val publicProfileName: String = "",
    val requestedBadgeType: String = "BLUE",
    val approvedBadgeType: String = "",
    val documentType: String = "NATIONAL_ID",
    val documentFrontPath: String = "",
    val documentBackPath: String = "",
    val selfiePath: String = "",
    val livenessChallenge: String = "HEAD_TURN_AND_SMILE",
    val biometricConsentAccepted: Boolean = false,
    val notes: String = "",
    val status: String = "NOT_SUBMITTED", // NOT_SUBMITTED, SUBMITTED, UNDER_REVIEW, ADDITIONAL_INFO_REQUIRED, APPROVED, REJECTED, REVOKED
    val rejectionReason: String = "",
    val adminFeedback: String = "",
    val submittedAt: Long = 0L,
    val updatedAt: Long = 0L
)

@Keep
@RtdbIgnoreExtra
data class NotificationPreferences(
    val muteAll: Boolean = false,
    val disable_friend_request: Boolean = false,
    val disable_like: Boolean = false,
    val disable_comment: Boolean = false,
    val disable_message: Boolean = false,
    val disable_group_invite: Boolean = false,
    val disable_page_update: Boolean = false,
    val disable_event_reminder: Boolean = false,
    val disable_verification_status: Boolean = false,
    val disable_monetization_eligible: Boolean = false,
    val disable_admin_announcement: Boolean = false,
    val disable_app_update: Boolean = false
)

@Keep
@RtdbIgnoreExtra
data class FeedAlgorithmConfig(
    val freshnessWeight: Double = 2.2,
    val maxSponsoredPerFetch: Int = 2,
    val enableDeduplication: Boolean = true,
    val enableDiversity: Boolean = true,
    val updatedAt: Long = 0L
)
