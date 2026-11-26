package com.example.ui.theme

import androidx.compose.ui.graphics.Color

// Rimont Brand Corporate Colors (Matched to the glowing cyan & neon emerald fintech R logo)
val RimontLogoCyan = Color(0xFF00C6FF)      // Electric gradient cyan from the top-left of the 'R'
val RimontLogoEmerald = Color(0xFF00E676)   // Vibrant neon emerald from the bottom-right and accent dot
val RimontLogoDarkNavy = Color(0xFF0A0F1D)  // Deep rich midnight navy background of the logo icon
val RimontDeepBlue = Color(0xFF0284C7)      // Supporting deep sky/cyan tone
val RimontVibrantRed = Color(0xFFEF4444)    // Error and alert crimson
val RimontSlateBlue = Color(0xFF1E293B)     // Dark slate navy
val RimontLightSlate = Color(0xFF94A3B8)    // Accessible secondary text slate
val RimontOffWhite = Color(0xFFF8FAFC)      // Off-white / light slate highlight

// UI Optimized Accessible brand colors
val RimontElectricBlue = RimontLogoCyan

// Dark Theme Color Tokens (Deep midnight navy matching the app icon background)
val DarkBackground = Color(0xFF0A0F1D)      // Deepest midnight navy
val DarkSurface = Color(0xFF111827)         // Elevated midnight surface card
val DarkSurfaceVariant = Color(0xFF1E293B)  // Card borders, divider lines, and tertiary containers

// Primary brand gradients & accent mappings
val NeonEmerald = RimontLogoEmerald         // Neon emerald accent (#00E676)
val NeonCyan = RimontLogoCyan               // Electric cyan accent (#00C6FF)
val LuxuryGold = Color(0xFFFFD600)          // Golden accent for cashback and tier badges
val VividCrimson = RimontVibrantRed         // Alert crimson
val MidnightObsidian = DarkBackground       // Dark canvas
val GlassySlate = DarkSurface               // Solid surface

// Light Theme Color Tokens
val LightBackground = Color(0xFFF8FAFC)     // Crisp modern off-white
val LightSurface = Color(0xFFFFFFFF)        // Pure white card
val LightSurfaceVariant = Color(0xFFE2E8F0) // Subtle slate outline

// Material 3 Dark theme mapping
val DarkPrimary = RimontLogoEmerald         // Primary action emerald (#00E676)
val DarkSecondary = RimontLogoCyan          // Secondary accent cyan (#00C6FF)
val DarkTertiary = LuxuryGold
val DarkOnBackground = Color(0xFFFFFFFF)
val DarkOnSurface = Color(0xFFFFFFFF)

// Material 3 Light theme mapping
val LightPrimary = Color(0xFF0284C7)        // Accessible deep cyan
val LightSecondary = Color(0xFF0F766E)      // Deep emerald
val LightTertiary = RimontVibrantRed
val LightOnBackground = Color(0xFF0F172A)
val LightOnSurface = Color(0xFF0F172A)
