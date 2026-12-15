package com.example.cleaner

import android.net.Uri
import com.example.model.RedirectHop
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit

object UrlExpander {

    val SUPPORTED_SHORTENER_DOMAINS = listOf(
        "vt.tiktok.com", "vm.tiktok.com", "tiktok.com/t/", "v.douyin.com",
        "fb.me", "m.me", "fb.watch", "ig.me", "l.facebook.com", "lm.facebook.com",
        "a.co", "amzn.to", "amzn.eu", "amzn.asia",
        "t.co", "lnkd.in", "youtu.be",
        "spotify.link", "spoti.fi", "redd.it", "reddit.com/r/*/s/*", "reddit.com/u/*/s/*", "pin.it",
        "bit.ly", "tinyurl.com", "t.ly", "is.gd", "v.gd", "rb.gy",
        "buff.ly", "ow.ly", "rebrand.ly", "cutt.ly", "shorturl.at", "git.io", "qrco.de", "goo.gl"
    )

    private val REDDIT_OPAQUE_SHARE_PATH_REGEX = Regex(
        """^/(?:r|u|user)/[A-Za-z0-9_.-]+/s/[A-Za-z0-9_-]+/?$""",
        RegexOption.IGNORE_CASE
    )

    private val HTML_CANONICAL_LINK_REGEX = Regex(
        """<link[^>]+rel\s*=\s*["']canonical["'][^>]+href\s*=\s*["'](https?://[^"']+)["']""",
        RegexOption.IGNORE_CASE
    )

    private val HTML_CANONICAL_HREF_FIRST_REGEX = Regex(
        """<link[^>]+href\s*=\s*["'](https?://[^"']+)["'][^>]+rel\s*=\s*["']canonical["']""",
        RegexOption.IGNORE_CASE
    )

    private val HTML_OG_URL_REGEX = Regex(
        """<meta[^>]+property\s*=\s*["']og:url["'][^>]+content\s*=\s*["'](https?://[^"']+)["']""",
        RegexOption.IGNORE_CASE
    )

    private val HTML_META_REFRESH_REGEX = Regex(
        """<meta[^>]+http-equiv\s*=\s*["']refresh["'][^>]+content\s*=\s*["'][^"']*url=(https?://[^"'\s>]+)["']""",
        RegexOption.IGNORE_CASE
    )

    private val AMP_CDN_REGEX = Regex(
        """^https?://[a-z0-9.-]+\.cdn\.ampproject\.org/[vc]/(s/)?(.+)$""",
        RegexOption.IGNORE_CASE
    )

    private val GOOGLE_AMP_PATH_REGEX = Regex(
        """^/amp/(s/)?(.+)$""",
        RegexOption.IGNORE_CASE
    )

    private val HTML_AMAZON_PRODUCT_TITLE_SPAN_REGEX = Regex(
        """<span[^>]+id\s*=\s*["']productTitle["'][^>]*>([^<]+)</span>""",
        RegexOption.IGNORE_CASE
    )

    private val HTML_OG_TITLE_REGEX = Regex(
        """<meta[^>]+property\s*=\s*["']og:title["'][^>]+content\s*=\s*["']([^"']+)["']""",
        RegexOption.IGNORE_CASE
    )

    private val HTML_OG_TITLE_CONTENT_FIRST_REGEX = Regex(
        """<meta[^>]+content\s*=\s*["']([^"']+)["'][^>]+property\s*=\s*["']og:title["']""",
        RegexOption.IGNORE_CASE
    )

    private val HTML_META_TITLE_REGEX = Regex(
        """<meta[^>]+name\s*=\s*["']title["'][^>]+content\s*=\s*["']([^"']+)["']""",
        RegexOption.IGNORE_CASE
    )

    private val HTML_META_TITLE_CONTENT_FIRST_REGEX = Regex(
        """<meta[^>]+content\s*=\s*["']([^"']+)["'][^>]+name\s*=\s*["']title["']""",
        RegexOption.IGNORE_CASE
    )

    private val HTML_TITLE_TAG_REGEX = Regex(
        """<title[^>]*>([^<]+)</title>""",
        RegexOption.IGNORE_CASE
    )

    private val AMAZON_TITLE_LEADING_SITE_REGEX = Regex(
        """^amazon(?:\.[a-z]{2,3}){1,2}\s*[:|\-–—]\s*""",
        RegexOption.IGNORE_CASE
    )

    private val AMAZON_TITLE_TRAILING_SITE_REGEX = Regex(
        """\s*[:|\-–—]\s*amazon(?:\.[a-z]{2,3}){1,2}.*$""",
        RegexOption.IGNORE_CASE
    )

    private val AMAZON_BOT_CHALLENGE_MARKERS = listOf(
        "api-services-support@amazon.com",
        "type the characters you see in this image",
        "enter the characters you see below",
        "<title>robot check</title>",
        "<title>sorry! something went wrong!</title>",
        "errors/validatecaptcha"
    )

    private val AMAZON_REJECTED_TITLES = setOf(
        "robot check",
        "sorry! something went wrong!",
        "sorry! something went wrong",
        "page not found",
        "amazon sign-in",
        "sign in",
        "amazon.com",
        "amazon",
        "captcha",
        "503 - service unavailable",
        "503 - service unavailable error"
    )

    data class DetailedExpansion(
        val finalUrl: String,
        val wasRedirected: Boolean,
        val isOpaqueShortener: Boolean,
        val failedToRedirect: Boolean,
        val blockedReason: String? = null,
        val hops: List<RedirectHop> = emptyList()
    )

    data class OfflineUnwrapResult(
        val url: String,
        val blockedReason: String? = null,
        val mechanism: String? = null
    )

    private val client = OkHttpClient.Builder()
        .dns(UrlSecurityValidator.SafePublicDns)
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .callTimeout(8, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"

    /**
     * Returns true when a URL is a Reddit opaque share link of the form:
     * - https://www.reddit.com/r/<subreddit>/s/<shareId>
     * - https://www.reddit.com/u/<username>/s/<shareId>
     * - https://www.reddit.com/user/<username>/s/<shareId>
     */
    fun isRedditOpaqueShareLink(url: String): Boolean {
        return try {
            val uri = Uri.parse(url.trim())
            val host = uri.host?.lowercase().orEmpty()
            val path = uri.path.orEmpty()
            isRedditHost(host) && REDDIT_OPAQUE_SHARE_PATH_REGEX.matches(path)
        } catch (_: Exception) {
            false
        }
    }

    private fun isRedditHost(host: String): Boolean {
        return host == "reddit.com" || host.endsWith(".reddit.com")
    }

    /**
     * Checks whether a URL is from a known shortener or redirect domain
     * that should be expanded via HTTP.
     */
    fun shouldExpand(url: String): Boolean {
        return try {
            val uri = Uri.parse(url)
            val host = uri.host?.lowercase().orEmpty()
            val path = uri.path?.lowercase().orEmpty()

            // Reddit opaque share links (/r/<sub>/s/<id>, /u/<user>/s/<id>, /user/<user>/s/<id>)
            if (isRedditHost(host) && REDDIT_OPAQUE_SHARE_PATH_REGEX.matches(path)) {
                return true
            }

            // TikTok short link domains
            if (host == "vt.tiktok.com" ||
                host == "vm.tiktok.com" ||
                (host.contains("tiktok.com") && path.startsWith("/t/")) ||
                host == "v.douyin.com"
            ) {
                return true
            }

            // Facebook / Instagram / Meta short links
            if (host == "fb.me" || host == "m.me" || host == "fb.watch" || host == "ig.me") {
                return true
            }

            // Amazon Shorteners
            if (host == "a.co" || host == "amzn.to" || host == "amzn.eu" || host == "amzn.asia") {
                return true
            }

            // Social & Media shorteners
            if (host == "t.co" || host == "lnkd.in" || host == "youtu.be" ||
                host == "spotify.link" || host == "spoti.fi" ||
                host == "redd.it" || host == "pin.it"
            ) {
                return true
            }

            // General shorteners
            if (host == "bit.ly" || host == "tinyurl.com" || host == "t.ly" ||
                host == "is.gd" || host == "v.gd" || host == "rb.gy" ||
                host == "buff.ly" || host == "ow.ly" || host == "rebrand.ly" ||
                host == "cutt.ly" || host == "shorturl.at" || host == "git.io" ||
                host == "qrco.de" || host == "goo.gl"
            ) {
                return true
            }

            false
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Identifies whether a URL uses an opaque shortener service where
     * tracking identifiers may be encapsulated within the slug itself.
     */
    fun isOpaqueShortener(url: String): Boolean {
        return try {
            val uri = Uri.parse(url)
            val host = uri.host?.lowercase().orEmpty()
            val path = uri.path.orEmpty()
            if (path.length <= 1) return false

            if (isRedditHost(host) && REDDIT_OPAQUE_SHARE_PATH_REGEX.matches(path)) {
                return true
            }

            host == "bit.ly" || host == "tinyurl.com" || host == "t.ly" ||
            host == "is.gd" || host == "v.gd" || host == "rb.gy" ||
            host == "buff.ly" || host == "ow.ly" || host == "rebrand.ly" ||
            host == "cutt.ly" || host == "shorturl.at" || host == "git.io" ||
            host == "qrco.de" || host == "goo.gl" || host == "t.co" ||
            host == "lnkd.in" || host == "youtu.be" || host == "spotify.link" ||
            host == "spoti.fi" || host == "redd.it" || host == "pin.it" ||
            host == "vt.tiktok.com" || host == "vm.tiktok.com" ||
            host == "fb.me" || host == "fb.watch" || host == "m.me" ||
            host == "a.co" || host == "amzn.to"
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Extracts a canonical destination URL from an HTML response body when an opaque share endpoint
     * (such as Reddit /r/<sub>/s/<id>) returns HTTP 200 with a canonical link, og:url, or meta refresh
     * pointing to the full /comments/<postId>/<title_slug>/ permalink.
     */
    internal fun extractCanonicalFromHtmlBody(currentUrl: String, htmlBody: String): String? {
        if (htmlBody.isBlank()) return null
        val candidates = listOfNotNull(
            HTML_CANONICAL_LINK_REGEX.find(htmlBody)?.groupValues?.getOrNull(1),
            HTML_CANONICAL_HREF_FIRST_REGEX.find(htmlBody)?.groupValues?.getOrNull(1),
            HTML_OG_URL_REGEX.find(htmlBody)?.groupValues?.getOrNull(1),
            HTML_META_REFRESH_REGEX.find(htmlBody)?.groupValues?.getOrNull(1)
        )
        for (raw in candidates) {
            val unescaped = raw.trim()
                .replace("&amp;", "&")
            if (unescaped.isNotEmpty() &&
                !unescaped.equals(currentUrl, ignoreCase = true) &&
                !isRedditOpaqueShareLink(unescaped)
            ) {
                return unescaped
            }
        }
        return null
    }

    /**
     * Fetches a clean, tracker-free Amazon product page (https://<host>/dp/<ASIN> with zero query params)
     * and extracts a readable, URL-safe product name slug from `<link rel="canonical">`, `og:url`,
     * `#productTitle`, or `<title>`. Enforces SSRF protection, bounded 128 KB reads, and CAPTCHA/bot rejection.
     */
    suspend fun fetchAmazonProductSlug(canonicalProductUrl: String): String? = withContext(Dispatchers.IO) {
        val parsed = try {
            Uri.parse(canonicalProductUrl.trim())
        } catch (_: Exception) {
            return@withContext null
        }
        val host = UrlSecurityValidator.extractHost(canonicalProductUrl).ifEmpty { parsed.host?.lowercase().orEmpty() }
        val asin = LinkCleaner.extractAmazonAsin(parsed.path) ?: return@withContext null
        if (!LinkCleaner.isAmazonHost(host) || host == "a.co") return@withContext null

        // Always request the bare canonical HTTPS product page with ZERO query parameters
        var currentUrl = "https://$host/dp/$asin"
        var redirects = 0

        try {
            while (redirects <= 2) {
                val blockReason = UrlSecurityValidator.validateRedirectTarget(currentUrl)
                if (blockReason != null) {
                    NetworkTraceRecorder.record(
                        category = "AMAZON_TITLE",
                        method = "GUARD",
                        url = currentUrl,
                        note = "blocked: $blockReason"
                    )
                    return@withContext null
                }

                val request = Request.Builder()
                    .url(currentUrl)
                    .header("User-Agent", USER_AGENT)
                    .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                    .header("Accept-Language", "en-US,en;q=0.9")
                    .get()
                    .build()

                val startMs = System.currentTimeMillis()
                client.newCall(request).execute().use { response ->
                    val durationMs = System.currentTimeMillis() - startMs
                    val code = response.code
                    val contentType = response.header("Content-Type")
                    val location = response.header("Location")

                    if (code in 300..399 && !location.isNullOrBlank()) {
                        val nextUrl = resolveRedirectLocation(currentUrl, location.trim())
                        val nextHost = UrlSecurityValidator.extractHost(nextUrl)
                        NetworkTraceRecorder.record(
                            category = "AMAZON_TITLE",
                            method = "GET",
                            url = currentUrl,
                            statusCode = code,
                            durationMs = durationMs,
                            contentType = contentType,
                            locationHeader = nextUrl,
                            note = "redirect hop"
                        )
                        if (!LinkCleaner.isAmazonHost(nextHost)) {
                            return@withContext null
                        }
                        // Check if the redirect Location URL itself already contains a product slug!
                        val locationUri = try { Uri.parse(nextUrl) } catch (_: Exception) { null }
                        val locationSlug = locationUri?.path?.let { LinkCleaner.extractAmazonExistingSlug(it) }
                        if (!locationSlug.isNullOrBlank()) {
                            return@withContext locationSlug
                        }
                        currentUrl = nextUrl
                        redirects++
                    } else if (code == 200) {
                        val htmlSnippet = try {
                            response.body?.source()?.let { source ->
                                source.request(128 * 1024L)
                                source.buffer.clone().readString(
                                    minOf(source.buffer.size, 128 * 1024L),
                                    StandardCharsets.UTF_8
                                )
                            }.orEmpty()
                        } catch (_: Exception) {
                            ""
                        }
                        val extracted = extractAmazonProductSlugFromHtml(htmlSnippet, asin)
                        NetworkTraceRecorder.record(
                            category = "AMAZON_TITLE",
                            method = "GET",
                            url = currentUrl,
                            statusCode = code,
                            durationMs = durationMs,
                            responseBytes = htmlSnippet.toByteArray(StandardCharsets.UTF_8).size,
                            contentType = contentType,
                            note = if (extracted != null) "slug=$extracted" else "no usable product slug"
                        )
                        return@withContext extracted
                    } else {
                        NetworkTraceRecorder.record(
                            category = "AMAZON_TITLE",
                            method = "GET",
                            url = currentUrl,
                            statusCode = code,
                            durationMs = durationMs,
                            contentType = contentType,
                            note = "non-200 status"
                        )
                        return@withContext null
                    }
                }
            }
        } catch (e: Exception) {
            NetworkTraceRecorder.record(
                category = "AMAZON_TITLE",
                method = "GET",
                url = currentUrl,
                note = "error: ${e.javaClass.simpleName}: ${e.message}"
            )
        }
        null
    }

    /**
     * Extracts and normalizes an Amazon product slug from an HTML document snippet.
     * Prefers Amazon's own canonical URL slug, falls back to `#productTitle` / `og:title` / `<title>`,
     * and strictly rejects CAPTCHA or error boilerplate pages.
     */
    internal fun extractAmazonProductSlugFromHtml(htmlBody: String, expectedAsin: String? = null): String? {
        if (htmlBody.isBlank()) return null
        val lowerHtml = htmlBody.lowercase()
        if (AMAZON_BOT_CHALLENGE_MARKERS.any { lowerHtml.contains(it) }) {
            return null
        }

        // Priority 1: Amazon's own <link rel="canonical"> or og:url containing /<Slug>/dp/<ASIN>
        val urlCandidates = listOfNotNull(
            HTML_CANONICAL_LINK_REGEX.find(htmlBody)?.groupValues?.getOrNull(1),
            HTML_CANONICAL_HREF_FIRST_REGEX.find(htmlBody)?.groupValues?.getOrNull(1),
            HTML_OG_URL_REGEX.find(htmlBody)?.groupValues?.getOrNull(1)
        )
        for (rawUrl in urlCandidates) {
            val unescaped = rawUrl.trim().replace("&amp;", "&")
            val uri = try { Uri.parse(unescaped) } catch (_: Exception) { null } ?: continue
            val host = UrlSecurityValidator.extractHost(unescaped).ifEmpty { uri.host?.lowercase().orEmpty() }
            if (!LinkCleaner.isAmazonHost(host)) continue
            val foundAsin = LinkCleaner.extractAmazonAsin(uri.path)
            if (expectedAsin != null && foundAsin != null && !foundAsin.equals(expectedAsin, ignoreCase = true)) {
                continue
            }
            val canonicalSlug = LinkCleaner.extractAmazonExistingSlug(uri.path)
            if (!canonicalSlug.isNullOrBlank()) {
                return canonicalSlug
            }
        }

        // Priority 2: Product title from #productTitle, og:title, meta[name=title], or <title>
        val titleCandidates = listOfNotNull(
            HTML_AMAZON_PRODUCT_TITLE_SPAN_REGEX.find(htmlBody)?.groupValues?.getOrNull(1),
            HTML_OG_TITLE_REGEX.find(htmlBody)?.groupValues?.getOrNull(1),
            HTML_OG_TITLE_CONTENT_FIRST_REGEX.find(htmlBody)?.groupValues?.getOrNull(1),
            HTML_META_TITLE_REGEX.find(htmlBody)?.groupValues?.getOrNull(1),
            HTML_META_TITLE_CONTENT_FIRST_REGEX.find(htmlBody)?.groupValues?.getOrNull(1),
            HTML_TITLE_TAG_REGEX.find(htmlBody)?.groupValues?.getOrNull(1)
        )

        for (rawTitle in titleCandidates) {
            val slug = slugifyAmazonPageTitle(rawTitle)
            if (!slug.isNullOrBlank()) {
                return slug
            }
        }
        return null
    }

    internal fun slugifyAmazonPageTitle(rawTitle: String): String? {
        val decoded = decodeHtmlEntities(rawTitle)
            .replace(Regex("\\s+"), " ")
            .trim()
        if (decoded.isBlank()) return null
        if (decoded.lowercase() in AMAZON_REJECTED_TITLES) return null

        var cleaned = decoded
            .replace(AMAZON_TITLE_LEADING_SITE_REGEX, "")
            .replace(AMAZON_TITLE_TRAILING_SITE_REGEX, "")
            .trim()

        // Strip trailing department suffix like " : Electronics" or " : Home & Kitchen"
        val deptIndex = cleaned.lastIndexOf(" : ")
        if (deptIndex >= 8) {
            cleaned = cleaned.substring(0, deptIndex).trim()
        }

        if (cleaned.isBlank() || cleaned.lowercase() in AMAZON_REJECTED_TITLES) return null
        if (cleaned.lowercase().startsWith("amazon.") && cleaned.length <= 20) return null

        return LinkCleaner.normalizeAmazonProductSlug(cleaned)
    }

    private fun decodeHtmlEntities(text: String): String {
        return text
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&#x27;", "'")
            .replace("&apos;", "'")
            .replace("&nbsp;", " ")
            .replace("&ndash;", "-")
            .replace("&mdash;", "-")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
    }

    /**
     * Expands a short link by following HTTP 301/302 redirects up to maxRedirects,
     * enforcing SSRF and scheme security checks at every hop.
     */
    suspend fun expandUrl(url: String, maxRedirects: Int = 6): String {
        return expandUrlDetailed(url, maxRedirects).finalUrl
    }

    suspend fun expandUrlDetailed(url: String, maxRedirects: Int = 6): DetailedExpansion = withContext(Dispatchers.IO) {
        val trimmed = url.trim()
        val hops = mutableListOf<RedirectHop>()
        hops.add(
            RedirectHop(
                step = 1,
                url = trimmed,
                host = UrlSecurityValidator.extractHost(trimmed),
                mechanism = "Original"
            )
        )

        val offlineResult = unwrapOfflineRedirectsDetailed(trimmed)
        val offline = offlineResult.url
        val isOpaque = isOpaqueShortener(trimmed)

        if (offline != trimmed) {
            hops.add(
                RedirectHop(
                    step = hops.size + 1,
                    url = offline,
                    host = UrlSecurityValidator.extractHost(offline),
                    mechanism = offlineResult.mechanism ?: "Offline Shim"
                )
            )
        }

        if (offlineResult.blockedReason != null) {
            return@withContext DetailedExpansion(
                finalUrl = offline,
                wasRedirected = false,
                isOpaqueShortener = isOpaque,
                failedToRedirect = true,
                blockedReason = offlineResult.blockedReason,
                hops = hops
            )
        }

        val initialBlockReason = UrlSecurityValidator.validateRedirectTarget(offline)
        if (initialBlockReason != null) {
            return@withContext DetailedExpansion(
                finalUrl = offline,
                wasRedirected = false,
                isOpaqueShortener = isOpaque,
                failedToRedirect = true,
                blockedReason = initialBlockReason,
                hops = hops
            )
        }

        if (!shouldExpand(offline)) {
            return@withContext DetailedExpansion(
                finalUrl = offline,
                wasRedirected = offline != trimmed,
                isOpaqueShortener = isOpaque,
                failedToRedirect = false,
                blockedReason = null,
                hops = if (hops.size > 1) hops else emptyList()
            )
        }

        var currentUrl = offline
        var redirectCount = 0
        var blockedReason: String? = null

        try {
            while (redirectCount < maxRedirects) {
                val hopBlockReason = UrlSecurityValidator.validateRedirectTarget(currentUrl)
                if (hopBlockReason != null) {
                    blockedReason = hopBlockReason
                    break
                }

                val request = Request.Builder()
                    .url(currentUrl)
                    .header("User-Agent", USER_AGENT)
                    .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                    .get()
                    .build()

                val hopStartMs = System.currentTimeMillis()
                client.newCall(request).execute().use { response ->
                    val hopDurationMs = System.currentTimeMillis() - hopStartMs
                    val code = response.code
                    val contentType = response.header("Content-Type")
                    val location = response.header("Location")
                    if (code in 300..399) {
                        NetworkTraceRecorder.record(
                            category = "EXPAND",
                            method = "GET",
                            url = currentUrl,
                            statusCode = code,
                            durationMs = hopDurationMs,
                            contentType = contentType,
                            locationHeader = location,
                            note = if (location.isNullOrBlank()) "redirect without Location header" else "redirect hop"
                        )
                        if (!location.isNullOrBlank()) {
                            val rawCandidateUrl = resolveRedirectLocation(currentUrl, location.trim())
                            val candidateUrl = if (FacebookWebViewExpander.isFacebookNativeAppDeepLink(rawCandidateUrl)) {
                                FacebookWebViewExpander.extractPermalinkFromFacebookDeepLink(
                                    rawCandidateUrl,
                                    preserveQuery = true
                                ) ?: rawCandidateUrl
                            } else {
                                rawCandidateUrl
                            }
                            val candidateBlockReason = UrlSecurityValidator.validateRedirectTarget(candidateUrl)
                            if (candidateBlockReason != null) {
                                blockedReason = candidateBlockReason
                                NetworkTraceRecorder.record(
                                    category = "EXPAND",
                                    method = "GUARD",
                                    url = candidateUrl,
                                    statusCode = null,
                                    durationMs = 0L,
                                    note = "blocked: $candidateBlockReason"
                                )
                                return@withContext DetailedExpansion(
                                    finalUrl = currentUrl,
                                    wasRedirected = currentUrl != trimmed,
                                    isOpaqueShortener = isOpaque,
                                    failedToRedirect = true,
                                    blockedReason = candidateBlockReason,
                                    hops = if (hops.size > 1) hops else emptyList()
                                )
                            }
                            currentUrl = candidateUrl
                            redirectCount++
                            hops.add(
                                RedirectHop(
                                    step = hops.size + 1,
                                    url = currentUrl,
                                    host = UrlSecurityValidator.extractHost(currentUrl),
                                    mechanism = if (candidateUrl != rawCandidateUrl) "Meta Native Deep-Link Decode" else "HTTP $code"
                                )
                            )
                        } else {
                            return@withContext DetailedExpansion(
                                finalUrl = currentUrl,
                                wasRedirected = currentUrl != trimmed,
                                isOpaqueShortener = isOpaque,
                                failedToRedirect = currentUrl == trimmed,
                                blockedReason = null,
                                hops = if (hops.size > 1) hops else emptyList()
                            )
                        }
                    } else if (code == 200 && isRedditOpaqueShareLink(currentUrl)) {
                        val htmlSnippet = try {
                            response.body?.source()?.let { source ->
                                source.request(64 * 1024L)
                                source.buffer.clone().readString(
                                    minOf(source.buffer.size, 64 * 1024L),
                                    StandardCharsets.UTF_8
                                )
                            }.orEmpty()
                        } catch (_: Exception) {
                            ""
                        }
                        val extractedCanonical = extractCanonicalFromHtmlBody(currentUrl, htmlSnippet)
                        NetworkTraceRecorder.record(
                            category = "EXPAND",
                            method = "GET",
                            url = currentUrl,
                            statusCode = code,
                            durationMs = hopDurationMs,
                            responseBytes = htmlSnippet.toByteArray(StandardCharsets.UTF_8).size,
                            contentType = contentType,
                            locationHeader = extractedCanonical,
                            note = if (!extractedCanonical.isNullOrBlank()) "reddit canonical extracted" else "reddit 200 without canonical"
                        )
                        if (!extractedCanonical.isNullOrBlank()) {
                            val candidateBlockReason = UrlSecurityValidator.validateRedirectTarget(extractedCanonical)
                            if (candidateBlockReason != null) {
                                blockedReason = candidateBlockReason
                                return@withContext DetailedExpansion(
                                    finalUrl = currentUrl,
                                    wasRedirected = currentUrl != trimmed,
                                    isOpaqueShortener = isOpaque,
                                    failedToRedirect = true,
                                    blockedReason = candidateBlockReason,
                                    hops = if (hops.size > 1) hops else emptyList()
                                )
                            }
                            currentUrl = extractedCanonical
                            redirectCount++
                            hops.add(
                                RedirectHop(
                                    step = hops.size + 1,
                                    url = currentUrl,
                                    host = UrlSecurityValidator.extractHost(currentUrl),
                                    mechanism = "Reddit Canonical Permalink"
                                )
                            )
                            return@withContext DetailedExpansion(
                                finalUrl = currentUrl,
                                wasRedirected = currentUrl != trimmed,
                                isOpaqueShortener = isOpaque,
                                failedToRedirect = false,
                                blockedReason = null,
                                hops = if (hops.size > 1) hops else emptyList()
                            )
                        }
                        return@withContext DetailedExpansion(
                            finalUrl = currentUrl,
                            wasRedirected = currentUrl != trimmed,
                            isOpaqueShortener = isOpaque,
                            failedToRedirect = currentUrl == trimmed,
                            blockedReason = null,
                            hops = if (hops.size > 1) hops else emptyList()
                        )
                    } else {
                        NetworkTraceRecorder.record(
                            category = "EXPAND",
                            method = "GET",
                            url = currentUrl,
                            statusCode = code,
                            durationMs = hopDurationMs,
                            contentType = contentType,
                            note = "terminal response"
                        )
                        return@withContext DetailedExpansion(
                            finalUrl = currentUrl,
                            wasRedirected = currentUrl != trimmed,
                            isOpaqueShortener = isOpaque,
                            failedToRedirect = currentUrl == trimmed,
                            blockedReason = null,
                            hops = if (hops.size > 1) hops else emptyList()
                        )
                    }
                }
            }
        } catch (e: SecurityException) {
            blockedReason = e.message ?: "Blocked unsafe network redirect."
            NetworkTraceRecorder.record(
                category = "EXPAND",
                method = "GET",
                url = currentUrl,
                note = "blocked: $blockedReason"
            )
        } catch (e: java.net.UnknownHostException) {
            if (e.message?.contains("Blocked") == true) {
                blockedReason = e.message
            }
            NetworkTraceRecorder.record(
                category = "EXPAND",
                method = "GET",
                url = currentUrl,
                note = "error: ${e.javaClass.simpleName}: ${e.message}"
            )
        } catch (e: Exception) {
            NetworkTraceRecorder.record(
                category = "EXPAND",
                method = "GET",
                url = currentUrl,
                note = "error: ${e.javaClass.simpleName}: ${e.message}"
            )
        }

        val wasRedirected = currentUrl != trimmed
        DetailedExpansion(
            finalUrl = currentUrl,
            wasRedirected = wasRedirected,
            isOpaqueShortener = isOpaque,
            failedToRedirect = !wasRedirected || blockedReason != null,
            blockedReason = blockedReason,
            hops = if (hops.size > 1) hops else emptyList()
        )
    }

    internal fun resolveRedirectLocation(baseUrl: String, location: String): String {
        return try {
            val nextUri = Uri.parse(location)
            if (nextUri.isAbsolute) {
                location
            } else {
                val resolved = URI(baseUrl).resolve(location).toString()
                resolved
            }
        } catch (_: Exception) {
            val baseUri = Uri.parse(baseUrl)
            val scheme = baseUri.scheme ?: "https"
            val host = baseUri.host ?: ""
            if (location.startsWith("/")) {
                "$scheme://$host$location"
            } else {
                "$scheme://$host/$location"
            }
        }
    }

    /**
     * Handles link shims and AMP cache wrappers that can be unwrapped instantly without network
     * (e.g. l.facebook.com/l.php?u=..., google.com/url?q=..., *.cdn.ampproject.org/v/s/...),
     * while validating that the unwrapped target is a safe public HTTP/HTTPS URL.
     */
    fun unwrapOfflineRedirects(url: String): String {
        return unwrapOfflineRedirectsDetailed(url).url
    }

    fun unwrapOfflineRedirectsDetailed(url: String): OfflineUnwrapResult {
        try {
            val trimmed = url.trim()

            // 0. Facebook Native Deep-Link Unwrap (fb://native_post/<base64>, fb://facewebmodal/..., intent://...)
            if (FacebookWebViewExpander.isFacebookNativeAppDeepLink(trimmed)) {
                val decodedFb = FacebookWebViewExpander.extractPermalinkFromFacebookDeepLink(
                    trimmed,
                    preserveQuery = true
                )
                if (decodedFb != null) {
                    return OfflineUnwrapResult(url = decodedFb, mechanism = "Meta Native Deep-Link Decode")
                }
            }

            // 1. Google AMP Project CDN Wrapper (*.cdn.ampproject.org/v/s/<target>)
            val ampCdnMatch = AMP_CDN_REGEX.matchEntire(trimmed)
            if (ampCdnMatch != null) {
                val isHttps = !ampCdnMatch.groupValues[1].isNullOrEmpty()
                val rest = ampCdnMatch.groupValues[2]
                if (rest.isNotBlank()) {
                    val candidate = (if (isHttps) "https://" else "http://") + rest
                    val blockReason = UrlSecurityValidator.validateRedirectTarget(candidate)
                    return if (blockReason == null) {
                        OfflineUnwrapResult(url = candidate, mechanism = "AMP Cache Unwrap")
                    } else {
                        OfflineUnwrapResult(url = trimmed, blockedReason = blockReason)
                    }
                }
            }

            val uri = Uri.parse(trimmed)
            val host = uri.host?.lowercase().orEmpty()
            val path = uri.path.orEmpty()

            // 2. Google AMP Viewer Path (www.google.com/amp/s/<target>)
            if (host.contains("google.") && path.lowercase().startsWith("/amp/")) {
                val googleAmpMatch = GOOGLE_AMP_PATH_REGEX.matchEntire(path)
                if (googleAmpMatch != null) {
                    val isHttps = !googleAmpMatch.groupValues[1].isNullOrEmpty()
                    val restPath = googleAmpMatch.groupValues[2]
                    val querySuffix = uri.encodedQuery?.let { "?$it" }.orEmpty()
                    val candidate = (if (isHttps) "https://" else "http://") + restPath + querySuffix
                    val blockReason = UrlSecurityValidator.validateRedirectTarget(candidate)
                    return if (blockReason == null) {
                        OfflineUnwrapResult(url = candidate, mechanism = "AMP Viewer Unwrap")
                    } else {
                        OfflineUnwrapResult(url = trimmed, blockedReason = blockReason)
                    }
                }
            }

            // 3. Facebook link shim
            if ((host == "l.facebook.com" || host == "lm.facebook.com" || host.contains("facebook.com")) &&
                path.contains("/l.php")
            ) {
                val u = uri.getQueryParameter("u")
                if (!u.isNullOrBlank()) {
                    val decoded = URLDecoder.decode(u, StandardCharsets.UTF_8.name()).trim()
                    val blockReason = UrlSecurityValidator.validateRedirectTarget(decoded)
                    return if (blockReason == null) {
                        OfflineUnwrapResult(url = decoded, mechanism = "Facebook Shim Unwrap")
                    } else {
                        OfflineUnwrapResult(url = trimmed, blockedReason = blockReason)
                    }
                }
            }

            // 4. Google redirect
            if (host.contains("google.") && path.contains("/url")) {
                val q = uri.getQueryParameter("q") ?: uri.getQueryParameter("url")
                if (!q.isNullOrBlank()) {
                    val decoded = URLDecoder.decode(q, StandardCharsets.UTF_8.name()).trim()
                    val blockReason = UrlSecurityValidator.validateRedirectTarget(decoded)
                    return if (blockReason == null) {
                        OfflineUnwrapResult(url = decoded, mechanism = "Google Shim Unwrap")
                    } else {
                        OfflineUnwrapResult(url = trimmed, blockedReason = blockReason)
                    }
                }
            }

            // 5. Reddit outbound
            if (host.contains("out.reddit.com")) {
                val target = uri.getQueryParameter("url")
                if (!target.isNullOrBlank()) {
                    val decoded = URLDecoder.decode(target, StandardCharsets.UTF_8.name()).trim()
                    val blockReason = UrlSecurityValidator.validateRedirectTarget(decoded)
                    return if (blockReason == null) {
                        OfflineUnwrapResult(url = decoded, mechanism = "Reddit Shim Unwrap")
                    } else {
                        OfflineUnwrapResult(url = trimmed, blockedReason = blockReason)
                    }
                }
            }
        } catch (_: Exception) {
            // Keep original
        }
        return OfflineUnwrapResult(url = url)
    }
}
