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
import com.atrainingtracker.trainingtracker.WorkoutDetailPreferences
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

private const val CUSTOM_TAB_ID_MASK = 0xFFFFL
private const val WIRE_PARTS_COUNT = 4

/**
 * Enumeration of all 18 assignable sections in the multi-tab Workout Details screen
 * (`REQ-UI-408.1`, `REQ-REV-023`, `REQ-WKO-043`, `REQ-REV-029`, `REQ-ARC-012.2`).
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

    fun toWorkoutSectionTypeOrNull(): WorkoutSectionType? = when (this) {
        RPE_AND_FEEL -> WorkoutSectionType.RPE_AND_FEEL
        DETAILS -> WorkoutSectionType.DETAILS
        RUNNING_DYNAMICS, ACTIVITY_CARRIAGE_BAR, POWER_CURVE, PAUSES -> null
        DESCRIPTION -> WorkoutSectionType.DESCRIPTION
        EXTREMA -> WorkoutSectionType.EXTREMA
        MAP -> WorkoutSectionType.MAP
        ELEVATION -> WorkoutSectionType.ELEVATION
        CHARTS -> WorkoutSectionType.CHARTS
        ZONES -> WorkoutSectionType.ZONES
        GRADE_DISTRIBUTION -> WorkoutSectionType.GRADE_DISTRIBUTION
        HRV -> WorkoutSectionType.HRV
        LAPS -> WorkoutSectionType.LAPS
        STRAVA -> WorkoutSectionType.STRAVA
        EXPORT_STATUS -> WorkoutSectionType.EXPORT_STATUS
        PHOTOS -> WorkoutSectionType.PHOTOS
    }
}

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

enum class WorkoutDetailTabLayoutMode {
    MODE_A_CARD_SCROLL,
    MODE_B_SPLIT_MAP,
    MODE_C_FULL_MAP
}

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

    companion object
}

data class WorkoutDetailTabConfig(
    val id: String,
    val preset: WorkoutDetailTabPreset,
    val customTitle: String = "",
    val sections: List<WorkoutDetailSectionType>
) {
    val normalizedSections: List<WorkoutDetailSectionType>
        get() = normalizeTabSections(sections)

    fun validateConfig(): WorkoutDetailTabConfig = copy(sections = normalizeTabSections(sections))

    val layoutMode: WorkoutDetailTabLayoutMode
        get() = resolveTabLayoutMode(normalizedSections)

    fun effectiveLayoutMode(
        availability: WorkoutDetailSectionAvailability,
        detailPreferences: WorkoutDetailPreferences = WorkoutDetailPreferences()
    ): WorkoutDetailTabLayoutMode {
        val activeSections = normalizedSections.filter { availability.isSectionActive(it, detailPreferences) }
        return resolveTabLayoutMode(activeSections.ifEmpty { normalizedSections })
    }

    @Suppress("LongParameterList")
    fun requiresHorizontalGestureIsolation(
        availability: WorkoutDetailSectionAvailability,
        detailPreferences: WorkoutDetailPreferences = WorkoutDetailPreferences(),
        isTouchingInteractiveCanvas: Boolean = true,
        touchXDp: Float? = null,
        screenWidthDp: Float? = null,
        edgeSwipeGutterDp: Float = 32f
    ): Boolean {
        val inEdgeGutter = touchXDp != null && screenWidthDp != null &&
            screenWidthDp > edgeSwipeGutterDp * 2f &&
            (touchXDp <= edgeSwipeGutterDp || touchXDp >= screenWidthDp - edgeSwipeGutterDp)
        if (inEdgeGutter || !isTouchingInteractiveCanvas) {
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

        fun hasAnyZoneOrGradeSection(tabs: List<WorkoutDetailTabConfig>): Boolean =
            tabs.any { tab ->
                tab.normalizedSections.any {
                    it == WorkoutDetailSectionType.ZONES || it == WorkoutDetailSectionType.GRADE_DISTRIBUTION
                }
            }

        fun countDistinctSections(tabs: List<WorkoutDetailTabConfig>): Int =
            tabs.flatMap { it.normalizedSections }.distinct().size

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
                sections = listOf(WorkoutDetailSectionType.POWER_CURVE)
            ),
            WorkoutDetailTabConfig(
                id = "tab_hrv",
                preset = WorkoutDetailTabPreset.HRV,
                customTitle = "",
                sections = listOf(WorkoutDetailSectionType.HRV)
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
                sections = listOf(WorkoutDetailSectionType.PAUSES)
            )
        )

        fun normalizeTabSections(sections: List<WorkoutDetailSectionType>): List<WorkoutDetailSectionType> {
            val distinct = sections.distinct()
            return if (WorkoutDetailSectionType.MAP in distinct) {
                listOf(WorkoutDetailSectionType.MAP) + distinct.filter { it != WorkoutDetailSectionType.MAP }
            } else {
                distinct
            }
        }

        fun resolveTabLayoutMode(sections: List<WorkoutDetailSectionType>): WorkoutDetailTabLayoutMode {
            val normalized = normalizeTabSections(sections)
            val hasMap = WorkoutDetailSectionType.MAP in normalized
            return when {
                !hasMap -> WorkoutDetailTabLayoutMode.MODE_A_CARD_SCROLL
                normalized.size == 1 -> WorkoutDetailTabLayoutMode.MODE_C_FULL_MAP
                else -> WorkoutDetailTabLayoutMode.MODE_B_SPLIT_MAP
            }
        }

        fun validateConfigs(tabs: List<WorkoutDetailTabConfig>): List<WorkoutDetailTabConfig> =
            tabs.map { it.validateConfig() }
                .filter { it.sections.isNotEmpty() }
                .ifEmpty { DEFAULT_TABS }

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

        fun resolveTabIndexForSectionOrNull(
            visibleTabs: List<WorkoutDetailTabConfig>,
            targetSection: WorkoutDetailSectionType?,
            availability: WorkoutDetailSectionAvailability? = null,
            detailPreferences: WorkoutDetailPreferences = WorkoutDetailPreferences()
        ): Int? {
            val unavailable = targetSection == null ||
                visibleTabs.isEmpty() ||
                (availability != null && !availability.isSectionActive(targetSection, detailPreferences))
            if (unavailable) return null
            val index = visibleTabs.indexOfFirst { tab -> targetSection in tab.normalizedSections }
            return index.takeIf { it >= 0 }
        }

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

        private const val SCHEMA_V1 = 1
        private const val SCHEMA_V2 = 2
        private const val SCHEMA_V3 = 3
        private const val SCHEMA_V4 = 4
        private const val SCHEMA_V5 = 5
        private const val SCHEMA_V6 = 6
        private const val SCHEMA_V7 = 7
        private const val WIRE_IDX_SECTIONS = 3

        fun deserializeTabs(raw: String?): List<WorkoutDetailTabConfig> {
            if (raw.isNullOrBlank()) return DEFAULT_TABS
            return runCatching {
                val version = detectSchemaVersion(raw)
                val payload = stripSchemaPrefix(raw)
                if (payload.isBlank()) {
                    DEFAULT_TABS
                } else {
                    val validTabs = parseTabEntries(payload).ifEmpty { DEFAULT_TABS }
                    applyLegacyMigrations(validTabs, version)
                }
            }.getOrElse { DEFAULT_TABS }
        }

        private fun detectSchemaVersion(raw: String): Int = when {
            raw.startsWith(SCHEMA_PREFIX) -> SCHEMA_V7
            raw.startsWith(SCHEMA_PREFIX_V6) -> SCHEMA_V6
            raw.startsWith(SCHEMA_PREFIX_V5) -> SCHEMA_V5
            raw.startsWith(SCHEMA_PREFIX_V4) -> SCHEMA_V4
            raw.startsWith(SCHEMA_PREFIX_V3) -> SCHEMA_V3
            raw.startsWith(SCHEMA_PREFIX_V2) -> SCHEMA_V2
            else -> SCHEMA_V1
        }

        private fun stripSchemaPrefix(raw: String): String = when {
            raw.startsWith(SCHEMA_PREFIX) -> raw.removePrefix(SCHEMA_PREFIX)
            raw.startsWith(SCHEMA_PREFIX_V6) -> raw.removePrefix(SCHEMA_PREFIX_V6)
            raw.startsWith(SCHEMA_PREFIX_V5) -> raw.removePrefix(SCHEMA_PREFIX_V5)
            raw.startsWith(SCHEMA_PREFIX_V4) -> raw.removePrefix(SCHEMA_PREFIX_V4)
            raw.startsWith(SCHEMA_PREFIX_V3) -> raw.removePrefix(SCHEMA_PREFIX_V3)
            raw.startsWith(SCHEMA_PREFIX_V2) -> raw.removePrefix(SCHEMA_PREFIX_V2)
            raw.startsWith(SCHEMA_PREFIX_V1) -> raw.removePrefix(SCHEMA_PREFIX_V1)
            else -> raw
        }

        private fun parseTabEntries(payload: String): List<WorkoutDetailTabConfig> =
            payload.split(";").mapNotNull { entry ->
                val parts = entry.split(":", limit = WIRE_PARTS_COUNT)
                if (parts.size < WIRE_PARTS_COUNT) {
                    null
                } else {
                    val id = URLDecoder.decode(parts[0], StandardCharsets.UTF_8.name()).ifBlank { "tab_custom" }
                    val preset = runCatching { WorkoutDetailTabPreset.valueOf(parts[1].trim()) }
                        .getOrDefault(WorkoutDetailTabPreset.CUSTOM)
                    val customTitle = URLDecoder.decode(parts[2], StandardCharsets.UTF_8.name())
                    val sections = parts[WIRE_IDX_SECTIONS].split(",").mapNotNull { token ->
                        token.trim().takeIf { it.isNotEmpty() }?.let {
                            runCatching { WorkoutDetailSectionType.valueOf(it) }.getOrNull()
                        }
                    }
                    normalizeTabSections(sections).takeIf { it.isNotEmpty() }?.let { normalized ->
                        WorkoutDetailTabConfig(
                            id = id,
                            preset = preset,
                            customTitle = customTitle,
                            sections = normalized
                        )
                    }
                }
            }

        private fun applyLegacyMigrations(
            tabs: List<WorkoutDetailTabConfig>,
            version: Int
        ): List<WorkoutDetailTabConfig> {
            val step1 = if (version <= SCHEMA_V1) {
                insertSectionIntoMatchingTab(
                    tabs = tabs,
                    section = WorkoutDetailSectionType.PHOTOS,
                    tabId = "tab_overview",
                    preset = WorkoutDetailTabPreset.OVERVIEW,
                    afterSection = WorkoutDetailSectionType.DETAILS
                )
            } else {
                tabs
            }
            val step2 = if (version < SCHEMA_V3) {
                val withGrade = insertSectionIntoMatchingTab(
                    tabs = step1,
                    section = WorkoutDetailSectionType.GRADE_DISTRIBUTION,
                    tabId = "tab_zones",
                    preset = WorkoutDetailTabPreset.ZONES,
                    afterSection = WorkoutDetailSectionType.ZONES,
                    appendWhenAnchorMissing = true
                )
                val withRpe = insertSectionIntoMatchingTab(
                    tabs = withGrade,
                    section = WorkoutDetailSectionType.RPE_AND_FEEL,
                    tabId = "tab_overview",
                    preset = WorkoutDetailTabPreset.OVERVIEW,
                    afterSection = null
                )
                migrateLegacyHrvTab(withRpe)
            } else {
                step1
            }
            val step3 = if (version < SCHEMA_V4) {
                insertSectionIntoMatchingTab(
                    tabs = step2,
                    section = WorkoutDetailSectionType.ACTIVITY_CARRIAGE_BAR,
                    tabId = "tab_map_graphs",
                    preset = WorkoutDetailTabPreset.MAP_AND_GRAPHS,
                    afterSection = WorkoutDetailSectionType.MAP
                )
            } else {
                step2
            }
            val step4 = if (version < SCHEMA_V5) migrateLegacyPowerCurveTab(step3) else step3
            val step5 = if (version < SCHEMA_V6) migrateLegacyPausesTab(step4) else step4
            return if (version < SCHEMA_V7) {
                insertSectionIntoMatchingTab(
                    tabs = step5,
                    section = WorkoutDetailSectionType.RUNNING_DYNAMICS,
                    tabId = "tab_overview",
                    preset = WorkoutDetailTabPreset.OVERVIEW,
                    afterSection = WorkoutDetailSectionType.DETAILS
                )
            } else {
                step5
            }
        }

        private fun insertSectionIntoMatchingTab(
            tabs: List<WorkoutDetailTabConfig>,
            section: WorkoutDetailSectionType,
            tabId: String,
            preset: WorkoutDetailTabPreset,
            afterSection: WorkoutDetailSectionType?,
            appendWhenAnchorMissing: Boolean = false
        ): List<WorkoutDetailTabConfig> {
            if (tabs.any { section in it.sections }) return tabs
            return tabs.map { tab ->
                if (tab.id == tabId || tab.preset == preset) {
                    val currentSections = tab.sections.toMutableList()
                    val anchorIndex = afterSection?.let { currentSections.indexOf(it) } ?: -1
                    when {
                        anchorIndex >= 0 -> currentSections.add(anchorIndex + 1, section)
                        appendWhenAnchorMissing -> currentSections.add(section)
                        else -> currentSections.add(0, section)
                    }
                    tab.copy(sections = normalizeTabSections(currentSections))
                } else {
                    tab
                }
            }
        }

        private fun migrateLegacyHrvTab(tabs: List<WorkoutDetailTabConfig>): List<WorkoutDetailTabConfig> {
            if (tabs.any { WorkoutDetailSectionType.HRV in it.sections }) return tabs
            val mutable = tabs.toMutableList()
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
                val lapsIndex = mutable.indexOfFirst {
                    it.id == "tab_laps_segments" || it.preset == WorkoutDetailTabPreset.LAPS_AND_SEGMENTS
                }
                if (lapsIndex >= 0) mutable.add(lapsIndex, newTab)
            }
            return mutable
        }

        private fun migrateLegacyPowerCurveTab(tabs: List<WorkoutDetailTabConfig>): List<WorkoutDetailTabConfig> {
            if (tabs.any { WorkoutDetailSectionType.POWER_CURVE in it.sections }) return tabs
            val mutable = tabs.toMutableList()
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
                val lapsIndex = mutable.indexOfFirst {
                    it.id == "tab_laps_segments" || it.preset == WorkoutDetailTabPreset.LAPS_AND_SEGMENTS
                }
                if (lapsIndex >= 0) mutable.add(lapsIndex, newTab) else mutable.add(newTab)
            }
            return mutable
        }

        private fun migrateLegacyPausesTab(tabs: List<WorkoutDetailTabConfig>): List<WorkoutDetailTabConfig> {
            if (tabs.any { WorkoutDetailSectionType.PAUSES in it.sections }) return tabs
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
            if (lapsIndex >= 0) mutable.add(lapsIndex + 1, newTab) else mutable.add(newTab)
            return mutable
        }

        fun addCustomTab(
            tabs: List<WorkoutDetailTabConfig>,
            customTitle: String = "",
            initialSections: List<WorkoutDetailSectionType> = listOf(WorkoutDetailSectionType.DETAILS)
        ): List<WorkoutDetailTabConfig> {
            val nextIndex = tabs.size + 1
            val newId = "tab_custom_${nextIndex}_${System.nanoTime() and CUSTOM_TAB_ID_MASK}"
            val newTab = WorkoutDetailTabConfig(
                id = newId,
                preset = WorkoutDetailTabPreset.CUSTOM,
                customTitle = customTitle.trim(),
                sections = normalizeTabSections(initialSections.ifEmpty { listOf(WorkoutDetailSectionType.DETAILS) })
            )
            return tabs + newTab
        }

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

        fun deleteTab(
            tabs: List<WorkoutDetailTabConfig>,
            tabIndex: Int
        ): List<WorkoutDetailTabConfig> {
            if (tabs.size <= 1 || tabIndex !in tabs.indices) return tabs
            return tabs.filterIndexed { idx, _ -> idx != tabIndex }
        }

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

        fun moveSectionInTab(
            tabs: List<WorkoutDetailTabConfig>,
            tabIndex: Int,
            fromSectionIndex: Int,
            toSectionIndex: Int
        ): List<WorkoutDetailTabConfig> {
            val tab = tabs.getOrNull(tabIndex) ?: return tabs
            val current = tab.normalizedSections.toMutableList()
            val invalidBounds = fromSectionIndex !in current.indices ||
                toSectionIndex !in current.indices ||
                fromSectionIndex == toSectionIndex
            val touchesPinnedMap = !invalidBounds && (
                current[fromSectionIndex] == WorkoutDetailSectionType.MAP ||
                    current[toSectionIndex] == WorkoutDetailSectionType.MAP
                )
            return if (invalidBounds || touchesPinnedMap) {
                tabs
            } else {
                val item = current.removeAt(fromSectionIndex)
                current.add(toSectionIndex, item)
                val normalized = normalizeTabSections(current)
                tabs.mapIndexed { idx, existing ->
                    if (idx == tabIndex) existing.copy(sections = normalized) else existing
                }
            }
        }
    }
}
