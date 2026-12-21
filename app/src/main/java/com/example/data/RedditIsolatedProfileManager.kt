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
 * Result of a bounded same-origin JSON fetch executed inside the isolated Reddit WebView profile.
 */
data class RedditProfileFetchResult(
    val statusCode: Int,
    val body: String,
    val contentType: String? = null,
    val durationMs: Long = 0L,
    val wasTruncated: Boolean = false,
    val errorNote: String? = null
)

/**
 * Abstraction for authenticated Reddit JSON lookups backed by an isolated WebView profile.
 * Enables clean unit testing without requiring a real Chromium WebView runtime.
 */
interface RedditAuthenticatedClient {
    val isMultiProfileSupported: Boolean
    val isSignedIn: Boolean
    val signedInUsername: String?

    suspend fun <T> withAuthenticatedSession(
        block: suspend (fetch: suspend (url: String, maxBytes: Long) -> RedditProfileFetchResult) -> T
    ): T

    fun markSessionExpired(reason: String)
}

/**
 * Manages an isolated AndroidX WebKit Multi-Profile (`WebViewFeature.MULTI_PROFILE`) dedicated
 * strictly to optional Reddit sign-in and authenticated Gift Link Discovery JSON lookups.
 *
 * Security & Isolation Invariants:
 * - Always gated on [WebViewFeature.MULTI_PROFILE] — never falls back to the default profile or
 *   global `CookieManager`, so `FacebookWebViewExpander` remains 100% cookie-free and isolated.
 * - All Reddit cookies, cache, and storage stay exclusively inside the named [PROFILE_NAME]
 *   profile directory managed by Android System WebView.
 * - Headless JSON fetches execute inside a tightly sandboxed off-screen WebView bound to
 *   [PROFILE_NAME] with file/content access disabled, third-party cookies disabled, images blocked,
 *   and non-Reddit subresources blocked.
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
     * Reddit session by calling `https://www.reddit.com/api/me.json` inside that profile.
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

        val result = try {
            withAuthenticatedSession { fetch ->
                fetch(REDDIT_ME_API_URL, 64 * 1024L)
            }
        } catch (e: Exception) {
            RedditProfileFetchResult(
                statusCode = 0,
                body = "",
                errorNote = e.javaClass.simpleName
            )
        }

        val username = if (result.statusCode == 200) {
            parseRedditMeUsername(result.body)
        } else {
            null
        }

        return if (!username.isNullOrBlank()) {
            metaPrefs.edit().putString(KEY_SIGNED_IN_USERNAME, username).apply()
            _state.value = RedditProfileSessionState(
                isMultiProfileSupported = true,
                isSignedIn = true,
                signedInUsername = username,
                isVerifying = false,
                isError = false,
                statusMessage = "Signed in as u/$username inside isolated profile '$PROFILE_NAME'."
            )
            username
        } else {
            metaPrefs.edit().remove(KEY_SIGNED_IN_USERNAME).apply()
            val msg = when {
                result.statusCode == 401 || result.statusCode == 403 ->
                    "Reddit session expired or blocked (HTTP ${result.statusCode}). Please sign in again."
                result.statusCode == 200 ->
                    "No signed-in Reddit account detected in isolated profile yet."
                else ->
                    "Could not verify Reddit session (${result.errorNote ?: "HTTP ${result.statusCode}"})."
            }
            _state.value = RedditProfileSessionState(
                isMultiProfileSupported = true,
                isSignedIn = false,
                signedInUsername = null,
                isVerifying = false,
                isError = result.statusCode != 200,
                statusMessage = msg
            )
            null
        }
    }

    /**
     * Marks the cached session as expired (e.g. when a live gift lookup receives HTTP 401/403)
     * so the UI prompts the user to re-authenticate cleanly.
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
     * Opens a single tightly sandboxed headless WebView bound to [PROFILE_NAME], anchors it on
     * `https://www.reddit.com/robots.txt`, executes bounded same-origin JSON fetches via Chromium's
     * native network stack, flushes any rotated cookies back into the isolated profile, and
     * destroys the WebView cleanly.
     */
    @SuppressLint("SetJavaScriptEnabled")
    override suspend fun <T> withAuthenticatedSession(
        block: suspend (fetch: suspend (url: String, maxBytes: Long) -> RedditProfileFetchResult) -> T
    ): T = headlessMutex.withLock {
        if (!checkMultiProfileSupportSafe()) {
            return@withLock block { _, _ ->
                RedditProfileFetchResult(
                    statusCode = 0,
                    body = "",
                    errorNote = "multi_profile_unsupported"
                )
            }
        }

        val webMessageSupported = checkWebMessageListenerSupportSafe()
        if (!webMessageSupported) {
            return@withLock block { _, _ ->
                RedditProfileFetchResult(
                    statusCode = 0,
                    body = "",
                    errorNote = "web_message_unsupported"
                )
            }
        }

        val pendingRequests = ConcurrentHashMap<String, CompletableDeferred<RedditProfileFetchResult>>()
        val anchorReady = CompletableDeferred<Boolean>()
        var webView: WebView? = null

        try {
            withContext(Dispatchers.Main) {
                val store = ProfileStore.getInstance()
                val profile = store.getOrCreateProfile(PROFILE_NAME)
                val wv = WebView(appContext)
                // CRITICAL: Bind WebView to isolated profile BEFORE touching settings or loading URLs
                WebViewCompat.setProfile(wv, PROFILE_NAME)
                webView = wv

                profile.cookieManager.setAcceptCookie(true)
                profile.cookieManager.setAcceptThirdPartyCookies(wv, false)

                wv.settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = false
                    databaseEnabled = false
                    allowFileAccess = false
                    allowContentAccess = false
                    @Suppress("DEPRECATION")
                    allowFileAccessFromFileURLs = false
                    @Suppress("DEPRECATION")
                    allowUniversalAccessFromFileURLs = false
                    loadsImagesAutomatically = false
                    blockNetworkImage = true
                    cacheMode = WebSettings.LOAD_NO_CACHE
                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        safeBrowsingEnabled = true
                    }
                }

                WebViewCompat.addWebMessageListener(
                    wv,
                    JS_BRIDGE_NAME,
                    setOf(REDDIT_ORIGIN)
                ) { _, message, sourceOrigin, isMainFrame, _ ->
                    if (!isMainFrame || sourceOrigin.toString() != REDDIT_ORIGIN) return@addWebMessageListener
                    val payload = message.data ?: return@addWebMessageListener
                    try {
                        val json = JSONObject(payload)
                        val reqId = json.optString("id", "")
                        val deferred = pendingRequests.remove(reqId) ?: return@addWebMessageListener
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
                        return !isAllowedRedditHeadlessJsonUrl(target)
                    }

                    override fun shouldInterceptRequest(
                        view: WebView?,
                        request: WebResourceRequest?
                    ): WebResourceResponse? {
                        val target = request?.url?.toString().orEmpty()
                        if (!isAllowedRedditHeadlessJsonUrl(target)) {
                            return WebResourceResponse(
                                "text/plain",
                                "utf-8",
                                403,
                                "Blocked by isolated Reddit sandbox",
                                emptyMap(),
                                ByteArrayInputStream(ByteArray(0))
                            )
                        }
                        return super.shouldInterceptRequest(view, request)
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                        super.onPageFinished(view, url)
                        if (!anchorReady.isCompleted) {
                            anchorReady.complete(true)
                        }
                    }

                    override fun onReceivedError(
                        view: WebView?,
                        request: WebResourceRequest?,
                        error: WebResourceError?
                    ) {
                        super.onReceivedError(view, request, error)
                        if (request?.isForMainFrame == true && !anchorReady.isCompleted) {
                            anchorReady.complete(false)
                        }
                    }
                }

                wv.loadUrl(REDDIT_ANCHOR_URL)
            }

            val loaded = withTimeoutOrNull(ANCHOR_TIMEOUT_MS) { anchorReady.await() } == true
            if (!loaded) {
                return@withLock block { _, _ ->
                    RedditProfileFetchResult(
                        statusCode = 0,
                        body = "",
                        errorNote = "anchor_load_timeout"
                    )
                }
            }

            block { rawUrl, maxBytes ->
                executeSingleIsolatedFetch(
                    webView = webView,
                    pendingRequests = pendingRequests,
                    rawUrl = rawUrl,
                    maxBytes = maxBytes
                )
            }
        } finally {
            pendingRequests.values.forEach { deferred ->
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
            pendingRequests.clear()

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
                    headers: { 'Accept': 'application/json' }
                }).then(function(resp) {
                    var ct = (resp.headers && resp.headers.get('content-type')) || '';
                    return resp.text().then(function(txt) {
                        if (timer) clearTimeout(timer);
                        var truncated = txt.length > maxBytes;
                        var body = truncated ? txt.slice(0, maxBytes) : txt;
                        $JS_BRIDGE_NAME.postMessage(JSON.stringify({
                            id: reqId,
                            status: resp.status,
                            contentType: ct,
                            truncated: truncated,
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
        const val REDDIT_LOGIN_URL = "https://www.reddit.com/login"
        const val REDDIT_ANCHOR_URL = "https://www.reddit.com/robots.txt"
        const val REDDIT_ME_API_URL = "https://www.reddit.com/api/me.json"

        private const val META_PREFS_NAME = "znep_reddit_profile_meta"
        private const val KEY_SIGNED_IN_USERNAME = "signed_in_username"
        private const val JS_BRIDGE_NAME = "zlcRedditBridge"
        private const val ANCHOR_TIMEOUT_MS = 8_000L
        private const val FETCH_TIMEOUT_MS = 9_000L

        private val HEADLESS_ALLOWED_HOSTS = setOf(
            "www.reddit.com",
            "reddit.com",
            "old.reddit.com"
        )

        private val HEADLESS_THREAD_JSON_PATH_REGEX = Regex(
            """^/(?:r|u|user)/[A-Za-z0-9_.-]+/comments/[A-Za-z0-9_/%.-]+\.json$""",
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
            "gstatic.com"
        )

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
         * Parses Reddit's `/api/me.json` response and returns the authenticated username,
         * or `null` when the response represents an anonymous/logged-out visitor.
         */
        fun parseRedditMeUsername(jsonText: String): String? {
            if (jsonText.isBlank()) return null
            return try {
                val root = JSONObject(jsonText.trim())
                val data = root.optJSONObject("data") ?: return null
                val name = data.optString("name", "").trim()
                name.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
            } catch (_: Exception) {
                null
            }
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
         * Strictly allowlists HTTPS Reddit JSON/anchor endpoints permitted inside the headless
         * isolated search WebView (`robots.txt`, `/api/me.json`, `/search.json`, and thread `.json`).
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
            return path == "/robots.txt" ||
                path == "/api/me.json" ||
                path == "/search.json" ||
                HEADLESS_THREAD_JSON_PATH_REGEX.matches(path)
        }

        /**
         * Returns true when a post-login Reddit navigation has left the login/register pages,
         * signaling a good moment to check `/api/me.json` automatically.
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
