package com.example.ui.glitchr

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.cleaner.NetworkTraceEvent
import com.example.ui.theme.CyberAmber
import com.example.ui.theme.CyberPink
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.PhosphorGreen
import com.example.ui.theme.cyberColors
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.isActive
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private val HoloSky = Color(0xFF38BDF8)
private val HoloPurple = Color(0xFFA855F7)
private val HoloWhite = Color(0xFFF8FAFC)

/**
 * Clean architectural shell wrapping the app content with the toggleable
 * **Holo-Prism 3D Breach** cyberpunk telemetry overlay.
 *
 * Zero steady-state guarantee:
 * - When [enabled] is `false` OR the simulation is dormant (no active network ops,
 *   no live packets, no grand finale, zero kinetic impulse):
 *   1. No `withFrameNanos` animation clock runs.
 *   2. Zero `graphicsLayer` transforms are applied to [content].
 *   3. The pass-through 3D Canvas is not composed at all.
 */
@Composable
fun HoloPrism3DShell(
    enabled: Boolean,
    isNetworkActive: Boolean,
    liveEvents: SharedFlow<NetworkTraceEvent>,
    successSignals: SharedFlow<GlitchrSuccessSignal>,
    strippedTrackerTokens: List<String>,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    var simState by remember { mutableStateOf(GlitchrSimulationState.DORMANT) }
    val latestTrackerTokens by rememberUpdatedState(strippedTrackerTokens)
    val latestIsNetworkActive by rememberUpdatedState(isNetworkActive)

    // Immediately reset & tear down all transient visuals when toggled OFF
    LaunchedEffect(enabled) {
        if (!enabled) {
            simState = GlitchrSimulationState.DORMANT
        }
    }

    // Wake simulation gently if a network operation starts before its first response returns
    LaunchedEffect(enabled, isNetworkActive) {
        if (enabled && isNetworkActive && simState.gridAlpha < 0.35f) {
            simState = simState.copy(gridAlpha = maxOf(simState.gridAlpha, 0.35f))
        }
    }

    // Collect live outbound HTTP telemetry ONLY while Glitchr overlay is enabled
    LaunchedEffect(enabled, liveEvents) {
        if (!enabled) return@LaunchedEffect
        liveEvents.collect { event ->
            simState = GlitchrSimulationEngine.onNetworkEvent(
                state = simState,
                event = event,
                strippedTrackerKeys = latestTrackerTokens
            )
        }
    }

    // Collect truthful Grand 3D Success signals ONLY while Glitchr overlay is enabled
    LaunchedEffect(enabled, successSignals) {
        if (!enabled) return@LaunchedEffect
        successSignals.collect { signal ->
            simState = GlitchrSimulationEngine.onGrandSuccess(
                state = simState,
                signal = signal
            )
        }
    }

    val shouldTick = enabled && (isNetworkActive || !simState.isDormant)

    // Event-driven frame clock: runs ONLY while active, automatically sleeps at idle!
    LaunchedEffect(shouldTick) {
        if (!shouldTick) return@LaunchedEffect
        var lastFrameNs = withFrameNanos { it }
        while (isActive) {
            val nowNs = withFrameNanos { it }
            val dtSec = ((nowNs - lastFrameNs) / 1_000_000_000f).coerceIn(0f, 0.05f)
            lastFrameNs = nowNs
            val updated = GlitchrSimulationEngine.step(
                state = simState,
                dtSec = dtSec,
                isNetworkActive = latestIsNetworkActive
            )
            simState = updated
            if (!latestIsNetworkActive && updated.isDormant) {
                break
            }
        }
    }

    val density = LocalDensity.current
    val impulse = simState.impulse
    val applyKineticTransform = enabled && !impulse.isZero

    Box(modifier = modifier.fillMaxSize()) {
        // Content layer: exact unmodified steady-state when dormant; subtle 3D parallax nudge ONLY on active hops
        Box(
            modifier = if (applyKineticTransform) {
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        cameraDistance = 14f * density.density
                        translationX = impulse.shakeX.dp.toPx()
                        translationY = impulse.shakeY.dp.toPx()
                        rotationX = impulse.tiltXDeg
                        rotationY = impulse.tiltYDeg
                    }
            } else {
                Modifier.fillMaxSize()
            }
        ) {
            content()
        }

        // Pass-through 3D Canvas Overlay: completely unmounted during idle/steady-state or when toggled OFF
        if (enabled && !simState.isDormant) {
            HoloPrism3DCanvasLayer(
                state = simState,
                isDarkTheme = MaterialTheme.cyberColors.isDark,
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("holo_prism_3d_overlay")
            )
        }
    }
}

@Composable
private fun HoloPrism3DCanvasLayer(
    state: GlitchrSimulationState,
    isDarkTheme: Boolean,
    modifier: Modifier = Modifier
) {
    val textMeasurer = rememberTextMeasurer()
    val alphaBoost = if (isDarkTheme) 1.0f else 0.88f

    Canvas(modifier = modifier) {
        if (size.width <= 1f || size.height <= 1f) return@Canvas

        // Layer 1: Receding 3D synthwave perspective depth grid (lower depth plane)
        if (state.gridAlpha > 0.01f) {
            drawPerspectiveDepthGrid(
                alpha = state.gridAlpha * alphaBoost,
                scrollZ = state.gridScrollZ,
                isDarkTheme = isDarkTheme
            )
        }

        // Layer 2: Chromatic RGB edge rails during active hop impulses
        if (state.impulse.chromaticAlpha > 0.02f) {
            val edgeAlpha = state.impulse.chromaticAlpha * 0.72f * alphaBoost
            val railW = 3.dp.toPx()
            drawRect(
                color = NeonCyan.copy(alpha = edgeAlpha),
                topLeft = Offset(0f, 0f),
                size = Size(railW, size.height)
            )
            drawRect(
                color = CyberPink.copy(alpha = edgeAlpha),
                topLeft = Offset(size.width - railW, 0f),
                size = Size(railW, size.height)
            )
        }

        // Layer 3: Perspective-scaled vertical dripping real telemetry token streams along margins
        if (state.dripColumns.isNotEmpty() && state.gridAlpha > 0.04f) {
            drawDripTelemetryStreams(
                columns = state.dripColumns,
                masterAlpha = state.gridAlpha * alphaBoost,
                textMeasurer = textMeasurer,
                isDarkTheme = isDarkTheme
            )
        }

        // Layer 4: Flying 3D Wireframe Polyhedron Network Packets with Technical HUD Callouts
        if (state.packets.isNotEmpty()) {
            drawNetworkPackets3D(
                packets = state.packets,
                alphaBoost = alphaBoost,
                textMeasurer = textMeasurer
            )
        }

        // Layer 5: Grand 3D Wireframe Torus Shockwave + Voxel Shards + Extruded 3D Triumph Banner
        state.finale?.let { finale ->
            drawGrand3DFinale(
                finale = finale,
                alphaBoost = alphaBoost,
                textMeasurer = textMeasurer
            )
        }
    }
}

private fun DrawScope.drawPerspectiveDepthGrid(
    alpha: Float,
    scrollZ: Float,
    isDarkTheme: Boolean
) {
    val horizonY = size.height * 0.68f
    val bottomY = size.height
    val vpX = size.width * 0.5f

    // Subtle atmospheric horizon glow backdrop
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(
                Color.Transparent,
                (if (isDarkTheme) NeonCyan else HoloPurple).copy(alpha = 0.08f * alpha),
                (if (isDarkTheme) HoloPurple else NeonCyan).copy(alpha = 0.14f * alpha)
            ),
            startY = horizonY - 24.dp.toPx(),
            endY = bottomY
        ),
        topLeft = Offset(0f, horizonY - 24.dp.toPx()),
        size = Size(size.width, bottomY - (horizonY - 24.dp.toPx()))
    )

    // Horizon laser bar
    drawLine(
        color = NeonCyan.copy(alpha = 0.45f * alpha),
        start = Offset(0f, horizonY),
        end = Offset(size.width, horizonY),
        strokeWidth = 1.4.dp.toPx()
    )

    // Longitudinal receding perspective lines
    val gridCols = 6
    val bottomSpread = size.width * 0.24f
    val topSpread = size.width * 0.055f
    for (gx in -gridCols..gridCols) {
        val topX = vpX + gx * topSpread
        val botX = vpX + gx * bottomSpread
        val col = if (gx % 2 == 0) CyberPink else NeonCyan
        drawLine(
            color = col.copy(alpha = 0.30f * alpha),
            start = Offset(topX, horizonY),
            end = Offset(botX, bottomY),
            strokeWidth = 1.1.dp.toPx()
        )
    }

    // Horizontal Z-depth rungs advancing toward viewer
    val rings = 8
    val spanY = bottomY - horizonY
    for (k in 0 until rings) {
        val z = ((k.toFloat() / rings) + scrollZ) % 1f
        val y = horizonY + (z * z) * spanY
        val rungCol = if (k % 2 == 0) NeonCyan else HoloPurple
        drawLine(
            color = rungCol.copy(alpha = (0.14f + 0.42f * z) * alpha),
            start = Offset(0f, y),
            end = Offset(size.width, y),
            strokeWidth = (0.9f + z * 1.1f).dp.toPx()
        )
    }
}

private fun DrawScope.drawDripTelemetryStreams(
    columns: List<GlitchrDripColumn>,
    masterAlpha: Float,
    textMeasurer: TextMeasurer,
    isDarkTheme: Boolean
) {
    val usableHeight = (size.height - 80.dp.toPx()).coerceAtLeast(200f)
    columns.forEach { col ->
        val xPx = (size.width * col.xFraction).coerceIn(4.dp.toPx(), size.width - 28.dp.toPx())
        val baseColor = toneToColor(col.tone, isDarkTheme)
        val token = col.token
        val charStep = 13.dp.toPx() * col.depthScale
        val headY = 24.dp.toPx() + (col.yOffsetPx % usableHeight)

        for (i in token.indices) {
            val cy = headY - (token.lastIndex - i) * charStep
            if (cy in 16.dp.toPx()..(size.height - 28.dp.toPx())) {
                val isHead = i == token.lastIndex
                val trailFade = (0.28f + 0.72f * (i.toFloat() / token.length.coerceAtLeast(1)))
                val chColor = if (isHead) {
                    if (isDarkTheme) HoloWhite else baseColor
                } else {
                    baseColor
                }.copy(alpha = (0.72f * trailFade * masterAlpha).coerceIn(0f, 1f))

                val layout = textMeasurer.measure(
                    text = token[i].toString(),
                    style = TextStyle(
                        fontFamily = FontFamily.Monospace,
                        fontWeight = if (isHead) FontWeight.ExtraBold else FontWeight.SemiBold,
                        fontSize = (9.5f * col.depthScale).sp,
                        color = chColor
                    )
                )
                drawText(
                    textLayoutResult = layout,
                    topLeft = Offset(xPx, cy)
                )
            }
        }
    }
}

private fun DrawScope.drawNetworkPackets3D(
    packets: List<GlitchrPacket3D>,
    alphaBoost: Float,
    textMeasurer: TextMeasurer
) {
    val fov = size.minDimension * 0.62f

    packets.forEach { pkt ->
        val p = pkt.progress
        // Smooth fade-in (0..0.14) and clean ease-out dissolve (0.76..1.0)
        val envAlpha = when {
            p < 0.14f -> p / 0.14f
            p > 0.76f -> (1f - p) / 0.24f
            else -> 1f
        }.coerceIn(0f, 1f) * alphaBoost

        if (envAlpha <= 0.01f) return@forEach

        val primaryColor = toneToColor(pkt.tone, isDarkTheme = true)
        val secondaryColor = when (pkt.tone) {
            GlitchrTone.SUCCESS_CYAN -> PhosphorGreen
            GlitchrTone.REDIRECT_SKY -> NeonCyan
            GlitchrTone.NOT_FOUND_VIOLET -> HoloSky
            GlitchrTone.THROTTLED_AMBER -> CyberPink
            GlitchrTone.BLOCKED_MAGENTA -> CyberAmber
        }

        // Curved 3D flight trajectory from deep background toward foreground
        val startX = if (pkt.travelDirection > 0f) size.width * 0.08f else size.width * 0.92f
        val endX = if (pkt.travelDirection > 0f) size.width * 0.88f else size.width * 0.12f
        val centerX = startX + (endX - startX) * p
        val arcOffset = sin(p * PI.toFloat()) * (-28.dp.toPx())
        val centerY = size.height * pkt.laneNormalizedY + arcOffset
        val cameraZ = 6.2f - p * 3.1f

        // 1. Glowing laser flight trail behind the 3D object
        val trailLenX = 88.dp.toPx() * pkt.travelDirection
        val trailStart = Offset(centerX - trailLenX, centerY + 14.dp.toPx())
        val trailEnd = Offset(centerX, centerY)
        drawLine(
            brush = Brush.linearGradient(
                colors = listOf(Color.Transparent, primaryColor.copy(alpha = 0.65f * envAlpha)),
                start = trailStart,
                end = trailEnd
            ),
            start = trailStart,
            end = trailEnd,
            strokeWidth = 3.2.dp.toPx()
        )
        drawLine(
            brush = Brush.linearGradient(
                colors = listOf(Color.Transparent, HoloWhite.copy(alpha = 0.75f * envAlpha)),
                start = trailStart,
                end = trailEnd
            ),
            start = trailStart,
            end = trailEnd,
            strokeWidth = 1.1.dp.toPx()
        )

        // 2. Forked redirect laser vector for HTTP 3xx hops
        if (pkt.isRedirect) {
            val forkEnd = Offset(
                centerX + 46.dp.toPx() * pkt.travelDirection,
                centerY - 22.dp.toPx()
            )
            drawLine(
                color = HoloSky.copy(alpha = 0.8f * envAlpha),
                start = Offset(centerX, centerY),
                end = forkEnd,
                strokeWidth = 1.6.dp.toPx()
            )
            drawCircle(
                color = NeonCyan.copy(alpha = 0.9f * envAlpha),
                radius = 3.dp.toPx(),
                center = forkEnd
            )
        }

        // 3. Concentric pulsing latency halo rings for high-latency calls (>= 800ms)
        if (pkt.isSlowLatency) {
            val pulseR = (22f + ((pkt.ageSec * 24f) % 18f)).dp.toPx()
            drawCircle(
                color = CyberAmber.copy(alpha = 0.45f * envAlpha),
                radius = pulseR,
                center = Offset(centerX, centerY),
                style = Stroke(width = 1.3.dp.toPx())
            )
        }

        // 4. Project & render primary 3D wireframe polyhedron (shape = category, scale = bytes, spin = latency)
        val mesh = Glitchr3DMath.meshForShape(pkt.shape)
        val ax = pkt.ageSec * pkt.spinSpeedX + pkt.id * 0.3f
        val ay = pkt.ageSec * pkt.spinSpeedY + pkt.id * 0.5f
        val az = pkt.ageSec * pkt.spinSpeedZ

        drawWireframeMesh(
            mesh = mesh,
            centerX = centerX,
            centerY = centerY,
            scale = pkt.scale,
            ax = ax,
            ay = ay,
            az = az,
            fov = fov,
            cameraZ = cameraZ,
            frontColor = primaryColor,
            backColor = secondaryColor,
            alpha = envAlpha
        )

        // 5. Nested counter-rotating inner wireframe core for large payloads (>= 8 KB)
        if (pkt.hasInnerCore) {
            drawWireframeMesh(
                mesh = Glitchr3DMath.OCTAHEDRON,
                centerX = centerX,
                centerY = centerY,
                scale = pkt.scale * 0.48f,
                ax = -ax * 1.4f,
                ay = -ay * 1.3f,
                az = az * 1.2f,
                fov = fov,
                cameraZ = cameraZ,
                frontColor = HoloWhite,
                backColor = primaryColor,
                alpha = envAlpha * 0.78f
            )
        }

        // 6. Crisp 3D-anchored Holographic Technical Callout Chip
        drawPacketTechnicalCallout(
            packet = pkt,
            anchorX = centerX,
            anchorY = centerY,
            accentColor = primaryColor,
            alpha = envAlpha,
            textMeasurer = textMeasurer
        )
    }
}

private fun DrawScope.drawPacketTechnicalCallout(
    packet: GlitchrPacket3D,
    anchorX: Float,
    anchorY: Float,
    accentColor: Color,
    alpha: Float,
    textMeasurer: TextMeasurer
) {
    val line1 = textMeasurer.measure(
        text = packet.primaryReadout,
        style = TextStyle(
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 9.5.sp,
            color = HoloWhite.copy(alpha = alpha)
        )
    )
    val line2 = textMeasurer.measure(
        text = packet.secondaryReadout,
        style = TextStyle(
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold,
            fontSize = 8.5.sp,
            color = accentColor.copy(alpha = alpha)
        )
    )

    val padH = 7.dp.toPx()
    val padV = 4.dp.toPx()
    val chipW = maxOf(line1.size.width, line2.size.width) + padH * 2f + 4.dp.toPx()
    val chipH = line1.size.height + line2.size.height + padV * 2f + 2.dp.toPx()

    // Keep technical readout cleanly within screen bounds and offset above the 3D polyhedron
    val desiredX = anchorX - chipW * 0.5f
    val chipX = desiredX.coerceIn(10.dp.toPx(), (size.width - chipW - 10.dp.toPx()).coerceAtLeast(10.dp.toPx()))
    val chipY = (anchorY - 34.dp.toPx() - chipH).coerceIn(12.dp.toPx(), size.height - chipH - 12.dp.toPx())

    // Leader tether line from 3D object center to technical callout chip
    drawLine(
        color = accentColor.copy(alpha = 0.65f * alpha),
        start = Offset(anchorX, anchorY - 12.dp.toPx()),
        end = Offset(chipX + chipW * 0.5f, chipY + chipH),
        strokeWidth = 1.dp.toPx()
    )

    // High-contrast obsidian HUD backing card
    drawRoundRect(
        color = ObsidianBlack.copy(alpha = 0.86f * alpha),
        topLeft = Offset(chipX, chipY),
        size = Size(chipW, chipH),
        cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
    )
    drawRoundRect(
        color = accentColor.copy(alpha = 0.82f * alpha),
        topLeft = Offset(chipX, chipY),
        size = Size(chipW, chipH),
        cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
        style = Stroke(width = 1.dp.toPx())
    )

    // Left neon accent bar
    drawRoundRect(
        color = accentColor.copy(alpha = alpha),
        topLeft = Offset(chipX + 2.dp.toPx(), chipY + 3.dp.toPx()),
        size = Size(2.5.dp.toPx(), chipH - 6.dp.toPx()),
        cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
    )

    val textStartX = chipX + padH + 3.dp.toPx()
    drawText(
        textLayoutResult = line1,
        topLeft = Offset(textStartX, chipY + padV)
    )
    drawText(
        textLayoutResult = line2,
        topLeft = Offset(textStartX, chipY + padV + line1.size.height + 1.5.dp.toPx())
    )
}

private fun DrawScope.drawGrand3DFinale(
    finale: GlitchrGrandFinaleState,
    alphaBoost: Float,
    textMeasurer: TextMeasurer
) {
    val p = finale.progress
    // Crisp burst-in (0..0.12), hold (0.12..0.72), smooth dissolve (0.72..1.0)
    val fade = when {
        p < 0.12f -> p / 0.12f
        p > 0.72f -> (1f - p) / 0.28f
        else -> 1f
    }.coerceIn(0f, 1f) * alphaBoost

    if (fade <= 0.01f) return

    val cx = size.width * 0.5f
    val cy = size.height * 0.52f
    val fov = size.minDimension * 0.68f

    // 1. Expanding radial neon shockwave ring
    val ringRadius = (28f + p * size.minDimension * 0.62f)
    drawCircle(
        color = PhosphorGreen.copy(alpha = (0.55f * (1f - p)).coerceAtLeast(0f) * alphaBoost),
        radius = ringRadius,
        center = Offset(cx, cy),
        style = Stroke(width = 2.5.dp.toPx())
    )

    // 2. Rotating, blooming 3D Wireframe Torus Shockwave
    val torusScale = 0.42f + (p * 2.1f).coerceAtMost(1f) * 0.92f
    drawWireframeMesh(
        mesh = Glitchr3DMath.GRAND_TORUS,
        centerX = cx,
        centerY = cy,
        scale = torusScale,
        ax = 0.68f + p * 2.2f,
        ay = p * 3.0f,
        az = 0.28f + p * 0.7f,
        fov = fov,
        cameraZ = 4.6f,
        frontColor = NeonCyan,
        backColor = CyberPink,
        alpha = fade * 0.92f,
        crossAccentColor = PhosphorGreen
    )

    // 3. Tumbling 3D neon wireframe voxel shards exploding radially outward
    val shardColors = listOf(NeonCyan, PhosphorGreen, CyberPink, HoloPurple)
    val spread = size.minDimension * (0.14f + p * 0.34f)
    finale.shards.forEach { shard ->
        val sx = cx + shard.dirX * spread
        val sy = cy + shard.dirY * spread
        val shardCol = shardColors[shard.toneIndex % shardColors.size]
        drawWireframeMesh(
            mesh = Glitchr3DMath.CUBE,
            centerX = sx,
            centerY = sy,
            scale = shard.size * (1.1f - p * 0.25f),
            ax = p * shard.spinX,
            ay = p * shard.spinY,
            az = p * shard.spinZ,
            fov = fov,
            cameraZ = (4.4f + shard.dirZ * 1.1f).coerceAtLeast(2.2f),
            frontColor = shardCol,
            backColor = HoloWhite,
            alpha = fade * 0.85f
        )
    }

    // 4. Multi-layer Extruded 3D Holographic Victory Banner with real technical win metrics
    val signal = finale.signal
    val headlineLayout = textMeasurer.measure(
        text = signal.headline,
        style = TextStyle(
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 14.sp,
            color = PhosphorGreen.copy(alpha = fade)
        )
    )
    val detailLayout = textMeasurer.measure(
        text = signal.technicalDetail,
        style = TextStyle(
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp,
            color = HoloWhite.copy(alpha = fade)
        )
    )
    val metricLayout = textMeasurer.measure(
        text = signal.metricLine,
        style = TextStyle(
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold,
            fontSize = 10.sp,
            color = NeonCyan.copy(alpha = fade)
        )
    )

    val padX = 16.dp.toPx()
    val padY = 10.dp.toPx()
    val maxTextW = maxOf(headlineLayout.size.width, detailLayout.size.width, metricLayout.size.width)
    val bannerW = (maxTextW + padX * 2f).coerceAtMost(size.width - 36.dp.toPx())
    val bannerH = headlineLayout.size.height + detailLayout.size.height + metricLayout.size.height + padY * 2f + 8.dp.toPx()
    val bx = cx - bannerW * 0.5f
    val by = cy - bannerH * 0.5f
    val radius = CornerRadius(10.dp.toPx(), 10.dp.toPx())

    // Extruded Z-depth shadow plates (Hot Magenta back plane + Neon Purple mid plane)
    val depthShift = (6f * (1f - p * 0.25f)).dp.toPx()
    drawRoundRect(
        color = CyberPink.copy(alpha = 0.36f * fade),
        topLeft = Offset(bx + depthShift, by + depthShift),
        size = Size(bannerW, bannerH),
        cornerRadius = radius
    )
    drawRoundRect(
        color = HoloPurple.copy(alpha = 0.72f * fade),
        topLeft = Offset(bx + depthShift * 0.5f, by + depthShift * 0.5f),
        size = Size(bannerW, bannerH),
        cornerRadius = radius,
        style = Stroke(width = 1.6.dp.toPx())
    )

    // Front holographic obsidian plate
    drawRoundRect(
        color = ObsidianBlack.copy(alpha = 0.92f * fade),
        topLeft = Offset(bx, by),
        size = Size(bannerW, bannerH),
        cornerRadius = radius
    )
    drawRoundRect(
        brush = Brush.linearGradient(
            colors = listOf(
                NeonCyan.copy(alpha = fade),
                PhosphorGreen.copy(alpha = fade),
                CyberPink.copy(alpha = fade)
            ),
            start = Offset(bx, by),
            end = Offset(bx + bannerW, by + bannerH)
        ),
        topLeft = Offset(bx, by),
        size = Size(bannerW, bannerH),
        cornerRadius = radius,
        style = Stroke(width = 2.dp.toPx())
    )

    // Centered crisp technical victory readouts
    var curY = by + padY
    drawText(
        textLayoutResult = headlineLayout,
        topLeft = Offset(cx - headlineLayout.size.width * 0.5f, curY)
    )
    curY += headlineLayout.size.height + 3.dp.toPx()
    drawText(
        textLayoutResult = detailLayout,
        topLeft = Offset(cx - detailLayout.size.width * 0.5f, curY)
    )
    curY += detailLayout.size.height + 3.dp.toPx()
    drawText(
        textLayoutResult = metricLayout,
        topLeft = Offset(cx - metricLayout.size.width * 0.5f, curY)
    )
}

private fun DrawScope.drawWireframeMesh(
    mesh: Mesh3D,
    centerX: Float,
    centerY: Float,
    scale: Float,
    ax: Float,
    ay: Float,
    az: Float,
    fov: Float,
    cameraZ: Float,
    frontColor: Color,
    backColor: Color,
    alpha: Float,
    crossAccentColor: Color? = null
) {
    val projected = Glitchr3DMath.projectMesh(
        mesh = mesh,
        centerX = centerX,
        centerY = centerY,
        scale = scale,
        ax = ax,
        ay = ay,
        az = az,
        fov = fov,
        cameraZ = cameraZ
    )

    val glowWidth = 3.6.dp.toPx()
    val coreWidth = 1.35.dp.toPx()

    mesh.edges.forEachIndexed { idx, (i, j) ->
        val p0 = projected[i]
        val p1 = projected[j]
        val avgDepth = (p0.depthZ + p1.depthZ) * 0.5f
        val isFront = avgDepth <= 0f
        val edgeColor = when {
            crossAccentColor != null && idx % 2 == 1 -> crossAccentColor
            isFront -> frontColor
            else -> backColor
        }
        val depthAlpha = (if (isFront) 0.92f else 0.44f) * alpha

        val start = Offset(p0.x, p0.y)
        val end = Offset(p1.x, p1.y)

        // Outer neon bloom pass
        drawLine(
            color = edgeColor.copy(alpha = depthAlpha * 0.28f),
            start = start,
            end = end,
            strokeWidth = glowWidth
        )
        // Sharp neon core pass
        drawLine(
            color = edgeColor.copy(alpha = depthAlpha),
            start = start,
            end = end,
            strokeWidth = coreWidth
        )
    }
}

private fun toneToColor(tone: GlitchrTone, isDarkTheme: Boolean): Color = when (tone) {
    GlitchrTone.SUCCESS_CYAN -> if (isDarkTheme) NeonCyan else Color(0xFF0B665F)
    GlitchrTone.REDIRECT_SKY -> if (isDarkTheme) HoloSky else Color(0xFF0369A1)
    GlitchrTone.NOT_FOUND_VIOLET -> if (isDarkTheme) HoloPurple else Color(0xFF6D28D9)
    GlitchrTone.THROTTLED_AMBER -> if (isDarkTheme) CyberAmber else Color(0xFFB44300)
    GlitchrTone.BLOCKED_MAGENTA -> if (isDarkTheme) CyberPink else Color(0xFFBE185D)
}
