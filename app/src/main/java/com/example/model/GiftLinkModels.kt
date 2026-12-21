package com.example.model

import com.example.cleaner.NetworkTraceEntry

/**
 * Curated metadata describing how a news/magazine publisher formats subscriber gift article links.
 */
data class GiftPublisherProfile(
    val baseDomain: String,
    val displayName: String,
    val giftQueryParams: Set<String>,
    val giftPathMarkers: Set<String> = emptySet(),
    val giftShortenerDomains: Set<String> = emptySet(),
    val primarySearchToken: String
)

enum class GiftSourcePlatform(
    val displayName: String,
    val shortLabel: String,
    val rank: Int
) {
    BLUESKY("Bluesky", "BSKY", 1),
    HACKER_NEWS("Hacker News", "HN", 2),
    REDDIT("Reddit", "REDDIT", 3)
}

enum class GiftSourceScanStatus {
    CHECKING,
    FOUND,
    NONE_FOUND,
    AUTH_REQUIRED,
    RATE_LIMITED,
    ERROR
}

data class GiftSourceReport(
    val platform: GiftSourcePlatform,
    val status: GiftSourceScanStatus,
    val shortStatusLabel: String,
    val detail: String,
    val scannedPostsCount: Int = 0,
    val matchedGiftCount: Int = 0,
    val inspectedThreadsCount: Int = 0,
    val durationMs: Long = 0L,
    val httpStatusCode: Int? = null,
    val usedAuthenticatedSession: Boolean = false,
    val traceEntries: List<NetworkTraceEntry> = emptyList()
)

enum class GiftValidationStatus {
    CHECKING,
    VERIFIED_UNLOCKED,
    GIFT_UNVERIFIED,
    EXPIRED_OR_LOCKED
}

data class GiftLinkCandidate(
    val giftUrl: String,
    val rawMatchedUrl: String,
    val sourcePlatform: GiftSourcePlatform,
    val authorLabel: String,
    val sourcePostUrl: String,
    val postedAtDisplay: String? = null,
    val postSnippet: String? = null,
    val publisherName: String,
    val giftParamMatched: String,
    val validationStatus: GiftValidationStatus,
    val estimatedWordCount: Int? = null,
    val editorialParagraphCount: Int = 0,
    val extractedTitle: String? = null,
    val statusDetail: String = "",
    val shortStatusLabel: String = "",
    val httpStatusCode: Int? = null,
    val detectedFlags: List<String> = emptyList(),
    val traceEntries: List<NetworkTraceEntry> = emptyList()
) {
    val isExpiredOrLocked: Boolean
        get() = validationStatus == GiftValidationStatus.EXPIRED_OR_LOCKED

    val isActionable: Boolean
        get() = validationStatus == GiftValidationStatus.CHECKING ||
            validationStatus == GiftValidationStatus.VERIFIED_UNLOCKED ||
            validationStatus == GiftValidationStatus.GIFT_UNVERIFIED

    val displayShortStatus: String
        get() = shortStatusLabel.ifBlank {
            when (validationStatus) {
                GiftValidationStatus.CHECKING -> "VERIFYING..."
                GiftValidationStatus.VERIFIED_UNLOCKED -> "VERIFIED UNLOCKED"
                GiftValidationStatus.GIFT_UNVERIFIED -> "GIFT · UNVERIFIED"
                GiftValidationStatus.EXPIRED_OR_LOCKED -> "EXPIRED / LOCKED"
            }
        }
}

data class WebSearchHandoffLink(
    val label: String,
    val engineName: String,
    val url: String
)

sealed class GiftLookupState {
    data object Idle : GiftLookupState()

    data class Searching(
        val targetUrl: String,
        val publisherName: String,
        val sourceReports: List<GiftSourceReport>,
        val candidates: List<GiftLinkCandidate>,
        val webSearchLinks: List<WebSearchHandoffLink>
    ) : GiftLookupState()

    data class Completed(
        val targetUrl: String,
        val publisherName: String,
        val sourceReports: List<GiftSourceReport>,
        val candidates: List<GiftLinkCandidate>,
        val webSearchLinks: List<WebSearchHandoffLink>
    ) : GiftLookupState()
}
