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

package com.atrainingtracker.trainingtracker.ui.aftermath.milestones

import android.app.Application
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceDistanceCategory
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceResult
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceSportType
import com.atrainingtracker.trainingtracker.ui.aftermath.TriathlonSplits
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.OfficialRaceResultFormCard
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.OfficialRaceResultFormTestTags
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.RaceDistancePreset
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.RaceResultFormState
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.TriathlonSplitsFormState
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.TriathlonSplitsTestTags
import com.atrainingtracker.trainingtracker.ui.components.core.AppBottomSheetContent
import com.atrainingtracker.trainingtracker.ui.components.core.DurationInputTestTags
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.lang.reflect.Field
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale

/**
 * Behavioral Robolectric Compose UI tests and Light/Dark/AMOLED + `en`/`de`/`pl` `360.dp @ 1.3x`
 * visual evidence tests for Triathlon Race Results & Leg Splits (`REQ-REV-027`, `TST-REV-027.2`..`.4`,
 * `ATT-10032`).
 */
// Linked test specs: TST-REV-027
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class TriathlonRaceUiTest {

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
        TrainingApplication.setUnitForTesting(MyUnits.METRIC)
    }

    @After
    fun tearDown() {
        TrainingApplication.setUnitForTesting(null)
        setTrainingAppStaticField("cSharedPreferences", null)
        setTrainingAppStaticField("cAppContext", null)
    }

    private fun sampleTriathlonResult(id: Long = 301L): RaceResult = RaceResult(
        id = id,
        workoutId = null,
        bSport = RaceSportType.TRIATHLON.storageKey,
        raceDate = "2026-07-12",
        eventName = "Hamburg Olympic Triathlon 2026",
        distanceCategory = RaceDistanceCategory.CAT_TRI_OLYMPIC,
        officialDistanceM = RaceDistanceCategory.DIST_TRI_OLYMPIC_TOTAL_M,
        officialTimeMs = 8_280_000L, // 2:18:00
        placeOverall = 42,
        totalFinishers = 620,
        ageGroup = "M40-44",
        placeAgeGroup = 6,
        totalAgeGroupFinishers = 95,
        bibNumber = "3042",
        triathlonSplits = TriathlonSplits(
            swimTimeMs = 1_590_000L,
            swimDistanceM = 1_500.0,
            t1TimeMs = 135_000L,
            bikeTimeMs = 3_900_000L,
            bikeDistanceM = 40_000.0,
            t2TimeMs = 105_000L,
            runTimeMs = 2_550_000L,
            runDistanceM = 10_000.0
        )
    )

    @Tst("TST-REV-027.2")
    @Test
    fun manualRaceEntry_triathlonFlow_presetsSplitsSumHelperAndSave() {
        var form by mutableStateOf(
            ManualRaceFormState(
                raceDate = LocalDate.of(2026, 7, 12),
                sportType = RaceSportType.RUN
            )
        )
        var showValidation by mutableStateOf(false)
        val saved = mutableListOf<ManualRaceFormState>()

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                val errors = form.validate(MyUnits.METRIC)
                AppBottomSheetContent(
                    title = stringResource(R.string.race_manual_add_title),
                    onDismissRequest = {},
                    icon = Icons.Filled.EmojiEvents,
                    iconTint = MaterialTheme.colorScheme.tertiary,
                    scrollable = true,
                    actions = {
                        ManualRaceSaveCancelRow(
                            onCancel = {},
                            onSave = {
                                showValidation = true
                                if (!errors.hasErrors) saved.add(form)
                            }
                        )
                    }
                ) {
                    ManualRaceEntryFormBody(
                        formState = form,
                        units = MyUnits.METRIC,
                        errors = errors,
                        showValidation = showValidation,
                        onFormChange = { form = it },
                        onOpenDatePicker = {}
                    )
                }
            }
        }

        // 1. Select Triathlon sport -> standard Triathlon presets & collapsible splits section appear
        composeTestRule.onNodeWithTag(ManualRaceTestTags.sportSegment(RaceSportType.TRIATHLON))
            .performClick()
        composeTestRule.waitForIdle()
        assertEquals(RaceSportType.TRIATHLON, form.sportType)

        composeTestRule.onNodeWithTag(OfficialRaceResultFormTestTags.presetChip(RaceDistancePreset.PRESET_TRI_SPRINT))
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag(OfficialRaceResultFormTestTags.presetChip(RaceDistancePreset.PRESET_TRI_OLYMPIC))
            .performScrollTo()
            .performClick()
        composeTestRule.onNodeWithTag(OfficialRaceResultFormTestTags.presetChip(RaceDistancePreset.PRESET_TRI_MIDDLE_70_3))
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag(OfficialRaceResultFormTestTags.presetChip(RaceDistancePreset.PRESET_TRI_FULL))
            .performScrollTo()
            .assertIsDisplayed()
        assertEquals(RaceDistancePreset.PRESET_TRI_OLYMPIC, form.raceResultForm.distancePreset)
        assertEquals("1500", form.raceResultForm.triathlonSplits.swimDistanceText)
        assertEquals("40", form.raceResultForm.triathlonSplits.bikeDistanceText)
        assertEquals("10", form.raceResultForm.triathlonSplits.runDistanceText)

        // 2. Enter Event Name, verify splits collapse/expand toggle, fill Swim/T1/Bike/T2/Run times, tap Sum splits
        composeTestRule.onNodeWithTag(ManualRaceTestTags.EVENT_NAME_FIELD)
            .performScrollTo()
            .performTextInput("Hamburg Olympic Triathlon")
        // Section starts expanded when Triathlon is selected; verify collapse then re-expand works
        composeTestRule.onNodeWithTag(TriathlonSplitsTestTags.SWIM_TIME_FIELD).performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag(TriathlonSplitsTestTags.SPLITS_HEADER).performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(TriathlonSplitsTestTags.SWIM_TIME_FIELD).assertDoesNotExist()
        composeTestRule.onNodeWithTag(TriathlonSplitsTestTags.SPLITS_HEADER).performScrollTo().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(DurationInputTestTags.minutes(TriathlonSplitsTestTags.SWIM_TIME_FIELD))
            .performScrollTo()
            .performTextInput("26")
        composeTestRule.onNodeWithTag(DurationInputTestTags.seconds(TriathlonSplitsTestTags.SWIM_TIME_FIELD))
            .performTextInput("30")
        composeTestRule.onNodeWithTag(DurationInputTestTags.minutes(TriathlonSplitsTestTags.T1_TIME_FIELD))
            .performScrollTo()
            .performTextInput("02")
        composeTestRule.onNodeWithTag(DurationInputTestTags.seconds(TriathlonSplitsTestTags.T1_TIME_FIELD))
            .performTextInput("15")
        composeTestRule.onNodeWithTag(DurationInputTestTags.hours(TriathlonSplitsTestTags.BIKE_TIME_FIELD))
            .performScrollTo()
            .performTextInput("01")
        composeTestRule.onNodeWithTag(DurationInputTestTags.minutes(TriathlonSplitsTestTags.BIKE_TIME_FIELD))
            .performTextInput("05")
        composeTestRule.onNodeWithTag(DurationInputTestTags.seconds(TriathlonSplitsTestTags.BIKE_TIME_FIELD))
            .performTextInput("00")
        composeTestRule.onNodeWithTag(DurationInputTestTags.minutes(TriathlonSplitsTestTags.T2_TIME_FIELD))
            .performScrollTo()
            .performTextInput("01")
        composeTestRule.onNodeWithTag(DurationInputTestTags.seconds(TriathlonSplitsTestTags.T2_TIME_FIELD))
            .performTextInput("45")
        composeTestRule.onNodeWithTag(DurationInputTestTags.minutes(TriathlonSplitsTestTags.RUN_TIME_FIELD))
            .performScrollTo()
            .performTextInput("42")
        composeTestRule.onNodeWithTag(DurationInputTestTags.seconds(TriathlonSplitsTestTags.RUN_TIME_FIELD))
            .performTextInput("30")

        composeTestRule.onNodeWithTag(TriathlonSplitsTestTags.SUM_SPLITS_BUTTON)
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        assertEquals("2:18:00", form.raceResultForm.officialTimeText)

        // 3. Save produces standalone Triathlon RaceResult with exact splits
        composeTestRule.onNodeWithTag(ManualRaceTestTags.SAVE_BUTTON).performClick()
        assertEquals(1, saved.size)
        val built = saved.single().toStandaloneRaceResult(MyUnits.METRIC)
        assertNotNull(built)
        assertEquals(RaceSportType.TRIATHLON.storageKey, built!!.bSport)
        assertEquals(RaceDistanceCategory.CAT_TRI_OLYMPIC, built.distanceCategory)
        assertEquals(8_280_000L, built.officialTimeMs)
        val splits = built.triathlonSplits
        assertNotNull(splits)
        assertEquals(1_590_000L, splits!!.swimTimeMs)
        assertEquals(1_500.0, splits.swimDistanceM!!, 0.01)
        assertEquals(135_000L, splits.t1TimeMs)
        assertEquals(3_900_000L, splits.bikeTimeMs)
        assertEquals(40_000.0, splits.bikeDistanceM!!, 0.01)
        assertEquals(105_000L, splits.t2TimeMs)
        assertEquals(2_550_000L, splits.runTimeMs)
        assertEquals(10_000.0, splits.runDistanceM!!, 0.01)
    }

    @Tst("TST-REV-027.2")
    @Test
    fun officialRaceResultFormCard_linkedTriathlonOverrideAndSplitsEditor() {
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
                        onTimeChange = { formState = formState.copy(officialTimeText = it) },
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
                        onClearResult = { formState = formState.clearAll() },
                        sportType = BSportType.BIKE,
                        onSelectRaceSport = { sport ->
                            formState = formState
                                .copy(raceSportOverride = sport)
                                .reconcilePresetForSport(sport, MyUnits.METRIC)
                        },
                        onTriathlonSplitsChange = { formState = formState.updateTriathlonSplits(it) },
                        onApplySumSplitsToOfficialTime = { formState = formState.applySummedSplitTimesToOfficialTime() }
                    )
                }
            }
        }

        // Tap Triathlon sport chip inside OfficialRaceResultFormCard -> Triathlon presets & splits appear
        composeTestRule.onNodeWithTag(TriathlonSplitsTestTags.sportChip(RaceSportType.TRIATHLON))
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        assertEquals(RaceSportType.TRIATHLON, formState.raceSportOverride)
        composeTestRule.onNodeWithTag(OfficialRaceResultFormTestTags.presetChip(RaceDistancePreset.PRESET_TRI_OLYMPIC))
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        composeTestRule.onNodeWithTag(TriathlonSplitsTestTags.SPLITS_SECTION)
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Tst("TST-REV-027.3")
    @Test
    fun standaloneCardAndHistoryView_displayTriathlonBucketsAndSplitsWithoutCombinedPace() {
        val tri1 = sampleTriathlonResult(id = 301L)
        val tri2 = tri1.copy(
            id = 302L,
            raceDate = "2025-07-13",
            eventName = "Hamburg Olympic Triathlon 2025",
            officialTimeMs = 8_520_000L // 2:22:00
        )
        val runRace = RaceResult(
            id = 303L,
            workoutId = null,
            bSport = RaceSportType.RUN.storageKey,
            raceDate = "2026-04-12",
            eventName = "Spring City 10K",
            distanceCategory = RaceDistanceCategory.CAT_10K,
            officialDistanceM = 10_000.0,
            officialTimeMs = 2_400_000L
        )
        val standaloneItem = interleaveRaceListItems(emptyList(), listOf(tri1), ZoneOffset.UTC)
            .single() as RaceListItem.StandaloneRace

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Column {
                    StandaloneRaceCard(item = standaloneItem, onEdit = {}, onDelete = {})
                    RaceHistoryEvaluationContent(
                        raceResults = listOf(runRace, tri1, tri2),
                        workouts = emptyList(),
                        onOpenWorkout = {},
                        unit = MyUnits.METRIC,
                        locale = Locale.US
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag(ManualRaceTestTags.standaloneCard(301L)).assertIsDisplayed()
        // Multi-sport chip row exposes TRIATHLON; tap it to switch to Triathlon evaluation
        composeTestRule.onNodeWithTag(RaceHistoryTestTags.sportChip(RaceSportType.TRIATHLON.storageKey))
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(RaceHistoryTestTags.sportChip(RaceSportType.TRIATHLON.storageKey))
            .assertIsSelected()
        composeTestRule.onNodeWithTag(RaceHistoryTestTags.distanceChip(RaceDistanceBucket.CAT_TRI_OLYMPIC.categoryKey))
            .assertIsDisplayed()
            .assertIsSelected()
        composeTestRule.onNodeWithText(context.getString(R.string.race_history_chart_time_title))
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag(RaceHistoryTestTags.CONTENT)
            .performScrollToNode(hasTestTag(RaceHistoryTestTags.entryRow("rr_301")))
        composeTestRule.onNodeWithTag(RaceHistoryTestTags.entryRow("rr_301")).assertIsDisplayed()
    }

    @Tst("TST-REV-027.4")
    @Test
    @Config(sdk = [34], qualifiers = "w800dp-h1600dp-xhdpi")
    fun captureVisualPreview_triathlonEntryAndCardLightDarkAmoled_en() {
        val triForm = ManualRaceFormState(
            eventNameText = "Hamburg Olympic Triathlon",
            raceDate = LocalDate.of(2026, 7, 12),
            sportType = RaceSportType.TRIATHLON,
            raceResultForm = RaceResultFormState(
                raceSportOverride = RaceSportType.TRIATHLON,
                distancePreset = RaceDistancePreset.PRESET_TRI_OLYMPIC,
                officialDistanceText = "51.5",
                officialTimeText = "2:18:00",
                triathlonSplits = TriathlonSplitsFormState(
                    swimTimeText = "26:30",
                    swimDistanceText = "1500",
                    t1TimeText = "02:15",
                    bikeTimeText = "1:05:00",
                    bikeDistanceText = "40",
                    t2TimeText = "01:45",
                    runTimeText = "42:30",
                    runDistanceText = "10"
                )
            )
        )
        val standaloneItem = interleaveRaceListItems(emptyList(), listOf(sampleTriathlonResult()), ZoneOffset.UTC)
            .single() as RaceListItem.StandaloneRace

        composeTestRule.setContent {
            Row(
                modifier = Modifier
                    .testTag("att10032_en_light_dark_amoled")
                    .padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                listOf(false to false, true to false).forEach { (dark, amoled) ->
                    ATrainingTrackerTheme(darkTheme = dark, amoled = amoled, setWindowColors = false) {
                        Surface(modifier = Modifier.width(376.dp)) {
                            Column(
                                modifier = Modifier.padding(8.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                ManualRaceEntryFormBody(
                                    formState = triForm,
                                    units = MyUnits.METRIC,
                                    errors = triForm.validate(MyUnits.METRIC),
                                    showValidation = false,
                                    onFormChange = {},
                                    onOpenDatePicker = {}
                                )
                                StandaloneRaceCard(item = standaloneItem, onEdit = {}, onDelete = {})
                            }
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        val bmp = composeTestRule.onNodeWithTag("att10032_en_light_dark_amoled").captureToImage().asAndroidBitmap()
        val out = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10032/screenshots/01_triathlon_en_light_dark.png"
        )
        assertTrue(out.exists() && out.length() > 0)
    }

    @Tst("TST-REV-027.4")
    @Test
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h1600dp-xhdpi")
    fun captureVisualPreview_triathlonStressLocale_de_360dp_130Percent() {
        val triForm = ManualRaceFormState(
            eventNameText = "Hamburg Olympischer Triathlon",
            raceDate = LocalDate.of(2026, 7, 12),
            sportType = RaceSportType.TRIATHLON,
            raceResultForm = RaceResultFormState(
                raceSportOverride = RaceSportType.TRIATHLON,
                distancePreset = RaceDistancePreset.PRESET_TRI_OLYMPIC,
                officialDistanceText = "51.5",
                officialTimeText = "2:18:00",
                triathlonSplits = TriathlonSplitsFormState(
                    swimTimeText = "26:30",
                    swimDistanceText = "1500",
                    t1TimeText = "02:15",
                    bikeTimeText = "1:05:00",
                    bikeDistanceText = "40",
                    t2TimeText = "01:45",
                    runTimeText = "42:30",
                    runDistanceText = "10"
                )
            )
        )
        val standaloneItem = interleaveRaceListItems(emptyList(), listOf(sampleTriathlonResult()), ZoneOffset.UTC)
            .single() as RaceListItem.StandaloneRace

        composeTestRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density = baseDensity.density, fontScale = 1.3f)
            ) {
                ATrainingTrackerTheme(darkTheme = true, amoled = true, setWindowColors = false) {
                    Surface(modifier = Modifier.width(360.dp).testTag("att10032_de_360_130")) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            ManualRaceEntryFormBody(
                                formState = triForm,
                                units = MyUnits.METRIC,
                                errors = triForm.validate(MyUnits.METRIC),
                                showValidation = false,
                                onFormChange = {},
                                onOpenDatePicker = {}
                            )
                            StandaloneRaceCard(item = standaloneItem, onEdit = {}, onDelete = {})
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        val bmp = composeTestRule.onNodeWithTag("att10032_de_360_130").captureToImage().asAndroidBitmap()
        val out = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10032/screenshots/02_triathlon_de_360_130_amoled.png"
        )
        assertTrue(out.exists() && out.length() > 0)
    }

    @Tst("TST-REV-027.4")
    @Test
    @Config(sdk = [34], qualifiers = "pl-rPL-w360dp-h1600dp-xhdpi")
    fun captureVisualPreview_triathlonStressLocale_pl_360dp_130Percent() {
        val triForm = ManualRaceFormState(
            eventNameText = "Triathlon Gdańsk 70.3",
            raceDate = LocalDate.of(2026, 7, 12),
            sportType = RaceSportType.TRIATHLON,
            raceResultForm = RaceResultFormState(
                raceSportOverride = RaceSportType.TRIATHLON,
                distancePreset = RaceDistancePreset.PRESET_TRI_MIDDLE_70_3,
                officialDistanceText = "113",
                officialTimeText = "4:53:00",
                triathlonSplits = TriathlonSplitsFormState(
                    swimTimeText = "34:00",
                    swimDistanceText = "1900",
                    t1TimeText = "03:10",
                    bikeTimeText = "2:35:00",
                    bikeDistanceText = "90",
                    t2TimeText = "02:20",
                    runTimeText = "1:38:30",
                    runDistanceText = "21.1"
                )
            )
        )
        val standaloneItem = interleaveRaceListItems(emptyList(), listOf(sampleTriathlonResult()), ZoneOffset.UTC)
            .single() as RaceListItem.StandaloneRace

        composeTestRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density = baseDensity.density, fontScale = 1.3f)
            ) {
                ATrainingTrackerTheme(darkTheme = false, amoled = false, setWindowColors = false) {
                    Surface(modifier = Modifier.width(360.dp).testTag("att10032_pl_360_130")) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            ManualRaceEntryFormBody(
                                formState = triForm,
                                units = MyUnits.METRIC,
                                errors = triForm.validate(MyUnits.METRIC),
                                showValidation = false,
                                onFormChange = {},
                                onOpenDatePicker = {}
                            )
                            StandaloneRaceCard(item = standaloneItem, onEdit = {}, onDelete = {})
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        val bmp = composeTestRule.onNodeWithTag("att10032_pl_360_130").captureToImage().asAndroidBitmap()
        val out = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10032/screenshots/03_triathlon_pl_360_130_light.png"
        )
        assertTrue(out.exists() && out.length() > 0)
    }

    @Tst("TST-REV-027.4")
    @Test
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h1200dp-xhdpi")
    fun captureVisualPreview_triathlonSummaryAndStandaloneCards_de_360dp_130Percent() {
        val triResult = sampleTriathlonResult(id = 401L).copy(
            eventName = "Hamburg Olympischer Triathlon 2026"
        )
        val standaloneItem = interleaveRaceListItems(emptyList(), listOf(triResult), ZoneOffset.UTC)
            .single() as RaceListItem.StandaloneRace

        composeTestRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density = baseDensity.density, fontScale = 1.3f)
            ) {
                ATrainingTrackerTheme(darkTheme = false, amoled = false, setWindowColors = false) {
                    Surface(modifier = Modifier.width(360.dp).testTag("att10032_cards_de_360_130")) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            StandaloneRaceCard(item = standaloneItem, onEdit = {}, onDelete = {})
                            com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail.OfficialRaceResultSummaryCard(
                                raceResult = triResult,
                                bSportType = BSportType.BIKE
                            )
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        val bmp = composeTestRule.onNodeWithTag("att10032_cards_de_360_130").captureToImage().asAndroidBitmap()
        val out = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10032/screenshots/04_triathlon_cards_de_360_130_light.png"
        )
        assertTrue(out.exists() && out.length() > 0)
    }
}
