package com.example.cleaner

import com.example.data.RedditAuthenticatedClient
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
import java.util.Calendar
import java.util.TimeZone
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

    private const val MAX_API_JSON_BYTES = 384 * 1024L
    private const val MAX_VERIFY_HTML_BYTES = 320 * 1024L
    private const val MAX_LIVE_VERIFICATIONS = 3
    private const val MAX_SHORTENER_EXPANSIONS_PER_SOURCE = 8
    private const val MAX_BLUESKY_THREADS_TO_INSPECT = 4
    private const val MAX_REDDIT_THREADS_TO_INSPECT = 3

    private const val BROWSER_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"

    private val URL_EXTRACT_REGEX = Regex(
        """https?://[^\s<>"'\)\]\},;]+""",
        RegexOption.IGNORE_CASE
    )

    private val GIFT_SIGNAL_WORDS = listOf(
        "gift", "unlocked", "free link", "free read", "no paywall", "paywall-free", "shared article"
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
        val postSnippet: String? = null,
        val postAtUri: String? = null,
        val replyCount: Int = 0,
        val hasParentReply: Boolean = false,
        val embedTitle: String? = null
    )

    internal data class BlueskySearchQuerySpec(
        val q: String,
        val domain: String? = null,
        val since: String? = null,
        val limit: Int = 50,
        val stageLabel: String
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
        redditClient: RedditAuthenticatedClient? = null,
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
                searchReddit(trimmedTarget, profile, detectedTitle, redditClient)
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
    // Source 1: Bluesky (`app.bsky.feed.searchPosts` + `app.bsky.feed.getPostThread`)
    // ─────────────────────────────────────────────────────────────────────────────

    /**
     * Builds tiered, structured ATProto `searchPosts` query specs that avoid wildcard `q=*`
     * rejections and brittle plain-text domain/slug matching:
     *  1) Canonical article URL lookup (`q=<canonicalUrl>`) — hits Bluesky's URL-normalized index
     *  2) Unique publisher article-ID lookup (`q=<articleId>&domain=<baseDomain>`, e.g., WSJ `45cd1bc1` or FT UUID)
     *  3) Structured `domain=<baseDomain>` + 2–3 high-signal keywords (no rigid `"gift"` word)
     *  4) Structured `domain=<baseDomain>` + `q=gift` (catches `"Gift link:"` posts with no headline)
     *  5) Inline `q=domain:<baseDomain>` recent sweep (`limit=100`, optional `since=` date window)
     *  6) Official gift shortener fallback (`domain=<shortener>`, e.g., `bloom.bg`, `nyti.ms`, `on.wsj.com`)
     */
    internal fun buildBlueskySearchQueries(
        targetUrl: String,
        profile: GiftPublisherProfile,
        detectedTitle: String?
    ): List<BlueskySearchQuerySpec> {
        val canonicalUrl = GiftPublisherRegistry.extractCanonicalUrl(targetUrl)
        val uniqueArticleId = GiftPublisherRegistry.extractUniqueArticleIdForUrl(targetUrl)
        val keywords = GiftPublisherRegistry.extractQueryKeywords(targetUrl, detectedTitle, maxWords = 5)
        val dateHint = GiftPublisherRegistry.extractUrlDateHint(targetUrl)
        val sinceHint = dateHint?.let { shiftIsoDateBackDays(it, days = 1) }

        val specs = mutableListOf<BlueskySearchQuerySpec>()

        if (canonicalUrl.startsWith("http://", ignoreCase = true) ||
            canonicalUrl.startsWith("https://", ignoreCase = true)
        ) {
            specs.add(
                BlueskySearchQuerySpec(
                    q = canonicalUrl,
                    limit = 50,
                    stageLabel = "url"
                )
            )
        }

        if (!uniqueArticleId.isNullOrBlank()) {
            specs.add(
                BlueskySearchQuerySpec(
                    q = uniqueArticleId,
                    domain = profile.baseDomain,
                    limit = 50,
                    stageLabel = "domain_article_id"
                )
            )
        }

        if (keywords.isNotEmpty()) {
            specs.add(
                BlueskySearchQuerySpec(
                    q = keywords.take(3).joinToString(" "),
                    domain = profile.baseDomain,
                    limit = 50,
                    stageLabel = "domain_keywords"
                )
            )
        }

        specs.add(
            BlueskySearchQuerySpec(
                q = "gift",
                domain = profile.baseDomain,
                limit = 50,
                stageLabel = "domain_gift"
            )
        )

        specs.add(
            BlueskySearchQuerySpec(
                q = "domain:${profile.baseDomain}",
                since = sinceHint,
                limit = 100,
                stageLabel = "domain_recent"
            )
        )

        val primaryShortener = profile.giftShortenerDomains.firstOrNull()
        if (!primaryShortener.isNullOrBlank()) {
            val shortenerQuery = if (keywords.isNotEmpty()) {
                keywords.take(2).joinToString(" ")
            } else {
                "gift"
            }
            specs.add(
                BlueskySearchQuerySpec(
                    q = shortenerQuery,
                    domain = primaryShortener,
                    limit = 25,
                    stageLabel = "shortener_domain"
                )
            )
        }

        return specs.distinctBy { Triple(it.q.lowercase(), it.domain?.lowercase(), it.since) }
    }

    internal fun buildBlueskySearchEndpoint(baseHost: String, spec: BlueskySearchQuerySpec): String {
        return buildString {
            append(baseHost)
            append("/xrpc/app.bsky.feed.searchPosts?q=")
            append(urlEncode(spec.q))
            append("&limit=")
            append(spec.limit.coerceIn(1, 100))
            append("&sort=latest")
            if (!spec.domain.isNullOrBlank()) {
                append("&domain=")
                append(urlEncode(spec.domain))
            }
            if (!spec.since.isNullOrBlank()) {
                append("&since=")
                append(urlEncode(spec.since))
            }
        }
    }

    internal fun selectBlueskyThreadsToInspect(
        mentions: List<RawSocialMention>,
        targetUrl: String,
        profile: GiftPublisherProfile,
        detectedTitle: String?,
        maxThreads: Int = MAX_BLUESKY_THREADS_TO_INSPECT
    ): List<String> {
        val keywords = GiftPublisherRegistry.extractQueryKeywords(targetUrl, detectedTitle, maxWords = 5)

        val scored = mentions.mapNotNull { mention ->
            val atUri = mention.postAtUri?.takeIf { it.startsWith("at://") } ?: return@mapNotNull null
            val linksTargetArticle = mention.candidateUrls.any { candidate ->
                GiftPublisherRegistry.matchesTargetArticle(candidate, targetUrl, profile)
            }
            val linksPublisherOrShortener = mention.candidateUrls.any { candidate ->
                val host = UrlSecurityValidator.extractHost(candidate)
                GiftPublisherRegistry.matchesPublisherHost(host, profile) ||
                    GiftPublisherRegistry.isOfficialGiftShortenerFor(host, profile)
            }
            val textCorpus = "${mention.postSnippet.orEmpty()} ${mention.embedTitle.orEmpty()}".lowercase()
            val keywordHits = keywords.count { kw -> kw.length >= 3 && textCorpus.contains(kw) }
            val hasConversation = mention.replyCount > 0 || mention.hasParentReply

            val priority = when {
                linksTargetArticle && hasConversation -> 100 + mention.replyCount.coerceAtMost(50)
                linksTargetArticle -> 70
                linksPublisherOrShortener && keywordHits >= 2 && hasConversation -> 60 + keywordHits * 5
                keywordHits >= 2 && hasConversation -> 45 + keywordHits * 5
                else -> 0
            }
            if (priority > 0) atUri to priority else null
        }

        return scored
            .sortedByDescending { it.second }
            .map { it.first }
            .distinct()
            .take(maxThreads)
    }

    private suspend fun searchBluesky(
        targetUrl: String,
        profile: GiftPublisherProfile,
        detectedTitle: String?,
        jwtProvider: (suspend (Boolean) -> String?)?
    ): Pair<GiftSourceReport, List<GiftLinkCandidate>> {
        val startMs = System.currentTimeMillis()
        val traces = mutableListOf<NetworkTraceEntry>()
        val category = "GIFT:BLUESKY"
        val querySpecs = buildBlueskySearchQueries(targetUrl, profile, detectedTitle)

        return try {
            var accessJwt = jwtProvider?.invoke(false)
            val usedAuth = !accessJwt.isNullOrBlank()
            val mentionsByKey = LinkedHashMap<String, RawSocialMention>()
            val shortenerCache = HashMap<String, String>()
            var lastHttpCode: Int? = null
            var hitAuthBlock = false
            var hitRateLimit = false
            var inspectedThreads = 0

            suspend fun fetchBluesky(url: String): FetchPayload {
                var resp = fetchJsonOrHtml(
                    url = url,
                    maxBytes = MAX_API_JSON_BYTES,
                    bearerToken = accessJwt,
                    userAgent = BROWSER_USER_AGENT,
                    traceCategory = category,
                    traces = traces
                )
                if (resp.code == 401 && jwtProvider != null && usedAuth) {
                    accessJwt = jwtProvider.invoke(true)
                    if (!accessJwt.isNullOrBlank()) {
                        resp = fetchJsonOrHtml(
                            url = url,
                            maxBytes = MAX_API_JSON_BYTES,
                            bearerToken = accessJwt,
                            userAgent = BROWSER_USER_AGENT,
                            traceCategory = category,
                            traces = traces
                        )
                    }
                }
                return resp
            }

            fun mergeMentions(incoming: List<RawSocialMention>) {
                for (m in incoming) {
                    val key = m.postAtUri?.takeIf { it.isNotBlank() }
                        ?: "${m.sourcePostUrl}#${m.candidateUrls.firstOrNull().orEmpty()}"
                    if (!mentionsByKey.containsKey(key)) {
                        mentionsByKey[key] = m
                    }
                }
            }

            val baseHost = if (!accessJwt.isNullOrBlank()) {
                "https://bsky.social"
            } else {
                "https://public.api.bsky.app"
            }

            fun annotateLastTrace(extra: String) {
                if (traces.isEmpty() || extra.isBlank()) return
                val last = traces.last()
                val mergedNote = listOfNotNull(last.note?.takeIf { it.isNotBlank() }, extra)
                    .joinToString(", ")
                traces[traces.lastIndex] = last.copy(note = mergedNote)
            }

            fun countTargetArticleHits(incoming: List<RawSocialMention>): Int {
                return incoming.count { mention ->
                    mention.candidateUrls.any { candidate ->
                        GiftPublisherRegistry.matchesTargetArticle(candidate, targetUrl, profile)
                    }
                }
            }

            // Stage 1: Tiered structured searchPosts queries (early exit on first matched gift)
            for (spec in querySpecs) {
                val endpoint = buildBlueskySearchEndpoint(baseHost, spec)
                val resp = fetchBluesky(endpoint)
                lastHttpCode = resp.code.takeIf { it > 0 } ?: lastHttpCode

                when (resp.code) {
                    200 -> {
                        val parsed = parseBlueskyPostsJson(resp.body)
                        val articleHits = countTargetArticleHits(parsed)
                        annotateLastTrace("stage=${spec.stageLabel}, posts=${parsed.size}, articleHits=$articleHits")
                        mergeMentions(parsed)
                    }
                    401, 403 -> {
                        annotateLastTrace("stage=${spec.stageLabel}, authBlocked")
                        hitAuthBlock = true
                        break
                    }
                    429 -> {
                        annotateLastTrace("stage=${spec.stageLabel}, rateLimited")
                        hitRateLimit = true
                        break
                    }
                }

                val quickMatches = matchMentionsToGiftCandidates(
                    mentions = mentionsByKey.values.toList(),
                    targetUrl = targetUrl,
                    profile = profile,
                    traces = traces,
                    traceCategory = category,
                    detectedTitle = detectedTitle,
                    shortenerCache = shortenerCache
                )
                if (quickMatches.isNotEmpty()) {
                    return buildBlueskyReport(
                        matched = quickMatches,
                        scannedPosts = mentionsByKey.size,
                        inspectedThreads = inspectedThreads,
                        durationMs = System.currentTimeMillis() - startMs,
                        lastHttpCode = 200,
                        usedAuth = usedAuth,
                        hitAuthBlock = false,
                        hitRateLimit = false,
                        traces = traces
                    ) to quickMatches
                }
            }

            // Stage 2: Inspect thread replies & parents of top matching Bluesky posts
            if (!hitAuthBlock && !hitRateLimit && mentionsByKey.isNotEmpty()) {
                val threadUris = selectBlueskyThreadsToInspect(
                    mentions = mentionsByKey.values.toList(),
                    targetUrl = targetUrl,
                    profile = profile,
                    detectedTitle = detectedTitle
                )
                for (atUri in threadUris) {
                    val threadEndpoint =
                        "$baseHost/xrpc/app.bsky.feed.getPostThread?uri=${urlEncode(atUri)}&depth=6&parentHeight=3"
                    val threadResp = fetchBluesky(threadEndpoint)
                    lastHttpCode = threadResp.code.takeIf { it > 0 } ?: lastHttpCode
                    inspectedThreads++

                    when (threadResp.code) {
                        200 -> {
                            val threadMentions = parseBlueskyThreadJson(threadResp.body)
                            val articleHits = countTargetArticleHits(threadMentions)
                            annotateLastTrace("threadPosts=${threadMentions.size}, articleHits=$articleHits")
                            mergeMentions(threadMentions)
                            val threadMatches = matchMentionsToGiftCandidates(
                                mentions = mentionsByKey.values.toList(),
                                targetUrl = targetUrl,
                                profile = profile,
                                traces = traces,
                                traceCategory = category,
                                detectedTitle = detectedTitle,
                                shortenerCache = shortenerCache
                            )
                            if (threadMatches.isNotEmpty()) {
                                return buildBlueskyReport(
                                    matched = threadMatches,
                                    scannedPosts = mentionsByKey.size,
                                    inspectedThreads = inspectedThreads,
                                    durationMs = System.currentTimeMillis() - startMs,
                                    lastHttpCode = 200,
                                    usedAuth = usedAuth,
                                    hitAuthBlock = false,
                                    hitRateLimit = false,
                                    traces = traces
                                ) to threadMatches
                            }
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
                }
            }

            val matched = matchMentionsToGiftCandidates(
                mentions = mentionsByKey.values.toList(),
                targetUrl = targetUrl,
                profile = profile,
                traces = traces,
                traceCategory = category,
                detectedTitle = detectedTitle,
                shortenerCache = shortenerCache
            )
            val report = buildBlueskyReport(
                matched = matched,
                scannedPosts = mentionsByKey.size,
                inspectedThreads = inspectedThreads,
                durationMs = System.currentTimeMillis() - startMs,
                lastHttpCode = lastHttpCode,
                usedAuth = usedAuth,
                hitAuthBlock = hitAuthBlock,
                hitRateLimit = hitRateLimit,
                traces = traces
            )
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

    private fun buildBlueskyReport(
        matched: List<GiftLinkCandidate>,
        scannedPosts: Int,
        inspectedThreads: Int,
        durationMs: Long,
        lastHttpCode: Int?,
        usedAuth: Boolean,
        hitAuthBlock: Boolean,
        hitRateLimit: Boolean,
        traces: List<NetworkTraceEntry>
    ): GiftSourceReport {
        val threadLabelSuffix = if (inspectedThreads > 0) " · ${inspectedThreads}T" else ""
        val threadDetailSuffix = if (inspectedThreads > 0) " and $inspectedThreads thread(s)" else ""
        return when {
            matched.isNotEmpty() -> GiftSourceReport(
                platform = GiftSourcePlatform.BLUESKY,
                status = GiftSourceScanStatus.FOUND,
                shortStatusLabel = "${matched.size} GIFT · $scannedPosts POSTS$threadLabelSuffix",
                detail = "Found ${matched.size} gift link(s) across $scannedPosts Bluesky post(s)$threadDetailSuffix",
                scannedPostsCount = scannedPosts,
                matchedGiftCount = matched.size,
                inspectedThreadsCount = inspectedThreads,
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
                scannedPostsCount = scannedPosts,
                inspectedThreadsCount = inspectedThreads,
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
                scannedPostsCount = scannedPosts,
                inspectedThreadsCount = inspectedThreads,
                durationMs = durationMs,
                httpStatusCode = 429,
                usedAuthenticatedSession = usedAuth,
                traceEntries = traces.toList()
            )
            else -> GiftSourceReport(
                platform = GiftSourcePlatform.BLUESKY,
                status = GiftSourceScanStatus.NONE_FOUND,
                shortStatusLabel = "0 GIFTS · $scannedPosts POSTS$threadLabelSuffix",
                detail = "Scanned $scannedPosts Bluesky post(s)$threadDetailSuffix; no gift link matched this exact article.",
                scannedPostsCount = scannedPosts,
                inspectedThreadsCount = inspectedThreads,
                durationMs = durationMs,
                httpStatusCode = lastHttpCode,
                usedAuthenticatedSession = usedAuth,
                traceEntries = traces.toList()
            )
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
    // Source 3: Reddit (Isolated WebView Multi-Profile Authenticated JSON Search)
    // ─────────────────────────────────────────────────────────────────────────────

    internal suspend fun searchReddit(
        targetUrl: String,
        profile: GiftPublisherProfile,
        detectedTitle: String?,
        redditClient: RedditAuthenticatedClient?
    ): Pair<GiftSourceReport, List<GiftLinkCandidate>> {
        val startMs = System.currentTimeMillis()
        val traces = mutableListOf<NetworkTraceEntry>()
        val category = "GIFT:REDDIT"

        // Reddit systematically blocks unauthenticated JSON search with HTTP 403.
        // Skip the doomed anonymous request and prompt for isolated WebView Multi-Profile sign-in.
        if (redditClient == null || !redditClient.isSignedIn) {
            val unsupported = redditClient != null && !redditClient.isMultiProfileSupported
            return GiftSourceReport(
                platform = GiftSourcePlatform.REDDIT,
                status = GiftSourceScanStatus.AUTH_REQUIRED,
                shortStatusLabel = if (unsupported) "WEBVIEW OLD · WEB" else "SIGN IN · PROFILE",
                detail = if (unsupported) {
                    "This device's Android System WebView does not support WebViewFeature.MULTI_PROFILE. Update Android System WebView or use Reddit Web below."
                } else {
                    "Reddit blocks unauthenticated JSON search (403). Sign into Reddit in an isolated WebView profile to enable live scans, or use Reddit Web below."
                },
                durationMs = System.currentTimeMillis() - startMs,
                usedAuthenticatedSession = false,
                traceEntries = emptyList()
            ) to emptyList()
        }

        val slug = GiftPublisherRegistry.extractSearchSlugOrId(targetUrl)
        val keywords = GiftPublisherRegistry.extractQueryKeywords(targetUrl, detectedTitle, maxWords = 4)
        val searchQuery = when {
            slug.length >= 10 -> "url:$slug OR \"$slug\""
            keywords.isNotEmpty() -> "${profile.baseDomain} ${keywords.joinToString(" ")}"
            else -> profile.baseDomain
        }
        val userTag = redditClient.signedInUsername?.let { " (u/$it)" }.orEmpty()

        return try {
            redditClient.withAuthenticatedSession { session ->
                var usedHtmlFallback = false
                val searchJsonUrl = "https://old.reddit.com/search.json?q=${urlEncode(searchQuery)}&sort=new&limit=12&raw_json=1"
                val searchJsonResp = session.fetchJson(searchJsonUrl, MAX_API_JSON_BYTES)
                val searchJsonBytes = searchJsonResp.body.toByteArray(StandardCharsets.UTF_8).size
                traces.add(
                    NetworkTraceRecorder.record(
                        category = category,
                        method = "GET",
                        url = searchJsonUrl,
                        statusCode = searchJsonResp.statusCode.takeIf { it > 0 },
                        durationMs = searchJsonResp.durationMs,
                        responseBytes = searchJsonBytes,
                        contentType = searchJsonResp.contentType,
                        note = buildList {
                            add("profile:isolated")
                            add("mode:json")
                            if (searchJsonResp.wasTruncated) add("truncated@${MAX_API_JSON_BYTES / 1024}KB")
                            searchJsonResp.errorNote?.let { add(it) }
                        }.joinToString(", ")
                    )
                )

                val looksLikeJson = searchJsonResp.statusCode == 200 &&
                    searchJsonResp.body.trimStart().startsWith("{")

                val parsedListing: RedditSearchParsed = if (looksLikeJson) {
                    parseRedditSearchJson(searchJsonResp.body)
                } else {
                    // Fallback to real top-level HTML browser navigation on old.reddit.com
                    // whenever Reddit's WAF blocks .json endpoints with HTTP 403.
                    usedHtmlFallback = true
                    val searchHtmlUrl = "https://old.reddit.com/search?q=${urlEncode(searchQuery)}&sort=new&t=all"
                    val searchHtmlResp = session.loadPageHtml(searchHtmlUrl, MAX_API_JSON_BYTES)
                    val searchHtmlBytes = searchHtmlResp.body.toByteArray(StandardCharsets.UTF_8).size
                    traces.add(
                        NetworkTraceRecorder.record(
                            category = category,
                            method = "GET",
                            url = searchHtmlUrl,
                            statusCode = searchHtmlResp.statusCode.takeIf { it > 0 },
                            durationMs = searchHtmlResp.durationMs,
                            responseBytes = searchHtmlBytes,
                            contentType = searchHtmlResp.contentType,
                            note = buildList {
                                add("profile:isolated")
                                add("mode:html_fallback")
                                if (searchHtmlResp.wasTruncated) add("truncated@${MAX_API_JSON_BYTES / 1024}KB")
                                searchHtmlResp.errorNote?.let { add(it) }
                            }.joinToString(", ")
                        )
                    )

                    if (searchHtmlResp.statusCode == 401 || searchHtmlResp.statusCode == 403) {
                        redditClient.markSessionExpired(
                            "Reddit rejected the isolated profile session (HTTP ${searchHtmlResp.statusCode}). Please sign in again."
                        )
                        return@withAuthenticatedSession GiftSourceReport(
                            platform = GiftSourcePlatform.REDDIT,
                            status = GiftSourceScanStatus.AUTH_REQUIRED,
                            shortStatusLabel = "HTTP ${searchHtmlResp.statusCode} · RE-LOGIN",
                            detail = "Reddit rejected the isolated profile session$userTag (HTTP ${searchHtmlResp.statusCode}) across both JSON and HTML modes. Sign in again or use Reddit Web below.",
                            durationMs = System.currentTimeMillis() - startMs,
                            httpStatusCode = searchHtmlResp.statusCode,
                            usedAuthenticatedSession = true,
                            traceEntries = traces.toList()
                        ) to emptyList()
                    }

                    if (searchHtmlResp.statusCode == 429 || searchJsonResp.statusCode == 429) {
                        return@withAuthenticatedSession GiftSourceReport(
                            platform = GiftSourcePlatform.REDDIT,
                            status = GiftSourceScanStatus.RATE_LIMITED,
                            shortStatusLabel = "HTTP 429 · RATE LIMIT",
                            detail = "Reddit temporarily rate-limited the isolated profile$userTag — try again shortly or use Reddit Web below.",
                            durationMs = System.currentTimeMillis() - startMs,
                            httpStatusCode = 429,
                            usedAuthenticatedSession = true,
                            traceEntries = traces.toList()
                        ) to emptyList()
                    }

                    if (searchHtmlResp.statusCode != 200) {
                        val codeLabel = if (searchHtmlResp.statusCode > 0) {
                            "HTTP ${searchHtmlResp.statusCode} · ERR"
                        } else {
                            "ERR · ${(searchHtmlResp.errorNote ?: "PROFILE").take(10).uppercase()}"
                        }
                        return@withAuthenticatedSession GiftSourceReport(
                            platform = GiftSourcePlatform.REDDIT,
                            status = GiftSourceScanStatus.ERROR,
                            shortStatusLabel = codeLabel,
                            detail = "Reddit isolated profile lookup returned ${if (searchHtmlResp.statusCode > 0) "HTTP ${searchHtmlResp.statusCode}" else (searchHtmlResp.errorNote ?: "an error")} — use Reddit Web below.",
                            durationMs = System.currentTimeMillis() - startMs,
                            httpStatusCode = searchHtmlResp.statusCode.takeIf { it > 0 },
                            usedAuthenticatedSession = true,
                            traceEntries = traces.toList()
                        ) to emptyList()
                    }

                    parseOldRedditSearchHtml(searchHtmlResp.body)
                }

                val allMentions = mutableListOf<RawSocialMention>()
                allMentions.addAll(parsedListing.mentions)

                // Inspect top comments on up to 3 matching threads (where users share gift links in comments)
                val relevantThreadPermalinks = parsedListing.threadPermalinks
                    .filter { (permalink, threadUrl) ->
                        threadUrl.contains(profile.baseDomain, ignoreCase = true) ||
                            (slug.length >= 8 && (threadUrl.contains(slug, ignoreCase = true) || permalink.contains(slug, ignoreCase = true))) ||
                            (keywords.isNotEmpty() && keywords.count { kw -> kw.length >= 4 && permalink.contains(kw, ignoreCase = true) } >= 2)
                    }
                    .map { it.first }
                    .distinct()
                    .take(MAX_REDDIT_THREADS_TO_INSPECT)

                var inspectedThreads = 0
                for (permalink in relevantThreadPermalinks) {
                    val cleanPermalink = permalink.trimEnd('/')
                    var loadedViaJson = false
                    if (!usedHtmlFallback) {
                        val commentsJsonUrl = "https://old.reddit.com$cleanPermalink.json?limit=25&depth=2&raw_json=1"
                        val commentsResp = session.fetchJson(commentsJsonUrl, MAX_API_JSON_BYTES)
                        val commentBytes = commentsResp.body.toByteArray(StandardCharsets.UTF_8).size
                        traces.add(
                            NetworkTraceRecorder.record(
                                category = category,
                                method = "GET",
                                url = commentsJsonUrl,
                                statusCode = commentsResp.statusCode.takeIf { it > 0 },
                                durationMs = commentsResp.durationMs,
                                responseBytes = commentBytes,
                                contentType = commentsResp.contentType,
                                note = buildList {
                                    add("profile:isolated")
                                    add("mode:json")
                                    if (commentsResp.wasTruncated) add("truncated@${MAX_API_JSON_BYTES / 1024}KB")
                                    commentsResp.errorNote?.let { add(it) }
                                }.joinToString(", ")
                            )
                        )
                        if (commentsResp.statusCode == 200 && commentsResp.body.trimStart().startsWith("[")) {
                            loadedViaJson = true
                            inspectedThreads++
                            allMentions.addAll(parseRedditCommentsJson(commentsResp.body, permalink))
                        } else if (commentsResp.statusCode == 401 || commentsResp.statusCode == 403) {
                            usedHtmlFallback = true
                        }
                    }

                    if (!loadedViaJson) {
                        val threadHtmlUrl = "https://old.reddit.com$cleanPermalink/?sort=top&limit=50"
                        val threadHtmlResp = session.loadPageHtml(threadHtmlUrl, MAX_API_JSON_BYTES)
                        val htmlBytes = threadHtmlResp.body.toByteArray(StandardCharsets.UTF_8).size
                        traces.add(
                            NetworkTraceRecorder.record(
                                category = category,
                                method = "GET",
                                url = threadHtmlUrl,
                                statusCode = threadHtmlResp.statusCode.takeIf { it > 0 },
                                durationMs = threadHtmlResp.durationMs,
                                responseBytes = htmlBytes,
                                contentType = threadHtmlResp.contentType,
                                note = buildList {
                                    add("profile:isolated")
                                    add("mode:html_fallback")
                                    if (threadHtmlResp.wasTruncated) add("truncated@${MAX_API_JSON_BYTES / 1024}KB")
                                    threadHtmlResp.errorNote?.let { add(it) }
                                }.joinToString(", ")
                            )
                        )
                        if (threadHtmlResp.statusCode == 200) {
                            inspectedThreads++
                            allMentions.addAll(parseOldRedditThreadHtml(threadHtmlResp.body, permalink))
                        } else if (threadHtmlResp.statusCode == 401 || threadHtmlResp.statusCode == 403) {
                            break
                        }
                    }
                }

                val matched = matchMentionsToGiftCandidates(
                    mentions = allMentions,
                    targetUrl = targetUrl,
                    profile = profile,
                    traces = traces,
                    traceCategory = category,
                    detectedTitle = detectedTitle
                )
                val durationMs = System.currentTimeMillis() - startMs
                val threadSuffix = if (inspectedThreads > 0) " · ${inspectedThreads}T" else ""
                val modeTag = if (usedHtmlFallback) " (HTML)" else ""
                val threadDetail = if (inspectedThreads > 0) " across $inspectedThreads thread(s)" else ""

                val report = if (matched.isNotEmpty()) {
                    GiftSourceReport(
                        platform = GiftSourcePlatform.REDDIT,
                        status = GiftSourceScanStatus.FOUND,
                        shortStatusLabel = "${matched.size} GIFT · ${allMentions.size} ITEMS$threadSuffix",
                        detail = "Found ${matched.size} gift link(s) across ${allMentions.size} Reddit posts/comments$threadDetail$userTag$modeTag",
                        scannedPostsCount = allMentions.size,
                        matchedGiftCount = matched.size,
                        inspectedThreadsCount = inspectedThreads,
                        durationMs = durationMs,
                        httpStatusCode = 200,
                        usedAuthenticatedSession = true,
                        traceEntries = traces.toList()
                    )
                } else {
                    GiftSourceReport(
                        platform = GiftSourcePlatform.REDDIT,
                        status = GiftSourceScanStatus.NONE_FOUND,
                        shortStatusLabel = "0 GIFTS · ${allMentions.size} ITEMS$threadSuffix",
                        detail = "Scanned ${allMentions.size} Reddit posts/comments$threadDetail$userTag$modeTag; no gift link matched this article.",
                        scannedPostsCount = allMentions.size,
                        inspectedThreadsCount = inspectedThreads,
                        durationMs = durationMs,
                        httpStatusCode = 200,
                        usedAuthenticatedSession = true,
                        traceEntries = traces.toList()
                    )
                }
                report to matched
            }
        } catch (e: Exception) {
            GiftSourceReport(
                platform = GiftSourcePlatform.REDDIT,
                status = GiftSourceScanStatus.ERROR,
                shortStatusLabel = "ERR · ${e.javaClass.simpleName.take(12)}",
                detail = "Reddit isolated profile lookup failed (${e.javaClass.simpleName}) — use Reddit Web below.",
                durationMs = System.currentTimeMillis() - startMs,
                usedAuthenticatedSession = true,
                traceEntries = traces.toList()
            ) to emptyList()
        }
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // Candidate Filtering, Official Shortener Resolution & Tracker Cleaning
    // ─────────────────────────────────────────────────────────────────────────────

    internal fun prioritizeMentionsForMatching(
        mentions: List<RawSocialMention>,
        targetUrl: String,
        profile: GiftPublisherProfile,
        detectedTitle: String?
    ): List<RawSocialMention> {
        val keywords = GiftPublisherRegistry.extractQueryKeywords(targetUrl, detectedTitle, maxWords = 5)
        return mentions.sortedByDescending { mention ->
            val hasDirectTargetMatch = mention.candidateUrls.any {
                GiftPublisherRegistry.matchesTargetArticle(it, targetUrl, profile)
            }
            val hasShortener = mention.candidateUrls.any {
                GiftPublisherRegistry.isOfficialGiftShortenerFor(UrlSecurityValidator.extractHost(it), profile)
            }
            val textCorpus = "${mention.postSnippet.orEmpty()} ${mention.embedTitle.orEmpty()}".lowercase()
            val keywordHits = keywords.count { kw -> kw.length >= 3 && textCorpus.contains(kw) }
            val hasGiftSignal = GIFT_SIGNAL_WORDS.any { textCorpus.contains(it) }

            when {
                hasDirectTargetMatch -> 100
                hasShortener && (keywordHits > 0 || hasGiftSignal) -> 50 + keywordHits * 10 + if (hasGiftSignal) 5 else 0
                hasShortener -> 20
                else -> 0
            }
        }
    }

    internal fun matchMentionsToGiftCandidates(
        mentions: List<RawSocialMention>,
        targetUrl: String,
        profile: GiftPublisherProfile,
        traces: MutableList<NetworkTraceEntry>,
        traceCategory: String,
        detectedTitle: String? = null,
        shortenerCache: MutableMap<String, String> = HashMap()
    ): List<GiftLinkCandidate> {
        val candidates = mutableListOf<GiftLinkCandidate>()
        val seenGiftUrls = HashSet<String>()
        val orderedMentions = prioritizeMentionsForMatching(mentions, targetUrl, profile, detectedTitle)

        for (mention in orderedMentions) {
            for (rawCandidate in mention.candidateUrls) {
                val cleanedRaw = rawCandidate.trim().trimEnd('.', ',', ')', ']', '>', '"', '\'')
                if (!UrlSecurityValidator.isSafeHttpUrl(cleanedRaw)) continue

                val host = UrlSecurityValidator.extractHost(cleanedRaw)
                val resolvedUrl = if (GiftPublisherRegistry.isOfficialGiftShortenerFor(host, profile)) {
                    shortenerCache[cleanedRaw] ?: if (shortenerCache.size < MAX_SHORTENER_EXPANSIONS_PER_SOURCE) {
                        val expanded = expandOfficialGiftShortener(cleanedRaw, traces, traceCategory) ?: cleanedRaw
                        shortenerCache[cleanedRaw] = expanded
                        expanded
                    } else {
                        cleanedRaw
                    }
                } else {
                    cleanedRaw
                }

                val giftSignature = GiftPublisherRegistry.detectGiftSignature(resolvedUrl, profile) ?: continue
                if (!GiftPublisherRegistry.matchesTargetArticle(resolvedUrl, targetUrl, profile)) continue

                // Clean tracking params (smid, reflink, sref, etc.) while preserving the gift token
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
                            postSnippet = mention.postSnippet ?: mention.embedTitle,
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
                parseBlueskyPostObject(post)?.let { mentions.add(it) }
            }
            mentions
        } catch (_: Exception) {
            emptyList()
        }
    }

    /**
     * Recursively parses an `app.bsky.feed.getPostThread` response, extracting mentions from the
     * anchor post, ancestor `parent` chain, and all nested `replies[]` branches.
     */
    internal fun parseBlueskyThreadJson(jsonText: String): List<RawSocialMention> {
        return try {
            val root = JSONObject(jsonText.trim())
            val thread = root.optJSONObject("thread") ?: return emptyList()
            val mentions = mutableListOf<RawSocialMention>()
            val seenUris = HashSet<String>()
            collectBlueskyThreadNode(thread, mentions, seenUris, maxDepth = 10)
            mentions
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun collectBlueskyThreadNode(
        node: JSONObject?,
        out: MutableList<RawSocialMention>,
        seenUris: MutableSet<String>,
        maxDepth: Int
    ) {
        if (node == null || maxDepth <= 0) return
        val post = node.optJSONObject("post")
        if (post != null) {
            val uri = post.optString("uri", "").trim()
            val isNew = uri.isBlank() || seenUris.add(uri)
            if (isNew) {
                parseBlueskyPostObject(post)?.let { out.add(it) }
            }
        }
        // Walk up ancestor parents (e.g., search hit was a reply and gift link is in parent post)
        val parent = node.optJSONObject("parent")
        if (parent != null) {
            collectBlueskyThreadNode(parent, out, seenUris, maxDepth - 1)
        }
        // Walk down nested reply branches (e.g., author self-reply or commenter sharing gift link)
        val replies = node.optJSONArray("replies")
        if (replies != null) {
            for (i in 0 until replies.length()) {
                collectBlueskyThreadNode(replies.optJSONObject(i), out, seenUris, maxDepth - 1)
            }
        }
    }

    private fun parseBlueskyPostObject(post: JSONObject): RawSocialMention? {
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
        val replyCount = post.optInt("replyCount", 0).coerceAtLeast(0)
        val hasParentReply = record?.optJSONObject("reply") != null

        val urls = LinkedHashSet<String>()
        // 1. Rich-text facets (full untruncated link URIs!)
        collectBlueskyFacetUrls(record?.optJSONArray("facets"), urls)
        // 2. External link cards, media cards & quoted embeds (including recordWithMedia + quoted facets)
        val embedObj = post.optJSONObject("embed")
        val recordEmbedObj = record?.optJSONObject("embed")
        collectBlueskyEmbedUrls(embedObj, urls)
        collectBlueskyEmbedUrls(recordEmbedObj, urls)
        // 3. Plain text URL fallback
        extractUrlsFromText(text).forEach { urls.add(it) }

        val embedTitle = extractBlueskyEmbedTitle(embedObj)
            ?: extractBlueskyEmbedTitle(recordEmbedObj)

        // Retain posts that have extracted URLs OR active discussion threads (so Stage 2 can scan replies)
        if (urls.isEmpty() && replyCount == 0 && !hasParentReply) {
            return null
        }

        val snippet = text.replace(Regex("""\s+"""), " ").trim().take(140).ifBlank { embedTitle }
        return RawSocialMention(
            candidateUrls = urls.toList(),
            platform = GiftSourcePlatform.BLUESKY,
            authorLabel = if (handle.isNotBlank()) "@$handle" else "Bluesky user",
            sourcePostUrl = postUrl,
            postedAtDisplay = createdAt,
            postSnippet = snippet,
            postAtUri = uri.ifBlank { null },
            replyCount = replyCount,
            hasParentReply = hasParentReply,
            embedTitle = embedTitle
        )
    }

    private fun collectBlueskyFacetUrls(facets: JSONArray?, out: MutableSet<String>) {
        if (facets == null) return
        for (f in 0 until facets.length()) {
            val features = facets.optJSONObject(f)?.optJSONArray("features") ?: continue
            for (k in 0 until features.length()) {
                val feat = features.optJSONObject(k) ?: continue
                val featUri = feat.optString("uri", "").trim()
                if (featUri.startsWith("http", ignoreCase = true)) {
                    out.add(featUri)
                }
            }
        }
    }

    private fun extractBlueskyEmbedTitle(embed: JSONObject?): String? {
        if (embed == null) return null
        val externalTitle = embed.optJSONObject("external")?.optString("title", "")?.trim()
        if (!externalTitle.isNullOrBlank()) return externalTitle.take(140)
        return extractBlueskyEmbedTitle(embed.optJSONObject("media"))
    }

    private fun collectBlueskyEmbedUrls(embed: JSONObject?, out: MutableSet<String>, depth: Int = 4) {
        if (embed == null || depth <= 0) return
        embed.optJSONObject("external")?.optString("uri", "")?.trim()
            ?.takeIf { it.startsWith("http", ignoreCase = true) }
            ?.let { out.add(it) }
        embed.optJSONObject("media")?.let { collectBlueskyEmbedUrls(it, out, depth - 1) }

        val quotedContainer = embed.optJSONObject("record")
        if (quotedContainer != null) {
            // `app.bsky.embed.recordWithMedia#view` nests the ViewRecord under `embed.record.record`
            val quotedRecord = quotedContainer.optJSONObject("record") ?: quotedContainer
            val quotedEmbeds = quotedRecord.optJSONArray("embeds")
            if (quotedEmbeds != null) {
                for (i in 0 until quotedEmbeds.length()) {
                    collectBlueskyEmbedUrls(quotedEmbeds.optJSONObject(i), out, depth - 1)
                }
            }
            val quotedValue = quotedRecord.optJSONObject("value")
            if (quotedValue != null) {
                collectBlueskyFacetUrls(quotedValue.optJSONArray("facets"), out)
                collectBlueskyEmbedUrls(quotedValue.optJSONObject("embed"), out, depth - 1)
                extractUrlsFromText(quotedValue.optString("text", "")).forEach { out.add(it) }
            }
        }
    }

    internal fun shiftIsoDateBackDays(isoDate: String, days: Int): String? {
        val parts = isoDate.split('-')
        if (parts.size != 3) return null
        val year = parts[0].toIntOrNull() ?: return null
        val month = parts[1].toIntOrNull() ?: return null
        val day = parts[2].toIntOrNull() ?: return null
        return try {
            val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
                isLenient = false
                set(year, month - 1, day, 0, 0, 0)
                set(Calendar.MILLISECOND, 0)
                add(Calendar.DAY_OF_MONTH, -days)
            }
            "%04d-%02d-%02d".format(
                cal.get(Calendar.YEAR),
                cal.get(Calendar.MONTH) + 1,
                cal.get(Calendar.DAY_OF_MONTH)
            )
        } catch (_: Exception) {
            null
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

    /**
     * Parses `old.reddit.com/search?q=...` HTML search results into structured mentions and
     * thread permalinks when Reddit's WAF blocks `/search.json` with HTTP 403.
     */
    internal fun parseOldRedditSearchHtml(html: String): RedditSearchParsed {
        if (html.isBlank()) return RedditSearchParsed(emptyList(), emptyList())
        val mentions = mutableListOf<RawSocialMention>()
        val threads = mutableListOf<Pair<String, String>>()
        val seenPermalinks = HashSet<String>()

        val resultBlocks = html.split(Regex("""(?=<div[^>]*class=["'][^"']*\bsearch-result\b)""", RegexOption.IGNORE_CASE))
        val permalinkRegex = Regex(
            """href=["'](?:https?://(?:old\.|www\.)?reddit\.com)?(/r/[A-Za-z0-9_.-]+/comments/[A-Za-z0-9_/%.-]+/?)(?:\?[^"']*)?["']""",
            RegexOption.IGNORE_CASE
        )
        val hrefRegex = Regex("""href=["'](https?://[^"'\s<>]+)["']""", RegexOption.IGNORE_CASE)
        val titleRegex = Regex("""<a[^>]*class=["'][^"']*\bsearch-title\b[^"']*["'][^>]*>(.*?)</a>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        val subredditRegex = Regex("""/r/([A-Za-z0-9_.-]+)/comments/""", RegexOption.IGNORE_CASE)

        val blocksToScan = if (resultBlocks.size > 1) resultBlocks.drop(1) else listOf(html)
        for (block in blocksToScan) {
            val permalink = permalinkRegex.find(block)?.groupValues?.getOrNull(1)?.trimEnd('/')?.plus("/")
            val subreddit = permalink?.let { subredditRegex.find(it)?.groupValues?.getOrNull(1) } ?: "reddit"
            val rawTitle = titleRegex.find(block)?.groupValues?.getOrNull(1)
                ?.replace(Regex("<[^>]+>"), " ")
                ?.replace(Regex("""\s+"""), " ")
                ?.let { decodeBasicEntities(it).trim() }

            val externalUrls = LinkedHashSet<String>()
            hrefRegex.findAll(block).forEach { match ->
                val url = decodeBasicEntities(match.groupValues[1]).trim()
                val host = UrlSecurityValidator.extractHost(url)
                if (host.isNotBlank() &&
                    host != "reddit.com" &&
                    !host.endsWith(".reddit.com") &&
                    host != "redd.it" &&
                    !host.endsWith(".redditstatic.com") &&
                    !host.endsWith(".redditmedia.com")
                ) {
                    externalUrls.add(url)
                }
            }

            if (permalink != null && seenPermalinks.add(permalink)) {
                val primaryLink = externalUrls.firstOrNull().orEmpty()
                threads.add(permalink to primaryLink)
            }

            if (externalUrls.isNotEmpty()) {
                mentions.add(
                    RawSocialMention(
                        candidateUrls = externalUrls.toList(),
                        platform = GiftSourcePlatform.REDDIT,
                        authorLabel = "r/$subreddit",
                        sourcePostUrl = permalink?.let { "https://www.reddit.com$it" } ?: "https://www.reddit.com",
                        postSnippet = rawTitle?.take(140)?.ifBlank { null }
                    )
                )
            }
        }
        return RedditSearchParsed(mentions, threads)
    }

    /**
     * Parses `old.reddit.com/r/.../comments/.../` HTML thread pages to extract gift links shared
     * inside posts and user comments when `<permalink>.json` returns HTTP 403.
     */
    internal fun parseOldRedditThreadHtml(html: String, fallbackPermalink: String): List<RawSocialMention> {
        if (html.isBlank()) return emptyList()
        val mentions = mutableListOf<RawSocialMention>()
        val subreddit = Regex("""/r/([A-Za-z0-9_.-]+)/comments/""", RegexOption.IGNORE_CASE)
            .find(fallbackPermalink)?.groupValues?.getOrNull(1) ?: "reddit"
        val sourceUrl = if (fallbackPermalink.startsWith("/")) {
            "https://www.reddit.com$fallbackPermalink"
        } else {
            "https://www.reddit.com"
        }

        val usertextRegex = Regex(
            """<div[^>]*class=["'][^"']*\busertext-body\b[^"']*["'][^>]*>(.*?)</div>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
        val hrefRegex = Regex("""href=["'](https?://[^"'\s<>]+)["']""", RegexOption.IGNORE_CASE)

        usertextRegex.findAll(html).forEach { match ->
            val bodyHtml = match.groupValues[1]
            val urls = LinkedHashSet<String>()
            hrefRegex.findAll(bodyHtml).forEach { hrefMatch ->
                val url = decodeBasicEntities(hrefMatch.groupValues[1]).trim()
                val host = UrlSecurityValidator.extractHost(url)
                if (host.isNotBlank() && host != "reddit.com" && !host.endsWith(".reddit.com")) {
                    urls.add(url)
                }
            }
            extractUrlsFromText(bodyHtml.replace(Regex("<[^>]+>"), " ")).forEach { url ->
                val host = UrlSecurityValidator.extractHost(url)
                if (host.isNotBlank() && host != "reddit.com" && !host.endsWith(".reddit.com")) {
                    urls.add(url)
                }
            }
            if (urls.isNotEmpty()) {
                val snippet = decodeBasicEntities(bodyHtml.replace(Regex("<[^>]+>"), " "))
                    .replace(Regex("""\s+"""), " ")
                    .trim()
                    .take(140)
                    .ifBlank { null }
                mentions.add(
                    RawSocialMention(
                        candidateUrls = urls.toList(),
                        platform = GiftSourcePlatform.REDDIT,
                        authorLabel = "r/$subreddit",
                        sourcePostUrl = sourceUrl,
                        postSnippet = snippet
                    )
                )
            }
        }
        return mentions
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
