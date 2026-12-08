package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.BuildConfig
import com.example.model.ManualPaymentRequest
import com.example.model.StarPackage
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.formatRelativeTime
import com.example.ui.theme.CreatorGold
import com.example.ui.theme.MeetBlue
import com.example.viewmodel.MeetViewModel
import com.example.viewmodel.StarsWalletViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StarsWalletScreen(
    meetViewModel: MeetViewModel,
    starsWalletViewModel: StarsWalletViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val myProfile by meetViewModel.myProfile.collectAsStateWithLifecycle()
    val wallet by starsWalletViewModel.wallet.collectAsStateWithLifecycle()
    val starPackages by starsWalletViewModel.starPackages.collectAsStateWithLifecycle()
    val paymentSettings by starsWalletViewModel.paymentSettings.collectAsStateWithLifecycle()
    val myRequests by starsWalletViewModel.myPaymentRequests.collectAsStateWithLifecycle()
    val transactions by starsWalletViewModel.transactions.collectAsStateWithLifecycle()
    val giftTransactions by starsWalletViewModel.giftTransactions.collectAsStateWithLifecycle()
    val loading by starsWalletViewModel.loading.collectAsStateWithLifecycle()
    val submitting by starsWalletViewModel.submitting.collectAsStateWithLifecycle()

    var selectedTab by remember { mutableStateOf("BUY") }
    var activePackage by remember { mutableStateOf<StarPackage?>(null) }

    LaunchedEffect(Unit) {
        starsWalletViewModel.refreshOverview(includeAdmin = false, silent = false)
    }

    val activePackages = remember(starPackages) {
        starPackages.filter { it.active }.distinctBy { it.packageId }.sortedBy { it.sortOrder }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Stars Wallet", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("wallet_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(
                        onClick = { starsWalletViewModel.refreshOverview(includeAdmin = false, silent = false) },
                        enabled = !loading
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh wallet")
                    }
                }
            )
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            if (loading) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Card(
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    Brush.linearGradient(
                                        listOf(MeetBlue, Color(0xFF1E3A8A))
                                    )
                                )
                                .padding(18.dp)
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Icons.Default.Star, contentDescription = null, tint = CreatorGold, modifier = Modifier.size(28.dp))
                                    Text("Meet Stars Balance", color = Color.White.copy(alpha = 0.9f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                }
                                Text(
                                    text = "${wallet.balanceStars} ⭐",
                                    style = MaterialTheme.typography.displaySmall,
                                    color = Color.White,
                                    fontWeight = FontWeight.ExtraBold,
                                    modifier = Modifier.testTag("stars_balance_text")
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("Purchased: ${wallet.totalPurchasedStars}", color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.labelMedium)
                                    Text("Gifted: ${wallet.totalGiftedStars}", color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.labelMedium)
                                    Text("Earned: ${wallet.totalReceivedStars}", color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }
                }

                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val tabs = listOf(
                            "BUY" to "Buy Stars",
                            "REQUESTS" to "UPI Requests (${myRequests.size})",
                            "HISTORY" to "Ledger (${transactions.size})",
                            "GIFTS" to "Gifts (${giftTransactions.size})"
                        )
                        items(tabs, key = { it.first }) { (key, label) ->
                            FilterChip(
                                selected = selectedTab == key,
                                onClick = { selectedTab = key },
                                label = { Text(label) },
                                modifier = Modifier.testTag("wallet_tab_$key")
                            )
                        }
                    }
                }

                when (selectedTab) {
                    "BUY" -> {
                        if (paymentSettings.playBillingNotice.isNotBlank()) {
                            item {
                                Card(
                                    shape = RoundedCornerShape(14.dp),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalAlignment = Alignment.Top
                                    ) {
                                        Icon(Icons.Default.Policy, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
                                        Text(
                                            text = paymentSettings.playBillingNotice,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer
                                        )
                                    }
                                }
                            }
                        }

                        if (!paymentSettings.manualUpiEnabled || (!paymentSettings.allowManualUpiInApp && !BuildConfig.IS_ADMIN_APP)) {
                            item {
                                EmptyStateCard(
                                    icon = Icons.Default.Payment,
                                    title = "Manual UPI Checkout Paused",
                                    subtitle = "Manual UPI top-up is disabled for this build by the administrator. Use verified Play Billing channels or check back later."
                                )
                            }
                        } else if (activePackages.isEmpty()) {
                            item {
                                EmptyStateCard(
                                    icon = Icons.Default.StarOutline,
                                    title = "No Star Packages Available",
                                    subtitle = "Admin has not published active Star packs yet."
                                )
                            }
                        } else {
                            items(activePackages, key = { it.packageId }) { pkg ->
                                val totalStars = pkg.starsAmount + pkg.bonusStars
                                Card(
                                    shape = RoundedCornerShape(16.dp),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { activePackage = pkg }
                                        .testTag("star_package_${pkg.packageId}")
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                Text(pkg.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                                if (pkg.badgeLabel.isNotBlank()) {
                                                    AssistChip(onClick = {}, label = { Text(pkg.badgeLabel, style = MaterialTheme.typography.labelSmall) })
                                                }
                                            }
                                            Text(
                                                text = "$totalStars Stars ⭐" + if (pkg.bonusStars > 0) " (${pkg.starsAmount} + ${pkg.bonusStars} bonus)" else "",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MeetBlue,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                        Button(
                                            onClick = { activePackage = pkg },
                                            shape = RoundedCornerShape(12.dp)
                                        ) {
                                            Text("₹${pkg.priceInr.toInt()}")
                                        }
                                    }
                                }
                            }
                        }
                    }

                    "REQUESTS" -> {
                        if (myRequests.isEmpty()) {
                            item {
                                EmptyStateCard(
                                    icon = Icons.Default.ReceiptLong,
                                    title = "No Manual Payment Requests",
                                    subtitle = "Submitted UPI payment proofs and UTR verification updates appear here."
                                )
                            }
                        } else {
                            items(myRequests.distinctBy { it.requestId }, key = { it.requestId }) { req ->
                                ManualPaymentRequestUserCard(req)
                            }
                        }
                    }

                    "HISTORY" -> {
                        if (transactions.isEmpty()) {
                            item {
                                EmptyStateCard(
                                    icon = Icons.Default.History,
                                    title = "No Star Transactions Yet",
                                    subtitle = "Top-ups, Reel gifts sent, and gifts received are logged chronologically."
                                )
                            }
                        } else {
                            items(transactions.distinctBy { it.id }, key = { it.id }) { tx ->
                                val isPositive = tx.starsDelta >= 0
                                Card(shape = RoundedCornerShape(14.dp)) {
                                    ListItem(
                                        leadingContent = {
                                            Icon(
                                                if (isPositive) Icons.Default.AddCircle else Icons.Default.RemoveCircle,
                                                contentDescription = null,
                                                tint = if (isPositive) Color(0xFF16A34A) else Color(0xFFDC2626)
                                            )
                                        },
                                        headlineContent = {
                                            Text(
                                                "${if (isPositive) "+" else ""}${tx.starsDelta} ⭐ • ${tx.txType.replace('_', ' ')}",
                                                fontWeight = FontWeight.Bold
                                            )
                                        },
                                        supportingContent = {
                                            Text("${tx.description.ifBlank { tx.referenceId }} • Balance: ${tx.balanceAfter} ⭐")
                                        },
                                        trailingContent = {
                                            Text(formatRelativeTime(tx.createdAt), style = MaterialTheme.typography.labelSmall)
                                        }
                                    )
                                }
                            }
                        }
                    }

                    else -> {
                        if (giftTransactions.isEmpty()) {
                            item {
                                EmptyStateCard(
                                    icon = Icons.Default.CardGiftcard,
                                    title = "No Reel Gifts Yet",
                                    subtitle = "Send animated gifts on Reels using Stars to support your favorite creators."
                                )
                            }
                        } else {
                            items(giftTransactions.distinctBy { it.transactionId }, key = { it.transactionId }) { gift ->
                                Card(shape = RoundedCornerShape(14.dp)) {
                                    ListItem(
                                        leadingContent = {
                                            Text(gift.giftEmoji, style = MaterialTheme.typography.headlineSmall)
                                        },
                                        headlineContent = {
                                            Text("${gift.giftName} (${gift.starCost} ⭐)", fontWeight = FontWeight.Bold)
                                        },
                                        supportingContent = {
                                            Text("From ${gift.senderName.ifBlank { gift.senderUid }} → ${gift.recipientName.ifBlank { gift.recipientUid }}")
                                        },
                                        trailingContent = {
                                            Text(formatRelativeTime(gift.createdAt), style = MaterialTheme.typography.labelSmall)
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

    activePackage?.let { pkg ->
        ManualUpiPaymentSheet(
            packageItem = pkg,
            upiId = paymentSettings.upiId,
            payeeName = paymentSettings.payeeName,
            qrCodeUrl = paymentSettings.qrCodeUrl,
            instructions = paymentSettings.instructions,
            submitting = submitting,
            onCopyUpi = {
                val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                cb?.setPrimaryClip(ClipData.newPlainText("UPI ID", paymentSettings.upiId))
                Toast.makeText(context, "UPI ID copied", Toast.LENGTH_SHORT).show()
            },
            onSubmit = { utr, proofUri, note ->
                starsWalletViewModel.submitManualPayment(
                    context = context,
                    packageItem = pkg,
                    utrNumber = utr,
                    proofUri = proofUri,
                    note = note,
                    userName = myProfile?.fullName.orEmpty(),
                    onSuccess = {
                        activePackage = null
                        selectedTab = "REQUESTS"
                    }
                )
            },
            onDismiss = { if (!submitting) activePackage = null }
        )
    }
}

@Composable
private fun ManualPaymentRequestUserCard(req: ManualPaymentRequest) {
    val badgeColor = when (req.status.uppercase()) {
        "APPROVED" -> Color(0xFF16A34A)
        "REJECTED" -> MaterialTheme.colorScheme.error
        else -> Color(0xFFD97706)
    }
    Card(shape = RoundedCornerShape(14.dp)) {
        Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("${req.packageTitle.ifBlank { req.packageId }} • ₹${req.amountInr.toInt()}", fontWeight = FontWeight.Bold)
                AssistChip(
                    onClick = {},
                    label = { Text(req.status, color = badgeColor, fontWeight = FontWeight.SemiBold) }
                )
            }
            Text("${req.starsCredited} Stars ⭐ • UTR: ${req.utrNumber}", style = MaterialTheme.typography.bodySmall)
            if (req.rejectionReason.isNotBlank()) {
                Text("Reason: ${req.rejectionReason}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            Text(formatRelativeTime(req.createdAt), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ManualUpiPaymentSheet(
    packageItem: StarPackage,
    upiId: String,
    payeeName: String,
    qrCodeUrl: String,
    instructions: String,
    submitting: Boolean,
    onCopyUpi: () -> Unit,
    onSubmit: (utr: String, proofUri: Uri?, note: String) -> Unit,
    onDismiss: () -> Unit
) {
    var utr by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var proofUri by remember { mutableStateOf<Uri?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) proofUri = uri
    }

    val totalStars = packageItem.starsAmount + packageItem.bonusStars
    val cleanUtr = StarsWalletViewModel.normalizeUtr(utr)
    val utrValid = StarsWalletViewModel.isValidUtr(cleanUtr)

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .padding(horizontal = 18.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                "Pay ₹${packageItem.priceInr.toInt()} for $totalStars Stars ⭐",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )

            Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(payeeName.ifBlank { "Meet Social Media" }, fontWeight = FontWeight.Bold)
                            Text(
                                text = upiId.ifBlank { "Admin has not set UPI ID yet" },
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (upiId.isBlank()) MaterialTheme.colorScheme.error else MeetBlue
                            )
                        }
                        if (upiId.isNotBlank()) {
                            FilledTonalButton(onClick = onCopyUpi) {
                                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Copy UPI")
                            }
                        }
                    }
                    if (qrCodeUrl.isNotBlank()) {
                        AsyncImage(
                            model = qrCodeUrl,
                            contentDescription = "UPI Payment QR Code",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(170.dp)
                                .clip(RoundedCornerShape(12.dp))
                        )
                    }
                    if (instructions.isNotBlank()) {
                        Text(instructions, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            OutlinedTextField(
                value = utr,
                onValueChange = { utr = it },
                label = { Text("UTR / UPI Transaction ID (8-30 chars)") },
                supportingText = {
                    if (utr.isNotBlank() && !utrValid) {
                        Text("Use 8 to 30 alphanumeric characters only.")
                    }
                },
                isError = utr.isNotBlank() && !utrValid,
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("upi_utr_input")
            )

            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text("Optional Note (e.g. GPay / PhonePe)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = {
                        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    enabled = !submitting,
                    modifier = Modifier.testTag("upi_pick_proof_button")
                ) {
                    Icon(Icons.Default.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (proofUri == null) "Attach Screenshot" else "Screenshot Selected ✓")
                }
                if (proofUri != null) {
                    AsyncImage(
                        model = proofUri,
                        contentDescription = "Selected payment screenshot",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(48.dp).clip(RoundedCornerShape(8.dp))
                    )
                }
            }

            Button(
                onClick = { onSubmit(utr, proofUri, note) },
                enabled = !submitting && upiId.isNotBlank() && utrValid && proofUri != null,
                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("upi_submit_proof_button"),
                shape = RoundedCornerShape(12.dp)
            ) {
                if (submitting) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("Uploading Proof…")
                } else {
                    Text("Submit for Admin Approval", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
