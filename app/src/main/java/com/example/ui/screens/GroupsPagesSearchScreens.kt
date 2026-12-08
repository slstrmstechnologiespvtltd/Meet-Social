package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.R
import com.example.model.GroupItem
import com.example.model.UserProfile
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.UserAvatar
import com.example.ui.components.VerifiedUserName
import com.example.ui.theme.MeetBlue
import com.example.viewmodel.CommunityViewModel
import com.example.viewmodel.MeetViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupsScreen(
    viewModel: MeetViewModel,
    communityViewModel: CommunityViewModel,
    onBack: () -> Unit
) {
    val groups by viewModel.groups.collectAsStateWithLifecycle()
    val allUsers by viewModel.allUsers.collectAsStateWithLifecycle()
    val me by viewModel.myProfile.collectAsStateWithLifecycle()
    val posts by viewModel.posts.collectAsStateWithLifecycle()
    var showCreate by remember { mutableStateOf(false) }
    var selectedGroup by remember { mutableStateOf<GroupItem?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Groups & Communities", fontWeight = FontWeight.Bold) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } }
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { showCreate = true }, modifier = Modifier.testTag("create_group_fab")) {
                Icon(Icons.Default.Add, contentDescription = "Create Group")
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (groups.isEmpty()) {
                item {
                    EmptyStateCard(
                        icon = Icons.Default.Groups,
                        title = "No Groups Yet",
                        subtitle = "Create public or private communities with rules, announcements, polls, and member approvals.",
                        actionLabel = "Create Group",
                        onAction = { showCreate = true }
                    )
                }
            } else {
                items(groups.distinctBy { it.groupId }.filter { it.groupId.isNotBlank() }, key = { it.groupId }) { g ->
                    val members by communityViewModel.observeGroupMembers(g.groupId).collectAsStateWithLifecycle(initialValue = emptyMap())
                    val isMember = members.containsKey(viewModel.currentUserId)
                    Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().clickable { selectedGroup = g }) {
                        Column {
                            if (g.coverUrl.isNotBlank()) {
                                AsyncImage(
                                    model = g.coverUrl,
                                    contentDescription = g.name,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxWidth().height(110.dp)
                                )
                            }
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(g.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                        Text("${g.category} • ${members.size.coerceAtLeast(g.memberCount)} members", style = MaterialTheme.typography.labelSmall, color = MeetBlue)
                                    }
                                    AssistChip(onClick = {}, label = { Text(g.privacy) })
                                }
                                if (g.description.isNotBlank()) Text(g.description, style = MaterialTheme.typography.bodySmall)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (!isMember) {
                                        Button(onClick = {
                                            communityViewModel.requestOrJoinGroup(g, me ?: UserProfile(uid = viewModel.currentUserId, fullName = "Member"))
                                        }) {
                                            Text(if (g.requireApproval) "Request to Join" else "Join Group")
                                        }
                                    } else {
                                        OutlinedButton(onClick = { communityViewModel.leaveGroup(g.groupId) }) { Text("Joined ✓") }
                                    }
                                    OutlinedButton(onClick = { selectedGroup = g }) { Text("Open Community") }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreate) {
        var name by remember { mutableStateOf("") }
        var category by remember { mutableStateOf("Community") }
        var desc by remember { mutableStateOf("") }
        var rules by remember { mutableStateOf("") }
        var privacy by remember { mutableStateOf("PUBLIC") }
        var hidden by remember { mutableStateOf(false) }
        var requireApproval by remember { mutableStateOf(false) }
        var coverUri by remember { mutableStateOf<Uri?>(null) }
        val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { if (it != null) coverUri = it }

        AlertDialog(
            onDismissRequest = { showCreate = false },
            title = { Text("Create Community Group") },
            text = {
                LazyColumn(modifier = Modifier.heightIn(max = 360.dp).imePadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Group Name") }) }
                    item {
                        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("Community", "Tech", "Gaming", "Education", "Fitness", "Creator").forEach { cat ->
                                FilterChip(selected = category == cat, onClick = { category = cat }, label = { Text(cat) })
                            }
                        }
                    }
                    item { OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("Description") }) }
                    item { OutlinedTextField(value = rules, onValueChange = { rules = it }, label = { Text("Group Rules") }) }
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(selected = privacy == "PUBLIC", onClick = { privacy = "PUBLIC" }, label = { Text("Public") })
                            FilterChip(selected = privacy == "PRIVATE", onClick = { privacy = "PRIVATE" }, label = { Text("Private") })
                            OutlinedButton(onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                                Text(if (coverUri == null) "Cover" else "Cover ✓")
                            }
                        }
                    }
                    item {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Require Admin Approval")
                            Switch(checked = requireApproval, onCheckedChange = { requireApproval = it })
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Hidden Group")
                            Switch(checked = hidden, onCheckedChange = { hidden = it })
                        }
                    }
                }
            },
            confirmButton = {
                Button(enabled = name.isNotBlank(), onClick = {
                    communityViewModel.createFullGroup(
                        GroupItem(
                            name = name.trim(),
                            category = category,
                            description = desc.trim(),
                            rules = rules.trim(),
                            privacy = privacy,
                            hidden = hidden,
                            requireApproval = requireApproval
                        ),
                        coverUri
                    )
                    showCreate = false
                }) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { showCreate = false }) { Text("Cancel") } }
        )
    }

    selectedGroup?.let { grp ->
        val freshGroup = groups.firstOrNull { it.groupId == grp.groupId } ?: grp
        val members by communityViewModel.observeGroupMembers(freshGroup.groupId).collectAsStateWithLifecycle(initialValue = emptyMap())
        val joinReqs by communityViewModel.observeGroupJoinRequests(freshGroup.groupId).collectAsStateWithLifecycle(initialValue = emptyList())
        val grpPosts = posts.filter { it.groupId == freshGroup.groupId }
        val isOwnerOrAdmin = freshGroup.ownerId == viewModel.currentUserId || members[viewModel.currentUserId] in listOf("OWNER", "ADMIN", "MODERATOR")
        var postInput by remember { mutableStateOf("") }
        var announcementInput by remember { mutableStateOf(freshGroup.announcement) }

        AlertDialog(
            onDismissRequest = { selectedGroup = null },
            title = { Text(freshGroup.name) },
            text = {
                LazyColumn(modifier = Modifier.heightIn(max = 420.dp).imePadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (freshGroup.announcement.isNotBlank()) {
                        item {
                            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                                Text("📢 Announcement: ${freshGroup.announcement}", modifier = Modifier.padding(10.dp), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    if (freshGroup.rules.isNotBlank()) {
                        item { Text("Rules: ${freshGroup.rules}", style = MaterialTheme.typography.labelSmall) }
                    }
                    if (isOwnerOrAdmin) {
                        item {
                            OutlinedTextField(value = announcementInput, onValueChange = { announcementInput = it }, label = { Text("Update Announcement") })
                            Button(onClick = { communityViewModel.setGroupAnnouncementAndPin(freshGroup.groupId, announcementInput) }) {
                                Text("Save Announcement")
                            }
                        }
                        if (joinReqs.isNotEmpty()) {
                            item { Text("Pending Requests (${joinReqs.size})", fontWeight = FontWeight.Bold) }
                            items(joinReqs.distinctBy { it.uid }.filter { it.uid.isNotBlank() }, key = { it.uid }) { req ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text(req.fullName, modifier = Modifier.weight(1f))
                                    TextButton(onClick = { communityViewModel.reviewGroupJoinRequest(freshGroup.groupId, req.uid, true) }) { Text("Approve") }
                                    TextButton(onClick = { communityViewModel.reviewGroupJoinRequest(freshGroup.groupId, req.uid, false) }) { Text("Decline") }
                                }
                            }
                        }
                    }
                    item {
                        OutlinedTextField(value = postInput, onValueChange = { postInput = it }, label = { Text("Write group discussion post") })
                        Button(enabled = postInput.isNotBlank(), onClick = {
                            viewModel.publishRichPost(text = postInput, type = "TEXT", audience = "PUBLIC", mediaItems = emptyList(), groupId = freshGroup.groupId)
                            postInput = ""
                        }) { Text("Post to Group") }
                    }
                    items(grpPosts.distinctBy { it.postId }.filter { it.postId.isNotBlank() }, key = { it.postId }) { p ->
                        Card {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text("${p.authorName}: ${p.text}", style = MaterialTheme.typography.bodySmall)
                                if (isOwnerOrAdmin) {
                                    TextButton(onClick = { communityViewModel.setGroupAnnouncementAndPin(freshGroup.groupId, freshGroup.announcement, p.postId) }) {
                                        Text(if (freshGroup.pinnedPostId == p.postId) "Pinned ✓" else "Pin Post")
                                    }
                                }
                            }
                        }
                    }
                    item { Text("Members (${members.size})", fontWeight = FontWeight.Bold) }
                    items(members.entries.toList(), key = { it.key }) { (mUid, role) ->
                        val name = allUsers.firstOrNull { it.uid == mUid }?.fullName ?: mUid.take(8)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("$name ($role)", style = MaterialTheme.typography.bodySmall)
                            if (isOwnerOrAdmin && mUid != viewModel.currentUserId) {
                                TextButton(onClick = { communityViewModel.setGroupMemberRole(freshGroup.groupId, mUid, null) }) { Text("Remove") }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { selectedGroup = null }) { Text("Close") } }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GlobalSearchScreen(
    viewModel: MeetViewModel,
    initialQuery: String = "",
    onBack: () -> Unit,
    onOpenProfile: (String) -> Unit
) {
    val users by viewModel.allUsers.collectAsStateWithLifecycle()
    val usersByUid by viewModel.usersByUid.collectAsStateWithLifecycle()
    val posts by viewModel.posts.collectAsStateWithLifecycle()
    val reels by viewModel.reels.collectAsStateWithLifecycle()
    val groups by viewModel.groups.collectAsStateWithLifecycle()
    val pages by viewModel.pages.collectAsStateWithLifecycle()
    val history by viewModel.searchHistory.collectAsStateWithLifecycle()

    var query by remember(initialQuery) { mutableStateOf(initialQuery) }
    val q = query.trim()

    val trendingTags = remember(posts, reels) {
        (posts.flatMap { it.hashtags } + reels.flatMap { it.hashtags })
            .groupingBy { it.lowercase() }
            .eachCount()
            .entries
            .sortedByDescending { it.value }
            .take(8)
            .map { "#${it.key}" }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text(stringResource(R.string.search_hint)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("global_search_input"),
                        trailingIcon = {
                            if (query.isNotBlank()) {
                                IconButton(onClick = { viewModel.recordSearch(query) }) {
                                    Icon(Icons.Default.Search, contentDescription = "Search")
                                }
                            }
                        }
                    )
                },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (q.isBlank()) {
                if (history.isNotEmpty()) {
                    item {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Recent Searches", fontWeight = FontWeight.Bold)
                            TextButton(onClick = { viewModel.clearSearchHistory() }) { Text("Clear") }
                        }
                    }
                    items(history) { term ->
                        ListItem(
                            headlineContent = { Text(term) },
                            leadingContent = { Icon(Icons.Default.History, contentDescription = null) },
                            modifier = Modifier.clickable { query = term }
                        )
                    }
                }
                if (trendingTags.isNotEmpty()) {
                    item {
                        Text("Trending Hashtags", fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            trendingTags.take(4).forEach { tag ->
                                AssistChip(onClick = { query = tag }, label = { Text(tag) })
                            }
                        }
                    }
                }
            } else {
                val matchedUsers = users.filter { it.fullName.contains(q, true) || it.username.contains(q, true) }
                val matchedPosts = posts.filter { it.text.contains(q, true) || it.hashtags.any { h -> "#$h".contains(q, true) } }
                val matchedGroups = groups.filter { it.name.contains(q, true) }
                val matchedPages = pages.filter { it.name.contains(q, true) }

                items(matchedUsers.distinctBy { it.uid }.filter { it.uid.isNotBlank() }, key = { "u_${it.uid}" }) { u ->
                    ListItem(
                        leadingContent = { UserAvatar(u.avatarUrl, u.fullName, size = 40.dp, updatedAt = u.updatedAt) },
                        headlineContent = { VerifiedUserName(u.fullName, u.verified, u.badgeType) },
                        supportingContent = { Text("@${u.username}") },
                        modifier = Modifier.clickable { viewModel.recordSearch(q); onOpenProfile(u.uid) }
                    )
                }
                items(matchedPosts.distinctBy { it.postId }.filter { it.postId.isNotBlank() }, key = { "p_${it.postId}" }) { p ->
                    val author = usersByUid[p.authorId]
                    ListItem(
                        leadingContent = {
                            UserAvatar(
                                imageUrl = author?.avatarUrl?.ifBlank { p.authorAvatarUrl } ?: p.authorAvatarUrl,
                                name = author?.fullName?.ifBlank { p.authorName } ?: p.authorName,
                                size = 38.dp,
                                updatedAt = author?.updatedAt ?: p.createdAt
                            )
                        },
                        headlineContent = { Text(author?.fullName?.ifBlank { p.authorName } ?: p.authorName) },
                        supportingContent = { Text(p.text.take(100)) },
                        modifier = Modifier.clickable {
                            viewModel.recordSearch(q)
                            if (p.authorId.isNotBlank()) onOpenProfile(p.authorId)
                        }
                    )
                }
                items(matchedGroups.distinctBy { it.groupId }.filter { it.groupId.isNotBlank() }, key = { "g_${it.groupId}" }) { g ->
                    ListItem(
                        leadingContent = { Icon(Icons.Default.Groups, contentDescription = null) },
                        headlineContent = { Text(g.name) },
                        supportingContent = { Text("Group • ${g.privacy}") }
                    )
                }
                items(matchedPages.distinctBy { it.pageId }.filter { it.pageId.isNotBlank() }, key = { "pg_${it.pageId}" }) { pg ->
                    ListItem(
                        leadingContent = { Icon(Icons.Default.Storefront, contentDescription = null) },
                        headlineContent = { Text(pg.name) },
                        supportingContent = { Text("Page • ${pg.category}") }
                    )
                }
            }
        }
    }
}
