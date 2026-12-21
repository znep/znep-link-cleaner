package com.example.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

/**
 * Theme-aware semantic cyberpunk color tokens with guaranteed WCAG AA/AAA contrast
 * on both Light and Dark surfaces.
 */
@Immutable
data class CyberSemanticColors(
    val isDark: Boolean,
    // High-contrast foreground text directly on surface / surfaceVariant / AlertDialog
    val successText: Color,
    val warningText: Color,
    val dangerText: Color,
    val infoText: Color,
    // Crisp borders & progress indicators
    val successBorder: Color,
    val warningBorder: Color,
    val dangerBorder: Color,
    // High-contrast HUD badges (dark terminal capsules with luminous text, >8:1 contrast)
    val successBadgeBg: Color,
    val onSuccessBadge: Color,
    val warningBadgeBg: Color,
    val onWarningBadge: Color,
    val dangerBadgeBg: Color,
    val onDangerBadge: Color,
    // Soft callout containers adapted per theme (light tinted in Light Mode, deep dark in Dark Mode)
    val successCalloutBg: Color,
    val onSuccessCallout: Color,
    val warningCalloutBg: Color,
    val onWarningCallout: Color,
    val dangerCalloutBg: Color,
    val onDangerCallout: Color,
    // Solid emerald CTA buttons
    val successButtonBg: Color,
    val onSuccessButton: Color,
    // High-contrast cyberpunk rails, dividers, and HUD accents
    val cyberRailPrimary: Color,
    val cyberRailSecondary: Color,
    val cyberRailMagenta: Color,
    val cyberRailTrack: Color
)

internal val DarkCyberColors = CyberSemanticColors(
    isDark = true,
    successText = Color(0xFF6EE7B7),        // 12.5:1 on #0F172A, 9.9:1 on #1E293B
    warningText = Color(0xFFFDE68A),        // 15.0:1 on #0F172A, 11.9:1 on #1E293B
    dangerText = Color(0xFFFCA5A5),         // 9.8:1 on #0F172A, 7.8:1 on #1E293B
    infoText = Color(0xFF7DD3FC),           // 12.3:1 on #0F172A
    successBorder = Color(0xFF10B981),
    warningBorder = Color(0xFFF59E0B),
    dangerBorder = Color(0xFFEF4444),
    successBadgeBg = Color(0xFF062E22),
    onSuccessBadge = Color(0xFF6EE7B7),     // 11.4:1
    warningBadgeBg = Color(0xFF2B1C06),
    onWarningBadge = Color(0xFFFDE68A),     // 13.1:1
    dangerBadgeBg = Color(0xFF380707),
    onDangerBadge = Color(0xFFFCA5A5),      // 8.9:1
    successCalloutBg = Color(0xFF062E22),
    onSuccessCallout = Color(0xFF6EE7B7),
    warningCalloutBg = Color(0xFF2B1C06),
    onWarningCallout = Color(0xFFFDE68A),
    dangerCalloutBg = Color(0xFF380707),
    onDangerCallout = Color(0xFFFEE2E2),
    successButtonBg = Color(0xFF10B981),
    onSuccessButton = Color(0xFF041511),    // 8.4:1
    cyberRailPrimary = NeonCyan,
    cyberRailSecondary = CyberAmber,
    cyberRailMagenta = CyberPink,
    cyberRailTrack = Color(0xFF334155)
)

internal val LightCyberColors = CyberSemanticColors(
    isDark = false,
    successText = Color(0xFF065F46),        // 7.7:1 on white, 6.2:1 on #E2E8F0
    warningText = Color(0xFF92400E),        // 6.8:1 on white, 5.5:1 on #E2E8F0
    dangerText = Color(0xFFB91C1C),         // 6.5:1 on white, 5.2:1 on #E2E8F0
    infoText = Color(0xFF075985),           // 7.6:1 on white
    successBorder = Color(0xFF059669),
    warningBorder = Color(0xFFD97706),
    dangerBorder = Color(0xFFDC2626),
    successBadgeBg = Color(0xFF052E21),
    onSuccessBadge = Color(0xFF6EE7B7),     // 11.4:1
    warningBadgeBg = Color(0xFF2B1803),
    onWarningBadge = Color(0xFFFDE68A),     // 13.5:1
    dangerBadgeBg = Color(0xFF380707),
    onDangerBadge = Color(0xFFFCA5A5),      // 8.9:1
    successCalloutBg = Color(0xFFD1FAE5),
    onSuccessCallout = Color(0xFF064E3B),   // 8.4:1
    warningCalloutBg = Color(0xFFFEF3C7),
    onWarningCallout = Color(0xFF78350F),   // 8.5:1
    dangerCalloutBg = Color(0xFFFEE2E2),
    onDangerCallout = Color(0xFF991B1B),    // 7.3:1
    successButtonBg = Color(0xFF047857),
    onSuccessButton = Color.White,          // 5.5:1
    cyberRailPrimary = RetroLightPrimary,
    cyberRailSecondary = RetroLightSecondary,
    cyberRailMagenta = RetroLightTertiary,
    cyberRailTrack = Color(0xFF94A3B8)
)

val LocalCyberColors = staticCompositionLocalOf { DarkCyberColors }

val MaterialTheme.cyberColors: CyberSemanticColors
    @Composable
    @ReadOnlyComposable
    get() = LocalCyberColors.current

internal val DarkColorScheme = darkColorScheme(
    primary = NeonCyan,
    onPrimary = ObsidianBlack,
    primaryContainer = Color(0xFF042F2E),
    onPrimaryContainer = NeonCyan,
    secondary = CyberAmber,
    onSecondary = ObsidianBlack,
    secondaryContainer = Color(0xFF451A03),
    onSecondaryContainer = Color(0xFFFDE68A),
    tertiary = CyberPinkAccessible,
    onTertiary = ObsidianBlack,
    background = ObsidianBlack,
    onBackground = RetroDarkOnSurface,
    surface = TerminalSurface,
    onSurface = RetroDarkOnSurface,
    surfaceVariant = TerminalSurfaceVariant,
    onSurfaceVariant = RetroDarkOnSurfaceVariant,
    outline = RetroDarkOutline,
    error = Color(0xFFFCA5A5),
    onError = Color(0xFF450A0A)
)

internal val LightColorScheme = lightColorScheme(
    primary = RetroLightPrimary,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCCFBF1),
    onPrimaryContainer = Color(0xFF0A4F4A),
    secondary = RetroLightSecondary,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFEDD5),
    onSecondaryContainer = Color(0xFF7C2D12),
    tertiary = RetroLightTertiary,
    onTertiary = Color.White,
    background = RetroLightBg,
    onBackground = RetroLightOnSurface,
    surface = RetroLightSurface,
    onSurface = RetroLightOnSurface,
    surfaceVariant = RetroLightSurfaceVariant,
    onSurfaceVariant = RetroLightOnSurfaceVariant,
    outline = RetroLightOutline,
    error = Color(0xFFB91C1C),
    onError = Color.White
)

@Composable
fun CleanLinkTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }
    val cyberColors = if (darkTheme) DarkCyberColors else LightCyberColors

    CompositionLocalProvider(LocalCyberColors provides cyberColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            content = content
        )
    }
}
