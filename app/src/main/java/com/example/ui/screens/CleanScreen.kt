package com.example.ui.screens

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ElectricBolt
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.cleaner.LinkCleaner
import com.example.cleaner.UrlSecurityValidator
import com.example.model.AccessAssessment
import com.example.model.ArchiveCandidate
import com.example.model.ArchiveLookupState
import com.example.model.CleanResult
import com.example.model.GiftLinkCandidate
import com.example.model.GiftLookupState
import com.example.model.SyndicatedLookupState
import com.example.model.SyndicatedRejectedCandidate
import com.example.model.SyndicatedReprintCandidate
import com.example.ui.SampleType
import com.example.ui.components.CleanResultCard
import com.example.ui.components.cyberCornerBrackets

@Composable
fun CleanScreen(
    inputText: String,
    cleanResult: CleanResult?,
    isExpanding: Boolean,
    isFromShareIntent: Boolean,
    accessAssessment: AccessAssessment? = null,
    archiveLookupState: ArchiveLookupState = ArchiveLookupState.Idle,
    giftLookupState: GiftLookupState = GiftLookupState.Idle,
    syndicatedLookupState: SyndicatedLookupState = SyndicatedLookupState.Idle,
    onInputChanged: (String) -> Unit,
    onCleanClicked: (String) -> Unit,
    onClearClicked: () -> Unit,
    onCopyCleaned: (String) -> Unit,
    onShareCleaned: (String) -> Unit,
    onOpenBrowser: (String) -> Unit,
    onLoadSample: (SampleType) -> Unit,
    copiedTextState: String?,
    onViewFacebookDetails: () -> Unit = {},
    onExpandShortlinkNow: () -> Unit = {},
    onSearchArchives: () -> Unit = {},
    onSearchGiftLinksOnly: () -> Unit = {},
    onSearchSyndicatedOnly: () -> Unit = {},
    onCopyArchiveBundle: (ArchiveCandidate) -> Unit = {},
    onShareArchiveBundle: (ArchiveCandidate) -> Unit = {},
    onCopyGiftLink: (GiftLinkCandidate) -> Unit = {},
    onCopyGiftBundle: (GiftLinkCandidate) -> Unit = {},
    onShareGiftBundle: (GiftLinkCandidate) -> Unit = {},
    onCopyReprintLink: (SyndicatedReprintCandidate) -> Unit = {},
    onCopyReprintBundle: (SyndicatedReprintCandidate) -> Unit = {},
    onShareReprintBundle: (SyndicatedReprintCandidate) -> Unit = {},
    onCopyRejectedLink: (SyndicatedRejectedCandidate) -> Unit = {},
    onCopyCheckDetails: (ArchiveCandidate) -> Unit = {},
    onCopyFullTrace: () -> Unit = {},
    onOpenBlueskySettings: () -> Unit = {},
    onOpenRedditLogin: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var clipboardUrl by remember { mutableStateOf<String?>(null) }
    var isEditingInput by remember { mutableStateOf(cleanResult == null) }

    // Automatically collapse input console once a link is processed so clean + paywall/archive results sit above the fold
    LaunchedEffect(cleanResult?.cleanedUrl, cleanResult == null) {
        isEditingInput = (cleanResult == null)
    }

    // Inspect system clipboard for fast pasting
    LaunchedEffect(Unit) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = clipboard.primaryClip
        if (clip != null && clip.itemCount > 0) {
            val text = clip.getItemAt(0).text?.toString().orEmpty().trim()
            if (LinkCleaner.containsLink(text)) {
                clipboardUrl = text
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Spacer(modifier = Modifier.height(2.dp))

        if (cleanResult != null && !isEditingInput) {
            // Compact 1-Line Input Bar (~52dp) with Edit & Clear once a link is processed
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.2.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("compact_input_bar")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { isEditingInput = true }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "> ",
                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = inputText.trim().ifEmpty { cleanResult.cleanedUrl },
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    IconButton(
                        onClick = { isEditingInput = true },
                        modifier = Modifier.testTag("edit_input_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = "Edit URL",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(19.dp)
                        )
                    }

                    IconButton(
                        onClick = {
                            onClearClicked()
                            isEditingInput = true
                        },
                        modifier = Modifier.testTag("clear_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Clear,
                            contentDescription = "Clear input",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        } else {
            // Full Retro Input Console Card (empty state or while editing)
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .cyberCornerBrackets(
                        color = MaterialTheme.colorScheme.primary,
                        cornerLength = 10.dp,
                        strokeWidth = 2.dp,
                        inset = 4.dp
                    )
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    // Console Header bar
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "> ZNEPLINKCLEANER CONSOLE //",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (cleanResult != null) {
                                Surface(
                                    onClick = { isEditingInput = false },
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                                ) {
                                    Text(
                                        text = "COLLAPSE",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 9.sp
                                        ),
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f)),
                                modifier = Modifier.testTag("vibe_coded_poc_badge")
                            ) {
                                Text(
                                    text = "[ VIBE-CODED PoC ]",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 9.sp
                                    ),
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // Input Box
                    OutlinedTextField(
                        value = inputText,
                        onValueChange = onInputChanged,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("url_input_field"),
                        placeholder = {
                            Text(
                                text = "Paste or share dirty URL...",
                                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f)
                            )
                        },
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                        minLines = 2,
                        maxLines = 5,
                        shape = RoundedCornerShape(12.dp),
                        trailingIcon = {
                            if (inputText.isNotEmpty()) {
                                IconButton(
                                    onClick = onClearClicked,
                                    modifier = Modifier.testTag("clear_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Clear,
                                        contentDescription = "Clear input",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)
                        )
                    )

                    // Quick Paste Chip if available and field is empty
                    if (inputText.isEmpty() && clipboardUrl != null) {
                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedButton(
                            onClick = {
                                clipboardUrl?.let {
                                    onInputChanged(it)
                                    onCleanClicked(it)
                                    isEditingInput = false
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("paste_clipboard_button"),
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.2.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.75f))
                        ) {
                            Icon(
                                imageVector = Icons.Default.ContentPaste,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp),
                                tint = MaterialTheme.colorScheme.secondary
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Paste from Clipboard",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.secondary,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    // Action Button
                    Button(
                        onClick = {
                            onCleanClicked(inputText)
                            isEditingInput = false
                        },
                        enabled = inputText.isNotBlank(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("clean_button"),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Default.ElectricBolt,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "[ PURGE TRACKERS ]",
                            style = MaterialTheme.typography.labelLarge.copy(fontFamily = FontFamily.Monospace),
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        // Shared Intent Incoming Banner
        AnimatedVisibility(visible = isFromShareIntent) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.4f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Share,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Incoming link received via System Share!",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }
        }

        // Expanding Shortlink Status Banner
        AnimatedVisibility(visible = isExpanding) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "Traversing redirect headers & purging trackers...",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
        }

        // Unified Cleaned Link + Paywall / Archive Recovery Card
        if (cleanResult != null) {
            val isCurrentCopied = copiedTextState == cleanResult.cleanedUrl || copiedTextState == cleanResult.cleanedText
            CleanResultCard(
                result = cleanResult,
                isCopied = isCurrentCopied,
                onCopy = onCopyCleaned,
                onShare = onShareCleaned,
                onOpenBrowser = onOpenBrowser,
                onViewFacebookDetails = onViewFacebookDetails,
                onExpandShortlinkNow = onExpandShortlinkNow,
                accessAssessment = accessAssessment,
                archiveLookupState = archiveLookupState,
                giftLookupState = giftLookupState,
                syndicatedLookupState = syndicatedLookupState,
                copiedTextState = copiedTextState,
                showArchiveSection = UrlSecurityValidator.isSafeHttpUrl(cleanResult.cleanedUrl),
                onSearchArchives = onSearchArchives,
                onSearchGiftLinksOnly = onSearchGiftLinksOnly,
                onSearchSyndicatedOnly = onSearchSyndicatedOnly,
                onCopyArchiveBundle = onCopyArchiveBundle,
                onShareArchiveBundle = onShareArchiveBundle,
                onCopyGiftLink = onCopyGiftLink,
                onCopyGiftBundle = onCopyGiftBundle,
                onShareGiftBundle = onShareGiftBundle,
                onCopyReprintLink = onCopyReprintLink,
                onCopyReprintBundle = onCopyReprintBundle,
                onShareReprintBundle = onShareReprintBundle,
                onCopyRejectedLink = onCopyRejectedLink,
                onCopyCheckDetails = onCopyCheckDetails,
                onCopyFullTrace = onCopyFullTrace,
                onOpenBlueskySettings = onOpenBlueskySettings,
                onOpenRedditLogin = onOpenRedditLogin
            )
        }

        // Decluttered Minimalist Quick Samples
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "TEST:",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace, fontSize = 10.sp),
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.width(8.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                RetroChip(label = "[ Paywall ]", onClick = { onLoadSample(SampleType.PAYWALLED_ARTICLE) })
                RetroChip(label = "[ Reddit ]", onClick = { onLoadSample(SampleType.REDDIT) })
                RetroChip(label = "[ TikTok ]", onClick = { onLoadSample(SampleType.TIKTOK_SHARE) })
                RetroChip(label = "[ Facebook ]", onClick = { onLoadSample(SampleType.FACEBOOK_META) })
                RetroChip(label = "[ Instagram ]", onClick = { onLoadSample(SampleType.INSTAGRAM) })
                RetroChip(label = "[ Amazon ]", onClick = { onLoadSample(SampleType.AMAZON) })
                RetroChip(label = "[ YouTube ]", onClick = { onLoadSample(SampleType.YOUTUBE) })
                RetroChip(label = "[ UTM ]", onClick = { onLoadSample(SampleType.MARKETING_UTM) })
                RetroChip(label = "[ X ]", onClick = { onLoadSample(SampleType.TWITTER_X) })
            }
        }

        // Sleek Minimalist Protocol Tip & Vibe-Coded PoC Notice
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
            border = BorderStroke(1.2.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f))
        ) {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                Text(
                    text = "// SYSTEM PROTOCOL: Tap 'Share' in any browser or app and select ZnepLinkCleaner.",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace, fontSize = 10.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = "// VIBE-CODED PROOF OF CONCEPT: Built iteratively via prompts. View full prompt & release history in the Protection tab, at linkcleaner.znep.com, or on GitHub.",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace, fontSize = 9.5.sp),
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    RetroChip(
                        label = "[ GitHub: znep/znep-link-cleaner ]",
                        onClick = { onOpenBrowser(com.example.model.ReleaseHistory.GITHUB_REPO_URL) }
                    )
                    RetroChip(
                        label = "[ Portal: linkcleaner.znep.com ]",
                        onClick = { onOpenBrowser(com.example.model.ReleaseHistory.WEB_PORTAL_URL) }
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun RetroChip(label: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(6.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.65f))
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}
