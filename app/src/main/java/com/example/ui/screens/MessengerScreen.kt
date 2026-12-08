package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.model.GroupChatRoom
import com.example.model.UserProfile
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.ImageViewerDialog
import com.example.ui.components.UserAvatar
import com.example.ui.components.formatRelativeTime
import com.example.ui.theme.MeetBlue
import com.example.viewmodel.CommunityViewModel
import com.example.viewmodel.MeetViewModel
import kotlinx.coroutines.launch

@Composable
fun MessengerHubScreen(
    viewModel: MeetViewModel,
    communityViewModel: CommunityViewModel,
    initialPeerUid: String?,
    onBack: () -> Unit
) {
    val allUsers by viewModel.allUsers.collectAsStateWithLifecycle()
    val usersByUid by viewModel.usersByUid.collectAsStateWithLifecycle()
    val groupChats by communityViewModel.groupChats.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var activeTab by remember { mutableIntStateOf(0) } // 0 = Direct, 1 = Group Chats
    var activeChatId by remember { mutableStateOf<String?>(null) }
    var activePeerUid by remember { mutableStateOf<String?>(null) }
    var activePeer by remember { mutableStateOf<UserProfile?>(null) }
    var activeGroupRoom by remember { mutableStateOf<GroupChatRoom?>(null) }
    var search by remember { mutableStateOf("") }
    var showCreateGroupChat by remember { mutableStateOf(false) }

    LaunchedEffect(initialPeerUid, allUsers) {
        if (!initialPeerUid.isNullOrBlank()) {
            val chatId = viewModel.openDirectChat(initialPeerUid)
            activeChatId = chatId
            activePeerUid = initialPeerUid
            activePeer = usersByUid[initialPeerUid] ?: allUsers.firstOrNull { it.uid == initialPeerUid }
        }
    }

    BackHandler(enabled = activeGroupRoom != null) {
        activeGroupRoom = null
    }
    BackHandler(enabled = activeChatId != null && activeGroupRoom == null) {
        activeChatId = null
        activePeerUid = null
    }

    activeGroupRoom?.let { room ->
        val latest = groupChats.firstOrNull { it.chatId == room.chatId } ?: room
        GroupChatThreadScreen(
            viewModel = viewModel,
            communityViewModel = communityViewModel,
            room = latest,
            onBack = { activeGroupRoom = null }
        )
        return
    }

    if (activeChatId != null) {
        val resolvedPeer = activePeerUid?.let { usersByUid[it] } ?: activePeer
        ChatThreadScreen(
            viewModel = viewModel,
            chatId = activeChatId!!,
            peerUid = activePeerUid ?: resolvedPeer?.uid.orEmpty(),
            peerName = resolvedPeer?.fullName?.ifBlank { "Chat" } ?: "Chat",
            peerAvatar = resolvedPeer?.avatarUrl.orEmpty(),
            peerUpdatedAt = resolvedPeer?.updatedAt ?: 0L,
            onBack = {
                activeChatId = null
                activePeerUid = null
            }
        )
        return
    }

    val contacts = remember(allUsers, search, viewModel.currentUserId) {
        allUsers.filter {
            it.uid != viewModel.currentUserId &&
                (search.isBlank() || it.fullName.contains(search, true) || it.username.contains(search, true))
        }
    }

    Scaffold(
        topBar = {
            @OptIn(ExperimentalMaterial3Api::class)
            TopAppBar(
                title = { Text("Messenger", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
                actions = {
                    IconButton(onClick = { showCreateGroupChat = true }, modifier = Modifier.testTag("create_group_chat_button")) {
                        Icon(Icons.Default.GroupAdd, contentDescription = "New Group Chat")
                    }
                }
            )
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 14.dp)) {
            TabRow(selectedTabIndex = activeTab) {
                Tab(selected = activeTab == 0, onClick = { activeTab = 0 }, text = { Text("Direct Chats") })
                Tab(selected = activeTab == 1, onClick = { activeTab = 1 }, text = { Text("Group Chats (${groupChats.size})") })
            }
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                placeholder = { Text("Search Messenger conversations...") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
            )
            if (activeTab == 0) {
                if (contacts.isEmpty()) {
                    EmptyStateCard(
                        icon = Icons.Default.ChatBubbleOutline,
                        title = "Real-Time Messenger",
                        subtitle = "Select a friend or user to start a real-time chat with Supabase media sharing."
                    )
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(contacts.distinctBy { it.uid }.filter { it.uid.isNotBlank() }, key = { it.uid }) { user ->
                            Card(
                                shape = RoundedCornerShape(14.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                modifier = Modifier.fillMaxWidth().clickable {
                                    scope.launch {
                                        val id = viewModel.openDirectChat(user.uid)
                                        if (id != null) {
                                            activePeerUid = user.uid
                                            activePeer = user
                                            activeChatId = id
                                        }
                                    }
                                }
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    UserAvatar(
                                        imageUrl = user.avatarUrl,
                                        name = user.fullName,
                                        size = 48.dp,
                                        isOnline = true,
                                        updatedAt = user.updatedAt
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(user.fullName, fontWeight = FontWeight.Bold)
                                        Text("Tap to message @${user.username}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                val filteredRooms = groupChats.filter { search.isBlank() || it.name.contains(search, true) }
                if (filteredRooms.isEmpty()) {
                    EmptyStateCard(
                        icon = Icons.Default.Groups,
                        title = "No Group Chats Yet",
                        subtitle = "Create a group chat with reactions, replies, pinned messages, and shared media.",
                        actionLabel = "Create Group Chat",
                        onAction = { showCreateGroupChat = true }
                    )
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(filteredRooms.distinctBy { it.chatId }.filter { it.chatId.isNotBlank() }, key = { it.chatId }) { room ->
                            Card(
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth().clickable { activeGroupRoom = room }
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    UserAvatar(imageUrl = room.avatarUrl, name = room.name, size = 48.dp)
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(room.name, fontWeight = FontWeight.Bold)
                                        Text(
                                            room.lastMessage.ifBlank { "${room.memberCount} participants" },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateGroupChat) {
        var name by remember { mutableStateOf("") }
        var avatarUri by remember { mutableStateOf<Uri?>(null) }
        val selected = remember { mutableStateMapOf<String, Boolean>() }
        val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { if (it != null) avatarUri = it }

        AlertDialog(
            onDismissRequest = { showCreateGroupChat = false },
            title = { Text("Create Group Chat") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Group Chat Name") })
                    OutlinedButton(onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                        Text(if (avatarUri == null) "Attach Group Icon" else "Icon Attached ✓")
                    }
                    LazyColumn(modifier = Modifier.heightIn(max = 200.dp)) {
                        items(allUsers.filter { it.uid != viewModel.currentUserId && it.uid.isNotBlank() }.distinctBy { it.uid }, key = { it.uid }) { u ->
                            val isChecked = selected[u.uid] == true
                            Row(
                                modifier = Modifier.fillMaxWidth().clickable { selected[u.uid] = !isChecked }.padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(checked = isChecked, onCheckedChange = { selected[u.uid] = it })
                                Text(u.fullName)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = name.isNotBlank(),
                    onClick = {
                        val participants = selected.filterValues { it }.keys.toList()
                        communityViewModel.createGroupChat(name.trim(), avatarUri, participants)
                        activeTab = 1
                        showCreateGroupChat = false
                    }
                ) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { showCreateGroupChat = false }) { Text("Cancel") } }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatThreadScreen(
    viewModel: MeetViewModel,
    chatId: String,
    peerUid: String = "",
    peerName: String,
    peerAvatar: String,
    peerUpdatedAt: Long = 0L,
    onBack: () -> Unit
) {
    val messages by viewModel.observeChatMessages(chatId).collectAsStateWithLifecycle(initialValue = emptyList())
    var inputText by remember { mutableStateOf("") }
    var searchInChat by remember { mutableStateOf("") }
    var showSearch by remember { mutableStateOf(false) }
    var viewerUrl by remember { mutableStateOf<String?>(null) }

    val mediaPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) {
            viewModel.sendChatMessage(chatId, text = "", mediaUri = uri, isVideo = false, peerUid = peerUid)
        }
    }

    val filtered = remember(messages, searchInChat) {
        if (searchInChat.isBlank()) messages
        else messages.filter { it.text.contains(searchInChat, ignoreCase = true) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        UserAvatar(
                            imageUrl = peerAvatar,
                            name = peerName,
                            size = 36.dp,
                            isOnline = true,
                            updatedAt = peerUpdatedAt
                        )
                        Column {
                            Text(peerName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text("Active now", style = MaterialTheme.typography.labelSmall, color = Color(0xFF22C55E))
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
                actions = {
                    IconButton(onClick = { showSearch = !showSearch }) {
                        Icon(Icons.Default.Search, contentDescription = "Search messages")
                    }
                }
            )
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding).imePadding()) {
            if (showSearch) {
                OutlinedTextField(
                    value = searchInChat,
                    onValueChange = { searchInChat = it },
                    placeholder = { Text("Search in conversation...") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
                )
            }

            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 12.dp)
            ) {
                items(
                    filtered.distinctBy { it.messageId.ifBlank { "${it.senderUid}_${it.createdAt}" } },
                    key = { it.messageId.ifBlank { "${it.senderUid}_${it.createdAt}" } }
                ) { msg ->
                    val isMine = msg.senderUid == viewModel.currentUserId
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = if (isMine) Alignment.End else Alignment.Start
                    ) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = if (isMine) MeetBlue else MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.widthIn(max = 280.dp)
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (msg.mediaUrl.isNotBlank()) {
                                    AsyncImage(
                                        model = msg.mediaUrl,
                                        contentDescription = "Chat media",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(180.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable { viewerUrl = msg.mediaUrl }
                                    )
                                }
                                if (msg.text.isNotBlank()) {
                                    Text(msg.text, color = if (isMine) Color.White else MaterialTheme.colorScheme.onSurface)
                                }
                                Text(
                                    text = "${formatRelativeTime(msg.createdAt)} • ${if (msg.seenBy.isNotEmpty()) "Seen" else "Delivered"}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isMine) Color.White.copy(alpha = 0.75f) else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                IconButton(
                    onClick = { mediaPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(Icons.Default.AttachFile, contentDescription = "Attach media")
                }
                OutlinedTextField(
                    value = inputText,
                    onValueChange = {
                        inputText = it
                        viewModel.setTyping(chatId, it.isNotBlank())
                    },
                    placeholder = { Text("Message...") },
                    modifier = Modifier.weight(1f).testTag("chat_message_input"),
                    shape = RoundedCornerShape(24.dp),
                    maxLines = 4
                )
                IconButton(
                    onClick = {
                        if (inputText.isNotBlank()) {
                            viewModel.sendChatMessage(chatId, inputText, peerUid = peerUid)
                            inputText = ""
                            viewModel.setTyping(chatId, false)
                        }
                    },
                    modifier = Modifier.size(48.dp).testTag("send_message_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send", tint = MeetBlue)
                }
            }
        }
    }

    viewerUrl?.let { url ->
        ImageViewerDialog(
            imageUrls = listOf(url),
            initialIndex = 0,
            onDismiss = { viewerUrl = null }
        )
    }
}
