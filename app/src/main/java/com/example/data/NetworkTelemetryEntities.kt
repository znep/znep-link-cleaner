package com.example.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.cleaner.NetworkRequestOutcome

/**
 * Lifetime per-category HTTP reliability summary stored locally in Room SQLite.
 * Preserves accurate long-term success/failure percentages even as older granular logs rotate out.
 */
@Entity(tableName = "network_category_stats")
data class NetworkCategoryStatEntity(
    @PrimaryKey val category: String,
    val displayName: String,
    val groupName: String,
    val totalCount: Int = 0,
    val successCount: Int = 0,
    val notFoundCount: Int = 0,
    val blockedCount: Int = 0,
    val rateLimitedCount: Int = 0,
    val errorCount: Int = 0,
    val totalDurationMs: Long = 0L,
    val lastStatusCode: Int? = null,
    val lastOutcome: String = NetworkRequestOutcome.SUCCESS.name,
    val lastNote: String? = null,
    val lastUpdatedMs: Long = System.currentTimeMillis()
) {
    /** Total requests that failed due to blocks (401/403/451), throttling (429/CAPTCHA), or errors/timeouts. */
    val failureCount: Int
        get() = blockedCount + rateLimitedCount + errorCount

    /** Clean endpoint responses (2xx/3xx OK + expected 404 Not Found). */
    val workingCount: Int
        get() = successCount + notFoundCount

    val workingRatePercent: Int
        get() = if (totalCount > 0) ((workingCount * 100.0) / totalCount).toInt().coerceIn(0, 100) else 0

    val successRatePercent: Int
        get() = if (totalCount > 0) ((successCount * 100.0) / totalCount).toInt().coerceIn(0, 100) else 0

    val avgDurationMs: Long
        get() = if (totalCount > 0) totalDurationMs / totalCount else 0L

    /**
     * Flags endpoints that are consistently failing (e.g. Reddit returning 403/429 every time)
     * so they stand out at the top of the Stats tab for future fixes or removal.
     */
    val isConsistentlyFailing: Boolean
        get() = (totalCount >= 2 && workingCount == 0) || (totalCount >= 3 && workingRatePercent < 25)
}

/**
 * Persistent chronological log of outbound HTTP requests & responses stored locally in Room SQLite.
 * Bounded to the newest 2,000 rows to keep on-device storage compact while enabling full analysis export.
 */
@Entity(
    tableName = "network_request_logs",
    indices = [
        Index(value = ["timestampMs"]),
        Index(value = ["category"])
    ]
)
data class NetworkRequestLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestampMs: Long,
    val appVersion: String,
    val category: String,
    val method: String,
    val url: String,
    val host: String,
    val statusCode: Int? = null,
    val outcome: String,
    val durationMs: Long = 0L,
    val responseBytes: Int = 0,
    val contentType: String? = null,
    val locationHeader: String? = null,
    val note: String? = null,
    val responsePreview: String? = null
)

object NetworkCategoryCatalog {
    data class CategoryMeta(
        val displayName: String,
        val groupName: String,
        val sortOrder: Int
    )

    private val KNOWN_CATEGORIES: Map<String, CategoryMeta> = mapOf(
        "GIFT:REDDIT" to CategoryMeta("Reddit Gift Search", "Gift Links", 10),
        "GIFT:BLUESKY" to CategoryMeta("Bluesky Gift Search", "Gift Links", 11),
        "GIFT:HN" to CategoryMeta("Hacker News Gift Search", "Gift Links", 12),
        "GIFT:VERIFY" to CategoryMeta("Gift Link Verification", "Gift Links", 13),
        "GIFT:BSKY_AUTH" to CategoryMeta("Bluesky Session Auth", "Gift Links", 14),
        "GIFT:BLUESKY_AUTH" to CategoryMeta("Bluesky Session Auth", "Gift Links", 14),
        "GIFT:REDDIT_AUTH" to CategoryMeta("Reddit Session Auth", "Gift Links", 15),
        "SYNDICATE:BING_NEWS" to CategoryMeta("Bing News RSS", "Syndicated Reprints", 20),
        "SYNDICATE:GOOGLE_NEWS" to CategoryMeta("Google News RSS", "Syndicated Reprints", 21),
        "SYNDICATE:DDG" to CategoryMeta("DuckDuckGo Web Search", "Syndicated Reprints", 22),
        "SYNDICATE:VERIFY" to CategoryMeta("Reprint Verification", "Syndicated Reprints", 23),
        "ARCHIVE:WAYBACK" to CategoryMeta("Wayback Machine", "Web Archives", 30),
        "ARCHIVE:PERMA" to CategoryMeta("Perma.cc", "Web Archives", 31),
        "ARCHIVE:ARCHIVE_TODAY" to CategoryMeta("Archive.today", "Web Archives", 32),
        "ARCHIVE:GHOST" to CategoryMeta("Ghostarchive", "Web Archives", 33),
        "ACCESS" to CategoryMeta("Paywall / Region Probe", "Link Expansion & Probes", 40),
        "EXPAND" to CategoryMeta("Shortlink Expansion", "Link Expansion & Probes", 41),
        "AMAZON_TITLE" to CategoryMeta("Amazon Product Title", "Link Expansion & Probes", 42),
        "FB_WEBVIEW" to CategoryMeta("Facebook WebView Expand", "Link Expansion & Probes", 43)
    )

    fun resolve(category: String): CategoryMeta {
        val normalized = category.trim().uppercase()
        return KNOWN_CATEGORIES[normalized] ?: CategoryMeta(
            displayName = normalized.ifBlank { "UNKNOWN" },
            groupName = when {
                normalized.startsWith("GIFT:") -> "Gift Links"
                normalized.startsWith("SYNDICATE:") -> "Syndicated Reprints"
                normalized.startsWith("ARCHIVE:") -> "Web Archives"
                else -> "Other"
            },
            sortOrder = 99
        )
    }
}
