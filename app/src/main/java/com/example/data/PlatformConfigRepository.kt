package com.example.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.FileProvider
import com.example.core.FirebaseProvider
import com.example.core.RuntimeConfigStore
import com.example.core.safeGetValue
import com.example.fcm.NotificationPrefsLocalStore
import com.example.model.*
import com.google.firebase.database.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import retrofit2.HttpException
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

sealed interface ApkDownloadState {
    data class Downloading(val percent: Int) : ApkDownloadState
    data class ReadyToInstall(val apkFile: File, val intent: Intent) : ApkDownloadState
    data class Error(val message: String) : ApkDownloadState
}

class PlatformConfigRepository(
    private val context: Context,
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .build()
) {
    private val rtdb: FirebaseDatabase? get() = FirebaseProvider.rtdbOrNull(context)

    init {
        RuntimeConfigStore.init(context)
    }

    fun utcDayKey(nowMs: Long = System.currentTimeMillis()): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone("UTC")
        return sdf.format(Date(nowMs))
    }

    fun nextUtcResetMillis(nowMs: Long = System.currentTimeMillis()): Long {
        val dayMs = 86_400_000L
        return ((nowMs / dayMs) + 1L) * dayMs
    }

    fun observeSupabasePublicConfig(): Flow<SupabasePublicConfig> {
        val db = rtdb ?: return flowOf(RuntimeConfigStore.supabaseConfig.value)
        return callbackFlow {
            val ref = db.getReference("supabase_config_public")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val cfg = snapshot.safeGetValue<SupabasePublicConfig>()
                    if (cfg != null) {
                        RuntimeConfigStore.updateSupabaseConfig(cfg)
                        trySend(cfg)
                    } else {
                        trySend(RuntimeConfigStore.supabaseConfig.value)
                    }
                }
                override fun onCancelled(error: DatabaseError) { trySend(RuntimeConfigStore.supabaseConfig.value) }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    fun observeSplashConfig(): Flow<SplashConfig> {
        val db = rtdb ?: return flowOf(RuntimeConfigStore.splashConfig.value)
        return callbackFlow {
            val ref = db.getReference("splash_config")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val cfg = snapshot.safeGetValue<SplashConfig>() ?: SplashConfig()
                    RuntimeConfigStore.updateSplashConfig(cfg)
                    trySend(cfg)
                }
                override fun onCancelled(error: DatabaseError) { trySend(RuntimeConfigStore.splashConfig.value) }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    fun observeOnboardingConfig(): Flow<OnboardingConfig> {
        val db = rtdb ?: return flowOf(RuntimeConfigStore.onboardingConfig.value)
        return callbackFlow {
            val ref = db.getReference("onboarding_config")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val raw = snapshot.safeGetValue<OnboardingConfig>()
                    val cfg = if (raw != null && raw.slides.isNotEmpty()) raw else OnboardingConfig()
                    RuntimeConfigStore.updateOnboardingConfig(cfg)
                    trySend(cfg)
                }
                override fun onCancelled(error: DatabaseError) { trySend(RuntimeConfigStore.onboardingConfig.value) }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    fun observeAppUpdateConfig(): Flow<AppUpdateConfig> {
        val db = rtdb ?: return flowOf(AppUpdateConfig())
        return callbackFlow {
            val ref = db.getReference("app_update_config")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    trySend(snapshot.safeGetValue<AppUpdateConfig>() ?: AppUpdateConfig())
                }
                override fun onCancelled(error: DatabaseError) { trySend(AppUpdateConfig()) }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    fun observeGlobalLimits(): Flow<Map<String, UsageLimitTier>> {
        val db = rtdb ?: return flowOf(emptyMap())
        return callbackFlow {
            val ref = db.getReference("global_limits")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val map = mutableMapOf<String, UsageLimitTier>()
                    snapshot.children.forEach { child ->
                        val key = child.key ?: return@forEach
                        child.safeGetValue<UsageLimitTier>()?.let { map[key] = it.copy(tier = key) }
                    }
                    trySend(map)
                }
                override fun onCancelled(error: DatabaseError) { trySend(emptyMap()) }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    fun observeUserDailyUsage(uid: String): Flow<DailyUsageSnapshot> {
        val db = rtdb ?: return flowOf(DailyUsageSnapshot())
        if (uid.isBlank()) return flowOf(DailyUsageSnapshot())
        return callbackFlow {
            val ref = db.getReference("daily_usage/$uid/${utcDayKey()}")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    trySend(snapshot.safeGetValue<DailyUsageSnapshot>() ?: DailyUsageSnapshot())
                }
                override fun onCancelled(error: DatabaseError) { trySend(DailyUsageSnapshot()) }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    fun observeUserLimitOverride(uid: String): Flow<UsageLimitTier?> {
        val db = rtdb ?: return flowOf(null)
        if (uid.isBlank()) return flowOf(null)
        return callbackFlow {
            val ref = db.getReference("user_limits/$uid")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    trySend(snapshot.safeGetValue<UsageLimitTier>())
                }
                override fun onCancelled(error: DatabaseError) { trySend(null) }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    fun observeAllBadges(): Flow<Map<String, VerificationBadgeType>> {
        val db = rtdb ?: return flowOf(emptyMap())
        return callbackFlow {
            val ref = db.getReference("verification_badges")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val map = mutableMapOf<String, VerificationBadgeType>()
                    snapshot.children.forEach { child ->
                        val uid = child.key ?: return@forEach
                        val active = child.child("active").safeGetValue<Boolean>() ?: true
                        val typeStr = child.child("badgeType").safeGetValue<String>()
                        if (active) {
                            map[uid] = VerificationBadgeType.fromRaw(typeStr)
                        }
                    }
                    trySend(map)
                }
                override fun onCancelled(error: DatabaseError) { trySend(emptyMap()) }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    fun observeMyKycApplication(uid: String): Flow<IdentityVerificationApplication> {
        val db = rtdb ?: return flowOf(IdentityVerificationApplication())
        if (uid.isBlank()) return flowOf(IdentityVerificationApplication())
        return callbackFlow {
            val ref = db.getReference("verification_requests/$uid")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    trySend(snapshot.safeGetValue<IdentityVerificationApplication>() ?: IdentityVerificationApplication(uid = uid))
                }
                override fun onCancelled(error: DatabaseError) { trySend(IdentityVerificationApplication(uid = uid)) }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    fun observeAllKycApplications(): Flow<List<IdentityVerificationApplication>> {
        val db = rtdb ?: return flowOf(emptyList())
        return callbackFlow {
            val ref = db.getReference("verification_requests")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val list = snapshot.children.mapNotNull { it.safeGetValue<IdentityVerificationApplication>() }
                        .sortedByDescending { it.updatedAt.coerceAtLeast(it.submittedAt) }
                    trySend(list)
                }
                override fun onCancelled(error: DatabaseError) { trySend(emptyList()) }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    fun observeSponsoredPosts(): Flow<List<SponsoredPostItem>> {
        val db = rtdb ?: return flowOf(emptyList())
        return callbackFlow {
            val ref = db.getReference("sponsored_posts")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val list = snapshot.children.mapNotNull { child ->
                        child.safeGetValue<SponsoredPostItem>()?.let { s ->
                            if (s.sponsoredId.isBlank()) s.copy(sponsoredId = child.key.orEmpty()) else s
                        }
                    }.sortedByDescending { it.priority }
                    trySend(list)
                }
                override fun onCancelled(error: DatabaseError) { trySend(emptyList()) }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    fun observeAdminNotices(): Flow<List<AdminNoticeItem>> {
        val db = rtdb ?: return flowOf(emptyList())
        return callbackFlow {
            val ref = db.getReference("admin_notices")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val list = snapshot.children.mapNotNull { child ->
                        child.safeGetValue<AdminNoticeItem>()?.let { n ->
                            if (n.noticeId.isBlank()) n.copy(noticeId = child.key.orEmpty()) else n
                        }
                    }.sortedWith(compareByDescending<AdminNoticeItem> { it.pinned }.thenByDescending { it.priority })
                    trySend(list)
                }
                override fun onCancelled(error: DatabaseError) { trySend(emptyList()) }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    fun observeNotificationPrefs(uid: String): Flow<NotificationPreferences> {
        val db = rtdb ?: return flowOf(NotificationPreferences())
        if (uid.isBlank()) return flowOf(NotificationPreferences())
        return callbackFlow {
            val ref = db.getReference("notification_preferences/$uid")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val prefs = snapshot.safeGetValue<NotificationPreferences>() ?: NotificationPreferences()
                    NotificationPrefsLocalStore.savePreferences(context, uid, prefs)
                    trySend(prefs)
                }
                override fun onCancelled(error: DatabaseError) { trySend(NotificationPreferences()) }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    suspend fun saveNotificationPrefs(uid: String, prefs: NotificationPreferences): Result<Unit> = runCatching {
        val db = rtdb ?: error("Firebase unavailable")
        db.getReference("notification_preferences/$uid").setValue(prefs).await()
        NotificationPrefsLocalStore.savePreferences(context, uid, prefs)
    }

    suspend fun checkUsernameAvailable(username: String, currentUid: String): Boolean {
        val clean = username.trim().lowercase()
        if (!clean.matches(Regex("^[a-z0-9_.]{3,30}$"))) return false
        val db = rtdb ?: return true
        val owner = db.getReference("usernames/$clean").get().await().safeGetValue<String>()
        return owner == null || owner == currentUid
    }

    suspend fun skipProfileCompletion(uid: String): Result<Unit> = runCatching {
        val db = rtdb ?: error("Firebase unavailable")
        db.getReference("users/$uid/profileSkipped").setValue(true).await()
    }

    // Atomic daily limit enforcement via Backend API (with client RTDB fallback check)
    suspend fun checkAndConsumeDailyLimit(
        uid: String,
        backendApi: MeetBackendService?,
        request: ConsumeLimitRequest,
        effectiveLimits: UsageLimitTier,
        currentUsage: DailyUsageSnapshot
    ): Result<LimitExceededState?> {
        if (effectiveLimits.unlimited || !effectiveLimits.limitsEnabled) {
            return Result.success(null)
        }
        if (backendApi != null) {
            return try {
                val res = backendApi.consumeDailyLimit(request)
                if (res.allowed) {
                    Result.success(null)
                } else {
                    Result.success(
                        LimitExceededState(
                            message = res.error.ifBlank { "You have reached your daily posting limit." },
                            category = res.category.ifBlank { request.actionType },
                            used = res.used,
                            limit = res.limit,
                            remaining = res.remaining,
                            resetAtMillis = res.resetAtMillis.takeIf { it > 0L } ?: nextUtcResetMillis()
                        )
                    )
                }
            } catch (e: HttpException) {
                if (e.code() == 429) {
                    val errBody = runCatching { e.response()?.errorBody()?.string() }.getOrNull().orEmpty()
                    val json = runCatching { JSONObject(errBody) }.getOrNull()
                    Result.success(
                        LimitExceededState(
                            message = json?.optString("error")?.ifBlank { null }
                                ?: "You have reached your daily posting limit.",
                            category = json?.optString("category") ?: request.actionType,
                            used = json?.optInt("used") ?: 0,
                            limit = json?.optInt("limit") ?: 0,
                            remaining = json?.optInt("remaining") ?: 0,
                            resetAtMillis = json?.optLong("resetAtMillis")?.takeIf { it > 0L } ?: nextUtcResetMillis()
                        )
                    )
                } else {
                    // Network/server error — fall back cleanly to local check
                    Result.success(localLimitCheck(request, effectiveLimits, currentUsage))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                Result.success(localLimitCheck(request, effectiveLimits, currentUsage))
            }
        }
        return Result.success(localLimitCheck(request, effectiveLimits, currentUsage))
    }

    private fun localLimitCheck(
        req: ConsumeLimitRequest,
        limits: UsageLimitTier,
        usage: DailyUsageSnapshot
    ): LimitExceededState? {
        if (limits.unlimited || !limits.limitsEnabled) return null
        val resetAt = nextUtcResetMillis()
        if (req.imageCount > limits.maxImagesPerPost) {
            return LimitExceededState(
                message = "Maximum ${limits.maxImagesPerPost} images allowed per post.",
                category = "Images per Post",
                used = req.imageCount,
                limit = limits.maxImagesPerPost,
                remaining = 0,
                resetAtMillis = resetAt
            )
        }
        return when (req.actionType) {
            "POST" -> if (usage.totalPosts >= limits.dailyPosts) LimitExceededState(
                category = "Daily Posts",
                used = usage.totalPosts,
                limit = limits.dailyPosts,
                remaining = 0,
                resetAtMillis = resetAt
            ) else null
            "REEL" -> if (usage.reels >= limits.dailyReels) LimitExceededState(
                category = "Daily Reels",
                used = usage.reels,
                limit = limits.dailyReels,
                remaining = 0,
                resetAtMillis = resetAt
            ) else null
            "STORY" -> if (usage.stories >= limits.dailyStories) LimitExceededState(
                category = "Daily Stories",
                used = usage.stories,
                limit = limits.dailyStories,
                remaining = 0,
                resetAtMillis = resetAt
            ) else null
            else -> null
        }
    }

    // Remote Config Admin Writes
    suspend fun saveSupabasePublicConfig(
        cfg: SupabasePublicConfig,
        serviceRoleKey: String,
        backendApi: MeetBackendService?
    ): Result<Unit> = runCatching {
        if (backendApi != null && cfg.projectUrl.isNotBlank() && cfg.publishableKey.isNotBlank()) {
            runCatching {
                backendApi.saveAdminStorageConfig(
                    StorageConfigSaveRequest(cfg.projectUrl, cfg.publishableKey, serviceRoleKey)
                )
            }.onSuccess {
                RuntimeConfigStore.updateSupabaseConfig(cfg)
                return@runCatching
            }
        }
        val db = rtdb ?: error("Firebase unavailable")
        db.getReference("supabase_config_public").setValue(
            cfg.copy(updatedAt = System.currentTimeMillis())
        ).await()
        RuntimeConfigStore.updateSupabaseConfig(cfg)
    }

    suspend fun saveSplashConfig(cfg: SplashConfig): Result<Unit> = runCatching {
        val db = rtdb ?: error("Firebase unavailable")
        val updated = cfg.copy(updatedAt = System.currentTimeMillis())
        db.getReference("splash_config").setValue(updated).await()
        RuntimeConfigStore.updateSplashConfig(updated)
    }

    suspend fun saveOnboardingConfig(cfg: OnboardingConfig): Result<Unit> = runCatching {
        val db = rtdb ?: error("Firebase unavailable")
        val normalized = cfg.copy(
            slides = cfg.slides.mapIndexed { idx, s -> s.copy(order = idx + 1) },
            updatedAt = System.currentTimeMillis()
        )
        db.getReference("onboarding_config").setValue(normalized).await()
        RuntimeConfigStore.updateOnboardingConfig(normalized)
    }

    suspend fun saveTierLimit(tier: String, config: UsageLimitTier, targetUid: String? = null): Result<Unit> = runCatching {
        val db = rtdb ?: error("Firebase unavailable")
        if (!targetUid.isNullOrBlank()) {
            db.getReference("user_limits/$targetUid").setValue(config.copy(tier = tier)).await()
        } else {
            db.getReference("global_limits/$tier").setValue(config.copy(tier = tier)).await()
        }
    }

    suspend fun saveAppUpdateConfig(cfg: AppUpdateConfig, notifyUsers: Boolean, backendApi: MeetBackendService?): Result<Unit> = runCatching {
        val db = rtdb ?: error("Firebase unavailable")
        val payload = cfg.copy(updatedAt = System.currentTimeMillis())
        db.getReference("app_update_config").setValue(payload).await()
        db.getReference("app_versions/v_${payload.latestVersionCode}").setValue(payload).await()
        if (notifyUsers && backendApi != null) {
            runCatching {
                backendApi.broadcastNotification(
                    BroadcastNotificationRequest(
                        title = payload.title,
                        body = "Version ${payload.latestVersionName} is available. ${payload.changelog}".take(220),
                        type = if (payload.forceUpdate) "FORCED_UPDATE" else "APP_UPDATE",
                        deepLink = "meetsocial://update"
                    )
                )
            }
        }
    }

    suspend fun publishSponsoredPost(item: SponsoredPostItem): Result<Unit> = runCatching {
        val db = rtdb ?: error("Firebase unavailable")
        val ref = if (item.sponsoredId.isNotBlank()) {
            db.getReference("sponsored_posts/${item.sponsoredId}")
        } else {
            db.getReference("sponsored_posts").push()
        }
        val id = ref.key ?: error("No key")
        ref.setValue(item.copy(sponsoredId = id, createdAt = if (item.createdAt == 0L) System.currentTimeMillis() else item.createdAt)).await()
    }

    suspend fun deleteSponsoredPost(sponsoredId: String): Result<Unit> = runCatching {
        val db = rtdb ?: error("Firebase unavailable")
        db.getReference("sponsored_posts/$sponsoredId").removeValue().await()
    }

    suspend fun publishAdminNotice(item: AdminNoticeItem): Result<Unit> = runCatching {
        val db = rtdb ?: error("Firebase unavailable")
        val ref = if (item.noticeId.isNotBlank()) {
            db.getReference("admin_notices/${item.noticeId}")
        } else {
            db.getReference("admin_notices").push()
        }
        val id = ref.key ?: error("No key")
        ref.setValue(item.copy(noticeId = id, createdAt = if (item.createdAt == 0L) System.currentTimeMillis() else item.createdAt)).await()
    }

    suspend fun deleteAdminNotice(noticeId: String): Result<Unit> = runCatching {
        val db = rtdb ?: error("Firebase unavailable")
        db.getReference("admin_notices/$noticeId").removeValue().await()
    }

    // 5-Step KYC Submission & Admin Review
    suspend fun submitKycVerification(
        application: IdentityVerificationApplication,
        backendApi: MeetBackendService?
    ): Result<Unit> = runCatching {
        if (backendApi != null) {
            runCatching {
                backendApi.submitKycVerification(
                    VerificationSubmitRequest(
                        legalFullName = application.legalFullName,
                        dateOfBirth = application.dateOfBirth,
                        country = application.country,
                        address = application.address,
                        publicProfileName = application.publicProfileName,
                        requestedBadgeType = application.requestedBadgeType,
                        documentType = application.documentType,
                        documentFrontPath = application.documentFrontPath,
                        documentBackPath = application.documentBackPath,
                        selfiePath = application.selfiePath,
                        livenessChallenge = application.livenessChallenge,
                        biometricConsentAccepted = application.biometricConsentAccepted,
                        notes = application.notes
                    )
                )
            }.onSuccess { return@runCatching }
        }
        val db = rtdb ?: error("Firebase unavailable")
        val now = System.currentTimeMillis()
        db.getReference("verification_requests/${application.uid}").setValue(
            application.copy(status = "UNDER_REVIEW", submittedAt = now, updatedAt = now)
        ).await()
    }

    suspend fun reviewKycVerification(
        targetUid: String,
        action: String,
        badgeType: VerificationBadgeType,
        reason: String,
        backendApi: MeetBackendService?
    ): Result<Unit> = runCatching {
        if (backendApi != null) {
            runCatching {
                backendApi.reviewKycVerification(
                    VerificationReviewRequest(
                        uid = targetUid,
                        action = action,
                        badgeType = badgeType.name,
                        reason = reason
                    )
                )
            }.onSuccess { return@runCatching }
        }
        val db = rtdb ?: error("Firebase unavailable")
        val now = System.currentTimeMillis()
        when (action) {
            "APPROVE" -> {
                db.getReference("verification_requests/$targetUid").updateChildren(
                    mapOf("status" to "APPROVED", "approvedBadgeType" to badgeType.name, "adminFeedback" to reason, "updatedAt" to now)
                ).await()
                db.getReference("verification_badges/$targetUid").setValue(
                    mapOf("uid" to targetUid, "badgeType" to badgeType.name, "active" to true, "grantedAt" to now)
                ).await()
                db.getReference("users/$targetUid").updateChildren(
                    mapOf("verified" to true, "badgeType" to badgeType.name)
                ).await()
            }
            "REJECT" -> {
                db.getReference("verification_requests/$targetUid").updateChildren(
                    mapOf("status" to "REJECTED", "rejectionReason" to reason, "updatedAt" to now)
                ).await()
            }
            "REQUEST_ADDITIONAL_INFO" -> {
                db.getReference("verification_requests/$targetUid").updateChildren(
                    mapOf("status" to "ADDITIONAL_INFO_REQUIRED", "adminFeedback" to reason, "updatedAt" to now)
                ).await()
            }
            "REVOKE" -> {
                db.getReference("verification_badges/$targetUid").removeValue().await()
                db.getReference("users/$targetUid").updateChildren(
                    mapOf("verified" to false, "badgeType" to "NONE")
                ).await()
                db.getReference("verification_requests/$targetUid").updateChildren(
                    mapOf("status" to "REVOKED", "rejectionReason" to reason, "updatedAt" to now)
                ).await()
            }
        }
    }

    suspend fun getPrivateVerificationDocSignedUrl(
        objectPath: String,
        backendApi: MeetBackendService?
    ): String? = withContext(Dispatchers.IO) {
        if (objectPath.isBlank() || backendApi == null) return@withContext null
        runCatching {
            backendApi.getSignedUrl(
                SignedUrlRequest(bucket = SupabaseBuckets.IDENTITY_VERIFICATION_DOCS, objectPath = objectPath)
            ).signedUrl
        }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    // Secure APK Download + SHA-256 + Package Signing Certificate Check
    fun downloadAndPrepareApkInstall(update: AppUpdateConfig): Flow<ApkDownloadState> = flow {
        val url = update.downloadUrl.trim()
        if (!url.startsWith("https://")) {
            emit(ApkDownloadState.Error("Update URL must use HTTPS."))
            return@flow
        }
        emit(ApkDownloadState.Downloading(5))
        val updatesDir = File(context.filesDir, "updates").apply { mkdirs() }
        val targetApk = File(updatesDir, "meet_update_v${update.latestVersionCode}.apk")

        val request = Request.Builder().url(url).get().build()
        httpClient.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) {
                emit(ApkDownloadState.Error("Failed to download update (HTTP ${resp.code})."))
                return@flow
            }
            val body = resp.body ?: run {
                emit(ApkDownloadState.Error("Empty APK download response."))
                return@flow
            }
            val totalBytes = body.contentLength()
            var downloaded = 0L
            val digest = MessageDigest.getInstance("SHA-256")
            FileOutputStream(targetApk).use { out ->
                body.byteStream().use { input ->
                    val buffer = ByteArray(16 * 1024)
                    var read: Int
                    while (input.read(buffer).also { read = it } != -1) {
                        out.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                        downloaded += read
                        if (totalBytes > 0) {
                            val pct = ((downloaded * 90) / totalBytes).toInt().coerceIn(5, 95)
                            emit(ApkDownloadState.Downloading(pct))
                        }
                    }
                }
            }
            val actualSha256 = digest.digest().joinToString("") { "%02x".format(it) }
            if (update.sha256Checksum.isNotBlank() &&
                !update.sha256Checksum.equals(actualSha256, ignoreCase = true)
            ) {
                targetApk.delete()
                emit(ApkDownloadState.Error("APK SHA-256 verification failed. Download aborted."))
                return@flow
            }
        }

        // Verify package name & signing certificate match installed app before opening installer
        val sigOk = verifyApkPackageSignature(targetApk)
        if (!sigOk) {
            targetApk.delete()
            emit(ApkDownloadState.Error("APK signature mismatch with installed Meet Social Media."))
            return@flow
        }

        val apkUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            targetApk
        )
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        emit(ApkDownloadState.Downloading(100))
        emit(ApkDownloadState.ReadyToInstall(targetApk, installIntent))
    }.flowOn(Dispatchers.IO)

    @Suppress("DEPRECATION")
    private fun verifyApkPackageSignature(apkFile: File): Boolean {
        return try {
            val pm = context.packageManager
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                PackageManager.GET_SIGNING_CERTIFICATES
            } else {
                PackageManager.GET_SIGNATURES
            }
            val archiveInfo = pm.getPackageArchiveInfo(apkFile.absolutePath, flags) ?: return false
            if (archiveInfo.packageName != context.packageName) return false
            val installedInfo = pm.getPackageInfo(context.packageName, flags)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val archiveSigs = archiveInfo.signingInfo?.apkContentsSigners?.map { it.toCharsString() }?.toSet().orEmpty()
                val installedSigs = installedInfo.signingInfo?.apkContentsSigners?.map { it.toCharsString() }?.toSet().orEmpty()
                archiveSigs.isNotEmpty() && archiveSigs == installedSigs
            } else {
                val archiveSigs = archiveInfo.signatures?.map { it.toCharsString() }?.toSet().orEmpty()
                val installedSigs = installedInfo.signatures?.map { it.toCharsString() }?.toSet().orEmpty()
                archiveSigs.isNotEmpty() && archiveSigs == installedSigs
            }
        } catch (_: Exception) {
            false
        }
    }

    suspend fun markFeedSeen(postIds: List<String>, backendApi: MeetBackendService?) {
        if (postIds.isEmpty()) return
        runCatching { backendApi?.markFeedSeen(FeedSeenRequest(postIds)) }
    }

    suspend fun recordFeedImpression(itemId: String, itemType: String, backendApi: MeetBackendService?) {
        if (itemId.isBlank()) return
        runCatching { backendApi?.recordFeedImpression(FeedImpressionRequest(itemId, itemType)) }
    }

    fun observePushProviderConfig(): Flow<PushProviderConfig> {
        val db = rtdb ?: return flowOf(PushProviderConfig())
        return callbackFlow {
            val ref = db.getReference("push_provider_config")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    trySend(snapshot.safeGetValue<PushProviderConfig>() ?: PushProviderConfig())
                }
                override fun onCancelled(error: DatabaseError) { trySend(PushProviderConfig()) }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    fun observePushDeliveryLogs(): Flow<List<PushDeliveryLog>> {
        val db = rtdb ?: return flowOf(emptyList())
        return callbackFlow {
            val ref = db.getReference("push_delivery_logs").limitToLast(40)
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val items = snapshot.children.mapNotNull { it.safeGetValue<PushDeliveryLog>() }
                        .sortedByDescending { it.createdAt }
                    trySend(items)
                }
                override fun onCancelled(error: DatabaseError) { trySend(emptyList()) }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    fun observeReelViewSettings(): Flow<ReelViewSettings> {
        val db = rtdb ?: return flowOf(ReelViewSettings())
        return callbackFlow {
            val ref = db.getReference("reel_view_settings")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    trySend(snapshot.safeGetValue<ReelViewSettings>() ?: ReelViewSettings())
                }
                override fun onCancelled(error: DatabaseError) { trySend(ReelViewSettings()) }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    fun observeCrashReports(): Flow<List<CrashReportItem>> {
        val db = rtdb ?: return flowOf(emptyList())
        return callbackFlow {
            val ref = db.getReference("crash_reports").limitToLast(40)
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val items = snapshot.children.mapNotNull { it.safeGetValue<CrashReportItem>() }
                        .sortedByDescending { it.createdAt }
                    trySend(items)
                }
                override fun onCancelled(error: DatabaseError) { trySend(emptyList()) }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }

    fun observePerformanceMetrics(): Flow<List<PerformanceMetricItem>> {
        val db = rtdb ?: return flowOf(emptyList())
        return callbackFlow {
            val ref = db.getReference("performance_metrics").limitToLast(50)
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val items = snapshot.children.mapNotNull { it.safeGetValue<PerformanceMetricItem>() }
                        .sortedByDescending { it.createdAt }
                    trySend(items)
                }
                override fun onCancelled(error: DatabaseError) { trySend(emptyList()) }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }
    }
}
