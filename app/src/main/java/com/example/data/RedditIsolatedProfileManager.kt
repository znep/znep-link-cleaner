package com.example.data

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.os.Build
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.example.cleaner.NetworkTraceRecorder
import com.example.cleaner.UrlSecurityValidator
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * UI-safe state for the isolated Reddit WebView Multi-Profile session.
 * Never holds or exposes cookies, passwords, or auth tokens.
 */
data class RedditProfileSessionState(
    val isMultiProfileSupported: Boolean = false,
    val isSignedIn: Boolean = false,
    val signedInUsername: String? = null,
    val isVerifying: Boolean = false,
    val statusMessage: String? = null,
    val isError: Boolean = false
)

/**
 * Result of a bounded request executed inside the isolated Reddit WebView profile.
 */
data class RedditProfileFetchResult(
    val statusCode: Int,
    val body: String,
    val contentType: String? = null,
    val durationMs: Long = 0L,
    val wasTruncated: Boolean = false,
    val errorNote: String? = null,
    val finalUrl: String? = null
)

/**
 * Operations available inside an active isolated Reddit WebView session.
 * Supports both same-origin JSON `fetch()` and top-level HTML page navigation fallback
 * when Reddit's WAF blocks `.json` endpoints with HTTP 403.
 */
interface RedditAuthenticatedSession {
    suspend fun fetchJson(url: String, maxBytes: Long): RedditProfileFetchResult
    suspend fun loadPageHtml(url: String, maxBytes: Long): RedditProfileFetchResult
}

/**
 * Abstraction for authenticated Reddit lookups backed by an isolated WebView profile.
 * Enables clean unit testing without requiring a real Chromium WebView runtime.
 */
interface RedditAuthenticatedClient {
    val isMultiProfileSupported: Boolean
    val isSignedIn: Boolean
    val signedInUsername: String?

    suspend fun <T> withAuthenticatedSession(
        block: suspend (session: RedditAuthenticatedSession) -> T
    ): T

    fun markSessionExpired(reason: String)
}

/**
 * Manages an isolated AndroidX WebKit Multi-Profile (`WebViewFeature.MULTI_PROFILE`) dedicated
 * strictly to optional Reddit sign-in and authenticated Gift Link Discovery lookups.
 *
 * Security & Isolation Invariants:
 * - Always gated on [WebViewFeature.MULTI_PROFILE] — never falls back to the default profile or
 *   global `CookieManager`, so `FacebookWebViewExpander` remains 100% cookie-free and isolated.
 * - All Reddit cookies, cache, and storage stay exclusively inside the named [PROFILE_NAME]
 *   profile directory managed by Android System WebView.
 * - Strips Android WebView `; wv` / `Version/X.X` User-Agent markers consistently across both
 *   interactive login and background lookup WebViews so Reddit's WAF sees a standard Chrome UA.
 * - Supports resilient HTML page-navigation fallback on `old.reddit.com` whenever `.json`
 *   endpoints return HTTP 403, while keeping file/content access disabled, images blocked,
 *   and non-Reddit hosts strictly blocked (tagged with `X-ZLC-Sandbox-Blocked` instead of 403).
 * - Cookies and tokens are never read into logs, network telemetry, or diagnostic strings.
 * - Signing out clears cookies & web storage inside [PROFILE_NAME] and deletes the entire profile
 *   via [ProfileStore.deleteProfile].
 */
class RedditIsolatedProfileManager(
    context: Context
) : RedditAuthenticatedClient {

    private val appContext: Context = context.applicationContext
    private val metaPrefs = appContext.getSharedPreferences(META_PREFS_NAME, Context.MODE_PRIVATE)
    private val headlessMutex = Mutex()

    private val _state = MutableStateFlow(
        RedditProfileSessionState(
            isMultiProfileSupported = checkMultiProfileSupportSafe()
        )
    )
    val state: StateFlow<RedditProfileSessionState> = _state.asStateFlow()

    override val isMultiProfileSupported: Boolean
        get() = _state.value.isMultiProfileSupported

    override val isSignedIn: Boolean
        get() = _state.value.isMultiProfileSupported && _state.value.isSignedIn

    override val signedInUsername: String?
        get() = _state.value.signedInUsername

    /**
     * Checks local `ProfileStore` state on the Main thread without issuing any network traffic.
     * Safe to invoke during ViewModel initialization.
     */
    suspend fun refreshLocalSessionState() {
        val supported = checkMultiProfileSupportSafe()
        if (!supported) {
            _state.value = RedditProfileSessionState(
                isMultiProfileSupported = false,
                isSignedIn = false,
                signedInUsername = null,
                statusMessage = "Requires Android System WebView with Multi-Profile support."
            )
            return
        }

        val (profileExists, hasCookies) = withContext(Dispatchers.Main) {
            try {
                val store = ProfileStore.getInstance()
                val profile = store.getProfile(PROFILE_NAME)
                if (profile == null) {
                    false to false
                } else {
                    val cookieStr = profile.cookieManager.getCookie(REDDIT_ORIGIN).orEmpty()
                    true to cookieStr.isNotBlank()
                }
            } catch (_: Throwable) {
                false to false
            }
        }

        val cachedUser = metaPrefs.getString(KEY_SIGNED_IN_USERNAME, null)?.trim()?.ifBlank { null }
        val active = profileExists && hasCookies && !cachedUser.isNullOrBlank()
        if (!active && cachedUser != null) {
            metaPrefs.edit().remove(KEY_SIGNED_IN_USERNAME).apply()
        }

        _state.value = RedditProfileSessionState(
            isMultiProfileSupported = true,
            isSignedIn = active,
            signedInUsername = if (active) cachedUser else null,
            statusMessage = if (active) {
                "Isolated profile active for u/$cachedUser"
            } else {
                null
            }
        )
    }

    /**
     * Verifies whether the isolated [PROFILE_NAME] profile currently has a valid authenticated
     * Reddit session using a resilient multi-step check:
     * 1. Top-level HTML navigation to `https://old.reddit.com/` (checks DOM/script user state without
     *    tripping over Reddit's `.json` WAF blocks).
     * 2. Same-origin `https://old.reddit.com/api/me.json` JSON fallback.
     * 3. Top-level HTML navigation to `https://www.reddit.com/` Shreddit DOM fallback.
     *
     * @return The authenticated Reddit username if signed in, or `null` otherwise.
     */
    suspend fun verifySession(): String? {
        val supported = checkMultiProfileSupportSafe()
        if (!supported) {
            _state.value = RedditProfileSessionState(
                isMultiProfileSupported = false,
                isSignedIn = false,
                isError = true,
                statusMessage = "WebView Multi-Profile is not supported on this device."
            )
            return null
        }

        _state.value = _state.value.copy(
            isMultiProfileSupported = true,
            isVerifying = true,
            isError = false,
            statusMessage = "Verifying isolated Reddit profile session..."
        )

        // Flush cookies on Main before opening the verification WebView
        val hasSessionCookie = withContext(Dispatchers.Main) {
            try {
                val profile = ProfileStore.getInstance().getProfile(PROFILE_NAME)
                profile?.cookieManager?.flush()
                val raw = profile?.cookieManager?.getCookie(REDDIT_ORIGIN).orEmpty() +
                    ";" + profile?.cookieManager?.getCookie(OLD_REDDIT_ORIGIN).orEmpty()
                hasRedditAuthCookieNames(raw)
            } catch (_: Throwable) {
                false
            }
        }

        data class VerifyOutcome(
            val username: String? = null,
            val lastHttpCode: Int = 0,
            val method: String = "",
            val errorNote: String? = null
        )

        val outcome = try {
            withAuthenticatedSession { session ->
                // Step 1: Real browser navigation to old.reddit.com/ (bypasses .json WAF rules)
                val oldHomeResp = session.loadPageHtml(OLD_REDDIT_HOME_URL, 180 * 1024L)
                NetworkTraceRecorder.record(
                    category = "GIFT:REDDIT_AUTH",
                    method = "GET",
                    url = OLD_REDDIT_HOME_URL,
                    statusCode = oldHomeResp.statusCode.takeIf { it > 0 },
                    durationMs = oldHomeResp.durationMs,
                    responseBytes = oldHomeResp.body.length,
                    contentType = oldHomeResp.contentType,
                    note = buildList {
                        add("profile:isolated")
                        add("mode:html_verify")
                        oldHomeResp.errorNote?.let { add(it) }
                    }.joinToString(", ")
                )
                if (oldHomeResp.statusCode == 200) {
                    val htmlUser = extractUsernameFromRedditHtml(oldHomeResp.body)
                    if (!htmlUser.isNullOrBlank()) {
                        return@withAuthenticatedSession VerifyOutcome(
                            username = htmlUser,
                            lastHttpCode = 200,
                            method = "old_html"
                        )
                    }
                }

                // Step 2: Same-origin /api/me.json on old.reddit.com (clean Chrome UA + normal Referer)
                val oldMeResp = session.fetchJson(OLD_REDDIT_ME_API_URL, 64 * 1024L)
                NetworkTraceRecorder.record(
                    category = "GIFT:REDDIT_AUTH",
                    method = "GET",
                    url = OLD_REDDIT_ME_API_URL,
                    statusCode = oldMeResp.statusCode.takeIf { it > 0 },
                    durationMs = oldMeResp.durationMs,
                    responseBytes = oldMeResp.body.length,
                    contentType = oldMeResp.contentType,
                    note = buildList {
                        add("profile:isolated")
                        add("mode:json_verify")
                        oldMeResp.errorNote?.let { add(it) }
                    }.joinToString(", ")
                )
                if (oldMeResp.statusCode == 200) {
                    val meUser = parseRedditMeUsername(oldMeResp.body)
                    if (!meUser.isNullOrBlank()) {
                        return@withAuthenticatedSession VerifyOutcome(
                            username = meUser,
                            lastHttpCode = 200,
                            method = "old_me_json"
                        )
                    }
                }

                // Step 3: Fallback to modern www.reddit.com/ HTML DOM check
                val wwwHomeResp = session.loadPageHtml(REDDIT_HOME_URL, 256 * 1024L)
                NetworkTraceRecorder.record(
                    category = "GIFT:REDDIT_AUTH",
                    method = "GET",
                    url = REDDIT_HOME_URL,
                    statusCode = wwwHomeResp.statusCode.takeIf { it > 0 },
                    durationMs = wwwHomeResp.durationMs,
                    responseBytes = wwwHomeResp.body.length,
                    contentType = wwwHomeResp.contentType,
                    note = buildList {
                        add("profile:isolated")
                        add("mode:www_html_verify")
                        wwwHomeResp.errorNote?.let { add(it) }
                    }.joinToString(", ")
                )
                if (wwwHomeResp.statusCode == 200) {
                    val wwwUser = extractUsernameFromRedditHtml(wwwHomeResp.body)
                    if (!wwwUser.isNullOrBlank()) {
                        return@withAuthenticatedSession VerifyOutcome(
                            username = wwwUser,
                            lastHttpCode = 200,
                            method = "www_html"
                        )
                    }
                }

                val bestCode = listOf(oldHomeResp.statusCode, wwwHomeResp.statusCode, oldMeResp.statusCode)
                    .firstOrNull { it > 0 } ?: 0
                val bestNote = oldHomeResp.errorNote ?: wwwHomeResp.errorNote ?: oldMeResp.errorNote
                VerifyOutcome(
                    username = null,
                    lastHttpCode = bestCode,
                    method = "none",
                    errorNote = bestNote
                )
            }
        } catch (e: Exception) {
            VerifyOutcome(
                username = null,
                lastHttpCode = 0,
                errorNote = e.javaClass.simpleName
            )
        }

        val resolvedUsername = outcome.username?.takeIf { it.isNotBlank() }
        return if (resolvedUsername != null) {
            metaPrefs.edit().putString(KEY_SIGNED_IN_USERNAME, resolvedUsername).apply()
            _state.value = RedditProfileSessionState(
                isMultiProfileSupported = true,
                isSignedIn = true,
                signedInUsername = resolvedUsername,
                isVerifying = false,
                isError = false,
                statusMessage = "Signed in as u/$resolvedUsername inside isolated profile '$PROFILE_NAME'."
            )
            resolvedUsername
        } else {
            metaPrefs.edit().remove(KEY_SIGNED_IN_USERNAME).apply()
            val msg = when {
                outcome.lastHttpCode == 401 || outcome.lastHttpCode == 403 ->
                    "Reddit blocked verification (HTTP ${outcome.lastHttpCode}${outcome.errorNote?.let { ", $it" }.orEmpty()}). Try signing in again or check Network Traces."
                outcome.lastHttpCode == 200 && hasSessionCookie ->
                    "Reddit loaded, but username wasn't detected yet. Open a page inside the login view and tap I'm Signed In again."
                outcome.lastHttpCode == 200 ->
                    "No signed-in Reddit account detected in isolated profile yet. Finish logging in first."
                else ->
                    "Could not verify Reddit session (${outcome.errorNote ?: "HTTP ${outcome.lastHttpCode}"})."
            }
            _state.value = RedditProfileSessionState(
                isMultiProfileSupported = true,
                isSignedIn = false,
                signedInUsername = null,
                isVerifying = false,
                isError = outcome.lastHttpCode != 200,
                statusMessage = msg
            )
            null
        }
    }

    /**
     * Marks the cached session as expired (e.g. when a live gift lookup receives HTTP 401/403
     * across both JSON and HTML modes) so the UI prompts the user to re-authenticate cleanly.
     */
    override fun markSessionExpired(reason: String) {
        metaPrefs.edit().remove(KEY_SIGNED_IN_USERNAME).apply()
        _state.value = _state.value.copy(
            isSignedIn = false,
            signedInUsername = null,
            isVerifying = false,
            isError = true,
            statusMessage = reason
        )
    }

    /**
     * Clears all cookies & web storage inside [PROFILE_NAME], removes the entire named profile
     * from [ProfileStore], and clears cached display metadata.
     */
    suspend fun signOutAndWipeProfile() {
        metaPrefs.edit().clear().apply()
        val supported = checkMultiProfileSupportSafe()
        if (supported) {
            withContext(Dispatchers.Main) {
                try {
                    val store = ProfileStore.getInstance()
                    store.getProfile(PROFILE_NAME)?.let { profile ->
                        try {
                            profile.cookieManager.removeAllCookies(null)
                            profile.cookieManager.flush()
                        } catch (_: Throwable) {
                        }
                        try {
                            profile.webStorage.deleteAllData()
                        } catch (_: Throwable) {
                        }
                    }
                    try {
                        store.deleteProfile(PROFILE_NAME)
                    } catch (_: Throwable) {
                        // Profile may still be closing if a WebView just detached; cookies & storage are already wiped
                    }
                } catch (_: Throwable) {
                }
            }
        }
        _state.value = RedditProfileSessionState(
            isMultiProfileSupported = supported,
            isSignedIn = false,
            signedInUsername = null,
            isVerifying = false,
            isError = false,
            statusMessage = "Signed out and wiped isolated Reddit profile."
        )
    }

    /**
     * Opens a single tightly sandboxed headless WebView bound to [PROFILE_NAME] with a sanitized
     * Chrome User-Agent (no `; wv`), executes bounded JSON or HTML page requests inside that
     * isolated profile, flushes any rotated cookies back into [PROFILE_NAME], and destroys the
     * WebView cleanly.
     */
    @SuppressLint("SetJavaScriptEnabled")
    override suspend fun <T> withAuthenticatedSession(
        block: suspend (session: RedditAuthenticatedSession) -> T
    ): T = headlessMutex.withLock {
        if (!checkMultiProfileSupportSafe()) {
            return@withLock block(unavailableSession("multi_profile_unsupported"))
        }

        val webMessageSupported = checkWebMessageListenerSupportSafe()
        if (!webMessageSupported) {
            return@withLock block(unavailableSession("web_message_unsupported"))
        }

        val pendingFetches = ConcurrentHashMap<String, CompletableDeferred<RedditProfileFetchResult>>()
        val currentPageReady = java.util.concurrent.atomic.AtomicReference<CompletableDeferred<Boolean>?>(null)
        val mainFrameHttpStatus = AtomicInteger(200)
        val mainFrameErrorNote = java.util.concurrent.atomic.AtomicReference<String?>(null)
        val lastLoadedUrl = java.util.concurrent.atomic.AtomicReference<String?>(null)
        var webView: WebView? = null
        var anchorOriginLoaded = false

        try {
            withContext(Dispatchers.Main) {
                val store = ProfileStore.getInstance()
                val profile = store.getOrCreateProfile(PROFILE_NAME)
                val wv = WebView(appContext)
                // CRITICAL: Bind WebView to isolated profile BEFORE touching settings or loading URLs
                WebViewCompat.setProfile(wv, PROFILE_NAME)
                webView = wv

                profile.cookieManager.setAcceptCookie(true)
                profile.cookieManager.setAcceptThirdPartyCookies(wv, true)

                wv.settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    allowFileAccess = false
                    allowContentAccess = false
                    @Suppress("DEPRECATION")
                    allowFileAccessFromFileURLs = false
                    @Suppress("DEPRECATION")
                    allowUniversalAccessFromFileURLs = false
                    loadsImagesAutomatically = false
                    blockNetworkImage = true
                    cacheMode = WebSettings.LOAD_DEFAULT
                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    userAgentString = sanitizeChromeUserAgent(userAgentString.orEmpty())
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        safeBrowsingEnabled = true
                    }
                }

                WebViewCompat.addWebMessageListener(
                    wv,
                    JS_BRIDGE_NAME,
                    setOf(REDDIT_ORIGIN, OLD_REDDIT_ORIGIN, SH_REDDIT_ORIGIN)
                ) { _, message, sourceOrigin, isMainFrame, _ ->
                    val origin = sourceOrigin.toString()
                    if (!isMainFrame || origin !in ALLOWED_MESSAGE_ORIGINS) return@addWebMessageListener
                    val payload = message.data ?: return@addWebMessageListener
                    try {
                        val json = JSONObject(payload)
                        val reqId = json.optString("id", "")
                        val deferred = pendingFetches.remove(reqId) ?: return@addWebMessageListener
                        deferred.complete(
                            RedditProfileFetchResult(
                                statusCode = json.optInt("status", 0),
                                body = json.optString("body", ""),
                                contentType = json.optString("contentType", "").ifBlank { null },
                                wasTruncated = json.optBoolean("truncated", false),
                                errorNote = json.optString("error", "").ifBlank { null }
                            )
                        )
                    } catch (_: Exception) {
                        // Ignore malformed messages
                    }
                }

                wv.webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?
                    ): Boolean {
                        val target = request?.url?.toString().orEmpty()
                        return !isAllowedRedditHeadlessUrl(target)
                    }

                    override fun shouldInterceptRequest(
                        view: WebView?,
                        request: WebResourceRequest?
                    ): WebResourceResponse? {
                        val target = request?.url?.toString().orEmpty()
                        if (!isAllowedRedditHeadlessUrl(target)) {
                            // Use HTTP 451 + custom header so local sandbox blocks are NEVER confused with Reddit 403
                            return WebResourceResponse(
                                "text/plain",
                                "utf-8",
                                SANDBOX_BLOCK_HTTP_STATUS,
                                "Blocked by isolated Reddit sandbox",
                                mapOf(SANDBOX_BLOCK_HEADER to "1"),
                                ByteArrayInputStream(ByteArray(0))
                            )
                        }
                        return super.shouldInterceptRequest(view, request)
                    }

                    override fun onReceivedHttpError(
                        view: WebView?,
                        request: WebResourceRequest?,
                        errorResponse: WebResourceResponse?
                    ) {
                        super.onReceivedHttpError(view, request, errorResponse)
                        if (request?.isForMainFrame == true && errorResponse != null) {
                            mainFrameHttpStatus.set(errorResponse.statusCode)
                            val isSandbox = errorResponse.responseHeaders?.get(SANDBOX_BLOCK_HEADER) == "1"
                            if (isSandbox) {
                                mainFrameErrorNote.set("sandbox_blocked")
                            }
                        }
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                        super.onPageFinished(view, url)
                        if (!url.isNullOrBlank() && url != "about:blank") {
                            lastLoadedUrl.set(url)
                        }
                        currentPageReady.get()?.let { deferred ->
                            if (!deferred.isCompleted) {
                                deferred.complete(true)
                            }
                        }
                    }

                    override fun onReceivedError(
                        view: WebView?,
                        request: WebResourceRequest?,
                        error: WebResourceError?
                    ) {
                        super.onReceivedError(view, request, error)
                        if (request?.isForMainFrame == true) {
                            mainFrameHttpStatus.set(0)
                            val desc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                                error?.description?.toString()?.take(32)
                            } else {
                                null
                            }
                            mainFrameErrorNote.set(desc ?: "webview_error")
                            currentPageReady.get()?.let { deferred ->
                                if (!deferred.isCompleted) {
                                    deferred.complete(false)
                                }
                            }
                        }
                    }
                }
            }

            suspend fun navigateAndExtractHtml(rawUrl: String, maxBytes: Long): RedditProfileFetchResult {
                val trimmed = rawUrl.trim()
                if (!isAllowedRedditHeadlessUrl(trimmed)) {
                    return RedditProfileFetchResult(
                        statusCode = 0,
                        body = "",
                        errorNote = "blocked_by_reddit_sandbox"
                    )
                }
                val wv = webView ?: return RedditProfileFetchResult(
                    statusCode = 0,
                    body = "",
                    errorNote = "webview_unavailable"
                )
                val startMs = System.currentTimeMillis()
                val pageDeferred = CompletableDeferred<Boolean>()
                currentPageReady.set(pageDeferred)
                mainFrameHttpStatus.set(200)
                mainFrameErrorNote.set(null)

                withContext(Dispatchers.Main) {
                    wv.loadUrl(trimmed)
                }

                val loaded = withTimeoutOrNull(PAGE_TIMEOUT_MS) { pageDeferred.await() }
                currentPageReady.set(null)

                if (loaded == null) {
                    return RedditProfileFetchResult(
                        statusCode = 0,
                        body = "",
                        durationMs = System.currentTimeMillis() - startMs,
                        errorNote = "page_timeout",
                        finalUrl = lastLoadedUrl.get()
                    )
                }
                if (!loaded) {
                    return RedditProfileFetchResult(
                        statusCode = mainFrameHttpStatus.get(),
                        body = "",
                        durationMs = System.currentTimeMillis() - startMs,
                        errorNote = mainFrameErrorNote.get() ?: "page_load_error",
                        finalUrl = lastLoadedUrl.get()
                    )
                }

                anchorOriginLoaded = true
                val httpStatus = mainFrameHttpStatus.get()
                val clampedBytes = maxBytes.coerceIn(2048L, 512 * 1024L)
                val htmlDeferred = CompletableDeferred<String>()
                withContext(Dispatchers.Main) {
                    try {
                        wv.evaluateJavascript(
                            "(function(){var h=document.documentElement?document.documentElement.outerHTML:'';return h.slice(0,$clampedBytes);})();"
                        ) { raw ->
                            val decoded = decodeJsStringResult(raw)
                            htmlDeferred.complete(decoded)
                        }
                    } catch (_: Throwable) {
                        htmlDeferred.complete("")
                    }
                }
                val html = withTimeoutOrNull(4_000L) { htmlDeferred.await() }.orEmpty()
                val wasTruncated = html.length >= clampedBytes.toInt()
                return RedditProfileFetchResult(
                    statusCode = httpStatus,
                    body = html,
                    contentType = "text/html",
                    durationMs = System.currentTimeMillis() - startMs,
                    wasTruncated = wasTruncated,
                    errorNote = mainFrameErrorNote.get(),
                    finalUrl = lastLoadedUrl.get()
                )
            }

            val session = object : RedditAuthenticatedSession {
                override suspend fun loadPageHtml(url: String, maxBytes: Long): RedditProfileFetchResult {
                    return navigateAndExtractHtml(url, maxBytes)
                }

                override suspend fun fetchJson(url: String, maxBytes: Long): RedditProfileFetchResult {
                    val trimmed = url.trim()
                    if (!isAllowedRedditHeadlessJsonUrl(trimmed)) {
                        return RedditProfileFetchResult(
                            statusCode = 0,
                            body = "",
                            errorNote = "blocked_by_reddit_sandbox"
                        )
                    }
                    // Ensure the WebView is anchored on the matching Reddit origin so same-origin
                    // cookies & a legitimate browser Referer are sent (never /robots.txt).
                    val targetHost = UrlSecurityValidator.extractHost(trimmed)
                    val desiredAnchor = if (targetHost == "old.reddit.com") {
                        OLD_REDDIT_HOME_URL
                    } else {
                        REDDIT_HOME_URL
                    }
                    val currentHost = lastLoadedUrl.get()?.let { UrlSecurityValidator.extractHost(it) }
                    if (!anchorOriginLoaded || currentHost != targetHost) {
                        val anchorResp = navigateAndExtractHtml(desiredAnchor, 32 * 1024L)
                        if (anchorResp.statusCode == 0) {
                            return RedditProfileFetchResult(
                                statusCode = 0,
                                body = "",
                                durationMs = anchorResp.durationMs,
                                errorNote = anchorResp.errorNote ?: "anchor_load_failed"
                            )
                        }
                    }

                    return executeSingleIsolatedFetch(
                        webView = webView,
                        pendingRequests = pendingFetches,
                        rawUrl = trimmed,
                        maxBytes = maxBytes
                    )
                }
            }

            block(session)
        } finally {
            pendingFetches.values.forEach { deferred ->
                if (!deferred.isCompleted) {
                    deferred.complete(
                        RedditProfileFetchResult(
                            statusCode = 0,
                            body = "",
                            errorNote = "session_closed"
                        )
                    )
                }
            }
            pendingFetches.clear()

            withContext(Dispatchers.Main) {
                try {
                    ProfileStore.getInstance().getProfile(PROFILE_NAME)?.cookieManager?.flush()
                } catch (_: Throwable) {
                }
                webView?.let { wv ->
                    try {
                        wv.stopLoading()
                        wv.webViewClient = WebViewClient()
                        wv.loadUrl("about:blank")
                        wv.destroy()
                    } catch (_: Throwable) {
                    }
                }
            }
        }
    }

    private fun unavailableSession(reason: String): RedditAuthenticatedSession =
        object : RedditAuthenticatedSession {
            override suspend fun fetchJson(url: String, maxBytes: Long): RedditProfileFetchResult =
                RedditProfileFetchResult(statusCode = 0, body = "", errorNote = reason)

            override suspend fun loadPageHtml(url: String, maxBytes: Long): RedditProfileFetchResult =
                RedditProfileFetchResult(statusCode = 0, body = "", errorNote = reason)
        }

    private suspend fun executeSingleIsolatedFetch(
        webView: WebView?,
        pendingRequests: ConcurrentHashMap<String, CompletableDeferred<RedditProfileFetchResult>>,
        rawUrl: String,
        maxBytes: Long
    ): RedditProfileFetchResult {
        val trimmed = rawUrl.trim()
        if (!isAllowedRedditHeadlessJsonUrl(trimmed)) {
            return RedditProfileFetchResult(
                statusCode = 0,
                body = "",
                errorNote = "blocked_by_reddit_sandbox"
            )
        }
        val wv = webView ?: return RedditProfileFetchResult(
            statusCode = 0,
            body = "",
            errorNote = "webview_unavailable"
        )

        val reqId = UUID.randomUUID().toString()
        val deferred = CompletableDeferred<RedditProfileFetchResult>()
        pendingRequests[reqId] = deferred
        val startMs = System.currentTimeMillis()

        val quotedId = JSONObject.quote(reqId)
        val quotedUrl = JSONObject.quote(trimmed)
        val clampedBytes = maxBytes.coerceIn(1024L, 512 * 1024L)

        val script = """
            (function(reqId, targetUrl, maxBytes) {
                var controller = typeof AbortController !== 'undefined' ? new AbortController() : null;
                var timer = controller ? setTimeout(function() { controller.abort(); }, $FETCH_TIMEOUT_MS) : null;
                fetch(targetUrl, {
                    method: 'GET',
                    credentials: 'include',
                    redirect: 'follow',
                    signal: controller ? controller.signal : undefined,
                    headers: { 'Accept': 'application/json, text/plain, */*' }
                }).then(function(resp) {
                    var ct = (resp.headers && resp.headers.get('content-type')) || '';
                    var sandboxBlocked = resp.headers && resp.headers.get('$SANDBOX_BLOCK_HEADER') === '1';
                    return resp.text().then(function(txt) {
                        if (timer) clearTimeout(timer);
                        var truncated = txt.length > maxBytes;
                        var body = truncated ? txt.slice(0, maxBytes) : txt;
                        $JS_BRIDGE_NAME.postMessage(JSON.stringify({
                            id: reqId,
                            status: resp.status,
                            contentType: ct,
                            truncated: truncated,
                            error: sandboxBlocked ? 'sandbox_blocked' : '',
                            body: body
                        }));
                    });
                }).catch(function(err) {
                    if (timer) clearTimeout(timer);
                    $JS_BRIDGE_NAME.postMessage(JSON.stringify({
                        id: reqId,
                        status: 0,
                        error: String(err && err.message ? err.message : err)
                    }));
                });
            })($quotedId, $quotedUrl, $clampedBytes);
        """.trimIndent()

        withContext(Dispatchers.Main) {
            try {
                wv.evaluateJavascript(script, null)
            } catch (e: Throwable) {
                pendingRequests.remove(reqId)?.complete(
                    RedditProfileFetchResult(
                        statusCode = 0,
                        body = "",
                        errorNote = e.javaClass.simpleName
                    )
                )
            }
        }

        val response = withTimeoutOrNull(FETCH_TIMEOUT_MS + 1500L) { deferred.await() }
            ?: run {
                pendingRequests.remove(reqId)
                RedditProfileFetchResult(
                    statusCode = 0,
                    body = "",
                    errorNote = "timeout"
                )
            }

        return response.copy(durationMs = System.currentTimeMillis() - startMs)
    }

    companion object {
        const val PROFILE_NAME = "reddit_gift_session"
        const val REDDIT_ORIGIN = "https://www.reddit.com"
        const val OLD_REDDIT_ORIGIN = "https://old.reddit.com"
        const val SH_REDDIT_ORIGIN = "https://sh.reddit.com"
        const val REDDIT_HOME_URL = "https://www.reddit.com/"
        const val OLD_REDDIT_HOME_URL = "https://old.reddit.com/"
        const val REDDIT_LOGIN_URL = "https://www.reddit.com/login"
        const val REDDIT_ME_API_URL = "https://www.reddit.com/api/me.json"
        const val OLD_REDDIT_ME_API_URL = "https://old.reddit.com/api/me.json"

        private const val META_PREFS_NAME = "znep_reddit_profile_meta"
        private const val KEY_SIGNED_IN_USERNAME = "signed_in_username"
        private const val JS_BRIDGE_NAME = "zlcRedditBridge"
        private const val SANDBOX_BLOCK_HEADER = "X-ZLC-Sandbox-Blocked"
        private const val SANDBOX_BLOCK_HTTP_STATUS = 451
        private const val PAGE_TIMEOUT_MS = 10_000L
        private const val FETCH_TIMEOUT_MS = 9_000L

        private val ALLOWED_MESSAGE_ORIGINS = setOf(
            REDDIT_ORIGIN,
            OLD_REDDIT_ORIGIN,
            SH_REDDIT_ORIGIN
        )

        private val HEADLESS_ALLOWED_HOSTS = setOf(
            "www.reddit.com",
            "reddit.com",
            "old.reddit.com",
            "sh.reddit.com"
        )

        private val HEADLESS_THREAD_JSON_PATH_REGEX = Regex(
            """^/(?:r|u|user)/[A-Za-z0-9_.-]+/comments/[A-Za-z0-9_/%.-]+\.json$""",
            RegexOption.IGNORE_CASE
        )

        private val HEADLESS_THREAD_HTML_PATH_REGEX = Regex(
            """^/(?:r|u|user)/[A-Za-z0-9_.-]+/comments/[A-Za-z0-9_/%.-]+/?$""",
            RegexOption.IGNORE_CASE
        )

        private val STATIC_ASSET_EXT_REGEX = Regex(
            """\.(?:css|js|png|jpe?g|gif|webp|svg|ico|woff2?|ttf|eot|mp4|webm|m3u8)$""",
            RegexOption.IGNORE_CASE
        )

        private val LOGIN_CAPTCHA_SUBRESOURCE_SUFFIXES = listOf(
            "reddit.com",
            "redditstatic.com",
            "redditmedia.com",
            "redd.it",
            "challenges.cloudflare.com",
            "hcaptcha.com",
            "recaptcha.net",
            "gstatic.com",
            "arkoselabs.com",
            "funcaptcha.com"
        )

        private val OLD_REDDIT_CONFIG_LOGGED_REGEX = Regex(
            """["']logged["']\s*:\s*["']([A-Za-z0-9_-]{2,32})["']"""
        )
        private val OLD_REDDIT_SPAN_USER_REGEX = Regex(
            """<span[^>]*class=["'][^"']*\buser\b[^"']*["'][^>]*>\s*<a[^>]*href=["']https?://(?:old\.|www\.)?reddit\.com/user/([A-Za-z0-9_-]{2,32})/?["']""",
            RegexOption.IGNORE_CASE
        )
        private val SHREDDIT_DATA_USERNAME_REGEX = Regex(
            """(?:data-user-name|username|display-name)=["']([A-Za-z0-9_-]{2,32})["']""",
            RegexOption.IGNORE_CASE
        )
        private val SHREDDIT_JSON_USERNAME_REGEX = Regex(
            """"(?:loggedInUsername|username)"\s*:\s*"([A-Za-z0-9_-]{2,32})""""
        )
        private val RESERVED_USERNAMES = setOf("false", "null", "none", "anonymous", "login", "register", "me")

        /**
         * Strips Android WebView's `; wv` and `Version/X.X` markers from the default User-Agent
         * so Reddit's WAF sees the device's real Chromium Chrome User-Agent consistently across
         * login and background lookup WebViews.
         */
        fun sanitizeChromeUserAgent(rawUa: String): String {
            if (rawUa.isBlank()) {
                return "Mozilla/5.0 (Linux; Android 14; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
            }
            return rawUa
                .replace(Regex(""";\s*wv\b""", RegexOption.IGNORE_CASE), "")
                .replace(Regex("""\bVersion/\d+(?:\.\d+)*\s*""", RegexOption.IGNORE_CASE), "")
                .replace(Regex("""\s{2,}"""), " ")
                .trim()
        }

        /**
         * Checks (in memory only, never logged) whether the isolated cookie jar contains
         * Reddit authentication cookie names (`reddit_session` or `token_v2`).
         */
        fun hasRedditAuthCookieNames(rawCookieHeader: String): Boolean {
            if (rawCookieHeader.isBlank()) return false
            return rawCookieHeader.split(';').any { pair ->
                val name = pair.substringBefore('=').trim().lowercase()
                name == "reddit_session" || name == "token_v2"
            }
        }

        fun checkMultiProfileSupportSafe(): Boolean {
            return try {
                WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)
            } catch (_: Throwable) {
                false
            }
        }

        private fun checkWebMessageListenerSupportSafe(): Boolean {
            return try {
                WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)
            } catch (_: Throwable) {
                false
            }
        }

        /**
         * Decodes the JSON-encoded string returned by Android `WebView.evaluateJavascript`.
         */
        internal fun decodeJsStringResult(rawJsResult: String?): String {
            if (rawJsResult.isNullOrBlank() || rawJsResult == "null") return ""
            return try {
                JSONObject("{\"v\":$rawJsResult}").optString("v", "")
            } catch (_: Exception) {
                rawJsResult.trim('"')
            }
        }

        /**
         * Parses Reddit's `/api/me.json` response and returns the authenticated username,
         * or `null` when the response represents an anonymous/logged-out visitor.
         */
        fun parseRedditMeUsername(jsonText: String): String? {
            if (jsonText.isBlank()) return null
            return try {
                val root = JSONObject(jsonText.trim())
                val data = root.optJSONObject("data") ?: return null
                val name = data.optString("name", "").trim()
                name.takeIf { it.isNotBlank() && it.lowercase() !in RESERVED_USERNAMES }
            } catch (_: Exception) {
                null
            }
        }

        /**
         * Extracts the authenticated Reddit username from a loaded `old.reddit.com` or
         * `www.reddit.com` (Shreddit) HTML document without requiring `/api/me.json`.
         */
        fun extractUsernameFromRedditHtml(html: String): String? {
            if (html.isBlank()) return null
            OLD_REDDIT_CONFIG_LOGGED_REGEX.find(html)?.groupValues?.getOrNull(1)?.let { candidate ->
                if (candidate.lowercase() !in RESERVED_USERNAMES) return candidate
            }
            OLD_REDDIT_SPAN_USER_REGEX.find(html)?.groupValues?.getOrNull(1)?.let { candidate ->
                if (candidate.lowercase() !in RESERVED_USERNAMES) return candidate
            }
            // Only inspect Shreddit attributes when the page signals an authenticated session
            val hasShredditLoggedInMarker = html.contains("user-logged-in", ignoreCase = true) ||
                html.contains("shreddit-app", ignoreCase = true)
            if (hasShredditLoggedInMarker) {
                SHREDDIT_DATA_USERNAME_REGEX.find(html)?.groupValues?.getOrNull(1)?.let { candidate ->
                    if (candidate.lowercase() !in RESERVED_USERNAMES) return candidate
                }
                SHREDDIT_JSON_USERNAME_REGEX.find(html)?.groupValues?.getOrNull(1)?.let { candidate ->
                    if (candidate.lowercase() !in RESERVED_USERNAMES) return candidate
                }
            }
            return null
        }

        /**
         * Strictly allowlists top-level HTTPS URLs permitted inside the interactive Reddit
         * login WebView bound to [PROFILE_NAME].
         */
        fun isAllowedRedditTopLevelLoginUrl(url: String): Boolean {
            val trimmed = url.trim()
            if (trimmed.isEmpty() || !trimmed.startsWith("https://", ignoreCase = true)) return false
            if (!UrlSecurityValidator.isSafeHttpUrl(trimmed)) return false
            val host = UrlSecurityValidator.extractHost(trimmed)
            if (host.isBlank()) return false
            return host == "reddit.com" || host.endsWith(".reddit.com")
        }

        /**
         * Strictly allowlists subresource hosts (styles, scripts, CAPTCHA challenges) required
         * to complete interactive Reddit login inside [PROFILE_NAME].
         */
        fun isAllowedRedditLoginSubresourceUrl(url: String): Boolean {
            val trimmed = url.trim()
            if (trimmed.startsWith("data:", ignoreCase = true) || trimmed.startsWith("blob:", ignoreCase = true)) {
                return true
            }
            if (!trimmed.startsWith("https://", ignoreCase = true)) return false
            val host = UrlSecurityValidator.extractHost(trimmed)
            if (host.isBlank()) return false
            if (host == "www.google.com") {
                val path = try { Uri.parse(trimmed).path.orEmpty().lowercase() } catch (_: Exception) { "" }
                return path.startsWith("/recaptcha/")
            }
            return LOGIN_CAPTCHA_SUBRESOURCE_SUFFIXES.any { suffix ->
                host == suffix || host.endsWith(".$suffix")
            }
        }

        /**
         * Strictly allowlists HTTPS Reddit JSON endpoints permitted for `fetchJson` inside
         * the headless isolated search WebView (`/api/me.json`, `/search.json`, thread `.json`).
         */
        fun isAllowedRedditHeadlessJsonUrl(url: String): Boolean {
            val trimmed = url.trim()
            if (trimmed.isEmpty() || !trimmed.startsWith("https://", ignoreCase = true)) return false
            if (!UrlSecurityValidator.isSafeHttpUrl(trimmed)) return false
            val host = UrlSecurityValidator.extractHost(trimmed)
            if (host !in HEADLESS_ALLOWED_HOSTS) return false
            val path = try {
                Uri.parse(trimmed).path.orEmpty()
            } catch (_: Exception) {
                ""
            }
            if (path.contains("..") || trimmed.contains("%2e", ignoreCase = true)) {
                return false
            }
            return path == "/api/me.json" ||
                path == "/search.json" ||
                HEADLESS_THREAD_JSON_PATH_REGEX.matches(path)
        }

        /**
         * Strictly allowlists HTTPS Reddit document & JSON URLs permitted inside the headless
         * isolated WebView (home verification, `/search`, `/search.json`, `/api/me.json`, and
         * thread HTML/JSON pages). Blocks all non-Reddit hosts and static media/tracker assets.
         */
        fun isAllowedRedditHeadlessUrl(url: String): Boolean {
            val trimmed = url.trim()
            if (trimmed.isEmpty() || !trimmed.startsWith("https://", ignoreCase = true)) return false
            if (!UrlSecurityValidator.isSafeHttpUrl(trimmed)) return false
            val host = UrlSecurityValidator.extractHost(trimmed)
            if (host !in HEADLESS_ALLOWED_HOSTS) return false
            val path = try {
                Uri.parse(trimmed).path.orEmpty()
            } catch (_: Exception) {
                ""
            }
            if (path.contains("..") || trimmed.contains("%2e", ignoreCase = true)) {
                return false
            }
            if (STATIC_ASSET_EXT_REGEX.containsMatchIn(path)) {
                return false
            }
            return path.isEmpty() ||
                path == "/" ||
                path == "/api/me.json" ||
                path == "/search" ||
                path == "/search/" ||
                path == "/search.json" ||
                HEADLESS_THREAD_JSON_PATH_REGEX.matches(path) ||
                HEADLESS_THREAD_HTML_PATH_REGEX.matches(path)
        }

        /**
         * Returns true when a post-login Reddit navigation has left the login/register pages,
         * signaling a good moment to check the isolated session automatically.
         */
        fun isLikelyPostLoginRedditUrl(url: String): Boolean {
            if (!isAllowedRedditTopLevelLoginUrl(url)) return false
            val path = try {
                Uri.parse(url.trim()).path.orEmpty().lowercase()
            } catch (_: Exception) {
                ""
            }
            if (path.startsWith("/login") ||
                path.startsWith("/register") ||
                path.startsWith("/account/login") ||
                path.startsWith("/account/sso") ||
                path.startsWith("/verification")
            ) {
                return false
            }
            return true
        }
    }
}
