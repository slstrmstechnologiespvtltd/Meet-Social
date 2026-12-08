package com.example.ui.screens

import android.net.Uri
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
import com.example.core.RuntimeConfigStore
import com.example.model.ManualPaymentRequest
import com.example.model.StarPackage
import com.example.model.VirtualGift
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.formatRelativeTime
import com.example.ui.theme.LiveCrimson
import com.example.ui.theme.MeetBlue
import com.example.viewmodel.StarsWalletViewModel

@Composable
fun AdminStarsSharePaymentsTab(
    isAdmin: Boolean,
    starsWalletViewModel: StarsWalletViewModel
) {
    val shareConfig by starsWalletViewModel.shareConfig.collectAsStateWithLifecycle()
    val paymentSettings by starsWalletViewModel.paymentSettings.collectAsStateWithLifecycle()
    val starPackages by starsWalletViewModel.starPackages.collectAsStateWithLifecycle()
    val virtualGifts by starsWalletViewModel.virtualGifts.collectAsStateWithLifecycle()
    val adminRequests by starsWalletViewModel.adminPaymentRequests.collectAsStateWithLifecycle()
    val adminGifts by starsWalletViewModel.adminGiftTransactions.collectAsStateWithLifecycle()
    val submitting by starsWalletViewModel.submitting.collectAsStateWithLifecycle()
    val loading by starsWalletViewModel.loading.collectAsStateWithLifecycle()

    var section by remember { mutableStateOf("PAYMENTS") }
    var previewProofUrl by remember { mutableStateOf<String?>(null) }
    var rejectTarget by remember { mutableStateOf<ManualPaymentRequest?>(null) }
    var showEditPackage by remember { mutableStateOf<StarPackage?>(null) }
    var showEditGift by remember { mutableStateOf<VirtualGift?>(null) }

    LaunchedEffect(Unit) {
        starsWalletViewModel.refreshOverview(includeAdmin = true, silent = false)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        if (loading || submitting) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val sections = listOf(
                "PAYMENTS" to "UPI Queue (${adminRequests.count { it.status == "PENDING" }})",
                "SHARE" to "Share URLs",
                "PACKAGES" to "Star Packs (${starPackages.size})",
                "GIFTS" to "Gifts & Ledger"
            )
            items(sections, key = { it.first }) { (key, label) ->
                FilterChip(
                    selected = section == key,
                    onClick = { section = key },
                    label = { Text(label) },
                    modifier = Modifier.testTag("admin_stars_subtab_$key")
                )
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            when (section) {
                "SHARE" -> {
                    item {
                        var domain by remember(shareConfig.baseDomain) { mutableStateOf(shareConfig.baseDomain) }
                        var sharingEnabled by remember(shareConfig.sharingEnabled) { mutableStateOf(shareConfig.sharingEnabled) }
                        val normalizedPreview = RuntimeConfigStore.normalizeShareDomain(domain)

                        Card(shape = RoundedCornerShape(16.dp)) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("Share Base URL & Deep Links", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Text(
                                    "All post (/p/{id}) and reel (/r/{id}) share buttons use this domain dynamically without hardcoding URLs.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                OutlinedTextField(
                                    value = domain,
                                    onValueChange = { domain = it },
                                    label = { Text("HTTPS Share Base Domain") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth().testTag("admin_share_domain_input")
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Enable Dynamic Sharing", fontWeight = FontWeight.Medium)
                                    Switch(checked = sharingEnabled, onCheckedChange = { sharingEnabled = it })
                                }
                                Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                                    Column(modifier = Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text("Preview Post Link: $normalizedPreview/p/sample_post", style = MaterialTheme.typography.labelSmall)
                                        Text("Preview Reel Link: $normalizedPreview/r/sample_reel", style = MaterialTheme.typography.labelSmall)
                                        Text(
                                            "Digital Asset Links: Host /.well-known/assetlinks.json with your signing SHA-256 for verified Android App Links.",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MeetBlue
                                        )
                                    }
                                }
                                Button(
                                    onClick = { starsWalletViewModel.saveShareConfig(domain, sharingEnabled) },
                                    enabled = isAdmin && !submitting && domain.isNotBlank(),
                                    modifier = Modifier.testTag("admin_save_share_config")
                                ) { Text("Save Share URL Settings") }
                            }
                        }
                    }
                }

                "PAYMENTS" -> {
                    item {
                        var upiId by remember(paymentSettings.upiId) { mutableStateOf(paymentSettings.upiId) }
                        var payeeName by remember(paymentSettings.payeeName) { mutableStateOf(paymentSettings.payeeName) }
                        var instructions by remember(paymentSettings.instructions) { mutableStateOf(paymentSettings.instructions) }
                        var manualEnabled by remember(paymentSettings.manualUpiEnabled) { mutableStateOf(paymentSettings.manualUpiEnabled) }
                        var allowInApp by remember(paymentSettings.allowManualUpiInApp) { mutableStateOf(paymentSettings.allowManualUpiInApp) }
                        var pickedQrUri by remember { mutableStateOf<Uri?>(null) }

                        val qrPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
                            if (uri != null) pickedQrUri = uri
                        }

                        Card(shape = RoundedCornerShape(16.dp)) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("Manual UPI Payment Configuration", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                OutlinedTextField(
                                    value = upiId,
                                    onValueChange = { upiId = it },
                                    label = { Text("Merchant / Admin UPI ID (e.g. name@upi)") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth().testTag("admin_upi_id_input")
                                )
                                OutlinedTextField(
                                    value = payeeName,
                                    onValueChange = { payeeName = it },
                                    label = { Text("Payee Display Name") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedTextField(
                                    value = instructions,
                                    onValueChange = { instructions = it },
                                    label = { Text("User Payment Instructions") },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    OutlinedButton(onClick = {
                                        qrPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                    }) {
                                        Icon(Icons.Default.QrCode2, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(if (pickedQrUri != null) "New QR Selected ✓" else "Upload UPI QR Image")
                                    }
                                    val previewModel: Any? = pickedQrUri ?: paymentSettings.qrCodeUrl.takeIf { it.isNotBlank() }
                                    if (previewModel != null) {
                                        AsyncImage(
                                            model = previewModel,
                                            contentDescription = "UPI QR Preview",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.size(48.dp).clip(RoundedCornerShape(8.dp))
                                        )
                                    }
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text("Enable Manual UPI System", style = MaterialTheme.typography.bodyMedium)
                                    Switch(checked = manualEnabled, onCheckedChange = { manualEnabled = it })
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Show Manual UPI in Public User App", style = MaterialTheme.typography.bodyMedium)
                                        Text("Keep off for Google Play public builds unless enrolled in India User Choice Billing.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Switch(checked = allowInApp, onCheckedChange = { allowInApp = it })
                                }
                                Button(
                                    onClick = {
                                        starsWalletViewModel.savePaymentSettings(
                                            upiId = upiId,
                                            payeeName = payeeName,
                                            existingQrUrl = paymentSettings.qrCodeUrl,
                                            newQrUri = pickedQrUri,
                                            instructions = instructions,
                                            manualUpiEnabled = manualEnabled,
                                            allowManualUpiInApp = allowInApp
                                        )
                                    },
                                    enabled = isAdmin && !submitting,
                                    modifier = Modifier.testTag("admin_save_upi_settings")
                                ) { Text("Save UPI Settings") }
                            }
                        }
                    }

                    item {
                        Text("Payment Approval Queue (${adminRequests.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                    if (adminRequests.isEmpty()) {
                        item {
                            EmptyStateCard(
                                icon = Icons.Default.VerifiedUser,
                                title = "No Manual Payment Submissions",
                                subtitle = "Pending UPI payment screenshots and UTR verification requests will appear here."
                            )
                        }
                    } else {
                        items(adminRequests.distinctBy { it.requestId }, key = { it.requestId }) { req ->
                            Card(shape = RoundedCornerShape(14.dp)) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text("${req.userName.ifBlank { req.uid }} • ₹${req.amountInr.toInt()}", fontWeight = FontWeight.Bold)
                                            Text("${req.packageTitle.ifBlank { req.packageId }} • +${req.starsCredited} ⭐", style = MaterialTheme.typography.bodySmall, color = MeetBlue)
                                        }
                                        AssistChip(onClick = {}, label = { Text(req.status) })
                                    }
                                    Text("UTR: ${req.utrNumber} • ${formatRelativeTime(req.createdAt)}", style = MaterialTheme.typography.bodySmall)
                                    if (req.note.isNotBlank()) {
                                        Text("Note: ${req.note}", style = MaterialTheme.typography.labelSmall)
                                    }
                                    if (req.proofSignedUrl.isNotBlank()) {
                                        AsyncImage(
                                            model = req.proofSignedUrl,
                                            contentDescription = "Payment Screenshot Proof",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(160.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .clickable { previewProofUrl = req.proofSignedUrl }
                                        )
                                    }
                                    if (req.rejectionReason.isNotBlank()) {
                                        Text("Rejection Reason: ${req.rejectionReason}", style = MaterialTheme.typography.bodySmall, color = LiveCrimson)
                                    }
                                    if (req.status == "PENDING") {
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Button(
                                                onClick = { starsWalletViewModel.approvePaymentRequest(req.requestId) },
                                                enabled = isAdmin && !submitting,
                                                modifier = Modifier.testTag("approve_upi_${req.requestId}")
                                            ) { Text("Approve & Credit") }
                                            OutlinedButton(
                                                onClick = { rejectTarget = req },
                                                enabled = isAdmin && !submitting,
                                                modifier = Modifier.testTag("reject_upi_${req.requestId}")
                                            ) { Text("Reject") }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                "PACKAGES" -> {
                    item {
                        Button(
                            onClick = { showEditPackage = StarPackage(packageId = "pack_${System.currentTimeMillis() / 1000}") },
                            enabled = isAdmin
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Add Star Package")
                        }
                    }
                    items(starPackages.distinctBy { it.packageId }, key = { it.packageId }) { pkg ->
                        Card(shape = RoundedCornerShape(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("${pkg.title} (${if (pkg.active) "Active" else "Paused"})", fontWeight = FontWeight.Bold)
                                    Text("${pkg.starsAmount} + ${pkg.bonusStars} bonus ⭐ • ₹${pkg.priceInr.toInt()}", style = MaterialTheme.typography.bodySmall)
                                }
                                TextButton(onClick = { showEditPackage = pkg }, enabled = isAdmin) { Text("Edit") }
                            }
                        }
                    }
                }

                else -> {
                    item {
                        var adjUid by remember { mutableStateOf("") }
                        var adjDelta by remember { mutableStateOf("50") }
                        var adjReason by remember { mutableStateOf("Promotional bonus") }
                        Card(shape = RoundedCornerShape(16.dp)) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Adjust User Star Balance", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                OutlinedTextField(value = adjUid, onValueChange = { adjUid = it }, label = { Text("Target User UID") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(value = adjDelta, onValueChange = { adjDelta = it }, label = { Text("Delta (+/-)") }, singleLine = true, modifier = Modifier.weight(1f))
                                    OutlinedTextField(value = adjReason, onValueChange = { adjReason = it }, label = { Text("Reason") }, singleLine = true, modifier = Modifier.weight(1.6f))
                                }
                                Button(
                                    onClick = {
                                        val delta = adjDelta.toIntOrNull() ?: 0
                                        if (adjUid.isNotBlank() && delta != 0) {
                                            starsWalletViewModel.adminAdjustStars(adjUid.trim(), delta, adjReason)
                                        }
                                    },
                                    enabled = isAdmin && !submitting && adjUid.isNotBlank() && (adjDelta.toIntOrNull() ?: 0) != 0
                                ) { Text("Apply Adjustment") }
                            }
                        }
                    }

                    item {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Virtual Gifts Catalog (${virtualGifts.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            TextButton(onClick = { showEditGift = VirtualGift(giftId = "gift_${System.currentTimeMillis() / 1000}") }, enabled = isAdmin) {
                                Text("+ New Gift")
                            }
                        }
                    }
                    items(virtualGifts.distinctBy { it.giftId }, key = { it.giftId }) { gift ->
                        Card(shape = RoundedCornerShape(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text(gift.emoji.ifBlank { "🎁" }, style = MaterialTheme.typography.headlineSmall)
                                    Column {
                                        Text("${gift.name} (${if (gift.active) "Active" else "Hidden"})", fontWeight = FontWeight.Bold)
                                        Text("${gift.starCost} ⭐ • ${gift.animationType}", style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                                TextButton(onClick = { showEditGift = gift }, enabled = isAdmin) { Text("Edit") }
                            }
                        }
                    }

                    item { Text("Recent Gift Transactions (${adminGifts.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
                    items(adminGifts.distinctBy { it.transactionId }, key = { it.transactionId }) { tx ->
                        Card(shape = RoundedCornerShape(12.dp)) {
                            ListItem(
                                leadingContent = { Text(tx.giftEmoji, style = MaterialTheme.typography.titleLarge) },
                                headlineContent = { Text("${tx.giftName} (${tx.starCost} ⭐)", fontWeight = FontWeight.SemiBold) },
                                supportingContent = { Text("${tx.senderName.ifBlank { tx.senderUid }} → ${tx.recipientName.ifBlank { tx.recipientUid }} (Reel ${tx.reelId.take(8)})") },
                                trailingContent = { Text(formatRelativeTime(tx.createdAt), style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                }
            }
        }
    }

    previewProofUrl?.let { url ->
        AlertDialog(
            onDismissRequest = { previewProofUrl = null },
            title = { Text("Payment Screenshot Proof") },
            text = {
                AsyncImage(
                    model = url,
                    contentDescription = "Full Proof Preview",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth().heightIn(max = 380.dp)
                )
            },
            confirmButton = { TextButton(onClick = { previewProofUrl = null }) { Text("Close") } }
        )
    }

    rejectTarget?.let { target ->
        var reason by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { rejectTarget = null },
            title = { Text("Reject UTR ${target.utrNumber}") },
            text = {
                OutlinedTextField(
                    value = reason,
                    onValueChange = { reason = it },
                    label = { Text("Rejection reason (visible to user)") },
                    modifier = Modifier.fillMaxWidth().testTag("reject_upi_reason_input")
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        starsWalletViewModel.rejectPaymentRequest(target.requestId, reason)
                        rejectTarget = null
                    },
                    enabled = reason.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = LiveCrimson)
                ) { Text("Confirm Reject") }
            },
            dismissButton = { TextButton(onClick = { rejectTarget = null }) { Text("Cancel") } }
        )
    }

    showEditPackage?.let { existing ->
        var title by remember { mutableStateOf(existing.title) }
        var stars by remember { mutableStateOf(existing.starsAmount.toString()) }
        var bonus by remember { mutableStateOf(existing.bonusStars.toString()) }
        var price by remember { mutableStateOf(existing.priceInr.toInt().toString()) }
        var badge by remember { mutableStateOf(existing.badgeLabel) }
        var active by remember { mutableStateOf(existing.active) }
        AlertDialog(
            onDismissRequest = { showEditPackage = null },
            title = { Text("Star Package") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Title") })
                    OutlinedTextField(value = stars, onValueChange = { stars = it }, label = { Text("Base Stars") })
                    OutlinedTextField(value = bonus, onValueChange = { bonus = it }, label = { Text("Bonus Stars") })
                    OutlinedTextField(value = price, onValueChange = { price = it }, label = { Text("Price (INR)") })
                    OutlinedTextField(value = badge, onValueChange = { badge = it }, label = { Text("Badge Label (optional)") })
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text("Active")
                        Switch(checked = active, onCheckedChange = { active = it })
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        starsWalletViewModel.saveStarPackage(
                            existing.copy(
                                title = title.trim(),
                                starsAmount = (stars.toIntOrNull() ?: 50).coerceAtLeast(1),
                                bonusStars = (bonus.toIntOrNull() ?: 0).coerceAtLeast(0),
                                priceInr = (price.toDoubleOrNull() ?: 49.0).coerceAtLeast(1.0),
                                badgeLabel = badge.trim(),
                                active = active
                            )
                        )
                        showEditPackage = null
                    },
                    enabled = title.isNotBlank()
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showEditPackage = null }) { Text("Cancel") } }
        )
    }

    showEditGift?.let { existing ->
        var name by remember { mutableStateOf(existing.name) }
        var emoji by remember { mutableStateOf(existing.emoji) }
        var cost by remember { mutableStateOf(existing.starCost.toString()) }
        var anim by remember { mutableStateOf(existing.animationType) }
        var active by remember { mutableStateOf(existing.active) }
        AlertDialog(
            onDismissRequest = { showEditGift = null },
            title = { Text("Virtual Gift") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Gift Name") })
                    OutlinedTextField(value = emoji, onValueChange = { emoji = it }, label = { Text("Emoji") })
                    OutlinedTextField(value = cost, onValueChange = { cost = it }, label = { Text("Star Cost") })
                    OutlinedTextField(value = anim, onValueChange = { anim = it }, label = { Text("Animation (FLOAT_UP/PULSE/BURST/CONFETTI/ROCKET)") })
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text("Active")
                        Switch(checked = active, onCheckedChange = { active = it })
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val c = (cost.toIntOrNull() ?: 10).coerceAtLeast(1)
                        starsWalletViewModel.saveVirtualGift(
                            existing.copy(
                                name = name.trim(),
                                emoji = emoji.trim().ifBlank { "🎁" },
                                starCost = c,
                                priceInr = c.toDouble(),
                                animationType = anim.trim().uppercase().ifBlank { "PULSE" },
                                active = active
                            )
                        )
                        showEditGift = null
                    },
                    enabled = name.isNotBlank()
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showEditGift = null }) { Text("Cancel") } }
        )
    }
}
