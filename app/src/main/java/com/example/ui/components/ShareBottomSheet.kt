package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.MeetShareHelper
import com.example.core.ShareTargetContent

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShareBottomSheet(
    content: ShareTargetContent,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(content.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Default.Link, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text(
                        text = content.url,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    FilledTonalButton(
                        onClick = {
                            MeetShareHelper.copyLink(context, content.url)
                            onDismiss()
                        },
                        modifier = Modifier.testTag("share_copy_link_button")
                    ) {
                        Text("Copy")
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                ShareChannelTile(
                    icon = Icons.Default.ContentCopy,
                    label = "Copy Link",
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    onClick = {
                        MeetShareHelper.copyLink(context, content.url)
                        onDismiss()
                    }
                )
                ShareChannelTile(
                    icon = Icons.Default.Chat,
                    label = "WhatsApp",
                    containerColor = Color(0xFFDCFCE7),
                    tint = Color(0xFF15803D),
                    onClick = {
                        MeetShareHelper.shareToWhatsApp(context, content)
                        onDismiss()
                    }
                )
                ShareChannelTile(
                    icon = Icons.Default.Public,
                    label = "Facebook",
                    containerColor = Color(0xFFDBEAFE),
                    tint = Color(0xFF1D4ED8),
                    onClick = {
                        MeetShareHelper.shareToFacebook(context, content)
                        onDismiss()
                    }
                )
                ShareChannelTile(
                    icon = Icons.Default.Send,
                    label = "Telegram",
                    containerColor = Color(0xFFE0F2FE),
                    tint = Color(0xFF0369A1),
                    onClick = {
                        MeetShareHelper.shareToTelegram(context, content)
                        onDismiss()
                    }
                )
                ShareChannelTile(
                    icon = Icons.Default.Share,
                    label = "More",
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    tint = MaterialTheme.colorScheme.primary,
                    onClick = {
                        MeetShareHelper.shareSystem(context, content)
                        onDismiss()
                    }
                )
            }
        }
    }
}

@Composable
private fun ShareChannelTile(
    icon: ImageVector,
    label: String,
    containerColor: Color,
    tint: Color,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(50.dp)
                .clip(CircleShape)
                .background(containerColor),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = label, tint = tint)
        }
        Text(label, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Medium)
    }
}
