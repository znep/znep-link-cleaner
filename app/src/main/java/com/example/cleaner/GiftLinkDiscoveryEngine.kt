package com.example.cleaner

import com.example.model.ArchiveValidationStatus
import com.example.model.GiftLinkCandidate
import com.example.model.GiftPublisherProfile
import com.example.model.GiftSourcePlatform
import com.example.model.GiftSourceReport
import com.example.model.GiftSourceScanStatus
import com.example.model.GiftValidationStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit

/**
 * Concurrent Shared Gift Link Discovery & Live Verification Engine.
 *
 * Searches three public social sources in parallel for subscriber-shared gift links matching
 * the exact target article:
 *  1) Bluesky (`app.bsky.feed.searchPosts`) — tries public API first or optional user ATProto JWT
 *  2) Hacker News (`hn.algolia.com/api/v1/search_by_date`) — stories + comments
 *  3) Reddit (`www.reddit.com/search.json` + matching thread comments)
 *
 * Security & Quality invariants:
 * - Every HTTP call uses [UrlSecurityValidator.SafePublicDns] and [UrlSecurityValidator.validateRedirectTarget].
 * - Every extracted URL must match the exact target publisher domain & canonical article path AND
 *   carry a recognized gift token before being cleaned and live-verified.
 * - Up to [MAX_LIVE_VERIFICATIONS] unique gift URLs are live-checked with bounded HTML fetches
 *   to distinguish [GiftValidationStatus.VERIFIED_UNLOCKED] from [GiftValidationStatus.EXPIRED_OR_LOCKED].
 */
object GiftLinkDiscoveryEngine {

    private const val MAX_API_JSON_BYTES = 256 * 1024L
    private const val MAX_VERIFY_HTML_BYTES = 320 * 1024L
    private const val MAX_LIVE_VERIFICATIONS = 3
    private const val MAX_SHORTENER_EXPANSIONS_PER_SOURCE = 4
    private const val MAX_REDDIT_THREADS_TO_INSPECT = 3

    private const val BROWSER_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"

    private const val REDDIT_USER_AGENT =
        "android:com.znep.linkcleaner:v28.0 (gift-link-discovery)"

    private val URL_EXTRACT_REGEX = Regex(
        """https?://[^\s<>"'\)\]\},;]+""",
        RegexOption.IGNORE_CASE
    )

    private val EXPIRED_GIFT_MARKERS = listOf(
        "this gift article has expired",
        "gift article has expired",
        "gift link has expired",
        "this gift link has expired",
        "this shared article has expired",
        "this gift has expired",
        "gift link is no longer",
        "shared link has expired",
        "article gift has expired",
        "you've reached the limit for this gift",
        "gift article is no longer available",
        "sorry, this gift link",
        "this free article link has expired"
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

    internal data class RawSocialMention(
        val candidateUrls: List<String>,
        val platform: GiftSourcePlatform,
        val authorLabel: String,
        val sourcePostUrl: String,
        val postedAtDisplay: String? = null,
        val postSnippet: String? = null
    )

    data class DiscoveryOutcome(
        val sourceReports: List<GiftSourceReport>,
        val candidates: List<GiftLinkCandidate>
    )

    /**
     * Searches Bluesky, Hacker News, and Reddit concurrently for shared gift links matching
     * [targetUrl], then cleans and live-verifies unique matched gift URLs.
     */
    suspend fun discoverGiftLinks(
        targetUrl: String,
        profile: GiftPublisherProfile,
        detectedTitle: String? = null,
        blueskyJwtProvider: (suspend (forceRefresh: Boolean) -> String?)? = null,
        onSourceReportUpdate: (GiftSourceReport) -> Unit = {},
        onCandidatesUpdate: (List<GiftLinkCandidate>) -> Unit = {}
    ): DiscoveryOutcome = withContext(Dispatchers.IO) {
        val trimmedTarget = targetUrl.trim()
        if (UrlSecurityValidator.validateRedirectTarget(trimmedTarget) != null) {
            val blockedReports = GiftSourcePlatform.entries.map { platform ->
                GiftSourceReport(
                    platform = platform,
                    status = GiftSourceScanStatus.ERROR,
                    shortStatusLabel = "BLOCKED URL",
                    detail = "Target URL blocked by SSRF/scheme guard"
                )
            }
            return@withContext DiscoveryOutcome(blockedReports, emptyList())
        }

        val (sourceReports, rawMatchedCandidates) = coroutineScope {
            val bskyTask = async {
                searchBluesky(trimmedTarget, profile, detectedTitle, blueskyJwtProvider)
                    .also { onSourceReportUpdate(it.first) }
            }
            val hnTask = async {
                searchHackerNews(trimmedTarget, profile, detectedTitle)
                    .also { onSourceReportUpdate(it.first) }
            }
            val redditTask = async {
                searchReddit(trimmedTarget, profile, detectedTitle)
                    .also { onSourceReportUpdate(it.first) }
            }

            val results = listOf(bskyTask, hnTask, redditTask).awaitAll()
            val reports = results.map { it.first }.sortedBy { it.platform.rank }
            val candidates = results.flatMap { it.second }
            reports to candidates
        }

        // Deduplicate by cleaned gift URL, preserving earliest/highest-rank platform attribution
        val uniqueCandidates = rawMatchedCandidates
            .distinctBy { it.giftUrl }
            .take(MAX_LIVE_VERIFICATIONS)

        if (uniqueCandidates.isEmpty()) {
            return@withContext DiscoveryOutcome(sourceReports, emptyList())
        }

        // Emit checking placeholders immediately so users see matched gift links right away
        onCandidatesUpdate(uniqueCandidates)

        // Stage 2: Live HTML verification (bounded concurrent fetches)
        val verifiedCandidates = coroutineScope {
            uniqueCandidates.map { candidate ->
                async { verifyGiftCandidateLive(candidate) }
            }.awaitAll()
        }.sortedWith(
            compareBy<GiftLinkCandidate>(
                {
                    when (it.validationStatus) {
                        GiftValidationStatus.VERIFIED_UNLOCKED -> 0
                        GiftValidationStatus.GIFT_UNVERIFIED -> 1
                        GiftValidationStatus.CHECKING -> 2
                        GiftValidationStatus.EXPIRED_OR_LOCKED -> 3
                    }
                },
                { it.sourcePlatform.rank }
            )
        )

        onCandidatesUpdate(verifiedCandidates)
        DiscoveryOutcome(sourceReports, verifiedCandidates)
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // Source 1: Bluesky (`app.bsky.feed.searchPosts`)
    // ─────────────────────────────────────────────────────────────────────────────

    private suspend fun searchBluesky(
        targetUrl: String,
        profile: GiftPublisherProfile,
        detectedTitle: String?,
        jwtProvider: (suspend (Boolean) -> String?)?
    ): Pair<GiftSourceReport, List<GiftLinkCandidate>> {
        val startMs = System.currentTimeMillis()
        val traces = mutableListOf<NetworkTraceEntry>()
        val category = "GIFT:BLUESKY"

        val slug = GiftPublisherRegistry.extractSearchSlugOrId(targetUrl)
        val keywords = GiftPublisherRegistry.extractQueryKeywords(targetUrl, detectedTitle, maxWords = 4)
        val queries = buildList {
            if (slug.length >= 10) {
                add("${profile.baseDomain} $slug")
            }
            if (keywords.isNotEmpty()) {
                add("${profile.baseDomain} ${keywords.joinToString(" ")} gift")
            }
            if (isEmpty()) {
                add("${profile.baseDomain} ${profile.primarySearchToken}")
            }
        }.distinct().take(2)

        return try {
            var accessJwt = jwtProvider?.invoke(false)
            val usedAuth = !accessJwt.isNullOrBlank()
            val allMentions = mutableListOf<RawSocialMention>()
            var lastHttpCode: Int? = null
            var hitAuthBlock = false
            var hitRateLimit = false

            for (query in queries) {
                val baseHost = if (!accessJwt.isNullOrBlank()) {
                    "https://bsky.social"
                } else {
                    "https://public.api.bsky.app"
                }
                val endpoint = "$baseHost/xrpc/app.bsky.feed.searchPosts?q=${urlEncode(query)}&limit=25&sort=latest"
                var resp = fetchJsonOrHtml(
                    url = endpoint,
                    maxBytes = MAX_API_JSON_BYTES,
                    bearerToken = accessJwt,
                    userAgent = BROWSER_USER_AGENT,
                    traceCategory = category,
                    traces = traces
                )

                // Retry once with refreshed JWT if an authenticated session expired
                if (resp.code == 401 && jwtProvider != null && usedAuth) {
                    accessJwt = jwtProvider.invoke(true)
                    if (!accessJwt.isNullOrBlank()) {
                        resp = fetchJsonOrHtml(
                            url = endpoint,
                            maxBytes = MAX_API_JSON_BYTES,
                            bearerToken = accessJwt,
                            userAgent = BROWSER_USER_AGENT,
                            traceCategory = category,
                            traces = traces
                        )
                    }
                }

                lastHttpCode = resp.code.takeIf { it > 0 } ?: lastHttpCode

                when (resp.code) {
                    200 -> {
                        allMentions.addAll(parseBlueskyPostsJson(resp.body))
                    }
                    401, 403 -> {
                        hitAuthBlock = true
                        break
                    }
                    429 -> {
                        hitRateLimit = true
                        break
                    }
                }

                // Stop early if first query already yielded matching gift links
                val quickMatches = matchMentionsToGiftCandidates(allMentions, targetUrl, profile, traces, category)
                if (quickMatches.isNotEmpty()) {
                    val durationMs = System.currentTimeMillis() - startMs
                    return GiftSourceReport(
                        platform = GiftSourcePlatform.BLUESKY,
                        status = GiftSourceScanStatus.FOUND,
                        shortStatusLabel = "${quickMatches.size} GIFT · ${allMentions.size} POSTS",
                        detail = "Found ${quickMatches.size} gift link(s) across ${allMentions.size} Bluesky post(s)",
                        scannedPostsCount = allMentions.size,
                        matchedGiftCount = quickMatches.size,
                        durationMs = durationMs,
                        httpStatusCode = 200,
                        usedAuthenticatedSession = usedAuth,
                        traceEntries = traces.toList()
                    ) to quickMatches
                }
            }

            val matched = matchMentionsToGiftCandidates(allMentions, targetUrl, profile, traces, category)
            val durationMs = System.currentTimeMillis() - startMs

            val report = when {
                matched.isNotEmpty() -> GiftSourceReport(
                    platform = GiftSourcePlatform.BLUESKY,
                    status = GiftSourceScanStatus.FOUND,
                    shortStatusLabel = "${matched.size} GIFT · ${allMentions.size} POSTS",
                    detail = "Found ${matched.size} gift link(s) across ${allMentions.size} Bluesky post(s)",
                    scannedPostsCount = allMentions.size,
                    matchedGiftCount = matched.size,
                    durationMs = durationMs,
                    httpStatusCode = lastHttpCode,
                    usedAuthenticatedSession = usedAuth,
                    traceEntries = traces.toList()
                )
                hitAuthBlock -> GiftSourceReport(
                    platform = GiftSourcePlatform.BLUESKY,
                    status = GiftSourceScanStatus.AUTH_REQUIRED,
                    shortStatusLabel = "HTTP ${lastHttpCode ?: 403} · LOGIN / WEB",
                    detail = if (usedAuth) {
                        "Bluesky rejected the saved App Password (HTTP ${lastHttpCode ?: 401}). Update credentials in Protection or use Bluesky Web below."
                    } else {
                        "Bluesky blocked unauthenticated search (HTTP ${lastHttpCode ?: 403}). Use Bluesky Web below or add an optional App Password in Protection."
                    },
                    scannedPostsCount = allMentions.size,
                    durationMs = durationMs,
                    httpStatusCode = lastHttpCode,
                    usedAuthenticatedSession = usedAuth,
                    traceEntries = traces.toList()
                )
                hitRateLimit -> GiftSourceReport(
                    platform = GiftSourcePlatform.BLUESKY,
                    status = GiftSourceScanStatus.RATE_LIMITED,
                    shortStatusLabel = "HTTP 429 · RATE LIMIT",
                    detail = "Bluesky temporarily rate-limited search — tap Bluesky Web below to search in browser.",
                    durationMs = durationMs,
                    httpStatusCode = 429,
                    usedAuthenticatedSession = usedAuth,
                    traceEntries = traces.toList()
                )
                else -> GiftSourceReport(
                    platform = GiftSourcePlatform.BLUESKY,
                    status = GiftSourceScanStatus.NONE_FOUND,
                    shortStatusLabel = "0 GIFTS · ${allMentions.size} POSTS",
                    detail = "Scanned ${allMentions.size} Bluesky post(s); no gift link matched this exact article.",
                    scannedPostsCount = allMentions.size,
                    durationMs = durationMs,
                    httpStatusCode = lastHttpCode,
                    usedAuthenticatedSession = usedAuth,
                    traceEntries = traces.toList()
                )
            }
            report to matched
        } catch (e: Exception) {
            val durationMs = System.currentTimeMillis() - startMs
            GiftSourceReport(
                platform = GiftSourcePlatform.BLUESKY,
                status = GiftSourceScanStatus.ERROR,
                shortStatusLabel = "ERR · ${e.javaClass.simpleName.take(12)}",
                detail = "Bluesky search failed (${e.javaClass.simpleName}) — use Bluesky Web below.",
                durationMs = durationMs,
                traceEntries = traces.toList()
            ) to emptyList()
        }
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // Source 2: Hacker News (Algolia Public API — Stories + Comments)
    // ─────────────────────────────────────────────────────────────────────────────

    private fun searchHackerNews(
        targetUrl: String,
        profile: GiftPublisherProfile,
        detectedTitle: String?
    ): Pair<GiftSourceReport, List<GiftLinkCandidate>> {
        val startMs = System.currentTimeMillis()
        val traces = mutableListOf<NetworkTraceEntry>()
        val category = "GIFT:HN"

        val slug = GiftPublisherRegistry.extractSearchSlugOrId(targetUrl)
        val keywords = GiftPublisherRegistry.extractQueryKeywords(targetUrl, detectedTitle, maxWords = 4)
        val primaryQuery = when {
            slug.length >= 10 -> slug
            keywords.isNotEmpty() -> "${profile.baseDomain} ${keywords.joinToString(" ")}"
            else -> profile.baseDomain
        }

        return try {
            val url = "https://hn.algolia.com/api/v1/search_by_date?query=${urlEncode(primaryQuery)}&tags=(story,comment)&hitsPerPage=30"
            val resp = fetchJsonOrHtml(
                url = url,
                maxBytes = MAX_API_JSON_BYTES,
                userAgent = BROWSER_USER_AGENT,
                traceCategory = category,
                traces = traces
            )

            val mentions = if (resp.code == 200) parseHackerNewsHitsJson(resp.body) else emptyList()
            val matched = matchMentionsToGiftCandidates(mentions, targetUrl, profile, traces, category)
            val durationMs = System.currentTimeMillis() - startMs

            val report = when {
                matched.isNotEmpty() -> GiftSourceReport(
                    platform = GiftSourcePlatform.HACKER_NEWS,
                    status = GiftSourceScanStatus.FOUND,
                    shortStatusLabel = "${matched.size} GIFT · ${mentions.size} ITEMS",
                    detail = "Found ${matched.size} gift link(s) across ${mentions.size} Hacker News stories/comments",
                    scannedPostsCount = mentions.size,
                    matchedGiftCount = matched.size,
                    durationMs = durationMs,
                    httpStatusCode = resp.code,
                    traceEntries = traces.toList()
                )
                resp.code == 429 -> GiftSourceReport(
                    platform = GiftSourcePlatform.HACKER_NEWS,
                    status = GiftSourceScanStatus.RATE_LIMITED,
                    shortStatusLabel = "HTTP 429 · RATE LIMIT",
                    detail = "Hacker News Algolia API rate-limited this request.",
                    durationMs = durationMs,
                    httpStatusCode = 429,
                    traceEntries = traces.toList()
                )
                resp.code != 200 -> GiftSourceReport(
                    platform = GiftSourcePlatform.HACKER_NEWS,
                    status = GiftSourceScanStatus.ERROR,
                    shortStatusLabel = "HTTP ${resp.code} · ERR",
                    detail = "Hacker News API returned HTTP ${resp.code}.",
                    durationMs = durationMs,
                    httpStatusCode = resp.code.takeIf { it > 0 },
                    traceEntries = traces.toList()
                )
                else -> GiftSourceReport(
                    platform = GiftSourcePlatform.HACKER_NEWS,
                    status = GiftSourceScanStatus.NONE_FOUND,
                    shortStatusLabel = "0 GIFTS · ${mentions.size} ITEMS",
                    detail = "Scanned ${mentions.size} Hacker News items; no gift link matched this article.",
                    scannedPostsCount = mentions.size,
                    durationMs = durationMs,
                    httpStatusCode = 200,
                    traceEntries = traces.toList()
                )
            }
            report to matched
        } catch (e: Exception) {
            GiftSourceReport(
                platform = GiftSourcePlatform.HACKER_NEWS,
                status = GiftSourceScanStatus.ERROR,
                shortStatusLabel = "ERR · ${e.javaClass.simpleName.take(12)}",
                detail = "Hacker News lookup failed (${e.javaClass.simpleName}).",
                durationMs = System.currentTimeMillis() - startMs,
                traceEntries = traces.toList()
            ) to emptyList()
        }
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // Source 3: Reddit (Public JSON Search + Matching Submission Comments)
    // ─────────────────────────────────────────────────────────────────────────────

    private fun searchReddit(
        targetUrl: String,
        profile: GiftPublisherProfile,
        detectedTitle: String?
    ): Pair<GiftSourceReport, List<GiftLinkCandidate>> {
        val startMs = System.currentTimeMillis()
        val traces = mutableListOf<NetworkTraceEntry>()
        val category = "GIFT:REDDIT"

        val slug = GiftPublisherRegistry.extractSearchSlugOrId(targetUrl)
        val keywords = GiftPublisherRegistry.extractQueryKeywords(targetUrl, detectedTitle, maxWords = 4)
        val searchQuery = when {
            slug.length >= 10 -> "url:$slug OR \"$slug\""
            keywords.isNotEmpty() -> "${profile.baseDomain} ${keywords.joinToString(" ")}"
            else -> profile.baseDomain
        }

        return try {
            val searchUrl = "https://www.reddit.com/search.json?q=${urlEncode(searchQuery)}&sort=new&limit=12&raw_json=1"
            val searchResp = fetchJsonOrHtml(
                url = searchUrl,
                maxBytes = MAX_API_JSON_BYTES,
                userAgent = REDDIT_USER_AGENT,
                traceCategory = category,
                traces = traces
            )

            if (searchResp.code == 429 || searchResp.code == 403) {
                return GiftSourceReport(
                    platform = GiftSourcePlatform.REDDIT,
                    status = GiftSourceScanStatus.RATE_LIMITED,
                    shortStatusLabel = "HTTP ${searchResp.code} · BLOCKED",
                    detail = "Reddit throttled unauthenticated JSON search (HTTP ${searchResp.code}) — use Google/DDG web search below.",
                    durationMs = System.currentTimeMillis() - startMs,
                    httpStatusCode = searchResp.code,
                    traceEntries = traces.toList()
                ) to emptyList()
            }

            if (searchResp.code != 200) {
                return GiftSourceReport(
                    platform = GiftSourcePlatform.REDDIT,
                    status = GiftSourceScanStatus.ERROR,
                    shortStatusLabel = "HTTP ${searchResp.code} · ERR",
                    detail = "Reddit search returned HTTP ${searchResp.code}.",
                    durationMs = System.currentTimeMillis() - startMs,
                    httpStatusCode = searchResp.code.takeIf { it > 0 },
                    traceEntries = traces.toList()
                ) to emptyList()
            }

            val parsedListing = parseRedditSearchJson(searchResp.body)
            val allMentions = mutableListOf<RawSocialMention>()
            allMentions.addAll(parsedListing.mentions)

            // Inspect top comments on up to 3 matching threads (where users share gift links in comments)
            val relevantThreadPermalinks = parsedListing.threadPermalinks
                .filter { (_, threadUrl) ->
                    threadUrl.contains(profile.baseDomain, ignoreCase = true) ||
                        (slug.length >= 8 && threadUrl.contains(slug, ignoreCase = true))
                }
                .map { it.first }
                .take(MAX_REDDIT_THREADS_TO_INSPECT)

            for (permalink in relevantThreadPermalinks) {
                val commentsUrl = "https://www.reddit.com${permalink.trimEnd('/')}.json?limit=25&depth=2&raw_json=1"
                val commentsResp = fetchJsonOrHtml(
                    url = commentsUrl,
                    maxBytes = MAX_API_JSON_BYTES,
                    userAgent = REDDIT_USER_AGENT,
                    traceCategory = category,
                    traces = traces
                )
                if (commentsResp.code == 200) {
                    allMentions.addAll(parseRedditCommentsJson(commentsResp.body, permalink))
                }
            }

            val matched = matchMentionsToGiftCandidates(allMentions, targetUrl, profile, traces, category)
            val durationMs = System.currentTimeMillis() - startMs

            val report = if (matched.isNotEmpty()) {
                GiftSourceReport(
                    platform = GiftSourcePlatform.REDDIT,
                    status = GiftSourceScanStatus.FOUND,
                    shortStatusLabel = "${matched.size} GIFT · ${allMentions.size} ITEMS",
                    detail = "Found ${matched.size} gift link(s) across ${allMentions.size} Reddit posts/comments",
                    scannedPostsCount = allMentions.size,
                    matchedGiftCount = matched.size,
                    durationMs = durationMs,
                    httpStatusCode = 200,
                    traceEntries = traces.toList()
                )
            } else {
                GiftSourceReport(
                    platform = GiftSourcePlatform.REDDIT,
                    status = GiftSourceScanStatus.NONE_FOUND,
                    shortStatusLabel = "0 GIFTS · ${allMentions.size} ITEMS",
                    detail = "Scanned ${allMentions.size} Reddit posts/comments; no gift link matched this article.",
                    scannedPostsCount = allMentions.size,
                    durationMs = durationMs,
                    httpStatusCode = 200,
                    traceEntries = traces.toList()
                )
            }
            report to matched
        } catch (e: Exception) {
            GiftSourceReport(
                platform = GiftSourcePlatform.REDDIT,
                status = GiftSourceScanStatus.ERROR,
                shortStatusLabel = "ERR · ${e.javaClass.simpleName.take(12)}",
                detail = "Reddit lookup failed (${e.javaClass.simpleName}).",
                durationMs = System.currentTimeMillis() - startMs,
                traceEntries = traces.toList()
            ) to emptyList()
        }
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // Candidate Filtering, Official Shortener Resolution & Tracker Cleaning
    // ─────────────────────────────────────────────────────────────────────────────

    private fun matchMentionsToGiftCandidates(
        mentions: List<RawSocialMention>,
        targetUrl: String,
        profile: GiftPublisherProfile,
        traces: MutableList<NetworkTraceEntry>,
        traceCategory: String
    ): List<GiftLinkCandidate> {
        val candidates = mutableListOf<GiftLinkCandidate>()
        val seenGiftUrls = HashSet<String>()
        var shortenerExpansions = 0

        for (mention in mentions) {
            for (rawCandidate in mention.candidateUrls) {
                val cleanedRaw = rawCandidate.trim().trimEnd('.', ',', ')', ']', '>', '"', '\'')
                if (!UrlSecurityValidator.isSafeHttpUrl(cleanedRaw)) continue

                val host = UrlSecurityValidator.extractHost(cleanedRaw)
                val resolvedUrl = if (
                    GiftPublisherRegistry.isOfficialGiftShortenerFor(host, profile) &&
                    shortenerExpansions < MAX_SHORTENER_EXPANSIONS_PER_SOURCE
                ) {
                    shortenerExpansions++
                    expandOfficialGiftShortener(cleanedRaw, traces, traceCategory) ?: cleanedRaw
                } else {
                    cleanedRaw
                }

                val giftSignature = GiftPublisherRegistry.detectGiftSignature(resolvedUrl, profile) ?: continue
                if (!GiftPublisherRegistry.matchesTargetArticle(resolvedUrl, targetUrl, profile)) continue

                // Clean tracking params (smid, reflink, utm_*, sref, etc.) while preserving the gift token
                val cleanedGiftUrl = LinkCleaner.cleanSingleUrl(
                    rawUrl = resolvedUrl,
                    keepAmazonAffiliate = false,
                    strictMode = false
                ).cleanedUrl

                // Ensure cleaning preserved the gift token
                val verifiedSignature = GiftPublisherRegistry.detectGiftSignature(cleanedGiftUrl, profile)
                    ?: giftSignature

                if (seenGiftUrls.add(cleanedGiftUrl)) {
                    candidates.add(
                        GiftLinkCandidate(
                            giftUrl = cleanedGiftUrl,
                            rawMatchedUrl = cleanedRaw,
                            sourcePlatform = mention.platform,
                            authorLabel = mention.authorLabel,
                            sourcePostUrl = mention.sourcePostUrl,
                            postedAtDisplay = mention.postedAtDisplay,
                            postSnippet = mention.postSnippet,
                            publisherName = profile.displayName,
                            giftParamMatched = verifiedSignature,
                            validationStatus = GiftValidationStatus.CHECKING,
                            statusDetail = "Matched ${profile.displayName} gift token ($verifiedSignature) — verifying unlocked HTML...",
                            shortStatusLabel = "VERIFYING..."
                        )
                    )
                }
            }
        }
        return candidates
    }

    private fun expandOfficialGiftShortener(
        shortUrl: String,
        traces: MutableList<NetworkTraceEntry>,
        traceCategory: String
    ): String? {
        var current = shortUrl
        repeat(3) {
            if (UrlSecurityValidator.validateRedirectTarget(current) != null) return null
            val resp = fetchJsonOrHtml(
                url = current,
                maxBytes = 4096L,
                userAgent = BROWSER_USER_AGENT,
                traceCategory = traceCategory,
                traces = traces
            )
            if (resp.code in 300..399 && !resp.locationHeader.isNullOrBlank()) {
                val next = UrlExpander.resolveRedirectLocation(current, resp.locationHeader)
                if (UrlSecurityValidator.validateRedirectTarget(next) != null) return null
                current = next
            } else {
                return current
            }
        }
        return current
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // Stage 2: Live Unlocked Verification (Active Gift vs Expired / Paywalled)
    // ─────────────────────────────────────────────────────────────────────────────

    private fun verifyGiftCandidateLive(candidate: GiftLinkCandidate): GiftLinkCandidate {
        val traces = mutableListOf<NetworkTraceEntry>()
        val category = "GIFT:VERIFY"

        return try {
            var currentUrl = candidate.giftUrl
            var lastResp = FetchPayload(0, "")
            var hops = 0

            while (hops <= 3) {
                if (UrlSecurityValidator.validateRedirectTarget(currentUrl) != null) {
                    return candidate.copy(
                        validationStatus = GiftValidationStatus.GIFT_UNVERIFIED,
                        statusDetail = "Verification skipped by URL safety guard",
                        shortStatusLabel = "GIFT · UNVERIFIED",
                        traceEntries = traces.toList()
                    )
                }
                val resp = fetchJsonOrHtml(
                    url = currentUrl,
                    maxBytes = MAX_VERIFY_HTML_BYTES,
                    userAgent = BROWSER_USER_AGENT,
                    traceCategory = category,
                    traces = traces
                )
                lastResp = resp
                if (resp.code in 300..399 && !resp.locationHeader.isNullOrBlank() && hops < 3) {
                    val next = UrlExpander.resolveRedirectLocation(currentUrl, resp.locationHeader)
                    if (UrlSecurityValidator.validateRedirectTarget(next) != null) break
                    currentUrl = next
                    hops++
                } else {
                    break
                }
            }

            if (lastResp.code == 200 && lastResp.body.isNotBlank()) {
                val evaluated = evaluateGiftHtml(lastResp.body, wasTruncated = lastResp.wasTruncated)
                candidate.copy(
                    validationStatus = evaluated.status,
                    estimatedWordCount = evaluated.wordCount.takeIf { it > 0 },
                    editorialParagraphCount = evaluated.editorialParagraphCount,
                    extractedTitle = evaluated.extractedTitle,
                    statusDetail = evaluated.detail,
                    shortStatusLabel = evaluated.shortLabel,
                    httpStatusCode = 200,
                    detectedFlags = evaluated.flags,
                    traceEntries = traces.toList()
                )
            } else {
                val detail = when (lastResp.code) {
                    403, 429, 503 -> "Matched valid gift token, but publisher gated automated check (HTTP ${lastResp.code}) — tap to open directly"
                    else -> "Matched valid gift token; live verification returned HTTP ${lastResp.code}"
                }
                candidate.copy(
                    validationStatus = GiftValidationStatus.GIFT_UNVERIFIED,
                    statusDetail = detail,
                    shortStatusLabel = if (lastResp.code > 0) "GIFT · HTTP ${lastResp.code}" else "GIFT · UNVERIFIED",
                    httpStatusCode = lastResp.code.takeIf { it > 0 },
                    detectedFlags = listOfNotNull(lastResp.code.takeIf { it > 0 }?.let { "http_$it" }),
                    traceEntries = traces.toList()
                )
            }
        } catch (e: Exception) {
            candidate.copy(
                validationStatus = GiftValidationStatus.GIFT_UNVERIFIED,
                statusDetail = "Matched valid gift token; live check timed out (${e.javaClass.simpleName}) — tap to open directly",
                shortStatusLabel = "GIFT · UNVERIFIED",
                detectedFlags = listOf("exception:${e.javaClass.simpleName}"),
                traceEntries = traces.toList()
            )
        }
    }

    internal data class GiftHtmlEvaluation(
        val status: GiftValidationStatus,
        val wordCount: Int,
        val editorialParagraphCount: Int,
        val extractedTitle: String?,
        val detail: String,
        val shortLabel: String,
        val flags: List<String>
    )

    internal fun evaluateGiftHtml(html: String, wasTruncated: Boolean = false): GiftHtmlEvaluation {
        val lower = html.lowercase()
        val matchedExpired = EXPIRED_GIFT_MARKERS.firstOrNull { lower.contains(it) }
        if (matchedExpired != null) {
            return GiftHtmlEvaluation(
                status = GiftValidationStatus.EXPIRED_OR_LOCKED,
                wordCount = 0,
                editorialParagraphCount = 0,
                extractedTitle = ArchiveShareFormatter.extractArticleTitle(html),
                detail = "Publisher reports this gift link has expired or reached its limit",
                shortLabel = "EXPIRED GIFT",
                flags = listOf("expired_gift:$matchedExpired")
            )
        }

        val heuristic = ArchiveLookupEngine.evaluateArchivedHtml(html, wasTruncated = wasTruncated)
        return when (heuristic.status) {
            ArchiveValidationStatus.VERIFIED_FULL_ARTICLE -> GiftHtmlEvaluation(
                status = GiftValidationStatus.VERIFIED_UNLOCKED,
                wordCount = heuristic.wordCount,
                editorialParagraphCount = heuristic.editorialParagraphCount,
                extractedTitle = heuristic.extractedTitle,
                detail = "Unlocked gift article verified (${heuristic.editorialParagraphCount} paragraphs · ~${heuristic.wordCount} words)",
                shortLabel = "UNLOCKED · ${heuristic.editorialParagraphCount}p · ${heuristic.wordCount}w",
                flags = heuristic.detectedFlags
            )
            ArchiveValidationStatus.SNAPSHOT_PARTIAL_OR_PAYWALLED -> GiftHtmlEvaluation(
                status = GiftValidationStatus.EXPIRED_OR_LOCKED,
                wordCount = heuristic.wordCount,
                editorialParagraphCount = heuristic.editorialParagraphCount,
                extractedTitle = heuristic.extractedTitle,
                detail = "Gift link appears expired or still paywalled (${heuristic.editorialParagraphCount} editorial paragraphs)",
                shortLabel = "LOCKED / EXPIRED · ${heuristic.editorialParagraphCount}p",
                flags = heuristic.detectedFlags
            )
            else -> GiftHtmlEvaluation(
                status = GiftValidationStatus.GIFT_UNVERIFIED,
                wordCount = heuristic.wordCount,
                editorialParagraphCount = heuristic.editorialParagraphCount,
                extractedTitle = heuristic.extractedTitle,
                detail = "Valid gift token matched, but page uses JS rendering or bot protection — tap to open directly",
                shortLabel = "GIFT · UNVERIFIED",
                flags = heuristic.detectedFlags
            )
        }
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // Pure, Unit-Testable JSON Parsers for Bluesky, Hacker News & Reddit
    // ─────────────────────────────────────────────────────────────────────────────

    internal fun parseBlueskyPostsJson(jsonText: String): List<RawSocialMention> {
        return try {
            val root = JSONObject(jsonText.trim())
            val posts = root.optJSONArray("posts") ?: return emptyList()
            val mentions = mutableListOf<RawSocialMention>()

            for (i in 0 until posts.length()) {
                val post = posts.optJSONObject(i) ?: continue
                val authorObj = post.optJSONObject("author")
                val handle = authorObj?.optString("handle", "").orEmpty().trim()
                val uri = post.optString("uri", "").trim()
                val rkey = uri.substringAfterLast('/', "")
                val postUrl = if (handle.isNotBlank() && rkey.isNotBlank()) {
                    "https://bsky.app/profile/$handle/post/$rkey"
                } else {
                    "https://bsky.app"
                }

                val record = post.optJSONObject("record")
                val text = record?.optString("text", "").orEmpty()
                val createdAt = record?.optString("createdAt", "").orEmpty().take(10).ifBlank { null }

                val urls = LinkedHashSet<String>()
                // 1. Rich-text facets (full untruncated link URIs!)
                val facets = record?.optJSONArray("facets")
                if (facets != null) {
                    for (f in 0 until facets.length()) {
                        val features = facets.optJSONObject(f)?.optJSONArray("features") ?: continue
                        for (k in 0 until features.length()) {
                            val feat = features.optJSONObject(k) ?: continue
                            val featUri = feat.optString("uri", "").trim()
                            if (featUri.startsWith("http", ignoreCase = true)) {
                                urls.add(featUri)
                            }
                        }
                    }
                }
                // 2. External link cards & quoted embeds
                collectBlueskyEmbedUrls(post.optJSONObject("embed"), urls)
                collectBlueskyEmbedUrls(record?.optJSONObject("embed"), urls)
                // 3. Plain text URL fallback
                extractUrlsFromText(text).forEach { urls.add(it) }

                if (urls.isNotEmpty()) {
                    mentions.add(
                        RawSocialMention(
                            candidateUrls = urls.toList(),
                            platform = GiftSourcePlatform.BLUESKY,
                            authorLabel = if (handle.isNotBlank()) "@$handle" else "Bluesky user",
                            sourcePostUrl = postUrl,
                            postedAtDisplay = createdAt,
                            postSnippet = text.replace(Regex("""\s+"""), " ").trim().take(140).ifBlank { null }
                        )
                    )
                }
            }
            mentions
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun collectBlueskyEmbedUrls(embed: JSONObject?, out: MutableSet<String>) {
        if (embed == null) return
        embed.optJSONObject("external")?.optString("uri", "")?.trim()
            ?.takeIf { it.startsWith("http", ignoreCase = true) }
            ?.let { out.add(it) }
        embed.optJSONObject("media")?.let { collectBlueskyEmbedUrls(it, out) }
        val quotedRecord = embed.optJSONObject("record")
        if (quotedRecord != null) {
            val quotedEmbeds = quotedRecord.optJSONArray("embeds")
            if (quotedEmbeds != null) {
                for (i in 0 until quotedEmbeds.length()) {
                    collectBlueskyEmbedUrls(quotedEmbeds.optJSONObject(i), out)
                }
            }
            quotedRecord.optJSONObject("value")?.optJSONObject("embed")?.let {
                collectBlueskyEmbedUrls(it, out)
            }
        }
    }

    internal fun parseHackerNewsHitsJson(jsonText: String): List<RawSocialMention> {
        return try {
            val root = JSONObject(jsonText.trim())
            val hits = root.optJSONArray("hits") ?: return emptyList()
            val mentions = mutableListOf<RawSocialMention>()

            for (i in 0 until hits.length()) {
                val hit = hits.optJSONObject(i) ?: continue
                val objectId = hit.optString("objectID", "").trim()
                val author = hit.optString("author", "hn").trim()
                val createdAt = hit.optString("created_at", "").take(10).ifBlank { null }
                val storyUrl = hit.optString("url", "").trim()
                val parentStoryUrl = hit.optString("story_url", "").trim()
                val commentHtml = hit.optString("comment_text", "")
                val unescapedComment = decodeBasicEntities(commentHtml)

                val urls = LinkedHashSet<String>()
                if (storyUrl.startsWith("http", ignoreCase = true)) urls.add(storyUrl)
                if (parentStoryUrl.startsWith("http", ignoreCase = true)) urls.add(parentStoryUrl)
                extractUrlsFromText(unescapedComment).forEach { urls.add(it) }

                if (urls.isNotEmpty()) {
                    val snippet = unescapedComment
                        .replace(Regex("""<[^>]+>"""), " ")
                        .replace(Regex("""\s+"""), " ")
                        .trim()
                        .ifBlank { hit.optString("title", "").trim() }
                        .take(140)
                        .ifBlank { null }

                    mentions.add(
                        RawSocialMention(
                            candidateUrls = urls.toList(),
                            platform = GiftSourcePlatform.HACKER_NEWS,
                            authorLabel = "HN · $author",
                            sourcePostUrl = if (objectId.isNotBlank()) {
                                "https://news.ycombinator.com/item?id=$objectId"
                            } else {
                                "https://news.ycombinator.com"
                            },
                            postedAtDisplay = createdAt,
                            postSnippet = snippet
                        )
                    )
                }
            }
            mentions
        } catch (_: Exception) {
            emptyList()
        }
    }

    internal data class RedditSearchParsed(
        val mentions: List<RawSocialMention>,
        val threadPermalinks: List<Pair<String, String>>
    )

    internal fun parseRedditSearchJson(jsonText: String): RedditSearchParsed {
        return try {
            val root = JSONObject(jsonText.trim())
            val children = root.optJSONObject("data")?.optJSONArray("children")
                ?: return RedditSearchParsed(emptyList(), emptyList())

            val mentions = mutableListOf<RawSocialMention>()
            val threads = mutableListOf<Pair<String, String>>()

            for (i in 0 until children.length()) {
                val data = children.optJSONObject(i)?.optJSONObject("data") ?: continue
                val subreddit = data.optString("subreddit", "reddit").trim()
                val permalink = data.optString("permalink", "").trim()
                val postUrl = data.optString("url", "").trim()
                val selftext = data.optString("selftext", "")
                val title = data.optString("title", "").trim()

                if (permalink.startsWith("/r/")) {
                    threads.add(permalink to postUrl)
                }

                val urls = LinkedHashSet<String>()
                if (postUrl.startsWith("http", ignoreCase = true)) urls.add(postUrl)
                extractUrlsFromText(selftext).forEach { urls.add(it) }

                if (urls.isNotEmpty()) {
                    mentions.add(
                        RawSocialMention(
                            candidateUrls = urls.toList(),
                            platform = GiftSourcePlatform.REDDIT,
                            authorLabel = "r/$subreddit",
                            sourcePostUrl = if (permalink.startsWith("/")) {
                                "https://www.reddit.com$permalink"
                            } else {
                                "https://www.reddit.com"
                            },
                            postSnippet = title.take(140).ifBlank { null }
                        )
                    )
                }
            }
            RedditSearchParsed(mentions, threads)
        } catch (_: Exception) {
            RedditSearchParsed(emptyList(), emptyList())
        }
    }

    internal fun parseRedditCommentsJson(jsonText: String, fallbackPermalink: String): List<RawSocialMention> {
        return try {
            val array = JSONArray(jsonText.trim())
            if (array.length() < 2) return emptyList()
            val commentsListing = array.optJSONObject(1)?.optJSONObject("data")?.optJSONArray("children")
                ?: return emptyList()
            val mentions = mutableListOf<RawSocialMention>()
            collectRedditCommentMentions(commentsListing, fallbackPermalink, mentions)
            mentions
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun collectRedditCommentMentions(
        children: JSONArray,
        fallbackPermalink: String,
        out: MutableList<RawSocialMention>
    ) {
        for (i in 0 until children.length()) {
            val node = children.optJSONObject(i) ?: continue
            if (node.optString("kind") != "t1") continue
            val data = node.optJSONObject("data") ?: continue
            val body = data.optString("body", "")
            val subreddit = data.optString("subreddit", "reddit").trim()
            val permalink = data.optString("permalink", fallbackPermalink).trim()
            val urls = extractUrlsFromText(body)
            if (urls.isNotEmpty()) {
                out.add(
                    RawSocialMention(
                        candidateUrls = urls,
                        platform = GiftSourcePlatform.REDDIT,
                        authorLabel = "r/$subreddit",
                        sourcePostUrl = if (permalink.startsWith("/")) {
                            "https://www.reddit.com$permalink"
                        } else {
                            "https://www.reddit.com"
                        },
                        postSnippet = body.replace(Regex("""\s+"""), " ").trim().take(140).ifBlank { null }
                    )
                )
            }
            val replies = data.optJSONObject("replies")?.optJSONObject("data")?.optJSONArray("children")
            if (replies != null) {
                collectRedditCommentMentions(replies, fallbackPermalink, out)
            }
        }
    }

    private fun extractUrlsFromText(text: String): List<String> {
        if (text.isBlank()) return emptyList()
        return URL_EXTRACT_REGEX.findAll(text)
            .map { decodeBasicEntities(it.value).trimEnd('.', ',', ')', ']', '>', '"', '\'') }
            .filter { it.startsWith("http", ignoreCase = true) }
            .distinct()
            .toList()
    }

    private fun decodeBasicEntities(input: String): String {
        return input
            .replace("&amp;", "&")
            .replace("&#x2F;", "/")
            .replace("&#x27;", "'")
            .replace("&quot;", "\"")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
    }

    private data class FetchPayload(
        val code: Int,
        val body: String,
        val locationHeader: String? = null,
        val wasTruncated: Boolean = false
    )

    private fun fetchJsonOrHtml(
        url: String,
        maxBytes: Long,
        bearerToken: String? = null,
        userAgent: String,
        traceCategory: String,
        traces: MutableList<NetworkTraceEntry>
    ): FetchPayload {
        val blockReason = UrlSecurityValidator.validateRedirectTarget(url)
        if (blockReason != null) {
            traces.add(
                NetworkTraceRecorder.record(
                    category = traceCategory,
                    method = "GET",
                    url = url,
                    note = "blocked: $blockReason"
                )
            )
            return FetchPayload(0, "")
        }

        val reqBuilder = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .header("Accept", "application/json,text/html,application/xhtml+xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "en-US,en;q=0.9")
            .get()

        if (!bearerToken.isNullOrBlank()) {
            reqBuilder.header("Authorization", "Bearer $bearerToken")
        }

        val startMs = System.currentTimeMillis()
        client.newCall(reqBuilder.build()).execute().use { response ->
            val durationMs = System.currentTimeMillis() - startMs
            val code = response.code
            val loc = response.header("Location")?.trim()
            val contentType = response.header("Content-Type")

            var text = ""
            var bytesRead = 0
            var wasTruncated = false

            if (code !in 300..399) {
                try {
                    response.body?.source()?.let { source ->
                        val hasMore = source.request(maxBytes + 1L)
                        val available = source.buffer.size
                        val toRead = minOf(available, maxBytes)
                        wasTruncated = hasMore || available > maxBytes
                        bytesRead = toRead.toInt()
                        text = source.buffer.clone().readString(toRead, StandardCharsets.UTF_8)
                    }
                } catch (_: Exception) {
                    text = ""
                }
            }

            // Security: Never log Authorization headers or bearer tokens in traces
            traces.add(
                NetworkTraceRecorder.record(
                    category = traceCategory,
                    method = "GET",
                    url = url,
                    statusCode = code,
                    durationMs = durationMs,
                    responseBytes = bytesRead,
                    contentType = contentType,
                    locationHeader = loc,
                    note = buildList {
                        if (!bearerToken.isNullOrBlank()) add("auth:bearer")
                        if (wasTruncated) add("truncated@${maxBytes / 1024}KB")
                    }.joinToString(", ").ifBlank { null }
                )
            )

            return FetchPayload(
                code = code,
                body = text,
                locationHeader = loc,
                wasTruncated = wasTruncated
            )
        }
    }

    private fun urlEncode(value: String): String {
        return URLEncoder.encode(value, StandardCharsets.UTF_8.name())
    }
}
