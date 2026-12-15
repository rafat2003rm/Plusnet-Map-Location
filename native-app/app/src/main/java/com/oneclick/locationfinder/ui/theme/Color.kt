package com.oneclick.locationfinder.ui.theme

import androidx.compose.ui.graphics.Color

// Plusnet brand palette: the "p" identity green (sampled from the logo
// mark, average #0F9546) deepened slightly for Material 3 contrast on
// white, with warm amber reserved for draft/alert accents.
//
// v3.2.2: the core brand colours below are unchanged. What was added is
// the rest of the tonal family (containers, surface steps, outlines)
// derived from these same emerald neutrals. Previously unspecified
// Material 3 tokens fell back to the baseline purple-tinted defaults,
// which clashed with the brand surfaces (e.g. draft cards used the
// baseline pink tertiaryContainer). Every token now stays in the
// existing emerald/green tone.
val EmeraldPrimary = Color(0xFF008A54)
val EmeraldOnPrimary = Color(0xFFFFFFFF)
val EmeraldPrimaryContainer = Color(0xFFBFEEDD)
val EmeraldOnPrimaryContainer = Color(0xFF06382B)
val AmberTertiary = Color(0xFF9A6700)
val LightBackground = Color(0xFFF6FAF7)
val LightSurface = Color(0xFFFFFFFF)
val LightSurfaceVariant = Color(0xFFE3EDE6)

// Light tonal steps (same emerald family, stepped white -> variant).
val LightSecondaryContainer = Color(0xFFD9EDE1)
val LightOnSecondaryContainer = Color(0xFF12362A)
val LightTertiaryContainer = Color(0xFFFFE9BC)
val LightOnTertiaryContainer = Color(0xFF4A3200)
val LightSurfaceContainerLowest = Color(0xFFFFFFFF)
val LightSurfaceContainerLow = Color(0xFFEFF6F1)
val LightSurfaceContainer = Color(0xFFEAF2EC)
val LightSurfaceContainerHigh = Color(0xFFE2EDE5)
val LightSurfaceContainerHighest = Color(0xFFD9E5DC)
val LightOutline = Color(0xFFB9C9BE)
val LightOutlineVariant = Color(0xFFD3E0D7)
val LightErrorContainer = Color(0xFFFFDAD6)
val LightOnErrorContainer = Color(0xFF410002)

val DarkPrimary = Color(0xFF6ADCA8)
val DarkOnPrimary = Color(0xFF06382B)
val DarkPrimaryContainer = Color(0xFF0E4D3A)
val DarkOnPrimaryContainer = Color(0xFFBFEEDD)
val DarkBackground = Color(0xFF0D1511)
val DarkSurface = Color(0xFF16211B)
val DarkSurfaceVariant = Color(0xFF22312A)

// Dark tonal steps (same emerald family, stepped surface -> variant).
val DarkSecondaryContainer = Color(0xFF1C3429)
val DarkOnSecondaryContainer = Color(0xFFCFE9DB)
val DarkTertiaryContainer = Color(0xFF4A3200)
val DarkOnTertiaryContainer = Color(0xFFFFDEA6)
val DarkSurfaceContainerLowest = Color(0xFF0A100D)
val DarkSurfaceContainerLow = Color(0xFF121D17)
val DarkSurfaceContainer = Color(0xFF16211B)
val DarkSurfaceContainerHigh = Color(0xFF1B291F)
val DarkSurfaceContainerHighest = Color(0xFF22312A)
val DarkOutline = Color(0xFF43564B)
val DarkOutlineVariant = Color(0xFF32443A)
val DarkErrorContainer = Color(0xFF8C1D18)
val DarkOnErrorContainer = Color(0xFFFFDAD6)
