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
import androidx.compose.material.icons.filled.CardGiftcard
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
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
import com.example.model.GiftLinkCandidate
import com.example.model.GiftLookupState
import com.example.model.GiftSourcePlatform
import com.example.model.GiftSourceReport
import com.example.model.GiftSourceScanStatus
import com.example.model.GiftValidationStatus
import com.example.model.WebSearchHandoffLink

/**
 * Inline Shared Gift Links subsection embedded inside the Paywall & Archive Recovery panel.
 *
 * Surfaces verified unlocked gift links above archived snapshots, shows per-source scan status
 * chips (Bluesky, Hacker News, Reddit), provides one-tap zero-key web search handoffs, and
 * demotes expired/locked gift tokens into a compact muted footer.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun InlineGiftLinkRecoverySection(
    giftLookupState: GiftLookupState,
    copiedTextState: String?,
    onRecheckGiftLinks: () -> Unit,
    onCopyGiftLink: (GiftLinkCandidate) -> Unit,
    onCopyGiftBundle: (GiftLinkCandidate) -> Unit,
    onShareGiftBundle: (GiftLinkCandidate) -> Unit,
    onOpenUrl: (String) -> Unit,
    onOpenBlueskySettings: () -> Unit,
    onOpenRedditLogin: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    if (giftLookupState is GiftLookupState.Idle) return

    val isSearching = giftLookupState is GiftLookupState.Searching
    val publisherName = when (giftLookupState) {
        is GiftLookupState.Searching -> giftLookupState.publisherName
        is GiftLookupState.Completed -> giftLookupState.publisherName
        GiftLookupState.Idle -> ""
    }
    val sourceReports = when (giftLookupState) {
        is GiftLookupState.Searching -> giftLookupState.sourceReports
        is GiftLookupState.Completed -> giftLookupState.sourceReports
        GiftLookupState.Idle -> emptyList()
    }
    val candidates = when (giftLookupState) {
        is GiftLookupState.Searching -> giftLookupState.candidates
        is GiftLookupState.Completed -> giftLookupState.candidates
        GiftLookupState.Idle -> emptyList()
    }
    val webSearchLinks = when (giftLookupState) {
        is GiftLookupState.Searching -> giftLookupState.webSearchLinks
        is GiftLookupState.Completed -> giftLookupState.webSearchLinks
        GiftLookupState.Idle -> emptyList()
    }

    val actionable = candidates.filter { it.isActionable }
    val expired = candidates.filter { it.isExpiredOrLocked }
    val blueskyNeedsAuth = sourceReports.any {
        it.platform == GiftSourcePlatform.BLUESKY && it.status == GiftSourceScanStatus.AUTH_REQUIRED
    }
    val redditNeedsAuth = sourceReports.any {
        it.platform == GiftSourcePlatform.REDDIT && it.status == GiftSourceScanStatus.AUTH_REQUIRED
    }

    var inspectedReport by remember { mutableStateOf<GiftSourceReport?>(null) }
    var inspectedCandidate by remember { mutableStateOf<GiftLinkCandidate?>(null) }

    val emeraldAccent = Color(0xFF10B981)
    val emeraldBg = Color(0xFF062E22)
    val emeraldText = Color(0xFF6EE7B7)
    val amberAccent = Color(0xFFF59E0B)
    val amberBg = Color(0xFF2B1C06)
    val amberText = Color(0xFFFDE68A)

    inspectedReport?.let { report ->
        GiftSourceDiagnosticDialog(
            report = report,
            onDismiss = { inspectedReport = null },
            onOpenBlueskySettings = {
                inspectedReport = null
                onOpenBlueskySettings()
            },
            onOpenRedditLogin = {
                inspectedReport = null
                onOpenRedditLogin()
            }
        )
    }

    inspectedCandidate?.let { cand ->
        GiftCandidateDiagnosticDialog(
            candidate = cand,
            onDismiss = { inspectedCandidate = null },
            onOpenUrl = onOpenUrl
        )
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("gift_link_recovery_section"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Section header + Re-check action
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
                    imageVector = Icons.Default.CardGiftcard,
                    contentDescription = "Shared gift links",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (isSearching) {
                        "SHARED GIFT LINKS · SCANNING SOCIAL..."
                    } else {
                        "SHARED GIFT LINKS · ${publisherName.uppercase()}"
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
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { onRecheckGiftLinks() }
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                        .testTag("recheck_gift_links_button"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "Re-check gift links",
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

        // Actionable Gift Link Candidates (Verified Unlocked first, then Unverified / Checking)
        for (candidate in actionable) {
            GiftLinkCandidateCard(
                candidate = candidate,
                isGiftLinkCopied = copiedTextState == candidate.giftUrl,
                emeraldAccent = emeraldAccent,
                emeraldBg = emeraldBg,
                emeraldText = emeraldText,
                amberAccent = amberAccent,
                amberBg = amberBg,
                amberText = amberText,
                onInspectStatus = { inspectedCandidate = candidate },
                onCopyGiftLink = { onCopyGiftLink(candidate) },
                onCopyGiftBundle = { onCopyGiftBundle(candidate) },
                onShareGiftBundle = { onShareGiftBundle(candidate) },
                onOpenUrl = onOpenUrl
            )
        }

        // Empty-state concise summary when completed with no active gift links
        AnimatedVisibility(visible = !isSearching && actionable.isEmpty()) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("no_gift_links_found_banner"),
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
            ) {
                Text(
                    text = if (expired.isNotEmpty()) {
                        "Only expired or locked gift links were found. Try the quick web searches or verified archives below."
                    } else {
                        "No active shared gift links matched this exact article on Bluesky, HN, or Reddit. Try quick web search or archives below."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 16.sp,
                    modifier = Modifier.padding(10.dp)
                )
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
                        GiftSourceScanStatus.FOUND -> Triple(emeraldBg, emeraldAccent.copy(alpha = 0.7f), emeraldText)
                        GiftSourceScanStatus.AUTH_REQUIRED,
                        GiftSourceScanStatus.RATE_LIMITED -> Triple(amberBg, amberAccent.copy(alpha = 0.7f), amberText)
                        else -> Triple(
                            MaterialTheme.colorScheme.surfaceVariant,
                            MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
                            MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Surface(
                        onClick = { inspectedReport = report },
                        modifier = Modifier
                            .heightIn(min = 34.dp)
                            .testTag("gift_source_chip_${report.platform.name.lowercase()}"),
                        shape = RoundedCornerShape(8.dp),
                        color = bg,
                        border = BorderStroke(1.dp, border)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                        ) {
                            if (report.status == GiftSourceScanStatus.CHECKING) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(11.dp),
                                    strokeWidth = 1.8.dp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.Info,
                                    contentDescription = "Inspect ${report.platform.displayName} scan",
                                    tint = textColor,
                                    modifier = Modifier.size(12.dp)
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

        // Contextual one-tap shortcut to Protection settings if Bluesky returned HTTP 403
        AnimatedVisibility(visible = blueskyNeedsAuth) {
            Surface(
                onClick = onOpenBlueskySettings,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("bluesky_auth_prompt_row"),
                shape = RoundedCornerShape(10.dp),
                color = amberBg.copy(alpha = 0.75f),
                border = BorderStroke(1.dp, amberAccent.copy(alpha = 0.5f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Key,
                        contentDescription = "Configure Bluesky App Password",
                        tint = amberText,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Bluesky blocked public search (403). Tap to add an optional Bluesky App Password in Protection, or use Bluesky Web below.",
                        style = MaterialTheme.typography.bodySmall,
                        color = amberText,
                        lineHeight = 15.sp,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Contextual one-tap shortcut to sign into Reddit inside an isolated WebView Multi-Profile
        AnimatedVisibility(visible = redditNeedsAuth) {
            Surface(
                onClick = onOpenRedditLogin,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("reddit_auth_prompt_row"),
                shape = RoundedCornerShape(10.dp),
                color = amberBg.copy(alpha = 0.75f),
                border = BorderStroke(1.dp, amberAccent.copy(alpha = 0.5f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = "Sign into isolated Reddit WebView profile",
                        tint = amberText,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Reddit blocks unauthenticated JSON search (403). Tap to sign into an isolated WebView profile, or use Reddit Web below.",
                        style = MaterialTheme.typography.bodySmall,
                        color = amberText,
                        lineHeight = 15.sp,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // One-Tap Web Search Handoff Links (Zero-Key Browser Fallbacks)
        if (webSearchLinks.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(
                    text = "ONE-TAP GIFT SEARCH IN BROWSER (ZERO KEYS)",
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
                        WebSearchHandoffChip(
                            link = link,
                            onClick = { onOpenUrl(link.url) }
                        )
                    }
                }
            }
        }

        // Demoted Muted Footer for Expired / Locked Gift Links
        if (expired.isNotEmpty()) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("expired_gift_links_footer"),
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                border = BorderStroke(1.dp, amberAccent.copy(alpha = 0.35f))
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "[ ✕ EXPIRED / LOCKED GIFT LINKS ]",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp
                        ),
                        fontWeight = FontWeight.Bold,
                        color = amberText.copy(alpha = 0.9f)
                    )
                    for (dead in expired) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${dead.sourcePlatform.displayName} · ${dead.authorLabel}",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 10.sp
                                    ),
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = dead.displayShortStatus,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 9.5.sp,
                                        textDecoration = TextDecoration.Underline
                                    ),
                                    color = amberText,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .clickable { inspectedCandidate = dead }
                                        .padding(vertical = 2.dp)
                                )
                            }
                            Surface(
                                onClick = { onOpenUrl(dead.giftUrl) },
                                modifier = Modifier.heightIn(min = 34.dp),
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                            ) {
                                Text(
                                    text = "Open ↗",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 10.sp
                                    ),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GiftLinkCandidateCard(
    candidate: GiftLinkCandidate,
    isGiftLinkCopied: Boolean,
    emeraldAccent: Color,
    emeraldBg: Color,
    emeraldText: Color,
    amberAccent: Color,
    amberBg: Color,
    amberText: Color,
    onInspectStatus: () -> Unit,
    onCopyGiftLink: () -> Unit,
    onCopyGiftBundle: () -> Unit,
    onShareGiftBundle: () -> Unit,
    onOpenUrl: (String) -> Unit
) {
    val isVerified = candidate.validationStatus == GiftValidationStatus.VERIFIED_UNLOCKED
    val isChecking = candidate.validationStatus == GiftValidationStatus.CHECKING

    val borderColor = when {
        isVerified -> emeraldAccent.copy(alpha = 0.8f)
        isChecking -> MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
        else -> amberAccent.copy(alpha = 0.65f)
    }
    val badgeBg = when {
        isVerified -> emeraldBg
        isChecking -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
        else -> amberBg
    }
    val badgeText = when {
        isVerified -> emeraldText
        isChecking -> MaterialTheme.colorScheme.primary
        else -> amberText
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("gift_candidate_card_${candidate.sourcePlatform.name.lowercase()}"),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        border = BorderStroke(1.2.dp, borderColor)
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Top Row: Platform + Author + Clickable Status Badge
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${candidate.sourcePlatform.displayName} · ${candidate.authorLabel}",
                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val datePart = candidate.postedAtDisplay?.let { " · $it" }.orEmpty()
                    Text(
                        text = "Token: ${candidate.giftParamMatched}$datePart",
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
                    shape = RoundedCornerShape(6.dp),
                    color = badgeBg,
                    border = BorderStroke(1.dp, borderColor),
                    modifier = Modifier.testTag("gift_status_link_${candidate.sourcePlatform.name.lowercase()}")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)
                    ) {
                        if (isChecking) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(11.dp),
                                strokeWidth = 1.8.dp,
                                color = badgeText
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                        }
                        Text(
                            text = candidate.displayShortStatus,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 9.5.sp,
                                textDecoration = TextDecoration.Underline
                            ),
                            fontWeight = FontWeight.Bold,
                            color = badgeText
                        )
                    }
                }
            }

            if (candidate.statusDetail.isNotBlank()) {
                Text(
                    text = candidate.statusDetail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 16.sp
                )
            }

            if (!candidate.postSnippet.isNullOrBlank()) {
                Text(
                    text = "\"${candidate.postSnippet}\"",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    lineHeight = 15.sp
                )
            }

            // Primary Action Row (48dp touch targets)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Button(
                    onClick = onCopyGiftLink,
                    modifier = Modifier
                        .weight(1.35f)
                        .height(48.dp)
                        .testTag("copy_gift_link_button"),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isVerified) emeraldAccent else MaterialTheme.colorScheme.primary,
                        contentColor = Color.Black
                    )
                ) {
                    Icon(
                        imageVector = if (isGiftLinkCopied) Icons.Default.Check else Icons.Default.ContentCopy,
                        contentDescription = "Copy clean gift link",
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = if (isGiftLinkCopied) "Copied!" else "Copy Gift",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }

                OutlinedButton(
                    onClick = onCopyGiftBundle,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("copy_gift_bundle_button"),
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
                    onClick = onShareGiftBundle,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("share_gift_button"),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                ) {
                    Icon(
                        imageVector = Icons.Default.Share,
                        contentDescription = "Share gift link bundle",
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }

                OutlinedButton(
                    onClick = { onOpenUrl(candidate.giftUrl) },
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("open_gift_button"),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                        contentDescription = "Open gift article",
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            // Secondary subtle Source Post link
            if (candidate.sourcePostUrl.isNotBlank()) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { onOpenUrl(candidate.sourcePostUrl) }
                        .padding(vertical = 4.dp, horizontal = 2.dp)
                        .testTag("open_gift_source_post"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                        contentDescription = "View source social post",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(12.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = "View original ${candidate.sourcePlatform.displayName} post by ${candidate.authorLabel}",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            textDecoration = TextDecoration.Underline
                        ),
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun WebSearchHandoffChip(
    link: WebSearchHandoffLink,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = Modifier
            .heightIn(min = 40.dp)
            .testTag("web_gift_search_${link.engineName.lowercase()}"),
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
private fun GiftSourceDiagnosticDialog(
    report: GiftSourceReport,
    onDismiss: () -> Unit,
    onOpenBlueskySettings: () -> Unit,
    onOpenRedditLogin: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "${report.platform.displayName} Gift Scan",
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
                        appendLine("Items Scanned: ${report.scannedPostsCount}")
                        if (report.inspectedThreadsCount > 0) {
                            appendLine("Threads Inspected: ${report.inspectedThreadsCount}")
                        }
                        appendLine("Matched Gift Links: ${report.matchedGiftCount}")
                        appendLine("Elapsed: ${report.durationMs} ms")
                        report.httpStatusCode?.let { appendLine("HTTP Status: $it") }
                        if (report.platform == GiftSourcePlatform.BLUESKY) {
                            appendLine("Auth Mode: ${if (report.usedAuthenticatedSession) "Authenticated App Password" else "Unauthenticated Public API"}")
                        } else if (report.platform == GiftSourcePlatform.REDDIT) {
                            appendLine("Auth Mode: ${if (report.usedAuthenticatedSession) "Isolated WebView Multi-Profile" else "Signed Out (Anonymous 403 Skipped)"}")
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
                    for (entry in report.traceEntries.take(10)) {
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
        },
        dismissButton = when {
            report.platform == GiftSourcePlatform.BLUESKY && report.status == GiftSourceScanStatus.AUTH_REQUIRED -> {
                {
                    TextButton(onClick = onOpenBlueskySettings) {
                        Text("Bluesky Settings")
                    }
                }
            }
            report.platform == GiftSourcePlatform.REDDIT && report.status == GiftSourceScanStatus.AUTH_REQUIRED -> {
                {
                    TextButton(onClick = onOpenRedditLogin) {
                        Text("Sign In (Isolated)")
                    }
                }
            }
            else -> null
        }
    )
}

@Composable
private fun GiftCandidateDiagnosticDialog(
    candidate: GiftLinkCandidate,
    onDismiss: () -> Unit,
    onOpenUrl: (String) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Gift Link Verification",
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
                        appendLine("Publisher: ${candidate.publisherName}")
                        appendLine("Gift Token: ${candidate.giftParamMatched}")
                        appendLine("Source: ${candidate.sourcePlatform.displayName} (${candidate.authorLabel})")
                        candidate.httpStatusCode?.let { appendLine("Live HTTP: $it") }
                        if (candidate.editorialParagraphCount > 0) {
                            appendLine("Editorial Prose: ${candidate.editorialParagraphCount} paragraphs · ~${candidate.estimatedWordCount ?: 0} words")
                        }
                        if (candidate.detectedFlags.isNotEmpty()) {
                            appendLine("Flags: ${candidate.detectedFlags.joinToString(", ")}")
                        }
                        appendLine("Cleaned Gift URL:")
                        append(candidate.giftUrl)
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
                    onOpenUrl(candidate.giftUrl)
                }
            ) {
                Text("Open Link ↗")
            }
        }
    )
}
