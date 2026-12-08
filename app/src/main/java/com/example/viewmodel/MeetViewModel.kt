package com.example.viewmodel

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.FirebaseProvider
import com.example.core.MeetFeedRanker
import com.example.core.MeetPerformanceMonitor
import com.example.core.PostExposure
import com.example.core.deduplicatePosts
import com.example.core.isValidFirebaseKey
import com.example.core.resolveFriendRequestSenderUid
import com.example.data.*
import com.example.model.*
import com.example.upload.BackgroundUploadManager
import com.example.upload.BackgroundUploadPayload
import com.example.upload.UploadQueueTask
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

data class FeedRankingEpoch(
    val seed: Long = MeetFeedRanker.nextRefreshSeed(),
    val exposureSnapshot: Map<String, PostExposure> = emptyMap(),
    val recentlyFrontedIds: Set<String> = emptySet(),
    val previousFirstPostId: String? = null,
    val generation: Int = 0
)

class MeetViewModel(
    private val repository: SocialRepository,
    private val storage: SupabaseStorageRepository,
    private val prefs: UserPreferencesRepository,
    private val backendApi: MeetBackendService?,
    val currentUserId: String,
    private val feedCache: FeedLocalCache? = null,
    private val starsClient: SupabaseStarsClient = SupabaseStarsClient()
) : ViewModel() {

    val myProfile: StateFlow<UserProfile?> = repository.observeUserProfile(currentUserId)
        .catch { emit(null) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), null)

    val allUsers: StateFlow<List<UserProfile>> = repository.observeAllUsers()
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val usersByUid: StateFlow<Map<String, UserProfile>> = allUsers
        .map { list -> list.associateBy { it.uid } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyMap())

    private val _apiFeedExtras = MutableStateFlow<List<PostItem>>(emptyList())
    private val _manualRefreshedPosts = MutableStateFlow<List<PostItem>>(emptyList())
    private val _cachedColdStartPosts = MutableStateFlow<List<PostItem>>(emptyList())
    private val _hasLiveFeedSnapshot = MutableStateFlow(false)
    private val _hasInitialFeedLoaded = MutableStateFlow(false)
    val hasInitialFeedLoaded: StateFlow<Boolean> = _hasInitialFeedLoaded.asStateFlow()

    private val _feedError = MutableStateFlow<String?>(null)
    val feedError: StateFlow<String?> = _feedError.asStateFlow()

    private val _processingFriendUids = MutableStateFlow<Set<String>>(emptySet())
    val processingFriendUids: StateFlow<Set<String>> = _processingFriendUids.asStateFlow()

    private val _rankingEpoch = MutableStateFlow(FeedRankingEpoch())
    val feedRankingEpoch: StateFlow<FeedRankingEpoch> = _rankingEpoch.asStateFlow()

    private val exposureLock = Any()
    private var liveExposureMap: MutableMap<String, PostExposure> = mutableMapOf()
    private val viewportSeenIdsThisCycle = LinkedHashSet<String>()
    private var currentRenderedTopPostIds: List<String> = emptyList()

    init {
        viewModelScope.launch(Dispatchers.IO) {
            val cached = deduplicatePosts(feedCache?.loadCachedPosts().orEmpty())
            val savedExposure = feedCache?.loadSeenHistory(currentUserId).orEmpty()
            val savedTopIds = feedCache?.loadLastTopPostIds(currentUserId).orEmpty()
            synchronized(exposureLock) {
                liveExposureMap = savedExposure.toMutableMap()
            }
            _rankingEpoch.value = _rankingEpoch.value.copy(
                exposureSnapshot = savedExposure,
                recentlyFrontedIds = savedTopIds
            )
            if (cached.isNotEmpty()) {
                _cachedColdStartPosts.value = cached
                _hasInitialFeedLoaded.value = true
            }
        }
    }

    fun updateCurrentTopPostIds(topPostIds: List<String>) {
        synchronized(exposureLock) {
            currentRenderedTopPostIds = topPostIds.filter { it.isNotBlank() }.take(8)
        }
    }

    fun markFeedPostsViewed(postIds: List<String>) {
        val newlyRecorded = synchronized(exposureLock) {
            val added = mutableListOf<String>()
            val now = System.currentTimeMillis()
            for (raw in postIds) {
                val id = raw.trim()
                if (id.isNotEmpty() && viewportSeenIdsThisCycle.add(id)) {
                    val prev = liveExposureMap[id]
                    liveExposureMap[id] = PostExposure(
                        viewCount = (prev?.viewCount ?: 0) + 1,
                        lastSeenAt = now
                    )
                    added.add(id)
                }
            }
            added
        }
        if (newlyRecorded.isNotEmpty()) {
            viewModelScope.launch(Dispatchers.IO) {
                feedCache?.recordSeenPosts(currentUserId, newlyRecorded)
            }
        }
    }

    private val livePostsFlow: Flow<List<PostItem>> = repository.observePosts()
        .onEach { liveList ->
            _hasLiveFeedSnapshot.value = true
            _hasInitialFeedLoaded.value = true
            _feedError.value = null
            _manualRefreshedPosts.value = emptyList()
            viewModelScope.launch(Dispatchers.IO) {
                feedCache?.replaceCachedPosts(liveList)
            }
        }
        .catch { err ->
            _hasInitialFeedLoaded.value = true
            _feedError.value = err.localizedMessage ?: "Unable to sync feed. Pull down or tap Retry."
            emit(emptyList())
        }

    val posts: StateFlow<List<PostItem>> = combine(
        livePostsFlow,
        _manualRefreshedPosts,
        _apiFeedExtras,
        _cachedColdStartPosts,
        _hasLiveFeedSnapshot
    ) { live, manual, extras, coldStart, hasLive ->
        val base = when {
            manual.isNotEmpty() && live.isNotEmpty() -> mergeRankedPosts(live, manual)
            manual.isNotEmpty() -> manual
            hasLive -> live
            else -> coldStart
        }
        val resolved = mergeRankedPosts(extras, base)
        deduplicatePosts(resolved)
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000L),
        emptyList()
    )

    val uploadQueueTasks: StateFlow<List<UploadQueueTask>> = BackgroundUploadManager.tasks

    val stories: StateFlow<List<StoryItem>> = repository.observeActiveStories()
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val reels: StateFlow<List<ReelItem>> = repository.observeReels()
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val allPostReactions: StateFlow<Map<String, Map<String, String>>> = repository.observeAllPostReactions()
        .catch { emit(emptyMap()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyMap())

    val reelLikesByReelId: StateFlow<Map<String, Set<String>>> = repository.observeAllReelLikes()
        .catch { emit(emptyMap()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyMap())

    private val _processingReelLikes = MutableStateFlow<Set<String>>(emptySet())
    private val lastReelLikeTapMs = mutableMapOf<String, Long>()

    val friendRequests: StateFlow<List<FriendRequestItem>> = repository.observeFriendRequests(currentUserId)
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val friendIds: StateFlow<Set<String>> = repository.observeFriendIds(currentUserId)
        .catch { emit(emptySet()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptySet())

    val sentFriendRequestUids: StateFlow<Set<String>> = repository.observeSentFriendRequestUids(currentUserId)
        .catch { emit(emptySet()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptySet())

    val followingIds: StateFlow<Set<String>> = repository.observeFollowingIds(currentUserId)
        .catch { emit(emptySet()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptySet())

    val followersIds: StateFlow<Set<String>> = repository.observeFollowersIds(currentUserId)
        .catch { emit(emptySet()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptySet())

    val isAdmin: StateFlow<Boolean> = repository.observeIsAdmin(currentUserId)
        .catch { emit(false) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), false)

    val myVerificationRequest: StateFlow<VerificationRequest?> = repository.observeMyVerificationRequest(currentUserId)
        .catch { emit(null) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), null)

    val allVerificationRequests: StateFlow<List<VerificationRequest>> = repository.observeAllVerificationRequests()
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val reports: StateFlow<List<Map<String, String>>> = repository.observeReports()
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val groups: StateFlow<List<GroupItem>> = repository.observeGroups()
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val pages: StateFlow<List<PageItem>> = repository.observePages()
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val notifications: StateFlow<List<NotificationItem>> = repository.observeNotifications(currentUserId)
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val creatorAccount: StateFlow<CreatorAccount?> = repository.observeCreatorAccount(currentUserId)
        .catch { emit(null) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), null)

    val withdrawals: StateFlow<List<WithdrawalRecord>> = repository.observeWithdrawals(currentUserId)
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val adCampaigns: StateFlow<List<AdCampaign>> = repository.observeAdCampaigns()
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val searchHistory: StateFlow<List<String>> = prefs.searchHistoryFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val personalizedAdsConsent: StateFlow<Boolean> = prefs.personalizedAdsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), false)

    private val _eligibility = MutableStateFlow<EligibilityResponse?>(null)
    val eligibility: StateFlow<EligibilityResponse?> = _eligibility.asStateFlow()

    private val _supabaseConnection = MutableStateFlow<SupabaseConnectionStatus?>(null)
    val supabaseConnection: StateFlow<SupabaseConnectionStatus?> = _supabaseConnection.asStateFlow()

    private val _uploadState = MutableStateFlow<UploadProgressState?>(null)
    val uploadState: StateFlow<UploadProgressState?> = _uploadState.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    var limitChecker: (suspend (UserProfile?, ConsumeLimitRequest) -> Boolean)? = null

    fun clearStatusMessage() { _statusMessage.value = null }
    fun clearUploadState() { _uploadState.value = null }

    fun checkSupabaseConnection() {
        viewModelScope.launch {
            _supabaseConnection.value = storage.testConnection()
        }
    }

    private fun rotateFeedEpochOnRefresh() {
        val (snapshot, frontedSet, prevFirst) = synchronized(exposureLock) {
            val topIds = currentRenderedTopPostIds.ifEmpty {
                posts.value.take(6).map { it.postId }
            }.filter { it.isNotBlank() }
            val firstId = topIds.firstOrNull()
            val now = System.currentTimeMillis()
            // Ensure top posts that were just in front are recorded as seen before reshuffling
            val toPersist = (viewportSeenIdsThisCycle + topIds).filter { it.isNotBlank() }.distinct()
            for (id in topIds) {
                if (id !in viewportSeenIdsThisCycle) {
                    val prev = liveExposureMap[id]
                    liveExposureMap[id] = PostExposure(
                        viewCount = (prev?.viewCount ?: 0) + 1,
                        lastSeenAt = now
                    )
                }
            }
            viewportSeenIdsThisCycle.clear()
            Triple(
                liveExposureMap.toMap(),
                topIds.toSet(),
                firstId to toPersist
            )
        }
        val (previousFirstPostId, toPersist) = prevFirst
        viewModelScope.launch(Dispatchers.IO) {
            if (toPersist.isNotEmpty()) {
                feedCache?.recordSeenPosts(currentUserId, toPersist)
            }
            feedCache?.saveLastTopPostIds(currentUserId, frontedSet)
        }
        val prevEpoch = _rankingEpoch.value
        _rankingEpoch.value = FeedRankingEpoch(
            seed = MeetFeedRanker.nextRefreshSeed(prevEpoch.seed),
            exposureSnapshot = snapshot,
            recentlyFrontedIds = frontedSet,
            previousFirstPostId = previousFirstPostId,
            generation = prevEpoch.generation + 1
        )
    }

    fun refreshFeed() {
        if (_isRefreshing.value) return
        viewModelScope.launch {
            _isRefreshing.value = true
            _feedError.value = null
            val startedMs = SystemClock.elapsedRealtime()
            try {
                var anySuccess = false
                var lastFailure: String? = null

                withTimeout(9_000L) {
                    repository.fetchLatestPostsOnce(limit = 150)
                        .onSuccess { fresh ->
                            anySuccess = true
                            _manualRefreshedPosts.value = fresh
                            _hasLiveFeedSnapshot.value = true
                            _hasInitialFeedLoaded.value = true
                            launch(Dispatchers.IO) {
                                feedCache?.replaceCachedPosts(fresh)
                            }
                        }
                        .onFailure { err ->
                            lastFailure = err.localizedMessage ?: "Unable to refresh feed"
                        }

                    if (backendApi != null) {
                        val ranked = withTimeoutOrNull(3_000L) {
                            runCatching { backendApi.getRankedFeed(limit = 30, excludeSeen = true) }.getOrNull()
                        }
                        if (ranked != null) {
                            anySuccess = true
                            if (ranked.items.isNotEmpty()) {
                                _apiFeedExtras.value = ranked.items
                                val merged = mergeRankedPosts(_manualRefreshedPosts.value, ranked.items)
                                launch(Dispatchers.IO) {
                                    feedCache?.replaceCachedPosts(merged)
                                }
                            }
                        }
                    }
                }

                // Always rotate seen/top posts and deal a fresh randomized ranking seed on refresh
                rotateFeedEpochOnRefresh()

                if (!anySuccess && lastFailure != null && posts.value.isEmpty()) {
                    _feedError.value = lastFailure
                    _statusMessage.value = lastFailure
                }
                MeetPerformanceMonitor.recordEvent(
                    category = "FEED",
                    name = "feed_load_ms",
                    durationMs = SystemClock.elapsedRealtime() - startedMs,
                    success = anySuccess,
                    detail = lastFailure.orEmpty()
                )
                fetchEligibility()
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                rotateFeedEpochOnRefresh()
                val msg = t.localizedMessage ?: "Feed refresh timed out. Please try again."
                if (posts.value.isEmpty()) {
                    _feedError.value = msg
                    _statusMessage.value = msg
                }
                MeetPerformanceMonitor.recordEvent(
                    category = "FEED",
                    name = "feed_load_ms",
                    durationMs = SystemClock.elapsedRealtime() - startedMs,
                    success = false,
                    detail = msg
                )
            } finally {
                _hasInitialFeedLoaded.value = true
                _isRefreshing.value = false
            }
        }
    }

    fun resolveUidByUsername(handle: String): String? {
        val clean = handle.trim().trimStart('@').lowercase()
        if (clean.isBlank()) return null
        return allUsers.value.firstOrNull {
            it.username.equals(clean, ignoreCase = true) ||
                it.fullName.replace(" ", "").equals(clean, ignoreCase = true)
        }?.uid
    }

    fun observeReactions(postId: String): Flow<Map<String, String>> =
        allPostReactions.map { it[postId].orEmpty() }

    suspend fun fetchPostById(postId: String): Result<PostItem?> = repository.fetchPostById(postId)

    suspend fun fetchReelById(reelId: String): Result<ReelItem?> = repository.fetchReelById(reelId)

    fun toggleReelLike(reelId: String) {
        if (!isValidFirebaseKey(reelId)) return
        val now = SystemClock.elapsedRealtime()
        val prevTap = lastReelLikeTapMs[reelId] ?: 0L
        if (now - prevTap < 350L || reelId in _processingReelLikes.value) return
        lastReelLikeTapMs[reelId] = now
        val actorName = myProfile.value?.fullName?.ifBlank { "Someone" } ?: "Someone"
        viewModelScope.launch {
            _processingReelLikes.update { it + reelId }
            try {
                repository.toggleReelLike(reelId, actorName)
                    .onSuccess { nextLiked ->
                        launch(Dispatchers.IO) {
                            starsClient.toggleReelLikeRemote(reelId, nextLiked)
                        }
                    }
                    .onFailure { _statusMessage.value = it.localizedMessage ?: "Failed to update like" }
            } finally {
                _processingReelLikes.update { it - reelId }
            }
        }
    }

    fun observeComments(postId: String): Flow<List<CommentItem>> =
        repository.observeComments(postId).catch { emit(emptyList()) }

    fun observeChatMessages(chatId: String): Flow<List<ChatMessage>> =
        repository.observeMessages(chatId).catch { emit(emptyList()) }

    fun observeUserFollowersIds(uid: String): Flow<Set<String>> =
        repository.observeFollowersIds(uid).catch { emit(emptySet()) }

    fun observeUserFollowingIds(uid: String): Flow<Set<String>> =
        repository.observeFollowingIds(uid).catch { emit(emptySet()) }

    fun observeUserFriendIds(uid: String): Flow<Set<String>> =
        repository.observeFriendIds(uid).catch { emit(emptySet()) }

    fun publishPost(
        text: String,
        type: String,
        audience: String,
        mediaUri: Uri?,
        isVideo: Boolean,
        feeling: String = "",
        checkIn: String = "",
        bgHex: String = "",
        pollOptions: List<String> = emptyList(),
        groupId: String = "",
        pageId: String = ""
    ) {
        val list = if (mediaUri != null) listOf(mediaUri to isVideo) else emptyList()
        publishRichPost(
            text = text,
            type = type,
            audience = audience,
            mediaItems = list,
            feeling = feeling,
            checkIn = checkIn,
            bgHex = bgHex,
            pollOptions = pollOptions,
            groupId = groupId,
            pageId = pageId
        )
    }

    fun publishRichPost(
        text: String,
        type: String,
        audience: String,
        mediaItems: List<Pair<Uri, Boolean>>,
        caption: String = "",
        textBold: Boolean = false,
        feeling: String = "",
        checkIn: String = "",
        musicTitle: String = "",
        bgHex: String = "",
        pollOptions: List<String> = emptyList(),
        taggedUids: List<String> = emptyList(),
        mentionedUids: List<String> = emptyList(),
        customAudienceUids: List<String> = emptyList(),
        allowComments: Boolean = true,
        allowSharing: Boolean = true,
        scheduledAt: Long = 0L,
        groupId: String = "",
        pageId: String = "",
        eventId: String = "",
        businessId: String = "",
        onComplete: (Boolean) -> Unit = {}
    ) {
        viewModelScope.launch {
            val profile = myProfile.value ?: UserProfile(uid = currentUserId, fullName = "Meet User")
            val imageCount = mediaItems.count { !it.second }
            val hasVideo = mediaItems.any { it.second }
            val subType = when {
                imageCount > 1 -> "MULTI_IMAGE"
                hasVideo -> "VIDEO"
                imageCount == 1 -> "IMAGE"
                else -> "TEXT"
            }
            val checker = limitChecker
            if (checker != null) {
                val allowed = checker(
                    profile,
                    ConsumeLimitRequest(
                        actionType = "POST",
                        postSubType = subType,
                        isScheduled = scheduledAt > System.currentTimeMillis(),
                        imageCount = imageCount,
                        mediaCount = mediaItems.size
                    )
                )
                if (!allowed) {
                    onComplete(false)
                    return@launch
                }
            }
            val uploadedUrls = mutableListOf<String>()
            val uploadedTypes = mutableListOf<String>()
            for ((uri, isVideo) in mediaItems) {
                val bucket = if (isVideo) SupabaseBuckets.POSTS_VIDEOS else SupabaseBuckets.POSTS_IMAGES
                var failed = false
                storage.uploadMedia(bucket, currentUserId, uri, isVideo, backendApi).collect { state ->
                    _uploadState.value = state
                    if (state is UploadProgressState.Success) {
                        uploadedUrls.add(state.publicUrl)
                        uploadedTypes.add(if (isVideo) "VIDEO" else "IMAGE")
                    }
                    if (state is UploadProgressState.Error) {
                        _statusMessage.value = state.message
                        failed = true
                    }
                }
                if (failed) {
                    onComplete(false)
                    return@launch
                }
            }
            val tags = Regex("#([A-Za-z0-9_]+)").findAll(text).map { it.groupValues[1] }.toList()
            val post = PostItem(
                authorId = currentUserId,
                authorName = profile.fullName,
                authorUsername = profile.username,
                authorAvatarUrl = profile.avatarUrl,
                authorVerified = profile.verified,
                authorBadgeType = profile.badgeType,
                type = when {
                    uploadedUrls.size > 1 -> "MULTI_IMAGE"
                    uploadedTypes.firstOrNull() == "VIDEO" -> "VIDEO"
                    uploadedUrls.isNotEmpty() -> "IMAGE"
                    pollOptions.count { it.isNotBlank() } >= 2 -> "POLL"
                    bgHex.isNotBlank() -> "BACKGROUND_TEXT"
                    checkIn.isNotBlank() -> "CHECKIN"
                    feeling.isNotBlank() -> "FEELING"
                    else -> type
                },
                text = text.trim(),
                caption = caption.trim(),
                mediaUrls = uploadedUrls,
                mediaTypes = uploadedTypes,
                backgroundColorHex = bgHex,
                textBold = textBold,
                feelingActivity = feeling.trim(),
                checkInLocation = checkIn.trim(),
                musicTitle = musicTitle.trim(),
                pollOptions = pollOptions.filter { it.isNotBlank() },
                taggedUids = taggedUids,
                mentionedUids = mentionedUids,
                hashtags = tags,
                audience = audience,
                customAudienceUids = customAudienceUids,
                allowComments = allowComments,
                allowSharing = allowSharing,
                scheduledAt = scheduledAt,
                groupId = groupId,
                pageId = pageId,
                eventId = eventId,
                businessId = businessId
            )
            repository.createPost(post, backendApi)
                .onSuccess {
                    _statusMessage.value = if (scheduledAt > System.currentTimeMillis()) "Post scheduled" else "Post published"
                    _uploadState.value = null
                    onComplete(true)
                }
                .onFailure {
                    _statusMessage.value = it.localizedMessage ?: "Failed to publish post"
                    _uploadState.value = null
                    onComplete(false)
                }
        }
    }

    fun enqueueBackgroundPost(
        context: Context,
        text: String,
        type: String,
        audience: String,
        mediaItems: List<Pair<Uri, Boolean>>,
        caption: String = "",
        textBold: Boolean = false,
        feeling: String = "",
        checkIn: String = "",
        musicTitle: String = "",
        bgHex: String = "",
        pollOptions: List<String> = emptyList(),
        taggedUids: List<String> = emptyList(),
        mentionedUids: List<String> = emptyList(),
        customAudienceUids: List<String> = emptyList(),
        allowComments: Boolean = true,
        allowSharing: Boolean = true,
        scheduledAt: Long = 0L,
        groupId: String = "",
        pageId: String = "",
        eventId: String = "",
        businessId: String = ""
    ) {
        val profile = myProfile.value ?: UserProfile(uid = currentUserId, fullName = "Meet User")
        viewModelScope.launch {
            val checker = limitChecker
            if (checker != null) {
                val imageCount = mediaItems.count { !it.second }
                val hasVideo = mediaItems.any { it.second }
                val subType = when {
                    imageCount > 1 -> "MULTI_IMAGE"
                    hasVideo -> "VIDEO"
                    imageCount == 1 -> "IMAGE"
                    else -> "TEXT"
                }
                val allowed = checker(
                    profile,
                    ConsumeLimitRequest(
                        actionType = "POST",
                        postSubType = subType,
                        isScheduled = scheduledAt > System.currentTimeMillis(),
                        imageCount = imageCount,
                        mediaCount = mediaItems.size
                    )
                )
                if (!allowed) return@launch
            }
            BackgroundUploadManager.enqueuePostUpload(
                context = context,
                payload = BackgroundUploadPayload(
                    taskId = "",
                    clientRequestId = "",
                    targetType = "POST",
                    uid = currentUserId,
                    authorName = profile.fullName,
                    authorUsername = profile.username,
                    authorAvatarUrl = profile.avatarUrl,
                    authorVerified = profile.verified,
                    authorBadgeType = profile.badgeType,
                    text = text.trim(),
                    caption = caption.trim(),
                    type = type,
                    audience = audience,
                    mediaUris = mediaItems.map { it.first.toString() },
                    mediaIsVideo = mediaItems.map { it.second },
                    textBold = textBold,
                    feeling = feeling.trim(),
                    checkIn = checkIn.trim(),
                    musicTitle = musicTitle.trim(),
                    bgHex = bgHex,
                    pollOptions = pollOptions.filter { it.isNotBlank() },
                    taggedUids = taggedUids,
                    mentionedUids = mentionedUids,
                    customAudienceUids = customAudienceUids,
                    allowComments = allowComments,
                    allowSharing = allowSharing,
                    scheduledAt = scheduledAt,
                    groupId = groupId,
                    pageId = pageId,
                    eventId = eventId,
                    businessId = businessId
                )
            )
            _statusMessage.value = if (mediaItems.isNotEmpty()) {
                "Uploading in background. Check progress at the top of your feed."
            } else {
                "Publishing post..."
            }
        }
    }

    fun enqueueBackgroundReel(
        context: Context,
        videoUri: Uri,
        description: String,
        musicTitle: String
    ) {
        val profile = myProfile.value ?: UserProfile(uid = currentUserId, fullName = "Meet User")
        viewModelScope.launch {
            val checker = limitChecker
            if (checker != null) {
                val allowed = checker(
                    profile,
                    ConsumeLimitRequest(actionType = "REEL", postSubType = "VIDEO", mediaCount = 1)
                )
                if (!allowed) return@launch
            }
            BackgroundUploadManager.enqueueReelUpload(
                context = context,
                uid = currentUserId,
                authorName = profile.fullName,
                authorUsername = profile.username,
                authorAvatarUrl = profile.avatarUrl,
                authorVerified = profile.verified,
                authorBadgeType = profile.badgeType,
                videoUri = videoUri,
                description = description,
                musicTitle = musicTitle
            )
            _statusMessage.value = "Uploading reel in background..."
        }
    }

    fun cancelUploadTask(context: Context, taskId: String) {
        BackgroundUploadManager.cancelUpload(context, taskId)
    }

    fun retryUploadTask(context: Context, taskId: String) {
        BackgroundUploadManager.retryUpload(context, taskId)
    }

    fun dismissUploadTask(taskId: String) {
        BackgroundUploadManager.dismissTask(taskId)
    }

    fun reactToPost(postId: String, reaction: ReactionType) {
        val actor = myProfile.value ?: UserProfile(uid = currentUserId, fullName = "Meet User")
        viewModelScope.launch {
            repository.toggleReaction(postId, reaction, actor, backendApi)
                .onFailure { _statusMessage.value = it.localizedMessage }
        }
    }

    fun addComment(postId: String, text: String, parentId: String = "") {
        if (text.isBlank()) return
        val author = myProfile.value ?: UserProfile(uid = currentUserId, fullName = "Meet User")
        viewModelScope.launch {
            repository.addComment(postId, text, author, parentId, backendApi)
                .onFailure { _statusMessage.value = it.localizedMessage }
        }
    }

    fun toggleSavePost(post: PostItem, save: Boolean) {
        viewModelScope.launch {
            repository.toggleSavePost(post, save)
                .onSuccess { _statusMessage.value = if (save) "Saved post" else "Removed from saved" }
                .onFailure { _statusMessage.value = it.localizedMessage }
        }
    }

    fun votePoll(postId: String, option: String) {
        viewModelScope.launch { repository.votePoll(postId, option) }
    }

    fun deletePost(postId: String) {
        viewModelScope.launch {
            repository.deletePost(postId)
                .onSuccess { _statusMessage.value = "Post deleted" }
        }
    }

    fun reportContent(targetType: String, targetId: String, reason: String) {
        viewModelScope.launch {
            repository.submitReport(targetType, targetId, reason)
                .onSuccess { _statusMessage.value = "Report submitted for moderation review" }
                .onFailure { _statusMessage.value = it.localizedMessage }
        }
    }

    fun createStory(overlayText: String, mediaUri: Uri?, isVideo: Boolean, bgHex: String, musicTitle: String) {
        viewModelScope.launch {
            val profile = myProfile.value ?: UserProfile(uid = currentUserId, fullName = "Meet User")
            val checker = limitChecker
            if (checker != null) {
                val allowed = checker(
                    profile,
                    ConsumeLimitRequest(
                        actionType = "STORY",
                        postSubType = if (isVideo) "VIDEO" else "IMAGE",
                        mediaCount = if (mediaUri != null) 1 else 0
                    )
                )
                if (!allowed) return@launch
            }
            var mediaUrl = ""
            if (mediaUri != null) {
                val bucket = if (isVideo) SupabaseBuckets.STORIES_VIDEOS else SupabaseBuckets.STORIES_IMAGES
                var failed = false
                storage.uploadMedia(bucket, currentUserId, mediaUri, isVideo, backendApi).collect { state ->
                    _uploadState.value = state
                    if (state is UploadProgressState.Success) mediaUrl = state.publicUrl
                    if (state is UploadProgressState.Error) {
                        _statusMessage.value = state.message
                        failed = true
                    }
                }
                if (failed) return@launch
            }
            val story = StoryItem(
                authorId = currentUserId,
                authorName = profile.fullName,
                authorAvatarUrl = profile.avatarUrl,
                mediaType = if (mediaUri == null) "TEXT" else if (isVideo) "VIDEO" else "IMAGE",
                mediaUrl = mediaUrl,
                overlayText = overlayText.trim(),
                backgroundHex = bgHex,
                musicTitle = musicTitle.trim()
            )
            repository.createStory(story)
                .onSuccess { _statusMessage.value = "24-hour story published" }
                .onFailure { _statusMessage.value = it.localizedMessage }
            _uploadState.value = null
        }
    }

    fun markStoryViewed(storyId: String) {
        viewModelScope.launch { repository.markStoryViewed(storyId) }
    }

    fun publishReel(videoUri: Uri, description: String, musicTitle: String) {
        viewModelScope.launch {
            val profile = myProfile.value ?: UserProfile(uid = currentUserId, fullName = "Meet User")
            val checker = limitChecker
            if (checker != null) {
                val allowed = checker(
                    profile,
                    ConsumeLimitRequest(
                        actionType = "REEL",
                        postSubType = "VIDEO",
                        mediaCount = 1
                    )
                )
                if (!allowed) return@launch
            }
            var videoUrl = ""
            var failed = false
            storage.uploadMedia(SupabaseBuckets.REELS_VIDEOS, currentUserId, videoUri, isVideo = true, backendApi = backendApi).collect { state ->
                _uploadState.value = state
                if (state is UploadProgressState.Success) videoUrl = state.publicUrl
                if (state is UploadProgressState.Error) {
                    _statusMessage.value = state.message
                    failed = true
                }
            }
            if (failed) return@launch
            val tags = Regex("#([A-Za-z0-9_]+)").findAll(description).map { it.groupValues[1] }.toList()
            repository.publishReel(
                ReelItem(
                    authorId = currentUserId,
                    authorName = profile.fullName,
                    authorUsername = profile.username,
                    authorAvatarUrl = profile.avatarUrl,
                    authorVerified = profile.verified,
                    authorBadgeType = profile.badgeType,
                    videoUrl = videoUrl,
                    description = description.trim(),
                    musicTitle = musicTitle.ifBlank { "Original Audio" },
                    hashtags = tags
                )
            ).onSuccess { _statusMessage.value = "Reel published!" }
                .onFailure { _statusMessage.value = it.localizedMessage }
            _uploadState.value = null
        }
    }

    private val trackedReelViewsInSession = mutableSetOf<String>()

    fun trackValidatedReelView(reelId: String, watchedMs: Long) {
        if (reelId.isBlank() || watchedMs < 2500L) return
        if (!trackedReelViewsInSession.add(reelId)) return
        viewModelScope.launch {
            repository.trackValidatedReelView(reelId, watchedMs, backendApi)
                .onSuccess { res ->
                    if (!res.counted && res.reason == "WATCH_TIME_TOO_SHORT") {
                        trackedReelViewsInSession.remove(reelId)
                    }
                }
                .onFailure {
                    trackedReelViewsInSession.remove(reelId)
                }
        }
    }

    suspend fun openDirectChat(peerUid: String): String? {
        return repository.ensureDirectChat(peerUid).getOrNull()
    }

    fun sendChatMessage(
        chatId: String,
        text: String,
        mediaUri: Uri? = null,
        isVideo: Boolean = false,
        peerUid: String = ""
    ) {
        viewModelScope.launch {
            val profile = myProfile.value ?: UserProfile(uid = currentUserId, fullName = "Meet User")
            var mediaUrl = ""
            var objectPath = ""
            if (mediaUri != null) {
                var uploadFailed = false
                storage.uploadMedia(SupabaseBuckets.CHAT_MEDIA, currentUserId, mediaUri, isVideo, backendApi).collect { state ->
                    _uploadState.value = state
                    if (state is UploadProgressState.Success) {
                        mediaUrl = state.publicUrl
                        objectPath = state.objectPath
                    }
                    if (state is UploadProgressState.Error) {
                        _statusMessage.value = state.message
                        uploadFailed = true
                    }
                }
                _uploadState.value = null
                if (uploadFailed) return@launch
            }
            val msg = ChatMessage(
                senderUid = currentUserId,
                senderName = profile.fullName,
                type = when {
                    mediaUri != null && isVideo -> "VIDEO"
                    mediaUri != null -> "IMAGE"
                    else -> "TEXT"
                },
                text = text.trim(),
                mediaUrl = mediaUrl,
                mediaBucketPath = objectPath
            )
            repository.sendMessage(chatId, msg, peerUid, backendApi)
                .onFailure { _statusMessage.value = it.localizedMessage }
        }
    }

    fun setTyping(chatId: String, typing: Boolean) {
        viewModelScope.launch { repository.setTyping(chatId, typing) }
    }

    fun sendFriendRequest(targetUid: String) {
        if (!isValidFirebaseKey(targetUid) || targetUid == currentUserId) {
            _statusMessage.value = "Invalid user selected"
            return
        }
        if (targetUid in _processingFriendUids.value) return
        val me = myProfile.value ?: UserProfile(uid = currentUserId, fullName = "Meet User")
        viewModelScope.launch {
            _processingFriendUids.update { it + targetUid }
            try {
                repository.sendFriendRequest(targetUid, me, backendApi)
                    .onSuccess { _statusMessage.value = "Friend request sent & notification queued" }
                    .onFailure { _statusMessage.value = it.localizedMessage ?: "Could not send friend request" }
            } finally {
                _processingFriendUids.update { it - targetUid }
            }
        }
    }

    fun cancelFriendRequest(targetUid: String) {
        if (!isValidFirebaseKey(targetUid)) return
        if (targetUid in _processingFriendUids.value) return
        viewModelScope.launch {
            _processingFriendUids.update { it + targetUid }
            try {
                repository.cancelFriendRequest(targetUid)
                    .onSuccess { _statusMessage.value = "Friend request cancelled" }
                    .onFailure { _statusMessage.value = it.localizedMessage ?: "Failed to cancel request" }
            } finally {
                _processingFriendUids.update { it - targetUid }
            }
        }
    }

    fun acceptFriendRequest(req: FriendRequestItem) {
        val senderUid = resolveFriendRequestSenderUid(req)
        if (!isValidFirebaseKey(senderUid) || senderUid == currentUserId) {
            _statusMessage.value = "This friend request has an invalid sender."
            return
        }
        if (senderUid in _processingFriendUids.value) return
        val me = myProfile.value ?: UserProfile(uid = currentUserId, fullName = "Meet User")
        viewModelScope.launch {
            _processingFriendUids.update { it + senderUid }
            try {
                repository.acceptFriendRequest(req, me, backendApi)
                    .onSuccess { message ->
                        _statusMessage.value = message
                        launch(Dispatchers.IO) { starsClient.syncFriendCountsRemote(senderUid) }
                    }
                    .onFailure { _statusMessage.value = it.localizedMessage ?: "Failed to accept request" }
            } finally {
                _processingFriendUids.update { it - senderUid }
            }
        }
    }

    fun rejectFriendRequest(req: FriendRequestItem) {
        val senderUid = resolveFriendRequestSenderUid(req).ifBlank { req.requestId.trim() }
        if (!isValidFirebaseKey(senderUid)) {
            _statusMessage.value = "Invalid friend request"
            return
        }
        if (senderUid in _processingFriendUids.value) return
        viewModelScope.launch {
            _processingFriendUids.update { it + senderUid }
            try {
                repository.rejectFriendRequest(req)
                    .onSuccess { _statusMessage.value = "Friend request declined" }
                    .onFailure { _statusMessage.value = it.localizedMessage ?: "Failed to decline request" }
            } finally {
                _processingFriendUids.update { it - senderUid }
            }
        }
    }

    fun removeFriend(friendUid: String) {
        if (!isValidFirebaseKey(friendUid)) return
        if (friendUid in _processingFriendUids.value) return
        viewModelScope.launch {
            _processingFriendUids.update { it + friendUid }
            try {
                repository.removeFriend(friendUid)
                    .onSuccess {
                        _statusMessage.value = "Removed from friends"
                        launch(Dispatchers.IO) { starsClient.syncFriendCountsRemote(friendUid) }
                    }
                    .onFailure { _statusMessage.value = it.localizedMessage ?: "Failed to remove friend" }
            } finally {
                _processingFriendUids.update { it - friendUid }
            }
        }
    }

    fun toggleFollow(targetUid: String, follow: Boolean) {
        val me = myProfile.value ?: UserProfile(uid = currentUserId, fullName = "Meet User")
        viewModelScope.launch {
            repository.followUser(targetUid, follow, me, backendApi)
                .onSuccess { _statusMessage.value = if (follow) "Following" else "Unfollowed" }
                .onFailure { _statusMessage.value = it.localizedMessage ?: "Follow update failed" }
        }
    }

    fun updateProfile(updated: UserProfile, avatarUri: Uri?, coverUri: Uri?) {
        val previousHandle = myProfile.value?.username.orEmpty()
        viewModelScope.launch {
            var nextAvatar = updated.avatarUrl
            var nextCover = updated.coverUrl
            if (avatarUri != null) {
                var failed = false
                storage.uploadMedia(SupabaseBuckets.PROFILE_IMAGES, currentUserId, avatarUri, false, backendApi).collect { s ->
                    _uploadState.value = s
                    if (s is UploadProgressState.Success) nextAvatar = s.publicUrl
                    if (s is UploadProgressState.Error) {
                        _statusMessage.value = s.message
                        failed = true
                    }
                }
                if (failed) {
                    _uploadState.value = null
                    return@launch
                }
            }
            if (coverUri != null) {
                var failed = false
                storage.uploadMedia(SupabaseBuckets.COVER_IMAGES, currentUserId, coverUri, false, backendApi).collect { s ->
                    _uploadState.value = s
                    if (s is UploadProgressState.Success) nextCover = s.publicUrl
                    if (s is UploadProgressState.Error) {
                        _statusMessage.value = s.message
                        failed = true
                    }
                }
                if (failed) {
                    _uploadState.value = null
                    return@launch
                }
            }
            _uploadState.value = null
            repository.claimAndSaveProfile(updated.copy(avatarUrl = nextAvatar, coverUrl = nextCover), previousHandle)
                .onSuccess { _statusMessage.value = "Profile saved" }
                .onFailure { _statusMessage.value = it.localizedMessage ?: "Failed to save profile" }
        }
    }

    fun createGroup(name: String, desc: String, privacy: String, rules: String) {
        viewModelScope.launch {
            repository.createGroup(name, desc, privacy, rules)
                .onSuccess { _statusMessage.value = "Group created" }
        }
    }

    fun joinGroup(groupId: String) {
        viewModelScope.launch {
            repository.joinGroup(groupId)
                .onSuccess { _statusMessage.value = "Joined group" }
        }
    }

    fun createPage(name: String, category: String, bio: String, website: String) {
        viewModelScope.launch {
            repository.createPage(name, category, bio, website)
                .onSuccess { _statusMessage.value = "Business page created" }
        }
    }

    fun markNotificationRead(notificationId: String) {
        viewModelScope.launch { repository.markNotificationRead(currentUserId, notificationId) }
    }

    fun markAllNotificationsRead() {
        val ids = notifications.value.filter { !it.read }.map { it.notificationId }
        viewModelScope.launch { repository.markAllNotificationsRead(currentUserId, ids) }
    }

    fun submitVerificationRequest(category: String, reason: String, referenceUrl: String) {
        val me = myProfile.value ?: UserProfile(uid = currentUserId, fullName = "Meet User")
        viewModelScope.launch {
            repository.submitVerificationRequest(me, category, reason, referenceUrl)
                .onSuccess { _statusMessage.value = "Verification badge application submitted for Admin review." }
                .onFailure { _statusMessage.value = it.localizedMessage ?: "Failed to submit verification request" }
        }
    }

    fun adminReviewVerificationRequest(targetUid: String, approved: Boolean, reviewNote: String = "") {
        viewModelScope.launch {
            repository.adminReviewVerificationRequest(targetUid, approved, reviewNote, backendApi)
                .onSuccess {
                    _statusMessage.value = if (approved) "Verified badge approved!" else "Verification request rejected"
                }
                .onFailure { _statusMessage.value = it.localizedMessage ?: "Admin action failed (check admin privileges)" }
        }
    }

    fun adminSetUserVerified(targetUid: String, verified: Boolean) {
        viewModelScope.launch {
            repository.adminSetUserVerified(targetUid, verified, backendApi)
                .onSuccess {
                    _statusMessage.value = if (verified) "Blue verified badge granted" else "Verified badge removed"
                }
                .onFailure { _statusMessage.value = it.localizedMessage ?: "Admin action failed (check admin privileges)" }
        }
    }

    fun adminSetUserStatus(targetUid: String, status: String) {
        viewModelScope.launch {
            repository.adminSetUserStatus(targetUid, status)
                .onSuccess { _statusMessage.value = "User status updated to $status" }
                .onFailure { _statusMessage.value = it.localizedMessage ?: "Status update failed" }
        }
    }

    fun adminDismissReport(reportId: String) {
        viewModelScope.launch {
            repository.adminDismissReport(reportId)
                .onSuccess { _statusMessage.value = "Report dismissed" }
        }
    }

    fun adminReviewAdCampaign(campaignId: String, approved: Boolean) {
        viewModelScope.launch {
            repository.adminReviewAdCampaign(campaignId, approved)
                .onSuccess { _statusMessage.value = if (approved) "Ad campaign approved" else "Ad campaign rejected" }
                .onFailure { _statusMessage.value = it.localizedMessage ?: "Campaign review failed" }
        }
    }

    fun fetchEligibility() {
        viewModelScope.launch {
            if (backendApi == null) return@launch
            runCatching { backendApi.getCreatorEligibility() }
                .onSuccess { _eligibility.value = it }
        }
    }

    fun requestWithdrawal(amountInr: Double, method: String, destination: String) {
        viewModelScope.launch {
            if (backendApi == null) {
                _statusMessage.value = "Backend API URL not configured. Set BACKEND_API_BASE_URL in Secrets."
                return@launch
            }
            val details = if (method == "UPI") mapOf("upiId" to destination) else mapOf("accountNumber" to destination)
            runCatching { backendApi.requestWithdrawal(WithdrawalApiRequest(amountInr, method, details)) }
                .onSuccess { _statusMessage.value = "Withdrawal request submitted for admin approval" }
                .onFailure { _statusMessage.value = it.localizedMessage ?: "Withdrawal request failed" }
        }
    }

    fun createRazorpayOrder(purpose: String, targetId: String, amountInr: Double) {
        viewModelScope.launch {
            if (backendApi == null || !FirebaseProvider.isRazorpayConfigured()) {
                _statusMessage.value = "Payment gateway pending configuration: set BACKEND_API_BASE_URL and RAZORPAY_KEY_ID."
                return@launch
            }
            runCatching { backendApi.createPaymentOrder(CreateOrderRequest(purpose, targetId, amountInr)) }
                .onSuccess { order -> _statusMessage.value = "Verified Razorpay order created: ${order.orderId}" }
                .onFailure { _statusMessage.value = it.localizedMessage ?: "Order creation failed" }
        }
    }

    fun submitAdCampaign(title: String, placement: String, location: String, dailyBudget: Double, totalBudget: Double) {
        viewModelScope.launch {
            repository.submitAdCampaign(
                AdCampaign(
                    title = title.trim(),
                    placement = placement,
                    targetLocation = location.trim(),
                    dailyBudgetInr = dailyBudget,
                    totalBudgetInr = totalBudget
                )
            ).onSuccess { _statusMessage.value = "Ad campaign submitted for admin approval" }
        }
    }

    fun recordSearch(query: String) {
        viewModelScope.launch { prefs.addSearchQuery(query) }
    }

    fun clearSearchHistory() {
        viewModelScope.launch { prefs.clearSearchHistory() }
    }

    fun setDarkMode(enabled: Boolean) {
        viewModelScope.launch { prefs.setDarkMode(enabled) }
    }

    fun setPersonalizedAdsConsent(enabled: Boolean) {
        viewModelScope.launch { prefs.setPersonalizedAdsConsent(enabled) }
    }

    fun deleteAccount(onComplete: () -> Unit) {
        viewModelScope.launch {
            repository.deleteAccountData(currentUserId)
                .onSuccess { onComplete() }
                .onFailure { _statusMessage.value = it.localizedMessage ?: "Re-authenticate before deleting account" }
        }
    }
}
