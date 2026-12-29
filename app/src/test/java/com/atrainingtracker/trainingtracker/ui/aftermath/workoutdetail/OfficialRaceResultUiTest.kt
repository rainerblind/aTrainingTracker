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

package com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.WorkoutDetailPreferences
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceDistanceCategory
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceResult
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceSportType
import com.atrainingtracker.trainingtracker.ui.aftermath.TriathlonSplits
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailSectionAvailability
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailSectionType
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailTabConfig
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailTabbedContent
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.OfficialRaceResultFormCard
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.OfficialRaceResultFormTestTags
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.RaceDistancePreset
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.RaceResultFormState
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.TriathlonSplitsTestTags
import com.atrainingtracker.trainingtracker.ui.aftermath.zones.ZoneCardDisplayMode
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.lang.reflect.Field
import java.time.LocalDateTime

/**
 * Behavioral Robolectric Compose UI tests for [OfficialRaceResultFormCard] and
 * [OfficialRaceResultSummaryCard] inside [WorkoutDetailTabbedContent]
 * (`REQ-WKO-040.1`..`REQ-WKO-040.4`, `TST-WKO-040`, `ATT-9026`).
 */
// Linked test specs: TST-WKO-040
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xhdpi")
class OfficialRaceResultUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    private fun setTrainingAppStaticField(fieldName: String, value: Any?) {
        val field: Field = TrainingApplication::class.java.getDeclaredField(fieldName)
        field.isAccessible = true
        field.set(null, value)
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        setTrainingAppStaticField("cAppContext", context)
        setTrainingAppStaticField("cSharedPreferences", PreferenceManager.getDefaultSharedPreferences(context))
    }

    @After
    fun tearDown() {
        setTrainingAppStaticField("cSharedPreferences", null)
        setTrainingAppStaticField("cAppContext", null)
    }

    private fun sampleRaceResult(): RaceResult = RaceResult(
        id = 1L,
        workoutId = 42L,
        distanceCategory = RaceDistanceCategory.CAT_10K,
        officialDistanceM = 10_000.0,
        officialTimeMs = (42 * 60 + 18) * 1000L,
        placeOverall = 14,
        totalFinishers = 320,
        ageGroup = "M40-44",
        placeAgeGroup = 3,
        totalAgeGroupFinishers = 45,
        placeGender = 11,
        totalGenderFinishers = 190,
        bibNumber = "1482",
        resultsUrl = "https://results.example.org/10k/1482"
    )

    private fun sampleWorkout(isRace: Boolean): WorkoutData = WorkoutData(
        id = 42L,
        finished = true,
        fileBaseName = "2026-10-12_0900",
        workoutName = "Autumn City 10K",
        sportId = 2L,
        sportName = "Run",
        bSportType = BSportType.RUN,
        startTimeS = 1_760_259_600L,
        formattedDate = "2026-10-12",
        formattedTime = "09:00",
        localDateTime = LocalDateTime.of(2026, 10, 12, 9, 0, 0),
        equipmentName = null,
        equipmentId = -1L,
        commute = false,
        trainer = false,
        race = isRace,
        epic = false,
        mapPolyline = "",
        encodedAltitudes = "",
        encodedDistances = "",
        uploadToStrava = 0,
        totalDistance = 10_120.0,
        maxDisplacement = null,
        activeTimeSec = 2_538L,
        totalTimeSec = 2_545L,
        avgSpeedMps = 3.98,
        ascentMeters = 45L,
        descentMeters = 45L,
        minAltitude = null,
        maxAltitude = null,
        description = null,
        goal = null,
        method = null,
        stravaSportName = "Run"
    )

    @Test
    fun testOfficialRaceResultFormCard_expandsOnRaceToggle_andAppliesPresetAndTrackedValues() {
        var isRace by mutableStateOf(false)
        var formState by mutableStateOf(RaceResultFormState())
        val workout = sampleWorkout(isRace = true)

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    AnimatedVisibility(visible = isRace) {
                        OfficialRaceResultFormCard(
                            formState = formState,
                            units = MyUnits.METRIC,
                            canUseTrackedValues = true,
                            showValidation = false,
                            onSelectPreset = { formState = formState.selectPreset(it, MyUnits.METRIC) },
                            onDistanceChange = { formState = formState.updateCustomDistanceText(it) },
                            onTimeChange = { formState = formState.copy(officialTimeText = it) },
                            onPlaceOverallChange = { formState = formState.copy(placeOverallText = it) },
                            onTotalFinishersChange = { formState = formState.copy(totalFinishersText = it) },
                            onAgeGroupChange = { formState = formState.copy(ageGroupText = it) },
                            onPlaceAgeGroupChange = { formState = formState.copy(placeAgeGroupText = it) },
                            onTotalAgeGroupFinishersChange = { formState = formState.copy(totalAgeGroupFinishersText = it) },
                            onPlaceGenderChange = { formState = formState.copy(placeGenderText = it) },
                            onTotalGenderFinishersChange = { formState = formState.copy(totalGenderFinishersText = it) },
                            onBibNumberChange = { formState = formState.copy(bibNumberText = it) },
                            onResultsUrlChange = { formState = formState.copy(resultsUrlText = it) },
                            onUseTrackedValues = { formState = formState.applyTrackedValues(workout, MyUnits.METRIC) },
                            onClearResult = { formState = formState.clearAll() }
                        )
                    }
                }
            }
        }

        // Hidden while Race is OFF
        composeTestRule.onNodeWithTag(OfficialRaceResultFormTestTags.CARD).assertDoesNotExist()

        // Toggle Race ON -> form expands
        isRace = true
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(OfficialRaceResultFormTestTags.CARD).assertIsDisplayed()

        // Tap 10K preset -> populates distance 10
        composeTestRule.onNodeWithTag(OfficialRaceResultFormTestTags.presetChip(RaceDistancePreset.PRESET_10K))
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        assertEquals(RaceDistancePreset.PRESET_10K, formState.distancePreset)
        assertEquals("10", formState.officialDistanceText)

        // Tap Use tracked time & distance -> populates tracked values
        composeTestRule.onNodeWithTag(OfficialRaceResultFormTestTags.USE_TRACKED_BUTTON)
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        assertEquals("10.12", formState.officialDistanceText)
        assertEquals("42:25", formState.officialTimeText)

        // Tap Clear result -> clears fields
        composeTestRule.onNodeWithTag(OfficialRaceResultFormTestTags.CLEAR_BUTTON)
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        assertEquals("", formState.officialDistanceText)
        assertEquals("", formState.officialTimeText)
    }

    @Test
    fun testOfficialRaceResultSummaryCard_displaysFormattedStatsPlacementsAndLink() {
        var openedUrl: String? = null

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                OfficialRaceResultSummaryCard(
                    raceResult = sampleRaceResult(),
                    bSportType = BSportType.RUN,
                    onOpenResultsUrl = { openedUrl = it }
                )
            }
        }

        composeTestRule.onNodeWithTag(OfficialRaceResultSummaryTestTags.CARD).assertIsDisplayed()
        composeTestRule.onNodeWithTag(OfficialRaceResultSummaryTestTags.DISTANCE_BADGE)
            .assertIsDisplayed()
            .assertTextContains("10K")
        composeTestRule.onNodeWithTag(OfficialRaceResultSummaryTestTags.OFFICIAL_TIME)
            .assertIsDisplayed()
            .assertTextContains("42:18")
        composeTestRule.onNodeWithTag(OfficialRaceResultSummaryTestTags.OFFICIAL_PACE_OR_SPEED)
            .assertIsDisplayed()
            .assertTextContains("4:13", substring = true)
        composeTestRule.onNodeWithTag(OfficialRaceResultSummaryTestTags.BIB_BADGE)
            .assertIsDisplayed()
            .assertTextContains("1482", substring = true)
        composeTestRule.onNodeWithTag(OfficialRaceResultSummaryTestTags.OVERALL_PLACEMENT)
            .assertIsDisplayed()
            .assertTextContains("#14 / 320 Overall (Top 4.4%)")
        composeTestRule.onNodeWithTag(OfficialRaceResultSummaryTestTags.AG_PLACEMENT)
            .assertIsDisplayed()
            .assertTextContains("#3 / 45 M40-44 (Top 6.7%)")
        composeTestRule.onNodeWithTag(OfficialRaceResultSummaryTestTags.GENDER_PLACEMENT)
            .assertIsDisplayed()
            .assertTextContains("#11 / 190 Gender (Top 5.8%)")

        composeTestRule.onNodeWithTag(OfficialRaceResultSummaryTestTags.RESULTS_LINK)
            .assertIsDisplayed()
            .performClick()
        assertEquals("https://results.example.org/10k/1482", openedUrl)
    }

    @Test
    fun testOfficialRaceResultSummaryCard_displaysCyclingSpeedInKmPerHour() {
        val bikeRace = RaceResult(
            id = 2L,
            workoutId = 99L,
            distanceCategory = RaceDistanceCategory.CAT_CUSTOM,
            officialDistanceM = 40_000.0,
            officialTimeMs = 3_600_000L,
            placeOverall = 5,
            totalFinishers = 120
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                OfficialRaceResultSummaryCard(
                    raceResult = bikeRace,
                    bSportType = BSportType.BIKE
                )
            }
        }

        composeTestRule.onNodeWithTag(OfficialRaceResultSummaryTestTags.CARD).assertIsDisplayed()
        composeTestRule.onNodeWithTag(OfficialRaceResultSummaryTestTags.OFFICIAL_TIME)
            .assertIsDisplayed()
            .assertTextContains("1:00:00")
        composeTestRule.onNodeWithTag(OfficialRaceResultSummaryTestTags.OFFICIAL_PACE_OR_SPEED)
            .assertIsDisplayed()
            .assertTextContains("40", substring = true)
            .assertTextContains("km/h", substring = true)
    }

    @Test
    fun testWorkoutDetailTabbedContent_showsOfficialResultCardOnlyWhenRaceFlagActive() {
        var isRace by mutableStateOf(true)
        val detailsTab = listOf(
            WorkoutDetailTabConfig(
                id = "overview",
                preset = com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailTabPreset.OVERVIEW,
                sections = listOf(WorkoutDetailSectionType.DETAILS)
            )
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                val workout = sampleWorkout(isRace = isRace)
                WorkoutDetailTabbedContent(
                    workoutData = workout,
                    tabs = detailsTab,
                    availability = WorkoutDetailSectionAvailability(
                        hasRpeAndFeel = false,
                        hasDescription = false,
                        hasExtrema = false,
                        hasMap = false,
                        hasActivityCarriageBar = false,
                        hasElevation = false,
                        hasCharts = false,
                        hasZones = false,
                        hasGradeDistribution = false,
                        hasHrv = false,
                        hasLaps = false,
                        hasStrava = false,
                        hasExportStatus = false,
                        hasPhotos = false
                    ),
                    detailPreferences = WorkoutDetailPreferences(),
                    tuningConfig = TuningConfig(),
                    activeScrubPath = null,
                    hasAltitudeData = false,
                    splitChartData = null,
                    selectedLapNr = null,
                    onSelectLapNr = {},
                    hrZoneDistribution = null,
                    powerZoneDistribution = null,
                    effectiveHrZoneDisplayMode = ZoneCardDisplayMode.COLUMNS,
                    effectivePowerZoneDisplayMode = ZoneCardDisplayMode.COLUMNS,
                    onHrZoneDisplayModeChange = {},
                    onPowerZoneDisplayModeChange = {},
                    useStatusBarsPadding = false,
                    onClusterClick = null,
                    onEditWorkout = null,
                    headerActions = {},
                    onOpenTabsConfig = {},
                    mapContent = {},
                    mapOverlay = {},
                    raceResultOverride = sampleRaceResult()
                )
            }
        }

        // Visible when isRace == true and RaceResult exists
        composeTestRule.onNodeWithTag(OfficialRaceResultSummaryTestTags.CARD).assertIsDisplayed()

        // Hidden immediately when isRace == false even if RaceResult remains in DB
        isRace = false
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(OfficialRaceResultSummaryTestTags.CARD).assertDoesNotExist()
    }

    @Test
    fun testOfficialRaceResultFormCard_showsSportSpecificPresetsForBikeAndOther() {
        var sport by mutableStateOf(BSportType.BIKE)
        var formState by mutableStateOf(RaceResultFormState())

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    OfficialRaceResultFormCard(
                        formState = formState,
                        units = MyUnits.METRIC,
                        canUseTrackedValues = false,
                        showValidation = false,
                        onSelectPreset = { formState = formState.selectPreset(it, MyUnits.METRIC) },
                        onDistanceChange = { formState = formState.updateCustomDistanceText(it) },
                        onTimeChange = {},
                        onPlaceOverallChange = {},
                        onTotalFinishersChange = {},
                        onAgeGroupChange = {},
                        onPlaceAgeGroupChange = {},
                        onTotalAgeGroupFinishersChange = {},
                        onPlaceGenderChange = {},
                        onTotalGenderFinishersChange = {},
                        onBibNumberChange = {},
                        onResultsUrlChange = {},
                        onUseTrackedValues = {},
                        onClearResult = {},
                        sportType = sport
                    )
                }
            }
        }

        // Bike shows cycling presets and hides running-only Half Marathon / Marathon
        composeTestRule.onNodeWithTag(OfficialRaceResultFormTestTags.presetChip(RaceDistancePreset.PRESET_40K_TT))
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag(OfficialRaceResultFormTestTags.presetChip(RaceDistancePreset.PRESET_100K))
            .assertIsDisplayed()
            .performClick()
        composeTestRule.onNodeWithTag(OfficialRaceResultFormTestTags.presetChip(RaceDistancePreset.PRESET_150K))
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag(OfficialRaceResultFormTestTags.presetChip(RaceDistancePreset.PRESET_200K))
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag(OfficialRaceResultFormTestTags.presetChip(RaceDistancePreset.PRESET_HALF_MARATHON))
            .assertDoesNotExist()
        composeTestRule.onNodeWithTag(OfficialRaceResultFormTestTags.presetChip(RaceDistancePreset.PRESET_MARATHON))
            .assertDoesNotExist()
        assertEquals(RaceDistancePreset.PRESET_100K, formState.distancePreset)
        assertEquals("100", formState.officialDistanceText)

        // Other shows generic 5K / 10K / Custom only
        sport = BSportType.UNKNOWN
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(OfficialRaceResultFormTestTags.presetChip(RaceDistancePreset.PRESET_5K))
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag(OfficialRaceResultFormTestTags.presetChip(RaceDistancePreset.PRESET_10K))
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag(OfficialRaceResultFormTestTags.presetChip(RaceDistancePreset.PRESET_CUSTOM))
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag(OfficialRaceResultFormTestTags.presetChip(RaceDistancePreset.PRESET_HALF_MARATHON))
            .assertDoesNotExist()
        composeTestRule.onNodeWithTag(OfficialRaceResultFormTestTags.presetChip(RaceDistancePreset.PRESET_MARATHON))
            .assertDoesNotExist()
        composeTestRule.onNodeWithTag(OfficialRaceResultFormTestTags.presetChip(RaceDistancePreset.PRESET_100K))
            .assertDoesNotExist()
    }

    @Tst("TST-REV-027.3")
    @Test
    fun testOfficialRaceResultSummaryCard_linkedTriathlonSuppressesCombinedSpeedAndShowsSplitsStrip() {
        val linkedTriOnBike = RaceResult(
            id = 55L,
            workoutId = 42L,
            bSport = RaceSportType.TRIATHLON.storageKey,
            distanceCategory = RaceDistanceCategory.CAT_TRI_OLYMPIC,
            officialDistanceM = RaceDistanceCategory.DIST_TRI_OLYMPIC_TOTAL_M,
            officialTimeMs = 8_140_000L,
            triathlonSplits = TriathlonSplits(
                swimTimeMs = 1_560_000L,
                swimDistanceM = 1_500.0,
                t1TimeMs = 125_000L,
                bikeTimeMs = 3_900_000L,
                bikeDistanceM = 40_000.0,
                t2TimeMs = 95_000L,
                runTimeMs = 2_460_000L,
                runDistanceM = 10_000.0
            )
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                OfficialRaceResultSummaryCard(
                    raceResult = linkedTriOnBike,
                    bSportType = BSportType.BIKE // underlying workout is BIKE, raceResult overrides to TRIATHLON
                )
            }
        }

        composeTestRule.onNodeWithTag(OfficialRaceResultSummaryTestTags.CARD).assertIsDisplayed()
        composeTestRule.onNodeWithTag(OfficialRaceResultSummaryTestTags.OFFICIAL_TIME)
            .assertIsDisplayed()
            .assertTextContains("2:15:40")
        // Gate 3 Guardrail #3: combined pace/speed must be suppressed for linked Triathlons
        composeTestRule.onNodeWithTag(OfficialRaceResultSummaryTestTags.OFFICIAL_PACE_OR_SPEED)
            .assertDoesNotExist()
        composeTestRule.onNodeWithTag(TriathlonSplitsTestTags.DISPLAY_STRIP).assertIsDisplayed()
        composeTestRule.onNodeWithTag(TriathlonSplitsTestTags.displayPill("swim")).assertIsDisplayed()
        composeTestRule.onNodeWithTag(TriathlonSplitsTestTags.displayPill("t1")).assertIsDisplayed()
        composeTestRule.onNodeWithTag(TriathlonSplitsTestTags.displayPill("bike")).assertIsDisplayed()
        composeTestRule.onNodeWithTag(TriathlonSplitsTestTags.displayPill("t2")).assertIsDisplayed()
        composeTestRule.onNodeWithTag(TriathlonSplitsTestTags.displayPill("run")).assertIsDisplayed()
    }

    @Tst("TST-REV-027.3")
    @Test
    fun testOfficialRaceResultSummaryCard_splitOnlyLinkedTriathlonIsDisplayable() {
        val splitOnlyTri = RaceResult(
            id = 56L,
            workoutId = 42L,
            bSport = RaceSportType.TRIATHLON.storageKey,
            triathlonSplits = TriathlonSplits(swimTimeMs = 900_000L)
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                OfficialRaceResultSummaryCard(
                    raceResult = splitOnlyTri,
                    bSportType = BSportType.BIKE
                )
            }
        }

        composeTestRule.onNodeWithTag(OfficialRaceResultSummaryTestTags.CARD).assertIsDisplayed()
        composeTestRule.onNodeWithTag(TriathlonSplitsTestTags.DISPLAY_STRIP).assertIsDisplayed()
        composeTestRule.onNodeWithTag(TriathlonSplitsTestTags.displayPill("swim")).assertIsDisplayed()
    }
}
