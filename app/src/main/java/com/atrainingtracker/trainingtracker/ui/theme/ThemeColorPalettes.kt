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
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import com.atrainingtracker.banalservice.devices.radar.ThreatLevel
import com.atrainingtracker.banalservice.odometry.PhoneCarriageMode
import com.atrainingtracker.trainingtracker.ui.WorkoutNavigationEvents
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

private const val DARK_SURFACE_LUMINANCE_THRESHOLD_FLOAT = 0.5f
private const val DARK_SURFACE_LUMINANCE_THRESHOLD = 0.5
private const val JOURNEY_AMOLED_LUMINANCE_THRESHOLD = 0.002

private const val SRGB_LINEAR_THRESHOLD = 0.03928
private const val SRGB_LINEAR_DIVISOR = 12.92
private const val SRGB_GAMMA_OFFSET = 0.055
private const val SRGB_GAMMA_DIVISOR = 1.055
private const val SRGB_GAMMA_EXPONENT = 2.4
private const val LUMINANCE_RED_WEIGHT = 0.2126
private const val LUMINANCE_GREEN_WEIGHT = 0.7152
private const val LUMINANCE_BLUE_WEIGHT = 0.0722
private const val WCAG_CONTRAST_OFFSET = 0.05

private const val CLIMB_GRADE_FLAT_MAX = 3.0
private const val CLIMB_GRADE_MILD_MAX = 6.0
private const val CLIMB_GRADE_MEDIUM_MAX = 9.0
private const val CLIMB_GRADE_STEEP_MAX = 12.0
private const val CLIMB_GRADE_SEVERE_MAX = 15.0

private const val MMP_MAX_ALPHA_DARK = 0.86f
private const val MMP_MAX_ALPHA_LIGHT = 0.74f
private const val MMP_MIN_VISIBLE_INTENSITY = 0.015f
private const val MMP_MIDPOINT_INTENSITY = 0.55f
private const val MMP_HIGH_SPAN = 0.45f
private const val MMP_ALPHA_GAMMA = 0.78

private const val WEEKEND_BAND_ALPHA_LIGHT = 0.08f
private const val WEEKEND_BAND_ALPHA_DARK = 0.10f
private const val WEEKEND_BAND_ALPHA_AMOLED = 0.12f

private const val RPE_ZONE1_MAX = 2
private const val RPE_ZONE2_MIN = 3
private const val RPE_ZONE2_MAX = 4
private const val RPE_ZONE3_MIN = 5
private const val RPE_ZONE3_MAX = 6
private const val RPE_ZONE4 = 7
private const val RPE_ZONE5 = 8
private const val RPE_ZONE6 = 9

private const val ZONE_INDEX_1 = 1
private const val ZONE_INDEX_2 = 2
private const val ZONE_INDEX_3 = 3
private const val ZONE_INDEX_4 = 4
private const val ZONE_INDEX_5 = 5
private const val ZONE_INDEX_6 = 6

private const val PODIUM_PLACE_FIRST = 1
private const val PODIUM_PLACE_SECOND = 2
private const val PODIUM_PLACE_THIRD = 3

private const val RUNNING_FORM_BAND_SUPERIOR = 1
private const val RUNNING_FORM_BAND_GOOD = 2
private const val RUNNING_FORM_BAND_AVERAGE = 3
private const val RUNNING_FORM_BAND_FAIR = 4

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

/**
 * Color tuple containing container, content (body text), and action button colors
 * for battery snackbar presentation in Compose Material 3 (REQ-UI-356, ATT-3451).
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
 */
@Composable
fun getBatterySnackbarColors(
    severity: WorkoutNavigationEvents.BatteryAlertSeverity
): BatterySnackbarColors {
    val isDark = MaterialTheme.colorScheme.surface.luminance() <
        DARK_SURFACE_LUMINANCE_THRESHOLD_FLOAT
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

internal fun resolveCanonicalZoneColorImpl(zoneIndex: Int, isDarkTheme: Boolean): Color =
    when (zoneIndex) {
        ZONE_INDEX_1 -> TTColor.Zone1
        ZONE_INDEX_2 -> TTColor.Zone2
        ZONE_INDEX_3 -> TTColor.Zone3
        ZONE_INDEX_4 -> TTColor.Zone4
        ZONE_INDEX_5 -> TTColor.Zone5
        ZONE_INDEX_6 -> TTColor.Zone6
        else -> if (isDarkTheme) TTColor.Zone7StrokeDark else TTColor.Zone7
    }

internal fun resolveZoneBackgroundTintAlphaImpl(colorScheme: ColorScheme): Float =
    if (TelemetryGraphColor.isDarkSurface(colorScheme)) {
        TTColor.ZONE_BACKGROUND_TINT_ALPHA_DARK
    } else {
        TTColor.ZONE_BACKGROUND_TINT_ALPHA_LIGHT
    }

internal fun rpeColorImpl(rpe: Int): Color = when {
    rpe <= RPE_ZONE1_MAX -> TTColor.Zone1
    rpe in RPE_ZONE2_MIN..RPE_ZONE2_MAX -> TTColor.Zone2
    rpe in RPE_ZONE3_MIN..RPE_ZONE3_MAX -> TTColor.Zone3
    rpe == RPE_ZONE4 -> TTColor.Zone4
    rpe == RPE_ZONE5 -> TTColor.Zone5
    rpe == RPE_ZONE6 -> TTColor.Zone6
    else -> TTColor.Zone7
}

internal fun relativeLuminanceImpl(color: Color): Double {
    fun srgbToLinear(c: Float): Double {
        val v = c.toDouble()
        return if (v <= SRGB_LINEAR_THRESHOLD) {
            v / SRGB_LINEAR_DIVISOR
        } else {
            ((v + SRGB_GAMMA_OFFSET) / SRGB_GAMMA_DIVISOR).pow(SRGB_GAMMA_EXPONENT)
        }
    }
    return LUMINANCE_RED_WEIGHT * srgbToLinear(color.red) +
        LUMINANCE_GREEN_WEIGHT * srgbToLinear(color.green) +
        LUMINANCE_BLUE_WEIGHT * srgbToLinear(color.blue)
}

internal fun calculateContrastRatioImpl(foreground: Color, background: Color): Double {
    val l1 = relativeLuminanceImpl(foreground)
    val l2 = relativeLuminanceImpl(background)
    return (max(l1, l2) + WCAG_CONTRAST_OFFSET) / (min(l1, l2) + WCAG_CONTRAST_OFFSET)
}

internal fun getClimbGradeColorImpl(gradePercent: Double): Color = when {
    gradePercent < CLIMB_GRADE_FLAT_MAX -> TTColor.ClimbGradeFlat
    gradePercent < CLIMB_GRADE_MILD_MAX -> TTColor.ClimbGradeMild
    gradePercent < CLIMB_GRADE_MEDIUM_MAX -> TTColor.ClimbGradeMedium
    gradePercent < CLIMB_GRADE_STEEP_MAX -> TTColor.ClimbGradeSteep
    gradePercent < CLIMB_GRADE_SEVERE_MAX -> TTColor.ClimbGradeSevere
    else -> TTColor.ClimbGradeExtreme
}

internal fun resolveMmpDensityRampImpl(isDarkTheme: Boolean): TTColor.MmpDensityPalette =
    if (isDarkTheme) {
        TTColor.MmpDensityPalette(
            lowColor = TTColor.MmpDensityLowDark,
            midColor = TTColor.MmpDensityMidDark,
            highColor = TTColor.MmpDensityHighDark,
            medianStrokeColor = TTColor.MmpMedianStrokeDark,
            maxAlpha = MMP_MAX_ALPHA_DARK
        )
    } else {
        TTColor.MmpDensityPalette(
            lowColor = TTColor.MmpDensityLowLight,
            midColor = TTColor.MmpDensityMidLight,
            highColor = TTColor.MmpDensityHighLight,
            medianStrokeColor = TTColor.MmpMedianStrokeLight,
            maxAlpha = MMP_MAX_ALPHA_LIGHT
        )
    }

internal fun sampleMmpDensityColorImpl(intensity: Float, isDarkTheme: Boolean): Color {
    if (!intensity.isFinite() || intensity <= MMP_MIN_VISIBLE_INTENSITY) return Color.Transparent
    val t = intensity.coerceIn(0f, 1f)
    val palette = resolveMmpDensityRampImpl(isDarkTheme)
    val base = if (t < MMP_MIDPOINT_INTENSITY) {
        val localT = (t / MMP_MIDPOINT_INTENSITY).coerceIn(0f, 1f)
        lerp(palette.lowColor, palette.midColor, localT)
    } else {
        val localT = ((t - MMP_MIDPOINT_INTENSITY) / MMP_HIGH_SPAN).coerceIn(0f, 1f)
        lerp(palette.midColor, palette.highColor, localT)
    }
    val alpha = (t.toDouble().pow(MMP_ALPHA_GAMMA).toFloat() * palette.maxAlpha)
        .coerceIn(0f, palette.maxAlpha)
    return base.copy(alpha = alpha)
}

internal fun getRadarThreatColorImpl(threatLevel: ThreatLevel): Color = when (threatLevel) {
    ThreatLevel.NONE -> TTColor.RadarClearGreen
    ThreatLevel.APPROACHING -> TTColor.RadarThreatAmber
    ThreatLevel.FAST_APPROACHING -> TTColor.RadarThreatRed
}

internal fun resolveChartWeekendBandColorImpl(colorScheme: ColorScheme): Color {
    val isDark = relativeLuminanceImpl(colorScheme.surface) < DARK_SURFACE_LUMINANCE_THRESHOLD
    val isAmoled = isDark &&
        relativeLuminanceImpl(colorScheme.background) < JOURNEY_AMOLED_LUMINANCE_THRESHOLD
    return when {
        isAmoled -> TTColor.ChartWeekendBandDark.copy(alpha = WEEKEND_BAND_ALPHA_AMOLED)
        isDark -> TTColor.ChartWeekendBandDark.copy(alpha = WEEKEND_BAND_ALPHA_DARK)
        else -> TTColor.ChartWeekendBandLight.copy(alpha = WEEKEND_BAND_ALPHA_LIGHT)
    }
}

internal fun resolveSportingJourneyPaletteImpl(
    colorScheme: ColorScheme
): TTColor.SportingJourneyPalette {
    val isDark = relativeLuminanceImpl(colorScheme.surface) < DARK_SURFACE_LUMINANCE_THRESHOLD
    val isAmoled = isDark &&
        relativeLuminanceImpl(colorScheme.background) < JOURNEY_AMOLED_LUMINANCE_THRESHOLD
    return when {
        isAmoled -> TTColor.SportingJourneyPalette(
            accent = TTColor.JourneyDarkAccent,
            accentContainer = TTColor.JourneyDarkAccentContainer,
            onAccentContainer = TTColor.JourneyDarkOnAccentContainer,
            heroSurface = TTColor.JourneyAmoledHeroSurface,
            statSurface = TTColor.JourneyAmoledStatSurface,
            cardSurface = TTColor.JourneyAmoledCardSurface,
            cardBorder = TTColor.JourneyAmoledBorder,
            progressTrack = TTColor.JourneyAmoledTrack,
            biologicalAccent = TTColor.JourneyDarkBioRed,
            powerAccent = TTColor.JourneyDarkPowerViolet,
            circadianAccent = TTColor.JourneyDarkCircadianCyan,
            explorerAccent = TTColor.VaultExplorerEmerald
        )
        isDark -> TTColor.SportingJourneyPalette(
            accent = TTColor.JourneyDarkAccent,
            accentContainer = TTColor.JourneyDarkAccentContainer,
            onAccentContainer = TTColor.JourneyDarkOnAccentContainer,
            heroSurface = TTColor.JourneyDarkHeroSurface,
            statSurface = TTColor.JourneyDarkStatSurface,
            cardSurface = TTColor.JourneyDarkCardSurface,
            cardBorder = TTColor.JourneyDarkBorder,
            progressTrack = TTColor.JourneyDarkTrack,
            biologicalAccent = TTColor.JourneyDarkBioRed,
            powerAccent = TTColor.JourneyDarkPowerViolet,
            circadianAccent = TTColor.JourneyDarkCircadianCyan,
            explorerAccent = TTColor.VaultExplorerEmerald
        )
        else -> TTColor.SportingJourneyPalette(
            accent = TTColor.JourneyLightAccent,
            accentContainer = TTColor.JourneyLightAccentContainer,
            onAccentContainer = TTColor.JourneyLightOnAccentContainer,
            heroSurface = TTColor.JourneyLightHeroSurface,
            statSurface = TTColor.JourneyLightStatSurface,
            cardSurface = TTColor.JourneyLightCardSurface,
            cardBorder = TTColor.JourneyLightBorder,
            progressTrack = TTColor.JourneyLightTrack,
            biologicalAccent = TTColor.JourneyLightBioRed,
            powerAccent = TTColor.JourneyLightPowerViolet,
            circadianAccent = TTColor.JourneyLightCircadianSky,
            explorerAccent = TTColor.JourneyLightExplorerEmerald
        )
    }
}

internal fun resolveEpicBadgeColorsImpl(isDark: Boolean): TTColor.EpicBadgeColors = if (isDark) {
    TTColor.EpicBadgeColors(
        container = TTColor.EpicContainerDark,
        onContainer = TTColor.EpicOnContainerDark,
        accent = TTColor.EpicAccentDark
    )
} else {
    TTColor.EpicBadgeColors(
        container = TTColor.EpicContainerLight,
        onContainer = TTColor.EpicOnContainerLight,
        accent = TTColor.EpicAccentLight
    )
}

internal fun resolvePodiumBadgeColorsImpl(place: Int, isDark: Boolean): TTColor.PodiumBadgeColors? =
    when (place) {
        PODIUM_PLACE_FIRST -> {
            val gold = resolveEpicBadgeColorsImpl(isDark)
            TTColor.PodiumBadgeColors(gold.container, gold.onContainer, gold.accent)
        }
        PODIUM_PLACE_SECOND -> if (isDark) {
            TTColor.PodiumBadgeColors(
                TTColor.PodiumSilverContainerDark,
                TTColor.PodiumSilverOnContainerDark,
                TTColor.PodiumSilverAccentDark
            )
        } else {
            TTColor.PodiumBadgeColors(
                TTColor.PodiumSilverContainerLight,
                TTColor.PodiumSilverOnContainerLight,
                TTColor.PodiumSilverAccentLight
            )
        }
        PODIUM_PLACE_THIRD -> if (isDark) {
            TTColor.PodiumBadgeColors(
                TTColor.PodiumBronzeContainerDark,
                TTColor.PodiumBronzeOnContainerDark,
                TTColor.PodiumBronzeAccentDark
            )
        } else {
            TTColor.PodiumBadgeColors(
                TTColor.PodiumBronzeContainerLight,
                TTColor.PodiumBronzeOnContainerLight,
                TTColor.PodiumBronzeAccentLight
            )
        }
        else -> null
    }

internal fun resolveWellnessPaletteImpl(isDarkTheme: Boolean): TTColor.WellnessChartPalette =
    if (isDarkTheme) {
        TTColor.WellnessChartPalette(
            sleepBar = TTColor.WellnessSleepBarDark,
            sleepTargetLine = TTColor.WellnessSleepTargetDark,
            sleepQuality = TTColor.WellnessSleepQualityDark,
            morningFeeling = TTColor.WellnessMorningFeelingDark,
            muscleSoreness = TTColor.WellnessSorenessDark,
            alcoholMild = TTColor.WellnessAlcoholMildDark,
            alcoholMildText = TTColor.WellnessAlcoholMildOnColor,
            alcoholModerate = TTColor.WellnessAlcoholModerateDark,
            alcoholModerateText = TTColor.WellnessAlcoholLightOnDark,
            alcoholHigh = TTColor.WellnessAlcoholHighDark,
            alcoholHighText = TTColor.WellnessAlcoholLightOnDark,
            tagSick = TTColor.WellnessTagSickDark,
            tagInjured = TTColor.WellnessTagInjuredDark,
            tagTravel = TTColor.WellnessTagTravelDark,
            tagRest = TTColor.WellnessTagRestDark
        )
    } else {
        TTColor.WellnessChartPalette(
            sleepBar = TTColor.WellnessSleepBarLight,
            sleepTargetLine = TTColor.WellnessSleepTargetLight,
            sleepQuality = TTColor.WellnessSleepQualityLight,
            morningFeeling = TTColor.WellnessMorningFeelingLight,
            muscleSoreness = TTColor.WellnessSorenessLight,
            alcoholMild = TTColor.WellnessAlcoholMildLight,
            alcoholMildText = TTColor.WellnessAlcoholMildOnColor,
            alcoholModerate = TTColor.WellnessAlcoholModerateLight,
            alcoholModerateText = TTColor.WellnessAlcoholDarkOnColor,
            alcoholHigh = TTColor.WellnessAlcoholHighLight,
            alcoholHighText = TTColor.WellnessAlcoholDarkOnColor,
            tagSick = TTColor.WellnessTagSickLight,
            tagInjured = TTColor.WellnessTagInjuredLight,
            tagTravel = TTColor.WellnessTagTravelLight,
            tagRest = TTColor.WellnessTagRestLight
        )
    }

internal fun resolveWheelCircumferenceChartPaletteImpl(
    isDarkTheme: Boolean
): TTColor.WheelCircumferenceChartPalette = if (isDarkTheme) {
    TTColor.WheelCircumferenceChartPalette(
        front = TTColor.TpmsFrontWheelDark,
        rear = TTColor.TpmsRearWheelDark,
        unspecified = TTColor.TpmsUnspecifiedWheelDark
    )
} else {
    TTColor.WheelCircumferenceChartPalette(
        front = TTColor.TpmsFrontWheelLight,
        rear = TTColor.TpmsRearWheelLight,
        unspecified = TTColor.TpmsUnspecifiedWheelLight
    )
}

internal fun resolveFootPodCalibrationChartPaletteImpl(
    isDarkTheme: Boolean
): TTColor.FootPodCalibrationChartPalette = if (isDarkTheme) {
    TTColor.FootPodCalibrationChartPalette(
        seriesLine = TTColor.TpmsFrontWheelDark,
        onlinePoint = TTColor.TpmsUnspecifiedWheelDark,
        postWorkoutPoint = TTColor.TpmsFrontWheelDark,
        manualPoint = TTColor.TpmsRearWheelDark,
        baselineReference = TTColor.FootPodBaselineDark
    )
} else {
    TTColor.FootPodCalibrationChartPalette(
        seriesLine = TTColor.TpmsFrontWheelLight,
        onlinePoint = TTColor.TpmsUnspecifiedWheelLight,
        postWorkoutPoint = TTColor.TpmsFrontWheelLight,
        manualPoint = TTColor.TpmsRearWheelLight,
        baselineReference = TTColor.FootPodBaselineLight
    )
}

internal fun getCarriageModeColorImpl(mode: PhoneCarriageMode): Color = when (mode) {
    PhoneCarriageMode.BIKE_HANDLEBAR -> TTColor.CarriageBikeHandlebar
    PhoneCarriageMode.BIKE_JERSEY_BACK -> TTColor.CarriageBikeJerseyBack
    PhoneCarriageMode.BIKE_FRONT_POCKET -> TTColor.CarriageBikeFrontPocket
    PhoneCarriageMode.RUN_WAIST_HIP -> TTColor.CarriageRunWaistHip
    PhoneCarriageMode.RUN_BICEP_ARM -> TTColor.CarriageRunBicepArm
    PhoneCarriageMode.RUN_HANDHELD -> TTColor.CarriageRunHandheld
    PhoneCarriageMode.WALKING_TRANSITION -> TTColor.CarriageWalkingTransition
    PhoneCarriageMode.STATIONARY -> TTColor.CarriageStationary
    PhoneCarriageMode.UNKNOWN -> TTColor.CarriageUnknown
}

internal fun runningFormBandColorImpl(bandIndex: Int, isDarkTheme: Boolean): Color =
    if (isDarkTheme) {
        when (bandIndex) {
            RUNNING_FORM_BAND_SUPERIOR -> TTColor.RunningFormSuperiorDark
            RUNNING_FORM_BAND_GOOD -> TTColor.RunningFormGoodDark
            RUNNING_FORM_BAND_AVERAGE -> TTColor.RunningFormAverageDark
            RUNNING_FORM_BAND_FAIR -> TTColor.RunningFormFairDark
            else -> TTColor.RunningFormHighDark
        }
    } else {
        when (bandIndex) {
            RUNNING_FORM_BAND_SUPERIOR -> TTColor.RunningFormSuperiorLight
            RUNNING_FORM_BAND_GOOD -> TTColor.RunningFormGoodLight
            RUNNING_FORM_BAND_AVERAGE -> TTColor.RunningFormAverageLight
            RUNNING_FORM_BAND_FAIR -> TTColor.RunningFormFairLight
            else -> TTColor.RunningFormHighLight
        }
    }

internal fun runningFormBandFillColorImpl(bandIndex: Int, isDarkTheme: Boolean): Color =
    if (!isDarkTheme && bandIndex == RUNNING_FORM_BAND_FAIR) {
        TTColor.RunningFormFairBandTintLight
    } else {
        runningFormBandColorImpl(bandIndex, isDarkTheme)
    }
