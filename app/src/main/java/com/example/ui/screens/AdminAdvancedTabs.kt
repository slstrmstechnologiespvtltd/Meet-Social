package com.example.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.model.MonetizationProgram
import com.example.model.MonetizationRule
import com.example.ui.theme.LiveCrimson
import com.example.ui.theme.MeetBlue
import com.example.viewmodel.CommunityViewModel
import com.example.viewmodel.MeetViewModel

@Composable
fun AdminMonetizationBuilderTab(
    viewModel: MeetViewModel,
    communityViewModel: CommunityViewModel,
    isAdmin: Boolean
) {
    val globalEnabled by communityViewModel.globalMonetizationEnabled.collectAsStateWithLifecycle()
    val programs by communityViewModel.monetizationPrograms.collectAsStateWithLifecycle()
    val rules by communityViewModel.monetizationRules.collectAsStateWithLifecycle()
    val allUsers by viewModel.allUsers.collectAsStateWithLifecycle()

    var showCreateProgram by remember { mutableStateOf(false) }
    var ruleTargetProgramId by remember { mutableStateOf<String?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Card(shape = RoundedCornerShape(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Global Monetization", fontWeight = FontWeight.Bold)
                        Text("Master kill-switch synced in RTDB & Backend API", style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(
                        checked = globalEnabled,
                        enabled = isAdmin,
                        onCheckedChange = { communityViewModel.setGlobalMonetizationEnabled(it) },
                        modifier = Modifier.testTag("admin_global_monetization_switch")
                    )
                }
            }
        }

        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Programs & Eligibility Rules (${programs.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Button(enabled = isAdmin, onClick = { showCreateProgram = true }, modifier = Modifier.testTag("add_monetization_program_btn")) {
                    Text("+ Program")
                }
            }
        }

        items(programs, key = { it.programId }) { prog ->
            val progRules = rules.filter { it.programId == prog.programId }
            Card(shape = RoundedCornerShape(14.dp)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(prog.name, fontWeight = FontWeight.Bold)
                            Text("${prog.methodType} • Logic: ${prog.operator} • Share: ${prog.creatorSharePercent}%", style = MaterialTheme.typography.labelSmall, color = MeetBlue)
                        }
                        Switch(
                            checked = prog.enabled,
                            enabled = isAdmin,
                            onCheckedChange = { communityViewModel.saveMonetizationProgram(prog.copy(enabled = it)) }
                        )
                    }
                    progRules.forEach { r ->
                        Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("${r.title}: ${r.metricKey} ${r.comparator} ${r.minValue}", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                                IconButton(enabled = isAdmin, onClick = {
                                    communityViewModel.saveMonetizationRule(r.copy(enabled = !r.enabled))
                                }) {
                                    Icon(if (r.enabled) Icons.Default.CheckCircle else Icons.Default.PauseCircle, contentDescription = "Toggle rule", tint = MeetBlue)
                                }
                                IconButton(enabled = isAdmin, onClick = {
                                    communityViewModel.deleteMonetizationRule(prog.programId, r.ruleId)
                                }) {
                                    Icon(Icons.Default.Delete, contentDescription = "Delete rule", tint = LiveCrimson)
                                }
                            }
                        }
                    }
                    OutlinedButton(enabled = isAdmin, onClick = { ruleTargetProgramId = prog.programId }) {
                        Text("+ Add Custom Rule")
                    }
                }
            }
        }

        item { Text("Creator Payout Access (${allUsers.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
        items(allUsers.take(15), key = { "mon_${it.uid}" }) { u ->
            Card(shape = RoundedCornerShape(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("${u.fullName} (@${u.username})", modifier = Modifier.weight(1f))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(enabled = isAdmin, onClick = { communityViewModel.adminToggleCreatorMonetization(u.uid, true) }) { Text("Enable") }
                        TextButton(enabled = isAdmin, onClick = { communityViewModel.adminToggleCreatorMonetization(u.uid, false) }) { Text("Disable") }
                    }
                }
            }
        }
    }

    if (showCreateProgram) {
        var name by remember { mutableStateOf("") }
        var methodType by remember { mutableStateOf("REELS_ADS") }
        var operator by remember { mutableStateOf("AND") }
        var sharePct by remember { mutableStateOf("55") }
        AlertDialog(
            onDismissRequest = { showCreateProgram = false },
            title = { Text("New Monetization Program") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Program Name") })
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("REELS_ADS", "IN_STREAM", "SUBSCRIPTIONS", "GIFTS").forEach { m ->
                            FilterChip(selected = methodType == m, onClick = { methodType = m }, label = { Text(m) })
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = operator == "AND", onClick = { operator = "AND" }, label = { Text("Require ALL (AND)") })
                        FilterChip(selected = operator == "OR", onClick = { operator = "OR" }, label = { Text("Require ANY (OR)") })
                    }
                    OutlinedTextField(value = sharePct, onValueChange = { sharePct = it }, label = { Text("Creator Revenue Share %") })
                }
            },
            confirmButton = {
                Button(enabled = name.isNotBlank(), onClick = {
                    communityViewModel.saveMonetizationProgram(
                        MonetizationProgram(
                            name = name.trim(),
                            methodType = methodType,
                            operator = operator,
                            creatorSharePercent = sharePct.toIntOrNull() ?: 55
                        )
                    )
                    showCreateProgram = false
                }) { Text("Publish Program") }
            },
            dismissButton = { TextButton(onClick = { showCreateProgram = false }) { Text("Cancel") } }
        )
    }

    ruleTargetProgramId?.let { progId ->
        var title by remember { mutableStateOf("") }
        var metricKey by remember { mutableStateOf("followersCount") }
        var minValue by remember { mutableStateOf("1000") }
        AlertDialog(
            onDismissRequest = { ruleTargetProgramId = null },
            title = { Text("Add Custom Eligibility Rule") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Rule Label (e.g. Min Followers)") })
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("followersCount", "totalViews", "totalWatchMinutes", "accountAgeDays", "postsCount", "reelsCount").forEach { k ->
                            FilterChip(selected = metricKey == k, onClick = { metricKey = k }, label = { Text(k) })
                        }
                    }
                    OutlinedTextField(value = minValue, onValueChange = { minValue = it }, label = { Text("Minimum Threshold") })
                }
            },
            confirmButton = {
                Button(enabled = title.isNotBlank(), onClick = {
                    communityViewModel.saveMonetizationRule(
                        MonetizationRule(
                            programId = progId,
                            title = title.trim(),
                            metricKey = metricKey,
                            comparator = ">=",
                            minValue = minValue.toLongOrNull() ?: 0L
                        )
                    )
                    ruleTargetProgramId = null
                }) { Text("Save Rule") }
            },
            dismissButton = { TextButton(onClick = { ruleTargetProgramId = null }) { Text("Cancel") } }
        )
    }
}

@Composable
fun AdminCommunityTab(
    viewModel: MeetViewModel,
    communityViewModel: CommunityViewModel,
    isAdmin: Boolean
) {
    val pages by viewModel.pages.collectAsStateWithLifecycle()
    val groups by viewModel.groups.collectAsStateWithLifecycle()
    val businesses by communityViewModel.businesses.collectAsStateWithLifecycle()
    val events by communityViewModel.events.collectAsStateWithLifecycle()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Card(shape = RoundedCornerShape(14.dp)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Ecosystem Totals", fontWeight = FontWeight.Bold)
                    Text("Pages: ${pages.size} • Businesses: ${businesses.size} • Groups: ${groups.size} • Events: ${events.size}", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        item { Text("Pages (${pages.size})", fontWeight = FontWeight.Bold) }
        items(pages, key = { "pg_${it.pageId}" }) { p ->
            ListItem(
                headlineContent = { Text(p.name) },
                supportingContent = { Text("${p.category} • ${p.followersCount} followers • Verified: ${p.verified}") },
                trailingContent = {
                    if (isAdmin) {
                        TextButton(onClick = {
                            communityViewModel.adminToggleEntityVerified("pages", p.pageId, !p.verified)
                        }) { Text(if (p.verified) "Unverify" else "Verify ✓") }
                    }
                }
            )
        }
        item { Text("Businesses (${businesses.size})", fontWeight = FontWeight.Bold) }
        items(businesses, key = { "bz_${it.businessId}" }) { b ->
            ListItem(
                headlineContent = { Text(b.name) },
                supportingContent = { Text("${b.category} • Reach: ${b.postReach} • Verified: ${b.verified}") },
                trailingContent = {
                    if (isAdmin) {
                        TextButton(onClick = {
                            communityViewModel.adminToggleEntityVerified("businesses", b.businessId, !b.verified)
                        }) { Text(if (b.verified) "Unverify" else "Verify ✓") }
                    }
                }
            )
        }
        item { Text("Events (${events.size})", fontWeight = FontWeight.Bold) }
        items(events, key = { "ev_${it.eventId}" }) { ev ->
            ListItem(
                headlineContent = { Text(ev.title) },
                supportingContent = { Text("${ev.eventDate} • ${ev.visibility}") }
            )
        }
    }
}

@Composable
fun AdminMetricsAndAuditTab(
    communityViewModel: CommunityViewModel,
    isAdmin: Boolean
) {
    val metrics by communityViewModel.systemMetrics.collectAsStateWithLifecycle()
    val auditLogs by communityViewModel.auditLogs.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) { communityViewModel.refreshSystemMetrics() }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Card(shape = RoundedCornerShape(16.dp)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Backend, Cache & Feed Performance", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("API Latency: ${metrics.apiResponseTimeMs} ms • Feed Load: ${metrics.feedLoadTimeMs} ms", style = MaterialTheme.typography.bodySmall)
                    Text("DB Latency: ${metrics.dbLatencyMs} ms • Cache Hit Ratio: ${metrics.cacheHitRatioPercent}%", style = MaterialTheme.typography.bodySmall)
                    Text("Cache Entries: ${metrics.cacheEntries} • Redis: ${if (metrics.redisEnabled) "Connected" else "In-Memory"} • Error Rate: ${metrics.errorRatePercent}%", style = MaterialTheme.typography.bodySmall)
                    Text("Memory RSS: ${metrics.storageUsageMb} MB • Requests: ${metrics.requestCount}", style = MaterialTheme.typography.labelSmall, color = MeetBlue)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { communityViewModel.refreshSystemMetrics() }) { Text("Refresh Metrics") }
                        OutlinedButton(enabled = isAdmin, onClick = { communityViewModel.clearBackendCache() }) { Text("Clear Feed Cache") }
                    }
                }
            }
        }
        item { Text("Admin Audit Logs (${auditLogs.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
        items(auditLogs, key = { it.logId }) { log ->
            Card(shape = RoundedCornerShape(12.dp)) {
                ListItem(
                    headlineContent = { Text(log.action, fontWeight = FontWeight.SemiBold) },
                    supportingContent = { Text("${log.target} ${log.details}") }
                )
            }
        }
    }
}
