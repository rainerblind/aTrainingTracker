/*
 * aTrainingTracker (ANT+ BTLE)
 * Copyright (c) 2011 - 2026 Rainer Blind <rainer.blind@gmail.com>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see https://www.gnu.org/licenses/gpl-3.0
 */

package com.atrainingtracker.trainingtracker.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.atrainingtracker.banalservice.devices.radar.ThreatLevel
import com.atrainingtracker.trainingtracker.ui.WorkoutNavigationEvents

object TTAlpha {
    const val High = 1.0f
    const val Overlay = 0.9f
    const val Medium = 0.7f
    const val SemiTransparent = 0.5f
    const val Disabled = 0.38f
    const val Subtle = 0.12f
    const val Ghost = 0.1f
    const val Faint = 0.05f
}

// Light Theme Colors from color.xml
val LightPrimary = Color(0xFF1464F4)
val LightOnPrimary = Color(0xFFFFFFFF)
val BabyBlueEye = Color(0xFFA1CAF1) // Baby Blue Eye
val BabyBlueEyeInverse = Color(0xFF001A41) // Suggested Material 3 color
val LightSecondary = Color(0xFF0000CD)
val LightOnSecondary = Color(0xFFFFFFFF)
val LightSecondaryContainer = Color(0xFFDEE1F9) // Suggested Material 3 color
val LightOnSecondaryContainer = Color(0xFF161B2C) // Suggested Material 3 color
val LightTertiary = Color(0xFF4169E1) // Using royal_blue as a tertiary
val LightOnTertiary = Color(0xFFFFFFFF)
val LightTertiaryContainer = Color(0xFFD9E2FF) // Suggested
val LightOnTertiaryContainer = Color(0xFF001C3A) // Suggested
val LightError = Color(0xFFB00020)
val LightOnError = Color(0xFFFFFFFF)
val LightErrorContainer = Color(0xFFFFDAD6)
val LightOnErrorContainer = Color(0xFF410002)
val LightBackground = Color.White
val LightOnBackground = Color(0xFF1B1B1F) // Near black
val LightSurface = Color.White
val LightOnSurface = Color(0xFF1B1B1F) // Standard high-contrast text
val LightSurfaceVariant = Color(0xFFE1E2EC) // Suggested
val LightOnSurfaceVariant = Color(0xFF44474F) // Suggested
val LightOutline = Color(0xFF74777F) // Suggested
val LightInverseOnSurface = Color(0xFFF2F0F4) // Suggested
val LightInverseSurface = Color(0xFF2F3033) // Suggested
val LightPrimaryInverse = Color(0xFFA6C8FF) // Suggested
val surfaceDimLight = Color(0xFFCDE2FB)        // Clear Light Blue
val surfaceBrightLight = Color(0xFFF0F7FF)     // "Ice" - Almost white blue
val surfaceContainerLowestLight = Color(0xFFFFFFFF) // Pure White
val surfaceContainerLowLight = Color(0xFFECF4FF)  // Very soft sky blue
val surfaceContainerLight = Color(0xFFE2EFFF)    // Fresh light blue
val surfaceContainerHighLight = Color(0xFFD6E9FF) // Noticeable light blue
val surfaceContainerHighestLight = Color(0xFFC8E3FF) // <--- Use this for headers

// Dark Theme Colors (These are suggested Material 3 colors, you can customize them)
val DarkPrimary = Color(0xFFA6C8FF)
val DarkOnPrimary = Color(0xFF003060)
val DarkPrimaryContainer = Color(0xFF162032)
val DarkOnPrimaryContainer = Color(0xFFD4E3FF)
val DarkSecondary = Color(0xFFC2C5DD)
val DarkOnSecondary = Color(0xFF2B2F42)
val DarkSecondaryContainer = Color(0xFF424659)
val DarkOnSecondaryContainer = Color(0xFFDEE1F9)
val DarkTertiary = Color(0xFFAEC6FF)
val DarkOnTertiary = Color(0xFF002F67)
val DarkTertiaryContainer = Color(0xFF1E468E)
val DarkOnTertiaryContainer = Color(0xFFD9E2FF)
val DarkError = Color(0xFFFFB4AB)
val DarkOnError = Color(0xFF690005)
val DarkErrorContainer = Color(0xFF93000A)
val DarkOnErrorContainer = Color(0xFFFFDAD6)
val DarkBackground = Color(0xFF121214) // Deep neutral canvas (REQ-UI-190, ATT-1585)
val DarkOnBackground = Color(0xFFE3E2E6)
val DarkSurface = Color(0xFF16161A)
val DarkOnSurface = Color(0xFFE3E2E6)
val DarkSurfaceVariant = Color(0xFF44474F)
val DarkOnSurfaceVariant = Color(0xFFC4C6D0)
val DarkOutline = Color(0xFF8E9099)
val DarkOutlineVariant = Color(0xFF2B3342) // Subtle slate outline for card boundaries (REQ-UI-190)
val DarkInverseOnSurface = Color(0xFF1B1B1F)
val DarkInverseSurface = Color(0xFFE3E2E6)
val DarkPrimaryInverse = Color(0xFF3F81D1)
val surfaceDimDark = Color(0xFF141313)
val surfaceBrightDark = Color(0xFF3A3939)
val surfaceContainerLowestDark = Color(0xFF0E0E10)
val surfaceContainerLowDark = Color(0xFF1C2028) // Elevated card surface with slate tone (REQ-UI-190)
val surfaceContainerDark = Color(0xFF20242E)
val surfaceContainerHighDark = Color(0xFF282F3D)
val surfaceContainerHighestDark = Color(0xFF1B2436) // Coordinated slate-blue tab background (REQ-UI-190)

// AMOLED Pure Black Cockpit Theme Colors (ATT-1263 / ATT-1264 / REQ-UI-169 / REQ-UI-171 / REQ-UI-381)
val AmoledBackground = Color(0xFF000000)
val AmoledSurface = Color(0xFF000000)
val AmoledPrimaryContainer = Color(0xFF000000)
val AmoledOnPrimaryContainer = Color(0xFFFFFFFF)
val AmoledSurfaceBright = Color(0xFF1A1A1A)
val AmoledSurfaceContainerHigh = Color(0xFF121212)
val AmoledSurfaceContainerHighest = Color(0xFF000000)
val AmoledOutlineVariant = Color(0xFF262626) // Subtle tile divider border (ATT-1264 / REQ-UI-171)
val AmoledOutline = Color(0xFF38383A)
val AmoledOnSurfaceVariant = Color(0xFF9E9E9E) // Muted grey for labels and units (ATT-1264 / REQ-UI-171)

/**
 * Semantic Warning Color Tokens for peripheral battery and caution notifications (REQ-UI-356, ATT-3451).
 * Specifically designed and verified for WCAG 2.1 AAA contrast compliance (> 7:1) in both Light and Dark modes.
 */
val LightWarning = Color(0xFFE65100)
val LightWarningContainer = Color(0xFFFFE082)   // Warm Amber 200
val LightOnWarningContainer = Color(0xFF3E2723) // Deep Brown (contrast > 10:1 on LightWarningContainer)
val LightWarningAction = Color(0xFF6D3B00)      // Deep Amber (contrast > 7:1 on LightWarningContainer)
val LightWarningBorder = Color(0xFFFFA000)      // Amber 700 for high-contrast light borders (REQ-UI-381)

val DarkWarning = Color(0xFFFFB74D)
val DarkWarningContainer = Color(0xFF4E2C00)    // Deep warm amber-brown
val DarkOnWarningContainer = Color(0xFFFFE082)  // Soft pale amber (contrast > 9:1 on DarkWarningContainer)
val DarkWarningAction = Color(0xFFFFD54F)       // Vibrant Amber 300 (contrast > 8:1 on DarkWarningContainer)

/**
 * Color tuple containing container, content (body text), and action button colors
 * for battery snackbar presentation in Compose Material 3 (REQ-UI-356, ATT-3451).
 *
 * @property containerColor Background tint for the snackbar container.
 * @property contentColor High-contrast foreground color for text/icons.
 * @property actionColor High-contrast foreground color for the actionable button text.
 */
data class BatterySnackbarColors(
    val containerColor: Color,
    val contentColor: Color,
    val actionColor: Color
)

/**
 * Composable color resolver mapping a [WorkoutNavigationEvents.BatteryAlertSeverity]
 * to high-contrast theme-aware [BatterySnackbarColors] conforming to Material 3 design
 * guidelines (REQ-UI-356, ATT-3451).
 *
 * - [WorkoutNavigationEvents.BatteryAlertSeverity.CRITICAL]: Uses errorContainer / onErrorContainer / error.
 * - [WorkoutNavigationEvents.BatteryAlertSeverity.WARNING]: Uses amber warning tokens with WCAG AAA contrast (> 7:1).
 *
 * @param severity The severity tier of the low battery alert.
 * @return The corresponding [BatterySnackbarColors] tailored to the current dark/light theme.
 */
private const val DARK_SURFACE_LUMINANCE_THRESHOLD = 0.5f

@Composable
fun getBatterySnackbarColors(severity: WorkoutNavigationEvents.BatteryAlertSeverity): BatterySnackbarColors {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < DARK_SURFACE_LUMINANCE_THRESHOLD
    return when (severity) {
        WorkoutNavigationEvents.BatteryAlertSeverity.CRITICAL -> BatterySnackbarColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
            actionColor = MaterialTheme.colorScheme.error
        )
        WorkoutNavigationEvents.BatteryAlertSeverity.WARNING -> if (isDark) {
            BatterySnackbarColors(
                containerColor = DarkWarningContainer,
                contentColor = DarkOnWarningContainer,
                actionColor = DarkWarningAction
            )
        } else {
            BatterySnackbarColors(
                containerColor = LightWarningContainer,
                contentColor = LightOnWarningContainer,
                actionColor = LightWarningAction
            )
        }
    }
}



object TTColor {
    // Achievements
    val Gold = Color(0xFFFFD700)
    val Silver = Color(0xFFC0C0C0)
    val Bronze = Color(0xFFCD7F32)

    // Zone Colors from color.xml
    val Zone1 = Color(0xFF7FFF00) // Chartreuse
    val Zone2 = Color(0xFF008000) // Green
    val Zone3 = Color(0xFFFFA500) // Orange
    val Zone4 = Color(0xFFFF0000) // Red
    val Zone5 = Color(0xFF9400D3) // Dark Violet
    /**
     * Zone 6 (Anaerobic Capacity / Extreme Grade): Warm Earthy Brown (#8B5A2B).
     * Selected for WCAG 2.1 AA non-text contrast (3.44:1 >= 3.0:1) against [Zone7] Pure Black (#000000)
     * on OLED displays (REQ-UI-392).
     */
    val Zone6 = Color(0xFF8B5A2B) // Warm Earthy Brown
    val Zone7 = Color(0xFF000000) // Pure Black

    /**
     * Single narrow Dark/AMOLED contrast fallback for [Zone7] Pure Black (`#000000`) so Zone 7
     * strokes and markers remain visible on Dark (`#16161A`) and AMOLED (`#000000`) surfaces
     * (`15.20:1` Dark / `17.03:1` AMOLED; `REQ-UI-2798.1`, `ATT-10831`).
     *
     * Canonical [Zone1]..[Zone6] MUST NEVER be darkened or remapped across themes.
     */
    val Zone7StrokeDark = Color(0xFFE2E8F0)

    /**
     * Resolves the canonical physiological zone color for 1-based [zoneIndex] (`1..7`) across
     * Light, Dark, and AMOLED themes (`REQ-UI-2798.1`, `ATT-10831`).
     *
     * Returns [Zone1]..[Zone6] verbatim on every surface to preserve 1:1 cross-element palette
     * parity across curves, area fills, marginal histograms, zone bands, gauges, badges, and live
     * cockpit sparklines. Applies the single narrow [Zone7StrokeDark] contrast fallback strictly
     * when `zoneIndex >= 7` on Dark/AMOLED surfaces (`isDarkTheme == true`).
     */
    fun resolveCanonicalZoneColor(zoneIndex: Int, isDarkTheme: Boolean): Color = when (zoneIndex) {
        1 -> Zone1
        2 -> Zone2
        3 -> Zone3
        4 -> Zone4
        5 -> Zone5
        6 -> Zone6
        else -> if (isDarkTheme) Zone7StrokeDark else Zone7
    }

    /**
     * Background tint alpha for zone-colored cockpit tiles and settings cards on Light surfaces
     * (`REQ-UI-172.2`, `ATT-10892`).
     */
    const val ZONE_BACKGROUND_TINT_ALPHA_LIGHT = 0.12f

    /**
     * Background tint alpha for zone-colored cockpit tiles and settings cards on Dark and AMOLED
     * surfaces (`REQ-UI-169.6`, `REQ-UI-172.2`, `ATT-10892`).
     */
    const val ZONE_BACKGROUND_TINT_ALPHA_DARK = 0.28f

    /**
     * Resolves the theme-aware background tint alpha for zone-colored cockpit tiles and settings
     * preview cards (`REQ-UI-169.6`, `REQ-UI-172.2`, `ATT-10892`).
     *
     * - Light theme (`surface` luminance >= 0.5): `0.12f` (unchanged subtle pastel tint).
     * - Dark & AMOLED themes (`surface` luminance < 0.5): `0.28f` for outdoor legibility while
     *   maintaining >= 4.5:1 WCAG AA contrast for `onSurface` text across all physiological zones.
     *
     * Applies pure alpha scaling uniformly across all zones without special-case hue overrides.
     */
    fun resolveZoneBackgroundTintAlpha(colorScheme: ColorScheme): Float =
        if (TelemetryGraphColor.isDarkSurface(colorScheme)) {
            ZONE_BACKGROUND_TINT_ALPHA_DARK
        } else {
            ZONE_BACKGROUND_TINT_ALPHA_LIGHT
        }

    /**
     * Color mapping for Borg CR10 RPE scale (1–10) across all 7 physiological zones (REQ-WKO-038 / REQ-UI-529).
     * Maps 1–2 -> Zone1, 3–4 -> Zone2, 5–6 -> Zone3, 7 -> Zone4, 8 -> Zone5, 9 -> Zone6, 10 -> Zone7.
     * Values <= 0 clamp to Zone1; values >= 11 clamp to Zone7.
     */
    fun rpeColor(rpe: Int): Color = when {
        rpe <= 2 -> Zone1 // Chartreuse / Active Recovery
        rpe in 3..4 -> Zone2 // Green / Endurance
        rpe in 5..6 -> Zone3 // Orange / Tempo / Sweet Spot
        rpe == 7 -> Zone4 // Red / Threshold
        rpe == 8 -> Zone5 // Dark Violet / VO2max
        rpe == 9 -> Zone6 // Warm Earthy Brown / Anaerobic Capacity
        else -> Zone7 // Pure Black / Neuromuscular / Max (>= 10)
    }

    /**
     * Computes the WCAG 2.1 relative luminance of [color] in the range [0.0, 1.0].
     */
    fun relativeLuminance(color: Color): Double {
        fun srgbToLinear(c: Float): Double {
            val v = c.toDouble()
            return if (v <= 0.03928) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * srgbToLinear(color.red) +
            0.7152 * srgbToLinear(color.green) +
            0.0722 * srgbToLinear(color.blue)
    }

    /**
     * Computes the WCAG 2.1 contrast ratio between [foreground] and [background] in the range [1.0, 21.0].
     */
    fun calculateContrastRatio(foreground: Color, background: Color): Double {
        val l1 = relativeLuminance(foreground)
        val l2 = relativeLuminance(background)
        return (Math.max(l1, l2) + 0.05) / (Math.min(l1, l2) + 0.05)
    }

    // Branding / Status
    val StravaOrange = Color(0xFFFC4C02)
    val ConnectionStatusGreen = Color(0xFF4CAF50)

    // Sensor Source Availability (REQ-UI-051, ATT-4374)
    /**
     * Primary active sensor source section header color ("Quelle" / R.string.source_device).
     * Material Green 800 (#2E7D32) provides strong contrast (>= 3.5:1 on dark, >= 5.1:1 on light)
     * and aligns with [StartPoint], [ConnectionConnected], and [PmcFreshGreen].
     */
    val SensorSourceActive = Color(0xFF2E7D32)

    /**
     * Active standby backup sensor source section header color ("Aktive Backups" / R.string.source_active_backups).
     * Material Green 600 (#43A047) provides a visibly lighter green tone while meeting WCAG AA
     * bold contrast (>= 3.3:1 on light, >= 5.4:1 on dark) and harmonizing with [ConnectionStatusGreen].
     */
    val SensorBackupActive = Color(0xFF43A047)

    // Route Visualization
    val RouteSelected = Color(0xFF1565C0) // Material Blue 800 (Royal Blue)
    val RouteUnselected = Color(0xFF90CAF9) // Material Blue 200 (Soft Steel Blue)
    val RouteActiveNavigation = Color(0xFF1E88E5) // Material Blue 600 (Vibrant Sapphire Blue for actively navigated routes)
    val RouteActiveNavigationOverlay = Color(0xFF0D47A1) // Material Blue 900 (Deep Midnight Navy for active route dashed overlay)
    val Cluster = Color(0xFF8E24AA) // Material Purple 600 (Favorite Tracks / Workout Clusters)

    // Spatial Signature Points
    val StartPoint = Color(0xFF2E7D32) // Material Green 800
    val EndPoint = Color(0xFFC62828)   // Material Red 800
    val ApexPoint = Color(0xFF1565C0)  // Material Blue 800
    val MinAltitude = Color(0xFF1565C0) // Material Blue 800 (same as Apex / Max Line Distance)
    val MaxAltitude = Color(0xFF1565C0) // Material Blue 800 (same as Apex / Max Line Distance)
    val MapPinIconContent = Color(0xFFFFFFFF) // High-contrast white icon foreground on colored map pins (REQ-UI-2809.3)

    // Workout Detail Map Pause Markers & Callout Accents (REQ-WKO-042.4 / ATT-9895)
    val PauseAutoAccentLight = Color(0xFFD84315)    // Deep Orange 800 (>= 5.0:1 on Light)
    val PauseAutoAccentDark = Color(0xFFFFB74D)     // Amber 300 (>= 9.0:1 on Dark/AMOLED)
    val PauseManualAccentLight = Color(0xFF1565C0)  // Royal Blue 800 (>= 5.7:1 on Light)
    val PauseManualAccentDark = Color(0xFF64B5F6)   // Light Blue 300 (>= 8.5:1 on Dark/AMOLED)
    val PauseUnknownAccentLight = Color(0xFF455A64) // Blue Grey 700 (>= 7.2:1 on Light)
    val PauseUnknownAccentDark = Color(0xFFB0BEC5)  // Blue Grey 200 (>= 9.5:1 on Dark/AMOLED)
    val PausePillSurfaceLight = Color(0xFFFAFAFA)
    val PausePillSurfaceDark = Color(0xFF1E242B)
    val PausePillTextLight = Color(0xFF1B1F23)
    val PausePillTextDark = Color(0xFFF1F5F9)

    // Full-Screen Workout Map Photo Thumbnail Markers (REQ-MAP-079 / ATT-9905)
    val PhotoMarkerFrameLight = Color(0xFFFFFFFF)
    val PhotoMarkerFrameDark = Color(0xFF1E242B)
    val PhotoMarkerOutlineLight = Color(0xFF1F2937)
    val PhotoMarkerOutlineDark = Color(0xFFE2E8F0)
    val PhotoMarkerShadow = Color(0x4D000000)
    val PhotoMarkerPlaceholderBgLight = Color(0xFFE2E8F0)
    val PhotoMarkerPlaceholderBgDark = Color(0xFF334155)
    val PhotoMarkerPlaceholderGlyphLight = Color(0xFF475569)
    val PhotoMarkerPlaceholderGlyphDark = Color(0xFFCBD5E1)
    val PhotoMarkerBadgeBgLight = Color(0xFF1565C0)
    val PhotoMarkerBadgeBgDark = Color(0xFF64B5F6)
    val PhotoMarkerBadgeTextLight = Color(0xFFFFFFFF)
    val PhotoMarkerBadgeTextDark = Color(0xFF0F172A)

    // Photo Picker Scrim & Selection Badge Overlays over photographic content (REQ-UI-2809.3)
    val PhotoOverlayBadgeScrim = Color(0x73000000) // 45% alpha scrim for unselected badge over photo
    val PhotoOverlayTimeScrim = Color(0x99000000)  // 60% alpha scrim for timestamp caption over photo
    val PhotoOverlayContent = Color(0xFFFFFFFF)    // High-contrast white ink/ring over photo scrims

    // Climb Categories (REQ-UI-381)
    val ClimbCategoryHc = Color(0xFF880E4F)
    val ClimbCategory1 = Color(0xFFC62828)
    val ClimbCategory2 = Color(0xFFEF6C00)
    val ClimbCategory3 = Color(0xFFF9A825)
    val ClimbCategory4 = Color(0xFF2E7D32)
    val ClimbCategoryUncategorized = Color(0xFF757575)

    // Climb Gradient Bands (REQ-UI-381)
    val ClimbGradeFlat = Color(0xFF4CAF50)
    val ClimbGradeMild = Color(0xFF8BC34A)
    val ClimbGradeMedium = Color(0xFFFFEB3B)
    val ClimbGradeSteep = Color(0xFFFF9800)
    val ClimbGradeSevere = Color(0xFFF44336)
    val ClimbGradeExtreme = Color(0xFF9C27B0)

    /**
     * Resolves the authoritative elevation profile color for a given climb slope percentage (REQ-UI-381).
     *
     * @param gradePercent The slope gradient expressed as a percentage (e.g. 7.5 for 7.5%).
     * @return The corresponding [Color] token representing the gradient intensity band.
     */
    fun getClimbGradeColor(gradePercent: Double): Color = when {
        gradePercent < 3.0 -> ClimbGradeFlat
        gradePercent < 6.0 -> ClimbGradeMild
        gradePercent < 9.0 -> ClimbGradeMedium
        gradePercent < 12.0 -> ClimbGradeSteep
        gradePercent < 15.0 -> ClimbGradeSevere
        else -> ClimbGradeExtreme
    }

    // Map Canvas & Track Overlays (REQ-UI-381, REQ-UI-2809.3, REQ-MAP-083)
    val LightMapCanvas = Color(0xFFFFFFFF)
    val DarkMapCanvas = Color(0xFF121212)
    val DarkMapTrackCyan = Color(0xFF00E5FF)
    val PreviewTileWashLight = Color(0xFFFFFFFF)
    val PreviewTileDimDark = Color(0xFF121212)
    val PreviewRouteCasingLight = Color(0xFFFFFFFF)
    val PreviewRouteCasingDark = Color(0xFF0A0D12)
    val PreviewMarkerRingLight = Color(0xFFFFFFFF)
    val PreviewMarkerRingDark = Color(0xFF0A0D12)

    // Geofences & Location Badges (REQ-UI-381)
    val GeofenceFill = Color(0x332196F3)
    val GeofenceStroke = Color(0x882196F3)
    val GeofencePin = Color(0xFF2196F3)
    val LocationBadgeHomeContainer = Color(0xFFE8F5E9)
    val LocationBadgeHomeContent = Color(0xFF2E7D32)
    val LocationBadgeWorkContainer = Color(0xFFFFF8E1)
    val LocationBadgeWorkContent = Color(0xFFF57F17)
    val LocationBadgeOtherContainer = Color(0xFFFFE0B2)
    val LocationBadgeOtherContent = Color(0xFFE65100)

    // Cloud & Connectivity Status (REQ-UI-381, REQ-SET-158.3)
    val DropboxBlue = Color(0xFF0061FE)
    val DropboxOnBlue = Color(0xFFFFFFFF)
    val ConnectionConnected = Color(0xFF2E7D32)

    // Cockpit Gauges, Controls & Sensor Borders (REQ-UI-381, REQ-UI-2810.4)
    val PauseAmber = Color(0xFFF59E0B)
    val PermissionWarningBadgeContent = Color(0xFFFFFFFF) // High-contrast white icon on PauseAmber badge
    val BikeBellContainer = Color(0xFFFF9800) // Distinct Warm Orange (REQ-UI-421.2, ATT-5283)
    val BikeBellContent = Color(0xFF000000)   // High-Contrast Pure Black on Orange (WCAG AAA > 10:1) (REQ-UI-421.2, ATT-5283)

    // Radar Tail Light Cockpit Button Tokens (REQ-CON-043.2, ATT-7972)
    val RadarLightContainer = Color(0xFF263238)           // Slate Blue Grey container
    val RadarLightContentOff = Color(0xFF90A4AE)          // Subtle Slate Grey for OFF
    val RadarLightContentSolid = Color(0xFFE53935)        // High-visibility Red for SOLID
    val RadarLightContentDayFlash = Color(0xFFFFB300)     // Amber / Gold for DAY FLASH
    val RadarLightContentNightFlash = Color(0xFFFF8F00)   // Deep Amber for NIGHT FLASH
    val RadarLightContentPeloton = Color(0xFFEF5350)      // Soft Red for PELOTON
    val RadarLightBadgeAuto = Color(0xFF64B5F6)           // Clear Light Blue for AUTO micro-badge
    val SensorActiveBorder = Color(0xFF2196F3)
    val SensorBorderDark = Color(0xFF383838)
    val SensorBorderLight = Color(0xFFD6D6D6)
    val BalanceGaugeTrack = Color(0xFF1B1B1F)
    val BalanceGaugeNeedle = Color(0xFFFFFFFF) // Pure high-contrast needle & center anchor on dark gauge track
    val SwatchCheckDark = Color(0xFF000000)    // Dark check glyph on high-luminance graph color swatches
    val SwatchCheckLight = Color(0xFFFFFFFF)   // Light check glyph on low-luminance graph color swatches
    val ZoneGaugeTrack = Color(0xFF1B1B1F)
    // High-contrast inverted core/halo live gauge needle tokens (REQ-UI-436.6, REQ-UI-390.8, ATT-10893)
    val ZoneGaugeNeedleCoreLight = Color(0xFF111318) // Deep obsidian ink (>18:1 on Light surface & bright zones)
    val ZoneGaugeNeedleHaloLight = Color(0xFFFFFFFF) // Pure white halo separating needle from dark zones (Z2/Z5/Z6/Z7)
    val ZoneGaugeNeedleCoreDark = Color(0xFFFFFFFF)  // Pure white core (21:1 on AMOLED & Dark tiles/dark zones)
    val ZoneGaugeNeedleHaloDark = Color(0xFF0D1117)  // Deep obsidian halo separating needle from bright zones (Z1/Z3)
    // Physiological threshold marker tick tokens for ZoneGaugeBar & ZoneThresholdOverviewBar (REQ-SET-137, ATT-9626)
    val ZoneThresholdMarkerHalo = Color(0xE6000000)
    val ZoneThresholdMarkerPrimary = Color(0xFFFFFFFF)
    val ZoneThresholdMarkerCp = Color(0xFF80E5FF)
    val ZoneThresholdMarkerAerobic = Color(0xFFFFF59D)
    val WarningBorderLight = Color(0xFFE0E0E0)
    val WPrimeBalGreen = Color(0xFF10B981)

    // Performance Management Chart (PMC) Colors (REQ-UI-401, REQ-UI-2814)
    val PmcCtlBlue = Color(0xFF1E88E5)
    val PmcAtlMagenta = Color(0xFFD81B60)
    val PmcTsbAmber = Color(0xFFFB8C00)
    val PmcChronic28dTeal = Color(0xFF00897B)
    val PmcChronic28dTealDark = Color(0xFF4DB6AC)
    val PmcFreshGreen = Color(0xFF2E7D32)
    val PmcOptimalBlue = Color(0xFF1565C0)
    val PmcCautionOrange = Color(0xFFEF6C00)

    // Period Stacked Bar Sport Palette (REQ-PER-018.4, ATT-4478)
    val BikeSportBarColor = Color(0xFF1E88E5)
    val RunSportBarColor = Color(0xFFFF7043)
    val OtherSportBarColor = Color(0xFF26A69A)

    // Warm Heatmap "Hot" Sequential Palette (REQ-MAP-057.2, ATT-4933)
    val HeatmapHotYellow = Color(0xFFFFF176)
    val HeatmapHotOrange = Color(0xFFFF9800)
    val HeatmapHotRed = Color(0xFFE53935)
    val HeatmapHotDarkRed = Color(0xFF880E4F)

    // MMP Power-Duration Density Heatmap & P50 Median Tokens (REQ-REV-024, ATT-9819; reused by ATT-9821)
    // Calibrated across Light (#FFFFFF), Dark (#1C2028), and AMOLED (#000000) surfaces so the density
    // cloud harmonizes cleanly beneath the Primary Blue MMP max curve and Gold PR markers.
    val MmpDensityLowLight = Color(0xFF0284C7)      // Sky 600 (soft low-density base on Light)
    val MmpDensityMidLight = Color(0xFF0D9488)      // Teal 600 (mid-density pedaling band on Light)
    val MmpDensityHighLight = Color(0xFFEA580C)     // Vivid Warm Orange 600 (peak modal cluster on Light)
    val MmpMedianStrokeLight = Color(0xFF0F766E)    // Deep Teal 700 (5.4:1 WCAG AA contrast on White)

    val MmpDensityLowDark = Color(0xFF0E7490)       // Deep Cyan 700 (subtle low-density base on Dark/AMOLED)
    val MmpDensityMidDark = Color(0xFF22D3EE)       // Luminous Cyan 400 (mid-density cluster on Dark/AMOLED)
    val MmpDensityHighDark = Color(0xFFFBBF24)      // Warm Glowing Amber 400 (peak modal cluster on Dark/AMOLED)
    val MmpMedianStrokeDark = Color(0xFF5EEAD4)     // Bright Mint-Teal 300 (>11:1 contrast on Dark/AMOLED)

    /**
     * Theme-aware color ramp & stroke tokens for the shared 2D MMP Power-Duration Density Heatmap
     * and P50 Median curve (`REQ-REV-024`, `ATT-9819`, reused by `ATT-9821`).
     */
    data class MmpDensityPalette(
        val lowColor: Color,
        val midColor: Color,
        val highColor: Color,
        val medianStrokeColor: Color,
        val maxAlpha: Float
    )

    /**
     * Resolves the theme-appropriate [MmpDensityPalette] for Light vs. Dark/AMOLED surfaces.
     */
    fun resolveMmpDensityRamp(isDarkTheme: Boolean): MmpDensityPalette = if (isDarkTheme) {
        MmpDensityPalette(
            lowColor = MmpDensityLowDark,
            midColor = MmpDensityMidDark,
            highColor = MmpDensityHighDark,
            medianStrokeColor = MmpMedianStrokeDark,
            maxAlpha = 0.86f
        )
    } else {
        MmpDensityPalette(
            lowColor = MmpDensityLowLight,
            midColor = MmpDensityMidLight,
            highColor = MmpDensityHighLight,
            medianStrokeColor = MmpMedianStrokeLight,
            maxAlpha = 0.74f
        )
    }

    /**
     * Maps a normalized density intensity in `[0f, 1f]` onto a perceptually smooth RGBA color
     * using [resolveMmpDensityRamp] (`0f` -> fully transparent; `1f` -> modal peak highlight).
     */
    fun sampleMmpDensityColor(intensity: Float, isDarkTheme: Boolean): Color {
        if (!intensity.isFinite() || intensity <= 0.015f) return Color.Transparent
        val t = intensity.coerceIn(0f, 1f)
        val palette = resolveMmpDensityRamp(isDarkTheme)
        val base = if (t < 0.55f) {
            val localT = (t / 0.55f).coerceIn(0f, 1f)
            androidx.compose.ui.graphics.lerp(palette.lowColor, palette.midColor, localT)
        } else {
            val localT = ((t - 0.55f) / 0.45f).coerceIn(0f, 1f)
            androidx.compose.ui.graphics.lerp(palette.midColor, palette.highColor, localT)
        }
        // Smooth power curve on alpha so sparse tails fade cleanly without muddying gridlines
        val alpha = (Math.pow(t.toDouble(), 0.78).toFloat() * palette.maxAlpha).coerceIn(0f, palette.maxAlpha)
        return base.copy(alpha = alpha)
    }

    // Supporter Launcher Icon Preview Surface (REQ-UI-445, ATT-1406, ATT-5372)
    val SupporterIconPreviewContainer = Color(0xFFF1F5F9)

    // Cluster Variant Sub-Corridor Palette (REQ-SET-096.3, ATT-5900)
    val ClusterVariantBlue = Color(0xFF2196F3)       // Primary: Royal Blue
    val ClusterVariantOrange = Color(0xFFFF9800)     // Variant 2: Vibrant Amber / Orange
    val ClusterVariantGreen = Color(0xFF4CAF50)      // Variant 3: Vibrant Green
    val ClusterVariantPurple = Color(0xFF9C27B0)     // Variant 4: Vibrant Purple
    val ClusterVariantPink = Color(0xFFE91E63)       // Variant 5: Vibrant Pink
    val ClusterVariantCyan = Color(0xFF00BCD4)       // Variant 6: Vibrant Cyan
    val ClusterVariantDeepOrange = Color(0xFFFF5722) // Variant 7: Deep Orange
    val ClusterVariantBrown = Color(0xFF795548)      // Variant 8: Brown

    val ClusterVariantPalette = listOf(
        ClusterVariantBlue,
        ClusterVariantOrange,
        ClusterVariantGreen,
        ClusterVariantPurple,
        ClusterVariantPink,
        ClusterVariantCyan,
        ClusterVariantDeepOrange,
        ClusterVariantBrown
    )

    // Rearview Radar Threat Tokens (REQ-TRK-062.2, ATT-5085, REQ-RAD-006, ATT-8735)
    val RadarClearGreen = Color(0xFF2E7D32)
    val RadarThreatAmber = Color(0xFFFF8F00)
    val RadarThreatRed = Color(0xFFD32F2F)
    val RadarClosePassBrown = Color(0xFF6D4C41)           // Rich Warm Brown 600 for V2 close-pass map markers (7.5:1 on white halo)
    val RadarMapIconOutlineLight = Color(0xFFFFFFFF)      // Opaque crisp white silhouette halo for light/dark map tiles
    val RadarMapIconOutlineDark = Color(0xCC121417)       // Subtle outer dark contrast hairline on bright light-mode roads
    val RadarDisconnectedAmber = Color(0xFFE65100)
    val RadarRailTrack = Color(0x33000000)
    val RadarRailTrackBorder = Color(0x22FFFFFF)
    val RadarRailTargetBorder = Color(0xFFFFFFFF) // Crisp white ring around threat dot on edge rail (REQ-UI-2810.4)

    // Full-Screen Radar Vehicle Marker Tokens (REQ-TRK-089.2, ATT-8733, REQ-TRK-098.2, ATT-8959, ATT-10689)
    val RadarFullScreenMarkerScrim = Color(0xE0121417)
    val RadarFullScreenMarkerInnerBorder = Color(0xF2FFFFFF)
    val RadarFullScreenApproachingContent = Color(0xFF1A1200)
    val RadarFullScreenFastContent = Color(0xFFFFFFFF)
    val RadarFullScreenMapBackdrop = Color(0xFFE8EFE2)
    val RadarFullScreenMapPark = Color(0xFFD0E3C4)
    val RadarFullScreenMapRoad = Color(0xFFFFFFFF)
    val RadarTopDownWindshield = Color(0xFF1A222B)
    val RadarTopDownTire = Color(0xFF141619)
    val RadarTopDownHeadlight = Color(0xFFFFF9C4)
    val RadarTopDownTaillight = Color(0xFFFF1744)
    val RadarTopDownRoofHighlight = Color(0x38FFFFFF)
    val RadarTopDownTrailerRib = Color(0x30000000)

    // Dark/AMOLED Neon Wireframe & Night/Tunnel Headlight Beam Tokens (REQ-TRK-098.2, ATT-10692)
    val RadarNeonAmber = Color(0xFFFFB703)
    val RadarNeonRed = Color(0xFFFF2A4B)
    val RadarNeonHeadlightCore = Color(0xFFFFFBE6)
    val RadarNeonHeadlightBeamStart = Color(0xD9FFF8C5)
    val RadarNeonHeadlightBeamMid = Color(0x52FFE899)
    val RadarNeonHeadlightBeamEnd = Color(0x00FFF8C5)
    val RadarNeonTaillight = Color(0xFFFF1744)
    val RadarNeonTireDark = Color(0xCC0D1117)

    // Opt-In Retro 8-Bit Pixel-Art Vehicle Tokens (REQ-TRK-098.3, ATT-10692)
    val RadarRetroOutlineLight = Color(0xFF141619)
    val RadarRetroOutlineDark = Color(0xFFF4F7FA)
    val RadarRetroAmberDark = Color(0xFFC76B00)
    val RadarRetroAmberHighlight = Color(0xFFFFD54F)
    val RadarRetroRedDark = Color(0xFF8E001A)
    val RadarRetroRedHighlight = Color(0xFFFF6E7F)
    val RadarRetroGlass = Color(0xFF1E293B)
    val RadarRetroGlassGleam = Color(0xFFE2F1FF)
    val RadarRetroTire = Color(0xFF111317)

    // Traffic-Light Standstill Dimmed Stopped Vehicle Tokens (REQ-TRK-110.4, ATT-10894)
    val RadarStandstillGrayLight = Color(0xFF64748B)      // Cool Slate-500 for Light mode dimmed stopped markers
    val RadarStandstillGrayDark = Color(0xFF94A3B8)       // Cool Slate-400 for Dark/AMOLED dimmed stopped markers
    val RadarStandstillDarkShade = Color(0xFF475569)      // Desaturated Slate-600 shade for Retro 8-bit bevels
    val RadarStandstillHighlight = Color(0xFFCBD5E1)      // Desaturated Slate-300 highlight for Retro 8-bit roof/hood
    val RadarStandstillHeadlight = Color(0xFFE2E8F0)      // Muted neutral gray lamp for stopped vehicle headlights
    val RadarStandstillTaillight = Color(0xFF94A3B8)      // Muted neutral gray lamp (non-red) for stopped taillights

    /**
     * Resolves the authoritative threat color token for a given [ThreatLevel] (REQ-TRK-062.2).
     */
    fun getRadarThreatColor(threatLevel: ThreatLevel): Color = when (threatLevel) {
        ThreatLevel.NONE -> RadarClearGreen
        ThreatLevel.APPROACHING -> RadarThreatAmber
        ThreatLevel.FAST_APPROACHING -> RadarThreatRed
    }

    // Morning HRV Readiness & Guided Measurement Palette (REQ-PER-032, ATT-3556, ATT-6719)
    val ReadinessOptimal = Color(0xFF2E7D32)
    val ReadinessFatigued = Color(0xFFC62828)
    val ReadinessElevated = Color(0xFF1565C0)
    val ReadinessCalibrating = Color(0xFF6A1B9A)
    val ReadinessOnStatus = Color(0xFFFFFFFF)
    val HeartRateRed = Color(0xFFE53935)
    val ArtifactWarningContainer = Color(0xFFFFF3E0)
    val ArtifactWarningBorder = Color(0xFFFFB74D)
    val ArtifactWarningTitle = Color(0xFFE65100)
    val ArtifactWarningDesc = Color(0xFFBF360C)
    val HrvQualityHigh = Color(0xFF2E7D32)
    val HrvQualityModerate = Color(0xFFF57F17)
    val HrvHeartRateRed = Color(0xFFD32F2F)
    // Morning Resting HR overlay accents (REQ-HRV-057; non-zone red tokens)
    val HrvRestingHrAccentLight = Color(0xFFE51919) // Crisp Red (>= 4.5:1 Light)
    val HrvRestingHrAccentDark = Color(0xFFFF3B30)  // Vivid Red (>= 5.2:1 Dark/AMOLED)
    val HrvSuccessGreen = Color(0xFF2E7D32)
    val HrvStabilizationLight = Color(0xFF00796B) // Teal 700 — calm stabilization progress segment (ATT-10096)
    val HrvStabilizationDark = Color(0xFF4DB6AC)  // Teal 300 — stabilization segment on Dark/AMOLED (ATT-10096)
    val HrvProgressTrackLight = Color(0xFFE2E8F0) // Slate 200 — visible track on Light cards (ATT-10096)
    val HrvProgressTrackDark = Color(0xFF2C3440)  // Slate 800 — visible track on Dark/AMOLED cards (ATT-10096)

    // Longitudinal Chart Weekend Shading Tokens (REQ-HRV-057, ATT-10072)
    // Neutral cool-slate vertical weekend bands calibrated for Light (#FFFFFF), Dark (#0E0E10),
    // and AMOLED (#000000) surfaces so Sat–Sun columns read effortlessly behind SWC & curves.
    val ChartWeekendBandLight = Color(0xFF64748B) // Slate 500 base
    val ChartWeekendBandDark = Color(0xFF94A3B8)  // Slate 400 base

    private const val WEEKEND_BAND_ALPHA_LIGHT = 0.08f
    private const val WEEKEND_BAND_ALPHA_DARK = 0.10f
    private const val WEEKEND_BAND_ALPHA_AMOLED = 0.12f

    /**
     * Resolves the subtle theme-aware weekend background band fill color for longitudinal
     * time-series charts across Light, Dark, and AMOLED surfaces (`REQ-HRV-057`, `ATT-10072`).
     */
    fun resolveChartWeekendBandColor(colorScheme: ColorScheme): Color {
        val isDark = relativeLuminance(colorScheme.surface) < JOURNEY_DARK_LUMINANCE_THRESHOLD
        val isAmoled = isDark && relativeLuminance(colorScheme.background) < JOURNEY_AMOLED_LUMINANCE_THRESHOLD
        return when {
            isAmoled -> ChartWeekendBandDark.copy(alpha = WEEKEND_BAND_ALPHA_AMOLED)
            isDark -> ChartWeekendBandDark.copy(alpha = WEEKEND_BAND_ALPHA_DARK)
            else -> ChartWeekendBandLight.copy(alpha = WEEKEND_BAND_ALPHA_LIGHT)
        }
    }

    // My Sporting Journey Shared Data-Viz & Athlete Passport Surface Tokens (REQ-SPT-005..008, ATT-10076)
    val VaultBiologicalRed = Color(0xFFF43F5E)
    val VaultCircadianSky = Color(0xFF0EA5E9)
    val VaultExplorerEmerald = Color(0xFF10B981)
    val VaultPassportBgStart = Color(0xFF0F172A)
    val VaultPassportBgEnd = Color(0xFF1E293B)
    val VaultPassportOnBg = Color(0xFFFFFFFF)
    val JourneyPassportAccent = Color(0xFF60A5FA)          // Luminous Cobalt-Sky (7.02:1 AAA on #0F172A)
    val JourneyPassportBorder = Color(0xFF2B4C7E)          // Crisp Cobalt-Steel border on dark slate
    val JourneyPassportButtonContainer = LightPrimary      // Signature aTrainingTracker Royal Blue (#1464F4)
    val JourneyPassportButtonContent = Color(0xFFFFFFFF)   // Pure White on Royal Blue (5.05:1 WCAG AA)

    // Editorial Sporting Journey aTrainingTracker Blue Brand Palette (REQ-SPT-005, REQ-SPT-006, ATT-10076)
    // Calibrated from LightPrimary (#1464F4) & DarkPrimary (#A6C8FF) for WCAG AA/AAA contrast across
    // Light, Dark, and AMOLED themes with zero Strava-like orange brand accents and zero muddy alpha washes.
    private val JourneyLightAccent = LightPrimary                  // #1464F4 (5.05:1 White / 4.83:1 #F8FAFC)
    private val JourneyLightAccentContainer = Color(0xFFDCEBFF)    // Crisp Ice-Royal Blue container
    private val JourneyLightOnAccentContainer = Color(0xFF0A2E6E)  // Deep Royal Navy (10.66:1 AAA on #DCEBFF)
    private val JourneyLightHeroSurface = Color(0xFFFFFFFF)
    private val JourneyLightStatSurface = Color(0xFFF8FAFC)
    private val JourneyLightCardSurface = Color(0xFFF8FAFC)
    private val JourneyLightBorder = Color(0xFFE2E8F0)
    private val JourneyLightTrack = Color(0xFFE2E8F0)
    private val JourneyLightBioRed = Color(0xFFBE123C)             // Crimson-Rose 700 (6.29:1 White)
    private val JourneyLightPowerViolet = Color(0xFF6D28D9)        // Electric Violet 700 (7.10:1 AAA White, non-orange)
    private val JourneyLightCircadianSky = Color(0xFF0E7490)       // Deep Cyan-Teal 700 (5.36:1 White)
    private val JourneyLightExplorerEmerald = Color(0xFF047857)    // Emerald 700 (5.48:1 White)

    private val JourneyDarkAccent = Color(0xFF60A5FA)              // Luminous Cobalt-Sky (6.15:1 Dark / 7.44:1 AMOLED)
    private val JourneyDarkAccentContainer = Color(0xFF132B54)     // Deep Cobalt Navy container
    private val JourneyDarkOnAccentContainer = Color(0xFFDBEAFE)   // Crisp Ice-Blue ink (11.47:1 AAA on #132B54)
    private val JourneyDarkHeroSurface = Color(0xFF1E242B)
    private val JourneyDarkStatSurface = Color(0xFF161B22)
    private val JourneyDarkCardSurface = Color(0xFF1B2027)
    private val JourneyDarkBorder = Color(0xFF303843)
    private val JourneyDarkTrack = Color(0xFF2C3440)
    private val JourneyDarkBioRed = Color(0xFFFB7185)              // Luminous Rose 400 (6.06:1 Dark / 7.33:1 AMOLED)
    private val JourneyDarkPowerViolet = Color(0xFFA78BFA)         // Luminous Violet 400 (5.75:1 Dark / 6.95:1 AMOLED)
    private val JourneyDarkCircadianCyan = Color(0xFF22D3EE)       // Crisp Cyan 400 (9.20:1 Dark / 11.10:1 AMOLED)

    private val JourneyAmoledHeroSurface = Color(0xFF0E1116)
    private val JourneyAmoledStatSurface = Color(0xFF07090C)
    private val JourneyAmoledCardSurface = Color(0xFF0B0E13)
    private val JourneyAmoledBorder = Color(0xFF262B33)
    private val JourneyAmoledTrack = Color(0xFF1F242C)

    private const val JOURNEY_DARK_LUMINANCE_THRESHOLD = 0.5
    private const val JOURNEY_AMOLED_LUMINANCE_THRESHOLD = 0.002

    /**
     * Theme-aware aTrainingTracker Blue editorial palette for My Sporting Journey (`REQ-SPT-005`, `ATT-10076`).
     */
    data class SportingJourneyPalette(
        val accent: Color,
        val accentContainer: Color,
        val onAccentContainer: Color,
        val heroSurface: Color,
        val statSurface: Color,
        val cardSurface: Color,
        val cardBorder: Color,
        val progressTrack: Color,
        val biologicalAccent: Color,
        val powerAccent: Color,
        val circadianAccent: Color,
        val explorerAccent: Color
    )

    /**
     * Resolves [SportingJourneyPalette] from [colorScheme] so Light, Dark, and AMOLED themes
     * render crisp, high-contrast aTrainingTracker Blue surfaces without muddy translucent washes.
     */
    fun resolveSportingJourneyPalette(colorScheme: ColorScheme): SportingJourneyPalette {
        val isDark = relativeLuminance(colorScheme.surface) < JOURNEY_DARK_LUMINANCE_THRESHOLD
        val isAmoled = isDark && relativeLuminance(colorScheme.background) < JOURNEY_AMOLED_LUMINANCE_THRESHOLD
        return when {
            isAmoled -> SportingJourneyPalette(
                accent = JourneyDarkAccent,
                accentContainer = JourneyDarkAccentContainer,
                onAccentContainer = JourneyDarkOnAccentContainer,
                heroSurface = JourneyAmoledHeroSurface,
                statSurface = JourneyAmoledStatSurface,
                cardSurface = JourneyAmoledCardSurface,
                cardBorder = JourneyAmoledBorder,
                progressTrack = JourneyAmoledTrack,
                biologicalAccent = JourneyDarkBioRed,
                powerAccent = JourneyDarkPowerViolet,
                circadianAccent = JourneyDarkCircadianCyan,
                explorerAccent = VaultExplorerEmerald
            )
            isDark -> SportingJourneyPalette(
                accent = JourneyDarkAccent,
                accentContainer = JourneyDarkAccentContainer,
                onAccentContainer = JourneyDarkOnAccentContainer,
                heroSurface = JourneyDarkHeroSurface,
                statSurface = JourneyDarkStatSurface,
                cardSurface = JourneyDarkCardSurface,
                cardBorder = JourneyDarkBorder,
                progressTrack = JourneyDarkTrack,
                biologicalAccent = JourneyDarkBioRed,
                powerAccent = JourneyDarkPowerViolet,
                circadianAccent = JourneyDarkCircadianCyan,
                explorerAccent = VaultExplorerEmerald
            )
            else -> SportingJourneyPalette(
                accent = JourneyLightAccent,
                accentContainer = JourneyLightAccentContainer,
                onAccentContainer = JourneyLightOnAccentContainer,
                heroSurface = JourneyLightHeroSurface,
                statSurface = JourneyLightStatSurface,
                cardSurface = JourneyLightCardSurface,
                cardBorder = JourneyLightBorder,
                progressTrack = JourneyLightTrack,
                biologicalAccent = JourneyLightBioRed,
                powerAccent = JourneyLightPowerViolet,
                circadianAccent = JourneyLightCircadianSky,
                explorerAccent = JourneyLightExplorerEmerald
            )
        }
    }

    // Phone Carriage & Activity Timeline Palette (ATT-8916, L in [0.196, 0.233] -> >=3.2:1 UI contrast on Light/Dark/AMOLED)
    val CarriageBikeHandlebar = Color(0xFF0284C7)
    val CarriageBikeJerseyBack = Color(0xFF6B6FF5)
    val CarriageBikeFrontPocket = Color(0xFF0D9488)
    val CarriageRunWaistHip = Color(0xFFC96A05)
    val CarriageRunBicepArm = Color(0xFFEC3B5B)
    val CarriageRunHandheld = Color(0xFFA855F7)
    val CarriageWalkingTransition = Color(0xFF159947)
    val CarriageStationary = Color(0xFF6B7C93)
    val CarriageUnknown = Color(0xFF827B75)

    // Special Distinction: Epic Workout Badge & Tile Tokens (REQ-REV-018, ATT-9022)
    // Calibrated for WCAG AAA text contrast (> 9:1) on Light, Dark, and AMOLED surfaces,
    // clearly distinguished from Race's Royal Blue tertiaryContainer accent.
    val EpicContainerLight = Color(0xFFFFF3CD)
    val EpicOnContainerLight = Color(0xFF4E3000)
    val EpicAccentLight = Color(0xFFB45309)
    val EpicContainerDark = Color(0xFF422A00)
    val EpicOnContainerDark = Color(0xFFFFE082)
    val EpicAccentDark = Color(0xFFF59E0B)

    /**
     * Theme-aware color triple for the prominent `Epic` workout badge and Special Distinction
     * classification tile (`REQ-REV-018.1`, `REQ-REV-018.2`, `ATT-9022`).
     */
    data class EpicBadgeColors(
        val container: Color,
        val onContainer: Color,
        val accent: Color
    )

    /**
     * Pure theme-aware resolver for [EpicBadgeColors] supporting Light, Dark, and AMOLED surfaces.
     */
    fun resolveEpicBadgeColors(isDark: Boolean): EpicBadgeColors = if (isDark) {
        EpicBadgeColors(
            container = EpicContainerDark,
            onContainer = EpicOnContainerDark,
            accent = EpicAccentDark
        )
    } else {
        EpicBadgeColors(
            container = EpicContainerLight,
            onContainer = EpicOnContainerLight,
            accent = EpicAccentLight
        )
    }

    /**
     * Composable convenience returning [EpicBadgeColors] derived from the active [MaterialTheme.colorScheme]
     * surface luminance (works seamlessly across Light, Dark, and AMOLED themes).
     */
    @Composable
    fun epicBadgeColors(): EpicBadgeColors {
        val isDark = relativeLuminance(MaterialTheme.colorScheme.surface) < 0.5
        return resolveEpicBadgeColors(isDark)
    }

    // Race Podium (#1 Gold, #2 Silver, #3 Bronze) Badge Tokens (REQ-REV-019.5, ATT-9843)
    // Calibrated for WCAG AAA text contrast on Light, Dark, and AMOLED surfaces.
    val PodiumSilverContainerLight = Color(0xFFE8EDF3)
    val PodiumSilverOnContainerLight = Color(0xFF2B3645)
    val PodiumSilverAccentLight = Color(0xFF5B6B7F)
    val PodiumSilverContainerDark = Color(0xFF252C36)
    val PodiumSilverOnContainerDark = Color(0xFFE2E8F0)
    val PodiumSilverAccentDark = Color(0xFFB0BEC5)

    val PodiumBronzeContainerLight = Color(0xFFFBECE4)
    val PodiumBronzeOnContainerLight = Color(0xFF5D2D0E)
    val PodiumBronzeAccentLight = Color(0xFFA65117)
    val PodiumBronzeContainerDark = Color(0xFF382114)
    val PodiumBronzeOnContainerDark = Color(0xFFFBD3B5)
    val PodiumBronzeAccentDark = Color(0xFFDF8B4F)

    /**
     * Theme-aware color triple for celebratory `#1–#3` race podium badges (`REQ-REV-019.5`, `ATT-9843`).
     */
    data class PodiumBadgeColors(
        val container: Color,
        val onContainer: Color,
        val accent: Color
    )

    private const val PODIUM_PLACE_FIRST = 1
    private const val PODIUM_PLACE_SECOND = 2
    private const val PODIUM_PLACE_THIRD = 3
    private const val DARK_SURFACE_LUMINANCE_THRESHOLD = 0.5

    /**
     * Pure theme-aware resolver for `#1` (Gold), `#2` (Silver), and `#3` (Bronze) podium badges
     * supporting Light, Dark, and AMOLED surfaces. Returns `null` for non-podium placements.
     */
    fun resolvePodiumBadgeColors(place: Int, isDark: Boolean): PodiumBadgeColors? = when (place) {
        PODIUM_PLACE_FIRST -> {
            val gold = resolveEpicBadgeColors(isDark)
            PodiumBadgeColors(gold.container, gold.onContainer, gold.accent)
        }
        PODIUM_PLACE_SECOND -> if (isDark) {
            PodiumBadgeColors(PodiumSilverContainerDark, PodiumSilverOnContainerDark, PodiumSilverAccentDark)
        } else {
            PodiumBadgeColors(PodiumSilverContainerLight, PodiumSilverOnContainerLight, PodiumSilverAccentLight)
        }
        PODIUM_PLACE_THIRD -> if (isDark) {
            PodiumBadgeColors(PodiumBronzeContainerDark, PodiumBronzeOnContainerDark, PodiumBronzeAccentDark)
        } else {
            PodiumBadgeColors(PodiumBronzeContainerLight, PodiumBronzeOnContainerLight, PodiumBronzeAccentLight)
        }
        else -> null
    }

    /**
     * Composable convenience returning [PodiumBadgeColors] for `#1–#3` placements derived from the
     * active [MaterialTheme.colorScheme] surface luminance (Light, Dark, and AMOLED parity).
     */
    @Composable
    fun podiumBadgeColors(place: Int): PodiumBadgeColors? {
        val isDark = relativeLuminance(MaterialTheme.colorScheme.surface) < DARK_SURFACE_LUMINANCE_THRESHOLD
        return resolvePodiumBadgeColors(place = place, isDark = isDark)
    }

    // Morning Wellness 3-Lane Trend Palette (REQ-HRV-056, ATT-9952)
    // Calibrated for WCAG 2.1 non-text contrast (>= 3.0:1) across Light, Dark, and AMOLED surfaces.
    val WellnessSleepBarLight = Color(0xFF2563EB)          // Royal Indigo-Blue 600
    val WellnessSleepBarDark = Color(0xFF60A5FA)           // Luminous Sky-Blue 400
    val WellnessSleepTargetLight = Color(0xFF475569)       // Slate 600 dashed 7.5h guide
    val WellnessSleepTargetDark = Color(0xFF94A3B8)        // Slate 400 dashed 7.5h guide
    val WellnessSleepQualityLight = Color(0xFF0D9488)      // Teal 600
    val WellnessSleepQualityDark = Color(0xFF2DD4BF)       // Teal 400
    val WellnessMorningFeelingLight = Color(0xFF2E7D32)    // Forest Green 800
    val WellnessMorningFeelingDark = Color(0xFF4ADE80)     // Emerald 400
    val WellnessSorenessLight = Color(0xFFD97706)          // Rich Amber 600
    val WellnessSorenessDark = Color(0xFFFBBF24)           // Amber 400
    val WellnessAlcoholMildLight = Color(0xFFEAB308)       // Amber-Gold 500 (1 portion / legacy)
    val WellnessAlcoholMildDark = Color(0xFFFACC15)        // Yellow 400
    val WellnessAlcoholMildOnColor = Color(0xFF1F1700)     // Deep Espresso text on amber-gold
    val WellnessAlcoholModerateLight = Color(0xFFEA580C)   // Vivid Orange 600 (2 portions)
    val WellnessAlcoholModerateDark = Color(0xFFFB923C)    // Orange 400
    val WellnessAlcoholHighLight = Color(0xFFDC2626)       // Crimson Red 600 (3–4+ portions)
    val WellnessAlcoholHighDark = Color(0xFFF87171)        // Red 400
    val WellnessAlcoholDarkOnColor = Color(0xFFFFFFFF)     // High-contrast white text on orange/red
    val WellnessAlcoholLightOnDark = Color(0xFF1A0900)     // High-contrast ink on bright dark-mode pills
    val WellnessTagSickLight = Color(0xFFBE185D)           // Rose 700
    val WellnessTagSickDark = Color(0xFFF472B6)            // Pink 400
    val WellnessTagInjuredLight = Color(0xFFC2410C)        // Orange 700 (REQ-HRV-060.4)
    val WellnessTagInjuredDark = Color(0xFFFDBA74)         // Orange 300 (REQ-HRV-060.4)
    val WellnessTagTravelLight = Color(0xFF0284C7)         // Sky 600
    val WellnessTagTravelDark = Color(0xFF38BDF8)          // Sky 400
    val WellnessTagRestLight = Color(0xFF7C3AED)           // Violet 600
    val WellnessTagRestDark = Color(0xFFA78BFA)            // Violet 400

    /**
     * Theme-aware color tokens for the 3-lane Morning Wellness chart (`REQ-HRV-056`, `ATT-9952`).
     */
    data class WellnessChartPalette(
        val sleepBar: Color,
        val sleepTargetLine: Color,
        val sleepQuality: Color,
        val morningFeeling: Color,
        val muscleSoreness: Color,
        val alcoholMild: Color,
        val alcoholMildText: Color,
        val alcoholModerate: Color,
        val alcoholModerateText: Color,
        val alcoholHigh: Color,
        val alcoholHighText: Color,
        val tagSick: Color,
        val tagInjured: Color,
        val tagTravel: Color,
        val tagRest: Color
    )

    /**
     * Resolves the theme-appropriate [WellnessChartPalette] for Light vs. Dark/AMOLED surfaces.
     */
    fun resolveWellnessPalette(isDarkTheme: Boolean): WellnessChartPalette = if (isDarkTheme) {
        WellnessChartPalette(
            sleepBar = WellnessSleepBarDark,
            sleepTargetLine = WellnessSleepTargetDark,
            sleepQuality = WellnessSleepQualityDark,
            morningFeeling = WellnessMorningFeelingDark,
            muscleSoreness = WellnessSorenessDark,
            alcoholMild = WellnessAlcoholMildDark,
            alcoholMildText = WellnessAlcoholMildOnColor,
            alcoholModerate = WellnessAlcoholModerateDark,
            alcoholModerateText = WellnessAlcoholLightOnDark,
            alcoholHigh = WellnessAlcoholHighDark,
            alcoholHighText = WellnessAlcoholLightOnDark,
            tagSick = WellnessTagSickDark,
            tagInjured = WellnessTagInjuredDark,
            tagTravel = WellnessTagTravelDark,
            tagRest = WellnessTagRestDark
        )
    } else {
        WellnessChartPalette(
            sleepBar = WellnessSleepBarLight,
            sleepTargetLine = WellnessSleepTargetLight,
            sleepQuality = WellnessSleepQualityLight,
            morningFeeling = WellnessMorningFeelingLight,
            muscleSoreness = WellnessSorenessLight,
            alcoholMild = WellnessAlcoholMildLight,
            alcoholMildText = WellnessAlcoholMildOnColor,
            alcoholModerate = WellnessAlcoholModerateLight,
            alcoholModerateText = WellnessAlcoholDarkOnColor,
            alcoholHigh = WellnessAlcoholHighLight,
            alcoholHighText = WellnessAlcoholDarkOnColor,
            tagSick = WellnessTagSickLight,
            tagInjured = WellnessTagInjuredLight,
            tagTravel = WellnessTagTravelLight,
            tagRest = WellnessTagRestLight
        )
    }

    // Wheel Circumference & iTPMS History Chart Series Palette (REQ-SEN-038.4, ATT-9951)
    // Calibrated for WCAG 2.1 AA contrast (>= 4.5:1) across Light (#FFFFFF & #F0F1F6), Dark (#16161A),
    // and AMOLED (#000000) surfaces with colorblind-safe Blue vs. Warm Orange separation.
    val TpmsFrontWheelLight = Color(0xFF1565C0)        // Royal Blue 800 (5.75:1 on White)
    val TpmsRearWheelLight = Color(0xFFBF360C)         // Deep Orange 900 (5.60:1 on White, 4.97:1 on Light card)
    val TpmsUnspecifiedWheelLight = Color(0xFF00796B)  // Deep Teal 700 (5.32:1 on White, 4.72:1 on Light card)

    val TpmsFrontWheelDark = Color(0xFF64B5F6)         // Sky Blue 300 (8.15:1 Dark, 9.48:1 AMOLED)
    val TpmsRearWheelDark = Color(0xFFFF8A65)          // Coral-Orange 300 (7.80:1 Dark, 9.08:1 AMOLED)
    val TpmsUnspecifiedWheelDark = Color(0xFF4DB6AC)   // Luminous Teal 300 (7.39:1 Dark, 8.60:1 AMOLED)

    /**
     * Theme-aware color triple for Front, Rear, and optional Unspecified series in
     * `WheelCircumferenceHistoryChart` (`REQ-SEN-038.4`, `ATT-9951`).
     */
    data class WheelCircumferenceChartPalette(
        val front: Color,
        val rear: Color,
        val unspecified: Color
    )

    /**
     * Pure theme-aware resolver for [WheelCircumferenceChartPalette] supporting Light, Dark, and AMOLED surfaces.
     */
    fun resolveWheelCircumferenceChartPalette(isDarkTheme: Boolean): WheelCircumferenceChartPalette =
        if (isDarkTheme) {
            WheelCircumferenceChartPalette(
                front = TpmsFrontWheelDark,
                rear = TpmsRearWheelDark,
                unspecified = TpmsUnspecifiedWheelDark
            )
        } else {
            WheelCircumferenceChartPalette(
                front = TpmsFrontWheelLight,
                rear = TpmsRearWheelLight,
                unspecified = TpmsUnspecifiedWheelLight
            )
        }

    /**
     * Composable convenience returning [WheelCircumferenceChartPalette] derived from the active
     * [MaterialTheme.colorScheme] via [TelemetryGraphColor.isDarkSurface] (Light, Dark, and AMOLED parity).
     */
    @Composable
    fun wheelCircumferenceChartPalette(): WheelCircumferenceChartPalette =
        resolveWheelCircumferenceChartPalette(
            isDarkTheme = TelemetryGraphColor.isDarkSurface(MaterialTheme.colorScheme)
        )

    /**
     * Theme-aware color tokens for `FootPodCalibrationHistoryChart` (`REQ-SEN-044.5`, `ATT-10477`).
     * Reuses WCAG-calibrated Light/Dark/AMOLED tokens for trajectory line, source markers, and
     * the dashed `1.000` baseline reference line.
     */
    data class FootPodCalibrationChartPalette(
        val seriesLine: Color,
        val onlinePoint: Color,
        val postWorkoutPoint: Color,
        val manualPoint: Color,
        val baselineReference: Color
    )

    val FootPodBaselineLight = Color(0xFF546E7A)       // Blue Grey 600 (5.36:1 on White)
    val FootPodBaselineDark = Color(0xFFB0BEC5)        // Blue Grey 200 (9.62:1 Dark / 11.2:1 AMOLED)

    fun resolveFootPodCalibrationChartPalette(isDarkTheme: Boolean): FootPodCalibrationChartPalette =
        if (isDarkTheme) {
            FootPodCalibrationChartPalette(
                seriesLine = TpmsFrontWheelDark,
                onlinePoint = TpmsUnspecifiedWheelDark,
                postWorkoutPoint = TpmsFrontWheelDark,
                manualPoint = TpmsRearWheelDark,
                baselineReference = FootPodBaselineDark
            )
        } else {
            FootPodCalibrationChartPalette(
                seriesLine = TpmsFrontWheelLight,
                onlinePoint = TpmsUnspecifiedWheelLight,
                postWorkoutPoint = TpmsFrontWheelLight,
                manualPoint = TpmsRearWheelLight,
                baselineReference = FootPodBaselineLight
            )
        }

    @Composable
    fun footPodCalibrationChartPalette(): FootPodCalibrationChartPalette =
        resolveFootPodCalibrationChartPalette(
            isDarkTheme = TelemetryGraphColor.isDarkSurface(MaterialTheme.colorScheme)
        )

    fun getCarriageModeColor(
        mode: com.atrainingtracker.banalservice.odometry.PhoneCarriageMode
    ): Color = when (mode) {
        com.atrainingtracker.banalservice.odometry.PhoneCarriageMode.BIKE_HANDLEBAR -> CarriageBikeHandlebar
        com.atrainingtracker.banalservice.odometry.PhoneCarriageMode.BIKE_JERSEY_BACK -> CarriageBikeJerseyBack
        com.atrainingtracker.banalservice.odometry.PhoneCarriageMode.BIKE_FRONT_POCKET -> CarriageBikeFrontPocket
        com.atrainingtracker.banalservice.odometry.PhoneCarriageMode.RUN_WAIST_HIP -> CarriageRunWaistHip
        com.atrainingtracker.banalservice.odometry.PhoneCarriageMode.RUN_BICEP_ARM -> CarriageRunBicepArm
        com.atrainingtracker.banalservice.odometry.PhoneCarriageMode.RUN_HANDHELD -> CarriageRunHandheld
        com.atrainingtracker.banalservice.odometry.PhoneCarriageMode.WALKING_TRANSITION -> CarriageWalkingTransition
        com.atrainingtracker.banalservice.odometry.PhoneCarriageMode.STATIONARY -> CarriageStationary
        com.atrainingtracker.banalservice.odometry.PhoneCarriageMode.UNKNOWN -> CarriageUnknown
    }

    // Running Dynamics 5-Tier Physiological Form Reference Band Palette (REQ-REV-025, ATT-9969, ATT-10013)
    // Lower VO (< 6.5 cm) & lower GCT (< 210 ms) map to Band 1 (Superior Purple) through Band 5 (High Red).
    // Calibrated for WCAG 2.1 AA non-text contrast (>= 3.0:1) for zone-colored curves, scrub markers,
    // marginal histograms, and warm golden amber-orange Band 4 tints across Light, Dark & AMOLED.
    val RunningFormSuperiorLight = Color(0xFF7C3AED)       // Violet 600 (5.70:1 on Light)
    val RunningFormSuperiorDark = Color(0xFFA78BFA)        // Violet 400 (6.63:1 Dark / 7.72:1 AMOLED)
    val RunningFormGoodLight = Color(0xFF2563EB)           // Royal Blue 600 (5.17:1 on Light)
    val RunningFormGoodDark = Color(0xFF60A5FA)            // Sky Blue 400 (7.10:1 Dark / 8.26:1 AMOLED)
    val RunningFormAverageLight = Color(0xFF16A34A)        // Emerald 600 (3.30:1 on Light)
    val RunningFormAverageDark = Color(0xFF4ADE80)         // Emerald 400 (10.36:1 Dark / 12.05:1 AMOLED)
    val RunningFormFairLight = Color(0xFFD97706)           // Warm Amber 600 (3.19:1 on Light, distinct from Band 5 Red)
    val RunningFormFairDark = Color(0xFFF59E0B)            // Warm Amber 500 (8.40:1 Dark / 9.78:1 AMOLED)
    val RunningFormFairBandTintLight = Zone3               // Warm golden amber (#FFA500, Zone3/DFA)
    val RunningFormHighLight = Color(0xFFDC2626)           // Crimson Red 600 (4.83:1 on Light)
    val RunningFormHighDark = Color(0xFFF87171)            // Red 400 (6.52:1 Dark / 7.59:1 AMOLED)

    private const val RUNNING_FORM_BAND_SUPERIOR = 1
    private const val RUNNING_FORM_BAND_GOOD = 2
    private const val RUNNING_FORM_BAND_AVERAGE = 3
    private const val RUNNING_FORM_BAND_FAIR = 4

    /**
     * Resolves the WCAG 2.1 AA theme-aware stroke, scrub-marker, and histogram color token for
     * Running Dynamics physiological form band `1..5` (`1` = Superior / lowest bounce or stance
     * time, `5` = High / elevated bounce or stance time) across Light, Dark, and AMOLED surfaces
     * (`REQ-REV-025.3`, `ATT-9969`, `ATT-10013`).
     */
    fun runningFormBandColor(bandIndex: Int, isDarkTheme: Boolean): Color = if (isDarkTheme) {
        when (bandIndex) {
            RUNNING_FORM_BAND_SUPERIOR -> RunningFormSuperiorDark
            RUNNING_FORM_BAND_GOOD -> RunningFormGoodDark
            RUNNING_FORM_BAND_AVERAGE -> RunningFormAverageDark
            RUNNING_FORM_BAND_FAIR -> RunningFormFairDark
            else -> RunningFormHighDark
        }
    } else {
        when (bandIndex) {
            RUNNING_FORM_BAND_SUPERIOR -> RunningFormSuperiorLight
            RUNNING_FORM_BAND_GOOD -> RunningFormGoodLight
            RUNNING_FORM_BAND_AVERAGE -> RunningFormAverageLight
            RUNNING_FORM_BAND_FAIR -> RunningFormFairLight
            else -> RunningFormHighLight
        }
    }

    /**
     * Resolves the subtle background-band tint color for Running Dynamics physiological form band
     * `1..5` across Light, Dark, and AMOLED surfaces (`REQ-REV-025.3`, `ATT-10013`).
     *
     * In Light mode, Band 4 (*Fair*) uses [RunningFormFairBandTintLight] (`#FFA500`, aligned with
     * [Zone3] / DFA alpha1) so the 10%-alpha band fill reads as warm golden amber-orange rather
     * than pinkish-red next to Band 5 (*High*).
     */
    // Open Source Edition Smaragd Hero Card Palette (REQ-UI-2811.3, ATT-10384)
    val OpenSourceEmeraldContainerLight = Color(0xFFECFDF5)
    val OpenSourceEmeraldContainerDark = Color(0xFF062E22)
    val OpenSourceEmeraldBorderLight = Color(0xFF059669)
    val OpenSourceEmeraldBorderDark = Color(0xFF34D399)
    val OpenSourceEmeraldOnContainerLight = Color(0xFF064E3B)
    val OpenSourceEmeraldOnContainerDark = Color(0xFFECFDF5)

    fun runningFormBandFillColor(bandIndex: Int, isDarkTheme: Boolean): Color =
        if (!isDarkTheme && bandIndex == RUNNING_FORM_BAND_FAIR) {
            RunningFormFairBandTintLight
        } else {
            runningFormBandColor(bandIndex, isDarkTheme)
        }
}

/**
 * Centralized Light/Dark-aware fixed telemetry color palette and theme-default option
 * for Workout Detail charts and Cockpit sparklines (REQ-UI-530.1, ATT-7759).
 *
 * Every fixed palette token is calibrated to achieve WCAG 2.1 non-text contrast (>= 3.0:1)
 * against Light (#FFFFFF), Dark (#16161A), and AMOLED (#000000) surfaces.
 */
@Suppress("MagicNumber")
enum class TelemetryGraphColor(
    val lightColor: Color,
    val darkColor: Color
) {
    THEME_DEFAULT(
        lightColor = LightPrimary,
        darkColor = DarkPrimary
    ),
    CRIMSON(
        lightColor = Color(0xFFD32F2F),
        darkColor = Color(0xFFFF5252)
    ),
    VIOLET(
        lightColor = Color(0xFF7C3AED),
        darkColor = Color(0xFFC084FC)
    ),
    EMERALD(
        lightColor = Color(0xFF059669),
        darkColor = TTColor.WPrimeBalGreen
    ),
    AMBER(
        lightColor = Color(0xFFD97706),
        darkColor = Color(0xFFFBBF24)
    ),
    TEAL(
        lightColor = Color(0xFF0D9488),
        darkColor = Color(0xFF2DD4BF)
    ),
    MAGENTA(
        lightColor = Color(0xFFDB2777),
        darkColor = Color(0xFFF472B6)
    ),
    CYAN(
        lightColor = Color(0xFF0891B2),
        darkColor = Color(0xFF22D3EE)
    ),
    CORAL(
        lightColor = Color(0xFFEA580C),
        darkColor = Color(0xFFFB923C)
    );

    /**
     * Resolves the theme-appropriate stroke/accent [Color] for [colorScheme].
     *
     * Defaults [isDarkTheme] from [colorScheme]'s surface luminance so forced-dark themes
     * (such as Cockpit ALWAYS_DARK or AMOLED) resolve high-contrast dark tokens even when the
     * host system theme is Light.
     */
    fun resolveColor(
        colorScheme: ColorScheme,
        isDarkTheme: Boolean = isDarkSurface(colorScheme)
    ): Color = when (this) {
        THEME_DEFAULT -> colorScheme.primary
        else -> if (isDarkTheme) darkColor else lightColor
    }

    companion object {
        private const val DARK_SURFACE_LUMINANCE_THRESHOLD = 0.5

        /**
         * All 8 fixed non-theme-default palette colors in canonical display order.
         */
        val PALETTE_COLORS: List<TelemetryGraphColor> = entries.filter { it != THEME_DEFAULT }

        /**
         * Returns true when [colorScheme] uses a dark surface based on relative luminance.
         */
        fun isDarkSurface(colorScheme: ColorScheme): Boolean =
            TTColor.relativeLuminance(colorScheme.surface) < DARK_SURFACE_LUMINANCE_THRESHOLD
    }
}
