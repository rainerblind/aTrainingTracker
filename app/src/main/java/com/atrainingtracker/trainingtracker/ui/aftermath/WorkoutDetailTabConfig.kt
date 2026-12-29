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

package com.atrainingtracker.trainingtracker.ui.aftermath

import androidx.annotation.StringRes
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.WorkoutDetailPreferences
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * Enumeration of all 18 assignable sections in the multi-tab Workout Details screen
 * (`REQ-UI-408.1` / `ATT-3920`, `REQ-REV-023` / `ATT-9765`, `REQ-WKO-043` / `ATT-9904`, `REQ-REV-029` / `ATT-8194`).
 *
 * Note: [WorkoutSectionType] (14 values) remains unchanged for the Workout Summary list card (`WorkoutSummary.kt`),
 * where detail-only sections (`RUNNING_DYNAMICS`, `ACTIVITY_CARRIAGE_BAR`, `POWER_CURVE`, `PAUSES`) return `null` from [toWorkoutSectionTypeOrNull].
 */
enum class WorkoutDetailSectionType(@StringRes val labelRes: Int) {
    RPE_AND_FEEL(R.string.settings_workout_card_rpe_feel),
    DETAILS(R.string.workout_detail_section_details),
    RUNNING_DYNAMICS(R.string.workout_detail_section_running_dynamics),
    DESCRIPTION(R.string.settings_workout_card_description),
    EXTREMA(R.string.settings_workout_card_extrema),
    MAP(R.string.settings_workout_card_map),
    ACTIVITY_CARRIAGE_BAR(R.string.workout_detail_section_activity_carriage_bar),
    ELEVATION(R.string.settings_workout_card_elevation),
    CHARTS(R.string.settings_workout_card_charts),
    ZONES(R.string.settings_workout_card_zones),
    GRADE_DISTRIBUTION(R.string.settings_workout_card_grade_distribution),
    POWER_CURVE(R.string.workout_mmp_card_title),
    HRV(R.string.settings_workout_card_hrv),
    LAPS(R.string.settings_workout_card_laps),
    STRAVA(R.string.settings_workout_card_strava),
    PAUSES(R.string.workout_detail_section_pauses),
    EXPORT_STATUS(R.string.export_status),
    PHOTOS(R.string.settings_workout_card_photos);

    /**
     * Maps this [WorkoutDetailSectionType] to its corresponding [WorkoutSectionType] (REQ-UI-499.1 / ATT-6213).
     */
    fun toWorkoutSectionTypeOrNull(): WorkoutSectionType? = when (this) {
        RPE_AND_FEEL -> WorkoutSectionType.RPE_AND_FEEL
        DETAILS -> WorkoutSectionType.DETAILS
        RUNNING_DYNAMICS -> null
        DESCRIPTION -> WorkoutSectionType.DESCRIPTION
        EXTREMA -> WorkoutSectionType.EXTREMA
        MAP -> WorkoutSectionType.MAP
        ACTIVITY_CARRIAGE_BAR -> null
        ELEVATION -> WorkoutSectionType.ELEVATION
        CHARTS -> WorkoutSectionType.CHARTS
        ZONES -> WorkoutSectionType.ZONES
        GRADE_DISTRIBUTION -> WorkoutSectionType.GRADE_DISTRIBUTION
        POWER_CURVE -> null
        HRV -> WorkoutSectionType.HRV
        LAPS -> WorkoutSectionType.LAPS
        STRAVA -> WorkoutSectionType.STRAVA
        PAUSES -> null
        EXPORT_STATUS -> WorkoutSectionType.EXPORT_STATUS
        PHOTOS -> WorkoutSectionType.PHOTOS
    }
}

/**
 * Maps a [WorkoutSectionType] to its corresponding [WorkoutDetailSectionType] (REQ-UI-499.1 / ATT-6213).
 */
fun WorkoutSectionType.toWorkoutDetailSectionType(): WorkoutDetailSectionType = when (this) {
    WorkoutSectionType.RPE_AND_FEEL -> WorkoutDetailSectionType.RPE_AND_FEEL
    WorkoutSectionType.DETAILS -> WorkoutDetailSectionType.DETAILS
    WorkoutSectionType.DESCRIPTION -> WorkoutDetailSectionType.DESCRIPTION
    WorkoutSectionType.EXTREMA -> WorkoutDetailSectionType.EXTREMA
    WorkoutSectionType.LAPS -> WorkoutDetailSectionType.LAPS
    WorkoutSectionType.STRAVA -> WorkoutDetailSectionType.STRAVA
    WorkoutSectionType.MAP -> WorkoutDetailSectionType.MAP
    WorkoutSectionType.ELEVATION -> WorkoutDetailSectionType.ELEVATION
    WorkoutSectionType.CHARTS -> WorkoutDetailSectionType.CHARTS
    WorkoutSectionType.ZONES -> WorkoutDetailSectionType.ZONES
    WorkoutSectionType.GRADE_DISTRIBUTION -> WorkoutDetailSectionType.GRADE_DISTRIBUTION
    WorkoutSectionType.HRV -> WorkoutDetailSectionType.HRV
    WorkoutSectionType.EXPORT_STATUS -> WorkoutDetailSectionType.EXPORT_STATUS
    WorkoutSectionType.PHOTOS -> WorkoutDetailSectionType.PHOTOS
}

/**
 * Derives a complete 9-element [WorkoutSectionType] summary order from a list of [WorkoutDetailTabConfig] tabs,
 * appending any unassigned sections from [fallbackOrder] so zero summary sections are lost (`REQ-UI-408.2`).
 */
fun deriveSummarySectionOrder(
    tabs: List<WorkoutDetailTabConfig>,
    fallbackOrder: List<WorkoutSectionType> = WorkoutSectionType.DEFAULT_ORDER
): List<WorkoutSectionType> {
    val fromTabs = tabs
        .flatMap { it.normalizedSections }
        .mapNotNull { it.toWorkoutSectionTypeOrNull() }
        .distinct()
    val missing = fallbackOrder.filter { it !in fromTabs } +
        WorkoutSectionType.entries.filter { it !in fromTabs && it !in fallbackOrder }
    return (fromTabs + missing).distinct()
}

/**
 * Preset tab archetypes providing localized default titles (`REQ-UI-408.1`).
 */
enum class WorkoutDetailTabPreset(@StringRes val defaultTitleRes: Int) {
    OVERVIEW(R.string.workout_detail_tab_overview),
    MAP_AND_GRAPHS(R.string.workout_detail_tab_map_graphs),
    ZONES(R.string.workout_detail_tab_zones),
    POWER_CURVE(R.string.workout_detail_tab_power_curve),
    HRV(R.string.workout_detail_tab_hrv),
    LAPS_AND_SEGMENTS(R.string.workout_detail_tab_laps_segments),
    PAUSES(R.string.workout_detail_tab_pauses),
    CUSTOM(R.string.workout_detail_tab_custom_default)
}

/**
 * Conflict-free per-tab layout modes (`REQ-UI-408.3`):
 * - [MODE_A_CARD_SCROLL]: No `MAP` in tab -> single unified vertical scroll column (with sticky zoom toolbar if `ELEVATION` or `CHARTS` are present).
 * - [MODE_B_SPLIT_MAP]: `MAP` + at least one other section -> `MAP` pinned at top (`index 0`), `SplitPaneDivider`, and a single lower scrollable pane.
 * - [MODE_C_FULL_MAP]: Only `MAP` in tab -> 100% height map without `SplitPaneDivider` or lower scroll pane.
 */
enum class WorkoutDetailTabLayoutMode {
    MODE_A_CARD_SCROLL,
    MODE_B_SPLIT_MAP,
    MODE_C_FULL_MAP
}

/**
 * Per-workout data availability flags used to auto-hide empty tabs and evaluate gesture isolation (`REQ-UI-408.4`).
 */
data class WorkoutDetailSectionAvailability(
    val hasRpeAndFeel: Boolean = false,
    val hasDetails: Boolean = true,
    val hasRunningDynamics: Boolean = false,
    val hasDescription: Boolean = false,
    val hasExtrema: Boolean = false,
    val hasMap: Boolean = false,
    val hasActivityCarriageBar: Boolean = false,
    val hasElevation: Boolean = false,
    val hasCharts: Boolean = false,
    val hasZones: Boolean = false,
    val hasGradeDistribution: Boolean = false,
    val hasPowerCurve: Boolean = false,
    val hasHrv: Boolean = false,
    val hasLaps: Boolean = false,
    val hasStrava: Boolean = false,
    val hasPauses: Boolean = false,
    val hasExportStatus: Boolean = false,
    val hasPhotos: Boolean = false
) {
    /**
     * Returns whether [section] has non-empty data for the current workout (`REQ-UI-414.1`).
     * Tab section assignment in [WorkoutDetailTabConfig] is the sole authoritative configuration
     * source for the Workout Details screen; legacy boolean flags in [detailPreferences] are ignored.
     */
    fun isSectionActive(
        section: WorkoutDetailSectionType,
        @Suppress("UNUSED_PARAMETER") detailPreferences: WorkoutDetailPreferences = WorkoutDetailPreferences()
    ): Boolean = when (section) {
        WorkoutDetailSectionType.RPE_AND_FEEL -> hasRpeAndFeel
        WorkoutDetailSectionType.DETAILS -> hasDetails
        WorkoutDetailSectionType.RUNNING_DYNAMICS -> hasRunningDynamics
        WorkoutDetailSectionType.DESCRIPTION -> hasDescription
        WorkoutDetailSectionType.EXTREMA -> hasExtrema
        WorkoutDetailSectionType.MAP -> hasMap
        WorkoutDetailSectionType.ACTIVITY_CARRIAGE_BAR -> hasActivityCarriageBar
        WorkoutDetailSectionType.ELEVATION -> hasElevation
        WorkoutDetailSectionType.CHARTS -> hasCharts
        WorkoutDetailSectionType.ZONES -> hasZones
        WorkoutDetailSectionType.GRADE_DISTRIBUTION -> hasGradeDistribution
        WorkoutDetailSectionType.POWER_CURVE -> hasPowerCurve
        WorkoutDetailSectionType.HRV -> hasHrv
        WorkoutDetailSectionType.LAPS -> hasLaps
        WorkoutDetailSectionType.STRAVA -> hasStrava
        WorkoutDetailSectionType.PAUSES -> hasPauses
        WorkoutDetailSectionType.EXPORT_STATUS -> hasExportStatus
        WorkoutDetailSectionType.PHOTOS -> hasPhotos
    }

    companion object {
        /**
         * Computes [WorkoutDetailSectionAvailability] from workout domain data and computed telemetry flags (`REQ-UI-408.4`).
         */
        @Suppress("LongParameterList")
        fun fromWorkoutState(
            workoutData: WorkoutData,
            showMap: Boolean,
            hasGpsTrack: Boolean,
            hasTracklessAltitude: Boolean,
            hasAltitudeData: Boolean,
            hasTelemetrySeries: Boolean,
            hasZonesData: Boolean,
            hasLapsData: Boolean,
            hasPhotos: Boolean = true,
            hasGradeDistribution: Boolean = false,
            hasPowerCurve: Boolean = false,
            hasHrvData: Boolean = false,
            hasActivityCarriageBar: Boolean = false,
            hasPauses: Boolean = false,
            tuningConfig: TuningConfig? = null,
            hasRunningDynamics: Boolean = workoutData.bSportType != com.atrainingtracker.banalservice.BSportType.BIKE &&
                (if (tuningConfig != null) {
                    workoutData.runningDynamicsSummary?.filterVisible(tuningConfig)
                } else {
                    workoutData.runningDynamicsSummary
                })?.hasAnyMetric == true
        ): WorkoutDetailSectionAvailability {
            val desc = workoutData.descriptionData
            val hasDescriptionContent = !desc.description.isNullOrBlank() ||
                !desc.goal.isNullOrBlank() ||
                !desc.method.isNullOrBlank()
            val visibleExtrema = if (tuningConfig != null) {
                workoutData.extremaData.filterVisibleRunningDynamics(tuningConfig)
            } else {
                workoutData.extremaData
            }
            return WorkoutDetailSectionAvailability(
                hasRpeAndFeel = workoutData.rpe != null || workoutData.feel != null,
                hasDetails = true,
                hasRunningDynamics = workoutData.bSportType != com.atrainingtracker.banalservice.BSportType.BIKE &&
                    hasRunningDynamics,
                hasDescription = hasDescriptionContent,
                hasExtrema = visibleExtrema.dataRows.isNotEmpty(),
                hasMap = showMap && hasGpsTrack,
                hasActivityCarriageBar = hasActivityCarriageBar,
                hasElevation = (hasGpsTrack || hasTracklessAltitude) && hasAltitudeData,
                hasCharts = hasTelemetrySeries,
                hasZones = hasZonesData,
                hasGradeDistribution = hasGradeDistribution,
                hasPowerCurve = hasPowerCurve,
                hasHrv = hasHrvData,
                hasLaps = hasLapsData,
                hasStrava = !workoutData.stravaActivityData.isNullOrBlank(),
                hasPauses = hasPauses,
                hasExportStatus = workoutData.exportStatuses.any { it.hasContent },
                hasPhotos = hasPhotos
            )
        }
    }
}

/**
 * Immutable configuration for a single tab in the Workout Details view (`REQ-UI-408`).
 */
data class WorkoutDetailTabConfig(
    val id: String,
    val preset: WorkoutDetailTabPreset,
    val customTitle: String = "",
    val sections: List<WorkoutDetailSectionType>
) {
    /**
     * Deduplicated sections list with [WorkoutDetailSectionType.MAP] strictly pinned at index `0` whenever present (`REQ-UI-408.3`).
     */
    val normalizedSections: List<WorkoutDetailSectionType>
        get() = normalizeTabSections(sections)

    /**
     * Explicitly validates and normalizes this tab configuration, enforcing the "Map-at-top" (`index 0`) invariant
     * and deduplicating assigned sections (`REQ-UI-408.3` / `REQ-UI-408.5`).
     */
    fun validateConfig(): WorkoutDetailTabConfig = copy(sections = normalizeTabSections(sections))

    /**
     * Resolves the conflict-free layout mode for this tab based on its [normalizedSections] (`REQ-UI-408.3`).
     */
    val layoutMode: WorkoutDetailTabLayoutMode
        get() = resolveTabLayoutMode(normalizedSections)

    /**
     * Evaluates the effective layout mode for the current workout given [availability] and [detailPreferences].
     */
    fun effectiveLayoutMode(
        availability: WorkoutDetailSectionAvailability,
        detailPreferences: WorkoutDetailPreferences = WorkoutDetailPreferences()
    ): WorkoutDetailTabLayoutMode {
        val activeSections = normalizedSections.filter { availability.isSectionActive(it, detailPreferences) }
        return resolveTabLayoutMode(activeSections.ifEmpty { normalizedSections })
    }

    /**
     * Evaluates whether horizontal pager swipe should be isolated (`userScrollEnabled = false`)
     * to protect 2D map panning and horizontal telemetry chart scrubbing (`REQ-UI-408.4`).
     *
     * Supports hit-test & edge-gutter arbitration:
     * - Returns `false` when the tab has no active `MAP`, `ELEVATION`, or `CHARTS` for the workout.
     * - Returns `false` when the touch starts within [edgeSwipeGutterDp] of the left or right screen edge.
     * - Returns `false` when [isTouchingInteractiveCanvas] is `false` (e.g., user is touching non-chart cards in the lower pane of a `MODE_B_SPLIT_MAP` tab).
     * - Returns `true` when actively touching the Map viewport or Elevation/Telemetry chart canvases.
     */
    fun requiresHorizontalGestureIsolation(
        availability: WorkoutDetailSectionAvailability,
        detailPreferences: WorkoutDetailPreferences = WorkoutDetailPreferences(),
        isTouchingInteractiveCanvas: Boolean = true,
        touchXDp: Float? = null,
        screenWidthDp: Float? = null,
        edgeSwipeGutterDp: Float = 32f
    ): Boolean {
        if (touchXDp != null && screenWidthDp != null && screenWidthDp > edgeSwipeGutterDp * 2f) {
            if (touchXDp <= edgeSwipeGutterDp || touchXDp >= screenWidthDp - edgeSwipeGutterDp) {
                return false
            }
        }
        if (!isTouchingInteractiveCanvas) {
            return false
        }
        val activeSections = normalizedSections.filter { availability.isSectionActive(it, detailPreferences) }
        return activeSections.any {
            it == WorkoutDetailSectionType.MAP ||
                it == WorkoutDetailSectionType.ACTIVITY_CARRIAGE_BAR ||
                it == WorkoutDetailSectionType.ELEVATION ||
                it == WorkoutDetailSectionType.CHARTS
        }
    }

    companion object {
        private const val SCHEMA_PREFIX = "v7|"
        private const val SCHEMA_PREFIX_V6 = "v6|"
        private const val SCHEMA_PREFIX_V5 = "v5|"
        private const val SCHEMA_PREFIX_V4 = "v4|"
        private const val SCHEMA_PREFIX_V3 = "v3|"
        private const val SCHEMA_PREFIX_V2 = "v2|"
        private const val SCHEMA_PREFIX_V1 = "v1|"

        /**
         * Returns `true` if any tab in [tabs] contains [WorkoutDetailSectionType.ZONES]
         * or [WorkoutDetailSectionType.GRADE_DISTRIBUTION] (`REQ-UI-2787.4`).
         */
        fun hasAnyZoneOrGradeSection(tabs: List<WorkoutDetailTabConfig>): Boolean =
            tabs.any { tab ->
                tab.normalizedSections.any {
                    it == WorkoutDetailSectionType.ZONES || it == WorkoutDetailSectionType.GRADE_DISTRIBUTION
                }
            }

        /**
         * Returns the number of distinct [WorkoutDetailSectionType]s configured across [tabs] (`REQ-UI-2787.4`).
         */
        fun countDistinctSections(tabs: List<WorkoutDetailTabConfig>): Int =
            tabs.flatMap { it.normalizedSections }.distinct().size

        /**
         * Canonical 7-tab default configuration (`REQ-UI-408.1` / `ATT-5655` / `REQ-UI-527.1` / `ATT-7756`
         * / `REQ-REV-023` / `ATT-9765` / `REQ-WKO-043` / `ATT-9904`):
         * 1. Overview: `[RPE_AND_FEEL, DETAILS, RUNNING_DYNAMICS, PHOTOS, DESCRIPTION, EXTREMA, EXPORT_STATUS]`
         * 2. Map & Graphs: `[MAP, ACTIVITY_CARRIAGE_BAR, ELEVATION, CHARTS]`
         * 3. Zones: `[ZONES, GRADE_DISTRIBUTION]`
         * 4. Power Curve: `[POWER_CURVE]`
         * 5. HRV: `[HRV]`
         * 6. Laps & Segments: `[LAPS, STRAVA]`
         * 7. Pauses: `[PAUSES]`
         */
        val DEFAULT_TABS: List<WorkoutDetailTabConfig> = listOf(
            WorkoutDetailTabConfig(
                id = "tab_overview",
                preset = WorkoutDetailTabPreset.OVERVIEW,
                customTitle = "",
                sections = listOf(
                    WorkoutDetailSectionType.RPE_AND_FEEL,
                    WorkoutDetailSectionType.DETAILS,
                    WorkoutDetailSectionType.RUNNING_DYNAMICS,
                    WorkoutDetailSectionType.PHOTOS,
                    WorkoutDetailSectionType.DESCRIPTION,
                    WorkoutDetailSectionType.EXTREMA,
                    WorkoutDetailSectionType.EXPORT_STATUS
                )
            ),
            WorkoutDetailTabConfig(
                id = "tab_map_graphs",
                preset = WorkoutDetailTabPreset.MAP_AND_GRAPHS,
                customTitle = "",
                sections = listOf(
                    WorkoutDetailSectionType.MAP,
                    WorkoutDetailSectionType.ACTIVITY_CARRIAGE_BAR,
                    WorkoutDetailSectionType.ELEVATION,
                    WorkoutDetailSectionType.CHARTS
                )
            ),
            WorkoutDetailTabConfig(
                id = "tab_zones",
                preset = WorkoutDetailTabPreset.ZONES,
                customTitle = "",
                sections = listOf(
                    WorkoutDetailSectionType.ZONES,
                    WorkoutDetailSectionType.GRADE_DISTRIBUTION
                )
            ),
            WorkoutDetailTabConfig(
                id = "tab_power_curve",
                preset = WorkoutDetailTabPreset.POWER_CURVE,
                customTitle = "",
                sections = listOf(
                    WorkoutDetailSectionType.POWER_CURVE
                )
            ),
            WorkoutDetailTabConfig(
                id = "tab_hrv",
                preset = WorkoutDetailTabPreset.HRV,
                customTitle = "",
                sections = listOf(
                    WorkoutDetailSectionType.HRV
                )
            ),
            WorkoutDetailTabConfig(
                id = "tab_laps_segments",
                preset = WorkoutDetailTabPreset.LAPS_AND_SEGMENTS,
                customTitle = "",
                sections = listOf(
                    WorkoutDetailSectionType.LAPS,
                    WorkoutDetailSectionType.STRAVA
                )
            ),
            WorkoutDetailTabConfig(
                id = "tab_pauses",
                preset = WorkoutDetailTabPreset.PAUSES,
                customTitle = "",
                sections = listOf(
                    WorkoutDetailSectionType.PAUSES
                )
            )
        )

        /**
         * Normalizes [sections] by removing duplicates and pinning [WorkoutDetailSectionType.MAP] at index `0` whenever present.
         */
        fun normalizeTabSections(sections: List<WorkoutDetailSectionType>): List<WorkoutDetailSectionType> {
            val distinct = sections.distinct()
            return if (WorkoutDetailSectionType.MAP in distinct) {
                listOf(WorkoutDetailSectionType.MAP) + distinct.filter { it != WorkoutDetailSectionType.MAP }
            } else {
                distinct
            }
        }

        /**
         * Resolves the [WorkoutDetailTabLayoutMode] for a normalized list of sections.
         */
        fun resolveTabLayoutMode(sections: List<WorkoutDetailSectionType>): WorkoutDetailTabLayoutMode {
            val normalized = normalizeTabSections(sections)
            val hasMap = WorkoutDetailSectionType.MAP in normalized
            return when {
                !hasMap -> WorkoutDetailTabLayoutMode.MODE_A_CARD_SCROLL
                normalized.size == 1 -> WorkoutDetailTabLayoutMode.MODE_C_FULL_MAP
                else -> WorkoutDetailTabLayoutMode.MODE_B_SPLIT_MAP
            }
        }

        /**
         * Validates a list of [WorkoutDetailTabConfig]s, enforcing the "Map-at-top" invariant on every tab,
         * removing empty tabs, and falling back to [DEFAULT_TABS] if no valid tabs remain (`REQ-UI-408.5`).
         */
        fun validateConfigs(tabs: List<WorkoutDetailTabConfig>): List<WorkoutDetailTabConfig> =
            tabs.map { it.validateConfig() }
                .filter { it.sections.isNotEmpty() }
                .ifEmpty { DEFAULT_TABS }

        /**
         * Filters [tabs] to retain only those that have at least one active section for the current workout (`REQ-UI-408.4`).
         * Guarantees at least 1 fallback tab is returned even if all sections are empty.
         */
        fun filterVisibleWorkoutDetailTabs(
            tabs: List<WorkoutDetailTabConfig>,
            availability: WorkoutDetailSectionAvailability,
            detailPreferences: WorkoutDetailPreferences = WorkoutDetailPreferences()
        ): List<WorkoutDetailTabConfig> {
            val baseTabs = validateConfigs(tabs)
            val visible = baseTabs.filter { tab ->
                tab.normalizedSections.any { section ->
                    availability.isSectionActive(section, detailPreferences)
                }
            }
            return visible.ifEmpty { listOf(baseTabs.first()) }
        }

        /**
         * Resolves the index in [visibleTabs] of the first tab whose [normalizedSections] contains
         * [targetSection], or `null` if [targetSection] is `null`, absent from all tabs (deleted),
         * or inactive in [availability] (`REQ-UI-2805.2`).
         *
         * Matches strictly by section membership — never by tab index, preset, or custom title —
         * so user tab renaming, reordering, and deletion remain fully resilient.
         */
        fun resolveTabIndexForSectionOrNull(
            visibleTabs: List<WorkoutDetailTabConfig>,
            targetSection: WorkoutDetailSectionType?,
            availability: WorkoutDetailSectionAvailability? = null,
            detailPreferences: WorkoutDetailPreferences = WorkoutDetailPreferences()
        ): Int? {
            if (targetSection == null || visibleTabs.isEmpty()) return null
            if (availability != null && !availability.isSectionActive(targetSection, detailPreferences)) {
                return null
            }
            val index = visibleTabs.indexOfFirst { tab -> targetSection in tab.normalizedSections }
            return index.takeIf { it >= 0 }
        }

        /**
         * Resolves the target tab index in [visibleTabs] for [targetSection], falling back safely
         * to `0` when no visible tab contains [targetSection] or it is unavailable (`REQ-UI-2805.2`).
         */
        fun resolveTabIndexForSection(
            visibleTabs: List<WorkoutDetailTabConfig>,
            targetSection: WorkoutDetailSectionType?,
            availability: WorkoutDetailSectionAvailability? = null,
            detailPreferences: WorkoutDetailPreferences = WorkoutDetailPreferences()
        ): Int = resolveTabIndexForSectionOrNull(
            visibleTabs = visibleTabs,
            targetSection = targetSection,
            availability = availability,
            detailPreferences = detailPreferences
        ) ?: 0

        /**
         * Serializes [tabs] into a versioned wire string (`v1|<id>:<preset>:<urlEncodedTitle>:<sec1,sec2>;...`).
         */
        fun serializeTabs(tabs: List<WorkoutDetailTabConfig>): String {
            val validTabs = tabs
                .map { it.copy(sections = it.normalizedSections) }
                .filter { it.sections.isNotEmpty() }
                .ifEmpty { DEFAULT_TABS }

            val body = validTabs.joinToString(";") { tab ->
                val encodedId = URLEncoder.encode(tab.id.ifBlank { "tab" }, StandardCharsets.UTF_8.name())
                val encodedTitle = URLEncoder.encode(tab.customTitle, StandardCharsets.UTF_8.name())
                val sectionNames = tab.normalizedSections.joinToString(",") { it.name }
                "$encodedId:${tab.preset.name}:$encodedTitle:$sectionNames"
            }
            return "$SCHEMA_PREFIX$body"
        }

        /**
         * Deserializes a versioned wire string into a list of [WorkoutDetailTabConfig]s.
         * Safely recovers to [DEFAULT_TABS] on null, blank, truncated, or corrupted inputs (`REQ-UI-408.2`).
         * For legacy `v1|` payloads lacking [WorkoutDetailSectionType.PHOTOS], automatically migrates
         * `PHOTOS` into `tab_overview` directly following `DETAILS` (ATT-5655).
         */
        fun deserializeTabs(raw: String?): List<WorkoutDetailTabConfig> {
            if (raw.isNullOrBlank()) return DEFAULT_TABS
            return runCatching {
                val isV7 = raw.startsWith(SCHEMA_PREFIX)
                val isV6 = raw.startsWith(SCHEMA_PREFIX_V6)
                val isV5 = raw.startsWith(SCHEMA_PREFIX_V5)
                val isV4 = raw.startsWith(SCHEMA_PREFIX_V4)
                val isV3 = raw.startsWith(SCHEMA_PREFIX_V3)
                val isV2 = raw.startsWith(SCHEMA_PREFIX_V2)
                val isV1 = raw.startsWith(SCHEMA_PREFIX_V1) || (!isV7 && !isV6 && !isV5 && !isV4 && !isV3 && !isV2)
                val isLegacyPreV3 = !isV7 && !isV6 && !isV5 && !isV4 && !isV3
                val isLegacyPreV4 = !isV7 && !isV6 && !isV5 && !isV4
                val isLegacyPreV5 = !isV7 && !isV6 && !isV5
                val isLegacyPreV6 = !isV7 && !isV6
                val isLegacyPreV7 = !isV7
                val payload = when {
                    isV7 -> raw.removePrefix(SCHEMA_PREFIX)
                    isV6 -> raw.removePrefix(SCHEMA_PREFIX_V6)
                    isV5 -> raw.removePrefix(SCHEMA_PREFIX_V5)
                    isV4 -> raw.removePrefix(SCHEMA_PREFIX_V4)
                    isV3 -> raw.removePrefix(SCHEMA_PREFIX_V3)
                    isV2 -> raw.removePrefix(SCHEMA_PREFIX_V2)
                    raw.startsWith(SCHEMA_PREFIX_V1) -> raw.removePrefix(SCHEMA_PREFIX_V1)
                    else -> raw
                }
                if (payload.isBlank()) return DEFAULT_TABS

                val parsedTabs = payload.split(";")
                    .mapNotNull { entry ->
                        val parts = entry.split(":", limit = 4)
                        if (parts.size < 4) return@mapNotNull null
                        val id = URLDecoder.decode(parts[0], StandardCharsets.UTF_8.name()).ifBlank { "tab_custom" }
                        val preset = runCatching { WorkoutDetailTabPreset.valueOf(parts[1].trim()) }
                            .getOrDefault(WorkoutDetailTabPreset.CUSTOM)
                        val customTitle = URLDecoder.decode(parts[2], StandardCharsets.UTF_8.name())
                        val sections = parts[3].split(",")
                            .mapNotNull { token ->
                                val trimmed = token.trim()
                                if (trimmed.isEmpty()) null
                                else runCatching { WorkoutDetailSectionType.valueOf(trimmed) }.getOrNull()
                            }
                        val normalized = normalizeTabSections(sections)
                        if (normalized.isEmpty()) null
                        else WorkoutDetailTabConfig(
                            id = id,
                            preset = preset,
                            customTitle = customTitle,
                            sections = normalized
                        )
                    }
                val validTabs = parsedTabs.ifEmpty { DEFAULT_TABS }

                // ATT-5655: If legacy v1 (or unversioned) format and PHOTOS is not present in ANY tab,
                // auto-migrate PHOTOS into tab_overview directly after DETAILS.
                val withPhotos = if (isV1) {
                    val hasPhotosAnywhere = validTabs.any { tab -> WorkoutDetailSectionType.PHOTOS in tab.sections }
                    if (!hasPhotosAnywhere) {
                        validTabs.map { tab ->
                            if (tab.id == "tab_overview" || tab.preset == WorkoutDetailTabPreset.OVERVIEW) {
                                val currentSections = tab.sections.toMutableList()
                                val detailsIndex = currentSections.indexOf(WorkoutDetailSectionType.DETAILS)
                                if (detailsIndex >= 0) {
                                    currentSections.add(detailsIndex + 1, WorkoutDetailSectionType.PHOTOS)
                                } else {
                                    currentSections.add(0, WorkoutDetailSectionType.PHOTOS)
                                }
                                tab.copy(sections = normalizeTabSections(currentSections))
                            } else {
                                tab
                            }
                        }
                    } else {
                        validTabs
                    }
                } else {
                    validTabs
                }

                // ATT-5654 / REQ-UI-2787.1: For legacy pre-v3 payloads only, if GRADE_DISTRIBUTION is missing,
                // auto-migrate GRADE_DISTRIBUTION into tab_zones directly after ZONES.
                val withGrade = if (isLegacyPreV3 && withPhotos.none { tab -> WorkoutDetailSectionType.GRADE_DISTRIBUTION in tab.sections }) {
                    withPhotos.map { tab ->
                        if (tab.id == "tab_zones" || tab.preset == WorkoutDetailTabPreset.ZONES) {
                            val currentSections = tab.sections.toMutableList()
                            val zonesIndex = currentSections.indexOf(WorkoutDetailSectionType.ZONES)
                            if (zonesIndex >= 0) {
                                currentSections.add(zonesIndex + 1, WorkoutDetailSectionType.GRADE_DISTRIBUTION)
                            } else {
                                currentSections.add(WorkoutDetailSectionType.GRADE_DISTRIBUTION)
                            }
                            tab.copy(sections = normalizeTabSections(currentSections))
                        } else {
                            tab
                        }
                    }
                } else {
                    withPhotos
                }

                // ATT-7320 / REQ-UI-2787.1: For legacy pre-v3 payloads only, if RPE_AND_FEEL is missing,
                // auto-migrate RPE_AND_FEEL into tab_overview at index 0.
                val withRpe = if (isLegacyPreV3 && withGrade.none { tab -> WorkoutDetailSectionType.RPE_AND_FEEL in tab.sections }) {
                    withGrade.map { tab ->
                        if (tab.id == "tab_overview" || tab.preset == WorkoutDetailTabPreset.OVERVIEW) {
                            val currentSections = tab.sections.toMutableList()
                            currentSections.add(0, WorkoutDetailSectionType.RPE_AND_FEEL)
                            tab.copy(sections = normalizeTabSections(currentSections))
                        } else {
                            tab
                        }
                    }
                } else {
                    withGrade
                }

                // ATT-7756 / REQ-UI-527.2 / REQ-UI-2787.1: For legacy pre-v3 payloads only, if HRV is missing,
                // auto-migrate tab_hrv directly after tab_zones (or before tab_laps_segments).
                val withHrv = if (isLegacyPreV3 && withRpe.none { tab -> WorkoutDetailSectionType.HRV in tab.sections }) {
                    val mutable = withRpe.toMutableList()
                    val zonesIndex = mutable.indexOfFirst { it.id == "tab_zones" || it.preset == WorkoutDetailTabPreset.ZONES }
                    val newTab = WorkoutDetailTabConfig(
                        id = "tab_hrv",
                        preset = WorkoutDetailTabPreset.HRV,
                        customTitle = "",
                        sections = listOf(WorkoutDetailSectionType.HRV)
                    )
                    if (zonesIndex >= 0) {
                        mutable.add(zonesIndex + 1, newTab)
                    } else {
                        val lapsIndex = mutable.indexOfFirst { it.id == "tab_laps_segments" || it.preset == WorkoutDetailTabPreset.LAPS_AND_SEGMENTS }
                        if (lapsIndex >= 0) {
                            mutable.add(lapsIndex, newTab)
                        }
                    }
                    mutable
                } else {
                    withRpe
                }
                // ATT-9172 / REQ-UI-2796: For legacy pre-v4 payloads only, if ACTIVITY_CARRIAGE_BAR is missing,
                // auto-migrate ACTIVITY_CARRIAGE_BAR into tab_map_graphs directly after MAP.
                val withCarriageBar = if (isLegacyPreV4 && withHrv.none { tab -> WorkoutDetailSectionType.ACTIVITY_CARRIAGE_BAR in tab.sections }) {
                    withHrv.map { tab ->
                        if (tab.id == "tab_map_graphs" || tab.preset == WorkoutDetailTabPreset.MAP_AND_GRAPHS) {
                            val currentSections = tab.sections.toMutableList()
                            val mapIndex = currentSections.indexOf(WorkoutDetailSectionType.MAP)
                            if (mapIndex >= 0) {
                                currentSections.add(mapIndex + 1, WorkoutDetailSectionType.ACTIVITY_CARRIAGE_BAR)
                            } else {
                                currentSections.add(0, WorkoutDetailSectionType.ACTIVITY_CARRIAGE_BAR)
                            }
                            tab.copy(sections = normalizeTabSections(currentSections))
                        } else {
                            tab
                        }
                    }
                } else {
                    withHrv
                }
                // ATT-9765 / REQ-REV-023: For legacy pre-v5 payloads only, if POWER_CURVE is missing,
                // auto-migrate dedicated tab_power_curve right after tab_zones (or before tab_laps_segments,
                // or appended at the end for custom user layouts without either preset).
                val withPowerCurve = if (isLegacyPreV5 && withCarriageBar.none { tab -> WorkoutDetailSectionType.POWER_CURVE in tab.sections }) {
                    val mutable = withCarriageBar.toMutableList()
                    val zonesIndex = mutable.indexOfFirst { it.id == "tab_zones" || it.preset == WorkoutDetailTabPreset.ZONES }
                    val newTab = WorkoutDetailTabConfig(
                        id = "tab_power_curve",
                        preset = WorkoutDetailTabPreset.POWER_CURVE,
                        customTitle = "",
                        sections = listOf(WorkoutDetailSectionType.POWER_CURVE)
                    )
                    if (zonesIndex >= 0) {
                        mutable.add(zonesIndex + 1, newTab)
                    } else {
                        val lapsIndex = mutable.indexOfFirst { it.id == "tab_laps_segments" || it.preset == WorkoutDetailTabPreset.LAPS_AND_SEGMENTS }
                        if (lapsIndex >= 0) {
                            mutable.add(lapsIndex, newTab)
                        } else {
                            mutable.add(newTab)
                        }
                    }
                    mutable
                } else {
                    withCarriageBar
                }
                val withPauses = migrateLegacyPausesTab(withPowerCurve, isLegacyPreV6)
                migrateLegacyRunningDynamicsSection(withPauses, isLegacyPreV7)
            }.getOrElse { DEFAULT_TABS }
        }

        /**
         * ATT-8194 / REQ-REV-029.2: For legacy pre-v7 payloads lacking [WorkoutDetailSectionType.RUNNING_DYNAMICS],
         * inserts `RUNNING_DYNAMICS` into `tab_overview` directly after `DETAILS`, preserving 100% of custom layouts.
         */
        private fun migrateLegacyRunningDynamicsSection(
            tabs: List<WorkoutDetailTabConfig>,
            isLegacyPreV7: Boolean
        ): List<WorkoutDetailTabConfig> {
            if (!isLegacyPreV7 || tabs.any { WorkoutDetailSectionType.RUNNING_DYNAMICS in it.sections }) {
                return tabs
            }
            return tabs.map { tab ->
                if (tab.id == "tab_overview" || tab.preset == WorkoutDetailTabPreset.OVERVIEW) {
                    val currentSections = tab.sections.toMutableList()
                    val detailsIndex = currentSections.indexOf(WorkoutDetailSectionType.DETAILS)
                    if (detailsIndex >= 0) {
                        currentSections.add(detailsIndex + 1, WorkoutDetailSectionType.RUNNING_DYNAMICS)
                    } else {
                        currentSections.add(0, WorkoutDetailSectionType.RUNNING_DYNAMICS)
                    }
                    tab.copy(sections = normalizeTabSections(currentSections))
                } else {
                    tab
                }
            }
        }

        /**
         * ATT-9904 / REQ-WKO-043.2: For legacy pre-v6 payloads lacking [WorkoutDetailSectionType.PAUSES],
         * inserts dedicated `tab_pauses` right after `tab_laps_segments` (or appends at the end for custom
         * layouts without `tab_laps_segments`), preserving 100% of existing custom tabs.
         */
        private fun migrateLegacyPausesTab(
            tabs: List<WorkoutDetailTabConfig>,
            isLegacyPreV6: Boolean
        ): List<WorkoutDetailTabConfig> {
            if (!isLegacyPreV6 || tabs.any { WorkoutDetailSectionType.PAUSES in it.sections }) {
                return tabs
            }
            val mutable = tabs.toMutableList()
            val lapsIndex = mutable.indexOfFirst {
                it.id == "tab_laps_segments" || it.preset == WorkoutDetailTabPreset.LAPS_AND_SEGMENTS
            }
            val newTab = WorkoutDetailTabConfig(
                id = "tab_pauses",
                preset = WorkoutDetailTabPreset.PAUSES,
                customTitle = "",
                sections = listOf(WorkoutDetailSectionType.PAUSES)
            )
            if (lapsIndex >= 0) {
                mutable.add(lapsIndex + 1, newTab)
            } else {
                mutable.add(newTab)
            }
            return mutable
        }

        /**
         * Appends a new custom tab with default section `[DETAILS]`.
         */
        fun addCustomTab(
            tabs: List<WorkoutDetailTabConfig>,
            customTitle: String = "",
            initialSections: List<WorkoutDetailSectionType> = listOf(WorkoutDetailSectionType.DETAILS)
        ): List<WorkoutDetailTabConfig> {
            val nextIndex = tabs.size + 1
            val newId = "tab_custom_${nextIndex}_${System.nanoTime() and 0xFFFF}"
            val newTab = WorkoutDetailTabConfig(
                id = newId,
                preset = WorkoutDetailTabPreset.CUSTOM,
                customTitle = customTitle.trim(),
                sections = normalizeTabSections(initialSections.ifEmpty { listOf(WorkoutDetailSectionType.DETAILS) })
            )
            return tabs + newTab
        }

        /**
         * Renames the tab at [tabIndex].
         */
        fun renameTab(
            tabs: List<WorkoutDetailTabConfig>,
            tabIndex: Int,
            newTitle: String
        ): List<WorkoutDetailTabConfig> {
            if (tabIndex !in tabs.indices) return tabs
            return tabs.mapIndexed { idx, tab ->
                if (idx == tabIndex) tab.copy(customTitle = newTitle) else tab
            }
        }

        /**
         * Moves a tab from [fromIndex] to [toIndex].
         */
        fun moveTab(
            tabs: List<WorkoutDetailTabConfig>,
            fromIndex: Int,
            toIndex: Int
        ): List<WorkoutDetailTabConfig> {
            if (fromIndex !in tabs.indices || toIndex !in tabs.indices || fromIndex == toIndex) return tabs
            val mutable = tabs.toMutableList()
            val item = mutable.removeAt(fromIndex)
            mutable.add(toIndex, item)
            return mutable
        }

        /**
         * Deletes the tab at [tabIndex] while enforcing a minimum of 1 remaining tab (`REQ-UI-408.5`).
         */
        fun deleteTab(
            tabs: List<WorkoutDetailTabConfig>,
            tabIndex: Int
        ): List<WorkoutDetailTabConfig> {
            if (tabs.size <= 1 || tabIndex !in tabs.indices) return tabs
            return tabs.filterIndexed { idx, _ -> idx != tabIndex }
        }

        /**
         * Toggles [section] inside the tab at [tabIndex], keeping at least 1 section active in the tab
         * and automatically pinning [WorkoutDetailSectionType.MAP] to index `0` when enabled (`REQ-UI-408.5`).
         */
        fun toggleSectionInTab(
            tabs: List<WorkoutDetailTabConfig>,
            tabIndex: Int,
            section: WorkoutDetailSectionType
        ): List<WorkoutDetailTabConfig> {
            if (tabIndex !in tabs.indices) return tabs
            return tabs.mapIndexed { idx, tab ->
                if (idx != tabIndex) {
                    tab
                } else {
                    val current = tab.normalizedSections
                    val updated = if (section in current) {
                        if (current.size <= 1) current else current.filter { it != section }
                    } else {
                        current + section
                    }
                    tab.copy(sections = normalizeTabSections(updated))
                }
            }
        }

        /**
         * Moves a section within the tab at [tabIndex] from [fromSectionIndex] to [toSectionIndex],
         * preserving [WorkoutDetailSectionType.MAP] pinned at index `0` (`REQ-UI-408.5`).
         */
        fun moveSectionInTab(
            tabs: List<WorkoutDetailTabConfig>,
            tabIndex: Int,
            fromSectionIndex: Int,
            toSectionIndex: Int
        ): List<WorkoutDetailTabConfig> {
            if (tabIndex !in tabs.indices) return tabs
            val tab = tabs[tabIndex]
            val current = tab.normalizedSections.toMutableList()
            if (fromSectionIndex !in current.indices || toSectionIndex !in current.indices || fromSectionIndex == toSectionIndex) {
                return tabs
            }
            if (current[fromSectionIndex] == WorkoutDetailSectionType.MAP || current[toSectionIndex] == WorkoutDetailSectionType.MAP) {
                return tabs
            }
            val item = current.removeAt(fromSectionIndex)
            current.add(toSectionIndex, item)
            val normalized = normalizeTabSections(current)
            return tabs.mapIndexed { idx, existing ->
                if (idx == tabIndex) existing.copy(sections = normalized) else existing
            }
        }
    }
}
