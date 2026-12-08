package com.example.viewmodel

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.*
import com.example.model.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

class CommunityViewModel(
    private val communityRepo: CommunityRepository,
    private val monetizationRepo: MonetizationAdminRepository,
    private val storage: SupabaseStorageRepository,
    private val backendApi: MeetBackendService?,
    val currentUserId: String
) : ViewModel() {

    val businesses: StateFlow<List<BusinessProfile>> = communityRepo.observeBusinesses()
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val events: StateFlow<List<EventItem>> = communityRepo.observeEvents()
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val groupChats: StateFlow<List<GroupChatRoom>> = communityRepo.observeGroupChats(currentUserId)
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val feedPreferences: StateFlow<FeedPreferences> = communityRepo.observeFeedPreferences(currentUserId)
        .catch { emit(FeedPreferences()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), FeedPreferences())

    val marketplaceListings: StateFlow<List<MarketplaceListing>> = communityRepo.observeMarketplace()
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val jobs: StateFlow<List<JobPosting>> = communityRepo.observeJobs()
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val fundraisers: StateFlow<List<FundraiserCampaign>> = communityRepo.observeFundraisers()
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val activityLogs: StateFlow<List<ActivityLogItem>> = communityRepo.observeActivityLogs(currentUserId)
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val globalMonetizationEnabled: StateFlow<Boolean> = monetizationRepo.observeGlobalMonetizationEnabled()
        .catch { emit(true) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), true)

    val monetizationPrograms: StateFlow<List<MonetizationProgram>> = monetizationRepo.observeMonetizationPrograms()
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val monetizationRules: StateFlow<List<MonetizationRule>> = monetizationRepo.observeMonetizationRules()
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val creatorEarnings: StateFlow<List<CreatorEarning>> = monetizationRepo.observeCreatorEarnings(currentUserId)
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val auditLogs: StateFlow<List<AdminAuditLog>> = monetizationRepo.observeAuditLogs()
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    private val _systemMetrics = MutableStateFlow(SystemMetricsSnapshot())
    val systemMetrics: StateFlow<SystemMetricsSnapshot> = _systemMetrics.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    fun clearStatusMessage() { _statusMessage.value = null }

    // --- PAGES ---
    fun observePageFollowers(pageId: String): Flow<Set<String>> = communityRepo.observePageFollowers(pageId).catch { emit(emptySet()) }
    fun observePageRoles(pageId: String): Flow<List<PageRoleEntry>> = communityRepo.observePageRoles(pageId).catch { emit(emptyList()) }
    fun observePageReviews(pageId: String): Flow<List<PageReview>> = communityRepo.observePageReviews(pageId).catch { emit(emptyList()) }

    fun createFullPage(
        page: PageItem,
        logoUri: Uri? = null,
        coverUri: Uri? = null
    ) {
        viewModelScope.launch {
            val logoUrl = uploadSingleOptional(SupabaseBuckets.PAGE_MEDIA, logoUri, false) ?: page.logoUrl
            val coverUrl = uploadSingleOptional(SupabaseBuckets.PAGE_MEDIA, coverUri, false) ?: page.coverUrl
            communityRepo.createFullPage(page.copy(logoUrl = logoUrl, coverUrl = coverUrl))
                .onSuccess { _statusMessage.value = "Page published!" }
                .onFailure { _statusMessage.value = it.localizedMessage ?: "Failed to create page" }
        }
    }

    fun toggleFollowPage(pageId: String, follow: Boolean) {
        viewModelScope.launch {
            communityRepo.toggleFollowPage(pageId, follow)
                .onSuccess { _statusMessage.value = if (follow) "Following page" else "Unfollowed page" }
        }
    }

    fun likePage(pageId: String) {
        viewModelScope.launch {
            communityRepo.likePage(pageId)
                .onSuccess { _statusMessage.value = "Liked page" }
        }
    }

    fun assignPageRole(pageId: String, targetUid: String, role: String) {
        viewModelScope.launch {
            communityRepo.assignPageRole(pageId, targetUid, role)
                .onSuccess { _statusMessage.value = "Assigned $role role" }
                .onFailure { _statusMessage.value = it.localizedMessage }
        }
    }

    fun submitPageReview(pageId: String, authorName: String, rating: Int, recommends: Boolean, text: String) {
        viewModelScope.launch {
            communityRepo.submitPageReview(pageId, authorName, rating, recommends, text)
                .onSuccess { _statusMessage.value = "Page review posted" }
        }
    }

    // --- BUSINESS ---
    fun observeBusinessProducts(businessId: String): Flow<List<BusinessProduct>> =
        communityRepo.observeBusinessProducts(businessId).catch { emit(emptyList()) }

    fun observeBusinessReviews(businessId: String): Flow<List<BusinessReview>> =
        communityRepo.observeBusinessReviews(businessId).catch { emit(emptyList()) }

    fun createBusiness(business: BusinessProfile, logoUri: Uri?, coverUri: Uri?) {
        viewModelScope.launch {
            val logoUrl = uploadSingleOptional(SupabaseBuckets.PAGE_MEDIA, logoUri, false) ?: business.logoUrl
            val coverUrl = uploadSingleOptional(SupabaseBuckets.PAGE_MEDIA, coverUri, false) ?: business.coverUrl
            communityRepo.createBusiness(business.copy(logoUrl = logoUrl, coverUrl = coverUrl))
                .onSuccess { _statusMessage.value = "Business profile created" }
                .onFailure { _statusMessage.value = it.localizedMessage }
        }
    }

    fun addBusinessProduct(businessId: String, product: BusinessProduct, mediaUri: Uri?, isVideo: Boolean) {
        viewModelScope.launch {
            val mediaUrl = uploadSingleOptional(SupabaseBuckets.PAGE_MEDIA, mediaUri, isVideo) ?: product.mediaUrl
            communityRepo.addBusinessProduct(businessId, product.copy(mediaUrl = mediaUrl, isVideo = isVideo))
                .onSuccess { _statusMessage.value = "Product/service added" }
                .onFailure { _statusMessage.value = it.localizedMessage }
        }
    }

    fun addBusinessReview(businessId: String, authorName: String, rating: Int, comment: String) {
        viewModelScope.launch {
            communityRepo.addBusinessReview(businessId, authorName, rating, comment)
                .onSuccess { _statusMessage.value = "Review submitted" }
        }
    }

    // --- EVENTS ---
    fun observeEventRsvps(eventId: String): Flow<Map<String, String>> =
        communityRepo.observeEventRsvps(eventId).catch { emit(emptyMap()) }

    fun createEvent(event: EventItem, coverUri: Uri?) {
        viewModelScope.launch {
            val coverUrl = uploadSingleOptional(SupabaseBuckets.GROUP_MEDIA, coverUri, false) ?: event.coverUrl
            communityRepo.createEvent(event.copy(coverUrl = coverUrl))
                .onSuccess { _statusMessage.value = "Event published!" }
                .onFailure { _statusMessage.value = it.localizedMessage }
        }
    }

    fun setEventRsvp(eventId: String, status: String) {
        viewModelScope.launch {
            communityRepo.setEventRsvp(eventId, status)
                .onSuccess { _statusMessage.value = "RSVP updated: $status" }
        }
    }

    fun inviteToEvent(eventId: String, targetUid: String) {
        viewModelScope.launch {
            communityRepo.inviteToEvent(eventId, targetUid)
                .onSuccess { _statusMessage.value = "Event invitation sent" }
        }
    }

    // --- GROUPS ---
    fun observeGroupMembers(groupId: String): Flow<Map<String, String>> =
        communityRepo.observeGroupMembers(groupId).catch { emit(emptyMap()) }

    fun observeGroupJoinRequests(groupId: String): Flow<List<GroupJoinRequest>> =
        communityRepo.observeGroupJoinRequests(groupId).catch { emit(emptyList()) }

    fun createFullGroup(group: GroupItem, coverUri: Uri?) {
        viewModelScope.launch {
            val coverUrl = uploadSingleOptional(SupabaseBuckets.GROUP_MEDIA, coverUri, false) ?: group.coverUrl
            communityRepo.createFullGroup(group.copy(coverUrl = coverUrl))
                .onSuccess { _statusMessage.value = "Community group created!" }
                .onFailure { _statusMessage.value = it.localizedMessage }
        }
    }

    fun requestOrJoinGroup(group: GroupItem, me: UserProfile) {
        viewModelScope.launch {
            communityRepo.requestOrJoinGroup(group, me)
                .onSuccess { _statusMessage.value = it }
                .onFailure { _statusMessage.value = it.localizedMessage }
        }
    }

    fun leaveGroup(groupId: String) {
        viewModelScope.launch {
            communityRepo.leaveGroup(groupId)
                .onSuccess { _statusMessage.value = "Left group" }
        }
    }

    fun reviewGroupJoinRequest(groupId: String, targetUid: String, approve: Boolean) {
        viewModelScope.launch {
            communityRepo.reviewGroupJoinRequest(groupId, targetUid, approve)
                .onSuccess { _statusMessage.value = if (approve) "Member approved" else "Request declined" }
        }
    }

    fun setGroupAnnouncementAndPin(groupId: String, announcement: String, pinnedPostId: String? = null) {
        viewModelScope.launch {
            communityRepo.setGroupAnnouncementAndPin(groupId, announcement, pinnedPostId)
                .onSuccess { _statusMessage.value = "Group announcement updated" }
        }
    }

    fun setGroupMemberRole(groupId: String, targetUid: String, role: String?) {
        viewModelScope.launch {
            communityRepo.setGroupMemberRole(groupId, targetUid, role)
                .onSuccess { _statusMessage.value = if (role == null) "Member removed" else "Role set to $role" }
        }
    }

    // --- GROUP CHAT ---
    fun observeGroupChatMessages(chatId: String): Flow<List<ChatMessage>> =
        communityRepo.observeGroupChatMessages(chatId).catch { emit(emptyList()) }

    fun observeGroupChatMembers(chatId: String): Flow<Map<String, String>> =
        communityRepo.observeGroupChatMembers(chatId).catch { emit(emptyMap()) }

    fun createGroupChat(name: String, avatarUri: Uri?, participantUids: List<String>, onCreated: (String) -> Unit = {}) {
        viewModelScope.launch {
            val avatarUrl = uploadSingleOptional(SupabaseBuckets.CHAT_MEDIA, avatarUri, false).orEmpty()
            communityRepo.createGroupChat(name, avatarUrl, participantUids)
                .onSuccess { chatId ->
                    _statusMessage.value = "Group chat created"
                    onCreated(chatId)
                }
                .onFailure { _statusMessage.value = it.localizedMessage }
        }
    }

    fun sendGroupChatMessage(
        chatId: String,
        senderName: String,
        text: String,
        mediaUri: Uri? = null,
        isVideo: Boolean = false,
        msgType: String = "TEXT",
        replyToId: String = "",
        replyPreview: String = "",
        forwardedFrom: String = ""
    ) {
        viewModelScope.launch {
            var mediaUrl = ""
            if (mediaUri != null) {
                var failed = false
                storage.uploadMedia(SupabaseBuckets.CHAT_MEDIA, currentUserId, mediaUri, isVideo, backendApi).collect { state ->
                    if (state is UploadProgressState.Success) mediaUrl = state.publicUrl
                    if (state is UploadProgressState.Error) {
                        _statusMessage.value = state.message
                        failed = true
                    }
                }
                if (failed) return@launch
            }
            val resolvedType = when {
                mediaUri != null && isVideo -> "VIDEO"
                mediaUri != null -> if (msgType == "FILE" || msgType == "VOICE") msgType else "IMAGE"
                else -> msgType
            }
            communityRepo.sendGroupChatMessage(
                chatId,
                ChatMessage(
                    senderUid = currentUserId,
                    senderName = senderName,
                    type = resolvedType,
                    text = text.trim(),
                    mediaUrl = mediaUrl,
                    replyToMessageId = replyToId,
                    replyPreview = replyPreview,
                    forwardedFrom = forwardedFrom
                )
            ).onFailure { _statusMessage.value = it.localizedMessage }
        }
    }

    fun reactToGroupMessage(chatId: String, messageId: String, emoji: String) {
        viewModelScope.launch { communityRepo.reactToGroupMessage(chatId, messageId, emoji) }
    }

    fun editGroupMessage(chatId: String, messageId: String, newText: String) {
        viewModelScope.launch { communityRepo.editGroupMessage(chatId, messageId, newText) }
    }

    fun deleteGroupMessage(chatId: String, messageId: String) {
        viewModelScope.launch { communityRepo.deleteGroupMessage(chatId, messageId) }
    }

    fun pinGroupMessage(chatId: String, msg: ChatMessage) {
        viewModelScope.launch {
            communityRepo.pinGroupMessage(chatId, msg)
                .onSuccess { _statusMessage.value = "Message pinned" }
        }
    }

    fun updateGroupChatMember(chatId: String, targetUid: String, add: Boolean) {
        viewModelScope.launch {
            communityRepo.updateGroupChatMember(chatId, targetUid, add)
                .onSuccess { _statusMessage.value = if (add) "Participant added" else "Participant removed" }
        }
    }

    // --- FEED PREFERENCES & DISCOVERY ---
    fun hidePost(postId: String) {
        viewModelScope.launch {
            communityRepo.updateFeedPreferenceFlag("hiddenPostIds", postId, true)
                .onSuccess { _statusMessage.value = "Post hidden from your feed" }
        }
    }

    fun blockUser(targetUid: String, block: Boolean) {
        viewModelScope.launch {
            communityRepo.updateFeedPreferenceFlag("blockedUids", targetUid, if (block) true else null)
                .onSuccess { _statusMessage.value = if (block) "User blocked" else "User unblocked" }
        }
    }

    fun snoozeUser(targetUid: String) {
        viewModelScope.launch {
            val thirtyDays = System.currentTimeMillis() + 30L * 24L * 3600L * 1000L
            communityRepo.updateFeedPreferenceFlag("snoozedUntil", targetUid, thirtyDays)
                .onSuccess { _statusMessage.value = "Snoozed for 30 days" }
        }
    }

    fun toggleCloseFriend(targetUid: String, close: Boolean) {
        viewModelScope.launch {
            communityRepo.updateFeedPreferenceFlag("closeFriendUids", targetUid, if (close) true else null)
                .onSuccess { _statusMessage.value = if (close) "Added to Close Friends" else "Removed from Close Friends" }
        }
    }

    fun createMarketplaceListing(item: MarketplaceListing, imageUri: Uri?) {
        viewModelScope.launch {
            val imageUrl = uploadSingleOptional(SupabaseBuckets.POSTS_IMAGES, imageUri, false) ?: item.imageUrl
            communityRepo.createMarketplaceListing(item.copy(imageUrl = imageUrl))
                .onSuccess { _statusMessage.value = "Marketplace listing published" }
        }
    }

    fun createJobPosting(job: JobPosting) {
        viewModelScope.launch {
            communityRepo.createJobPosting(job)
                .onSuccess { _statusMessage.value = "Job posted" }
        }
    }

    fun createFundraiser(item: FundraiserCampaign) {
        viewModelScope.launch {
            communityRepo.createFundraiser(item)
                .onSuccess { _statusMessage.value = "Fundraiser launched" }
        }
    }

    fun donateToFundraiser(fundraiserId: String, amountInr: Double, donorName: String) {
        viewModelScope.launch {
            communityRepo.donateToFundraiser(fundraiserId, amountInr, donorName)
                .onSuccess { _statusMessage.value = "Thank you for donating INR $amountInr!" }
        }
    }

    // --- MONETIZATION RULE ENGINE & ADMIN TELEMETRY ---
    fun setGlobalMonetizationEnabled(enabled: Boolean) {
        viewModelScope.launch {
            monetizationRepo.setGlobalMonetizationEnabled(enabled)
                .onSuccess { _statusMessage.value = if (enabled) "Global monetization enabled" else "Global monetization paused" }
                .onFailure { _statusMessage.value = it.localizedMessage }
        }
    }

    fun saveMonetizationProgram(program: MonetizationProgram) {
        viewModelScope.launch {
            monetizationRepo.saveMonetizationProgram(program)
                .onSuccess { _statusMessage.value = "Monetization program saved" }
                .onFailure { _statusMessage.value = it.localizedMessage }
        }
    }

    fun saveMonetizationRule(rule: MonetizationRule) {
        viewModelScope.launch {
            monetizationRepo.saveMonetizationRule(rule)
                .onSuccess { _statusMessage.value = "Eligibility rule published!" }
                .onFailure { _statusMessage.value = it.localizedMessage }
        }
    }

    fun deleteMonetizationRule(programId: String, ruleId: String) {
        viewModelScope.launch {
            monetizationRepo.deleteMonetizationRule(programId, ruleId)
                .onSuccess { _statusMessage.value = "Rule deleted" }
        }
    }

    fun adminToggleCreatorMonetization(targetUid: String, enabled: Boolean) {
        viewModelScope.launch {
            monetizationRepo.adminToggleCreatorMonetization(targetUid, enabled)
                .onSuccess { _statusMessage.value = if (enabled) "Creator monetization enabled" else "Creator monetization disabled" }
                .onFailure { _statusMessage.value = it.localizedMessage }
        }
    }

    fun adminToggleEntityVerified(collection: String, id: String, verified: Boolean) {
        viewModelScope.launch {
            monetizationRepo.adminToggleEntityVerified(collection, id, verified)
                .onSuccess { _statusMessage.value = if (verified) "Verified badge granted" else "Verified badge removed" }
                .onFailure { _statusMessage.value = it.localizedMessage }
        }
    }

    fun refreshSystemMetrics() {
        viewModelScope.launch {
            val t0 = System.currentTimeMillis()
            if (backendApi != null) {
                runCatching { backendApi.getSystemMetrics() }.onSuccess { dto ->
                    _systemMetrics.value = SystemMetricsSnapshot(
                        apiResponseTimeMs = dto.apiResponseTimeMs,
                        feedLoadTimeMs = dto.feedLoadTimeMs,
                        dbLatencyMs = dto.dbLatencyMs,
                        activeConnections = dto.activeConnections,
                        errorRatePercent = dto.errorRatePercent,
                        cacheHitRatioPercent = dto.cacheHitRatioPercent,
                        cacheEntries = dto.cacheEntries,
                        redisEnabled = dto.redisEnabled,
                        uptimeSeconds = dto.uptimeSeconds,
                        requestCount = dto.requestCount,
                        storageUsageMb = dto.storageUsageMb,
                        timestamp = System.currentTimeMillis()
                    )
                    return@launch
                }
            }
            val latency = (System.currentTimeMillis() - t0).coerceAtLeast(12L)
            _systemMetrics.value = _systemMetrics.value.copy(
                apiResponseTimeMs = latency,
                feedLoadTimeMs = latency + 18L,
                dbLatencyMs = latency,
                timestamp = System.currentTimeMillis()
            )
        }
    }

    fun clearBackendCache() {
        viewModelScope.launch {
            if (backendApi != null) {
                runCatching { backendApi.clearServerCache() }
                    .onSuccess { _statusMessage.value = "Backend & feed cache cleared" }
            }
            refreshSystemMetrics()
        }
    }

    private suspend fun uploadSingleOptional(bucket: String, uri: Uri?, isVideo: Boolean): String? {
        if (uri == null) return null
        var resultUrl: String? = null
        storage.uploadMedia(bucket, currentUserId, uri, isVideo, backendApi).collect { s ->
            if (s is UploadProgressState.Success) resultUrl = s.publicUrl
            if (s is UploadProgressState.Error) _statusMessage.value = s.message
        }
        return resultUrl
    }
}
