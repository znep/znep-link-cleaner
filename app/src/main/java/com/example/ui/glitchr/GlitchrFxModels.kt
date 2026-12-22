package com.example.ui.glitchr

import com.example.cleaner.NetworkRequestOutcome
import com.example.cleaner.NetworkTraceEvent
import com.example.cleaner.NetworkTraceRecorder
import com.example.model.ArchiveCandidate
import com.example.model.ArchiveValidationStatus
import com.example.model.CleanResult
import com.example.model.GiftLinkCandidate
import com.example.model.SyndicatedReprintCandidate
import java.net.URI
import kotlin.math.ln

/**
 * 3D wireframe geometry deterministically assigned by live network operation category.
 */
enum class GlitchrShape3D(val legendTag: String) {
    OCTAHEDRON("EXPAND"),
    CUBE("ARCHIVE"),
    DIAMOND_PRISM("GIFT"),
    TETRAHEDRON("REPRINT"),
    HEX_SCANNER("ACCESS")
}

/**
 * Neon visual tone deterministically assigned by real HTTP status & outcome.
 */
enum class GlitchrTone {
    SUCCESS_CYAN,
    REDIRECT_SKY,
    NOT_FOUND_VIOLET,
    THROTTLED_AMBER,
    BLOCKED_MAGENTA
}

/**
 * Earned, truthful network win types eligible for the Grand 3D Torus Finale.
 */
enum class GlitchrSuccessKind {
    LINK_EXPANDED_CLEANED,
    ARCHIVE_VERIFIED,
    GIFT_DISCOVERED,
    REPRINT_DISCOVERED
}

/**
 * Emitted by MainViewModel only when a live network operation produces a verified win.
 */
data class GlitchrSuccessSignal(
    val id: Long,
    val kind: GlitchrSuccessKind,
    val headline: String,
    val technicalDetail: String,
    val metricLine: String,
    val shardCount: Int
)

/**
 * Immutable blueprint for a live 3D network packet spawned from a real [NetworkTraceEvent].
 * Every visual dimension encodes real technical request telemetry.
 */
data class GlitchrPacket3D(
    val id: Long,
    val shape: GlitchrShape3D,
    val tone: GlitchrTone,
    val categoryBadge: String,
    val host: String,
    val redirectHost: String?,
    val statusCode: Int?,
    val durationMs: Long,
    val responseBytes: Int,
    val primaryReadout: String,
    val secondaryReadout: String,
    val scale: Float,
    val hasInnerCore: Boolean,
    val isSlowLatency: Boolean,
    val isRedirect: Boolean,
    val spinSpeedX: Float,
    val spinSpeedY: Float,
    val spinSpeedZ: Float,
    val laneNormalizedY: Float,
    val travelDirection: Float, // +1f left->right, -1f right->left
    val durationSec: Float,
    val ageSec: Float = 0f
) {
    val progress: Float
        get() = (ageSec / durationSec).coerceIn(0f, 1f)

    val isExpired: Boolean
        get() = ageSec >= durationSec
}

/**
 * Perspective-scaled vertical dripping telemetry token column along viewport margins.
 */
data class GlitchrDripColumn(
    val id: Int,
    val xFraction: Float,
    val token: String,
    val speedPxPerSec: Float,
    val depthScale: Float,
    val tone: GlitchrTone,
    val yOffsetPx: Float = 0f
)

/**
 * Tumbling 3D voxel shard launched radially during the Grand 3D Success Finale.
 */
data class GlitchrVoxelShard(
    val dirX: Float,
    val dirY: Float,
    val dirZ: Float,
    val size: Float,
    val spinX: Float,
    val spinY: Float,
    val spinZ: Float,
    val toneIndex: Int
)

/**
 * Active grand 3D celebration state (decays cleanly to null after ~1.85s).
 */
data class GlitchrGrandFinaleState(
    val signal: GlitchrSuccessSignal,
    val shards: List<GlitchrVoxelShard>,
    val ageSec: Float = 0f,
    val durationSec: Float = 1.85f
) {
    val progress: Float
        get() = (ageSec / durationSec).coerceIn(0f, 1f)

    val isExpired: Boolean
        get() = ageSec >= durationSec
}

/**
 * Short-lived kinetic viewport nudge applied ONLY during active network hops,
 * strictly decaying to exact zero at steady state.
 */
data class GlitchrViewportImpulse(
    val shakeX: Float = 0f,
    val shakeY: Float = 0f,
    val tiltXDeg: Float = 0f,
    val tiltYDeg: Float = 0f,
    val chromaticAlpha: Float = 0f
) {
    val isZero: Boolean
        get() = shakeX == 0f &&
            shakeY == 0f &&
            tiltXDeg == 0f &&
            tiltYDeg == 0f &&
            chromaticAlpha == 0f

    companion object {
        val ZERO = GlitchrViewportImpulse()
    }
}

/**
 * Deterministic mapper turning real [NetworkTraceEvent] telemetry into meaningful 3D objects,
 * live technical callout strings, and authentic dripping telemetry tokens.
 */
object GlitchrTelemetryMapper {

    fun mapCategoryToShape(category: String): GlitchrShape3D {
        val upper = category.uppercase()
        return when {
            upper.startsWith("ARCHIVE") -> GlitchrShape3D.CUBE
            upper.startsWith("GIFT") -> GlitchrShape3D.DIAMOND_PRISM
            upper.startsWith("REPRINT") || upper.startsWith("SYNDIC") -> GlitchrShape3D.TETRAHEDRON
            upper.startsWith("ACCESS") -> GlitchrShape3D.HEX_SCANNER
            else -> GlitchrShape3D.OCTAHEDRON // EXPAND, WEBVIEW, AMAZON_TITLE
        }
    }

    fun shortCategoryBadge(category: String): String {
        val upper = category.uppercase()
        return when {
            upper == "AMAZON_TITLE" -> "AMZN"
            upper == "WEBVIEW" -> "WEBVIEW"
            upper == "EXPAND" -> "EXPAND"
            upper == "ACCESS" -> "ACCESS"
            upper.startsWith("ARCHIVE:") -> upper.removePrefix("ARCHIVE:").take(8)
            upper.startsWith("ARCHIVE") -> "ARCHIVE"
            upper.startsWith("GIFT:") -> upper.removePrefix("GIFT:").take(8)
            upper.startsWith("GIFT") -> "GIFT"
            upper.startsWith("REPRINT:") -> upper.removePrefix("REPRINT:").take(8)
            upper.startsWith("REPRINT") -> "REPRINT"
            upper.startsWith("SYNDICATE:") -> upper.removePrefix("SYNDICATE:").substringBefore('_').take(8)
            upper.startsWith("SYNDIC") -> "SYNDIC"
            else -> upper.take(8)
        }
    }

    fun mapStatusToTone(statusCode: Int?, outcome: NetworkRequestOutcome): GlitchrTone {
        if (outcome == NetworkRequestOutcome.BLOCKED || outcome == NetworkRequestOutcome.ERROR) {
            return GlitchrTone.BLOCKED_MAGENTA
        }
        if (outcome == NetworkRequestOutcome.RATE_LIMITED) {
            return GlitchrTone.THROTTLED_AMBER
        }
        if (outcome == NetworkRequestOutcome.NOT_FOUND) {
            return GlitchrTone.NOT_FOUND_VIOLET
        }
        return when (statusCode) {
            in 300..399 -> GlitchrTone.REDIRECT_SKY
            in 200..299 -> GlitchrTone.SUCCESS_CYAN
            404, 410 -> GlitchrTone.NOT_FOUND_VIOLET
            429 -> GlitchrTone.THROTTLED_AMBER
            else -> GlitchrTone.BLOCKED_MAGENTA
        }
    }

    /**
     * Scales 3D polyhedron size logarithmically with payload bytes so tiny HEAD/301 hops
     * look sleek and heavy HTML/JSON responses look visibly larger with an inner wireframe core.
     */
    fun computeScaleForBytes(responseBytes: Int): Float {
        if (responseBytes <= 0) return 0.42f
        val logFactor = ln(responseBytes.toFloat().coerceAtLeast(1f) + 1f) / ln(262_144f)
        return (0.42f + logFactor.coerceIn(0f, 1f) * 0.46f)
    }

    /**
     * Maps real latency in milliseconds to angular rotation velocity (rad/sec) and Z-flight duration.
     * Fast responses whip briskly; slow upstream calls glide deliberately so speed is felt visually.
     */
    fun computeFlightDurationSec(durationMs: Long): Float {
        return when {
            durationMs <= 120L -> 1.35f
            durationMs <= 450L -> 1.65f
            durationMs <= 1200L -> 1.95f
            else -> 2.25f
        }
    }

    fun computeSpinSpeedRad(durationMs: Long): Float {
        val clamped = durationMs.coerceIn(20L, 4000L)
        // Fast (<120ms) -> ~3.6 rad/s; Slow (>2000ms) -> ~1.1 rad/s
        val normalized = ((clamped - 20f) / 3980f).coerceIn(0f, 1f)
        return 3.6f - normalized * 2.5f
    }

    fun extractCompactHost(rawUrl: String?): String {
        if (rawUrl.isNullOrBlank()) return "unknown"
        return try {
            val host = URI(rawUrl.trim()).host.orEmpty()
                .removePrefix("www.")
                .removePrefix("m.")
            host.ifBlank { rawUrl.substringAfter("://").substringBefore('/').take(22) }
                .take(24)
        } catch (_: Exception) {
            rawUrl.substringAfter("://").substringBefore('/').substringBefore('?').take(22)
                .ifBlank { "net" }
        }
    }

    fun mapEventToPacket(event: NetworkTraceEvent, spawnIndex: Int): GlitchrPacket3D {
        val entry = event.entry
        val shape = mapCategoryToShape(entry.category)
        val tone = mapStatusToTone(entry.statusCode, event.outcome)
        val host = extractCompactHost(entry.url)
        val redirectHost = entry.locationHeader?.let { extractCompactHost(it) }
            ?.takeIf { it.isNotBlank() && it != "unknown" }
        val isRedirect = (entry.statusCode in 300..399) || redirectHost != null
        val badge = shortCategoryBadge(entry.category)

        val statusText = when {
            entry.statusCode != null && entry.statusCode > 0 -> entry.statusCode.toString()
            event.outcome == NetworkRequestOutcome.BLOCKED -> "BLK"
            event.outcome == NetworkRequestOutcome.RATE_LIMITED -> "429"
            else -> "ERR"
        }

        val primaryReadout = "${entry.method.uppercase().take(4)} $statusText · $host"

        val bytesPart = if (entry.responseBytes > 0) {
            NetworkTraceRecorder.formatCompactBytes(entry.responseBytes)
        } else {
            null
        }
        val secondaryReadout = buildString {
            append("${entry.durationMs}ms")
            if (isRedirect && redirectHost != null && redirectHost != host) {
                append(" → ")
                append(redirectHost.take(18))
            } else {
                if (bytesPart != null) {
                    append(" · ")
                    append(bytesPart)
                }
                append(" · ")
                append(badge)
            }
        }

        val spin = computeSpinSpeedRad(entry.durationMs)
        val laneSlots = floatArrayOf(0.26f, 0.42f, 0.58f, 0.72f, 0.34f, 0.65f)
        val laneY = laneSlots[spawnIndex.mod(laneSlots.size)]
        val direction = if (spawnIndex % 2 == 0) 1f else -1f

        return GlitchrPacket3D(
            id = entry.id,
            shape = shape,
            tone = tone,
            categoryBadge = badge,
            host = host,
            redirectHost = redirectHost,
            statusCode = entry.statusCode,
            durationMs = entry.durationMs,
            responseBytes = entry.responseBytes,
            primaryReadout = primaryReadout,
            secondaryReadout = secondaryReadout,
            scale = computeScaleForBytes(entry.responseBytes),
            hasInnerCore = entry.responseBytes >= 8_192,
            isSlowLatency = entry.durationMs >= 800L,
            isRedirect = isRedirect,
            spinSpeedX = spin * 0.9f,
            spinSpeedY = spin * 1.15f * direction,
            spinSpeedZ = spin * 0.45f,
            laneNormalizedY = laneY,
            travelDirection = direction,
            durationSec = computeFlightDurationSec(entry.durationMs)
        )
    }

    /**
     * Extracts real technical tokens from a live network request & stripped tracker keys
     * to populate the vertical dripping neon margin streams.
     */
    fun extractDripTokens(
        event: NetworkTraceEvent,
        strippedTrackerKeys: List<String> = emptyList()
    ): List<String> {
        val entry = event.entry
        val tokens = mutableListOf<String>()
        val host = extractCompactHost(entry.url)
        if (host.isNotBlank() && host != "unknown") tokens.add(host.take(18))
        entry.statusCode?.takeIf { it > 0 }?.let { tokens.add("HTTP $it") }
            ?: tokens.add(event.outcome.label)
        tokens.add("${entry.durationMs}ms")
        if (entry.responseBytes > 0) {
            tokens.add(NetworkTraceRecorder.formatCompactBytes(entry.responseBytes))
        }
        entry.contentType?.substringAfter('/')?.take(10)?.takeIf { it.isNotBlank() }?.let {
            tokens.add(it.uppercase())
        }
        tokens.add(shortCategoryBadge(entry.category))
        entry.locationHeader?.let { loc ->
            val target = extractCompactHost(loc)
            if (target.isNotBlank() && target != "unknown") tokens.add("→${target.take(12)}")
        }
        strippedTrackerKeys.take(4).forEach { key ->
            if (key.isNotBlank()) tokens.add(key.take(14))
        }
        return tokens.distinct()
    }

    /**
     * Computes a crisp, bounded kinetic viewport impulse from a live request arrival.
     * Blocked / error hops produce a sharper horizontal glitch kick; 2xx/3xx hops produce a subtle 3D parallax sway.
     */
    fun computeImpulseForEvent(event: NetworkTraceEvent, directionSign: Float): GlitchrViewportImpulse {
        return when (event.outcome) {
            NetworkRequestOutcome.BLOCKED, NetworkRequestOutcome.ERROR -> GlitchrViewportImpulse(
                shakeX = 4.2f * directionSign,
                shakeY = 1.6f,
                tiltXDeg = -1.6f,
                tiltYDeg = 2.4f * directionSign,
                chromaticAlpha = 0.85f
            )
            NetworkRequestOutcome.RATE_LIMITED -> GlitchrViewportImpulse(
                shakeX = 3.0f * directionSign,
                shakeY = -1.2f,
                tiltXDeg = 1.2f,
                tiltYDeg = 1.9f * directionSign,
                chromaticAlpha = 0.65f
            )
            else -> GlitchrViewportImpulse(
                shakeX = 1.5f * directionSign,
                shakeY = 0.6f,
                tiltXDeg = 0.9f,
                tiltYDeg = 1.4f * directionSign,
                chromaticAlpha = 0.35f
            )
        }
    }
}

/**
 * Pure, truthful gating logic for the Grand 3D Torus Celebration.
 * Guarantees we NEVER celebrate unchanged inputs, failed lookups, or blocked/empty scans.
 */
object GlitchrSuccessEvaluator {

    fun evaluateExpandedCleanResult(
        result: CleanResult,
        signalId: Long
    ): GlitchrSuccessSignal? {
        if (result.isUnchanged) return null
        val expanded = result.expandedFromUrl != null
        val strippedCount = result.strippedParams.size
        if (!expanded && strippedCount == 0 && result.bytesSaved <= 0) return null

        val hopCount = result.redirectHops.size.coerceAtLeast(if (expanded) 1 else 0)
        val metricParts = buildList {
            if (hopCount > 0) add("$hopCount ${if (hopCount == 1) "HOP" else "HOPS"}")
            if (strippedCount > 0) add("$strippedCount ${if (strippedCount == 1) "TRACKER" else "TRACKERS"}")
            if (result.bytesSaved > 0) add("${result.bytesSaved}B SAVED")
        }
        val metricLine = metricParts.joinToString(" · ").ifEmpty { "CANONICALIZED" }
        val shardCount = (6 + hopCount * 2 + strippedCount).coerceIn(8, 16)

        return GlitchrSuccessSignal(
            id = signalId,
            kind = GlitchrSuccessKind.LINK_EXPANDED_CLEANED,
            headline = "[ 3D BREACH // CLEANED ]",
            technicalDetail = result.domain.ifBlank { "VERIFIED LINK" }.uppercase().take(28),
            metricLine = metricLine,
            shardCount = shardCount
        )
    }

    fun evaluateArchiveCompletion(
        candidates: List<ArchiveCandidate>,
        signalId: Long
    ): GlitchrSuccessSignal? {
        val verified = candidates.filter {
            it.validationStatus == ArchiveValidationStatus.VERIFIED_FULL_ARTICLE && it.archiveUrl.isNotBlank()
        }
        if (verified.isEmpty()) return null
        val best = verified.first()
        val wordsSuffix = best.estimatedWordCount?.takeIf { it > 0 }?.let { " · ${it}W" }.orEmpty()
        return GlitchrSuccessSignal(
            id = signalId,
            kind = GlitchrSuccessKind.ARCHIVE_VERIFIED,
            headline = "[ ARCHIVE // LOCKED ]",
            technicalDetail = best.provider.displayName.uppercase().take(26),
            metricLine = "${verified.size} VERIFIED ${if (verified.size == 1) "SNAPSHOT" else "SNAPSHOTS"}$wordsSuffix · 200 OK",
            shardCount = (8 + verified.size * 2).coerceIn(10, 16)
        )
    }

    fun evaluateGiftCompletion(
        publisherName: String,
        candidates: List<GiftLinkCandidate>,
        signalId: Long
    ): GlitchrSuccessSignal? {
        val usable = candidates.filter { !it.isExpiredOrLocked && it.giftUrl.isNotBlank() }
        if (usable.isEmpty()) return null
        val best = usable.first()
        return GlitchrSuccessSignal(
            id = signalId,
            kind = GlitchrSuccessKind.GIFT_DISCOVERED,
            headline = "[ GIFT KEY // UNLOCKED ]",
            technicalDetail = "${publisherName.uppercase().take(16)} · ${best.sourcePlatform.shortLabel.uppercase().take(10)}",
            metricLine = "${usable.size} LIVE GIFT ${if (usable.size == 1) "LINK" else "LINKS"} VERIFIED",
            shardCount = (10 + usable.size * 2).coerceIn(10, 16)
        )
    }

    fun evaluateReprintCompletion(
        candidates: List<SyndicatedReprintCandidate>,
        signalId: Long
    ): GlitchrSuccessSignal? {
        val valid = candidates.filter { it.reprintUrl.isNotBlank() }
        if (valid.isEmpty()) return null
        val best = valid.first()
        return GlitchrSuccessSignal(
            id = signalId,
            kind = GlitchrSuccessKind.REPRINT_DISCOVERED,
            headline = "[ REPRINT // ACQUIRED ]",
            technicalDetail = best.outletName.uppercase().take(26),
            metricLine = "${valid.size} FREE ${if (valid.size == 1) "REPRINT" else "REPRINTS"} · ${best.headlineSimilarityPercent}% MATCH",
            shardCount = (9 + valid.size * 2).coerceIn(10, 16)
        )
    }
}
