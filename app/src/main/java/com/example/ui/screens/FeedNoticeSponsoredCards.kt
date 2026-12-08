package com.example.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.model.AdminNoticeItem
import com.example.model.SponsoredPostItem
import com.example.ui.components.UserAvatar
import com.example.ui.components.VerifiedUserName
import com.example.ui.theme.MeetBlue

@Composable
fun AdminNoticeCard(
    notice: AdminNoticeItem,
    onOpenLink: (String) -> Unit
) {
    val container = when (notice.category.uppercase()) {
        "SECURITY", "MAINTENANCE" -> MaterialTheme.colorScheme.errorContainer
        "MONETIZATION" -> MaterialTheme.colorScheme.tertiaryContainer
        else -> MaterialTheme.colorScheme.primaryContainer
    }
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = container)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Default.Campaign, contentDescription = null, tint = MeetBlue)
                    Text(notice.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                }
                AssistChip(onClick = {}, label = { Text(if (notice.pinned) "PINNED • ${notice.category}" else notice.category) })
            }
            if (notice.message.isNotBlank()) {
                Text(notice.message, style = MaterialTheme.typography.bodySmall)
            }
            if (notice.imageUrl.isNotBlank()) {
                AsyncImage(
                    model = notice.imageUrl,
                    contentDescription = notice.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().height(160.dp).clip(RoundedCornerShape(12.dp))
                )
            }
            if (notice.linkUrl.isNotBlank()) {
                OutlinedButton(onClick = { onOpenLink(notice.linkUrl) }) {
                    Icon(Icons.Default.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("View Details")
                }
            }
        }
    }
}

@Composable
fun SponsoredFeedCard(
    sponsored: SponsoredPostItem,
    onActionClick: (String) -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(0.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                UserAvatar(
                    imageUrl = sponsored.sponsorAvatarUrl,
                    name = sponsored.sponsorName.ifBlank { "Meet Partner" },
                    size = 42.dp
                )
                Column(modifier = Modifier.weight(1f)) {
                    VerifiedUserName(
                        name = sponsored.sponsorName.ifBlank { "Meet Partner" },
                        verified = sponsored.sponsorBadgeType != "NONE",
                        badgeType = sponsored.sponsorBadgeType
                    )
                    Text(
                        text = "Sponsored • ${sponsored.category}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MeetBlue,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                AssistChip(onClick = {}, label = { Text("Sponsored") })
            }

            if (sponsored.title.isNotBlank()) {
                Text(
                    sponsored.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 14.dp)
                )
            }
            if (sponsored.body.isNotBlank()) {
                Text(
                    sponsored.body,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 14.dp)
                )
            }
            if (sponsored.mediaUrl.isNotBlank()) {
                AsyncImage(
                    model = sponsored.mediaUrl,
                    contentDescription = sponsored.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().height(220.dp)
                )
            }
            if (sponsored.destinationUrl.isNotBlank()) {
                Button(
                    onClick = { onActionClick(sponsored.destinationUrl) },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp)
                ) {
                    Text(sponsored.ctaLabel.ifBlank { "Learn More" }, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}
