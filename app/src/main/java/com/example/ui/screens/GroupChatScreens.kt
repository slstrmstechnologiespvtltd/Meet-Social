package com.example.ui.screens

import android.net.Uri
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
import com.example.model.ChatMessage
import com.example.model.GroupChatRoom
import com.example.ui.components.ImageViewerDialog
import com.example.ui.components.UserAvatar
import com.example.ui.components.formatRelativeTime
import com.example.ui.theme.MeetBlue
import com.example.viewmodel.CommunityViewModel
import com.example.viewmodel.MeetViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupChatThreadScreen(
    viewModel: MeetViewModel,
    communityViewModel: CommunityViewModel,
    room: GroupChatRoom,
    onBack: () -> Unit
) {
    val messages by communityViewModel.observeGroupChatMessages(room.chatId).collectAsStateWithLifecycle(initialValue = emptyList())
    val members by communityViewModel.observeGroupChatMembers(room.chatId).collectAsStateWithLifecycle(initialValue = emptyMap())
    val allUsers by viewModel.allUsers.collectAsStateWithLifecycle()
    val usersByUid by viewModel.usersByUid.collectAsStateWithLifecycle()
    val myName = viewModel.myProfile.collectAsStateWithLifecycle().value?.fullName ?: "Me"

    var inputText by remember { mutableStateOf("") }
    var searchInChat by remember { mutableStateOf("") }
    var showSearch by remember { mutableStateOf(false) }
    var showMembersSheet by remember { mutableStateOf(false) }
    var replyTarget by remember { mutableStateOf<ChatMessage?>(null) }
    var editTarget by remember { mutableStateOf<ChatMessage?>(null) }
    var viewerUrl by remember { mutableStateOf<String?>(null) }

    val mediaPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) {
            communityViewModel.sendGroupChatMessage(room.chatId, myName, text = "", mediaUri = uri, isVideo = false)
        }
    }

    val filtered = remember(messages, searchInChat) {
        if (searchInChat.isBlank()) messages
        else messages.filter { it.text.contains(searchInChat, true) || it.senderName.contains(searchInChat, true) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        UserAvatar(imageUrl = room.avatarUrl, name = room.name, size = 36.dp)
                        Column {
                            Text(room.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text("${members.size} participants", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
                actions = {
                    IconButton(onClick = { showSearch = !showSearch }) { Icon(Icons.Default.Search, contentDescription = "Search group messages") }
                    IconButton(onClick = { showMembersSheet = true }) { Icon(Icons.Default.Group, contentDescription = "Participants") }
                }
            )
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding).imePadding()) {
            if (room.pinnedMessageText.isNotBlank()) {
                Surface(color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Default.PushPin, contentDescription = null, modifier = Modifier.size(16.dp), tint = MeetBlue)
                        Text("Pinned: ${room.pinnedMessageText}", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                }
            }
            if (showSearch) {
                OutlinedTextField(
                    value = searchInChat,
                    onValueChange = { searchInChat = it },
                    placeholder = { Text("Search messages...") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
                )
            }

            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 10.dp)
            ) {
                items(
                    filtered.distinctBy { it.messageId.ifBlank { "${it.senderUid}_${it.createdAt}" } },
                    key = { it.messageId.ifBlank { "${it.senderUid}_${it.createdAt}" } }
                ) { msg ->
                    val isMine = msg.senderUid == viewModel.currentUserId
                    var showMsgMenu by remember { mutableStateOf(false) }
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = if (isMine) Alignment.End else Alignment.Start
                    ) {
                        if (!isMine) {
                            Text(msg.senderName, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Box {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = if (isMine) MeetBlue else MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.widthIn(max = 285.dp).clickable { showMsgMenu = true }
                            ) {
                                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    if (msg.replyPreview.isNotBlank()) {
                                        Surface(color = Color.Black.copy(alpha = 0.15f), shape = RoundedCornerShape(8.dp)) {
                                            Text("Replying to: ${msg.replyPreview}", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(6.dp))
                                        }
                                    }
                                    if (msg.mediaUrl.isNotBlank() && !msg.deleted) {
                                        AsyncImage(
                                            model = msg.mediaUrl,
                                            contentDescription = "Group media",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(170.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .clickable { viewerUrl = msg.mediaUrl }
                                        )
                                    }
                                    Text(
                                        text = if (msg.deleted) "[Message deleted]" else msg.text,
                                        color = if (isMine) Color.White else MaterialTheme.colorScheme.onSurface
                                    )
                                    val reacts = msg.reactions.values.joinToString(" ")
                                    if (reacts.isNotBlank()) {
                                        Text(reacts, style = MaterialTheme.typography.labelMedium)
                                    }
                                    Text(
                                        text = "${formatRelativeTime(msg.createdAt)}${if (msg.edited) " • edited" else ""}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isMine) Color.White.copy(alpha = 0.75f) else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            DropdownMenu(expanded = showMsgMenu, onDismissRequest = { showMsgMenu = false }) {
                                DropdownMenuItem(text = { Text("Reply") }, onClick = { showMsgMenu = false; replyTarget = msg })
                                DropdownMenuItem(text = { Text("React ❤️") }, onClick = { showMsgMenu = false; communityViewModel.reactToGroupMessage(room.chatId, msg.messageId, "❤️") })
                                DropdownMenuItem(text = { Text("React 👍") }, onClick = { showMsgMenu = false; communityViewModel.reactToGroupMessage(room.chatId, msg.messageId, "👍") })
                                DropdownMenuItem(text = { Text("Pin message") }, onClick = { showMsgMenu = false; communityViewModel.pinGroupMessage(room.chatId, msg) })
                                if (isMine && !msg.deleted) {
                                    DropdownMenuItem(text = { Text("Edit") }, onClick = { showMsgMenu = false; editTarget = msg; inputText = msg.text })
                                    DropdownMenuItem(text = { Text("Delete") }, onClick = { showMsgMenu = false; communityViewModel.deleteGroupMessage(room.chatId, msg.messageId) })
                                }
                            }
                        }
                    }
                }
            }

            if (replyTarget != null || editTarget != null) {
                Surface(color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = if (editTarget != null) "Editing message" else "Replying to ${replyTarget?.senderName}: ${replyTarget?.text?.take(40)}",
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { replyTarget = null; editTarget = null; inputText = "" }) {
                            Icon(Icons.Default.Close, contentDescription = "Cancel")
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                IconButton(onClick = { mediaPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                    Icon(Icons.Default.AttachFile, contentDescription = "Attach media")
                }
                OutlinedTextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    placeholder = { Text("Message group...") },
                    modifier = Modifier.weight(1f).testTag("group_chat_message_input"),
                    shape = RoundedCornerShape(24.dp),
                    maxLines = 4
                )
                IconButton(
                    onClick = {
                        if (inputText.isNotBlank()) {
                            val editing = editTarget
                            if (editing != null) {
                                communityViewModel.editGroupMessage(room.chatId, editing.messageId, inputText)
                                editTarget = null
                            } else {
                                communityViewModel.sendGroupChatMessage(
                                    chatId = room.chatId,
                                    senderName = myName,
                                    text = inputText,
                                    replyToId = replyTarget?.messageId.orEmpty(),
                                    replyPreview = replyTarget?.text?.take(50).orEmpty()
                                )
                                replyTarget = null
                            }
                            inputText = ""
                        }
                    },
                    modifier = Modifier.testTag("send_group_message_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send", tint = MeetBlue)
                }
            }
        }
    }

    if (showMembersSheet) {
        AlertDialog(
            onDismissRequest = { showMembersSheet = false },
            title = { Text("Group Chat Participants (${members.size})") },
            text = {
                LazyColumn(modifier = Modifier.heightIn(max = 300.dp)) {
                    items(allUsers.distinctBy { it.uid }.filter { it.uid.isNotBlank() }, key = { it.uid }) { u ->
                        val role = members[u.uid]
                        val liveUser = usersByUid[u.uid] ?: u
                        ListItem(
                            leadingContent = { UserAvatar(liveUser.avatarUrl, liveUser.fullName, size = 34.dp, updatedAt = liveUser.updatedAt) },
                            headlineContent = { Text(liveUser.fullName) },
                            supportingContent = { Text(role ?: "Not in chat") },
                            trailingContent = {
                                if (u.uid != viewModel.currentUserId) {
                                    TextButton(onClick = { communityViewModel.updateGroupChatMember(room.chatId, u.uid, add = role == null) }) {
                                        Text(if (role == null) "Add" else "Remove")
                                    }
                                }
                            }
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showMembersSheet = false }) { Text("Done") } }
        )
    }

    viewerUrl?.let { url ->
        ImageViewerDialog(
            imageUrls = listOf(url),
            initialIndex = 0,
            onDismiss = { viewerUrl = null }
        )
    }
}
