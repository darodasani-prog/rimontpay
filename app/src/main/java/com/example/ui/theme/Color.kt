package com.example.ui.theme

import androidx.compose.ui.graphics.Color

// Rimont Brand Corporate Colors (Extracted from Rimont Logo)
val RimontDeepBlue = Color(0xFF10498B)    // Dominant Deep Royal Blue from the Logo
val RimontVibrantRed = Color(0xFFE82326)  // Vibrant Red Accent from the Logo
val RimontSlateBlue = Color(0xFF21456E)   // Slate Blue from the Logo
val RimontLightSlate = Color(0xFF728EAB)  // Light dusty slate/blue from the Logo
val RimontOffWhite = Color(0xFFEFF0EF)    // Off-white/light-grey background of the Logo

// UI Optimized Accessible brand colors
val RimontElectricBlue = Color(0xFF3B82F6) // Bright accessible blue for dark surface text/highlights

// Dark Theme Color Tokens
val DarkBackground = Color(0xFF070B16)      // Sleek, very deep slate/navy canvas
val DarkSurface = Color(0xFF0F162A)         // Elegant solid navy surface
val DarkSurfaceVariant = Color(0xFF1C2541)  // Mid-navy container borders and secondary cards

// Compatibility mappings for existing hardcoded layout colors
val NeonEmerald = Color(0xFF1E5BB2)        // Vibrant Royal Blue (matches primary brand)
val NeonCyan = Color(0xFF2D79D6)           // Accessible lighter blue accent
val LuxuryGold = Color(0xFFFFD600)         // Golden accent for premium tier alerts
val VividCrimson = RimontVibrantRed        // Exactly matches the Rimont logo Red accent!
val MidnightObsidian = DarkBackground      // Sleek navy background compatibility
val GlassySlate = DarkSurface              // Solid navy surface compatibility

// Light Theme Color Tokens
val LightBackground = Color(0xFFF3F5F9)     // Clean slate-tinted off-white background
val LightSurface = Color(0xFFFFFFFF)        // Pure white surface card background
val LightSurfaceVariant = Color(0xFFE2E8F0) // Clean light slate card outline/variant

// Material 3 Dark theme mapping
val DarkPrimary = Color(0xFF3B82F6)        // Electric blue for high dark-theme accessibility
val DarkSecondary = RimontLightSlate
val DarkTertiary = RimontVibrantRed
val DarkOnBackground = Color(0xFFFFFFFF)
val DarkOnSurface = Color(0xFFFFFFFF)

// Material 3 Light theme mapping
val LightPrimary = RimontDeepBlue
val LightSecondary = RimontSlateBlue
val LightTertiary = RimontVibrantRed
val LightOnBackground = Color(0xFF0F172A)
val LightOnSurface = Color(0xFF0F172A)
