package com.example.ui.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BusinessCenter
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.model.VerificationBadgeType
import com.example.ui.theme.OnlineGreen
import com.example.ui.theme.VerifiedBlue
import com.example.upload.UploadQueueStage
import com.example.upload.UploadQueueTask

@Composable
fun UserAvatar(
    imageUrl: String,
    name: String,
    size: Dp = 42.dp,
    isOnline: Boolean = false,
    hasStoryRing: Boolean = false,
    updatedAt: Long = 0L,
    onClick: (() -> Unit)? = null
) {
    val initials = name.trim()
        .split(" ")
        .filter { it.isNotBlank() }
        .take(2)
        .joinToString("") { it.first().uppercaseChar().toString() }
        .ifBlank { "M" }

    val ringModifier = if (hasStoryRing) {
        Modifier
            .border(
                width = 2.5.dp,
                brush = Brush.linearGradient(listOf(Color(0xFF0866FF), Color(0xFF38BDF8))),
                shape = CircleShape
            )
            .padding(3.dp)
    } else Modifier

    val cacheKey = avatarCacheKey(imageUrl, updatedAt)

    Box(
        modifier = Modifier
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.BottomEnd
    ) {
        Box(
            modifier = ringModifier
                .size(size)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center
        ) {
            if (imageUrl.isNotBlank()) {
                AsyncImage(
                    model = ImageRequest.Builder(LocalContext.current)
                        .data(imageUrl)
                        .apply {
                            if (cacheKey.isNotBlank()) {
                                memoryCacheKey(cacheKey)
                                diskCacheKey(cacheKey)
                            }
                        }
                        .crossfade(true)
                        .build(),
                    contentDescription = "$name profile picture",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Text(
                    text = initials,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold
                )
            }
        }
        if (isOnline) {
            Box(
                modifier = Modifier
                    .size(size * 0.28f)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(2.dp)
                    .clip(CircleShape)
                    .background(OnlineGreen)
            )
        }
    }
}

@Composable
fun VerificationBadgeIcon(
    badgeType: VerificationBadgeType,
    size: Dp = 17.dp
) {
    when (badgeType) {
        VerificationBadgeType.NONE -> Unit
        VerificationBadgeType.BLUE -> Icon(
            imageVector = Icons.Filled.Verified,
            contentDescription = "Blue Verified Badge",
            tint = VerifiedBlue,
            modifier = Modifier.size(size)
        )
        VerificationBadgeType.GOLD -> Box(
            modifier = Modifier
                .size(size + 2.dp)
                .clip(CircleShape)
                .background(Brush.linearGradient(listOf(Color(0xFFF59E0B), Color(0xFFFDE047)))),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Filled.WorkspacePremium,
                contentDescription = "Gold Verified Creator Badge",
                tint = Color(0xFF451A03),
                modifier = Modifier.size(size - 2.dp)
            )
        }
        VerificationBadgeType.BUSINESS -> Box(
            modifier = Modifier
                .size(size + 2.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(Color(0xFF059669)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Filled.BusinessCenter,
                contentDescription = "Business Verified Badge",
                tint = Color.White,
                modifier = Modifier.size(size - 3.dp)
            )
        }
        VerificationBadgeType.OFFICIAL -> Box(
            modifier = Modifier
                .size(size + 2.dp)
                .clip(CircleShape)
                .background(Color(0xFF4F46E5)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Filled.Shield,
                contentDescription = "Official Seal Badge",
                tint = Color.White,
                modifier = Modifier.size(size - 3.dp)
            )
        }
    }
}

@Composable
fun VerifiedUserName(
    name: String,
    verified: Boolean,
    badgeType: String = "NONE",
    modifier: Modifier = Modifier
) {
    val resolvedBadge = VerificationBadgeType.fromRaw(badgeType, verified)
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Text(
            text = name,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        VerificationBadgeIcon(badgeType = resolvedBadge)
    }
}

@Composable
fun EmptyStateCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(28.dp)
                )
            }
            Text(text = title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (actionLabel != null && onAction != null) {
                Spacer(Modifier.height(4.dp))
                Button(onClick = onAction) {
                    Text(actionLabel)
                }
            }
        }
    }
}

@Composable
fun SkeletonFeedPlaceholder() {
    val infinite = rememberInfiniteTransition(label = "skeleton")
    val alpha by infinite.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.6f,
        animationSpec = infiniteRepeatable(tween(800), RepeatMode.Reverse),
        label = "alpha"
    )
    val shimmerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = alpha)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        repeat(3) {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(modifier = Modifier.size(42.dp).clip(CircleShape).background(shimmerColor))
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(modifier = Modifier.width(140.dp).height(14.dp).clip(RoundedCornerShape(6.dp)).background(shimmerColor))
                            Box(modifier = Modifier.width(80.dp).height(10.dp).clip(RoundedCornerShape(6.dp)).background(shimmerColor))
                        }
                    }
                    Box(modifier = Modifier.fillMaxWidth().height(140.dp).clip(RoundedCornerShape(12.dp)).background(shimmerColor))
                }
            }
        }
    }
}

fun formatRelativeTime(timestampMs: Long): String {
    if (timestampMs <= 0L) return "Just now"
    val diff = (System.currentTimeMillis() - timestampMs).coerceAtLeast(0L)
    val mins = diff / 60_000L
    val hours = mins / 60L
    val days = hours / 24L
    return when {
        mins < 1 -> "Just now"
        mins < 60 -> "${mins}m"
        hours < 24 -> "${hours}h"
        days < 7 -> "${days}d"
        else -> "${days / 7}w"
    }
}

@Composable
fun UploadQueueStatusBanner(
    tasks: List<UploadQueueTask>,
    onCancel: (String) -> Unit,
    onRetry: (String) -> Unit,
    onDismiss: (String) -> Unit
) {
    val active = tasks.filter { it.stage != UploadQueueStage.CANCELLED }
    if (active.isEmpty()) return
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        active.forEach { task ->
            val isError = task.stage == UploadQueueStage.FAILED
            val isDone = task.stage == UploadQueueStage.COMPLETED
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(
                    containerColor = when {
                        isError -> MaterialTheme.colorScheme.errorContainer
                        isDone -> MaterialTheme.colorScheme.primaryContainer
                        else -> MaterialTheme.colorScheme.surfaceVariant
                    }
                )
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (task.thumbnailUri.isNotBlank()) {
                            AsyncImage(
                                model = task.thumbnailUri,
                                contentDescription = task.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(44.dp).clip(RoundedCornerShape(8.dp))
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = task.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = when {
                                    isError -> task.errorMessage.ifBlank { task.stage.label }
                                    isDone -> task.stage.label
                                    else -> "${task.stage.label} (${task.progressPercent}%)"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (isError) {
                            TextButton(onClick = { onRetry(task.taskId) }) {
                                Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Retry")
                            }
                            IconButton(onClick = { onDismiss(task.taskId) }, modifier = Modifier.size(48.dp)) {
                                Icon(Icons.Filled.Close, contentDescription = "Dismiss failed upload")
                            }
                        } else if (isDone) {
                            Icon(Icons.Filled.CheckCircle, contentDescription = "Uploaded", tint = MaterialTheme.colorScheme.primary)
                            IconButton(onClick = { onDismiss(task.taskId) }, modifier = Modifier.size(48.dp)) {
                                Icon(Icons.Filled.Close, contentDescription = "Dismiss upload notice")
                            }
                        } else {
                            IconButton(onClick = { onCancel(task.taskId) }, modifier = Modifier.size(48.dp)) {
                                Icon(Icons.Filled.Close, contentDescription = "Cancel upload")
                            }
                        }
                    }
                    if (!isError && !isDone) {
                        LinearProgressIndicator(
                            progress = { (task.progressPercent / 100f).coerceIn(0.04f, 1f) },
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp))
                        )
                    }
                }
            }
        }
    }
}
