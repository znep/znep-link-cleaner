package com.example.cleaner

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicLong

data class NetworkTraceEntry(
    val id: Long,
    val timestampMs: Long,
    val category: String,
    val method: String,
    val url: String,
    val statusCode: Int? = null,
    val durationMs: Long = 0L,
    val responseBytes: Int = 0,
    val contentType: String? = null,
    val locationHeader: String? = null,
    val note: String? = null,
    val responsePreview: String? = null
)

enum class NetworkRequestOutcome(val label: String) {
    SUCCESS("OK"),
    NOT_FOUND("404"),
    BLOCKED("BLOCKED"),
    RATE_LIMITED("THROTTLED"),
    ERROR("ERROR");

    val isFailure: Boolean
        get() = this == BLOCKED || this == RATE_LIMITED || this == ERROR
}

data class NetworkTraceEvent(
    val entry: NetworkTraceEntry,
    val outcome: NetworkRequestOutcome
)

/**
 * In-memory ring buffer + central telemetry hook recording condensed metadata for all outbound
 * network requests/responses across shortlink expansion, paywall/region probes, WebView resolution,
 * archive lookups, shared gift links, and syndicated reprint discovery.
 */
object NetworkTraceRecorder {

    private const val MAX_ENTRIES = 200
    private const val MAX_PREVIEW_CHARS = 120

    private val SENSITIVE_QUERY_KEYS = setOf(
        "token", "access_token", "accesstoken", "jwt", "password", "passwd", "pwd",
        "secret", "api_key", "apikey", "key", "auth", "authorization",
        "session", "session_id", "cookie", "unlocked_article_code",
        "pwapi_token", "sharetoken", "gift_token"
    )

    private val idGenerator = AtomicLong(0L)
    private val lock = Any()
    private val buffer = ArrayDeque<NetworkTraceEntry>(MAX_ENTRIES)

    @Volatile
    private var persistenceListener: ((NetworkTraceEntry, NetworkRequestOutcome) -> Unit)? = null

    private val _entries = MutableStateFlow<List<NetworkTraceEntry>>(emptyList())
    val entries: StateFlow<List<NetworkTraceEntry>> = _entries.asStateFlow()

    private val _liveEvents = MutableSharedFlow<NetworkTraceEvent>(
        replay = 0,
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val liveEvents: SharedFlow<NetworkTraceEvent> = _liveEvents.asSharedFlow()

    fun setPersistenceListener(listener: ((NetworkTraceEntry, NetworkRequestOutcome) -> Unit)?) {
        persistenceListener = listener
    }

    fun classifyOutcome(
        statusCode: Int?,
        note: String? = null,
        responsePreview: String? = null
    ): NetworkRequestOutcome {
        val lowerNote = note.orEmpty().lowercase()
        val lowerPreview = responsePreview.orEmpty().lowercase()

        if (lowerNote.contains("blocked:") || lowerNote.contains("ssrf")) {
            return NetworkRequestOutcome.BLOCKED
        }
        if (lowerNote.contains("captcha") ||
            lowerNote.contains("rate limit") ||
            lowerNote.contains("throttl") ||
            lowerNote.contains("bot challenge")
        ) {
            return NetworkRequestOutcome.RATE_LIMITED
        }
        if (statusCode == null || statusCode <= 0) {
            return NetworkRequestOutcome.ERROR
        }
        return when (statusCode) {
            in 200..399 -> {
                if (statusCode == 202 && (lowerNote.contains("bot") || lowerPreview.contains("captcha") || lowerPreview.contains("anomaly"))) {
                    NetworkRequestOutcome.RATE_LIMITED
                } else if (lowerNote.startsWith("error:") || lowerNote.contains("redirect err")) {
                    NetworkRequestOutcome.ERROR
                } else {
                    NetworkRequestOutcome.SUCCESS
                }
            }
            404, 410 -> NetworkRequestOutcome.NOT_FOUND
            429 -> NetworkRequestOutcome.RATE_LIMITED
            401, 403, 451 -> NetworkRequestOutcome.BLOCKED
            else -> NetworkRequestOutcome.ERROR
        }
    }

    internal fun sanitizeUrlForTelemetry(rawUrl: String): String {
        val qIdx = rawUrl.indexOf('?')
        if (qIdx < 0) return rawUrl.take(512)
        val base = rawUrl.substring(0, qIdx)
        val queryAndFrag = rawUrl.substring(qIdx + 1)
        val fragIdx = queryAndFrag.indexOf('#')
        val query = if (fragIdx >= 0) queryAndFrag.substring(0, fragIdx) else queryAndFrag
        val frag = if (fragIdx >= 0) queryAndFrag.substring(fragIdx) else ""

        val sanitizedPairs = query.split('&').map { pair ->
            val eqIdx = pair.indexOf('=')
            if (eqIdx <= 0) {
                pair
            } else {
                val key = pair.substring(0, eqIdx)
                if (key.lowercase() in SENSITIVE_QUERY_KEYS) {
                    "$key=[REDACTED]"
                } else {
                    pair
                }
            }
        }.joinToString("&")
        return "$base?$sanitizedPairs$frag".take(512)
    }

    fun record(
        category: String,
        method: String = "GET",
        url: String,
        statusCode: Int? = null,
        durationMs: Long = 0L,
        responseBytes: Int = 0,
        contentType: String? = null,
        locationHeader: String? = null,
        note: String? = null,
        responsePreview: String? = null
    ): NetworkTraceEntry {
        val cleanUrl = sanitizeUrlForTelemetry(url)
        val cleanPreview = sanitizePreview(responsePreview)
        val entry = NetworkTraceEntry(
            id = idGenerator.incrementAndGet(),
            timestampMs = System.currentTimeMillis(),
            category = category,
            method = method,
            url = cleanUrl,
            statusCode = statusCode,
            durationMs = durationMs.coerceAtLeast(0L),
            responseBytes = responseBytes.coerceAtLeast(0),
            contentType = contentType?.substringBefore(';')?.trim()?.ifBlank { null },
            locationHeader = locationHeader?.trim()?.ifBlank { null }?.let { sanitizeUrlForTelemetry(it) },
            note = note?.trim()?.ifBlank { null },
            responsePreview = cleanPreview
        )
        synchronized(lock) {
            if (buffer.size >= MAX_ENTRIES) {
                buffer.removeFirst()
            }
            buffer.addLast(entry)
            _entries.value = buffer.toList()
        }
        val outcome = classifyOutcome(entry.statusCode, entry.note, entry.responsePreview)
        _liveEvents.tryEmit(NetworkTraceEvent(entry = entry, outcome = outcome))
        persistenceListener?.invoke(entry, outcome)
        return entry
    }

    fun snapshot(): List<NetworkTraceEntry> {
        synchronized(lock) {
            return buffer.toList()
        }
    }

    fun clear() {
        synchronized(lock) {
            buffer.clear()
            _entries.value = emptyList()
        }
    }

    fun formatEntryCondensed(entry: NetworkTraceEntry): String {
        val ts = formatUtcTime(entry.timestampMs)
        val statusPart = when {
            entry.statusCode != null && entry.statusCode > 0 -> "HTTP ${entry.statusCode}"
            entry.note?.contains("blocked", ignoreCase = true) == true -> "BLOCKED"
            else -> "ERR"
        }
        val sizePart = formatCompactBytes(entry.responseBytes)
        val meta = buildList {
            add("${entry.durationMs}ms")
            if (entry.responseBytes > 0) add(sizePart)
            entry.contentType?.let { add(it) }
        }.joinToString(", ")

        return buildString {
            append("[$ts] ${entry.category} ${entry.method} ${entry.url}\n")
            append("  -> $statusPart ($meta)")
            if (!entry.locationHeader.isNullOrBlank()) {
                append(" loc=${entry.locationHeader}")
            }
            if (!entry.note.isNullOrBlank()) {
                append(" | ${entry.note}")
            }
            if (!entry.responsePreview.isNullOrBlank()) {
                append("\n  ~ \"${entry.responsePreview}\"")
            }
        }
    }

    fun exportCondensedText(
        appVersion: String = "unknown",
        buildNumber: Int = 0,
        entriesOverride: List<NetworkTraceEntry>? = null
    ): String {
        val items = entriesOverride ?: snapshot()
        val generatedAt = formatUtcDateTime(System.currentTimeMillis())
        return buildString {
            append("ZnepLinkCleaner v$appVersion (Build $buildNumber) — Condensed Network Trace\n")
            append("Generated: $generatedAt | Requests: ${items.size}\n")
            append("============================================================\n")
            if (items.isEmpty()) {
                append("(No network requests recorded in this session)\n")
            } else {
                items.forEachIndexed { idx, entry ->
                    append(formatEntryCondensed(entry))
                    if (idx < items.lastIndex) append("\n")
                }
                append("\n")
            }
        }
    }

    private fun sanitizePreview(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val collapsed = raw
            .replace(Regex("""\s+"""), " ")
            .trim()
        if (collapsed.isEmpty()) return null
        return if (collapsed.length > MAX_PREVIEW_CHARS) {
            collapsed.take(MAX_PREVIEW_CHARS - 1) + "…"
        } else {
            collapsed
        }
    }

    internal fun formatCompactBytes(bytes: Int): String {
        return when {
            bytes >= 1024 * 1024 -> String.format(Locale.US, "%.1fMB", bytes / (1024.0 * 1024.0))
            bytes >= 1024 -> String.format(Locale.US, "%.1fKB", bytes / 1024.0)
            else -> "${bytes}B"
        }
    }

    private fun formatUtcTime(epochMs: Long): String {
        val fmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return fmt.format(Date(epochMs))
    }

    private fun formatUtcDateTime(epochMs: Long): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss 'UTC'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return fmt.format(Date(epochMs))
    }
}
