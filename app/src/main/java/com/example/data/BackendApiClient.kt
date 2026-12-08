package com.example.data

import com.example.BuildConfig
import com.example.core.FirebaseProvider
import com.google.firebase.auth.FirebaseAuth
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.tasks.await
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path

@JsonClass(generateAdapter = true)
data class EligibilityResponse(
    val eligible: Boolean = false,
    val rules: EligibilityRulesDto = EligibilityRulesDto(),
    val metrics: EligibilityMetricsDto = EligibilityMetricsDto(),
    val creatorAccount: CreatorAccountDto = CreatorAccountDto()
)

@JsonClass(generateAdapter = true)
data class EligibilityRulesDto(
    val minFollowers: Int = 1000,
    val minViews: Long = 10000L,
    val minWatchTimeMinutes: Long = 600L,
    val minAccountAgeDays: Int = 30,
    val minWithdrawalAmountInr: Double = 500.0,
    val creatorSharePercent: Int = 55
)

@JsonClass(generateAdapter = true)
data class EligibilityMetricsDto(
    val followersCount: Int = 0,
    val totalViews: Long = 0L,
    val totalWatchMinutes: Long = 0L,
    val accountAgeDays: Int = 0,
    val policyCompliant: Boolean = true,
    val country: String = "IN"
)

@JsonClass(generateAdapter = true)
data class CreatorAccountDto(
    val monetizationEnabled: Boolean = false,
    val availableBalance: Double = 0.0,
    val pendingBalance: Double = 0.0,
    val withdrawnBalance: Double = 0.0,
    val lifetimeEarnings: Double = 0.0
)

@JsonClass(generateAdapter = true)
data class WithdrawalApiRequest(
    val amountInr: Double,
    val method: String,
    val accountDetails: Map<String, String>
)

@JsonClass(generateAdapter = true)
data class CreateOrderRequest(
    val purpose: String,
    val targetId: String,
    val amountInr: Double
)

@JsonClass(generateAdapter = true)
data class CreateOrderResponse(
    val orderId: String = "",
    val amountPaise: Long = 0L,
    val currency: String = "INR",
    val keyId: String = ""
)

@JsonClass(generateAdapter = true)
data class ReelViewRequest(val watchedMs: Long)

@JsonClass(generateAdapter = true)
data class ReelViewResponse(
    val counted: Boolean = false,
    val reason: String = "",
    val views: Long = 0L
)

@JsonClass(generateAdapter = true)
data class TelemetryEventRequest(
    val category: String,
    val name: String,
    val durationMs: Long = 0L,
    val success: Boolean = true,
    val detail: String = "",
    val appVersion: String = ""
)

@JsonClass(generateAdapter = true)
data class CrashReportRequest(
    val screen: String,
    val exceptionType: String,
    val message: String,
    val stackTrace: String,
    val appVersion: String = "",
    val deviceModel: String = ""
)

@JsonClass(generateAdapter = true)
data class PushProviderConfigDto(
    val activeProvider: String = "FIREBASE",
    val oneSignalAppId: String = "",
    val oneSignalRestApiKey: String = "",
    val hasOneSignalRestKey: Boolean = false,
    val updatedAt: Long = 0L
)

@JsonClass(generateAdapter = true)
data class ReelViewSettingsDto(
    val minWatchMs: Long = 3000L,
    val cooldownHours: Int = 12,
    val rateLimitPerMinute: Int = 20,
    val updatedAt: Long = 0L
)

@JsonClass(generateAdapter = true)
data class AdEventRequest(val eventType: String)

@JsonClass(generateAdapter = true)
data class NotificationDispatchRequest(
    val targetUid: String,
    val title: String,
    val body: String,
    val deepLink: String?,
    val type: String,
    val notificationId: String? = null
)

@JsonClass(generateAdapter = true)
data class SignedUploadUrlRequest(
    val bucket: String,
    val objectPath: String
)

@JsonClass(generateAdapter = true)
data class SignedUploadUrlResponse(
    val signedUploadUrl: String = "",
    val token: String = "",
    val publicUrl: String = ""
)

@JsonClass(generateAdapter = true)
data class SignedUrlRequest(
    val bucket: String,
    val objectPath: String,
    val expiresInSeconds: Int = 3600
)

@JsonClass(generateAdapter = true)
data class SignedUrlResponse(val signedUrl: String = "")

@JsonClass(generateAdapter = true)
data class ConsumeLimitRequest(
    val actionType: String = "POST",
    val postSubType: String = "TEXT",
    val isScheduled: Boolean = false,
    val imageCount: Int = 0,
    val mediaCount: Int = 0,
    val mediaSizeMb: Int = 0,
    val durationSeconds: Int = 0
)

@JsonClass(generateAdapter = true)
data class ConsumeLimitResponse(
    val allowed: Boolean = true,
    val unlimited: Boolean = false,
    val error: String = "",
    val category: String = "",
    val used: Int = 0,
    val limit: Int = 0,
    val remaining: Int = 0,
    val resetAtMillis: Long = 0L
)

@JsonClass(generateAdapter = true)
data class VerificationSubmitRequest(
    val legalFullName: String,
    val dateOfBirth: String,
    val country: String,
    val address: String,
    val publicProfileName: String,
    val requestedBadgeType: String,
    val documentType: String,
    val documentFrontPath: String,
    val documentBackPath: String = "",
    val selfiePath: String,
    val livenessChallenge: String = "HEAD_TURN_AND_SMILE",
    val biometricConsentAccepted: Boolean = true,
    val notes: String = ""
)

@JsonClass(generateAdapter = true)
data class VerificationReviewRequest(
    val uid: String,
    val action: String, // APPROVE, REJECT, REQUEST_ADDITIONAL_INFO, REVOKE
    val badgeType: String = "BLUE",
    val reason: String = ""
)

@JsonClass(generateAdapter = true)
data class StorageConfigSaveRequest(
    val projectUrl: String,
    val publishableKey: String,
    val serviceRoleKey: String = ""
)

@JsonClass(generateAdapter = true)
data class BroadcastNotificationRequest(
    val title: String,
    val body: String,
    val type: String = "ADMIN_ANNOUNCEMENT",
    val deepLink: String = ""
)

@JsonClass(generateAdapter = true)
data class FeedSeenRequest(val postIds: List<String>)

@JsonClass(generateAdapter = true)
data class FeedImpressionRequest(val itemId: String, val itemType: String)

@JsonClass(generateAdapter = true)
data class RankedFeedResponseDto(
    val items: List<com.example.model.PostItem> = emptyList(),
    val sponsoredPosts: List<com.example.model.SponsoredPostItem> = emptyList(),
    val adminNotices: List<com.example.model.AdminNoticeItem> = emptyList(),
    val nextCursor: Long? = null,
    val cacheHit: Boolean = false,
    val queryTimeMs: Long = 0L
)

@JsonClass(generateAdapter = true)
data class SystemMetricsResponseDto(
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
    val storageUsageMb: Double = 0.0
)

interface MeetBackendService {
    @GET("/api/monetization/eligibility")
    suspend fun getCreatorEligibility(): EligibilityResponse

    @POST("/api/monetization/withdrawals/request")
    suspend fun requestWithdrawal(@Body body: WithdrawalApiRequest): Map<String, Any>

    @POST("/api/payments/create-order")
    suspend fun createPaymentOrder(@Body body: CreateOrderRequest): CreateOrderResponse

    @POST("/api/reels/{reelId}/view")
    suspend fun trackValidatedReelView(@Path("reelId") reelId: String, @Body body: ReelViewRequest): ReelViewResponse

    @POST("/api/telemetry/client-event")
    suspend fun recordTelemetryEvent(@Body body: TelemetryEventRequest): Map<String, Any>

    @POST("/api/telemetry/crash")
    suspend fun reportClientCrash(@Body body: CrashReportRequest): Map<String, Any>

    @GET("/api/admin/push/config")
    suspend fun getPushProviderConfig(): PushProviderConfigDto

    @POST("/api/admin/push/config")
    suspend fun savePushProviderConfig(@Body body: PushProviderConfigDto): Map<String, Any>

    @POST("/api/admin/push/test")
    suspend fun sendTestPush(@Body body: Map<String, String> = emptyMap()): Map<String, Any>

    @GET("/api/admin/reels/view-settings")
    suspend fun getReelViewSettings(): ReelViewSettingsDto

    @POST("/api/admin/reels/view-settings")
    suspend fun saveReelViewSettings(@Body body: ReelViewSettingsDto): Map<String, Any>

    @POST("/api/ads/{adId}/event")
    suspend fun recordAdEvent(@Path("adId") adId: String, @Body body: AdEventRequest): Map<String, Any>

    @POST("/api/notifications/dispatch")
    suspend fun dispatchNotification(@Body body: NotificationDispatchRequest): Map<String, Any>

    @POST("/api/admin/notifications/broadcast")
    suspend fun broadcastNotification(@Body body: BroadcastNotificationRequest): Map<String, Any>

    @POST("/api/storage/signed-upload-url")
    suspend fun getSignedUploadUrl(@Body body: SignedUploadUrlRequest): SignedUploadUrlResponse

    @POST("/api/storage/signed-url")
    suspend fun getSignedUrl(@Body body: SignedUrlRequest): SignedUrlResponse

    @POST("/api/admin/storage/config")
    suspend fun saveAdminStorageConfig(@Body body: StorageConfigSaveRequest): Map<String, Any>

    @POST("/api/limits/consume")
    suspend fun consumeDailyLimit(@Body body: ConsumeLimitRequest): ConsumeLimitResponse

    @POST("/api/verification/submit")
    suspend fun submitKycVerification(@Body body: VerificationSubmitRequest): Map<String, Any>

    @POST("/api/verification/review")
    suspend fun reviewKycVerification(@Body body: VerificationReviewRequest): Map<String, Any>

    @GET("/api/feed")
    suspend fun getRankedFeed(
        @retrofit2.http.Query("cursor") cursor: Long? = null,
        @retrofit2.http.Query("limit") limit: Int = 20,
        @retrofit2.http.Query("excludeSeen") excludeSeen: Boolean = true
    ): RankedFeedResponseDto

    @POST("/api/feed/seen")
    suspend fun markFeedSeen(@Body body: FeedSeenRequest): Map<String, Any>

    @POST("/api/feed/impression")
    suspend fun recordFeedImpression(@Body body: FeedImpressionRequest): Map<String, Any>

    @GET("/api/admin/metrics")
    suspend fun getSystemMetrics(): SystemMetricsResponseDto

    @POST("/api/admin/metrics/cache-clear")
    suspend fun clearServerCache(): Map<String, Any>
}

object BackendApiClient {
    fun createService(auth: FirebaseAuth?): MeetBackendService? {
        if (!FirebaseProvider.isBackendConfigured()) return null
        val baseUrl = BuildConfig.BACKEND_API_BASE_URL.trimEnd('/') + "/"
        val authInterceptor = Interceptor { chain ->
            val token = try {
                auth?.currentUser?.getIdToken(false)?.let { task ->
                    com.google.android.gms.tasks.Tasks.await(task, 5, java.util.concurrent.TimeUnit.SECONDS)?.token
                }
            } catch (_: Exception) {
                null
            }
            val req = chain.request().newBuilder().apply {
                if (!token.isNullOrBlank()) {
                    addHeader("Authorization", "Bearer $token")
                }
            }.build()
            chain.proceed(req)
        }
        val okHttp = OkHttpClient.Builder()
            .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(20, java.util.concurrent.TimeUnit.SECONDS)
            .writeTimeout(20, java.util.concurrent.TimeUnit.SECONDS)
            .callTimeout(25, java.util.concurrent.TimeUnit.SECONDS)
            .addInterceptor(authInterceptor)
            .build()
        val moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
        return Retrofit.Builder()
            .baseUrl(baseUrl)
            .client(okHttp)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(MeetBackendService::class.java)
    }
}
