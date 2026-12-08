package com.example.ui.components

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.data.ApkDownloadState
import com.example.model.AppUpdateConfig
import com.example.model.LimitExceededState
import com.example.ui.theme.MeetBlue

@Composable
fun DailyLimitExceededDialog(
    state: LimitExceededState,
    onDismiss: () -> Unit
) {
    val now = System.currentTimeMillis()
    val diffMs = (state.resetAtMillis - now).coerceAtLeast(0L)
    val hours = (diffMs / 3_600_000L).toInt()
    val mins = ((diffMs % 3_600_000L) / 60_000L).toInt()
    val resetLabel = if (diffMs > 0L) "Resets in ${hours}h ${mins}m (00:00 UTC)" else "Resets at 00:00 UTC"

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Default.HourglassTop,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(34.dp)
            )
        },
        title = {
            Text(
                text = "Daily Limit Reached",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = state.message.ifBlank { "You have reached your daily posting limit." },
                    style = MaterialTheme.typography.bodyMedium
                )
                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text("Category: ${state.category}", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelLarge)
                        Text("Used today: ${state.used} / ${state.limit}", style = MaterialTheme.typography.bodySmall)
                        Text("Remaining: ${state.remaining}", style = MaterialTheme.typography.bodySmall)
                        Text(resetLabel, style = MaterialTheme.typography.labelMedium, color = MeetBlue)
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss, modifier = Modifier.testTag("limit_dialog_ok_button")) {
                Text("Got It")
            }
        }
    )
}

@Composable
fun AppUpdateDialog(
    update: AppUpdateConfig,
    downloadState: ApkDownloadState?,
    onStartUpdate: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val forced = update.forceUpdate || BuildConfig.VERSION_CODE < update.minSupportedVersionCode

    AlertDialog(
        onDismissRequest = { if (!forced) onDismiss() },
        icon = {
            Icon(
                imageVector = Icons.Default.SystemUpdate,
                contentDescription = null,
                tint = MeetBlue,
                modifier = Modifier.size(36.dp)
            )
        },
        title = {
            Text(
                text = update.title.ifBlank { "Meet Social Media Update Available" },
                fontWeight = FontWeight.ExtraBold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AssistChip(onClick = {}, label = { Text("New: v${update.latestVersionName}") })
                    if (update.apkSizeLabel.isNotBlank()) {
                        AssistChip(onClick = {}, label = { Text(update.apkSizeLabel) })
                    }
                }
                if (update.description.isNotBlank()) {
                    Text(update.description, style = MaterialTheme.typography.bodyMedium)
                }
                if (update.changelog.isNotBlank()) {
                    Card(
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
                            Text("What's New", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
                            Spacer(Modifier.height(4.dp))
                            Text(update.changelog, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                when (downloadState) {
                    is ApkDownloadState.Downloading -> {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Downloading verified APK (${downloadState.percent}%)...", style = MaterialTheme.typography.labelMedium)
                            LinearProgressIndicator(
                                progress = { downloadState.percent / 100f },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                    is ApkDownloadState.ReadyToInstall -> {
                        Text(
                            "APK verified (SHA-256 & signature matched). Tap Install Update to continue.",
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    is ApkDownloadState.Error -> {
                        Text(
                            downloadState.message,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    null -> Unit
                }
            }
        },
        confirmButton = {
            when (downloadState) {
                is ApkDownloadState.Downloading -> {
                    Button(onClick = {}, enabled = false) { Text("Downloading...") }
                }
                is ApkDownloadState.ReadyToInstall -> {
                    Button(
                        onClick = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                                !context.packageManager.canRequestPackageInstalls()
                            ) {
                                val permIntent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                                    data = Uri.parse("package:${context.packageName}")
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                                runCatching { context.startActivity(permIntent) }.onFailure {
                                    Toast.makeText(context, "Unable to open install permission settings", Toast.LENGTH_SHORT).show()
                                }
                            } else {
                                runCatching { context.startActivity(downloadState.intent) }.onFailure {
                                    Toast.makeText(context, "Unable to launch APK installer", Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                        modifier = Modifier.testTag("install_apk_update_button")
                    ) {
                        Text("Install Update")
                    }
                }
                else -> {
                    Button(
                        onClick = onStartUpdate,
                        modifier = Modifier.testTag("download_apk_update_button")
                    ) {
                        Text("Update Now")
                    }
                }
            }
        },
        dismissButton = {
            if (!forced && downloadState !is ApkDownloadState.Downloading) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("later_apk_update_button")
                ) {
                    Text("Later")
                }
            }
        }
    )
}
