package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Newspaper
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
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
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.SyndicatedLookupState
import com.example.model.SyndicatedRejectedCandidate
import com.example.model.SyndicatedReprintCandidate
import com.example.model.SyndicatedSourceReport
import com.example.model.SyndicatedSourceScanStatus
import com.example.model.WebSearchHandoffLink

/**
 * Inline Syndicated Free Reprints subsection embedded inside the unified Paywall & Archive
 * Recovery panel. Displays ONLY strictly verified, unlocked syndicated reprints alongside
 * transparent per-source scan diagnostics and zero-key browser search handoffs.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun InlineSyndicatedRecoverySection(
    syndicatedLookupState: SyndicatedLookupState,
    copiedTextState: String?,
    onRecheckSyndicated: () -> Unit,
    onCopyReprintLink: (SyndicatedReprintCandidate) -> Unit,
    onCopyReprintBundle: (SyndicatedReprintCandidate) -> Unit,
    onShareReprintBundle: (SyndicatedReprintCandidate) -> Unit,
    onOpenUrl: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    if (syndicatedLookupState is SyndicatedLookupState.Idle) return

    val isSearching = syndicatedLookupState is SyndicatedLookupState.Searching
    val sourceReports = when (syndicatedLookupState) {
        is SyndicatedLookupState.Searching -> syndicatedLookupState.sourceReports
        is SyndicatedLookupState.Completed -> syndicatedLookupState.sourceReports
        SyndicatedLookupState.Idle -> emptyList()
    }
    val candidates = when (syndicatedLookupState) {
        is SyndicatedLookupState.Searching -> syndicatedLookupState.candidates
        is SyndicatedLookupState.Completed -> syndicatedLookupState.candidates
        SyndicatedLookupState.Idle -> emptyList()
    }
    val rejectedCandidates = when (syndicatedLookupState) {
        is SyndicatedLookupState.Searching -> syndicatedLookupState.rejectedCandidates
        is SyndicatedLookupState.Completed -> syndicatedLookupState.rejectedCandidates
        SyndicatedLookupState.Idle -> emptyList()
    }
    val webSearchLinks = when (syndicatedLookupState) {
        is SyndicatedLookupState.Searching -> syndicatedLookupState.webSearchLinks
        is SyndicatedLookupState.Completed -> syndicatedLookupState.webSearchLinks
        SyndicatedLookupState.Idle -> emptyList()
    }

    var inspectedReport by remember { mutableStateOf<SyndicatedSourceReport?>(null) }
    var inspectedCandidate by remember { mutableStateOf<SyndicatedReprintCandidate?>(null) }
    var showRejectedDialog by remember { mutableStateOf(false) }

    val emeraldAccent = Color(0xFF10B981)
    val emeraldBg = Color(0xFF062E22)
    val emeraldText = Color(0xFF6EE7B7)
    val amberAccent = Color(0xFFF59E0B)
    val amberBg = Color(0xFF2B1C06)
    val amberText = Color(0xFFFDE68A)

    inspectedReport?.let { report ->
        SyndicatedSourceDiagnosticDialog(
            report = report,
            onDismiss = { inspectedReport = null }
        )
    }

    inspectedCandidate?.let { cand ->
        SyndicatedCandidateDiagnosticDialog(
            candidate = cand,
            onDismiss = { inspectedCandidate = null },
            onOpenUrl = onOpenUrl
        )
    }

    if (showRejectedDialog) {
        SyndicatedRejectedDialog(
            rejectedCandidates = rejectedCandidates,
            onDismiss = { showRejectedDialog = false }
        )
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("syndicated_recovery_section"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Section Header + Re-check action
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Default.Newspaper,
                    contentDescription = "Syndicated free reprints",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (isSearching) {
                        "SYNDICATED REPRINTS · VERIFYING..."
                    } else {
                        "SYNDICATED FREE REPRINTS · STRICT MATCH"
                    },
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

            if (!isSearching) {
                Row(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { onRecheckSyndicated() }
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                        .testTag("recheck_syndicated_button"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "Re-check syndicated reprints",
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "RE-CHECK",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp
                        ),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
            }
        }

        // Verified Syndicated Reprint Cards
        for (candidate in candidates) {
            SyndicatedReprintCard(
                candidate = candidate,
                isLinkCopied = copiedTextState == candidate.reprintUrl,
                emeraldAccent = emeraldAccent,
                emeraldBg = emeraldBg,
                emeraldText = emeraldText,
                onInspectStatus = { inspectedCandidate = candidate },
                onCopyLink = { onCopyReprintLink(candidate) },
                onCopyBundle = { onCopyReprintBundle(candidate) },
                onShareBundle = { onShareReprintBundle(candidate) },
                onOpenUrl = { onOpenUrl(candidate.reprintUrl) }
            )
        }

        // Honest Empty State when completed with 0 verified reprints
        AnimatedVisibility(visible = !isSearching && candidates.isEmpty()) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("no_syndicated_reprints_banner"),
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = if (rejectedCandidates.isNotEmpty()) {
                            "No unlocked syndicated reprint passed strict verification (${rejectedCandidates.size} non-reprint or paywalled candidate(s) filtered out)."
                        } else {
                            "No free syndicated reprint found across Bing News, Google News, or DuckDuckGo. Try the one-tap browser searches or archives below."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        lineHeight = 16.sp
                    )
                    if (rejectedCandidates.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { showRejectedDialog = true }
                                .padding(horizontal = 4.dp, vertical = 4.dp)
                                .testTag("view_rejected_syndicated_button"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Info,
                                contentDescription = "Inspect filtered candidates",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = "Inspect ${rejectedCandidates.size} filtered candidate(s)",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp,
                                    textDecoration = TextDecoration.Underline
                                ),
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }

        // Per-Source Status Chips (clickable for scan diagnostics)
        if (sourceReports.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                for (report in sourceReports) {
                    val (bg, border, textColor) = when (report.status) {
                        SyndicatedSourceScanStatus.FOUND -> Triple(emeraldBg, emeraldAccent.copy(alpha = 0.7f), emeraldText)
                        SyndicatedSourceScanStatus.RATE_LIMITED,
                        SyndicatedSourceScanStatus.ERROR -> Triple(amberBg, amberAccent.copy(alpha = 0.7f), amberText)
                        else -> Triple(
                            MaterialTheme.colorScheme.surfaceVariant,
                            MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
                            MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Surface(
                        onClick = { inspectedReport = report },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("syndicated_source_chip_${report.platform.name.lowercase()}"),
                        shape = RoundedCornerShape(8.dp),
                        color = bg,
                        border = BorderStroke(1.dp, border)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            if (report.status == SyndicatedSourceScanStatus.CHECKING) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(12.dp),
                                    strokeWidth = 1.8.dp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.Info,
                                    contentDescription = "Inspect ${report.platform.displayName} scan",
                                    tint = textColor,
                                    modifier = Modifier.size(13.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = "${report.platform.shortLabel}: ${report.shortStatusLabel}",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 9.5.sp,
                                    textDecoration = TextDecoration.Underline
                                ),
                                fontWeight = FontWeight.Bold,
                                color = textColor
                            )
                        }
                    }
                }
            }
        }

        // One-Tap Zero-Key Browser Search Fallbacks
        if (webSearchLinks.isNotEmpty() && !isSearching && candidates.isEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(
                    text = "ONE-TAP REPRINT SEARCH IN BROWSER (ZERO KEYS)",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 9.sp
                    ),
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    for (link in webSearchLinks) {
                        SyndicatedWebSearchChip(
                            link = link,
                            onClick = { onOpenUrl(link.url) }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SyndicatedReprintCard(
    candidate: SyndicatedReprintCandidate,
    isLinkCopied: Boolean,
    emeraldAccent: Color,
    emeraldBg: Color,
    emeraldText: Color,
    onInspectStatus: () -> Unit,
    onCopyLink: () -> Unit,
    onCopyBundle: () -> Unit,
    onShareBundle: () -> Unit,
    onOpenUrl: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("syndicated_candidate_card_${candidate.domain}"),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        border = BorderStroke(1.2.dp, emeraldAccent.copy(alpha = 0.8f))
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Outlet Header + Clickable Verification Badge
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = candidate.outletName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val datePart = candidate.publishedAtDisplay?.let { " · $it" }.orEmpty()
                    Text(
                        text = "${candidate.domain} · via ${candidate.sourcePlatform.shortLabel}$datePart",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 9.5.sp
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.width(6.dp))

                Surface(
                    onClick = onInspectStatus,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("syndicated_status_link_${candidate.domain}"),
                    shape = RoundedCornerShape(6.dp),
                    color = emeraldBg,
                    border = BorderStroke(1.dp, emeraldAccent.copy(alpha = 0.8f))
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = "[ ✓ ${candidate.displayShortStatus} ]",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 9.5.sp,
                                textDecoration = TextDecoration.Underline
                            ),
                            fontWeight = FontWeight.Bold,
                            color = emeraldText
                        )
                    }
                }
            }

            // Reprint Match-Evidence Chips
            if (candidate.matchProofs.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    for (proof in candidate.matchProofs) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = emeraldBg.copy(alpha = 0.7f),
                            border = BorderStroke(1.dp, emeraldAccent.copy(alpha = 0.45f))
                        ) {
                            Text(
                                text = proof,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 9.sp
                                ),
                                fontWeight = FontWeight.Bold,
                                color = emeraldText,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }

            if (!candidate.extractedTitle.isNullOrBlank()) {
                Text(
                    text = candidate.extractedTitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    lineHeight = 16.sp
                )
            }

            // 48dp Action Row: Copy Link | Bundle | Share | Open
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Button(
                    onClick = onCopyLink,
                    modifier = Modifier
                        .weight(1.35f)
                        .height(48.dp)
                        .testTag("copy_syndicated_link_button"),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = emeraldAccent,
                        contentColor = Color.Black
                    )
                ) {
                    Icon(
                        imageVector = if (isLinkCopied) Icons.Default.Check else Icons.Default.ContentCopy,
                        contentDescription = "Copy free reprint link",
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = if (isLinkCopied) "Copied!" else "Copy Link",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }

                OutlinedButton(
                    onClick = onCopyBundle,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("copy_syndicated_bundle_button"),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 6.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                ) {
                    Text(
                        text = "Bundle",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1
                    )
                }

                OutlinedButton(
                    onClick = onShareBundle,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("share_syndicated_button"),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                ) {
                    Icon(
                        imageVector = Icons.Default.Share,
                        contentDescription = "Share free reprint bundle",
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }

                OutlinedButton(
                    onClick = onOpenUrl,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("open_syndicated_button"),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                        contentDescription = "Open free reprint in browser",
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

@Composable
private fun SyndicatedWebSearchChip(
    link: WebSearchHandoffLink,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = Modifier
            .heightIn(min = 48.dp)
            .testTag("web_syndicate_search_${link.engineName.lowercase()}"),
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(14.dp)
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = "${link.label} ↗",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp
                ),
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun SyndicatedSourceDiagnosticDialog(
    report: SyndicatedSourceReport,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "${report.platform.displayName} Scan",
                style = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Monospace),
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Status: ${report.shortStatusLabel}",
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = report.detail,
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    text = buildString {
                        appendLine("Raw Feed Results: ${report.scannedResultsCount}")
                        appendLine("Verified Free Reprints: ${report.verifiedReprintCount}")
                        appendLine("Elapsed: ${report.durationMs} ms")
                        report.httpStatusCode?.let { appendLine("HTTP Status: $it") }
                        if (report.queriesExecuted.isNotEmpty()) {
                            appendLine("Queries:")
                            report.queriesExecuted.forEach { appendLine("  • $it") }
                        }
                    }.trim(),
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (report.traceEntries.isNotEmpty()) {
                    HorizontalDivider()
                    Text(
                        text = "HTTP Trace (${report.traceEntries.size} requests):",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        fontWeight = FontWeight.Bold
                    )
                    for (entry in report.traceEntries.take(6)) {
                        Text(
                            text = "${entry.method} [${entry.statusCode ?: "-"}] ${entry.durationMs}ms ${entry.url}",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        }
    )
}

@Composable
private fun SyndicatedCandidateDiagnosticDialog(
    candidate: SyndicatedReprintCandidate,
    onDismiss: () -> Unit,
    onOpenUrl: (String) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Reprint Verification Details",
                style = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Monospace),
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = candidate.displayShortStatus,
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = candidate.statusDetail,
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    text = buildString {
                        appendLine("Outlet: ${candidate.outletName} (${candidate.domain})")
                        appendLine("Discovered Via: ${candidate.sourcePlatform.displayName}")
                        appendLine("Headline Match: ${candidate.headlineSimilarityPercent}%")
                        appendLine("Proofs: ${candidate.matchProofs.joinToString(", ")}")
                        appendLine("Editorial Prose: ${candidate.editorialParagraphCount} paragraphs · ~${candidate.estimatedWordCount ?: 0} words")
                        candidate.httpStatusCode?.let { appendLine("Live HTTP: $it") }
                        appendLine("Cleaned Reprint URL:")
                        append(candidate.reprintUrl)
                    },
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    onDismiss()
                    onOpenUrl(candidate.reprintUrl)
                }
            ) {
                Text("Open Link ↗")
            }
        }
    )
}

@Composable
private fun SyndicatedRejectedDialog(
    rejectedCandidates: List<SyndicatedRejectedCandidate>,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Filtered Candidates (${rejectedCandidates.size})",
                style = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Monospace),
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Strict reprint verification excluded these candidates because they were paywalled, lacked full editorial text, or appeared to be related coverage rather than a syndicated reprint:",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                for (rej in rejectedCandidates) {
                    HorizontalDivider()
                    Text(
                        text = "${rej.outletName} (${rej.domain}) · ${rej.headlineSimilarityPercent}% match",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (!rej.title.isNullOrBlank()) {
                        Text(
                            text = rej.title,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = "Reason: ${rej.rejectionReason}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = Color(0xFFFDE68A)
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        }
    )
}
