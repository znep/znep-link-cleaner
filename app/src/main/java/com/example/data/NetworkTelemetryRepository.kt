package com.example.data

import com.example.cleaner.NetworkRequestOutcome
import com.example.cleaner.NetworkTraceEntry
import com.example.cleaner.UrlSecurityValidator
import kotlinx.coroutines.flow.Flow
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Repository abstracting local Room SQLite telemetry persistence and structured JSON / text
 * analysis exports for all outbound HTTP requests.
 */
class NetworkTelemetryRepository(
    private val dao: NetworkTelemetryDao
) {
    val categoryStats: Flow<List<NetworkCategoryStatEntity>> = dao.observeCategoryStats()
    val recentLogs: Flow<List<NetworkRequestLogEntity>> = dao.observeRecentLogs(limit = 400)
    val totalLogCount: Flow<Int> = dao.observeLogCount()

    suspend fun recordEntry(
        entry: NetworkTraceEntry,
        outcome: NetworkRequestOutcome,
        appVersion: String
    ) {
        val normalizedCategory = entry.category.trim().uppercase().ifBlank { "UNKNOWN" }
        val meta = NetworkCategoryCatalog.resolve(normalizedCategory)
        val host = UrlSecurityValidator.extractHost(entry.url)

        val log = NetworkRequestLogEntity(
            timestampMs = entry.timestampMs,
            appVersion = appVersion,
            category = normalizedCategory,
            method = entry.method,
            url = entry.url,
            host = host,
            statusCode = entry.statusCode,
            outcome = outcome.name,
            durationMs = entry.durationMs,
            responseBytes = entry.responseBytes,
            contentType = entry.contentType,
            locationHeader = entry.locationHeader,
            note = entry.note,
            responsePreview = entry.responsePreview
        )

        dao.recordRequestAtomically(
            log = log,
            displayName = meta.displayName,
            groupName = meta.groupName,
            isSuccess = outcome == NetworkRequestOutcome.SUCCESS,
            isNotFound = outcome == NetworkRequestOutcome.NOT_FOUND,
            isBlocked = outcome == NetworkRequestOutcome.BLOCKED,
            isRateLimited = outcome == NetworkRequestOutcome.RATE_LIMITED,
            isError = outcome == NetworkRequestOutcome.ERROR,
            maxLogsToKeep = MAX_STORED_LOGS
        )
    }

    suspend fun clearAll() {
        dao.clearAllTelemetry()
    }

    suspend fun exportJsonReport(
        appVersion: String,
        buildNumber: Int
    ): String {
        val stats = dao.getAllCategoryStatsSnapshot()
        val logs = dao.getLogsSnapshot(limit = MAX_STORED_LOGS)
        return formatJsonReport(stats, logs, appVersion, buildNumber)
    }

    suspend fun exportCondensedTextSummary(
        appVersion: String,
        buildNumber: Int
    ): String {
        val stats = dao.getAllCategoryStatsSnapshot()
        val logs = dao.getLogsSnapshot(limit = 150)
        return formatCondensedSummary(stats, logs, appVersion, buildNumber)
    }

    companion object {
        const val MAX_STORED_LOGS = 2000

        /**
         * Pure, unit-testable structured JSON report generator designed for offline analysis
         * (spreadsheets, scripts, or prompt-assisted improvements).
         */
        fun formatJsonReport(
            stats: List<NetworkCategoryStatEntity>,
            logs: List<NetworkRequestLogEntity>,
            appVersion: String,
            buildNumber: Int
        ): String {
            val totalReqs = stats.sumOf { it.totalCount }
            val totalWorking = stats.sumOf { it.workingCount }
            val totalSuccess = stats.sumOf { it.successCount }
            val totalNotFound = stats.sumOf { it.notFoundCount }
            val totalBlocked = stats.sumOf { it.blockedCount }
            val totalRateLimited = stats.sumOf { it.rateLimitedCount }
            val totalErrors = stats.sumOf { it.errorCount }
            val failing = stats.filter { it.isConsistentlyFailing }

            val root = JSONObject().apply {
                put("schemaVersion", 1)
                put("app", "ZnepLinkCleaner")
                put("appVersion", appVersion)
                put("buildNumber", buildNumber)
                put("exportedAtUtc", formatUtcIso(System.currentTimeMillis()))
                put(
                    "overview",
                    JSONObject().apply {
                        put("totalRequestsLifetime", totalReqs)
                        put("workingRequests", totalWorking)
                        put("workingRatePercent", if (totalReqs > 0) ((totalWorking * 100.0) / totalReqs).toInt() else 0)
                        put("successCount", totalSuccess)
                        put("notFoundCount", totalNotFound)
                        put("blockedCount", totalBlocked)
                        put("rateLimitedCount", totalRateLimited)
                        put("errorCount", totalErrors)
                        put("storedLogEntries", logs.size)
                        put("consistentlyFailingCategoryCount", failing.size)
                    }
                )
                put(
                    "consistentlyFailingCategories",
                    JSONArray().apply {
                        failing.forEach { cat ->
                            val resolvedMeta = NetworkCategoryCatalog.resolve(cat.category)
                            put(
                                JSONObject().apply {
                                    put("category", cat.category)
                                    put("displayName", resolvedMeta.displayName)
                                    put("totalCount", cat.totalCount)
                                    put("workingRatePercent", cat.workingRatePercent)
                                    put("blockedCount", cat.blockedCount)
                                    put("rateLimitedCount", cat.rateLimitedCount)
                                    put("errorCount", cat.errorCount)
                                    put("lastStatusCode", cat.lastStatusCode ?: JSONObject.NULL)
                                    put("lastNote", cat.lastNote ?: JSONObject.NULL)
                                }
                            )
                        }
                    }
                )
                put(
                    "categorySummaries",
                    JSONArray().apply {
                        stats.sortedBy { NetworkCategoryCatalog.resolve(it.category).sortOrder }.forEach { s ->
                            val resolvedMeta = NetworkCategoryCatalog.resolve(s.category)
                            put(
                                JSONObject().apply {
                                    put("category", s.category)
                                    put("displayName", resolvedMeta.displayName)
                                    put("group", resolvedMeta.groupName)
                                    put("totalCount", s.totalCount)
                                    put("workingRatePercent", s.workingRatePercent)
                                    put("successCount", s.successCount)
                                    put("notFoundCount", s.notFoundCount)
                                    put("blockedCount", s.blockedCount)
                                    put("rateLimitedCount", s.rateLimitedCount)
                                    put("errorCount", s.errorCount)
                                    put("avgDurationMs", s.avgDurationMs)
                                    put("isConsistentlyFailing", s.isConsistentlyFailing)
                                    put("lastStatusCode", s.lastStatusCode ?: JSONObject.NULL)
                                    put("lastOutcome", s.lastOutcome)
                                    put("lastNote", s.lastNote ?: JSONObject.NULL)
                                    put("lastUpdatedUtc", formatUtcIso(s.lastUpdatedMs))
                                }
                            )
                        }
                    }
                )
                put(
                    "requestLogs",
                    JSONArray().apply {
                        logs.forEach { log ->
                            put(
                                JSONObject().apply {
                                    put("timestampUtc", formatUtcIso(log.timestampMs))
                                    put("appVersion", log.appVersion)
                                    put("category", log.category)
                                    put("method", log.method)
                                    put("host", log.host)
                                    put("url", log.url)
                                    put("statusCode", log.statusCode ?: JSONObject.NULL)
                                    put("outcome", log.outcome)
                                    put("durationMs", log.durationMs)
                                    put("responseBytes", log.responseBytes)
                                    put("contentType", log.contentType ?: JSONObject.NULL)
                                    put("locationHeader", log.locationHeader ?: JSONObject.NULL)
                                    put("note", log.note ?: JSONObject.NULL)
                                    put("responsePreview", log.responsePreview ?: JSONObject.NULL)
                                }
                            )
                        }
                    }
                )
            }
            return root.toString(2)
        }

        /**
         * Pure, unit-testable readable summary for clipboard sharing or quick issue reports.
         */
        fun formatCondensedSummary(
            stats: List<NetworkCategoryStatEntity>,
            logs: List<NetworkRequestLogEntity>,
            appVersion: String,
            buildNumber: Int
        ): String {
            val totalReqs = stats.sumOf { it.totalCount }
            val totalWorking = stats.sumOf { it.workingCount }
            val workingPct = if (totalReqs > 0) ((totalWorking * 100.0) / totalReqs).toInt() else 0
            val failing = stats.filter { it.isConsistentlyFailing }

            return buildString {
                appendLine("ZnepLinkCleaner v$appVersion (Build $buildNumber) — HTTP Reliability Report")
                appendLine("Generated: ${formatUtcIso(System.currentTimeMillis())} | Lifetime Requests: $totalReqs ($workingPct% working)")
                appendLine("============================================================")
                if (failing.isNotEmpty()) {
                    appendLine("CONSISTENTLY FAILING LOOKUPS:")
                    failing.forEach { f ->
                        val label = NetworkCategoryCatalog.resolve(f.category).displayName
                        appendLine("  ! $label [${f.category}]: ${f.workingRatePercent}% working (${f.totalCount} total | ${f.blockedCount} blocked, ${f.rateLimitedCount} throttled, ${f.errorCount} err, last=${f.lastStatusCode ?: "ERR"})")
                    }
                    appendLine()
                }
                appendLine("CATEGORY SUMMARIES:")
                if (stats.isEmpty()) {
                    appendLine("  (No outbound HTTP requests recorded yet)")
                } else {
                    stats.sortedBy { NetworkCategoryCatalog.resolve(it.category).sortOrder }.forEach { s ->
                        val label = NetworkCategoryCatalog.resolve(s.category).displayName
                        appendLine("  - $label [${s.category}]: ${s.workingRatePercent}% OK | total=${s.totalCount} (ok=${s.successCount}, 404=${s.notFoundCount}, blk=${s.blockedCount}, 429=${s.rateLimitedCount}, err=${s.errorCount}) | avg=${s.avgDurationMs}ms")
                    }
                }
                val recentFailures = logs.filter {
                    it.outcome == NetworkRequestOutcome.BLOCKED.name ||
                        it.outcome == NetworkRequestOutcome.RATE_LIMITED.name ||
                        it.outcome == NetworkRequestOutcome.ERROR.name
                }.take(25)
                if (recentFailures.isNotEmpty()) {
                    appendLine()
                    appendLine("RECENT FAILURES / BLOCKS (${recentFailures.size}):")
                    recentFailures.forEach { log ->
                        val status = log.statusCode?.let { "HTTP $it" } ?: "ERR"
                        appendLine("  [${formatUtcIso(log.timestampMs)}] ${log.category} $status (${log.durationMs}ms) ${log.url}${log.note?.let { " | $it" }.orEmpty()}")
                    }
                }
            }.trimEnd()
        }

        private fun formatUtcIso(epochMs: Long): String {
            val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
            return fmt.format(Date(epochMs))
        }
    }
}
