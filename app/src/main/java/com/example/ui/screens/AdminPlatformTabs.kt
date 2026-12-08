package com.example.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.core.RuntimeConfigStore
import com.example.model.*
import com.example.ui.components.VerificationBadgeIcon
import com.example.ui.theme.MeetBlue
import com.example.viewmodel.PlatformViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun AdminStorageRemoteTab(
    isAdmin: Boolean,
    platformViewModel: PlatformViewModel
) {
    val supaConfig by platformViewModel.supabaseConfig.collectAsStateWithLifecycle()
    val testStatus by platformViewModel.storageTestStatus.collectAsStateWithLifecycle()

    var projectUrl by remember(supaConfig.projectUrl) {
        mutableStateOf(supaConfig.projectUrl.ifBlank { RuntimeConfigStore.effectiveSupabaseUrl() })
    }
    var publishableKey by remember(supaConfig.publishableKey) {
        mutableStateOf(supaConfig.publishableKey.ifBlank { RuntimeConfigStore.effectiveSupabaseKey() })
    }
    var serviceRoleKey by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(shape = RoundedCornerShape(16.dp)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Remote Supabase Storage Control", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Updates are synced remotely via /supabase_config_public without rebuilding the APK. Service Role keys stay server-side only.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    AssistChip(onClick = {}, label = { Text("Health: ${supaConfig.healthStatus}") })
                    OutlinedTextField(
                        value = projectUrl,
                        onValueChange = { projectUrl = it },
                        label = { Text("Supabase Project URL") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("admin_supabase_url_input")
                    )
                    OutlinedTextField(
                        value = publishableKey,
                        onValueChange = { publishableKey = it },
                        label = { Text("Supabase Publishable / Anon Key") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("admin_supabase_key_input")
                    )
                    OutlinedTextField(
                        value = serviceRoleKey,
                        onValueChange = { serviceRoleKey = it },
                        label = { Text("Server Service Role Key (Optional server-only update)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { platformViewModel.testRemoteSupabase(projectUrl, publishableKey) },
                            modifier = Modifier.weight(1f).testTag("admin_supabase_test_button")
                        ) { Text("Test Connection") }
                        Button(
                            onClick = { platformViewModel.saveRemoteSupabaseConfig(projectUrl, publishableKey, serviceRoleKey) },
                            enabled = isAdmin && projectUrl.startsWith("https://") && publishableKey.isNotBlank(),
                            modifier = Modifier.weight(1f).testTag("admin_supabase_save_button")
                        ) { Text("Save & Sync") }
                    }
                    testStatus?.let { st ->
                        Text(
                            text = st.message,
                            color = if (st.connected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun AdminLimitsBuilderTab(
    isAdmin: Boolean,
    platformViewModel: PlatformViewModel
) {
    val globalLimits by platformViewModel.globalLimits.collectAsStateWithLifecycle()
    var selectedTier by remember { mutableStateOf("NORMAL") }
    var targetUid by remember { mutableStateOf("") }
    val current = globalLimits[selectedTier] ?: UsageLimitTier(tier = selectedTier)

    var unlimited by remember(selectedTier, current) { mutableStateOf(current.unlimited) }
    var limitsEnabled by remember(selectedTier, current) { mutableStateOf(current.limitsEnabled) }
    var dailyPosts by remember(selectedTier, current) { mutableStateOf(current.dailyPosts.toString()) }
    var dailyImagePosts by remember(selectedTier, current) { mutableStateOf(current.dailyImagePosts.toString()) }
    var dailyVideoPosts by remember(selectedTier, current) { mutableStateOf(current.dailyVideoPosts.toString()) }
    var dailyReels by remember(selectedTier, current) { mutableStateOf(current.dailyReels.toString()) }
    var dailyStories by remember(selectedTier, current) { mutableStateOf(current.dailyStories.toString()) }
    var maxImagesPerPost by remember(selectedTier, current) { mutableStateOf(current.maxImagesPerPost.toString()) }
    var maxMediaMb by remember(selectedTier, current) { mutableStateOf(current.maxMediaUploadSizeMb.toString()) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(shape = RoundedCornerShape(16.dp)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("User Daily Posting Limits & Limit Builder", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("NORMAL", "VERIFIED", "CREATOR", "PREMIUM", "BUSINESS").forEach { tier ->
                            FilterChip(selected = selectedTier == tier, onClick = { selectedTier = tier }, label = { Text(tier) })
                        }
                    }
                    OutlinedTextField(
                        value = targetUid,
                        onValueChange = { targetUid = it },
                        label = { Text("Optional Specific User UID Override (blank = global tier)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text("Enforce Daily Limits")
                        Switch(checked = limitsEnabled, onCheckedChange = { limitsEnabled = it })
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text("Unlimited Posting Override")
                        Switch(checked = unlimited, onCheckedChange = { unlimited = it })
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = dailyPosts, onValueChange = { dailyPosts = it }, label = { Text("Posts / day") }, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = dailyReels, onValueChange = { dailyReels = it }, label = { Text("Reels / day") }, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = dailyStories, onValueChange = { dailyStories = it }, label = { Text("Stories / day") }, modifier = Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = dailyImagePosts, onValueChange = { dailyImagePosts = it }, label = { Text("Image Posts") }, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = dailyVideoPosts, onValueChange = { dailyVideoPosts = it }, label = { Text("Video Posts") }, modifier = Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = maxImagesPerPost, onValueChange = { maxImagesPerPost = it }, label = { Text("Max Images/Post") }, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = maxMediaMb, onValueChange = { maxMediaMb = it }, label = { Text("Max MB/Upload") }, modifier = Modifier.weight(1f))
                    }
                    Button(
                        onClick = {
                            val updated = current.copy(
                                tier = selectedTier,
                                unlimited = unlimited,
                                limitsEnabled = limitsEnabled,
                                dailyPosts = dailyPosts.toIntOrNull() ?: current.dailyPosts,
                                dailyImagePosts = dailyImagePosts.toIntOrNull() ?: current.dailyImagePosts,
                                dailyVideoPosts = dailyVideoPosts.toIntOrNull() ?: current.dailyVideoPosts,
                                dailyReels = dailyReels.toIntOrNull() ?: current.dailyReels,
                                dailyStories = dailyStories.toIntOrNull() ?: current.dailyStories,
                                maxImagesPerPost = maxImagesPerPost.toIntOrNull() ?: current.maxImagesPerPost,
                                maxMediaUploadSizeMb = maxMediaMb.toIntOrNull() ?: current.maxMediaUploadSizeMb
                            )
                            platformViewModel.saveTierLimit(selectedTier, updated, targetUid.trim().ifBlank { null })
                        },
                        enabled = isAdmin,
                        modifier = Modifier.fillMaxWidth().testTag("admin_save_limits_button")
                    ) { Text("Save Limit Configuration") }
                }
            }
        }
    }
}

@Composable
fun AdminExperienceAndUpdatesTab(
    isAdmin: Boolean,
    platformViewModel: PlatformViewModel
) {
    val splash by platformViewModel.splashConfig.collectAsStateWithLifecycle()
    val onboarding by platformViewModel.onboardingConfig.collectAsStateWithLifecycle()
    val updateCfg by platformViewModel.appUpdateConfig.collectAsStateWithLifecycle()

    var splashName by remember(splash.appName) { mutableStateOf(splash.appName) }
    var splashTagline by remember(splash.tagline) { mutableStateOf(splash.tagline) }
    var splashBgHex by remember(splash.backgroundHex) { mutableStateOf(splash.backgroundHex) }
    var splashAnimType by remember(splash.animationType) { mutableStateOf(splash.animationType) }
    var splashEnabled by remember(splash.enabled) { mutableStateOf(splash.enabled) }

    var onboardingEnabled by remember(onboarding.enabled) { mutableStateOf(onboarding.enabled) }
    var slides by remember(onboarding.slides) { mutableStateOf(onboarding.slides) }

    var verCode by remember(updateCfg.latestVersionCode) { mutableStateOf(updateCfg.latestVersionCode.toString()) }
    var verName by remember(updateCfg.latestVersionName) { mutableStateOf(updateCfg.latestVersionName) }
    var minVerCode by remember(updateCfg.minSupportedVersionCode) { mutableStateOf(updateCfg.minSupportedVersionCode.toString()) }
    var apkUrl by remember(updateCfg.downloadUrl) { mutableStateOf(updateCfg.downloadUrl) }
    var sha256 by remember(updateCfg.sha256Checksum) { mutableStateOf(updateCfg.sha256Checksum) }
    var changelog by remember(updateCfg.changelog) { mutableStateOf(updateCfg.changelog) }
    var forceUpdate by remember(updateCfg.forceUpdate) { mutableStateOf(updateCfg.forceUpdate) }
    var updateEnabled by remember(updateCfg.enabled) { mutableStateOf(updateCfg.enabled) }
    var notifyUsers by remember { mutableStateOf(true) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Remote Splash Control
        item {
            Card(shape = RoundedCornerShape(16.dp)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Remote Splash Screen Control", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text("Enable Animated Splash")
                        Switch(checked = splashEnabled, onCheckedChange = { splashEnabled = it })
                    }
                    OutlinedTextField(value = splashName, onValueChange = { splashName = it }, label = { Text("App Name") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = splashTagline, onValueChange = { splashTagline = it }, label = { Text("Tagline") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = splashBgHex, onValueChange = { splashBgHex = it }, label = { Text("Background Color Hex") }, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("ZOOM", "FADE", "ROTATION", "LOTTIE_PULSE").forEach { anim ->
                            FilterChip(selected = splashAnimType == anim, onClick = { splashAnimType = anim }, label = { Text(anim) })
                        }
                    }
                    Button(
                        onClick = {
                            platformViewModel.saveSplashConfig(
                                splash.copy(
                                    enabled = splashEnabled,
                                    appName = splashName,
                                    tagline = splashTagline,
                                    backgroundHex = splashBgHex,
                                    animationType = splashAnimType
                                )
                            )
                        },
                        enabled = isAdmin,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Save Splash Settings") }
                }
            }
        }

        // Onboarding Editor
        item {
            Card(shape = RoundedCornerShape(16.dp)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Onboarding Slides (${slides.size})", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text("Enable Onboarding Carousel")
                        Switch(checked = onboardingEnabled, onCheckedChange = { onboardingEnabled = it })
                    }
                    slides.forEachIndexed { idx, slide ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = slide.title,
                                onValueChange = { newTitle ->
                                    slides = slides.mapIndexed { i, s -> if (i == idx) s.copy(title = newTitle) else s }
                                },
                                label = { Text("Slide ${idx + 1} Title") },
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = { if (slides.size > 1) slides = slides.filterIndexed { i, _ -> i != idx } }
                            ) { Icon(Icons.Default.Delete, contentDescription = "Remove Slide") }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                slides = slides + OnboardingSlide(
                                    id = "slide_${System.currentTimeMillis()}",
                                    order = slides.size + 1,
                                    title = "New Feature Slide",
                                    description = "Discover more on Meet Social Media."
                                )
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text("Add Slide") }
                        Button(
                            onClick = {
                                platformViewModel.saveOnboardingConfig(
                                    onboarding.copy(enabled = onboardingEnabled, slides = slides)
                                )
                            },
                            enabled = isAdmin,
                            modifier = Modifier.weight(1f)
                        ) { Text("Save Onboarding") }
                    }
                }
            }
        }

        // App Update Control
        item {
            Card(shape = RoundedCornerShape(16.dp)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Remote App Update & Version Control", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text("Enable Remote Update Prompt")
                        Switch(checked = updateEnabled, onCheckedChange = { updateEnabled = it })
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text("Force Mandatory Update")
                        Switch(checked = forceUpdate, onCheckedChange = { forceUpdate = it })
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = verCode, onValueChange = { verCode = it }, label = { Text("Version Code") }, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = verName, onValueChange = { verName = it }, label = { Text("Version Name") }, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = minVerCode, onValueChange = { minVerCode = it }, label = { Text("Min Supported") }, modifier = Modifier.weight(1f))
                    }
                    OutlinedTextField(value = apkUrl, onValueChange = { apkUrl = it }, label = { Text("HTTPS Signed APK Download URL") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = sha256, onValueChange = { sha256 = it }, label = { Text("SHA-256 Checksum (Recommended)") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = changelog, onValueChange = { changelog = it }, label = { Text("What's New / Changelog") }, minLines = 2, modifier = Modifier.fillMaxWidth())
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = notifyUsers, onCheckedChange = { notifyUsers = it })
                        Text("Send FCM Push Notification to Users", style = MaterialTheme.typography.bodySmall)
                    }
                    Button(
                        onClick = {
                            platformViewModel.publishAppUpdate(
                                updateCfg.copy(
                                    enabled = updateEnabled,
                                    latestVersionCode = verCode.toIntOrNull() ?: 1,
                                    latestVersionName = verName,
                                    minSupportedVersionCode = minVerCode.toIntOrNull() ?: 1,
                                    forceUpdate = forceUpdate,
                                    downloadUrl = apkUrl.trim(),
                                    sha256Checksum = sha256.trim(),
                                    changelog = changelog.trim()
                                ),
                                notifyUsers = notifyUsers
                            )
                        },
                        enabled = isAdmin && apkUrl.startsWith("https://"),
                        modifier = Modifier.fillMaxWidth().testTag("admin_publish_update_button")
                    ) { Text("Publish App Update") }
                }
            }
        }
    }
}

@Composable
fun AdminKycAndBadgesTab(
    isAdmin: Boolean,
    platformViewModel: PlatformViewModel
) {
    val applications by platformViewModel.allKycApplications.collectAsStateWithLifecycle()
    val signedPreviews = remember { mutableStateMapOf<String, String>() }
    var reviewNote by remember { mutableStateOf("") }
    var chosenBadges by remember { mutableStateOf<Map<String, VerificationBadgeType>>(emptyMap()) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (applications.isEmpty()) {
            item {
                Card(shape = RoundedCornerShape(14.dp)) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("No KYC Applications Yet", fontWeight = FontWeight.Bold)
                        Text("5-step identity verification requests will appear here with private signed document previews.", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        } else {
            items(applications, key = { it.uid }) { app ->
                val activeBadge = chosenBadges[app.uid]
                    ?: VerificationBadgeType.fromRaw(app.requestedBadgeType, false)
                        .takeIf { it != VerificationBadgeType.NONE }
                    ?: VerificationBadgeType.BLUE
                Card(shape = RoundedCornerShape(16.dp)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(app.legalFullName.ifBlank { app.publicProfileName }, fontWeight = FontWeight.Bold)
                                Text("${app.country} • DOB: ${app.dateOfBirth} • ${app.documentType}", style = MaterialTheme.typography.bodySmall)
                            }
                            AssistChip(onClick = {}, label = { Text(app.status) })
                        }

                        if (app.documentFrontPath.isNotBlank() || app.selfiePath.isNotBlank()) {
                            LaunchedEffect(app.uid, app.documentFrontPath, app.selfiePath) {
                                if (app.documentFrontPath.isNotBlank() && !signedPreviews.containsKey("${app.uid}_doc")) {
                                    platformViewModel.getSignedKycPreviewUrl(app.documentFrontPath)?.let {
                                        signedPreviews["${app.uid}_doc"] = it
                                    }
                                }
                                if (app.selfiePath.isNotBlank() && !signedPreviews.containsKey("${app.uid}_selfie")) {
                                    platformViewModel.getSignedKycPreviewUrl(app.selfiePath)?.let {
                                        signedPreviews["${app.uid}_selfie"] = it
                                    }
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                signedPreviews["${app.uid}_doc"]?.let { url ->
                                    AsyncImage(
                                        model = url,
                                        contentDescription = "Private ID Doc",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.weight(1f).height(110.dp).clip(RoundedCornerShape(10.dp))
                                    )
                                }
                                signedPreviews["${app.uid}_selfie"]?.let { url ->
                                    AsyncImage(
                                        model = url,
                                        contentDescription = "Live Selfie",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.weight(1f).height(110.dp).clip(RoundedCornerShape(10.dp))
                                    )
                                }
                            }
                        }

                        Text("Assign Badge Type:", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(
                                VerificationBadgeType.BLUE,
                                VerificationBadgeType.GOLD,
                                VerificationBadgeType.BUSINESS,
                                VerificationBadgeType.OFFICIAL
                            ).forEach { badge ->
                                FilterChip(
                                    selected = activeBadge == badge,
                                    onClick = { chosenBadges = chosenBadges + (app.uid to badge) },
                                    leadingIcon = { VerificationBadgeIcon(badgeType = badge, size = 15.dp) },
                                    label = { Text(badge.name) }
                                )
                            }
                        }
                        OutlinedTextField(
                            value = reviewNote,
                            onValueChange = { reviewNote = it },
                            label = { Text("Decision Reason / Feedback") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Button(
                                onClick = { platformViewModel.reviewKycApplication(app.uid, "APPROVE", activeBadge, reviewNote) },
                                enabled = isAdmin,
                                modifier = Modifier.weight(1f)
                            ) { Text("Approve") }
                            OutlinedButton(
                                onClick = { platformViewModel.reviewKycApplication(app.uid, "REQUEST_ADDITIONAL_INFO", activeBadge, reviewNote) },
                                enabled = isAdmin,
                                modifier = Modifier.weight(1f)
                            ) { Text("More Info") }
                            OutlinedButton(
                                onClick = { platformViewModel.reviewKycApplication(app.uid, "REJECT", activeBadge, reviewNote) },
                                enabled = isAdmin,
                                modifier = Modifier.weight(1f)
                            ) { Text("Reject") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AdminNoticesAndSponsoredTab(
    isAdmin: Boolean,
    platformViewModel: PlatformViewModel
) {
    val notices by platformViewModel.adminNotices.collectAsStateWithLifecycle()
    val sponsored by platformViewModel.sponsoredPosts.collectAsStateWithLifecycle()

    var nTitle by remember { mutableStateOf("") }
    var nMsg by remember { mutableStateOf("") }
    var nCat by remember { mutableStateOf("ANNOUNCEMENT") }
    var nPinned by remember { mutableStateOf(false) }

    var sName by remember { mutableStateOf("") }
    var sTitle by remember { mutableStateOf("") }
    var sBody by remember { mutableStateOf("") }
    var sMedia by remember { mutableStateOf("") }
    var sLink by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(shape = RoundedCornerShape(16.dp)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Publish Admin Notice + FCM Alert", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                    OutlinedTextField(value = nTitle, onValueChange = { nTitle = it }, label = { Text("Notice Title") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = nMsg, onValueChange = { nMsg = it }, label = { Text("Message") }, minLines = 2, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("ANNOUNCEMENT", "UPDATE", "MAINTENANCE", "SECURITY").forEach { c ->
                            FilterChip(selected = nCat == c, onClick = { nCat = c }, label = { Text(c) })
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = nPinned, onCheckedChange = { nPinned = it })
                        Text("Pin at top of Home Feed")
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                platformViewModel.saveAdminNotice(
                                    AdminNoticeItem(title = nTitle.trim(), message = nMsg.trim(), category = nCat, pinned = nPinned, enabled = true)
                                )
                                nTitle = ""; nMsg = ""
                            },
                            enabled = isAdmin && nTitle.isNotBlank(),
                            modifier = Modifier.weight(1f)
                        ) { Text("Post Notice") }
                        OutlinedButton(
                            onClick = {
                                platformViewModel.broadcastFcmNotice(nTitle.trim(), nMsg.trim(), "ADMIN_ANNOUNCEMENT")
                            },
                            enabled = isAdmin && nTitle.isNotBlank() && nMsg.isNotBlank(),
                            modifier = Modifier.weight(1f)
                        ) { Text("Broadcast FCM") }
                    }
                }
            }
        }

        items(notices, key = { it.noticeId }) { n ->
            Card(shape = RoundedCornerShape(12.dp)) {
                Row(modifier = Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("${n.title} (${n.category})", fontWeight = FontWeight.Bold)
                        Text("Impressions: ${n.impressions}", style = MaterialTheme.typography.bodySmall)
                    }
                    IconButton(onClick = { platformViewModel.deleteAdminNotice(n.noticeId) }, enabled = isAdmin) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete notice")
                    }
                }
            }
        }

        item {
            Card(shape = RoundedCornerShape(16.dp)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Create Sponsored Feed Post", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                    OutlinedTextField(value = sName, onValueChange = { sName = it }, label = { Text("Sponsor / Brand Name") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = sTitle, onValueChange = { sTitle = it }, label = { Text("Headline") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = sBody, onValueChange = { sBody = it }, label = { Text("Sponsored Copy") }, minLines = 2, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = sMedia, onValueChange = { sMedia = it }, label = { Text("Media Image URL (Optional)") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = sLink, onValueChange = { sLink = it }, label = { Text("CTA Destination URL (Optional)") }, modifier = Modifier.fillMaxWidth())
                    Button(
                        onClick = {
                            platformViewModel.saveSponsoredPost(
                                SponsoredPostItem(
                                    sponsorName = sName.trim(),
                                    title = sTitle.trim(),
                                    body = sBody.trim(),
                                    mediaUrl = sMedia.trim(),
                                    destinationUrl = sLink.trim(),
                                    active = true
                                )
                            )
                            sName = ""; sTitle = ""; sBody = ""; sMedia = ""; sLink = ""
                        },
                        enabled = isAdmin && sName.isNotBlank() && sTitle.isNotBlank(),
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Publish Sponsored Post") }
                }
            }
        }

        items(sponsored, key = { it.sponsoredId }) { sp ->
            Card(shape = RoundedCornerShape(12.dp)) {
                Row(modifier = Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("${sp.sponsorName}: ${sp.title}", fontWeight = FontWeight.Bold)
                        Text("Impressions: ${sp.impressions} • Clicks: ${sp.clicks}", style = MaterialTheme.typography.bodySmall)
                    }
                    IconButton(onClick = { platformViewModel.deleteSponsoredPost(sp.sponsoredId) }, enabled = isAdmin) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete sponsored post")
                    }
                }
            }
        }
    }
}

@Composable
fun AdminPushAndHealthTab(
    isAdmin: Boolean,
    platformViewModel: PlatformViewModel
) {
    val pushCfg by platformViewModel.pushProviderConfig.collectAsStateWithLifecycle()
    val pushLogs by platformViewModel.pushDeliveryLogs.collectAsStateWithLifecycle()
    val edgePushLoaded by platformViewModel.edgePushLoaded.collectAsStateWithLifecycle()
    val pushLoading by platformViewModel.pushLoading.collectAsStateWithLifecycle()
    val pushSaving by platformViewModel.pushSaving.collectAsStateWithLifecycle()
    val pushTesting by platformViewModel.pushTesting.collectAsStateWithLifecycle()
    val pushFeedback by platformViewModel.pushFeedback.collectAsStateWithLifecycle()
    val reelRules by platformViewModel.reelViewSettings.collectAsStateWithLifecycle()
    val crashes by platformViewModel.crashReports.collectAsStateWithLifecycle()
    val metrics by platformViewModel.performanceMetrics.collectAsStateWithLifecycle()

    LaunchedEffect(isAdmin) {
        if (isAdmin) {
            platformViewModel.loadPushProviderState()
        }
    }

    var activeProvider by remember(pushCfg.activeProvider) {
        mutableStateOf(if (pushCfg.activeProvider == "ONESIGNAL") "ONESIGNAL" else "FIREBASE")
    }
    var oneSignalAppId by remember(pushCfg.oneSignalAppId) {
        mutableStateOf(pushCfg.oneSignalAppId)
    }
    var oneSignalRestKey by remember { mutableStateOf("") }
    var revealRestKey by remember { mutableStateOf(false) }

    var minWatchMsText by remember(reelRules.minWatchMs) { mutableStateOf(reelRules.minWatchMs.toString()) }
    var cooldownHoursText by remember(reelRules.cooldownHours) { mutableStateOf(reelRules.cooldownHours.toString()) }
    var rateLimitText by remember(reelRules.rateLimitPerMinute) { mutableStateOf(reelRules.rateLimitPerMinute.toString()) }

    val timeFmt = remember { SimpleDateFormat("MMM dd, HH:mm:ss", Locale.getDefault()) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().imePadding(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(shape = RoundedCornerShape(16.dp)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Push Notification Provider", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                        IconButton(
                            onClick = { platformViewModel.loadPushProviderState() },
                            enabled = isAdmin && !pushLoading && !pushSaving && !pushTesting
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = "Refresh Push Config")
                        }
                    }

                    if (pushLoading) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }

                    Text(
                        "Mutually exclusive push routing: Firebase FCM and OneSignal cannot run together. All secret keys are stored securely in Supabase Secrets.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AssistChip(
                            onClick = {},
                            label = {
                                Text(
                                    if (pushCfg.activeProvider == "ONESIGNAL") "Active: OneSignal" else "Active: Firebase FCM"
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    Icons.Default.NotificationsActive,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        )
                        AssistChip(
                            onClick = {},
                            label = {
                                val keyStatusLabel = when {
                                    pushLoading -> "REST Key: Checking..."
                                    !edgePushLoaded -> "REST Key: Edge Offline"
                                    pushCfg.hasOneSignalSecret -> {
                                        val src = if (pushCfg.oneSignalSecretSource == "SUPABASE_SECRET") "Secret" else "Vault"
                                        "REST Key: Configured ($src)"
                                    }
                                    else -> "REST Key: Not Set"
                                }
                                Text(keyStatusLabel)
                            }
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = activeProvider == "FIREBASE",
                            onClick = { activeProvider = "FIREBASE" },
                            enabled = !pushSaving && !pushTesting,
                            label = { Text("Firebase FCM") },
                            modifier = Modifier.testTag("push_provider_firebase_chip")
                        )
                        FilterChip(
                            selected = activeProvider == "ONESIGNAL",
                            onClick = { activeProvider = "ONESIGNAL" },
                            enabled = !pushSaving && !pushTesting,
                            label = { Text("OneSignal") },
                            modifier = Modifier.testTag("push_provider_onesignal_chip")
                        )
                    }

                    OutlinedTextField(
                        value = oneSignalAppId,
                        onValueChange = { oneSignalAppId = it },
                        label = { Text("OneSignal App ID") },
                        singleLine = true,
                        enabled = !pushSaving && !pushTesting,
                        modifier = Modifier.fillMaxWidth().testTag("onesignal_app_id_input")
                    )

                    OutlinedTextField(
                        value = oneSignalRestKey,
                        onValueChange = { oneSignalRestKey = it },
                        label = {
                            Text(
                                if (pushCfg.hasOneSignalSecret) {
                                    "Rotate OneSignal REST API Key (Optional)"
                                } else {
                                    "OneSignal REST API Key (Supabase Secret)"
                                }
                            )
                        },
                        singleLine = true,
                        enabled = !pushSaving && !pushTesting,
                        visualTransformation = if (revealRestKey) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        trailingIcon = {
                            IconButton(onClick = { revealRestKey = !revealRestKey }) {
                                Icon(
                                    imageVector = if (revealRestKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = if (revealRestKey) "Hide REST key" else "Show REST key"
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth().testTag("onesignal_rest_key_input")
                    )

                    if (edgePushLoaded && pushCfg.hasOneSignalSecret) {
                        Text(
                            "OneSignal REST API Key is already stored securely on the backend (${if (pushCfg.oneSignalSecretSource == "SUPABASE_SECRET") "Supabase Secret" else "Server Vault"}). Leave blank to keep it unchanged.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    } else if (edgePushLoaded && activeProvider == "ONESIGNAL" && oneSignalRestKey.isBlank()) {
                        Text(
                            "Provide a OneSignal REST API Key (stored server-side via Supabase Secrets) before saving OneSignal.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    pushFeedback?.let { fb ->
                        Card(
                            shape = RoundedCornerShape(10.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = if (fb.isError) {
                                    MaterialTheme.colorScheme.errorContainer
                                } else {
                                    MaterialTheme.colorScheme.primaryContainer
                                }
                            )
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(10.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = if (fb.isError) Icons.Default.ErrorOutline else Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    tint = if (fb.isError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                Text(
                                    text = fb.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (fb.isError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }

                    val canSave = isAdmin && !pushSaving && !pushTesting &&
                        (activeProvider == "FIREBASE" || oneSignalAppId.isNotBlank())

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                platformViewModel.savePushProviderConfig(
                                    activeProvider = activeProvider,
                                    oneSignalAppId = oneSignalAppId,
                                    oneSignalRestApiKey = oneSignalRestKey,
                                    onConfirmed = { oneSignalRestKey = "" }
                                )
                            },
                            enabled = canSave,
                            modifier = Modifier.weight(1f).testTag("save_push_provider_button")
                        ) {
                            if (pushSaving) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("Saving...")
                            } else {
                                Text("Save Provider")
                            }
                        }
                        OutlinedButton(
                            onClick = { platformViewModel.sendTestPushNotification() },
                            enabled = isAdmin && !pushSaving && !pushTesting,
                            modifier = Modifier.weight(1f).testTag("send_test_push_button")
                        ) {
                            if (pushTesting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("Sending...")
                            } else {
                                Text("Test Push")
                            }
                        }
                    }
                }
            }
        }

        item {
            Card(shape = RoundedCornerShape(16.dp)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Reel View Anti-Spam Validation", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = minWatchMsText,
                            onValueChange = { minWatchMsText = it.filter { c -> c.isDigit() } },
                            label = { Text("Min Watch (ms)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = cooldownHoursText,
                            onValueChange = { cooldownHoursText = it.filter { c -> c.isDigit() } },
                            label = { Text("Cooldown (hrs)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = rateLimitText,
                            onValueChange = { rateLimitText = it.filter { c -> c.isDigit() } },
                            label = { Text("Max / min") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Button(
                        onClick = {
                            platformViewModel.saveReelViewSettings(
                                minWatchMs = minWatchMsText.toLongOrNull() ?: 3000L,
                                cooldownHours = cooldownHoursText.toIntOrNull() ?: 12,
                                rateLimitPerMinute = rateLimitText.toIntOrNull() ?: 20
                            )
                        },
                        enabled = isAdmin,
                        modifier = Modifier.fillMaxWidth().testTag("save_reel_view_rules_button")
                    ) { Text("Save Reel View Rules") }
                }
            }
        }

        item {
            Text("Recent Push Delivery Logs (${pushLogs.size})", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
        }
        if (pushLogs.isEmpty()) {
            item { Text("No push delivery attempts recorded yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        } else {
            items(pushLogs.take(20), key = { it.id.ifBlank { "${it.provider}_${it.createdAt}_${it.status}" } }) { log ->
                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = if (log.status == "ERROR") {
                        CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f))
                    } else {
                        CardDefaults.cardColors()
                    }
                ) {
                    Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "${log.provider} • ${log.type} • ${log.status}",
                                fontWeight = FontWeight.SemiBold,
                                style = MaterialTheme.typography.labelLarge
                            )
                            if (log.createdAt > 0L) {
                                Text(
                                    timeFmt.format(Date(log.createdAt)),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        if (log.title.isNotBlank() || log.deliveredCount > 0 || log.failedCount > 0) {
                            Text(
                                buildString {
                                    if (log.title.isNotBlank()) append("${log.title} • ")
                                    append("Delivered: ${log.deliveredCount}, Failed: ${log.failedCount}")
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (log.error.isNotBlank()) {
                            Text(log.error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }

        item {
            Text("Client Crash & Performance Telemetry (${crashes.size} crashes / ${metrics.size} events)", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
        }
        if (crashes.isEmpty() && metrics.isEmpty()) {
            item { Text("No client crashes or slow operations reported.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        } else {
            items(crashes.take(10), key = { it.crashId.ifBlank { "crash_${it.createdAt}" } }) { cr ->
                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
                ) {
                    Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("${cr.exceptionType} (${cr.screen})", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
                        Text(cr.message, style = MaterialTheme.typography.bodySmall)
                        Text("v${cr.appVersion} • ${cr.deviceModel}", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            items(metrics.take(15), key = { it.eventId.ifBlank { "metric_${it.createdAt}_${it.name}" } }) { m ->
                Card(shape = RoundedCornerShape(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${m.category}: ${m.name}", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelLarge)
                            if (m.detail.isNotBlank()) Text(m.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        AssistChip(onClick = {}, label = { Text("${m.durationMs}ms${if (m.success) "" else " ERR"}") })
                    }
                }
            }
        }
    }
}
