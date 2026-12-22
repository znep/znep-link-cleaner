package com.example.ui.glitchr

import com.example.cleaner.NetworkTraceEvent
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/**
 * Pure Kotlin state & simulation stepper for the Holo-Prism 3D Breach overlay.
 *
 * Designed with a strict zero-steady-state guarantee:
 * [isDormant] becomes `true` the moment network operations complete and all transient
 * packets, finale celebrations, grid alpha, and kinetic impulses decay cleanly to zero,
 * allowing the Compose frame clock to shut down completely.
 */
data class GlitchrSimulationState(
    val gridAlpha: Float = 0f,
    val gridScrollZ: Float = 0f,
    val packets: List<GlitchrPacket3D> = emptyList(),
    val dripColumns: List<GlitchrDripColumn> = emptyList(),
    val finale: GlitchrGrandFinaleState? = null,
    val impulse: GlitchrViewportImpulse = GlitchrViewportImpulse.ZERO,
    val totalRequestsVisualized: Int = 0,
    val lastTelemetrySummary: String? = null,
    val spawnCounter: Int = 0
) {
    val isDormant: Boolean
        get() = gridAlpha <= 0.004f &&
            packets.isEmpty() &&
            finale == null &&
            impulse.isZero

    companion object {
        val DORMANT = GlitchrSimulationState()
    }
}

object GlitchrSimulationEngine {

    private const val MAX_ACTIVE_PACKETS = 14
    private const val MAX_DRIP_COLUMNS = 8
    private const val IMPULSE_EPSILON = 0.04f

    /**
     * Spawns a meaningful 3D polyhedron packet + dripping telemetry columns + brief kinetic impulse
     * when a real [NetworkTraceEvent] arrives while the overlay is enabled.
     */
    fun onNetworkEvent(
        state: GlitchrSimulationState,
        event: NetworkTraceEvent,
        strippedTrackerKeys: List<String> = emptyList()
    ): GlitchrSimulationState {
        val nextSpawn = state.spawnCounter + 1
        val packet = GlitchrTelemetryMapper.mapEventToPacket(event, nextSpawn)
        val updatedPackets = (state.packets + packet).takeLast(MAX_ACTIVE_PACKETS)

        val tokens = GlitchrTelemetryMapper.extractDripTokens(event, strippedTrackerKeys)
        val updatedDrips = mergeDripColumns(
            existing = state.dripColumns,
            tokens = tokens,
            tone = packet.tone,
            seed = nextSpawn
        )

        val directionSign = if (nextSpawn % 2 == 0) 1f else -1f
        val incomingImpulse = GlitchrTelemetryMapper.computeImpulseForEvent(event, directionSign)
        val mergedImpulse = GlitchrViewportImpulse(
            shakeX = incomingImpulse.shakeX.coerceIn(-5f, 5f),
            shakeY = incomingImpulse.shakeY.coerceIn(-2.5f, 2.5f),
            tiltXDeg = incomingImpulse.tiltXDeg.coerceIn(-2.4f, 2.4f),
            tiltYDeg = incomingImpulse.tiltYDeg.coerceIn(-2.6f, 2.6f),
            chromaticAlpha = maxOf(state.impulse.chromaticAlpha, incomingImpulse.chromaticAlpha)
                .coerceIn(0f, 1f)
        )

        return state.copy(
            gridAlpha = maxOf(state.gridAlpha, 0.45f),
            packets = updatedPackets,
            dripColumns = updatedDrips,
            impulse = mergedImpulse,
            totalRequestsVisualized = state.totalRequestsVisualized + 1,
            lastTelemetrySummary = "${packet.primaryReadout} · ${packet.secondaryReadout}",
            spawnCounter = nextSpawn
        )
    }

    /**
     * Triggers a Grand 3D Torus + Voxel Shard finale for a verified network win.
     */
    fun onGrandSuccess(
        state: GlitchrSimulationState,
        signal: GlitchrSuccessSignal
    ): GlitchrSimulationState {
        val shards = buildDeterministicShards(signal.shardCount, signal.id)
        return state.copy(
            gridAlpha = maxOf(state.gridAlpha, 0.85f),
            finale = GlitchrGrandFinaleState(
                signal = signal,
                shards = shards,
                ageSec = 0f,
                durationSec = 1.85f
            ),
            impulse = GlitchrViewportImpulse(
                shakeX = 2.6f,
                shakeY = -1.2f,
                tiltXDeg = -1.5f,
                tiltYDeg = 1.8f,
                chromaticAlpha = 0.75f
            )
        )
    }

    /**
     * Advances the simulation by [dtSec] seconds (clamped for frame-spike stability).
     * When [isNetworkActive] is `false`, all active visuals finish cleanly and decay to exact zero
     * so [GlitchrSimulationState.isDormant] becomes `true` and the frame loop terminates.
     */
    fun step(
        state: GlitchrSimulationState,
        dtSec: Float,
        isNetworkActive: Boolean
    ): GlitchrSimulationState {
        val dt = dtSec.coerceIn(0f, 0.05f)
        if (dt <= 0f) return state

        // 1. Advance and expire 3D network packets
        val nextPackets = state.packets
            .map { it.copy(ageSec = it.ageSec + dt) }
            .filterNot { it.isExpired }

        // 2. Advance or expire Grand 3D Finale
        val nextFinale = state.finale?.let { current ->
            val advanced = current.copy(ageSec = current.ageSec + dt)
            if (advanced.isExpired) null else advanced
        }

        // 3. Smoothly fade perspective grid in during active ops/packets/finale, and cleanly out to 0f at idle
        val wantsGrid = isNetworkActive || nextPackets.isNotEmpty() || nextFinale != null
        val targetGridAlpha = when {
            nextFinale != null -> 0.92f
            isNetworkActive || nextPackets.isNotEmpty() -> 0.78f
            else -> 0f
        }
        val fadeRate = if (wantsGrid) 3.8f else 3.2f
        val rawGridAlpha = state.gridAlpha + (targetGridAlpha - state.gridAlpha) * (dt * fadeRate).coerceAtMost(1f)
        val nextGridAlpha = if (!wantsGrid && rawGridAlpha <= 0.008f) 0f else rawGridAlpha.coerceIn(0f, 1f)

        // Speed up perspective grid Z-scroll with live packet count
        val gridSpeed = 0.55f + (nextPackets.size * 0.14f) + (if (nextFinale != null) 0.45f else 0f)
        val nextGridScrollZ = if (nextGridAlpha > 0f) {
            (state.gridScrollZ + dt * gridSpeed) % 1f
        } else {
            0f
        }

        // 4. Advance dripping telemetry margin trails (clear once grid fades to zero)
        val nextDrips = if (nextGridAlpha <= 0f) {
            emptyList()
        } else {
            state.dripColumns.map { col ->
                val nextY = (col.yOffsetPx + col.speedPxPerSec * dt) % 1400f
                col.copy(yOffsetPx = nextY)
            }
        }

        // 5. Exponentially damp viewport 3D tilt & micro-shake impulse back to exact 0f
        val decay = exp(-10.5f * dt)
        val nextImpulse = decayImpulse(state.impulse, decay)

        val isNowDormant = nextGridAlpha == 0f &&
            nextPackets.isEmpty() &&
            nextFinale == null &&
            nextImpulse.isZero

        return if (isNowDormant && !isNetworkActive) {
            GlitchrSimulationState.DORMANT
        } else {
            state.copy(
                gridAlpha = nextGridAlpha,
                gridScrollZ = nextGridScrollZ,
                packets = nextPackets,
                dripColumns = nextDrips,
                finale = nextFinale,
                impulse = nextImpulse
            )
        }
    }

    private fun decayImpulse(impulse: GlitchrViewportImpulse, decay: Float): GlitchrViewportImpulse {
        if (impulse.isZero) return GlitchrViewportImpulse.ZERO
        val sx = (impulse.shakeX * decay).zeroBelow(IMPULSE_EPSILON)
        val sy = (impulse.shakeY * decay).zeroBelow(IMPULSE_EPSILON)
        val tx = (impulse.tiltXDeg * decay).zeroBelow(IMPULSE_EPSILON)
        val ty = (impulse.tiltYDeg * decay).zeroBelow(IMPULSE_EPSILON)
        val ca = (impulse.chromaticAlpha * decay).zeroBelow(0.015f)
        return if (sx == 0f && sy == 0f && tx == 0f && ty == 0f && ca == 0f) {
            GlitchrViewportImpulse.ZERO
        } else {
            GlitchrViewportImpulse(
                shakeX = sx,
                shakeY = sy,
                tiltXDeg = tx,
                tiltYDeg = ty,
                chromaticAlpha = ca
            )
        }
    }

    private fun Float.zeroBelow(threshold: Float): Float =
        if (abs(this) < threshold) 0f else this

    private fun mergeDripColumns(
        existing: List<GlitchrDripColumn>,
        tokens: List<String>,
        tone: GlitchrTone,
        seed: Int
    ): List<GlitchrDripColumn> {
        if (tokens.isEmpty()) return existing
        // Left margin anchors & right margin anchors so center content remains crisp & unobstructed
        val anchorSlots = floatArrayOf(0.03f, 0.91f, 0.08f, 0.85f, 0.05f, 0.94f, 0.12f, 0.80f)
        val mutable = existing.toMutableList()
        tokens.take(2).forEachIndexed { idx, token ->
            val slotIdx = (seed + idx).mod(MAX_DRIP_COLUMNS)
            val depthScale = 0.82f + ((slotIdx % 3) * 0.14f)
            val newCol = GlitchrDripColumn(
                id = slotIdx,
                xFraction = anchorSlots[slotIdx],
                token = token.uppercase(),
                speedPxPerSec = 105f + (slotIdx % 4) * 26f,
                depthScale = depthScale,
                tone = tone,
                yOffsetPx = (slotIdx * 137f) % 620f
            )
            val existingIdx = mutable.indexOfFirst { it.id == slotIdx }
            if (existingIdx >= 0) {
                mutable[existingIdx] = newCol.copy(yOffsetPx = mutable[existingIdx].yOffsetPx)
            } else {
                mutable.add(newCol)
            }
        }
        return mutable.takeLast(MAX_DRIP_COLUMNS)
    }

    private fun buildDeterministicShards(count: Int, seed: Long): List<GlitchrVoxelShard> {
        val safeCount = count.coerceIn(6, 16)
        return List(safeCount) { idx ->
            val angle = (2.0 * PI * idx / safeCount).toFloat() + ((seed % 7) * 0.17f)
            val elevation = sin(idx * 1.9f + seed * 0.3f) * 0.72f
            GlitchrVoxelShard(
                dirX = cos(angle) * 1.15f,
                dirY = sin(angle) * 0.92f + elevation * 0.35f,
                dirZ = cos(idx * 1.3f + seed * 0.5f) * 0.65f,
                size = 0.16f + (idx % 3) * 0.05f,
                spinX = 3.2f + (idx % 4) * 0.7f,
                spinY = 2.8f + ((idx + 1) % 3) * 0.85f,
                spinZ = 2.1f + (idx % 2) * 0.9f,
                toneIndex = idx % 4
            )
        }
    }
}
