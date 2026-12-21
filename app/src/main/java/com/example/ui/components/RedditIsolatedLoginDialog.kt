package com.example.ui.components

import android.annotation.SuppressLint
import android.os.Build
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import com.example.data.RedditIsolatedProfileManager
import com.example.data.RedditProfileSessionState
import java.io.ByteArrayInputStream

/**
 * Adaptive interactive Reddit login dialog bound exclusively to the isolated
 * `WebViewFeature.MULTI_PROFILE` profile ([RedditIsolatedProfileManager.PROFILE_NAME]).
 *
 * Layout & Adaptive Guarantees:
 * - Uses `decorFitsSystemWindows = false` + `safeDrawingPadding()` so the dialog strictly clears
 *   the status bar, display cutouts, on-screen keyboard, and Pixel Tablet bottom taskbar.
 * - Places the `[ I'M SIGNED IN ]` verify button in a top action bar above the WebView so it is
 *   never obscured by tablet navigation bars or the IME keyboard.
 *
 * Security invariants:
 * - Never touches the default WebView profile (`FacebookWebViewExpander` remains 100% cookie-free).
 * - Top-level navigation is locked strictly to HTTPS official Reddit domains.
 * - Strips Android WebView `; wv` / `Version/X.X` User-Agent markers so login & lookup WebViews
 *   present a consistent standard Chrome User-Agent.
 * - File & content URI access are disabled; credentials are entered directly on Reddit's login page
 *   and never read by ZnepLinkCleaner.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun RedditIsolatedLoginDialog(
    sessionState: RedditProfileSessionState,
    onDismiss: () -> Unit,
    onVerifyLogin: () -> Unit
) {
    var loadProgress by remember { mutableIntStateOf(0) }
    var currentUrl by remember { mutableStateOf(RedditIsolatedProfileManager.REDDIT_LOGIN_URL) }
    var blockedNavNotice by remember { mutableStateOf<String?>(null) }
    var autoVerifyTriggered by remember { mutableStateOf(false) }
    var activeWebView by remember { mutableStateOf<WebView?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            activeWebView?.let { wv ->
                try {
                    ProfileStore.getInstance()
                        .getProfile(RedditIsolatedProfileManager.PROFILE_NAME)
                        ?.cookieManager
                        ?.flush()
                } catch (_: Throwable) {
                }
                try {
                    wv.stopLoading()
                    wv.webViewClient = WebViewClient()
                    wv.webChromeClient = null
                    wv.destroy()
                } catch (_: Throwable) {
                }
            }
            activeWebView = null
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 840.dp)
                    .testTag("reddit_isolated_login_dialog"),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f))
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    // Header bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = "Isolated WebView profile",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "REDDIT ISOLATED PROFILE",
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontFamily = FontFamily.Monospace
                                    ),
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "Profile: ${RedditIsolatedProfileManager.PROFILE_NAME} · Isolated from default WebView",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 9.5.sp
                                    ),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.testTag("close_reddit_login_dialog")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Close Reddit login",
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }

                    // Top Action Bar (always visible above WebView, never clipped by taskbar or IME)
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Sign in with Reddit username/password or email link (Google OAuth is blocked in WebViews), then tap the verify button.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    lineHeight = 15.sp
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = currentUrl.removePrefix("https://").take(46),
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 9.5.sp
                                    ),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Button(
                                onClick = {
                                    try {
                                        ProfileStore.getInstance()
                                            .getProfile(RedditIsolatedProfileManager.PROFILE_NAME)
                                            ?.cookieManager
                                            ?.flush()
                                    } catch (_: Throwable) {
                                    }
                                    onVerifyLogin()
                                },
                                enabled = sessionState.isMultiProfileSupported && !sessionState.isVerifying,
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("verify_reddit_login_button"),
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                )
                            ) {
                                if (sessionState.isVerifying) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "VERIFYING...",
                                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Default.VerifiedUser,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "I'M SIGNED IN",
                                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }

                    blockedNavNotice?.let { notice ->
                        Text(
                            text = notice,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp)
                        )
                    }

                    sessionState.statusMessage?.let { msg ->
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = if (sessionState.isError) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp)
                        )
                    }

                    if (loadProgress in 1..99) {
                        LinearProgressIndicator(
                            progress = { loadProgress / 100f },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(2.dp),
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    // Isolated Multi-Profile WebView
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(top = 4.dp)
                    ) {
                        if (!sessionState.isMultiProfileSupported) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(24.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "WebViewFeature.MULTI_PROFILE is not supported by this device's Android System WebView. Update Android System WebView from Google Play to use isolated Reddit login.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        } else {
                            AndroidView(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("reddit_login_webview"),
                                factory = { ctx ->
                                    val store = ProfileStore.getInstance()
                                    val profile = store.getOrCreateProfile(RedditIsolatedProfileManager.PROFILE_NAME)

                                    WebView(ctx).apply {
                                        layoutParams = ViewGroup.LayoutParams(
                                            ViewGroup.LayoutParams.MATCH_PARENT,
                                            ViewGroup.LayoutParams.MATCH_PARENT
                                        )
                                        // CRITICAL: Bind to isolated profile before accessing settings or loading URLs
                                        WebViewCompat.setProfile(this, RedditIsolatedProfileManager.PROFILE_NAME)

                                        profile.cookieManager.setAcceptCookie(true)
                                        profile.cookieManager.setAcceptThirdPartyCookies(this, true)

                                        settings.apply {
                                            javaScriptEnabled = true
                                            domStorageEnabled = true
                                            allowFileAccess = false
                                            allowContentAccess = false
                                            @Suppress("DEPRECATION")
                                            allowFileAccessFromFileURLs = false
                                            @Suppress("DEPRECATION")
                                            allowUniversalAccessFromFileURLs = false
                                            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                            setSupportMultipleWindows(false)
                                            userAgentString = RedditIsolatedProfileManager.sanitizeChromeUserAgent(
                                                userAgentString.orEmpty()
                                            )
                                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                                safeBrowsingEnabled = true
                                            }
                                        }

                                        fun maybeTriggerDelayedAutoVerify(view: WebView?, targetUrl: String) {
                                            if (autoVerifyTriggered ||
                                                !RedditIsolatedProfileManager.isLikelyPostLoginRedditUrl(targetUrl)
                                            ) {
                                                return
                                            }
                                            try {
                                                profile.cookieManager.flush()
                                            } catch (_: Throwable) {
                                            }
                                            val rawCookies = try {
                                                profile.cookieManager
                                                    .getCookie(RedditIsolatedProfileManager.REDDIT_ORIGIN)
                                                    .orEmpty()
                                            } catch (_: Throwable) {
                                                ""
                                            }
                                            if (RedditIsolatedProfileManager.hasRedditAuthCookieNames(rawCookies)) {
                                                autoVerifyTriggered = true
                                                view?.postDelayed({
                                                    try {
                                                        profile.cookieManager.flush()
                                                    } catch (_: Throwable) {
                                                    }
                                                    onVerifyLogin()
                                                }, 700L)
                                            }
                                        }

                                        webChromeClient = object : WebChromeClient() {
                                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                                loadProgress = newProgress
                                            }
                                        }

                                        webViewClient = object : WebViewClient() {
                                            override fun shouldOverrideUrlLoading(
                                                view: WebView?,
                                                request: WebResourceRequest?
                                            ): Boolean {
                                                val target = request?.url?.toString().orEmpty()
                                                if (RedditIsolatedProfileManager.isAllowedRedditTopLevelLoginUrl(target)) {
                                                    blockedNavNotice = null
                                                    return false
                                                }
                                                blockedNavNotice = "Blocked external navigation outside Reddit (${request?.url?.host ?: "non-HTTPS"}). Use Reddit username/password login."
                                                return true
                                            }

                                            override fun shouldInterceptRequest(
                                                view: WebView?,
                                                request: WebResourceRequest?
                                            ): WebResourceResponse? {
                                                val target = request?.url?.toString().orEmpty()
                                                if (!RedditIsolatedProfileManager.isAllowedRedditLoginSubresourceUrl(target)) {
                                                    return WebResourceResponse(
                                                        "text/plain",
                                                        "utf-8",
                                                        451,
                                                        "Blocked non-Reddit subresource",
                                                        emptyMap(),
                                                        ByteArrayInputStream(ByteArray(0))
                                                    )
                                                }
                                                return super.shouldInterceptRequest(view, request)
                                            }

                                            override fun onPageFinished(view: WebView?, url: String?) {
                                                super.onPageFinished(view, url)
                                                val finishedUrl = url.orEmpty()
                                                currentUrl = finishedUrl
                                                maybeTriggerDelayedAutoVerify(view, finishedUrl)
                                            }

                                            override fun doUpdateVisitedHistory(
                                                view: WebView?,
                                                url: String?,
                                                isReload: Boolean
                                            ) {
                                                super.doUpdateVisitedHistory(view, url, isReload)
                                                val updatedUrl = url.orEmpty()
                                                if (updatedUrl.isNotBlank()) {
                                                    currentUrl = updatedUrl
                                                }
                                                maybeTriggerDelayedAutoVerify(view, updatedUrl)
                                            }
                                        }

                                        activeWebView = this
                                        loadUrl(RedditIsolatedProfileManager.REDDIT_LOGIN_URL)
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}
