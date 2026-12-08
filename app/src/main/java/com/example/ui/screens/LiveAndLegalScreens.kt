package com.example.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import com.example.ui.components.UserAvatar
import com.example.ui.theme.LiveCrimson
import com.example.viewmodel.MeetViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MenuScreen(
    viewModel: MeetViewModel,
    darkMode: Boolean,
    onOpenProfile: () -> Unit,
    onOpenGroups: () -> Unit,
    onOpenPages: () -> Unit,
    onOpenBusiness: () -> Unit,
    onOpenEvents: () -> Unit,
    onOpenDiscovery: () -> Unit,
    onOpenCreatorStudio: () -> Unit,
    onOpenStarsWallet: () -> Unit = {},
    onOpenAdsManager: () -> Unit,
    onOpenAdmin: () -> Unit,
    onOpenLegal: () -> Unit,
    onSignOut: () -> Unit
) {
    val myProfile by viewModel.myProfile.collectAsStateWithLifecycle()
    val adsConsent by viewModel.personalizedAdsConsent.collectAsStateWithLifecycle()
    val isAdmin by viewModel.isAdmin.collectAsStateWithLifecycle()
    val supabaseConnection by viewModel.supabaseConnection.collectAsStateWithLifecycle()
    var showDeleteConfirm by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Text("Menu", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        }
        item {
            Card(onClick = onOpenProfile, shape = RoundedCornerShape(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    UserAvatar(myProfile?.avatarUrl.orEmpty(), myProfile?.fullName ?: "Meet User", size = 50.dp, isOnline = true)
                    Column {
                        com.example.ui.components.VerifiedUserName(
                            name = myProfile?.fullName ?: "Your Profile",
                            verified = myProfile?.verified == true
                        )
                        Text("View timeline, photos, badge & edit profile", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        if (isAdmin) {
            item {
                Card(
                    onClick = onOpenAdmin,
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                ) {
                    MenuRowItem(
                        Icons.Default.AdminPanelSettings,
                        "Admin & Verification Badge Console",
                        "Approve verified badges, monetization rules, monitoring & Supabase",
                        onOpenAdmin
                    )
                }
            }
        }

        item {
            Card(shape = RoundedCornerShape(16.dp)) {
                Column {
                    MenuRowItem(Icons.Default.Star, "Stars Wallet & UPI Top-Up", "Manage Star balance, buy packs & track gift history", onOpenStarsWallet)
                    HorizontalDivider()
                    MenuRowItem(Icons.Default.MonetizationOn, "Creator Monetization Studio", "Earnings, eligibility rules & UPI/Bank payouts", onOpenCreatorStudio)
                    HorizontalDivider()
                    MenuRowItem(Icons.Default.Campaign, "Ads Manager", "Create & monitor promoted campaigns", onOpenAdsManager)
                    HorizontalDivider()
                    MenuRowItem(Icons.Default.BusinessCenter, "Business Suite", "Storefront, product catalog, reviews & leads", onOpenBusiness)
                    HorizontalDivider()
                    MenuRowItem(Icons.Default.Event, "Events", "Upcoming events, RSVPs & discussions", onOpenEvents)
                    HorizontalDivider()
                    MenuRowItem(Icons.Default.Store, "Marketplace, Jobs & Memories", "Buy/sell, job board, fundraisers & activity log", onOpenDiscovery)
                    HorizontalDivider()
                    MenuRowItem(Icons.Default.Groups, "Groups & Communities", "Join or create interest groups", onOpenGroups)
                    HorizontalDivider()
                    MenuRowItem(Icons.Default.Flag, "Pages & Creators", "Manage pages, roles & insights", onOpenPages)
                }
            }
        }

        item {
            Card(shape = RoundedCornerShape(16.dp)) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Dark Mode", fontWeight = FontWeight.Medium)
                        Switch(checked = darkMode, onCheckedChange = { viewModel.setDarkMode(it) }, modifier = Modifier.testTag("dark_mode_switch"))
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Personalized Ads Consent", fontWeight = FontWeight.Medium)
                        Switch(checked = adsConsent, onCheckedChange = { viewModel.setPersonalizedAdsConsent(it) })
                    }
                    HorizontalDivider()
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Supabase Media Storage", fontWeight = FontWeight.Medium)
                            Text(
                                text = supabaseConnection?.message ?: if (FirebaseProvider.isSupabaseConfigured()) "Configured — tap Test to verify" else "Not configured in Secrets",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (supabaseConnection?.connected == false) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(onClick = { viewModel.checkSupabaseConnection() }, modifier = Modifier.testTag("menu_test_supabase_button")) {
                            Text("Test")
                        }
                    }
                }
            }
        }

        item {
            Card(shape = RoundedCornerShape(16.dp)) {
                Column {
                    MenuRowItem(Icons.Default.Policy, "Legal, Privacy & Policies", "Terms, Privacy, Copyright & Monetization Terms", onOpenLegal)
                    HorizontalDivider()
                    MenuRowItem(Icons.Default.DeleteForever, "Delete Account", "Permanently remove profile and data", { showDeleteConfirm = true })
                }
            }
        }

        item {
            Button(
                onClick = onSignOut,
                modifier = Modifier.fillMaxWidth().height(50.dp).testTag("sign_out_button"),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.surfaceVariant, contentColor = MaterialTheme.colorScheme.onSurface),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(Icons.Default.Logout, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Log Out", fontWeight = FontWeight.Bold)
            }
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete Account?") },
            text = { Text("This removes your Meet Social profile and private records permanently.") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = LiveCrimson),
                    onClick = {
                        showDeleteConfirm = false
                        viewModel.deleteAccount(onSignOut)
                    }
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun MenuRowItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    ListItem(
        leadingContent = { Icon(icon, contentDescription = title, tint = MaterialTheme.colorScheme.primary) },
        headlineContent = { Text(title, fontWeight = FontWeight.SemiBold) },
        supportingContent = { Text(subtitle, style = MaterialTheme.typography.bodySmall) },
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LegalComplianceScreen(onBack: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Legal & Compliance", fontWeight = FontWeight.Bold) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            LegalSection("Privacy Policy", "Meet Social Media isolates private PII (email, phone, consent flags) with owner-only security rules. Media files uploaded to Supabase Storage obey path-prefix access control.")
            LegalSection("Terms of Service & Community Guidelines", "Users must publish original, lawful content. Harassment, spam, impersonation, and unauthorized scraping are prohibited and subject to suspension or permanent ban.")
            LegalSection("Copyright & Content Reporting", "Use the Report option on any post, reel, or profile to flag copyright infringement or policy violations for Admin review.")
            LegalSection("Advertising & Payment Disclosures", "Promoted posts display a Sponsored label. Payments are processed via verified server-side Razorpay orders; card numbers are never stored by Meet Social Media.")
            LegalSection("Creator Monetization Terms", "Creator payouts require verified eligibility thresholds and admin payout approval. Ad revenue is credited strictly from verified ad network server callbacks.")
            LegalSection("Account & Data Deletion", "You can permanently delete your account anytime from Menu -> Delete Account.")
        }
    }
}

@Composable
private fun LegalSection(title: String, body: String) {
    Card(shape = RoundedCornerShape(14.dp)) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
