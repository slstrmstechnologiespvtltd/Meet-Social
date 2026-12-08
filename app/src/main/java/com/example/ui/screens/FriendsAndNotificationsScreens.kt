package com.example.ui.screens

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Message
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.deduplicateFriendRequests
import com.example.core.isValidFirebaseKey
import com.example.model.NotificationItem
import com.example.model.NotificationPreferences
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.UserAvatar
import com.example.ui.components.VerifiedUserName
import com.example.ui.components.formatRelativeTime
import com.example.viewmodel.MeetViewModel
import com.example.viewmodel.PlatformViewModel

@Composable
fun FriendsScreen(
    viewModel: MeetViewModel,
    onOpenProfile: (String) -> Unit,
    onStartChat: (String) -> Unit
) {
    val rawRequests by viewModel.friendRequests.collectAsStateWithLifecycle()
    val requests = remember(rawRequests) { deduplicateFriendRequests(rawRequests) }
    val sentRequestUids by viewModel.sentFriendRequestUids.collectAsStateWithLifecycle()
    val friendIds by viewModel.friendIds.collectAsStateWithLifecycle()
    val followingIds by viewModel.followingIds.collectAsStateWithLifecycle()
    val allUsers by viewModel.allUsers.collectAsStateWithLifecycle()
    val usersByUid by viewModel.usersByUid.collectAsStateWithLifecycle()
    val processingUids by viewModel.processingFriendUids.collectAsStateWithLifecycle()
    var contactsNotice by remember { mutableStateOf<String?>(null) }
    var pendingUnfriendUser by remember { mutableStateOf<com.example.model.UserProfile?>(null) }

    val contactsPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        contactsNotice = if (granted) {
            "Contacts access granted. Matching phone contacts on Meet Social..."
        } else {
            "Contacts permission declined. Showing global suggestions."
        }
    }

    val incomingFromUids = remember(requests) { requests.map { it.fromUid }.toSet() }
    val myFriends = remember(allUsers, friendIds) {
        allUsers.filter { it.uid in friendIds && it.uid.isNotBlank() }.distinctBy { it.uid }
    }
    val suggestions = remember(allUsers, friendIds, incomingFromUids, viewModel.currentUserId) {
        allUsers.filter {
            it.uid != viewModel.currentUserId &&
                it.uid.isNotBlank() &&
                it.uid !in friendIds &&
                it.uid !in incomingFromUids
        }.distinctBy { it.uid }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Friends", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                OutlinedButton(
                    onClick = { contactsPermissionLauncher.launch(Manifest.permission.READ_CONTACTS) },
                    modifier = Modifier.testTag("find_contacts_button")
                ) {
                    Icon(Icons.Default.Contacts, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Find Contacts")
                }
            }
            contactsNotice?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
        }

        if (requests.isNotEmpty()) {
            item {
                Text("Friend Requests (${requests.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            items(requests, key = { it.fromUid.ifBlank { it.requestId } }) { req ->
                val isProcessing = req.fromUid in processingUids
                val liveSender = usersByUid[req.fromUid]
                val senderName = liveSender?.fullName?.ifBlank { req.fromName } ?: req.fromName.ifBlank { "Meet User" }
                val senderUsername = liveSender?.username?.ifBlank { req.fromUsername } ?: req.fromUsername
                val senderAvatar = liveSender?.avatarUrl?.ifBlank { req.fromAvatarUrl } ?: req.fromAvatarUrl
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.clickable(enabled = isValidFirebaseKey(req.fromUid)) {
                        if (isValidFirebaseKey(req.fromUid)) onOpenProfile(req.fromUid)
                    }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        UserAvatar(
                            imageUrl = senderAvatar,
                            name = senderName,
                            size = 48.dp,
                            updatedAt = liveSender?.updatedAt ?: req.createdAt
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(senderName, fontWeight = FontWeight.Bold)
                            if (senderUsername.isNotBlank()) {
                                Text("@$senderUsername", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                                Button(
                                    onClick = { viewModel.acceptFriendRequest(req) },
                                    enabled = !isProcessing && isValidFirebaseKey(req.fromUid),
                                    modifier = Modifier.testTag("accept_request_${req.fromUid}")
                                ) { Text(if (isProcessing) "Confirming..." else "Confirm") }
                                OutlinedButton(
                                    onClick = { viewModel.rejectFriendRequest(req) },
                                    enabled = !isProcessing,
                                    modifier = Modifier.testTag("reject_request_${req.fromUid}")
                                ) { Text("Delete") }
                            }
                        }
                    }
                }
            }
        }

        item {
            Text("Your Friends (${myFriends.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
        if (myFriends.isEmpty()) {
            item {
                Text(
                    "No friends added yet. Send a friend request below.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            items(myFriends, key = { it.uid }) { user ->
                val isProcessing = user.uid in processingUids
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.clickable { onOpenProfile(user.uid) }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        UserAvatar(
                            imageUrl = user.avatarUrl,
                            name = user.fullName,
                            size = 46.dp,
                            isOnline = true,
                            updatedAt = user.updatedAt
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            VerifiedUserName(user.fullName, user.verified, user.badgeType)
                            Text("@${user.username}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = { onStartChat(user.uid) }) {
                            Icon(Icons.AutoMirrored.Filled.Message, contentDescription = "Message ${user.fullName}", tint = MaterialTheme.colorScheme.primary)
                        }
                        IconButton(
                            enabled = !isProcessing,
                            onClick = { pendingUnfriendUser = user },
                            modifier = Modifier.testTag("friends_unfriend_${user.uid}")
                        ) {
                            Icon(Icons.Default.PersonRemove, contentDescription = "Unfriend ${user.fullName}", tint = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }

        pendingUnfriendUser?.let { target ->
            item(key = "unfriend_dialog_anchor") {
                AlertDialog(
                    onDismissRequest = { pendingUnfriendUser = null },
                    title = { Text("Unfriend ${target.fullName}?") },
                    text = { Text("Are you sure you want to remove ${target.fullName} from your friends list?") },
                    confirmButton = {
                        Button(
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                            onClick = {
                                val uid = target.uid
                                pendingUnfriendUser = null
                                viewModel.removeFriend(uid)
                            },
                            modifier = Modifier.testTag("confirm_unfriend_button")
                        ) {
                            Text("Unfriend")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { pendingUnfriendUser = null }) {
                            Text("Cancel")
                        }
                    }
                )
            }
        }

        item {
            Text("People You May Know (${suggestions.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
        if (suggestions.isEmpty()) {
            item {
                EmptyStateCard(
                    icon = Icons.Default.GroupAdd,
                    title = "Discover Friends",
                    subtitle = "As other people join Meet Social Media, suggested connections will appear here."
                )
            }
        } else {
            items(suggestions.distinctBy { it.uid }.filter { it.uid.isNotBlank() }, key = { it.uid }) { user ->
                val isRequested = user.uid in sentRequestUids
                val isFollowing = user.uid in followingIds
                val isProcessing = user.uid in processingUids
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.clickable { if (isValidFirebaseKey(user.uid)) onOpenProfile(user.uid) }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        UserAvatar(
                            imageUrl = user.avatarUrl,
                            name = user.fullName,
                            size = 46.dp,
                            updatedAt = user.updatedAt
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            VerifiedUserName(user.fullName, user.verified, user.badgeType)
                            Text("@${user.username}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(top = 6.dp)
                            ) {
                                if (isRequested) {
                                    OutlinedButton(
                                        onClick = { viewModel.cancelFriendRequest(user.uid) },
                                        enabled = !isProcessing,
                                        modifier = Modifier.testTag("cancel_friend_${user.uid}")
                                    ) {
                                        Text(if (isProcessing) "..." else "Requested")
                                    }
                                } else {
                                    Button(
                                        onClick = { viewModel.sendFriendRequest(user.uid) },
                                        enabled = !isProcessing,
                                        modifier = Modifier.testTag("add_friend_${user.uid}")
                                    ) {
                                        Text(if (isProcessing) "Sending..." else "Add Friend")
                                    }
                                }
                                OutlinedButton(
                                    onClick = { viewModel.toggleFollow(user.uid, !isFollowing) },
                                    modifier = Modifier.testTag("follow_toggle_${user.uid}")
                                ) {
                                    Text(if (isFollowing) "Following" else "Follow")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotificationsScreen(
    viewModel: MeetViewModel,
    platformViewModel: PlatformViewModel? = null,
    onNotificationSelected: (NotificationItem) -> Unit = {}
) {
    val notifications by viewModel.notifications.collectAsStateWithLifecycle()
    val uniqueNotifications = remember(notifications) {
        notifications.distinctBy { it.notificationId.ifBlank { "${it.type}_${it.createdAt}_${it.actorUid}" } }
    }
    val hasUnread = remember(notifications) { notifications.any { !it.read } }
    val notifPrefs = platformViewModel?.notificationPrefs?.collectAsStateWithLifecycle()?.value ?: NotificationPreferences()
    var showPrefsDialog by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Notifications", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (hasUnread) {
                        TextButton(
                            onClick = { viewModel.markAllNotificationsRead() },
                            modifier = Modifier.testTag("mark_all_notifications_read")
                        ) {
                            Text("Mark all read")
                        }
                    }
                    if (platformViewModel != null) {
                        IconButton(
                            onClick = { showPrefsDialog = true },
                            modifier = Modifier.testTag("notification_prefs_button")
                        ) {
                            Icon(Icons.Default.Tune, contentDescription = "Notification Preferences")
                        }
                    }
                }
            }
        }
        if (notifications.isEmpty()) {
            item {
                EmptyStateCard(
                    icon = Icons.Default.NotificationsNone,
                    title = "No Alerts Yet",
                    subtitle = "Friend requests, followers, comments, messages, and verified badge updates will appear here in real time."
                )
            }
        } else {
            items(uniqueNotifications, key = { it.notificationId.ifBlank { "${it.type}_${it.createdAt}_${it.actorUid}" } }) { notif ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            viewModel.markNotificationRead(notif.notificationId)
                            onNotificationSelected(notif)
                        },
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (notif.read) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.primaryContainer
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = when (notif.type.uppercase()) {
                                "FRIEND_REQUEST", "FRIEND_ACCEPTED" -> Icons.Default.PersonAdd
                                "FOLLOW" -> Icons.Default.PersonAddAlt1
                                "LIKE" -> Icons.Default.ThumbUp
                                "COMMENT", "REPLY" -> Icons.Default.Comment
                                "MENTION", "TAG" -> Icons.Default.AlternateEmail
                                "GROUP", "GROUP_JOIN" -> Icons.Default.Groups
                                "PAGE" -> Icons.Default.Storefront
                                "EVENT" -> Icons.Default.Event
                                "REEL" -> Icons.Default.Movie
                                "VERIFICATION_UPDATE" -> Icons.Default.Verified
                                "PAYMENT_UPDATE" -> Icons.Default.Paid
                                "MESSAGE", "GROUP_CHAT" -> Icons.Default.NotificationsActive
                                "APP_UPDATE", "FORCED_UPDATE" -> Icons.Default.SystemUpdate
                                "ADMIN_ANNOUNCEMENT" -> Icons.Default.Campaign
                                "SECURITY_ALERT" -> Icons.Default.Security
                                else -> Icons.Default.Notifications
                            },
                            contentDescription = notif.type,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(notif.title, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                            Text(notif.body, style = MaterialTheme.typography.bodySmall)
                            Text(formatRelativeTime(notif.createdAt), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }

    if (showPrefsDialog && platformViewModel != null) {
        var draft by remember(notifPrefs) { mutableStateOf(notifPrefs) }
        AlertDialog(
            onDismissRequest = { showPrefsDialog = false },
            title = { Text("Notification Channels & Controls") },
            text = {
                LazyColumn(
                    modifier = Modifier.heightIn(max = 380.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    item {
                        PrefSwitchRow("Mute All Push Notifications", draft.muteAll) {
                            draft = draft.copy(muteAll = it)
                        }
                        HorizontalDivider(Modifier.padding(vertical = 4.dp))
                        PrefSwitchRow("Friend Requests", !draft.disable_friend_request) {
                            draft = draft.copy(disable_friend_request = !it)
                        }
                        PrefSwitchRow("Likes & Reactions", !draft.disable_like) {
                            draft = draft.copy(disable_like = !it)
                        }
                        PrefSwitchRow("Comments & Replies", !draft.disable_comment) {
                            draft = draft.copy(disable_comment = !it)
                        }
                        PrefSwitchRow("Messenger Chats", !draft.disable_message) {
                            draft = draft.copy(disable_message = !it)
                        }
                        PrefSwitchRow("Verification & KYC Updates", !draft.disable_verification_status) {
                            draft = draft.copy(disable_verification_status = !it)
                        }
                        PrefSwitchRow("Creator Monetization & Payouts", !draft.disable_monetization_eligible) {
                            draft = draft.copy(disable_monetization_eligible = !it)
                        }
                        PrefSwitchRow("App Releases & Updates", !draft.disable_app_update) {
                            draft = draft.copy(disable_app_update = !it)
                        }
                        PrefSwitchRow("Admin Announcements", !draft.disable_admin_announcement) {
                            draft = draft.copy(disable_admin_announcement = !it)
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        platformViewModel.saveNotificationPrefs(draft)
                        showPrefsDialog = false
                    },
                    modifier = Modifier.testTag("save_notification_prefs_button")
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showPrefsDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun PrefSwitchRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
