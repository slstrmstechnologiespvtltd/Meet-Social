package com.example

import com.example.core.FirebaseProvider
import com.example.core.MeetAuthValidator
import com.example.core.MeetFeedRanker
import com.example.core.PasswordStrength
import com.example.core.PostExposure
import com.example.core.RuntimeConfigStore
import com.example.core.deduplicateFriendRequests
import com.example.core.deduplicatePosts
import com.example.core.isValidFirebaseKey
import com.example.core.resolveFriendRequestSenderUid
import com.example.core.sanitizeDiagnosticText
import com.example.data.SupabaseEdgePushClient
import com.example.data.mergeRankedPosts
import com.example.fcm.MeetNotificationRouter
import com.example.fcm.NotificationRoute
import com.example.viewmodel.StarsWalletViewModel
import com.example.viewmodel.defaultStarPackages
import com.example.viewmodel.defaultVirtualGifts
import com.example.model.AppUpdateConfig
import com.example.model.CrashReportItem
import com.example.model.DailyUsageSnapshot
import com.example.model.FeedPreferences
import com.example.model.FriendRequestItem
import com.example.model.MonetizationProgram
import com.example.model.MonetizationRule
import com.example.model.PerformanceMetricItem
import com.example.model.PostItem
import com.example.model.PushDeliveryLog
import com.example.model.PushProviderConfig
import com.example.model.ReactionType
import com.example.model.ReelViewSettings
import com.example.model.SplashConfig
import com.example.model.UsageLimitTier
import com.example.model.UserProfile
import com.example.model.VerificationBadgeType
import com.example.model.VerificationRequest
import com.example.model.defaultOnboardingSlides
import com.example.ui.components.applyTokenSuggestion
import com.example.ui.components.avatarCacheKey
import com.example.ui.components.calculateProfileCompletionPercent
import com.example.ui.components.detectActiveSocialToken
import com.example.ui.components.extractHashtags
import com.example.ui.components.extractMentions
import com.example.ui.components.formatRelativeTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleUnitTest {
    @Test
    fun addition_isCorrect() {
        assertEquals(4, 2 + 2)
    }

    @Test
    fun reactionEnum_parsesSafely() {
        assertEquals(ReactionType.LOVE, ReactionType.fromRaw("love"))
        assertNull(ReactionType.fromRaw("unknown_value"))
    }

    @Test
    fun relativeTime_formatsRecentTimestamps() {
        assertEquals("Just now", formatRelativeTime(0L))
        assertEquals("Just now", formatRelativeTime(System.currentTimeMillis() - 5_000L))
    }

    @Test
    fun placeholderSecrets_areNotTreatedAsConfigured() {
        assertFalse(FirebaseProvider.isConfiguredSupabaseCredentials("https://YOUR_PROJECT_REF.supabase.co", "YOUR_SUPABASE_ANON_KEY"))
        assertTrue(FirebaseProvider.isConfiguredSupabaseCredentials("https://abcxyz.supabase.co", "sb_publishable_123"))
        assertTrue(FirebaseProvider.isConfiguredSupabaseCredentials("\"https://abcxyz.supabase.co\"", "\"sb_publishable_123\""))
        assertFalse(FirebaseProvider.isConfiguredValue("rzp_test_YOUR_KEY_ID", "YOUR_KEY_ID"))
        assertFalse(FirebaseProvider.isConfiguredValue("YOUR_THIRD_PARTY_SECRET", "YOUR_"))
        assertTrue(FirebaseProvider.isConfiguredValue("1234567890abcdef", "YOUR_"))
    }

    @Test
    fun verificationRequest_defaultsToPending() {
        val req = VerificationRequest(uid = "user_1", fullName = "Creator One")
        assertEquals("PENDING", req.status)
        assertEquals("Creator", req.category)
    }

    @Test
    fun verificationBadgeType_resolvesAllFourBadgesAndLegacyFallback() {
        assertEquals(VerificationBadgeType.BLUE, VerificationBadgeType.fromRaw("BLUE"))
        assertEquals(VerificationBadgeType.GOLD, VerificationBadgeType.fromRaw("gold"))
        assertEquals(VerificationBadgeType.BUSINESS, VerificationBadgeType.fromRaw("BUSINESS"))
        assertEquals(VerificationBadgeType.OFFICIAL, VerificationBadgeType.fromRaw("official"))
        assertEquals(VerificationBadgeType.BLUE, VerificationBadgeType.fromRaw(null, legacyVerified = true))
        assertEquals(VerificationBadgeType.NONE, VerificationBadgeType.fromRaw("UNKNOWN", legacyVerified = false))
    }

    @Test
    fun onboardingAndSplashDefaults_haveRequiredSevenSlides() {
        val slides = defaultOnboardingSlides()
        val splash = SplashConfig()
        assertEquals(7, slides.size)
        assertEquals(listOf(1, 2, 3, 4, 5, 6, 7), slides.map { it.order })
        assertTrue(splash.enabled)
        assertEquals("Meet Social Media", splash.appName)
    }

    @Test
    fun dailyLimitsAndAppUpdateDefaults_areConsistent() {
        val tier = UsageLimitTier()
        val usage = DailyUsageSnapshot(totalPosts = 3)
        val update = AppUpdateConfig(latestVersionCode = 5, minSupportedVersionCode = 3, forceUpdate = true)
        assertTrue(tier.limitsEnabled)
        assertEquals(10, tier.dailyPosts)
        assertEquals(7, tier.dailyPosts - usage.totalPosts)
        assertTrue(update.forceUpdate)
        assertEquals(5, update.latestVersionCode)
    }

    @Test
    fun supabaseAuthHeader_omitsBearerForPublishableKey() {
        assertFalse(shouldSendBearerForKey("sb_publishable_sampleKey123"))
        assertTrue(shouldSendBearerForKey("eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJyb2xlIjoiYW5vbiJ9.sig"))
    }

    @Test
    fun monetizationProgramAndRule_defaultsAndComparisonWork() {
        val prog = MonetizationProgram(name = "Reels Bonus")
        val rule = MonetizationRule(programId = "p1", title = "Min Followers", metricKey = "followersCount", minValue = 1000L)
        val prefs = FeedPreferences(blockedUids = mapOf("u_bad" to true))
        assertEquals("AND", prog.operator)
        assertEquals(">=", rule.comparator)
        assertTrue(prefs.blockedUids.containsKey("u_bad"))
    }

    @Test
    fun socialTextHelpers_extractTokensAndApplyAutocomplete() {
        val caption = "Hello @Alice_99 and @bob! Loving #MeetSocial #Android #MeetSocial"
        assertEquals(listOf("MeetSocial", "Android"), extractHashtags(caption))
        assertEquals(listOf("alice_99", "bob"), extractMentions(caption))

        val activeMention = detectActiveSocialToken("Say hi @al")
        assertNotNull(activeMention)
        assertEquals('@', activeMention?.prefix)
        assertEquals("al", activeMention?.query)
        assertEquals("Say hi @alice_99 ", applyTokenSuggestion("Say hi @al", activeMention!!, "alice_99"))

        val activeTag = detectActiveSocialToken("Built for #Meet")
        assertNotNull(activeTag)
        assertEquals('#', activeTag?.prefix)
        assertEquals("Built for #MeetSocial ", applyTokenSuggestion("Built for #Meet", activeTag!!, "#MeetSocial"))
        assertNull(detectActiveSocialToken("No active token here "))
    }

    @Test
    fun profileCompletionAndAvatarCacheKey_reflectProfileUpdates() {
        assertEquals(0, calculateProfileCompletionPercent(null))
        val partial = UserProfile(fullName = "Asha", username = "asha", bio = "Creator")
        assertEquals(33, calculateProfileCompletionPercent(partial))

        val complete = partial.copy(
            avatarUrl = "https://cdn.example.com/a.jpg",
            coverUrl = "https://cdn.example.com/c.jpg",
            birthday = "1999-05-12",
            gender = "Female",
            location = "Bengaluru",
            website = "https://meet.social"
        )
        assertEquals(100, calculateProfileCompletionPercent(complete))

        val keyV1 = avatarCacheKey("https://cdn.example.com/dp.jpg", 1000L)
        val keyV2 = avatarCacheKey("https://cdn.example.com/dp.jpg", 2000L)
        assertNotEquals(keyV1, keyV2)
        assertEquals("", avatarCacheKey("", 1000L))
    }

    @Test
    fun sanitizeDiagnosticText_redactsTokensKeysEmailsAndPhones() {
        val raw = "Auth Bearer eyJhbGciOi.payload.sig failed for dev@example.com with sb_publishable_abc123XYZ and +91 9876543210"
        val clean = sanitizeDiagnosticText(raw)
        assertFalse(clean.contains("eyJhbGciOi"))
        assertFalse(clean.contains("dev@example.com"))
        assertFalse(clean.contains("sb_publishable_abc123XYZ"))
        assertFalse(clean.contains("9876543210"))
        assertTrue(clean.contains("Bearer [REDACTED]"))
        assertTrue(clean.contains("[REDACTED_EMAIL]"))
        assertTrue(clean.contains("[REDACTED_KEY]"))
        assertTrue(clean.contains("[REDACTED_PHONE]"))
    }

    @Test
    fun mergeRankedPosts_deduplicatesAndPrefersFreshNewestFirst() {
        val cached = listOf(
            PostItem(postId = "p1", text = "old p1", createdAt = 100L),
            PostItem(postId = "p2", text = "cached p2", createdAt = 200L)
        )
        val fresh = listOf(
            PostItem(postId = "p1", text = "updated p1", createdAt = 150L),
            PostItem(postId = "p3", text = "brand new p3", createdAt = 300L)
        )
        val merged = mergeRankedPosts(cached, fresh)
        assertEquals(listOf("p3", "p2", "p1"), merged.map { it.postId })
        assertEquals("updated p1", merged.first { it.postId == "p1" }.text)
    }

    @Test
    fun pushTelemetryAndReelSettings_haveSafeDefaults() {
        val push = PushProviderConfig()
        val reelSettings = ReelViewSettings()
        val crash = CrashReportItem(crashId = "c1", screen = "Reels")
        val metric = PerformanceMetricItem(eventId = "m1", category = "STARTUP", name = "cold_start_ms", durationMs = 420L)
        assertEquals("FIREBASE", push.activeProvider)
        assertTrue(push.firebaseEnabled)
        assertFalse(push.oneSignalEnabled)
        assertEquals(3000L, reelSettings.minWatchMs)
        assertEquals(12, reelSettings.cooldownHours)
        assertEquals(20, reelSettings.rateLimitPerMinute)
        assertEquals("Reels", crash.screen)
        assertTrue(metric.success)
    }

    @Test
    fun edgePushClient_normalizesUrlsAndProviderNames() {
        assertEquals(
            "https://srbciqrrarvxrtjuyezd.supabase.co/functions/v1/push-provider-config",
            SupabaseEdgePushClient.buildFunctionUrl(
                "https://srbciqrrarvxrtjuyezd.supabase.co/",
                SupabaseEdgePushClient.FN_PUSH_PROVIDER_CONFIG
            )
        )
        assertEquals(
            "https://srbciqrrarvxrtjuyezd.supabase.co/functions/v1/send-test-push",
            SupabaseEdgePushClient.buildFunctionUrl(
                "https://srbciqrrarvxrtjuyezd.supabase.co",
                SupabaseEdgePushClient.FN_SEND_TEST_PUSH
            )
        )
        assertEquals("ONESIGNAL", SupabaseEdgePushClient.normalizeProvider("onesignal"))
        assertEquals("FIREBASE", SupabaseEdgePushClient.normalizeProvider("firebase"))
        assertEquals("FIREBASE", SupabaseEdgePushClient.normalizeProvider("unknown"))
        val logDefault = PushDeliveryLog()
        assertEquals("SENT", logDefault.status)
    }

    @Test
    fun firebaseKeyValidationAndFriendRequestDeduplication_workSafely() {
        assertTrue(isValidFirebaseKey("uid_abc123"))
        assertFalse(isValidFirebaseKey(""))
        assertFalse(isValidFirebaseKey("bad/uid"))
        assertFalse(isValidFirebaseKey("bad.uid"))
        assertFalse(isValidFirebaseKey("bad#uid$1"))

        val legacyReq = FriendRequestItem(requestId = "sender_1", fromUid = "", fromName = "Legacy", createdAt = 100L)
        assertEquals("sender_1", resolveFriendRequestSenderUid(legacyReq))

        val duplicateReqs = listOf(
            FriendRequestItem(requestId = "r1", fromUid = "u1", fromName = "Old", createdAt = 100L),
            FriendRequestItem(requestId = "r2", fromUid = "u1", fromName = "New", createdAt = 250L),
            FriendRequestItem(requestId = "bad/key", fromUid = "bad/key", fromName = "Invalid", createdAt = 300L),
            FriendRequestItem(requestId = "u2", fromUid = "", fromName = "ValidFallback", createdAt = 200L)
        )
        val cleaned = deduplicateFriendRequests(duplicateReqs)
        assertEquals(listOf("u1", "u2"), cleaned.map { it.fromUid })
        assertEquals("New", cleaned.first().fromName)
    }

    @Test
    fun deduplicatePosts_handlesDuplicateAndBlankIds() {
        val raw = listOf(
            PostItem(postId = "p1", authorId = "u1", createdAt = 100L),
            PostItem(postId = "p1", authorId = "u1", createdAt = 100L),
            PostItem(postId = "", authorId = "u2", createdAt = 200L),
            PostItem(postId = "", authorId = "u2", createdAt = 200L)
        )
        val result = deduplicatePosts(raw)
        assertEquals(3, result.size)
        assertTrue(result.all { it.postId.isNotBlank() })
        assertEquals(3, result.map { it.postId }.toSet().size)
    }

    @Test
    fun notificationRouter_channelsPreferencesAndDeepLinksWork() {
        assertEquals(MeetNotificationRouter.CHANNEL_MESSAGES, MeetNotificationRouter.channelForNotificationType("MESSAGE"))
        assertEquals(MeetNotificationRouter.CHANNEL_MESSAGES, MeetNotificationRouter.channelForNotificationType("GROUP_CHAT"))
        assertEquals(MeetNotificationRouter.CHANNEL_UPDATES, MeetNotificationRouter.channelForNotificationType("FORCED_UPDATE"))
        assertEquals(MeetNotificationRouter.CHANNEL_ALERTS, MeetNotificationRouter.channelForNotificationType("COMMENT"))

        // Security and forced updates bypass muteAll and category toggles
        assertTrue(
            MeetNotificationRouter.shouldDisplayNotificationForPrefs(
                type = "FORCED_UPDATE",
                muteAll = true,
                disableFriendRequest = true,
                disableLike = true,
                disableComment = true,
                disableMessage = true,
                disableGroupInvite = true,
                disablePageUpdate = true,
                disableEventReminder = true,
                disableVerificationStatus = true,
                disableMonetizationEligible = true,
                disableAdminAnnouncement = true,
                disableAppUpdate = true
            )
        )
        assertFalse(
            MeetNotificationRouter.shouldDisplayNotificationForPrefs(
                type = "LIKE",
                muteAll = false,
                disableFriendRequest = false,
                disableLike = true,
                disableComment = false,
                disableMessage = false,
                disableGroupInvite = false,
                disablePageUpdate = false,
                disableEventReminder = false,
                disableVerificationStatus = false,
                disableMonetizationEligible = false,
                disableAdminAnnouncement = false,
                disableAppUpdate = false
            )
        )

        assertEquals(
            NotificationRoute.Messenger(peerUid = "peer_42", chatId = "c_1"),
            MeetNotificationRouter.resolveNotificationRoute(
                type = "MESSAGE",
                deepLink = "https://meetsocial.app/chat/c_1?peerUid=peer_42",
                actorUid = "peer_42"
            )
        )
        assertEquals(
            NotificationRoute.AppUpdate,
            MeetNotificationRouter.resolveNotificationRoute(
                type = "APP_UPDATE",
                deepLink = "meetsocial://update"
            )
        )
        assertEquals(
            NotificationRoute.Profile("uid_99"),
            MeetNotificationRouter.resolveNotificationRoute(
                type = "FRIEND_ACCEPTED",
                deepLink = null,
                actorUid = "uid_99"
            )
        )
        assertEquals(
            NotificationRoute.Friends,
            MeetNotificationRouter.resolveNotificationRoute(
                type = "FRIEND_ACCEPTED",
                deepLink = "https://meetsocial.app/profile/bad/path",
                actorUid = "bad/actor"
            )
        )
    }

    @Test
    fun notificationPayloadExtraction_handlesForegroundAndFcmConsoleExtras() {
        assertEquals(
            MeetNotificationRouter.CHANNEL_UPDATES,
            MeetNotificationRouter.resolveValidChannelId("meet_social_updates", "LIKE")
        )
        assertEquals(
            MeetNotificationRouter.CHANNEL_MESSAGES,
            MeetNotificationRouter.resolveValidChannelId("invalid_channel", "MESSAGE")
        )

        val foregroundPayload = MeetNotificationRouter.extractLaunchPayload(
            extras = mapOf(
                "notif_type" to "MESSAGE",
                "actor_uid" to "user_1",
                "chat_id" to "chat_9",
                "deepLink" to "meetsocial://chat/chat_9?peerUid=user_1"
            )
        )
        assertNotNull(foregroundPayload)
        assertEquals("MESSAGE", foregroundPayload?.type)
        assertEquals("user_1", foregroundPayload?.actorUid)
        assertEquals("chat_9", foregroundPayload?.chatId)

        val terminatedConsolePayload = MeetNotificationRouter.extractLaunchPayload(
            extras = mapOf(
                "google.message_id" to "0:123456",
                "from" to "100200300",
                "type" to "COMMENT",
                "actorUid" to "commenter_7",
                "postId" to "post_55",
                "link" to "https://meetsocial.app/post/post_55"
            )
        )
        assertNotNull(terminatedConsolePayload)
        assertEquals("COMMENT", terminatedConsolePayload?.type)
        assertEquals("commenter_7", terminatedConsolePayload?.actorUid)
        assertEquals("post_55", terminatedConsolePayload?.targetId)
        assertEquals("https://meetsocial.app/post/post_55", terminatedConsolePayload?.deepLink)

        val plainSystemLaunch = MeetNotificationRouter.extractLaunchPayload(
            extras = mapOf(
                "google.message_id" to "0:123456",
                "from" to "100200300"
            )
        )
        assertNull(plainSystemLaunch)
    }

    @Test
    fun feedRanker_randomizesOrderPreventsConsecutiveAuthorsAndRotatesSeenPosts() {
        val posts = listOf(
            PostItem(postId = "p1", authorId = "a1", type = "TEXT", createdAt = 1000L),
            PostItem(postId = "p2", authorId = "a1", type = "PHOTO", createdAt = 900L),
            PostItem(postId = "p3", authorId = "a1", type = "VIDEO", createdAt = 800L),
            PostItem(postId = "p4", authorId = "a2", type = "TEXT", createdAt = 700L),
            PostItem(postId = "p5", authorId = "a2", type = "PHOTO", createdAt = 600L),
            PostItem(postId = "p6", authorId = "a3", type = "POLL", createdAt = 500L),
            PostItem(postId = "p7", authorId = "a4", type = "TEXT", createdAt = 400L),
            PostItem(postId = "p8", authorId = "a5", type = "PHOTO", createdAt = 300L),
            PostItem(postId = "p1", authorId = "a1", type = "TEXT", createdAt = 1000L) // duplicate
        )

        // 1. Different seeds yield different top posts (not stuck strictly chronological)
        val firstIds = (1L..15L).map { seed ->
            MeetFeedRanker.rankAndDiversifyPosts(posts = posts, feedSeed = seed * 9973L).first().postId
        }.toSet()
        assertTrue("Expected randomized seeds to vary first post, got $firstIds", firstIds.size >= 3)

        // 2. Deduplicated & no back-to-back consecutive same author when balanced authors exist
        val balanced = listOf(
            PostItem(postId = "b1", authorId = "u1", type = "TEXT", createdAt = 100L),
            PostItem(postId = "b2", authorId = "u1", type = "TEXT", createdAt = 200L),
            PostItem(postId = "b3", authorId = "u2", type = "PHOTO", createdAt = 300L),
            PostItem(postId = "b4", authorId = "u2", type = "PHOTO", createdAt = 400L),
            PostItem(postId = "b5", authorId = "u3", type = "POLL", createdAt = 500L),
            PostItem(postId = "b6", authorId = "u3", type = "VIDEO", createdAt = 600L)
        )
        val rankedBalanced = MeetFeedRanker.rankAndDiversifyPosts(posts = balanced, feedSeed = 42L)
        assertEquals(6, rankedBalanced.size)
        for (i in 1 until rankedBalanced.size) {
            assertNotEquals(
                "Authors must not appear consecutively at index $i",
                rankedBalanced[i - 1].authorId,
                rankedBalanced[i].authorId
            )
        }

        // 3. Unseen posts strictly precede seen & recently-fronted posts, and previous #1 rotates out
        val exposures = mapOf(
            "p1" to PostExposure(viewCount = 2, lastSeenAt = 5000L),
            "p4" to PostExposure(viewCount = 1, lastSeenAt = 4000L)
        )
        val rotated = MeetFeedRanker.rankAndDiversifyPosts(
            posts = posts,
            feedSeed = 123456L,
            exposureMap = exposures,
            recentlyFrontedIds = setOf("p1", "p4"),
            previousFirstPostId = "p6"
        )
        assertEquals(8, rotated.size)
        assertNotEquals("p6", rotated.first().postId)
        val p1Idx = rotated.indexOfFirst { it.postId == "p1" }
        val unseenMinIdx = rotated.indexOfFirst { it.postId !in setOf("p1", "p4", "p6") }
        assertTrue("Unseen post should appear before seen & recently-fronted p1", unseenMinIdx < p1Idx)
    }

    @Test
    fun meetAuthValidator_validatesEmailPasswordNameAndStrength() {
        assertNotNull(MeetAuthValidator.validateEmail(""))
        assertNotNull(MeetAuthValidator.validateEmail("not-an-email"))
        assertNull(MeetAuthValidator.validateEmail("  user.name+1@meetsocial.app "))

        assertNotNull(MeetAuthValidator.validateFullName("A"))
        assertNotNull(MeetAuthValidator.validateFullName("x".repeat(81)))
        assertNull(MeetAuthValidator.validateFullName("Asha Roy"))

        assertNotNull(MeetAuthValidator.validatePassword("", isSignUp = false))
        assertNotNull(MeetAuthValidator.validatePassword("12345", isSignUp = false))
        assertNotNull(MeetAuthValidator.validatePassword("abc 123", isSignUp = true))
        assertNull(MeetAuthValidator.validatePassword("Pass@1234", isSignUp = true))

        assertNotNull(MeetAuthValidator.validateConfirmPassword("Pass@1234", ""))
        assertNotNull(MeetAuthValidator.validateConfirmPassword("Pass@1234", "Pass@9999"))
        assertNull(MeetAuthValidator.validateConfirmPassword("Pass@1234", "Pass@1234"))

        assertEquals(PasswordStrength.EMPTY, MeetAuthValidator.evaluatePasswordStrength(""))
        assertEquals(PasswordStrength.WEAK, MeetAuthValidator.evaluatePasswordStrength("12345"))
        assertEquals(PasswordStrength.WEAK, MeetAuthValidator.evaluatePasswordStrength("abcdef"))
        assertEquals(PasswordStrength.MEDIUM, MeetAuthValidator.evaluatePasswordStrength("Abcdef12"))
        assertEquals(PasswordStrength.STRONG, MeetAuthValidator.evaluatePasswordStrength("Abcdef12!@#"))
    }

    @Test
    fun dynamicShareUrlsAndShortDeepLinks_resolveCorrectly() {
        assertEquals("https://meet.slstrms.com", RuntimeConfigStore.normalizeShareDomain("meet.slstrms.com/"))
        assertEquals("https://meetsocial.app", RuntimeConfigStore.normalizeShareDomain(""))

        RuntimeConfigStore.updateShareConfig(com.example.model.ShareUrlConfig(baseDomain = "https://share.meet.in/", sharingEnabled = true))
        assertEquals("https://share.meet.in/p/post_abc123", RuntimeConfigStore.buildPostShareUrl("post_abc123"))
        assertEquals("https://share.meet.in/r/reel_xyz789", RuntimeConfigStore.buildReelShareUrl("reel_xyz789"))

        assertEquals(
            NotificationRoute.Post("post_abc123"),
            MeetNotificationRouter.resolveNotificationRoute("", "https://share.meet.in/p/post_abc123")
        )
        assertEquals(
            NotificationRoute.Reel("reel_xyz789"),
            MeetNotificationRouter.resolveNotificationRoute("", "https://share.meet.in/r/reel_xyz789")
        )
        assertEquals(
            NotificationRoute.Reel("reel_55"),
            MeetNotificationRouter.resolveNotificationRoute("REEL_LIKE", "meetsocial://r/reel_55")
        )
        assertEquals(
            NotificationRoute.StarsWallet,
            MeetNotificationRouter.resolveNotificationRoute("STARS_CREDITED", "meetsocial://wallet")
        )
        assertEquals(
            NotificationRoute.Feed,
            MeetNotificationRouter.resolveNotificationRoute("", "https://share.meet.in/p/invalid/key")
        )
        RuntimeConfigStore.updateShareConfig(com.example.model.ShareUrlConfig())
    }

    @Test
    fun manualUpiUtrValidationAndStarsDefaults_enforceFormatAndSeed() {
        assertEquals("UTR4455667788", StarsWalletViewModel.normalizeUtr("  utr 4455 667788 "))
        assertTrue(StarsWalletViewModel.isValidUtr("UTR4455667788"))
        assertFalse(StarsWalletViewModel.isValidUtr("SHORT"))
        assertFalse(StarsWalletViewModel.isValidUtr("BAD-CHAR-UTR-123"))
        assertEquals(5, defaultStarPackages().size)
        assertEquals(5, defaultVirtualGifts().size)
        assertTrue(defaultVirtualGifts().all { it.starCost > 0 && it.active })
    }

    private fun shouldSendBearerForKey(key: String): Boolean {
        val clean = key.trim().trim('"')
        return clean.isNotBlank() &&
            !clean.startsWith("sb_publishable_") &&
            !clean.startsWith("sb_secret_") &&
            clean.count { it == '.' } == 2
    }
}
