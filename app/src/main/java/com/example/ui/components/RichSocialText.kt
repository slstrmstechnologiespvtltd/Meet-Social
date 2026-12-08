package com.example.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import com.example.model.UserProfile
import com.example.ui.theme.MeetBlue

data class ActiveSocialToken(
    val prefix: Char,
    val query: String,
    val startIndex: Int,
    val endIndex: Int
)

private val HASHTAG_REGEX = Regex("#([A-Za-z0-9_]{1,40})")
private val MENTION_REGEX = Regex("@([A-Za-z0-9_.]{1,30})")
private val COMBINED_SOCIAL_REGEX = Regex("([#@][A-Za-z0-9_.]{1,40})")

fun extractHashtags(text: String): List<String> =
    HASHTAG_REGEX.findAll(text)
        .map { it.groupValues[1] }
        .filter { it.isNotBlank() }
        .distinct()
        .toList()

fun extractMentions(text: String): List<String> =
    MENTION_REGEX.findAll(text)
        .map { it.groupValues[1].lowercase() }
        .filter { it.isNotBlank() }
        .distinct()
        .toList()

fun detectActiveSocialToken(text: String, cursorIndex: Int = text.length): ActiveSocialToken? {
    if (text.isEmpty()) return null
    val safeCursor = cursorIndex.coerceIn(0, text.length)
    val prefixSegment = text.substring(0, safeCursor)
    val lastWhitespace = prefixSegment.indexOfLast { it.isWhitespace() }
    val tokenStart = lastWhitespace + 1
    if (tokenStart >= safeCursor) return null
    val token = prefixSegment.substring(tokenStart)
    val prefix = token.firstOrNull() ?: return null
    if (prefix != '@' && prefix != '#') return null
    val query = token.drop(1)
    if (query.any { !it.isLetterOrDigit() && it != '_' && it != '.' }) return null
    return ActiveSocialToken(prefix = prefix, query = query, startIndex = tokenStart, endIndex = safeCursor)
}

fun applyTokenSuggestion(text: String, token: ActiveSocialToken, replacementHandleOrTag: String): String {
    val clean = replacementHandleOrTag.trimStart('@', '#')
    val before = text.substring(0, token.startIndex.coerceIn(0, text.length))
    val after = text.substring(token.endIndex.coerceIn(0, text.length))
    val separator = if (after.startsWith(" ")) "" else " "
    return "$before${token.prefix}$clean$separator$after"
}

/**
 * Computes completion percentage (0..100) across the 9 primary Meet Social profile attributes.
 */
fun calculateProfileCompletionPercent(profile: UserProfile?): Int {
    if (profile == null) return 0
    val checks = listOf(
        profile.fullName.isNotBlank() && profile.fullName != "Meet User",
        profile.username.isNotBlank(),
        profile.bio.isNotBlank(),
        profile.avatarUrl.isNotBlank(),
        profile.coverUrl.isNotBlank(),
        profile.birthday.isNotBlank(),
        profile.gender.isNotBlank() && profile.gender != "Prefer not to say",
        profile.location.isNotBlank(),
        profile.website.isNotBlank()
    )
    return ((checks.count { it } * 100) / checks.size).coerceIn(0, 100)
}

/**
 * Generates an explicit Coil memory/disk cache key tied to both URL and profile updatedAt timestamp
 * so updated profile pictures refresh everywhere immediately without stale avatars.
 */
fun avatarCacheKey(url: String, updatedAt: Long = 0L): String =
    if (url.isBlank()) "" else "$url#v=$updatedAt"

@Composable
fun RichSocialText(
    text: String,
    style: TextStyle = MaterialTheme.typography.bodyLarge,
    modifier: Modifier = Modifier,
    onHashtagClick: (String) -> Unit = {},
    onMentionClick: (String) -> Unit = {}
) {
    val linkColor = MeetBlue
    val annotated = remember(text, linkColor) {
        buildAnnotatedString {
            var lastIdx = 0
            COMBINED_SOCIAL_REGEX.findAll(text).forEach { match ->
                if (match.range.first > lastIdx) {
                    append(text.substring(lastIdx, match.range.first))
                }
                val token = match.value
                val linkStyle = TextLinkStyles(
                    style = SpanStyle(color = linkColor, fontWeight = FontWeight.SemiBold)
                )
                val tagName = if (token.startsWith("#")) "HASHTAG:${token.drop(1)}" else "MENTION:${token.drop(1)}"
                withLink(
                    LinkAnnotation.Clickable(
                        tag = tagName,
                        styles = linkStyle,
                        linkInteractionListener = {
                            if (token.startsWith("#")) {
                                onHashtagClick("#${token.drop(1)}")
                            } else {
                                onMentionClick(token.drop(1).lowercase())
                            }
                        }
                    )
                ) {
                    append(token)
                }
                lastIdx = match.range.last + 1
            }
            if (lastIdx < text.length) {
                append(text.substring(lastIdx))
            }
        }
    }

    Text(
        text = annotated,
        style = style,
        modifier = modifier
    )
}

@Composable
fun MentionHashtagSuggestionsBar(
    text: String,
    allUsers: List<UserProfile>,
    trendingTags: List<String>,
    onApplySuggestion: (String) -> Unit
) {
    val activeToken = remember(text) { detectActiveSocialToken(text) } ?: return
    if (activeToken.prefix == '@') {
        val matches = remember(activeToken.query, allUsers) {
            allUsers.filter { u ->
                val q = activeToken.query
                q.isBlank() || u.username.contains(q, true) || u.fullName.contains(q, true)
            }.take(6)
        }
        if (matches.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                matches.forEach { user ->
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        tonalElevation = 2.dp,
                        modifier = Modifier.clickable {
                            val handle = user.username.ifBlank { user.fullName.replace(" ", "").lowercase() }
                            onApplySuggestion(applyTokenSuggestion(text, activeToken, handle))
                        }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            UserAvatar(
                                imageUrl = user.avatarUrl,
                                name = user.fullName,
                                size = 24.dp,
                                updatedAt = user.updatedAt
                            )
                            Text("@${user.username.ifBlank { user.fullName }}", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    } else if (activeToken.prefix == '#') {
        val defaultTags = listOf("MeetSocial", "Trending", "Photography", "Reels", "Creator", "Community", "India", "Tech")
        val pool = remember(trendingTags) {
            (trendingTags.map { it.trimStart('#') } + defaultTags).distinct()
        }
        val matches = remember(activeToken.query, pool) {
            pool.filter { activeToken.query.isBlank() || it.contains(activeToken.query, true) }.take(6)
        }
        if (matches.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                matches.forEach { tag ->
                    AssistChip(
                        onClick = { onApplySuggestion(applyTokenSuggestion(text, activeToken, tag)) },
                        label = { Text("#$tag") }
                    )
                }
            }
        }
    }
}
