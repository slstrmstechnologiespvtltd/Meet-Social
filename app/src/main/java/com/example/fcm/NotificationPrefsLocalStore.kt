package com.example.fcm

import android.content.Context
import android.provider.Settings
import com.example.model.NotificationPreferences
import java.util.UUID

object NotificationPrefsLocalStore {
    private const val PREFS_NAME = "meet_notification_prefs"
    private const val KEY_ACTIVE_UID = "active_uid"
    private const val KEY_DEVICE_ID = "device_id"
    private const val KEY_DEDUP_IDS = "recent_dedup_ids"
    private const val KEY_LAST_FCM_TOKEN = "last_fcm_token"
    private const val MAX_DEDUP_IDS = 100

    fun saveLastKnownFcmToken(context: Context, token: String) {
        val clean = token.trim()
        if (clean.isEmpty()) return
        val sp = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        sp.edit().putString(KEY_LAST_FCM_TOKEN, clean).apply()
    }

    fun getLastKnownFcmToken(context: Context): String? {
        val sp = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return sp.getString(KEY_LAST_FCM_TOKEN, null)?.trim()?.takeIf { it.isNotEmpty() }
    }

    fun getOrCreateDeviceId(context: Context): String {
        val sp = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val cached = sp.getString(KEY_DEVICE_ID, null)?.trim().orEmpty()
        if (cached.isNotBlank()) return cached

        val androidId = runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
        }.getOrNull().orEmpty()
        val sanitized = androidId.replace(Regex("[^A-Za-z0-9_-]"), "_").trim('_')
        val resolved = if (sanitized.isNotBlank() && sanitized != "9774d56d682e549c") {
            sanitized
        } else {
            "dev_${UUID.randomUUID().toString().replace("-", "").take(16)}"
        }
        sp.edit().putString(KEY_DEVICE_ID, resolved).apply()
        return resolved
    }

    fun savePreferences(context: Context, uid: String, prefs: NotificationPreferences) {
        if (uid.isBlank()) return
        val sp = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val p = "uid_${uid}_"
        sp.edit()
            .putString(KEY_ACTIVE_UID, uid)
            .putBoolean("${p}muteAll", prefs.muteAll)
            .putBoolean("${p}friendReq", prefs.disable_friend_request)
            .putBoolean("${p}like", prefs.disable_like)
            .putBoolean("${p}comment", prefs.disable_comment)
            .putBoolean("${p}message", prefs.disable_message)
            .putBoolean("${p}group", prefs.disable_group_invite)
            .putBoolean("${p}page", prefs.disable_page_update)
            .putBoolean("${p}event", prefs.disable_event_reminder)
            .putBoolean("${p}verification", prefs.disable_verification_status)
            .putBoolean("${p}monetization", prefs.disable_monetization_eligible)
            .putBoolean("${p}admin", prefs.disable_admin_announcement)
            .putBoolean("${p}update", prefs.disable_app_update)
            .apply()
    }

    fun loadPreferences(context: Context, uid: String? = null): NotificationPreferences {
        val sp = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val resolvedUid = uid?.takeIf { it.isNotBlank() } ?: sp.getString(KEY_ACTIVE_UID, "").orEmpty()
        if (resolvedUid.isBlank()) return NotificationPreferences()
        val p = "uid_${resolvedUid}_"
        return NotificationPreferences(
            muteAll = sp.getBoolean("${p}muteAll", false),
            disable_friend_request = sp.getBoolean("${p}friendReq", false),
            disable_like = sp.getBoolean("${p}like", false),
            disable_comment = sp.getBoolean("${p}comment", false),
            disable_message = sp.getBoolean("${p}message", false),
            disable_group_invite = sp.getBoolean("${p}group", false),
            disable_page_update = sp.getBoolean("${p}page", false),
            disable_event_reminder = sp.getBoolean("${p}event", false),
            disable_verification_status = sp.getBoolean("${p}verification", false),
            disable_monetization_eligible = sp.getBoolean("${p}monetization", false),
            disable_admin_announcement = sp.getBoolean("${p}admin", false),
            disable_app_update = sp.getBoolean("${p}update", false)
        )
    }

    fun shouldDisplayNotification(context: Context, type: String, uid: String? = null): Boolean {
        val prefs = loadPreferences(context, uid)
        return MeetNotificationRouter.shouldDisplayNotificationForPrefs(
            type = type,
            muteAll = prefs.muteAll,
            disableFriendRequest = prefs.disable_friend_request,
            disableLike = prefs.disable_like,
            disableComment = prefs.disable_comment,
            disableMessage = prefs.disable_message,
            disableGroupInvite = prefs.disable_group_invite,
            disablePageUpdate = prefs.disable_page_update,
            disableEventReminder = prefs.disable_event_reminder,
            disableVerificationStatus = prefs.disable_verification_status,
            disableMonetizationEligible = prefs.disable_monetization_eligible,
            disableAdminAnnouncement = prefs.disable_admin_announcement,
            disableAppUpdate = prefs.disable_app_update
        )
    }

    /**
     * Records a notification deduplication key and returns true if this is a brand-new key.
     */
    @Synchronized
    fun markAndCheckIsNew(context: Context, dedupKey: String): Boolean {
        val clean = dedupKey.trim()
        if (clean.isBlank()) return true
        val sp = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = sp.getString(KEY_DEDUP_IDS, "").orEmpty()
        val list = if (raw.isBlank()) mutableListOf() else raw.split('\n').filter { it.isNotBlank() }.toMutableList()
        if (list.contains(clean)) return false
        list.add(clean)
        while (list.size > MAX_DEDUP_IDS) {
            list.removeAt(0)
        }
        sp.edit().putString(KEY_DEDUP_IDS, list.joinToString("\n")).apply()
        return true
    }

    fun clearActiveUser(context: Context) {
        val sp = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        sp.edit().remove(KEY_ACTIVE_UID).apply()
    }
}
