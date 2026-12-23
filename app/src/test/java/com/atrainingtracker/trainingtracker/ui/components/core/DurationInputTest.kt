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

package com.atrainingtracker.trainingtracker.ui.components.core

import android.app.Application
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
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
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.OfficialRaceResultFormCard
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.OfficialRaceResultFormTestTags
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.RaceDistancePreset
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.RaceResultFormState
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.RaceResultFormatting
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.TriathlonSplitsFormState
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.TriathlonSplitsTestTags
import com.atrainingtracker.trainingtracker.ui.aftermath.milestones.ManualRaceEntryFormBody
import com.atrainingtracker.trainingtracker.ui.aftermath.milestones.ManualRaceFormState
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
import java.time.LocalDateTime

/**
 * Behavioral unit, Robolectric Compose UI, and `Rule 8.5` multi-locale/multi-theme visual tests
 * for segmented [DurationInput] across `ManualRaceEntrySheet`, `OfficialRaceResultFormCard`, and
 * `TriathlonSplitsEditorSection` (`REQ-REV-026`, `REQ-REV-027`, `REQ-WKO-040`, `ATT-10733`).
 */
// Linked test specs: TST-REV-026, TST-REV-027, TST-WKO-040
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class DurationInputTest {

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

    private fun sampleWorkout(): WorkoutData = WorkoutData(
        id = 77L,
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
        race = true,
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

    @Tst("TST-WKO-040.1")
    @Test
    fun durationSegments_smartPasteBlankHoursValidationAndAutoAdvance() {
        // 1. Auto-advance HH -> MM -> SS on 2 digits
        val r1 = DurationSegments().onSegmentValueChange(DurationSegment.HOURS, "0")
        assertNull(r1.nextFocus)
        assertNull("Single leading zero must not prematurely trigger local error", r1.segments.localValidationErrorRes())
        val r2 = r1.segments.onSegmentValueChange(DurationSegment.HOURS, "01")
        assertEquals(DurationSegment.MINUTES, r2.nextFocus)
        val r3 = r2.segments.onSegmentValueChange(DurationSegment.MINUTES, "28")
        assertEquals(DurationSegment.SECONDS, r3.nextFocus)
        val r4 = r3.segments.onSegmentValueChange(DurationSegment.SECONDS, "42")
        assertNull(r4.nextFocus)
        assertEquals("1:28:42", r4.emittedValue)
        assertEquals(5_322_000L, RaceResultFormatting.parseOfficialTimeMs(r4.emittedValue))

        // 2. Two-digit Ironman hours (10:45:12)
        val ironman = DurationSegments("10", "45", "12")
        assertEquals("10:45:12", ironman.toFormValue())
        assertEquals(38_712_000L, RaceResultFormatting.parseOfficialTimeMs(ironman.toFormValue()))

        // 3. Blank hours for < 1h durations (T1 02:45 -> 165,000 ms; 45s -> 45,000 ms)
        val shortSplit = DurationSegments("", "02", "45")
        assertEquals("02:45", shortSplit.toFormValue())
        assertEquals(165_000L, RaceResultFormatting.parseOfficialTimeMs(shortSplit.toFormValue()))
        assertNull(shortSplit.localValidationErrorRes())
        assertEquals("00:45", DurationSegments("", "", "45").toFormValue())
        assertEquals(45_000L, RaceResultFormatting.parseOfficialTimeMs(DurationSegments("", "", "45").toFormValue()))

        // 4. Smart paste normalization
        assertEquals(DurationSegments("01", "28", "42"), DurationSegments.parseSmartPaste("1:28:42"))
        assertEquals(DurationSegments("10", "45", "12"), DurationSegments.parseSmartPaste("10:45:12"))
        assertEquals(DurationSegments("", "03", "25"), DurationSegments.parseSmartPaste("03:25"))
        assertEquals(DurationSegments("", "42", "18"), DurationSegments.parseSmartPaste("42:18.5"))
        assertEquals(DurationSegments("", "42", "18"), DurationSegments.parseSmartPaste("42:18,5"))
        assertEquals(DurationSegments("01", "05", "09"), DurationSegments.parseSmartPaste("01:05:09"))
        assertEquals(DurationSegments("01", "28", "42"), DurationSegments.parseSmartPaste("012842"))
        assertEquals(DurationSegments("", "42", "18"), DurationSegments.parseSmartPaste("4218"))

        // 5. Validation rejects MM >= 60, SS >= 60, and all-zero 00:00:00 / 00:00
        val badMin = DurationSegments().onSegmentValueChange(DurationSegment.MINUTES, "65")
        assertNull("Invalid MM >= 60 must keep focus in MM instead of advancing", badMin.nextFocus)
        assertEquals(R.string.race_result_error_invalid_time, badMin.segments.localValidationErrorRes())
        assertEquals("0:65:00", badMin.emittedValue)
        assertNull(RaceResultFormatting.parseOfficialTimeMs(badMin.emittedValue))

        val badSec = DurationSegments("", "42", "60")
        assertEquals(R.string.race_result_error_invalid_time, badSec.localValidationErrorRes())
        assertNull(RaceResultFormatting.parseOfficialTimeMs(badSec.toFormValue()))

        val allZero = DurationSegments("00", "00", "00")
        assertEquals(R.string.race_result_error_invalid_time, allZero.localValidationErrorRes())
        assertNull(RaceResultFormatting.parseOfficialTimeMs(allZero.toFormValue()))

        val shortZero = DurationSegments("", "00", "00")
        assertEquals(R.string.race_result_error_invalid_time, shortZero.localValidationErrorRes())
        assertNull(RaceResultFormatting.parseOfficialTimeMs(shortZero.toFormValue()))
    }

    @OptIn(ExperimentalTestApi::class)
    @Tst("TST-REV-026.4")
    @Test
    fun durationInputUi_autoAdvancesOnTwoDigits_andBackspaceMovesFocusBack() {
        var timeValue by mutableStateOf("")
        val tag = OfficialRaceResultFormTestTags.TIME_FIELD

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Surface(modifier = Modifier.padding(16.dp)) {
                    DurationInput(
                        value = timeValue,
                        onValueChange = { timeValue = it },
                        label = stringResource(R.string.race_result_official_time_label),
                        testTagPrefix = tag,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        // Focus HH and enter 2 digits -> auto-advances to MM
        composeTestRule.onNodeWithTag(DurationInputTestTags.hours(tag)).performClick()
        composeTestRule.onNodeWithTag(DurationInputTestTags.hours(tag)).performTextInput("01")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(DurationInputTestTags.minutes(tag)).assertIsFocused()

        // Enter 2 digits in MM -> auto-advances to SS
        composeTestRule.onNodeWithTag(DurationInputTestTags.minutes(tag)).performTextInput("28")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(DurationInputTestTags.seconds(tag)).assertIsFocused()

        // Enter 2 digits in SS -> value becomes 1:28:42
        composeTestRule.onNodeWithTag(DurationInputTestTags.seconds(tag)).performTextInput("42")
        composeTestRule.waitForIdle()
        assertEquals("1:28:42", timeValue)

        // Reset to blank and verify Backspace on empty SS -> MM -> HH
        timeValue = ""
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(DurationInputTestTags.seconds(tag)).performClick()
        composeTestRule.onNodeWithTag(DurationInputTestTags.seconds(tag)).assertIsFocused()
        composeTestRule.onNodeWithTag(DurationInputTestTags.seconds(tag)).performKeyInput {
            pressKey(Key.Backspace)
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(DurationInputTestTags.minutes(tag)).assertIsFocused()

        composeTestRule.onNodeWithTag(DurationInputTestTags.minutes(tag)).performKeyInput {
            pressKey(Key.Backspace)
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(DurationInputTestTags.hours(tag)).assertIsFocused()
    }

    @Tst("TST-REV-026.4")
    @Test
    fun durationInputUi_smartPasteAndInlineValidationError() {
        var timeValue by mutableStateOf("")
        val tag = OfficialRaceResultFormTestTags.TIME_FIELD

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Surface(modifier = Modifier.padding(16.dp)) {
                    DurationInput(
                        value = timeValue,
                        onValueChange = { timeValue = it },
                        label = stringResource(R.string.race_result_official_time_label),
                        testTagPrefix = tag,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        // Paste "1:28:42" into HH
        composeTestRule.onNodeWithTag(DurationInputTestTags.hours(tag)).performTextInput("1:28:42")
        composeTestRule.waitForIdle()
        assertEquals("1:28:42", timeValue)
        composeTestRule.onNodeWithTag(DurationInputTestTags.hours(tag)).assertTextEquals("01")
        composeTestRule.onNodeWithTag(DurationInputTestTags.minutes(tag)).assertTextEquals("28")
        composeTestRule.onNodeWithTag(DurationInputTestTags.seconds(tag)).assertTextEquals("42")

        // Paste "42:18.5" into SS (resets HH blank, strips fractional .5)
        timeValue = ""
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(DurationInputTestTags.seconds(tag)).performTextInput("42:18.5")
        composeTestRule.waitForIdle()
        assertEquals("42:18", timeValue)
        composeTestRule.onNodeWithTag(DurationInputTestTags.hours(tag)).assertTextEquals("")
        composeTestRule.onNodeWithTag(DurationInputTestTags.minutes(tag)).assertTextEquals("42")
        composeTestRule.onNodeWithTag(DurationInputTestTags.seconds(tag)).assertTextEquals("18")

        // Invalid MM >= 60 shows inline M3 error text immediately
        timeValue = ""
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(DurationInputTestTags.minutes(tag)).performTextInput("65")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(context.getString(R.string.race_result_error_invalid_time))
            .assertIsDisplayed()
        assertNull(RaceResultFormatting.parseOfficialTimeMs(timeValue))
    }

    @OptIn(ExperimentalTestApi::class)
    @Tst("TST-REV-026.4")
    @Test
    fun durationInputUi_hydratedAndBackspaceReturnedSegments_placeCursorAtEndForImmediateDeletion() {
        var timeValue by mutableStateOf("")
        val tag = OfficialRaceResultFormTestTags.TIME_FIELD

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Surface(modifier = Modifier.padding(16.dp)) {
                    DurationInput(
                        value = timeValue,
                        onValueChange = { timeValue = it },
                        label = stringResource(R.string.race_result_official_time_label),
                        testTagPrefix = tag,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        // Programmatically hydrate "1:02:45" (e.g., via "Use split sum" or editing existing RaceResult)
        timeValue = "1:02:45"
        composeTestRule.waitForIdle()

        // Tap trailing area -> focuses SS with cursor at end (45|), so immediate Backspace deletes '5' then '4'
        composeTestRule.onNodeWithTag(DurationInputTestTags.trailingArea(tag)).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(DurationInputTestTags.seconds(tag)).assertIsFocused()

        composeTestRule.onNodeWithTag(DurationInputTestTags.seconds(tag)).performKeyInput {
            pressKey(Key.Backspace)
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(DurationInputTestTags.seconds(tag)).assertTextEquals("4")

        composeTestRule.onNodeWithTag(DurationInputTestTags.seconds(tag)).performKeyInput {
            pressKey(Key.Backspace)
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(DurationInputTestTags.seconds(tag)).assertTextEquals("")

        // Backspace on empty SS jumps to MM with cursor at end (02|), deleting '2' then '0'
        composeTestRule.onNodeWithTag(DurationInputTestTags.seconds(tag)).performKeyInput {
            pressKey(Key.Backspace)
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(DurationInputTestTags.minutes(tag)).assertIsFocused()

        composeTestRule.onNodeWithTag(DurationInputTestTags.minutes(tag)).performKeyInput {
            pressKey(Key.Backspace)
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(DurationInputTestTags.minutes(tag)).assertTextEquals("0")

        composeTestRule.onNodeWithTag(DurationInputTestTags.minutes(tag)).performKeyInput {
            pressKey(Key.Backspace)
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(DurationInputTestTags.minutes(tag)).assertTextEquals("")

        // Backspace on empty MM jumps to HH with cursor at end (01|), deleting '1'
        composeTestRule.onNodeWithTag(DurationInputTestTags.minutes(tag)).performKeyInput {
            pressKey(Key.Backspace)
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(DurationInputTestTags.hours(tag)).assertIsFocused()

        composeTestRule.onNodeWithTag(DurationInputTestTags.hours(tag)).performKeyInput {
            pressKey(Key.Backspace)
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(DurationInputTestTags.hours(tag)).assertTextEquals("0")

        // Auto-advancing from HH into a pre-populated MM ("28") places cursor at end (28|),
        // so typing a digit does not mangle into "32" and Backspace deletes '8' immediately
        timeValue = "28:42"
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(DurationInputTestTags.hours(tag)).performClick()
        composeTestRule.onNodeWithTag(DurationInputTestTags.hours(tag)).performTextInput("01")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(DurationInputTestTags.minutes(tag)).assertIsFocused()
        composeTestRule.onNodeWithTag(DurationInputTestTags.minutes(tag)).performTextInput("3")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(DurationInputTestTags.minutes(tag)).assertTextEquals("28")
        composeTestRule.onNodeWithTag(DurationInputTestTags.minutes(tag)).performKeyInput {
            pressKey(Key.Backspace)
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(DurationInputTestTags.minutes(tag)).assertTextEquals("2")
    }

    @OptIn(ExperimentalTestApi::class)
    @Tst("TST-WKO-040.1")
    @Test
    fun durationInputUi_smartPasteIntoNonEmptySegmentsAtAnyCursorIndex_normalizesCleanly() {
        // Pure unit verification of TextFieldValue inserted-substring extraction
        assertEquals(
            "1:28:42",
            DurationSegments.extractInsertedText(
                previous = TextFieldValue("1", TextRange(1)),
                incoming = TextFieldValue("11:28:42", TextRange(8))
            )
        )
        assertEquals(
            "03:25",
            DurationSegments.extractInsertedText(
                previous = TextFieldValue("01", TextRange(0)),
                incoming = TextFieldValue("03:2501", TextRange(5))
            )
        )
        assertEquals(
            "012842",
            DurationSegments.extractInsertedText(
                previous = TextFieldValue("01", TextRange(2)),
                incoming = TextFieldValue("01012842", TextRange(8))
            )
        )

        var timeValue by mutableStateOf("")
        val tag = OfficialRaceResultFormTestTags.TIME_FIELD

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Surface(modifier = Modifier.padding(16.dp)) {
                    DurationInput(
                        value = timeValue,
                        onValueChange = { timeValue = it },
                        label = stringResource(R.string.race_result_official_time_label),
                        testTagPrefix = tag,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        // 1. Existing "1" in HH + paste "1:28:42" at end -> normalizes to 1:28:42 (not 11:28:42!)
        composeTestRule.onNodeWithTag(DurationInputTestTags.hours(tag)).performTextInput("1")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(DurationInputTestTags.hours(tag)).performTextInput("1:28:42")
        composeTestRule.waitForIdle()
        assertEquals("1:28:42", timeValue)
        composeTestRule.onNodeWithTag(DurationInputTestTags.hours(tag)).assertTextEquals("01")
        composeTestRule.onNodeWithTag(DurationInputTestTags.minutes(tag)).assertTextEquals("28")
        composeTestRule.onNodeWithTag(DurationInputTestTags.seconds(tag)).assertTextEquals("42")

        // 2. Existing "01" in HH + cursor at index 0 + paste "03:25" -> normalizes to 03:25 with blank HH
        composeTestRule.onNodeWithTag(DurationInputTestTags.hours(tag)).performClick()
        composeTestRule.onNodeWithTag(DurationInputTestTags.hours(tag)).performTextInputSelection(TextRange(0))
        composeTestRule.onNodeWithTag(DurationInputTestTags.hours(tag)).performTextInput("03:25")
        composeTestRule.waitForIdle()
        assertEquals("03:25", timeValue)
        composeTestRule.onNodeWithTag(DurationInputTestTags.hours(tag)).assertTextEquals("")
        composeTestRule.onNodeWithTag(DurationInputTestTags.minutes(tag)).assertTextEquals("03")
        composeTestRule.onNodeWithTag(DurationInputTestTags.seconds(tag)).assertTextEquals("25")

        // 3. Hydrate "1:00:00" (HH="01") + paste compact 6 digits "012842" into non-empty HH -> 1:28:42
        timeValue = "1:00:00"
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(DurationInputTestTags.hours(tag)).performTextInput("012842")
        composeTestRule.waitForIdle()
        assertEquals("1:28:42", timeValue)
        composeTestRule.onNodeWithTag(DurationInputTestTags.hours(tag)).assertTextEquals("01")
        composeTestRule.onNodeWithTag(DurationInputTestTags.minutes(tag)).assertTextEquals("28")
        composeTestRule.onNodeWithTag(DurationInputTestTags.seconds(tag)).assertTextEquals("42")
    }

    @Tst("TST-WKO-040.3")
    @Test
    fun officialRaceResultFormCard_hydratesSubSecondUntouched_andSyncsTrackedSumAndClear() {
        val workout = sampleWorkout()
        val legacySubSecondRace = RaceResult(
            id = 5L,
            workoutId = workout.id,
            bSport = RaceSportType.RUN.storageKey,
            distanceCategory = RaceDistanceCategory.CAT_10K,
            officialDistanceM = 10_000.0,
            officialTimeMs = 2_538_500L // 42:18.5
        )
        var formState by mutableStateOf(RaceResultFormState.fromRaceResult(legacySubSecondRace, MyUnits.METRIC))
        val timeTag = OfficialRaceResultFormTestTags.TIME_FIELD

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    OfficialRaceResultFormCard(
                        formState = formState,
                        units = MyUnits.METRIC,
                        canUseTrackedValues = true,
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
                        onUseTrackedValues = { formState = formState.applyTrackedValues(workout, MyUnits.METRIC) },
                        onClearResult = { formState = formState.clearAll() },
                        sportType = BSportType.RUN,
                        onSelectRaceSport = { formState = formState.selectRaceSport(it, MyUnits.METRIC) },
                        onTriathlonSplitsChange = { formState = formState.updateTriathlonSplits(it) },
                        onApplySumSplitsToOfficialTime = {
                            formState = formState.applySummedSplitTimesToOfficialTime()
                        }
                    )
                }
            }
        }

        // Legacy sub-second record displays clean whole seconds while preserving untouched .5 precision
        composeTestRule.onNodeWithTag(DurationInputTestTags.hours(timeTag)).assertTextEquals("")
        composeTestRule.onNodeWithTag(DurationInputTestTags.minutes(timeTag)).assertTextEquals("42")
        composeTestRule.onNodeWithTag(DurationInputTestTags.seconds(timeTag)).assertTextEquals("18")
        assertEquals("42:18.5", formState.officialTimeText)
        assertEquals(2_538_500L, formState.toRaceResult(workout, MyUnits.METRIC)?.officialTimeMs)

        // Tap "Use tracked values" -> updates segmented display to 42:25
        composeTestRule.onNodeWithTag(OfficialRaceResultFormTestTags.USE_TRACKED_BUTTON)
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(DurationInputTestTags.minutes(timeTag)).assertTextEquals("42")
        composeTestRule.onNodeWithTag(DurationInputTestTags.seconds(timeTag)).assertTextEquals("25")

        // Tap "Clear result" -> resets all 3 segments to blank
        composeTestRule.onNodeWithTag(OfficialRaceResultFormTestTags.CLEAR_BUTTON)
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(DurationInputTestTags.hours(timeTag)).assertTextEquals("")
        composeTestRule.onNodeWithTag(DurationInputTestTags.minutes(timeTag)).assertTextEquals("")
        composeTestRule.onNodeWithTag(DurationInputTestTags.seconds(timeTag)).assertTextEquals("")

        // Switch to Triathlon, enter splits, tap "Use split sum" -> updates Official Time segments to 02:18:00
        composeTestRule.onNodeWithTag(TriathlonSplitsTestTags.sportChip(RaceSportType.TRIATHLON))
            .performScrollTo()
            .performClick()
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
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(TriathlonSplitsTestTags.SUM_SPLITS_BUTTON)
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(DurationInputTestTags.hours(timeTag)).assertTextEquals("02")
        composeTestRule.onNodeWithTag(DurationInputTestTags.minutes(timeTag)).assertTextEquals("18")
        composeTestRule.onNodeWithTag(DurationInputTestTags.seconds(timeTag)).assertTextEquals("00")
    }

    @Tst("TST-REV-027.4")
    @Test
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h2200dp-xhdpi")
    fun captureVisualPreview_durationInput_de_360dp_130Percent_light() {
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

        composeTestRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density = baseDensity.density, fontScale = 1.3f)
            ) {
                ATrainingTrackerTheme(darkTheme = false, amoled = false, setWindowColors = false) {
                    Surface(modifier = Modifier.width(360.dp).testTag("att10733_de_360_130_light")) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            DurationInput(
                                value = "0:65:10",
                                onValueChange = {},
                                label = stringResource(R.string.race_result_official_time_label),
                                isError = true,
                                supportingText = { Text(stringResource(R.string.race_result_error_invalid_time)) },
                                modifier = Modifier.fillMaxWidth()
                            )
                            ManualRaceEntryFormBody(
                                formState = triForm,
                                units = MyUnits.METRIC,
                                errors = triForm.validate(MyUnits.METRIC),
                                showValidation = false,
                                onFormChange = {},
                                onOpenDatePicker = {}
                            )
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        val bmp = composeTestRule.onNodeWithTag("att10733_de_360_130_light").captureToImage().asAndroidBitmap()
        val out = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10733/screenshots/01_duration_input_de_360_130_light.png"
        )
        assertTrue(out.exists() && out.length() > 0)
    }

    @Tst("TST-WKO-040.4")
    @Test
    @Config(sdk = [34], qualifiers = "w800dp-h1800dp-xhdpi")
    fun captureVisualPreview_durationInput_en_darkAndAmoled() {
        val triForm = RaceResultFormState(
            hasPersistedResult = true,
            raceSportOverride = RaceSportType.TRIATHLON,
            distancePreset = RaceDistancePreset.PRESET_TRI_FULL,
            officialDistanceText = "226",
            officialTimeText = "10:45:12",
            triathlonSplits = TriathlonSplitsFormState(
                swimTimeText = "1:04:20",
                swimDistanceText = "3800",
                t1TimeText = "04:10",
                bikeTimeText = "5:32:45",
                bikeDistanceText = "180",
                t2TimeText = "03:25",
                runTimeText = "4:00:32",
                runDistanceText = "42.195"
            )
        )

        composeTestRule.setContent {
            Row(
                modifier = Modifier
                    .testTag("att10733_en_dark_amoled")
                    .padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                listOf(false, true).forEach { amoled ->
                    ATrainingTrackerTheme(darkTheme = true, amoled = amoled, setWindowColors = false) {
                        Surface(
                            color = MaterialTheme.colorScheme.background,
                            modifier = Modifier.width(376.dp)
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                OfficialRaceResultFormCard(
                                    formState = triForm,
                                    units = MyUnits.METRIC,
                                    canUseTrackedValues = true,
                                    showValidation = false,
                                    onSelectPreset = {},
                                    onDistanceChange = {},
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
                                    sportType = BSportType.BIKE,
                                    onSelectRaceSport = {},
                                    onTriathlonSplitsChange = {},
                                    onApplySumSplitsToOfficialTime = {}
                                )
                            }
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        val bmp = composeTestRule.onNodeWithTag("att10733_en_dark_amoled").captureToImage().asAndroidBitmap()
        val out = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10733/screenshots/02_duration_input_en_dark_amoled.png"
        )
        assertTrue(out.exists() && out.length() > 0)
    }
}
