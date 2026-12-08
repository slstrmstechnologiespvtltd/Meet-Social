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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.model.*
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.UserAvatar
import com.example.ui.components.VerifiedUserName
import com.example.ui.theme.MeetBlue
import com.example.viewmodel.CommunityViewModel
import com.example.viewmodel.MeetViewModel

private val PAGE_CATEGORIES = listOf(
    "Creator", "Business", "Brand", "News & Media",
    "Community", "Entertainment", "Education", "Store", "Public Figure"
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PagesScreen(
    viewModel: MeetViewModel,
    communityViewModel: CommunityViewModel,
    onBack: () -> Unit,
    onOpenChat: (String) -> Unit
) {
    val pages by viewModel.pages.collectAsStateWithLifecycle()
    val allUsers by viewModel.allUsers.collectAsStateWithLifecycle()
    val me by viewModel.myProfile.collectAsStateWithLifecycle()
    var showCreate by remember { mutableStateOf(false) }
    var selectedPage by remember { mutableStateOf<PageItem?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Pages & Creators", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { showCreate = true }, modifier = Modifier.testTag("create_page_fab")) {
                Icon(Icons.Default.AddBusiness, contentDescription = "Create Page")
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (pages.isEmpty()) {
                item {
                    EmptyStateCard(
                        icon = Icons.Default.Flag,
                        title = "Create a Meet Page",
                        subtitle = "Launch a brand, creator, store, or public figure page with roles, reviews, and insights.",
                        actionLabel = "Create Page",
                        onAction = { showCreate = true }
                    )
                }
            } else {
                items(pages.distinctBy { it.pageId }.filter { it.pageId.isNotBlank() }, key = { it.pageId }) { page ->
                    val followers by communityViewModel.observePageFollowers(page.pageId)
                        .collectAsStateWithLifecycle(initialValue = emptySet())
                    val isFollowing = viewModel.currentUserId in followers
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth().clickable { selectedPage = page }
                    ) {
                        Column {
                            if (page.coverUrl.isNotBlank()) {
                                AsyncImage(
                                    model = page.coverUrl,
                                    contentDescription = "${page.name} cover",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxWidth().height(110.dp)
                                )
                            }
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    UserAvatar(imageUrl = page.logoUrl, name = page.name, size = 44.dp)
                                    Column(modifier = Modifier.weight(1f)) {
                                        VerifiedUserName(name = page.name, verified = page.verified)
                                        Text(
                                            "@${page.username.ifBlank { page.name.lowercase().replace(" ", "") }} • ${page.category}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    AssistChip(onClick = {}, label = { Text("${followers.size} followers") })
                                }
                                if (page.bio.isNotBlank()) Text(page.bio, style = MaterialTheme.typography.bodySmall)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(onClick = { communityViewModel.toggleFollowPage(page.pageId, !isFollowing) }) {
                                        Text(if (isFollowing) "Following ✓" else "Follow")
                                    }
                                    OutlinedButton(onClick = { communityViewModel.likePage(page.pageId) }) {
                                        Text("Like (${page.likesCount})")
                                    }
                                    OutlinedButton(onClick = { selectedPage = page }) {
                                        Text("Details")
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
        CreatePageDialog(
            onDismiss = { showCreate = false },
            onSubmit = { item, logoUri, coverUri ->
                communityViewModel.createFullPage(item, logoUri, coverUri)
                showCreate = false
            }
        )
    }

    selectedPage?.let { page ->
        val freshPage = pages.firstOrNull { it.pageId == page.pageId } ?: page
        PageDetailDialog(
            page = freshPage,
            currentUid = viewModel.currentUserId,
            myName = me?.fullName ?: "Meet User",
            allUsers = allUsers,
            communityViewModel = communityViewModel,
            onMessageOwner = {
                selectedPage = null
                onOpenChat(freshPage.ownerId)
            },
            onDismiss = { selectedPage = null }
        )
    }
}

@Composable
private fun CreatePageDialog(
    onDismiss: () -> Unit,
    onSubmit: (PageItem, Uri?, Uri?) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var category by remember { mutableStateOf(PAGE_CATEGORIES.first()) }
    var bio by remember { mutableStateOf("") }
    var website by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var address by remember { mutableStateOf("") }
    var logoUri by remember { mutableStateOf<Uri?>(null) }
    var coverUri by remember { mutableStateOf<Uri?>(null) }

    val logoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { if (it != null) logoUri = it }
    val coverPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { if (it != null) coverUri = it }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Create Page") },
        text = {
            LazyColumn(modifier = Modifier.heightIn(max = 390.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item { OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Page Name") }, modifier = Modifier.fillMaxWidth()) }
                item { OutlinedTextField(value = username, onValueChange = { username = it }, label = { Text("Page Username (@handle)") }, modifier = Modifier.fillMaxWidth()) }
                item {
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        PAGE_CATEGORIES.forEach { cat ->
                            FilterChip(selected = category == cat, onClick = { category = cat }, label = { Text(cat) })
                        }
                    }
                }
                item { OutlinedTextField(value = bio, onValueChange = { bio = it }, label = { Text("Description / Bio") }, modifier = Modifier.fillMaxWidth()) }
                item { OutlinedTextField(value = website, onValueChange = { website = it }, label = { Text("Website URL") }, modifier = Modifier.fillMaxWidth()) }
                item { OutlinedTextField(value = email, onValueChange = { email = it }, label = { Text("Contact Email") }, modifier = Modifier.fillMaxWidth()) }
                item { OutlinedTextField(value = phone, onValueChange = { phone = it }, label = { Text("Phone") }, modifier = Modifier.fillMaxWidth()) }
                item { OutlinedTextField(value = address, onValueChange = { address = it }, label = { Text("Address") }, modifier = Modifier.fillMaxWidth()) }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { logoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                            Text(if (logoUri == null) "Logo" else "Logo ✓")
                        }
                        OutlinedButton(onClick = { coverPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                            Text(if (coverUri == null) "Cover" else "Cover ✓")
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = name.isNotBlank(),
                onClick = {
                    onSubmit(
                        PageItem(
                            name = name.trim(),
                            username = username.trim().lowercase(),
                            category = category,
                            bio = bio.trim(),
                            websiteUrl = website.trim(),
                            contactEmail = email.trim(),
                            phone = phone.trim(),
                            address = address.trim()
                        ),
                        logoUri,
                        coverUri
                    )
                }
            ) { Text("Publish Page") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun PageDetailDialog(
    page: PageItem,
    currentUid: String,
    myName: String,
    allUsers: List<UserProfile>,
    communityViewModel: CommunityViewModel,
    onMessageOwner: () -> Unit,
    onDismiss: () -> Unit
) {
    val roles by communityViewModel.observePageRoles(page.pageId).collectAsStateWithLifecycle(initialValue = emptyList())
    val reviews by communityViewModel.observePageReviews(page.pageId).collectAsStateWithLifecycle(initialValue = emptyList())
    var reviewText by remember { mutableStateOf("") }
    var rating by remember { mutableIntStateOf(5) }
    var selectedRoleUid by remember { mutableStateOf("") }
    var selectedRoleName by remember { mutableStateOf("EDITOR") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { VerifiedUserName(name = page.name, verified = page.verified) },
        text = {
            LazyColumn(modifier = Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Page Insights", fontWeight = FontWeight.Bold)
                            Text("Followers: ${page.followersCount} • Likes: ${page.likesCount} • Views: ${page.totalViews}")
                            if (page.contactEmail.isNotBlank()) Text("Email: ${page.contactEmail}", style = MaterialTheme.typography.bodySmall)
                            if (page.phone.isNotBlank()) Text("Phone: ${page.phone}", style = MaterialTheme.typography.bodySmall)
                            if (page.address.isNotBlank()) Text("Address: ${page.address}", style = MaterialTheme.typography.bodySmall)
                            if (page.ownerId != currentUid) {
                                OutlinedButton(onClick = onMessageOwner) { Text("Message Page") }
                            }
                        }
                    }
                }
                if (page.ownerId == currentUid) {
                    item {
                        Card {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("Page Team Roles (${roles.size})", fontWeight = FontWeight.Bold)
                                roles.forEach { r ->
                                    val userLabel = allUsers.firstOrNull { it.uid == r.uid }?.fullName ?: r.uid.take(8)
                                    Text("$userLabel — ${r.role}", style = MaterialTheme.typography.bodySmall)
                                }
                                OutlinedTextField(
                                    value = selectedRoleUid,
                                    onValueChange = { selectedRoleUid = it },
                                    label = { Text("Target User UID") },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                                    listOf("ADMIN", "EDITOR", "MODERATOR", "ANALYST").forEach { role ->
                                        FilterChip(selected = selectedRoleName == role, onClick = { selectedRoleName = role }, label = { Text(role) })
                                    }
                                }
                                Button(
                                    enabled = selectedRoleUid.isNotBlank(),
                                    onClick = {
                                        communityViewModel.assignPageRole(page.pageId, selectedRoleUid.trim(), selectedRoleName)
                                        selectedRoleUid = ""
                                    }
                                ) { Text("Assign Role") }
                            }
                        }
                    }
                }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Reviews & Recommendations (${reviews.size})", fontWeight = FontWeight.Bold)
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            (1..5).forEach { s ->
                                FilterChip(selected = rating == s, onClick = { rating = s }, label = { Text("$s★") })
                            }
                        }
                        OutlinedTextField(
                            value = reviewText,
                            onValueChange = { reviewText = it },
                            label = { Text("Write a recommendation") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            enabled = reviewText.isNotBlank(),
                            onClick = {
                                communityViewModel.submitPageReview(page.pageId, myName, rating, rating >= 4, reviewText)
                                reviewText = ""
                            }
                        ) { Text("Post Review") }
                    }
                }
                items(reviews.distinctBy { it.reviewId }.filter { it.reviewId.isNotBlank() }, key = { it.reviewId }) { rev ->
                    Text("${rev.authorName} (${rev.rating}★): ${rev.text}", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BusinessManagerScreen(
    viewModel: MeetViewModel,
    communityViewModel: CommunityViewModel,
    onBack: () -> Unit,
    onOpenAdsManager: () -> Unit,
    onOpenChat: (String) -> Unit
) {
    val businesses by communityViewModel.businesses.collectAsStateWithLifecycle()
    val me by viewModel.myProfile.collectAsStateWithLifecycle()
    var showCreate by remember { mutableStateOf(false) }
    var selectedBusiness by remember { mutableStateOf<BusinessProfile?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Business Suite", fontWeight = FontWeight.Bold) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
                actions = {
                    TextButton(onClick = onOpenAdsManager) { Text("Promote") }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { showCreate = true }, modifier = Modifier.testTag("create_business_fab")) {
                Icon(Icons.Default.AddBusiness, contentDescription = "Register Business")
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (businesses.isEmpty()) {
                item {
                    EmptyStateCard(
                        icon = Icons.Default.BusinessCenter,
                        title = "Meet Business Suite",
                        subtitle = "Launch your business storefront, product catalog, lead metrics, and customer reviews.",
                        actionLabel = "Create Business Profile",
                        onAction = { showCreate = true }
                    )
                }
            } else {
                items(businesses.distinctBy { it.businessId }.filter { it.businessId.isNotBlank() }, key = { it.businessId }) { biz ->
                    Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().clickable { selectedBusiness = biz }) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                UserAvatar(imageUrl = biz.logoUrl, name = biz.name, size = 46.dp)
                                Column(modifier = Modifier.weight(1f)) {
                                    VerifiedUserName(name = biz.name, verified = biz.verified)
                                    Text("${biz.category} • ${biz.followersCount} followers", style = MaterialTheme.typography.labelMedium, color = MeetBlue)
                                }
                            }
                            if (biz.description.isNotBlank()) Text(biz.description, style = MaterialTheme.typography.bodySmall)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Reach: ${biz.postReach} • Visits: ${biz.profileVisits} • Leads: ${biz.leadsCount}", style = MaterialTheme.typography.labelSmall)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { selectedBusiness = biz }) { Text("Catalog & Dashboard") }
                                if (biz.ownerId != viewModel.currentUserId) {
                                    OutlinedButton(onClick = { onOpenChat(biz.ownerId) }) { Text("Message") }
                                } else {
                                    OutlinedButton(onClick = onOpenAdsManager) { Text("Boost Post") }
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
        var category by remember { mutableStateOf("Retail & Commerce") }
        var desc by remember { mutableStateOf("") }
        var phone by remember { mutableStateOf("") }
        var email by remember { mutableStateOf("") }
        var address by remember { mutableStateOf("") }
        var website by remember { mutableStateOf("") }
        var logoUri by remember { mutableStateOf<Uri?>(null) }
        var coverUri by remember { mutableStateOf<Uri?>(null) }
        val logoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { if (it != null) logoUri = it }
        val coverPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { if (it != null) coverUri = it }

        AlertDialog(
            onDismissRequest = { showCreate = false },
            title = { Text("Create Business Profile") },
            text = {
                LazyColumn(modifier = Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Business Name") }) }
                    item { OutlinedTextField(value = category, onValueChange = { category = it }, label = { Text("Category") }) }
                    item { OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("Description") }) }
                    item { OutlinedTextField(value = phone, onValueChange = { phone = it }, label = { Text("Phone") }) }
                    item { OutlinedTextField(value = email, onValueChange = { email = it }, label = { Text("Email") }) }
                    item { OutlinedTextField(value = address, onValueChange = { address = it }, label = { Text("Address") }) }
                    item { OutlinedTextField(value = website, onValueChange = { website = it }, label = { Text("Website") }) }
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { logoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                                Text(if (logoUri == null) "Logo" else "Logo ✓")
                            }
                            OutlinedButton(onClick = { coverPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                                Text(if (coverUri == null) "Cover" else "Cover ✓")
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = name.isNotBlank(),
                    onClick = {
                        communityViewModel.createBusiness(
                            BusinessProfile(
                                name = name.trim(),
                                category = category.trim(),
                                description = desc.trim(),
                                phone = phone.trim(),
                                email = email.trim(),
                                address = address.trim(),
                                websiteUrl = website.trim()
                            ),
                            logoUri,
                            coverUri
                        )
                        showCreate = false
                    }
                ) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { showCreate = false }) { Text("Cancel") } }
        )
    }

    selectedBusiness?.let { biz ->
        val products by communityViewModel.observeBusinessProducts(biz.businessId).collectAsStateWithLifecycle(initialValue = emptyList())
        val reviews by communityViewModel.observeBusinessReviews(biz.businessId).collectAsStateWithLifecycle(initialValue = emptyList())
        var pTitle by remember { mutableStateOf("") }
        var pPrice by remember { mutableStateOf("") }
        var pType by remember { mutableStateOf("PRODUCT") }
        var pUri by remember { mutableStateOf<Uri?>(null) }
        var rText by remember { mutableStateOf("") }
        var rRating by remember { mutableIntStateOf(5) }
        val pPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { if (it != null) pUri = it }

        AlertDialog(
            onDismissRequest = { selectedBusiness = null },
            title = { VerifiedUserName(name = biz.name, verified = biz.verified) },
            text = {
                LazyColumn(modifier = Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        Text(
                            "Dashboard • Followers: ${biz.followersCount} | Visits: ${biz.profileVisits} | Engagement: ${biz.engagementCount} | Leads: ${biz.leadsCount}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MeetBlue
                        )
                    }
                    if (biz.ownerId == viewModel.currentUserId) {
                        item {
                            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text("Add Product / Service", fontWeight = FontWeight.Bold)
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        FilterChip(selected = pType == "PRODUCT", onClick = { pType = "PRODUCT" }, label = { Text("Product") })
                                        FilterChip(selected = pType == "SERVICE", onClick = { pType = "SERVICE" }, label = { Text("Service") })
                                    }
                                    OutlinedTextField(value = pTitle, onValueChange = { pTitle = it }, label = { Text("Title") })
                                    OutlinedTextField(value = pPrice, onValueChange = { pPrice = it }, label = { Text("Price (INR)") })
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(onClick = { pPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                                            Text(if (pUri == null) "Media" else "Attached ✓")
                                        }
                                        Button(
                                            enabled = pTitle.isNotBlank(),
                                            onClick = {
                                                communityViewModel.addBusinessProduct(
                                                    biz.businessId,
                                                    BusinessProduct(type = pType, title = pTitle.trim(), priceInr = pPrice.toDoubleOrNull() ?: 0.0),
                                                    pUri,
                                                    isVideo = false
                                                )
                                                pTitle = ""; pPrice = ""; pUri = null
                                            }
                                        ) { Text("Add") }
                                    }
                                }
                            }
                        }
                    }
                    items(products.distinctBy { it.productId }.filter { it.productId.isNotBlank() }, key = { it.productId }) { item ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (item.mediaUrl.isNotBlank()) {
                                AsyncImage(
                                    model = item.mediaUrl,
                                    contentDescription = item.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.size(48.dp).clip(RoundedCornerShape(8.dp))
                                )
                            }
                            Column {
                                Text("${item.title} (${item.type})", fontWeight = FontWeight.SemiBold)
                                Text("INR ${item.priceInr}", style = MaterialTheme.typography.labelSmall, color = MeetBlue)
                            }
                        }
                    }
                    item {
                        HorizontalDivider()
                        Text("Customer Reviews (${reviews.size})", fontWeight = FontWeight.Bold)
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            (1..5).forEach { s -> FilterChip(selected = rRating == s, onClick = { rRating = s }, label = { Text("$s★") }) }
                        }
                        OutlinedTextField(value = rText, onValueChange = { rText = it }, label = { Text("Add customer review") })
                        Button(enabled = rText.isNotBlank(), onClick = {
                            communityViewModel.addBusinessReview(biz.businessId, me?.fullName ?: "Customer", rRating, rText)
                            rText = ""
                        }) { Text("Submit Review") }
                    }
                    items(reviews.distinctBy { it.reviewId }.filter { it.reviewId.isNotBlank() }, key = { it.reviewId }) { r ->
                        Text("${r.authorName} (${r.rating}★): ${r.comment}", style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { selectedBusiness = null }) { Text("Close") } }
        )
    }
}
