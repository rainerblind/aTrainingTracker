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

package com.atrainingtracker.trainingtracker.ui.map

import androidx.compose.runtime.Immutable
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.formater.GroundContactBalanceFormatter
import com.atrainingtracker.banalservice.sensor.formater.StepLengthFormatter
import com.atrainingtracker.banalservice.sensor.formater.VerticalOscillationFormatter
import com.atrainingtracker.banalservice.sensor.formater.VerticalRatioFormatter
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.HeartRateZoneThresholds
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.PowerZoneThresholds
import com.atrainingtracker.trainingtracker.ui.tracking.PedalPowerBalanceMath
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Selectable telemetry metrics for the collapsible bottom scrubber panel in full-screen workout map
 * mode (`REQ-MAP-070.2`, `ATT-9030`).
 *
 * Ordered by post-workout route-inspection priority: Elevation first (default when present),
 * followed by effort and kinematic telemetry streams.
 */
enum class FullScreenScrubberMetric {
    ELEVATION,
    HEART_RATE,
    POWER,
    PEDAL_POWER_BALANCE,
    SPEED_PACE,
    CADENCE,
    SLOPE,
    W_PRIME_BAL,
    HRV_DFA_A1,
    HRV_RMSSD,
    VERTICAL_OSCILLATION,
    GROUND_CONTACT_TIME,
    STEP_LENGTH,
    VERTICAL_RATIO,
    GROUND_CONTACT_BALANCE,
    TEMPERATURE
}

/**
 * Formatted live readout payload displayed in the floating scrub pill above the full-screen map
 * scrubber graph (`REQ-MAP-070.3`, `ATT-9030`).
 *
 * @property distanceText Formatted cumulative distance at the scrubbed point (e.g. `"14.20 km"`).
 * @property timeText Formatted elapsed duration when available (e.g. `"38:15"`), or `null` if zero/absent.
 * @property selectedMetricText Formatted primary value for the actively selected metric (e.g. `"285 W"`).
 * @property selectedZoneNumber Optional zone index (`1..5` for HR, `1..7` for Power) when thresholds apply.
 * @property secondaryContextItems Concise available context readouts for non-selected metrics.
 */
@Immutable
data class FullScreenScrubReadout(
    val distanceText: String,
    val timeText: String?,
    val selectedMetricText: String,
    val selectedZoneNumber: Int? = null,
    val secondaryContextItems: List<String> = emptyList()
)

private val SCRUBBER_METRIC_PREDICATES:
    List<Pair<FullScreenScrubberMetric, (List<PathPoint>, Boolean) -> Boolean>> = listOf(
    FullScreenScrubberMetric.ELEVATION to { path, _ ->
        path.any { it.altitude != null && it.altitude.isFinite() }
    },
    FullScreenScrubberMetric.HEART_RATE to { path, _ -> TelemetryMetricUtils.hasHeartRateData(path) },
    FullScreenScrubberMetric.POWER to { path, _ -> TelemetryMetricUtils.hasPowerData(path) },
    FullScreenScrubberMetric.PEDAL_POWER_BALANCE to { path, _ ->
        TelemetryMetricUtils.hasPedalPowerBalanceData(path)
    },
    FullScreenScrubberMetric.SPEED_PACE to { path, _ -> TelemetryMetricUtils.hasSpeedData(path) },
    FullScreenScrubberMetric.CADENCE to { path, _ -> TelemetryMetricUtils.hasCadenceData(path) },
    FullScreenScrubberMetric.SLOPE to { path, _ -> TelemetryMetricUtils.hasSlopeData(path) },
    FullScreenScrubberMetric.W_PRIME_BAL to { path, cpEnabled ->
        cpEnabled && TelemetryMetricUtils.hasWPrimeBalData(path)
    },
    FullScreenScrubberMetric.HRV_DFA_A1 to { path, _ -> TelemetryMetricUtils.hasHrvDfaA1Data(path) },
    FullScreenScrubberMetric.HRV_RMSSD to { path, _ -> TelemetryMetricUtils.hasHrvRmssdData(path) },
    FullScreenScrubberMetric.VERTICAL_OSCILLATION to { path, _ ->
        TelemetryMetricUtils.hasVerticalOscillationData(path)
    },
    FullScreenScrubberMetric.GROUND_CONTACT_TIME to { path, _ ->
        TelemetryMetricUtils.hasGroundContactTimeData(path)
    },
    FullScreenScrubberMetric.STEP_LENGTH to { path, _ -> TelemetryMetricUtils.hasStepLengthData(path) },
    FullScreenScrubberMetric.VERTICAL_RATIO to { path, _ -> TelemetryMetricUtils.hasVerticalRatioData(path) },
    FullScreenScrubberMetric.GROUND_CONTACT_BALANCE to { path, _ ->
        TelemetryMetricUtils.hasGroundContactBalanceData(path)
    },
    FullScreenScrubberMetric.TEMPERATURE to { path, _ -> TelemetryMetricUtils.hasTemperatureData(path) }
)

/**
 * Returns whether [FullScreenScrubberMetric] is enabled for UI display under [tuningConfig]
 * (`REQ-SET-152.3`, `ATT-10486`).
 */
fun FullScreenScrubberMetric.isEnabledIn(tuningConfig: TuningConfig): Boolean = when (this) {
    FullScreenScrubberMetric.STEP_LENGTH -> tuningConfig.showStepLength
    FullScreenScrubberMetric.VERTICAL_OSCILLATION -> tuningConfig.showVerticalOscillation
    FullScreenScrubberMetric.GROUND_CONTACT_TIME -> tuningConfig.showGroundContactTime
    FullScreenScrubberMetric.VERTICAL_RATIO -> tuningConfig.showVerticalRatio
    FullScreenScrubberMetric.GROUND_CONTACT_BALANCE -> tuningConfig.showGroundContactBalance
    FullScreenScrubberMetric.W_PRIME_BAL -> tuningConfig.enableCriticalPowerModel
    else -> true
}

/**
 * Returns all [FullScreenScrubberMetric] streams actually present in [path] with valid recorded
 * values (`REQ-MAP-070.2`). Requires at least 2 points to plot a scrubbable profile.
 */
fun resolveAvailableScrubberMetrics(
    path: List<PathPoint>?,
    enableCriticalPowerModel: Boolean = false
): List<FullScreenScrubberMetric> {
    if (path == null || path.size < 2) return emptyList()
    return SCRUBBER_METRIC_PREDICATES.mapNotNull { (metric, predicate) ->
        metric.takeIf { predicate(path, enableCriticalPowerModel) }
    }
}

/**
 * Returns available [FullScreenScrubberMetric] streams filtered by [tuningConfig] display visibility
 * (`REQ-SET-152.3`, `ATT-10486`).
 */
fun resolveAvailableScrubberMetrics(
    path: List<PathPoint>?,
    tuningConfig: TuningConfig
): List<FullScreenScrubberMetric> = resolveAvailableScrubberMetrics(
    path = path,
    enableCriticalPowerModel = tuningConfig.enableCriticalPowerModel
).filter { it.isEnabledIn(tuningConfig) }

/**
 * Selects the default metric for the full-screen scrubber: [FullScreenScrubberMetric.ELEVATION]
 * when present, otherwise the first available stream, or `null` when [available] is empty.
 */
fun resolveDefaultScrubberMetric(
    available: List<FullScreenScrubberMetric>
): FullScreenScrubberMetric? {
    if (available.isEmpty()) return null
    return if (FullScreenScrubberMetric.ELEVATION in available) {
        FullScreenScrubberMetric.ELEVATION
    } else {
        available.first()
    }
}

/**
 * Maps a non-elevation [FullScreenScrubberMetric] to its corresponding [TelemetryMetricType] for
 * [TelemetryMetricGraph], respecting [BSportType.RUN] pace vs speed presentation.
 */
fun FullScreenScrubberMetric.toTelemetryMetricType(bSportType: BSportType): TelemetryMetricType? = when (this) {
    FullScreenScrubberMetric.ELEVATION -> null
    FullScreenScrubberMetric.HEART_RATE -> TelemetryMetricType.HEART_RATE
    FullScreenScrubberMetric.POWER -> TelemetryMetricType.POWER
    FullScreenScrubberMetric.PEDAL_POWER_BALANCE -> TelemetryMetricType.PEDAL_POWER_BALANCE
    FullScreenScrubberMetric.SPEED_PACE -> if (bSportType == BSportType.RUN) {
        TelemetryMetricType.PACE
    } else {
        TelemetryMetricType.SPEED
    }
    FullScreenScrubberMetric.CADENCE -> TelemetryMetricType.CADENCE
    FullScreenScrubberMetric.SLOPE -> TelemetryMetricType.SLOPE
    FullScreenScrubberMetric.W_PRIME_BAL -> TelemetryMetricType.W_PRIME_BAL
    FullScreenScrubberMetric.HRV_DFA_A1 -> TelemetryMetricType.HRV_DFA_A1
    FullScreenScrubberMetric.HRV_RMSSD -> TelemetryMetricType.HRV_RMSSD
    FullScreenScrubberMetric.VERTICAL_OSCILLATION -> TelemetryMetricType.VERTICAL_OSCILLATION
    FullScreenScrubberMetric.GROUND_CONTACT_TIME -> TelemetryMetricType.GROUND_CONTACT_TIME
    FullScreenScrubberMetric.STEP_LENGTH -> TelemetryMetricType.STEP_LENGTH
    FullScreenScrubberMetric.VERTICAL_RATIO -> TelemetryMetricType.VERTICAL_RATIO
    FullScreenScrubberMetric.GROUND_CONTACT_BALANCE -> TelemetryMetricType.GROUND_CONTACT_BALANCE
    FullScreenScrubberMetric.TEMPERATURE -> TelemetryMetricType.TEMPERATURE
}

/**
 * Linearly interpolates altitude at [distanceMeters] along [path] in O(log N) time, falling back
 * to the nearest valid endpoint altitude when one neighbor is missing.
 */
fun interpolateScrubAltitude(
    path: List<PathPoint>,
    distanceMeters: Double
): Double? {
    if (path.isEmpty() || !distanceMeters.isFinite()) return null
    val floorIdx = TelemetryChartSearch.findFloorIndex(
        points = path,
        targetValue = distanceMeters,
        isTimeDomain = false
    ).coerceIn(0, path.lastIndex)
    val left = path[floorIdx]
    val right = path.getOrNull(floorIdx + 1)
    val leftAlt = left.altitude?.takeIf { it.isFinite() }
    val rightAlt = right?.altitude?.takeIf { it.isFinite() }
    val rightDist = right?.distance?.takeIf { it.isFinite() && left.distance.isFinite() && it > left.distance }
    return if (rightDist != null && leftAlt != null && rightAlt != null) {
        val rawFactor = (distanceMeters - left.distance) / (rightDist - left.distance)
        val factor = if (rawFactor.isFinite()) rawFactor.coerceIn(0.0, 1.0) else 0.0
        (leftAlt + factor * (rightAlt - leftAlt)).takeIf { it.isFinite() } ?: leftAlt
    } else {
        leftAlt ?: rightAlt
    }
}

private const val MAX_SECONDARY_CONTEXT_ITEMS = 4
private const val METERS_PER_KILOMETER = 1000.0
private const val MIN_RUN_PACE_SPEED_MPS = 0.55
private const val SECONDS_PER_MINUTE = 60
private const val MPS_TO_KMH = 3.6
private const val SECONDS_PER_HOUR = 3600.0

private data class ScrubCoreTexts(
    val altitudeValue: Double?,
    val elevationWithSlopeText: String?,
    val hrValue: Int?,
    val hrText: String?,
    val powerValue: Int?,
    val powerText: String?,
    val speedPaceText: String?,
    val cadenceText: String?,
    val slopeOnlyText: String?
)

private fun formatElevationWithSlope(
    altitudeValue: Double?,
    slopeValue: Double?,
    unit: MyUnits,
    locale: Locale
): String? = altitudeValue?.let { alt ->
    val altStr = formatScrubAltitude(alt, unit, locale)
    val slopeSuffix = slopeValue?.let { " (${formatScrubSlope(it, locale)})" }.orEmpty()
    "$altStr$slopeSuffix"
}

private fun Double?.takePositiveFinite(): Double? = this?.takeIf { it.isFinite() && it > 0.0 }

private fun Double?.takeNonNegativeFinite(): Double? = this?.takeIf { it.isFinite() && it >= 0.0 }

private fun buildScrubCoreTexts(
    point: PathPoint,
    bSportType: BSportType,
    unit: MyUnits,
    interpolatedAltitude: Double?,
    locale: Locale
): ScrubCoreTexts {
    val altitudeValue = interpolatedAltitude?.takeIf { it.isFinite() } ?: point.altitude?.takeIf { it.isFinite() }
    val slopeValue = point.slope?.takeIf { it.isFinite() }
    val hrValue = point.hr?.takeIf { it > 0 }
    val powerValue = point.power?.takeIf { it >= 0 }
    val speedValue = point.speedMps.takePositiveFinite()
    val cadenceValue = point.cadence?.takeIf { it > 0 }
    return ScrubCoreTexts(
        altitudeValue = altitudeValue,
        elevationWithSlopeText = formatElevationWithSlope(altitudeValue, slopeValue, unit, locale),
        hrValue = hrValue,
        hrText = hrValue?.let { "$it bpm" },
        powerValue = powerValue,
        powerText = powerValue?.let { "$it W" },
        speedPaceText = speedValue?.let { formatScrubSpeedOrPace(it, bSportType, unit, locale) },
        cadenceText = cadenceValue?.let { "$it rpm" },
        slopeOnlyText = slopeValue?.let { formatScrubSlope(it, locale) }
    )
}

private fun resolveSelectedScrubberZone(
    selectedMetric: FullScreenScrubberMetric,
    core: ScrubCoreTexts,
    hrZoneThresholds: HeartRateZoneThresholds?,
    powerZoneThresholds: PowerZoneThresholds?
): Int? = when (selectedMetric) {
    FullScreenScrubberMetric.HEART_RATE -> core.hrValue?.let { hr ->
        hrZoneThresholds?.takeIf { TelemetryZoneMath.isValidHeartRateThresholds(it) }?.let { thresholds ->
            TelemetryZoneMath.determineHeartRateZone(hr.toDouble(), thresholds)
        }
    }
    FullScreenScrubberMetric.POWER -> core.powerValue?.let { watts ->
        powerZoneThresholds?.takeIf { TelemetryZoneMath.isValidPowerThresholds(it) }?.let { thresholds ->
            TelemetryZoneMath.determinePowerZone(watts.toDouble(), thresholds)
        }
    }
    else -> null
}

private data class ScrubberBalanceFormatParams(
    val gctLeftLabel: String,
    val gctRightLabel: String,
    val pedalLeftLabel: String,
    val pedalRightLabel: String,
    val hasPowerChannel: Boolean
)

private fun formatSelectedScrubberMetricText(
    point: PathPoint,
    selectedMetric: FullScreenScrubberMetric,
    core: ScrubCoreTexts,
    unit: MyUnits,
    locale: Locale,
    balanceParams: ScrubberBalanceFormatParams
): String {
    val value: String? = when (selectedMetric) {
        FullScreenScrubberMetric.ELEVATION -> core.elevationWithSlopeText
        FullScreenScrubberMetric.HEART_RATE -> core.hrText
        FullScreenScrubberMetric.POWER -> core.powerText
        FullScreenScrubberMetric.SPEED_PACE -> core.speedPaceText
        FullScreenScrubberMetric.CADENCE -> core.cadenceText
        FullScreenScrubberMetric.SLOPE -> core.slopeOnlyText
        FullScreenScrubberMetric.W_PRIME_BAL,
        FullScreenScrubberMetric.HRV_DFA_A1,
        FullScreenScrubberMetric.HRV_RMSSD -> formatPhysiologyScrubberMetric(point, selectedMetric, locale)
        FullScreenScrubberMetric.VERTICAL_OSCILLATION,
        FullScreenScrubberMetric.GROUND_CONTACT_TIME,
        FullScreenScrubberMetric.STEP_LENGTH -> formatStrideScrubberMetric(point, selectedMetric, unit, locale)
        FullScreenScrubberMetric.VERTICAL_RATIO,
        FullScreenScrubberMetric.GROUND_CONTACT_BALANCE,
        FullScreenScrubberMetric.PEDAL_POWER_BALANCE,
        FullScreenScrubberMetric.TEMPERATURE ->
            formatFormAndTempScrubberMetric(
                point = point,
                selectedMetric = selectedMetric,
                unit = unit,
                locale = locale,
                balanceParams = balanceParams
            )
    }
    return value ?: "--"
}

private fun formatPhysiologyScrubberMetric(
    point: PathPoint,
    selectedMetric: FullScreenScrubberMetric,
    locale: Locale
): String? = when (selectedMetric) {
    FullScreenScrubberMetric.W_PRIME_BAL -> point.wPrimeBalKj.takeNonNegativeFinite()
        ?.let { String.format(locale, "%.1f kJ", it) }
    FullScreenScrubberMetric.HRV_DFA_A1 -> point.hrvDfaA1?.takeIf { it.isFinite() }
        ?.let { String.format(locale, "%.2f", it) }
    FullScreenScrubberMetric.HRV_RMSSD -> point.hrvRmssd.takeNonNegativeFinite()
        ?.let { String.format(locale, "%.1f ms", it) }
    else -> null
}

private fun formatStrideScrubberMetric(
    point: PathPoint,
    selectedMetric: FullScreenScrubberMetric,
    unit: MyUnits,
    locale: Locale
): String? = when (selectedMetric) {
    FullScreenScrubberMetric.VERTICAL_OSCILLATION -> point.verticalOscillationCm.takePositiveFinite()
        ?.let { VerticalOscillationFormatter().formatWithUnits(it, unit, locale) }
    FullScreenScrubberMetric.GROUND_CONTACT_TIME -> point.groundContactTimeMs.takePositiveFinite()
        ?.let { "${it.roundToInt()} ms" }
    FullScreenScrubberMetric.STEP_LENGTH -> point.stepLengthM.takePositiveFinite()
        ?.let { StepLengthFormatter().formatWithUnits(it, unit, locale) }
    else -> null
}

private fun formatFormAndTempScrubberMetric(
    point: PathPoint,
    selectedMetric: FullScreenScrubberMetric,
    unit: MyUnits,
    locale: Locale,
    balanceParams: ScrubberBalanceFormatParams
): String? = when (selectedMetric) {
    FullScreenScrubberMetric.VERTICAL_RATIO -> point.verticalRatioPct.takePositiveFinite()
        ?.let { VerticalRatioFormatter().formatWithUnits(it, locale) }
    FullScreenScrubberMetric.GROUND_CONTACT_BALANCE -> point.groundContactBalancePct
        .takePositiveFinite()
        ?.takeIf { it <= RunningDynamicsChartMath.GCT_BALANCE_MAX_PCT }
        ?.let {
            GroundContactBalanceFormatter().format(
                it,
                locale,
                balanceParams.gctLeftLabel,
                balanceParams.gctRightLabel
            )
        }
    FullScreenScrubberMetric.PEDAL_POWER_BALANCE -> point.pedalPowerBalancePct
        ?.takeIf {
            PedalPowerBalanceMath.isValidActiveBalanceSample(
                balancePct = it,
                powerWatts = point.power?.toDouble(),
                hasPowerChannel = balanceParams.hasPowerChannel
            )
        }
        ?.let {
            PedalPowerBalanceMath.formatLeftRightPair(
                it,
                balanceParams.pedalLeftLabel,
                balanceParams.pedalRightLabel
            )
        }
    FullScreenScrubberMetric.TEMPERATURE -> point.temperatureC?.takeIf { it.isFinite() }
        ?.let { RunningDynamicsChartMath.formatTemperatureWithUnits(it, unit, locale) }
    else -> null
}

private fun resolveElevationSecondaryItem(
    selectedMetric: FullScreenScrubberMetric,
    core: ScrubCoreTexts,
    unit: MyUnits,
    locale: Locale
): String? = when {
    selectedMetric == FullScreenScrubberMetric.ELEVATION -> null
    core.altitudeValue != null && selectedMetric == FullScreenScrubberMetric.SLOPE ->
        formatScrubAltitude(core.altitudeValue, unit, locale)
    core.altitudeValue != null -> core.elevationWithSlopeText
    selectedMetric != FullScreenScrubberMetric.SLOPE -> core.slopeOnlyText
    else -> null
}

private fun buildSecondaryScrubContext(
    selectedMetric: FullScreenScrubberMetric,
    core: ScrubCoreTexts,
    unit: MyUnits,
    locale: Locale
): List<String> {
    val candidates = listOf(
        resolveElevationSecondaryItem(selectedMetric, core, unit, locale),
        core.hrText.takeIf { selectedMetric != FullScreenScrubberMetric.HEART_RATE },
        core.powerText.takeIf { selectedMetric != FullScreenScrubberMetric.POWER },
        core.speedPaceText.takeIf { selectedMetric != FullScreenScrubberMetric.SPEED_PACE },
        core.cadenceText.takeIf { selectedMetric != FullScreenScrubberMetric.CADENCE }
    )
    return candidates.filterNotNull().take(MAX_SECONDARY_CONTEXT_ITEMS)
}

/**
 * Pure formatter constructing the live floating scrub readout payload (`Distance · Time · Selected Metric`
 * plus non-duplicating available secondary context) for [point] (`REQ-MAP-070.3`).
 */
fun formatFullScreenScrubReadout(
    point: PathPoint,
    selectedMetric: FullScreenScrubberMetric,
    bSportType: BSportType,
    unit: MyUnits = MyUnits.METRIC,
    interpolatedAltitude: Double? = point.altitude,
    hrZoneThresholds: HeartRateZoneThresholds? = null,
    powerZoneThresholds: PowerZoneThresholds? = null,
    locale: Locale = Locale.getDefault(),
    gctLeftLabel: String = "L",
    gctRightLabel: String = "R",
    pedalLeftLabel: String = gctLeftLabel,
    pedalRightLabel: String = gctRightLabel,
    hasPowerChannel: Boolean = point.power != null
): FullScreenScrubReadout {
    val distanceText = formatScrubDistance(point.distance, unit, locale)
    val timeText = point.timeSec.takeIf { it > 0L }?.let { ElevationProfileZoomMath.formatTimeTick(it) }
    val core = buildScrubCoreTexts(point, bSportType, unit, interpolatedAltitude, locale)
    val selectedZoneNumber = resolveSelectedScrubberZone(
        selectedMetric = selectedMetric,
        core = core,
        hrZoneThresholds = hrZoneThresholds,
        powerZoneThresholds = powerZoneThresholds
    )
    val selectedMetricText = formatSelectedScrubberMetricText(
        point = point,
        selectedMetric = selectedMetric,
        core = core,
        unit = unit,
        locale = locale,
        balanceParams = ScrubberBalanceFormatParams(
            gctLeftLabel = gctLeftLabel,
            gctRightLabel = gctRightLabel,
            pedalLeftLabel = pedalLeftLabel,
            pedalRightLabel = pedalRightLabel,
            hasPowerChannel = hasPowerChannel
        )
    )
    val secondaryContext = buildSecondaryScrubContext(selectedMetric, core, unit, locale)
    return FullScreenScrubReadout(
        distanceText = distanceText,
        timeText = timeText,
        selectedMetricText = selectedMetricText,
        selectedZoneNumber = selectedZoneNumber,
        secondaryContextItems = secondaryContext
    )
}

internal fun formatScrubDistance(
    distanceMeters: Double,
    unit: MyUnits,
    locale: Locale = Locale.getDefault()
): String {
    if (!distanceMeters.isFinite()) return "--"
    return when (unit) {
        MyUnits.METRIC -> {
            if (distanceMeters < METERS_PER_KILOMETER) {
                String.format(locale, "%.0f m", distanceMeters)
            } else {
                String.format(locale, "%.2f km", distanceMeters / METERS_PER_KILOMETER)
            }
        }
        MyUnits.IMPERIAL -> {
            val miles = distanceMeters / BANALService.METER_PER_MILE
            String.format(locale, "%.2f mi", miles)
        }
    }
}

internal fun formatScrubAltitude(
    altitudeMeters: Double,
    unit: MyUnits,
    locale: Locale = Locale.getDefault()
): String {
    if (!altitudeMeters.isFinite()) return "--"
    return when (unit) {
        MyUnits.METRIC -> String.format(locale, "%.0f m", altitudeMeters)
        MyUnits.IMPERIAL -> String.format(locale, "%.0f ft", altitudeMeters / BANALService.METER_PER_FOOT)
    }
}

internal fun formatScrubSlope(
    slopePercent: Double,
    locale: Locale = Locale.getDefault()
): String {
    if (!slopePercent.isFinite()) return "--"
    val sign = if (slopePercent > 0.0) "+" else ""
    return "$sign${String.format(locale, "%.1f", slopePercent)}%"
}

internal fun formatScrubSpeedOrPace(
    speedMps: Double,
    bSportType: BSportType,
    unit: MyUnits,
    locale: Locale = Locale.getDefault()
): String {
    if (!speedMps.isFinite() || speedMps <= 0.0) return "--"
    return if (bSportType == BSportType.RUN) {
        if (speedMps < MIN_RUN_PACE_SPEED_MPS) {
            "--"
        } else {
            val unitMeters = if (unit == MyUnits.IMPERIAL) BANALService.METER_PER_MILE else METERS_PER_KILOMETER
            val totalSeconds = (unitMeters / speedMps).roundToInt()
            val mins = totalSeconds / SECONDS_PER_MINUTE
            val secs = totalSeconds % SECONDS_PER_MINUTE
            val suffix = if (unit == MyUnits.IMPERIAL) "/mi" else "/km"
            String.format(locale, "%d:%02d %s", mins, secs, suffix)
        }
    } else {
        when (unit) {
            MyUnits.METRIC -> String.format(locale, "%.1f km/h", speedMps * MPS_TO_KMH)
            MyUnits.IMPERIAL ->
                String.format(locale, "%.1f mph", speedMps * SECONDS_PER_HOUR / BANALService.METER_PER_MILE)
        }
    }
}
