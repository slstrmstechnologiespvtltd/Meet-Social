package com.example.fcm

import com.example.core.isValidFirebaseKey

sealed class NotificationRoute {
    data object Feed : NotificationRoute()
    data object Friends : NotificationRoute()
    data class Messenger(val peerUid: String? = null, val chatId: String? = null) : NotificationRoute()
    data class GroupChat(val chatId: String? = null) : NotificationRoute()
    data class Profile(val uid: String) : NotificationRoute()
    data class Post(val postId: String) : NotificationRoute()
    data class Reel(val reelId: String? = null) : NotificationRoute()
    data object StarsWallet : NotificationRoute()
    data object Reels : NotificationRoute()
    data object Groups : NotificationRoute()
    data object Pages : NotificationRoute()
    data object Events : NotificationRoute()
    data object CreatorStudio : NotificationRoute()
    data object Notifications : NotificationRoute()
    data object AppUpdate : NotificationRoute()
}

object MeetNotificationRouter {
    const val CHANNEL_ALERTS = "meet_social_alerts"
    const val CHANNEL_MESSAGES = "meet_social_messages"
    const val CHANNEL_UPDATES = "meet_social_updates"

    val validChannels = setOf(CHANNEL_ALERTS, CHANNEL_MESSAGES, CHANNEL_UPDATES)

    fun resolveValidChannelId(requestedChannelId: String?, type: String): String {
        val candidate = requestedChannelId?.trim().orEmpty()
        return if (candidate in validChannels) candidate else channelForNotificationType(type)
    }

    fun channelForNotificationType(type: String): String {
        return when (type.trim().uppercase()) {
            "MESSAGE", "GROUP_CHAT" -> CHANNEL_MESSAGES
            "APP_UPDATE", "FORCED_UPDATE", "ADMIN_ANNOUNCEMENT", "SECURITY_ALERT", "SYSTEM" -> CHANNEL_UPDATES
            else -> CHANNEL_ALERTS
        }
    }

    data class ExtractedNotificationPayload(
        val deepLink: String? = null,
        val type: String = "",
        val actorUid: String = "",
        val targetId: String = "",
        val chatId: String = ""
    )

    /**
     * Parses launch parameters from both foreground service intents (snake_case)
     * and FCM HTTP v1 / Firebase Console system-tray notification taps (camelCase data extras).
     */
    fun extractLaunchPayload(
        extras: Map<String, String?>,
        dataUri: String? = null
    ): ExtractedNotificationPayload? {
        fun firstNonBlank(vararg keys: String): String {
            for (key in keys) {
                val value = extras[key]?.trim().orEmpty()
                if (value.isNotEmpty()) return value
            }
            return ""
        }

        val deepLink = dataUri?.trim()?.takeIf { it.isNotEmpty() }
            ?: firstNonBlank("deepLink", "deep_link", "link").takeIf { it.isNotEmpty() }
        val type = firstNonBlank("notif_type", "type")
        val actorUid = firstNonBlank("actor_uid", "actorUid", "senderUid", "uid")
        val targetId = firstNonBlank("target_id", "targetId", "postId", "post_id", "reelId", "reel_id")
        val chatId = firstNonBlank("chat_id", "chatId")

        if (deepLink == null && type.isEmpty() && actorUid.isEmpty() && targetId.isEmpty() && chatId.isEmpty()) {
            return null
        }

        return ExtractedNotificationPayload(
            deepLink = deepLink,
            type = type,
            actorUid = actorUid,
            targetId = targetId,
            chatId = chatId
        )
    }

    fun shouldDisplayNotificationForPrefs(
        type: String,
        muteAll: Boolean,
        disableFriendRequest: Boolean,
        disableLike: Boolean,
        disableComment: Boolean,
        disableMessage: Boolean,
        disableGroupInvite: Boolean,
        disablePageUpdate: Boolean,
        disableEventReminder: Boolean,
        disableVerificationStatus: Boolean,
        disableMonetizationEligible: Boolean,
        disableAdminAnnouncement: Boolean,
        disableAppUpdate: Boolean
    ): Boolean {
        val normalized = type.trim().uppercase()
        if (normalized == "FORCED_UPDATE" || normalized == "SECURITY_ALERT") {
            return true
        }
        if (muteAll) return false
        return when (normalized) {
            "FRIEND_REQUEST", "FRIEND_ACCEPTED", "FOLLOW" -> !disableFriendRequest
            "LIKE", "REACTION" -> !disableLike
            "COMMENT", "REPLY", "MENTION", "TAG" -> !disableComment
            "MESSAGE", "GROUP_CHAT" -> !disableMessage
            "GROUP", "GROUP_JOIN", "GROUP_POST" -> !disableGroupInvite
            "PAGE", "PAGE_FOLLOW", "PAGE_REVIEW" -> !disablePageUpdate
            "EVENT", "EVENT_REMINDER" -> !disableEventReminder
            "VERIFICATION_UPDATE" -> !disableVerificationStatus
            "PAYMENT_UPDATE", "MONETIZATION_ELIGIBLE", "GIFT_RECEIVED", "STARS_CREDITED" -> !disableMonetizationEligible
            "ADMIN_ANNOUNCEMENT", "SYSTEM" -> !disableAdminAnnouncement
            "APP_UPDATE" -> !disableAppUpdate
            else -> true
        }
    }

    fun resolveNotificationRoute(
        type: String,
        deepLink: String?,
        actorUid: String = "",
        targetId: String = ""
    ): NotificationRoute {
        val parsed = parseDeepLink(deepLink)
        if (parsed != null) {
            val pathSegments = parsed.segments
            val query = parsed.queryParams
            val first = pathSegments.firstOrNull()?.lowercase().orEmpty()
            val second = pathSegments.getOrNull(1).orEmpty()

            when (first) {
                "friends" -> return NotificationRoute.Friends
                "chat", "messenger" -> {
                    val peer = query["peerUid"]?.takeIf { isValidFirebaseKey(it) }
                        ?: query["uid"]?.takeIf { isValidFirebaseKey(it) }
                        ?: actorUid.takeIf { isValidFirebaseKey(it) }
                    val chat = query["chatId"]?.takeIf { isValidFirebaseKey(it) }
                        ?: second.takeIf { isValidFirebaseKey(it) }
                        ?: targetId.takeIf { isValidFirebaseKey(it) }
                    return NotificationRoute.Messenger(peerUid = peer, chatId = chat)
                }
                "group-chat", "group_chat" -> {
                    val chat = query["chatId"]?.takeIf { isValidFirebaseKey(it) }
                        ?: second.takeIf { isValidFirebaseKey(it) }
                        ?: targetId.takeIf { isValidFirebaseKey(it) }
                    return NotificationRoute.GroupChat(chatId = chat)
                }
                "profile" -> {
                    val uid = pathSegments.drop(1).joinToString("/").ifBlank { query["uid"].orEmpty() }.ifBlank { actorUid }
                    if (isValidFirebaseKey(uid)) return NotificationRoute.Profile(uid)
                }
                "p", "post" -> {
                    val rawPost = if (pathSegments.size > 2) {
                        pathSegments.drop(1).joinToString("/")
                    } else {
                        second
                    }
                    val postId = rawPost.ifBlank { query["postId"].orEmpty() }.ifBlank { targetId }
                    if (postId.isNotBlank() && isValidFirebaseKey(postId)) {
                        return NotificationRoute.Post(postId)
                    }
                    return NotificationRoute.Feed
                }
                "r", "reel" -> {
                    val rawReel = if (pathSegments.size > 2) {
                        pathSegments.drop(1).joinToString("/")
                    } else {
                        second
                    }
                    val reelId = rawReel.ifBlank { query["reelId"].orEmpty() }.ifBlank { targetId }
                    return if (reelId.isNotBlank() && isValidFirebaseKey(reelId)) {
                        NotificationRoute.Reel(reelId)
                    } else {
                        NotificationRoute.Reels
                    }
                }
                "reels" -> {
                    val reelId = second.ifBlank { query["reelId"].orEmpty() }
                    return if (reelId.isNotBlank() && isValidFirebaseKey(reelId)) {
                        NotificationRoute.Reel(reelId)
                    } else {
                        NotificationRoute.Reels
                    }
                }
                "wallet", "stars" -> return NotificationRoute.StarsWallet
                "groups" -> return NotificationRoute.Groups
                "pages" -> return NotificationRoute.Pages
                "events" -> return NotificationRoute.Events
                "creator-studio", "monetization" -> return NotificationRoute.CreatorStudio
                "update", "app-update" -> return NotificationRoute.AppUpdate
                "notifications" -> return NotificationRoute.Notifications
            }
        }

        val cleanActor = actorUid.trim().takeIf { isValidFirebaseKey(it) }
        val cleanTarget = targetId.trim().takeIf { isValidFirebaseKey(it) }
        return when (type.trim().uppercase()) {
            "FRIEND_REQUEST" -> NotificationRoute.Friends
            "FRIEND_ACCEPTED", "FOLLOW", "VERIFICATION_UPDATE" -> {
                if (cleanActor != null) NotificationRoute.Profile(cleanActor)
                else NotificationRoute.Friends
            }
            "MESSAGE" -> NotificationRoute.Messenger(peerUid = cleanActor, chatId = cleanTarget)
            "GROUP_CHAT" -> NotificationRoute.GroupChat(chatId = cleanTarget)
            "LIKE", "REACTION", "COMMENT", "REPLY", "MENTION", "TAG" -> {
                when {
                    cleanTarget != null -> NotificationRoute.Post(cleanTarget)
                    cleanActor != null -> NotificationRoute.Profile(cleanActor)
                    else -> NotificationRoute.Feed
                }
            }
            "REEL", "REEL_LIKE", "GIFT_RECEIVED" -> {
                if (cleanTarget != null) NotificationRoute.Reel(cleanTarget) else NotificationRoute.Reels
            }
            "STARS_CREDITED", "STARS_WALLET" -> NotificationRoute.StarsWallet
            "GROUP", "GROUP_JOIN", "GROUP_POST" -> NotificationRoute.Groups
            "PAGE", "PAGE_FOLLOW", "PAGE_REVIEW" -> NotificationRoute.Pages
            "EVENT", "EVENT_REMINDER" -> NotificationRoute.Events
            "PAYMENT_UPDATE", "MONETIZATION_ELIGIBLE" -> NotificationRoute.CreatorStudio
            "APP_UPDATE", "FORCED_UPDATE" -> NotificationRoute.AppUpdate
            "ADMIN_ANNOUNCEMENT", "SYSTEM", "SECURITY_ALERT" -> NotificationRoute.Notifications
            "" -> when {
                cleanTarget != null -> NotificationRoute.Post(cleanTarget)
                cleanActor != null -> NotificationRoute.Profile(cleanActor)
                else -> NotificationRoute.Notifications
            }
            else -> NotificationRoute.Notifications
        }
    }

    private data class ParsedLink(
        val segments: List<String>,
        val queryParams: Map<String, String>
    )

    private fun parseDeepLink(raw: String?): ParsedLink? {
        val link = raw?.trim().orEmpty()
        if (link.isBlank()) return null

        val queryStart = link.indexOf('?')
        val pathPart = if (queryStart >= 0) link.substring(0, queryStart) else link
        val queryPart = if (queryStart >= 0 && queryStart + 1 < link.length) link.substring(queryStart + 1) else ""

        val stripped = when {
            pathPart.startsWith("https://", ignoreCase = true) ||
                pathPart.startsWith("http://", ignoreCase = true) -> {
                val schemeEnd = pathPart.indexOf("://")
                val afterScheme = pathPart.substring(schemeEnd + 3)
                val slashIdx = afterScheme.indexOf('/')
                if (slashIdx >= 0) afterScheme.substring(slashIdx) else "/"
            }
            pathPart.startsWith("meetsocial://", ignoreCase = true) ->
                pathPart.substring("meetsocial://".length)
            pathPart.startsWith("/") -> pathPart
            else -> return null
        }

        val segments = stripped.split('/').map { it.trim() }.filter { it.isNotEmpty() }
        val queryParams = LinkedHashMap<String, String>()
        if (queryPart.isNotBlank()) {
            for (pair in queryPart.split('&')) {
                val eq = pair.indexOf('=')
                if (eq > 0) {
                    val k = pair.substring(0, eq).trim()
                    val v = pair.substring(eq + 1).trim()
                    if (k.isNotEmpty() && v.isNotEmpty()) {
                        queryParams[k] = v
                    }
                }
            }
        }
        return ParsedLink(segments = segments, queryParams = queryParams)
    }
}
