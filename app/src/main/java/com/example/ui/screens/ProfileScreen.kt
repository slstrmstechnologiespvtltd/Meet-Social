package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.core.deduplicatePosts
import com.example.core.isValidFirebaseKey
import com.example.model.PostItem
import com.example.model.UserProfile
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.FeedVideoPlayer
import com.example.ui.components.ImageViewerDialog
import com.example.ui.components.UserAvatar
import com.example.ui.components.VerifiedUserName
import com.example.ui.components.avatarCacheKey
import com.example.viewmodel.MeetViewModel
import kotlinx.coroutines.flow.map

@Composable
fun ProfileScreen(
    viewModel: MeetViewModel,
    targetUid: String,
    onBack: () -> Unit,
    onOpenCreatorStudio: () -> Unit,
    onOpenChat: (String) -> Unit,
    onOpenKycVerification: () -> Unit = {},
    onOpenCompleteProfile: () -> Unit = {},
    onOpenProfile: (String) -> Unit = {},
    onOpenSearch: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val allUsers by viewModel.allUsers.collectAsStateWithLifecycle()
    val usersByUid by viewModel.usersByUid.collectAsStateWithLifecycle()
    val myProfile by viewModel.myProfile.collectAsStateWithLifecycle()
    val posts by viewModel.posts.collectAsStateWithLifecycle()
    val reels by viewModel.reels.collectAsStateWithLifecycle()
    val friendIds by viewModel.friendIds.collectAsStateWithLifecycle()
    val sentRequestUids by viewModel.sentFriendRequestUids.collectAsStateWithLifecycle()
    val incomingRequests by viewModel.friendRequests.collectAsStateWithLifecycle()
    val followingIds by viewModel.followingIds.collectAsStateWithLifecycle()
    val processingUids by viewModel.processingFriendUids.collectAsStateWithLifecycle()
    val myVerificationRequest by viewModel.myVerificationRequest.collectAsStateWithLifecycle()

    val targetFriendIdsState by viewModel.observeUserFriendIds(targetUid)
        .map<Set<String>, Set<String>?> { it }
        .collectAsStateWithLifecycle(initialValue = null)
    val targetFollowerIds by viewModel.observeUserFollowersIds(targetUid).collectAsStateWithLifecycle(initialValue = emptySet())
    val targetFollowingIds by viewModel.observeUserFollowingIds(targetUid).collectAsStateWithLifecycle(initialValue = emptySet())
    val allPostReactions by viewModel.allPostReactions.collectAsStateWithLifecycle()

    val isMe = targetUid == viewModel.currentUserId
    val isFriendProcessing = targetUid in processingUids
    val profile = if (isMe) myProfile else usersByUid[targetUid] ?: allUsers.firstOrNull { it.uid == targetUid }
    val userPosts = remember(posts, targetUid) { deduplicatePosts(posts.filter { it.authorId == targetUid }) }
    val userReels = remember(reels, targetUid) { reels.filter { it.authorId == targetUid } }

    val isFriend = targetUid in friendIds
    val isSentRequest = targetUid in sentRequestUids
    val incomingReq = remember(incomingRequests, targetUid) {
        incomingRequests.firstOrNull { it.fromUid == targetUid }
    }
    val isFollowing = targetUid in followingIds

    val liveFriendsCount = targetFriendIdsState?.size ?: (profile?.friendsCount ?: 0)
    val liveFollowersCount = maxOf(profile?.followersCount ?: 0, targetFollowerIds.size)
    val liveFollowingCount = maxOf(profile?.followingCount ?: 0, targetFollowingIds.size)

    var showEditDialog by remember { mutableStateOf(false) }
    var showVerifyDialog by remember { mutableStateOf(false) }
    var showUnfriendConfirm by remember { mutableStateOf(false) }
    var activeCommentsPost by remember { mutableStateOf<PostItem?>(null) }
    var activeShareContent by remember { mutableStateOf<com.example.core.ShareTargetContent?>(null) }
    var viewerImages by remember { mutableStateOf<Pair<List<String>, Int>?>(null) }
    var selectedTab by remember { mutableIntStateOf(0) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        item {
            Box(modifier = Modifier.fillMaxWidth().height(210.dp)) {
                val coverUrl = profile?.coverUrl.orEmpty()
                val updatedAt = profile?.updatedAt ?: 0L
                if (coverUrl.isNotBlank()) {
                    val coverKey = avatarCacheKey(coverUrl, updatedAt)
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(coverUrl)
                            .apply { if (coverKey.isNotBlank()) { memoryCacheKey(coverKey); diskCacheKey(coverKey) } }
                            .crossfade(true)
                            .build(),
                        contentDescription = "Cover photo",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxWidth().height(160.dp).clickable {
                            viewerImages = listOf(coverUrl) to 0
                        }
                    )
                } else {
                    Image(
                        painter = painterResource(id = R.drawable.img_default_cover),
                        contentDescription = "Default cover banner",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxWidth().height(160.dp)
                    )
                }

                IconButton(
                    onClick = onBack,
                    modifier = Modifier.align(Alignment.TopStart).padding(8.dp)
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = MaterialTheme.colorScheme.onPrimary)
                }

                Box(modifier = Modifier.align(Alignment.BottomStart).padding(start = 16.dp)) {
                    UserAvatar(
                        imageUrl = profile?.avatarUrl.orEmpty(),
                        name = profile?.fullName ?: "Meet User",
                        size = 96.dp,
                        isOnline = true,
                        updatedAt = updatedAt,
                        onClick = {
                            val avatar = profile?.avatarUrl.orEmpty()
                            if (avatar.isNotBlank()) viewerImages = listOf(avatar) to 0
                        }
                    )
                }
            }
        }

        item {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                VerifiedUserName(
                    name = profile?.fullName ?: "Meet User",
                    verified = profile?.verified == true,
                    badgeType = profile?.badgeType ?: "NONE"
                )
                Text(
                    text = "@${profile?.username?.ifBlank { "meetuser" } ?: "meetuser"}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                val bioText = profile?.bio.orEmpty()
                if (bioText.isNotBlank()) {
                    Text(bioText, style = MaterialTheme.typography.bodyMedium)
                }

                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                    Text("$liveFriendsCount Friends", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelLarge)
                    Text("$liveFollowersCount Followers", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelLarge)
                    Text("$liveFollowingCount Following", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelLarge)
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    if (isMe) {
                        Button(
                            onClick = { showEditDialog = true },
                            modifier = Modifier.weight(1f).testTag("edit_profile_button"),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Edit Profile")
                        }
                        OutlinedButton(
                            onClick = onOpenCreatorStudio,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Default.MonetizationOn, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Creator Studio")
                        }
                    } else {
                        when {
                            isFriend -> {
                                OutlinedButton(
                                    onClick = { showUnfriendConfirm = true },
                                    enabled = !isFriendProcessing,
                                    modifier = Modifier.weight(1f).testTag("unfriend_button")
                                ) {
                                    Text(if (isFriendProcessing) "..." else "Friends ✓")
                                }
                            }
                            incomingReq != null -> {
                                Button(
                                    onClick = { viewModel.acceptFriendRequest(incomingReq) },
                                    enabled = !isFriendProcessing && isValidFirebaseKey(targetUid),
                                    modifier = Modifier.weight(1f).testTag("accept_profile_friend_button")
                                ) {
                                    Text(if (isFriendProcessing) "Confirming..." else "Accept")
                                }
                            }
                            isSentRequest -> {
                                OutlinedButton(
                                    onClick = { viewModel.cancelFriendRequest(targetUid) },
                                    enabled = !isFriendProcessing,
                                    modifier = Modifier.weight(1f).testTag("cancel_profile_request_button")
                                ) {
                                    Text(if (isFriendProcessing) "..." else "Requested")
                                }
                            }
                            else -> {
                                Button(
                                    onClick = { viewModel.sendFriendRequest(targetUid) },
                                    enabled = !isFriendProcessing && isValidFirebaseKey(targetUid),
                                    modifier = Modifier.weight(1f).testTag("add_profile_friend_button")
                                ) {
                                    Text(if (isFriendProcessing) "Sending..." else "Add Friend")
                                }
                            }
                        }

                        if (isFollowing) {
                            OutlinedButton(
                                onClick = { viewModel.toggleFollow(targetUid, false) },
                                modifier = Modifier.weight(1f).testTag("unfollow_profile_button")
                            ) {
                                Text("Following")
                            }
                        } else {
                            Button(
                                onClick = { viewModel.toggleFollow(targetUid, true) },
                                modifier = Modifier.weight(1f).testTag("follow_profile_button")
                            ) {
                                Text("Follow")
                            }
                        }

                        IconButton(
                            onClick = { onOpenChat(targetUid) },
                            modifier = Modifier.testTag("message_profile_button")
                        ) {
                            Icon(Icons.Default.Chat, contentDescription = "Message user")
                        }
                    }
                }

                if (isMe && profile != null && profile.profileSkipped && !profile.profileCompleted) {
                    Spacer(Modifier.height(4.dp))
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Finish your Meet profile", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                                Text("Add bio, location, and photo so friends recognize you.", style = MaterialTheme.typography.bodySmall)
                            }
                            TextButton(onClick = onOpenCompleteProfile) { Text("Complete") }
                        }
                    }
                }

                if (isMe) {
                    Spacer(Modifier.height(4.dp))
                    val activeBadge = com.example.model.VerificationBadgeType.fromRaw(profile?.badgeType, profile?.verified == true)
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                com.example.ui.components.VerificationBadgeIcon(
                                    badgeType = if (activeBadge != com.example.model.VerificationBadgeType.NONE) activeBadge else com.example.model.VerificationBadgeType.BLUE,
                                    size = 24.dp
                                )
                                Column {
                                    Text(
                                        text = when {
                                            activeBadge != com.example.model.VerificationBadgeType.NONE -> "${activeBadge.label} Active"
                                            myVerificationRequest?.status == "UNDER_REVIEW" || myVerificationRequest?.status == "PENDING" -> "Verification Under Review"
                                            myVerificationRequest?.status == "ADDITIONAL_INFO_REQUIRED" -> "Additional Info Required"
                                            myVerificationRequest?.status == "REJECTED" -> "Verification Declined"
                                            else -> "Request Identity Verification"
                                        },
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = when {
                                            activeBadge != com.example.model.VerificationBadgeType.NONE -> "${activeBadge.subtitle} badge visible across Meet."
                                            myVerificationRequest?.status == "UNDER_REVIEW" || myVerificationRequest?.status == "PENDING" -> "Your verification documents are being reviewed securely."
                                            else -> "Blue, Gold, Business & Official verification badges."
                                        },
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }
                            if (activeBadge == com.example.model.VerificationBadgeType.NONE) {
                                Button(
                                    onClick = onOpenKycVerification,
                                    modifier = Modifier.testTag("apply_verification_button")
                                ) {
                                    Text(
                                        if (myVerificationRequest?.status == "UNDER_REVIEW" || myVerificationRequest?.status == "PENDING") "Status"
                                        else "Verify"
                                    )
                                }
                            }
                        }
                    }
                }

                Card(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("About", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        ProfileInfoRow(Icons.Default.Work, profile?.workplace.orEmpty(), "Workplace")
                        ProfileInfoRow(Icons.Default.School, profile?.education.orEmpty(), "Education")
                        ProfileInfoRow(Icons.Default.LocationOn, profile?.location.orEmpty(), "Location")
                        ProfileInfoRow(Icons.Default.Favorite, profile?.relationshipStatus.orEmpty(), "Relationship")
                        ProfileInfoRow(Icons.Default.Language, profile?.website.orEmpty(), "Website")
                    }
                }
            }
        }

        item {
            TabRow(selectedTabIndex = selectedTab) {
                Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("Timeline") })
                Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("Photos") })
                Tab(selected = selectedTab == 2, onClick = { selectedTab = 2 }, text = { Text("Videos") })
            }
        }

        if (selectedTab == 0) {
            if (userPosts.isEmpty()) {
                item {
                    EmptyStateCard(
                        icon = Icons.Default.PhotoAlbum,
                        title = "No Timeline Posts Yet",
                        subtitle = "Posts shared by this profile will appear here."
                    )
                }
            } else {
                items(userPosts, key = { it.postId }) { post ->
                    val reactions = allPostReactions[post.postId].orEmpty()
                    val liveAuthor = usersByUid[post.authorId] ?: profile
                    val syncedPost = if (liveAuthor != null) {
                        post.copy(
                            authorName = liveAuthor.fullName.ifBlank { post.authorName },
                            authorAvatarUrl = liveAuthor.avatarUrl.ifBlank { post.authorAvatarUrl },
                            authorVerified = liveAuthor.verified,
                            authorBadgeType = liveAuthor.badgeType.ifBlank { post.authorBadgeType }
                        )
                    } else post
                    PostCard(
                        post = syncedPost,
                        currentUserId = viewModel.currentUserId,
                        reactionsMap = reactions,
                        authorUpdatedAt = liveAuthor?.updatedAt ?: post.createdAt,
                        onReact = { viewModel.reactToPost(post.postId, it) },
                        onCommentClick = { activeCommentsPost = syncedPost },
                        onShareClick = {
                            activeShareContent = com.example.core.MeetShareHelper.buildPostShareContent(
                                postId = syncedPost.postId,
                                authorName = syncedPost.authorName,
                                excerpt = syncedPost.text
                            )
                        },
                        onSaveClick = { viewModel.toggleSavePost(syncedPost, true) },
                        onVotePoll = { viewModel.votePoll(post.postId, it) },
                        onDelete = { viewModel.deletePost(post.postId) },
                        onReport = { viewModel.reportContent("POST", post.postId, "Report") },
                        onAuthorClick = { if (post.authorId.isNotBlank()) onOpenProfile(post.authorId) },
                        onHashtagClick = onOpenSearch,
                        onMentionClick = { handle -> viewModel.resolveUidByUsername(handle)?.let(onOpenProfile) },
                        onMediaClick = { idx ->
                            if (syncedPost.mediaUrls.isNotEmpty()) {
                                viewerImages = syncedPost.mediaUrls to idx
                            }
                        }
                    )
                }
            }
        } else if (selectedTab == 1) {
            val allPhotos = userPosts.flatMapIndexed { _, p ->
                p.mediaUrls.filterIndexed { i, url ->
                    val mediaType = p.mediaTypes.getOrNull(i)
                    !mediaType.equals("VIDEO", true) && !url.lowercase().endsWith(".mp4")
                }
            }
            if (allPhotos.isEmpty()) {
                item {
                    EmptyStateCard(
                        icon = Icons.Default.Collections,
                        title = "No Photos Yet",
                        subtitle = "Photos uploaded to posts will populate this gallery."
                    )
                }
            } else {
                items(allPhotos.indices.toList(), key = { "photo_$it" }) { idx ->
                    AsyncImage(
                        model = allPhotos[idx],
                        contentDescription = "Gallery image ${idx + 1}",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(220.dp)
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { viewerImages = allPhotos to idx }
                    )
                }
            }
        } else {
            val postVideoUrls = userPosts.flatMapIndexed { _, p ->
                p.mediaUrls.filterIndexed { i, url ->
                    val t = p.mediaTypes.getOrNull(i)
                    t.equals("VIDEO", true) || url.lowercase().let { it.endsWith(".mp4") || it.contains("posts-videos") }
                }
            }
            val videoItems = (postVideoUrls + userReels.map { it.videoUrl }).distinct()
            if (videoItems.isEmpty()) {
                item {
                    EmptyStateCard(
                        icon = Icons.Default.VideoLibrary,
                        title = "No Videos Yet",
                        subtitle = "Videos and Reels posted by this profile will appear here."
                    )
                }
            } else {
                items(videoItems, key = { it }) { videoUrl ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                            .clip(RoundedCornerShape(14.dp))
                    ) {
                        FeedVideoPlayer(videoUrl = videoUrl, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }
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

    if (showEditDialog && profile != null) {
        EditProfileDialog(
            profile = profile,
            onDismiss = { showEditDialog = false },
            onSave = { updated, avatarUri, coverUri ->
                viewModel.updateProfile(updated, avatarUri, coverUri)
                showEditDialog = false
            }
        )
    }

    if (showVerifyDialog) {
        ApplyVerificationDialog(
            onDismiss = { showVerifyDialog = false },
            onSubmit = { category, reason, refUrl ->
                viewModel.submitVerificationRequest(category, reason, refUrl)
                showVerifyDialog = false
            }
        )
    }

    if (showUnfriendConfirm) {
        val displayName = profile?.fullName?.ifBlank { "this user" } ?: "this user"
        AlertDialog(
            onDismissRequest = { showUnfriendConfirm = false },
            title = { Text("Unfriend $displayName?") },
            text = { Text("Are you sure you want to remove $displayName from your friends list?") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        showUnfriendConfirm = false
                        viewModel.removeFriend(targetUid)
                    },
                    modifier = Modifier.testTag("profile_confirm_unfriend_button")
                ) {
                    Text("Unfriend")
                }
            },
            dismissButton = {
                TextButton(onClick = { showUnfriendConfirm = false }) {
                    Text("Cancel")
                }
            }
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
private fun ApplyVerificationDialog(
    onDismiss: () -> Unit,
    onSubmit: (String, String, String) -> Unit
) {
    var category by remember { mutableStateOf("Creator") }
    var reason by remember { mutableStateOf("") }
    var referenceUrl by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Request Blue Verified Badge") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Creator", "Public Figure", "Brand").forEach { cat ->
                        FilterChip(selected = category == cat, onClick = { category = cat }, label = { Text(cat) })
                    }
                }
                OutlinedTextField(
                    value = reason,
                    onValueChange = { reason = it },
                    label = { Text("Why should this account be verified?") },
                    minLines = 2
                )
                OutlinedTextField(
                    value = referenceUrl,
                    onValueChange = { referenceUrl = it },
                    label = { Text("Website or Social Reference Link (optional)") },
                    singleLine = true
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSubmit(category, reason, referenceUrl) },
                enabled = reason.isNotBlank(),
                modifier = Modifier.testTag("submit_verification_request")
            ) {
                Text("Submit")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun ProfileInfoRow(icon: androidx.compose.ui.graphics.vector.ImageVector, value: String, label: String) {
    if (value.isBlank()) return
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(icon, contentDescription = label, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun EditProfileDialog(
    profile: UserProfile,
    onDismiss: () -> Unit,
    onSave: (UserProfile, Uri?, Uri?) -> Unit
) {
    var fullName by remember { mutableStateOf(profile.fullName) }
    var username by remember { mutableStateOf(profile.username) }
    var bio by remember { mutableStateOf(profile.bio) }
    var location by remember { mutableStateOf(profile.location) }
    var workplace by remember { mutableStateOf(profile.workplace) }
    var education by remember { mutableStateOf(profile.education) }
    var website by remember { mutableStateOf(profile.website) }
    var accountPrivate by remember { mutableStateOf(profile.accountPrivate) }
    var avatarUri by remember { mutableStateOf<Uri?>(null) }
    var coverUri by remember { mutableStateOf<Uri?>(null) }

    val avatarPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { avatarUri = it }
    val coverPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { coverUri = it }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit Profile") },
        text = {
            Column(
                modifier = Modifier.imePadding().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { avatarPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                        Text(if (avatarUri == null) "Avatar" else "Avatar ✓")
                    }
                    OutlinedButton(onClick = { coverPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                        Text(if (coverUri == null) "Cover" else "Cover ✓")
                    }
                }
                OutlinedTextField(value = fullName, onValueChange = { fullName = it }, label = { Text("Full Name") })
                OutlinedTextField(value = username, onValueChange = { username = it }, label = { Text("Username") })
                OutlinedTextField(value = bio, onValueChange = { bio = it }, label = { Text("Bio") })
                OutlinedTextField(value = location, onValueChange = { location = it }, label = { Text("Location") })
                OutlinedTextField(value = workplace, onValueChange = { workplace = it }, label = { Text("Workplace") })
                OutlinedTextField(value = education, onValueChange = { education = it }, label = { Text("Education") })
                OutlinedTextField(value = website, onValueChange = { website = it }, label = { Text("Website") })
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("Private Account")
                    Switch(checked = accountPrivate, onCheckedChange = { accountPrivate = it })
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                onSave(
                    profile.copy(
                        fullName = fullName.trim(),
                        username = username.trim().lowercase(),
                        bio = bio.trim(),
                        location = location.trim(),
                        workplace = workplace.trim(),
                        education = education.trim(),
                        website = website.trim(),
                        accountPrivate = accountPrivate
                    ),
                    avatarUri,
                    coverUri
                )
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
