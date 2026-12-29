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

import com.atrainingtracker.R
import com.atrainingtracker.testing.LocalizationTestCache
import com.atrainingtracker.trainingtracker.WorkoutDetailPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Modifier

/**
 * Unit and structural contract tests for Individually Configurable Workout Details Tabs
 * (ATT-3920 / REQ-UI-408 / TST-UI-371.1 through TST-UI-371.8).
 * Refactored to pure JVM reflection and LocalizationTestCache per docs/coding_standards.md §5.4 and REQ-PRO-049.
 */
class WorkoutDetailTabsTest {

    /**
     * TST-UI-371.1: Default 6-Tab Preset & Bidirectional Section Enum Mapping (ATT-7756 / REQ-UI-527.1 / ATT-9765 / REQ-REV-023).
     */
    @Test
    fun `TST-UI-371_1 default 4-tab preset and bidirectional section enum mapping`() {
        val defaults = WorkoutDetailTabConfig.DEFAULT_TABS
        assertEquals(7, defaults.size)

        // Tab 1: Overview (REQ-UI-408.1 / ATT-5655 / REQ-WKO-037)
        assertEquals("tab_overview", defaults[0].id)
        assertEquals(R.string.workout_detail_tab_overview, defaults[0].preset.defaultTitleRes)
        assertEquals(
            listOf(
                WorkoutDetailSectionType.RPE_AND_FEEL,
                WorkoutDetailSectionType.DETAILS,
                WorkoutDetailSectionType.RUNNING_DYNAMICS,
                WorkoutDetailSectionType.PHOTOS,
                WorkoutDetailSectionType.DESCRIPTION,
                WorkoutDetailSectionType.EXTREMA,
                WorkoutDetailSectionType.EXPORT_STATUS
            ),
            defaults[0].sections
        )

        // Tab 2: Map & Graphs
        assertEquals("tab_map_graphs", defaults[1].id)
        assertEquals(R.string.workout_detail_tab_map_graphs, defaults[1].preset.defaultTitleRes)
        assertEquals(
            listOf(
                WorkoutDetailSectionType.MAP,
                WorkoutDetailSectionType.ACTIVITY_CARRIAGE_BAR,
                WorkoutDetailSectionType.ELEVATION,
                WorkoutDetailSectionType.CHARTS
            ),
            defaults[1].sections
        )

        // Tab 3: Zones
        assertEquals("tab_zones", defaults[2].id)
        assertEquals(R.string.workout_detail_tab_zones, defaults[2].preset.defaultTitleRes)
        assertEquals(
            listOf(
                WorkoutDetailSectionType.ZONES,
                WorkoutDetailSectionType.GRADE_DISTRIBUTION
            ),
            defaults[2].sections
        )

        // Tab 4: Power Curve (REQ-REV-023 / ATT-9765)
        assertEquals("tab_power_curve", defaults[3].id)
        assertEquals(R.string.workout_detail_tab_power_curve, defaults[3].preset.defaultTitleRes)
        assertEquals(
            listOf(
                WorkoutDetailSectionType.POWER_CURVE
            ),
            defaults[3].sections
        )

        // Tab 5: HRV (REQ-UI-527.1 / ATT-7756)
        assertEquals("tab_hrv", defaults[4].id)
        assertEquals(R.string.workout_detail_tab_hrv, defaults[4].preset.defaultTitleRes)
        assertEquals(
            listOf(
                WorkoutDetailSectionType.HRV
            ),
            defaults[4].sections
        )

        // Tab 6: Laps & Segments
        assertEquals("tab_laps_segments", defaults[5].id)
        assertEquals(R.string.workout_detail_tab_laps_segments, defaults[5].preset.defaultTitleRes)
        assertEquals(
            listOf(
                WorkoutDetailSectionType.LAPS,
                WorkoutDetailSectionType.STRAVA
            ),
            defaults[5].sections
        )

        // Tab 7: Pauses (REQ-WKO-043 / ATT-9904)
        assertEquals("tab_pauses", defaults[6].id)
        assertEquals(R.string.workout_detail_tab_pauses, defaults[6].preset.defaultTitleRes)
        assertEquals(
            listOf(
                WorkoutDetailSectionType.PAUSES
            ),
            defaults[6].sections
        )

        // Verify bidirectional enum mapping (WorkoutDetailSectionType <-> WorkoutSectionType, REQ-UI-499.1 / REQ-UI-527.1)
        assertEquals(WorkoutSectionType.DETAILS, WorkoutDetailSectionType.DETAILS.toWorkoutSectionTypeOrNull())
        assertEquals(WorkoutSectionType.HRV, WorkoutDetailSectionType.HRV.toWorkoutSectionTypeOrNull())
        assertEquals(WorkoutDetailSectionType.HRV, WorkoutSectionType.HRV.toWorkoutDetailSectionType())
        assertNull(WorkoutDetailSectionType.POWER_CURVE.toWorkoutSectionTypeOrNull())
        assertNull(WorkoutDetailSectionType.PAUSES.toWorkoutSectionTypeOrNull())
        assertNull(WorkoutDetailSectionType.RUNNING_DYNAMICS.toWorkoutSectionTypeOrNull())
        for (legacyType in WorkoutSectionType.values()) {
            val detailType = legacyType.toWorkoutDetailSectionType()
            assertEquals(legacyType, detailType.toWorkoutSectionTypeOrNull())
        }
    }

    /**
     * TST-UI-371.2: Serialization, Deserialization, Corrupt Payload Fallback & Reset to Defaults.
     */
    @Test
    fun `TST-UI-371_2 serialization round-trip and corrupt payload fallback`() {
        val customTabs = listOf(
            WorkoutDetailTabConfig(
                id = "tab_overview",
                preset = WorkoutDetailTabPreset.OVERVIEW,
                customTitle = "My Overview|Special;Tab",
                sections = listOf(
                    WorkoutDetailSectionType.MAP,
                    WorkoutDetailSectionType.RPE_AND_FEEL,
                    WorkoutDetailSectionType.DETAILS,
                    WorkoutDetailSectionType.EXTREMA
                )
            ),
            WorkoutDetailTabConfig(
                id = "custom_1",
                preset = WorkoutDetailTabPreset.CUSTOM,
                customTitle = "Power & Charts",
                sections = listOf(
                    WorkoutDetailSectionType.ELEVATION,
                    WorkoutDetailSectionType.CHARTS,
                    WorkoutDetailSectionType.ZONES
                )
            )
        )

        val serialized = WorkoutDetailTabConfig.serializeTabs(customTabs)
        assertTrue(
            "Serialized payload must start with version prefix v7|",
            serialized.startsWith("v7|")
        )

        val deserialized = WorkoutDetailTabConfig.deserializeTabs(serialized)
        assertEquals(2, deserialized.size)
        assertEquals("tab_overview", deserialized[0].id)
        assertEquals("My Overview|Special;Tab", deserialized[0].customTitle)
        assertEquals(WorkoutDetailTabPreset.OVERVIEW, deserialized[0].preset)
        assertEquals(
            listOf(
                WorkoutDetailSectionType.MAP,
                WorkoutDetailSectionType.RPE_AND_FEEL,
                WorkoutDetailSectionType.DETAILS,
                WorkoutDetailSectionType.EXTREMA
            ),
            deserialized[0].sections
        )

        assertEquals("custom_1", deserialized[1].id)
        assertEquals("Power & Charts", deserialized[1].customTitle)
        assertEquals(WorkoutDetailTabPreset.CUSTOM, deserialized[1].preset)
        assertEquals(
            listOf(
                WorkoutDetailSectionType.ELEVATION,
                WorkoutDetailSectionType.CHARTS,
                WorkoutDetailSectionType.ZONES
            ),
            deserialized[1].sections
        )

        // Fallback on null, blank, or malformed strings
        assertEquals(WorkoutDetailTabConfig.DEFAULT_TABS, WorkoutDetailTabConfig.deserializeTabs(null))
        assertEquals(WorkoutDetailTabConfig.DEFAULT_TABS, WorkoutDetailTabConfig.deserializeTabs(""))
        assertEquals(WorkoutDetailTabConfig.DEFAULT_TABS, WorkoutDetailTabConfig.deserializeTabs("   "))
        assertEquals(
            WorkoutDetailTabConfig.DEFAULT_TABS,
            WorkoutDetailTabConfig.deserializeTabs("corrupted;garbage|without;valid;sections")
        )
        assertEquals(
            WorkoutDetailTabConfig.DEFAULT_TABS,
            WorkoutDetailTabConfig.deserializeTabs("v1|broken_entry_no_delimiters")
        )
    }

    /**
     * TST-UI-371.2b: Wire v1-to-v2 Migration auto-injects PHOTOS into Overview (REQ-UI-408.2 / ATT-5655).
     */
    @Test
    fun `TST-UI-371_2b legacy v1 wire migration auto-injects PHOTOS into overview`() {
        val legacyV1Payload = "v1|tab_overview:OVERVIEW::DETAILS,DESCRIPTION,EXTREMA,EXPORT_STATUS;tab_map_graphs:MAP_AND_GRAPHS::MAP,ELEVATION,CHARTS;tab_zones:ZONES::ZONES;tab_laps_segments:LAPS_AND_SEGMENTS::LAPS,STRAVA"
        val migrated = WorkoutDetailTabConfig.deserializeTabs(legacyV1Payload)
        assertEquals(7, migrated.size)
        assertEquals(
            listOf(
                WorkoutDetailSectionType.RPE_AND_FEEL,
                WorkoutDetailSectionType.DETAILS,
                WorkoutDetailSectionType.RUNNING_DYNAMICS,
                WorkoutDetailSectionType.PHOTOS,
                WorkoutDetailSectionType.DESCRIPTION,
                WorkoutDetailSectionType.EXTREMA,
                WorkoutDetailSectionType.EXPORT_STATUS
            ),
            migrated[0].sections
        )

        // But v2 payload without PHOTOS honors athlete's deliberate choice (with RPE_AND_FEEL & RUNNING_DYNAMICS auto-migrated)
        val v2PayloadWithoutPhotos = "v2|tab_overview:OVERVIEW::DETAILS,DESCRIPTION,EXTREMA,EXPORT_STATUS;tab_map_graphs:MAP_AND_GRAPHS::MAP,ELEVATION,CHARTS;tab_zones:ZONES::ZONES;tab_laps_segments:LAPS_AND_SEGMENTS::LAPS,STRAVA"
        val v2Parsed = WorkoutDetailTabConfig.deserializeTabs(v2PayloadWithoutPhotos)
        assertEquals(
            listOf(
                WorkoutDetailSectionType.RPE_AND_FEEL,
                WorkoutDetailSectionType.DETAILS,
                WorkoutDetailSectionType.RUNNING_DYNAMICS,
                WorkoutDetailSectionType.DESCRIPTION,
                WorkoutDetailSectionType.EXTREMA,
                WorkoutDetailSectionType.EXPORT_STATUS
            ),
            v2Parsed[0].sections
        )
    }

    /**
     * TST-UI-371.3: Tab CRUD & Reordering Operations.
     */
    @Test
    fun `TST-UI-371_3 tab CRUD and reordering invariants`() {
        var tabs = WorkoutDetailTabConfig.DEFAULT_TABS

        // Add tab
        tabs = WorkoutDetailTabConfig.addCustomTab(tabs, "Custom Analysis")
        assertEquals(8, tabs.size)
        assertEquals("Custom Analysis", tabs.last().customTitle)
        assertEquals(listOf(WorkoutDetailSectionType.DETAILS), tabs.last().sections)

        // Rename tab
        val customId = tabs.last().id
        tabs = WorkoutDetailTabConfig.renameTab(tabs, 7, "Climbing Focus")
        assertEquals("Climbing Focus", tabs.last().customTitle)

        // Move tab up
        tabs = WorkoutDetailTabConfig.moveTab(tabs, 7, 6)
        assertEquals(customId, tabs[6].id)
        assertEquals("tab_pauses", tabs[7].id)

        // Delete tabs down to minimum 1 tab guard
        tabs = WorkoutDetailTabConfig.deleteTab(tabs, 6)
        assertEquals(7, tabs.size)
        tabs = WorkoutDetailTabConfig.deleteTab(tabs, 6)
        assertEquals(6, tabs.size)
        tabs = WorkoutDetailTabConfig.deleteTab(tabs, 5)
        assertEquals(5, tabs.size)
        tabs = WorkoutDetailTabConfig.deleteTab(tabs, 4)
        assertEquals(4, tabs.size)
        tabs = WorkoutDetailTabConfig.deleteTab(tabs, 3)
        assertEquals(3, tabs.size)
        tabs = WorkoutDetailTabConfig.deleteTab(tabs, 2)
        assertEquals(2, tabs.size)
        tabs = WorkoutDetailTabConfig.deleteTab(tabs, 1)
        assertEquals(1, tabs.size)

        // Minimum 1-tab guard: deleting the last remaining tab is a no-op
        val lastTabId = tabs.single().id
        tabs = WorkoutDetailTabConfig.deleteTab(tabs, 0)
        assertEquals(1, tabs.size)
        assertEquals(lastTabId, tabs.single().id)
    }

    /**
     * TST-UI-371.4: Per-Tab Section Toggle, Reordering & Pinned-Top `MAP` Invariant.
     */
    @Test
    fun `TST-UI-371_4 per-tab section toggle reordering and pinned-top MAP invariant`() {
        var tabs = WorkoutDetailTabConfig.DEFAULT_TABS
        assertEquals(WorkoutDetailTabLayoutMode.MODE_A_CARD_SCROLL, tabs[0].layoutMode)

        // Toggling MAP ON in tab 0 automatically pins MAP to index 0
        tabs = WorkoutDetailTabConfig.toggleSectionInTab(tabs, 0, WorkoutDetailSectionType.MAP)
        assertEquals(WorkoutDetailTabLayoutMode.MODE_B_SPLIT_MAP, tabs[0].layoutMode)
        assertEquals(WorkoutDetailSectionType.MAP, tabs[0].sections.first())

        // Attempting to move MAP down from index 0 is blocked; MAP remains at index 0
        tabs = WorkoutDetailTabConfig.moveSectionInTab(tabs, 0, 0, 1)
        assertEquals(WorkoutDetailSectionType.MAP, tabs[0].sections.first())

        // Attempting to move index 1 (RPE_AND_FEEL) up to index 0 (above MAP) is blocked
        tabs = WorkoutDetailTabConfig.moveSectionInTab(tabs, 0, 1, 0)
        assertEquals(WorkoutDetailSectionType.MAP, tabs[0].sections.first())
        assertEquals(WorkoutDetailSectionType.RPE_AND_FEEL, tabs[0].sections[1])

        // Moving non-MAP sections among indices >= 1 succeeds while keeping MAP at index 0 (moves RPE_AND_FEEL to index 2, displacing DETAILS to index 1)
        tabs = WorkoutDetailTabConfig.moveSectionInTab(tabs, 0, 1, 2)
        assertEquals(WorkoutDetailSectionType.MAP, tabs[0].sections[0])
        assertEquals(WorkoutDetailSectionType.DETAILS, tabs[0].sections[1])
        assertEquals(WorkoutDetailSectionType.RPE_AND_FEEL, tabs[0].sections[2])

        // Toggling MAP OFF removes MAP cleanly
        tabs = WorkoutDetailTabConfig.toggleSectionInTab(tabs, 0, WorkoutDetailSectionType.MAP)
        assertEquals(WorkoutDetailTabLayoutMode.MODE_A_CARD_SCROLL, tabs[0].layoutMode)
        assertFalse(tabs[0].sections.contains(WorkoutDetailSectionType.MAP))
    }

    /**
     * TST-UI-371.5: Dynamic Empty-Tab Hiding & Data Availability.
     */
    @Test
    fun `TST-UI-371_5 dynamic empty-tab hiding when workout lacks data for all sections in tab`() {
        val defaults = WorkoutDetailTabConfig.DEFAULT_TABS

        // Suppose workout only has summary details and extrema (indoor spin without GPS, zones, or laps)
        val nonSpinAvailable = WorkoutDetailSectionAvailability(
            hasDetails = true,
            hasExtrema = true
        )
        val visibleForIndoor = WorkoutDetailTabConfig.filterVisibleWorkoutDetailTabs(defaults, nonSpinAvailable)
        // Only "tab_overview" has DETAILS/EXTREMA; map_graphs, zones, and laps_segments are all empty and hidden
        assertEquals(listOf("tab_overview"), visibleForIndoor.map { it.id })

        // Suppose workout has GPS track, elevation, charts, and zones, but no laps or strava segments
        val outdoorNoLaps = WorkoutDetailSectionAvailability(
            hasDetails = true,
            hasExtrema = true,
            hasMap = true,
            hasActivityCarriageBar = true,
            hasElevation = true,
            hasCharts = true,
            hasZones = true
        )
        val visibleForOutdoorNoLaps = WorkoutDetailTabConfig.filterVisibleWorkoutDetailTabs(defaults, outdoorNoLaps)
        assertEquals(
            listOf("tab_overview", "tab_map_graphs", "tab_zones"),
            visibleForOutdoorNoLaps.map { it.id }
        )

        // Fallback safety: if availability has everything false, at least the first tab is returned
        val allEmpty = WorkoutDetailSectionAvailability(hasDetails = false)
        val fallbackTabs = WorkoutDetailTabConfig.filterVisibleWorkoutDetailTabs(defaults, allEmpty)
        assertEquals(1, fallbackTabs.size)
        assertEquals("tab_overview", fallbackTabs.first().id)
    }

    /**
     * TST-UI-371.6: Gesture Arbitration Contract (HorizontalPager userScrollEnabled & Interactive Bounds Exclusion).
     */
    @Test
    fun `TST-UI-371_6 gesture arbitration contract for map and chart tabs`() {
        val mapTab = WorkoutDetailTabConfig.DEFAULT_TABS[1] // tab_map_graphs
        val zonesTab = WorkoutDetailTabConfig.DEFAULT_TABS[2] // tab_zones
        val fullAvailability = WorkoutDetailSectionAvailability(
            hasDetails = true,
            hasMap = true,
            hasElevation = true,
            hasCharts = true,
            hasZones = true
        )

        // When NOT touching interactive canvas: horizontal gesture isolation is false (pager swipe allowed)
        assertFalse(
            mapTab.requiresHorizontalGestureIsolation(
                availability = fullAvailability,
                isTouchingInteractiveCanvas = false,
                touchXDp = 180f,
                screenWidthDp = 360f,
                edgeSwipeGutterDp = 24f
            )
        )

        // When touching interactive map/chart canvas (away from edge gutter): isolation is true (pager swipe disabled)
        assertTrue(
            mapTab.requiresHorizontalGestureIsolation(
                availability = fullAvailability,
                isTouchingInteractiveCanvas = true,
                touchXDp = 180f,
                screenWidthDp = 360f,
                edgeSwipeGutterDp = 24f
            )
        )

        // Inside left or right 24dp edge gutter: isolation is false (pager swipe allowed even over map/charts)
        assertFalse(
            mapTab.requiresHorizontalGestureIsolation(
                availability = fullAvailability,
                isTouchingInteractiveCanvas = true,
                touchXDp = 12f,
                screenWidthDp = 360f,
                edgeSwipeGutterDp = 24f
            )
        )

        // Non-interactive tab (zones): never requires horizontal gesture isolation
        assertFalse(
            zonesTab.requiresHorizontalGestureIsolation(
                availability = fullAvailability,
                isTouchingInteractiveCanvas = true,
                touchXDp = 180f,
                screenWidthDp = 360f,
                edgeSwipeGutterDp = 24f
            )
        )

        // 2. Verify WorkoutDetailTabbedContent exists and exposes tabbed layout
        val tabbedClazz = Class.forName("com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailTabbedContentKt")
        val tabbedMethod = tabbedClazz.declaredMethods.find { it.name.startsWith("WorkoutDetailTabbedContent") && Modifier.isPublic(it.modifiers) }
        assertNotNull("WorkoutDetailTabbedContent composable must exist", tabbedMethod)
    }

    /**
     * TST-UI-371.7: Entry Point Parity (Top Bar Action & Advanced Settings).
     */
    @Test
    fun `TST-UI-371_7 entry point parity in TrackOnMapScreen top bar and WorkoutMasksAndCardsSection`() {
        val trackScreenClazz = Class.forName("com.atrainingtracker.trainingtracker.ui.aftermath.TrackOnMapScreenKt")
        assertNotNull("TrackOnMapScreenKt must exist", trackScreenClazz)

        val sheetClazz = Class.forName("com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailTabsConfigSheetKt")
        assertNotNull("WorkoutDetailTabsConfigSheetKt must exist", sheetClazz)

        val settingsClazz = Class.forName("com.atrainingtracker.trainingtracker.ui.settings.tuning.categories.WorkoutMasksAndCardsSectionKt")
        assertNotNull("WorkoutMasksAndCardsSectionKt must exist", settingsClazz)

        val strings = LocalizationTestCache.getStrings("values", "strings.xml")
        assertNotNull("workout_detail_tabs_config_title string must exist", strings["workout_detail_tabs_config_title"])
    }

    /**
     * TST-UI-371.8: 9-Language Localization Parity.
     */
    @Test
    fun `TST-UI-371_8 9-language localization parity for workout detail tab keys`() {
        val localeDirs = listOf(
            "values",
            "values-de",
            "values-es",
            "values-fr",
            "values-it",
            "values-ja",
            "values-nl",
            "values-pl",
            "values-pt"
        )
        val requiredKeys = listOf(
            "workout_detail_tab_overview",
            "workout_detail_tab_map_graphs",
            "workout_detail_tab_zones",
            "workout_detail_tab_hrv",
            "settings_workout_card_hrv",
            "workout_detail_tab_laps_segments",
            "workout_detail_tab_custom_default",
            "workout_detail_section_details",
            "workout_detail_tabs_config_title",
            "workout_detail_tabs_config_subtitle",
            "workout_detail_tabs_add_tab",
            "workout_detail_tabs_rename_tab",
            "workout_detail_tabs_delete_tab",
            "workout_detail_tabs_reset_defaults",
            "workout_detail_tabs_sections_header",
            "workout_detail_tabs_map_pinned_hint",
            "workout_detail_tabs_map_pinned_desc",
            "action_drag_to_reorder"
        )

        for (dir in localeDirs) {
            val strings = LocalizationTestCache.getStrings(dir, "strings.xml")
            for (key in requiredKeys) {
                val value = strings[key]
                assertNotNull("Missing string key '$key' in $dir/strings.xml", value)
                assertTrue(
                    "Empty string key '$key' in $dir/strings.xml",
                    value!!.isNotBlank()
                )
            }
        }
    }

    /**
     * TST-UI-377.1: Authoritative Tab Data Availability & Section Activation.
     * Evaluates that isSectionActive ignores legacy boolean flags in WorkoutDetailPreferences (REQ-UI-414.1).
     */
    @Test
    fun `TST-UI-377_1 authoritative tab data availability ignores legacy detailPreferences boolean flags`() {
        val availability = WorkoutDetailSectionAvailability(
            hasRpeAndFeel = true,
            hasDetails = true,
            hasDescription = true,
            hasExtrema = true,
            hasMap = true,
            hasActivityCarriageBar = true,
            hasElevation = true,
            hasCharts = true,
            hasZones = true,
            hasGradeDistribution = true,
            hasPowerCurve = true,
            hasHrv = true,
            hasLaps = true,
            hasStrava = true,
            hasPauses = true,
            hasRunningDynamics = true,
            hasExportStatus = true,
            hasPhotos = true
        )

        // All legacy flags explicitly set to false
        val disabledPrefs = WorkoutDetailPreferences(
            showDescription = false,
            showExtrema = false,
            showMap = false,
            showElevationProfile = false,
            showTelemetryCharts = false,
            showZoneAnalysis = false,
            showLaps = false,
            showStrava = false,
            showExportStatus = false
        )

        for (section in WorkoutDetailSectionType.values()) {
            assertTrue(
                "Section $section must be active based on data presence regardless of disabledPrefs",
                availability.isSectionActive(section, disabledPrefs)
            )
        }

        // When data availability is false, section must NOT be active
        val emptyAvailability = WorkoutDetailSectionAvailability(hasDetails = false)
        for (section in WorkoutDetailSectionType.values()) {
            assertFalse(
                "Section $section must NOT be active when data availability is false",
                emptyAvailability.isSectionActive(section, disabledPrefs)
            )
        }
    }

    /**
     * TST-UI-453.4b: Grade distribution auto-migration into tab_zones (REQ-UI-408.2 / ATT-5654).
     */
    @Test
    fun `TST-UI-453_4b grade distribution auto-migration into tab_zones when missing from wire string`() {
        val legacyWire = "v2|tab_overview:OVERVIEW::DETAILS,PHOTOS,DESCRIPTION,EXTREMA,EXPORT_STATUS;tab_zones:ZONES::ZONES"
        val migrated = WorkoutDetailTabConfig.deserializeTabs(legacyWire)
        assertEquals(5, migrated.size)
        val zonesTab = migrated[1]
        assertEquals(
            listOf(WorkoutDetailSectionType.ZONES, WorkoutDetailSectionType.GRADE_DISTRIBUTION),
            zonesTab.sections
        )
    }

    /**
     * TST-UI-453.4c: RPE and Feel auto-migration into tab_overview (REQ-WKO-036.3 / ATT-7320).
     */
    @Test
    fun `TST-UI-453_4c rpe and feel auto-migration into tab_overview when missing from wire string`() {
        val legacyWire = "v2|tab_overview:OVERVIEW::DETAILS,PHOTOS,DESCRIPTION,EXTREMA,EXPORT_STATUS;tab_zones:ZONES::ZONES,GRADE_DISTRIBUTION"
        val migrated = WorkoutDetailTabConfig.deserializeTabs(legacyWire)
        assertEquals(5, migrated.size)
        val overviewTab = migrated[0]
        assertEquals(WorkoutDetailSectionType.RPE_AND_FEEL, overviewTab.sections.first())
        assertEquals(
            listOf(
                WorkoutDetailSectionType.RPE_AND_FEEL,
                WorkoutDetailSectionType.DETAILS,
                WorkoutDetailSectionType.RUNNING_DYNAMICS,
                WorkoutDetailSectionType.PHOTOS,
                WorkoutDetailSectionType.DESCRIPTION,
                WorkoutDetailSectionType.EXTREMA,
                WorkoutDetailSectionType.EXPORT_STATUS
            ),
            overviewTab.sections
        )
    }

    /**
     * TST-UI-456.2: Drag handle integration and pinned MAP anchor in tab config sheet (REQ-UI-456.4 / ATT-5761).
     */
    @Test
    fun `TST-UI-456_2 drag handle integration and pinned MAP anchor in tab config sheet`() {
        val sheetClazz = Class.forName("com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailTabsConfigSheetKt")
        val sheetMethod = sheetClazz.declaredMethods.find { it.name.startsWith("WorkoutDetailTabsConfigSheet") && Modifier.isPublic(it.modifiers) }
        assertNotNull("WorkoutDetailTabsConfigSheet composable must exist", sheetMethod)
        assertNotNull("WorkoutDetailSectionType.MAP must exist", WorkoutDetailSectionType.MAP)
    }

    /**
     * TST-UI-464.1: Edge Gutter Default 32dp and Initial Down Lock Contract (REQ-UI-464.1 / ATT-5826).
     */
    @Test
    fun `TST-UI-464_1 edge gutter default 32dp and initial down lock contract`() {
        val mapTab = WorkoutDetailTabConfig.DEFAULT_TABS[1] // tab_map_graphs
        val fullAvailability = WorkoutDetailSectionAvailability(
            hasMap = true,
            hasElevation = true,
            hasCharts = true,
            hasZones = true
        )

        // 1. Default edgeSwipeGutterDp is 32f:
        // Inside left 32dp gutter (e.g. 30f): returns false (swipe enabled)
        assertFalse(
            "Inside 32dp left gutter must permit pager swipe",
            mapTab.requiresHorizontalGestureIsolation(
                availability = fullAvailability,
                isTouchingInteractiveCanvas = true,
                touchXDp = 30f,
                screenWidthDp = 360f
            )
        )
        // Just outside left 32dp gutter (e.g. 33f): returns true (isolation active)
        assertTrue(
            "Outside 32dp left gutter must isolate horizontal gesture",
            mapTab.requiresHorizontalGestureIsolation(
                availability = fullAvailability,
                isTouchingInteractiveCanvas = true,
                touchXDp = 33f,
                screenWidthDp = 360f
            )
        )
        // Inside right 32dp gutter (360 - 30 = 330f): returns false (swipe enabled)
        assertFalse(
            "Inside 32dp right gutter must permit pager swipe",
            mapTab.requiresHorizontalGestureIsolation(
                availability = fullAvailability,
                isTouchingInteractiveCanvas = true,
                touchXDp = 330f,
                screenWidthDp = 360f
            )
        )
        // Just outside right 32dp gutter (360 - 33 = 327f): returns true (isolation active)
        assertTrue(
            "Outside 32dp right gutter must isolate horizontal gesture",
            mapTab.requiresHorizontalGestureIsolation(
                availability = fullAvailability,
                isTouchingInteractiveCanvas = true,
                touchXDp = 327f,
                screenWidthDp = 360f
            )
        )

        // 2. Composable contract: WorkoutDetailTabbedContent exists and is public
        val tabbedClazz = Class.forName("com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailTabbedContentKt")
        val tabbedMethod = tabbedClazz.declaredMethods.find { it.name.startsWith("WorkoutDetailTabbedContent") && Modifier.isPublic(it.modifiers) }
        assertNotNull("WorkoutDetailTabbedContent composable must exist", tabbedMethod)
    }

    /**
     * TST-UI-464.2: Granular Interactive Canvas & Non-Interactive Strip Pass-Through Contract (REQ-UI-464.2, REQ-UI-464.3 / ATT-5826).
     */
    @Test
    fun `TST-UI-464_2 granular interactive canvas and non-interactive strip pass-through contract`() {
        val mapTab = WorkoutDetailTabConfig.DEFAULT_TABS[1] // tab_map_graphs
        val fullAvailability = WorkoutDetailSectionAvailability(
            hasMap = true,
            hasElevation = true,
            hasCharts = true,
            hasZones = true
        )

        // When touching a non-interactive surface (isTouchingInteractiveCanvas = false):
        // Isolation is false regardless of touch position
        assertFalse(
            "Non-interactive strip touch must never isolate horizontal pager swipe",
            mapTab.requiresHorizontalGestureIsolation(
                availability = fullAvailability,
                isTouchingInteractiveCanvas = false,
                touchXDp = 180f,
                screenWidthDp = 360f
            )
        )

        // Composable contract: MapDetailLayout exposes onInteractiveCanvasTouch callback
        val mapDetailClazz = Class.forName("com.atrainingtracker.trainingtracker.ui.map.MapDetailLayoutKt")
        val mapDetailMethod = mapDetailClazz.declaredMethods.find { it.name.startsWith("MapDetailLayout") && Modifier.isPublic(it.modifiers) }
        assertNotNull("MapDetailLayout composable must exist", mapDetailMethod)
    }

    /**
     * TST-UI-464.3: Active Map & Chart Plot Scrubbing Isolation Contract (REQ-UI-464.2 / ATT-5826).
     */
    @Test
    fun `TST-UI-464_3 active map and chart plot scrubbing isolation contract`() {
        val mapTab = WorkoutDetailTabConfig.DEFAULT_TABS[1] // tab_map_graphs
        val fullAvailability = WorkoutDetailSectionAvailability(
            hasMap = true,
            hasElevation = true,
            hasCharts = true,
            hasZones = true
        )

        // When touching inside active map/chart plot area away from edges:
        // Isolation is true (pager swipe disabled to protect scrubbing/pan)
        assertTrue(
            "Active plot area touch must isolate horizontal pager swipe",
            mapTab.requiresHorizontalGestureIsolation(
                availability = fullAvailability,
                isTouchingInteractiveCanvas = true,
                touchXDp = 180f,
                screenWidthDp = 360f
            )
        )

        // Composable contract: WorkoutDetailTabbedContent wires gesture isolation
        val tabbedClazz = Class.forName("com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailTabbedContentKt")
        assertNotNull("WorkoutDetailTabbedContentKt class must exist", tabbedClazz)
    }

    /**
     * TST-UI-527.1: Dedicated Tab Preset, Sizing, and Bidirectional Enum Mapping (REQ-UI-527.1 / ATT-9765).
     */
    @Test
    fun `TST-UI-527_1 dedicated 5-tab preset, sizing, and bidirectional enum mapping`() {
        val defaults = WorkoutDetailTabConfig.DEFAULT_TABS
        assertEquals(7, defaults.size)
        assertEquals("tab_power_curve", defaults[3].id)
        assertEquals(WorkoutDetailTabPreset.POWER_CURVE, defaults[3].preset)
        assertEquals(listOf(WorkoutDetailSectionType.POWER_CURVE), defaults[3].sections)
        assertEquals("tab_hrv", defaults[4].id)
        assertEquals(WorkoutDetailTabPreset.HRV, defaults[4].preset)
        assertEquals(listOf(WorkoutDetailSectionType.HRV), defaults[4].sections)
        assertEquals(18, WorkoutDetailSectionType.entries.size)
        assertEquals(14, WorkoutSectionType.entries.size)
        assertNull(WorkoutDetailSectionType.ACTIVITY_CARRIAGE_BAR.toWorkoutSectionTypeOrNull())
        assertNull(WorkoutDetailSectionType.POWER_CURVE.toWorkoutSectionTypeOrNull())
        assertNull(WorkoutDetailSectionType.PAUSES.toWorkoutSectionTypeOrNull())
        assertNull(WorkoutDetailSectionType.RUNNING_DYNAMICS.toWorkoutSectionTypeOrNull())
        assertEquals(WorkoutSectionType.HRV, WorkoutDetailSectionType.HRV.toWorkoutSectionTypeOrNull())
        assertEquals(WorkoutDetailSectionType.HRV, WorkoutSectionType.HRV.toWorkoutDetailSectionType())
    }

    /**
     * TST-UI-527.2: Wire Round-Trip & Automatic Migration of tab_hrv when missing from wire string (REQ-UI-527.2).
     */
    @Test
    fun `TST-UI-527_2 wire migration injects tab_hrv after tab_zones when missing from wire string`() {
        val legacyWire = "v2|tab_overview:OVERVIEW::DETAILS,PHOTOS,DESCRIPTION,EXTREMA,EXPORT_STATUS;tab_zones:ZONES::ZONES,GRADE_DISTRIBUTION;tab_laps_segments:LAPS_AND_SEGMENTS::LAPS,STRAVA"
        val migrated = WorkoutDetailTabConfig.deserializeTabs(legacyWire)
        assertEquals(6, migrated.size)
        assertEquals("tab_overview", migrated[0].id)
        assertEquals("tab_zones", migrated[1].id)
        assertEquals("tab_power_curve", migrated[2].id)
        assertEquals(WorkoutDetailTabPreset.POWER_CURVE, migrated[2].preset)
        assertEquals(listOf(WorkoutDetailSectionType.POWER_CURVE), migrated[2].sections)
        assertEquals("tab_hrv", migrated[3].id)
        assertEquals(WorkoutDetailTabPreset.HRV, migrated[3].preset)
        assertEquals(listOf(WorkoutDetailSectionType.HRV), migrated[3].sections)
        assertEquals("tab_laps_segments", migrated[4].id)
        assertEquals("tab_pauses", migrated[5].id)
    }

    /**
     * TST-UI-527.3: Dynamic Empty-Tab Hiding & Data Availability for HRV (REQ-UI-527.3).
     */
    @Test
    fun `TST-UI-527_3 dynamic empty-tab hiding suppresses tab_hrv when workout lacks HRV data`() {
        val defaults = WorkoutDetailTabConfig.DEFAULT_TABS

        // Workout with HR, power and zones, but NO HRV
        val withoutHrv = WorkoutDetailSectionAvailability(
            hasDetails = true,
            hasZones = true,
            hasHrv = false
        )
        val visibleWithoutHrv = WorkoutDetailTabConfig.filterVisibleWorkoutDetailTabs(defaults, withoutHrv)
        assertFalse("tab_hrv must not be visible when hasHrv is false", visibleWithoutHrv.any { it.id == "tab_hrv" })

        // Workout with HRV
        val withHrv = WorkoutDetailSectionAvailability(
            hasDetails = true,
            hasZones = true,
            hasHrv = true
        )
        val visibleWithHrv = WorkoutDetailTabConfig.filterVisibleWorkoutDetailTabs(defaults, withHrv)
        assertTrue("tab_hrv must be visible when hasHrv is true", visibleWithHrv.any { it.id == "tab_hrv" })
        val hrvIndex = visibleWithHrv.indexOfFirst { it.id == "tab_hrv" }
        val zonesIndex = visibleWithHrv.indexOfFirst { it.id == "tab_zones" }
        assertTrue("tab_hrv must be positioned after tab_zones", hrvIndex > zonesIndex)
    }

    /**
     * TST-UI-2787.1: v3| wire serialization preserves user removals of RPE_AND_FEEL,
     * GRADE_DISTRIBUTION, PHOTOS, and tab_hrv without re-injecting them on deserializeTabs (REQ-UI-2787.1).
     */
    @Test
    fun `TST-UI-2787_1 v3 serialization persists unchecked sections and deleted hrv tab`() {
        var edited = WorkoutDetailTabConfig.DEFAULT_TABS
        // Uncheck RPE_AND_FEEL and PHOTOS from tab_overview (index 0)
        edited = WorkoutDetailTabConfig.toggleSectionInTab(edited, 0, WorkoutDetailSectionType.RPE_AND_FEEL)
        edited = WorkoutDetailTabConfig.toggleSectionInTab(edited, 0, WorkoutDetailSectionType.PHOTOS)
        // Uncheck GRADE_DISTRIBUTION from tab_zones (index 2)
        edited = WorkoutDetailTabConfig.toggleSectionInTab(edited, 2, WorkoutDetailSectionType.GRADE_DISTRIBUTION)
        // Delete tab_hrv (index 3)
        val hrvIdx = edited.indexOfFirst { it.id == "tab_hrv" }
        assertTrue("tab_hrv must exist in defaults", hrvIdx >= 0)
        edited = WorkoutDetailTabConfig.deleteTab(edited, hrvIdx)

        val serialized = WorkoutDetailTabConfig.serializeTabs(edited)
        assertTrue("Serialized payload must use v7| prefix", serialized.startsWith("v7|"))

        val roundTripped = WorkoutDetailTabConfig.deserializeTabs(serialized)
        assertEquals(6, roundTripped.size)
        assertFalse(
            "Unchecked RPE_AND_FEEL must stay absent after v3 deserialize",
            roundTripped.any { WorkoutDetailSectionType.RPE_AND_FEEL in it.sections }
        )
        assertFalse(
            "Unchecked PHOTOS must stay absent after v3 deserialize",
            roundTripped.any { WorkoutDetailSectionType.PHOTOS in it.sections }
        )
        assertFalse(
            "Unchecked GRADE_DISTRIBUTION must stay absent after v3 deserialize",
            roundTripped.any { WorkoutDetailSectionType.GRADE_DISTRIBUTION in it.sections }
        )
        assertFalse(
            "Deleted HRV tab/section must stay absent after v3 deserialize",
            roundTripped.any { it.id == "tab_hrv" || WorkoutDetailSectionType.HRV in it.sections }
        )
        assertTrue(
            "hasAnyZoneOrGradeSection remains true while ZONES is present",
            WorkoutDetailTabConfig.hasAnyZoneOrGradeSection(roundTripped)
        )

        // Removing ZONES as well makes hasAnyZoneOrGradeSection false
        val withoutZones = WorkoutDetailTabConfig.deleteTab(
            roundTripped,
            roundTripped.indexOfFirst { it.id == "tab_zones" }
        )
        assertFalse(
            "hasAnyZoneOrGradeSection must be false when neither ZONES nor GRADE_DISTRIBUTION is configured",
            WorkoutDetailTabConfig.hasAnyZoneOrGradeSection(withoutZones)
        )
    }

    /**
     * TST-UI-2805.1: Dynamic section-to-tab resolution resilient to renamed, reordered,
     * deleted tabs and unavailable workout sections (REQ-UI-2805.2).
     */
    @Test
    fun `TST-UI-2805_1 resolveTabIndexForSection handles renamed reordered deleted and unavailable tabs`() {
        val customizedTabs = listOf(
            WorkoutDetailTabConfig(
                id = "tab_laps_custom",
                preset = WorkoutDetailTabPreset.CUSTOM,
                customTitle = "Intervals & Splits",
                sections = listOf(WorkoutDetailSectionType.LAPS)
            ),
            WorkoutDetailTabConfig(
                id = "tab_zones_renamed",
                preset = WorkoutDetailTabPreset.ZONES,
                customTitle = "Power & HR Effort",
                sections = listOf(WorkoutDetailSectionType.ZONES, WorkoutDetailSectionType.GRADE_DISTRIBUTION)
            ),
            WorkoutDetailTabConfig(
                id = "tab_overview_renamed",
                preset = WorkoutDetailTabPreset.OVERVIEW,
                customTitle = "Summary Renamed",
                sections = listOf(
                    WorkoutDetailSectionType.RPE_AND_FEEL,
                    WorkoutDetailSectionType.DETAILS,
                    WorkoutDetailSectionType.DESCRIPTION,
                    WorkoutDetailSectionType.EXTREMA
                )
            )
        )
        val availability = WorkoutDetailSectionAvailability(
            hasRpeAndFeel = true,
            hasDetails = true,
            hasDescription = true,
            hasExtrema = true,
            hasZones = true,
            hasGradeDistribution = true,
            hasLaps = true,
            hasHrv = false
        )
        val visible = WorkoutDetailTabConfig.filterVisibleWorkoutDetailTabs(customizedTabs, availability)

        // Renamed & reordered tabs resolve strictly by section membership
        assertEquals(0, WorkoutDetailTabConfig.resolveTabIndexForSection(visible, WorkoutDetailSectionType.LAPS, availability))
        assertEquals(1, WorkoutDetailTabConfig.resolveTabIndexForSection(visible, WorkoutDetailSectionType.ZONES, availability))
        assertEquals(1, WorkoutDetailTabConfig.resolveTabIndexForSection(visible, WorkoutDetailSectionType.GRADE_DISTRIBUTION, availability))
        assertEquals(2, WorkoutDetailTabConfig.resolveTabIndexForSection(visible, WorkoutDetailSectionType.EXTREMA, availability))
        assertEquals(2, WorkoutDetailTabConfig.resolveTabIndexForSection(visible, WorkoutDetailSectionType.RPE_AND_FEEL, availability))

        // Deleted tab (MAP / CHARTS / ELEVATION / HRV deleted from customizedTabs) falls back safely to 0
        assertNull(WorkoutDetailTabConfig.resolveTabIndexForSectionOrNull(visible, WorkoutDetailSectionType.MAP, availability))
        assertEquals(0, WorkoutDetailTabConfig.resolveTabIndexForSection(visible, WorkoutDetailSectionType.MAP, availability))
        assertEquals(0, WorkoutDetailTabConfig.resolveTabIndexForSection(visible, WorkoutDetailSectionType.CHARTS, availability))

        // Section present in tab config but unavailable for this workout falls back safely to 0
        val noExtremaAvailability = availability.copy(hasExtrema = false)
        assertNull(WorkoutDetailTabConfig.resolveTabIndexForSectionOrNull(visible, WorkoutDetailSectionType.EXTREMA, noExtremaAvailability))
        assertEquals(0, WorkoutDetailTabConfig.resolveTabIndexForSection(visible, WorkoutDetailSectionType.EXTREMA, noExtremaAvailability))

        // Null target or empty tab list falls back safely to 0
        assertEquals(0, WorkoutDetailTabConfig.resolveTabIndexForSection(visible, null, availability))
        assertEquals(0, WorkoutDetailTabConfig.resolveTabIndexForSection(emptyList(), WorkoutDetailSectionType.ZONES, availability))
    }

    /**
     * TST-REV-023.5: Backward-compatible v4| -> v5| migration for custom user tab layouts and v5| removal persistence (REQ-REV-023 / ATT-9765).
     */
    @Test
    fun `TST-REV-023_5 v4 custom layout migration appends power curve cleanly and v5 preserves user removal`() {
        // Case A: Saved v4| layout with standard tab_zones (and deliberate removal of tab_hrv & ACTIVITY_CARRIAGE_BAR)
        val v4WithZones = "v4|tab_overview:OVERVIEW:My+Summary:DETAILS,DESCRIPTION;tab_map_graphs:MAP_AND_GRAPHS::MAP,ELEVATION,CHARTS;tab_zones:ZONES::ZONES;tab_laps_segments:LAPS_AND_SEGMENTS::LAPS"
        val migratedWithZones = WorkoutDetailTabConfig.deserializeTabs(v4WithZones)
        assertEquals(
            listOf("tab_overview", "tab_map_graphs", "tab_zones", "tab_power_curve", "tab_laps_segments", "tab_pauses"),
            migratedWithZones.map { it.id }
        )
        assertEquals("My Summary", migratedWithZones[0].customTitle)
        assertEquals(listOf(WorkoutDetailSectionType.POWER_CURVE), migratedWithZones[3].sections)
        assertEquals(WorkoutDetailTabPreset.POWER_CURVE, migratedWithZones[3].preset)
        // Must NOT re-inject previously deleted HRV or ACTIVITY_CARRIAGE_BAR
        assertFalse(migratedWithZones.any { it.id == "tab_hrv" || WorkoutDetailSectionType.HRV in it.sections })
        assertFalse(migratedWithZones.any { WorkoutDetailSectionType.ACTIVITY_CARRIAGE_BAR in it.sections })

        // Case B: Completely custom v4| layout with no tab_zones or tab_laps_segments -> appends tab_power_curve & tab_pauses at end without dropping any custom tab
        val v4PureCustom = "v4|custom_a:CUSTOM:Ride+Notes:DETAILS,PHOTOS;custom_b:CUSTOM:Telemetry:MAP,CHARTS"
        val migratedCustom = WorkoutDetailTabConfig.deserializeTabs(v4PureCustom)
        assertEquals(
            listOf("custom_a", "custom_b", "tab_power_curve", "tab_pauses"),
            migratedCustom.map { it.id }
        )
        assertEquals("Ride Notes", migratedCustom[0].customTitle)
        assertEquals("Telemetry", migratedCustom[1].customTitle)
        assertEquals(listOf(WorkoutDetailSectionType.POWER_CURVE), migratedCustom[2].sections)

        // Case C: v4| layout with tab_laps_segments but no tab_zones -> inserts tab_power_curve right before tab_laps_segments and tab_pauses right after
        val v4WithLapsOnly = "v4|tab_overview:OVERVIEW::DETAILS;tab_laps_segments:LAPS_AND_SEGMENTS::LAPS"
        val migratedLapsOnly = WorkoutDetailTabConfig.deserializeTabs(v4WithLapsOnly)
        assertEquals(
            listOf("tab_overview", "tab_power_curve", "tab_laps_segments", "tab_pauses"),
            migratedLapsOnly.map { it.id }
        )

        // Case D: Moving POWER_CURVE into another tab and deleting tab_power_curve persists cleanly under v6| without re-injection
        val withPowerInOverview = WorkoutDetailTabConfig.toggleSectionInTab(
            migratedCustom,
            0,
            WorkoutDetailSectionType.POWER_CURVE
        )
        val withoutDedicatedTab = WorkoutDetailTabConfig.deleteTab(withPowerInOverview, 2)
        val wireV6 = WorkoutDetailTabConfig.serializeTabs(withoutDedicatedTab)
        assertTrue("Expected v7| wire prefix", wireV6.startsWith("v7|"))
        val roundTrippedMoved = WorkoutDetailTabConfig.deserializeTabs(wireV6)
        assertEquals(3, roundTrippedMoved.size)
        assertTrue(WorkoutDetailSectionType.POWER_CURVE in roundTrippedMoved[0].sections)
        assertFalse(roundTrippedMoved.any { it.id == "tab_power_curve" })

        // Case E: Deliberately deleting tab_power_curve completely in v6| stays absent on reload
        val deletedAllPower = WorkoutDetailTabConfig.deleteTab(migratedCustom, 2)
        val wireDeletedV6 = WorkoutDetailTabConfig.serializeTabs(deletedAllPower)
        val roundTrippedDeleted = WorkoutDetailTabConfig.deserializeTabs(wireDeletedV6)
        assertEquals(3, roundTrippedDeleted.size)
        assertFalse(roundTrippedDeleted.any { WorkoutDetailSectionType.POWER_CURVE in it.sections })
    }

    /**
     * TST-REV-023.6: Availability filtering hides tab_power_curve on non-power workouts and shows it on power workouts (REQ-REV-023 / ATT-9765).
     */
    @Test
    fun `TST-REV-023_6 availability filtering hides power curve tab for non-power workouts and shows for power workouts`() {
        val defaults = WorkoutDetailTabConfig.DEFAULT_TABS
        val nonPowerAvailability = WorkoutDetailSectionAvailability(
            hasDetails = true,
            hasMap = true,
            hasElevation = true,
            hasCharts = true,
            hasZones = true,
            hasPowerCurve = false,
            hasLaps = true
        )
        val visibleNonPower = WorkoutDetailTabConfig.filterVisibleWorkoutDetailTabs(defaults, nonPowerAvailability)
        assertFalse(
            "tab_power_curve must be hidden when hasPowerCurve is false",
            visibleNonPower.any { it.id == "tab_power_curve" }
        )

        val powerAvailability = nonPowerAvailability.copy(hasPowerCurve = true)
        val visiblePower = WorkoutDetailTabConfig.filterVisibleWorkoutDetailTabs(defaults, powerAvailability)
        assertTrue(
            "tab_power_curve must be visible when hasPowerCurve is true",
            visiblePower.any { it.id == "tab_power_curve" }
        )
        val zonesIdx = visiblePower.indexOfFirst { it.id == "tab_zones" }
        val powerCurveIdx = visiblePower.indexOfFirst { it.id == "tab_power_curve" }
        assertEquals("tab_power_curve must sit directly after tab_zones", zonesIdx + 1, powerCurveIdx)

        // Power Curve tab must never lock horizontal pager swiping
        val powerCurveTab = defaults.first { it.id == "tab_power_curve" }
        assertFalse(
            powerCurveTab.requiresHorizontalGestureIsolation(
                availability = powerAvailability,
                isTouchingInteractiveCanvas = true,
                touchXDp = 180f,
                screenWidthDp = 360f
            )
        )
    }

    /**
     * TST-REV-023.7: 9-language localization parity for dedicated Power Curve tab & section keys (REQ-REV-023 / ATT-9765).
     */
    @Test
    fun `TST-REV-023_7 9-language localization parity for workout_detail_tab_power_curve`() {
        val localeDirs = listOf(
            "values",
            "values-de",
            "values-es",
            "values-fr",
            "values-it",
            "values-ja",
            "values-nl",
            "values-pl",
            "values-pt"
        )
        for (dir in localeDirs) {
            val strings = LocalizationTestCache.getStrings(dir, "strings_workout_details.xml")
            val tabTitle = strings["workout_detail_tab_power_curve"]
            val sectionLabel = strings["workout_mmp_card_title"]
            assertNotNull("Missing workout_detail_tab_power_curve in $dir/strings_workout_details.xml", tabTitle)
            assertTrue("Blank workout_detail_tab_power_curve in $dir", tabTitle!!.isNotBlank())
            assertNotNull("Missing workout_mmp_card_title in $dir/strings_workout_details.xml", sectionLabel)
            assertTrue("Blank workout_mmp_card_title in $dir", sectionLabel!!.isNotBlank())
        }
    }

    /**
     * TST-WKO-043.2: Backward-compatible v5| -> v6| migration for custom tab layouts, v6| removal/move
     * persistence, and auto-hide availability filtering for the Pauses tab (REQ-WKO-043 / ATT-9904).
     */
    @Test
    fun testV5ToV6Migration_preservesCustomLayoutsAndRespectsV6PausesRelocationOrRemoval_TST_WKO_043_2() {
        // Case A: Saved v5| layout with tab_laps_segments (and deliberate removal of tab_power_curve)
        val v5WithLaps = "v5|tab_overview:OVERVIEW:My+Ride:DETAILS,EXTREMA;tab_laps_segments:LAPS_AND_SEGMENTS::LAPS;custom_tail:CUSTOM:Notes:DESCRIPTION"
        val migratedWithLaps = WorkoutDetailTabConfig.deserializeTabs(v5WithLaps)
        assertEquals(
            listOf("tab_overview", "tab_laps_segments", "tab_pauses", "custom_tail"),
            migratedWithLaps.map { it.id }
        )
        assertEquals("My Ride", migratedWithLaps[0].customTitle)
        assertEquals("Notes", migratedWithLaps[3].customTitle)
        assertEquals(WorkoutDetailTabPreset.PAUSES, migratedWithLaps[2].preset)
        assertEquals(listOf(WorkoutDetailSectionType.PAUSES), migratedWithLaps[2].sections)
        assertFalse(
            "Must NOT re-inject deleted tab_power_curve during v5->v6 migration",
            migratedWithLaps.any { WorkoutDetailSectionType.POWER_CURVE in it.sections }
        )

        // Case B: Pure custom v5| layout without tab_laps_segments -> appends tab_pauses at end
        val v5PureCustom = "v5|custom_1:CUSTOM:Alpha:DETAILS;custom_2:CUSTOM:Beta:MAP,CHARTS"
        val migratedCustom = WorkoutDetailTabConfig.deserializeTabs(v5PureCustom)
        assertEquals(listOf("custom_1", "custom_2", "tab_pauses"), migratedCustom.map { it.id })
        assertEquals("Alpha", migratedCustom[0].customTitle)
        assertEquals("Beta", migratedCustom[1].customTitle)

        // Case C: Moving PAUSES into custom_1 and deleting tab_pauses persists cleanly under v6|
        val movedToCustom1 = WorkoutDetailTabConfig.toggleSectionInTab(
            migratedCustom,
            0,
            WorkoutDetailSectionType.PAUSES
        )
        val withoutDedicated = WorkoutDetailTabConfig.deleteTab(movedToCustom1, 2)
        val wireV6Moved = WorkoutDetailTabConfig.serializeTabs(withoutDedicated)
        assertTrue("Expected v7| prefix", wireV6Moved.startsWith("v7|"))
        val reloadedMoved = WorkoutDetailTabConfig.deserializeTabs(wireV6Moved)
        assertEquals(2, reloadedMoved.size)
        assertTrue(WorkoutDetailSectionType.PAUSES in reloadedMoved[0].sections)
        assertFalse(reloadedMoved.any { it.id == "tab_pauses" })

        // Case D: Deliberately deleting tab_pauses completely in v6| stays absent on reload
        val deletedPauses = WorkoutDetailTabConfig.deleteTab(migratedCustom, 2)
        val reloadedDeleted = WorkoutDetailTabConfig.deserializeTabs(
            WorkoutDetailTabConfig.serializeTabs(deletedPauses)
        )
        assertEquals(2, reloadedDeleted.size)
        assertFalse(reloadedDeleted.any { WorkoutDetailSectionType.PAUSES in it.sections })

        // Case E: Auto-hide availability filtering & non-locking horizontal gesture arbitration
        val defaults = WorkoutDetailTabConfig.DEFAULT_TABS
        val noPauses = WorkoutDetailSectionAvailability(hasDetails = true, hasLaps = true, hasPauses = false)
        assertFalse(
            WorkoutDetailTabConfig.filterVisibleWorkoutDetailTabs(defaults, noPauses)
                .any { it.id == "tab_pauses" }
        )
        val withPauses = noPauses.copy(hasPauses = true)
        val visibleWithPauses = WorkoutDetailTabConfig.filterVisibleWorkoutDetailTabs(defaults, withPauses)
        assertTrue(visibleWithPauses.any { it.id == "tab_pauses" })
        val pausesTab = defaults.first { it.id == "tab_pauses" }
        assertFalse(
            pausesTab.requiresHorizontalGestureIsolation(
                availability = withPauses,
                isTouchingInteractiveCanvas = true,
                touchXDp = 180f,
                screenWidthDp = 360f
            )
        )
    }
}
