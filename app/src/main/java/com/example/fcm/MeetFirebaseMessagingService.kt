package com.example.fcm

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.BuildConfig
import com.example.MainActivity
import com.example.R
import com.example.core.FirebaseProvider
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.tasks.await

class MeetFirebaseMessagingService : FirebaseMessagingService() {

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onNewToken(token: String) {
        super.onNewToken(token)
        NotificationPrefsLocalStore.saveLastKnownFcmToken(applicationContext, token)
        registerTokenInRtdb(applicationContext, token)
    }

    override fun onDeletedMessages() {
        super.onDeletedMessages()
        Log.d(TAG, "FCM deleted pending messages; device will sync latest state on resume.")
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        val data = message.data
        val type = data["type"]?.ifBlank { "GENERAL" } ?: "GENERAL"
        val clickActionLink = message.notification?.clickAction
            ?.trim()
            ?.takeIf { it.contains("://") || it.startsWith("/") }
        val deepLink = data["deepLink"]?.takeIf { it.isNotBlank() }
            ?: data["deep_link"]?.takeIf { it.isNotBlank() }
            ?: data["link"]?.takeIf { it.isNotBlank() }
            ?: message.notification?.link?.toString()?.takeIf { it.isNotBlank() }
            ?: clickActionLink
        val actorUid = data["actorUid"]?.ifBlank { null }
            ?: data["senderUid"]?.ifBlank { null }
            ?: data["uid"].orEmpty()
        val targetId = data["targetId"]?.ifBlank { null }
            ?: data["postId"].orEmpty()
        val chatId = data["chatId"].orEmpty()
        val requestedChannelId = data["channelId"]?.takeIf { it.isNotBlank() }
            ?: message.notification?.channelId
        val dedupKey = data["notificationId"]?.takeIf { it.isNotBlank() }
            ?: message.messageId?.takeIf { it.isNotBlank() }
            ?: ""

        if (dedupKey.isNotBlank() && !NotificationPrefsLocalStore.markAndCheckIsNew(applicationContext, dedupKey)) {
            return
        }

        val currentUid = FirebaseProvider.authOrNull(applicationContext)?.currentUser?.uid
        if (!NotificationPrefsLocalStore.shouldDisplayNotification(applicationContext, type, currentUid)) {
            return
        }

        val title = message.notification?.title?.takeIf { it.isNotBlank() }
            ?: data["title"]?.takeIf { it.isNotBlank() }
            ?: getString(R.string.app_name)
        val body = message.notification?.body?.takeIf { it.isNotBlank() }
            ?: data["body"]?.takeIf { it.isNotBlank() }
            ?: data["message"]?.takeIf { it.isNotBlank() }
            ?: getString(R.string.notification_default_body)

        showNotification(
            title = title,
            body = body,
            deepLink = deepLink,
            type = type,
            requestedChannelId = requestedChannelId,
            actorUid = actorUid,
            targetId = targetId,
            chatId = chatId,
            dedupKey = dedupKey
        )
    }

    private fun showNotification(
        title: String,
        body: String,
        deepLink: String?,
        type: String,
        requestedChannelId: String?,
        actorUid: String,
        targetId: String,
        chatId: String,
        dedupKey: String
    ) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        ensureChannels(manager)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                Log.w(TAG, "POST_NOTIFICATIONS not granted; skipping system tray notification")
                return
            }
        }
        if (!NotificationManagerCompat.from(this).areNotificationsEnabled()) {
            Log.w(TAG, "Notifications disabled by user in system settings")
            return
        }

        val channelId = MeetNotificationRouter.resolveValidChannelId(requestedChannelId, type)

        val parsedUri = deepLink?.takeIf { it.isNotBlank() }?.let { raw ->
            runCatching { Uri.parse(raw) }
                .getOrNull()
                ?.takeIf { it.scheme?.equals("https", true) == true || it.scheme?.equals("http", true) == true || it.scheme?.equals("meetsocial", true) == true }
        }
        val intent = if (parsedUri != null) {
            Intent(Intent.ACTION_VIEW, parsedUri, this, MainActivity::class.java)
        } else {
            Intent(this, MainActivity::class.java)
        }.apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("notif_type", type)
            if (actorUid.isNotBlank()) putExtra("actor_uid", actorUid)
            if (targetId.isNotBlank()) putExtra("target_id", targetId)
            if (chatId.isNotBlank()) putExtra("chat_id", chatId)
            if (!deepLink.isNullOrBlank()) putExtra("deepLink", deepLink)
        }

        val notificationId = if (dedupKey.isNotBlank()) {
            val hash = dedupKey.hashCode() and 0x7FFFFFFF
            if (hash == 0) fallbackNotificationSeq.incrementAndGet() else hash
        } else {
            fallbackNotificationSeq.incrementAndGet()
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val category = when (channelId) {
            CHANNEL_MESSAGES -> NotificationCompat.CATEGORY_MESSAGE
            CHANNEL_UPDATES -> NotificationCompat.CATEGORY_STATUS
            else -> NotificationCompat.CATEGORY_SOCIAL
        }

        val builder = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(R.drawable.ic_meet_notification)
            .setColor(ContextCompat.getColor(this, R.color.purple_500))
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setCategory(category)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setContentIntent(pendingIntent)

        val normalizedType = type.trim().uppercase()
        if (normalizedType == "MESSAGE" || normalizedType == "GROUP_CHAT") {
            val threadKey = chatId.ifBlank { actorUid }.ifBlank { "direct" }
            builder.setGroup("meet_chat_$threadKey")
        }

        try {
            manager.notify(notificationId, builder.build())
        } catch (se: SecurityException) {
            Log.w(TAG, "SecurityException posting notification: ${se.message}")
        }
    }

    companion object {
        private const val TAG = "MeetFCM"
        const val CHANNEL_ALERTS = MeetNotificationRouter.CHANNEL_ALERTS
        const val CHANNEL_MESSAGES = MeetNotificationRouter.CHANNEL_MESSAGES
        const val CHANNEL_UPDATES = MeetNotificationRouter.CHANNEL_UPDATES
        private val DEFAULT_TOPICS = listOf("meet_all_users", "meet_updates", "meet_announcements")
        private val fallbackNotificationSeq = AtomicInteger(1000)

        fun ensureChannels(context: Context) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            ensureChannels(manager)
        }

        fun ensureChannels(manager: NotificationManager) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val channels = listOf(
                    NotificationChannel(CHANNEL_ALERTS, "Social Alerts", NotificationManager.IMPORTANCE_HIGH).apply {
                        enableVibration(true)
                        enableLights(true)
                        setShowBadge(true)
                        description = "Likes, comments, mentions, friend requests, followers, groups, events, verification & monetization alerts"
                    },
                    NotificationChannel(CHANNEL_MESSAGES, "Messenger", NotificationManager.IMPORTANCE_HIGH).apply {
                        enableVibration(true)
                        enableLights(true)
                        setShowBadge(true)
                        description = "Direct and group chat messages"
                    },
                    NotificationChannel(CHANNEL_UPDATES, "App Updates & Announcements", NotificationManager.IMPORTANCE_HIGH).apply {
                        enableVibration(true)
                        enableLights(true)
                        setShowBadge(true)
                        description = "Admin notices, app updates, and security alerts"
                    }
                )
                channels.forEach { manager.createNotificationChannel(it) }
            }
        }

        fun registerTokenInRtdb(context: Context, token: String) {
            if (token.isBlank()) return
            if (BuildConfig.DEBUG) {
                Log.d(TAG, "FCM registration token: $token")
            }
            NotificationPrefsLocalStore.saveLastKnownFcmToken(context, token)
            val auth = FirebaseProvider.authOrNull(context) ?: return
            val uid = auth.currentUser?.uid ?: return
            val rtdb = FirebaseProvider.rtdbOrNull(context) ?: return
            val deviceId = NotificationPrefsLocalStore.getOrCreateDeviceId(context)
            rtdb.getReference("fcm_tokens/$uid/$deviceId").setValue(
                mapOf(
                    "token" to token,
                    "platform" to "android",
                    "sdkInt" to Build.VERSION.SDK_INT,
                    "appVersionCode" to BuildConfig.VERSION_CODE,
                    "updatedAt" to System.currentTimeMillis()
                )
            ).addOnFailureListener { e ->
                Log.w(TAG, "Failed to save FCM token: ${e.message}")
            }
        }

        @Suppress("DEPRECATION")
        suspend fun getCurrentFcmToken(context: Context): String? {
            if (!FirebaseProvider.isFirebaseReady(context)) return null
            return runCatching {
                val messaging = FirebaseMessaging.getInstance()
                messaging.isAutoInitEnabled = true
                messaging.token.await()?.trim()?.takeIf { it.isNotEmpty() }
            }.getOrNull()
        }

        suspend fun syncCurrentFcmToken(context: Context) {
            if (!FirebaseProvider.isFirebaseReady(context)) return
            NotificationPrefsLocalStore.getLastKnownFcmToken(context)?.let { pending ->
                registerTokenInRtdb(context, pending)
            }
            try {
                val token = getCurrentFcmToken(context)
                if (!token.isNullOrBlank()) {
                    registerTokenInRtdb(context, token)
                }
            } catch (e: Exception) {
                Log.w(TAG, "FCM token sync skipped: ${e.message}")
            }
        }

        suspend fun subscribeToDefaultTopics(context: Context) {
            if (!FirebaseProvider.isFirebaseReady(context)) return
            val messaging = runCatching { FirebaseMessaging.getInstance() }.getOrNull() ?: return
            DEFAULT_TOPICS.forEach { topic ->
                runCatching { messaging.subscribeToTopic(topic).await() }
                    .onFailure { e -> Log.w(TAG, "Topic subscribe failed ($topic): ${e.message}") }
            }
        }

        suspend fun unregisterTokenOnSignOut(context: Context, uid: String) {
            if (uid.isBlank() || !FirebaseProvider.isFirebaseReady(context)) return
            val deviceId = NotificationPrefsLocalStore.getOrCreateDeviceId(context)
            runCatching {
                FirebaseProvider.rtdbOrNull(context)
                    ?.getReference("fcm_tokens/$uid/$deviceId")
                    ?.removeValue()
                    ?.await()
            }.onFailure { e ->
                Log.w(TAG, "Failed to remove FCM token on sign-out: ${e.message}")
            }
            NotificationPrefsLocalStore.clearActiveUser(context)
        }
    }
}
