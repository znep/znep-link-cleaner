package com.example.ui.theme

import androidx.compose.ui.graphics.Color

// Retro Cyber Palette (Dark / Neon)
val NeonCyan = Color(0xFF00F5D4)
val NeonCyanDark = Color(0xFF00BFA5)
val NeonMint = Color(0xFF2DD4BF)
val CyberAmber = Color(0xFFFFB703)
val CyberOrange = Color(0xFFFB8500)
val CyberPink = Color(0xFFFF007F)
val CyberPinkAccessible = Color(0xFFFF3B9A)
val PhosphorGreen = Color(0xFF39FF14)

val ObsidianBlack = Color(0xFF080C14)
val TerminalSurface = Color(0xFF0F172A)
val TerminalSurfaceVariant = Color(0xFF1E293B)
val TerminalBorder = Color(0xFF475569)
val TerminalGlow = Color(0xFF00F5D4)

// Light Palette (Crisp High-Contrast Retro Light — WCAG AA/AAA Verified)
val RetroLightBg = Color(0xFFF1F5F9)
val RetroLightSurface = Color(0xFFFFFFFF)
val RetroLightSurfaceVariant = Color(0xFFE2E8F0)
val RetroLightPrimary = Color(0xFF0B665F)       // 6.7:1 on white, 5.5:1 on surfaceVariant
val RetroLightSecondary = Color(0xFFB44300)     // 5.6:1 on white, 4.9:1 on secondaryContainer
val RetroLightTertiary = Color(0xFFBE185D)      // 6.3:1 on white
val RetroLightOutline = Color(0xFF64748B)       // 4.7:1 crisp visible border on white
val RetroLightOnSurface = Color(0xFF0F172A)     // 17.8:1 on white
val RetroLightOnSurfaceVariant = Color(0xFF334155) // 10.7:1 on white, 8.6:1 on surfaceVariant

// Dark Palette (Neon Retro Terminal — WCAG AA/AAA Verified)
val RetroDarkBg = ObsidianBlack
val RetroDarkSurface = TerminalSurface
val RetroDarkSurfaceVariant = TerminalSurfaceVariant
val RetroDarkPrimary = NeonCyan
val RetroDarkSecondary = CyberAmber
val RetroDarkOutline = TerminalBorder
val RetroDarkOnSurface = Color(0xFFF8FAFC)
val RetroDarkOnSurfaceVariant = Color(0xFFCBD5E1) // 11.9:1 on surface, 9.4:1 on surfaceVariant

// Legacy Status Colors (kept for compatibility; prefer MaterialTheme.cyberColors)
val TrackerBadgeBg = Color(0xFF450A0A)
val TrackerBadgeText = Color(0xFFFCA5A5)
val SuccessGreen = PhosphorGreen
val SuccessGreenBg = Color(0xFF052E16)
