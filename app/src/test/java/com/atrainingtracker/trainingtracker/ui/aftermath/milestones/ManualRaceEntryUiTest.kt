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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Link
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
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasContentDescription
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
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.OfficialRaceResultFormTestTags
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.RaceDistancePreset
import com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.RaceResultFormState
import com.atrainingtracker.trainingtracker.ui.components.DeleteConfirmationDialog
import com.atrainingtracker.trainingtracker.ui.components.core.AppBottomSheetContent
import com.atrainingtracker.trainingtracker.ui.components.core.AppDialogActions
import com.atrainingtracker.trainingtracker.ui.components.core.DurationInputTestTags
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.After
import org.junit.Assert.assertEquals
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
import java.time.ZoneOffset

/**
 * Behavioral Robolectric Compose UI tests and Light/Dark/stress-locale visual screenshot captures
 * for manual historical race entry, same-day workout overlap prompt, and standalone Races list /
 * History & Trends Edit & Delete flows (`REQ-REV-026`, `TST-REV-026.4`, `ATT-9866`).
 */
// Linked test specs: TST-REV-026
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class ManualRaceEntryUiTest {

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
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        setTrainingAppStaticField("cAppContext", context)
        setTrainingAppStaticField("cSharedPreferences", prefs)
    }

    @After
    fun tearDown() {
        setTrainingAppStaticField("cSharedPreferences", null)
        setTrainingAppStaticField("cAppContext", null)
    }

    private fun sampleWorkout(
        id: Long,
        name: String,
        sportType: BSportType = BSportType.RUN,
        localDateTime: LocalDateTime = LocalDateTime.of(2026, 5, 10, 9, 0),
        race: Boolean = true,
        distanceM: Double = 10_000.0,
        activeTimeSec: Long = 2_480L,
        location: String? = "Schlossplatz"
    ): WorkoutData = WorkoutData(
        id = id,
        finished = true,
        fileBaseName = "w_$id",
        workoutName = name,
        sportId = 1L,
        sportName = if (sportType == BSportType.RUN) "Running" else "Cycling",
        bSportType = sportType,
        startTimeS = localDateTime.toEpochSecond(ZoneOffset.UTC),
        formattedDate = formatManualRaceDisplayDate(localDateTime.toLocalDate()),
        formattedTime = String.format(java.util.Locale.US, "%02d:%02d", localDateTime.hour, localDateTime.minute),
        localDateTime = localDateTime,
        equipmentName = null,
        equipmentId = -1L,
        commute = false,
        trainer = false,
        race = race,
        epic = false,
        mapPolyline = "",
        encodedAltitudes = "",
        encodedDistances = "",
        uploadToStrava = 0,
        totalDistance = distanceM,
        maxDisplacement = null,
        activeTimeSec = activeTimeSec,
        totalTimeSec = activeTimeSec,
        avgSpeedMps = 4.03,
        ascentMeters = 85L,
        descentMeters = 85L,
        minAltitude = null,
        maxAltitude = null,
        description = "Consistent pacing from start to finish.",
        goal = null,
        method = null,
        stravaSportName = if (sportType == BSportType.RUN) "Run" else "Ride",
        startLocationName = location
    )

    private fun sampleStandaloneResult(id: Long = 88L): RaceResult = RaceResult(
        id = id,
        workoutId = null,
        bSport = BSportType.RUN.name,
        raceDate = "2019-04-07",
        eventName = "Berlin Half Marathon 2019",
        distanceCategory = RaceDistanceCategory.CAT_HALF_MARATHON,
        officialDistanceM = 21_097.5,
        officialTimeMs = 5_322_000L,
        placeOverall = 184,
        totalFinishers = 24_500,
        ageGroup = "M35-39",
        placeAgeGroup = 3,
        totalAgeGroupFinishers = 3_100,
        bibNumber = "4821",
        resultsUrl = "https://results.example.org/2019/4821",
        notes = "Negative split through Tiergarten before using a GPS phone."
    )

    @Test
    @Tst("TST-REV-026.4")
    fun addRaceFab_bottomRightStrictlyOnRacesList_hiddenOnHistoryHeaderAndEpics() {
        var addClicks = 0
        var subView by mutableStateOf(RacesSubView.LIST)
        var showManualEntrySheet by mutableStateOf(false)
        val uiState = RacesAndEpicsUiState(
            raceWorkouts = emptyList(),
            epicWorkouts = emptyList(),
            raceResults = listOf(sampleStandaloneResult())
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                RacesAndEpicsContent(
                    uiState = uiState,
                    isPlayServiceAvailable = false,
                    onWorkoutClick = {},
                    racesSubView = subView,
                    onRacesSubViewSelected = { subView = it },
                    onAddManualRace = {
                        addClicks++
                        showManualEntrySheet = true
                    },
                    onMenuClick = {}
                )
                if (showManualEntrySheet) {
                    ManualRaceEntrySheet(
                        formState = ManualRaceFormState(
                            raceDate = LocalDate.of(2026, 5, 10),
                            sportType = RaceSportType.RUN
                        ),
                        units = MyUnits.METRIC,
                        onFormChange = {},
                        onSave = {},
                        onDismiss = { showManualEntrySheet = false }
                    )
                }
            }
        }

        val addDescription = context.getString(R.string.race_manual_add_action)
        val screenBounds = composeTestRule.onNodeWithTag(MilestoneTestTags.SCREEN)
            .fetchSemanticsNode().boundsInRoot
        val headerNode = composeTestRule.onNodeWithTag(MilestoneTestTags.HEADER_TITLE_ROW)
            .assertIsDisplayed()
        val headerBounds = headerNode.fetchSemanticsNode().boundsInRoot

        // Heading must NOT contain the '+' Add Race button (ATT-10028)
        headerNode.assert(!hasAnyDescendant(hasTestTag(ManualRaceTestTags.ADD_RACE_BUTTON)))
        headerNode.assert(!hasAnyDescendant(hasContentDescription(addDescription)))

        // Bottom-right FAB is visible on Races -> List and opens the Add Race sheet on click
        val listFabNode = composeTestRule.onNodeWithTag(ManualRaceTestTags.ADD_RACE_BUTTON)
            .assertIsDisplayed()
        val listFabBounds = listFabNode.fetchSemanticsNode().boundsInRoot
        assertTrue("FAB must sit below header", listFabBounds.top > headerBounds.bottom)
        assertTrue("FAB must be in right half of screen", listFabBounds.left > screenBounds.width / 2f)
        assertTrue("FAB must be in bottom half of screen", listFabBounds.top > screenBounds.height / 2f)

        listFabNode.performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, addClicks)
        composeTestRule.onNodeWithTag(ManualRaceTestTags.ENTRY_SHEET).assertIsDisplayed()
        composeTestRule.onNodeWithTag(ManualRaceTestTags.CANCEL_BUTTON).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ManualRaceTestTags.ENTRY_SHEET).assertDoesNotExist()

        // AC4 (ATT-10736 / REQ-REV-026.1.1): FAB is hidden on Races -> History & Trends
        composeTestRule.onNodeWithTag(RaceHistoryTestTags.SUBVIEW_HISTORY).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ManualRaceTestTags.ADD_RACE_BUTTON).assertDoesNotExist()

        // Returning to Races -> List restores the FAB cleanly
        composeTestRule.onNodeWithTag(RaceHistoryTestTags.SUBVIEW_LIST).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ManualRaceTestTags.ADD_RACE_BUTTON).assertIsDisplayed()

        // Hidden on Epic Workouts tab
        composeTestRule.onNodeWithTag(MilestoneTestTags.TAB_EPICS).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ManualRaceTestTags.ADD_RACE_BUTTON).assertDoesNotExist()
    }

    @Test
    fun addRaceFab_visibleOnEmptyRacesTab_hiddenOnEpicsTab() {
        var addClicks = 0
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                RacesAndEpicsContent(
                    uiState = RacesAndEpicsUiState(),
                    isPlayServiceAvailable = false,
                    onWorkoutClick = {},
                    onAddManualRace = { addClicks++ },
                    onMenuClick = {}
                )
            }
        }

        composeTestRule.onNodeWithTag(MilestoneTestTags.EMPTY_RACES).assertIsDisplayed()
        composeTestRule.onNodeWithTag(MilestoneTestTags.HEADER_TITLE_ROW)
            .assert(!hasAnyDescendant(hasTestTag(ManualRaceTestTags.ADD_RACE_BUTTON)))
        composeTestRule.onNodeWithTag(ManualRaceTestTags.ADD_RACE_BUTTON)
            .assertIsDisplayed()
            .performClick()
        assertEquals(1, addClicks)

        composeTestRule.onNodeWithTag(MilestoneTestTags.TAB_EPICS).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(MilestoneTestTags.EMPTY_EPICS).assertIsDisplayed()
        composeTestRule.onNodeWithTag(ManualRaceTestTags.ADD_RACE_BUTTON).assertDoesNotExist()
    }

    @Test
    fun manualRaceFormBody_enforcesCanonicalSportOrderValidationAndDispatchesSave() {
        var form by mutableStateOf(
            ManualRaceFormState(
                raceDate = LocalDate.of(2019, 4, 7),
                sportType = RaceSportType.RUN
            )
        )
        var showValidation by mutableStateOf(false)
        val savedForms = mutableListOf<ManualRaceFormState>()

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
                                if (!errors.hasErrors) savedForms.add(form)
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

        // Canonical sport order: Run, Bike, Triathlon, Other (Other strictly last / far right)
        val runBounds = composeTestRule.onNodeWithTag(ManualRaceTestTags.sportSegment(RaceSportType.RUN))
            .assertIsSelected()
            .fetchSemanticsNode().boundsInRoot
        val bikeBounds = composeTestRule.onNodeWithTag(ManualRaceTestTags.sportSegment(RaceSportType.BIKE))
            .assertIsNotSelected()
            .fetchSemanticsNode().boundsInRoot
        val triBounds = composeTestRule.onNodeWithTag(ManualRaceTestTags.sportSegment(RaceSportType.TRIATHLON))
            .assertIsNotSelected()
            .fetchSemanticsNode().boundsInRoot
        val otherBounds = composeTestRule.onNodeWithTag(ManualRaceTestTags.sportSegment(RaceSportType.OTHER))
            .assertIsNotSelected()
            .fetchSemanticsNode().boundsInRoot
        fun precedesInReadingOrder(a: androidx.compose.ui.geometry.Rect, b: androidx.compose.ui.geometry.Rect): Boolean =
            a.top < b.top - 4f || (kotlin.math.abs(a.top - b.top) <= 4f && a.left < b.left)
        assertTrue("Run must precede Bike", precedesInReadingOrder(runBounds, bikeBounds))
        assertTrue("Bike must precede Triathlon", precedesInReadingOrder(bikeBounds, triBounds))
        assertTrue("Other must be strictly last", precedesInReadingOrder(triBounds, otherBounds))

        // Blank event name blocks Save and surfaces required error
        composeTestRule.onNodeWithTag(ManualRaceTestTags.SAVE_BUTTON).performClick()
        assertEquals(0, savedForms.size)
        composeTestRule.onNodeWithText(context.getString(R.string.race_manual_error_event_name_required))
            .assertIsDisplayed()

        // Enter Event Name, select 10K preset, enter Official Time and Notes -> Save succeeds
        composeTestRule.onNodeWithTag(ManualRaceTestTags.EVENT_NAME_FIELD).performTextInput("Spring Classic 10K")
        composeTestRule.onNodeWithTag(OfficialRaceResultFormTestTags.presetChip(RaceDistancePreset.PRESET_10K))
            .performScrollTo()
            .performClick()
        composeTestRule.onNodeWithTag(DurationInputTestTags.minutes(OfficialRaceResultFormTestTags.TIME_FIELD))
            .performScrollTo()
            .performTextInput("41")
        composeTestRule.onNodeWithTag(DurationInputTestTags.seconds(OfficialRaceResultFormTestTags.TIME_FIELD))
            .performTextInput("15")
        composeTestRule.onNodeWithTag(ManualRaceTestTags.NOTES_FIELD)
            .performScrollTo()
            .performTextInput("Flat riverside course")
        composeTestRule.onNodeWithTag(ManualRaceTestTags.SAVE_BUTTON).performClick()

        assertEquals(1, savedForms.size)
        val built = savedForms.single().toStandaloneRaceResult(MyUnits.METRIC)!!
        assertEquals("Spring Classic 10K", built.eventName)
        assertEquals(10_000.0, built.officialDistanceM!!, 0.001)
        assertEquals(2_475_000L, built.officialTimeMs)
        assertEquals("Flat riverside course", built.notes)
    }

    @Test
    fun sameDayOverlapBody_rendersCandidatesAndDispatchesLinkVsStandalone() {
        val runCandidate = sampleWorkout(id = 42L, name = "Running", race = false, location = "Schlossplatz")
        val bikeCandidate = sampleWorkout(
            id = 43L,
            name = "Evening Spin",
            sportType = BSportType.BIKE,
            localDateTime = LocalDateTime.of(2026, 5, 10, 17, 15),
            race = false,
            distanceM = 28_400.0,
            activeTimeSec = 3_600L,
            location = null
        )
        val pending = PendingSameDayRaceLink(
            draft = ManualRaceFormState(
                eventNameText = "City Spring 10K",
                raceDate = LocalDate.of(2026, 5, 10),
                sportType = RaceSportType.RUN
            ),
            candidates = listOf(runCandidate, bikeCandidate)
        )
        var selectedId by mutableStateOf(42L)
        val linkedIds = mutableListOf<Long>()
        var standaloneClicks = 0

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                AppBottomSheetContent(
                    title = stringResource(R.string.race_overlap_sheet_title),
                    onDismissRequest = {},
                    icon = Icons.Filled.Link,
                    iconTint = MaterialTheme.colorScheme.tertiary,
                    scrollable = true,
                    actions = { AppDialogActions.CancelOnly(onCancel = {}) }
                ) {
                    SameDayWorkoutOverlapBody(
                        pending = pending,
                        selectedWorkoutId = selectedId,
                        onSelectWorkout = { selectedId = it.id },
                        onLinkWorkout = { linkedIds.add(selectedId) },
                        onSaveStandalone = { standaloneClicks++ }
                    )
                }
            }
        }

        composeTestRule.onNodeWithText(context.getString(R.string.race_overlap_question, "10.05.2026"))
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag(ManualRaceTestTags.overlapCandidateCard(42L)).assertIsDisplayed()
        composeTestRule.onNodeWithTag(ManualRaceTestTags.overlapCandidateCard(43L)).assertIsDisplayed()

        // Select second candidate and tap Link as Race
        composeTestRule.onNodeWithTag(ManualRaceTestTags.overlapCandidateCard(43L)).performClick()
        composeTestRule.onNodeWithTag(ManualRaceTestTags.OVERLAP_LINK_BUTTON).performScrollTo().performClick()
        assertEquals(listOf(43L), linkedIds)

        // Tap Save Standalone
        composeTestRule.onNodeWithTag(ManualRaceTestTags.OVERLAP_STANDALONE_BUTTON).performScrollTo().performClick()
        assertEquals(1, standaloneClicks)
    }

    @Test
    fun standaloneRaces_interleaveInListAndExposeEditAndDeleteInBothListAndHistory() {
        val linkedRace = sampleWorkout(id = 10L, name = "2026 City 10K", race = true)
        val standalone = sampleStandaloneResult(id = 88L)
        val uiState = RacesAndEpicsUiState(
            raceWorkouts = listOf(linkedRace),
            raceResults = listOf(standalone),
            raceStats = calculateRaceMilestoneAggregateStats(listOf(linkedRace), listOf(standalone)),
            raceOfficialStats = calculateRaceHallOfFameOfficialStats(listOf(linkedRace), listOf(standalone))
        )
        var subView by mutableStateOf(RacesSubView.LIST)
        val editedIds = mutableListOf<Long>()
        val deletedIds = mutableListOf<Long>()
        var confirmDialogTarget by mutableStateOf<RaceResult?>(null)

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                RacesAndEpicsContent(
                    uiState = uiState,
                    isPlayServiceAvailable = false,
                    onWorkoutClick = {},
                    racesSubView = subView,
                    onRacesSubViewSelected = { subView = it },
                    onAddManualRace = {},
                    onEditStandaloneRace = { editedIds.add(it.id) },
                    onDeleteStandaloneRace = { confirmDialogTarget = it },
                    onMenuClick = {}
                )
                confirmDialogTarget?.let { target ->
                    DeleteConfirmationDialog(
                        title = stringResource(R.string.race_manual_delete_dialog_title),
                        message = stringResource(R.string.race_manual_delete_dialog_message, target.eventName.orEmpty()),
                        onConfirm = { deletedIds.add(target.id) },
                        onDismiss = { confirmDialogTarget = null },
                        confirmButtonModifier = Modifier.testTag(ManualRaceTestTags.DELETE_CONFIRM_BUTTON)
                    )
                }
            }
        }

        // 1. Standalone card appears in Races -> List alongside linked workout with Edit & Delete controls
        composeTestRule.onNodeWithText("2026 City 10K").assertIsDisplayed()
        composeTestRule.onNodeWithTag(ManualRaceTestTags.standaloneCard(88L)).assertIsDisplayed()
        composeTestRule.onNodeWithTag(ManualRaceTestTags.standaloneEditButton(88L)).performClick()
        assertEquals(listOf(88L), editedIds)

        // Delete button opens DeleteConfirmationDialog (REQ-UI-2807)
        composeTestRule.onNodeWithTag(ManualRaceTestTags.standaloneDeleteButton(88L)).performClick()
        composeTestRule.onNodeWithTag(ManualRaceTestTags.DELETE_CONFIRM_BUTTON).assertIsDisplayed().performClick()
        assertEquals(listOf(88L), deletedIds)

        // 2. Switch to History & Trends -> standalone EvaluatedRaceEntryCard exposes Edit & Delete via compact overflow menu
        composeTestRule.onNodeWithTag(RaceHistoryTestTags.SUBVIEW_HISTORY).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(RaceHistoryTestTags.CONTENT)
            .performScrollToNode(hasTestTag(RaceHistoryTestTags.entryRow("rr_88")))
        composeTestRule.onNodeWithTag(ManualRaceTestTags.historyOverflowButton(88L))
            .assertIsDisplayed()
            .performClick()
        composeTestRule.onNodeWithTag(ManualRaceTestTags.historyEditButton(88L))
            .assertIsDisplayed()
            .performClick()
        assertEquals(listOf(88L, 88L), editedIds)
        composeTestRule.onNodeWithTag(ManualRaceTestTags.historyOverflowButton(88L)).performClick()
        composeTestRule.onNodeWithTag(ManualRaceTestTags.historyDeleteButton(88L))
            .assertIsDisplayed()
            .performClick()
        composeTestRule.onNodeWithTag(ManualRaceTestTags.DELETE_CONFIRM_BUTTON).assertIsDisplayed().performClick()
        assertEquals(listOf(88L, 88L), deletedIds)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w800dp-h1400dp-xhdpi")
    fun captureVisualPreview_manualRaceEntryLightAndDark() {
        val form = ManualRaceFormState(
            eventNameText = "Berlin Half Marathon 2019",
            raceDate = LocalDate.of(2019, 4, 7),
            sportType = RaceSportType.RUN,
            raceResultForm = RaceResultFormState(
                distancePreset = RaceDistancePreset.PRESET_HALF_MARATHON,
                officialDistanceText = "21.098",
                officialTimeText = "1:28:42",
                placeOverallText = "184",
                totalFinishersText = "24500",
                ageGroupText = "M35-39",
                placeAgeGroupText = "3",
                totalAgeGroupFinishersText = "3100",
                bibNumberText = "4821",
                resultsUrlText = "https://results.example.org/2019/4821"
            ),
            notesText = "Negative split through Tiergarten."
        )

        composeTestRule.setContent {
            Row(
                modifier = Modifier
                    .testTag("att9866_entry_light_dark")
                    .padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                listOf(false, true).forEach { dark ->
                    ATrainingTrackerTheme(darkTheme = dark, amoled = false, setWindowColors = false) {
                        Surface(modifier = Modifier.width(376.dp)) {
                            AppBottomSheetContent(
                                title = stringResource(R.string.race_manual_add_title),
                                onDismissRequest = {},
                                icon = Icons.Filled.EmojiEvents,
                                iconTint = MaterialTheme.colorScheme.tertiary,
                                scrollable = false,
                                actions = { ManualRaceSaveCancelRow(onCancel = {}, onSave = {}) }
                            ) {
                                ManualRaceEntryFormBody(
                                    formState = form,
                                    units = MyUnits.METRIC,
                                    errors = form.validate(MyUnits.METRIC),
                                    showValidation = false,
                                    onFormChange = {},
                                    onOpenDatePicker = {}
                                )
                            }
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        val bmp = composeTestRule.onNodeWithTag("att9866_entry_light_dark").captureToImage().asAndroidBitmap()
        val out = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-9866/screenshots/01_manual_race_entry_light_dark.png"
        )
        assertTrue(out.exists() && out.length() > 0)
    }

    @Test
    @Config(sdk = [34], qualifiers = "de-rDE-w400dp-h1200dp-xhdpi")
    fun captureVisualPreview_germanStress130PercentOverlapAndStandaloneList() {
        val runCandidate = sampleWorkout(id = 42L, name = "Laufen am Morgen", race = false, location = "Schlossplatz")
        val bikeCandidate = sampleWorkout(
            id = 43L,
            name = "Pendelfahrt Arbeit",
            sportType = BSportType.BIKE,
            localDateTime = LocalDateTime.of(2026, 5, 10, 17, 15),
            race = false,
            distanceM = 14_200.0,
            activeTimeSec = 2_100L,
            location = "Neckartal"
        )
        val pending = PendingSameDayRaceLink(
            draft = ManualRaceFormState(
                eventNameText = "Stuttgarter Stadtlauf 10 km",
                raceDate = LocalDate.of(2026, 5, 10),
                sportType = RaceSportType.RUN
            ),
            candidates = listOf(runCandidate, bikeCandidate)
        )
        val standalone = sampleStandaloneResult(id = 88L).copy(
            eventName = "Berliner Halbmarathon 2019",
            notes = "Gleichmäßiges Tempo durch den Tiergarten vor Smartphone-Aufzeichnung."
        )
        val standaloneItem = interleaveRaceListItems(emptyList(), listOf(standalone), ZoneOffset.UTC)
            .single() as RaceListItem.StandaloneRace

        composeTestRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density = baseDensity.density, fontScale = 1.3f)
            ) {
                ATrainingTrackerTheme(darkTheme = true, amoled = false, setWindowColors = false) {
                    Surface(modifier = Modifier.width(380.dp).testTag("att9866_de_130_stress")) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            AppBottomSheetContent(
                                title = stringResource(R.string.race_overlap_sheet_title),
                                onDismissRequest = {},
                                icon = Icons.Filled.Link,
                                iconTint = MaterialTheme.colorScheme.tertiary,
                                scrollable = false,
                                actions = { AppDialogActions.CancelOnly(onCancel = {}) }
                            ) {
                                SameDayWorkoutOverlapBody(
                                    pending = pending,
                                    selectedWorkoutId = 42L,
                                    onSelectWorkout = {},
                                    onLinkWorkout = {},
                                    onSaveStandalone = {}
                                )
                            }
                            StandaloneRaceCard(
                                item = standaloneItem,
                                onEdit = {},
                                onDelete = {}
                            )
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        val bmp = composeTestRule.onNodeWithTag("att9866_de_130_stress").captureToImage().asAndroidBitmap()
        val out = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-9866/screenshots/02_overlap_and_card_de_130_dark.png"
        )
        assertTrue(out.exists() && out.length() > 0)
    }

    @Test
    @Config(sdk = [34], qualifiers = "pl-rPL-w400dp-h1200dp-xhdpi")
    fun captureVisualPreview_polishStress130PercentEntryTopAndOverlap() {
        val runCandidate = sampleWorkout(id = 42L, name = "Poranny bieg", race = false, location = "Park")
        val pending = PendingSameDayRaceLink(
            draft = ManualRaceFormState(
                eventNameText = "Półmaraton Warszawski 2019",
                raceDate = LocalDate.of(2019, 3, 31),
                sportType = RaceSportType.RUN
            ),
            candidates = listOf(runCandidate)
        )
        val form = ManualRaceFormState(
            eventNameText = "Półmaraton Warszawski 2019",
            raceDate = LocalDate.of(2019, 3, 31),
            sportType = RaceSportType.RUN,
            raceResultForm = RaceResultFormState(
                distancePreset = RaceDistancePreset.PRESET_HALF_MARATHON,
                officialDistanceText = "21.098",
                officialTimeText = "1:29:10"
            )
        )

        composeTestRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density = baseDensity.density, fontScale = 1.3f)
            ) {
                ATrainingTrackerTheme(darkTheme = false, amoled = false, setWindowColors = false) {
                    Surface(modifier = Modifier.width(380.dp).testTag("att9866_pl_130_stress")) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            AppBottomSheetContent(
                                title = stringResource(R.string.race_overlap_sheet_title),
                                onDismissRequest = {},
                                icon = Icons.Filled.Link,
                                iconTint = MaterialTheme.colorScheme.tertiary,
                                scrollable = false,
                                actions = { AppDialogActions.CancelOnly(onCancel = {}) }
                            ) {
                                SameDayWorkoutOverlapBody(
                                    pending = pending,
                                    selectedWorkoutId = 42L,
                                    onSelectWorkout = {},
                                    onLinkWorkout = {},
                                    onSaveStandalone = {}
                                )
                            }
                            AppBottomSheetContent(
                                title = stringResource(R.string.race_manual_add_title),
                                onDismissRequest = {},
                                icon = Icons.Filled.EmojiEvents,
                                iconTint = MaterialTheme.colorScheme.tertiary,
                                scrollable = false,
                                actions = { ManualRaceSaveCancelRow(onCancel = {}, onSave = {}) }
                            ) {
                                ManualRaceEntryFormBody(
                                    formState = form,
                                    units = MyUnits.METRIC,
                                    errors = form.validate(MyUnits.METRIC),
                                    showValidation = false,
                                    onFormChange = {},
                                    onOpenDatePicker = {}
                                )
                            }
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        val bmp = composeTestRule.onNodeWithTag("att9866_pl_130_stress").captureToImage().asAndroidBitmap()
        val out = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-9866/screenshots/03_overlap_and_entry_pl_130_light.png"
        )
        assertTrue(out.exists() && out.length() > 0)
    }

    @Test
    fun manualRaceEntrySheet_switchesDistancePresetsBySportAndResetsIncompatibleSelection() {
        var formState by mutableStateOf(
            ManualRaceFormState(
                eventNameText = "Cyclassics 100",
                raceDate = LocalDate.of(2026, 8, 16),
                sportType = RaceSportType.RUN
            )
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Surface {
                    ManualRaceEntryFormBody(
                        formState = formState,
                        units = MyUnits.METRIC,
                        errors = formState.validate(MyUnits.METRIC),
                        showValidation = false,
                        onFormChange = { formState = it },
                        onOpenDatePicker = {}
                    )
                }
            }
        }

        // Run shows running presets and hides cycling presets
        composeTestRule.onNodeWithTag(OfficialRaceResultFormTestTags.presetChip(RaceDistancePreset.PRESET_5K))
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag(OfficialRaceResultFormTestTags.presetChip(RaceDistancePreset.PRESET_HALF_MARATHON))
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag(OfficialRaceResultFormTestTags.presetChip(RaceDistancePreset.PRESET_MARATHON))
            .assertIsDisplayed()
            .performClick()
        composeTestRule.onNodeWithTag(OfficialRaceResultFormTestTags.presetChip(RaceDistancePreset.PRESET_100K))
            .assertDoesNotExist()
        assertEquals(RaceDistancePreset.PRESET_MARATHON, formState.raceResultForm.distancePreset)
        assertEquals("42.195", formState.raceResultForm.officialDistanceText)

        // Tap Bike -> Marathon/Half Marathon disappear, cycling presets appear, incompatible Marathon resets to Custom
        composeTestRule.onNodeWithTag(ManualRaceTestTags.sportSegment(BSportType.BIKE))
            .performClick()
        composeTestRule.waitForIdle()

        assertEquals(RaceSportType.BIKE, formState.sportType)
        assertEquals(RaceDistancePreset.PRESET_CUSTOM, formState.raceResultForm.distancePreset)
        assertEquals("", formState.raceResultForm.officialDistanceText)
        composeTestRule.onNodeWithTag(OfficialRaceResultFormTestTags.presetChip(RaceDistancePreset.PRESET_HALF_MARATHON))
            .assertDoesNotExist()
        composeTestRule.onNodeWithTag(OfficialRaceResultFormTestTags.presetChip(RaceDistancePreset.PRESET_MARATHON))
            .assertDoesNotExist()
        composeTestRule.onNodeWithTag(OfficialRaceResultFormTestTags.presetChip(RaceDistancePreset.PRESET_40K_TT))
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag(OfficialRaceResultFormTestTags.presetChip(RaceDistancePreset.PRESET_100K))
            .assertIsDisplayed()
            .performClick()
        composeTestRule.onNodeWithTag(OfficialRaceResultFormTestTags.presetChip(RaceDistancePreset.PRESET_150K))
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag(OfficialRaceResultFormTestTags.presetChip(RaceDistancePreset.PRESET_200K))
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag(OfficialRaceResultFormTestTags.presetChip(RaceDistancePreset.PRESET_CUSTOM))
            .assertIsDisplayed()
        assertEquals(RaceDistancePreset.PRESET_100K, formState.raceResultForm.distancePreset)
        assertEquals("100", formState.raceResultForm.officialDistanceText)

        // Tap Other -> cycling presets disappear, generic 5K / 10K / Custom appear, incompatible 100K resets
        composeTestRule.onNodeWithTag(ManualRaceTestTags.sportSegment(BSportType.UNKNOWN))
            .performClick()
        composeTestRule.waitForIdle()

        assertEquals(RaceSportType.OTHER, formState.sportType)
        assertEquals(RaceDistancePreset.PRESET_CUSTOM, formState.raceResultForm.distancePreset)
        composeTestRule.onNodeWithTag(OfficialRaceResultFormTestTags.presetChip(RaceDistancePreset.PRESET_100K))
            .assertDoesNotExist()
        composeTestRule.onNodeWithTag(OfficialRaceResultFormTestTags.presetChip(RaceDistancePreset.PRESET_HALF_MARATHON))
            .assertDoesNotExist()
        composeTestRule.onNodeWithTag(OfficialRaceResultFormTestTags.presetChip(RaceDistancePreset.PRESET_MARATHON))
            .assertDoesNotExist()
        composeTestRule.onNodeWithTag(OfficialRaceResultFormTestTags.presetChip(RaceDistancePreset.PRESET_5K))
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag(OfficialRaceResultFormTestTags.presetChip(RaceDistancePreset.PRESET_10K))
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag(OfficialRaceResultFormTestTags.presetChip(RaceDistancePreset.PRESET_CUSTOM))
            .assertIsDisplayed()
            .assertIsSelected()
    }
}
