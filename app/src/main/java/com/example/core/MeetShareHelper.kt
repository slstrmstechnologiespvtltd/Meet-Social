package com.example.core

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast

data class ShareTargetContent(
    val title: String,
    val description: String,
    val url: String
)

object MeetShareHelper {

    fun buildPostShareContent(postId: String, authorName: String, excerpt: String): ShareTargetContent {
        val url = RuntimeConfigStore.buildPostShareUrl(postId)
        val preview = excerpt.trim().take(120)
        val body = buildString {
            if (authorName.isNotBlank()) append("$authorName on Meet Social")
            if (preview.isNotBlank()) append(": $preview")
        }.ifBlank { "Check out this post on Meet Social Media" }
        return ShareTargetContent(title = "Share Post", description = body, url = url)
    }

    fun buildReelShareContent(reelId: String, authorName: String, caption: String): ShareTargetContent {
        val url = RuntimeConfigStore.buildReelShareUrl(reelId)
        val preview = caption.trim().take(100)
        val body = buildString {
            append("Watch ${authorName.ifBlank { "this" }}'s Reel on Meet Social")
            if (preview.isNotBlank()) append(" — $preview")
        }
        return ShareTargetContent(title = "Share Reel", description = body, url = url)
    }

    fun isSharingEnabled(): Boolean = RuntimeConfigStore.shareConfig.value.sharingEnabled

    fun copyLink(context: Context, url: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText("Meet Social Link", url))
        Toast.makeText(context, "Link copied to clipboard", Toast.LENGTH_SHORT).show()
    }

    fun shareSystem(context: Context, content: ShareTargetContent) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, content.title)
            putExtra(Intent.EXTRA_TEXT, "${content.description}\n${content.url}")
        }
        runCatching {
            context.startActivity(Intent.createChooser(intent, content.title))
        }.onFailure {
            Toast.makeText(context, "No app available to share", Toast.LENGTH_SHORT).show()
        }
    }

    fun shareToWhatsApp(context: Context, content: ShareTargetContent) {
        val text = "${content.description}\n${content.url}"
        val specific = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            setPackage("com.whatsapp")
            putExtra(Intent.EXTRA_TEXT, text)
        }
        runCatching {
            context.startActivity(specific)
        }.onFailure {
            val waWeb = Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/?text=${Uri.encode(text)}"))
            runCatching { context.startActivity(waWeb) }.onFailure { shareSystem(context, content) }
        }
    }

    fun shareToFacebook(context: Context, content: ShareTargetContent) {
        val fbWeb = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("https://www.facebook.com/sharer/sharer.php?u=${Uri.encode(content.url)}")
        )
        runCatching { context.startActivity(fbWeb) }.onFailure { shareSystem(context, content) }
    }

    fun shareToTelegram(context: Context, content: ShareTargetContent) {
        val tgSpecific = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            setPackage("org.telegram.messenger")
            putExtra(Intent.EXTRA_TEXT, "${content.description}\n${content.url}")
        }
        runCatching {
            context.startActivity(tgSpecific)
        }.onFailure {
            val tgWeb = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("https://t.me/share/url?url=${Uri.encode(content.url)}&text=${Uri.encode(content.description)}")
            )
            runCatching { context.startActivity(tgWeb) }.onFailure { shareSystem(context, content) }
        }
    }
}
