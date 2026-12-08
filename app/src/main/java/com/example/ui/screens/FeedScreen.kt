package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Comment
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.core.MeetFeedRanker
import com.example.core.deduplicatePosts
import com.example.data.UploadProgressState
import com.example.model.*
import com.example.ui.components.*
import com.example.ui.theme.MeetBlue
import com.example.viewmodel.CommunityViewModel
import com.example.viewmodel.MeetViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedScreen(
    viewModel: MeetViewModel,
    communityViewModel: CommunityViewModel,
    onOpenCreatePost: (String) -> Unit,
    onOpenReels: () -> Unit,
    onOpenEvents: () -> Unit,
    onOpenGroups: () -> Unit,
    onOpenPages: () -> Unit,
    onOpenProfile: (String) -> Unit,
    onOpenCompleteProfile: () -> Unit = {},
    onOpenSearch: (String) -> Unit = {},
    platformViewModel: com.example.viewmodel.PlatformViewModel? = null
) {
    val context = LocalContext.current
    val myProfile by viewModel.myProfile.collectAsStateWithLifecycle()
    val allUsers by viewModel.allUsers.collectAsStateWithLifecycle()
    val usersByUid by viewModel.usersByUid.collectAsStateWithLifecycle()
    val rawPosts by viewModel.posts.collectAsStateWithLifecycle()
    val stories by viewModel.stories.collectAsStateWithLifecycle()
    val campaigns by viewModel.adCampaigns.collectAsStateWithLifecycle()
    val friendIds by viewModel.friendIds.collectAsStateWithLifecycle()
    val followingIds by viewModel.followingIds.collectAsStateWithLifecycle()
    val feedPrefs by communityViewModel.feedPreferences.collectAsStateWithLifecycle()
    val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()
    val hasInitialFeedLoaded by viewModel.hasInitialFeedLoaded.collectAsStateWithLifecycle()
    val feedError by viewModel.feedError.collectAsStateWithLifecycle()
    val rankingEpoch by viewModel.feedRankingEpoch.collectAsStateWithLifecycle()
    val uploadState by viewModel.uploadState.collectAsStateWithLifecycle()
    val uploadTasks by viewModel.uploadQueueTasks.collectAsStateWithLifecycle()
    val badgesMap by (platformViewModel?.userBadgesMap?.collectAsStateWithLifecycle() ?: remember { mutableStateOf(emptyMap()) })
    val sponsoredPosts by (platformViewModel?.sponsoredPosts?.collectAsStateWithLifecycle() ?: remember { mutableStateOf(emptyList()) })
    val adminNotices by (platformViewModel?.adminNotices?.collectAsStateWithLifecycle() ?: remember { mutableStateOf(emptyList()) })
    val allPostReactions by viewModel.allPostReactions.collectAsStateWithLifecycle()

    var showCreateStory by remember { mutableStateOf(false) }
    var activeStory by remember { mutableStateOf<StoryItem?>(null) }
    var activeCommentsPost by remember { mutableStateOf<PostItem?>(null) }
    var activeShareContent by remember { mutableStateOf<com.example.core.ShareTargetContent?>(null) }
    var viewerImages by remember { mutableStateOf<Pair<List<String>, Int>?>(null) }
    var fabExpanded by remember { mutableStateOf(false) }
    var feedFilter by remember { mutableStateOf("ALL") }
    var pageSizeLimit by remember { mutableIntStateOf(15) }
    var reminderDismissed by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    BackHandler(enabled = fabExpanded) {
        fabExpanded = false
    }

    val initialLoading = !hasInitialFeedLoaded && rawPosts.isEmpty() && feedError == null

    val now = remember(rawPosts, rankingEpoch.generation, adminNotices, sponsoredPosts) { System.currentTimeMillis() }
    val filteredPosts = remember(rawPosts, feedPrefs, friendIds, followingIds, feedFilter, rankingEpoch) {
        val eligible = rawPosts.filter { p ->
            val hidden = feedPrefs.hiddenPostIds.containsKey(p.postId)
            val blocked = feedPrefs.blockedUids.containsKey(p.authorId)
            val snoozed = (feedPrefs.snoozedUntil[p.authorId] ?: 0L) > now
            val futureScheduled = p.scheduledAt > now && p.authorId != viewModel.currentUserId
            val filterOk = when (feedFilter) {
                "FRIENDS" -> p.authorId in friendIds || p.authorId == viewModel.currentUserId
                "FAVORITES" -> feedPrefs.closeFriendUids.containsKey(p.authorId) || p.authorId in followingIds
                "POLLS" -> p.pollOptions.isNotEmpty()
                else -> true
            }
            !hidden && !blocked && !snoozed && !futureScheduled && filterOk
        }
        MeetFeedRanker.rankAndDiversifyPosts(
            posts = eligible,
            feedSeed = rankingEpoch.seed,
            exposureMap = rankingEpoch.exposureSnapshot,
            recentlyFrontedIds = rankingEpoch.recentlyFrontedIds,
            previousFirstPostId = rankingEpoch.previousFirstPostId,
            friendIds = friendIds,
            closeFriendUids = feedPrefs.closeFriendUids.keys,
            currentUserId = viewModel.currentUserId,
            nowMs = now
        )
    }

    val visiblePosts = remember(filteredPosts, pageSizeLimit) {
        deduplicatePosts(filteredPosts).take(pageSizeLimit)
    }
    LaunchedEffect(visiblePosts) {
        viewModel.updateCurrentTopPostIds(visiblePosts.take(6).map { it.postId })
    }
    LaunchedEffect(rankingEpoch.generation) {
        if (rankingEpoch.generation > 0) {
            pageSizeLimit = 15
            runCatching { listState.animateScrollToItem(0) }
        }
    }
    LaunchedEffect(listState, filteredPosts.size, visiblePosts.size) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .collect { lastVisible ->
                if (visiblePosts.size < filteredPosts.size && lastVisible >= listState.layoutInfo.totalItemsCount - 3) {
                    pageSizeLimit += 15
                }
            }
    }
    val visiblePostIdSet = remember(visiblePosts) { visiblePosts.map { it.postId }.toSet() }
    LaunchedEffect(listState, visiblePostIdSet) {
        if (visiblePostIdSet.isEmpty()) return@LaunchedEffect
        snapshotFlow {
            listState.layoutInfo.visibleItemsInfo
                .mapNotNull { info -> (info.key as? String)?.takeIf { it in visiblePostIdSet } }
        }
            .distinctUntilChanged()
            .collect { onScreenPostIds ->
                if (onScreenPostIds.isNotEmpty()) {
                    viewModel.markFeedPostsViewed(onScreenPostIds)
                    platformViewModel?.markPostsSeenInSession(onScreenPostIds)
                }
            }
    }
    val activeAds = remember(campaigns) { campaigns.filter { it.status == "ACTIVE" && it.placement == "FEED" } }
    val activeNotices = remember(adminNotices, now) {
        adminNotices.filter { it.enabled && (it.startsAt <= now) && (it.endsAt == 0L || it.endsAt >= now) }
    }
    val activeSponsored = remember(sponsoredPosts, now) {
        sponsoredPosts.filter { it.active && (it.startsAt <= now) && (it.endsAt == 0L || it.endsAt >= now) }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = { viewModel.refreshFeed() },
            modifier = Modifier.fillMaxSize()
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (uploadState is UploadProgressState.Uploading) {
                    item {
                        val pct = (uploadState as UploadProgressState.Uploading).percent
                        LinearProgressIndicator(progress = { pct / 100f }, modifier = Modifier.fillMaxWidth())
                    }
                }
                if (uploadTasks.any { it.stage != com.example.upload.UploadQueueStage.CANCELLED }) {
                    item(key = "upload_queue_banner") {
                        UploadQueueStatusBanner(
                            tasks = uploadTasks,
                            onCancel = { id -> viewModel.cancelUploadTask(context, id) },
                            onRetry = { id -> viewModel.retryUploadTask(context, id) },
                            onDismiss = { id -> viewModel.dismissUploadTask(id) }
                        )
                    }
                }

                // Facebook-Style Composer Card
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(0.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                UserAvatar(
                                    imageUrl = myProfile?.avatarUrl.orEmpty(),
                                    name = myProfile?.fullName ?: "Me",
                                    size = 42.dp,
                                    isOnline = true,
                                    updatedAt = myProfile?.updatedAt ?: 0L,
                                    onClick = { onOpenProfile(viewModel.currentUserId) }
                                )
                                Surface(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(44.dp)
                                        .clip(RoundedCornerShape(22.dp))
                                        .clickable { onOpenCreatePost("POST") }
                                        .testTag("open_create_post_button"),
                                    color = MaterialTheme.colorScheme.background
                                ) {
                                    Box(
                                        modifier = Modifier.padding(horizontal = 16.dp),
                                        contentAlignment = Alignment.CenterStart
                                    ) {
                                        Text(
                                            text = stringResource(R.string.action_create_post),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceEvenly
                            ) {
                                TextButton(onClick = onOpenReels, modifier = Modifier.testTag("feed_reel_shortcut_button")) {
                                    Icon(Icons.Default.Movie, contentDescription = null, tint = Color(0xFFEF4444))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.action_reel))
                                }
                                TextButton(onClick = { onOpenCreatePost("PHOTO") }, modifier = Modifier.testTag("feed_photo_button")) {
                                    Icon(Icons.Default.PhotoLibrary, contentDescription = null, tint = Color(0xFF22C55E))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.action_photo_video))
                                }
                                TextButton(onClick = { onOpenCreatePost("FEELING") }, modifier = Modifier.testTag("feed_feeling_button")) {
                                    Icon(Icons.Default.EmojiEmotions, contentDescription = null, tint = Color(0xFFF59E0B))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.action_feeling))
                                }
                            }
                        }
                    }
                }

                // Stories Carousel
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(0.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            item {
                                AddStoryTile(
                                    avatarUrl = myProfile?.avatarUrl.orEmpty(),
                                    updatedAt = myProfile?.updatedAt ?: 0L,
                                    onClick = { showCreateStory = true }
                                )
                            }
                            items(stories, key = { it.storyId }) { story ->
                                StoryTile(
                                    story = story,
                                    liveAuthor = usersByUid[story.authorId],
                                    onClick = {
                                        viewModel.markStoryViewed(story.storyId)
                                        activeStory = story
                                    }
                                )
                            }
                        }
                    }
                }

                // Feed Ranking Filter Bar
                item {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(listOf("ALL" to "All Posts", "FRIENDS" to "Friends", "FAVORITES" to "Following & Favorites", "POLLS" to "Polls")) { (key, lbl) ->
                            FilterChip(
                                selected = feedFilter == key,
                                onClick = { feedFilter = key },
                                label = { Text(lbl) }
                            )
                        }
                    }
                }

                // Non-blocking Profile Completion Reminder Banner
                if (!reminderDismissed && myProfile != null && myProfile!!.profileSkipped && !myProfile!!.profileCompleted) {
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Complete your profile", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                                    Text("Add your photo and bio so friends can find you.", style = MaterialTheme.typography.bodySmall)
                                }
                                Row {
                                    TextButton(onClick = onOpenCompleteProfile) { Text("Update") }
                                    IconButton(onClick = { reminderDismissed = true }) {
                                        Icon(Icons.Default.Close, contentDescription = "Dismiss reminder")
                                    }
                                }
                            }
                        }
                    }
                }

                // Active Admin Notices
                items(activeNotices.distinctBy { it.noticeId }, key = { "notice_${it.noticeId}" }) { notice ->
                    LaunchedEffect(notice.noticeId) {
                        platformViewModel?.recordImpression(notice.noticeId, "NOTICE")
                    }
                    AdminNoticeCard(
                        notice = notice,
                        onOpenLink = { url ->
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                            }
                        }
                    )
                }

                feedError?.let { errMsg ->
                    item(key = "feed_error_banner") {
                        Card(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = errMsg,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = { viewModel.refreshFeed() }) {
                                    Text("Retry")
                                }
                            }
                        }
                    }
                }

                if (initialLoading && visiblePosts.isEmpty()) {
                    items(3) { SkeletonPostPlaceholder() }
                } else if (feedError != null && visiblePosts.isEmpty()) {
                    item {
                        EmptyStateCard(
                            icon = Icons.Default.WifiOff,
                            title = "Could not load feed",
                            subtitle = feedError ?: "Check your connection and try again.",
                            actionLabel = "Retry",
                            onAction = { viewModel.refreshFeed() }
                        )
                    }
                } else if (visiblePosts.isEmpty()) {
                    item {
                        EmptyStateCard(
                            icon = Icons.Default.DynamicFeed,
                            title = "Your Meet Feed is ready",
                            subtitle = "Share your first photo, poll, check-in, or video story to connect with friends.",
                            actionLabel = "Create First Post",
                            onAction = { onOpenCreatePost("POST") }
                        )
                    }
                } else {
                    visiblePosts.forEachIndexed { index, post ->
                        item(key = post.postId) {
                            val reactions = allPostReactions[post.postId].orEmpty()
                            val liveAuthor = usersByUid[post.authorId]
                            val resolvedBadge = badgesMap[post.authorId]?.name
                                ?: liveAuthor?.badgeType?.takeIf { it.isNotBlank() }
                                ?: post.authorBadgeType
                            val syncedPost = post.copy(
                                authorName = liveAuthor?.fullName?.ifBlank { post.authorName } ?: post.authorName,
                                authorAvatarUrl = liveAuthor?.avatarUrl?.ifBlank { post.authorAvatarUrl } ?: post.authorAvatarUrl,
                                authorVerified = liveAuthor?.verified ?: post.authorVerified,
                                authorBadgeType = resolvedBadge
                            )
                            PostCard(
                                post = syncedPost,
                                currentUserId = viewModel.currentUserId,
                                reactionsMap = reactions,
                                authorUpdatedAt = liveAuthor?.updatedAt ?: post.createdAt,
                                onReact = { reaction -> viewModel.reactToPost(post.postId, reaction) },
                                onCommentClick = { activeCommentsPost = syncedPost },
                                onShareClick = {
                                    activeShareContent = com.example.core.MeetShareHelper.buildPostShareContent(
                                        postId = syncedPost.postId,
                                        authorName = syncedPost.authorName,
                                        excerpt = syncedPost.text
                                    )
                                },
                                onSaveClick = { viewModel.toggleSavePost(syncedPost, true) },
                                onVotePoll = { opt -> viewModel.votePoll(post.postId, opt) },
                                onHidePost = { communityViewModel.hidePost(post.postId) },
                                onSnoozeUser = { communityViewModel.snoozeUser(post.authorId) },
                                onBlockUser = { communityViewModel.blockUser(post.authorId, true) },
                                onDelete = { viewModel.deletePost(post.postId) },
                                onReport = { viewModel.reportContent("POST", post.postId, "Inappropriate content") },
                                onAuthorClick = { if (post.authorId.isNotBlank()) onOpenProfile(post.authorId) },
                                onHashtagClick = onOpenSearch,
                                onMentionClick = { handle ->
                                    viewModel.resolveUidByUsername(handle)?.let(onOpenProfile)
                                },
                                onMediaClick = { idx ->
                                    if (syncedPost.mediaUrls.isNotEmpty()) {
                                        viewerImages = syncedPost.mediaUrls to idx
                                    }
                                }
                            )
                        }
                        if (activeSponsored.isNotEmpty() && (index + 1) % 4 == 0) {
                            val sp = activeSponsored[((index + 1) / 4 - 1) % activeSponsored.size]
                            item(key = "sp_${sp.sponsoredId}_$index") {
                                LaunchedEffect(sp.sponsoredId) {
                                    platformViewModel?.recordImpression(sp.sponsoredId, "SPONSORED")
                                }
                                SponsoredFeedCard(
                                    sponsored = sp,
                                    onActionClick = { url ->
                                        if (url.startsWith("https://") || url.startsWith("http://")) {
                                            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                                        }
                                    }
                                )
                            }
                        }
                    }
                    if (filteredPosts.size > visiblePosts.size) {
                        item {
                            Box(modifier = Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                                OutlinedButton(onClick = { pageSizeLimit += 15 }) {
                                    Text("Load More Posts (${filteredPosts.size - visiblePosts.size} more)")
                                }
                            }
                        }
                    }
                }

                // Approved Sponsored Ad Cards
                items(activeAds, key = { it.campaignId }) { ad ->
                    Card(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                Text(ad.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                AssistChip(onClick = {}, label = { Text(stringResource(R.string.label_sponsored)) })
                            }
                            if (ad.mediaUrl.isNotBlank()) {
                                AsyncImage(
                                    model = ad.mediaUrl,
                                    contentDescription = ad.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(12.dp))
                                )
                            }
                            Text("Targeted: ${ad.targetLocation}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }

        // Animated 11-Action Expandable FAB Menu
        val rotation by animateFloatAsState(if (fabExpanded) 45f else 0f, animationSpec = spring(), label = "fab_rot")
        if (fabExpanded) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.35f))
                    .clickable { fabExpanded = false }
            )
        }
        Column(
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            AnimatedVisibility(
                visible = fabExpanded,
                enter = fadeIn() + slideInVertically(initialOffsetY = { it / 2 }),
                exit = fadeOut() + slideOutVertically(targetOffsetY = { it / 2 })
            ) {
                val actions = listOf(
                    Triple("Create Post", Icons.Default.EditNote) { onOpenCreatePost("POST") },
                    Triple("Upload Photo", Icons.Default.PhotoLibrary) { onOpenCreatePost("PHOTO") },
                    Triple("Upload Video", Icons.Default.VideoCall) { onOpenCreatePost("VIDEO") },
                    Triple("Create Story", Icons.Default.AutoStories) { showCreateStory = true },
                    Triple("Create Reel", Icons.Default.Movie) { onOpenReels() },
                    Triple("Create Poll", Icons.Default.Poll) { onOpenCreatePost("POLL") },
                    Triple("Check In", Icons.Default.LocationOn) { onOpenCreatePost("CHECKIN") },
                    Triple("Create Event", Icons.Default.Event) { onOpenEvents() },
                    Triple("Create Group", Icons.Default.Groups) { onOpenGroups() },
                    Triple("Create Page", Icons.Default.Flag) { onOpenPages() }
                )
                Card(
                    shape = RoundedCornerShape(20.dp),
                    elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
                    modifier = Modifier.widthIn(min = 210.dp).heightIn(max = 390.dp)
                ) {
                    LazyColumn(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(actions) { (title, icon, callback) ->
                            FabMenuRow(title = title, icon = icon) {
                                fabExpanded = false
                                callback()
                            }
                        }
                    }
                }
            }
            FloatingActionButton(
                onClick = { fabExpanded = !fabExpanded },
                containerColor = MeetBlue,
                contentColor = Color.White,
                modifier = Modifier.testTag("home_expandable_fab")
            ) {
                Icon(
                    Icons.Default.Add,
                    contentDescription = if (fabExpanded) "Close create menu" else "Open create menu",
                    modifier = Modifier.rotate(rotation)
                )
            }
        }
    }

    if (showCreateStory) {
        CreateStoryDialog(
            onDismiss = { showCreateStory = false },
            onPublish = { overlayText, uri, isVideo, bgHex, music ->
                viewModel.createStory(overlayText, uri, isVideo, bgHex, music)
                showCreateStory = false
            }
        )
    }

    activeStory?.let { story ->
        StoryViewerDialog(
            story = story,
            liveAuthor = usersByUid[story.authorId],
            onDismiss = { activeStory = null }
        )
    }

    viewerImages?.let { (urls, index) ->
        ImageViewerDialog(
            imageUrls = urls,
            initialIndex = index,
            onDismiss = { viewerImages = null }
        )
    }

    activeCommentsPost?.let { post ->
        CommentsBottomSheet(
            post = post,
            viewModel = viewModel,
            onOpenProfile = onOpenProfile,
            onOpenSearch = onOpenSearch,
            onDismiss = { activeCommentsPost = null }
        )
    }

    activeShareContent?.let { content ->
        com.example.ui.components.ShareBottomSheet(
            content = content,
            onDismiss = { activeShareContent = null }
        )
    }
}

@Composable
private fun FabMenuRow(title: String, icon: ImageVector, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(icon, contentDescription = null, tint = MeetBlue, modifier = Modifier.size(20.dp))
            Text(title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun SkeletonPostPlaceholder() {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(0.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.size(42.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.width(140.dp).height(12.dp).clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.surfaceVariant))
                    Box(Modifier.width(90.dp).height(10.dp).clip(RoundedCornerShape(5.dp)).background(MaterialTheme.colorScheme.surfaceVariant))
                }
            }
            Box(Modifier.fillMaxWidth().height(120.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant))
        }
    }
}

@Composable
private fun AddStoryTile(avatarUrl: String, updatedAt: Long = 0L, onClick: () -> Unit) {
    Card(
        modifier = Modifier
            .width(108.dp)
            .height(172.dp)
            .clickable(onClick = onClick)
            .testTag("add_story_card"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (avatarUrl.isNotBlank()) {
                val key = avatarCacheKey(avatarUrl, updatedAt)
                AsyncImage(
                    model = ImageRequest.Builder(LocalContext.current)
                        .data(avatarUrl)
                        .apply { if (key.isNotBlank()) { memoryCacheKey(key); diskCacheKey(key) } }
                        .crossfade(true)
                        .build(),
                    contentDescription = "Create Story",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().height(116.dp)
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(116.dp)
                        .background(Brush.verticalGradient(listOf(MeetBlue, Color(0xFF38BDF8))))
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(64.dp)
                    .background(MaterialTheme.colorScheme.surface),
                contentAlignment = Alignment.BottomCenter
            ) {
                Text(
                    "Create story",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(bottom = 10.dp)
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .offset(y = 22.dp)
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(MeetBlue),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Add, contentDescription = "Add Story", tint = Color.White)
            }
        }
    }
}

@Composable
private fun StoryTile(story: StoryItem, liveAuthor: UserProfile? = null, onClick: () -> Unit) {
    val displayName = liveAuthor?.fullName?.ifBlank { story.authorName } ?: story.authorName
    val displayAvatar = liveAuthor?.avatarUrl?.ifBlank { story.authorAvatarUrl } ?: story.authorAvatarUrl
    Card(
        modifier = Modifier.width(108.dp).height(172.dp).clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp)
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (story.mediaUrl.isNotBlank()) {
                AsyncImage(
                    model = story.mediaUrl,
                    contentDescription = "$displayName story",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Brush.linearGradient(listOf(MeetBlue, Color(0xFF1E40AF))))
                        .padding(10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        story.overlayText.ifBlank { "Story" },
                        color = Color.White,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f))))
            )
            Box(modifier = Modifier.padding(8.dp)) {
                UserAvatar(
                    imageUrl = displayAvatar,
                    name = displayName,
                    size = 34.dp,
                    hasStoryRing = true,
                    updatedAt = liveAuthor?.updatedAt ?: story.createdAt
                )
            }
            Text(
                text = displayName,
                color = Color.White,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.BottomStart).padding(8.dp)
            )
        }
    }
}

@Composable
fun PostCard(
    post: PostItem,
    currentUserId: String,
    reactionsMap: Map<String, String>,
    authorUpdatedAt: Long = 0L,
    onReact: (ReactionType) -> Unit,
    onCommentClick: () -> Unit,
    onShareClick: () -> Unit,
    onSaveClick: () -> Unit,
    onVotePoll: (String) -> Unit,
    onHidePost: () -> Unit = {},
    onSnoozeUser: () -> Unit = {},
    onBlockUser: () -> Unit = {},
    onDelete: () -> Unit,
    onReport: () -> Unit,
    onAuthorClick: () -> Unit,
    onHashtagClick: (String) -> Unit = {},
    onMentionClick: (String) -> Unit = {},
    onMediaClick: (Int) -> Unit = {}
) {
    var showReactionBar by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }
    val myReaction = ReactionType.fromRaw(reactionsMap[currentUserId])

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(0.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(vertical = 12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                UserAvatar(
                    imageUrl = post.authorAvatarUrl,
                    name = post.authorName,
                    size = 42.dp,
                    updatedAt = authorUpdatedAt,
                    onClick = onAuthorClick
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f).clickable(onClick = onAuthorClick)) {
                    VerifiedUserName(
                        name = post.authorName,
                        verified = post.authorVerified,
                        badgeType = post.authorBadgeType
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = formatRelativeTime(post.createdAt),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text("• ${post.audience.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (post.feelingActivity.isNotBlank() || post.checkInLocation.isNotBlank() || post.musicTitle.isNotBlank()) {
                        Text(
                            text = buildString {
                                if (post.feelingActivity.isNotBlank()) append("is feeling ${post.feelingActivity} ")
                                if (post.checkInLocation.isNotBlank()) append("at ${post.checkInLocation} ")
                                if (post.musicTitle.isNotBlank()) append("• 🎵 ${post.musicTitle}")
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                Box {
                    IconButton(onClick = { showMenu = true }) {
                        Icon(Icons.Default.MoreHoriz, contentDescription = "Post options")
                    }
                    DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                        DropdownMenuItem(text = { Text("Save post") }, onClick = { showMenu = false; onSaveClick() })
                        DropdownMenuItem(text = { Text("Hide post") }, onClick = { showMenu = false; onHidePost() })
                        if (post.authorId != currentUserId) {
                            DropdownMenuItem(text = { Text("Snooze ${post.authorName} (30d)") }, onClick = { showMenu = false; onSnoozeUser() })
                            DropdownMenuItem(text = { Text("Block user") }, onClick = { showMenu = false; onBlockUser() })
                            DropdownMenuItem(text = { Text("Report post") }, onClick = { showMenu = false; onReport() })
                        } else {
                            DropdownMenuItem(text = { Text("Delete post") }, onClick = { showMenu = false; onDelete() })
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            if (post.type == "BACKGROUND_TEXT" && post.text.isNotBlank()) {
                val bg = runCatching {
                    Color(android.graphics.Color.parseColor(post.backgroundColorHex.ifBlank { "#0866FF" }))
                }.getOrDefault(MeetBlue)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(180.dp)
                        .background(Brush.linearGradient(listOf(bg, bg.copy(alpha = 0.85f))))
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = post.text,
                        style = MaterialTheme.typography.headlineSmall,
                        color = Color.White,
                        fontWeight = FontWeight.Bold
                    )
                }
            } else if (post.text.isNotBlank()) {
                RichSocialText(
                    text = post.text,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontWeight = if (post.textBold) FontWeight.Bold else FontWeight.Normal
                    ),
                    modifier = Modifier.padding(horizontal = 14.dp),
                    onHashtagClick = onHashtagClick,
                    onMentionClick = onMentionClick
                )
            }

            if (post.mediaUrls.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                PostMediaGallery(
                    mediaUrls = post.mediaUrls,
                    mediaTypes = post.mediaTypes,
                    onImageClick = onMediaClick
                )
            }
            if (post.caption.isNotBlank()) {
                Text(
                    text = post.caption,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)
                )
            }

            if (post.pollOptions.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                val totalVotes = post.pollVotes.values.sum().coerceAtLeast(1)
                Column(modifier = Modifier.padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    post.pollOptions.forEach { opt ->
                        val count = post.pollVotes[opt] ?: 0
                        val pct = (count.toFloat() / totalVotes.toFloat()).coerceIn(0f, 1f)
                        OutlinedCard(
                            modifier = Modifier.fillMaxWidth().clickable { onVotePoll(opt) },
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(opt, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                    Text("$count votes", style = MaterialTheme.typography.labelSmall)
                                }
                                Spacer(Modifier.height(4.dp))
                                LinearProgressIndicator(progress = { pct }, modifier = Modifier.fillMaxWidth())
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                val reactionSummary = if (reactionsMap.isNotEmpty()) "${reactionsMap.size} reactions" else "Be the first to react"
                Text(reactionSummary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("${post.commentsCount} comments • ${post.sharesCount} shares", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            if (showReactionBar) {
                Spacer(Modifier.height(8.dp))
                Surface(modifier = Modifier.padding(horizontal = 14.dp), shape = RoundedCornerShape(24.dp), tonalElevation = 4.dp) {
                    Row(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        ReactionType.entries.forEach { rt ->
                            Text(
                                text = rt.emoji,
                                style = MaterialTheme.typography.headlineSmall,
                                modifier = Modifier.clickable { onReact(rt); showReactionBar = false }
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp),
                horizontalArrangement = Arrangement.SpaceAround
            ) {
                TextButton(onClick = { showReactionBar = !showReactionBar }, modifier = Modifier.testTag("react_button_${post.postId}")) {
                    if (myReaction != null) {
                        Text("${myReaction.emoji} ${myReaction.label}", fontWeight = FontWeight.Bold)
                    } else {
                        Icon(Icons.Outlined.ThumbUp, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("React")
                    }
                }
                if (post.allowComments) {
                    TextButton(onClick = onCommentClick) {
                        Icon(Icons.AutoMirrored.Filled.Comment, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Comment")
                    }
                }
                if (post.allowSharing) {
                    TextButton(onClick = onShareClick) {
                        Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Share")
                    }
                }
                IconButton(onClick = onSaveClick) {
                    Icon(Icons.Outlined.BookmarkBorder, contentDescription = "Save post")
                }
            }
        }
    }
}

@Composable
private fun CreateStoryDialog(
    onDismiss: () -> Unit,
    onPublish: (String, Uri?, Boolean, String, String) -> Unit
) {
    var overlayText by remember { mutableStateOf("") }
    var musicTitle by remember { mutableStateOf("") }
    var selectedUri by remember { mutableStateOf<Uri?>(null) }
    var isVideo by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            selectedUri = uri
            isVideo = false
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Create 24h Story") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(value = overlayText, onValueChange = { overlayText = it }, label = { Text("Story text overlay") })
                OutlinedTextField(value = musicTitle, onValueChange = { musicTitle = it }, label = { Text("Music track (optional)") })
                OutlinedButton(onClick = {
                    picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }) {
                    Text(if (selectedUri == null) "Attach Photo (Supabase)" else "Photo Attached ✓")
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onPublish(overlayText, selectedUri, isVideo, "#0866FF", musicTitle) },
                enabled = overlayText.isNotBlank() || selectedUri != null
            ) { Text("Share Story") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun StoryViewerDialog(story: StoryItem, liveAuthor: UserProfile? = null, onDismiss: () -> Unit) {
    val displayName = liveAuthor?.fullName?.ifBlank { story.authorName } ?: story.authorName
    val displayAvatar = liveAuthor?.avatarUrl?.ifBlank { story.authorAvatarUrl } ?: story.authorAvatarUrl
    var progress by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(story.storyId) {
        val steps = 50
        repeat(steps) {
            delay(100)
            progress = (it + 1) / steps.toFloat()
        }
        onDismiss()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    UserAvatar(
                        imageUrl = displayAvatar,
                        name = displayName,
                        size = 32.dp,
                        updatedAt = liveAuthor?.updatedAt ?: story.createdAt
                    )
                    Text(displayName, style = MaterialTheme.typography.titleSmall)
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (story.mediaUrl.isNotBlank()) {
                    AsyncImage(
                        model = story.mediaUrl,
                        contentDescription = "Story",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxWidth().height(260.dp).clip(RoundedCornerShape(14.dp))
                    )
                }
                if (story.overlayText.isNotBlank()) {
                    Text(story.overlayText, style = MaterialTheme.typography.titleMedium)
                }
                if (story.musicTitle.isNotBlank()) {
                    Text("🎵 ${story.musicTitle}", style = MaterialTheme.typography.bodySmall, color = MeetBlue)
                }
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommentsBottomSheet(
    post: PostItem,
    viewModel: MeetViewModel,
    onOpenProfile: (String) -> Unit = {},
    onOpenSearch: (String) -> Unit = {},
    onDismiss: () -> Unit
) {
    val comments by viewModel.observeComments(post.postId).collectAsStateWithLifecycle(initialValue = emptyList())
    val usersByUid by viewModel.usersByUid.collectAsStateWithLifecycle()
    val allUsers by viewModel.allUsers.collectAsStateWithLifecycle()
    val allPosts by viewModel.posts.collectAsStateWithLifecycle()
    var commentText by remember { mutableStateOf("") }

    val trendingTags = remember(allPosts) {
        allPosts.flatMap { it.hashtags }
            .groupingBy { it.lowercase() }
            .eachCount()
            .entries
            .sortedByDescending { it.value }
            .take(6)
            .map { "#${it.key}" }
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier.fillMaxWidth().imePadding().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Comments (${comments.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            LazyColumn(modifier = Modifier.heightIn(max = 280.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(comments, key = { it.commentId }) { c ->
                    val liveAuthor = usersByUid[c.authorId]
                    val authorName = liveAuthor?.fullName?.ifBlank { c.authorName } ?: c.authorName
                    val authorAvatar = liveAuthor?.avatarUrl?.ifBlank { c.authorAvatarUrl } ?: c.authorAvatarUrl
                    val authorVerified = liveAuthor?.verified ?: c.authorVerified
                    val authorBadge = liveAuthor?.badgeType?.ifBlank { c.authorBadgeType } ?: c.authorBadgeType
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                        UserAvatar(
                            imageUrl = authorAvatar,
                            name = authorName,
                            size = 32.dp,
                            updatedAt = liveAuthor?.updatedAt ?: c.createdAt,
                            onClick = { if (c.authorId.isNotBlank()) onOpenProfile(c.authorId) }
                        )
                        Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.background) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                VerifiedUserName(authorName, authorVerified, authorBadge)
                                RichSocialText(
                                    text = c.text,
                                    style = MaterialTheme.typography.bodyMedium,
                                    onHashtagClick = { tag -> onDismiss(); onOpenSearch(tag) },
                                    onMentionClick = { handle ->
                                        viewModel.resolveUidByUsername(handle)?.let { uid ->
                                            onDismiss()
                                            onOpenProfile(uid)
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
            MentionHashtagSuggestionsBar(
                text = commentText,
                allUsers = allUsers.filter { it.uid != viewModel.currentUserId },
                trendingTags = trendingTags,
                onApplySuggestion = { next -> commentText = next }
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = commentText,
                    onValueChange = { commentText = it },
                    placeholder = { Text("Write a comment... (@mention or #tag)") },
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = {
                        if (commentText.isNotBlank()) {
                            viewModel.addComment(post.postId, commentText)
                            commentText = ""
                        }
                    },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send comment", tint = MeetBlue)
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
