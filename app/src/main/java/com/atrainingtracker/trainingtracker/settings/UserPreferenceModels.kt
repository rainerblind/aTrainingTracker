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

package com.atrainingtracker.trainingtracker.settings

import androidx.annotation.StringRes
import com.atrainingtracker.R
import com.atrainingtracker.util.safeEnumValueOfOrNull

/**
 * Configurable display modes for the workout lap overview section in detailed workout cards
 * (`REQ-UI-229`, `REQ-ARC-012.2`).
 */
enum class LapDisplayMode {
    TABLE_ONLY,
    VISUALIZER_ONLY
}

private const val PHOTO_THUMBNAIL_SMALL_DP = 56
private const val PHOTO_THUMBNAIL_MEDIUM_DP = 76
private const val PHOTO_THUMBNAIL_LARGE_DP = 104

/**
 * Configurable thumbnail display sizes for workout photo strips (`REQ-UI-414.6`, `REQ-ARC-012.2`).
 */
enum class PhotoThumbnailSize(
    val dpSize: Int,
    @StringRes val labelRes: Int
) {
    SMALL(PHOTO_THUMBNAIL_SMALL_DP, R.string.settings_workout_photos_size_small),
    MEDIUM(PHOTO_THUMBNAIL_MEDIUM_DP, R.string.settings_workout_photos_size_medium),
    LARGE(PHOTO_THUMBNAIL_LARGE_DP, R.string.settings_workout_photos_size_large);

    companion object {
        val DEFAULT = MEDIUM
    }
}

/**
 * Display modes for zone distribution cards (`REQ-UI-372`, `REQ-ARC-012.2`).
 */
enum class ZoneCardDisplayMode {
    STACKED_BAR,
    COLUMNS,
    HISTOGRAM,
    @Deprecated("Legacy alias for COLUMNS", ReplaceWith("COLUMNS"))
    FIVE_ZONES;

    fun resolveWithHistogramFallback(hasHistogram: Boolean): ZoneCardDisplayMode =
        if (this == HISTOGRAM && !hasHistogram) COLUMNS else this
}

/**
 * Context for rendering workout sections (`REQ-UI-255`, `REQ-ARC-012.2`).
 */
enum class WorkoutDisplayContext {
    LIST_CARD,
    FULL_DETAIL
}

/**
 * Enumeration of customizable workout sections displayed in workout summary cards
 * and detailed aftermath views (`REQ-UI-255`, `REQ-ARC-012.2`).
 */
enum class WorkoutSectionType(@StringRes val titleRes: Int) {
    RPE_AND_FEEL(R.string.settings_workout_card_rpe_feel),
    DETAILS(R.string.workout_detail_section_details),
    DESCRIPTION(R.string.settings_workout_card_description),
    EXTREMA(R.string.settings_workout_card_extrema),
    LAPS(R.string.settings_workout_card_laps),
    STRAVA(R.string.settings_workout_card_strava),
    MAP(R.string.settings_workout_card_map),
    ELEVATION(R.string.settings_workout_card_elevation),
    CHARTS(R.string.settings_workout_card_charts),
    ZONES(R.string.settings_workout_card_zones),
    GRADE_DISTRIBUTION(R.string.settings_workout_card_grade_distribution),
    HRV(R.string.settings_workout_card_hrv),
    EXPORT_STATUS(R.string.export_status),
    PHOTOS(R.string.settings_workout_card_photos);

    companion object {
        val DEFAULT_ORDER: List<WorkoutSectionType> = listOf(
            RPE_AND_FEEL,
            DETAILS,
            DESCRIPTION,
            EXTREMA,
            PHOTOS,
            MAP,
            ELEVATION,
            CHARTS,
            ZONES,
            GRADE_DISTRIBUTION,
            HRV,
            LAPS,
            EXPORT_STATUS,
            STRAVA
        )

        fun fromSerializedString(serialized: String?): List<WorkoutSectionType> {
            val parsed = serialized
                ?.takeIf { it.isNotBlank() }
                ?.split(",")
                ?.mapNotNull { name -> runCatching { valueOf(name.trim()) }.getOrNull() }
                ?.distinct()
                .orEmpty()
            if (parsed.isEmpty()) return DEFAULT_ORDER

            val withDetails = if (DETAILS !in parsed) {
                val mutable = parsed.toMutableList()
                val insertAt = if (mutable.firstOrNull() == PHOTOS) 1 else 0
                mutable.add(insertAt, DETAILS)
                mutable
            } else {
                parsed
            }

            val withRpeFeel = if (RPE_AND_FEEL !in withDetails) {
                listOf(RPE_AND_FEEL) + withDetails
            } else {
                withDetails
            }

            val missing = entries.filter { it !in withRpeFeel }
            return withRpeFeel + missing
        }

        fun toSerializedString(order: List<WorkoutSectionType>): String =
            order.joinToString(",") { it.name }
    }
}

/**
 * Persisted telemetry chart kinds in Workout Details `CHARTS` (`REQ-PER-044.4`, `REQ-ARC-012.2`).
 */
enum class TelemetryChartKind {
    SPEED_PACE,
    SLOPE,
    CADENCE,
    POWER,
    PEDAL_POWER_BALANCE,
    HEART_RATE,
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

val DEFAULT_TELEMETRY_CHART_ORDER: List<TelemetryChartKind> = TelemetryChartKind.entries

fun normalizeTelemetryChartOrder(rawOrder: List<TelemetryChartKind>): List<TelemetryChartKind> {
    if (rawOrder.isEmpty()) return DEFAULT_TELEMETRY_CHART_ORDER
    val seen = LinkedHashSet<TelemetryChartKind>(TelemetryChartKind.entries.size)
    rawOrder.forEach { seen.add(it) }
    DEFAULT_TELEMETRY_CHART_ORDER.forEach { seen.add(it) }
    return seen.toList()
}

fun decodeTelemetryChartOrder(rawEncoded: String?): List<TelemetryChartKind> {
    if (rawEncoded.isNullOrBlank()) return DEFAULT_TELEMETRY_CHART_ORDER
    val parsed = rawEncoded
        .split(",")
        .mapNotNull { token -> safeEnumValueOfOrNull<TelemetryChartKind>(token.trim()) }
    return normalizeTelemetryChartOrder(parsed)
}

fun encodeTelemetryChartOrder(order: List<TelemetryChartKind>): String =
    normalizeTelemetryChartOrder(order).joinToString(",") { it.name }

fun orderAvailableTelemetryChartKinds(
    availableKinds: List<TelemetryChartKind>,
    persistedOrder: List<TelemetryChartKind>
): List<TelemetryChartKind> {
    if (availableKinds.size <= 1) return availableKinds
    val availableSet = availableKinds.toSet()
    return normalizeTelemetryChartOrder(persistedOrder).filter { it in availableSet }
}

fun moveTelemetryChartInOrder(
    fullOrder: List<TelemetryChartKind>,
    visibleAvailableOrder: List<TelemetryChartKind>,
    fromAvailableIndex: Int,
    toAvailableIndex: Int
): List<TelemetryChartKind> {
    val normalized = normalizeTelemetryChartOrder(fullOrder).toMutableList()
    val validMove = fromAvailableIndex in visibleAvailableOrder.indices &&
        toAvailableIndex in visibleAvailableOrder.indices &&
        fromAvailableIndex != toAvailableIndex
    if (!validMove) return normalized

    val movingKind = visibleAvailableOrder[fromAvailableIndex]
    val targetKind = visibleAvailableOrder[toAvailableIndex]
    if (normalized.remove(movingKind)) {
        val targetFullIndex = normalized.indexOf(targetKind)
        val insertIndex = when {
            targetFullIndex < 0 -> normalized.size
            toAvailableIndex < fromAvailableIndex -> targetFullIndex
            else -> targetFullIndex + 1
        }
        normalized.add(insertIndex.coerceIn(0, normalized.size), movingKind)
    }
    return normalized
}

fun isDefaultTelemetryChartOrder(order: List<TelemetryChartKind>): Boolean =
    normalizeTelemetryChartOrder(order) == DEFAULT_TELEMETRY_CHART_ORDER

/**
 * Toggleable spatial overlay layers available in the full-screen workout map mode (`REQ-MAP-069.3`).
 */
enum class WorkoutMapSpatialLayer {
    PRIMARY_TRACK,
    SEGMENTS,
    ROUTES,
    MARKERS,
    CLIMBS,
    LAP_HIGHLIGHTS,
    PHOTOS;

    companion object {
        @JvmField
        val DEFAULT_ENABLED: Set<WorkoutMapSpatialLayer> = setOf(
            PRIMARY_TRACK,
            SEGMENTS,
            ROUTES,
            MARKERS,
            LAP_HIGHLIGHTS,
            PHOTOS
        )
    }
}

/**
 * Mutually exclusive base-map tile styles available in the full-screen workout map mode (`REQ-MAP-069.3`).
 */
enum class WorkoutBaseMapType {
    NORMAL,
    TERRAIN,
    SATELLITE,
    HYBRID;

    companion object {
        val DEFAULT: WorkoutBaseMapType = TERRAIN

        fun defaultForTheme(isDark: Boolean): WorkoutBaseMapType =
            if (isDark) NORMAL else TERRAIN
    }
}

/**
 * Persisted configuration for full-screen workout map spatial overlays and base-map type (`REQ-MAP-069.3`).
 */
data class WorkoutMapLayerConfig(
    val enabledLayers: Set<WorkoutMapSpatialLayer> = WorkoutMapSpatialLayer.DEFAULT_ENABLED,
    val baseMapType: WorkoutBaseMapType? = null
) {
    fun effectiveBaseMapType(isDark: Boolean): WorkoutBaseMapType =
        baseMapType ?: WorkoutBaseMapType.defaultForTheme(isDark)
}
