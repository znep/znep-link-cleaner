package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.example.cleaner.GiftPublisherRegistry
import com.example.cleaner.LinkCleaner
import com.example.cleaner.UrlExpander
import com.example.data.BlueskyCredentialState
import com.example.data.RedditIsolatedProfileManager
import com.example.data.RedditProfileSessionState
import com.example.model.LicenseInfo
import com.example.model.ReleaseHistory
import com.example.model.ReleaseNote
import com.example.ui.components.LicenseNoticeCard

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RulesScreen(
    autoCopy: Boolean,
    autoClose: Boolean,
    keepAmazon: Boolean,
    includeAmazonProductName: Boolean = true,
    strictMode: Boolean,
    enableFacebookWebView: Boolean,
    offlineOnlyMode: Boolean = false,
    enableGlitchrOverlay: Boolean = true,
    blueskyCredentialState: BlueskyCredentialState = BlueskyCredentialState(),
    redditProfileState: RedditProfileSessionState = RedditProfileSessionState(),
    networkTraceCount: Int = 0,
    condensedNetworkTrace: String = "",
    onAutoCopyChanged: (Boolean) -> Unit,
    onAutoCloseChanged: (Boolean) -> Unit,
    onKeepAmazonChanged: (Boolean) -> Unit,
    onIncludeAmazonProductNameChanged: (Boolean) -> Unit = {},
    onStrictModeChanged: (Boolean) -> Unit,
    onEnableFacebookWebViewChanged: (Boolean) -> Unit,
    onOfflineOnlyModeChanged: (Boolean) -> Unit = {},
    onEnableGlitchrOverlayChanged: (Boolean) -> Unit = {},
    onSaveBlueskyCredentials: (String, String) -> Unit = { _, _ -> },
    onClearBlueskyCredentials: () -> Unit = {},
    onOpenRedditLogin: () -> Unit = {},
    onVerifyRedditProfile: () -> Unit = {},
    onSignOutRedditProfile: () -> Unit = {},
    onPracticeShare: () -> Unit = {},
    onCopyNetworkTrace: () -> Unit = {},
    onShareNetworkTrace: () -> Unit = {},
    onSaveNetworkTraceUri: (Uri) -> Unit = {},
    onClearNetworkTrace: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var paramFilterQuery by remember { mutableStateOf("") }
    var expandedShorteners by remember { mutableStateOf(false) }
    var expandedFacebookDetails by remember { mutableStateOf(true) }
    var expandedShareTips by remember { mutableStateOf(true) }
    var expandedReleaseHistory by remember { mutableStateOf(false) }
    var expandedParams by remember { mutableStateOf(false) }
    var expandedNetworkTrace by remember { mutableStateOf(false) }
    var expandedBlueskyCredentials by remember { mutableStateOf(false) }
    var expandedRedditProfile by remember { mutableStateOf(false) }
    var bskyHandleInput by remember(blueskyCredentialState.savedHandle) {
        mutableStateOf(blueskyCredentialState.savedHandle)
    }
    var bskyAppPasswordInput by remember { mutableStateOf("") }

    val createTraceFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri: Uri? ->
        if (uri != null) {
            onSaveNetworkTraceUri(uri)
        }
    }

    val filteredParams = remember(paramFilterQuery) {
        if (paramFilterQuery.isBlank()) {
            LinkCleaner.KNOWN_TRACKING_PARAMS.toList()
        } else {
            LinkCleaner.KNOWN_TRACKING_PARAMS.filter { (key, info) ->
                key.contains(paramFilterQuery, ignoreCase = true) ||
                    info.first.contains(paramFilterQuery, ignoreCase = true) ||
                    info.second.contains(paramFilterQuery, ignoreCase = true)
            }.toList()
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Spacer(modifier = Modifier.height(4.dp))
            // Vibe-Coded Proof of Concept Banner
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.85f),
                border = BorderStroke(
                    1.2.dp,
                    MaterialTheme.colorScheme.secondary.copy(alpha = 0.7f)
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = "[ VIBE-CODED PROOF OF CONCEPT ]",
                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "ZnepLinkCleaner is a 100% vibe-coded proof of concept Android application built iteratively through natural-language prompts. Every prompt that modified the application is permanently recorded in the Full Release Notes History below and at https://linkcleaner.znep.com.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        lineHeight = 17.sp
                    )
                }
            }
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = "Preferences & Security Controls",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }

        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    SettingToggleRow(
                        title = "Auto-copy on share",
                        subtitle = "Immediately copy clean URL to clipboard when shared to ZnepLinkCleaner",
                        checked = autoCopy,
                        onCheckedChange = onAutoCopyChanged
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    SettingToggleRow(
                        title = "Auto-close after reshare",
                        subtitle = "Automatically return to the previous app after resharing via system sheet",
                        checked = autoClose,
                        onCheckedChange = onAutoCloseChanged
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    SettingToggleRow(
                        title = "Keep Amazon affiliate tags",
                        subtitle = "Preserve affiliate creator tags (tag=...) while stripping all tracking telemetry",
                        checked = keepAmazon,
                        onCheckedChange = onKeepAmazonChanged
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    SettingToggleRow(
                        title = "Include product name in Amazon URLs",
                        subtitle = "Keep readable /Product-Name/dp/ASIN paths and fetch canonical names for bare /dp/ links (skipped in Offline-Only Mode)",
                        checked = includeAmazonProductName,
                        onCheckedChange = onIncludeAmazonProductNameChanged
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    SettingToggleRow(
                        title = "Strict cleaning mode",
                        subtitle = "Strip uncommon and custom tracking tokens in addition to known trackers",
                        checked = strictMode,
                        onCheckedChange = onStrictModeChanged
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    SettingToggleRow(
                        title = "Deep Expand Facebook Share Links (Option 1)",
                        subtitle = "Run an on-device headless WebView engine to resolve Facebook /share/p/ & /share/r/ links into permanent post URLs",
                        checked = enableFacebookWebView,
                        onCheckedChange = onEnableFacebookWebViewChanged
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    SettingToggleRow(
                        title = "Offline-Only Mode (No Network Expansion)",
                        subtitle = "Never make automatic outbound HTTP/WebView connections for untrusted shortlinks (prevents canary token triggering & IP leaks; allows manual on-demand expansion)",
                        checked = offlineOnlyMode,
                        onCheckedChange = onOfflineOnlyModeChanged
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    SettingToggleRow(
                        title = "Holo-Prism 3D Glitchr Overlay",
                        subtitle = "Animate live HTTP requests as telemetry-encoded 3D wireframes, dripping margin trails, and grand 3D torus victories during active network operations (zero steady-state idle overhead)",
                        checked = enableGlitchrOverlay,
                        onCheckedChange = onEnableGlitchrOverlayChanged,
                        switchTestTag = "glitchr_overlay_switch"
                    )
                }
            }
        }

        // Optional Bluesky Gift Search Credentials (Encrypted On-Device via Android Keystore)
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("bluesky_credentials_card")
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { expandedBlueskyCredentials = !expandedBlueskyCredentials }
                            .padding(vertical = 4.dp)
                            .testTag("toggle_bluesky_credentials"),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Key,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = "Bluesky Gift Search (Optional)",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = if (blueskyCredentialState.hasSavedAppPassword) {
                                        "Encrypted on-device for @${blueskyCredentialState.savedHandle}"
                                    } else {
                                        "Public API active · Add App Password if Bluesky returns 403"
                                    },
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                    color = if (blueskyCredentialState.hasSavedAppPassword) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                        }
                        Icon(
                            imageVector = if (expandedBlueskyCredentials) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = "Toggle Bluesky credentials",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    AnimatedVisibility(visible = expandedBlueskyCredentials) {
                        Column(
                            modifier = Modifier.padding(top = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "ZnepLinkCleaner searches Bluesky, Hacker News & Reddit for shared gift links across ${GiftPublisherRegistry.PROFILES.size} publishers. Bluesky sometimes blocks unauthenticated search with HTTP 403—enter your Bluesky handle and a dedicated App Password (Settings → Privacy & Security → App Passwords in Bluesky; never your main password). Your App Password is encrypted locally via Android Keystore and never logged.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                lineHeight = 17.sp
                            )

                            OutlinedTextField(
                                value = bskyHandleInput,
                                onValueChange = { bskyHandleInput = it },
                                label = { Text("Bluesky Handle (e.g. alice.bsky.social)") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("bluesky_handle_input"),
                                shape = RoundedCornerShape(12.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                                    unfocusedBorderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                                )
                            )

                            OutlinedTextField(
                                value = bskyAppPasswordInput,
                                onValueChange = { bskyAppPasswordInput = it },
                                label = { Text("Bluesky App Password (xxxx-xxxx-xxxx-xxxx)") },
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("bluesky_app_password_input"),
                                shape = RoundedCornerShape(12.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                                    unfocusedBorderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                                )
                            )

                            blueskyCredentialState.statusMessage?.let { msg ->
                                Text(
                                    text = msg,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                    color = if (blueskyCredentialState.isError) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.primary
                                    }
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = {
                                        onSaveBlueskyCredentials(bskyHandleInput, bskyAppPasswordInput)
                                        bskyAppPasswordInput = ""
                                    },
                                    enabled = !blueskyCredentialState.isVerifying &&
                                        bskyHandleInput.isNotBlank() &&
                                        bskyAppPasswordInput.isNotBlank(),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("save_bluesky_credentials_button"),
                                    shape = RoundedCornerShape(10.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.primary,
                                        contentColor = MaterialTheme.colorScheme.onPrimary
                                    )
                                ) {
                                    if (blueskyCredentialState.isVerifying) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.onPrimary
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = "VERIFYING...",
                                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                                            fontWeight = FontWeight.Bold
                                        )
                                    } else {
                                        Text(
                                            text = "[ TEST & SAVE ]",
                                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }

                                if (blueskyCredentialState.hasSavedAppPassword) {
                                    OutlinedButton(
                                        onClick = {
                                            bskyAppPasswordInput = ""
                                            onClearBlueskyCredentials()
                                        },
                                        modifier = Modifier
                                            .height(48.dp)
                                            .testTag("clear_bluesky_credentials_button"),
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                                    ) {
                                        Text(
                                            text = "Clear",
                                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Optional Isolated Reddit WebView Multi-Profile Card (Gift Link Discovery)
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { expandedRedditProfile = !expandedRedditProfile }
                            .padding(vertical = 4.dp)
                            .testTag("toggle_reddit_profile"),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = "Reddit Isolated Profile (Optional)",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = when {
                                        !redditProfileState.isMultiProfileSupported ->
                                            "WebView Multi-Profile unavailable · Use Reddit Web"
                                        redditProfileState.isSignedIn ->
                                            "Isolated profile active for u/${redditProfileState.signedInUsername}"
                                        else ->
                                            "Signed out · Sign in to unlock live Reddit gift scans"
                                    },
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                    color = if (redditProfileState.isSignedIn) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                        }
                        Icon(
                            imageVector = if (expandedRedditProfile) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = "Toggle Reddit isolated profile settings",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    AnimatedVisibility(visible = expandedRedditProfile) {
                        Column(
                            modifier = Modifier.padding(top = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "Reddit blocks unauthenticated JSON searches with HTTP 403. Sign into Reddit inside a dedicated AndroidX WebView Multi-Profile ('${RedditIsolatedProfileManager.PROFILE_NAME}') completely isolated from the cookie-free default WebView used by Facebook expansion. Your Reddit cookies never leave this isolated profile and are never logged.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                lineHeight = 17.sp
                            )

                            redditProfileState.statusMessage?.let { msg ->
                                Text(
                                    text = msg,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                    color = if (redditProfileState.isError) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.primary
                                    }
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = onOpenRedditLogin,
                                    enabled = redditProfileState.isMultiProfileSupported && !redditProfileState.isVerifying,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("open_reddit_login_button"),
                                    shape = RoundedCornerShape(10.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.primary,
                                        contentColor = MaterialTheme.colorScheme.onPrimary
                                    )
                                ) {
                                    Text(
                                        text = if (redditProfileState.isSignedIn) "[ RE-SIGN IN ]" else "[ SIGN IN TO REDDIT ]",
                                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                                        fontWeight = FontWeight.Bold
                                    )
                                }

                                if (redditProfileState.isSignedIn) {
                                    OutlinedButton(
                                        onClick = onVerifyRedditProfile,
                                        enabled = !redditProfileState.isVerifying,
                                        modifier = Modifier
                                            .height(48.dp)
                                            .testTag("verify_reddit_profile_button"),
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                                    ) {
                                        if (redditProfileState.isVerifying) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(16.dp),
                                                strokeWidth = 2.dp,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        } else {
                                            Text(
                                                text = "Verify",
                                                style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                        }
                                    }
                                }
                            }

                            if (redditProfileState.isSignedIn) {
                                OutlinedButton(
                                    onClick = onSignOutRedditProfile,
                                    enabled = !redditProfileState.isVerifying,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("wipe_reddit_profile_button"),
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.6f))
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.DeleteOutline,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "[ SIGN OUT & WIPE ISOLATED PROFILE ]",
                                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Shield,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Untrusted Link Security Hardening",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "• SSRF & Private IP Firewall: SafePublicDns & redirect hop validation block redirects to 127.0.0.0/8, 10.0.0.0/8, 172.16.0.0/12, 192.168.0.0/16, 169.254.169.254, and IPv6 loopback/link-local.\n" +
                            "• Strict URI Scheme Guard: Rejects javascript:, intent:, file:, content:, and data: schemes across redirect hops, offline shims, and browser launches.\n" +
                            "• Sandboxed Facebook WebView: Enforces HTTPS-only official Meta domains, disables file/content access and cookies, blocks external subresources, and wipes WebStorage on teardown.\n" +
                            "• Anti-Phishing & Homograph Advisories: Automatically strips embedded user:pass@host credentials and flags Punycode (xn--) homographs, .apk/.exe downloads, raw IPs, and cleartext HTTP.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        lineHeight = 18.sp
                    )
                }
            }
        }

        // Expanded Shorteners Section
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { expandedShorteners = !expandedShorteners }
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Link,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Supported Shorteners (${UrlExpander.SUPPORTED_SHORTENER_DOMAINS.size})",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Icon(
                            imageVector = if (expandedShorteners) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = "Toggle Shorteners",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "ZnepLinkCleaner traverses HTTP 301/302 redirects to obtain canonical links before stripping tracking parameters.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    AnimatedVisibility(visible = expandedShorteners) {
                        Column(modifier = Modifier.padding(top = 12.dp)) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                for (domain in UrlExpander.SUPPORTED_SHORTENER_DOMAINS) {
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant,
                                        border = BorderStroke(
                                            1.dp,
                                            MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
                                        )
                                    ) {
                                        Text(
                                            text = domain,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Meta / Facebook Share Architecture & Deep Dive
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { expandedFacebookDetails = !expandedFacebookDetails }
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Shield,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Facebook Share Links Architecture",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Icon(
                            imageVector = if (expandedFacebookDetails) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = "Toggle Facebook Architecture Details",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Technical breakdown of Meta's /share/p/ shim, client-side JS redirects, and on-device headless WebView expansion.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    AnimatedVisibility(visible = expandedFacebookDetails) {
                        Column(
                            modifier = Modifier.padding(top = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            FacebookTechPoint(
                                title = "1. Opaque Hash Tokens (/share/p/ & /share/r/)",
                                description = "Meta uses short database tokens rather than permanent post IDs in share sheets. The true post ID is withheld on the server to prevent link harvesting and force traffic through Facebook's tracking funnel."
                            )
                            FacebookTechPoint(
                                title = "2. Client-Side JS Shim (XMiBUrlWrapperController)",
                                description = "Standard HTTP redirects (301/302 Location headers) do not occur on /share/p/ URLs. Facebook returns a 200 OK HTML payload that executes a JavaScript controller to trigger window.location redirects after logging device telemetry."
                            )
                            FacebookTechPoint(
                                title = "3. Option 1: Headless Android WebView Resolver",
                                description = "ZnepLinkCleaner solves this by orchestrating a sandboxed, off-screen Android WebView with JavaScript enabled. It executes Meta's redirect script in ~1-2s, intercepts the resulting canonical permalink before rendering completes, and immediately purges all tracking parameters (e.g. mibextid, rdid)."
                            )
                            FacebookTechPoint(
                                title = "4. Expansion Warnings (Red & Orange Alerts)",
                                description = "• Red Warning: Triggered if Meta serves a login wall (post is private or age-restricted) or times out. Query trackers are still purged.\n• Orange Advisory: Triggered when opaque third-party shorteners (bit.ly, t.co, vt.tiktok.com) cannot be expanded over the network, warning that the slug itself may encapsulate tracking telemetry."
                            )
                        }
                    }
                }
            }
        }

        // Android Share Sheet Prominence Guide & Tips
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { expandedShareTips = !expandedShareTips }
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Share,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Share Sheet & Text Selection Menus",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Icon(
                            imageVector = if (expandedShareTips) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = "Toggle Share Sheet Prominence Tips",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "How ZnepLinkCleaner ('Zlc') surfaces in floating text selection bars, Smart Link menus, and the Android Share Sheet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    AnimatedVisibility(visible = expandedShareTips) {
                        Column(
                            modifier = Modifier.padding(top = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            FacebookTechPoint(
                                title = "1. In-Place Text Selection ('Zlc' Floating Toolbar) ✂️",
                                description = "In apps with standard editable text fields (Google Messages, Gmail, Signal, WhatsApp, Keep, Markor, Obsidian), highlight the full URL and tap 'Zlc' in the popup toolbar to strip trackers in-place without switching apps. Tip: Double-tapping a URL inside an input box often only highlights 'https' because Android stops word selection at '://'. Drag the selection handles across the full URL (or tap Select All) first — if only 'https' is selected, Zlc warns you via a Toast and leaves your text untouched."
                            )
                            FacebookTechPoint(
                                title = "2. Smart Link Selection & HTTP/HTTPS Link Handler ('Zlc Clean') 🔗",
                                description = "ZnepLinkCleaner registers an HTTP/HTTPS BROWSABLE link handler ('Zlc Clean') and supports all text/* MIME types with priority=100, enabling Android's TextClassifier Smart Selection and link menus to route URLs directly to ZnepLinkCleaner."
                            )
                            FacebookTechPoint(
                                title = "3. Pin ZnepLinkCleaner in the Share Sheet 📌",
                                description = "Open any app (like Chrome, YouTube, or Instagram) > Tap Share > Locate ZnepLinkCleaner in the app row > Long-press its icon > Tap 'Pin'. Android locks ZnepLinkCleaner permanently to the #1 spot in your system share dialog across all apps."
                            )
                            FacebookTechPoint(
                                title = "4. Active Direct Share Target & Resolver Priority ⚡",
                                description = "ZnepLinkCleaner defines an active <share-target> in shortcuts.xml and declares android:priority=\"100\" across SEND, PROCESS_TEXT, and VIEW intent filters to maximize prominence."
                            )

                            Spacer(modifier = Modifier.height(4.dp))
                            Button(
                                onClick = onPracticeShare,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("practice_share_sheet_button"),
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Share,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Practice Pinning ZnepLinkCleaner (Open Share Sheet)",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }

        // Technical Tracking Parameter Database
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { expandedParams = !expandedParams }
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Shield,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Technical Tracker Database (${LinkCleaner.KNOWN_TRACKING_PARAMS.size})",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Icon(
                            imageVector = if (expandedParams) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = "Toggle Technical Parameter Database",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Detailed documentation of every telemetry token identified and purged by ZnepLinkCleaner.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    AnimatedVisibility(visible = expandedParams) {
                        Column(modifier = Modifier.padding(top = 12.dp)) {
                            OutlinedTextField(
                                value = paramFilterQuery,
                                onValueChange = { paramFilterQuery = it },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("filter_params_input"),
                                placeholder = { Text("Filter tracker parameters...", style = MaterialTheme.typography.bodySmall) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.Search,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                                    unfocusedBorderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                                )
                            )

                            Spacer(modifier = Modifier.height(10.dp))

                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                for ((key, info) in filteredParams) {
                                    TechnicalParamItem(
                                        paramKey = key,
                                        category = info.first,
                                        description = info.second
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            // Privacy Guarantee
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(18.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        imageVector = Icons.Default.Shield,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            text = "100% On-Device Processing",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Network connectivity is used strictly to resolve HTTP redirect headers for supported shortlinks. No analytics, telemetry, or user data ever leaves your device.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            lineHeight = 18.sp
                        )
                    }
                }
            }
        }

        // Full Release Notes & Changelog History
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { expandedReleaseHistory = !expandedReleaseHistory }
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.History,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Full Release Notes History (${ReleaseHistory.RELEASES.size})",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Icon(
                            imageVector = if (expandedReleaseHistory) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = "Toggle Full Release Notes",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Complete record of all application modifications, user prompts, and feature evolutions from v1.0.0 through v${ReleaseHistory.RELEASES.first().version} (synced with github.com/znep/znep-link-cleaner).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    AnimatedVisibility(visible = expandedReleaseHistory) {
                        Column(
                            modifier = Modifier.padding(top = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            for (release in ReleaseHistory.RELEASES) {
                                ReleaseNoteItem(note = release)
                            }
                        }
                    }
                }
            }
        }

        // Open-Source License (MIT-0), AI-Authorship & Brand Reservation Notice
        item {
            LicenseNoticeCard()
        }

        // Tucked-away Diagnostics & Condensed Network Trace Export (collapsed by default)
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("diagnostics_trace_section")
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { expandedNetworkTrace = !expandedNetworkTrace }
                            .padding(vertical = 4.dp)
                            .testTag("diagnostics_trace_toggle"),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Default.BugReport,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = "Diagnostics & Network Trace ($networkTraceCount)",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Ephemeral in-memory HTTP request/response trace for debugging archive & redirect checks.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Icon(
                            imageVector = if (expandedNetworkTrace) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = "Toggle Diagnostics & Network Trace",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    AnimatedVisibility(visible = expandedNetworkTrace) {
                        Column(
                            modifier = Modifier.padding(top = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "Stores the last 200 condensed outbound requests & responses in RAM only (cleared on app restart, never persisted to disk unless exported).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                lineHeight = 16.sp
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Button(
                                    onClick = onCopyNetworkTrace,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("copy_network_trace_button"),
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 8.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.ContentCopy,
                                        contentDescription = null,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = "Copy",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                        fontWeight = FontWeight.Bold
                                    )
                                }

                                OutlinedButton(
                                    onClick = onShareNetworkTrace,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("share_network_trace_button"),
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Share,
                                        contentDescription = null,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = "Share",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                        fontWeight = FontWeight.Bold
                                    )
                                }

                                OutlinedButton(
                                    onClick = {
                                        createTraceFileLauncher.launch(
                                            "zneplinkcleaner-trace-v${com.example.BuildConfig.VERSION_NAME}.txt"
                                        )
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("save_network_trace_button"),
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.SaveAlt,
                                        contentDescription = null,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = "Save",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                        fontWeight = FontWeight.Bold
                                    )
                                }

                                OutlinedButton(
                                    onClick = onClearNetworkTrace,
                                    enabled = networkTraceCount > 0,
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("clear_network_trace_button"),
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.DeleteOutline,
                                        contentDescription = "Clear network trace",
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }

                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                                border = BorderStroke(
                                    1.dp,
                                    MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 260.dp)
                                    .testTag("network_trace_preview")
                            ) {
                                Text(
                                    text = condensedNetworkTrace.ifBlank {
                                        "# ZnepLinkCleaner Network Trace\n(No network requests recorded yet)"
                                    },
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 10.sp,
                                        lineHeight = 14.sp
                                    ),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier
                                        .verticalScroll(rememberScrollState())
                                        .horizontalScroll(rememberScrollState())
                                        .padding(10.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Version & Build Time Information Card
        item {
            val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
            val aboutContext = androidx.compose.ui.platform.LocalContext.current
            val buildTimeText = remember(aboutContext) {
                runCatching {
                    aboutContext.assets.open("build_time.txt").bufferedReader().use { it.readText().trim() }
                }.getOrNull()?.takeIf { it.isNotBlank() } ?: com.example.BuildConfig.BUILD_TIME
            }
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Text(
                            text = "ZnepLinkCleaner v${com.example.BuildConfig.VERSION_NAME} (Build ${com.example.BuildConfig.VERSION_CODE})",
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Package: ${com.example.BuildConfig.APPLICATION_ID}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "Build Time: $buildTimeText",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "Release Date: ${ReleaseHistory.RELEASES.first().releaseDate} • Vibe-Coded Proof of Concept",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "License: ${LicenseInfo.SHORT_NAME} • Brand Reserved",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Surface(
                        onClick = { uriHandler.openUri(ReleaseHistory.WEB_PORTAL_URL) },
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(
                            1.2.dp,
                            MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
                        ),
                        modifier = Modifier.fillMaxWidth().testTag("official_web_portal_button")
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                            Text(
                                text = "OFFICIAL WEB PORTAL //",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = ReleaseHistory.WEB_PORTAL_URL,
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Surface(
                        onClick = { uriHandler.openUri(ReleaseHistory.GITHUB_REPO_URL) },
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(
                            1.2.dp,
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)
                        ),
                        modifier = Modifier.fillMaxWidth().testTag("public_github_repo_button")
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                            Text(
                                text = "PUBLIC GITHUB REPOSITORY (LIVE COMMITS & PROMPTS) //",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = ReleaseHistory.GITHUB_REPO_URL,
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }

        item {
            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun TechnicalParamItem(
    paramKey: String,
    category: String,
    description: String
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
        border = BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
        )
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = paramKey,
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f)
                ) {
                    Text(
                        text = category,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 15.sp
            )
        }
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    switchTestTag: String? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 16.sp
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = if (switchTestTag != null) Modifier.testTag(switchTestTag) else Modifier,
            colors = SwitchDefaults.colors(
                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                checkedTrackColor = MaterialTheme.colorScheme.primary
            )
        )
    }
}

@Composable
private fun FacebookTechPoint(title: String, description: String) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 17.sp
            )
        }
    }
}

@Composable
private fun ReleaseNoteItem(note: ReleaseNote) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
        border = BorderStroke(1.2.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Text(
                        text = "v${note.version} (Build ${note.buildNumber})",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
                Text(
                    text = note.releaseDate,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = note.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(8.dp))
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(
                    1.2.dp,
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Text(
                        text = "> USER PROMPT //",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace, fontSize = 10.sp),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = "\"${note.userPrompt}\"",
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontSize = 11.sp),
                        color = MaterialTheme.colorScheme.onSurface,
                        lineHeight = 16.sp
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                for (highlight in note.highlights) {
                    Text(
                        text = "• $highlight",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        lineHeight = 17.sp
                    )
                }
            }
        }
    }
}


