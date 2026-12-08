package com.example.ui.screens

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.Image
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.core.FirebaseProvider
import com.example.ui.components.EmptyStateCard
import com.example.ui.theme.CreatorGold
import com.example.ui.theme.MeetBlue
import com.example.viewmodel.CommunityViewModel
import com.example.viewmodel.MeetViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreatorStudioScreen(
    viewModel: MeetViewModel,
    communityViewModel: CommunityViewModel,
    onOpenAdsManager: () -> Unit,
    onOpenStarsWallet: () -> Unit = {},
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val creatorAccount by viewModel.creatorAccount.collectAsStateWithLifecycle()
    val eligibility by viewModel.eligibility.collectAsStateWithLifecycle()
    val withdrawals by viewModel.withdrawals.collectAsStateWithLifecycle()
    val earnings by communityViewModel.creatorEarnings.collectAsStateWithLifecycle()
    val programs by communityViewModel.monetizationPrograms.collectAsStateWithLifecycle()
    val dynamicRules by communityViewModel.monetizationRules.collectAsStateWithLifecycle()
    val globalEnabled by communityViewModel.globalMonetizationEnabled.collectAsStateWithLifecycle()
    val posts by viewModel.posts.collectAsStateWithLifecycle()
    val reels by viewModel.reels.collectAsStateWithLifecycle()
    val followers by viewModel.followersIds.collectAsStateWithLifecycle()

    var activeTab by remember { mutableStateOf("OVERVIEW") }
    var showWithdrawDialog by remember { mutableStateOf(false) }
    var showGiftOrderDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { viewModel.fetchEligibility() }

    val myPosts = remember(posts, viewModel.currentUserId) { posts.filter { it.authorId == viewModel.currentUserId } }
    val myReels = remember(reels, viewModel.currentUserId) { reels.filter { it.authorId == viewModel.currentUserId } }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Meet Creator Studio", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
                actions = {
                    TextButton(onClick = onOpenStarsWallet) { Text("Stars") }
                    TextButton(onClick = onOpenAdsManager) { Text("Ads") }
                }
            )
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(listOf("OVERVIEW", "CONTENT", "ELIGIBILITY", "PAYOUTS")) { tab ->
                    FilterChip(selected = activeTab == tab, onClick = { activeTab = tab }, label = { Text(tab) })
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                when (activeTab) {
                    "OVERVIEW" -> {
                        item {
                            Box(modifier = Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(18.dp))) {
                                Image(
                                    painter = painterResource(id = R.drawable.img_creator_banner),
                                    contentDescription = "Creator Studio Banner",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                                Column(modifier = Modifier.align(Alignment.BottomStart).padding(16.dp)) {
                                    Text("Creator Earnings", style = MaterialTheme.typography.labelLarge, color = CreatorGold, fontWeight = FontWeight.Bold)
                                    Text(
                                        "INR ${String.format("%.2f", creatorAccount?.availableBalance ?: 0.0)}",
                                        style = MaterialTheme.typography.displaySmall,
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                    Text(
                                        "Lifetime INR ${String.format("%.2f", creatorAccount?.lifetimeEarnings ?: 0.0)} • ${if (globalEnabled) "Program Active" else "Paused by Admin"}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f)
                                    )
                                }
                            }
                        }
                        item {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                BalanceStatCard("Pending", creatorAccount?.pendingBalance ?: 0.0, Modifier.weight(1f))
                                BalanceStatCard("Withdrawn", creatorAccount?.withdrawnBalance ?: 0.0, Modifier.weight(1f))
                            }
                        }
                        item {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { showWithdrawDialog = true }, modifier = Modifier.weight(1f).testTag("request_withdrawal_button")) {
                                    Icon(Icons.Default.AccountBalance, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Withdraw")
                                }
                                OutlinedButton(onClick = onOpenStarsWallet, modifier = Modifier.weight(1f)) {
                                    Icon(Icons.Default.Star, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Stars Wallet")
                                }
                            }
                        }
                        item {
                            val totalViews = myReels.sumOf { it.views }.coerceAtLeast(eligibility?.metrics?.totalViews ?: 0L)
                            val watchMins = myReels.sumOf { it.watchTimeMinutes }.coerceAtLeast(eligibility?.metrics?.totalWatchMinutes ?: 0L)
                            Card(shape = RoundedCornerShape(16.dp)) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text("Analytics Snapshot", fontWeight = FontWeight.Bold)
                                    Text("Followers: ${followers.size.coerceAtLeast(eligibility?.metrics?.followersCount ?: 0)} • Posts: ${myPosts.size} • Reels: ${myReels.size}")
                                    Text("Total Video Views: $totalViews • Watch Minutes: $watchMins", style = MaterialTheme.typography.bodySmall)
                                    Text(
                                        "Policy Status: ${if (eligibility?.metrics?.policyCompliant != false) "In Good Standing ✓" else "Action Required"}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MeetBlue
                                    )
                                }
                            }
                        }
                    }

                    "CONTENT" -> {
                        item { Text("Your Reels (${myReels.size})", fontWeight = FontWeight.Bold) }
                        items(myReels, key = { "r_${it.reelId}" }) { r ->
                            Card(shape = RoundedCornerShape(12.dp)) {
                                ListItem(
                                    headlineContent = { Text(r.description.ifBlank { "Reel ${r.reelId.take(6)}" }, maxLines = 1) },
                                    supportingContent = { Text("Views: ${r.views} • Watch mins: ${r.watchTimeMinutes} • Likes: ${r.likesCount}") }
                                )
                            }
                        }
                        item { Text("Your Posts (${myPosts.size})", fontWeight = FontWeight.Bold) }
                        items(myPosts, key = { "p_${it.postId}" }) { p ->
                            Card(shape = RoundedCornerShape(12.dp)) {
                                ListItem(
                                    headlineContent = { Text(p.text.ifBlank { p.type }, maxLines = 1) },
                                    supportingContent = { Text("Comments: ${p.commentsCount} • Shares: ${p.sharesCount}") }
                                )
                            }
                        }
                    }

                    "ELIGIBILITY" -> {
                        val metrics = eligibility?.metrics
                        val currentFollowers = (metrics?.followersCount ?: followers.size).toLong()
                        val currentViews = (metrics?.totalViews ?: myReels.sumOf { it.views })
                        val currentWatch = (metrics?.totalWatchMinutes ?: myReels.sumOf { it.watchTimeMinutes })
                        val currentAge = (metrics?.accountAgeDays ?: 0).toLong()

                        if (programs.isEmpty()) {
                            item {
                                Card(shape = RoundedCornerShape(16.dp)) {
                                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Text("Standard Creator Eligibility", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                        val rules = eligibility?.rules
                                        EligibilityProgressRow("Followers", currentFollowers.toInt(), rules?.minFollowers ?: 1000)
                                        EligibilityProgressRow("Reel & Video Views", currentViews.toInt(), (rules?.minViews ?: 10000L).toInt())
                                        EligibilityProgressRow("Watch Time (mins)", currentWatch.toInt(), (rules?.minWatchTimeMinutes ?: 600L).toInt())
                                        EligibilityProgressRow("Account Age (days)", currentAge.toInt(), rules?.minAccountAgeDays ?: 30)
                                        Text(
                                            text = if (eligibility?.eligible == true) "Eligible for Creator Monetization ✓" else "Complete thresholds to unlock ${rules?.creatorSharePercent ?: 55}% share",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MeetBlue
                                        )
                                    }
                                }
                            }
                        } else {
                            items(programs, key = { it.programId }) { prog ->
                                val progRules = dynamicRules.filter { it.programId == prog.programId && it.enabled }
                                Card(shape = RoundedCornerShape(16.dp)) {
                                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text(prog.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                            AssistChip(onClick = {}, label = { Text("${prog.operator} • ${prog.creatorSharePercent}%") })
                                        }
                                        if (prog.description.isNotBlank()) Text(prog.description, style = MaterialTheme.typography.bodySmall)
                                        progRules.forEach { rule ->
                                            val curVal = when (rule.metricKey) {
                                                "followersCount" -> currentFollowers
                                                "totalViews" -> currentViews
                                                "totalWatchMinutes" -> currentWatch
                                                "accountAgeDays" -> currentAge
                                                "postsCount" -> myPosts.size.toLong()
                                                "reelsCount" -> myReels.size.toLong()
                                                else -> 0L
                                            }
                                            EligibilityProgressRow(rule.title.ifBlank { rule.metricKey }, curVal.toInt(), rule.minValue.toInt().coerceAtLeast(1))
                                        }
                                    }
                                }
                            }
                        }
                    }

                    else -> {
                        item {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("Earnings & Withdrawals", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                OutlinedButton(onClick = {
                                    val csv = buildString {
                                        appendLine("Type,AmountINR,Status,CreatedAt")
                                        earnings.forEach { appendLine("${it.sourceType},${it.creatorAmountInr},${it.status},${it.createdAt}") }
                                        withdrawals.forEach { appendLine("WITHDRAWAL_${it.method},${it.amountInr},${it.status},${it.createdAt}") }
                                    }
                                    val share = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_SUBJECT, "Meet Creator Revenue Report")
                                        putExtra(Intent.EXTRA_TEXT, csv)
                                    }
                                    runCatching {
                                        context.startActivity(Intent.createChooser(share, "Export Creator Statement CSV"))
                                    }.onFailure {
                                        Toast.makeText(context, "No app available to share report", Toast.LENGTH_SHORT).show()
                                    }
                                }) {
                                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Export CSV")
                                }
                            }
                        }
                        if (earnings.isEmpty() && withdrawals.isEmpty()) {
                            item {
                                EmptyStateCard(
                                    icon = Icons.Default.ReceiptLong,
                                    title = "No Payouts or Earnings Yet",
                                    subtitle = "Verified ad earnings and UPI/Bank withdrawals appear here with live approval status."
                                )
                            }
                        } else {
                            items(earnings, key = { "e_${it.transactionId}" }) { e ->
                                Card(shape = RoundedCornerShape(12.dp)) {
                                    ListItem(
                                        headlineContent = { Text("+INR ${e.creatorAmountInr} • ${e.sourceType}", fontWeight = FontWeight.Bold) },
                                        supportingContent = { Text("Gross INR ${e.grossAmountInr} • ${e.status}") }
                                    )
                                }
                            }
                            items(withdrawals, key = { "w_${it.withdrawalId}" }) { w ->
                                Card(shape = RoundedCornerShape(12.dp)) {
                                    ListItem(
                                        headlineContent = { Text("INR ${w.amountInr} via ${w.method}", fontWeight = FontWeight.Bold) },
                                        supportingContent = {
                                            Text("To ${w.maskedDestination} • ${w.status}" + if (w.receiptRef.isNotBlank()) " (${w.receiptRef})" else "")
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showWithdrawDialog) {
        var amount by remember { mutableStateOf("500") }
        var method by remember { mutableStateOf("UPI") }
        var destination by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showWithdrawDialog = false },
            title = { Text("Request Payout") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = method == "UPI", onClick = { method = "UPI" }, label = { Text("UPI") })
                        FilterChip(selected = method == "BANK_TRANSFER", onClick = { method = "BANK_TRANSFER" }, label = { Text("Bank Transfer") })
                    }
                    OutlinedTextField(value = amount, onValueChange = { amount = it }, label = { Text("Amount (INR)") })
                    OutlinedTextField(
                        value = destination,
                        onValueChange = { destination = it },
                        label = { Text(if (method == "UPI") "UPI ID (e.g. name@upi)" else "Bank Account Number") }
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    val amt = amount.toDoubleOrNull() ?: 0.0
                    viewModel.requestWithdrawal(amt, method, destination)
                    showWithdrawDialog = false
                }) { Text("Submit Request") }
            },
            dismissButton = { TextButton(onClick = { showWithdrawDialog = false }) { Text("Cancel") } }
        )
    }

    if (showGiftOrderDialog) {
        AlertDialog(
            onDismissRequest = { showGiftOrderDialog = false },
            title = { Text("Virtual Gifts & Subscriptions") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!FirebaseProvider.isRazorpayConfigured()) {
                        Text("Configure BACKEND_API_BASE_URL and RAZORPAY_KEY_ID in Secrets to activate live Razorpay checkout.", style = MaterialTheme.typography.bodySmall)
                    }
                    Button(onClick = { viewModel.createRazorpayOrder("VIRTUAL_GIFT", viewModel.currentUserId, 49.0); showGiftOrderDialog = false }) {
                        Text("Send Super Star Gift (INR 49)")
                    }
                    OutlinedButton(onClick = { viewModel.createRazorpayOrder("CREATOR_SUBSCRIPTION", viewModel.currentUserId, 199.0); showGiftOrderDialog = false }) {
                        Text("Monthly Creator Membership (INR 199)")
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showGiftOrderDialog = false }) { Text("Close") } }
        )
    }
}

@Composable
private fun BalanceStatCard(label: String, amount: Double, modifier: Modifier = Modifier) {
    Card(modifier = modifier, shape = RoundedCornerShape(14.dp)) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("INR ${String.format("%.2f", amount)}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun EligibilityProgressRow(label: String, current: Int, required: Int) {
    val pct = (current.toFloat() / required.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodySmall)
            Text("$current / $required", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
        }
        LinearProgressIndicator(progress = { pct }, modifier = Modifier.fillMaxWidth())
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdsManagerScreen(viewModel: MeetViewModel, onBack: () -> Unit) {
    val campaigns by viewModel.adCampaigns.collectAsStateWithLifecycle()
    var showCreate by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Ads Manager", fontWeight = FontWeight.Bold) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } }
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { showCreate = true }) { Icon(Icons.Default.Campaign, contentDescription = "Create Ad Campaign") }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (campaigns.isEmpty()) {
                item {
                    EmptyStateCard(
                        icon = Icons.Default.Campaign,
                        title = "Create an Ad Campaign",
                        subtitle = "Promote posts across Feed, Stories, or Reels with daily budgets and real impression/click tracking.",
                        actionLabel = "Launch Campaign",
                        onAction = { showCreate = true }
                    )
                }
            } else {
                items(campaigns, key = { it.campaignId }) { c ->
                    val ctr = if (c.impressions > 0) (c.clicks * 100.0 / c.impressions) else 0.0
                    Card(shape = RoundedCornerShape(14.dp)) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(c.title, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                                AssistChip(onClick = {}, label = { Text(c.status) })
                            }
                            Text("Placement: ${c.placement} • Location: ${c.targetLocation}", style = MaterialTheme.typography.bodySmall)
                            Text("Budget: INR ${c.dailyBudgetInr}/day (Total INR ${c.totalBudgetInr})", style = MaterialTheme.typography.bodySmall)
                            Text("Impressions: ${c.impressions} • Clicks: ${c.clicks} • CTR: ${String.format("%.2f", ctr)}%", style = MaterialTheme.typography.labelMedium, color = MeetBlue)
                        }
                    }
                }
            }
        }
    }

    if (showCreate) {
        var title by remember { mutableStateOf("") }
        var placement by remember { mutableStateOf("FEED") }
        var location by remember { mutableStateOf("India") }
        var dailyBudget by remember { mutableStateOf("250") }
        var totalBudget by remember { mutableStateOf("2500") }
        AlertDialog(
            onDismissRequest = { showCreate = false },
            title = { Text("Submit Ad Campaign") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Campaign Headline") })
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("FEED", "STORIES", "REELS").forEach { pl ->
                            FilterChip(selected = placement == pl, onClick = { placement = pl }, label = { Text(pl) })
                        }
                    }
                    OutlinedTextField(value = location, onValueChange = { location = it }, label = { Text("Target Location") })
                    OutlinedTextField(value = dailyBudget, onValueChange = { dailyBudget = it }, label = { Text("Daily Budget (INR)") })
                    OutlinedTextField(value = totalBudget, onValueChange = { totalBudget = it }, label = { Text("Total Budget (INR)") })
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.submitAdCampaign(
                            title,
                            placement,
                            location,
                            dailyBudget.toDoubleOrNull() ?: 250.0,
                            totalBudget.toDoubleOrNull() ?: 2500.0
                        )
                        showCreate = false
                    },
                    enabled = title.isNotBlank()
                ) { Text("Submit for Approval") }
            },
            dismissButton = { TextButton(onClick = { showCreate = false }) { Text("Cancel") } }
        )
    }
}
