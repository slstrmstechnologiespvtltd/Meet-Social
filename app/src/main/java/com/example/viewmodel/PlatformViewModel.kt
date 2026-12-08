package com.example.viewmodel

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.core.FirebaseProvider
import com.example.core.RuntimeConfigStore
import com.example.data.*
import com.example.model.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

data class PushActionFeedback(
    val isError: Boolean,
    val message: String,
    val timestamp: Long = System.currentTimeMillis()
)

class PlatformViewModel(
    private val configRepo: PlatformConfigRepository,
    private val storage: SupabaseStorageRepository,
    private val backendApi: MeetBackendService?,
    val currentUserId: String,
    private val edgePushClient: SupabaseEdgePushClient = SupabaseEdgePushClient()
) : ViewModel() {

    val supabaseConfig: StateFlow<SupabasePublicConfig> = configRepo.observeSupabasePublicConfig()
        .catch { emit(RuntimeConfigStore.supabaseConfig.value) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), RuntimeConfigStore.supabaseConfig.value)

    val splashConfig: StateFlow<SplashConfig> = configRepo.observeSplashConfig()
        .catch { emit(RuntimeConfigStore.splashConfig.value) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), RuntimeConfigStore.splashConfig.value)

    val onboardingConfig: StateFlow<OnboardingConfig> = configRepo.observeOnboardingConfig()
        .catch { emit(RuntimeConfigStore.onboardingConfig.value) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), RuntimeConfigStore.onboardingConfig.value)

    val appUpdateConfig: StateFlow<AppUpdateConfig> = configRepo.observeAppUpdateConfig()
        .catch { emit(AppUpdateConfig()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), AppUpdateConfig())

    val globalLimits: StateFlow<Map<String, UsageLimitTier>> = configRepo.observeGlobalLimits()
        .catch { emit(emptyMap()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyMap())

    val userLimitOverride: StateFlow<UsageLimitTier?> = configRepo.observeUserLimitOverride(currentUserId)
        .catch { emit(null) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), null)

    val dailyUsage: StateFlow<DailyUsageSnapshot> = configRepo.observeUserDailyUsage(currentUserId)
        .catch { emit(DailyUsageSnapshot()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), DailyUsageSnapshot())

    val userBadgesMap: StateFlow<Map<String, VerificationBadgeType>> = configRepo.observeAllBadges()
        .catch { emit(emptyMap()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyMap())

    val myKycApplication: StateFlow<IdentityVerificationApplication> = configRepo.observeMyKycApplication(currentUserId)
        .catch { emit(IdentityVerificationApplication(uid = currentUserId)) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), IdentityVerificationApplication(uid = currentUserId))

    val allKycApplications: StateFlow<List<IdentityVerificationApplication>> = configRepo.observeAllKycApplications()
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val sponsoredPosts: StateFlow<List<SponsoredPostItem>> = configRepo.observeSponsoredPosts()
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val adminNotices: StateFlow<List<AdminNoticeItem>> = configRepo.observeAdminNotices()
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val notificationPrefs: StateFlow<NotificationPreferences> = configRepo.observeNotificationPrefs(currentUserId)
        .catch { emit(NotificationPreferences()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), NotificationPreferences())

    private val _edgePushConfig = MutableStateFlow<PushProviderConfig?>(null)
    val edgePushLoaded: StateFlow<Boolean> = _edgePushConfig
        .map { it != null }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), false)

    private val _edgePushLogs = MutableStateFlow<List<PushDeliveryLog>>(emptyList())

    private val _pushLoading = MutableStateFlow(false)
    val pushLoading: StateFlow<Boolean> = _pushLoading.asStateFlow()

    private val _pushSaving = MutableStateFlow(false)
    val pushSaving: StateFlow<Boolean> = _pushSaving.asStateFlow()

    private val _pushTesting = MutableStateFlow(false)
    val pushTesting: StateFlow<Boolean> = _pushTesting.asStateFlow()

    private val _pushFeedback = MutableStateFlow<PushActionFeedback?>(null)
    val pushFeedback: StateFlow<PushActionFeedback?> = _pushFeedback.asStateFlow()

    val pushProviderConfig: StateFlow<PushProviderConfig> = combine(
        configRepo.observePushProviderConfig().catch { emit(PushProviderConfig()) },
        _edgePushConfig
    ) { rtdbCfg, edgeCfg ->
        when {
            edgeCfg == null -> rtdbCfg
            rtdbCfg.updatedAt > edgeCfg.updatedAt -> {
                val active = if (rtdbCfg.activeProvider == "ONESIGNAL") "ONESIGNAL" else "FIREBASE"
                rtdbCfg.copy(
                    activeProvider = active,
                    firebaseEnabled = active == "FIREBASE",
                    oneSignalEnabled = active == "ONESIGNAL",
                    hasOneSignalSecret = edgeCfg.hasOneSignalSecret,
                    oneSignalSecretSource = edgeCfg.oneSignalSecretSource,
                    hasFirebaseServiceAccount = edgeCfg.hasFirebaseServiceAccount,
                    updatedByEmail = edgeCfg.updatedByEmail
                )
            }
            else -> edgeCfg
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), PushProviderConfig())

    val pushDeliveryLogs: StateFlow<List<PushDeliveryLog>> = combine(
        configRepo.observePushDeliveryLogs().catch { emit(emptyList()) },
        _edgePushLogs
    ) { rtdbLogs, edgeLogs ->
        (edgeLogs + rtdbLogs)
            .distinctBy { log ->
                log.id.ifBlank { "${log.provider}_${log.createdAt}_${log.type}_${log.status}" }
            }
            .sortedByDescending { it.createdAt }
            .take(30)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val reelViewSettings: StateFlow<ReelViewSettings> = configRepo.observeReelViewSettings()
        .catch { emit(ReelViewSettings()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), ReelViewSettings())

    val crashReports: StateFlow<List<CrashReportItem>> = configRepo.observeCrashReports()
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val performanceMetrics: StateFlow<List<PerformanceMetricItem>> = configRepo.observePerformanceMetrics()
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    private val _limitExceeded = MutableStateFlow<LimitExceededState?>(null)
    val limitExceeded: StateFlow<LimitExceededState?> = _limitExceeded.asStateFlow()

    private val _apkDownloadState = MutableStateFlow<ApkDownloadState?>(null)
    val apkDownloadState: StateFlow<ApkDownloadState?> = _apkDownloadState.asStateFlow()

    private val _updateDismissed = MutableStateFlow(false)
    val updateDismissed: StateFlow<Boolean> = _updateDismissed.asStateFlow()

    private val _storageTestStatus = MutableStateFlow<SupabaseConnectionStatus?>(null)
    val storageTestStatus: StateFlow<SupabaseConnectionStatus?> = _storageTestStatus.asStateFlow()

    private val _platformMessage = MutableStateFlow<String?>(null)
    val platformMessage: StateFlow<String?> = _platformMessage.asStateFlow()

    private val _kycUploading = MutableStateFlow(false)
    val kycUploading: StateFlow<Boolean> = _kycUploading.asStateFlow()

    private val sessionSeenPostIds = mutableSetOf<String>()

    fun clearPlatformMessage() { _platformMessage.value = null }
    fun dismissLimitDialog() { _limitExceeded.value = null }
    fun dismissOptionalUpdate() { _updateDismissed.value = true }
    fun showUpdateDialogIfAvailable() { _updateDismissed.value = false }
    fun clearApkDownloadState() { _apkDownloadState.value = null }

    fun effectiveLimitsFor(profile: UserProfile?): UsageLimitTier {
        val badge = VerificationBadgeType.fromRaw(profile?.badgeType, profile?.verified == true)
        val tier = when {
            badge == VerificationBadgeType.BUSINESS || profile?.accountType == "BUSINESS" -> "BUSINESS"
            badge == VerificationBadgeType.GOLD -> "PREMIUM"
            profile?.isCreator == true -> "CREATOR"
            badge == VerificationBadgeType.BLUE || badge == VerificationBadgeType.OFFICIAL -> "VERIFIED"
            else -> "NORMAL"
        }
        val base = globalLimits.value[tier] ?: UsageLimitTier(tier = tier)
        return userLimitOverride.value ?: base
    }

    fun shouldShowUpdateDialog(update: AppUpdateConfig): Boolean {
        val now = System.currentTimeMillis()
        val targeted = update.targetUids.isEmpty() || update.targetUids.contains(currentUserId)
        val scheduled = update.scheduledAt <= now
        val available = update.enabled && update.latestVersionCode > BuildConfig.VERSION_CODE && targeted && scheduled
        val forced = update.forceUpdate || BuildConfig.VERSION_CODE < update.minSupportedVersionCode
        return available && (forced || !_updateDismissed.value)
    }

    fun startApkUpdateDownload(update: AppUpdateConfig) {
        viewModelScope.launch {
            configRepo.downloadAndPrepareApkInstall(update).collect { state ->
                _apkDownloadState.value = state
            }
        }
    }

    suspend fun verifyAndConsumeLimit(
        profile: UserProfile?,
        request: ConsumeLimitRequest
    ): Boolean {
        val effective = effectiveLimitsFor(profile)
        val result = configRepo.checkAndConsumeDailyLimit(
            uid = currentUserId,
            backendApi = backendApi,
            request = request,
            effectiveLimits = effective,
            currentUsage = dailyUsage.value
        ).getOrNull()
        if (result != null) {
            _limitExceeded.value = result
            return false
        }
        return true
    }

    fun markPostsSeenInSession(postIds: List<String>) {
        val unseen = postIds.filter { it.isNotBlank() && sessionSeenPostIds.add(it) }
        if (unseen.isNotEmpty()) {
            viewModelScope.launch {
                configRepo.markFeedSeen(unseen, backendApi)
            }
        }
    }

    fun recordImpression(itemId: String, itemType: String) {
        viewModelScope.launch {
            configRepo.recordFeedImpression(itemId, itemType, backendApi)
        }
    }

    fun isPostSeenInSession(postId: String): Boolean = sessionSeenPostIds.contains(postId)

    fun testRemoteSupabase(url: String, key: String) {
        viewModelScope.launch {
            _storageTestStatus.value = storage.testConnection(overrideUrl = url, overrideKey = key)
        }
    }

    fun saveRemoteSupabaseConfig(url: String, key: String, serviceRoleKey: String) {
        viewModelScope.launch {
            val cfg = SupabasePublicConfig(
                projectUrl = url.trim().trimEnd('/'),
                publishableKey = key.trim(),
                healthStatus = "TESTING"
            )
            configRepo.saveSupabasePublicConfig(cfg, serviceRoleKey, backendApi)
                .onSuccess {
                    _storageTestStatus.value = storage.testConnection(overrideUrl = cfg.projectUrl, overrideKey = cfg.publishableKey)
                    _platformMessage.value = "Remote Supabase configuration updated across app"
                }
                .onFailure { _platformMessage.value = it.localizedMessage ?: "Failed to save storage config" }
        }
    }

    fun saveSplashConfig(cfg: SplashConfig) {
        viewModelScope.launch {
            configRepo.saveSplashConfig(cfg)
                .onSuccess { _platformMessage.value = "Splash screen settings saved" }
                .onFailure { _platformMessage.value = it.localizedMessage }
        }
    }

    fun saveOnboardingConfig(cfg: OnboardingConfig) {
        viewModelScope.launch {
            configRepo.saveOnboardingConfig(cfg)
                .onSuccess { _platformMessage.value = "Onboarding slides updated" }
                .onFailure { _platformMessage.value = it.localizedMessage }
        }
    }

    fun saveTierLimit(tier: String, config: UsageLimitTier, targetUid: String? = null) {
        viewModelScope.launch {
            configRepo.saveTierLimit(tier, config, targetUid)
                .onSuccess { _platformMessage.value = "Saved ${targetUid ?: tier} posting limits" }
                .onFailure { _platformMessage.value = it.localizedMessage }
        }
    }

    fun publishAppUpdate(cfg: AppUpdateConfig, notifyUsers: Boolean) {
        viewModelScope.launch {
            configRepo.saveAppUpdateConfig(cfg, notifyUsers, backendApi)
                .onSuccess { _platformMessage.value = "App update v${cfg.latestVersionName} published" }
                .onFailure { _platformMessage.value = it.localizedMessage }
        }
    }

    fun saveSponsoredPost(item: SponsoredPostItem) {
        viewModelScope.launch {
            configRepo.publishSponsoredPost(item)
                .onSuccess { _platformMessage.value = "Sponsored post saved" }
                .onFailure { _platformMessage.value = it.localizedMessage }
        }
    }

    fun deleteSponsoredPost(id: String) {
        viewModelScope.launch { configRepo.deleteSponsoredPost(id) }
    }

    fun saveAdminNotice(item: AdminNoticeItem) {
        viewModelScope.launch {
            configRepo.publishAdminNotice(item)
                .onSuccess { _platformMessage.value = "Admin notice published" }
                .onFailure { _platformMessage.value = it.localizedMessage }
        }
    }

    fun deleteAdminNotice(id: String) {
        viewModelScope.launch { configRepo.deleteAdminNotice(id) }
    }

    fun broadcastFcmNotice(title: String, body: String, type: String) {
        viewModelScope.launch {
            if (backendApi == null) {
                _platformMessage.value = "Backend URL not configured for FCM broadcast"
                return@launch
            }
            runCatching {
                backendApi.broadcastNotification(BroadcastNotificationRequest(title = title, body = body, type = type))
            }.onSuccess {
                _platformMessage.value = "FCM notification broadcast sent"
            }.onFailure {
                _platformMessage.value = it.localizedMessage ?: "Failed to broadcast FCM"
            }
        }
    }

    fun submitKycApplication(
        legalName: String,
        dob: String,
        country: String,
        address: String,
        publicName: String,
        requestedBadge: VerificationBadgeType,
        docType: String,
        docFrontUri: Uri?,
        docBackUri: Uri?,
        selfieUri: Uri?,
        livenessChallenge: String,
        consentAccepted: Boolean,
        notes: String
    ) {
        viewModelScope.launch {
            if (docFrontUri == null || selfieUri == null) {
                _platformMessage.value = "Please upload your identity document and complete the live selfie."
                return@launch
            }
            if (!consentAccepted) {
                _platformMessage.value = "Biometric verification consent is required."
                return@launch
            }
            _kycUploading.value = true
            var frontPath = ""
            var backPath = ""
            var selfiePath = ""
            var failed = false

            storage.uploadMedia(SupabaseBuckets.IDENTITY_VERIFICATION_DOCS, currentUserId, docFrontUri, false, backendApi).collect { s ->
                if (s is UploadProgressState.Success) frontPath = s.objectPath
                if (s is UploadProgressState.Error) { _platformMessage.value = s.message; failed = true }
            }
            if (failed || frontPath.isBlank()) { _kycUploading.value = false; return@launch }

            if (docBackUri != null) {
                storage.uploadMedia(SupabaseBuckets.IDENTITY_VERIFICATION_DOCS, currentUserId, docBackUri, false, backendApi).collect { s ->
                    if (s is UploadProgressState.Success) backPath = s.objectPath
                    if (s is UploadProgressState.Error) { _platformMessage.value = s.message; failed = true }
                }
                if (failed) { _kycUploading.value = false; return@launch }
            }

            storage.uploadMedia(SupabaseBuckets.IDENTITY_VERIFICATION_DOCS, currentUserId, selfieUri, false, backendApi).collect { s ->
                if (s is UploadProgressState.Success) selfiePath = s.objectPath
                if (s is UploadProgressState.Error) { _platformMessage.value = s.message; failed = true }
            }
            if (failed || selfiePath.isBlank()) { _kycUploading.value = false; return@launch }

            val app = IdentityVerificationApplication(
                uid = currentUserId,
                legalFullName = legalName.trim(),
                dateOfBirth = dob.trim(),
                country = country.trim(),
                address = address.trim(),
                publicProfileName = publicName.trim(),
                requestedBadgeType = requestedBadge.name,
                documentType = docType,
                documentFrontPath = frontPath,
                documentBackPath = backPath,
                selfiePath = selfiePath,
                livenessChallenge = livenessChallenge,
                biometricConsentAccepted = true,
                notes = notes.trim()
            )
            configRepo.submitKycVerification(app, backendApi)
                .onSuccess { _platformMessage.value = "Identity verification submitted for secure review!" }
                .onFailure { _platformMessage.value = it.localizedMessage ?: "Submission failed" }
            _kycUploading.value = false
        }
    }

    fun reviewKycApplication(targetUid: String, action: String, badgeType: VerificationBadgeType, reason: String) {
        viewModelScope.launch {
            configRepo.reviewKycVerification(targetUid, action, badgeType, reason, backendApi)
                .onSuccess { _platformMessage.value = "Verification decision ($action) applied" }
                .onFailure { _platformMessage.value = it.localizedMessage ?: "Review action failed" }
        }
    }

    suspend fun getSignedKycPreviewUrl(objectPath: String): String? =
        configRepo.getPrivateVerificationDocSignedUrl(objectPath, backendApi)

    fun saveNotificationPrefs(prefs: NotificationPreferences) {
        viewModelScope.launch {
            configRepo.saveNotificationPrefs(currentUserId, prefs)
                .onSuccess { _platformMessage.value = "Notification preferences saved" }
        }
    }

    suspend fun checkUsernameAvailable(username: String): Boolean =
        configRepo.checkUsernameAvailable(username, currentUserId)

    fun skipProfileCompletion() {
        viewModelScope.launch { configRepo.skipProfileCompletion(currentUserId) }
    }

    fun clearPushFeedback() {
        _pushFeedback.value = null
    }

    fun loadPushProviderState(silent: Boolean = false) {
        viewModelScope.launch {
            if (!silent) _pushLoading.value = true
            edgePushClient.fetchPushProviderState()
                .onSuccess { state ->
                    _edgePushConfig.value = state.config
                    _edgePushLogs.value = state.logs
                    if (!silent && _pushFeedback.value?.isError == true) {
                        _pushFeedback.value = null
                    }
                }
                .onFailure { err ->
                    if (!silent) {
                        val msg = err.localizedMessage ?: "Failed to load push provider settings"
                        _pushFeedback.value = PushActionFeedback(isError = true, message = msg)
                    }
                }
            if (!silent) _pushLoading.value = false
        }
    }

    fun savePushProviderConfig(
        activeProvider: String,
        oneSignalAppId: String,
        oneSignalRestApiKey: String,
        onConfirmed: () -> Unit = {}
    ) {
        viewModelScope.launch {
            _pushSaving.value = true
            _pushFeedback.value = null

            val edgeResult = edgePushClient.updatePushProvider(
                activeProvider = activeProvider,
                oneSignalAppId = oneSignalAppId,
                oneSignalRestApiKey = oneSignalRestApiKey
            )
            edgeResult.onSuccess { confirmed ->
                _edgePushConfig.value = confirmed.config
                if (confirmed.logs.isNotEmpty()) {
                    _edgePushLogs.value = confirmed.logs
                } else {
                    loadPushProviderState(silent = true)
                }
                val msg = confirmed.message.ifBlank {
                    "Push provider updated to ${confirmed.config.activeProvider}"
                }
                _pushFeedback.value = PushActionFeedback(isError = false, message = msg)
                _platformMessage.value = msg
                onConfirmed()
            }.onFailure { err ->
                val api = backendApi
                if (api != null && !FirebaseProvider.isSupabaseConfigured()) {
                    runCatching {
                        api.savePushProviderConfig(
                            PushProviderConfigDto(
                                activeProvider = activeProvider,
                                oneSignalAppId = oneSignalAppId.trim(),
                                oneSignalRestApiKey = oneSignalRestApiKey.trim()
                            )
                        )
                    }.onSuccess {
                        val msg = "Push provider updated to $activeProvider"
                        _pushFeedback.value = PushActionFeedback(isError = false, message = msg)
                        _platformMessage.value = msg
                        onConfirmed()
                    }.onFailure { apiErr ->
                        val msg = apiErr.localizedMessage ?: "Failed to save push config"
                        _pushFeedback.value = PushActionFeedback(isError = true, message = msg)
                        _platformMessage.value = msg
                    }
                } else {
                    val msg = err.localizedMessage ?: "Failed to save push config"
                    _pushFeedback.value = PushActionFeedback(isError = true, message = msg)
                    _platformMessage.value = msg
                }
            }
            _pushSaving.value = false
        }
    }

    fun sendTestPushNotification() {
        viewModelScope.launch {
            _pushTesting.value = true
            _pushFeedback.value = null

            val edgeResult = edgePushClient.sendTestPush(targetUid = currentUserId)
            edgeResult.onSuccess { res ->
                val msg = res.message.ifBlank {
                    "Test push confirmed via ${res.provider} (${res.delivered} delivered)"
                }
                _pushFeedback.value = PushActionFeedback(isError = false, message = msg)
                _platformMessage.value = msg
                loadPushProviderState(silent = true)
            }.onFailure { err ->
                val api = backendApi
                if (api != null && !FirebaseProvider.isSupabaseConfigured()) {
                    runCatching { api.sendTestPush(mapOf("targetUid" to currentUserId)) }
                        .onSuccess {
                            val msg = "Test push notification dispatched"
                            _pushFeedback.value = PushActionFeedback(isError = false, message = msg)
                            _platformMessage.value = msg
                        }
                        .onFailure { apiErr ->
                            val msg = apiErr.localizedMessage ?: "Test push failed"
                            _pushFeedback.value = PushActionFeedback(isError = true, message = msg)
                            _platformMessage.value = msg
                        }
                } else {
                    val msg = err.localizedMessage ?: "Test push failed"
                    _pushFeedback.value = PushActionFeedback(isError = true, message = msg)
                    _platformMessage.value = msg
                    loadPushProviderState(silent = true)
                }
            }
            _pushTesting.value = false
        }
    }

    fun saveReelViewSettings(minWatchMs: Long, cooldownHours: Int, rateLimitPerMinute: Int) {
        viewModelScope.launch {
            val api = backendApi
            if (api == null) {
                _platformMessage.value = "Backend API required to update reel view rules"
                return@launch
            }
            runCatching {
                api.saveReelViewSettings(
                    ReelViewSettingsDto(
                        minWatchMs = minWatchMs.coerceIn(1000L, 30000L),
                        cooldownHours = cooldownHours.coerceIn(1, 168),
                        rateLimitPerMinute = rateLimitPerMinute.coerceIn(1, 120)
                    )
                )
            }.onSuccess {
                _platformMessage.value = "Reel view validation rules updated"
            }.onFailure {
                _platformMessage.value = it.localizedMessage ?: "Failed to save reel settings"
            }
        }
    }
}
