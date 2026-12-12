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

package com.atrainingtracker.trainingtracker.ui.tracking

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.RunningDynamicsMath
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.banalservice.sensor.formater.GroundContactBalanceFormatter
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.ui.map.RunningDynamicsChartMath
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import java.util.Locale
import kotlin.math.abs

/**
 * Physiological asymmetry tiers for Running Ground Contact Time (GCT) Balance (`REQ-TRK-103.2`, `ATT-8194`):
 * - [BALANCED]: dominant foot `<= 51.5%` (`|L - 50%| <= 1.5%`, green)
 * - [MODERATE]: `51.5% < dominant <= 52.5%` (`1.5% < |L - 50%| <= 2.5%`, amber)
 * - [SEVERE]: `dominant > 52.5%` (`|L - 50%| > 2.5%`, red)
 */
enum class GroundContactBalanceTier {
    BALANCED,
    MODERATE,
    SEVERE
}

/**
 * Immutable UI state for the bidirectional center-zero Running GCT Balance symmetry bar
 * (`REQ-TRK-103.2`, `REQ-REV-029.3`, `ATT-8194`).
 *
 * Follows Garmin FIT left-foot `%` convention: [leftPercent] in `[0, 100]` and
 * [rightPercent] = `100 - leftPercent`. On the forced-LTR bar (`L` left, `50.0%` center, `R` right),
 * [indicatorFraction] `< 0.5f` deflects left (Left dominant) and `> 0.5f` deflects right (Right dominant).
 */
@Immutable
data class GroundContactBalanceState(
    val leftPercent: Double,
    val rightPercent: Double,
    val deviationPercent: Double,
    val dominantSide: DominantSide,
    val tier: GroundContactBalanceTier,
    val indicatorFraction: Float?,
    val isStale: Boolean
)

/**
 * Pure calculation engine for Running Ground Contact Time Balance symmetry (`REQ-TRK-103.2`, `ATT-8194`).
 *
 * Zooms the center-zero gauge track across `±5.0%` (`55.0% L` at `0.0f` ... `50.0%` at `0.5f` ...
 * `55.0% R` at `1.0f`) so subtle running asymmetries (`> 51.5%` Moderate, `> 52.5%` Severe) are
 * immediately readable in both live Cockpit tiles and Aftermath summary cards.
 */
object GroundContactBalanceMath {

    const val CENTER_PERCENT: Double = 50.0
    const val FULL_PERCENT: Double = 100.0
    const val SCALE_HALF_SPAN_PCT: Double = 5.0
    const val MODERATE_ASYMMETRY_DOMINANT_PCT: Double = 51.5
    const val SEVERE_ASYMMETRY_DOMINANT_PCT: Double = 52.5
    const val BALANCED_EPSILON_PCT: Double = 0.05

    private const val MODERATE_DEVIATION_PCT: Double = MODERATE_ASYMMETRY_DOMINANT_PCT - CENTER_PERCENT
    private const val SEVERE_DEVIATION_PCT: Double = SEVERE_ASYMMETRY_DOMINANT_PCT - CENTER_PERCENT
    private const val FULL_SCALE_SPAN_PCT: Double = SCALE_HALF_SPAN_PCT * 2.0
    private const val CENTER_FRACTION_DOUBLE: Double = 0.5
    private const val BAND_GREEN: Int = 3
    private const val BAND_AMBER: Int = 4
    private const val BAND_RED: Int = 5

    /** Normalized tick positions for `51.5% L`, `52.5% L`, `51.5% R`, and `52.5% R`. */
    const val MODERATE_LEFT_TICK_FRACTION: Float = 0.35f
    const val MODERATE_RIGHT_TICK_FRACTION: Float = 0.65f
    const val SEVERE_LEFT_TICK_FRACTION: Float = 0.25f
    const val SEVERE_RIGHT_TICK_FRACTION: Float = 0.75f

    /**
     * Calculates [GroundContactBalanceState] from a raw Garmin FIT left-foot `%` reading.
     * Returns a dimmed stale state with `indicatorFraction = null` when null, non-finite, or outside `[0, 100]`.
     */
    fun calculateBalanceState(leftPercentValue: Number?): GroundContactBalanceState {
        val leftPct = leftPercentValue?.toDouble()
        if (!RunningDynamicsMath.isValidGroundContactBalancePct(leftPct)) {
            return GroundContactBalanceState(
                leftPercent = CENTER_PERCENT,
                rightPercent = CENTER_PERCENT,
                deviationPercent = 0.0,
                dominantSide = DominantSide.BALANCED,
                tier = GroundContactBalanceTier.BALANCED,
                indicatorFraction = null,
                isStale = true
            )
        }

        val clampedLeft = leftPct!!.coerceIn(0.0, FULL_PERCENT)
        val rightPct = (FULL_PERCENT - clampedLeft).coerceIn(0.0, FULL_PERCENT)
        val deviation = abs(clampedLeft - CENTER_PERCENT)
        val dominantSide = when {
            clampedLeft > CENTER_PERCENT + BALANCED_EPSILON_PCT -> DominantSide.LEFT
            clampedLeft < CENTER_PERCENT - BALANCED_EPSILON_PCT -> DominantSide.RIGHT
            else -> DominantSide.BALANCED
        }
        val tier = when {
            deviation > SEVERE_DEVIATION_PCT -> GroundContactBalanceTier.SEVERE
            deviation > MODERATE_DEVIATION_PCT -> GroundContactBalanceTier.MODERATE
            else -> GroundContactBalanceTier.BALANCED
        }

        // Left-dominant (> 50% L) deflects left (< 0.5f); Right-dominant (< 50% L) deflects right (> 0.5f).
        val fraction = (((CENTER_PERCENT - clampedLeft) / FULL_SCALE_SPAN_PCT) + CENTER_FRACTION_DOUBLE)
            .coerceIn(0.0, 1.0)
            .toFloat()

        return GroundContactBalanceState(
            leftPercent = clampedLeft,
            rightPercent = rightPct,
            deviationPercent = deviation,
            dominantSide = dominantSide,
            tier = tier,
            indicatorFraction = fraction,
            isStale = false
        )
    }

    /**
     * Resolves the theme-aware WCAG-compliant semantic color for [tier] via centralized [TTColor] tokens.
     */
    fun resolveTierColor(tier: GroundContactBalanceTier, isDarkTheme: Boolean): Color = when (tier) {
        GroundContactBalanceTier.BALANCED -> TTColor.runningFormBandColor(BAND_GREEN, isDarkTheme)
        GroundContactBalanceTier.MODERATE -> TTColor.runningFormBandColor(BAND_AMBER, isDarkTheme)
        GroundContactBalanceTier.SEVERE -> TTColor.runningFormBandColor(BAND_RED, isDarkTheme)
    }

    /**
     * Formats directional L/R balance text (e.g. `"51.8% L / 48.2% R"` or `"--"` when stale)
     * delegating to the canonical [GroundContactBalanceFormatter].
     */
    fun formatDirectionalBalance(
        state: GroundContactBalanceState,
        locale: Locale = Locale.getDefault(),
        leftLabel: String = "L",
        rightLabel: String = "R"
    ): String {
        if (state.isStale) return "--"
        return GroundContactBalanceFormatter().format(
            value = state.leftPercent,
            locale = locale,
            leftLabel = leftLabel,
            rightLabel = rightLabel
        )
    }
}

/**
 * Pure calculation engine building Garmin 5-tier physiological form [ZoneGaugeState]s for live
 * Running Dynamics Cockpit tiles (`VERTICAL_OSCILLATION`, `GROUND_CONTACT_TIME`, `VERTICAL_RATIO`)
 * (`REQ-TRK-103.3`, `ATT-8194`).
 */
object RunningDynamicsFormGaugeMath {

    private const val NUM_FORM_BANDS: Int = 5
    private const val REQUIRED_THRESHOLD_COUNT: Int = 4
    private const val DEFAULT_NEEDLE_FRACTION: Float = 0.5f
    private const val MIN_BAND_SPAN: Double = 1e-3
    private const val BAND_OFFSET_2: Double = 2.0
    private const val BAND_OFFSET_3: Double = 3.0
    private const val BAND_OFFSET_4: Double = 4.0
    private const val THRESHOLD_IDX_2: Int = 2
    private const val THRESHOLD_IDX_3: Int = 3
    private const val SEGMENT_WIDTH: Double = 1.0 / NUM_FORM_BANDS
    private val UNIFORM_WEIGHTS: List<Float> = List(NUM_FORM_BANDS) { 1f / NUM_FORM_BANDS }

    /** Default Light-theme fallback palette; [ZoneGaugeBar] resolves Light/Dark/AMOLED dynamically. */
    val FORM_SEGMENT_COLORS_LIGHT: List<Color> = (1..NUM_FORM_BANDS).map {
        TTColor.runningFormBandColor(it, isDarkTheme = false)
    }

    private val DEFAULT_FORM_BAND_LABELS: List<String> = listOf("Sup.", "Good", "Avg.", "Fair", "High")

    /**
     * Resolves localized 5-tier short physiological form labels (`R.string.running_form_band_1_short`..`5_short`)
     * with a safe English fallback for plain JVM tests.
     */
    fun resolveFormBandLabels(context: Context): List<String> = runCatching {
        listOf(
            context.getString(R.string.running_form_band_1_short),
            context.getString(R.string.running_form_band_2_short),
            context.getString(R.string.running_form_band_3_short),
            context.getString(R.string.running_form_band_4_short),
            context.getString(R.string.running_form_band_5_short)
        )
    }.getOrDefault(DEFAULT_FORM_BAND_LABELS)

    /** Returns `true` iff [sensorType] supports a 5-tier physiological Running Dynamics form gauge bar. */
    fun isFormGaugeSensor(sensorType: SensorType?): Boolean = when (sensorType) {
        SensorType.VERTICAL_OSCILLATION,
        SensorType.GROUND_CONTACT_TIME,
        SensorType.VERTICAL_RATIO -> true
        else -> false
    }

    /**
     * Resolves the 5-tier physiological form [ZoneGaugeState] for [sensorType] using [RunningDynamicsChartMath]
     * metric thresholds and `useRunningFormThemePalette = true` so [ZoneGaugeBar] adapts automatically to
     * Light, Dark, and AMOLED Cockpit themes without reading `SharedPreferences` on the 1-Hz sensor loop.
     *
     * @param rawValue Internal unit reading (`cm` for VO, `ms` for GCT, `%` for VR), or `null` when stale.
     */
    fun calculateFormZoneGaugeState(
        sensorType: SensorType,
        rawValue: Double?,
        formBandLabels: List<String>? = null
    ): ZoneGaugeState? {
        val thresholds = resolveMetricThresholds(sensorType) ?: return null
        val validValue = rawValue?.takeIf { it.isFinite() && it > 0.0 }
        val activeBand = validValue?.let { resolveActiveBand(sensorType, it) }
        val needleFraction = validValue?.let { computeFiveBandNeedleFraction(it, thresholds) }
        return ZoneGaugeState(
            segmentColors = FORM_SEGMENT_COLORS_LIGHT,
            needleFraction = needleFraction,
            activeZoneIndex = activeBand,
            segmentWeights = UNIFORM_WEIGHTS,
            zoneLabels = formBandLabels,
            useRunningFormThemePalette = true
        )
    }

    private fun resolveMetricThresholds(sensorType: SensorType): List<Double>? = when (sensorType) {
        SensorType.VERTICAL_OSCILLATION -> RunningDynamicsChartMath.verticalOscillationThresholds(MyUnits.METRIC)
        SensorType.GROUND_CONTACT_TIME -> RunningDynamicsChartMath.groundContactTimeThresholds()
        SensorType.VERTICAL_RATIO -> RunningDynamicsChartMath.verticalRatioThresholds()
        else -> null
    }

    private fun resolveActiveBand(sensorType: SensorType, validValue: Double): Int? = when (sensorType) {
        SensorType.VERTICAL_OSCILLATION -> RunningDynamicsChartMath.determineVerticalOscillationBand(
            displayValue = validValue,
            unit = MyUnits.METRIC
        )
        SensorType.GROUND_CONTACT_TIME -> RunningDynamicsChartMath.determineGroundContactTimeBand(validValue)
        SensorType.VERTICAL_RATIO -> RunningDynamicsChartMath.determineVerticalRatioBand(validValue)
        else -> null
    }

    /**
     * Resolves [GroundContactBalanceState] for a Cockpit tile when `sensorType == GROUND_CONTACT_BALANCE`
     * on `BSportType.RUN` and `showBar == true`, or `null` otherwise.
     */
    fun resolveCockpitGctBalanceState(
        sensorType: SensorType,
        sportType: BSportType,
        showBar: Boolean,
        rawValue: Number?
    ): GroundContactBalanceState? {
        if (!showBar || sportType != BSportType.RUN || sensorType != SensorType.GROUND_CONTACT_BALANCE) {
            return null
        }
        return GroundContactBalanceMath.calculateBalanceState(rawValue)
    }

    /**
     * Resolves a Running Dynamics form [ZoneGaugeState] for a Cockpit tile when `sportType == BSportType.RUN`,
     * `showBar == true`, and [sensorType] is one of `VERTICAL_OSCILLATION`, `GROUND_CONTACT_TIME`, or `VERTICAL_RATIO`.
     */
    fun resolveCockpitFormGaugeState(
        sensorType: SensorType,
        sportType: BSportType,
        showBar: Boolean,
        rawValue: Double?,
        formBandLabels: List<String>? = null
    ): ZoneGaugeState? {
        if (!showBar || sportType != BSportType.RUN || !isFormGaugeSensor(sensorType)) {
            return null
        }
        return calculateFormZoneGaugeState(
            sensorType = sensorType,
            rawValue = rawValue,
            formBandLabels = formBandLabels
        )
    }

    /**
     * Maps [value] continuously across 5 equal-width visual segments `[0.0..0.2..0.4..0.6..0.8..1.0]`
     * bounded by 4 monotonically increasing [thresholds].
     */
    internal fun computeFiveBandNeedleFraction(value: Double, thresholds: List<Double>): Float {
        if (thresholds.size < REQUIRED_THRESHOLD_COUNT || !value.isFinite()) return DEFAULT_NEEDLE_FRACTION
        val t1 = thresholds[0]
        val t2 = thresholds[1]
        val t3 = thresholds[THRESHOLD_IDX_2]
        val t4 = thresholds[THRESHOLD_IDX_3]
        val outerLowSpan = (t2 - t1).coerceAtLeast(MIN_BAND_SPAN)
        val outerHighSpan = (t4 - t3).coerceAtLeast(MIN_BAND_SPAN)

        val fraction = when {
            value < t1 -> {
                val norm = ((value - (t1 - outerLowSpan)) / outerLowSpan).coerceIn(0.0, 1.0)
                norm * SEGMENT_WIDTH
            }
            value < t2 -> {
                val norm = ((value - t1) / (t2 - t1).coerceAtLeast(MIN_BAND_SPAN)).coerceIn(0.0, 1.0)
                SEGMENT_WIDTH + norm * SEGMENT_WIDTH
            }
            value < t3 -> {
                val norm = ((value - t2) / (t3 - t2).coerceAtLeast(MIN_BAND_SPAN)).coerceIn(0.0, 1.0)
                BAND_OFFSET_2 * SEGMENT_WIDTH + norm * SEGMENT_WIDTH
            }
            value <= t4 -> {
                val norm = ((value - t3) / (t4 - t3).coerceAtLeast(MIN_BAND_SPAN)).coerceIn(0.0, 1.0)
                BAND_OFFSET_3 * SEGMENT_WIDTH + norm * SEGMENT_WIDTH
            }
            else -> {
                val norm = ((value - t4) / outerHighSpan).coerceIn(0.0, 1.0)
                BAND_OFFSET_4 * SEGMENT_WIDTH + norm * SEGMENT_WIDTH
            }
        }
        return fraction.coerceIn(0.0, 1.0).toFloat()
    }
}
