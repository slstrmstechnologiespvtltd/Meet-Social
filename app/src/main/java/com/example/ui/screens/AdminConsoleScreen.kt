package com.example.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.FirebaseProvider
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.UserAvatar
import com.example.ui.components.VerifiedUserName
import com.example.ui.theme.LiveCrimson
import com.example.ui.theme.MeetBlue
import com.example.viewmodel.CommunityViewModel
import com.example.viewmodel.MeetViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminConsoleScreen(
    viewModel: MeetViewModel,
    communityViewModel: CommunityViewModel,
    showBackButton: Boolean = true,
    onBack: () -> Unit = {},
    onOpenMainFeed: (() -> Unit)? = null,
    onSignOut: (() -> Unit)? = null,
    platformViewModel: com.example.viewmodel.PlatformViewModel? = null,
    starsWalletViewModel: com.example.viewmodel.StarsWalletViewModel? = null
) {
    val isAdmin by viewModel.isAdmin.collectAsStateWithLifecycle()
    val allUsers by viewModel.allUsers.collectAsStateWithLifecycle()
    val verificationRequests by viewModel.allVerificationRequests.collectAsStateWithLifecycle()
    val reports by viewModel.reports.collectAsStateWithLifecycle()
    val campaigns by viewModel.adCampaigns.collectAsStateWithLifecycle()
    val supabaseConnection by viewModel.supabaseConnection.collectAsStateWithLifecycle()

    var selectedTab by remember { mutableIntStateOf(0) }
    var search by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        viewModel.checkSupabaseConnection()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Meet Admin Console", fontWeight = FontWeight.Bold)
                        Text("Badges • Monetization Rules • Monitoring • Supabase", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                navigationIcon = {
                    if (showBackButton) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    }
                },
                actions = {
                    if (onOpenMainFeed != null) {
                        TextButton(onClick = onOpenMainFeed) { Text("Social Feed") }
                    }
                    if (onSignOut != null) {
                        IconButton(onClick = onSignOut, modifier = Modifier.testTag("admin_sign_out_button")) {
                            Icon(Icons.Default.Logout, contentDescription = "Sign Out")
                        }
                    }
                }
            )
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            if (!isAdmin) {
                Card(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Admin Privileges Required", fontWeight = FontWeight.Bold)
                        Text(
                            "Sign in with slstrmstechnologies@gmail.com or add your UID (${viewModel.currentUserId}) under /admins in Firebase Realtime Database.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }

            ScrollableTabRow(selectedTabIndex = selectedTab, edgePadding = 12.dp) {
                Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("KYC & Badges (${verificationRequests.count { it.status == "PENDING" || it.status == "UNDER_REVIEW" }})") })
                Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("Users (${allUsers.size})") })
                Tab(selected = selectedTab == 2, onClick = { selectedTab = 2 }, text = { Text("Reports & Ads") })
                Tab(selected = selectedTab == 3, onClick = { selectedTab = 3 }, text = { Text("Monetization Rules") })
                Tab(selected = selectedTab == 4, onClick = { selectedTab = 4 }, text = { Text("Communities") })
                Tab(selected = selectedTab == 5, onClick = { selectedTab = 5 }, text = { Text("Metrics & Audit") })
                Tab(selected = selectedTab == 6, onClick = { selectedTab = 6 }, text = { Text("Storage Config") })
                Tab(selected = selectedTab == 7, onClick = { selectedTab = 7 }, text = { Text("User Limits") })
                Tab(selected = selectedTab == 8, onClick = { selectedTab = 8 }, text = { Text("Splash & Update") })
                Tab(selected = selectedTab == 9, onClick = { selectedTab = 9 }, text = { Text("Notices & Ads") })
                Tab(selected = selectedTab == 10, onClick = { selectedTab = 10 }, text = { Text("Push & Health") })
                Tab(selected = selectedTab == 11, onClick = { selectedTab = 11 }, text = { Text("Stars, UPI & Share") })
            }

            when (selectedTab) {
                0 -> {
                    if (platformViewModel != null) {
                        AdminKycAndBadgesTab(isAdmin = isAdmin, platformViewModel = platformViewModel)
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                        if (verificationRequests.isEmpty()) {
                            item {
                                EmptyStateCard(
                                    icon = Icons.Default.Verified,
                                    title = "No Verification Requests",
                                    subtitle = "Users can request a blue verified badge from their Profile, or you can grant badges directly under the Users tab."
                                )
                            }
                        } else {
                            items(verificationRequests, key = { it.uid }) { req ->
                                Card(shape = RoundedCornerShape(14.dp)) {
                                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                            UserAvatar(imageUrl = req.avatarUrl, name = req.fullName, size = 44.dp)
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(req.fullName, fontWeight = FontWeight.Bold)
                                                Text("@${req.username} • ${req.category}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                            AssistChip(onClick = {}, label = { Text(req.status) })
                                        }
                                        if (req.reason.isNotBlank()) Text(req.reason, style = MaterialTheme.typography.bodySmall)
                                        if (req.referenceUrl.isNotBlank()) Text("Link: ${req.referenceUrl}", style = MaterialTheme.typography.labelSmall, color = MeetBlue)
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Button(
                                                onClick = { viewModel.adminReviewVerificationRequest(req.uid, true, "Approved") },
                                                enabled = isAdmin && req.status != "APPROVED",
                                                modifier = Modifier.testTag("approve_badge_${req.uid}")
                                            ) { Text("Approve Badge") }
                                            OutlinedButton(
                                                onClick = { viewModel.adminReviewVerificationRequest(req.uid, false, "Not eligible yet") },
                                                enabled = isAdmin && req.status != "REJECTED",
                                                modifier = Modifier.testTag("reject_badge_${req.uid}")
                                            ) { Text("Reject") }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    }
                }
                1 -> {
                    val filteredUsers = remember(allUsers, search) {
                        if (search.isBlank()) allUsers
                        else allUsers.filter { it.fullName.contains(search, true) || it.username.contains(search, true) }
                    }
                    Column(modifier = Modifier.fillMaxSize().padding(14.dp)) {
                        OutlinedTextField(
                            value = search,
                            onValueChange = { search = it },
                            label = { Text("Search users to verify or manage...") },
                            singleLine = true,
                            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                            modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp).testTag("admin_user_search")
                        )
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(filteredUsers, key = { it.uid }) { user ->
                                Card(shape = RoundedCornerShape(14.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        UserAvatar(imageUrl = user.avatarUrl, name = user.fullName, size = 44.dp, updatedAt = user.updatedAt)
                                        Column(modifier = Modifier.weight(1f)) {
                                            VerifiedUserName(user.fullName, user.verified, user.badgeType)
                                            Text("@${user.username} • ${user.status}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        FilledTonalButton(
                                            onClick = { viewModel.adminSetUserVerified(user.uid, !user.verified) },
                                            enabled = isAdmin,
                                            modifier = Modifier.testTag("toggle_verify_${user.uid}")
                                        ) { Text(if (user.verified) "Unverify" else "Verify ✓") }
                                        IconButton(
                                            onClick = {
                                                val nextStatus = if (user.status == "SUSPENDED") "ACTIVE" else "SUSPENDED"
                                                viewModel.adminSetUserStatus(user.uid, nextStatus)
                                            },
                                            enabled = isAdmin
                                        ) {
                                            Icon(
                                                Icons.Default.Block,
                                                contentDescription = "Suspend or Activate",
                                                tint = if (user.status == "SUSPENDED") LiveCrimson else MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                2 -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        item { Text("Content Reports (${reports.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
                        if (reports.isEmpty()) {
                            item { Text("No open moderation reports.", style = MaterialTheme.typography.bodySmall) }
                        } else {
                            itemsIndexed(
                                reports,
                                key = { index, r -> r["reportId"]?.takeIf { it.isNotBlank() } ?: "report_${r["targetId"].orEmpty()}_$index" }
                            ) { _, r ->
                                val reportId = r["reportId"] ?: ""
                                val targetType = r["targetType"] ?: ""
                                val targetId = r["targetId"] ?: ""
                                Card(shape = RoundedCornerShape(14.dp)) {
                                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text("$targetType • $targetId", fontWeight = FontWeight.Bold)
                                        Text("Reason: ${r["reason"]}", style = MaterialTheme.typography.bodySmall)
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            if (targetType == "POST" && targetId.isNotBlank()) {
                                                Button(
                                                    onClick = { viewModel.deletePost(targetId); viewModel.adminDismissReport(reportId) },
                                                    enabled = isAdmin,
                                                    colors = ButtonDefaults.buttonColors(containerColor = LiveCrimson)
                                                ) { Text("Delete Post") }
                                            }
                                            OutlinedButton(onClick = { viewModel.adminDismissReport(reportId) }, enabled = isAdmin) { Text("Dismiss") }
                                        }
                                    }
                                }
                            }
                        }
                        item { Text("Ad Campaigns (${campaigns.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
                        items(campaigns, key = { it.campaignId }) { c ->
                            Card(shape = RoundedCornerShape(14.dp)) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text("${c.title} • INR ${c.totalBudgetInr}", fontWeight = FontWeight.Bold)
                                    Text("Placement: ${c.placement} • Status: ${c.status}", style = MaterialTheme.typography.bodySmall)
                                    if (c.status == "PENDING_APPROVAL") {
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Button(onClick = { viewModel.adminReviewAdCampaign(c.campaignId, true) }, enabled = isAdmin) { Text("Approve Ad") }
                                            OutlinedButton(onClick = { viewModel.adminReviewAdCampaign(c.campaignId, false) }, enabled = isAdmin) { Text("Reject") }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                3 -> AdminMonetizationBuilderTab(viewModel = viewModel, communityViewModel = communityViewModel, isAdmin = isAdmin)
                4 -> AdminCommunityTab(viewModel = viewModel, communityViewModel = communityViewModel, isAdmin = isAdmin)
                5 -> AdminMetricsAndAuditTab(communityViewModel = communityViewModel, isAdmin = isAdmin)
                6 -> {
                    if (platformViewModel != null) {
                        AdminStorageRemoteTab(isAdmin = isAdmin, platformViewModel = platformViewModel)
                    } else {
                        Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("Supabase Storage Diagnostics", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    Text("Configured in Secrets: ${if (FirebaseProvider.isSupabaseConfigured()) "Yes" else "Missing SUPABASE_URL / SUPABASE_ANON_KEY"}", style = MaterialTheme.typography.bodySmall)
                                    supabaseConnection?.let { status ->
                                        Text(
                                            text = status.message,
                                            color = if (status.connected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                    Button(onClick = { viewModel.checkSupabaseConnection() }, modifier = Modifier.testTag("test_supabase_connection")) {
                                        Icon(Icons.Default.CloudDone, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Test Supabase Connection")
                                    }
                                }
                            }
                        }
                    }
                }
                7 -> if (platformViewModel != null) AdminLimitsBuilderTab(isAdmin = isAdmin, platformViewModel = platformViewModel)
                8 -> if (platformViewModel != null) AdminExperienceAndUpdatesTab(isAdmin = isAdmin, platformViewModel = platformViewModel)
                9 -> if (platformViewModel != null) AdminNoticesAndSponsoredTab(isAdmin = isAdmin, platformViewModel = platformViewModel)
                10 -> if (platformViewModel != null) AdminPushAndHealthTab(isAdmin = isAdmin, platformViewModel = platformViewModel)
                else -> if (starsWalletViewModel != null) AdminStarsSharePaymentsTab(isAdmin = isAdmin, starsWalletViewModel = starsWalletViewModel)
            }
        }
    }
}
