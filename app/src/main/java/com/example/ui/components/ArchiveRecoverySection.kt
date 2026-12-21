package com.example.ui.components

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.material3.HorizontalDivider
import com.example.cleaner.ArchiveShareFormatter
import com.example.model.AccessAssessment
import com.example.model.AccessRestrictionType
import com.example.model.ArchiveCandidate
import com.example.model.ArchiveLookupState
import com.example.model.ArchiveValidationStatus
import com.example.model.GiftLinkCandidate
import com.example.model.GiftLookupState
import com.example.model.SyndicatedLookupState
import com.example.model.SyndicatedReprintCandidate

/**
 * Inline archive recovery content embedded directly inside the unified [CleanResultCard].
 *
 * Displays trust-ordered actionable archive cards, a dedicated muted footer for confirmed
 * paywalled snapshots, and individual per-provider rows for unavailable/not-archived providers.
 * Every archive site shows its own specific status rendered as a clickable link that opens
 * [ArchiveCheckDetailsDialog] with the exact Stage 1/Stage 2 diagnostics and HTTP trace steps.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun InlineArchiveRecoveryContent(
    cleanedUrl: String,
    accessAssessment: AccessAssessment?,
    archiveLookupState: ArchiveLookupState,
    giftLookupState: GiftLookupState = GiftLookupState.Idle,
    syndicatedLookupState: SyndicatedLookupState = SyndicatedLookupState.Idle,
    copiedTextState: String?,
    onSearchArchives: () -> Unit,
    onSearchGiftLinksOnly: () -> Unit = {},
    onSearchSyndicatedOnly: () -> Unit = {},
    onCopyArchiveBundle: (ArchiveCandidate) -> Unit,
    onShareArchiveBundle: (ArchiveCandidate) -> Unit,
    onCopyGiftLink: (GiftLinkCandidate) -> Unit = {},
    onCopyGiftBundle: (GiftLinkCandidate) -> Unit = {},
    onShareGiftBundle: (GiftLinkCandidate) -> Unit = {},
    onCopyReprintLink: (SyndicatedReprintCandidate) -> Unit = {},
    onCopyReprintBundle: (SyndicatedReprintCandidate) -> Unit = {},
    onShareReprintBundle: (SyndicatedReprintCandidate) -> Unit = {},
    onOpenArchive: (String) -> Unit,
    onCopyCheckDetails: (ArchiveCandidate) -> Unit = {},
    onCopyFullTrace: () -> Unit = {},
    onOpenBlueskySettings: () -> Unit = {},
    onOpenRedditLogin: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val isRestricted = accessAssessment?.isRestricted == true
    val supportsGiftLinks = accessAssessment?.supportsGiftLinks == true && accessAssessment.alreadyHasGiftToken != true
    val isActiveSearch = archiveLookupState !is ArchiveLookupState.Idle ||
        giftLookupState !is GiftLookupState.Idle ||
        syndicatedLookupState !is SyndicatedLookupState.Idle
    val showExpandedInline = isRestricted || isActiveSearch

    var inspectedCandidate by remember { mutableStateOf<ArchiveCandidate?>(null) }

    val amberBorder = Color(0xFFF59E0B)
    val amberText = Color(0xFFFDE68A)

    inspectedCandidate?.let { selected ->
        ArchiveCheckDetailsDialog(
            candidate = selected,
            onDismiss = { inspectedCandidate = null },
            onCopyCheckDetails = onCopyCheckDetails,
            onCopyFullTrace = onCopyFullTrace,
            onOpenArchive = onOpenArchive
        )
    }

    if (!showExpandedInline) {
        // Subtle single-row manual fallback inside the bottom of the unified result card
        Row(
            modifier = modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .clickable { onSearchArchives() }
                .heightIn(min = 48.dp)
                .padding(horizontal = 6.dp, vertical = 10.dp)
                .testTag("manual_archive_lookup_row"),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                if (accessAssessment?.isChecking == true) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.Archive,
                        contentDescription = "Check web archives",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (accessAssessment?.isChecking == true) {
                        "Checking paywall/region status · Tap to search reprints & archives"
                    } else {
                        "[+] CHECK FREE REPRINTS & WEB ARCHIVES"
                    },
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        return
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("archive_recovery_card"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Compact evidence chips + subtle live-probe spinner
        val signals = accessAssessment?.signals.orEmpty()
        if (signals.isNotEmpty() || accessAssessment?.isChecking == true) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    for (signal in signals) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                        ) {
                            Text(
                                text = signal,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    if (supportsGiftLinks) {
                        Surface(
                            modifier = Modifier.testTag("gift_links_supported_chip"),
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f))
                        ) {
                            Text(
                                text = "GIFT LINKS SUPPORTED",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp
                                ),
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                if (accessAssessment?.isChecking == true) {
                    Spacer(modifier = Modifier.width(8.dp))
                    CircularProgressIndicator(
                        modifier = Modifier
                            .padding(top = 2.dp)
                            .size(14.dp),
                        strokeWidth = 2.dp,
                        color = amberBorder
                    )
                }
            }
        }

        // Compact detected title preview if available
        val bestDetectedTitle = resolveDisplayTitle(accessAssessment, archiveLookupState, syndicatedLookupState)
        if (!bestDetectedTitle.isNullOrBlank()) {
            val willIncludeInBundle = !ArchiveShareFormatter.isTitleRepresentedInUrl(bestDetectedTitle, cleanedUrl)
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
            ) {
                Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                    Text(
                        text = if (willIncludeInBundle) {
                            "TITLE (AUTO-INCLUDED ON COPY — NOT IN URL)"
                        } else {
                            "TITLE (ALREADY IN URL SLUG)"
                        },
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 9.sp
                        ),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = bestDetectedTitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Shared Gift Links subsection surfaced above syndicated reprints & archives
        if (giftLookupState !is GiftLookupState.Idle) {
            InlineGiftLinkRecoverySection(
                giftLookupState = giftLookupState,
                copiedTextState = copiedTextState,
                onRecheckGiftLinks = onSearchGiftLinksOnly,
                onCopyGiftLink = onCopyGiftLink,
                onCopyGiftBundle = onCopyGiftBundle,
                onShareGiftBundle = onShareGiftBundle,
                onOpenUrl = onOpenArchive,
                onOpenBlueskySettings = onOpenBlueskySettings,
                onOpenRedditLogin = onOpenRedditLogin
            )
            if (syndicatedLookupState !is SyndicatedLookupState.Idle || archiveLookupState !is ArchiveLookupState.Idle) {
                HorizontalDivider(
                    thickness = 1.dp,
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
                )
            }
        }

        // Verified Syndicated Free Reprints subsection (parallel with Gift Links & Web Archives)
        if (syndicatedLookupState !is SyndicatedLookupState.Idle) {
            InlineSyndicatedRecoverySection(
                syndicatedLookupState = syndicatedLookupState,
                copiedTextState = copiedTextState,
                onRecheckSyndicated = onSearchSyndicatedOnly,
                onCopyReprintLink = onCopyReprintLink,
                onCopyReprintBundle = onCopyReprintBundle,
                onShareReprintBundle = onShareReprintBundle,
                onOpenUrl = onOpenArchive
            )
            if (archiveLookupState !is ArchiveLookupState.Idle) {
                HorizontalDivider(
                    thickness = 1.dp,
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
                )
            }
        }

        // State-dependent content: Idle CTA vs Trust-Ordered Archive Cards
        when (archiveLookupState) {
            is ArchiveLookupState.Idle -> {
                Text(
                    text = when {
                        accessAssessment?.wasOfflineOnly == true && supportsGiftLinks ->
                            "Offline-Only Mode skipped auto-probing. Tap to search free syndicated reprints, shared gift links & 4 trust-ranked archives."
                        accessAssessment?.wasOfflineOnly == true ->
                            "Offline-Only Mode skipped auto-probing. Tap to search free syndicated reprints & 4 trust-ranked archives."
                        supportsGiftLinks ->
                            "No source contacted yet. Tap to find verified free reprints, shared gift links & full-article archive copies in parallel."
                        else ->
                            "No source contacted yet. Tap to find verified free syndicated reprints & full-article copies across 4 trust-ranked archives."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 16.sp
                )

                Button(
                    onClick = onSearchArchives,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("search_archives_button"),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.secondary,
                        contentColor = MaterialTheme.colorScheme.onSecondary
                    )
                ) {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (supportsGiftLinks) {
                            "[ FIND REPRINTS, GIFTS & ARCHIVES ]"
                        } else {
                            "[ FIND FREE REPRINTS & ARCHIVES ]"
                        },
                        style = MaterialTheme.typography.labelLarge.copy(fontFamily = FontFamily.Monospace),
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            is ArchiveLookupState.Searching,
            is ArchiveLookupState.Completed -> {
                val candidates = when (archiveLookupState) {
                    is ArchiveLookupState.Searching -> archiveLookupState.candidates
                    is ArchiveLookupState.Completed -> archiveLookupState.candidates
                    else -> emptyList()
                }.sortedBy { it.provider.trustRank }

                val actionable = candidates.filter { it.isActionable }
                val paywalledSnapshots = candidates.filter { it.isPaywalledSnapshot }
                val unavailable = candidates.filter { !it.isActionable && !it.isPaywalledSnapshot }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (archiveLookupState is ArchiveLookupState.Searching) {
                            "ARCHIVES BY TRUST · VALIDATING..."
                        } else {
                            "ARCHIVES BY TRUST · TAP STATUS FOR DETAILS"
                        },
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 9.5.sp
                        ),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )

                    if (archiveLookupState is ArchiveLookupState.Completed) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { onSearchArchives() }
                                .padding(horizontal = 6.dp, vertical = 4.dp)
                                .testTag("recheck_archives_button"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Re-check archives",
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

                if (actionable.isEmpty() && archiveLookupState is ArchiveLookupState.Completed) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                    ) {
                        Text(
                            text = if (paywalledSnapshots.isNotEmpty()) {
                                "No readable full-article copy was confirmed. Tap any site's status link below to inspect check details."
                            } else {
                                "No archived snapshots were confirmed across the 4 providers. Tap any site's status link below to inspect check details."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                for (candidate in actionable) {
                    val expectedBundle = ArchiveShareFormatter.formatClipboardBundle(
                        originalUrl = cleanedUrl,
                        archiveUrl = candidate.archiveUrl,
                        providerName = candidate.provider.displayName,
                        restrictionType = accessAssessment?.restrictionType ?: AccessRestrictionType.PAYWALL,
                        title = ArchiveShareFormatter.selectBestTitle(
                            candidate.extractedTitle,
                            accessAssessment?.detectedTitle
                        )
                    )
                    ArchiveCandidateCard(
                        candidate = candidate,
                        isBundleCopied = copiedTextState == expectedBundle,
                        onInspectStatus = { inspectedCandidate = candidate },
                        onCopyBundle = { onCopyArchiveBundle(candidate) },
                        onShareBundle = { onShareArchiveBundle(candidate) },
                        onOpen = { onOpenArchive(candidate.archiveUrl) }
                    )
                }

                // Demoted Muted Footer: Confirmed Paywalled Snapshots with clickable per-provider status link
                if (paywalledSnapshots.isNotEmpty()) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("paywalled_snapshots_footer"),
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        border = BorderStroke(1.dp, amberBorder.copy(alpha = 0.35f))
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "[ ✕ PAYWALLED SNAPSHOT ]",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp
                                ),
                                fontWeight = FontWeight.Bold,
                                color = amberText.copy(alpha = 0.9f)
                            )
                            for (snap in paywalledSnapshots) {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        val datePart = snap.capturedAtDisplay?.let { " · $it" }.orEmpty()
                                        Text(
                                            text = "#${snap.provider.trustRank} ${snap.provider.displayName}$datePart",
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 10.5.sp
                                            ),
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (snap.archiveUrl.isNotBlank()) {
                                            Surface(
                                                onClick = { onOpenArchive(snap.archiveUrl) },
                                                modifier = Modifier
                                                    .heightIn(min = 34.dp)
                                                    .testTag("inspect_paywalled_snapshot_${snap.provider.name.lowercase()}"),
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

                                    // Specific clickable status link for this paywalled provider
                                    ArchiveStatusDetailsLink(
                                        label = snap.displayShortStatus,
                                        accentColor = amberText,
                                        borderColor = amberBorder.copy(alpha = 0.65f),
                                        backgroundColor = Color(0xFF2B1C06),
                                        onClick = { inspectedCandidate = snap },
                                        testTag = "archive_status_link_${snap.provider.name.lowercase()}"
                                    )
                                }
                            }
                        }
                    }
                }

                // Individual Per-Provider Status Rows for NOT_ARCHIVED / ERROR providers
                if (unavailable.isNotEmpty()) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("unavailable_archives_footer"),
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "[ ✕ NOT ARCHIVED / UNAVAILABLE ]",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp
                                ),
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            for (item in unavailable) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = "#${item.provider.trustRank} ${item.provider.displayName}",
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 10.5.sp
                                            ),
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        ArchiveStatusDetailsLink(
                                            label = item.displayShortStatus,
                                            accentColor = MaterialTheme.colorScheme.primary,
                                            borderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                                            backgroundColor = MaterialTheme.colorScheme.surface,
                                            onClick = { inspectedCandidate = item },
                                            testTag = "archive_status_link_${item.provider.name.lowercase()}"
                                        )
                                    }

                                    if (item.isDirectLookupFallback && item.archiveUrl.isNotBlank()) {
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Surface(
                                            onClick = { onOpenArchive(item.archiveUrl) },
                                            modifier = Modifier.heightIn(min = 36.dp),
                                            shape = RoundedCornerShape(6.dp),
                                            color = MaterialTheme.colorScheme.surface,
                                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                                        ) {
                                            Text(
                                                text = "Search ↗",
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontFamily = FontFamily.Monospace,
                                                    fontSize = 10.sp
                                                ),
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ArchiveStatusDetailsLink(
    label: String,
    accentColor: Color,
    borderColor: Color,
    backgroundColor: Color,
    onClick: () -> Unit,
    testTag: String
) {
    Surface(
        onClick = onClick,
        modifier = Modifier
            .heightIn(min = 34.dp)
            .testTag(testTag),
        shape = RoundedCornerShape(6.dp),
        color = backgroundColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    textDecoration = TextDecoration.Underline
                ),
                fontWeight = FontWeight.Bold,
                color = accentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.width(5.dp))
            Icon(
                imageVector = Icons.Default.Info,
                contentDescription = "Show check details",
                tint = accentColor,
                modifier = Modifier.size(13.dp)
            )
        }
    }
}

@Composable
private fun ArchiveCandidateCard(
    candidate: ArchiveCandidate,
    isBundleCopied: Boolean,
    onInspectStatus: () -> Unit,
    onCopyBundle: () -> Unit,
    onShareBundle: () -> Unit,
    onOpen: () -> Unit
) {
    val emeraldBorder = Color(0xFF10B981)
    val emeraldBg = Color(0xFF062E22)
    val emeraldText = Color(0xFF6EE7B7)

    val amberBorder = Color(0xFFF59E0B)
    val amberBg = Color(0xFF2B1C06)
    val amberText = Color(0xFFFDE68A)

    val (badgeLabel, badgeBg, badgeBorder, badgeText) = when (candidate.validationStatus) {
        ArchiveValidationStatus.VERIFIED_FULL_ARTICLE ->
            Quad("[ ✓ ${candidate.displayShortStatus} ]", emeraldBg, emeraldBorder, emeraldText)
        ArchiveValidationStatus.SNAPSHOT_PARTIAL_OR_PAYWALLED ->
            Quad("[ ✕ ${candidate.displayShortStatus} ]", amberBg, amberBorder, amberText)
        ArchiveValidationStatus.SNAPSHOT_UNVERIFIED ->
            Quad(
                "[ ◐ ${candidate.displayShortStatus} ]",
                MaterialTheme.colorScheme.primaryContainer,
                MaterialTheme.colorScheme.primary,
                MaterialTheme.colorScheme.primary
            )
        ArchiveValidationStatus.UNVALIDATED_CAPTCHA_OR_LOOKUP ->
            Quad("[ ◇ ${candidate.displayShortStatus} ]", amberBg, amberBorder, amberText)
        ArchiveValidationStatus.CHECKING ->
            Quad(
                "[ CHECKING... ]",
                MaterialTheme.colorScheme.surfaceVariant,
                MaterialTheme.colorScheme.outline,
                MaterialTheme.colorScheme.onSurfaceVariant
            )
        else ->
            Quad(
                "[ ✕ ${candidate.displayShortStatus} ]",
                MaterialTheme.colorScheme.surfaceVariant,
                MaterialTheme.colorScheme.outline,
                MaterialTheme.colorScheme.onSurfaceVariant
            )
    }

    val cardBorder = if (candidate.validationStatus == ArchiveValidationStatus.VERIFIED_FULL_ARTICLE) {
        emeraldBorder.copy(alpha = 0.65f)
    } else {
        MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("archive_candidate_${candidate.provider.name.lowercase()}"),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, cardBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(11.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            // Provider Trust Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                text = "#${candidate.provider.trustRank} TRUST",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 9.sp
                                ),
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = candidate.provider.displayName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Text(
                        text = candidate.provider.trustTierLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (candidate.validationStatus == ArchiveValidationStatus.CHECKING) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            // Clickable Validation Status Badge -> Opens ArchiveCheckDetailsDialog
            if (candidate.validationStatus == ArchiveValidationStatus.CHECKING) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = badgeBg,
                    border = BorderStroke(1.dp, badgeBorder.copy(alpha = 0.75f))
                ) {
                    Text(
                        text = badgeLabel,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp
                        ),
                        fontWeight = FontWeight.Bold,
                        color = badgeText,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                    )
                }
            } else {
                ArchiveStatusDetailsLink(
                    label = badgeLabel,
                    accentColor = badgeText,
                    borderColor = badgeBorder.copy(alpha = 0.8f),
                    backgroundColor = badgeBg,
                    onClick = onInspectStatus,
                    testTag = "archive_status_link_${candidate.provider.name.lowercase()}"
                )
            }

            // Metadata / Verification details
            val metaParts = buildList {
                candidate.capturedAtDisplay?.let { add("Captured $it") }
                candidate.estimatedWordCount?.let { if (it > 0) add("~$it words") }
            }
            val detailLine = buildString {
                if (metaParts.isNotEmpty()) {
                    append(metaParts.joinToString(" · "))
                    if (candidate.statusDetail.isNotBlank()) append(" — ")
                }
                append(candidate.statusDetail)
            }
            if (detailLine.isNotBlank()) {
                Text(
                    text = detailLine,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 16.sp
                )
            }

            // Action Buttons (only once resolved and URL available)
            if (candidate.validationStatus != ArchiveValidationStatus.CHECKING && candidate.archiveUrl.isNotBlank()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Button(
                        onClick = onCopyBundle,
                        modifier = Modifier
                            .weight(1.35f)
                            .height(48.dp)
                            .testTag("copy_archive_bundle_${candidate.provider.name.lowercase()}"),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    ) {
                        Icon(
                            imageVector = if (isBundleCopied) Icons.Default.Check else Icons.Default.ContentCopy,
                            contentDescription = "Copy paywalled and archive bundle",
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = if (isBundleCopied) "Copied!" else "Copy Bundle",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }

                    OutlinedButton(
                        onClick = onShareBundle,
                        modifier = Modifier
                            .weight(0.95f)
                            .height(48.dp)
                            .testTag("share_archive_bundle_${candidate.provider.name.lowercase()}"),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                    ) {
                        Icon(
                            imageVector = Icons.Default.Share,
                            contentDescription = "Share paywalled and archive bundle",
                            modifier = Modifier.size(15.dp),
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Share",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1
                        )
                    }

                    OutlinedButton(
                        onClick = onOpen,
                        modifier = Modifier
                            .weight(0.9f)
                            .height(48.dp)
                            .testTag("open_archive_${candidate.provider.name.lowercase()}"),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = "Open archive in browser",
                            modifier = Modifier.size(15.dp),
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.width(4.dp))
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

private fun resolveDisplayTitle(
    accessAssessment: AccessAssessment?,
    archiveLookupState: ArchiveLookupState,
    syndicatedLookupState: SyndicatedLookupState = SyndicatedLookupState.Idle
): String? {
    val archiveTitle = when (archiveLookupState) {
        is ArchiveLookupState.Searching -> archiveLookupState.candidates.firstNotNullOfOrNull { it.extractedTitle }
        is ArchiveLookupState.Completed -> archiveLookupState.candidates.firstNotNullOfOrNull { it.extractedTitle }
        else -> null
    }
    val syndicatedTitle = when (syndicatedLookupState) {
        is SyndicatedLookupState.Searching -> syndicatedLookupState.candidates.firstOrNull()?.extractedTitle
            ?: syndicatedLookupState.fingerprintHeadline
        is SyndicatedLookupState.Completed -> syndicatedLookupState.candidates.firstOrNull()?.extractedTitle
            ?: syndicatedLookupState.fingerprintHeadline
        SyndicatedLookupState.Idle -> null
    }
    return ArchiveShareFormatter.selectBestTitle(
        archiveTitle ?: syndicatedTitle,
        accessAssessment?.detectedTitle
    )
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
