package com.example.ui.screens

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.data.UploadProgressState
import com.example.model.UserProfile
import com.example.ui.components.MentionHashtagSuggestionsBar
import com.example.ui.components.UserAvatar
import com.example.ui.theme.MeetBlue
import com.example.viewmodel.MeetViewModel
import java.io.File

private data class AttachedMedia(val uri: Uri, val isVideo: Boolean)

private fun createTempCameraUri(context: Context): Uri {
    val dir = File(context.cacheDir, "camera").apply { mkdirs() }
    val file = File.createTempFile("meet_cam_", ".jpg", dir)
    return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreatePostScreen(
    viewModel: MeetViewModel,
    initialMode: String = "POST",
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val profile by viewModel.myProfile.collectAsStateWithLifecycle()
    val allUsers by viewModel.allUsers.collectAsStateWithLifecycle()
    val allPosts by viewModel.posts.collectAsStateWithLifecycle()
    val friendIds by viewModel.friendIds.collectAsStateWithLifecycle()
    val uploadState by viewModel.uploadState.collectAsStateWithLifecycle()

    var text by remember { mutableStateOf("") }
    var caption by remember { mutableStateOf("") }
    var audience by remember { mutableStateOf("PUBLIC") }
    var customAudienceUids by remember { mutableStateOf<List<String>>(emptyList()) }
    var taggedUids by remember { mutableStateOf<List<String>>(emptyList()) }
    var mentionedUids by remember { mutableStateOf<List<String>>(emptyList()) }
    var bgHex by remember { mutableStateOf("") }
    var textBold by remember { mutableStateOf(false) }
    var feeling by remember { mutableStateOf(if (initialMode == "FEELING") "Happy" else "") }
    var checkIn by remember { mutableStateOf("") }
    var musicTitle by remember { mutableStateOf("") }
    var showPoll by remember { mutableStateOf(initialMode == "POLL") }
    var pollOptions by remember { mutableStateOf(listOf("", "")) }
    var allowComments by remember { mutableStateOf(true) }
    var allowSharing by remember { mutableStateOf(true) }
    var scheduleHours by remember { mutableIntStateOf(0) }
    var attachedMedia by remember { mutableStateOf<List<AttachedMedia>>(emptyList()) }
    var isSubmitting by remember { mutableStateOf(false) }
    var uploadError by remember { mutableStateOf<String?>(null) }

    var showAudienceDialog by remember { mutableStateOf(false) }
    var showFriendSelectMode by remember { mutableStateOf<String?>(null) } // CUSTOM_AUDIENCE, TAG, MENTION
    var showCheckInDialog by remember { mutableStateOf(initialMode == "CHECKIN") }
    var showFeelingDialog by remember { mutableStateOf(initialMode == "FEELING") }
    var showMusicDialog by remember { mutableStateOf(false) }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }

    val multiImagePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(8)
    ) { uris ->
        if (uris.isNotEmpty()) {
            bgHex = ""
            attachedMedia = attachedMedia + uris.map { AttachedMedia(it, false) }
        }
    }
    val videoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            bgHex = ""
            attachedMedia = attachedMedia + AttachedMedia(uri, true)
        }
    }
    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val capUri = pendingCameraUri
        if (ok && capUri != null) {
            bgHex = ""
            attachedMedia = attachedMedia + AttachedMedia(capUri, false)
        }
    }
    val cameraPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            runCatching {
                val uri = createTempCameraUri(context)
                pendingCameraUri = uri
                cameraLauncher.launch(uri)
            }.onFailure {
                Toast.makeText(context, "Camera unavailable on this device", Toast.LENGTH_SHORT).show()
            }
        }
    }

    LaunchedEffect(initialMode) {
        if (initialMode == "PHOTO") {
            multiImagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        } else if (initialMode == "VIDEO") {
            videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
        }
    }

    fun triggerSubmit() {
        isSubmitting = true
        uploadError = null
        val scheduledAt = if (scheduleHours > 0) System.currentTimeMillis() + scheduleHours * 3600_000L else 0L
        viewModel.enqueueBackgroundPost(
            context = context,
            text = text,
            type = "TEXT",
            audience = audience,
            mediaItems = attachedMedia.map { it.uri to it.isVideo },
            caption = caption,
            textBold = textBold,
            feeling = feeling,
            checkIn = checkIn,
            musicTitle = musicTitle,
            bgHex = bgHex,
            pollOptions = if (showPoll) pollOptions else emptyList(),
            taggedUids = taggedUids,
            mentionedUids = mentionedUids,
            customAudienceUids = customAudienceUids,
            allowComments = allowComments,
            allowSharing = allowSharing,
            scheduledAt = scheduledAt
        )
        isSubmitting = false
        onBack()
    }

    val friendUsers = remember(allUsers, friendIds) { allUsers.filter { it.uid in friendIds } }
    val trendingTags = remember(allPosts) {
        allPosts.flatMap { it.hashtags }
            .groupingBy { it.lowercase() }
            .eachCount()
            .entries
            .sortedByDescending { it.value }
            .take(8)
            .map { "#${it.key}" }
    }
    val bgPalette = listOf("", "#0866FF", "#7C3AED", "#0F766E", "#DC2626", "#EA580C", "#1E293B")
    val quickEmojis = listOf("😊", "❤️", "🔥", "🎉", "👏", "😍", "🙏", "✨", "🎵", "📸")
    val quickHashtags = listOf("#MeetSocial", "#DailyUpdate", "#Photography", "#Music", "#Tech")

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    TextButton(onClick = onBack, modifier = Modifier.testTag("create_post_cancel_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Cancel")
                        Spacer(Modifier.width(4.dp))
                        Text("Cancel")
                    }
                },
                title = { Text("Create Post", fontWeight = FontWeight.Bold) },
                actions = {
                    Button(
                        onClick = { triggerSubmit() },
                        enabled = !isSubmitting && (text.isNotBlank() || attachedMedia.isNotEmpty() || showPoll),
                        modifier = Modifier.padding(end = 10.dp).testTag("create_post_publish_button")
                    ) {
                        Text(if (scheduleHours > 0) "Schedule" else "Post")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (uploadState is UploadProgressState.Uploading) {
                val pct = (uploadState as UploadProgressState.Uploading).percent
                LinearProgressIndicator(progress = { pct / 100f }, modifier = Modifier.fillMaxWidth())
                Text("Uploading media to Supabase: $pct%", style = MaterialTheme.typography.labelSmall, color = MeetBlue)
            }
            if (uploadError != null) {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(uploadError.orEmpty(), modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = { triggerSubmit() }) { Text("Retry") }
                    }
                }
            }

            // Author & Audience Row
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                UserAvatar(
                    imageUrl = profile?.avatarUrl.orEmpty(),
                    name = profile?.fullName ?: "Me",
                    size = 46.dp,
                    updatedAt = profile?.updatedAt ?: 0L
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(profile?.fullName ?: "Meet User", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        AssistChip(
                            onClick = { showAudienceDialog = true },
                            label = { Text(audience.replace('_', ' ')) },
                            leadingIcon = { Icon(Icons.Default.Public, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            modifier = Modifier.testTag("audience_selector_chip")
                        )
                        if (scheduleHours > 0) {
                            AssistChip(onClick = { scheduleHours = 0 }, label = { Text("+${scheduleHours}h Scheduled") })
                        }
                    }
                }
            }

            if (feeling.isNotBlank() || checkIn.isNotBlank() || taggedUids.isNotEmpty() || musicTitle.isNotBlank()) {
                Text(
                    text = buildString {
                        if (feeling.isNotBlank()) append("Feeling $feeling  ")
                        if (checkIn.isNotBlank()) append("• At $checkIn  ")
                        if (taggedUids.isNotEmpty()) append("• With ${taggedUids.size} friend(s)  ")
                        if (musicTitle.isNotBlank()) append("• 🎵 $musicTitle")
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MeetBlue
                )
            }

            // Editor Box (Color Background Preview if chosen and no media)
            val parsedBg = runCatching {
                if (bgHex.isNotBlank() && attachedMedia.isEmpty()) Color(android.graphics.Color.parseColor(bgHex)) else null
            }.getOrNull()

            if (parsedBg != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(170.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(parsedBg)
                        .padding(16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    TextField(
                        value = text,
                        onValueChange = { text = it },
                        placeholder = { Text("Write a color-card status...", color = Color.White.copy(alpha = 0.75f)) },
                        textStyle = MaterialTheme.typography.titleLarge.copy(
                            color = Color.White,
                            fontWeight = if (textBold) FontWeight.ExtraBold else FontWeight.SemiBold
                        ),
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent
                        ),
                        modifier = Modifier.fillMaxWidth().testTag("post_editor_input")
                    )
                }
            } else {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("What's on your mind? Add #hashtags or @mentions...") },
                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                        fontWeight = if (textBold) FontWeight.Bold else FontWeight.Normal
                    ),
                    minLines = 4,
                    modifier = Modifier.fillMaxWidth().testTag("post_editor_input")
                )
            }

            MentionHashtagSuggestionsBar(
                text = text,
                allUsers = allUsers.filter { it.uid != viewModel.currentUserId },
                trendingTags = trendingTags,
                onApplySuggestion = { updated -> text = updated }
            )

            // Formatting, Background Swatches, Emoji & Hashtag Helpers
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = textBold,
                    onClick = { textBold = !textBold },
                    label = { Text("Bold", fontWeight = FontWeight.Bold) }
                )
                bgPalette.forEach { hex ->
                    val swatch = if (hex.isBlank()) MaterialTheme.colorScheme.surfaceVariant
                    else Color(android.graphics.Color.parseColor(hex))
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(swatch)
                            .border(if (bgHex == hex) 2.5.dp else 1.dp, if (bgHex == hex) MeetBlue else Color.Gray, CircleShape)
                            .clickable { if (attachedMedia.isEmpty()) bgHex = hex }
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                quickEmojis.forEach { emoji ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.clickable { text += emoji }
                    ) {
                        Text(emoji, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
                    }
                }
                quickHashtags.forEach { tag ->
                    AssistChip(onClick = { text = "$text $tag".trim() }, label = { Text(tag) })
                }
            }

            // Media Attachment Bar
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(onClick = {
                    multiImagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }, modifier = Modifier.testTag("pick_photos_button")) {
                    Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Photos")
                }
                FilledTonalButton(onClick = {
                    videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                }, modifier = Modifier.testTag("pick_video_button")) {
                    Icon(Icons.Default.VideoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Video")
                }
                FilledTonalButton(onClick = {
                    val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                    if (granted) {
                        runCatching {
                            val uri = createTempCameraUri(context)
                            pendingCameraUri = uri
                            cameraLauncher.launch(uri)
                        }.onFailure {
                            Toast.makeText(context, "Camera unavailable on this device", Toast.LENGTH_SHORT).show()
                        }
                    } else {
                        cameraPermLauncher.launch(Manifest.permission.CAMERA)
                    }
                }, modifier = Modifier.testTag("capture_camera_button")) {
                    Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Camera")
                }
            }

            // Attached Media Thumbnails with Reorder & Remove
            if (attachedMedia.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    itemsIndexed(attachedMedia) { index, item ->
                        Box(modifier = Modifier.size(120.dp).clip(RoundedCornerShape(12.dp))) {
                            AsyncImage(
                                model = item.uri,
                                contentDescription = "Attached media ${index + 1}",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            if (item.isVideo) {
                                Surface(
                                    color = Color.Black.copy(alpha = 0.65f),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.align(Alignment.Center)
                                ) {
                                    Icon(Icons.Default.PlayArrow, contentDescription = "Video", tint = Color.White, modifier = Modifier.padding(4.dp))
                                }
                            }
                            IconButton(
                                onClick = { attachedMedia = attachedMedia.toMutableList().apply { removeAt(index) } },
                                modifier = Modifier.align(Alignment.TopEnd).size(28.dp).background(Color.Black.copy(alpha = 0.6f), CircleShape)
                            ) {
                                Icon(Icons.Default.Close, contentDescription = "Remove media", tint = Color.White, modifier = Modifier.size(16.dp))
                            }
                            Row(modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.Black.copy(alpha = 0.5f)), horizontalArrangement = Arrangement.SpaceBetween) {
                                IconButton(
                                    enabled = index > 0,
                                    onClick = {
                                        val mutable = attachedMedia.toMutableList()
                                        val moved = mutable.removeAt(index)
                                        mutable.add(index - 1, moved)
                                        attachedMedia = mutable
                                    },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Move left", tint = Color.White)
                                }
                                IconButton(
                                    enabled = index < attachedMedia.lastIndex,
                                    onClick = {
                                        val mutable = attachedMedia.toMutableList()
                                        val moved = mutable.removeAt(index)
                                        mutable.add(index + 1, moved)
                                        attachedMedia = mutable
                                    },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Move right", tint = Color.White)
                                }
                            }
                        }
                    }
                }
                OutlinedTextField(
                    value = caption,
                    onValueChange = { caption = it },
                    label = { Text("Media caption (optional)") },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // Extras Grid (Feeling, Check-in, Tag Friends, Mention, Music, Poll)
            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = feeling.isNotBlank(), onClick = { showFeelingDialog = true }, label = { Text("Feeling") }, leadingIcon = { Icon(Icons.Default.Mood, null) })
                FilterChip(selected = checkIn.isNotBlank(), onClick = { showCheckInDialog = true }, label = { Text("Check In") }, leadingIcon = { Icon(Icons.Default.LocationOn, null) })
                FilterChip(selected = taggedUids.isNotEmpty(), onClick = { showFriendSelectMode = "TAG" }, label = { Text("Tag (${taggedUids.size})") }, leadingIcon = { Icon(Icons.Default.PersonAdd, null) })
                FilterChip(selected = mentionedUids.isNotEmpty(), onClick = { showFriendSelectMode = "MENTION" }, label = { Text("@Mention") }, leadingIcon = { Icon(Icons.Default.AlternateEmail, null) })
                FilterChip(selected = musicTitle.isNotBlank(), onClick = { showMusicDialog = true }, label = { Text("Music") }, leadingIcon = { Icon(Icons.Default.MusicNote, null) })
                FilterChip(selected = showPoll, onClick = { showPoll = !showPoll }, label = { Text("Poll") }, leadingIcon = { Icon(Icons.Default.Poll, null) })
            }

            if (showPoll) {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Poll Options", fontWeight = FontWeight.Bold)
                        pollOptions.forEachIndexed { idx, opt ->
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedTextField(
                                    value = opt,
                                    onValueChange = { next ->
                                        pollOptions = pollOptions.toMutableList().apply { set(idx, next) }
                                    },
                                    label = { Text("Option ${idx + 1}") },
                                    modifier = Modifier.weight(1f)
                                )
                                if (pollOptions.size > 2) {
                                    IconButton(onClick = { pollOptions = pollOptions.toMutableList().apply { removeAt(idx) } }) {
                                        Icon(Icons.Default.Delete, contentDescription = "Remove option")
                                    }
                                }
                            }
                        }
                        if (pollOptions.size < 5) {
                            TextButton(onClick = { pollOptions = pollOptions + "" }) { Text("+ Add Poll Option") }
                        }
                    }
                }
            }

            // Post Controls: Schedule, Comments, Sharing
            Card {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Post Settings & Scheduling", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0 to "Now", 1 to "+1h", 6 to "+6h", 24 to "+24h").forEach { (hrs, lbl) ->
                            FilterChip(selected = scheduleHours == hrs, onClick = { scheduleHours = hrs }, label = { Text(lbl) })
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Allow comments")
                        Switch(checked = allowComments, onCheckedChange = { allowComments = it })
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Allow sharing")
                        Switch(checked = allowSharing, onCheckedChange = { allowSharing = it })
                    }
                }
            }
        }
    }

    if (showAudienceDialog) {
        AlertDialog(
            onDismissRequest = { showAudienceDialog = false },
            title = { Text("Choose Post Audience") },
            text = {
                Column {
                    listOf(
                        "PUBLIC" to "Public (Anyone on Meet)",
                        "FRIENDS" to "Friends only",
                        "FRIENDS_EXCEPT" to "Friends except...",
                        "SPECIFIC_FRIENDS" to "Specific friends",
                        "PRIVATE" to "Only me (Private)",
                        "CUSTOM" to "Custom list"
                    ).forEach { (code, desc) ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable {
                                audience = code
                                showAudienceDialog = false
                                if (code in listOf("FRIENDS_EXCEPT", "SPECIFIC_FRIENDS", "CUSTOM")) {
                                    showFriendSelectMode = "CUSTOM_AUDIENCE"
                                }
                            }.padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = audience == code, onClick = null)
                            Spacer(Modifier.width(8.dp))
                            Text(desc)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showAudienceDialog = false }) { Text("Done") } }
        )
    }

    if (showFeelingDialog) {
        var custom by remember { mutableStateOf(feeling) }
        AlertDialog(
            onDismissRequest = { showFeelingDialog = false },
            title = { Text("How are you feeling?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        listOf("Happy 😊", "Excited 🎉", "Grateful 🙏", "Loved ❤️", "Motivated 🔥", "Relaxed 😌").forEach { item ->
                            FilterChip(selected = custom == item, onClick = { custom = item }, label = { Text(item) })
                        }
                    }
                    OutlinedTextField(value = custom, onValueChange = { custom = it }, label = { Text("Or type activity") })
                }
            },
            confirmButton = { Button(onClick = { feeling = custom; showFeelingDialog = false }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { showFeelingDialog = false }) { Text("Cancel") } }
        )
    }

    if (showCheckInDialog) {
        var loc by remember { mutableStateOf(checkIn) }
        AlertDialog(
            onDismissRequest = { showCheckInDialog = false },
            title = { Text("Check In Location") },
            text = { OutlinedTextField(value = loc, onValueChange = { loc = it }, label = { Text("City, venue, or place") }) },
            confirmButton = { Button(onClick = { checkIn = loc; showCheckInDialog = false }) { Text("Attach") } },
            dismissButton = { TextButton(onClick = { showCheckInDialog = false }) { Text("Cancel") } }
        )
    }

    if (showMusicDialog) {
        var song by remember { mutableStateOf(musicTitle) }
        AlertDialog(
            onDismissRequest = { showMusicDialog = false },
            title = { Text("Attach Music Track") },
            text = { OutlinedTextField(value = song, onValueChange = { song = it }, label = { Text("Song title - Artist") }) },
            confirmButton = { Button(onClick = { musicTitle = song; showMusicDialog = false }) { Text("Attach") } },
            dismissButton = { TextButton(onClick = { showMusicDialog = false }) { Text("Cancel") } }
        )
    }

    showFriendSelectMode?.let { mode ->
        val pool = if (friendUsers.isNotEmpty()) friendUsers else allUsers.filter { it.uid != viewModel.currentUserId }
        val activeSet = when (mode) {
            "TAG" -> taggedUids
            "MENTION" -> mentionedUids
            else -> customAudienceUids
        }.toMutableSet()
        AlertDialog(
            onDismissRequest = { showFriendSelectMode = null },
            title = {
                Text(when (mode) {
                    "TAG" -> "Tag Friends"
                    "MENTION" -> "Mention Friends"
                    else -> "Select Audience Friends"
                })
            },
            text = {
                Column(modifier = Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState())) {
                    if (pool.isEmpty()) Text("No friends available yet.")
                    pool.forEach { u: UserProfile ->
                        var checked by remember(u.uid) { mutableStateOf(u.uid in activeSet) }
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable {
                                checked = !checked
                                if (checked) activeSet.add(u.uid) else activeSet.remove(u.uid)
                            }.padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(checked = checked, onCheckedChange = null)
                            Spacer(Modifier.width(8.dp))
                            Text(u.fullName.ifBlank { u.username })
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    when (mode) {
                        "TAG" -> taggedUids = activeSet.toList()
                        "MENTION" -> {
                            mentionedUids = activeSet.toList()
                            val handles = pool.filter { it.uid in activeSet }.joinToString(" ") { "@${it.username.ifBlank { it.fullName }}" }
                            if (handles.isNotBlank()) text = "$text $handles".trim()
                        }
                        else -> customAudienceUids = activeSet.toList()
                    }
                    showFriendSelectMode = null
                }) { Text("Apply") }
            }
        )
    }
}
