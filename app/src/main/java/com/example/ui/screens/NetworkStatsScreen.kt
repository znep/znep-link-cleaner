package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.QueryStats
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.cleaner.NetworkRequestOutcome
import com.example.data.NetworkCategoryCatalog
import com.example.data.NetworkCategoryStatEntity
import com.example.data.NetworkRequestLogEntity
import com.example.ui.components.CyberSectionDivider
import com.example.ui.components.cyberCornerBrackets
import com.example.ui.theme.cyberColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class LogOutcomeFilter(val label: String) {
    ALL("ALL"),
    FAILURES("FAILURES & BLOCKS"),
    BLOCKED("BLOCKED / 429"),
    ERRORS("ERRORS"),
    OK("OK / 404")
}

/**
 * Dedicated local HTTP telemetry & lookup reliability Stats page (separate from the main Clean UI).
 *
 * Surfaces lifetime per-category success/failure summaries stored locally in SQLite, highlights
 * consistently failing endpoints (e.g. Reddit HTTP 403/429 blocks), displays a filterable
 * chronological request/response log, and exports structured JSON or text reports for analysis.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NetworkStatsScreen(
    categoryStats: List<NetworkCategoryStatEntity>,
    requestLogs: List<NetworkRequestLogEntity>,
    totalStoredLogCount: Int,
    onCopySummary: () -> Unit,
    onShareJsonReport: () -> Unit,
    onSaveJsonReportUri: (Uri) -> Unit,
    onResetStats: () -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedCategoryFilter by remember { mutableStateOf<String?>(null) }
    var selectedOutcomeFilter by remember { mutableStateOf(LogOutcomeFilter.ALL) }
    var showResetConfirm by remember { mutableStateOf(false) }

    val saveJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri != null) onSaveJsonReportUri(uri)
    }

    val sortedStats = remember(categoryStats) {
        categoryStats
            .map { stat ->
                val meta = NetworkCategoryCatalog.resolve(stat.category)
                stat.copy(displayName = meta.displayName, groupName = meta.groupName)
            }
            .sortedWith(
                compareBy<NetworkCategoryStatEntity> { NetworkCategoryCatalog.resolve(it.category).sortOrder }
                    .thenBy { it.category }
            )
    }
    val groupedStats = remember(sortedStats) {
        sortedStats.groupBy { it.groupName }
    }
    val failingCategories = remember(sortedStats) {
        sortedStats.filter { it.isConsistentlyFailing }
    }

    val totalLifetimeRequests = remember(sortedStats) { sortedStats.sumOf { it.totalCount } }
    val totalWorkingRequests = remember(sortedStats) { sortedStats.sumOf { it.workingCount } }
    val totalFailedRequests = remember(sortedStats) { sortedStats.sumOf { it.failureCount } }
    val overallWorkingPct = if (totalLifetimeRequests > 0) {
        ((totalWorkingRequests * 100.0) / totalLifetimeRequests).toInt()
    } else {
        0
    }

    val filteredLogs = remember(requestLogs, selectedCategoryFilter, selectedOutcomeFilter) {
        requestLogs.filter { log ->
            val matchesCat = selectedCategoryFilter == null || log.category == selectedCategoryFilter
            val matchesOutcome = when (selectedOutcomeFilter) {
                LogOutcomeFilter.ALL -> true
                LogOutcomeFilter.FAILURES ->
                    log.outcome == NetworkRequestOutcome.BLOCKED.name ||
                        log.outcome == NetworkRequestOutcome.RATE_LIMITED.name ||
                        log.outcome == NetworkRequestOutcome.ERROR.name
                LogOutcomeFilter.BLOCKED ->
                    log.outcome == NetworkRequestOutcome.BLOCKED.name ||
                        log.outcome == NetworkRequestOutcome.RATE_LIMITED.name
                LogOutcomeFilter.ERRORS -> log.outcome == NetworkRequestOutcome.ERROR.name
                LogOutcomeFilter.OK ->
                    log.outcome == NetworkRequestOutcome.SUCCESS.name ||
                        log.outcome == NetworkRequestOutcome.NOT_FOUND.name
            }
            matchesCat && matchesOutcome
        }
    }

    val cyber = MaterialTheme.cyberColors
    val emeraldAccent = cyber.successBorder
    val emeraldBg = cyber.successBadgeBg
    val emeraldText = cyber.onSuccessBadge
    val amberAccent = cyber.warningBorder
    val amberBg = cyber.warningBadgeBg
    val amberText = cyber.onWarningBadge
    val crimsonAccent = cyber.dangerBorder
    val crimsonBg = cyber.dangerBadgeBg
    val crimsonText = cyber.onDangerBadge

    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            title = { Text("Reset HTTP Telemetry?") },
            text = {
                Text("This clears all stored lifetime category counters and the local request/response log. Cleaned link history is not affected.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onResetStats()
                        selectedCategoryFilter = null
                        showResetConfirm = false
                    }
                ) {
                    Text("Reset Stats", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
            .testTag("network_stats_screen"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Overview Metrics HUD Card
        item {
            Spacer(modifier = Modifier.height(6.dp))
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .cyberCornerBrackets(
                        color = MaterialTheme.colorScheme.primary,
                        cornerLength = 10.dp,
                        strokeWidth = 2.dp,
                        inset = 4.dp
                    )
                    .testTag("telemetry_overview_card")
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.QueryStats,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "> HTTP RELIABILITY TELEMETRY //",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Text(
                            text = "LOCAL ONLY",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 9.sp
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TelemetryMetricBox(
                            label = "REQUESTS",
                            value = totalLifetimeRequests.toString(),
                            accent = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f)
                        )
                        TelemetryMetricBox(
                            label = "WORKING",
                            value = if (totalLifetimeRequests > 0) "$overallWorkingPct%" else "—",
                            accent = when {
                                totalLifetimeRequests == 0 -> MaterialTheme.colorScheme.onSurfaceVariant
                                overallWorkingPct >= 75 -> cyber.successText
                                overallWorkingPct >= 40 -> cyber.warningText
                                else -> cyber.dangerText
                            },
                            modifier = Modifier.weight(1f)
                        )
                        TelemetryMetricBox(
                            label = "FAIL/BLK",
                            value = totalFailedRequests.toString(),
                            accent = if (totalFailedRequests > 0) cyber.dangerText else cyber.successText,
                            modifier = Modifier.weight(1f)
                        )
                        TelemetryMetricBox(
                            label = "LOGGED",
                            value = totalStoredLogCount.toString(),
                            accent = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    // Export & Maintenance Action Row (48dp touch targets)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Button(
                            onClick = onShareJsonReport,
                            enabled = totalLifetimeRequests > 0,
                            modifier = Modifier
                                .weight(1.25f)
                                .height(48.dp)
                                .testTag("export_telemetry_json_share"),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Default.Share,
                                contentDescription = "Share JSON report",
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = "Share JSON",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }

                        OutlinedButton(
                            onClick = { saveJsonLauncher.launch("znep_http_telemetry.json") },
                            enabled = totalLifetimeRequests > 0,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("export_telemetry_json_save"),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 6.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                        ) {
                            Icon(
                                imageVector = Icons.Default.SaveAlt,
                                contentDescription = "Save JSON file",
                                modifier = Modifier.size(15.dp),
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Save",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1
                            )
                        }

                        OutlinedButton(
                            onClick = onCopySummary,
                            enabled = totalLifetimeRequests > 0,
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("copy_telemetry_summary"),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                        ) {
                            Icon(
                                imageVector = Icons.Default.ContentCopy,
                                contentDescription = "Copy text summary",
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }

                        OutlinedButton(
                            onClick = { showResetConfirm = true },
                            enabled = totalLifetimeRequests > 0 || totalStoredLogCount > 0,
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("reset_telemetry_button"),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp),
                            border = BorderStroke(1.2.dp, cyber.dangerBorder.copy(alpha = 0.75f))
                        ) {
                            Icon(
                                imageVector = Icons.Default.DeleteSweep,
                                contentDescription = "Reset local stats",
                                modifier = Modifier.size(16.dp),
                                tint = cyber.dangerText
                            )
                        }
                    }
                }
            }
        }

        // Consistently Failing Lookups Callout Banner
        if (failingCategories.isNotEmpty()) {
            item {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("failing_lookups_banner"),
                    shape = RoundedCornerShape(14.dp),
                    color = crimsonBg,
                    border = BorderStroke(1.5.dp, crimsonAccent)
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = null,
                                tint = crimsonText,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "[ ! CONSISTENTLY FAILING LOOKUPS (${failingCategories.size}) ]",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                fontWeight = FontWeight.Bold,
                                color = crimsonText
                            )
                        }
                        Text(
                            text = "These endpoints are failing or blocked on almost every call. Tap one to inspect its logs or export JSON for future fixes:",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFFEE2E2),
                            lineHeight = 16.sp
                        )
                        for (fail in failingCategories) {
                            val lastStatus = fail.lastStatusCode?.let { "HTTP $it" } ?: fail.lastOutcome
                            Surface(
                                onClick = {
                                    selectedCategoryFilter = if (selectedCategoryFilter == fail.category) null else fail.category
                                    selectedOutcomeFilter = LogOutcomeFilter.FAILURES
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("failing_category_${fail.category.lowercase()}"),
                                shape = RoundedCornerShape(8.dp),
                                color = Color(0xFF520D0D),
                                border = BorderStroke(1.dp, crimsonAccent.copy(alpha = 0.6f))
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "${fail.displayName} [${fail.category}]",
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                            fontWeight = FontWeight.Bold,
                                            color = Color.White
                                        )
                                        Text(
                                            text = "${fail.failureCount}/${fail.totalCount} failed · ${fail.blockedCount} blk · ${fail.rateLimitedCount} 429 · ${fail.errorCount} err · last $lastStatus",
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 9.5.sp
                                            ),
                                            color = crimsonText
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "${fail.workingRatePercent}% OK",
                                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                                        fontWeight = FontWeight.Bold,
                                        color = crimsonText
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Empty State when no requests have been logged yet
        if (sortedStats.isEmpty()) {
            item {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 16.dp),
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.QueryStats,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(32.dp)
                        )
                        Text(
                            text = "No HTTP requests recorded yet",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Clean a shortlink or search for archives, gift links, or syndicated reprints on the Clean tab. Every outbound request will be summarized by category and logged locally here.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            lineHeight = 18.sp
                        )
                    }
                }
            }
        } else {
            // Grouped Category Reliability Cards
            item {
                Text(
                    text = "RELIABILITY BY CATEGORY (TAP TO FILTER LOG)",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp
                    ),
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            groupedStats.forEach { (groupName, groupItems) ->
                item(key = "group_hdr_$groupName") {
                    Text(
                        text = groupName.uppercase(),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 9.5.sp
                        ),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }

                items(groupItems, key = { "stat_${it.category}" }) { stat ->
                    CategoryStatCard(
                        stat = stat,
                        isSelected = selectedCategoryFilter == stat.category,
                        emeraldAccent = emeraldAccent,
                        amberAccent = amberAccent,
                        crimsonAccent = crimsonAccent,
                        onClick = {
                            selectedCategoryFilter = if (selectedCategoryFilter == stat.category) null else stat.category
                        }
                    )
                }
            }

            // Chronological Request/Response Log Section Header & Filters
            item {
                Spacer(modifier = Modifier.height(4.dp))
                CyberSectionDivider(
                    label = "HTTP REQUEST LOG",
                    accentColor = cyber.cyberRailPrimary,
                    secondaryColor = cyber.cyberRailSecondary
                )
                Spacer(modifier = Modifier.height(6.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "REQUEST & RESPONSE LOG (${filteredLogs.size})",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp
                            ),
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        if (selectedCategoryFilter != null) {
                            Surface(
                                onClick = { selectedCategoryFilter = null },
                                modifier = Modifier.heightIn(min = 48.dp),
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                                border = BorderStroke(1.2.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.75f))
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = selectedCategoryFilter!!,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 9.5.sp
                                        ),
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Clear category filter",
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.size(13.dp)
                                    )
                                }
                            }
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        for (filter in LogOutcomeFilter.entries) {
                            val active = selectedOutcomeFilter == filter
                            Surface(
                                onClick = { selectedOutcomeFilter = filter },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("log_filter_${filter.name.lowercase()}"),
                                shape = RoundedCornerShape(8.dp),
                                color = if (active) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant
                                },
                                border = BorderStroke(
                                    1.dp,
                                    if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                                )
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = filter.label,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 9.5.sp
                                        ),
                                        fontWeight = FontWeight.Bold,
                                        color = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (filteredLogs.isEmpty()) {
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                    ) {
                        Text(
                            text = "No log entries match the active filter.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
            } else {
                items(filteredLogs.take(150), key = { "log_${it.id}" }) { entry ->
                    RequestLogRowCard(
                        entry = entry,
                        emeraldAccent = emeraldAccent,
                        emeraldBg = emeraldBg,
                        emeraldText = emeraldText,
                        amberAccent = amberAccent,
                        amberBg = amberBg,
                        amberText = amberText,
                        crimsonAccent = crimsonAccent,
                        crimsonBg = crimsonBg,
                        crimsonText = crimsonText
                    )
                }
            }
        }

        item {
            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun TelemetryMetricBox(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Monospace),
                fontWeight = FontWeight.Bold,
                color = accent,
                maxLines = 1
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 8.5.sp
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun CategoryStatCard(
    stat: NetworkCategoryStatEntity,
    isSelected: Boolean,
    emeraldAccent: Color,
    amberAccent: Color,
    crimsonAccent: Color,
    onClick: () -> Unit
) {
    val cyber = MaterialTheme.cyberColors
    val healthBarColor = when {
        stat.workingRatePercent >= 75 -> emeraldAccent
        stat.workingRatePercent >= 30 -> amberAccent
        else -> crimsonAccent
    }
    val healthTextColor = when {
        stat.workingRatePercent >= 75 -> cyber.successText
        stat.workingRatePercent >= 30 -> cyber.warningText
        else -> cyber.dangerText
    }
    val borderColor = when {
        isSelected -> MaterialTheme.colorScheme.primary
        stat.isConsistentlyFailing -> crimsonAccent.copy(alpha = 0.85f)
        else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
    }
    val lastUpdatedLabel = remember(stat.lastUpdatedMs) {
        SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(stat.lastUpdatedMs))
    }

    Surface(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("category_stat_card_${stat.category.lowercase()}"),
        shape = RoundedCornerShape(12.dp),
        color = if (isSelected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
        } else {
            MaterialTheme.colorScheme.surface
        },
        border = BorderStroke(if (isSelected) 1.5.dp else 1.2.dp, borderColor)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stat.displayName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${stat.category} · ${stat.totalCount} reqs · avg ${stat.avgDurationMs}ms",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 9.5.sp
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = healthBarColor.copy(alpha = 0.14f),
                    border = BorderStroke(1.2.dp, healthBarColor.copy(alpha = 0.8f))
                ) {
                    Text(
                        text = "${stat.workingRatePercent}% OK",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        fontWeight = FontWeight.Bold,
                        color = healthTextColor,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            // Visual reliability progress bar
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction = (stat.workingRatePercent / 100f).coerceIn(0f, 1f))
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(3.dp))
                        .background(healthBarColor)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "OK:${stat.successCount}  404:${stat.notFoundCount}  BLK:${stat.blockedCount}  429:${stat.rateLimitedCount}  ERR:${stat.errorCount}",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 9.5.sp
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = lastUpdatedLabel,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 9.sp
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun RequestLogRowCard(
    entry: NetworkRequestLogEntity,
    emeraldAccent: Color,
    emeraldBg: Color,
    emeraldText: Color,
    amberAccent: Color,
    amberBg: Color,
    amberText: Color,
    crimsonAccent: Color,
    crimsonBg: Color,
    crimsonText: Color
) {
    var expanded by remember(entry.id) { mutableStateOf(false) }

    val (badgeBg, badgeBorder, badgeText) = when (entry.outcome) {
        NetworkRequestOutcome.SUCCESS.name -> Triple(emeraldBg, emeraldAccent, emeraldText)
        NetworkRequestOutcome.NOT_FOUND.name -> Triple(
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.outline,
            MaterialTheme.colorScheme.onSurfaceVariant
        )
        NetworkRequestOutcome.RATE_LIMITED.name -> Triple(amberBg, amberAccent, amberText)
        else -> Triple(crimsonBg, crimsonAccent, crimsonText)
    }

    val statusText = when {
        entry.statusCode != null && entry.statusCode > 0 -> "HTTP ${entry.statusCode} · ${entry.outcome}"
        else -> entry.outcome
    }

    val timeLabel = remember(entry.timestampMs) {
        SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault()).format(Date(entry.timestampMs))
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable { expanded = !expanded }
            .testTag("request_log_row_${entry.id}"),
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        shape = RoundedCornerShape(5.dp),
                        color = badgeBg,
                        border = BorderStroke(1.dp, badgeBorder.copy(alpha = 0.7f))
                    ) {
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 9.sp
                            ),
                            fontWeight = FontWeight.Bold,
                            color = badgeText,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Text(
                        text = entry.category,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 9.5.sp
                        ),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "${entry.durationMs}ms",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 9.5.sp
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Icon(
                        imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = if (expanded) "Collapse details" else "Expand details",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "${entry.method} ${entry.host.ifBlank { entry.url }}",
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = timeLabel,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 9.sp
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (!entry.note.isNullOrBlank()) {
                Text(
                    text = entry.note,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 9.5.sp
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = if (expanded) 4 else 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier.padding(top = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = "URL: ${entry.url}",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 9.5.sp
                        ),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (!entry.locationHeader.isNullOrBlank()) {
                        Text(
                            text = "Location: ${entry.locationHeader}",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 9.5.sp
                            ),
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Text(
                        text = "Bytes: ${entry.responseBytes} · Type: ${entry.contentType ?: "n/a"} · App v${entry.appVersion}",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 9.sp
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (!entry.responsePreview.isNullOrBlank()) {
                        Text(
                            text = "Preview: \"${entry.responsePreview}\"",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 9.sp
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}
