package com.example.cleaner

import com.example.model.AccessAssessment
import com.example.model.ArchiveValidationStatus
import com.example.model.SyndicatedRejectedCandidate
import com.example.model.SyndicatedReprintCandidate
import com.example.model.SyndicatedSourcePlatform
import com.example.model.SyndicatedSourceReport
import com.example.model.SyndicatedSourceScanStatus
import com.example.model.WebSearchHandoffLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * General-purpose, zero-API-key Syndicated Free Reprint Discovery & Strict Verification Engine.
 *
 * Discovers free, non-paywalled syndicated reprints of paywalled articles across any publisher
 * (e.g. Seattle Times -> Chronline, Bloomberg -> Yahoo Finance, WaPo -> MSN, Tribune/AP/McClatchy
 * regional partner newspapers) using three concurrent public on-device channels:
 *  1) Bing News RSS (`www.bing.com/news/search?format=rss`)
 *  2) Google News RSS (`news.google.com/rss/search`) with offline URL decode + domain-bridge fallback
 *  3) DuckDuckGo HTML (`html.duckduckgo.com/html/`)
 *
 * Enforces a strict two-stage verification gate so ONLY genuinely unlocked, verified reprints of
 * the exact same article are surfaced (never paywalled mirrors or unrelated topic summaries).
 */
object SyndicatedReprintDiscoveryEngine {

    private const val MAX_FEED_BYTES = 256 * 1024L
    private const val MAX_VERIFY_HTML_BYTES = 320 * 1024L
    private const val MAX_LIVE_VERIFICATIONS = 5
    private const val MAX_GOOGLE_RESOLUTIONS = 4

    private const val BROWSER_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"

    private val NON_ALNUM_REGEX = Regex("""[^a-z0-9]+""")
    private val HTML_TAG_REGEX = Regex("""<[^>]+>""")
    private val WHITESPACE_REGEX = Regex("""\s+""")

    private val RSS_ITEM_REGEX = Regex(
        """<item\b[^>]*>(.*?)</item>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val XML_TITLE_REGEX = Regex(
        """<title[^>]*>(?:<!\[CDATA\[)?(.*?)(?:\]\]>)?</title>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val XML_LINK_REGEX = Regex(
        """<link[^>]*>(?:<!\[CDATA\[)?(.*?)(?:\]\]>)?</link>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val XML_PUBDATE_REGEX = Regex(
        """<pubDate[^>]*>(.*?)</pubDate>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val XML_SOURCE_REGEX = Regex(
        """<(?:News:Source|source)(?:\s+[^>]*?url\s*=\s*["']([^"']+)["'][^>]*)?>(?:<!\[CDATA\[)?(.*?)(?:\]\]>)?</(?:News:Source|source)>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val XML_DESCRIPTION_REGEX = Regex(
        """<description[^>]*>(?:<!\[CDATA\[)?(.*?)(?:\]\]>)?</description>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val DDG_RESULT_LINK_REGEX = Regex(
        """<a[^>]+class\s*=\s*["'][^"']*result__a[^"']*["'][^>]+href\s*=\s*["']([^"']+)["'][^>]*>(.*?)</a>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val DDG_RESULT_LINK_HREF_FIRST_REGEX = Regex(
        """<a[^>]+href\s*=\s*["']([^"']+)["'][^>]+class\s*=\s*["'][^"']*result__a[^"']*["'][^>]*>(.*?)</a>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val CANONICAL_LINK_REGEX = Regex(
        """<link[^>]+rel\s*=\s*["']canonical["'][^>]+href\s*=\s*["']([^"']+)["']""",
        RegexOption.IGNORE_CASE
    )
    private val CANONICAL_LINK_HREF_FIRST_REGEX = Regex(
        """<link[^>]+href\s*=\s*["']([^"']+)["'][^>]+rel\s*=\s*["']canonical["']""",
        RegexOption.IGNORE_CASE
    )
    private val H1_REGEX = Regex(
        """<h1(?:\s[^>]*)?>(.*?)</h1>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val EMBEDDED_HTTP_URL_REGEX = Regex("""https?://[^\s"'<>\\^\x00-\x1F\x7F]+""")

    private val US_STATE_ABBREVIATIONS: Map<String, List<String>> = mapOf(
        "al" to listOf("alabama"),
        "ak" to listOf("alaska"),
        "az" to listOf("arizona"),
        "ar" to listOf("arkansas"),
        "ca" to listOf("california"),
        "co" to listOf("colorado"),
        "ct" to listOf("connecticut"),
        "de" to listOf("delaware"),
        "fl" to listOf("florida"),
        "ga" to listOf("georgia"),
        "hi" to listOf("hawaii"),
        "id" to listOf("idaho"),
        "il" to listOf("illinois"),
        "in" to listOf("indiana"),
        "ia" to listOf("iowa"),
        "ks" to listOf("kansas"),
        "ky" to listOf("kentucky"),
        "la" to listOf("louisiana"),
        "me" to listOf("maine"),
        "md" to listOf("maryland"),
        "ma" to listOf("massachusetts"),
        "mi" to listOf("michigan"),
        "mn" to listOf("minnesota"),
        "ms" to listOf("mississippi"),
        "mo" to listOf("missouri"),
        "mt" to listOf("montana"),
        "ne" to listOf("nebraska"),
        "nv" to listOf("nevada"),
        "nh" to listOf("new", "hampshire"),
        "nj" to listOf("new", "jersey"),
        "nm" to listOf("new", "mexico"),
        "ny" to listOf("new", "york"),
        "nc" to listOf("north", "carolina"),
        "nd" to listOf("north", "dakota"),
        "oh" to listOf("ohio"),
        "ok" to listOf("oklahoma"),
        "or" to listOf("oregon"),
        "pa" to listOf("pennsylvania"),
        "ri" to listOf("rhode", "island"),
        "sc" to listOf("south", "carolina"),
        "sd" to listOf("south", "dakota"),
        "tn" to listOf("tennessee"),
        "tx" to listOf("texas"),
        "ut" to listOf("utah"),
        "vt" to listOf("vermont"),
        "va" to listOf("virginia"),
        "wa" to listOf("washington"),
        "wv" to listOf("west", "virginia"),
        "wi" to listOf("wisconsin"),
        "wy" to listOf("wyoming"),
        "dc" to listOf("washington", "dc")
    )

    // Two-letter codes that are also everyday English words ("in", "or", "me", "hi", "id", "oh", "ok", "la", "de", "ma", "pa", "al")
    // should NOT be expanded unless unambiguous state codes.
    private val UNAMBIGUOUS_STATE_ABBREVIATIONS: Map<String, List<String>> = US_STATE_ABBREVIATIONS - setOf(
        "in", "or", "me", "hi", "id", "oh", "ok", "la", "de", "ma", "pa", "al", "co", "ar"
    )

    private val STATE_NAMES_SET: Set<String> = US_STATE_ABBREVIATIONS.values.flatten().toSet()

    private val STOP_WORDS: Set<String> = setOf(
        "the", "and", "for", "that", "this", "with", "from", "into", "over", "under",
        "about", "after", "before", "between", "through", "during", "without", "within",
        "your", "our", "their", "its", "are", "was", "were", "has", "have", "had",
        "will", "would", "could", "should", "may", "might", "can", "not", "but",
        "how", "why", "what", "when", "where", "who", "new", "more", "most", "out",
        "of", "in", "to", "on", "at", "by", "as", "is", "it", "an", "a", "be", "or"
    )

    private val GENERIC_SLUG_SEGMENTS: Set<String> = setOf(
        "news", "local", "national", "world", "business", "tech", "technology", "politics",
        "opinion", "sports", "entertainment", "lifestyle", "health", "science", "climate",
        "climate-lab", "seattle-news", "us-news", "article", "articles", "story", "stories",
        "post", "posts", "content", "index", "amp", "html", "htm", "live", "video"
    )

    private val EXCLUDED_NON_REPRINT_DOMAINS: Set<String> = setOf(
        // Archives (handled separately by ArchiveLookupEngine)
        "archive.org", "web.archive.org", "archive.today", "archive.ph", "archive.is",
        "archive.md", "archive.li", "archive.vn", "archive.fo", "perma.cc", "ghostarchive.org",
        // Social / forums / video / search engines
        "reddit.com", "old.reddit.com", "x.com", "twitter.com", "bsky.app",
        "facebook.com", "m.facebook.com", "instagram.com", "threads.net", "threads.com",
        "youtube.com", "youtu.be", "tiktok.com", "linkedin.com", "pinterest.com",
        "news.ycombinator.com", "wikipedia.org", "google.com", "news.google.com",
        "bing.com", "duckduckgo.com", "t.co", "bit.ly", "tinyurl.com",
        "apple.news", "flipboard.com", "smartnews.com", "ground.news", "allsides.com",
        "muckrack.com", "pressreader.com"
    )

    private val WIRE_SYNDICATION_MARKERS: List<Pair<String, String>> = listOf(
        "tribune news service" to "TNS WIRE CREDIT",
        "tribune content agency" to "TCA WIRE CREDIT",
        "associated press" to "AP WIRE CREDIT",
        "mcclatchy" to "MCCLATCHY WIRE",
        "washington post news service" to "WAPO WIRE CREDIT",
        "new york times news service" to "NYT WIRE CREDIT",
        "bloomberg news" to "BLOOMBERG WIRE",
        "bloomberg opinion" to "BLOOMBERG WIRE",
        "reuters" to "REUTERS WIRE",
        "originally published" to "REPRINT CREDIT",
        "republished with permission" to "REPRINT CREDIT",
        "distributed by" to "SYNDICATED CREDIT",
        "syndicated" to "SYNDICATED CREDIT"
    )

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(UrlSecurityValidator.SafePublicDns)
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .callTimeout(12, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

    data class ArticleFingerprint(
        val originalUrl: String,
        val originalHost: String,
        val originalBaseDomain: String,
        val headline: String,
        val normalizedTokens: List<String>,
        val publisherName: String?,
        val authors: List<String>,
        val leadText: String?,
        val publishedDate: String?
    )

    internal data class RawDiscoveryItem(
        val url: String,
        val title: String,
        val outletName: String,
        val sourceDomainHint: String? = null,
        val publishedAtDisplay: String? = null,
        val platform: SyndicatedSourcePlatform,
        val preliminarySimilarity: Double = 0.0
    )

    data class DiscoveryOutcome(
        val fingerprintHeadline: String?,
        val sourceReports: List<SyndicatedSourceReport>,
        val candidates: List<SyndicatedReprintCandidate>,
        val rejectedCandidates: List<SyndicatedRejectedCandidate>,
        val webSearchLinks: List<WebSearchHandoffLink>
    )

    internal data class CandidateVerificationResult(
        val verifiedCandidate: SyndicatedReprintCandidate? = null,
        val rejectedCandidate: SyndicatedRejectedCandidate? = null
    )

    // ─────────────────────────────────────────────────────────────────────────────
    // Article Fingerprint & Abbreviation-Aware Normalization
    // ─────────────────────────────────────────────────────────────────────────────

    fun extractArticleFingerprint(
        targetUrl: String,
        assessment: AccessAssessment?
    ): ArticleFingerprint? {
        val trimmed = targetUrl.trim()
        if (!UrlSecurityValidator.isSafeHttpUrl(trimmed)) return null

        val host = UrlSecurityValidator.extractHost(trimmed)
        val baseDomain = extractBaseDomain(host)
        val knownPublisher = AccessRestrictionDetector.findKnownPublisher(host)?.second
        val publisherName = assessment?.detectedPublisherName?.takeIf { it.isNotBlank() } ?: knownPublisher

        val slugHeadline = extractHeadlineFromUrlSlug(trimmed)
        val rawHeadline = ArchiveShareFormatter.sanitizeTitle(assessment?.detectedTitle)
            ?: slugHeadline
            ?: return null

        val tokens = normalizeHeadlineTokens(rawHeadline)
        if (tokens.size < 3) {
            val fallbackTokens = slugHeadline?.let { normalizeHeadlineTokens(it) }.orEmpty()
            if (fallbackTokens.size < 3) return null
            return ArticleFingerprint(
                originalUrl = trimmed,
                originalHost = host,
                originalBaseDomain = baseDomain,
                headline = slugHeadline!!,
                normalizedTokens = fallbackTokens,
                publisherName = publisherName,
                authors = assessment?.detectedAuthors.orEmpty(),
                leadText = assessment?.detectedLeadText,
                publishedDate = assessment?.detectedPublishedDate
            )
        }

        return ArticleFingerprint(
            originalUrl = trimmed,
            originalHost = host,
            originalBaseDomain = baseDomain,
            headline = rawHeadline,
            normalizedTokens = tokens,
            publisherName = publisherName,
            authors = assessment?.detectedAuthors.orEmpty(),
            leadText = assessment?.detectedLeadText,
            publishedDate = assessment?.detectedPublishedDate
        )
    }

    /**
     * Extracts a human-readable headline from the article URL path slug as a fallback
     * when the original publisher blocked HTML probing or Offline-Only Mode skipped it.
     */
    internal fun extractHeadlineFromUrlSlug(url: String): String? {
        return try {
            val path = URLDecoder.decode(URI(url.trim()).rawPath.orEmpty(), StandardCharsets.UTF_8.name())
            val segments = path.split('/').filter { it.isNotBlank() }
            if (segments.isEmpty()) return null

            val bestSlug = segments
                .map { seg ->
                    seg.replace(Regex("""\.(html?|php|aspx?|jsp|cfm)$""", RegexOption.IGNORE_CASE), "")
                        .replace(Regex("""[,_-]\d{4,}$"""), "")
                        .replace(Regex("""^\d{4,}[_-]"""), "")
                }
                .filter { seg ->
                    seg.length >= 12 &&
                        (seg.contains('-') || seg.contains('_')) &&
                        seg.lowercase() !in GENERIC_SLUG_SEGMENTS &&
                        !seg.all { it.isDigit() || it == '-' || it == '_' }
                }
                .maxByOrNull { it.length }
                ?: return null

            val words = bestSlug.split('-', '_')
                .map { it.trim() }
                .filter { it.isNotBlank() }
            if (words.size < 3) return null
            words.joinToString(" ")
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Normalizes headline text into distinctive content tokens while expanding unambiguous
     * US state abbreviations (`WA` -> `washington`, `CA` -> `california`, etc.) and stripping
     * redundant `"state"` after a state name (`Washington state` -> `washington`) so copy-edited
     * syndicated headlines match cleanly.
     */
    internal fun normalizeHeadlineTokens(text: String): List<String> {
        val cleaned = ArchiveShareFormatter.decodeHtmlEntities(text)
            .lowercase()
            .replace("u.s.", "us")
            .replace("u.k.", "uk")
            .replace("'", "")
            .replace("\u2019", "")
            .replace("&", " and ")

        val rawWords = NON_ALNUM_REGEX.split(cleaned).filter { it.isNotBlank() }
        val expanded = mutableListOf<String>()

        for (i in rawWords.indices) {
            val word = rawWords[i]
            val stateExpansion = UNAMBIGUOUS_STATE_ABBREVIATIONS[word]
            if (stateExpansion != null) {
                expanded.addAll(stateExpansion)
                continue
            }
            // Drop trailing "state" immediately after a US state name ("washington state" -> "washington")
            if (word == "state" && expanded.lastOrNull() in STATE_NAMES_SET) {
                continue
            }
            if (word in STOP_WORDS) continue
            if (word.length < 2) continue
            if (word.length == 2 && word !in setOf("us", "uk", "ai", "ev", "eu", "un")) continue
            expanded.add(word)
        }
        return expanded
    }

    /**
     * Builds abbreviation-tolerant search queries that exclude the original paywalled domain
     * and survive minor headline edits (like `WA` vs `Washington state`).
     */
    internal fun buildSearchQueries(fingerprint: ArticleFingerprint): List<String> {
        val rawWords = NON_ALNUM_REGEX.split(
            ArchiveShareFormatter.decodeHtmlEntities(fingerprint.headline)
                .lowercase()
                .replace("'", "")
                .replace("\u2019", "")
        ).filter { it.isNotBlank() }

        // Primary query: drop stop words and 2-letter state abbreviations so search engines match BOTH
        // abbreviated ("WA") and expanded ("Washington state") headlines!
        val broadTokens = rawWords.filter { word ->
            word.length >= 3 &&
                word !in STOP_WORDS &&
                word !in UNAMBIGUOUS_STATE_ABBREVIATIONS.keys &&
                word != "state"
        }.distinct().take(9)

        val excludeSite = if (fingerprint.originalBaseDomain.isNotBlank()) {
            " -site:${fingerprint.originalBaseDomain}"
        } else {
            ""
        }

        val queries = mutableListOf<String>()
        if (broadTokens.size >= 3) {
            queries.add("${broadTokens.joinToString(" ")}$excludeSite")
        }

        // Secondary query: contiguous 4-word core phrase (avoiding abbreviations) + 2 tail words
        val cleanPhraseWords = rawWords.filter { it !in UNAMBIGUOUS_STATE_ABBREVIATIONS.keys }
        if (cleanPhraseWords.size >= 6) {
            val phrase = cleanPhraseWords.take(4).joinToString(" ")
            val tail = broadTokens.drop(4).take(3).joinToString(" ")
            val phraseQuery = if (tail.isNotBlank()) {
                "\"$phrase\" $tail$excludeSite"
            } else {
                "\"$phrase\"$excludeSite"
            }
            queries.add(phraseQuery)
        }

        if (queries.isEmpty() && fingerprint.normalizedTokens.isNotEmpty()) {
            queries.add("${fingerprint.normalizedTokens.take(8).joinToString(" ")}$excludeSite")
        }

        return queries.distinct().take(2)
    }

    fun buildWebSearchHandoffLinks(
        targetUrl: String,
        assessment: AccessAssessment?
    ): List<WebSearchHandoffLink> {
        val fp = extractArticleFingerprint(targetUrl, assessment) ?: return emptyList()
        val query = buildSearchQueries(fp).firstOrNull() ?: return emptyList()
        val encoded = urlEncode(query)
        return listOf(
            WebSearchHandoffLink(
                label = "Google Reprints",
                engineName = "google_syndicate",
                url = "https://www.google.com/search?q=$encoded"
            ),
            WebSearchHandoffLink(
                label = "Bing News",
                engineName = "bing_syndicate",
                url = "https://www.bing.com/news/search?q=$encoded"
            ),
            WebSearchHandoffLink(
                label = "DuckDuckGo",
                engineName = "ddg_syndicate",
                url = "https://duckduckgo.com/?q=$encoded"
            )
        )
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // Main Concurrent Discovery & Strict Two-Stage Verification Entry Point
    // ─────────────────────────────────────────────────────────────────────────────

    suspend fun discoverSyndicatedReprints(
        targetUrl: String,
        assessment: AccessAssessment?,
        onSourceReportUpdate: (SyndicatedSourceReport) -> Unit = {},
        onCandidatesUpdate: (List<SyndicatedReprintCandidate>) -> Unit = {}
    ): DiscoveryOutcome = withContext(Dispatchers.IO) {
        val trimmedTarget = targetUrl.trim()
        val webSearchLinks = buildWebSearchHandoffLinks(trimmedTarget, assessment)

        if (UrlSecurityValidator.validateRedirectTarget(trimmedTarget) != null) {
            val blockedReports = SyndicatedSourcePlatform.entries.map { platform ->
                SyndicatedSourceReport(
                    platform = platform,
                    status = SyndicatedSourceScanStatus.ERROR,
                    shortStatusLabel = "BLOCKED URL",
                    detail = "Target URL blocked by SSRF/scheme guard"
                )
            }
            return@withContext DiscoveryOutcome(null, blockedReports, emptyList(), emptyList(), webSearchLinks)
        }

        val fingerprint = extractArticleFingerprint(trimmedTarget, assessment)
        if (fingerprint == null) {
            val noHeadlineReports = SyndicatedSourcePlatform.entries.map { platform ->
                SyndicatedSourceReport(
                    platform = platform,
                    status = SyndicatedSourceScanStatus.NONE_FOUND,
                    shortStatusLabel = "NO HEADLINE",
                    detail = "Could not extract an article headline or descriptive URL slug to search for syndicated reprints."
                )
            }
            return@withContext DiscoveryOutcome(null, noHeadlineReports, emptyList(), emptyList(), webSearchLinks)
        }

        val queries = buildSearchQueries(fingerprint)

        // Stage 1: Query Bing News RSS, Google News RSS, and DuckDuckGo HTML in parallel
        val (initialReports, rawItems) = coroutineScope {
            val bingTask = async {
                searchBingNewsRss(fingerprint, queries).also { onSourceReportUpdate(it.first) }
            }
            val googleTask = async {
                searchGoogleNewsRss(fingerprint, queries).also { onSourceReportUpdate(it.first) }
            }
            val ddgTask = async {
                searchDuckDuckGoHtml(fingerprint, queries).also { onSourceReportUpdate(it.first) }
            }

            val results = listOf(bingTask, googleTask, ddgTask).awaitAll()
            val reports = results.map { it.first }.sortedBy { it.platform.rank }
            val items = results.flatMap { it.second }
            reports to items
        }

        // Pre-filter, deduplicate by canonicalized URL, and select top candidates for live verification
        val rejectedList = mutableListOf<SyndicatedRejectedCandidate>()
        val dedupedEligible = mutableListOf<RawDiscoveryItem>()
        val seenUrls = HashSet<String>()

        val sortedRaw = rawItems.sortedWith(
            compareByDescending<RawDiscoveryItem> { it.preliminarySimilarity }
                .thenBy { it.platform.rank }
        )

        for (item in sortedRaw) {
            val cleanedCandidateUrl = LinkCleaner.cleanSingleUrl(
                rawUrl = item.url,
                keepAmazonAffiliate = false,
                strictMode = false
            ).cleanedUrl
            if (!UrlSecurityValidator.isSafeHttpUrl(cleanedCandidateUrl)) continue

            val host = UrlSecurityValidator.extractHost(cleanedCandidateUrl)
            val baseDomain = extractBaseDomain(host)
            val exclusionReason = checkDomainExclusionReason(host, baseDomain, fingerprint.originalBaseDomain)
            if (exclusionReason != null) {
                continue
            }

            val dedupKey = normalizeUrlForDedup(cleanedCandidateUrl)
            if (!seenUrls.add(dedupKey)) continue

            if (item.preliminarySimilarity < 0.40) {
                rejectedList.add(
                    SyndicatedRejectedCandidate(
                        url = cleanedCandidateUrl,
                        domain = baseDomain,
                        outletName = item.outletName.ifBlank { baseDomain },
                        title = item.title,
                        rejectionReason = "Headline too dissimilar (${(item.preliminarySimilarity * 100).toInt()}%) — likely unrelated coverage",
                        headlineSimilarityPercent = (item.preliminarySimilarity * 100).toInt()
                    )
                )
                continue
            }

            dedupedEligible.add(item.copy(url = cleanedCandidateUrl))
        }

        val toVerify = dedupedEligible.take(MAX_LIVE_VERIFICATIONS)
        if (toVerify.isEmpty()) {
            val finalizedReports = initialReports.map { report ->
                if (report.status == SyndicatedSourceScanStatus.CHECKING) {
                    report.copy(status = SyndicatedSourceScanStatus.NONE_FOUND)
                } else {
                    report
                }
            }
            return@withContext DiscoveryOutcome(
                fingerprintHeadline = fingerprint.headline,
                sourceReports = finalizedReports,
                candidates = emptyList(),
                rejectedCandidates = sortAndCapRejectedCandidates(rejectedList, limit = 12),
                webSearchLinks = webSearchLinks
            )
        }

        // Stage 2: Strict concurrent live HTML verification (Open-access full prose + Reprint identity proof)
        val verificationResults = coroutineScope {
            toVerify.map { item ->
                async { verifyCandidateLive(item, fingerprint) }
            }.awaitAll()
        }

        val verifiedCandidates = verificationResults
            .mapNotNull { it.verifiedCandidate }
            .sortedWith(
                compareByDescending<SyndicatedReprintCandidate> { it.headlineSimilarityPercent }
                    .thenByDescending { it.matchProofs.size }
                    .thenBy { it.sourcePlatform.rank }
            )

        verificationResults.mapNotNull { it.rejectedCandidate }.forEach { rejectedList.add(it) }

        if (verifiedCandidates.isNotEmpty()) {
            onCandidatesUpdate(verifiedCandidates)
        }

        // Update per-source report statuses to reflect verified reprints vs filtered non-reprints
        val verifiedByPlatform = verifiedCandidates.groupBy { it.sourcePlatform }
        val finalizedReports = initialReports.map { report ->
            val verifiedCount = verifiedByPlatform[report.platform]?.size ?: 0
            when {
                verifiedCount > 0 -> report.copy(
                    status = SyndicatedSourceScanStatus.FOUND,
                    verifiedReprintCount = verifiedCount,
                    shortStatusLabel = "$verifiedCount VERIFIED · ${report.scannedResultsCount} ITEMS",
                    detail = "Confirmed $verifiedCount verified free syndicated reprint(s) from ${report.scannedResultsCount} result(s)."
                )
                report.status == SyndicatedSourceScanStatus.RATE_LIMITED ||
                    report.status == SyndicatedSourceScanStatus.ERROR -> report
                else -> report.copy(
                    status = SyndicatedSourceScanStatus.NONE_FOUND,
                    verifiedReprintCount = 0,
                    shortStatusLabel = "0 REPRINTS · ${report.scannedResultsCount} ITEMS",
                    detail = if (report.scannedResultsCount > 0) {
                        "Scanned ${report.scannedResultsCount} item(s); none passed strict unlocked reprint verification."
                    } else {
                        "No matching syndicated results returned."
                    }
                )
            }
        }
        finalizedReports.forEach(onSourceReportUpdate)

        DiscoveryOutcome(
            fingerprintHeadline = fingerprint.headline,
            sourceReports = finalizedReports,
            candidates = verifiedCandidates,
            rejectedCandidates = sortAndCapRejectedCandidates(rejectedList, limit = 15),
            webSearchLinks = webSearchLinks
        )
    }

    internal fun sortAndCapRejectedCandidates(
        candidates: List<SyndicatedRejectedCandidate>,
        limit: Int = 15
    ): List<SyndicatedRejectedCandidate> {
        return candidates
            .sortedWith(
                compareByDescending<SyndicatedRejectedCandidate> { it.headlineSimilarityPercent }
                    .thenBy { it.outletName.lowercase(Locale.US) }
                    .thenBy { it.domain.lowercase(Locale.US) }
            )
            .take(limit)
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // Source 1: Bing News RSS (`www.bing.com/news/search?format=rss`)
    // ─────────────────────────────────────────────────────────────────────────────

    private fun searchBingNewsRss(
        fingerprint: ArticleFingerprint,
        queries: List<String>
    ): Pair<SyndicatedSourceReport, List<RawDiscoveryItem>> {
        val startMs = System.currentTimeMillis()
        val traces = mutableListOf<NetworkTraceEntry>()
        val category = SyndicatedSourcePlatform.BING_NEWS.traceCategory
        val executed = mutableListOf<String>()
        val discovered = mutableListOf<RawDiscoveryItem>()
        var lastHttpCode: Int? = null
        var hitRateLimit = false

        return try {
            for (query in queries) {
                executed.add(query)
                val endpoint = "https://www.bing.com/news/search?q=${urlEncode(query)}&format=rss"
                val resp = fetchText(endpoint, MAX_FEED_BYTES, category, traces)
                lastHttpCode = resp.code.takeIf { it > 0 } ?: lastHttpCode

                when (resp.code) {
                    200 -> {
                        val parsed = parseBingNewsRss(resp.body, fingerprint)
                        discovered.addAll(parsed)
                        if (parsed.any { it.preliminarySimilarity >= 0.72 }) break
                    }
                    429, 403 -> {
                        hitRateLimit = true
                        break
                    }
                }
            }

            val durationMs = System.currentTimeMillis() - startMs
            val report = when {
                hitRateLimit -> SyndicatedSourceReport(
                    platform = SyndicatedSourcePlatform.BING_NEWS,
                    status = SyndicatedSourceScanStatus.RATE_LIMITED,
                    shortStatusLabel = "HTTP ${lastHttpCode ?: 429} · THROTTLED",
                    detail = "Bing News RSS throttled automated lookup — use Bing News web search below.",
                    scannedResultsCount = discovered.size,
                    queriesExecuted = executed,
                    durationMs = durationMs,
                    httpStatusCode = lastHttpCode,
                    traceEntries = traces.toList()
                )
                lastHttpCode != null && lastHttpCode != 200 -> SyndicatedSourceReport(
                    platform = SyndicatedSourcePlatform.BING_NEWS,
                    status = SyndicatedSourceScanStatus.ERROR,
                    shortStatusLabel = "HTTP $lastHttpCode · ERR",
                    detail = "Bing News RSS returned HTTP $lastHttpCode.",
                    scannedResultsCount = discovered.size,
                    queriesExecuted = executed,
                    durationMs = durationMs,
                    httpStatusCode = lastHttpCode,
                    traceEntries = traces.toList()
                )
                else -> SyndicatedSourceReport(
                    platform = SyndicatedSourcePlatform.BING_NEWS,
                    status = if (discovered.isNotEmpty()) SyndicatedSourceScanStatus.CHECKING else SyndicatedSourceScanStatus.NONE_FOUND,
                    shortStatusLabel = if (discovered.isNotEmpty()) "VERIFYING ${discovered.size}..." else "0 ITEMS",
                    detail = "Fetched ${discovered.size} Bing News RSS item(s).",
                    scannedResultsCount = discovered.size,
                    queriesExecuted = executed,
                    durationMs = durationMs,
                    httpStatusCode = lastHttpCode ?: 200,
                    traceEntries = traces.toList()
                )
            }
            report to discovered
        } catch (e: Exception) {
            SyndicatedSourceReport(
                platform = SyndicatedSourcePlatform.BING_NEWS,
                status = SyndicatedSourceScanStatus.ERROR,
                shortStatusLabel = "ERR · ${e.javaClass.simpleName.take(12)}",
                detail = "Bing News RSS failed (${e.javaClass.simpleName}).",
                queriesExecuted = executed,
                durationMs = System.currentTimeMillis() - startMs,
                traceEntries = traces.toList()
            ) to emptyList()
        }
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // Source 2: Google News RSS (`news.google.com/rss/search`) + Domain Bridge
    // ─────────────────────────────────────────────────────────────────────────────

    private fun searchGoogleNewsRss(
        fingerprint: ArticleFingerprint,
        queries: List<String>
    ): Pair<SyndicatedSourceReport, List<RawDiscoveryItem>> {
        val startMs = System.currentTimeMillis()
        val traces = mutableListOf<NetworkTraceEntry>()
        val category = SyndicatedSourcePlatform.GOOGLE_NEWS.traceCategory
        val executed = mutableListOf<String>()
        val rawFeedEntries = mutableListOf<RawDiscoveryItem>()
        var lastHttpCode: Int? = null
        var hitRateLimit = false

        return try {
            for (query in queries) {
                executed.add(query)
                val endpoint = "https://news.google.com/rss/search?q=${urlEncode(query)}&hl=en-US&gl=US&ceid=US:en"
                val resp = fetchText(endpoint, MAX_FEED_BYTES, category, traces)
                lastHttpCode = resp.code.takeIf { it > 0 } ?: lastHttpCode

                when (resp.code) {
                    200 -> {
                        val parsed = parseGoogleNewsRss(resp.body, fingerprint)
                        rawFeedEntries.addAll(parsed)
                        if (parsed.any { it.preliminarySimilarity >= 0.72 }) break
                    }
                    429, 403 -> {
                        hitRateLimit = true
                        break
                    }
                }
            }

            // Pre-filter Google News items by `<source url>` domain & headline similarity BEFORE resolving redirects!
            val eligibleToResolve = rawFeedEntries
                .filter { item ->
                    val hintHost = item.sourceDomainHint?.let { UrlSecurityValidator.extractHost(it) }.orEmpty()
                    val hintBase = if (hintHost.isNotBlank()) extractBaseDomain(hintHost) else ""
                    val excluded = hintBase.isNotBlank() &&
                        checkDomainExclusionReason(hintHost, hintBase, fingerprint.originalBaseDomain) != null
                    !excluded && item.preliminarySimilarity >= 0.45
                }
                .sortedByDescending { it.preliminarySimilarity }
                .distinctBy { "${it.sourceDomainHint.orEmpty()}|${it.title.lowercase()}" }
                .take(MAX_GOOGLE_RESOLUTIONS)

            val resolvedItems = mutableListOf<RawDiscoveryItem>()
            for (entry in eligibleToResolve) {
                val resolvedUrl = resolveGoogleNewsItemUrl(entry, traces, category)
                if (resolvedUrl != null && UrlSecurityValidator.isSafeHttpUrl(resolvedUrl)) {
                    resolvedItems.add(entry.copy(url = resolvedUrl))
                }
            }

            val durationMs = System.currentTimeMillis() - startMs
            val report = when {
                hitRateLimit -> SyndicatedSourceReport(
                    platform = SyndicatedSourcePlatform.GOOGLE_NEWS,
                    status = SyndicatedSourceScanStatus.RATE_LIMITED,
                    shortStatusLabel = "HTTP ${lastHttpCode ?: 429} · THROTTLED",
                    detail = "Google News RSS throttled automated lookup — use Google Reprints button below.",
                    scannedResultsCount = rawFeedEntries.size,
                    queriesExecuted = executed,
                    durationMs = durationMs,
                    httpStatusCode = lastHttpCode,
                    traceEntries = traces.toList()
                )
                lastHttpCode != null && lastHttpCode != 200 -> SyndicatedSourceReport(
                    platform = SyndicatedSourcePlatform.GOOGLE_NEWS,
                    status = SyndicatedSourceScanStatus.ERROR,
                    shortStatusLabel = "HTTP $lastHttpCode · ERR",
                    detail = "Google News RSS returned HTTP $lastHttpCode.",
                    scannedResultsCount = rawFeedEntries.size,
                    queriesExecuted = executed,
                    durationMs = durationMs,
                    httpStatusCode = lastHttpCode,
                    traceEntries = traces.toList()
                )
                else -> SyndicatedSourceReport(
                    platform = SyndicatedSourcePlatform.GOOGLE_NEWS,
                    status = if (resolvedItems.isNotEmpty()) SyndicatedSourceScanStatus.CHECKING else SyndicatedSourceScanStatus.NONE_FOUND,
                    shortStatusLabel = if (resolvedItems.isNotEmpty()) "VERIFYING ${resolvedItems.size}..." else "0 RESOLVED · ${rawFeedEntries.size} RSS",
                    detail = "Scanned ${rawFeedEntries.size} Google News RSS item(s); resolved ${resolvedItems.size} candidate link(s).",
                    scannedResultsCount = rawFeedEntries.size,
                    queriesExecuted = executed,
                    durationMs = durationMs,
                    httpStatusCode = lastHttpCode ?: 200,
                    traceEntries = traces.toList()
                )
            }
            report to resolvedItems
        } catch (e: Exception) {
            SyndicatedSourceReport(
                platform = SyndicatedSourcePlatform.GOOGLE_NEWS,
                status = SyndicatedSourceScanStatus.ERROR,
                shortStatusLabel = "ERR · ${e.javaClass.simpleName.take(12)}",
                detail = "Google News RSS failed (${e.javaClass.simpleName}).",
                queriesExecuted = executed,
                durationMs = System.currentTimeMillis() - startMs,
                traceEntries = traces.toList()
            ) to emptyList()
        }
    }

    private fun resolveGoogleNewsItemUrl(
        entry: RawDiscoveryItem,
        traces: MutableList<NetworkTraceEntry>,
        category: String
    ): String? {
        // 1. Offline Base64 protobuf decode for legacy Google News CBMi... URLs
        decodeGoogleNewsLegacyUrl(entry.url)?.let { decoded ->
            if (!decoded.contains("news.google.com", ignoreCase = true) &&
                UrlSecurityValidator.isSafeHttpUrl(decoded)
            ) {
                return decoded
            }
        }

        // 2. Bounded redirect hop follow — skip for modern encrypted Google News `CBMi...`/`CAIi...`
        //    tokens which always bounce to a JS-shell HTML page on news.google.com instead of redirecting.
        if (!isEncryptedGoogleNewsArticleUrl(entry.url)) {
            val redirected = followSafeRedirectsOnly(entry.url, maxHops = 3, traceCategory = category, traces = traces)
            if (redirected != null &&
                !UrlSecurityValidator.extractHost(redirected).endsWith("google.com") &&
                UrlSecurityValidator.isSafeHttpUrl(redirected)
            ) {
                return redirected
            }
        }

        // 3. Publisher-domain bridge: Google News RSS always exposes `<source url="https://www.chronline.com">`
        //    and the exact syndicated headline! Locate the canonical article URL via `site:<host> <keywords>`.
        val hintHost = entry.sourceDomainHint?.let { UrlSecurityValidator.extractHost(it) }?.removePrefix("www.")
        if (!hintHost.isNullOrBlank()) {
            val titleTokens = normalizeHeadlineTokens(entry.title).take(7).joinToString(" ")
            if (titleTokens.isNotBlank()) {
                val bridgeQuery = "site:$hintHost $titleTokens"
                val bingBridgeUrl = "https://www.bing.com/news/search?q=${urlEncode(bridgeQuery)}&format=rss"
                val bingResp = fetchText(bingBridgeUrl, MAX_FEED_BYTES, category, traces)
                if (bingResp.code == 200) {
                    val matched = parseBingNewsRssUrlsOnly(bingResp.body).firstOrNull { url ->
                        UrlSecurityValidator.extractHost(url).endsWith(hintHost)
                    }
                    if (matched != null) return matched
                }

                val ddgBridgeUrl = "https://html.duckduckgo.com/html/?q=${urlEncode(bridgeQuery)}"
                val ddgResp = fetchText(ddgBridgeUrl, MAX_FEED_BYTES, category, traces)
                if (ddgResp.code == 200) {
                    val matched = parseDuckDuckGoUrlsOnly(ddgResp.body).firstOrNull { url ->
                        UrlSecurityValidator.extractHost(url).endsWith(hintHost)
                    }
                    if (matched != null) return matched
                }
            }
        }

        return null
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // Source 3: DuckDuckGo HTML Search (`html.duckduckgo.com/html/`)
    // ─────────────────────────────────────────────────────────────────────────────

    private fun searchDuckDuckGoHtml(
        fingerprint: ArticleFingerprint,
        queries: List<String>
    ): Pair<SyndicatedSourceReport, List<RawDiscoveryItem>> {
        val startMs = System.currentTimeMillis()
        val traces = mutableListOf<NetworkTraceEntry>()
        val category = SyndicatedSourcePlatform.DUCKDUCKGO.traceCategory
        val executed = mutableListOf<String>()
        val discovered = mutableListOf<RawDiscoveryItem>()
        var lastHttpCode: Int? = null
        var hitRateLimit = false

        return try {
            val primaryQuery = queries.firstOrNull().orEmpty()
            if (primaryQuery.isNotBlank()) {
                executed.add(primaryQuery)
                val endpoint = "https://html.duckduckgo.com/html/?q=${urlEncode(primaryQuery)}"
                val resp = fetchText(endpoint, MAX_FEED_BYTES, category, traces)
                lastHttpCode = resp.code.takeIf { it > 0 } ?: lastHttpCode

                if (resp.code == 429 || resp.code == 403 || resp.code == 202 || ArchiveLookupEngine.isCaptchaPage(resp.body, resp.contentType)) {
                    hitRateLimit = true
                } else if (resp.code == 200) {
                    discovered.addAll(parseDuckDuckGoHtml(resp.body, fingerprint))
                }
            }

            val durationMs = System.currentTimeMillis() - startMs
            val report = when {
                hitRateLimit -> SyndicatedSourceReport(
                    platform = SyndicatedSourcePlatform.DUCKDUCKGO,
                    status = SyndicatedSourceScanStatus.RATE_LIMITED,
                    shortStatusLabel = "HTTP ${lastHttpCode ?: 429} · BOT GATE",
                    detail = "DuckDuckGo challenged automated HTML search — use DuckDuckGo button below.",
                    scannedResultsCount = discovered.size,
                    queriesExecuted = executed,
                    durationMs = durationMs,
                    httpStatusCode = lastHttpCode,
                    traceEntries = traces.toList()
                )
                lastHttpCode != null && lastHttpCode != 200 -> SyndicatedSourceReport(
                    platform = SyndicatedSourcePlatform.DUCKDUCKGO,
                    status = SyndicatedSourceScanStatus.ERROR,
                    shortStatusLabel = "HTTP $lastHttpCode · ERR",
                    detail = "DuckDuckGo returned HTTP $lastHttpCode.",
                    scannedResultsCount = discovered.size,
                    queriesExecuted = executed,
                    durationMs = durationMs,
                    httpStatusCode = lastHttpCode,
                    traceEntries = traces.toList()
                )
                else -> SyndicatedSourceReport(
                    platform = SyndicatedSourcePlatform.DUCKDUCKGO,
                    status = if (discovered.isNotEmpty()) SyndicatedSourceScanStatus.CHECKING else SyndicatedSourceScanStatus.NONE_FOUND,
                    shortStatusLabel = if (discovered.isNotEmpty()) "VERIFYING ${discovered.size}..." else "0 ITEMS",
                    detail = "Scanned ${discovered.size} DuckDuckGo web result(s).",
                    scannedResultsCount = discovered.size,
                    queriesExecuted = executed,
                    durationMs = durationMs,
                    httpStatusCode = lastHttpCode ?: 200,
                    traceEntries = traces.toList()
                )
            }
            report to discovered
        } catch (e: Exception) {
            SyndicatedSourceReport(
                platform = SyndicatedSourcePlatform.DUCKDUCKGO,
                status = SyndicatedSourceScanStatus.ERROR,
                shortStatusLabel = "ERR · ${e.javaClass.simpleName.take(12)}",
                detail = "DuckDuckGo lookup failed (${e.javaClass.simpleName}).",
                queriesExecuted = executed,
                durationMs = System.currentTimeMillis() - startMs,
                traceEntries = traces.toList()
            ) to emptyList()
        }
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // Stage 2: Strict Two-Stage Live Verification (Unlocked Prose + Reprint Proof)
    // ─────────────────────────────────────────────────────────────────────────────

    private fun verifyCandidateLive(
        item: RawDiscoveryItem,
        fingerprint: ArticleFingerprint
    ): CandidateVerificationResult {
        val traces = mutableListOf<NetworkTraceEntry>()
        val category = "SYNDICATE:VERIFY"
        val host = UrlSecurityValidator.extractHost(item.url)
        val baseDomain = extractBaseDomain(host)
        val outletFallback = item.outletName.ifBlank { baseDomain }

        return try {
            val resp = fetchText(
                url = item.url,
                maxBytes = MAX_VERIFY_HTML_BYTES,
                traceCategory = category,
                traces = traces,
                followSafeRedirects = true
            )

            val finalUrl = LinkCleaner.cleanSingleUrl(
                rawUrl = resp.finalUrl.ifBlank { item.url },
                keepAmazonAffiliate = false,
                strictMode = false
            ).cleanedUrl
            val finalHost = UrlSecurityValidator.extractHost(finalUrl)
            val finalBaseDomain = extractBaseDomain(finalHost)

            // Guard against candidate redirecting back to the paywalled origin or another paywall
            val postRedirectExclusion = checkDomainExclusionReason(finalHost, finalBaseDomain, fingerprint.originalBaseDomain)
            if (postRedirectExclusion != null) {
                return CandidateVerificationResult(
                    rejectedCandidate = SyndicatedRejectedCandidate(
                        url = finalUrl,
                        domain = finalBaseDomain,
                        outletName = outletFallback,
                        title = item.title,
                        rejectionReason = "Redirected to excluded domain ($postRedirectExclusion)",
                        headlineSimilarityPercent = (item.preliminarySimilarity * 100).toInt()
                    )
                )
            }

            if (resp.code != 200 || resp.body.isBlank()) {
                return CandidateVerificationResult(
                    rejectedCandidate = SyndicatedRejectedCandidate(
                        url = finalUrl,
                        domain = finalBaseDomain,
                        outletName = outletFallback,
                        title = item.title,
                        rejectionReason = "Live verification failed (HTTP ${resp.code})",
                        headlineSimilarityPercent = (item.preliminarySimilarity * 100).toInt()
                    )
                )
            }

            evaluateSyndicatedCandidateHtml(
                candidateUrl = finalUrl,
                rawDiscoveredUrl = item.url,
                candidateOutletHint = outletFallback,
                sourcePlatform = item.platform,
                publishedAtDisplay = item.publishedAtDisplay,
                html = resp.body,
                wasTruncated = resp.wasTruncated,
                httpStatusCode = resp.code,
                fingerprint = fingerprint,
                traces = traces.toList()
            )
        } catch (e: Exception) {
            CandidateVerificationResult(
                rejectedCandidate = SyndicatedRejectedCandidate(
                    url = item.url,
                    domain = baseDomain,
                    outletName = outletFallback,
                    title = item.title,
                    rejectionReason = "Network error during verification (${e.javaClass.simpleName})",
                    headlineSimilarityPercent = (item.preliminarySimilarity * 100).toInt()
                )
            )
        }
    }

    /**
     * Pure, unit-testable strict syndicated reprint evaluator.
     *
     * Requires BOTH:
     *  (A) Confirmed non-paywalled full editorial article prose (`VERIFIED_FULL_ARTICLE`), AND
     *  (B) Strict reprint identity proof (canonical link match, OR >=70% abbreviation-normalized
     *      headline similarity with corroborating byline/publisher/wire/lead proof, OR >=85%
     *      near-verbatim normalized headline match across >=5 distinctive tokens).
     */
    internal fun evaluateSyndicatedCandidateHtml(
        candidateUrl: String,
        rawDiscoveredUrl: String,
        candidateOutletHint: String,
        sourcePlatform: SyndicatedSourcePlatform,
        publishedAtDisplay: String?,
        html: String,
        wasTruncated: Boolean = false,
        httpStatusCode: Int = 200,
        fingerprint: ArticleFingerprint,
        traces: List<NetworkTraceEntry> = emptyList()
    ): CandidateVerificationResult {
        val host = UrlSecurityValidator.extractHost(candidateUrl)
        val baseDomain = extractBaseDomain(host)
        val detectedOutlet = AccessRestrictionDetector.extractSiteName(html)
            ?: candidateOutletHint.ifBlank { baseDomain }

        // Stage 2A: Open-Access Full-Article Prose Check
        val proseHeuristic = ArchiveLookupEngine.evaluateArchivedHtml(html, wasTruncated = wasTruncated)
        val candidateTitle = ArchiveShareFormatter.extractArticleTitle(html)
            ?: extractH1Title(html)
            ?: candidateOutletHint

        val headlineMatch = computeHeadlineSimilarity(fingerprint.normalizedTokens, candidateTitle)
        val simPercent = (headlineMatch.overlapRatio * 100).toInt().coerceIn(0, 100)

        if (proseHeuristic.status != ArchiveValidationStatus.VERIFIED_FULL_ARTICLE) {
            val reason = when (proseHeuristic.status) {
                ArchiveValidationStatus.SNAPSHOT_PARTIAL_OR_PAYWALLED ->
                    "Candidate is also paywalled or partial (${proseHeuristic.editorialParagraphCount}p)"
                ArchiveValidationStatus.UNVALIDATED_CAPTCHA_OR_LOOKUP ->
                    "Candidate served a CAPTCHA / bot gate"
                else ->
                    "Candidate lacked confirmed full-article prose (${proseHeuristic.editorialParagraphCount}p · ${proseHeuristic.wordCount}w)"
            }
            return CandidateVerificationResult(
                rejectedCandidate = SyndicatedRejectedCandidate(
                    url = candidateUrl,
                    domain = baseDomain,
                    outletName = detectedOutlet,
                    title = candidateTitle,
                    rejectionReason = reason,
                    headlineSimilarityPercent = simPercent
                )
            )
        }

        // Stage 2B: Strict Syndicated Reprint Identity Proof
        val proofs = mutableListOf<String>()
        val lowerHtml = html.lowercase()

        // Proof 1: Canonical tag pointing back to the original article URL
        val canonicalHref = extractCanonicalUrl(html)
        val hasCanonicalMatch = canonicalHref != null &&
            normalizeUrlForDedup(canonicalHref) == normalizeUrlForDedup(fingerprint.originalUrl)
        if (hasCanonicalMatch) {
            proofs.add("CANONICAL LINK MATCH")
        }

        // Proof 2: Abbreviation-normalized headline similarity
        if (simPercent >= 70) {
            proofs.add("$simPercent% HEADLINE MATCH")
        }

        // Proof 3: Journalist byline surname match
        val candidateAuthors = AccessRestrictionDetector.extractAuthors(html)
        val matchedAuthor = findMatchingAuthorSurname(fingerprint.authors, candidateAuthors, lowerHtml)
        if (matchedAuthor != null) {
            proofs.add("BYLINE: $matchedAuthor")
        }

        // Proof 4: Original publisher attribution (e.g. "The Seattle Times" / "Seattle Times")
        val originCreditLabel = detectOriginalPublisherCredit(fingerprint, lowerHtml)
        if (originCreditLabel != null) {
            proofs.add(originCreditLabel)
        }

        // Proof 5: Recognized wire/syndication credit
        val wireCreditLabel = WIRE_SYNDICATION_MARKERS.firstOrNull { (needle, _) ->
            lowerHtml.contains(needle)
        }?.second
        if (wireCreditLabel != null && originCreditLabel == null) {
            proofs.add(wireCreditLabel)
        }

        // Proof 6: Lead text / opening-paragraph 4-word shingle overlap
        val hasLeadOverlap = hasLeadShingleOverlap(fingerprint.leadText, html)
        if (hasLeadOverlap) {
            proofs.add("VERBATIM LEAD MATCH")
        }

        val hasCorroboratingProof = matchedAuthor != null ||
            originCreditLabel != null ||
            wireCreditLabel != null ||
            hasLeadOverlap

        val passesStrictReprintGate = hasCanonicalMatch ||
            (headlineMatch.overlapRatio >= 0.70 && headlineMatch.orderedCoverage >= 0.65 && hasCorroboratingProof) ||
            (headlineMatch.overlapRatio >= 0.85 && headlineMatch.matchedTokenCount >= 5 && headlineMatch.orderedCoverage >= 0.75)

        if (!passesStrictReprintGate) {
            val reason = when {
                headlineMatch.overlapRatio < 0.70 ->
                    "Rejected as related coverage (only $simPercent% headline match; strict reprint gate requires >=70% + proof or >=85% verbatim)"
                else ->
                    "Headline matched ($simPercent%), but lacked reprint proof (no byline, original publisher/wire credit, or lead-text match)"
            }
            return CandidateVerificationResult(
                rejectedCandidate = SyndicatedRejectedCandidate(
                    url = candidateUrl,
                    domain = baseDomain,
                    outletName = detectedOutlet,
                    title = candidateTitle,
                    rejectionReason = reason,
                    headlineSimilarityPercent = simPercent
                )
            )
        }

        val detail = buildString {
            append("Verified free syndicated reprint (${proseHeuristic.editorialParagraphCount} paragraphs · ~${proseHeuristic.wordCount} words)")
            if (proofs.isNotEmpty()) {
                append(" · ${proofs.take(3).joinToString(" · ")}")
            }
        }

        return CandidateVerificationResult(
            verifiedCandidate = SyndicatedReprintCandidate(
                reprintUrl = candidateUrl,
                rawDiscoveredUrl = rawDiscoveredUrl,
                outletName = detectedOutlet,
                domain = baseDomain,
                sourcePlatform = sourcePlatform,
                extractedTitle = candidateTitle,
                publishedAtDisplay = publishedAtDisplay,
                editorialParagraphCount = proseHeuristic.editorialParagraphCount,
                estimatedWordCount = proseHeuristic.wordCount.takeIf { it > 0 },
                headlineSimilarityPercent = simPercent,
                matchProofs = proofs,
                httpStatusCode = httpStatusCode,
                statusDetail = detail,
                shortStatusLabel = "VERIFIED REPRINT · ${proseHeuristic.editorialParagraphCount}p · ${proseHeuristic.wordCount}w",
                traceEntries = traces
            )
        )
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // Pure, Unit-Testable Scoring & Feed Parsers
    // ─────────────────────────────────────────────────────────────────────────────

    internal data class HeadlineSimilarityMetrics(
        val overlapRatio: Double,
        val orderedCoverage: Double,
        val matchedTokenCount: Int
    )

    internal fun computeHeadlineSimilarity(
        originTokens: List<String>,
        candidateHeadline: String
    ): HeadlineSimilarityMetrics {
        if (originTokens.isEmpty() || candidateHeadline.isBlank()) {
            return HeadlineSimilarityMetrics(0.0, 0.0, 0)
        }
        val candTokens = normalizeHeadlineTokens(candidateHeadline)
        if (candTokens.isEmpty()) return HeadlineSimilarityMetrics(0.0, 0.0, 0)

        val originDistinct = originTokens.distinct()
        val candSet = candTokens.toSet()

        fun tokensMatch(a: String, b: String): Boolean {
            if (a == b) return true
            if (a.length >= 5 && b.length >= 5 && a.take(5) == b.take(5)) return true
            return false
        }

        val matchedCount = originDistinct.count { orig -> candSet.any { cand -> tokensMatch(orig, cand) } }
        val recall = matchedCount.toDouble() / originDistinct.size.toDouble()
        val precision = candTokens.distinct().count { cand -> originDistinct.any { orig -> tokensMatch(orig, cand) } }
            .toDouble() / candTokens.distinct().size.toDouble()
        // Harmonic-weighted similarity biased slightly toward recall so minor prefix/suffix tags don't break reprints
        val overlapRatio = if (recall + precision > 0.0) {
            (1.25 * recall * precision) / (0.25 * precision + recall)
        } else {
            0.0
        }

        // Longest Common Subsequence coverage preserves word ordering (blocks coincidental bag-of-words overlap)
        val lcsLen = longestCommonSubsequenceLength(originTokens, candTokens, ::tokensMatch)
        val orderedCoverage = lcsLen.toDouble() / originTokens.size.toDouble()

        return HeadlineSimilarityMetrics(
            overlapRatio = overlapRatio.coerceIn(0.0, 1.0),
            orderedCoverage = orderedCoverage.coerceIn(0.0, 1.0),
            matchedTokenCount = matchedCount
        )
    }

    private fun longestCommonSubsequenceLength(
        a: List<String>,
        b: List<String>,
        matcher: (String, String) -> Boolean
    ): Int {
        if (a.isEmpty() || b.isEmpty()) return 0
        val dp = IntArray(b.size + 1)
        for (i in 1..a.size) {
            var prev = 0
            for (j in 1..b.size) {
                val temp = dp[j]
                dp[j] = if (matcher(a[i - 1], b[j - 1])) {
                    prev + 1
                } else {
                    maxOf(dp[j], dp[j - 1])
                }
                prev = temp
            }
        }
        return dp[b.size]
    }

    internal fun parseBingNewsRss(
        xml: String,
        fingerprint: ArticleFingerprint
    ): List<RawDiscoveryItem> {
        val items = mutableListOf<RawDiscoveryItem>()
        for (match in RSS_ITEM_REGEX.findAll(xml)) {
            val block = match.groupValues[1]
            val rawTitle = XML_TITLE_REGEX.find(block)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            val rawLink = XML_LINK_REGEX.find(block)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            if (rawTitle.isBlank() || rawLink.isBlank()) continue

            val title = ArchiveShareFormatter.decodeHtmlEntities(HTML_TAG_REGEX.replace(rawTitle, " "))
                .replace(WHITESPACE_REGEX, " ").trim()
            val unwrappedUrl = unwrapBingNewsRedirectUrl(ArchiveShareFormatter.decodeHtmlEntities(rawLink))
                ?: continue
            if (!UrlSecurityValidator.isSafeHttpUrl(unwrappedUrl)) continue

            val sourceMatch = XML_SOURCE_REGEX.find(block)
            val outletName = sourceMatch?.groupValues?.getOrNull(2)?.trim()
                ?.let { ArchiveShareFormatter.decodeHtmlEntities(it) }
                ?.ifBlank { null }
                ?: extractBaseDomain(UrlSecurityValidator.extractHost(unwrappedUrl))

            val pubDate = XML_PUBDATE_REGEX.find(block)?.groupValues?.getOrNull(1)?.trim()?.take(16)
            val sim = computeHeadlineSimilarity(fingerprint.normalizedTokens, title).overlapRatio

            items.add(
                RawDiscoveryItem(
                    url = unwrappedUrl,
                    title = title,
                    outletName = outletName,
                    sourceDomainHint = unwrappedUrl,
                    publishedAtDisplay = pubDate,
                    platform = SyndicatedSourcePlatform.BING_NEWS,
                    preliminarySimilarity = sim
                )
            )
        }
        return items
    }

    private fun parseBingNewsRssUrlsOnly(xml: String): List<String> {
        val urls = mutableListOf<String>()
        for (match in RSS_ITEM_REGEX.findAll(xml)) {
            val rawLink = XML_LINK_REGEX.find(match.groupValues[1])?.groupValues?.getOrNull(1)?.trim().orEmpty()
            val unwrapped = unwrapBingNewsRedirectUrl(ArchiveShareFormatter.decodeHtmlEntities(rawLink))
            if (unwrapped != null && UrlSecurityValidator.isSafeHttpUrl(unwrapped)) {
                urls.add(unwrapped)
            }
        }
        return urls
    }

    internal fun unwrapBingNewsRedirectUrl(rawUrl: String): String? {
        val trimmed = rawUrl.trim()
        if (!trimmed.startsWith("http", ignoreCase = true)) return null
        return try {
            val uri = URI(trimmed)
            val host = uri.host.orEmpty().lowercase()
            if (host.endsWith("bing.com") && !uri.rawQuery.isNullOrBlank()) {
                for (pair in uri.rawQuery.split('&')) {
                    val key = pair.substringBefore('=').lowercase()
                    if (key == "url" || key == "r") {
                        val decoded = URLDecoder.decode(pair.substringAfter('=', ""), StandardCharsets.UTF_8.name())
                        if (UrlSecurityValidator.isSafeHttpUrl(decoded)) return decoded
                    }
                }
            }
            trimmed
        } catch (_: Exception) {
            trimmed
        }
    }

    internal fun parseGoogleNewsRss(
        xml: String,
        fingerprint: ArticleFingerprint
    ): List<RawDiscoveryItem> {
        val items = mutableListOf<RawDiscoveryItem>()
        for (match in RSS_ITEM_REGEX.findAll(xml)) {
            val block = match.groupValues[1]
            val rawTitle = XML_TITLE_REGEX.find(block)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            val rawLink = XML_LINK_REGEX.find(block)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            if (rawTitle.isBlank() || rawLink.isBlank()) continue

            val decodedTitle = ArchiveShareFormatter.decodeHtmlEntities(HTML_TAG_REGEX.replace(rawTitle, " "))
                .replace(WHITESPACE_REGEX, " ").trim()
            val cleanTitle = ArchiveShareFormatter.sanitizeTitle(decodedTitle) ?: decodedTitle
            val decodedLink = ArchiveShareFormatter.decodeHtmlEntities(rawLink).trim()
            if (!UrlSecurityValidator.isSafeHttpUrl(decodedLink)) continue

            val sourceMatch = XML_SOURCE_REGEX.find(block)
            val sourceUrl = sourceMatch?.groupValues?.getOrNull(1)?.trim()?.ifBlank { null }
            val outletName = sourceMatch?.groupValues?.getOrNull(2)?.trim()
                ?.let { ArchiveShareFormatter.decodeHtmlEntities(it) }
                ?.ifBlank { null }
                ?: decodedTitle.substringAfterLast(" - ", "").trim().ifBlank { "News Outlet" }

            val pubDate = XML_PUBDATE_REGEX.find(block)?.groupValues?.getOrNull(1)?.trim()?.take(16)
            val sim = computeHeadlineSimilarity(fingerprint.normalizedTokens, cleanTitle).overlapRatio

            items.add(
                RawDiscoveryItem(
                    url = decodedLink,
                    title = cleanTitle,
                    outletName = outletName,
                    sourceDomainHint = sourceUrl,
                    publishedAtDisplay = pubDate,
                    platform = SyndicatedSourcePlatform.GOOGLE_NEWS,
                    preliminarySimilarity = sim
                )
            )
        }
        return items
    }

    /**
     * Attempts offline Base64 protobuf extraction of the embedded `https://...` URL from
     * legacy Google News `news.google.com/rss/articles/CBMi...` links (returns null for
     * newer encrypted tokens so the caller falls back cleanly to redirect/domain-bridge).
     */
    internal fun decodeGoogleNewsLegacyUrl(googleNewsUrl: String): String? {
        return try {
            val uri = URI(googleNewsUrl.trim())
            val path = uri.rawPath.orEmpty()
            val token = path.substringAfter("/articles/", "").substringBefore("?").trim()
            if (token.length < 16) return null

            val normalized = token.replace('-', '+').replace('_', '/')
            val padded = normalized + "=".repeat((4 - normalized.length % 4) % 4)
            val decodedBytes = Base64.getDecoder().decode(padded)
            val ascii = String(decodedBytes, StandardCharsets.ISO_8859_1)
            val found = EMBEDDED_HTTP_URL_REGEX.find(ascii)?.value
                ?.trimEnd('\u0000', '\u0001', '\u0002', '\u0003', '\u0010', '\u0012', '\u0018', '\u0020', '"', '\'')
            if (found != null && UrlSecurityValidator.isSafeHttpUrl(found) &&
                !UrlSecurityValidator.extractHost(found).endsWith("google.com")
            ) {
                found
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Returns true when [googleNewsUrl] is a modern Google News article link whose opaque
     * `CBMi...` / `CAIi...` token is encrypted (no legacy embedded URL in Base64 payload).
     * Simple HTTP GETs on these URLs never redirect to the publisher—they only add locale params
     * and return a JS shell—so we skip redirect chasing and go directly to the domain bridge.
     */
    internal fun isEncryptedGoogleNewsArticleUrl(googleNewsUrl: String): Boolean {
        return try {
            val uri = URI(googleNewsUrl.trim())
            val host = uri.host.orEmpty().lowercase()
            if (host != "news.google.com") return false
            val path = uri.rawPath.orEmpty()
            val token = path.substringAfter("/articles/", "").substringBefore("?").trim()
            if (token.length < 16) return false
            decodeGoogleNewsLegacyUrl(googleNewsUrl) == null
        } catch (_: Exception) {
            false
        }
    }

    internal fun parseDuckDuckGoHtml(
        html: String,
        fingerprint: ArticleFingerprint
    ): List<RawDiscoveryItem> {
        val items = mutableListOf<RawDiscoveryItem>()
        val matches = DDG_RESULT_LINK_REGEX.findAll(html) + DDG_RESULT_LINK_HREF_FIRST_REGEX.findAll(html)
        val seen = HashSet<String>()

        for (match in matches) {
            val rawHref = ArchiveShareFormatter.decodeHtmlEntities(match.groupValues[1].trim())
            val rawTitle = ArchiveShareFormatter.decodeHtmlEntities(
                HTML_TAG_REGEX.replace(match.groupValues[2], " ")
            ).replace(WHITESPACE_REGEX, " ").trim()

            val unwrapped = unwrapDuckDuckGoUrl(rawHref) ?: continue
            if (!UrlSecurityValidator.isSafeHttpUrl(unwrapped)) continue
            if (!seen.add(unwrapped)) continue

            val cleanTitle = ArchiveShareFormatter.sanitizeTitle(rawTitle) ?: rawTitle
            if (cleanTitle.length < 8) continue
            val host = UrlSecurityValidator.extractHost(unwrapped)
            val sim = computeHeadlineSimilarity(fingerprint.normalizedTokens, cleanTitle).overlapRatio

            items.add(
                RawDiscoveryItem(
                    url = unwrapped,
                    title = cleanTitle,
                    outletName = extractBaseDomain(host),
                    sourceDomainHint = unwrapped,
                    platform = SyndicatedSourcePlatform.DUCKDUCKGO,
                    preliminarySimilarity = sim
                )
            )
        }
        return items
    }

    private fun parseDuckDuckGoUrlsOnly(html: String): List<String> {
        val urls = mutableListOf<String>()
        val matches = DDG_RESULT_LINK_REGEX.findAll(html) + DDG_RESULT_LINK_HREF_FIRST_REGEX.findAll(html)
        for (match in matches) {
            val rawHref = ArchiveShareFormatter.decodeHtmlEntities(match.groupValues[1].trim())
            val unwrapped = unwrapDuckDuckGoUrl(rawHref)
            if (unwrapped != null && UrlSecurityValidator.isSafeHttpUrl(unwrapped)) {
                urls.add(unwrapped)
            }
        }
        return urls
    }

    internal fun unwrapDuckDuckGoUrl(rawHref: String): String? {
        val normalized = when {
            rawHref.startsWith("//") -> "https:$rawHref"
            rawHref.startsWith("/") -> "https://duckduckgo.com$rawHref"
            else -> rawHref
        }
        return try {
            val uri = URI(normalized)
            val host = uri.host.orEmpty().lowercase()
            if (host.endsWith("duckduckgo.com") && !uri.rawQuery.isNullOrBlank()) {
                for (pair in uri.rawQuery.split('&')) {
                    if (pair.substringBefore('=').lowercase() == "uddg") {
                        val decoded = URLDecoder.decode(pair.substringAfter('=', ""), StandardCharsets.UTF_8.name())
                        if (UrlSecurityValidator.isSafeHttpUrl(decoded)) return decoded
                    }
                }
                return null
            }
            if (UrlSecurityValidator.isSafeHttpUrl(normalized)) normalized else null
        } catch (_: Exception) {
            null
        }
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // Reprint Identity Helpers
    // ─────────────────────────────────────────────────────────────────────────────

    private fun checkDomainExclusionReason(
        host: String,
        baseDomain: String,
        originBaseDomain: String
    ): String? {
        if (host.isBlank() || baseDomain.isBlank()) return "invalid host"
        if (baseDomain == originBaseDomain) return "same original publisher"
        if (AccessRestrictionDetector.findKnownPublisher(host) != null) return "known paywalled publisher"
        if (EXCLUDED_NON_REPRINT_DOMAINS.any { host == it || host.endsWith(".$it") }) {
            return "aggregator/social/archive host"
        }
        return null
    }

    private fun extractCanonicalUrl(html: String): String? {
        val raw = CANONICAL_LINK_REGEX.find(html)?.groupValues?.getOrNull(1)
            ?: CANONICAL_LINK_HREF_FIRST_REGEX.find(html)?.groupValues?.getOrNull(1)
            ?: return null
        val decoded = ArchiveShareFormatter.decodeHtmlEntities(raw).trim()
        return decoded.takeIf { UrlSecurityValidator.isSafeHttpUrl(it) }
    }

    private fun extractH1Title(html: String): String? {
        val raw = H1_REGEX.find(html)?.groupValues?.getOrNull(1) ?: return null
        val plain = HTML_TAG_REGEX.replace(raw, " ")
        return ArchiveShareFormatter.sanitizeTitle(plain)
    }

    private fun findMatchingAuthorSurname(
        originAuthors: List<String>,
        candidateAuthors: List<String>,
        lowerCandidateHtml: String
    ): String? {
        if (originAuthors.isEmpty()) return null
        val candAuthorsLower = candidateAuthors.map { it.lowercase() }
        for (author in originAuthors) {
            val parts = author.trim().split(WHITESPACE_REGEX).filter { it.length >= 3 }
            if (parts.size < 2) continue
            val surname = parts.last().lowercase().replace(Regex("[^a-z]"), "")
            val firstName = parts.first().lowercase().replace(Regex("[^a-z]"), "")
            if (surname.length < 4) continue

            if (candAuthorsLower.any { it.contains(surname) && it.contains(firstName) }) {
                return author
            }
            if (lowerCandidateHtml.contains("$firstName $surname")) {
                return author
            }
        }
        return null
    }

    private fun detectOriginalPublisherCredit(
        fingerprint: ArticleFingerprint,
        lowerCandidateHtml: String
    ): String? {
        val pubName = fingerprint.publisherName?.trim()?.takeIf { it.length >= 4 } ?: return null
        val normalizedFull = pubName.lowercase()
        val withoutThe = normalizedFull.removePrefix("the ").trim()
        if (lowerCandidateHtml.contains(normalizedFull) ||
            (withoutThe.length >= 6 && lowerCandidateHtml.contains(withoutThe))
        ) {
            return "${withoutThe.uppercase()} CREDIT"
        }
        return null
    }

    private fun hasLeadShingleOverlap(originLeadText: String?, candidateHtml: String): Boolean {
        if (originLeadText.isNullOrBlank()) return false
        val leadWords = NON_ALNUM_REGEX.split(originLeadText.lowercase()).filter { it.length >= 2 }
        if (leadWords.size < 8) return false

        val candidatePlain = NON_ALNUM_REGEX.split(
            HTML_TAG_REGEX.replace(candidateHtml, " ").lowercase()
        ).filter { it.length >= 2 }.joinToString(" ")

        // Check 5-word exact shingles from the lead sentence against candidate body text
        var matchedShingles = 0
        for (i in 0..(leadWords.size - 5)) {
            val shingle = leadWords.subList(i, i + 5).joinToString(" ")
            if (candidatePlain.contains(shingle)) {
                matchedShingles++
                if (matchedShingles >= 2) return true
            }
        }
        return false
    }

    internal fun extractBaseDomain(host: String): String {
        val clean = host.trim().lowercase().removePrefix("www.").removePrefix("m.").removePrefix("amp.")
        val parts = clean.split('.').filter { it.isNotBlank() }
        if (parts.size <= 2) return clean
        val lastTwo = "${parts[parts.size - 2]}.${parts[parts.size - 1]}"
        val twoPartTlds = setOf("co.uk", "com.au", "co.nz", "co.jp", "com.br", "org.uk", "ac.uk")
        return if (lastTwo in twoPartTlds && parts.size >= 3) {
            "${parts[parts.size - 3]}.$lastTwo"
        } else {
            lastTwo
        }
    }

    private fun normalizeUrlForDedup(url: String): String {
        return url.trim()
            .lowercase()
            .removePrefix("https://")
            .removePrefix("http://")
            .removePrefix("www.")
            .substringBefore('#')
            .trimEnd('/')
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // SSRF-Safe Bounded HTTP Helpers (All Logged to NetworkTraceRecorder)
    // ─────────────────────────────────────────────────────────────────────────────

    private data class FetchResult(
        val code: Int,
        val body: String,
        val finalUrl: String,
        val contentType: String? = null,
        val wasTruncated: Boolean = false
    )

    private fun followSafeRedirectsOnly(
        startUrl: String,
        maxHops: Int,
        traceCategory: String,
        traces: MutableList<NetworkTraceEntry>
    ): String? {
        var current = startUrl
        repeat(maxHops) { hop ->
            if (UrlSecurityValidator.validateRedirectTarget(current) != null) return null
            val req = Request.Builder()
                .url(current)
                .header("User-Agent", BROWSER_USER_AGENT)
                .header("Accept", "text/html,application/xhtml+xml,*/*;q=0.8")
                .get()
                .build()
            val reqStart = System.currentTimeMillis()
            val nextUrl = try {
                client.newCall(req).execute().use { resp ->
                    val durationMs = System.currentTimeMillis() - reqStart
                    val loc = resp.header("Location")?.trim()
                    traces.add(
                        NetworkTraceRecorder.record(
                            category = traceCategory,
                            method = "GET",
                            url = current,
                            statusCode = resp.code,
                            durationMs = durationMs,
                            contentType = resp.header("Content-Type"),
                            locationHeader = loc,
                            note = "google news redirect hop ${hop + 1}"
                        )
                    )
                    if (resp.code in 300..399 && !loc.isNullOrBlank()) {
                        val resolved = UrlExpander.resolveRedirectLocation(current, loc)
                        if (UrlSecurityValidator.validateRedirectTarget(resolved) == null) resolved else null
                    } else {
                        null
                    }
                }
            } catch (e: Exception) {
                traces.add(
                    NetworkTraceRecorder.record(
                        category = traceCategory,
                        method = "GET",
                        url = current,
                        durationMs = System.currentTimeMillis() - reqStart,
                        note = "redirect err: ${e.javaClass.simpleName}"
                    )
                )
                return null
            }

            if (nextUrl != null) {
                current = nextUrl
                if (!UrlSecurityValidator.extractHost(current).endsWith("google.com")) {
                    return current
                }
            } else {
                return current
            }
        }
        return current
    }

    private fun fetchText(
        url: String,
        maxBytes: Long,
        traceCategory: String,
        traces: MutableList<NetworkTraceEntry>,
        followSafeRedirects: Boolean = false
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
                return FetchResult(code = 0, body = "", finalUrl = currentUrl)
            }

            val req = Request.Builder()
                .url(currentUrl)
                .header("User-Agent", BROWSER_USER_AGENT)
                .header("Accept", "application/rss+xml,application/xml,text/xml,text/html,application/xhtml+xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "en-US,en;q=0.9")
                .get()
                .build()

            val reqStart = System.currentTimeMillis()
            var nextRedirect: String? = null
            var result: FetchResult? = null

            client.newCall(req).execute().use { resp ->
                val durationMs = System.currentTimeMillis() - reqStart
                val code = resp.code
                val loc = resp.header("Location")?.trim()
                val contentType = resp.header("Content-Type")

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
                        result = FetchResult(code = code, body = "", finalUrl = currentUrl)
                    }
                } else {
                    var body = ""
                    var bytesRead = 0
                    var wasTruncated = false
                    try {
                        resp.body?.source()?.let { source ->
                            val hasMore = source.request(maxBytes + 1L)
                            val available = source.buffer.size
                            val toRead = minOf(available, maxBytes)
                            wasTruncated = hasMore || available > maxBytes
                            bytesRead = toRead.toInt()
                            body = source.buffer.clone().readString(toRead, StandardCharsets.UTF_8)
                        }
                    } catch (_: Exception) {
                        body = ""
                    }

                    val isCap = ArchiveLookupEngine.isCaptchaPage(body, contentType)
                    val isDdgBot202 = code == 202 &&
                        UrlSecurityValidator.extractHost(currentUrl).endsWith("duckduckgo.com")
                    val note = buildList {
                        if (wasTruncated) add("truncated@${maxBytes / 1024}KB")
                        if (isDdgBot202) add("bot challenge (HTTP 202)")
                        if (isCap) add("captcha")
                    }.joinToString(", ").ifBlank { null }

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
                            responsePreview = if (code != 200 || isCap || isDdgBot202) body.take(120) else null
                        )
                    )
                    result = FetchResult(
                        code = code,
                        body = body,
                        finalUrl = currentUrl,
                        contentType = contentType,
                        wasTruncated = wasTruncated
                    )
                }
            }

            if (nextRedirect != null) {
                currentUrl = nextRedirect!!
                hops++
            } else {
                return result ?: FetchResult(code = 0, body = "", finalUrl = currentUrl)
            }
        }
        return FetchResult(code = 0, body = "", finalUrl = currentUrl)
    }

    private fun urlEncode(value: String): String {
        return URLEncoder.encode(value, StandardCharsets.UTF_8.name())
    }
}
