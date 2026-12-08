package com.example.ui.screens

import android.net.Uri
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.core.MeetShareHelper
import com.example.core.ShareTargetContent
import com.example.data.SendGiftResult
import com.example.media.MeetMediaPlayerPool
import com.example.model.ReelItem
import com.example.model.UserProfile
import com.example.model.VerificationBadgeType
import com.example.model.VirtualGift
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.RichSocialText
import com.example.ui.components.ShareBottomSheet
import com.example.ui.components.UploadQueueStatusBanner
import com.example.ui.components.UserAvatar
import com.example.ui.components.VerificationBadgeIcon
import com.example.ui.theme.CreatorGold
import com.example.ui.theme.MeetBlue
import com.example.upload.UploadQueueStage
import com.example.viewmodel.MeetViewModel
import com.example.viewmodel.StarsWalletViewModel
import kotlinx.coroutines.delay

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun ReelsScreen(
    viewModel: MeetViewModel,
    starsWalletViewModel: StarsWalletViewModel? = null,
    onOpenProfile: (String) -> Unit = {},
    onOpenSearch: (String) -> Unit = {},
    onOpenStarsWallet: () -> Unit = {}
) {
    val context = LocalContext.current
    val reels by viewModel.reels.collectAsStateWithLifecycle()
    val myProfile by viewModel.myProfile.collectAsStateWithLifecycle()
    val followingIds by viewModel.followingIds.collectAsStateWithLifecycle()
    val usersByUid by viewModel.usersByUid.collectAsStateWithLifecycle()
    val uploadTasks by viewModel.uploadQueueTasks.collectAsStateWithLifecycle()
    val reelLikesByReelId by viewModel.reelLikesByReelId.collectAsStateWithLifecycle()

    val walletState = starsWalletViewModel?.wallet?.collectAsStateWithLifecycle()
    val giftsState = starsWalletViewModel?.virtualGifts?.collectAsStateWithLifecycle()
    val submittingGiftState = starsWalletViewModel?.submitting?.collectAsStateWithLifecycle()
    val celebrationGiftState = starsWalletViewModel?.celebrationGift?.collectAsStateWithLifecycle()
    val insufficientStarsState = starsWalletViewModel?.insufficientStarsEvent?.collectAsStateWithLifecycle()

    var showUploadDialog by remember { mutableStateOf(false) }
    var activeShareContent by remember { mutableStateOf<ShareTargetContent?>(null) }
    var giftTargetReel by remember { mutableStateOf<ReelItem?>(null) }

    val celebration = celebrationGiftState?.value
    LaunchedEffect(celebration) {
        if (celebration != null) {
            delay(2200)
            starsWalletViewModel?.clearCelebrationGift()
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        if (reels.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                EmptyStateCard(
                    icon = Icons.Default.Movie,
                    title = "Reels & Short Videos",
                    subtitle = "Upload vertical short videos stored in Supabase Storage and earn creator views.",
                    actionLabel = "Upload Reel",
                    onAction = { showUploadDialog = true }
                )
            }
        } else {
            val pagerState = rememberPagerState(pageCount = { reels.size })
            LaunchedEffect(pagerState.currentPage, reels) {
                reels.getOrNull(pagerState.currentPage + 1)?.videoUrl?.let { nextUrl ->
                    MeetMediaPlayerPool.preloadMedia(context, nextUrl)
                }
            }

            VerticalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { page ->
                val reel = reels[page]
                val isFollowing = reel.authorId in followingIds
                val isOwnReel = reel.authorId == viewModel.currentUserId
                val liveAuthor = usersByUid[reel.authorId]
                val likers = reelLikesByReelId[reel.reelId].orEmpty()
                val isLiked = viewModel.currentUserId in likers
                val displayLikes = maxOf(reel.likesCount, likers.size)

                ReelPlayerPage(
                    reel = reel,
                    liveAuthor = liveAuthor,
                    isActive = page == pagerState.currentPage,
                    showFollowButton = !isOwnReel,
                    isFollowing = isFollowing,
                    isLiked = isLiked,
                    likesCount = displayLikes,
                    showGiftButton = starsWalletViewModel != null,
                    onFollow = { viewModel.toggleFollow(reel.authorId, !isFollowing) },
                    onLikeClick = { viewModel.toggleReelLike(reel.reelId) },
                    onGiftClick = { giftTargetReel = reel },
                    onOpenProfile = { if (reel.authorId.isNotBlank()) onOpenProfile(reel.authorId) },
                    onHashtagClick = onOpenSearch,
                    onMentionClick = { handle -> viewModel.resolveUidByUsername(handle)?.let(onOpenProfile) },
                    onValidatedWatch = { watchedMs -> viewModel.trackValidatedReelView(reel.reelId, watchedMs) },
                    onShare = {
                        activeShareContent = MeetShareHelper.buildReelShareContent(
                            reelId = reel.reelId,
                            authorName = liveAuthor?.fullName?.ifBlank { reel.authorName } ?: reel.authorName,
                            caption = reel.description
                        )
                    },
                    onReport = { viewModel.reportContent("REEL", reel.reelId, "Reported reel") }
                )
            }
        }

        if (uploadTasks.any { it.targetType == "REEL" && it.stage != UploadQueueStage.CANCELLED }) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .padding(top = 8.dp, end = 72.dp)
            ) {
                UploadQueueStatusBanner(
                    tasks = uploadTasks.filter { it.targetType == "REEL" },
                    onCancel = { id -> viewModel.cancelUploadTask(context, id) },
                    onRetry = { id -> viewModel.retryUploadTask(context, id) },
                    onDismiss = { id -> viewModel.dismissUploadTask(id) }
                )
            }
        }

        FloatingActionButton(
            onClick = { showUploadDialog = true },
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(16.dp)
                .testTag("upload_reel_fab"),
            containerColor = MaterialTheme.colorScheme.primary
        ) {
            Icon(Icons.Default.VideoCall, contentDescription = "Upload Reel", tint = Color.White)
        }

        GiftCelebrationOverlay(
            celebration = celebration,
            modifier = Modifier.align(Alignment.Center)
        )
    }

    if (showUploadDialog) {
        UploadReelDialog(
            onDismiss = { showUploadDialog = false },
            onUpload = { uri, desc, music ->
                viewModel.enqueueBackgroundReel(context, uri, desc, music)
                showUploadDialog = false
            }
        )
    }

    activeShareContent?.let { content ->
        ShareBottomSheet(
            content = content,
            onDismiss = { activeShareContent = null }
        )
    }

    if (giftTargetReel != null && starsWalletViewModel != null) {
        val target = giftTargetReel!!
        ReelGiftBottomSheet(
            reel = target,
            balanceStars = walletState?.value?.balanceStars ?: 0,
            gifts = giftsState?.value.orEmpty().filter { it.active },
            submitting = submittingGiftState?.value ?: false,
            onBuyStars = {
                giftTargetReel = null
                onOpenStarsWallet()
            },
            onSendGift = { gift ->
                starsWalletViewModel.sendGiftToReel(
                    reel = target,
                    gift = gift,
                    senderName = myProfile?.fullName.orEmpty(),
                    onSent = { giftTargetReel = null }
                )
            },
            onDismiss = { giftTargetReel = null }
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
                        giftTargetReel = null
                        onOpenStarsWallet()
                    }
                ) { Text("Buy Stars") }
            },
            dismissButton = {
                TextButton(onClick = { starsWalletViewModel?.clearInsufficientStarsEvent() }) {
                    Text("Close")
                }
            }
        )
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
internal fun ReelPlayerPage(
    reel: ReelItem,
    liveAuthor: UserProfile?,
    isActive: Boolean,
    showFollowButton: Boolean,
    isFollowing: Boolean,
    isLiked: Boolean,
    likesCount: Int,
    showGiftButton: Boolean = true,
    onFollow: () -> Unit,
    onLikeClick: () -> Unit,
    onGiftClick: () -> Unit,
    onOpenProfile: () -> Unit,
    onHashtagClick: (String) -> Unit,
    onMentionClick: (String) -> Unit,
    onValidatedWatch: (Long) -> Unit,
    onShare: () -> Unit,
    onReport: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var isPaused by remember { mutableStateOf(false) }
    var isMuted by remember { mutableStateOf(false) }
    var isBuffering by remember { mutableStateOf(true) }
    var hasError by remember { mutableStateOf(false) }
    var isPlaying by remember { mutableStateOf(false) }
    var accumulatedWatchMs by remember(reel.reelId) { mutableLongStateOf(0L) }
    var viewReported by remember(reel.reelId) { mutableStateOf(false) }

    val likeScale by animateFloatAsState(
        targetValue = if (isLiked) 1.18f else 1.0f,
        animationSpec = spring(dampingRatio = 0.45f, stiffness = 400f),
        label = "reel_like_scale"
    )

    val exoPlayer = remember(reel.videoUrl) {
        MeetMediaPlayerPool.buildPlayer(context).apply {
            if (reel.videoUrl.isNotBlank()) {
                setMediaItem(MediaItem.fromUri(reel.videoUrl))
                repeatMode = Player.REPEAT_MODE_ONE
                prepare()
            }
        }
    }

    LaunchedEffect(isActive, isPaused, isMuted) {
        exoPlayer.volume = if (isMuted) 0f else 1f
        exoPlayer.playWhenReady = isActive && !isPaused
    }

    DisposableEffect(exoPlayer, lifecycleOwner) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY) {
                    hasError = false
                }
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlayerError(error: PlaybackException) {
                hasError = true
                isBuffering = false
            }
        }
        val lifecycleObserver = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                exoPlayer.playWhenReady = false
            } else if (event == Lifecycle.Event.ON_RESUME && isActive && !isPaused) {
                exoPlayer.playWhenReady = true
            }
        }
        exoPlayer.addListener(listener)
        lifecycleOwner.lifecycle.addObserver(lifecycleObserver)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(lifecycleObserver)
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    LaunchedEffect(reel.reelId, isActive, isPaused, isPlaying, isBuffering, viewReported) {
        if (!isActive || isPaused || viewReported) return@LaunchedEffect
        var lastTick = SystemClock.elapsedRealtime()
        while (isActive && !isPaused && !viewReported) {
            delay(500)
            val now = SystemClock.elapsedRealtime()
            if (isPlaying && !isBuffering) {
                accumulatedWatchMs += (now - lastTick).coerceIn(0L, 1500L)
                if (accumulatedWatchMs >= 3000L) {
                    viewReported = true
                    onValidatedWatch(accumulatedWatchMs)
                    break
                }
            }
            lastTick = now
        }
    }

    val authorName = liveAuthor?.fullName?.ifBlank { reel.authorName } ?: reel.authorName
    val authorAvatar = liveAuthor?.avatarUrl?.ifBlank { reel.authorAvatarUrl } ?: reel.authorAvatarUrl
    val authorVerified = liveAuthor?.verified ?: reel.authorVerified
    val authorBadge = liveAuthor?.badgeType?.ifBlank { reel.authorBadgeType } ?: reel.authorBadgeType

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clickable { isPaused = !isPaused }
    ) {
        if (reel.videoUrl.isNotBlank()) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        player = exoPlayer
                        useController = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    }
                },
                update = { view ->
                    if (view.player != exoPlayer) view.player = exoPlayer
                },
                modifier = Modifier.fillMaxSize()
            )
        }

        if (isBuffering && !hasError) {
            CircularProgressIndicator(
                color = Color.White,
                modifier = Modifier.size(44.dp).align(Alignment.Center)
            )
        }

        if (hasError) {
            Column(
                modifier = Modifier.align(Alignment.Center).padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Could not stream Reel video", color = Color.White, fontWeight = FontWeight.SemiBold)
                Button(onClick = {
                    hasError = false
                    isBuffering = true
                    exoPlayer.prepare()
                    exoPlayer.playWhenReady = true
                }) {
                    Text("Retry")
                }
            }
        } else if (isPaused) {
            Icon(
                imageVector = Icons.Default.PlayArrow,
                contentDescription = "Paused",
                tint = Color.White.copy(alpha = 0.85f),
                modifier = Modifier.size(64.dp).align(Alignment.Center)
            )
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(16.dp)
                .fillMaxWidth(0.76f),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                UserAvatar(
                    imageUrl = authorAvatar,
                    name = authorName,
                    size = 38.dp,
                    updatedAt = liveAuthor?.updatedAt ?: reel.createdAt,
                    onClick = onOpenProfile
                )
                Text(
                    authorName,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.clickable(onClick = onOpenProfile)
                )
                VerificationBadgeIcon(
                    badgeType = VerificationBadgeType.fromRaw(authorBadge, authorVerified),
                    size = 16.dp
                )
                if (showFollowButton) {
                    OutlinedButton(
                        onClick = onFollow,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                    ) {
                        Text(
                            if (isFollowing) "Following" else "Follow",
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }
            if (reel.description.isNotBlank()) {
                RichSocialText(
                    text = reel.description,
                    style = MaterialTheme.typography.bodyMedium.copy(color = Color.White),
                    onHashtagClick = onHashtagClick,
                    onMentionClick = onMentionClick
                )
            }
            Text(
                "🎵 ${reel.musicTitle} • ${reel.views} views",
                color = Color.White.copy(alpha = 0.85f),
                style = MaterialTheme.typography.labelSmall
            )
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 12.dp, bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            IconButton(onClick = { isMuted = !isMuted }, modifier = Modifier.size(48.dp)) {
                Icon(
                    if (isMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                    contentDescription = if (isMuted) "Unmute" else "Mute",
                    tint = Color.White,
                    modifier = Modifier.size(28.dp)
                )
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                IconButton(
                    onClick = onLikeClick,
                    modifier = Modifier.size(48.dp).testTag("reel_like_${reel.reelId}")
                ) {
                    Icon(
                        if (isLiked) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        contentDescription = if (isLiked) "Unlike Reel" else "Like Reel",
                        tint = if (isLiked) Color(0xFFF33E58) else Color.White,
                        modifier = Modifier.size(30.dp).scale(likeScale)
                    )
                }
                Text(
                    text = "$likesCount",
                    color = Color.White,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold
                )
            }
            if (showGiftButton) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    IconButton(
                        onClick = onGiftClick,
                        modifier = Modifier.size(48.dp).testTag("reel_gift_${reel.reelId}")
                    ) {
                        Icon(
                            Icons.Default.CardGiftcard,
                            contentDescription = "Send Gift",
                            tint = CreatorGold,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                    Text(
                        text = "Gift",
                        color = CreatorGold,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
            IconButton(
                onClick = onShare,
                modifier = Modifier.size(48.dp).testTag("reel_share_${reel.reelId}")
            ) {
                Icon(Icons.Default.Share, contentDescription = "Share Reel", tint = Color.White, modifier = Modifier.size(28.dp))
            }
            IconButton(onClick = onReport, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Default.Flag, contentDescription = "Report Reel", tint = Color.White, modifier = Modifier.size(26.dp))
            }
        }
    }
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReelGiftBottomSheet(
    reel: ReelItem,
    balanceStars: Int,
    gifts: List<VirtualGift>,
    submitting: Boolean,
    onBuyStars: () -> Unit,
    onSendGift: (VirtualGift) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "Send Gift to ${reel.authorName.ifBlank { "Creator" }}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text("Creators earn Stars from your appreciation", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                FilledTonalButton(onClick = onBuyStars, modifier = Modifier.testTag("gift_sheet_buy_stars")) {
                    Icon(Icons.Default.Star, contentDescription = null, tint = CreatorGold, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("$balanceStars ⭐ +")
                }
            }

            if (gifts.isEmpty()) {
                Text("No virtual gifts are currently active.", style = MaterialTheme.typography.bodyMedium)
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.heightIn(max = 280.dp)
                ) {
                    items(gifts.distinctBy { it.giftId }, key = { it.giftId }) { gift ->
                        val cost = gift.starCost.coerceAtLeast(1)
                        val canAfford = balanceStars >= cost
                        Card(
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(
                                1.dp,
                                if (canAfford) MeetBlue.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outlineVariant
                            ),
                            modifier = Modifier
                                .clickable(enabled = !submitting) { onSendGift(gift) }
                                .testTag("gift_option_${gift.giftId}")
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(gift.emoji.ifBlank { "🎁" }, fontSize = 28.sp)
                                Text(gift.name, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    "$cost ⭐",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (canAfford) MeetBlue else MaterialTheme.colorScheme.error,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
            if (submitting) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
internal fun GiftCelebrationOverlay(
    celebration: SendGiftResult?,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = celebration != null,
        enter = fadeIn() + scaleIn(initialScale = 0.7f),
        exit = fadeOut() + scaleOut(targetScale = 1.15f),
        modifier = modifier
    ) {
        if (celebration != null) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = Color.Black.copy(alpha = 0.78f),
                tonalElevation = 8.dp
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 26.dp, vertical = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(celebration.giftEmoji.ifBlank { "🎁" }, fontSize = 44.sp)
                    Text(
                        "${celebration.giftName} Sent!",
                        color = CreatorGold,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Text(
                        "-${celebration.starCost} ⭐ • Balance ${celebration.senderNewBalance} ⭐",
                        color = Color.White,
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
        }
    }
}

@Composable
private fun UploadReelDialog(
    onDismiss: () -> Unit,
    onUpload: (Uri, String, String) -> Unit
) {
    var selectedVideo by remember { mutableStateOf<Uri?>(null) }
    var description by remember { mutableStateOf("") }
    var musicTitle by remember { mutableStateOf("Original Audio") }

    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) selectedVideo = uri
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Publish Reel") },
        text = {
            Column(modifier = Modifier.imePadding(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = {
                        videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                    },
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(if (selectedVideo == null) "Pick Short Video" else "Video Selected ✓")
                }
                OutlinedTextField(value = description, onValueChange = { description = it }, label = { Text("Caption & #hashtags") })
                OutlinedTextField(value = musicTitle, onValueChange = { musicTitle = it }, label = { Text("Audio Track") })
            }
        },
        confirmButton = {
            Button(
                onClick = { selectedVideo?.let { onUpload(it, description, musicTitle) } },
                enabled = selectedVideo != null
            ) { Text("Upload") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
