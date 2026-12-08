package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.model.*
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.UserAvatar
import com.example.ui.theme.MeetBlue
import com.example.viewmodel.CommunityViewModel
import com.example.viewmodel.MeetViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EventsScreen(
    viewModel: MeetViewModel,
    communityViewModel: CommunityViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val events by communityViewModel.events.collectAsStateWithLifecycle()
    val allUsers by viewModel.allUsers.collectAsStateWithLifecycle()
    val posts by viewModel.posts.collectAsStateWithLifecycle()

    var activeTab by remember { mutableStateOf("UPCOMING") }
    var query by remember { mutableStateOf("") }
    var showCreate by remember { mutableStateOf(false) }
    var activeEvent by remember { mutableStateOf<EventItem?>(null) }
    var inviteEventId by remember { mutableStateOf<String?>(null) }

    val now = remember(events) { System.currentTimeMillis() }
    val filtered = remember(events, activeTab, query) {
        events.filter { ev ->
            val qMatch = query.isBlank() || ev.title.contains(query, true) || ev.location.contains(query, true)
            val tabMatch = when (activeTab) {
                "PAST" -> ev.startAtMillis in 1L until now
                "NEARBY" -> ev.location.isNotBlank()
                "HOSTING" -> ev.organizerUid == viewModel.currentUserId
                else -> ev.startAtMillis == 0L || ev.startAtMillis >= now - 86_400_000L
            }
            qMatch && tabMatch
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Events", fontWeight = FontWeight.Bold) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } }
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { showCreate = true }, modifier = Modifier.testTag("create_event_fab")) {
                Icon(Icons.Default.Event, contentDescription = "Create Event")
            }
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search events or locations...") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)
            )
            LazyRow(contentPadding = PaddingValues(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(listOf("UPCOMING", "PAST", "NEARBY", "HOSTING")) { tab ->
                    FilterChip(selected = activeTab == tab, onClick = { activeTab = tab }, label = { Text(tab) })
                }
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (filtered.isEmpty()) {
                    item {
                        EmptyStateCard(
                            icon = Icons.Default.EventAvailable,
                            title = "No Events Here",
                            subtitle = "Host a meetup, livestream watch party, or local community event.",
                            actionLabel = "Create Event",
                            onAction = { showCreate = true }
                        )
                    }
                } else {
                    items(filtered.distinctBy { it.eventId }.filter { it.eventId.isNotBlank() }, key = { it.eventId }) { ev ->
                        val rsvps by communityViewModel.observeEventRsvps(ev.eventId).collectAsStateWithLifecycle(initialValue = emptyMap())
                        val myRsvp = rsvps[viewModel.currentUserId]
                        Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().clickable { activeEvent = ev }) {
                            Column {
                                if (ev.coverUrl.isNotBlank()) {
                                    AsyncImage(
                                        model = ev.coverUrl,
                                        contentDescription = ev.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxWidth().height(140.dp)
                                    )
                                }
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Text(ev.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                        AssistChip(onClick = {}, label = { Text(ev.visibility) })
                                    }
                                    Text("${ev.eventDate} • ${ev.startTime} - ${ev.endTime}", style = MaterialTheme.typography.labelMedium, color = MeetBlue)
                                    if (ev.location.isNotBlank()) Text("📍 ${ev.location}", style = MaterialTheme.typography.bodySmall)
                                    if (ev.onlineUrl.isNotBlank()) Text("🔗 Online: ${ev.onlineUrl}", style = MaterialTheme.typography.bodySmall)
                                    Text("Going: ${rsvps.values.count { it == "GOING" }} • Interested: ${rsvps.values.count { it == "INTERESTED" }}", style = MaterialTheme.typography.labelSmall)
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        listOf("GOING", "INTERESTED", "NOT_GOING").forEach { st ->
                                            FilterChip(
                                                selected = myRsvp == st,
                                                onClick = { communityViewModel.setEventRsvp(ev.eventId, st) },
                                                label = { Text(st.replace('_', ' ')) }
                                            )
                                        }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(onClick = { inviteEventId = ev.eventId }) { Text("Invite") }
                                        OutlinedButton(onClick = {
                                            val intent = Intent(Intent.ACTION_SEND).apply {
                                                type = "text/plain"
                                                putExtra(Intent.EXTRA_TEXT, "Join ${ev.title} on ${ev.eventDate} at ${ev.location.ifBlank { ev.onlineUrl }}")
                                            }
                                            runCatching {
                                                context.startActivity(Intent.createChooser(intent, "Share Event"))
                                            }.onFailure {
                                                Toast.makeText(context, "No app available to share event", Toast.LENGTH_SHORT).show()
                                            }
                                        }) { Text("Share") }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreate) {
        var title by remember { mutableStateOf("") }
        var desc by remember { mutableStateOf("") }
        var date by remember { mutableStateOf("2026-12-20") }
        var start by remember { mutableStateOf("18:00") }
        var end by remember { mutableStateOf("20:00") }
        var location by remember { mutableStateOf("") }
        var onlineUrl by remember { mutableStateOf("") }
        var visibility by remember { mutableStateOf("PUBLIC") }
        var coverUri by remember { mutableStateOf<Uri?>(null) }
        val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { if (it != null) coverUri = it }

        AlertDialog(
            onDismissRequest = { showCreate = false },
            title = { Text("Create Event") },
            text = {
                LazyColumn(modifier = Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Event Title") }) }
                    item { OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("Description") }) }
                    item { OutlinedTextField(value = date, onValueChange = { date = it }, label = { Text("Date (YYYY-MM-DD)") }) }
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(value = start, onValueChange = { start = it }, label = { Text("Start") }, modifier = Modifier.weight(1f))
                            OutlinedTextField(value = end, onValueChange = { end = it }, label = { Text("End") }, modifier = Modifier.weight(1f))
                        }
                    }
                    item { OutlinedTextField(value = location, onValueChange = { location = it }, label = { Text("Location") }) }
                    item { OutlinedTextField(value = onlineUrl, onValueChange = { onlineUrl = it }, label = { Text("Online Link (optional)") }) }
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(selected = visibility == "PUBLIC", onClick = { visibility = "PUBLIC" }, label = { Text("Public") })
                            FilterChip(selected = visibility == "PRIVATE", onClick = { visibility = "PRIVATE" }, label = { Text("Private") })
                            OutlinedButton(onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                                Text(if (coverUri == null) "Cover" else "Cover ✓")
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(enabled = title.isNotBlank(), onClick = {
                    communityViewModel.createEvent(
                        EventItem(
                            organizerName = viewModel.myProfile.value?.fullName ?: "Organizer",
                            title = title.trim(),
                            description = desc.trim(),
                            eventDate = date.trim(),
                            startTime = start.trim(),
                            endTime = end.trim(),
                            startAtMillis = System.currentTimeMillis() + 86_400_000L,
                            location = location.trim(),
                            onlineUrl = onlineUrl.trim(),
                            visibility = visibility
                        ),
                        coverUri
                    )
                    showCreate = false
                }) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { showCreate = false }) { Text("Cancel") } }
        )
    }

    inviteEventId?.let { evId ->
        AlertDialog(
            onDismissRequest = { inviteEventId = null },
            title = { Text("Invite Friends to Event") },
            text = {
                LazyColumn(modifier = Modifier.heightIn(max = 260.dp)) {
                    items(allUsers.filter { it.uid != viewModel.currentUserId && it.uid.isNotBlank() }.distinctBy { it.uid }, key = { it.uid }) { u ->
                        ListItem(
                            leadingContent = { UserAvatar(u.avatarUrl, u.fullName, size = 34.dp) },
                            headlineContent = { Text(u.fullName) },
                            trailingContent = {
                                TextButton(onClick = { communityViewModel.inviteToEvent(evId, u.uid) }) { Text("Invite") }
                            }
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { inviteEventId = null }) { Text("Done") } }
        )
    }

    activeEvent?.let { ev ->
        val evPosts = posts.filter { it.eventId == ev.eventId }
        var discussionMsg by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { activeEvent = null },
            title = { Text(ev.title) },
            text = {
                LazyColumn(modifier = Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { Text(ev.description.ifBlank { "Organizer: ${ev.organizerName}" }, style = MaterialTheme.typography.bodySmall) }
                    item {
                        OutlinedTextField(value = discussionMsg, onValueChange = { discussionMsg = it }, label = { Text("Event discussion post") })
                        Button(enabled = discussionMsg.isNotBlank(), onClick = {
                            viewModel.publishRichPost(text = discussionMsg, type = "TEXT", audience = "PUBLIC", mediaItems = emptyList(), eventId = ev.eventId)
                            discussionMsg = ""
                        }) { Text("Post Update") }
                    }
                    items(evPosts.distinctBy { it.postId }.filter { it.postId.isNotBlank() }, key = { it.postId }) { p ->
                        Card { Text("${p.authorName}: ${p.text}", modifier = Modifier.padding(10.dp), style = MaterialTheme.typography.bodySmall) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { activeEvent = null }) { Text("Close") } }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiscoveryHubScreen(
    viewModel: MeetViewModel,
    communityViewModel: CommunityViewModel,
    onBack: () -> Unit,
    onOpenProfile: (String) -> Unit
) {
    val marketplace by communityViewModel.marketplaceListings.collectAsStateWithLifecycle()
    val jobs by communityViewModel.jobs.collectAsStateWithLifecycle()
    val fundraisers by communityViewModel.fundraisers.collectAsStateWithLifecycle()
    val activityLogs by communityViewModel.activityLogs.collectAsStateWithLifecycle()
    val feedPrefs by communityViewModel.feedPreferences.collectAsStateWithLifecycle()
    val allUsers by viewModel.allUsers.collectAsStateWithLifecycle()
    val posts by viewModel.posts.collectAsStateWithLifecycle()

    var section by remember { mutableStateOf("MARKETPLACE") }
    var showCreateMarketplace by remember { mutableStateOf(false) }
    var showCreateJob by remember { mutableStateOf(false) }
    var showCreateFundraiser by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Marketplace, Jobs & Tools", fontWeight = FontWeight.Bold) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } }
            )
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            LazyRow(contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(listOf("MARKETPLACE", "JOBS", "FUNDRAISERS", "MEMORIES & BIRTHDAYS", "ACTIVITY & PRIVACY")) { tab ->
                    FilterChip(selected = section == tab, onClick = { section = tab }, label = { Text(tab) })
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                when (section) {
                    "MARKETPLACE" -> {
                        item { Button(onClick = { showCreateMarketplace = true }) { Text("+ Sell Item on Marketplace") } }
                        items(marketplace.distinctBy { it.listingId }.filter { it.listingId.isNotBlank() }, key = { it.listingId }) { item ->
                            Card(shape = RoundedCornerShape(14.dp)) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (item.imageUrl.isNotBlank()) {
                                        AsyncImage(
                                            model = item.imageUrl,
                                            contentDescription = item.title,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(10.dp))
                                        )
                                    }
                                    Text("${item.title} — INR ${item.priceInr}", fontWeight = FontWeight.Bold)
                                    Text("${item.category} • ${item.location} • Seller: ${item.sellerName}", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                    "JOBS" -> {
                        item { Button(onClick = { showCreateJob = true }) { Text("+ Post a Job Opening") } }
                        items(jobs.distinctBy { it.jobId }.filter { it.jobId.isNotBlank() }, key = { it.jobId }) { job ->
                            Card(shape = RoundedCornerShape(14.dp)) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(job.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    Text("${job.companyName} • ${job.jobType} • ${job.location}", style = MaterialTheme.typography.labelMedium, color = MeetBlue)
                                    if (job.salaryRange.isNotBlank()) Text("Compensation: ${job.salaryRange}", style = MaterialTheme.typography.bodySmall)
                                    if (job.description.isNotBlank()) Text(job.description, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                    "FUNDRAISERS" -> {
                        item { Button(onClick = { showCreateFundraiser = true }) { Text("+ Launch Fundraiser") } }
                        items(fundraisers.distinctBy { it.fundraiserId }.filter { it.fundraiserId.isNotBlank() }, key = { it.fundraiserId }) { f ->
                            val pct = (f.raisedAmountInr / f.goalAmountInr.coerceAtLeast(1.0)).toFloat().coerceIn(0f, 1f)
                            Card(shape = RoundedCornerShape(14.dp)) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(f.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    LinearProgressIndicator(progress = { pct }, modifier = Modifier.fillMaxWidth())
                                    Text("Raised INR ${f.raisedAmountInr} of INR ${f.goalAmountInr} (${f.donorsCount} donors)", style = MaterialTheme.typography.labelSmall)
                                    Button(onClick = {
                                        communityViewModel.donateToFundraiser(f.fundraiserId, 250.0, viewModel.myProfile.value?.fullName ?: "Supporter")
                                    }) { Text("Donate INR 250") }
                                }
                            }
                        }
                    }
                    "MEMORIES & BIRTHDAYS" -> {
                        item { Text("Birthdays & Milestones", fontWeight = FontWeight.Bold) }
                        items(allUsers.filter { it.birthday.isNotBlank() && it.uid.isNotBlank() }.distinctBy { it.uid }.take(10), key = { "b_${it.uid}" }) { u ->
                            ListItem(
                                leadingContent = { UserAvatar(u.avatarUrl, u.fullName, size = 36.dp) },
                                headlineContent = { Text(u.fullName) },
                                supportingContent = { Text("🎂 Birthday: ${u.birthday}") },
                                modifier = Modifier.clickable { onOpenProfile(u.uid) }
                            )
                        }
                        item { Text("On Your Timeline Memories", fontWeight = FontWeight.Bold) }
                        items(posts.filter { it.authorId == viewModel.currentUserId && it.postId.isNotBlank() }.distinctBy { it.postId }.take(5), key = { "mem_${it.postId}" }) { p ->
                            Card { Text(p.text.ifBlank { "Shared media memory" }, modifier = Modifier.padding(12.dp)) }
                        }
                    }
                    else -> {
                        item { Text("Blocked Users (${feedPrefs.blockedUids.size})", fontWeight = FontWeight.Bold) }
                        items(feedPrefs.blockedUids.keys.filter { it.isNotBlank() }.distinct(), key = { "blk_$it" }) { uid ->
                            val uName = allUsers.firstOrNull { it.uid == uid }?.fullName ?: uid
                            ListItem(
                                headlineContent = { Text(uName) },
                                trailingContent = { TextButton(onClick = { communityViewModel.blockUser(uid, false) }) { Text("Unblock") } }
                            )
                        }
                        item { Text("Recent Activity Log (${activityLogs.size})", fontWeight = FontWeight.Bold) }
                        items(activityLogs.distinctBy { it.logId }.filter { it.logId.isNotBlank() }, key = { it.logId }) { log ->
                            ListItem(
                                headlineContent = { Text(log.action) },
                                supportingContent = { Text(log.detail) }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showCreateMarketplace) {
        var title by remember { mutableStateOf("") }
        var price by remember { mutableStateOf("") }
        var loc by remember { mutableStateOf("") }
        var imgUri by remember { mutableStateOf<Uri?>(null) }
        val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { if (it != null) imgUri = it }
        AlertDialog(
            onDismissRequest = { showCreateMarketplace = false },
            title = { Text("New Marketplace Listing") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Item Title") })
                    OutlinedTextField(value = price, onValueChange = { price = it }, label = { Text("Price (INR)") })
                    OutlinedTextField(value = loc, onValueChange = { loc = it }, label = { Text("Location") })
                    OutlinedButton(onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                        Text(if (imgUri == null) "Attach Photo" else "Attached ✓")
                    }
                }
            },
            confirmButton = {
                Button(enabled = title.isNotBlank(), onClick = {
                    communityViewModel.createMarketplaceListing(
                        MarketplaceListing(
                            sellerName = viewModel.myProfile.value?.fullName ?: "Seller",
                            title = title.trim(),
                            priceInr = price.toDoubleOrNull() ?: 0.0,
                            location = loc.trim()
                        ),
                        imgUri
                    )
                    showCreateMarketplace = false
                }) { Text("Publish") }
            },
            dismissButton = { TextButton(onClick = { showCreateMarketplace = false }) { Text("Cancel") } }
        )
    }

    if (showCreateJob) {
        var title by remember { mutableStateOf("") }
        var company by remember { mutableStateOf("") }
        var loc by remember { mutableStateOf("") }
        var salary by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreateJob = false },
            title = { Text("Post Job Opening") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Role Title") })
                    OutlinedTextField(value = company, onValueChange = { company = it }, label = { Text("Company") })
                    OutlinedTextField(value = loc, onValueChange = { loc = it }, label = { Text("Location / Remote") })
                    OutlinedTextField(value = salary, onValueChange = { salary = it }, label = { Text("Salary Range") })
                }
            },
            confirmButton = {
                Button(enabled = title.isNotBlank(), onClick = {
                    communityViewModel.createJobPosting(JobPosting(title = title.trim(), companyName = company.trim(), location = loc.trim(), salaryRange = salary.trim()))
                    showCreateJob = false
                }) { Text("Post") }
            },
            dismissButton = { TextButton(onClick = { showCreateJob = false }) { Text("Cancel") } }
        )
    }

    if (showCreateFundraiser) {
        var title by remember { mutableStateOf("") }
        var goal by remember { mutableStateOf("10000") }
        AlertDialog(
            onDismissRequest = { showCreateFundraiser = false },
            title = { Text("Create Fundraiser") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Campaign Title") })
                    OutlinedTextField(value = goal, onValueChange = { goal = it }, label = { Text("Goal (INR)") })
                }
            },
            confirmButton = {
                Button(enabled = title.isNotBlank(), onClick = {
                    communityViewModel.createFundraiser(
                        FundraiserCampaign(
                            organizerName = viewModel.myProfile.value?.fullName ?: "Organizer",
                            title = title.trim(),
                            goalAmountInr = goal.toDoubleOrNull() ?: 10000.0
                        )
                    )
                    showCreateFundraiser = false
                }) { Text("Launch") }
            },
            dismissButton = { TextButton(onClick = { showCreateFundraiser = false }) { Text("Cancel") } }
        )
    }
}
