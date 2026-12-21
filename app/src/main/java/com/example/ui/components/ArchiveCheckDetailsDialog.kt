package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.cleaner.NetworkTraceRecorder
import com.example.cleaner.UrlSecurityValidator
import com.example.model.ArchiveCandidate
import com.example.model.ArchiveValidationStatus
import com.example.ui.theme.cyberColors

/**
 * Interactive debugging modal showing the full Stage 1 & Stage 2 check details and per-request
 * HTTP trace for a single archive provider.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ArchiveCheckDetailsDialog(
    candidate: ArchiveCandidate,
    onDismiss: () -> Unit,
    onCopyCheckDetails: (ArchiveCandidate) -> Unit,
    onCopyFullTrace: () -> Unit,
    onOpenArchive: (String) -> Unit
) {
    val details = candidate.checkDetails

    val cyber = MaterialTheme.cyberColors
    val emeraldBorder = cyber.successBorder
    val emeraldBg = cyber.successBadgeBg
    val emeraldText = cyber.onSuccessBadge
    val amberBorder = cyber.warningBorder
    val amberBg = cyber.warningBadgeBg
    val amberText = cyber.onWarningBadge

    val (statusBg, statusBorder, statusText) = when (candidate.validationStatus) {
        ArchiveValidationStatus.VERIFIED_FULL_ARTICLE -> Triple(emeraldBg, emeraldBorder, emeraldText)
        ArchiveValidationStatus.SNAPSHOT_PARTIAL_OR_PAYWALLED,
        ArchiveValidationStatus.UNVALIDATED_CAPTCHA_OR_LOOKUP -> Triple(amberBg, amberBorder, amberText)
        ArchiveValidationStatus.SNAPSHOT_UNVERIFIED -> Triple(
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.primary,
            MaterialTheme.colorScheme.onPrimaryContainer
        )
        else -> Triple(
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.outline,
            MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 24.dp)
                .widthIn(max = 560.dp)
                .cyberCornerBrackets(
                    color = MaterialTheme.colorScheme.primary,
                    cornerLength = 10.dp,
                    strokeWidth = 2.dp,
                    inset = 4.dp
                )
                .testTag("archive_check_details_dialog"),
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.6.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.75f)),
            tonalElevation = 8.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "#${candidate.provider.trustRank} ${candidate.provider.displayName} // CHECK DETAILS",
                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = candidate.provider.trustTierLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("close_archive_details_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close check details",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                // Status + Timing chips
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = statusBg,
                        border = BorderStroke(1.dp, statusBorder.copy(alpha = 0.8f))
                    ) {
                        Text(
                            text = "[ ${candidate.displayShortStatus} ]",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp
                            ),
                            fontWeight = FontWeight.Bold,
                            color = statusText,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                    if (details != null) {
                        if (details.durationMs > 0L) {
                            DetailMetaChip("${details.durationMs}ms")
                        }
                        details.httpStatusCode?.let { code ->
                            DetailMetaChip("HTTP $code")
                        }
                        if (details.htmlBytesRead > 0) {
                            val size = NetworkTraceRecorder.formatCompactBytes(details.htmlBytesRead)
                            DetailMetaChip(if (details.wasHtmlTruncated) "$size (TRUNC)" else size)
                        }
                        if (details.editorialParagraphCount > 0 || details.editorialWordCount > 0) {
                            DetailMetaChip("${details.editorialParagraphCount}p · ${details.editorialWordCount}w")
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                CyberCompactDivider(
                    accentColor = cyber.cyberRailPrimary,
                    secondaryColor = cyber.cyberRailSecondary
                )
                Spacer(modifier = Modifier.height(10.dp))

                // Scrollable Body
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Decision summary
                    val summaryText = details?.decisionSummary?.ifBlank { candidate.statusDetail }
                        ?: candidate.statusDetail.ifBlank { candidate.validationStatus.name }
                    DetailBlock(title = "RESULT SUMMARY") {
                        Text(
                            text = summaryText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            lineHeight = 17.sp
                        )
                    }

                    // URLs checked
                    if (details != null) {
                        DetailBlock(title = "TARGET URL CHECKED") {
                            Text(
                                text = details.queriedUrl,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp
                                ),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            if (!details.alternateQueryStrippedUrl.isNullOrBlank()) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "CANONICAL QUERY-STRIPPED RETRY:",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 9.5.sp
                                    ),
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                                Text(
                                    text = details.alternateQueryStrippedUrl,
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.sp
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }

                    if (candidate.archiveUrl.isNotBlank()) {
                        DetailBlock(title = "RESOLVED / LOOKUP URL") {
                            Text(
                                text = candidate.archiveUrl,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp
                                ),
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    if (!candidate.extractedTitle.isNullOrBlank()) {
                        DetailBlock(title = "EXTRACTED TITLE") {
                            Text(
                                text = candidate.extractedTitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }

                    if (details != null && details.detectedFlags.isNotEmpty()) {
                        DetailBlock(title = "HEURISTIC & DIAGNOSTIC FLAGS") {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                for (flag in details.detectedFlags) {
                                    DetailMetaChip(flag)
                                }
                            }
                        }
                    }

                    // Per-Provider HTTP Request / Response Trace
                    val traces = details?.traceEntries.orEmpty()
                    DetailBlock(title = "NETWORK STEPS (${traces.size})") {
                        if (traces.isEmpty()) {
                            Text(
                                text = "No outbound HTTP calls recorded for this check.",
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                for (entry in traces) {
                                    Surface(
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(6.dp),
                                        color = MaterialTheme.colorScheme.surface,
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                                    ) {
                                        Text(
                                            text = NetworkTraceRecorder.formatEntryCondensed(entry),
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 10.sp
                                            ),
                                            color = MaterialTheme.colorScheme.onSurface,
                                            lineHeight = 14.sp,
                                            modifier = Modifier.padding(8.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                CyberCompactDivider(
                    accentColor = cyber.cyberRailPrimary,
                    secondaryColor = cyber.cyberRailSecondary
                )
                Spacer(modifier = Modifier.height(10.dp))

                // Action Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Button(
                        onClick = { onCopyCheckDetails(candidate) },
                        modifier = Modifier
                            .weight(1.15f)
                            .height(48.dp)
                            .testTag("copy_archive_check_details_button"),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Default.ContentCopy,
                            contentDescription = "Copy check details",
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Copy Info",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }

                    OutlinedButton(
                        onClick = onCopyFullTrace,
                        modifier = Modifier
                            .weight(1.05f)
                            .height(48.dp)
                            .testTag("copy_full_trace_from_details_button"),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.6f))
                    ) {
                        Icon(
                            imageVector = Icons.Default.Terminal,
                            contentDescription = "Copy full network trace",
                            modifier = Modifier.size(15.dp),
                            tint = MaterialTheme.colorScheme.secondary
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Full Trace",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.secondary,
                            maxLines = 1
                        )
                    }

                    if (UrlSecurityValidator.isSafeHttpUrl(candidate.archiveUrl)) {
                        OutlinedButton(
                            onClick = { onOpenArchive(candidate.archiveUrl) },
                            modifier = Modifier
                                .weight(0.8f)
                                .height(48.dp)
                                .testTag("open_archive_from_details_button"),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 6.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                contentDescription = "Open archive link",
                                modifier = Modifier.size(15.dp),
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(
                                text = "Open",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailBlock(
    title: String,
    content: @Composable () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
        border = BorderStroke(1.2.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f))
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 9.5.sp
                ),
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.height(4.dp))
            content()
        }
    }
}

@Composable
private fun DetailMetaChip(label: String) {
    Surface(
        shape = RoundedCornerShape(5.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontFamily = FontFamily.Monospace,
                fontSize = 9.5.sp
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

fun formatSingleArchiveCheckDetails(candidate: ArchiveCandidate): String {
    val d = candidate.checkDetails
    return buildString {
        append("=== #${candidate.provider.trustRank} ${candidate.provider.displayName} Check Details ===\n")
        append("Status: ${candidate.validationStatus.name} (${candidate.displayShortStatus})\n")
        if (d != null) {
            append("Queried URL: ${d.queriedUrl}\n")
            if (!d.alternateQueryStrippedUrl.isNullOrBlank()) {
                append("Canonical Fallback URL: ${d.alternateQueryStrippedUrl}\n")
            }
            append("Duration: ${d.durationMs}ms")
            d.httpStatusCode?.let { append(" | Last HTTP: $it") }
            if (d.htmlBytesRead > 0) {
                append(" | Bytes: ${NetworkTraceRecorder.formatCompactBytes(d.htmlBytesRead)}")
                if (d.wasHtmlTruncated) append(" (truncated)")
            }
            append("\n")
            if (d.editorialParagraphCount > 0 || d.editorialWordCount > 0) {
                append("Editorial Content: ${d.editorialParagraphCount} paragraphs, ~${d.editorialWordCount} words\n")
            }
            if (d.detectedFlags.isNotEmpty()) {
                append("Flags: ${d.detectedFlags.joinToString(", ")}\n")
            }
            append("Decision: ${d.decisionSummary.ifBlank { candidate.statusDetail }}\n")
        } else {
            append("Detail: ${candidate.statusDetail}\n")
        }
        if (candidate.archiveUrl.isNotBlank()) {
            append("Archive URL: ${candidate.archiveUrl}\n")
        }
        if (d != null && d.traceEntries.isNotEmpty()) {
            append("--- Network Steps (${d.traceEntries.size}) ---\n")
            for (entry in d.traceEntries) {
                append(NetworkTraceRecorder.formatEntryCondensed(entry))
                append("\n")
            }
        }
    }.trimEnd()
}
