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

@file:Suppress("MagicNumber")

package com.atrainingtracker.trainingtracker.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.atrainingtracker.banalservice.devices.radar.ThreatLevel
import com.atrainingtracker.banalservice.odometry.PhoneCarriageMode

// Light Theme Colors from color.xml
val LightPrimary = Color(0xFF1464F4)
val LightOnPrimary = Color(0xFFFFFFFF)
val BabyBlueEye = Color(0xFFA1CAF1)
val BabyBlueEyeInverse = Color(0xFF001A41)
val LightSecondary = Color(0xFF0000CD)
val LightOnSecondary = Color(0xFFFFFFFF)
val LightSecondaryContainer = Color(0xFFDEE1F9)
val LightOnSecondaryContainer = Color(0xFF161B2C)
val LightTertiary = Color(0xFF4169E1)
val LightOnTertiary = Color(0xFFFFFFFF)
val LightTertiaryContainer = Color(0xFFD9E2FF)
val LightOnTertiaryContainer = Color(0xFF001C3A)
val LightError = Color(0xFFB00020)
val LightOnError = Color(0xFFFFFFFF)
val LightErrorContainer = Color(0xFFFFDAD6)
val LightOnErrorContainer = Color(0xFF410002)
val LightBackground = Color.White
val LightOnBackground = Color(0xFF1B1B1F)
val LightSurface = Color.White
val LightOnSurface = Color(0xFF1B1B1F)
val LightSurfaceVariant = Color(0xFFE1E2EC)
val LightOnSurfaceVariant = Color(0xFF44474F)
val LightOutline = Color(0xFF74777F)
val LightInverseOnSurface = Color(0xFFF2F0F4)
val LightInverseSurface = Color(0xFF2F3033)
val LightPrimaryInverse = Color(0xFFA6C8FF)
val surfaceDimLight = Color(0xFFCDE2FB)
val surfaceBrightLight = Color(0xFFF0F7FF)
val surfaceContainerLowestLight = Color(0xFFFFFFFF)
val surfaceContainerLowLight = Color(0xFFECF4FF)
val surfaceContainerLight = Color(0xFFE2EFFF)
val surfaceContainerHighLight = Color(0xFFD6E9FF)
val surfaceContainerHighestLight = Color(0xFFC8E3FF)

// Dark Theme Colors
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
val DarkBackground = Color(0xFF121214)
val DarkOnBackground = Color(0xFFE3E2E6)
val DarkSurface = Color(0xFF16161A)
val DarkOnSurface = Color(0xFFE3E2E6)
val DarkSurfaceVariant = Color(0xFF44474F)
val DarkOnSurfaceVariant = Color(0xFFC4C6D0)
val DarkOutline = Color(0xFF8E9099)
val DarkOutlineVariant = Color(0xFF2B3342)
val DarkInverseOnSurface = Color(0xFF1B1B1F)
val DarkInverseSurface = Color(0xFFE3E2E6)
val DarkPrimaryInverse = Color(0xFF3F81D1)
val surfaceDimDark = Color(0xFF141313)
val surfaceBrightDark = Color(0xFF3A3939)
val surfaceContainerLowestDark = Color(0xFF0E0E10)
val surfaceContainerLowDark = Color(0xFF1C2028)
val surfaceContainerDark = Color(0xFF20242E)
val surfaceContainerHighDark = Color(0xFF282F3D)
val surfaceContainerHighestDark = Color(0xFF1B2436)

// AMOLED Pure Black Cockpit Theme Colors (ATT-1263 / ATT-1264 / REQ-UI-169 / REQ-UI-171 / REQ-UI-381)
val AmoledBackground = Color(0xFF000000)
val AmoledSurface = Color(0xFF000000)
val AmoledPrimaryContainer = Color(0xFF000000)
val AmoledOnPrimaryContainer = Color(0xFFFFFFFF)
val AmoledSurfaceBright = Color(0xFF1A1A1A)
val AmoledSurfaceContainerHigh = Color(0xFF121212)
val AmoledSurfaceContainerHighest = Color(0xFF000000)
val AmoledOutlineVariant = Color(0xFF262626)
val AmoledOutline = Color(0xFF38383A)
val AmoledOnSurfaceVariant = Color(0xFF9E9E9E)

// Semantic Warning Color Tokens (REQ-UI-356, ATT-3451)
val LightWarning = Color(0xFFE65100)
val LightWarningContainer = Color(0xFFFFE082)
val LightOnWarningContainer = Color(0xFF3E2723)
val LightWarningAction = Color(0xFF6D3B00)
val LightWarningBorder = Color(0xFFFFA000)

val DarkWarning = Color(0xFFFFB74D)
val DarkWarningContainer = Color(0xFF4E2C00)
val DarkOnWarningContainer = Color(0xFFFFE082)
val DarkWarningAction = Color(0xFFFFD54F)

/**
 * Single canonical source of all domain `Color(0x...)` hex tokens (`REQ-UI-056`, `REQ-UI-381`,
 * `ATT-10831`). Palette resolution and WCAG math reside in `ThemeColorPalettes.kt`.
 */
object TTColor {
    // Achievements
    val Gold = Color(0xFFFFD700)
    val Silver = Color(0xFFC0C0C0)
    val Bronze = Color(0xFFCD7F32)

    // Canonical Physiological Zone Palette (ATT-10831 — NEVER darken or remap Zone1..Zone6)
    val Zone1 = Color(0xFF7FFF00) // Chartreuse
    val Zone2 = Color(0xFF008000) // Green
    val Zone3 = Color(0xFFFFA500) // Orange
    val Zone4 = Color(0xFFFF0000) // Red
    val Zone5 = Color(0xFF9400D3) // Dark Violet
    val Zone6 = Color(0xFF8B5A2B) // Warm Earthy Brown
    val Zone7 = Color(0xFF000000) // Pure Black

    // Single narrow Dark/AMOLED contrast fallback strictly for Zone7 (#000000) (ATT-10831)
    val Zone7StrokeDark = Color(0xFFE2E8F0)

    const val ZONE_BACKGROUND_TINT_ALPHA_LIGHT = 0.12f
    const val ZONE_BACKGROUND_TINT_ALPHA_DARK = 0.28f

    // Branding / Status
    val NavigationDrawerUnselectedLight = Color(0xFF000080)
    val StravaOrange = Color(0xFFFC4C02)
    val ConnectionStatusGreen = Color(0xFF4CAF50)
    val SensorSourceActive = Color(0xFF2E7D32)
    val SensorBackupActive = Color(0xFF43A047)

    // Route Visualization
    val RouteSelected = Color(0xFF1565C0)
    val RouteUnselected = Color(0xFF90CAF9)
    val RouteActiveNavigation = Color(0xFF1E88E5)
    val RouteActiveNavigationOverlay = Color(0xFF0D47A1)
    val Cluster = Color(0xFF8E24AA)

    // Spatial Signature Points
    val StartPoint = Color(0xFF2E7D32)
    val EndPoint = Color(0xFFC62828)
    val ApexPoint = Color(0xFF1565C0)
    val MinAltitude = Color(0xFF1565C0)
    val MaxAltitude = Color(0xFF1565C0)
    val MapPinIconContent = Color(0xFFFFFFFF)

    // Workout Detail Map Pause Markers & Callout Accents (REQ-WKO-042.4 / ATT-9895)
    val PauseAutoAccentLight = Color(0xFFD84315)
    val PauseAutoAccentDark = Color(0xFFFFB74D)
    val PauseManualAccentLight = Color(0xFF1565C0)
    val PauseManualAccentDark = Color(0xFF64B5F6)
    val PauseUnknownAccentLight = Color(0xFF455A64)
    val PauseUnknownAccentDark = Color(0xFFB0BEC5)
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

    // Photo Picker Scrim & Selection Badge Overlays (REQ-UI-2809.3)
    val PhotoOverlayBadgeScrim = Color(0x73000000)
    val PhotoOverlayTimeScrim = Color(0x99000000)
    val PhotoOverlayContent = Color(0xFFFFFFFF)

    // Climb Categories & Gradient Bands (REQ-UI-381)
    val ClimbCategoryHc = Color(0xFF880E4F)
    val ClimbCategory1 = Color(0xFFC62828)
    val ClimbCategory2 = Color(0xFFEF6C00)
    val ClimbCategory3 = Color(0xFFF9A825)
    val ClimbCategory4 = Color(0xFF2E7D32)
    val ClimbCategoryUncategorized = Color(0xFF757575)

    val ClimbGradeFlat = Color(0xFF4CAF50)
    val ClimbGradeMild = Color(0xFF8BC34A)
    val ClimbGradeMedium = Color(0xFFFFEB3B)
    val ClimbGradeSteep = Color(0xFFFF9800)
    val ClimbGradeSevere = Color(0xFFF44336)
    val ClimbGradeExtreme = Color(0xFF9C27B0)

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

    // Cloud & Connectivity Status
    val DropboxBlue = Color(0xFF0061FE)
    val DropboxOnBlue = Color(0xFFFFFFFF)
    val ConnectionConnected = Color(0xFF2E7D32)

    // Cockpit Gauges, Controls & Sensor Borders
    val PauseAmber = Color(0xFFF59E0B)
    val PermissionWarningBadgeContent = Color(0xFFFFFFFF)
    val BikeBellContainer = Color(0xFFFF9800)
    val BikeBellContent = Color(0xFF000000)

    // Radar Tail Light Cockpit Button Tokens (REQ-CON-043.2, ATT-7972)
    val RadarLightContainer = Color(0xFF263238)
    val RadarLightContentOff = Color(0xFF90A4AE)
    val RadarLightContentSolid = Color(0xFFE53935)
    val RadarLightContentDayFlash = Color(0xFFFFB300)
    val RadarLightContentNightFlash = Color(0xFFFF8F00)
    val RadarLightContentPeloton = Color(0xFFEF5350)
    val RadarLightBadgeAuto = Color(0xFF64B5F6)
    val SensorActiveBorder = Color(0xFF2196F3)
    val SensorBorderDark = Color(0xFF383838)
    val SensorBorderLight = Color(0xFFD6D6D6)
    val BalanceGaugeTrack = Color(0xFF1B1B1F)
    val BalanceGaugeNeedle = Color(0xFFFFFFFF)
    val SwatchCheckDark = Color(0xFF000000)
    val SwatchCheckLight = Color(0xFFFFFFFF)
    val ZoneGaugeTrack = Color(0xFF1B1B1F)
    val ZoneGaugeNeedleCoreLight = Color(0xFF111318)
    val ZoneGaugeNeedleHaloLight = Color(0xFFFFFFFF)
    val ZoneGaugeNeedleCoreDark = Color(0xFFFFFFFF)
    val ZoneGaugeNeedleHaloDark = Color(0xFF0D1117)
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

    // MMP Power-Duration Density Heatmap & P50 Median Tokens (REQ-REV-024, ATT-9819)
    val MmpDensityLowLight = Color(0xFF0284C7)
    val MmpDensityMidLight = Color(0xFF0D9488)
    val MmpDensityHighLight = Color(0xFFEA580C)
    val MmpMedianStrokeLight = Color(0xFF0F766E)
    val MmpDensityLowDark = Color(0xFF0E7490)
    val MmpDensityMidDark = Color(0xFF22D3EE)
    val MmpDensityHighDark = Color(0xFFFBBF24)
    val MmpMedianStrokeDark = Color(0xFF5EEAD4)

    // Supporter Launcher Icon Preview Surface
    val SupporterIconPreviewContainer = Color(0xFFF1F5F9)

    // Cluster Variant Sub-Corridor Palette (REQ-SET-096.3, ATT-5900)
    val ClusterVariantBlue = Color(0xFF2196F3)
    val ClusterVariantOrange = Color(0xFFFF9800)
    val ClusterVariantGreen = Color(0xFF4CAF50)
    val ClusterVariantPurple = Color(0xFF9C27B0)
    val ClusterVariantPink = Color(0xFFE91E63)
    val ClusterVariantCyan = Color(0xFF00BCD4)
    val ClusterVariantDeepOrange = Color(0xFFFF5722)
    val ClusterVariantBrown = Color(0xFF795548)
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

    // Rearview Radar Threat & Vehicle Marker Tokens
    val RadarClearGreen = Color(0xFF2E7D32)
    val RadarThreatAmber = Color(0xFFFF8F00)
    val RadarThreatRed = Color(0xFFD32F2F)
    val RadarClosePassBrown = Color(0xFF6D4C41)
    val RadarMapIconOutlineLight = Color(0xFFFFFFFF)
    val RadarMapIconOutlineDark = Color(0xCC121417)
    val RadarDisconnectedAmber = Color(0xFFE65100)
    val RadarRailTrack = Color(0x33000000)
    val RadarRailTrackBorder = Color(0x22FFFFFF)
    val RadarRailTargetBorder = Color(0xFFFFFFFF)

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

    val RadarNeonAmber = Color(0xFFFFB703)
    val RadarNeonRed = Color(0xFFFF2A4B)
    val RadarNeonHeadlightCore = Color(0xFFFFFBE6)
    val RadarNeonHeadlightBeamStart = Color(0xD9FFF8C5)
    val RadarNeonHeadlightBeamMid = Color(0x52FFE899)
    val RadarNeonHeadlightBeamEnd = Color(0x00FFF8C5)
    val RadarNeonTaillight = Color(0xFFFF1744)
    val RadarNeonTireDark = Color(0xCC0D1117)

    val RadarRetroOutlineLight = Color(0xFF141619)
    val RadarRetroOutlineDark = Color(0xFFF4F7FA)
    val RadarRetroAmberDark = Color(0xFFC76B00)
    val RadarRetroAmberHighlight = Color(0xFFFFD54F)
    val RadarRetroRedDark = Color(0xFF8E001A)
    val RadarRetroRedHighlight = Color(0xFFFF6E7F)
    val RadarRetroGlass = Color(0xFF1E293B)
    val RadarRetroGlassGleam = Color(0xFFE2F1FF)
    val RadarRetroTire = Color(0xFF111317)

    val RadarStandstillGrayLight = Color(0xFF64748B)
    val RadarStandstillGrayDark = Color(0xFF94A3B8)
    val RadarStandstillDarkShade = Color(0xFF475569)
    val RadarStandstillHighlight = Color(0xFFCBD5E1)
    val RadarStandstillHeadlight = Color(0xFFE2E8F0)
    val RadarStandstillTaillight = Color(0xFF94A3B8)

    // Morning HRV Readiness & Guided Measurement Palette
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
    val HrvRestingHrAccentLight = Color(0xFFE51919)
    val HrvRestingHrAccentDark = Color(0xFFFF3B30)
    val HrvSuccessGreen = Color(0xFF2E7D32)
    val HrvStabilizationLight = Color(0xFF00796B)
    val HrvStabilizationDark = Color(0xFF4DB6AC)
    val HrvProgressTrackLight = Color(0xFFE2E8F0)
    val HrvProgressTrackDark = Color(0xFF2C3440)

    // Longitudinal Chart Weekend Shading Tokens (REQ-HRV-057, ATT-10072)
    val ChartWeekendBandLight = Color(0xFF64748B)
    val ChartWeekendBandDark = Color(0xFF94A3B8)

    // My Sporting Journey Shared Data-Viz & Athlete Passport Surface Tokens
    val VaultBiologicalRed = Color(0xFFF43F5E)
    val VaultCircadianSky = Color(0xFF0EA5E9)
    val VaultExplorerEmerald = Color(0xFF10B981)
    val VaultPassportBgStart = Color(0xFF0F172A)
    val VaultPassportBgEnd = Color(0xFF1E293B)
    val VaultPassportOnBg = Color(0xFFFFFFFF)
    val JourneyPassportAccent = Color(0xFF60A5FA)
    val JourneyPassportBorder = Color(0xFF2B4C7E)
    val JourneyPassportButtonContainer = LightPrimary
    val JourneyPassportButtonContent = Color(0xFFFFFFFF)

    internal val JourneyLightAccent = LightPrimary
    internal val JourneyLightAccentContainer = Color(0xFFDCEBFF)
    internal val JourneyLightOnAccentContainer = Color(0xFF0A2E6E)
    internal val JourneyLightHeroSurface = Color(0xFFFFFFFF)
    internal val JourneyLightStatSurface = Color(0xFFF8FAFC)
    internal val JourneyLightCardSurface = Color(0xFFF8FAFC)
    internal val JourneyLightBorder = Color(0xFFE2E8F0)
    internal val JourneyLightTrack = Color(0xFFE2E8F0)
    internal val JourneyLightBioRed = Color(0xFFBE123C)
    internal val JourneyLightPowerViolet = Color(0xFF6D28D9)
    internal val JourneyLightCircadianSky = Color(0xFF0E7490)
    internal val JourneyLightExplorerEmerald = Color(0xFF047857)

    internal val JourneyDarkAccent = Color(0xFF60A5FA)
    internal val JourneyDarkAccentContainer = Color(0xFF132B54)
    internal val JourneyDarkOnAccentContainer = Color(0xFFDBEAFE)
    internal val JourneyDarkHeroSurface = Color(0xFF1E242B)
    internal val JourneyDarkStatSurface = Color(0xFF161B22)
    internal val JourneyDarkCardSurface = Color(0xFF1B2027)
    internal val JourneyDarkBorder = Color(0xFF303843)
    internal val JourneyDarkTrack = Color(0xFF2C3440)
    internal val JourneyDarkBioRed = Color(0xFFFB7185)
    internal val JourneyDarkPowerViolet = Color(0xFFA78BFA)
    internal val JourneyDarkCircadianCyan = Color(0xFF22D3EE)

    internal val JourneyAmoledHeroSurface = Color(0xFF0E1116)
    internal val JourneyAmoledStatSurface = Color(0xFF07090C)
    internal val JourneyAmoledCardSurface = Color(0xFF0B0E13)
    internal val JourneyAmoledBorder = Color(0xFF262B33)
    internal val JourneyAmoledTrack = Color(0xFF1F242C)

    // Phone Carriage & Activity Timeline Palette (ATT-8916)
    val CarriageBikeHandlebar = Color(0xFF0284C7)
    val CarriageBikeJerseyBack = Color(0xFF6B6FF5)
    val CarriageBikeFrontPocket = Color(0xFF0D9488)
    val CarriageRunWaistHip = Color(0xFFC96A05)
    val CarriageRunBicepArm = Color(0xFFEC3B5B)
    val CarriageRunHandheld = Color(0xFFA855F7)
    val CarriageWalkingTransition = Color(0xFF159947)
    val CarriageStationary = Color(0xFF6B7C93)
    val CarriageUnknown = Color(0xFF827B75)

    // Special Distinction: Epic Workout & Race Podium Badge Tokens
    val EpicContainerLight = Color(0xFFFFF3CD)
    val EpicOnContainerLight = Color(0xFF4E3000)
    val EpicAccentLight = Color(0xFFB45309)
    val EpicContainerDark = Color(0xFF422A00)
    val EpicOnContainerDark = Color(0xFFFFE082)
    val EpicAccentDark = Color(0xFFF59E0B)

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

    // Morning Wellness 3-Lane Trend Palette (REQ-HRV-056, ATT-9952)
    val WellnessSleepBarLight = Color(0xFF2563EB)
    val WellnessSleepBarDark = Color(0xFF60A5FA)
    val WellnessSleepTargetLight = Color(0xFF475569)
    val WellnessSleepTargetDark = Color(0xFF94A3B8)
    val WellnessSleepQualityLight = Color(0xFF0D9488)
    val WellnessSleepQualityDark = Color(0xFF2DD4BF)
    val WellnessMorningFeelingLight = Color(0xFF2E7D32)
    val WellnessMorningFeelingDark = Color(0xFF4ADE80)
    val WellnessSorenessLight = Color(0xFFD97706)
    val WellnessSorenessDark = Color(0xFFFBBF24)
    val WellnessAlcoholMildLight = Color(0xFFEAB308)
    val WellnessAlcoholMildDark = Color(0xFFFACC15)
    val WellnessAlcoholMildOnColor = Color(0xFF1F1700)
    val WellnessAlcoholModerateLight = Color(0xFFEA580C)
    val WellnessAlcoholModerateDark = Color(0xFFFB923C)
    val WellnessAlcoholHighLight = Color(0xFFDC2626)
    val WellnessAlcoholHighDark = Color(0xFFF87171)
    val WellnessAlcoholDarkOnColor = Color(0xFFFFFFFF)
    val WellnessAlcoholLightOnDark = Color(0xFF1A0900)
    val WellnessTagSickLight = Color(0xFFBE185D)
    val WellnessTagSickDark = Color(0xFFF472B6)
    val WellnessTagInjuredLight = Color(0xFFC2410C)
    val WellnessTagInjuredDark = Color(0xFFFDBA74)
    val WellnessTagTravelLight = Color(0xFF0284C7)
    val WellnessTagTravelDark = Color(0xFF38BDF8)
    val WellnessTagRestLight = Color(0xFF7C3AED)
    val WellnessTagRestDark = Color(0xFFA78BFA)

    // Wheel Circumference, iTPMS & Foot Pod History Chart Palette (REQ-SEN-038.4, REQ-SEN-044.5)
    val TpmsFrontWheelLight = Color(0xFF1565C0)
    val TpmsRearWheelLight = Color(0xFFBF360C)
    val TpmsUnspecifiedWheelLight = Color(0xFF00796B)
    val TpmsFrontWheelDark = Color(0xFF64B5F6)
    val TpmsRearWheelDark = Color(0xFFFF8A65)
    val TpmsUnspecifiedWheelDark = Color(0xFF4DB6AC)
    val FootPodBaselineLight = Color(0xFF546E7A)
    val FootPodBaselineDark = Color(0xFFB0BEC5)

    // Running Dynamics 5-Tier Form Band Palette (REQ-REV-025, ATT-9969, ATT-10013)
    val RunningFormSuperiorLight = Color(0xFF7C3AED)
    val RunningFormSuperiorDark = Color(0xFFA78BFA)
    val RunningFormGoodLight = Color(0xFF2563EB)
    val RunningFormGoodDark = Color(0xFF60A5FA)
    val RunningFormAverageLight = Color(0xFF16A34A)
    val RunningFormAverageDark = Color(0xFF4ADE80)
    val RunningFormFairLight = Color(0xFFD97706)
    val RunningFormFairDark = Color(0xFFF59E0B)
    val RunningFormFairBandTintLight = Zone3
    val RunningFormHighLight = Color(0xFFDC2626)
    val RunningFormHighDark = Color(0xFFF87171)

    // Open Source Edition Smaragd Hero Card Palette (REQ-UI-2811.3, ATT-10384)
    val OpenSourceEmeraldContainerLight = Color(0xFFECFDF5)
    val OpenSourceEmeraldContainerDark = Color(0xFF062E22)
    val OpenSourceEmeraldBorderLight = Color(0xFF059669)
    val OpenSourceEmeraldBorderDark = Color(0xFF34D399)
    val OpenSourceEmeraldOnContainerLight = Color(0xFF064E3B)
    val OpenSourceEmeraldOnContainerDark = Color(0xFFECFDF5)

    // TelemetryGraphColor fixed palette tokens (REQ-UI-530.1, ATT-7759)
    internal val TelemetryCrimsonLight = Color(0xFFD32F2F)
    internal val TelemetryCrimsonDark = Color(0xFFFF5252)
    internal val TelemetryVioletLight = Color(0xFF7C3AED)
    internal val TelemetryVioletDark = Color(0xFFC084FC)
    internal val TelemetryEmeraldLight = Color(0xFF059669)
    internal val TelemetryAmberLight = Color(0xFFD97706)
    internal val TelemetryAmberDark = Color(0xFFFBBF24)
    internal val TelemetryTealLight = Color(0xFF0D9488)
    internal val TelemetryTealDark = Color(0xFF2DD4BF)
    internal val TelemetryMagentaLight = Color(0xFFDB2777)
    internal val TelemetryMagentaDark = Color(0xFFF472B6)
    internal val TelemetryCyanLight = Color(0xFF0891B2)
    internal val TelemetryCyanDark = Color(0xFF22D3EE)
    internal val TelemetryCoralLight = Color(0xFFEA580C)
    internal val TelemetryCoralDark = Color(0xFFFB923C)

    // Nested Palette Data Models (source-compatible public API)
    data class MmpDensityPalette(
        val lowColor: Color,
        val midColor: Color,
        val highColor: Color,
        val medianStrokeColor: Color,
        val maxAlpha: Float
    )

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

    data class EpicBadgeColors(
        val container: Color,
        val onContainer: Color,
        val accent: Color
    )

    data class PodiumBadgeColors(
        val container: Color,
        val onContainer: Color,
        val accent: Color
    )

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

    data class WheelCircumferenceChartPalette(
        val front: Color,
        val rear: Color,
        val unspecified: Color
    )

    data class FootPodCalibrationChartPalette(
        val seriesLine: Color,
        val onlinePoint: Color,
        val postWorkoutPoint: Color,
        val manualPoint: Color,
        val baselineReference: Color
    )

    // Public Delegators to ThemeColorPalettes.kt
    fun resolveCanonicalZoneColor(zoneIndex: Int, isDarkTheme: Boolean): Color =
        resolveCanonicalZoneColorImpl(zoneIndex, isDarkTheme)

    fun resolveZoneBackgroundTintAlpha(colorScheme: ColorScheme): Float =
        resolveZoneBackgroundTintAlphaImpl(colorScheme)

    fun rpeColor(rpe: Int): Color = rpeColorImpl(rpe)

    fun relativeLuminance(color: Color): Double = relativeLuminanceImpl(color)

    fun calculateContrastRatio(foreground: Color, background: Color): Double =
        calculateContrastRatioImpl(foreground, background)

    fun getClimbGradeColor(gradePercent: Double): Color = getClimbGradeColorImpl(gradePercent)

    fun resolveMmpDensityRamp(isDarkTheme: Boolean): MmpDensityPalette =
        resolveMmpDensityRampImpl(isDarkTheme)

    fun sampleMmpDensityColor(intensity: Float, isDarkTheme: Boolean): Color =
        sampleMmpDensityColorImpl(intensity, isDarkTheme)

    fun getRadarThreatColor(threatLevel: ThreatLevel): Color =
        getRadarThreatColorImpl(threatLevel)

    fun resolveChartWeekendBandColor(colorScheme: ColorScheme): Color =
        resolveChartWeekendBandColorImpl(colorScheme)

    fun resolveSportingJourneyPalette(colorScheme: ColorScheme): SportingJourneyPalette =
        resolveSportingJourneyPaletteImpl(colorScheme)

    fun resolveEpicBadgeColors(isDark: Boolean): EpicBadgeColors =
        resolveEpicBadgeColorsImpl(isDark)

    @Composable
    fun epicBadgeColors(): EpicBadgeColors =
        resolveEpicBadgeColorsImpl(TelemetryGraphColor.isDarkSurface(MaterialTheme.colorScheme))

    fun resolvePodiumBadgeColors(place: Int, isDark: Boolean): PodiumBadgeColors? =
        resolvePodiumBadgeColorsImpl(place, isDark)

    @Composable
    fun podiumBadgeColors(place: Int): PodiumBadgeColors? = resolvePodiumBadgeColorsImpl(
        place = place,
        isDark = TelemetryGraphColor.isDarkSurface(MaterialTheme.colorScheme)
    )

    fun resolveWellnessPalette(isDarkTheme: Boolean): WellnessChartPalette =
        resolveWellnessPaletteImpl(isDarkTheme)

    fun resolveWheelCircumferenceChartPalette(isDarkTheme: Boolean): WheelCircumferenceChartPalette =
        resolveWheelCircumferenceChartPaletteImpl(isDarkTheme)

    @Composable
    fun wheelCircumferenceChartPalette(): WheelCircumferenceChartPalette =
        resolveWheelCircumferenceChartPaletteImpl(
            TelemetryGraphColor.isDarkSurface(MaterialTheme.colorScheme)
        )

    fun resolveFootPodCalibrationChartPalette(isDarkTheme: Boolean): FootPodCalibrationChartPalette =
        resolveFootPodCalibrationChartPaletteImpl(isDarkTheme)

    @Composable
    fun footPodCalibrationChartPalette(): FootPodCalibrationChartPalette =
        resolveFootPodCalibrationChartPaletteImpl(
            TelemetryGraphColor.isDarkSurface(MaterialTheme.colorScheme)
        )

    fun getCarriageModeColor(mode: PhoneCarriageMode): Color = getCarriageModeColorImpl(mode)

    fun runningFormBandColor(bandIndex: Int, isDarkTheme: Boolean): Color =
        runningFormBandColorImpl(bandIndex, isDarkTheme)

    fun runningFormBandFillColor(bandIndex: Int, isDarkTheme: Boolean): Color =
        runningFormBandFillColorImpl(bandIndex, isDarkTheme)
}
