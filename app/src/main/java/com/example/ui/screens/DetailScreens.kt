package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.MeetShareHelper
import com.example.core.ShareTargetContent
import com.example.core.isValidFirebaseKey
import com.example.model.PostItem
import com.example.model.ReelItem
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.ImageViewerDialog
import com.example.ui.components.ShareBottomSheet
import com.example.viewmodel.CommunityViewModel
import com.example.viewmodel.MeetViewModel
import com.example.viewmodel.StarsWalletViewModel
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PostDetailScreen(
    postId: String,
    viewModel: MeetViewModel,
    communityViewModel: CommunityViewModel,
    onBack: () -> Unit,
    onOpenProfile: (String) -> Unit,
    onOpenSearch: (String) -> Unit
) {
    val posts by viewModel.posts.collectAsStateWithLifecycle()
    val usersByUid by viewModel.usersByUid.collectAsStateWithLifecycle()
    val allReactions by viewModel.allPostReactions.collectAsStateWithLifecycle()
    val liveMatch = remember(posts, postId) { posts.firstOrNull { it.postId == postId } }

    var fetchedPost by remember(postId) { mutableStateOf<PostItem?>(null) }
    var loading by remember(postId) { mutableStateOf(true) }
    var errorMsg by remember(postId) { mutableStateOf<String?>(null) }
    var showComments by remember { mutableStateOf(false) }
    var viewerImages by remember { mutableStateOf<Pair<List<String>, Int>?>(null) }
    var shareContent by remember { mutableStateOf<ShareTargetContent?>(null) }

    LaunchedEffect(postId, liveMatch) {
        if (liveMatch != null) {
            fetchedPost = liveMatch
            loading = false
            errorMsg = null
            return@LaunchedEffect
        }
        if (!isValidFirebaseKey(postId)) {
            loading = false
            errorMsg = "Invalid post link."
            return@LaunchedEffect
        }
        loading = true
        viewModel.fetchPostById(postId)
            .onSuccess { item ->
                fetchedPost = item
                errorMsg = if (item == null) "This post may have been deleted or is no longer available." else null
            }
            .onFailure { err ->
                errorMsg = err.localizedMessage ?: "Failed to load post."
            }
        loading = false
    }

    val displayPost = liveMatch ?: fetchedPost

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Post", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            when {
                loading && displayPost == null -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                displayPost == null -> {
                    Box(modifier = Modifier.fillMaxSize().padding(20.dp), contentAlignment = Alignment.Center) {
                        EmptyStateCard(
                            icon = Icons.Default.BrokenImage,
                            title = "Post Unavailable",
                            subtitle = errorMsg ?: "This post does not exist or has been removed.",
                            actionLabel = "Go to Feed",
                            onAction = onBack
                        )
                    }
                }
                else -> {
                    val liveAuthor = usersByUid[displayPost.authorId]
                    val synced = displayPost.copy(
                        authorName = liveAuthor?.fullName?.ifBlank { displayPost.authorName } ?: displayPost.authorName,
                        authorAvatarUrl = liveAuthor?.avatarUrl?.ifBlank { displayPost.authorAvatarUrl } ?: displayPost.authorAvatarUrl,
                        authorVerified = liveAuthor?.verified ?: displayPost.authorVerified,
                        authorBadgeType = liveAuthor?.badgeType?.ifBlank { displayPost.authorBadgeType } ?: displayPost.authorBadgeType
                    )
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(vertical = 8.dp)
                    ) {
                        item {
                            PostCard(
                                post = synced,
                                currentUserId = viewModel.currentUserId,
                                reactionsMap = allReactions[synced.postId].orEmpty(),
                                authorUpdatedAt = liveAuthor?.updatedAt ?: synced.createdAt,
                                onReact = { reaction -> viewModel.reactToPost(synced.postId, reaction) },
                                onCommentClick = { showComments = true },
                                onShareClick = {
                                    shareContent = MeetShareHelper.buildPostShareContent(
                                        postId = synced.postId,
                                        authorName = synced.authorName,
                                        excerpt = synced.text
                                    )
                                },
                                onSaveClick = { viewModel.toggleSavePost(synced, true) },
                                onVotePoll = { opt -> viewModel.votePoll(synced.postId, opt) },
                                onHidePost = { communityViewModel.hidePost(synced.postId); onBack() },
                                onSnoozeUser = { communityViewModel.snoozeUser(synced.authorId) },
                                onBlockUser = { communityViewModel.blockUser(synced.authorId, true); onBack() },
                                onDelete = { viewModel.deletePost(synced.postId); onBack() },
                                onReport = { viewModel.reportContent("POST", synced.postId, "Reported via post link") },
                                onAuthorClick = { if (synced.authorId.isNotBlank()) onOpenProfile(synced.authorId) },
                                onHashtagClick = onOpenSearch,
                                onMentionClick = { handle -> viewModel.resolveUidByUsername(handle)?.let(onOpenProfile) },
                                onMediaClick = { idx ->
                                    if (synced.mediaUrls.isNotEmpty()) viewerImages = synced.mediaUrls to idx
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showComments && displayPost != null) {
        CommentsBottomSheet(
            post = displayPost,
            viewModel = viewModel,
            onOpenProfile = onOpenProfile,
            onOpenSearch = onOpenSearch,
            onDismiss = { showComments = false }
        )
    }

    viewerImages?.let { (urls, idx) ->
        ImageViewerDialog(
            imageUrls = urls,
            initialIndex = idx,
            onDismiss = { viewerImages = null }
        )
    }

    shareContent?.let { content ->
        ShareBottomSheet(content = content, onDismiss = { shareContent = null })
    }
}

@Composable
fun ReelDetailScreen(
    reelId: String,
    viewModel: MeetViewModel,
    starsWalletViewModel: StarsWalletViewModel?,
    onBack: () -> Unit,
    onOpenProfile: (String) -> Unit,
    onOpenSearch: (String) -> Unit,
    onOpenStarsWallet: () -> Unit
) {
    val reels by viewModel.reels.collectAsStateWithLifecycle()
    val myProfile by viewModel.myProfile.collectAsStateWithLifecycle()
    val usersByUid by viewModel.usersByUid.collectAsStateWithLifecycle()
    val followingIds by viewModel.followingIds.collectAsStateWithLifecycle()
    val reelLikesByReelId by viewModel.reelLikesByReelId.collectAsStateWithLifecycle()

    val walletState = starsWalletViewModel?.wallet?.collectAsStateWithLifecycle()
    val giftsState = starsWalletViewModel?.virtualGifts?.collectAsStateWithLifecycle()
    val submittingGiftState = starsWalletViewModel?.submitting?.collectAsStateWithLifecycle()
    val celebrationGiftState = starsWalletViewModel?.celebrationGift?.collectAsStateWithLifecycle()
    val insufficientStarsState = starsWalletViewModel?.insufficientStarsEvent?.collectAsStateWithLifecycle()

    val liveMatch = remember(reels, reelId) { reels.firstOrNull { it.reelId == reelId } }
    var fetchedReel by remember(reelId) { mutableStateOf<ReelItem?>(null) }
    var loading by remember(reelId) { mutableStateOf(true) }
    var errorMsg by remember(reelId) { mutableStateOf<String?>(null) }
    var shareContent by remember { mutableStateOf<ShareTargetContent?>(null) }
    var showGiftSheet by remember { mutableStateOf(false) }

    val celebration = celebrationGiftState?.value
    LaunchedEffect(celebration) {
        if (celebration != null) {
            delay(2200)
            starsWalletViewModel?.clearCelebrationGift()
        }
    }

    LaunchedEffect(reelId, liveMatch) {
        if (liveMatch != null) {
            fetchedReel = liveMatch
            loading = false
            errorMsg = null
            return@LaunchedEffect
        }
        if (!isValidFirebaseKey(reelId)) {
            loading = false
            errorMsg = "Invalid Reel link."
            return@LaunchedEffect
        }
        loading = true
        viewModel.fetchReelById(reelId)
            .onSuccess { item ->
                fetchedReel = item
                errorMsg = if (item == null) "This Reel may have been deleted or is unavailable." else null
            }
            .onFailure { err ->
                errorMsg = err.localizedMessage ?: "Failed to load Reel."
            }
        loading = false
    }

    val displayReel = liveMatch ?: fetchedReel

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        when {
            loading && displayReel == null -> {
                CircularProgressIndicator(color = Color.White, modifier = Modifier.align(Alignment.Center))
            }
            displayReel == null -> {
                Box(modifier = Modifier.fillMaxSize().padding(20.dp), contentAlignment = Alignment.Center) {
                    EmptyStateCard(
                        icon = Icons.Default.BrokenImage,
                        title = "Reel Unavailable",
                        subtitle = errorMsg ?: "This Reel does not exist or has been removed.",
                        actionLabel = "Back",
                        onAction = onBack
                    )
                }
            }
            else -> {
                val liveAuthor = usersByUid[displayReel.authorId]
                val isFollowing = displayReel.authorId in followingIds
                val isOwnReel = displayReel.authorId == viewModel.currentUserId
                val likers = reelLikesByReelId[displayReel.reelId].orEmpty()
                val isLiked = viewModel.currentUserId in likers
                val displayLikes = maxOf(displayReel.likesCount, likers.size)

                ReelPlayerPage(
                    reel = displayReel,
                    liveAuthor = liveAuthor,
                    isActive = true,
                    showFollowButton = !isOwnReel,
                    isFollowing = isFollowing,
                    isLiked = isLiked,
                    likesCount = displayLikes,
                    showGiftButton = starsWalletViewModel != null,
                    onFollow = { viewModel.toggleFollow(displayReel.authorId, !isFollowing) },
                    onLikeClick = { viewModel.toggleReelLike(displayReel.reelId) },
                    onGiftClick = { showGiftSheet = true },
                    onOpenProfile = { if (displayReel.authorId.isNotBlank()) onOpenProfile(displayReel.authorId) },
                    onHashtagClick = onOpenSearch,
                    onMentionClick = { handle -> viewModel.resolveUidByUsername(handle)?.let(onOpenProfile) },
                    onValidatedWatch = { watchedMs -> viewModel.trackValidatedReelView(displayReel.reelId, watchedMs) },
                    onShare = {
                        shareContent = MeetShareHelper.buildReelShareContent(
                            reelId = displayReel.reelId,
                            authorName = liveAuthor?.fullName?.ifBlank { displayReel.authorName } ?: displayReel.authorName,
                            caption = displayReel.description
                        )
                    },
                    onReport = { viewModel.reportContent("REEL", displayReel.reelId, "Reported shared reel") }
                )
            }
        }

        IconButton(
            onClick = onBack,
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(8.dp)
                .size(48.dp)
        ) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
        }

        GiftCelebrationOverlay(
            celebration = celebration,
            modifier = Modifier.align(Alignment.Center)
        )
    }

    shareContent?.let { content ->
        ShareBottomSheet(content = content, onDismiss = { shareContent = null })
    }

    if (showGiftSheet && displayReel != null && starsWalletViewModel != null) {
        ReelGiftBottomSheet(
            reel = displayReel,
            balanceStars = walletState?.value?.balanceStars ?: 0,
            gifts = giftsState?.value.orEmpty().filter { it.active },
            submitting = submittingGiftState?.value ?: false,
            onBuyStars = {
                showGiftSheet = false
                onOpenStarsWallet()
            },
            onSendGift = { gift ->
                starsWalletViewModel.sendGiftToReel(
                    reel = displayReel,
                    gift = gift,
                    senderName = myProfile?.fullName.orEmpty(),
                    onSent = { showGiftSheet = false }
                )
            },
            onDismiss = { showGiftSheet = false }
        )
    }

    insufficientStarsState?.value?.let { message ->
        AlertDialog(
            onDismissRequest = { starsWalletViewModel?.clearInsufficientStarsEvent() },
            title = { Text("Not Enough Stars ⭐") },
            text = { Text(message) },
            confirmButton = {
                Button(
                    onClick = {
                        starsWalletViewModel?.clearInsufficientStarsEvent()
                        showGiftSheet = false
                        onOpenStarsWallet()
                    }
                ) { Text("Buy Stars") }
            },
            dismissButton = {
                TextButton(onClick = { starsWalletViewModel?.clearInsufficientStarsEvent() }) { Text("Close") }
            }
        )
    }
}
