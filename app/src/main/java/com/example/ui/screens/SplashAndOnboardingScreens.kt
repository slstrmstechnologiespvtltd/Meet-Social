package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.R
import com.example.model.OnboardingConfig
import com.example.model.OnboardingSlide
import com.example.model.SplashConfig
import com.example.model.UserProfile
import com.example.ui.components.UserAvatar
import com.example.ui.components.calculateProfileCompletionPercent
import com.example.ui.theme.MeetBlue
import com.example.viewmodel.MeetViewModel
import com.example.viewmodel.PlatformViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal fun parseColorSafe(hex: String, fallback: Color): Color {
    return try {
        val clean = hex.trim().removePrefix("#")
        val value = when (clean.length) {
            6 -> ("FF$clean").toLong(16)
            8 -> clean.toLong(16)
            else -> return fallback
        }
        Color(value)
    } catch (_: Exception) {
        fallback
    }
}

@Composable
fun RemoteAnimatedSplashScreen(
    config: SplashConfig,
    onFinished: () -> Unit
) {
    LaunchedEffect(config.enabled, config.minDurationMs) {
        if (!config.enabled) {
            onFinished()
        } else {
            delay(config.minDurationMs.coerceIn(700L, 4000L))
            onFinished()
        }
    }

    val startColor = parseColorSafe(config.backgroundHex, Color(0xFF0A192F))
    val endColor = parseColorSafe(config.gradientEndHex, MeetBlue)
    val speed = config.animationSpeed.coerceIn(0.5f, 2.5f)
    val durationMs = (950 / speed).toInt().coerceIn(350, 1800)

    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { visible = true }

    val animScale by animateFloatAsState(
        targetValue = when {
            !config.animationEnabled -> 1f
            !visible && (config.animationType == "ZOOM" || config.animationType == "SCALE") -> 0.55f
            else -> 1f
        },
        animationSpec = spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMediumLow),
        label = "splash_scale"
    )
    val animAlpha by animateFloatAsState(
        targetValue = if (!config.animationEnabled || visible) 1f else 0f,
        animationSpec = tween(durationMs),
        label = "splash_alpha"
    )
    val infinite = rememberInfiniteTransition(label = "splash_infinite")
    val pulse by infinite.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.07f,
        animationSpec = infiniteRepeatable(tween(durationMs, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "splash_pulse"
    )
    val rotation by infinite.animateFloat(
        initialValue = -8f,
        targetValue = 8f,
        animationSpec = infiniteRepeatable(tween(durationMs * 2, easing = LinearEasing), RepeatMode.Reverse),
        label = "splash_rot"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.linearGradient(listOf(startColor, endColor))),
        contentAlignment = Alignment.Center
    ) {
        if (config.backgroundImageUrl.isNotBlank()) {
            AsyncImage(
                model = config.backgroundImageUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().alpha(0.28f)
            )
        }

        // Decorative canvas rings
        Canvas(modifier = Modifier.fillMaxSize()) {
            val radius = size.minDimension * 0.36f * (if (config.animationEnabled) pulse else 1f)
            drawCircle(
                color = Color.White.copy(alpha = 0.08f),
                radius = radius,
                center = Offset(size.width / 2f, size.height / 2f - 40f)
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.05f),
                radius = radius * 1.38f,
                center = Offset(size.width / 2f, size.height / 2f - 40f)
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(32.dp)
                .alpha(animAlpha),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            val emblemModifier = Modifier
                .size(104.dp)
                .scale(
                    if (config.animationEnabled && config.animationType == "LOTTIE_PULSE") animScale * pulse
                    else animScale
                )
                .rotate(if (config.animationEnabled && config.animationType == "ROTATION") rotation else 0f)
                .clip(RoundedCornerShape(28.dp))
                .background(Color.White.copy(alpha = 0.16f))

            Box(modifier = emblemModifier, contentAlignment = Alignment.Center) {
                if (config.logoUrl.isNotBlank()) {
                    AsyncImage(
                        model = config.logoUrl,
                        contentDescription = config.appName,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(28.dp))
                    )
                } else {
                    Image(
                        painter = painterResource(id = R.drawable.img_meet_logo),
                        contentDescription = config.appName.ifBlank { "Meet Social Media logo" },
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(28.dp))
                    )
                }
            }

            Text(
                text = config.appName.ifBlank { "Meet Social Media" },
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.ExtraBold,
                color = Color.White,
                textAlign = TextAlign.Center
            )

            if (config.tagline.isNotBlank()) {
                Text(
                    text = config.tagline,
                    style = MaterialTheme.typography.bodyLarge,
                    color = Color.White.copy(alpha = 0.85f),
                    textAlign = TextAlign.Center
                )
            }

            if (config.showLoadingIndicator) {
                Spacer(Modifier.height(12.dp))
                CircularProgressIndicator(
                    color = Color.White,
                    strokeWidth = 3.dp,
                    modifier = Modifier.size(28.dp)
                )
            }
        }
    }
}

@Composable
fun OnboardingCarouselScreen(
    config: OnboardingConfig,
    onFinish: () -> Unit
) {
    val slides = remember(config) {
        config.slides.sortedBy { it.order }.ifEmpty { com.example.model.defaultOnboardingSlides() }
    }
    val pagerState = rememberPagerState(pageCount = { slides.size })
    val scope = rememberCoroutineScope()

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${pagerState.currentPage + 1} of ${slides.size}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                TextButton(
                    onClick = onFinish,
                    modifier = Modifier.testTag("onboarding_skip_button")
                ) {
                    Text("Skip")
                }
            }

            HorizontalPager(
                state = pagerState,
                modifier = Modifier.weight(1f).fillMaxWidth()
            ) { page ->
                OnboardingSlideCard(slide = slides[page], isCurrent = pagerState.currentPage == page)
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    slides.forEachIndexed { idx, s ->
                        val active = pagerState.currentPage == idx
                        val accent = parseColorSafe(s.accentHex, MeetBlue)
                        Box(
                            modifier = Modifier
                                .height(8.dp)
                                .width(if (active) 28.dp else 8.dp)
                                .clip(CircleShape)
                                .background(
                                    if (active) accent
                                    else MaterialTheme.colorScheme.outlineVariant
                                )
                        )
                    }
                }

                val isLast = pagerState.currentPage >= slides.lastIndex
                Button(
                    onClick = {
                        if (isLast) onFinish()
                        else scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag(if (isLast) "onboarding_get_started_button" else "onboarding_next_button")
                ) {
                    Text(
                        text = if (isLast) "Get Started" else "Next",
                        fontWeight = FontWeight.Bold
                    )
                    if (!isLast) {
                        Spacer(Modifier.width(8.dp))
                        Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null)
                    }
                }
            }
        }
    }
}

@Composable
private fun OnboardingSlideCard(slide: OnboardingSlide, isCurrent: Boolean) {
    val accent = parseColorSafe(slide.accentHex, MeetBlue)
    val scale by animateFloatAsState(
        targetValue = if (isCurrent) 1f else 0.9f,
        animationSpec = spring(dampingRatio = 0.72f),
        label = "slide_scale"
    )
    val icon = when (slide.iconKey.uppercase()) {
        "FRIENDS" -> Icons.Default.People
        "MEDIA" -> Icons.Default.PhotoLibrary
        "REELS" -> Icons.Default.Movie
        "GROUPS" -> Icons.Default.Groups
        "PAGES" -> Icons.Default.Event
        "CREATOR" -> Icons.Default.MonetizationOn
        else -> Icons.Default.Public
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .scale(scale)
            .padding(horizontal = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(210.dp)
                .clip(RoundedCornerShape(36.dp))
                .background(
                    Brush.linearGradient(
                        listOf(accent.copy(alpha = 0.16f), accent.copy(alpha = 0.34f))
                    )
                ),
            contentAlignment = Alignment.Center
        ) {
            if (slide.imageUrl.isNotBlank()) {
                AsyncImage(
                    model = slide.imageUrl,
                    contentDescription = slide.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(36.dp))
                )
            } else {
                Icon(
                    imageVector = icon,
                    contentDescription = slide.title,
                    tint = accent,
                    modifier = Modifier.size(96.dp)
                )
            }
        }

        Spacer(Modifier.height(28.dp))

        AnimatedVisibility(visible = isCurrent, enter = fadeIn()) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = slide.title,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = slide.description,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileCompletionScreen(
    viewModel: MeetViewModel,
    platformViewModel: PlatformViewModel,
    showSkip: Boolean = true,
    onBack: (() -> Unit)? = null,
    onDone: () -> Unit
) {
    val profile by viewModel.myProfile.collectAsStateWithLifecycle()
    val current = profile ?: UserProfile(uid = viewModel.currentUserId)

    var step by remember { mutableIntStateOf(0) }
    val stepTitles = listOf("Identity", "Photo & Bio", "Details", "Review")

    var fullName by remember(current.uid, current.fullName) { mutableStateOf(current.fullName) }
    var username by remember(current.uid, current.username) { mutableStateOf(current.username) }
    var accountType by remember(current.uid, current.accountType) { mutableStateOf(current.accountType.ifBlank { "PERSONAL" }) }
    var birthday by remember(current.uid, current.birthday) { mutableStateOf(current.birthday) }
    var bio by remember(current.uid, current.bio) { mutableStateOf(current.bio) }
    var gender by remember(current.uid, current.gender) { mutableStateOf(current.gender.ifBlank { "Prefer not to say" }) }
    var location by remember(current.uid, current.location) { mutableStateOf(current.location) }
    var website by remember(current.uid, current.website) { mutableStateOf(current.website) }
    var phone by remember(current.uid, current.phoneNumber) { mutableStateOf(current.phoneNumber) }
    var avatarUri by remember { mutableStateOf<Uri?>(null) }

    var usernameAvailable by remember { mutableStateOf<Boolean?>(null) }
    var checkingUsername by remember { mutableStateOf(false) }

    LaunchedEffect(username) {
        val clean = username.trim().lowercase()
        if (!clean.matches(Regex("^[a-z0-9_.]{3,30}$"))) {
            usernameAvailable = false
            return@LaunchedEffect
        }
        checkingUsername = true
        delay(300)
        usernameAvailable = platformViewModel.checkUsernameAvailable(clean)
        checkingUsername = false
    }

    val avatarPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri -> if (uri != null) avatarUri = uri }

    val draftPercent = remember(current, fullName, username, birthday, bio, gender, location, website, avatarUri) {
        calculateProfileCompletionPercent(
            current.copy(
                fullName = fullName.trim(),
                username = username.trim(),
                birthday = birthday.trim(),
                bio = bio.trim(),
                gender = gender,
                location = location.trim(),
                website = website.trim(),
                avatarUrl = avatarUri?.toString() ?: current.avatarUrl
            )
        )
    }

    val step1Valid = fullName.trim().length >= 2 && usernameAvailable == true

    BackHandler(enabled = step > 0 || onBack != null) {
        if (step > 0) {
            step -= 1
        } else {
            onBack?.invoke()
        }
    }

    fun submitProfile() {
        val cleanName = fullName.trim().ifBlank { "Meet User" }.take(80)
        viewModel.updateProfile(
            updated = current.copy(
                fullName = cleanName,
                username = username.trim().lowercase(),
                accountType = accountType,
                isCreator = accountType == "CREATOR",
                birthday = birthday.trim(),
                bio = bio.trim().take(160),
                gender = gender,
                location = location.trim(),
                website = website.trim(),
                phoneNumber = phone.trim(),
                profileCompleted = true,
                profileSkipped = false,
                createdAt = if (current.createdAt > 0L) current.createdAt else System.currentTimeMillis()
            ),
            avatarUri = avatarUri,
            coverUri = null
        )
        onDone()
    }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Complete Your Profile", fontWeight = FontWeight.Bold)
                        Text(
                            text = "Step ${step + 1} of ${stepTitles.size} • ${stepTitles[step]}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    if (step > 0 || onBack != null) {
                        IconButton(
                            onClick = {
                                if (step > 0) step -= 1 else onBack?.invoke()
                            },
                            modifier = Modifier.testTag("profile_complete_back_button")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    }
                },
                actions = {
                    if (showSkip) {
                        TextButton(
                            onClick = {
                                platformViewModel.skipProfileCompletion()
                                onDone()
                            },
                            modifier = Modifier.testTag("profile_complete_skip_button")
                        ) {
                            Text("Skip for Now")
                        }
                    }
                }
            )
        },
        bottomBar = {
            Surface(
                tonalElevation = 3.dp,
                shadowElevation = 6.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .imePadding()
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (step > 0) {
                        OutlinedButton(
                            onClick = { step -= 1 },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(0.4f).height(50.dp).testTag("profile_step_back_button")
                        ) {
                            Text("Back")
                        }
                    }
                    if (step < stepTitles.lastIndex) {
                        Button(
                            onClick = { step += 1 },
                            enabled = if (step == 0) step1Valid else true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(if (step > 0) 0.6f else 1f)
                                .height(50.dp)
                                .testTag("profile_step_next_button")
                        ) {
                            Text(if (step == 0) "Next: Photo & Bio" else "Next", fontWeight = FontWeight.Bold)
                            Spacer(Modifier.width(6.dp))
                            Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                    } else {
                        Button(
                            onClick = { submitProfile() },
                            enabled = step1Valid,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(0.6f)
                                .height(50.dp)
                                .testTag("complete_profile_submit_button")
                        ) {
                            Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Complete Profile", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Stepper Progress Card
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f))
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Profile Completion", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
                        Text("$draftPercent%", fontWeight = FontWeight.ExtraBold, color = MeetBlue)
                    }
                    LinearProgressIndicator(
                        progress = { ((step + 1).toFloat() / stepTitles.size.toFloat()).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(4.dp))
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        stepTitles.forEachIndexed { idx, title ->
                            val done = idx < step || (idx == 0 && step1Valid && step > 0)
                            val active = idx == step
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable(enabled = idx == 0 || step1Valid) { step = idx }
                                    .padding(vertical = 4.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(26.dp)
                                        .clip(CircleShape)
                                        .background(
                                            when {
                                                done -> Color(0xFF22C55E)
                                                active -> MeetBlue
                                                else -> MaterialTheme.colorScheme.surfaceVariant
                                            }
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (done) {
                                        Icon(Icons.Default.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(15.dp))
                                    } else {
                                        Text(
                                            text = "${idx + 1}",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = if (active) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = title,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                    color = if (active) MeetBlue else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            AnimatedContent(
                targetState = step,
                transitionSpec = {
                    val forward = targetState >= initialState
                    (slideInHorizontally { if (forward) it / 3 else -it / 3 } + fadeIn())
                        .togetherWith(slideOutHorizontally { if (forward) -it / 3 else it / 3 } + fadeOut())
                },
                label = "profile_wizard_step"
            ) { activeStep ->
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    when (activeStep) {
                        0 -> {
                            Text(
                                text = "Step 1: Claim your identity",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Choose the name and unique @username people will see across posts, reels, and chats.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedTextField(
                                value = fullName,
                                onValueChange = { fullName = it.take(80) },
                                label = { Text("Full Name *") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                                modifier = Modifier.fillMaxWidth().testTag("complete_fullname_input")
                            )
                            OutlinedTextField(
                                value = username,
                                onValueChange = {
                                    username = it.lowercase().filter { c -> c.isLetterOrDigit() || c == '_' || c == '.' }.take(30)
                                },
                                label = { Text("Unique Username *") },
                                prefix = { Text("@") },
                                singleLine = true,
                                supportingText = {
                                    when {
                                        checkingUsername -> Text("Checking availability...")
                                        usernameAvailable == true -> Text("Username @$username is available", color = Color(0xFF16A34A))
                                        else -> Text("Use 3-30 unique lowercase letters, numbers, _ or .", color = MaterialTheme.colorScheme.error)
                                    }
                                },
                                modifier = Modifier.fillMaxWidth().testTag("complete_username_input")
                            )
                            Text("Account Type", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                listOf(
                                    "PERSONAL" to "Personal",
                                    "CREATOR" to "Creator",
                                    "BUSINESS" to "Business"
                                ).forEach { (key, label) ->
                                    FilterChip(
                                        selected = accountType == key,
                                        onClick = { accountType = key },
                                        label = { Text(label) }
                                    )
                                }
                            }
                        }

                        1 -> {
                            Text(
                                text = "Step 2: Photo & bio",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Add a clear profile photo and tell others what you share on Meet.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Card(
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .clickable {
                                        avatarPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                    }
                                    .testTag("complete_pick_avatar_button")
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                                ) {
                                    Box(contentAlignment = Alignment.BottomEnd) {
                                        UserAvatar(
                                            imageUrl = avatarUri?.toString() ?: current.avatarUrl,
                                            name = fullName.ifBlank { "Meet User" },
                                            size = 82.dp,
                                            updatedAt = if (avatarUri != null) System.currentTimeMillis() else current.updatedAt
                                        )
                                        Box(
                                            modifier = Modifier
                                                .size(28.dp)
                                                .clip(CircleShape)
                                                .background(MeetBlue)
                                                .border(2.dp, MaterialTheme.colorScheme.surface, CircleShape),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(Icons.Default.PhotoCamera, contentDescription = null, tint = Color.White, modifier = Modifier.size(15.dp))
                                        }
                                    }
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(
                                            text = if (avatarUri != null || current.avatarUrl.isNotBlank()) "Change Profile Photo" else "Add Profile Photo",
                                            fontWeight = FontWeight.Bold,
                                            style = MaterialTheme.typography.titleSmall
                                        )
                                        Text(
                                            text = "Tap to pick an image via Android Photo Picker",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MeetBlue
                                        )
                                    }
                                }
                            }
                            OutlinedTextField(
                                value = bio,
                                onValueChange = { bio = it.take(160) },
                                label = { Text("Short Bio") },
                                minLines = 3,
                                maxLines = 5,
                                supportingText = { Text("${bio.length}/160 characters") },
                                modifier = Modifier.fillMaxWidth().testTag("complete_bio_input")
                            )
                        }

                        2 -> {
                            Text(
                                text = "Step 3: Personal details",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Optional details to help friends recognize you and improve recommendations.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedTextField(
                                value = birthday,
                                onValueChange = { birthday = it.take(16) },
                                label = { Text("Date of Birth (YYYY-MM-DD)") },
                                placeholder = { Text("2000-05-15") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().testTag("complete_birthday_input")
                            )
                            Text("Gender", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                listOf("Prefer not to say", "Female", "Male", "Other").forEach { option ->
                                    FilterChip(
                                        selected = gender == option,
                                        onClick = { gender = option },
                                        label = { Text(option) }
                                    )
                                }
                            }
                            OutlinedTextField(
                                value = location,
                                onValueChange = { location = it.take(80) },
                                label = { Text("Location / City") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                                modifier = Modifier.fillMaxWidth().testTag("complete_location_input")
                            )
                        }

                        else -> {
                            Text(
                                text = "Step 4: Links & profile review",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Add optional contact links and review how your profile will look on Meet.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedTextField(
                                value = website,
                                onValueChange = { website = it.trim() },
                                label = { Text("Website or Portfolio (Optional)") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                                modifier = Modifier.fillMaxWidth().testTag("complete_website_input")
                            )
                            OutlinedTextField(
                                value = phone,
                                onValueChange = { phone = it.take(24) },
                                label = { Text("Contact Phone (Optional, private)") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                modifier = Modifier.fillMaxWidth().testTag("complete_phone_input")
                            )
                            Card(
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text("Profile Preview", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = MeetBlue)
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        UserAvatar(
                                            imageUrl = avatarUri?.toString() ?: current.avatarUrl,
                                            name = fullName.ifBlank { "Meet User" },
                                            size = 54.dp,
                                            updatedAt = if (avatarUri != null) System.currentTimeMillis() else current.updatedAt
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(fullName.ifBlank { "Meet User" }, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                                            Text("@${username.ifBlank { "username" }} • ${accountType.lowercase().replaceFirstChar { it.uppercase() }}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                    if (bio.isNotBlank()) {
                                        Text(bio, style = MaterialTheme.typography.bodySmall)
                                    }
                                    val meta = listOfNotNull(
                                        location.takeIf { it.isNotBlank() },
                                        birthday.takeIf { it.isNotBlank() },
                                        gender.takeIf { it.isNotBlank() && it != "Prefer not to say" }
                                    ).joinToString(" • ")
                                    if (meta.isNotBlank()) {
                                        Text(meta, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
