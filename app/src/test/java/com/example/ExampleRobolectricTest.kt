package com.example

import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import com.example.core.FirebaseProvider
import com.example.fcm.MeetFirebaseMessagingService
import com.example.fcm.MeetNotificationRouter
import com.example.model.ReactionType
import com.example.ui.components.formatRelativeTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `read app_name string from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("Meet Social Media", appName)
    }

    @Test
    fun `reaction enum parses safely`() {
        assertEquals(ReactionType.LOVE, ReactionType.fromRaw("love"))
        assertNull(ReactionType.fromRaw("unknown_value"))
    }

    @Test
    fun `relative time formatter handles recent timestamps`() {
        assertEquals("Just now", formatRelativeTime(0L))
        assertEquals("Just now", formatRelativeTime(System.currentTimeMillis() - 5_000L))
    }

    @Test
    fun `placeholder secrets are not treated as configured`() {
        assertEquals(
            false,
            FirebaseProvider.isConfiguredSupabaseCredentials(
                "https://YOUR_PROJECT_REF.supabase.co",
                "YOUR_SUPABASE_ANON_KEY"
            )
        )
        assertEquals(
            false,
            FirebaseProvider.isConfiguredValue("rzp_test_YOUR_KEY_ID", "YOUR_KEY_ID")
        )
    }

    @Test
    fun `fcm notification channels are created on startup`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        MeetFirebaseMessagingService.ensureChannels(context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            assertNotNull(nm.getNotificationChannel(MeetNotificationRouter.CHANNEL_ALERTS))
            assertNotNull(nm.getNotificationChannel(MeetNotificationRouter.CHANNEL_MESSAGES))
            assertNotNull(nm.getNotificationChannel(MeetNotificationRouter.CHANNEL_UPDATES))
        }
    }

    @Test
    fun `manifest resolves https post and reel deep links cleanly`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val pm = context.packageManager
        val postIntent = android.content.Intent(
            android.content.Intent.ACTION_VIEW,
            android.net.Uri.parse("https://meetsocial.app/p/post_123")
        )
        val reelIntent = android.content.Intent(
            android.content.Intent.ACTION_VIEW,
            android.net.Uri.parse("https://custom.example.com/r/reel_456")
        )
        val postResolved = pm.queryIntentActivities(postIntent, 0)
        val reelResolved = pm.queryIntentActivities(reelIntent, 0)
        assertEquals(true, postResolved.any { it.activityInfo.packageName == context.packageName })
        assertEquals(true, reelResolved.any { it.activityInfo.packageName == context.packageName })

        val shareContent = com.example.core.MeetShareHelper.buildReelShareContent("reel_456", "Asha", "Sunset dance")
        assertEquals(true, shareContent.url.endsWith("/r/reel_456"))
    }
}
