package com.example.model

import com.example.cleaner.NetworkTraceEntry

enum class SyndicatedSourcePlatform(
    val rank: Int,
    val displayName: String,
    val shortLabel: String,
    val traceCategory: String
) {
    BING_NEWS(
        rank = 1,
        displayName = "Bing News RSS",
        shortLabel = "BING NEWS",
        traceCategory = "SYNDICATE:BING_NEWS"
    ),
    GOOGLE_NEWS(
        rank = 2,
        displayName = "Google News RSS",
        shortLabel = "GOOGLE NEWS",
        traceCategory = "SYNDICATE:GOOGLE_NEWS"
    ),
    DUCKDUCKGO(
        rank = 3,
        displayName = "DuckDuckGo Web",
        shortLabel = "DUCKDUCKGO",
        traceCategory = "SYNDICATE:DDG"
    )
}

enum class SyndicatedSourceScanStatus {
    CHECKING,
    FOUND,
    NONE_FOUND,
    RATE_LIMITED,
    ERROR
}

data class SyndicatedSourceReport(
    val platform: SyndicatedSourcePlatform,
    val status: SyndicatedSourceScanStatus,
    val shortStatusLabel: String,
    val detail: String,
    val scannedResultsCount: Int = 0,
    val verifiedReprintCount: Int = 0,
    val rejectedCount: Int = 0,
    val queriesExecuted: List<String> = emptyList(),
    val durationMs: Long = 0L,
    val httpStatusCode: Int? = null,
    val traceEntries: List<NetworkTraceEntry> = emptyList()
)

data class SyndicatedRejectedCandidate(
    val url: String,
    val domain: String,
    val outletName: String,
    val title: String? = null,
    val rejectionReason: String,
    val headlineSimilarityPercent: Int = 0
)

data class SyndicatedReprintCandidate(
    val reprintUrl: String,
    val rawDiscoveredUrl: String,
    val outletName: String,
    val domain: String,
    val sourcePlatform: SyndicatedSourcePlatform,
    val extractedTitle: String? = null,
    val publishedAtDisplay: String? = null,
    val editorialParagraphCount: Int = 0,
    val estimatedWordCount: Int? = null,
    val headlineSimilarityPercent: Int = 0,
    val matchProofs: List<String> = emptyList(),
    val httpStatusCode: Int? = null,
    val statusDetail: String = "",
    val shortStatusLabel: String = "",
    val traceEntries: List<NetworkTraceEntry> = emptyList()
) {
    val displayShortStatus: String
        get() = shortStatusLabel.ifBlank {
            val wordsPart = estimatedWordCount?.let { " · ${it}w" }.orEmpty()
            "VERIFIED REPRINT · ${editorialParagraphCount}p$wordsPart"
        }
}

sealed class SyndicatedLookupState {
    data object Idle : SyndicatedLookupState()

    data class Searching(
        val targetUrl: String,
        val fingerprintHeadline: String? = null,
        val sourceReports: List<SyndicatedSourceReport>,
        val candidates: List<SyndicatedReprintCandidate> = emptyList(),
        val rejectedCandidates: List<SyndicatedRejectedCandidate> = emptyList(),
        val webSearchLinks: List<WebSearchHandoffLink> = emptyList()
    ) : SyndicatedLookupState()

    data class Completed(
        val targetUrl: String,
        val fingerprintHeadline: String? = null,
        val sourceReports: List<SyndicatedSourceReport>,
        val candidates: List<SyndicatedReprintCandidate>,
        val rejectedCandidates: List<SyndicatedRejectedCandidate> = emptyList(),
        val webSearchLinks: List<WebSearchHandoffLink> = emptyList()
    ) : SyndicatedLookupState()
}
