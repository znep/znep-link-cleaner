package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.cyberColors

/**
 * High-contrast, dimensional cyberpunk circuit divider for separating result sections.
 *
 * Replaces flat 1dp gray lines with a chamfered terminal node, dual-track glowing signal rail,
 * angled telemetry slash ticks, and an optional high-contrast HUD node label cutting through the rail.
 */
@Composable
fun CyberSectionDivider(
    modifier: Modifier = Modifier,
    label: String? = null,
    accentColor: Color = MaterialTheme.cyberColors.cyberRailPrimary,
    secondaryColor: Color = MaterialTheme.cyberColors.cyberRailSecondary
) {
    val cyber = MaterialTheme.cyberColors
    val surfaceColor = MaterialTheme.colorScheme.surface
    val glowAlpha = if (cyber.isDark) 0.34f else 0.22f
    val subTrackColor = cyber.cyberRailTrack.copy(alpha = if (cyber.isDark) 0.85f else 0.7f)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = if (label != null) 4.dp else 2.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (label != null) 22.dp else 14.dp)
        ) {
            val w = size.width
            val h = size.height
            val cy = h / 2f
            val strokeCore = 2.dp.toPx()
            val strokeGlow = 5.dp.toPx()
            val strokeSub = 1.dp.toPx()
            val nodeW = 6.dp.toPx()
            val nodeH = 7.dp.toPx()

            // Outer neon halo line
            drawLine(
                brush = Brush.horizontalGradient(
                    colors = listOf(
                        accentColor.copy(alpha = glowAlpha),
                        accentColor.copy(alpha = glowAlpha * 1.15f),
                        secondaryColor.copy(alpha = glowAlpha),
                        accentColor.copy(alpha = glowAlpha * 0.7f)
                    )
                ),
                start = Offset(nodeW, cy),
                end = Offset(w - nodeW, cy),
                strokeWidth = strokeGlow,
                cap = StrokeCap.Butt
            )

            // Subtle parallel lower micro-rail (creates mechanical depth, eliminates flatness)
            drawLine(
                color = subTrackColor,
                start = Offset(nodeW + 10.dp.toPx(), cy + 3.dp.toPx()),
                end = Offset(w - nodeW - 10.dp.toPx(), cy + 3.dp.toPx()),
                strokeWidth = strokeSub
            )

            // High-contrast core signal rail with cyber-stepped gradient
            drawLine(
                brush = Brush.horizontalGradient(
                    colorStops = arrayOf(
                        0.0f to accentColor,
                        0.45f to accentColor.copy(alpha = 0.92f),
                        0.68f to secondaryColor.copy(alpha = 0.92f),
                        1.0f to accentColor.copy(alpha = 0.8f)
                    )
                ),
                start = Offset(nodeW, cy),
                end = Offset(w - nodeW, cy),
                strokeWidth = strokeCore,
                cap = StrokeCap.Butt
            )

            // Left chamfered terminal block
            val leftNode = Path().apply {
                moveTo(0f, cy - nodeH / 2f)
                lineTo(nodeW, cy - nodeH / 2f)
                lineTo(nodeW + 3.dp.toPx(), cy)
                lineTo(nodeW, cy + nodeH / 2f)
                lineTo(0f, cy + nodeH / 2f)
                close()
            }
            drawPath(leftNode, color = accentColor)

            // Right chamfered terminal block
            val rightNode = Path().apply {
                moveTo(w, cy - nodeH / 2f)
                lineTo(w - nodeW, cy - nodeH / 2f)
                lineTo(w - nodeW - 3.dp.toPx(), cy)
                lineTo(w - nodeW, cy + nodeH / 2f)
                lineTo(w, cy + nodeH / 2f)
                close()
            }
            drawPath(rightNode, color = secondaryColor)

            // Angled cyberpunk telemetry slashes (//) near left & right anchors
            val slashHeight = 4.5.dp.toPx()
            val slashSkew = 2.5.dp.toPx()
            val leftSlashBase = nodeW + 10.dp.toPx()
            for (i in 0..1) {
                val sx = leftSlashBase + i * 5.dp.toPx()
                drawLine(
                    color = secondaryColor,
                    start = Offset(sx, cy + slashHeight),
                    end = Offset(sx + slashSkew, cy - slashHeight),
                    strokeWidth = 1.6.dp.toPx()
                )
            }

            val rightSlashBase = w - nodeW - 17.dp.toPx()
            for (i in 0..1) {
                val sx = rightSlashBase + i * 5.dp.toPx()
                drawLine(
                    color = accentColor,
                    start = Offset(sx, cy + slashHeight),
                    end = Offset(sx + slashSkew, cy - slashHeight),
                    strokeWidth = 1.6.dp.toPx()
                )
            }

            // When no text label is shown, draw a crisp center cyber circuit diamond
            if (label == null) {
                val cx = w / 2f
                val d = 4.5.dp.toPx()
                val diamond = Path().apply {
                    moveTo(cx, cy - d)
                    lineTo(cx + d * 1.4f, cy)
                    lineTo(cx, cy + d)
                    lineTo(cx - d * 1.4f, cy)
                    close()
                }
                drawPath(diamond, color = surfaceColor)
                val inner = d * 0.72f
                val innerDiamond = Path().apply {
                    moveTo(cx, cy - inner)
                    lineTo(cx + inner * 1.35f, cy)
                    lineTo(cx, cy + inner)
                    lineTo(cx - inner * 1.35f, cy)
                    close()
                }
                drawPath(innerDiamond, color = secondaryColor)
            }
        }

        if (label != null) {
            Surface(
                shape = RoundedCornerShape(4.dp),
                color = surfaceColor,
                border = BorderStroke(1.2.dp, accentColor.copy(alpha = 0.85f))
            ) {
                Text(
                    text = "// $label //",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 9.sp,
                        letterSpacing = 0.6.sp
                    ),
                    fontWeight = FontWeight.ExtraBold,
                    color = accentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                )
            }
        }
    }
}

/**
 * Compact high-contrast cyberpunk divider for inside dialogs and dense lists
 * (e.g. Filtered Candidates dialog, HTTP trace panels).
 */
@Composable
fun CyberCompactDivider(
    modifier: Modifier = Modifier,
    accentColor: Color = MaterialTheme.cyberColors.cyberRailPrimary,
    secondaryColor: Color = MaterialTheme.cyberColors.cyberRailSecondary
) {
    val trackColor = MaterialTheme.cyberColors.cyberRailTrack
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(8.dp)
    ) {
        val w = size.width
        val cy = size.height / 2f
        val capLen = 14.dp.toPx()

        // Base crisp divider line
        drawLine(
            color = trackColor,
            start = Offset(0f, cy),
            end = Offset(w, cy),
            strokeWidth = 1.25.dp.toPx()
        )
        // Left high-contrast neon segment
        drawLine(
            color = accentColor,
            start = Offset(0f, cy),
            end = Offset(capLen, cy),
            strokeWidth = 2.25.dp.toPx()
        )
        // Right secondary accent tick
        drawLine(
            color = secondaryColor,
            start = Offset(w - capLen * 0.65f, cy),
            end = Offset(w, cy),
            strokeWidth = 2.25.dp.toPx()
        )
        // Small diagonal glitch tick after left segment
        drawLine(
            color = secondaryColor,
            start = Offset(capLen + 4.dp.toPx(), cy + 2.5.dp.toPx()),
            end = Offset(capLen + 6.5.dp.toPx(), cy - 2.5.dp.toPx()),
            strokeWidth = 1.5.dp.toPx()
        )
    }
}

/**
 * Dimensional cyberpunk HUD header strip for result subsections (Gift Links, Syndicated Reprints,
 * Web Archives, Telemetry Groups) with a solid vertical neon anchor bar and high-contrast action chip.
 */
@Composable
fun CyberSectionHeader(
    title: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    actionLabel: String? = null,
    actionIcon: ImageVector? = null,
    actionTestTag: String? = null,
    onActionClick: (() -> Unit)? = null
) {
    val cyber = MaterialTheme.cyberColors
    val stripBg = if (cyber.isDark) {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
    } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.75f)
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
        color = stripBg,
        border = BorderStroke(1.dp, accentColor.copy(alpha = if (cyber.isDark) 0.55f else 0.45f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                // High-contrast vertical cyberpunk anchor bar
                Box(
                    modifier = Modifier
                        .width(4.dp)
                        .fillMaxHeight()
                        .background(accentColor)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        letterSpacing = 0.35.sp
                    ),
                    fontWeight = FontWeight.ExtraBold,
                    color = accentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            }

            if (actionLabel != null && onActionClick != null) {
                val baseModifier = Modifier
                    .minimumInteractiveComponentSize()
                    .padding(end = 4.dp)
                    .let { if (actionTestTag != null) it.testTag(actionTestTag) else it }

                Surface(
                    onClick = onActionClick,
                    modifier = baseModifier,
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.75f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (actionIcon != null) {
                            Icon(
                                imageVector = actionIcon,
                                contentDescription = actionLabel,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                        }
                        Text(
                            text = actionLabel,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 9.5.sp
                            ),
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

/**
 * Sleek high-contrast neon horizon rail for anchoring TopAppBar / NavigationBar chrome.
 */
@Composable
fun CyberShellRail(
    modifier: Modifier = Modifier
) {
    val cyber = MaterialTheme.cyberColors
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(2.dp)
    ) {
        drawLine(
            brush = Brush.horizontalGradient(
                colorStops = arrayOf(
                    0.0f to cyber.cyberRailPrimary.copy(alpha = 0.35f),
                    0.22f to cyber.cyberRailPrimary,
                    0.5f to cyber.cyberRailSecondary,
                    0.78f to cyber.cyberRailMagenta,
                    1.0f to cyber.cyberRailPrimary.copy(alpha = 0.35f)
                )
            ),
            start = Offset(0f, size.height / 2f),
            end = Offset(size.width, size.height / 2f),
            strokeWidth = size.height
        )
    }
}

/**
 * Draws crisp L-shaped cyberpunk HUD corner reticles on the four corners of a card or panel.
 */
fun Modifier.cyberCornerBrackets(
    color: Color,
    cornerLength: Dp = 10.dp,
    strokeWidth: Dp = 2.dp,
    inset: Dp = 3.dp
): Modifier = drawWithContent {
    drawContent()
    val len = cornerLength.toPx()
    val sw = strokeWidth.toPx()
    val pad = inset.toPx()
    val w = size.width
    val h = size.height

    // Top-left bracket
    drawLine(color, Offset(pad, pad), Offset(pad + len, pad), sw)
    drawLine(color, Offset(pad, pad), Offset(pad, pad + len), sw)

    // Top-right bracket
    drawLine(color, Offset(w - pad, pad), Offset(w - pad - len, pad), sw)
    drawLine(color, Offset(w - pad, pad), Offset(w - pad, pad + len), sw)

    // Bottom-left bracket
    drawLine(color, Offset(pad, h - pad), Offset(pad + len, h - pad), sw)
    drawLine(color, Offset(pad, h - pad), Offset(pad, h - pad - len), sw)

    // Bottom-right bracket
    drawLine(color, Offset(w - pad, h - pad), Offset(w - pad - len, h - pad), sw)
    drawLine(color, Offset(w - pad, h - pad), Offset(w - pad, h - pad - len), sw)
}
