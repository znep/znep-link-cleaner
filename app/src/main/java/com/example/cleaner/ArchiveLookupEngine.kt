package com.example.cleaner

import com.example.model.ArchiveCandidate
import com.example.model.ArchiveCheckDetails
import com.example.model.ArchiveProvider
import com.example.model.ArchiveValidationStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit

/**
 * Trust-ordered archival link discovery & two-stage validation engine:
 *  #1 Wayback Machine (Internet Archive) — CDX JSON / Availability API + `id_` raw HTML check
 *  #2 Perma.cc (Harvard Law Library)     — Public JSON API + snapshot HTML check
 *  #3 Archive.today (archive.ph)         — `/newest/` lookup across mirrors + canonical query-free retry
 *  #4 Ghostarchive (ghostarchive.org)    — Search extraction + snapshot HTML check
 *
 * Records every request/response in [NetworkTraceRecorder] and attaches per-provider
 * [ArchiveCheckDetails] + concise [ArchiveCandidate.shortStatusLabel] for transparent debugging.
 */
object ArchiveLookupEngine {

    private const val MAX_STAGE1_HTML_BYTES = 96 * 1024L
    // Archive.today snapshots frequently embed 150-350 KB of inline <style> CSS in <head> before <body>
    private const val MAX_STAGE2_HTML_BYTES = 512 * 1024L

    // Editorial prose thresholds (measured ONLY on non-boilerplate <p> paragraphs after stripping nav/footer chrome)
    private const val MIN_WORDS_PER_EDITORIAL_PARAGRAPH = 15
    private const val MIN_EDITORIAL_PARAGRAPHS_FULL = 4
    private const val MIN_EDITORIAL_WORDS_FULL = 250
    private const val MIN_EDITORIAL_PARAGRAPHS_WHEN_JSONLD_LOCKED = 6
    private const val MIN_EDITORIAL_WORDS_WHEN_JSONLD_LOCKED = 380
    private const val MIN_EDITORIAL_PARAGRAPHS_WHEN_SOFT_CTA = 8
    private const val MIN_EDITORIAL_WORDS_WHEN_SOFT_CTA = 450
    private const val MIN_EDITORIAL_WORDS_UNVERIFIED = 100

    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"

    private val NON_CONTENT_BLOCK_REGEX = Regex(
        """<(script|style|noscript|svg|template|iframe|nav|header|footer|aside|form|menu|dialog|select)[^>]*>.*?</\1>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val HTML_COMMENT_REGEX = Regex("""<!--.*?-->""", RegexOption.DOT_MATCHES_ALL)
    private val PARAGRAPH_TAG_REGEX = Regex(
        """<p(?:\s[^>]*)?>(.*?)</p>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val HTML_TAG_REGEX = Regex("""<[^>]+>""")
    private val WORD_REGEX = Regex("""[A-Za-z]{2,}""")
    private val CURRENCY_PRICE_REGEX = Regex("""[$£€]\s?\d+(?:\.\d{1,2})?""")

    private val JSON_LD_NOT_FREE_REGEX = Regex(
        """"isAccessibleForFree"\s*:\s*(?:false|"false"|'false')""",
        RegexOption.IGNORE_CASE
    )

    internal const val ARCHIVE_CONNECT_TIMEOUT_SECONDS = 8L
    internal const val ARCHIVE_READ_TIMEOUT_SECONDS = 15L
    internal const val ARCHIVE_CALL_TIMEOUT_SECONDS = 22L

    private const val MAX_WEAK_CAPTCHA_INTERSTITIAL_CHARS = 100_000
    private const val MIN_PROSE_PARAGRAPHS_TO_DISPROVE_CAPTCHA = 3
    private const val MIN_PROSE_WORDS_TO_DISPROVE_CAPTCHA = 150

    /**
     * Strong bot-interstitial markers emitted by dedicated challenge screens (Cloudflare, DDoS-Guard,
     * perimeter security walls). Still disproved if the HTML contains full editorial article prose.
     */
    private val HARD_CAPTCHA_INTERSTITIAL_MARKERS = listOf(
        "cf-challenge",
        "challenge-platform",
        "<title>just a moment",
        "attention required! | cloudflare",
        "please complete the security check",
        "verify you are human",
        "checking your browser before accessing",
        "please stand by, while we are checking your browser",
        "ddos-guard"
    )

    /**
     * Weak/embedded CAPTCHA widget or phrasing tokens that legitimately appear in comment forms,
     * newsletters, or login modals on real publisher pages. Only treated as a CAPTCHA gate on
     * compact interstitial pages without editorial prose or article schema metadata.
     */
    private val WEAK_CAPTCHA_WIDGET_MARKERS = listOf(
        "g-recaptcha",
        "hcaptcha",
        "one more step",
        "too many requests",
        "just a moment...",
        "captcha-delivery"
    )

    private val NON_HTML_CONTENT_TYPE_MARKERS = listOf(
        "application/json",
        "text/json",
        "+json",
        "application/xml",
        "text/xml",
        "application/rss+xml",
        "application/atom+xml",
        "application/javascript",
        "text/javascript",
        "text/css"
    )

    private val ARTICLE_METADATA_MARKERS = listOf(
        "\"@type\":\"newsarticle\"",
        "\"@type\": \"newsarticle\"",
        "\"@type\":\"article\"",
        "\"@type\": \"article\"",
        "\"@type\":\"blogposting\"",
        "\"@type\": \"blogposting\"",
        "property=\"og:type\" content=\"article\"",
        "property='og:type' content='article'",
        "content=\"article\" property=\"og:type\"",
        "content='article' property='og:type'"
    )

    private val CHALLENGE_TITLE_KEYWORDS = listOf(
        "captcha",
        "just a moment",
        "attention required",
        "security check",
        "are you a robot",
        "verify you are human",
        "access denied",
        "one more step",
        "too many requests",
        "archive.ph",
        "archive.today",
        "archive.is"
    )

    private val HTML_TITLE_EXTRACT_REGEX = Regex(
        """<title[^>]*>(.*?)</title>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )

    /**
     * Strict DOM barrier containers that publishers (e.g., Financial Times Origami `o-barrier`,
     * `barrier-grid`) render when replacing the article body with a hard paywall screen.
     */
    private val STRICT_BARRIER_DOM_MARKERS = listOf(
        "o-barrier",
        "barrier-grid",
        "data-trackable=\"barrier\"",
        "data-trackable='barrier'",
        "paywall-barrier",
        "ft-barrier",
        "subscribe-barrier",
        "id=\"barrier",
        "class=\"barrier",
        "snippet--paywall",
        "regwall-container",
        "paywall-wall",
        "piano-paywall"
    )

    /**
     * Soft/residual DOM gateway markers (such as NYT's `gateway-content` wrapper div, which may remain
     * empty or hidden in unlocked archive.today snapshots alongside full article prose).
     */
    private val SOFT_GATEWAY_DOM_MARKERS = listOf(
        "gateway-content"
    )

    private val ARCHIVE_PAYWALL_BLOCK_MARKERS = listOf(
        "subscribe to unlock",
        "try unlimited access",
        "subscribe to read",
        "subscribe to continue reading",
        "keep reading with a subscription",
        "this article is for subscribers",
        "unlock this article",
        "you have reached your article limit",
        "you've reached your limit of free articles",
        "create a free account to continue",
        "already a subscriber? sign in",
        "log in to continue reading",
        "to continue reading this article",
        "become a subscriber to read",
        "explore our subscription offers",
        "choose your subscription"
    )

    private val PRICING_TIER_BOILERPLATE_PAIR = "standard digital" to "premium digital"

    private val PARAGRAPH_BOILERPLATE_PHRASES = listOf(
        "subscribe",
        "subscription",
        "unlimited access",
        "per month",
        "per week",
        "per year",
        "billed annually",
        "cancel anytime",
        "already a subscriber",
        "sign in",
        "log in",
        "cookie",
        "privacy policy",
        "terms of service",
        "terms & conditions",
        "all rights reserved",
        "standard digital",
        "premium digital",
        "manage cookies",
        "accept all",
        "copyright ©",
        "© the financial times"
    )

    private val GHOSTARCHIVE_RESULT_REGEX = Regex(
        """href\s*=\s*["'](https?://ghostarchive\.org/archive/[A-Za-z0-9_-]+|/archive/[A-Za-z0-9_-]+)["']""",
        RegexOption.IGNORE_CASE
    )

    private val ARCHIVE_TODAY_ALLOWED_HOSTS = setOf(
        "archive.today", "archive.ph", "archive.is", "archive.md", "archive.li", "archive.vn", "archive.fo"
    )

    private val CONTENT_IDENTIFYING_QUERY_KEYS = setOf(
        "id", "v", "p", "article", "story", "story_fbid", "fbid", "q", "query", "s", "page", "post", "item"
    )

    data class ContentHeuristicResult(
        val status: ArchiveValidationStatus,
        val wordCount: Int,
        val extractedTitle: String?,
        val detail: String,
        val editorialParagraphCount: Int = 0,
        val detectedFlags: List<String> = emptyList(),
        val wasTruncated: Boolean = false
    )

    data class WaybackCapture(
        val timestamp: String,
        val originalUrl: String,
        val byteLength: Long,
        val digest: String = ""
    ) {
        val viewerUrl: String
            get() = "https://web.archive.org/web/$timestamp/$originalUrl"
        val rawHtmlUrl: String
            get() = "https://web.archive.org/web/${timestamp}id_/$originalUrl"
        val formattedDate: String
            get() = formatWaybackTimestamp(timestamp)
    }

    data class PermaCapture(
        val guid: String,
        val archiveUrl: String,
        val createdAtDisplay: String?,
        val title: String?
    )

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(UrlSecurityValidator.SafePublicDns)
            .connectTimeout(ARCHIVE_CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(ARCHIVE_READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .callTimeout(ARCHIVE_CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

    internal fun configuredTimeoutsMs(): Triple<Int, Int, Int> =
        Triple(client.connectTimeoutMillis, client.readTimeoutMillis, client.callTimeoutMillis)

    /**
     * If [url] has a query string and a non-trivial path (not a query-keyed endpoint like `?id=` or `/watch?v=`),
     * returns the canonical query-stripped URL for primary archive lookup; otherwise null.
     */
    internal fun buildQueryStrippedFallback(url: String): String? {
        return try {
            val uri = URI(url.trim())
            val rawQuery = uri.rawQuery
            if (rawQuery.isNullOrBlank()) return null

            val path = uri.rawPath.orEmpty()
            if (path.isBlank() || path == "/") return null

            val queryKeys = rawQuery.split('&')
                .mapNotNull { part -> part.substringBefore('=').trim().lowercase().ifBlank { null } }
            if (queryKeys.any { it in CONTENT_IDENTIFYING_QUERY_KEYS }) {
                return null
            }

            val stripped = URI(uri.scheme, uri.authority, uri.path, null, null).toString()
            if (stripped != url.trim() && UrlSecurityValidator.isSafeHttpUrl(stripped)) stripped else null
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Returns archive query order prioritizing the canonical query-stripped URL first when
     * non-identifying query parameters (such as `?st=...` share tokens) are present, falling
     * back to the original query-bearing URL only on a clean miss.
     */
    internal fun buildArchiveQueryOrder(url: String): List<String> {
        val trimmed = url.trim()
        val canonical = buildQueryStrippedFallback(trimmed)
        return if (canonical != null && canonical != trimmed) {
            listOf(canonical, trimmed)
        } else {
            listOf(trimmed)
        }
    }

    /**
     * Queries all 4 curated archive services concurrently, invoking [onProviderUpdate] as each
     * provider resolves, and returns the completed list sorted strictly by [ArchiveProvider.trustRank].
     */
    suspend fun lookupAllArchives(
        cleanedUrl: String,
        onProviderUpdate: (ArchiveCandidate) -> Unit = {}
    ): List<ArchiveCandidate> = withContext(Dispatchers.IO) {
        val trimmed = cleanedUrl.trim()
        if (UrlSecurityValidator.validateRedirectTarget(trimmed) != null) {
            return@withContext ArchiveProvider.entries.map { provider ->
                ArchiveCandidate(
                    provider = provider,
                    archiveUrl = "",
                    validationStatus = ArchiveValidationStatus.ERROR,
                    statusDetail = "Blocked unsafe or non-public URL",
                    shortStatusLabel = "BLOCKED URL",
                    checkDetails = ArchiveCheckDetails(
                        queriedUrl = trimmed,
                        decisionSummary = "Blocked by SSRF / URI scheme security guard before making any network request"
                    )
                )
            }
        }

        coroutineScope {
            val tasks = listOf(
                async { lookupWaybackMachine(trimmed).also(onProviderUpdate) },
                async { lookupPermaCc(trimmed).also(onProviderUpdate) },
                async { lookupArchiveToday(trimmed).also(onProviderUpdate) },
                async { lookupGhostarchive(trimmed).also(onProviderUpdate) }
            )
            tasks.awaitAll().sortedBy { it.provider.trustRank }
        }
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // #1 WAYBACK MACHINE (Internet Archive — Tier 1 Institutional Non-Profit)
    // ─────────────────────────────────────────────────────────────────────────────

    private fun lookupWaybackMachine(targetUrl: String): ArchiveCandidate {
        val startMs = System.currentTimeMillis()
        val traces = mutableListOf<NetworkTraceEntry>()
        val category = "ARCHIVE:WAYBACK"
        val queryOrder = buildArchiveQueryOrder(targetUrl)
        val primaryQueryUrl = queryOrder.first()
        val secondaryQueryUrl = queryOrder.getOrNull(1)
        val fallbackSearchUrl = "https://web.archive.org/web/*/$primaryQueryUrl"
        val usedQueryFreeFallback: String? = primaryQueryUrl.takeIf { it != targetUrl }
        var lastHttpCode: Int? = null

        return try {
            fun queryIndex(urlToQuery: String): List<WaybackCapture> {
                val encoded = urlEncode(urlToQuery)
                val cdxUrl = "https://web.archive.org/cdx/search/cdx?url=$encoded&output=json" +
                    "&fl=timestamp,original,statuscode,mimetype,digest,length" +
                    "&filter=statuscode:200&filter=mimetype:text/html&collapse=digest&limit=-5"

                val cdxResp = fetchText(cdxUrl, maxBytes = MAX_STAGE1_HTML_BYTES, traceCategory = category, traces = traces)
                lastHttpCode = cdxResp.code.takeIf { it > 0 } ?: lastHttpCode
                var captures = if (cdxResp.code == 200) parseWaybackCdxCaptures(cdxResp.body) else emptyList()

                if (captures.isEmpty()) {
                    val availUrl = "https://archive.org/wayback/available?url=$encoded"
                    val availResp = fetchText(availUrl, maxBytes = 32 * 1024L, traceCategory = category, traces = traces)
                    lastHttpCode = availResp.code.takeIf { it > 0 } ?: lastHttpCode
                    if (availResp.code == 200) {
                        parseWaybackAvailabilityJson(availResp.body, urlToQuery)?.let {
                            captures = listOf(it)
                        }
                    }
                }
                return captures
            }

            var candidateCaptures = queryIndex(primaryQueryUrl)
            if (candidateCaptures.isEmpty() && secondaryQueryUrl != null) {
                candidateCaptures = queryIndex(secondaryQueryUrl)
            }

            if (candidateCaptures.isEmpty()) {
                val durationMs = System.currentTimeMillis() - startMs
                val codeLabel = lastHttpCode?.let { "HTTP $it · " }.orEmpty()
                return ArchiveCandidate(
                    provider = ArchiveProvider.WAYBACK_MACHINE,
                    archiveUrl = fallbackSearchUrl,
                    validationStatus = ArchiveValidationStatus.NOT_ARCHIVED,
                    statusDetail = "No HTTP 200 HTML capture found in Wayback index",
                    shortStatusLabel = "${codeLabel}0 CAPTURES",
                    checkDetails = ArchiveCheckDetails(
                        queriedUrl = targetUrl,
                        alternateQueryStrippedUrl = usedQueryFreeFallback,
                        durationMs = durationMs,
                        httpStatusCode = lastHttpCode,
                        decisionSummary = "CDX search and Availability API returned 0 HTTP 200 text/html captures.",
                        traceEntries = traces.toList()
                    ),
                    isDirectLookupFallback = true
                )
            }

            // Stage 2: Inspect newest capture first; if paywalled, try 1 earlier distinct-digest capture
            var firstResult: ArchiveCandidate? = null
            for (capture in candidateCaptures.take(2)) {
                val rawHtmlResp = fetchText(
                    url = capture.rawHtmlUrl,
                    maxBytes = MAX_STAGE2_HTML_BYTES,
                    followSafeRedirects = true,
                    traceCategory = category,
                    traces = traces
                )
                lastHttpCode = rawHtmlResp.code.takeIf { it > 0 } ?: lastHttpCode
                val durationMs = System.currentTimeMillis() - startMs

                val evaluated = if (rawHtmlResp.code == 200 && rawHtmlResp.body.isNotBlank()) {
                    val heuristic = evaluateArchivedHtml(rawHtmlResp.body, wasTruncated = rawHtmlResp.wasTruncated)
                    ArchiveCandidate(
                        provider = ArchiveProvider.WAYBACK_MACHINE,
                        archiveUrl = capture.viewerUrl,
                        validationStatus = heuristic.status,
                        capturedAtDisplay = capture.formattedDate,
                        estimatedWordCount = heuristic.wordCount.takeIf { it > 0 },
                        extractedTitle = heuristic.extractedTitle,
                        statusDetail = heuristic.detail,
                        shortStatusLabel = buildShortStatusLabel(heuristic, rawHtmlResp.code),
                        checkDetails = ArchiveCheckDetails(
                            queriedUrl = targetUrl,
                            alternateQueryStrippedUrl = usedQueryFreeFallback,
                            durationMs = durationMs,
                            httpStatusCode = rawHtmlResp.code,
                            htmlBytesRead = rawHtmlResp.bytesRead,
                            wasHtmlTruncated = rawHtmlResp.wasTruncated,
                            editorialParagraphCount = heuristic.editorialParagraphCount,
                            editorialWordCount = heuristic.wordCount,
                            detectedFlags = heuristic.detectedFlags,
                            decisionSummary = heuristic.detail,
                            traceEntries = traces.toList()
                        )
                    )
                } else {
                    val detail = "Snapshot indexed (${capture.formattedDate}); full-text check returned HTTP ${rawHtmlResp.code}"
                    ArchiveCandidate(
                        provider = ArchiveProvider.WAYBACK_MACHINE,
                        archiveUrl = capture.viewerUrl,
                        validationStatus = ArchiveValidationStatus.SNAPSHOT_UNVERIFIED,
                        capturedAtDisplay = capture.formattedDate,
                        statusDetail = detail,
                        shortStatusLabel = if (rawHtmlResp.code > 0) "HTTP ${rawHtmlResp.code} · UNVERIFIED" else "FETCH TIMEOUT",
                        checkDetails = ArchiveCheckDetails(
                            queriedUrl = targetUrl,
                            alternateQueryStrippedUrl = usedQueryFreeFallback,
                            durationMs = durationMs,
                            httpStatusCode = rawHtmlResp.code.takeIf { it > 0 },
                            htmlBytesRead = rawHtmlResp.bytesRead,
                            wasHtmlTruncated = rawHtmlResp.wasTruncated,
                            decisionSummary = detail,
                            traceEntries = traces.toList()
                        )
                    )
                }

                if (evaluated.validationStatus == ArchiveValidationStatus.VERIFIED_FULL_ARTICLE) {
                    return evaluated
                }
                if (firstResult == null) {
                    firstResult = evaluated
                } else if (firstResult.isPaywalledSnapshot && !evaluated.isPaywalledSnapshot) {
                    return evaluated
                }
            }

            firstResult ?: ArchiveCandidate(
                provider = ArchiveProvider.WAYBACK_MACHINE,
                archiveUrl = fallbackSearchUrl,
                validationStatus = ArchiveValidationStatus.NOT_ARCHIVED,
                statusDetail = "No usable Wayback capture found",
                shortStatusLabel = "0 CAPTURES",
                checkDetails = ArchiveCheckDetails(
                    queriedUrl = targetUrl,
                    alternateQueryStrippedUrl = usedQueryFreeFallback,
                    durationMs = System.currentTimeMillis() - startMs,
                    httpStatusCode = lastHttpCode,
                    decisionSummary = "No usable Wayback capture found.",
                    traceEntries = traces.toList()
                ),
                isDirectLookupFallback = true
            )
        } catch (e: Exception) {
            val durationMs = System.currentTimeMillis() - startMs
            traces.add(
                NetworkTraceRecorder.record(
                    category = category,
                    method = "GET",
                    url = fallbackSearchUrl,
                    durationMs = durationMs,
                    note = "error: ${e.javaClass.simpleName}: ${e.message}"
                )
            )
            ArchiveCandidate(
                provider = ArchiveProvider.WAYBACK_MACHINE,
                archiveUrl = fallbackSearchUrl,
                validationStatus = ArchiveValidationStatus.UNVALIDATED_CAPTCHA_OR_LOOKUP,
                statusDetail = "Wayback API temporarily unreachable (${e.javaClass.simpleName}) — tap for direct lookup",
                shortStatusLabel = "API ERR · ${e.javaClass.simpleName.take(14)}",
                checkDetails = ArchiveCheckDetails(
                    queriedUrl = targetUrl,
                    alternateQueryStrippedUrl = usedQueryFreeFallback,
                    durationMs = durationMs,
                    httpStatusCode = lastHttpCode,
                    detectedFlags = listOf("exception:${e.javaClass.simpleName}"),
                    decisionSummary = "${e.javaClass.simpleName}: ${e.message ?: "network error"}",
                    traceEntries = traces.toList()
                ),
                isDirectLookupFallback = true
            )
        }
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // #2 PERMA.CC (Harvard Law Library Innovation Lab — Tier 1 Academic)
    // ─────────────────────────────────────────────────────────────────────────────

    private fun lookupPermaCc(targetUrl: String): ArchiveCandidate {
        val startMs = System.currentTimeMillis()
        val traces = mutableListOf<NetworkTraceEntry>()
        val category = "ARCHIVE:PERMA"
        val fallbackUrl = "https://perma.cc/"
        val queryOrder = buildArchiveQueryOrder(targetUrl)
        val primaryQueryUrl = queryOrder.first()
        val secondaryQueryUrl = queryOrder.getOrNull(1)
        val usedQueryFreeFallback: String? = primaryQueryUrl.takeIf { it != targetUrl }
        var lastHttpCode: Int? = null

        return try {
            fun queryApi(urlToQuery: String): Pair<Int, PermaCapture?> {
                val apiUrl = "https://api.perma.cc/v1/public/archives/?url=${urlEncode(urlToQuery)}&limit=5"
                val apiResp = fetchText(apiUrl, maxBytes = MAX_STAGE1_HTML_BYTES, traceCategory = category, traces = traces)
                lastHttpCode = apiResp.code.takeIf { it > 0 } ?: lastHttpCode
                val parsed = if (apiResp.code == 200) parsePermaCcJson(apiResp.body, urlToQuery) else null
                return apiResp.code to parsed
            }

            val (firstCode, firstCapture) = queryApi(primaryQueryUrl)
            var capture = firstCapture
            // Skip secondary query if Perma.cc already rate-limited (429) or blocked (403) us
            if (capture == null && firstCode != 429 && firstCode != 403 && secondaryQueryUrl != null) {
                capture = queryApi(secondaryQueryUrl).second
            }

            if (capture == null) {
                val durationMs = System.currentTimeMillis() - startMs
                val codePrefix = lastHttpCode?.let { "HTTP $it · " }.orEmpty()
                return ArchiveCandidate(
                    provider = ArchiveProvider.PERMA_CC,
                    archiveUrl = fallbackUrl,
                    validationStatus = ArchiveValidationStatus.NOT_ARCHIVED,
                    statusDetail = "No matching public Perma.cc archive found",
                    shortStatusLabel = "${codePrefix}0 RECORDS",
                    checkDetails = ArchiveCheckDetails(
                        queriedUrl = targetUrl,
                        alternateQueryStrippedUrl = usedQueryFreeFallback,
                        durationMs = durationMs,
                        httpStatusCode = lastHttpCode,
                        decisionSummary = "Perma.cc public API returned no matching record for this URL.",
                        traceEntries = traces.toList()
                    )
                )
            }

            // Stage 2: Verify archive HTML content
            val htmlResp = fetchText(
                url = capture.archiveUrl,
                maxBytes = MAX_STAGE2_HTML_BYTES,
                followSafeRedirects = true,
                traceCategory = category,
                traces = traces
            )
            lastHttpCode = htmlResp.code.takeIf { it > 0 } ?: lastHttpCode
            val durationMs = System.currentTimeMillis() - startMs

            if (htmlResp.code == 200 && htmlResp.body.isNotBlank()) {
                val heuristic = evaluateArchivedHtml(htmlResp.body, wasTruncated = htmlResp.wasTruncated)
                val bestTitle = ArchiveShareFormatter.selectBestTitle(capture.title, heuristic.extractedTitle)
                ArchiveCandidate(
                    provider = ArchiveProvider.PERMA_CC,
                    archiveUrl = capture.archiveUrl,
                    validationStatus = heuristic.status,
                    capturedAtDisplay = capture.createdAtDisplay,
                    estimatedWordCount = heuristic.wordCount.takeIf { it > 0 },
                    extractedTitle = bestTitle,
                    statusDetail = heuristic.detail,
                    shortStatusLabel = buildShortStatusLabel(heuristic, htmlResp.code),
                    checkDetails = ArchiveCheckDetails(
                        queriedUrl = targetUrl,
                        alternateQueryStrippedUrl = usedQueryFreeFallback,
                        durationMs = durationMs,
                        httpStatusCode = htmlResp.code,
                        htmlBytesRead = htmlResp.bytesRead,
                        wasHtmlTruncated = htmlResp.wasTruncated,
                        editorialParagraphCount = heuristic.editorialParagraphCount,
                        editorialWordCount = heuristic.wordCount,
                        detectedFlags = heuristic.detectedFlags,
                        decisionSummary = heuristic.detail,
                        traceEntries = traces.toList()
                    )
                )
            } else {
                val detail = "Public Perma.cc record found; snapshot fetch returned HTTP ${htmlResp.code}"
                ArchiveCandidate(
                    provider = ArchiveProvider.PERMA_CC,
                    archiveUrl = capture.archiveUrl,
                    validationStatus = ArchiveValidationStatus.SNAPSHOT_UNVERIFIED,
                    capturedAtDisplay = capture.createdAtDisplay,
                    extractedTitle = capture.title,
                    statusDetail = detail,
                    shortStatusLabel = if (htmlResp.code > 0) "HTTP ${htmlResp.code} · UNVERIFIED" else "UNVERIFIED",
                    checkDetails = ArchiveCheckDetails(
                        queriedUrl = targetUrl,
                        alternateQueryStrippedUrl = usedQueryFreeFallback,
                        durationMs = durationMs,
                        httpStatusCode = htmlResp.code.takeIf { it > 0 },
                        htmlBytesRead = htmlResp.bytesRead,
                        wasHtmlTruncated = htmlResp.wasTruncated,
                        decisionSummary = detail,
                        traceEntries = traces.toList()
                    )
                )
            }
        } catch (e: Exception) {
            val durationMs = System.currentTimeMillis() - startMs
            traces.add(
                NetworkTraceRecorder.record(
                    category = category,
                    method = "GET",
                    url = fallbackUrl,
                    durationMs = durationMs,
                    note = "error: ${e.javaClass.simpleName}: ${e.message}"
                )
            )
            ArchiveCandidate(
                provider = ArchiveProvider.PERMA_CC,
                archiveUrl = fallbackUrl,
                validationStatus = ArchiveValidationStatus.ERROR,
                statusDetail = "Perma.cc API unreachable (${e.javaClass.simpleName})",
                shortStatusLabel = "ERR · ${e.javaClass.simpleName.take(14)}",
                checkDetails = ArchiveCheckDetails(
                    queriedUrl = targetUrl,
                    alternateQueryStrippedUrl = usedQueryFreeFallback,
                    durationMs = durationMs,
                    httpStatusCode = lastHttpCode,
                    detectedFlags = listOf("exception:${e.javaClass.simpleName}"),
                    decisionSummary = "${e.javaClass.simpleName}: ${e.message ?: "network error"}",
                    traceEntries = traces.toList()
                )
            )
        }
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // #3 ARCHIVE.TODAY (archive.ph — Tier 2 Independent Web Snapshot)
    // ─────────────────────────────────────────────────────────────────────────────

    private fun lookupArchiveToday(targetUrl: String): ArchiveCandidate {
        val startMs = System.currentTimeMillis()
        val traces = mutableListOf<NetworkTraceEntry>()
        val category = "ARCHIVE:ARCHIVE_TODAY"
        val queryOrder = buildArchiveQueryOrder(targetUrl)
        val primaryQueryUrl = queryOrder.first()
        val secondaryQueryUrl = queryOrder.getOrNull(1)
        val canonicalUsed = primaryQueryUrl.takeIf { it != targetUrl }

        val primaryCandidate = probeArchiveTodayForUrl(
            urlToQuery = primaryQueryUrl,
            originalTargetUrl = targetUrl,
            usedFallbackUrl = canonicalUsed,
            startMs = startMs,
            category = category,
            traces = traces
        )

        // If the canonical query-stripped URL returned NOT_ARCHIVED (404), fall back to the
        // original query-bearing URL in case a non-standard query param identifies the snapshot.
        if (primaryCandidate.validationStatus == ArchiveValidationStatus.NOT_ARCHIVED && secondaryQueryUrl != null) {
            return probeArchiveTodayForUrl(
                urlToQuery = secondaryQueryUrl,
                originalTargetUrl = targetUrl,
                usedFallbackUrl = canonicalUsed,
                startMs = startMs,
                category = category,
                traces = traces
            )
        }

        return primaryCandidate
    }

    private fun probeArchiveTodayForUrl(
        urlToQuery: String,
        originalTargetUrl: String,
        usedFallbackUrl: String?,
        startMs: Long,
        category: String,
        traces: MutableList<NetworkTraceEntry>
    ): ArchiveCandidate {
        val primaryNewestUrl = "https://archive.today/newest/$urlToQuery"
        val mirrorNewestUrl = "https://archive.ph/newest/$urlToQuery"

        var currentProbeUrl = primaryNewestUrl
        var lastProbe: FetchResult? = null
        var exceptionEncountered: Exception? = null

        // Try archive.today first; if DNS/connect fails (e.g. 1.1.1.1 resolver block), fall back to archive.ph
        val entryPoints = listOf(primaryNewestUrl, mirrorNewestUrl)
        for ((idx, entryUrl) in entryPoints.withIndex()) {
            currentProbeUrl = entryUrl
            try {
                // Follow up to 3 mirror /newest/ redirects (e.g. archive.today/newest/... -> archive.ph/newest/... -> archive.ph/AbCdE)
                var hopUrl = entryUrl
                var hopCount = 0
                var resolvedSnapshotUrl: String? = null
                var terminalProbe: FetchResult? = null

                while (hopCount < 4) {
                    val probe = fetchText(
                        url = hopUrl,
                        maxBytes = MAX_STAGE1_HTML_BYTES,
                        followSafeRedirects = false,
                        traceCategory = category,
                        traces = traces
                    )
                    terminalProbe = probe

                    if (probe.code in 300..399 && !probe.locationHeader.isNullOrBlank()) {
                        val nextResolved = UrlExpander.resolveRedirectLocation(hopUrl, probe.locationHeader)
                        val host = UrlSecurityValidator.extractHost(nextResolved)
                        val isAllowedHost = ARCHIVE_TODAY_ALLOWED_HOSTS.any { host == it || host.endsWith(".$it") }
                        if (!isAllowedHost || UrlSecurityValidator.validateRedirectTarget(nextResolved) != null) {
                            break
                        }
                        if (!nextResolved.contains("/submit", ignoreCase = true) &&
                            !nextResolved.contains("/newest/", ignoreCase = true)
                        ) {
                            resolvedSnapshotUrl = nextResolved
                            break
                        }
                        hopUrl = nextResolved
                        hopCount++
                    } else {
                        break
                    }
                }

                lastProbe = terminalProbe

                if (resolvedSnapshotUrl != null) {
                    // Stage 2: Fetch concrete snapshot HTML (up to 512 KB to clear inline CSS)
                    val snapshotResp = fetchText(
                        url = resolvedSnapshotUrl,
                        maxBytes = MAX_STAGE2_HTML_BYTES,
                        followSafeRedirects = true,
                        traceCategory = category,
                        traces = traces
                    )
                    val durationMs = System.currentTimeMillis() - startMs

                    val isStage2Captcha = isCaptchaPage(snapshotResp.body, snapshotResp.contentType)
                    if (snapshotResp.code == 200 && snapshotResp.body.isNotBlank() && !isStage2Captcha) {
                        val heuristic = evaluateArchivedHtml(snapshotResp.body, wasTruncated = snapshotResp.wasTruncated)
                        return ArchiveCandidate(
                            provider = ArchiveProvider.ARCHIVE_TODAY,
                            archiveUrl = resolvedSnapshotUrl,
                            validationStatus = heuristic.status,
                            estimatedWordCount = heuristic.wordCount.takeIf { it > 0 },
                            extractedTitle = heuristic.extractedTitle,
                            statusDetail = heuristic.detail,
                            shortStatusLabel = buildShortStatusLabel(heuristic, snapshotResp.code),
                            checkDetails = ArchiveCheckDetails(
                                queriedUrl = originalTargetUrl,
                                alternateQueryStrippedUrl = usedFallbackUrl,
                                durationMs = durationMs,
                                httpStatusCode = snapshotResp.code,
                                htmlBytesRead = snapshotResp.bytesRead,
                                wasHtmlTruncated = snapshotResp.wasTruncated,
                                editorialParagraphCount = heuristic.editorialParagraphCount,
                                editorialWordCount = heuristic.wordCount,
                                detectedFlags = heuristic.detectedFlags,
                                decisionSummary = heuristic.detail,
                                traceEntries = traces.toList()
                            )
                        )
                    }

                    val reason = when {
                        snapshotResp.code == 429 -> "Snapshot redirect confirmed; content check hit HTTP 429 rate-limit"
                        snapshotResp.code == 403 -> "Snapshot redirect confirmed; content check hit HTTP 403 / CAPTCHA"
                        isStage2Captcha -> "Snapshot redirect confirmed; content check gated by CAPTCHA"
                        else -> "Snapshot redirect confirmed; content check returned HTTP ${snapshotResp.code}"
                    }
                    return ArchiveCandidate(
                        provider = ArchiveProvider.ARCHIVE_TODAY,
                        archiveUrl = resolvedSnapshotUrl,
                        validationStatus = ArchiveValidationStatus.SNAPSHOT_UNVERIFIED,
                        statusDetail = reason,
                        shortStatusLabel = "FOUND · HTTP ${snapshotResp.code} GATE",
                        checkDetails = ArchiveCheckDetails(
                            queriedUrl = originalTargetUrl,
                            alternateQueryStrippedUrl = usedFallbackUrl,
                            durationMs = durationMs,
                            httpStatusCode = snapshotResp.code.takeIf { it > 0 },
                            htmlBytesRead = snapshotResp.bytesRead,
                            wasHtmlTruncated = snapshotResp.wasTruncated,
                            detectedFlags = buildList {
                                add("redirect_confirmed")
                                if (isStage2Captcha) add("captcha_stage2")
                                if (snapshotResp.code > 0) add("http_${snapshotResp.code}")
                            },
                            decisionSummary = reason,
                            traceEntries = traces.toList()
                        )
                    )
                }

                // No concrete redirect — evaluate terminal probe status
                val probe = terminalProbe
                if (probe != null) {
                    val durationMs = System.currentTimeMillis() - startMs
                    if (probe.code == 404) {
                        val detail = if (usedFallbackUrl != null) {
                            "No snapshot found on Archive.today (checked canonical query-stripped & exact URL)"
                        } else {
                            "No snapshot found on Archive.today (HTTP 404)"
                        }
                        return ArchiveCandidate(
                            provider = ArchiveProvider.ARCHIVE_TODAY,
                            archiveUrl = currentProbeUrl,
                            validationStatus = ArchiveValidationStatus.NOT_ARCHIVED,
                            statusDetail = detail,
                            shortStatusLabel = "HTTP 404 · NOT FOUND",
                            checkDetails = ArchiveCheckDetails(
                                queriedUrl = originalTargetUrl,
                                alternateQueryStrippedUrl = usedFallbackUrl,
                                durationMs = durationMs,
                                httpStatusCode = 404,
                                htmlBytesRead = probe.bytesRead,
                                detectedFlags = listOf("http_404"),
                                decisionSummary = detail,
                                traceEntries = traces.toList()
                            ),
                            isDirectLookupFallback = true
                        )
                    }

                    val isStage1Captcha = isCaptchaPage(probe.body, probe.contentType)
                    if (probe.code == 403 || probe.code == 429 || probe.code == 503 || isStage1Captcha) {
                        val isCap = isStage1Captcha
                        val shortLabel = when {
                            probe.code == 429 -> "HTTP 429 · RATE LIMIT"
                            isCap -> "HTTP ${probe.code} · CAPTCHA"
                            else -> "HTTP ${probe.code} · BLOCKED"
                        }
                        val detail = "CAPTCHA or rate-limit blocked automated check (HTTP ${probe.code}) — tap to open directly"
                        return ArchiveCandidate(
                            provider = ArchiveProvider.ARCHIVE_TODAY,
                            archiveUrl = currentProbeUrl,
                            validationStatus = ArchiveValidationStatus.UNVALIDATED_CAPTCHA_OR_LOOKUP,
                            statusDetail = detail,
                            shortStatusLabel = shortLabel,
                            checkDetails = ArchiveCheckDetails(
                                queriedUrl = originalTargetUrl,
                                alternateQueryStrippedUrl = usedFallbackUrl,
                                durationMs = durationMs,
                                httpStatusCode = probe.code.takeIf { it > 0 },
                                htmlBytesRead = probe.bytesRead,
                                detectedFlags = buildList {
                                    add("http_${probe.code}")
                                    if (isCap) add("captcha_stage1")
                                },
                                decisionSummary = detail,
                                traceEntries = traces.toList()
                            ),
                            isDirectLookupFallback = true
                        )
                    }

                    if (probe.code == 200 && probe.body.isNotBlank()) {
                        val heuristic = evaluateArchivedHtml(probe.body, wasTruncated = probe.wasTruncated)
                        return ArchiveCandidate(
                            provider = ArchiveProvider.ARCHIVE_TODAY,
                            archiveUrl = currentProbeUrl,
                            validationStatus = heuristic.status,
                            estimatedWordCount = heuristic.wordCount.takeIf { it > 0 },
                            extractedTitle = heuristic.extractedTitle,
                            statusDetail = heuristic.detail,
                            shortStatusLabel = buildShortStatusLabel(heuristic, probe.code),
                            checkDetails = ArchiveCheckDetails(
                                queriedUrl = originalTargetUrl,
                                alternateQueryStrippedUrl = usedFallbackUrl,
                                durationMs = durationMs,
                                httpStatusCode = probe.code,
                                htmlBytesRead = probe.bytesRead,
                                wasHtmlTruncated = probe.wasTruncated,
                                editorialParagraphCount = heuristic.editorialParagraphCount,
                                editorialWordCount = heuristic.wordCount,
                                detectedFlags = heuristic.detectedFlags,
                                decisionSummary = heuristic.detail,
                                traceEntries = traces.toList()
                            )
                        )
                    }

                    val detail = "Unvalidated direct lookup (HTTP ${probe.code})"
                    return ArchiveCandidate(
                        provider = ArchiveProvider.ARCHIVE_TODAY,
                        archiveUrl = currentProbeUrl,
                        validationStatus = ArchiveValidationStatus.UNVALIDATED_CAPTCHA_OR_LOOKUP,
                        statusDetail = detail,
                        shortStatusLabel = "HTTP ${probe.code} · DIRECT",
                        checkDetails = ArchiveCheckDetails(
                            queriedUrl = originalTargetUrl,
                            alternateQueryStrippedUrl = usedFallbackUrl,
                            durationMs = durationMs,
                            httpStatusCode = probe.code.takeIf { it > 0 },
                            htmlBytesRead = probe.bytesRead,
                            decisionSummary = detail,
                            traceEntries = traces.toList()
                        ),
                        isDirectLookupFallback = true
                    )
                }
            } catch (e: Exception) {
                exceptionEncountered = e
                traces.add(
                    NetworkTraceRecorder.record(
                        category = category,
                        method = "GET",
                        url = entryUrl,
                        durationMs = System.currentTimeMillis() - startMs,
                        note = if (idx == 0) {
                            "mirror fallback after ${e.javaClass.simpleName}: ${e.message}"
                        } else {
                            "error: ${e.javaClass.simpleName}: ${e.message}"
                        }
                    )
                )
            }
        }

        val durationMs = System.currentTimeMillis() - startMs
        val errName = exceptionEncountered?.javaClass?.simpleName ?: "NetworkError"
        val errMsg = exceptionEncountered?.message ?: "Connection failed"
        return ArchiveCandidate(
            provider = ArchiveProvider.ARCHIVE_TODAY,
            archiveUrl = primaryNewestUrl,
            validationStatus = ArchiveValidationStatus.UNVALIDATED_CAPTCHA_OR_LOOKUP,
            statusDetail = "Automated check failed ($errName) — tap for direct Archive.today lookup",
            shortStatusLabel = "NET ERR · ${errName.take(12)}",
            checkDetails = ArchiveCheckDetails(
                queriedUrl = originalTargetUrl,
                alternateQueryStrippedUrl = usedFallbackUrl,
                durationMs = durationMs,
                httpStatusCode = lastProbe?.code?.takeIf { it > 0 },
                detectedFlags = listOf("exception:$errName"),
                decisionSummary = "$errName: $errMsg",
                traceEntries = traces.toList()
            ),
            isDirectLookupFallback = true
        )
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // #4 GHOSTARCHIVE (ghostarchive.org — Tier 3 Community Archive)
    // ─────────────────────────────────────────────────────────────────────────────

    private fun lookupGhostarchive(targetUrl: String): ArchiveCandidate {
        val startMs = System.currentTimeMillis()
        val traces = mutableListOf<NetworkTraceEntry>()
        val category = "ARCHIVE:GHOST"
        val queryOrder = buildArchiveQueryOrder(targetUrl)
        val primaryQueryUrl = queryOrder.first()
        val secondaryQueryUrl = queryOrder.getOrNull(1)
        val searchUrl = "https://ghostarchive.org/search?term=${urlEncode(primaryQueryUrl)}"
        val usedQueryFreeFallback: String? = primaryQueryUrl.takeIf { it != targetUrl }
        var lastHttpCode: Int? = null

        return try {
            fun runSearch(urlToQuery: String): Pair<FetchResult, String?> {
                val url = "https://ghostarchive.org/search?term=${urlEncode(urlToQuery)}"
                val resp = fetchText(url, maxBytes = MAX_STAGE1_HTML_BYTES, followSafeRedirects = true, traceCategory = category, traces = traces)
                lastHttpCode = resp.code.takeIf { it > 0 } ?: lastHttpCode
                val snap = if (resp.code == 200) parseGhostarchiveSearchHtml(resp.body) else null
                return resp to snap
            }

            var (searchResp, snapshotUrl) = runSearch(primaryQueryUrl)
            if (snapshotUrl == null &&
                searchResp.code == 200 &&
                !isCaptchaPage(searchResp.body, searchResp.contentType) &&
                secondaryQueryUrl != null
            ) {
                val retry = runSearch(secondaryQueryUrl)
                searchResp = retry.first
                snapshotUrl = retry.second
            }

            if (searchResp.code == 403 || searchResp.code == 429 || isCaptchaPage(searchResp.body, searchResp.contentType)) {
                val durationMs = System.currentTimeMillis() - startMs
                val detail = "Rate-limited or CAPTCHA on automated check (HTTP ${searchResp.code}) — tap to search directly"
                return ArchiveCandidate(
                    provider = ArchiveProvider.GHOSTARCHIVE,
                    archiveUrl = searchUrl,
                    validationStatus = ArchiveValidationStatus.UNVALIDATED_CAPTCHA_OR_LOOKUP,
                    statusDetail = detail,
                    shortStatusLabel = "HTTP ${searchResp.code} · RATE LIMIT",
                    checkDetails = ArchiveCheckDetails(
                        queriedUrl = targetUrl,
                        alternateQueryStrippedUrl = usedQueryFreeFallback,
                        durationMs = durationMs,
                        httpStatusCode = searchResp.code.takeIf { it > 0 },
                        htmlBytesRead = searchResp.bytesRead,
                        detectedFlags = listOf("http_${searchResp.code}"),
                        decisionSummary = detail,
                        traceEntries = traces.toList()
                    ),
                    isDirectLookupFallback = true
                )
            }

            if (snapshotUrl == null) {
                val durationMs = System.currentTimeMillis() - startMs
                val codePrefix = lastHttpCode?.let { "HTTP $it · " }.orEmpty()
                return ArchiveCandidate(
                    provider = ArchiveProvider.GHOSTARCHIVE,
                    archiveUrl = searchUrl,
                    validationStatus = ArchiveValidationStatus.NOT_ARCHIVED,
                    statusDetail = "No matching Ghostarchive snapshot found",
                    shortStatusLabel = "${codePrefix}0 MATCHES",
                    checkDetails = ArchiveCheckDetails(
                        queriedUrl = targetUrl,
                        alternateQueryStrippedUrl = usedQueryFreeFallback,
                        durationMs = durationMs,
                        httpStatusCode = lastHttpCode,
                        htmlBytesRead = searchResp.bytesRead,
                        decisionSummary = "Ghostarchive search page contained no /archive/<id> snapshot links.",
                        traceEntries = traces.toList()
                    ),
                    isDirectLookupFallback = true
                )
            }

            val htmlResp = fetchText(
                url = snapshotUrl,
                maxBytes = MAX_STAGE2_HTML_BYTES,
                followSafeRedirects = true,
                traceCategory = category,
                traces = traces
            )
            lastHttpCode = htmlResp.code.takeIf { it > 0 } ?: lastHttpCode
            val durationMs = System.currentTimeMillis() - startMs

            if (htmlResp.code == 200 && htmlResp.body.isNotBlank() && !isCaptchaPage(htmlResp.body, htmlResp.contentType)) {
                val heuristic = evaluateArchivedHtml(htmlResp.body, wasTruncated = htmlResp.wasTruncated)
                ArchiveCandidate(
                    provider = ArchiveProvider.GHOSTARCHIVE,
                    archiveUrl = snapshotUrl,
                    validationStatus = heuristic.status,
                    estimatedWordCount = heuristic.wordCount.takeIf { it > 0 },
                    extractedTitle = heuristic.extractedTitle,
                    statusDetail = heuristic.detail,
                    shortStatusLabel = buildShortStatusLabel(heuristic, htmlResp.code),
                    checkDetails = ArchiveCheckDetails(
                        queriedUrl = targetUrl,
                        alternateQueryStrippedUrl = usedQueryFreeFallback,
                        durationMs = durationMs,
                        httpStatusCode = htmlResp.code,
                        htmlBytesRead = htmlResp.bytesRead,
                        wasHtmlTruncated = htmlResp.wasTruncated,
                        editorialParagraphCount = heuristic.editorialParagraphCount,
                        editorialWordCount = heuristic.wordCount,
                        detectedFlags = heuristic.detectedFlags,
                        decisionSummary = heuristic.detail,
                        traceEntries = traces.toList()
                    )
                )
            } else {
                val detail = "Snapshot link discovered; full-text verification returned HTTP ${htmlResp.code}"
                ArchiveCandidate(
                    provider = ArchiveProvider.GHOSTARCHIVE,
                    archiveUrl = snapshotUrl,
                    validationStatus = ArchiveValidationStatus.SNAPSHOT_UNVERIFIED,
                    statusDetail = detail,
                    shortStatusLabel = if (htmlResp.code > 0) "HTTP ${htmlResp.code} · UNVERIFIED" else "UNVERIFIED",
                    checkDetails = ArchiveCheckDetails(
                        queriedUrl = targetUrl,
                        alternateQueryStrippedUrl = usedQueryFreeFallback,
                        durationMs = durationMs,
                        httpStatusCode = htmlResp.code.takeIf { it > 0 },
                        htmlBytesRead = htmlResp.bytesRead,
                        wasHtmlTruncated = htmlResp.wasTruncated,
                        decisionSummary = detail,
                        traceEntries = traces.toList()
                    )
                )
            }
        } catch (e: Exception) {
            val durationMs = System.currentTimeMillis() - startMs
            traces.add(
                NetworkTraceRecorder.record(
                    category = category,
                    method = "GET",
                    url = searchUrl,
                    durationMs = durationMs,
                    note = "error: ${e.javaClass.simpleName}: ${e.message}"
                )
            )
            ArchiveCandidate(
                provider = ArchiveProvider.GHOSTARCHIVE,
                archiveUrl = searchUrl,
                validationStatus = ArchiveValidationStatus.UNVALIDATED_CAPTCHA_OR_LOOKUP,
                statusDetail = "Ghostarchive check unavailable (${e.javaClass.simpleName}) — tap for direct search",
                shortStatusLabel = "ERR · ${e.javaClass.simpleName.take(14)}",
                checkDetails = ArchiveCheckDetails(
                    queriedUrl = targetUrl,
                    alternateQueryStrippedUrl = usedQueryFreeFallback,
                    durationMs = durationMs,
                    httpStatusCode = lastHttpCode,
                    detectedFlags = listOf("exception:${e.javaClass.simpleName}"),
                    decisionSummary = "${e.javaClass.simpleName}: ${e.message ?: "network error"}",
                    traceEntries = traces.toList()
                ),
                isDirectLookupFallback = true
            )
        }
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // Stage 2: Strict Editorial Prose & Paywall Barrier Validator
    // ─────────────────────────────────────────────────────────────────────────────

    internal fun evaluateArchivedHtml(
        html: String,
        wasTruncated: Boolean = false
    ): ContentHeuristicResult {
        val flags = mutableListOf<String>()
        if (wasTruncated) flags.add("html_truncated_at_cap")

        if (isCaptchaPage(html)) {
            flags.add("captcha_detected")
            return ContentHeuristicResult(
                status = ArchiveValidationStatus.UNVALIDATED_CAPTCHA_OR_LOOKUP,
                wordCount = 0,
                extractedTitle = null,
                detail = "Archive returned a CAPTCHA or bot challenge",
                detectedFlags = flags,
                wasTruncated = wasTruncated
            )
        }

        val extractedTitle = ArchiveShareFormatter.extractArticleTitle(html)
        val lowerHtml = html.lowercase()

        // 1. Inspect paywall barriers before stripping chrome
        val matchedStrictBarrier = STRICT_BARRIER_DOM_MARKERS.firstOrNull { lowerHtml.contains(it) }
        val matchedSoftGateway = SOFT_GATEWAY_DOM_MARKERS.firstOrNull { lowerHtml.contains(it) }
        val hasPricingTierPair = lowerHtml.contains(PRICING_TIER_BOILERPLATE_PAIR.first) &&
            lowerHtml.contains(PRICING_TIER_BOILERPLATE_PAIR.second)
        val matchedPaywallCopy = ARCHIVE_PAYWALL_BLOCK_MARKERS.firstOrNull { lowerHtml.contains(it) }
        val hasHardPaywallCopy = matchedPaywallCopy != null || hasPricingTierPair
        val hasJsonLdNotFree = JSON_LD_NOT_FREE_REGEX.containsMatchIn(html)

        if (matchedStrictBarrier != null) flags.add("strict_barrier:$matchedStrictBarrier")
        if (matchedSoftGateway != null) flags.add("soft_gateway:$matchedSoftGateway")
        if (hasPricingTierPair) flags.add("pricing_tier_table")
        if (matchedPaywallCopy != null) flags.add("paywall_copy:$matchedPaywallCopy")
        if (hasJsonLdNotFree) flags.add("json_ld_not_free")

        // 2. Strip non-editorial chrome (<nav>, <header>, <footer>, <aside>, <form>, <script>, <style>, etc.)
        val bodyOnly = stripStructuralChrome(html)

        // 3. Extract ONLY substantive, non-boilerplate <p> editorial paragraphs
        val editorialParagraphs = extractEditorialParagraphs(bodyOnly)
        val editorialParagraphCount = editorialParagraphs.size
        val editorialWordCount = editorialParagraphs.sumOf { countWords(it) }

        val truncatedBeforeBody = wasTruncated && !lowerHtml.contains("<body")
        if (truncatedBeforeBody) flags.add("truncated_before_body")

        return when {
            // Hard barrier DOM container (e.g. FT `o-barrier` / `barrier-grid`) ALWAYS disqualifies as paywalled
            matchedStrictBarrier != null || hasPricingTierPair -> {
                ContentHeuristicResult(
                    status = ArchiveValidationStatus.SNAPSHOT_PARTIAL_OR_PAYWALLED,
                    wordCount = editorialWordCount,
                    extractedTitle = extractedTitle,
                    editorialParagraphCount = editorialParagraphCount,
                    detail = "Archived copy still shows a paywall barrier ($editorialParagraphCount editorial paragraphs)",
                    detectedFlags = flags,
                    wasTruncated = wasTruncated
                )
            }

            // Explicit paywall copy or soft gateway container: require strong editorial prose proof to pass
            hasHardPaywallCopy || matchedSoftGateway != null -> {
                val minP = if (hasHardPaywallCopy) MIN_EDITORIAL_PARAGRAPHS_WHEN_SOFT_CTA else MIN_EDITORIAL_PARAGRAPHS_WHEN_JSONLD_LOCKED
                val minW = if (hasHardPaywallCopy) MIN_EDITORIAL_WORDS_WHEN_SOFT_CTA else MIN_EDITORIAL_WORDS_WHEN_JSONLD_LOCKED
                if (editorialParagraphCount >= minP && editorialWordCount >= minW) {
                    ContentHeuristicResult(
                        status = ArchiveValidationStatus.VERIFIED_FULL_ARTICLE,
                        wordCount = editorialWordCount,
                        extractedTitle = extractedTitle,
                        editorialParagraphCount = editorialParagraphCount,
                        detail = "Full article verified ($editorialParagraphCount paragraphs · ~$editorialWordCount editorial words)",
                        detectedFlags = flags,
                        wasTruncated = wasTruncated
                    )
                } else {
                    ContentHeuristicResult(
                        status = ArchiveValidationStatus.SNAPSHOT_PARTIAL_OR_PAYWALLED,
                        wordCount = editorialWordCount,
                        extractedTitle = extractedTitle,
                        editorialParagraphCount = editorialParagraphCount,
                        detail = "Archived snapshot is still paywalled ($editorialParagraphCount paragraphs · ~$editorialWordCount words)",
                        detectedFlags = flags,
                        wasTruncated = wasTruncated
                    )
                }
            }

            // JSON-LD declares isAccessibleForFree=false: require stronger editorial prose proof
            hasJsonLdNotFree -> {
                if (editorialParagraphCount >= MIN_EDITORIAL_PARAGRAPHS_WHEN_JSONLD_LOCKED &&
                    editorialWordCount >= MIN_EDITORIAL_WORDS_WHEN_JSONLD_LOCKED
                ) {
                    ContentHeuristicResult(
                        status = ArchiveValidationStatus.VERIFIED_FULL_ARTICLE,
                        wordCount = editorialWordCount,
                        extractedTitle = extractedTitle,
                        editorialParagraphCount = editorialParagraphCount,
                        detail = "Full article verified ($editorialParagraphCount paragraphs · ~$editorialWordCount editorial words)",
                        detectedFlags = flags,
                        wasTruncated = wasTruncated
                    )
                } else {
                    ContentHeuristicResult(
                        status = ArchiveValidationStatus.SNAPSHOT_PARTIAL_OR_PAYWALLED,
                        wordCount = editorialWordCount,
                        extractedTitle = extractedTitle,
                        editorialParagraphCount = editorialParagraphCount,
                        detail = "Archived snapshot appears paywalled (JSON-LD locked · $editorialParagraphCount paragraphs)",
                        detectedFlags = flags,
                        wasTruncated = wasTruncated
                    )
                }
            }

            // Clean open snapshot: require >= 4 genuine editorial <p> paragraphs & >= 250 editorial words
            editorialParagraphCount >= MIN_EDITORIAL_PARAGRAPHS_FULL &&
                editorialWordCount >= MIN_EDITORIAL_WORDS_FULL -> {
                ContentHeuristicResult(
                    status = ArchiveValidationStatus.VERIFIED_FULL_ARTICLE,
                    wordCount = editorialWordCount,
                    extractedTitle = extractedTitle,
                    editorialParagraphCount = editorialParagraphCount,
                    detail = "Full article verified ($editorialParagraphCount paragraphs · ~$editorialWordCount editorial words)",
                    detectedFlags = flags,
                    wasTruncated = wasTruncated
                )
            }

            // Truncated before body / styles consumed the inspection cap without any paywall barrier
            truncatedBeforeBody || (wasTruncated && editorialParagraphCount == 0) -> {
                ContentHeuristicResult(
                    status = ArchiveValidationStatus.SNAPSHOT_UNVERIFIED,
                    wordCount = editorialWordCount,
                    extractedTitle = extractedTitle,
                    editorialParagraphCount = editorialParagraphCount,
                    detail = "Snapshot found, but large inline styles/head exceeded 512 KB check cap",
                    detectedFlags = flags,
                    wasTruncated = true
                )
            }

            // Brief or JS-rendered snapshot without barrier signals
            editorialParagraphCount >= 2 && editorialWordCount >= MIN_EDITORIAL_WORDS_UNVERIFIED -> {
                ContentHeuristicResult(
                    status = ArchiveValidationStatus.SNAPSHOT_UNVERIFIED,
                    wordCount = editorialWordCount,
                    extractedTitle = extractedTitle,
                    editorialParagraphCount = editorialParagraphCount,
                    detail = "Snapshot found ($editorialParagraphCount paragraphs · ~$editorialWordCount words); may be brief or partial",
                    detectedFlags = flags,
                    wasTruncated = wasTruncated
                )
            }

            else -> {
                ContentHeuristicResult(
                    status = ArchiveValidationStatus.SNAPSHOT_PARTIAL_OR_PAYWALLED,
                    wordCount = editorialWordCount,
                    extractedTitle = extractedTitle,
                    editorialParagraphCount = editorialParagraphCount,
                    detail = "Archived snapshot lacks full article body ($editorialParagraphCount editorial paragraphs)",
                    detectedFlags = flags,
                    wasTruncated = wasTruncated
                )
            }
        }
    }

    private fun buildShortStatusLabel(heuristic: ContentHeuristicResult, httpCode: Int): String {
        return when (heuristic.status) {
            ArchiveValidationStatus.VERIFIED_FULL_ARTICLE ->
                "VERIFIED · ${heuristic.editorialParagraphCount}p · ${heuristic.wordCount}w"
            ArchiveValidationStatus.SNAPSHOT_PARTIAL_OR_PAYWALLED ->
                "PAYWALLED · ${heuristic.editorialParagraphCount}p"
            ArchiveValidationStatus.SNAPSHOT_UNVERIFIED ->
                if (heuristic.wasTruncated && heuristic.editorialParagraphCount == 0) {
                    "HTTP $httpCode · TRUNCATED"
                } else {
                    "UNVERIFIED · ${heuristic.editorialParagraphCount}p"
                }
            ArchiveValidationStatus.UNVALIDATED_CAPTCHA_OR_LOOKUP ->
                "HTTP $httpCode · CAPTCHA"
            ArchiveValidationStatus.NOT_ARCHIVED -> "NOT ARCHIVED"
            ArchiveValidationStatus.ERROR -> "HTTP $httpCode · ERR"
            ArchiveValidationStatus.CHECKING -> "CHECKING..."
        }
    }

    private fun stripStructuralChrome(html: String): String {
        var cleaned = HTML_COMMENT_REGEX.replace(html, " ")
        repeat(2) {
            cleaned = NON_CONTENT_BLOCK_REGEX.replace(cleaned, " ")
        }
        return cleaned
    }

    private fun extractEditorialParagraphs(bodyHtml: String): List<String> {
        val result = mutableListOf<String>()
        for (match in PARAGRAPH_TAG_REGEX.findAll(bodyHtml)) {
            val rawInner = match.groupValues[1]
            val plain = HTML_TAG_REGEX.replace(rawInner, " ")
                .replace("&nbsp;", " ")
                .replace(Regex("""\s+"""), " ")
                .trim()

            if (plain.isEmpty()) continue
            val wordCount = countWords(plain)
            if (wordCount < MIN_WORDS_PER_EDITORIAL_PARAGRAPH) continue

            val lower = plain.lowercase()
            if (PARAGRAPH_BOILERPLATE_PHRASES.any { lower.contains(it) }) continue
            if (CURRENCY_PRICE_REGEX.containsMatchIn(plain) &&
                (lower.contains("trial") || lower.contains("offer") || lower.contains("save") || lower.contains("access"))
            ) {
                continue
            }

            result.add(plain)
        }
        return result
    }

    private fun countWords(text: String): Int = WORD_REGEX.findAll(text).count()

    internal fun parseWaybackCdxJson(jsonText: String): WaybackCapture? {
        return parseWaybackCdxCaptures(jsonText).firstOrNull()
    }

    /**
     * Parses Wayback CDX JSON and returns up to 2 preferred captures with distinct digests:
     * 1) the most recent substantial capture (> 2.5 KB) and
     * 2) an earlier distinct-digest capture as a fallback in case the newest capture hit a paywall.
     */
    internal fun parseWaybackCdxCaptures(jsonText: String): List<WaybackCapture> {
        return try {
            val root = JSONArray(jsonText.trim())
            if (root.length() < 2) return emptyList()

            val header = root.getJSONArray(0)
            val cols = (0 until header.length()).associate { header.getString(it) to it }
            val tsIdx = cols["timestamp"] ?: return emptyList()
            val origIdx = cols["original"] ?: return emptyList()
            val lenIdx = cols["length"]
            val digestIdx = cols["digest"]

            val captures = mutableListOf<WaybackCapture>()
            for (i in 1 until root.length()) {
                val row = root.optJSONArray(i) ?: continue
                val ts = row.optString(tsIdx, "").trim()
                val orig = row.optString(origIdx, "").trim()
                val len = lenIdx?.let { row.optString(it, "0").toLongOrNull() } ?: 0L
                val digest = digestIdx?.let { row.optString(it, "").trim() }.orEmpty()
                if (ts.length >= 8 && UrlSecurityValidator.isSafeHttpUrl(orig)) {
                    captures.add(WaybackCapture(ts, orig, len, digest))
                }
            }
            if (captures.isEmpty()) return emptyList()

            val substantial = captures.filter { it.byteLength >= 2500L }
            val pool = if (substantial.isNotEmpty()) substantial else captures
            val sortedNewestFirst = pool.sortedByDescending { it.timestamp }
            val primary = sortedNewestFirst.first()
            val earlierDistinct = sortedNewestFirst.drop(1).lastOrNull {
                it.digest.isEmpty() || it.digest != primary.digest
            }
            listOfNotNull(primary, earlierDistinct)
        } catch (_: Exception) {
            emptyList()
        }
    }

    internal fun parseWaybackAvailabilityJson(jsonText: String, fallbackOriginalUrl: String): WaybackCapture? {
        return try {
            val root = JSONObject(jsonText.trim())
            val closest = root.optJSONObject("archived_snapshots")?.optJSONObject("closest") ?: return null
            if (!closest.optBoolean("available", false)) return null
            val status = closest.optString("status", "")
            if (status.isNotEmpty() && status != "200") return null
            val ts = closest.optString("timestamp", "").trim()
            if (ts.length < 8) return null
            WaybackCapture(
                timestamp = ts,
                originalUrl = fallbackOriginalUrl,
                byteLength = 0L
            )
        } catch (_: Exception) {
            null
        }
    }

    internal fun parsePermaCcJson(jsonText: String, targetUrl: String): PermaCapture? {
        return try {
            val root = JSONObject(jsonText.trim())
            val objects = root.optJSONArray("objects") ?: return null
            val normalizedTarget = normalizeUrlForComparison(targetUrl)

            for (i in 0 until objects.length()) {
                val obj = objects.optJSONObject(i) ?: continue
                val guid = obj.optString("guid", "").trim()
                val objUrl = obj.optString("url", "").trim()
                if (guid.isEmpty() || objUrl.isEmpty()) continue

                if (normalizeUrlForComparison(objUrl) == normalizedTarget) {
                    val created = obj.optString("creation_timestamp", "").take(10).ifBlank { null }
                    val title = ArchiveShareFormatter.sanitizeTitle(obj.optString("title", ""))
                    return PermaCapture(
                        guid = guid,
                        archiveUrl = "https://perma.cc/$guid",
                        createdAtDisplay = created,
                        title = title
                    )
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    internal fun parseGhostarchiveSearchHtml(html: String): String? {
        val match = GHOSTARCHIVE_RESULT_REGEX.find(html) ?: return null
        val href = match.groupValues[1].trim()
        val resolved = if (href.startsWith("/")) "https://ghostarchive.org$href" else href
        return if (UrlSecurityValidator.isSafeHttpUrl(resolved)) resolved else null
    }

    /**
     * Context-aware, HTML-only CAPTCHA / bot-interstitial detector.
     *
     * Eliminates false positives on:
     * 1) JSON / XML / RSS API responses (e.g. Perma.cc public JSON API), and
     * 2) Large or editorial-prose publisher pages that embed `g-recaptcha` / `hcaptcha` widgets
     *    for comments, login modals, or newsletters.
     *
     * Still reliably detects genuine Cloudflare / perimeter challenge interstitials (~5 KB) and
     * Archive.today's ~59 KB CAPTCHA gate (which lacks editorial `<p>` article prose).
     */
    internal fun isCaptchaPage(body: String, contentType: String? = null): Boolean {
        if (body.isBlank()) return false

        val lowerCt = contentType.orEmpty().lowercase()
        if (lowerCt.isNotBlank() && NON_HTML_CONTENT_TYPE_MARKERS.any { lowerCt.contains(it) }) {
            return false
        }

        val trimmedStart = body.trimStart()
        if (trimmedStart.startsWith("{") ||
            trimmedStart.startsWith("[") ||
            trimmedStart.startsWith("<?xml", ignoreCase = true) ||
            trimmedStart.startsWith("<rss", ignoreCase = true) ||
            trimmedStart.startsWith("<feed", ignoreCase = true)
        ) {
            return false
        }

        val lower = body.lowercase()
        val hasHardMarker = HARD_CAPTCHA_INTERSTITIAL_MARKERS.any { lower.contains(it) }
        val hasWeakMarker = WEAK_CAPTCHA_WIDGET_MARKERS.any { lower.contains(it) }
        if (!hasHardMarker && !hasWeakMarker) return false

        // Genuine CAPTCHA / Cloudflare challenge gates never ship full editorial article paragraphs.
        val bodyOnly = stripStructuralChrome(body)
        val editorialParagraphs = extractEditorialParagraphs(bodyOnly)
        if (editorialParagraphs.size >= MIN_PROSE_PARAGRAPHS_TO_DISPROVE_CAPTCHA &&
            editorialParagraphs.sumOf { countWords(it) } >= MIN_PROSE_WORDS_TO_DISPROVE_CAPTCHA
        ) {
            return false
        }

        if (hasHardMarker) return true

        // Weak widget markers (g-recaptcha / hcaptcha / "one more step" / "too many requests"):
        // Large (>100 KB) pages are real sites/archives (even if truncated in <head>), not interstitials.
        if (body.length > MAX_WEAK_CAPTCHA_INTERSTITIAL_CHARS) {
            return false
        }

        // If the page explicitly declares article metadata and lacks a challenge title, it's a real article page.
        val pageTitleLower = HTML_TITLE_EXTRACT_REGEX.find(body)?.groupValues?.getOrNull(1)
            ?.lowercase()?.trim().orEmpty()
        val hasChallengeTitle = CHALLENGE_TITLE_KEYWORDS.any { pageTitleLower.contains(it) }
        if (!hasChallengeTitle && ARTICLE_METADATA_MARKERS.any { lower.contains(it) }) {
            return false
        }

        return true
    }

    internal fun formatWaybackTimestamp(timestamp: String): String {
        return if (timestamp.length >= 8) {
            "${timestamp.substring(0, 4)}-${timestamp.substring(4, 6)}-${timestamp.substring(6, 8)}"
        } else {
            timestamp
        }
    }

    private fun normalizeUrlForComparison(url: String): String {
        return url.trim()
            .lowercase()
            .removePrefix("https://")
            .removePrefix("http://")
            .removePrefix("www.")
            .substringBefore("#")
            .trimEnd('/')
    }

    private data class FetchResult(
        val code: Int,
        val body: String,
        val locationHeader: String? = null,
        val contentType: String? = null,
        val bytesRead: Int = 0,
        val wasTruncated: Boolean = false
    )

    private fun fetchText(
        url: String,
        maxBytes: Long,
        followSafeRedirects: Boolean = false,
        traceCategory: String,
        traces: MutableList<NetworkTraceEntry>
    ): FetchResult {
        var currentUrl = url
        var hops = 0

        while (hops <= 3) {
            val blockReason = UrlSecurityValidator.validateRedirectTarget(currentUrl)
            if (blockReason != null) {
                traces.add(
                    NetworkTraceRecorder.record(
                        category = traceCategory,
                        method = "GET",
                        url = currentUrl,
                        note = "blocked: $blockReason"
                    )
                )
                return FetchResult(code = 0, body = "")
            }

            val request = Request.Builder()
                .url(currentUrl)
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/json,text/html,application/xhtml+xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "en-US,en;q=0.9")
                .get()
                .build()

            var nextRedirect: String? = null
            var result: FetchResult? = null
            val reqStartMs = System.currentTimeMillis()

            client.newCall(request).execute().use { response ->
                val durationMs = System.currentTimeMillis() - reqStartMs
                val code = response.code
                val loc = response.header("Location")?.trim()
                val contentType = response.header("Content-Type")

                if (followSafeRedirects && code in 300..399 && !loc.isNullOrBlank() && hops < 3) {
                    val resolved = UrlExpander.resolveRedirectLocation(currentUrl, loc)
                    traces.add(
                        NetworkTraceRecorder.record(
                            category = traceCategory,
                            method = "GET",
                            url = currentUrl,
                            statusCode = code,
                            durationMs = durationMs,
                            contentType = contentType,
                            locationHeader = loc,
                            note = "following redirect hop ${hops + 1}"
                        )
                    )
                    if (UrlSecurityValidator.validateRedirectTarget(resolved) == null) {
                        nextRedirect = resolved
                    } else {
                        result = FetchResult(code = code, body = "", locationHeader = loc)
                    }
                } else {
                    val lowerCt = contentType.orEmpty().lowercase()
                    val readable = lowerCt.isEmpty() ||
                        lowerCt.contains("json") ||
                        lowerCt.contains("html") ||
                        lowerCt.contains("text") ||
                        lowerCt.contains("xml")
                    var text = ""
                    var bytesRead = 0
                    var wasTruncated = false

                    if (readable) {
                        try {
                            response.body?.source()?.let { source ->
                                val hasMoreBeyondCap = source.request(maxBytes + 1L)
                                val available = source.buffer.size
                                val toRead = minOf(available, maxBytes)
                                wasTruncated = hasMoreBeyondCap || available > maxBytes
                                bytesRead = toRead.toInt()
                                text = source.buffer.clone().readString(toRead, StandardCharsets.UTF_8)
                            }
                        } catch (_: Exception) {
                            text = ""
                        }
                    }

                    val note = buildList {
                        if (wasTruncated) add("truncated@${maxBytes / 1024}KB")
                        if (isCaptchaPage(text, contentType)) add("captcha")
                    }.joinToString(", ").ifBlank { null }

                    val preview = if (code != 200 || lowerCt.contains("json")) {
                        text.take(120)
                    } else {
                        null
                    }

                    traces.add(
                        NetworkTraceRecorder.record(
                            category = traceCategory,
                            method = "GET",
                            url = currentUrl,
                            statusCode = code,
                            durationMs = durationMs,
                            responseBytes = bytesRead,
                            contentType = contentType,
                            locationHeader = loc,
                            note = note,
                            responsePreview = preview
                        )
                    )

                    result = FetchResult(
                        code = code,
                        body = text,
                        locationHeader = loc,
                        contentType = contentType,
                        bytesRead = bytesRead,
                        wasTruncated = wasTruncated
                    )
                }
            }

            if (nextRedirect != null) {
                currentUrl = nextRedirect!!
                hops++
            } else {
                return result ?: FetchResult(code = 0, body = "")
            }
        }
        return FetchResult(code = 0, body = "")
    }

    private fun urlEncode(value: String): String {
        return URLEncoder.encode(value, StandardCharsets.UTF_8.name())
    }
}
