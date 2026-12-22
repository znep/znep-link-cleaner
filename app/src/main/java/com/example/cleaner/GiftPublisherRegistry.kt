package com.example.cleaner

import com.example.model.GiftPublisherProfile
import com.example.model.WebSearchHandoffLink
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * Centralized registry of major news & magazine publishers that support subscriber gift links.
 *
 * Shared across:
 * 1) [LinkCleaner] — guarantees gift tokens (e.g., `unlocked_article_code`, `pwapi_token`, `st`,
 *    `gift`, `accessToken`) are preserved even in Strict Mode while stripping social/referral trackers.
 * 2) [AccessRestrictionDetector] — recognizes gift-supported publishers and already-gifted links.
 * 3) [GiftLinkDiscoveryEngine] — matches exact canonical article paths and validates gift signatures.
 */
object GiftPublisherRegistry {

    private val NON_ALNUM_REGEX = Regex("""[^a-z0-9]+""")
    private val URL_ISO_DATE_REGEX = Regex("""/(20\d{2})[-/](\d{2})[-/](\d{2})(?:/|$)""")
    private val GENERIC_PATH_TOKENS = setOf(
        "news", "articles", "article", "story", "stories", "content", "world", "us", "uk",
        "business", "technology", "tech", "politics", "opinion", "markets", "science", "health",
        "culture", "lifestyle", "sports", "magazine", "interactive", "live", "briefing",
        "finance", "economy", "climate", "international", "national", "local", "metro",
        "style", "arts", "books", "food", "travel", "well", "athletic", "html", "htm", "www",
        "features", "feature", "special", "report", "reports", "the", "and", "for", "with",
        "from", "that", "this", "are", "was", "were", "into", "over", "about", "after",
        "before", "under", "coming", "will", "have", "has", "how", "why", "what", "who",
        "not", "but", "you", "your", "its", "our", "out", "can", "all", "new", "now",
        "more", "most", "some", "than", "then", "they", "their", "them", "when", "where",
        "which", "while", "his", "her", "she"
    )

    val PROFILES: List<GiftPublisherProfile> = listOf(
        GiftPublisherProfile(
            baseDomain = "nytimes.com",
            displayName = "The New York Times",
            giftQueryParams = setOf("unlocked_article_code"),
            giftShortenerDomains = setOf("nyti.ms"),
            primarySearchToken = "unlocked_article_code"
        ),
        GiftPublisherProfile(
            baseDomain = "theathletic.com",
            displayName = "The Athletic",
            giftQueryParams = setOf("unlocked_article_code", "gift", "gift_token"),
            giftShortenerDomains = setOf("nyti.ms"),
            primarySearchToken = "unlocked_article_code"
        ),
        GiftPublisherProfile(
            baseDomain = "washingtonpost.com",
            displayName = "The Washington Post",
            giftQueryParams = setOf("pwapi_token"),
            giftShortenerDomains = setOf("wapo.st"),
            primarySearchToken = "pwapi_token"
        ),
        GiftPublisherProfile(
            baseDomain = "wsj.com",
            displayName = "Wall Street Journal",
            giftQueryParams = setOf("st"),
            giftShortenerDomains = setOf("on.wsj.com"),
            primarySearchToken = "st="
        ),
        GiftPublisherProfile(
            baseDomain = "barrons.com",
            displayName = "Barron's",
            giftQueryParams = setOf("st"),
            primarySearchToken = "st="
        ),
        GiftPublisherProfile(
            baseDomain = "theatlantic.com",
            displayName = "The Atlantic",
            giftQueryParams = setOf("gift"),
            primarySearchToken = "gift="
        ),
        GiftPublisherProfile(
            baseDomain = "bloomberg.com",
            displayName = "Bloomberg",
            giftQueryParams = setOf("accesstoken", "access_token", "gift", "gift_token"),
            giftShortenerDomains = setOf("bloom.bg"),
            primarySearchToken = "accessToken"
        ),
        GiftPublisherProfile(
            baseDomain = "ft.com",
            displayName = "Financial Times",
            giftQueryParams = setOf("sharetype", "gift_token", "gift"),
            giftShortenerDomains = setOf("on.ft.com"),
            primarySearchToken = "on.ft.com"
        ),
        GiftPublisherProfile(
            baseDomain = "economist.com",
            displayName = "The Economist",
            giftQueryParams = setOf("gift", "gift_id", "gift_token"),
            giftPathMarkers = setOf("/gift-"),
            primarySearchToken = "gift"
        ),
        GiftPublisherProfile(
            baseDomain = "newyorker.com",
            displayName = "The New Yorker",
            giftQueryParams = setOf("gift", "gifttoken", "gift_token"),
            primarySearchToken = "gift"
        ),
        GiftPublisherProfile(
            baseDomain = "wired.com",
            displayName = "WIRED",
            giftQueryParams = setOf("gift", "gifttoken", "gift_token"),
            primarySearchToken = "gift"
        ),
        GiftPublisherProfile(
            baseDomain = "vanityfair.com",
            displayName = "Vanity Fair",
            giftQueryParams = setOf("gift", "gifttoken", "gift_token"),
            primarySearchToken = "gift"
        ),
        GiftPublisherProfile(
            baseDomain = "bostonglobe.com",
            displayName = "Boston Globe",
            giftQueryParams = setOf("gift", "gift_token", "share_token"),
            primarySearchToken = "gift"
        ),
        GiftPublisherProfile(
            baseDomain = "latimes.com",
            displayName = "Los Angeles Times",
            giftQueryParams = setOf("gift", "gift_token", "share_token"),
            primarySearchToken = "gift"
        ),
        GiftPublisherProfile(
            baseDomain = "sfchronicle.com",
            displayName = "San Francisco Chronicle",
            giftQueryParams = setOf("gift", "gift_token", "share_token"),
            primarySearchToken = "gift"
        ),
        GiftPublisherProfile(
            baseDomain = "seattletimes.com",
            displayName = "The Seattle Times",
            giftQueryParams = setOf("gift", "gift_token", "share_token"),
            primarySearchToken = "gift"
        ),
        GiftPublisherProfile(
            baseDomain = "theglobeandmail.com",
            displayName = "The Globe and Mail",
            giftQueryParams = setOf("gift", "gift_token", "share_token"),
            giftPathMarkers = setOf("/gift/"),
            primarySearchToken = "gift"
        ),
        GiftPublisherProfile(
            baseDomain = "thestar.com",
            displayName = "Toronto Star",
            giftQueryParams = setOf("gift", "gift_token", "share_token"),
            primarySearchToken = "gift"
        ),
        GiftPublisherProfile(
            baseDomain = "thetimes.com",
            displayName = "The Times",
            giftQueryParams = setOf("sharetoken", "gift", "gift_token"),
            primarySearchToken = "shareToken"
        ),
        GiftPublisherProfile(
            baseDomain = "thetimes.co.uk",
            displayName = "The Times",
            giftQueryParams = setOf("sharetoken", "gift", "gift_token"),
            primarySearchToken = "shareToken"
        ),
        GiftPublisherProfile(
            baseDomain = "telegraph.co.uk",
            displayName = "The Telegraph",
            giftQueryParams = setOf("gift", "gift_token", "share_token"),
            giftPathMarkers = setOf("/gift/"),
            primarySearchToken = "gift"
        ),
        GiftPublisherProfile(
            baseDomain = "hbr.org",
            displayName = "Harvard Business Review",
            giftQueryParams = setOf("gift", "gift_token", "share_token"),
            primarySearchToken = "gift"
        ),
        GiftPublisherProfile(
            baseDomain = "technologyreview.com",
            displayName = "MIT Technology Review",
            giftQueryParams = setOf("gift", "gift_token", "share_token"),
            primarySearchToken = "gift"
        ),
        GiftPublisherProfile(
            baseDomain = "statnews.com",
            displayName = "STAT News",
            giftQueryParams = setOf("gift", "gift_token", "share_token"),
            primarySearchToken = "gift"
        ),
        GiftPublisherProfile(
            baseDomain = "theinformation.com",
            displayName = "The Information",
            giftQueryParams = setOf("gift", "gift_token", "share_token"),
            primarySearchToken = "gift"
        )
    )

    private val PROFILES_BY_DOMAIN: Map<String, GiftPublisherProfile> =
        PROFILES.associateBy { it.baseDomain }

    fun findProfileForHost(host: String): GiftPublisherProfile? {
        val cleanHost = host.trim().lowercase().removePrefix("www.")
        if (cleanHost.isBlank()) return null
        PROFILES_BY_DOMAIN[cleanHost]?.let { return it }
        return PROFILES.firstOrNull { cleanHost == it.baseDomain || cleanHost.endsWith(".${it.baseDomain}") }
    }

    fun findProfileForUrl(url: String): GiftPublisherProfile? {
        val host = UrlSecurityValidator.extractHost(url)
        return findProfileForHost(host)
    }

    fun isOfficialGiftShortenerFor(host: String, profile: GiftPublisherProfile): Boolean {
        val cleanHost = host.trim().lowercase().removePrefix("www.")
        return profile.giftShortenerDomains.any { shortener ->
            cleanHost == shortener || cleanHost.endsWith(".$shortener")
        }
    }

    private val WSJ_ST_TOKEN_REGEX = Regex("""^[A-Za-z0-9_-]{5,}$""")
    private val WSJ_NON_GIFT_ST_VALUES = setOf(
        "true", "false", "null", "none", "share", "email", "print",
        "video", "audio", "index", "mobile", "desktop", "article",
        "search", "login", "subscribe"
    )

    internal fun isValidWsjShareToken(value: String): Boolean {
        val trimmed = value.trim()
        if (trimmed.length < 5) return false
        if (!WSJ_ST_TOKEN_REGEX.matches(trimmed)) return false
        if (trimmed.lowercase() in WSJ_NON_GIFT_ST_VALUES) return false
        return true
    }

    /**
     * Returns true when [paramName] on [host] is a recognized publisher gift-unlock token that
     * MUST NOT be stripped by [LinkCleaner] (even when Strict Mode is enabled).
     */
    fun isProtectedGiftParam(host: String, paramName: String, paramValue: String = ""): Boolean {
        val lowerParam = paramName.trim().lowercase()
        if (lowerParam.isEmpty()) return false
        val profile = findProfileForHost(host) ?: return false
        if (lowerParam !in profile.giftQueryParams) return false
        // Financial Times uses `sharetype=nongift` on regular shares vs `sharetype=gift` on gift shares
        if (profile.baseDomain == "ft.com" && lowerParam == "sharetype") {
            return paramValue.trim().equals("gift", ignoreCase = true)
        }
        if (lowerParam == "st" && paramValue.isNotBlank()) {
            return isValidWsjShareToken(paramValue)
        }
        return true
    }

    /**
     * Inspects [url] and returns the matched gift parameter/path signature (e.g. "unlocked_article_code",
     * "pwapi_token", "st", "gift", or "/gift/") if the URL appears to carry a valid gift token; null otherwise.
     */
    fun detectGiftSignature(url: String, expectedProfile: GiftPublisherProfile? = null): String? {
        val trimmed = url.trim()
        if (!UrlSecurityValidator.isSafeHttpUrl(trimmed)) return null

        val parsed = try {
            URI(trimmed)
        } catch (_: Exception) {
            return null
        }

        val host = UrlSecurityValidator.extractHost(trimmed)
        val profile = expectedProfile ?: findProfileForHost(host) ?: return null
        if (!matchesPublisherHost(host, profile)) return null

        val rawQuery = parsed.rawQuery.orEmpty()
        if (rawQuery.isNotBlank()) {
            for (pair in rawQuery.split('&')) {
                val rawKey = pair.substringBefore('=').trim()
                val rawVal = pair.substringAfter('=', "").trim()
                val key = decodePercent(rawKey).lowercase()
                val value = decodePercent(rawVal)
                if (key in profile.giftQueryParams && value.length >= 4) {
                    if (profile.baseDomain == "ft.com" && key == "sharetype") {
                        if (value.equals("gift", ignoreCase = true)) return "shareType=gift"
                    } else {
                        // WSJ/Barron's `st=` gift tokens include both modern 6-char Base62 tokens (e.g. `wFYd59`)
                        // and legacy 10+ char tokens; validate token charset and reject generic flags.
                        if (key == "st" && !isValidWsjShareToken(value)) continue
                        return rawKey
                    }
                }
            }
        }

        val path = parsed.rawPath.orEmpty().lowercase()
        for (marker in profile.giftPathMarkers) {
            if (path.contains(marker)) {
                return marker
            }
        }
        return null
    }

    fun matchesPublisherHost(host: String, profile: GiftPublisherProfile): Boolean {
        val cleanHost = host.trim().lowercase().removePrefix("www.")
        if (cleanHost == profile.baseDomain || cleanHost.endsWith(".${profile.baseDomain}")) return true
        // The Athletic articles often resolve under nytimes.com/athletic/...
        if (profile.baseDomain == "theathletic.com" &&
            (cleanHost == "nytimes.com" || cleanHost.endsWith(".nytimes.com"))
        ) {
            return true
        }
        return false
    }

    /**
     * Strict exact-article canonical matcher: ensures a social-media candidate URL points to
     * the exact same article on the same publisher domain (preventing phishing/mismatched posts).
     */
    fun matchesTargetArticle(
        candidateUrl: String,
        targetUrl: String,
        profile: GiftPublisherProfile
    ): Boolean {
        if (!UrlSecurityValidator.isSafeHttpUrl(candidateUrl)) return false
        val candidateHost = UrlSecurityValidator.extractHost(candidateUrl)
        if (!matchesPublisherHost(candidateHost, profile)) return false

        val targetPath = normalizeCanonicalPath(targetUrl)
        val candidatePath = normalizeCanonicalPath(candidateUrl)
        if (targetPath.isBlank() || candidatePath.isBlank()) return false

        // 1. Direct normalized path match (handles /amp/ or trailing slash or .html differences)
        if (candidatePath == targetPath) return true

        // 2. Globe and Mail / Telegraph / Economist prepend `/gift/<token>/` before the article path
        val strippedCandidatePath = stripGiftPathPrefix(candidatePath)
        val strippedTargetPath = stripGiftPathPrefix(targetPath)
        if (strippedCandidatePath == strippedTargetPath) return true

        // 3. Unique article ID match (e.g., FT UUID, WSJ trailing alphanumeric code, NYT/WaPo slug)
        val targetId = extractUniqueArticleId(strippedTargetPath)
        val candidateId = extractUniqueArticleId(strippedCandidatePath)
        if (targetId != null && candidateId != null && targetId == candidateId) {
            return true
        }

        // 4. Last-segment slug exact match (when slug has >= 12 chars and >= 2 hyphenated words)
        val targetSlug = extractArticleSlug(strippedTargetPath)
        val candidateSlug = extractArticleSlug(strippedCandidatePath)
        if (targetSlug.length >= 12 && targetSlug.contains('-') && targetSlug == candidateSlug) {
            return true
        }

        return false
    }

    /**
     * Extracts a publisher-specific unique article identifier (e.g. WSJ trailing hex/numeric ID
     * like `45cd1bc1`, or FT UUID) from [url], or returns null if none is present.
     */
    fun extractUniqueArticleIdForUrl(url: String): String? {
        val path = stripGiftPathPrefix(normalizeCanonicalPath(url))
        return extractUniqueArticleId(path)
    }

    /**
     * Extracts high-signal search terms (article slug or ID) from [url] for social API queries.
     */
    fun extractSearchSlugOrId(url: String): String {
        val path = stripGiftPathPrefix(normalizeCanonicalPath(url))
        val slug = extractArticleSlug(path)
        if (slug.isNotBlank()) return slug
        return extractUniqueArticleId(path).orEmpty()
    }

    /**
     * Extracts readable keywords from the detected headline or article slug for social/web queries.
     * Prefers [detectedTitle] when available so apostrophe possessives like `"Google's"` tokenize
     * cleanly to `"google"` rather than slug-squashed `"googles"`.
     */
    fun extractQueryKeywords(url: String, detectedTitle: String?, maxWords: Int = 5): List<String> {
        val uniqueId = extractUniqueArticleIdForUrl(url)?.lowercase()
        val slug = extractSearchSlugOrId(url)
        val slugWords = NON_ALNUM_REGEX.split(slug.lowercase())
            .filter { token ->
                token.length >= 3 &&
                    !token.all(Char::isDigit) &&
                    token !in GENERIC_PATH_TOKENS &&
                    token != uniqueId
            }
            .distinct()

        val cleanedTitle = detectedTitle.orEmpty()
            .lowercase()
            .replace(Regex("""['’]s\b"""), "")
        val isUsableTitle = cleanedTitle.isNotBlank() &&
            !cleanedTitle.contains("access denied") &&
            !cleanedTitle.contains("just a moment") &&
            !cleanedTitle.contains("subscribe to read") &&
            !cleanedTitle.contains("robot or human")

        val titleWords = if (isUsableTitle) {
            NON_ALNUM_REGEX.split(cleanedTitle)
                .filter { token ->
                    token.length >= 3 &&
                        !token.all(Char::isDigit) &&
                        token !in GENERIC_PATH_TOKENS &&
                        token != uniqueId
                }
                .distinct()
        } else {
            emptyList()
        }

        if (titleWords.size >= 2) {
            return (titleWords + slugWords).distinct().take(maxWords)
        }

        if (slugWords.size >= 3) {
            return slugWords.take(maxWords)
        }

        return (slugWords + titleWords).distinct().take(maxWords)
    }

    /**
     * Strips query parameters and fragments from [url] to produce a clean canonical URL suitable
     * for Bluesky's URL-normalized search index (`q=<canonicalUrl>`).
     */
    fun extractCanonicalUrl(url: String): String {
        val trimmed = url.trim()
        return try {
            val parsed = URI(trimmed)
            val scheme = parsed.scheme?.lowercase()?.takeIf { it == "http" || it == "https" } ?: return trimmed
            val authority = parsed.rawAuthority?.takeIf { it.isNotBlank() } ?: return trimmed
            val path = parsed.rawPath.orEmpty()
            "$scheme://$authority$path"
        } catch (_: Exception) {
            trimmed.substringBefore('?').substringBefore('#')
        }
    }

    /**
     * Extracts a `YYYY-MM-DD` publication date hint from common news URL path patterns
     * (e.g., `/news/features/2026-12-21/...` or `/2026/04/12/...`), or returns null if absent.
     */
    fun extractUrlDateHint(url: String): String? {
        val path = try {
            URI(url.trim()).rawPath.orEmpty()
        } catch (_: Exception) {
            url.substringAfter("://", url).substringAfter("/", "").substringBefore("?")
        }
        val match = URL_ISO_DATE_REGEX.find(path) ?: return null
        val year = match.groupValues[1].toIntOrNull() ?: return null
        val month = match.groupValues[2].toIntOrNull() ?: return null
        val day = match.groupValues[3].toIntOrNull() ?: return null
        if (year !in 2000..2100 || month !in 1..12 || day !in 1..31) return null
        return "%04d-%02d-%02d".format(year, month, day)
    }

    /**
     * Builds zero-key, pre-encoded one-tap browser search links for Bluesky Web, Google, and DuckDuckGo.
     */
    fun buildWebSearchHandoffLinks(
        targetUrl: String,
        profile: GiftPublisherProfile,
        detectedTitle: String?
    ): List<WebSearchHandoffLink> {
        val slug = extractSearchSlugOrId(targetUrl)
        val keywords = extractQueryKeywords(targetUrl, detectedTitle, maxWords = 5)
        val phrase = when {
            slug.length >= 10 && slug.contains('-') -> slug
            keywords.isNotEmpty() -> keywords.joinToString(" ")
            else -> profile.baseDomain
        }

        // Use Bluesky's structured `domain:` operator with 2-3 high-signal keywords (no brittle
        // mandatory "gift" word or plain-text domain match that fails on link cards).
        val bskyQuery = buildString {
            append("domain:${profile.baseDomain}")
            val compactTerms = keywords.take(3)
            if (compactTerms.isNotEmpty()) {
                append(" ")
                append(compactTerms.joinToString(" "))
            } else if (phrase != profile.baseDomain) {
                append(" ")
                append(phrase)
            }
        }.trim()

        val redditQuery = buildString {
            append(profile.baseDomain)
            val compactTerms = keywords.take(3)
            if (compactTerms.isNotEmpty()) {
                append(" ")
                append(compactTerms.joinToString(" "))
            } else if (slug.length >= 8) {
                append(" ")
                append(slug)
            }
        }.trim()

        val webQuery = buildString {
            append("\"${profile.baseDomain}\" ")
            if (slug.length >= 8) {
                append("\"$slug\" ")
            } else if (keywords.isNotEmpty()) {
                append("\"${keywords.take(4).joinToString(" ")}\" ")
            }
            append("\"${profile.primarySearchToken}\" OR \"gift link\" OR \"gift article\"")
        }.trim()

        return listOf(
            WebSearchHandoffLink(
                label = "Bluesky Web",
                engineName = "Bluesky",
                url = "https://bsky.app/search?q=${urlEncode(bskyQuery)}"
            ),
            WebSearchHandoffLink(
                label = "Reddit Web",
                engineName = "Reddit",
                url = "https://www.reddit.com/search/?q=${urlEncode(redditQuery)}&sort=new"
            ),
            WebSearchHandoffLink(
                label = "Google Gift Search",
                engineName = "Google",
                url = "https://www.google.com/search?q=${urlEncode(webQuery)}"
            ),
            WebSearchHandoffLink(
                label = "DuckDuckGo",
                engineName = "DuckDuckGo",
                url = "https://duckduckgo.com/?q=${urlEncode(webQuery)}"
            )
        )
    }

    internal fun normalizeCanonicalPath(url: String): String {
        val rawPath = try {
            URI(url.trim()).rawPath.orEmpty()
        } catch (_: Exception) {
            url.substringAfter("://", url).substringAfter("/", "").substringBefore("?").substringBefore("#")
        }
        return decodePercent(rawPath)
            .lowercase()
            .replace(Regex("""/amp/?$"""), "")
            .replace(Regex("""^/amp/"""), "/")
            .replace(Regex("""\.(html?|php|aspx?)$"""), "")
            .replace(Regex("""/+"""), "/")
            .trimEnd('/')
    }

    private fun stripGiftPathPrefix(path: String): String {
        // Handles /gift/<token>/<rest-of-path> or /gift-<token>/<rest-of-path>
        val match = Regex("""^/gift(?:-[^/]+|/[^/]+)(/.*)$""").find(path)
        return match?.groupValues?.getOrNull(1) ?: path
    }

    private fun extractArticleSlug(normalizedPath: String): String {
        val segments = normalizedPath.split('/').filter { it.isNotBlank() }
        if (segments.isEmpty()) return ""
        val last = segments.last()
        // If last segment is just a short suffix like "index", use second-to-last
        return if (last.length < 5 && segments.size >= 2) segments[segments.size - 2] else last
    }

    private fun extractUniqueArticleId(normalizedPath: String): String? {
        // UUIDs (Financial Times, etc.)
        Regex("""[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}""")
            .find(normalizedPath)?.value?.let { return it }
        // WSJ / Barron's trailing article ID (e.g., `-a1b2c3d4` or `-11698765432`)
        Regex("""-([0-9a-f]{8,12}|\d{8,14})$""")
            .find(normalizedPath)?.groupValues?.getOrNull(1)?.let { return it }
        return null
    }

    private fun decodePercent(input: String): String {
        return try {
            URLDecoder.decode(input, StandardCharsets.UTF_8.name())
        } catch (_: Exception) {
            input
        }
    }

    private fun urlEncode(value: String): String {
        return URLEncoder.encode(value, StandardCharsets.UTF_8.name())
    }
}
