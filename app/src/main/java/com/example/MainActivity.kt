package com.example

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.auth.AuthHelpers
import com.example.core.FirebaseProvider
import com.example.core.MeetPerformanceMonitor
import com.example.core.RuntimeConfigStore
import com.example.core.isValidFirebaseKey
import com.example.data.BackendApiClient
import com.example.data.CommunityRepository
import com.example.data.FeedLocalCache
import com.example.data.MonetizationAdminRepository
import com.example.data.PlatformConfigRepository
import com.example.data.SocialRepository
import com.example.data.SupabaseStorageRepository
import com.example.data.UserPreferencesRepository
import com.example.fcm.MeetFirebaseMessagingService
import com.example.fcm.MeetNotificationRouter
import com.example.fcm.NotificationRoute
import com.example.ui.components.AppUpdateDialog
import com.example.ui.components.DailyLimitExceededDialog
import com.example.ui.components.UserAvatar
import com.example.ui.screens.*
import com.example.ui.theme.MeetBlue
import com.example.ui.theme.MeetSocialTheme
import com.example.viewmodel.CommunityViewModel
import com.example.viewmodel.MeetViewModel
import com.example.viewmodel.PlatformViewModel
import com.example.viewmodel.StarsWalletViewModel
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

object MeetRoutes {
    const val HOME = "home"
    const val FRIENDS = "friends"
    const val REELS = "reels"
    const val NOTIFICATIONS = "notifications"
    const val MENU = "menu"
    const val SEARCH = "search?query={query}"
    const val MESSENGER = "messenger?peerUid={peerUid}"
    const val PROFILE = "profile/{uid}"
    const val COMPLETE_PROFILE = "complete_profile"
    const val GROUPS = "groups"
    const val PAGES = "pages"
    const val CREATOR_STUDIO = "creator_studio"
    const val ADS_MANAGER = "ads_manager"
    const val LEGAL = "legal"
    const val ADMIN_CONSOLE = "admin_console"
    const val CREATE_POST = "create_post?mode={mode}"
    const val BUSINESS = "business"
    const val EVENTS = "events"
    const val DISCOVERY = "discovery"
    const val VERIFICATION_KYC = "verification_kyc"
    const val POST_DETAIL = "post/{postId}"
    const val REEL_DETAIL = "reel/{reelId}"
    const val STARS_WALLET = "stars_wallet"

    fun profile(uid: String) = "profile/$uid"
    fun postDetail(postId: String) = "post/${Uri.encode(postId)}"
    fun reelDetail(reelId: String) = "reel/${Uri.encode(reelId)}"
    fun createPost(mode: String = "POST") = "create_post?mode=$mode"
    fun search(query: String = "") =
        if (query.isBlank()) "search" else "search?query=${Uri.encode(query)}"
    fun messenger(peerUid: String? = null) =
        if (peerUid.isNullOrBlank()) "messenger" else "messenger?peerUid=$peerUid"
}

data class PendingNotificationLaunch(
    val deepLink: String? = null,
    val type: String = "",
    val actorUid: String = "",
    val targetId: String = "",
    val chatId: String = ""
)

class MainActivity : ComponentActivity() {
    private var pendingLaunch by mutableStateOf<PendingNotificationLaunch?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        MeetFirebaseMessagingService.ensureChannels(applicationContext)
        MeetPerformanceMonitor.install(applicationContext)
        pendingLaunch = extractLaunchPayload(intent)
        val prefs = UserPreferencesRepository(applicationContext)

        setContent {
            val darkMode by prefs.darkModeFlow.collectAsStateWithLifecycle(initialValue = false)
            MeetSocialTheme(darkTheme = darkMode) {
                MeetAppRoot(
                    prefs = prefs,
                    darkMode = darkMode,
                    pendingLaunch = pendingLaunch,
                    onConsumeLaunch = { pendingLaunch = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractLaunchPayload(intent)?.let { pendingLaunch = it }
    }

    private fun extractLaunchPayload(intent: android.content.Intent?): PendingNotificationLaunch? {
        if (intent == null) return null
        val extrasMap = LinkedHashMap<String, String?>()
        val bundle = intent.extras
        if (bundle != null) {
            for (key in bundle.keySet()) {
                extrasMap[key] = bundle.getString(key)
            }
        }
        val extracted = MeetNotificationRouter.extractLaunchPayload(
            extras = extrasMap,
            dataUri = intent.data?.toString()
        ) ?: return null
        return PendingNotificationLaunch(
            deepLink = extracted.deepLink,
            type = extracted.type,
            actorUid = extracted.actorUid,
            targetId = extracted.targetId,
            chatId = extracted.chatId
        )
    }
}

@Composable
private fun MeetAppRoot(
    prefs: UserPreferencesRepository,
    darkMode: Boolean,
    pendingLaunch: PendingNotificationLaunch?,
    onConsumeLaunch: () -> Unit
) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { RuntimeConfigStore.init(context) }

    val splashRepo = remember(context) { PlatformConfigRepository(context) }
    val remoteSplash by splashRepo.observeSplashConfig().catch { emit(RuntimeConfigStore.splashConfig.value) }.collectAsStateWithLifecycle(initialValue = RuntimeConfigStore.splashConfig.value)
    val remoteOnboarding by splashRepo.observeOnboardingConfig().catch { emit(RuntimeConfigStore.onboardingConfig.value) }.collectAsStateWithLifecycle(initialValue = RuntimeConfigStore.onboardingConfig.value)

    var splashDone by remember { mutableStateOf(false) }
    var onboardingDone by remember { mutableStateOf(RuntimeConfigStore.hasSeenOnboarding()) }

    val firebaseAuth = remember { FirebaseProvider.authOrNull(context) }
    var currentUser by remember { mutableStateOf<FirebaseUser?>(firebaseAuth?.currentUser) }

    DisposableEffect(firebaseAuth) {
        if (firebaseAuth == null) {
            onDispose { }
        } else {
            val listener = FirebaseAuth.AuthStateListener { auth ->
                currentUser = auth.currentUser
            }
            firebaseAuth.addAuthStateListener(listener)
            onDispose { firebaseAuth.removeAuthStateListener(listener) }
        }
    }

    if (!splashDone && remoteSplash.enabled) {
        RemoteAnimatedSplashScreen(config = remoteSplash, onFinished = { splashDone = true })
        return
    }

    if (!onboardingDone && remoteOnboarding.enabled && !BuildConfig.IS_ADMIN_APP && currentUser == null) {
        OnboardingCarouselScreen(
            config = remoteOnboarding,
            onFinish = {
                RuntimeConfigStore.markOnboardingSeen(true)
                onboardingDone = true
            }
        )
        return
    }

    val user = currentUser
    if (user == null) {
        AuthScreen(onAuthSuccess = { currentUser = firebaseAuth?.currentUser })
    } else {
        val uid = user.uid
        key(uid) {
            val meetViewModel: MeetViewModel = viewModel(
                key = uid,
                factory = viewModelFactory {
                    initializer {
                        val app = checkNotNull(this[APPLICATION_KEY])
                        val auth = FirebaseProvider.authOrNull(app)
                        val api = BackendApiClient.createService(auth)
                        MeetPerformanceMonitor.attachBackendService(app, api)
                        MeetViewModel(
                            repository = SocialRepository(app),
                            storage = SupabaseStorageRepository(app),
                            prefs = prefs,
                            backendApi = api,
                            currentUserId = uid,
                            feedCache = FeedLocalCache(app)
                        )
                    }
                }
            )
            val communityViewModel: CommunityViewModel = viewModel(
                key = "community_$uid",
                factory = viewModelFactory {
                    initializer {
                        val app = checkNotNull(this[APPLICATION_KEY])
                        val auth = FirebaseProvider.authOrNull(app)
                        CommunityViewModel(
                            communityRepo = CommunityRepository(app),
                            monetizationRepo = MonetizationAdminRepository(app),
                            storage = SupabaseStorageRepository(app),
                            backendApi = BackendApiClient.createService(auth),
                            currentUserId = uid
                        )
                    }
                }
            )
            val platformViewModel: PlatformViewModel = viewModel(
                key = "platform_$uid",
                factory = viewModelFactory {
                    initializer {
                        val app = checkNotNull(this[APPLICATION_KEY])
                        val auth = FirebaseProvider.authOrNull(app)
                        PlatformViewModel(
                            configRepo = PlatformConfigRepository(app),
                            storage = SupabaseStorageRepository(app),
                            backendApi = BackendApiClient.createService(auth),
                            currentUserId = uid
                        )
                    }
                }
            )
            val starsWalletViewModel: StarsWalletViewModel = viewModel(
                key = "stars_$uid",
                factory = viewModelFactory {
                    initializer {
                        val app = checkNotNull(this[APPLICATION_KEY])
                        val auth = FirebaseProvider.authOrNull(app)
                        StarsWalletViewModel(
                            currentUserId = uid,
                            storage = SupabaseStorageRepository(app),
                            backendApi = BackendApiClient.createService(auth)
                        )
                    }
                }
            )
            LaunchedEffect(meetViewModel, platformViewModel) {
                meetViewModel.limitChecker = { p, req ->
                    platformViewModel.verifyAndConsumeLimit(p, req)
                }
            }
            MeetAuthenticatedShell(
                user = user,
                viewModel = meetViewModel,
                communityViewModel = communityViewModel,
                platformViewModel = platformViewModel,
                starsWalletViewModel = starsWalletViewModel,
                darkMode = darkMode,
                pendingLaunch = pendingLaunch,
                onConsumeLaunch = onConsumeLaunch
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MeetAuthenticatedShell(
    user: FirebaseUser,
    viewModel: MeetViewModel,
    communityViewModel: CommunityViewModel,
    platformViewModel: PlatformViewModel,
    starsWalletViewModel: StarsWalletViewModel,
    darkMode: Boolean,
    pendingLaunch: PendingNotificationLaunch?,
    onConsumeLaunch: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }
    val credentialManager = remember { CredentialManager.create(context) }

    val myProfile by viewModel.myProfile.collectAsStateWithLifecycle()
    val notifications by viewModel.notifications.collectAsStateWithLifecycle()
    val statusMessage by viewModel.statusMessage.collectAsStateWithLifecycle()
    val communityMessage by communityViewModel.statusMessage.collectAsStateWithLifecycle()
    val platformMessage by platformViewModel.platformMessage.collectAsStateWithLifecycle()
    val starsMessage by starsWalletViewModel.statusMessage.collectAsStateWithLifecycle()
    val syncedShareConfig by starsWalletViewModel.shareConfig.collectAsStateWithLifecycle()
    val limitExceeded by platformViewModel.limitExceeded.collectAsStateWithLifecycle()
    val appUpdateConfig by platformViewModel.appUpdateConfig.collectAsStateWithLifecycle()
    val apkDownloadState by platformViewModel.apkDownloadState.collectAsStateWithLifecycle()
    val updateDismissed by platformViewModel.updateDismissed.collectAsStateWithLifecycle()
    val unreadCount = remember(notifications) { notifications.count { !it.read } }

    LaunchedEffect(syncedShareConfig) {
        RuntimeConfigStore.updateShareConfig(syncedShareConfig)
    }

    var showNotifRationale by remember { mutableStateOf(false) }
    var askedNotifPermThisSession by remember(user.uid) { mutableStateOf(false) }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            scope.launch {
                MeetFirebaseMessagingService.syncCurrentFcmToken(context)
                MeetFirebaseMessagingService.subscribeToDefaultTopics(context)
            }
        }
    }

    LaunchedEffect(user.uid) {
        SocialRepository(context).ensureUserProfileInitialized(
            uid = user.uid,
            displayName = user.displayName.orEmpty(),
            email = user.email,
            photoUrl = user.photoUrl?.toString()
        )
        MeetFirebaseMessagingService.syncCurrentFcmToken(context)
        MeetFirebaseMessagingService.subscribeToDefaultTopics(context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !askedNotifPermThisSession) {
            askedNotifPermThisSession = true
            val isGranted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!isGranted) {
                val activity = context as? Activity
                if (activity != null && ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.POST_NOTIFICATIONS)) {
                    showNotifRationale = true
                } else {
                    notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
        }
    }

    if (showNotifRationale && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        AlertDialog(
            onDismissRequest = { showNotifRationale = false },
            title = { Text(stringResource(R.string.notification_permission_title)) },
            text = { Text(stringResource(R.string.notification_permission_rationale)) },
            confirmButton = {
                Button(
                    onClick = {
                        showNotifRationale = false
                        notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    },
                    modifier = Modifier.testTag("notification_permission_allow_button")
                ) {
                    Text(stringResource(R.string.notification_permission_allow))
                }
            },
            dismissButton = {
                TextButton(onClick = { showNotifRationale = false }) {
                    Text(stringResource(R.string.notification_permission_not_now))
                }
            }
        )
    }

    LaunchedEffect(statusMessage) {
        statusMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearStatusMessage()
        }
    }

    LaunchedEffect(communityMessage) {
        communityMessage?.let {
            snackbarHostState.showSnackbar(it)
            communityViewModel.clearStatusMessage()
        }
    }

    LaunchedEffect(platformMessage) {
        platformMessage?.let {
            snackbarHostState.showSnackbar(it)
            platformViewModel.clearPlatformMessage()
        }
    }

    LaunchedEffect(starsMessage) {
        starsMessage?.let {
            snackbarHostState.showSnackbar(it)
            starsWalletViewModel.clearMessage()
        }
    }

    limitExceeded?.let { exceeded ->
        DailyLimitExceededDialog(
            state = exceeded,
            onDismiss = { platformViewModel.dismissLimitDialog() }
        )
    }

    if (!updateDismissed && platformViewModel.shouldShowUpdateDialog(appUpdateConfig)) {
        AppUpdateDialog(
            update = appUpdateConfig,
            downloadState = apkDownloadState,
            onStartUpdate = { platformViewModel.startApkUpdateDownload(appUpdateConfig) },
            onDismiss = { platformViewModel.dismissOptionalUpdate() }
        )
    }

    var profileCompletionDismissed by remember { mutableStateOf(false) }
    val needsProfileCompletion = !profileCompletionDismissed &&
        !BuildConfig.IS_ADMIN_APP &&
        myProfile != null &&
        !myProfile!!.profileCompleted &&
        !myProfile!!.profileSkipped

    if (needsProfileCompletion) {
        ProfileCompletionScreen(
            viewModel = viewModel,
            platformViewModel = platformViewModel,
            onDone = { profileCompletionDismissed = true }
        )
        return
    }

    fun navigateForNotificationRoute(route: NotificationRoute) {
        when (route) {
            is NotificationRoute.Feed -> navController.navigate(MeetRoutes.HOME) { launchSingleTop = true }
            is NotificationRoute.Friends -> navController.navigate(MeetRoutes.FRIENDS) { launchSingleTop = true }
            is NotificationRoute.Messenger -> {
                val peer = route.peerUid?.takeIf { isValidFirebaseKey(it) }
                navController.navigate(MeetRoutes.messenger(peer)) { launchSingleTop = true }
            }
            is NotificationRoute.GroupChat -> navController.navigate(MeetRoutes.messenger()) { launchSingleTop = true }
            is NotificationRoute.Profile -> {
                if (isValidFirebaseKey(route.uid)) {
                    navController.navigate(MeetRoutes.profile(route.uid)) { launchSingleTop = true }
                } else {
                    navController.navigate(MeetRoutes.HOME) { launchSingleTop = true }
                }
            }
            is NotificationRoute.Post -> {
                if (isValidFirebaseKey(route.postId)) {
                    navController.navigate(MeetRoutes.postDetail(route.postId)) { launchSingleTop = true }
                } else {
                    navController.navigate(MeetRoutes.HOME) { launchSingleTop = true }
                }
            }
            is NotificationRoute.Reel -> {
                val id = route.reelId
                if (id != null && isValidFirebaseKey(id)) {
                    navController.navigate(MeetRoutes.reelDetail(id)) { launchSingleTop = true }
                } else {
                    navController.navigate(MeetRoutes.REELS) { launchSingleTop = true }
                }
            }
            is NotificationRoute.StarsWallet -> navController.navigate(MeetRoutes.STARS_WALLET) { launchSingleTop = true }
            is NotificationRoute.Reels -> navController.navigate(MeetRoutes.REELS) { launchSingleTop = true }
            is NotificationRoute.Groups -> navController.navigate(MeetRoutes.GROUPS) { launchSingleTop = true }
            is NotificationRoute.Pages -> navController.navigate(MeetRoutes.PAGES) { launchSingleTop = true }
            is NotificationRoute.Events -> navController.navigate(MeetRoutes.EVENTS) { launchSingleTop = true }
            is NotificationRoute.CreatorStudio -> navController.navigate(MeetRoutes.CREATOR_STUDIO) { launchSingleTop = true }
            is NotificationRoute.AppUpdate -> {
                platformViewModel.showUpdateDialogIfAvailable()
                navController.navigate(MeetRoutes.HOME) { launchSingleTop = true }
            }
            is NotificationRoute.Notifications -> navController.navigate(MeetRoutes.NOTIFICATIONS) { launchSingleTop = true }
        }
    }

    LaunchedEffect(pendingLaunch) {
        val launch = pendingLaunch ?: return@LaunchedEffect
        val route = MeetNotificationRouter.resolveNotificationRoute(
            type = launch.type,
            deepLink = launch.deepLink,
            actorUid = launch.actorUid,
            targetId = launch.targetId.ifBlank { launch.chatId }
        )
        navigateForNotificationRoute(route)
        onConsumeLaunch()
    }

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: MeetRoutes.HOME

    LaunchedEffect(currentRoute) {
        MeetPerformanceMonitor.markFirstScreenVisible(currentRoute)
    }

    val mainTabs = listOf(
        Triple(MeetRoutes.HOME, stringResource(R.string.nav_home), Pair(Icons.Filled.Home, Icons.Outlined.Home)),
        Triple(MeetRoutes.FRIENDS, stringResource(R.string.nav_friends), Pair(Icons.Filled.People, Icons.Outlined.People)),
        Triple(MeetRoutes.REELS, stringResource(R.string.nav_reels), Pair(Icons.Filled.Movie, Icons.Outlined.Movie)),
        Triple(MeetRoutes.NOTIFICATIONS, stringResource(R.string.nav_notifications), Pair(Icons.Filled.Notifications, Icons.Outlined.Notifications)),
        Triple(MeetRoutes.MENU, stringResource(R.string.nav_menu), Pair(Icons.Filled.Menu, Icons.Outlined.Menu))
    )

    val showChrome = currentRoute in mainTabs.map { it.first }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isWideScreen = maxWidth >= 600.dp

        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = {
                if (showChrome && currentRoute != MeetRoutes.REELS) {
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
                        title = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Image(
                                    painter = painterResource(id = R.drawable.img_meet_logo),
                                    contentDescription = "Meet Social Media logo",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.size(30.dp).clip(RoundedCornerShape(8.dp))
                                )
                                Text(
                                    text = stringResource(R.string.brand_wordmark),
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = MeetBlue,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                        },
                        actions = {
                            IconButton(
                                onClick = { navController.navigate(MeetRoutes.search()) },
                                modifier = Modifier.testTag("topbar_search_button")
                            ) {
                                Icon(Icons.Default.Search, contentDescription = "Global Search")
                            }
                            IconButton(
                                onClick = { navController.navigate(MeetRoutes.messenger()) },
                                modifier = Modifier.testTag("topbar_messenger_button")
                            ) {
                                Icon(Icons.Default.Chat, contentDescription = "Messenger")
                            }
                            Box(modifier = Modifier.padding(end = 10.dp)) {
                                UserAvatar(
                                    imageUrl = myProfile?.avatarUrl.orEmpty(),
                                    name = myProfile?.fullName ?: "Me",
                                    size = 34.dp,
                                    isOnline = true,
                                    updatedAt = myProfile?.updatedAt ?: 0L,
                                    onClick = { navController.navigate(MeetRoutes.profile(user.uid)) }
                                )
                            }
                        }
                    )
                }
            },
            bottomBar = {
                if (showChrome && !isWideScreen) {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                        mainTabs.forEach { (route, label, icons) ->
                            val selected = currentRoute == route
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    if (currentRoute == MeetRoutes.HOME && route == MeetRoutes.HOME) {
                                        viewModel.refreshFeed()
                                    } else {
                                        navController.navigate(route) {
                                            popUpTo(MeetRoutes.HOME) { saveState = true }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    }
                                },
                                icon = {
                                    if (route == MeetRoutes.NOTIFICATIONS && unreadCount > 0) {
                                        BadgedBox(badge = { Badge { Text("$unreadCount") } }) {
                                            Icon(if (selected) icons.first else icons.second, contentDescription = label)
                                        }
                                    } else {
                                        Icon(if (selected) icons.first else icons.second, contentDescription = label)
                                    }
                                },
                                label = { Text(label, maxLines = 1) },
                                modifier = Modifier.testTag("nav_tab_$route")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                if (showChrome && isWideScreen) {
                    NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
                        mainTabs.forEach { (route, label, icons) ->
                            val selected = currentRoute == route
                            NavigationRailItem(
                                selected = selected,
                                onClick = {
                                    if (currentRoute == MeetRoutes.HOME && route == MeetRoutes.HOME) {
                                        viewModel.refreshFeed()
                                    } else {
                                        navController.navigate(route) {
                                            popUpTo(MeetRoutes.HOME) { saveState = true }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    }
                                },
                                icon = { Icon(if (selected) icons.first else icons.second, contentDescription = label) },
                                label = { Text(label) }
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    val contentModifier = if (currentRoute == MeetRoutes.REELS) {
                        Modifier.fillMaxSize()
                    } else {
                        Modifier.fillMaxSize().widthIn(max = 720.dp)
                    }

                    NavHost(
                        navController = navController,
                        startDestination = if (BuildConfig.IS_ADMIN_APP) MeetRoutes.ADMIN_CONSOLE else MeetRoutes.HOME,
                        modifier = contentModifier
                    ) {
                        composable(MeetRoutes.HOME) {
                            FeedScreen(
                                viewModel = viewModel,
                                communityViewModel = communityViewModel,
                                platformViewModel = platformViewModel,
                                onOpenCreatePost = { mode -> navController.navigate(MeetRoutes.createPost(mode)) },
                                onOpenReels = { navController.navigate(MeetRoutes.REELS) },
                                onOpenEvents = { navController.navigate(MeetRoutes.EVENTS) },
                                onOpenGroups = { navController.navigate(MeetRoutes.GROUPS) },
                                onOpenPages = { navController.navigate(MeetRoutes.PAGES) },
                                onOpenProfile = { uid -> if (isValidFirebaseKey(uid)) navController.navigate(MeetRoutes.profile(uid)) },
                                onOpenCompleteProfile = { navController.navigate(MeetRoutes.COMPLETE_PROFILE) },
                                onOpenSearch = { q -> navController.navigate(MeetRoutes.search(q)) }
                            )
                        }
                        composable(
                            route = MeetRoutes.CREATE_POST,
                            arguments = listOf(navArgument("mode") {
                                type = NavType.StringType
                                nullable = true
                                defaultValue = "POST"
                            })
                        ) { entry ->
                            CreatePostScreen(
                                viewModel = viewModel,
                                initialMode = entry.arguments?.getString("mode") ?: "POST",
                                onBack = { navController.popBackStack() }
                            )
                        }
                        composable(MeetRoutes.FRIENDS) {
                            FriendsScreen(
                                viewModel = viewModel,
                                onOpenProfile = { uid -> if (isValidFirebaseKey(uid)) navController.navigate(MeetRoutes.profile(uid)) },
                                onStartChat = { peer -> navController.navigate(MeetRoutes.messenger(peer)) }
                            )
                        }
                        composable(MeetRoutes.REELS) {
                            ReelsScreen(
                                viewModel = viewModel,
                                starsWalletViewModel = starsWalletViewModel,
                                onOpenProfile = { uid -> if (isValidFirebaseKey(uid)) navController.navigate(MeetRoutes.profile(uid)) },
                                onOpenSearch = { q -> navController.navigate(MeetRoutes.search(q)) },
                                onOpenStarsWallet = { navController.navigate(MeetRoutes.STARS_WALLET) }
                            )
                        }
                        composable(MeetRoutes.NOTIFICATIONS) {
                            NotificationsScreen(
                                viewModel = viewModel,
                                platformViewModel = platformViewModel,
                                onNotificationSelected = { notif ->
                                    val route = MeetNotificationRouter.resolveNotificationRoute(
                                        type = notif.type,
                                        deepLink = notif.deepLink,
                                        actorUid = notif.actorUid
                                    )
                                    navigateForNotificationRoute(route)
                                }
                            )
                        }
                        composable(MeetRoutes.MENU) {
                            MenuScreen(
                                viewModel = viewModel,
                                darkMode = darkMode,
                                onOpenProfile = { navController.navigate(MeetRoutes.profile(user.uid)) },
                                onOpenGroups = { navController.navigate(MeetRoutes.GROUPS) },
                                onOpenPages = { navController.navigate(MeetRoutes.PAGES) },
                                onOpenBusiness = { navController.navigate(MeetRoutes.BUSINESS) },
                                onOpenEvents = { navController.navigate(MeetRoutes.EVENTS) },
                                onOpenDiscovery = { navController.navigate(MeetRoutes.DISCOVERY) },
                                onOpenCreatorStudio = { navController.navigate(MeetRoutes.CREATOR_STUDIO) },
                                onOpenStarsWallet = { navController.navigate(MeetRoutes.STARS_WALLET) },
                                onOpenAdsManager = { navController.navigate(MeetRoutes.ADS_MANAGER) },
                                onOpenAdmin = { navController.navigate(MeetRoutes.ADMIN_CONSOLE) },
                                onOpenLegal = { navController.navigate(MeetRoutes.LEGAL) },
                                onSignOut = {
                                    AuthHelpers.signOut(
                                        context = context,
                                        credentialManager = credentialManager,
                                        scope = scope,
                                        onCleanupBeforeSignOut = {
                                            MeetFirebaseMessagingService.unregisterTokenOnSignOut(context, user.uid)
                                            SocialRepository(context).updatePresence(user.uid, online = false)
                                        }
                                    )
                                }
                            )
                        }
                        composable(MeetRoutes.ADMIN_CONSOLE) {
                            AdminConsoleScreen(
                                viewModel = viewModel,
                                communityViewModel = communityViewModel,
                                showBackButton = !BuildConfig.IS_ADMIN_APP,
                                onBack = { navController.popBackStack() },
                                onOpenMainFeed = if (BuildConfig.IS_ADMIN_APP) {
                                    { navController.navigate(MeetRoutes.HOME) }
                                } else null,
                                onSignOut = {
                                    AuthHelpers.signOut(
                                        context = context,
                                        credentialManager = credentialManager,
                                        scope = scope,
                                        onCleanupBeforeSignOut = {
                                            MeetFirebaseMessagingService.unregisterTokenOnSignOut(context, user.uid)
                                            SocialRepository(context).updatePresence(user.uid, online = false)
                                        }
                                    )
                                },
                                platformViewModel = platformViewModel,
                                starsWalletViewModel = starsWalletViewModel
                            )
                        }
                        composable(
                            route = MeetRoutes.SEARCH,
                            arguments = listOf(navArgument("query") {
                                type = NavType.StringType
                                nullable = true
                                defaultValue = ""
                            })
                        ) { entry ->
                            GlobalSearchScreen(
                                viewModel = viewModel,
                                initialQuery = entry.arguments?.getString("query").orEmpty(),
                                onBack = { navController.popBackStack() },
                                onOpenProfile = { uid -> if (isValidFirebaseKey(uid)) navController.navigate(MeetRoutes.profile(uid)) }
                            )
                        }
                        composable(
                            route = MeetRoutes.MESSENGER,
                            arguments = listOf(navArgument("peerUid") {
                                type = NavType.StringType
                                nullable = true
                                defaultValue = null
                            })
                        ) { entry ->
                            MessengerHubScreen(
                                viewModel = viewModel,
                                communityViewModel = communityViewModel,
                                initialPeerUid = entry.arguments?.getString("peerUid"),
                                onBack = { navController.popBackStack() }
                            )
                        }
                        composable(
                            route = MeetRoutes.PROFILE,
                            arguments = listOf(navArgument("uid") { type = NavType.StringType })
                        ) { entry ->
                            val targetUid = entry.arguments?.getString("uid") ?: user.uid
                            ProfileScreen(
                                viewModel = viewModel,
                                targetUid = targetUid,
                                onBack = { navController.popBackStack() },
                                onOpenCreatorStudio = { navController.navigate(MeetRoutes.CREATOR_STUDIO) },
                                onOpenChat = { peer -> navController.navigate(MeetRoutes.messenger(peer)) },
                                onOpenKycVerification = { navController.navigate(MeetRoutes.VERIFICATION_KYC) },
                                onOpenCompleteProfile = { navController.navigate(MeetRoutes.COMPLETE_PROFILE) },
                                onOpenProfile = { uid -> if (isValidFirebaseKey(uid)) navController.navigate(MeetRoutes.profile(uid)) },
                                onOpenSearch = { q -> navController.navigate(MeetRoutes.search(q)) }
                            )
                        }
                        composable(MeetRoutes.COMPLETE_PROFILE) {
                            ProfileCompletionScreen(
                                viewModel = viewModel,
                                platformViewModel = platformViewModel,
                                showSkip = false,
                                onBack = { navController.popBackStack() },
                                onDone = { navController.popBackStack() }
                            )
                        }
                        composable(MeetRoutes.VERIFICATION_KYC) {
                            VerificationKycScreen(
                                viewModel = viewModel,
                                platformViewModel = platformViewModel,
                                onBack = { navController.popBackStack() }
                            )
                        }
                        composable(MeetRoutes.GROUPS) {
                            GroupsScreen(
                                viewModel = viewModel,
                                communityViewModel = communityViewModel,
                                onBack = { navController.popBackStack() }
                            )
                        }
                        composable(MeetRoutes.PAGES) {
                            PagesScreen(
                                viewModel = viewModel,
                                communityViewModel = communityViewModel,
                                onBack = { navController.popBackStack() },
                                onOpenChat = { peer -> navController.navigate(MeetRoutes.messenger(peer)) }
                            )
                        }
                        composable(MeetRoutes.BUSINESS) {
                            BusinessManagerScreen(
                                viewModel = viewModel,
                                communityViewModel = communityViewModel,
                                onBack = { navController.popBackStack() },
                                onOpenAdsManager = { navController.navigate(MeetRoutes.ADS_MANAGER) },
                                onOpenChat = { peer -> navController.navigate(MeetRoutes.messenger(peer)) }
                            )
                        }
                        composable(MeetRoutes.EVENTS) {
                            EventsScreen(
                                viewModel = viewModel,
                                communityViewModel = communityViewModel,
                                onBack = { navController.popBackStack() }
                            )
                        }
                        composable(MeetRoutes.DISCOVERY) {
                            DiscoveryHubScreen(
                                viewModel = viewModel,
                                communityViewModel = communityViewModel,
                                onBack = { navController.popBackStack() },
                                onOpenProfile = { uid -> if (isValidFirebaseKey(uid)) navController.navigate(MeetRoutes.profile(uid)) }
                            )
                        }
                        composable(MeetRoutes.CREATOR_STUDIO) {
                            CreatorStudioScreen(
                                viewModel = viewModel,
                                communityViewModel = communityViewModel,
                                onOpenAdsManager = { navController.navigate(MeetRoutes.ADS_MANAGER) },
                                onOpenStarsWallet = { navController.navigate(MeetRoutes.STARS_WALLET) },
                                onBack = { navController.popBackStack() }
                            )
                        }
                        composable(MeetRoutes.STARS_WALLET) {
                            StarsWalletScreen(
                                meetViewModel = viewModel,
                                starsWalletViewModel = starsWalletViewModel,
                                onBack = { navController.popBackStack() }
                            )
                        }
                        composable(
                            route = MeetRoutes.POST_DETAIL,
                            arguments = listOf(navArgument("postId") { type = NavType.StringType })
                        ) { entry ->
                            val postId = entry.arguments?.getString("postId").orEmpty()
                            PostDetailScreen(
                                postId = postId,
                                viewModel = viewModel,
                                communityViewModel = communityViewModel,
                                onBack = { navController.popBackStack() },
                                onOpenProfile = { uid -> if (isValidFirebaseKey(uid)) navController.navigate(MeetRoutes.profile(uid)) },
                                onOpenSearch = { q -> navController.navigate(MeetRoutes.search(q)) }
                            )
                        }
                        composable(
                            route = MeetRoutes.REEL_DETAIL,
                            arguments = listOf(navArgument("reelId") { type = NavType.StringType })
                        ) { entry ->
                            val reelId = entry.arguments?.getString("reelId").orEmpty()
                            ReelDetailScreen(
                                reelId = reelId,
                                viewModel = viewModel,
                                starsWalletViewModel = starsWalletViewModel,
                                onBack = { navController.popBackStack() },
                                onOpenProfile = { uid -> if (isValidFirebaseKey(uid)) navController.navigate(MeetRoutes.profile(uid)) },
                                onOpenSearch = { q -> navController.navigate(MeetRoutes.search(q)) },
                                onOpenStarsWallet = { navController.navigate(MeetRoutes.STARS_WALLET) }
                            )
                        }
                        composable(MeetRoutes.ADS_MANAGER) {
                            AdsManagerScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
                        }
                        composable(MeetRoutes.LEGAL) {
                            LegalComplianceScreen(onBack = { navController.popBackStack() })
                        }
                    }
                }
            }
        }
    }
}
