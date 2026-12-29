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

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.database.WorkoutPhotoEntry
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceDistanceCategory
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceResult
import com.atrainingtracker.trainingtracker.ui.aftermath.RaceSportType
import com.atrainingtracker.trainingtracker.ui.aftermath.TriathlonSplits
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.components.core.LocalCollapsingHeaderStatusBarInsets
import com.atrainingtracker.trainingtracker.ui.navigation.AppNavigationDrawer
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import java.lang.reflect.Field
import java.time.LocalDateTime

/**
 * Behavioral Robolectric Compose UI tests for the Races & Epics showcase (`REQ-REV-019`, `TST-REV-020`, `ATT-9023`).
 */
// Linked test specs: TST-REV-020, TST-REV-026
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xhdpi")
class RacesAndEpicsUiTest {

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

    private fun buildWorkout(
        id: Long,
        name: String,
        sportType: BSportType = BSportType.RUN,
        race: Boolean = false,
        epic: Boolean = false,
        commute: Boolean = false,
        distanceM: Double = 21_100.0,
        ascentM: Long = 150L,
        activeTimeSec: Long = 5_400L,
        description: String? = null
    ): WorkoutData = WorkoutData(
        id = id,
        finished = true,
        fileBaseName = "test_$id",
        workoutName = name,
        sportId = 1L,
        sportName = if (sportType == BSportType.RUN) "Running" else "Cycling",
        bSportType = sportType,
        startTimeS = 1_760_000_000L + id * 100L,
        formattedDate = "12.10.2026",
        formattedTime = "09:00",
        localDateTime = LocalDateTime.of(2026, 10, 12, 9, 0),
        equipmentName = null,
        equipmentId = -1L,
        commute = commute,
        trainer = false,
        race = race,
        epic = epic,
        mapPolyline = "",
        encodedAltitudes = "",
        encodedDistances = "",
        uploadToStrava = 0,
        totalDistance = distanceM,
        maxDisplacement = null,
        activeTimeSec = activeTimeSec,
        totalTimeSec = activeTimeSec,
        avgSpeedMps = 4.0,
        ascentMeters = ascentM,
        descentMeters = ascentM,
        minAltitude = null,
        maxAltitude = null,
        description = description,
        goal = null,
        method = null,
        stravaSportName = "Run"
    )

    @Test
    fun drawer_displaysRacesAndEpicsItemAndDispatchesSelection() {
        val clickedIds = mutableListOf<Int>()

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                AppNavigationDrawer(
                    selectedItemId = R.id.drawer_start_tracking,
                    startTrackingTitleRes = R.string.tab_start,
                    onItemSelected = { clickedIds.add(it) }
                )
            }
        }

        val label = context.getString(R.string.drawer_races_epics)
        composeTestRule.onNodeWithText(label)
            .assertIsDisplayed()
            .performClick()

        assertEquals(listOf(R.id.drawer_races_epics), clickedIds)
    }

    @Test
    fun showcaseTabs_filterWorkoutsSwitchTabsAndHandleCardClick() {
        val raceOnly = buildWorkout(
            id = 10L,
            name = "City 10K Championship",
            race = true,
            description = "Paced every kilometer cleanly."
        )
        val epicOnly = buildWorkout(
            id = 20L,
            name = "Stelvio Pass Dawn Ride",
            sportType = BSportType.BIKE,
            epic = true,
            distanceM = 142_000.0,
            ascentM = 3_600L,
            description = "Unforgettable sunrise above the clouds."
        )
        val dualTagged = buildWorkout(
            id = 30L,
            name = "Alpine Ultra Marathon",
            race = true,
            epic = true,
            distanceM = 52_000.0,
            ascentM = 2_400L,
            description = "Hardest race of the year."
        )
        val routineCommute = buildWorkout(
            id = 40L,
            name = "Office Commute",
            commute = true
        )

        val all = listOf(raceOnly, epicOnly, dualTagged, routineCommute)
        val races = filterRaceWorkouts(all)
        val epics = filterEpicWorkouts(all)
        val uiState = RacesAndEpicsUiState(
            raceWorkouts = races,
            epicWorkouts = epics,
            raceStats = calculateMilestoneAggregateStats(races),
            epicStats = calculateMilestoneAggregateStats(epics)
        )
        val clickedWorkoutIds = mutableListOf<Long>()

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                RacesAndEpicsContent(
                    uiState = uiState,
                    isPlayServiceAvailable = false,
                    onWorkoutClick = { clickedWorkoutIds.add(it.id) },
                    onMenuClick = {}
                )
            }
        }

        // Races tab active by default: Hall of Fame + Race-only & Dual-tagged visible; Epic-only & Routine absent
        composeTestRule.onNodeWithTag(MilestoneTestTags.RACES_HALL_OF_FAME).assertIsDisplayed()
        composeTestRule.onNodeWithText("City 10K Championship").assertIsDisplayed()
        composeTestRule.onNodeWithText("Alpine Ultra Marathon").assertIsDisplayed()
        composeTestRule.onNodeWithText("Hardest race of the year.").assertIsDisplayed()
        composeTestRule.onNodeWithText("Stelvio Pass Dawn Ride").assertDoesNotExist()
        composeTestRule.onNodeWithText("Office Commute").assertDoesNotExist()

        // Tap race card -> drill-down callback invoked
        composeTestRule.onNodeWithTag(MilestoneTestTags.workoutCard(30L)).performClick()
        assertEquals(listOf(30L), clickedWorkoutIds)

        // Switch to Epic Workouts tab
        composeTestRule.onNodeWithTag(MilestoneTestTags.TAB_EPICS).performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(MilestoneTestTags.EPICS_HALL_OF_FAME).assertIsDisplayed()
        composeTestRule.onNodeWithText("Stelvio Pass Dawn Ride").assertIsDisplayed()
        composeTestRule.onNodeWithText("Alpine Ultra Marathon").assertIsDisplayed()
        composeTestRule.onNodeWithText("Unforgettable sunrise above the clouds.").assertIsDisplayed()
        composeTestRule.onNodeWithText("City 10K Championship").assertDoesNotExist()
        composeTestRule.onNodeWithText("Office Commute").assertDoesNotExist()

        // Tap epic card -> drill-down callback invoked
        composeTestRule.onNodeWithTag(MilestoneTestTags.workoutCard(20L)).performClick()
        assertEquals(listOf(30L, 20L), clickedWorkoutIds)
    }

    @Test
    fun emptyStates_displayLocalizedGuidanceForBothTabs() {
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                RacesAndEpicsContent(
                    uiState = RacesAndEpicsUiState(),
                    isPlayServiceAvailable = false,
                    onWorkoutClick = {},
                    onMenuClick = {}
                )
            }
        }

        composeTestRule.onNodeWithTag(MilestoneTestTags.EMPTY_RACES).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.milestones_empty_races_title)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.milestones_empty_races_hint)).assertIsDisplayed()

        composeTestRule.onNodeWithTag(MilestoneTestTags.TAB_EPICS).performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(MilestoneTestTags.EMPTY_EPICS).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.milestones_empty_epics_title)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.milestones_empty_epics_hint)).assertIsDisplayed()
    }

    @Test
    fun racesTabExtensionSlot_rendersHookForAtt9027HistoryEvaluation() {
        val sampleRace = buildWorkout(id = 55L, name = "Spring Half Marathon", race = true)
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                RacesAndEpicsContent(
                    uiState = RacesAndEpicsUiState(
                        raceWorkouts = listOf(sampleRace),
                        raceStats = calculateMilestoneAggregateStats(listOf(sampleRace))
                    ),
                    isPlayServiceAvailable = false,
                    onWorkoutClick = {},
                    racesHeaderExtensionSlot = {
                        Text(text = "Race History Switcher Hook")
                    }
                )
            }
        }

        composeTestRule.onNodeWithTag(MilestoneTestTags.RACES_EXTENSION_SLOT).assertIsDisplayed()
        composeTestRule.onNodeWithText("Race History Switcher Hook").assertIsDisplayed()
    }

    @Test
    fun initialTabEpics_restoresEpicsTabDirectlyAfterDetailDrillDown() {
        val epicOnly = buildWorkout(
            id = 77L,
            name = "Dolomites Epic Century",
            sportType = BSportType.BIKE,
            epic = true,
            distanceM = 160_000.0,
            ascentM = 4_100L
        )
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                RacesAndEpicsContent(
                    uiState = RacesAndEpicsUiState(
                        raceWorkouts = emptyList(),
                        epicWorkouts = listOf(epicOnly),
                        raceStats = MilestoneAggregateStats(),
                        epicStats = calculateMilestoneAggregateStats(listOf(epicOnly))
                    ),
                    isPlayServiceAvailable = false,
                    initialTab = MilestoneTab.EPICS,
                    onWorkoutClick = {}
                )
            }
        }

        composeTestRule.onNodeWithTag(MilestoneTestTags.EPICS_HALL_OF_FAME).assertIsDisplayed()
        composeTestRule.onNodeWithText("Dolomites Epic Century").assertIsDisplayed()
    }

    private fun createTempPhotoEntry(
        workoutId: Long,
        photoId: Long,
        topColor: Int,
        bottomColor: Int,
        caption: String
    ): WorkoutPhotoEntry {
        val file = File(context.cacheDir, "att9843_test_${workoutId}_$photoId.jpg")
        val bmp = Bitmap.createBitmap(160, 160, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint().apply {
            shader = LinearGradient(0f, 0f, 0f, 160f, topColor, bottomColor, Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, 160f, 160f, paint)
        FileOutputStream(file).use { out ->
            bmp.compress(Bitmap.CompressFormat.JPEG, 90, out)
        }
        bmp.recycle()
        return WorkoutPhotoEntry(
            id = photoId,
            workoutId = workoutId,
            filePath = file.absolutePath,
            takenAtMs = 1_760_000_000_000L + photoId * 1_000L,
            caption = caption
        )
    }

    private fun sampleHalfMarathonResult(
        workoutId: Long,
        ageGroup: String = "M40",
        placeAgeGroup: Int = 2
    ): RaceResult = RaceResult(
        id = 1L,
        workoutId = workoutId,
        distanceCategory = RaceDistanceCategory.CAT_HALF_MARATHON,
        officialDistanceM = 21_097.5,
        officialTimeMs = 5_112_000L,
        placeOverall = 14,
        totalFinishers = 1_240,
        ageGroup = ageGroup,
        placeAgeGroup = placeAgeGroup,
        totalAgeGroupFinishers = 180,
        bibNumber = "1482"
    )

    private fun waitForPhotoThumbnailsToDecode() {
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule.onAllNodes(
                hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate),
                useUnmergedTree = true
            ).fetchSemanticsNodes().isEmpty()
        }
        composeTestRule.waitForIdle()
    }

    @Test
    fun raceCards_renderOfficialResultStripPodiumBadgesAndGracefullyOmitWhenAbsent() {
        val raceWithResult = buildWorkout(
            id = 101L,
            name = "Berlin Half Marathon",
            race = true,
            distanceM = 21_100.0,
            activeTimeSec = 5_112L,
            description = "Negative split through Tiergarten."
        )
        val raceWithoutResult = buildWorkout(id = 102L, name = "Local Park 5K", race = true)
        val races = listOf(raceWithResult, raceWithoutResult)
        val results = listOf(sampleHalfMarathonResult(workoutId = 101L))

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                RacesAndEpicsContent(
                    uiState = RacesAndEpicsUiState(
                        raceWorkouts = races,
                        raceResults = results,
                        raceStats = calculateMilestoneAggregateStats(races),
                        raceOfficialStats = calculateRaceHallOfFameOfficialStats(races, results)
                    ),
                    isPlayServiceAvailable = false,
                    onWorkoutClick = {}
                )
            }
        }

        composeTestRule.onNodeWithTag(MilestoneTestTags.RACES_HALL_OF_FAME_OFFICIAL_HIGHLIGHTS).assertIsDisplayed()
        composeTestRule.onNodeWithTag(MilestoneTestTags.RACES_HALL_OF_FAME_PODIUMS)
            .assertIsDisplayed()
            .assertTextContains(context.getString(R.string.milestones_hof_podiums, 1))
        composeTestRule.onNodeWithTag(MilestoneTestTags.RACES_HALL_OF_FAME_TOP_TEN)
            .assertIsDisplayed()
            .assertTextContains(context.getString(R.string.milestones_hof_top_ten_pct, 1))

        assertOfficialResultStripDisplayed(workoutId = 101L)
        composeTestRule.onNodeWithTag(MilestoneTestTags.officialResultStrip(102L), useUnmergedTree = true)
            .assertDoesNotExist()
    }

    private fun assertOfficialResultStripDisplayed(workoutId: Long) {
        composeTestRule.onNodeWithTag(MilestoneTestTags.officialResultStrip(workoutId), useUnmergedTree = true)
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag(MilestoneTestTags.officialDistanceBadge(workoutId), useUnmergedTree = true)
            .assertIsDisplayed()
            .assert(hasAnyDescendant(hasText(context.getString(R.string.race_result_preset_half_marathon))))
        composeTestRule.onNodeWithTag(MilestoneTestTags.officialTime(workoutId), useUnmergedTree = true)
            .assertIsDisplayed()
            .assertTextContains("1:25:12")
        composeTestRule.onNodeWithTag(MilestoneTestTags.overallPlacementBadge(workoutId), useUnmergedTree = true)
            .assertIsDisplayed()
            .assert(hasAnyDescendant(hasText("14", substring = true)))
            .assert(hasAnyDescendant(hasText("Top 1.1%", substring = true)))
        composeTestRule.onNodeWithTag(MilestoneTestTags.ageGroupPlacementBadge(workoutId), useUnmergedTree = true)
            .assertIsDisplayed()
            .assert(hasAnyDescendant(hasText("#2 M40")))
        composeTestRule.onNodeWithTag(MilestoneTestTags.bibBadge(workoutId), useUnmergedTree = true)
            .assertIsDisplayed()
            .assertTextContains("1482", substring = true)
    }

    @Test
    fun hallOfFame_omitsOfficialHighlightsWhenNoOfficialPlacementsRecorded() {
        val raceWithoutPlacements = buildWorkout(id = 105L, name = "Charity 10K", race = true)
        val timeOnlyResult = RaceResult(
            id = 2L,
            workoutId = 105L,
            distanceCategory = RaceDistanceCategory.CAT_10K,
            officialTimeMs = 2_580_000L
        )
        val races = listOf(raceWithoutPlacements)
        val results = listOf(timeOnlyResult)

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                RacesAndEpicsContent(
                    uiState = RacesAndEpicsUiState(
                        raceWorkouts = races,
                        raceResults = results,
                        raceStats = calculateMilestoneAggregateStats(races),
                        raceOfficialStats = calculateRaceHallOfFameOfficialStats(races, results)
                    ),
                    isPlayServiceAvailable = false,
                    onWorkoutClick = {}
                )
            }
        }

        composeTestRule.onNodeWithTag(MilestoneTestTags.RACES_HALL_OF_FAME).assertIsDisplayed()
        composeTestRule.onNodeWithTag(MilestoneTestTags.RACES_HALL_OF_FAME_OFFICIAL_HIGHLIGHTS).assertDoesNotExist()
        composeTestRule.onNodeWithTag(MilestoneTestTags.officialResultStrip(105L), useUnmergedTree = true)
            .assertIsDisplayed()
    }

    @Test
    fun showcaseCards_renderPhotoStripWhenPresentOmitWhenZeroAndTapOpensDetail() {
        val raceWithPhotos = buildWorkout(id = 201L, name = "City Marathon", race = true)
        val epicWithPhotos = buildWorkout(id = 202L, name = "Stelvio Ride", sportType = BSportType.BIKE, epic = true)
        val epicWithoutPhotos = buildWorkout(id = 203L, name = "Forest Loop", sportType = BSportType.BIKE, epic = true)
        val racePhotos = listOf(
            createTempPhotoEntry(201L, 1L, 0xFF1565C0.toInt(), 0xFF90CAF9.toInt(), "Start"),
            createTempPhotoEntry(201L, 2L, 0xFFE65100.toInt(), 0xFFFFCC80.toInt(), "Medal")
        )
        val epicPhotos = listOf(
            createTempPhotoEntry(202L, 10L, 0xFF2E7D32.toInt(), 0xFFA5D6A7.toInt(), "Climb"),
            createTempPhotoEntry(202L, 11L, 0xFF4527A0.toInt(), 0xFFB39DDB.toInt(), "Summit"),
            createTempPhotoEntry(202L, 12L, 0xFF00695C.toInt(), 0xFF80CBC4.toInt(), "Descent")
        )
        val clickedIds = mutableListOf<Long>()

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                RacesAndEpicsContent(
                    uiState = RacesAndEpicsUiState(
                        raceWorkouts = listOf(raceWithPhotos),
                        epicWorkouts = listOf(epicWithPhotos, epicWithoutPhotos),
                        raceStats = calculateMilestoneAggregateStats(listOf(raceWithPhotos)),
                        epicStats = calculateMilestoneAggregateStats(listOf(epicWithPhotos, epicWithoutPhotos)),
                        workoutPhotos = mapOf(201L to racePhotos, 202L to epicPhotos)
                    ),
                    isPlayServiceAvailable = false,
                    onWorkoutClick = { clickedIds.add(it.id) }
                )
            }
        }

        composeTestRule.onNodeWithTag(MilestoneTestTags.photoStrip(201L), useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag(MilestoneTestTags.photoThumbnail(201L, 0), useUnmergedTree = true)
            .assertIsDisplayed()
            .performClick()

        composeTestRule.onNodeWithTag(MilestoneTestTags.TAB_EPICS).performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(MilestoneTestTags.photoStrip(202L), useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag(MilestoneTestTags.photoThumbnail(202L, 1), useUnmergedTree = true)
            .assertIsDisplayed()
            .performClick()
        composeTestRule.onNodeWithTag(MilestoneTestTags.photoStrip(203L), useUnmergedTree = true).assertDoesNotExist()
        assertEquals(listOf(201L, 202L), clickedIds)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w1140dp-h920dp-xhdpi")
    fun captureVisualPreview_lightDarkAmoledShowcaseCards() {
        val sampleRace = buildWorkout(
            id = 301L,
            name = "Berlin Half Marathon",
            race = true,
            epic = true,
            distanceM = 21_100.0,
            ascentM = 95L,
            activeTimeSec = 5_112L,
            description = "Negative split through Tiergarten and strong final kick."
        )
        val sampleResult = sampleHalfMarathonResult(workoutId = 301L)
        val photos = listOf(
            createTempPhotoEntry(301L, 31L, 0xFF1565C0.toInt(), 0xFF90CAF9.toInt(), "Start"),
            createTempPhotoEntry(301L, 32L, 0xFFEF6C00.toInt(), 0xFFFFE082.toInt(), "Finish"),
            createTempPhotoEntry(301L, 33L, 0xFF2E7D32.toInt(), 0xFFA5D6A7.toInt(), "Medal")
        )
        val stats = calculateMilestoneAggregateStats(listOf(sampleRace))
        val officialStats = calculateRaceHallOfFameOfficialStats(listOf(sampleRace), listOf(sampleResult))

        composeTestRule.setContent {
            Row(
                modifier = Modifier.testTag("att9843_themes_preview").padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(false to false, true to false, true to true).forEach { (dark, amoled) ->
                    ATrainingTrackerTheme(darkTheme = dark, amoled = amoled, setWindowColors = false) {
                        Surface(modifier = Modifier.width(360.dp)) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                MilestoneHallOfFameCard(MilestoneTab.RACES, stats, officialStats = officialStats)
                                MilestoneWorkoutCard(
                                    workout = sampleRace,
                                    tab = MilestoneTab.RACES,
                                    isPlayServiceAvailable = false,
                                    onClick = {},
                                    raceResult = sampleResult,
                                    photos = photos
                                )
                            }
                        }
                    }
                }
            }
        }
        waitForPhotoThumbnailsToDecode()

        val bmp = composeTestRule.onNodeWithTag("att9843_themes_preview").captureToImage().asAndroidBitmap()
        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/walkthroughs/img/ATT-9843_races_light_dark_amoled.png"
        )
        assertTrue(outFile.exists() && outFile.length() > 0)
    }

    @Test
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h1150dp-xhdpi")
    fun captureVisualPreview_germanStressLocaleDark() {
        val sampleRace = buildWorkout(
            id = 401L,
            name = "Berliner Halbmarathon",
            race = true,
            distanceM = 21_100.0,
            ascentM = 95L,
            activeTimeSec = 5_112L,
            description = "Gleichmäßiges Tempo bis Kilometer 18, starker Endspurt ins Ziel."
        )
        val sampleResult = sampleHalfMarathonResult(workoutId = 401L, ageGroup = "M40-44", placeAgeGroup = 1)
        val sampleEpic = buildWorkout(
            id = 402L,
            name = "Stilfser Joch & Gavia Alpenrunde",
            sportType = BSportType.BIKE,
            epic = true,
            distanceM = 148_500.0,
            ascentM = 3_840L,
            activeTimeSec = 23_400L,
            description = "48 Kehren bei Sonnenaufgang in dünner Höhenluft."
        )
        val racePhotos = listOf(
            createTempPhotoEntry(401L, 41L, 0xFF1565C0.toInt(), 0xFF90CAF9.toInt(), "Start"),
            createTempPhotoEntry(401L, 42L, 0xFFD84315.toInt(), 0xFFFFAB91.toInt(), "Ziel")
        )
        val epicPhotos = listOf(
            createTempPhotoEntry(402L, 43L, 0xFF2E7D32.toInt(), 0xFFA5D6A7.toInt(), "Passhöhe"),
            createTempPhotoEntry(402L, 44L, 0xFF00695C.toInt(), 0xFF80CBC4.toInt(), "Kehren"),
            createTempPhotoEntry(402L, 45L, 0xFF4527A0.toInt(), 0xFFB39DDB.toInt(), "Abfahrt")
        )
        val raceStats = calculateMilestoneAggregateStats(listOf(sampleRace))
        val officialStats = calculateRaceHallOfFameOfficialStats(listOf(sampleRace), listOf(sampleResult))

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = true, amoled = false, setWindowColors = false) {
                Surface(modifier = Modifier.testTag("att9843_de_stress_preview")) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        MilestoneHallOfFameCard(MilestoneTab.RACES, raceStats, officialStats = officialStats)
                        MilestoneWorkoutCard(
                            sampleRace, MilestoneTab.RACES, false, {},
                            raceResult = sampleResult, photos = racePhotos
                        )
                        MilestoneWorkoutCard(sampleEpic, MilestoneTab.EPICS, false, {}, photos = epicPhotos)
                    }
                }
            }
        }
        waitForPhotoThumbnailsToDecode()

        val bmp = composeTestRule.onNodeWithTag("att9843_de_stress_preview").captureToImage().asAndroidBitmap()
        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/walkthroughs/img/ATT-9843_races_de_stress.png"
        )
        assertTrue(outFile.exists() && outFile.length() > 0)
    }

    @Test
    @Tst("TST-REV-026", "TST-REV-026.4")
    fun racesList_upwardAndDownwardScroll_movesHeaderAndCardsInLockstepWithoutStuckGap() {
        val races = (1L..6L).map { idx ->
            buildWorkout(
                id = 500L + idx,
                name = "City Race #$idx",
                race = true,
                distanceM = 10_000.0 + idx * 1_000.0,
                description = "Detailed race recap paragraph #$idx for scroll height verification."
            )
        }
        val uiState = RacesAndEpicsUiState(
            raceWorkouts = races,
            raceStats = calculateMilestoneAggregateStats(races)
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                RacesAndEpicsContent(
                    uiState = uiState,
                    isPlayServiceAvailable = false,
                    onWorkoutClick = {},
                    onAddManualRace = {},
                    onMenuClick = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        val initialHeaderBottom = composeTestRule.onNodeWithTag(MilestoneTestTags.COLLAPSING_HEADER)
            .fetchSemanticsNode().boundsInRoot.bottom
        val initialSwitcherTop = composeTestRule.onNodeWithTag(MilestoneTestTags.RACES_EXTENSION_SLOT)
            .fetchSemanticsNode().boundsInRoot.top
        val initialHofTop = composeTestRule.onNodeWithTag(MilestoneTestTags.RACES_HALL_OF_FAME)
            .fetchSemanticsNode().boundsInRoot.top
        // interleaveRaceListItems sorts newest-first (506L is first/top card; 501L is last/bottom card)
        val initialFirstCardTop = composeTestRule.onNodeWithTag(MilestoneTestTags.workoutCard(506L))
            .fetchSemanticsNode().boundsInRoot.top
        val initialGap = initialSwitcherTop - initialHeaderBottom

        // 1. Partial upward drag (less than 80dp header height): header collapses AND list moves upward 1:1
        composeTestRule.onNodeWithTag(MilestoneTestTags.RACES_LIST).performTouchInput {
            val start = Offset(centerX, centerY)
            down(start)
            moveBy(Offset(0f, -80f))
            up()
        }
        composeTestRule.waitForIdle()

        val partialHeaderBottom = composeTestRule.onNodeWithTag(MilestoneTestTags.COLLAPSING_HEADER)
            .fetchSemanticsNode().boundsInRoot.bottom
        val partialSwitcherTop = composeTestRule.onNodeWithTag(MilestoneTestTags.RACES_EXTENSION_SLOT)
            .fetchSemanticsNode().boundsInRoot.top
        val partialHofTop = composeTestRule.onNodeWithTag(MilestoneTestTags.RACES_HALL_OF_FAME)
            .fetchSemanticsNode().boundsInRoot.top
        val partialFirstCardTop = composeTestRule.onNodeWithTag(MilestoneTestTags.workoutCard(506L))
            .fetchSemanticsNode().boundsInRoot.top

        val headerDelta = initialHeaderBottom - partialHeaderBottom
        val switcherDelta = initialSwitcherTop - partialSwitcherTop
        val hofDelta = initialHofTop - partialHofTop
        val cardDelta = initialFirstCardTop - partialFirstCardTop

        assertTrue("Header must collapse on partial upward drag (delta=$headerDelta)", headerDelta > 30f)
        assertEquals("Switcher must move 1:1 with collapsing header (no stuck gap)", headerDelta, switcherDelta, 3f)
        assertEquals("Hall of Fame card must move 1:1 with collapsing header", headerDelta, hofDelta, 3f)
        assertEquals("First race card must move 1:1 with collapsing header", headerDelta, cardDelta, 3f)
        assertEquals(
            "Gap below header must stay constant during collapse",
            initialGap,
            partialSwitcherTop - partialHeaderBottom,
            3f
        )

        // 2. Full upward swipe past collapse: header collapses completely and list scrolls smoothly upward
        composeTestRule.onNodeWithTag(MilestoneTestTags.RACES_LIST).performTouchInput {
            swipeUp(startY = bottom * 0.8f, endY = top + 120f, durationMillis = 300)
        }
        composeTestRule.waitForIdle()

        val collapsedHeaderBottom = composeTestRule.onNodeWithTag(MilestoneTestTags.COLLAPSING_HEADER)
            .fetchSemanticsNode().boundsInRoot.bottom
        assertTrue(
            "Header must fully collapse beneath top bar (bottom=$collapsedHeaderBottom)",
            collapsedHeaderBottom <= 2f
        )
        // Lower race card is now scrolled into view
        composeTestRule.onNodeWithTag(MilestoneTestTags.workoutCard(503L)).assertIsDisplayed()

        // 3. Downward swipe (Quick Return): header expands back down smoothly
        composeTestRule.onNodeWithTag(MilestoneTestTags.RACES_LIST).performTouchInput {
            swipeDown(startY = top + 200f, endY = bottom * 0.8f, durationMillis = 300)
        }
        composeTestRule.waitForIdle()

        val restoredHeaderBottom = composeTestRule.onNodeWithTag(MilestoneTestTags.COLLAPSING_HEADER)
            .fetchSemanticsNode().boundsInRoot.bottom
        assertEquals(
            "Header must restore smoothly on downward swipe",
            initialHeaderBottom,
            restoredHeaderBottom,
            3f
        )
    }

    @Test
    @Tst("TST-REV-026", "TST-REV-026.4")
    fun racesHistoryAndEpics_upwardScroll_collapsesHeaderAndMovesContentWithoutStuckGap() {
        val races = (1L..4L).map { idx ->
            buildWorkout(id = 600L + idx, name = "Half Marathon #$idx", race = true)
        }
        val raceResults = (1L..4L).map { idx ->
            sampleHalfMarathonResult(workoutId = 600L + idx).copy(id = idx)
        }
        val epics = (1L..4L).map { idx ->
            buildWorkout(
                id = 700L + idx,
                name = "Alpine Epic #$idx",
                sportType = BSportType.BIKE,
                epic = true,
                distanceM = 135_000.0,
                ascentM = 3_200L,
                description = "High mountain epic story #$idx."
            )
        }
        var subView by mutableStateOf(RacesSubView.HISTORY)
        val uiState = RacesAndEpicsUiState(
            raceWorkouts = races,
            epicWorkouts = epics,
            raceResults = raceResults,
            raceStats = calculateMilestoneAggregateStats(races),
            epicStats = calculateMilestoneAggregateStats(epics)
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                RacesAndEpicsContent(
                    uiState = uiState,
                    isPlayServiceAvailable = false,
                    racesSubView = subView,
                    onRacesSubViewSelected = { subView = it },
                    onWorkoutClick = {},
                    onAddManualRace = {},
                    onMenuClick = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        // 1. Races -> History & Trends: partial upward drag moves header and switcher/summary in 1:1 lockstep
        val histHeaderBefore = composeTestRule.onNodeWithTag(MilestoneTestTags.COLLAPSING_HEADER)
            .fetchSemanticsNode().boundsInRoot.bottom
        val histSwitcherBefore = composeTestRule.onNodeWithTag(MilestoneTestTags.RACES_EXTENSION_SLOT)
            .fetchSemanticsNode().boundsInRoot.top

        composeTestRule.onNodeWithTag(RaceHistoryTestTags.CONTENT).performTouchInput {
            val start = Offset(centerX, centerY)
            down(start)
            moveBy(Offset(0f, -80f))
            up()
        }
        composeTestRule.waitForIdle()

        val histHeaderAfter = composeTestRule.onNodeWithTag(MilestoneTestTags.COLLAPSING_HEADER)
            .fetchSemanticsNode().boundsInRoot.bottom
        val histSwitcherAfter = composeTestRule.onNodeWithTag(MilestoneTestTags.RACES_EXTENSION_SLOT)
            .fetchSemanticsNode().boundsInRoot.top

        val histHeaderDelta = histHeaderBefore - histHeaderAfter
        val histSwitcherDelta = histSwitcherBefore - histSwitcherAfter
        assertTrue("History header must collapse on upward drag (delta=$histHeaderDelta)", histHeaderDelta > 30f)
        assertEquals(
            "History content must move 1:1 with collapsing header (no stuck gap)",
            histHeaderDelta,
            histSwitcherDelta,
            3f
        )

        // 2. Switch to Epics tab: header re-expands cleanly and Epics list scrolls in 1:1 lockstep
        composeTestRule.onNodeWithTag(MilestoneTestTags.TAB_EPICS).performClick()
        composeTestRule.waitForIdle()

        val epicsHeaderBefore = composeTestRule.onNodeWithTag(MilestoneTestTags.COLLAPSING_HEADER)
            .fetchSemanticsNode().boundsInRoot.bottom
        assertEquals(
            "Switching tabs must re-expand collapsed header",
            histHeaderBefore,
            epicsHeaderBefore,
            3f
        )

        val epicsHofBefore = composeTestRule.onNodeWithTag(MilestoneTestTags.EPICS_HALL_OF_FAME)
            .fetchSemanticsNode().boundsInRoot.top

        composeTestRule.onNodeWithTag(MilestoneTestTags.EPICS_LIST).performTouchInput {
            val start = Offset(centerX, centerY)
            down(start)
            moveBy(Offset(0f, -80f))
            up()
        }
        composeTestRule.waitForIdle()

        val epicsHeaderAfter = composeTestRule.onNodeWithTag(MilestoneTestTags.COLLAPSING_HEADER)
            .fetchSemanticsNode().boundsInRoot.bottom
        val epicsHofAfter = composeTestRule.onNodeWithTag(MilestoneTestTags.EPICS_HALL_OF_FAME)
            .fetchSemanticsNode().boundsInRoot.top

        val epicsHeaderDelta = epicsHeaderBefore - epicsHeaderAfter
        val epicsHofDelta = epicsHofBefore - epicsHofAfter
        assertTrue("Epics header must collapse on upward drag (delta=$epicsHeaderDelta)", epicsHeaderDelta > 30f)
        assertEquals(
            "Epics Hall of Fame & cards must move 1:1 with collapsing header",
            epicsHeaderDelta,
            epicsHofDelta,
            3f
        )
    }

    @Test
    @Tst("TST-REV-026", "TST-REV-026.4")
    fun shortRacesList_andSwipeToEmptyEpics_movesCardWithHeaderAndReExpandsHeader() {
        val singleRace = buildWorkout(id = 801L, name = "Solo 5K Race", race = true)
        val uiState = RacesAndEpicsUiState(
            raceWorkouts = listOf(singleRace),
            epicWorkouts = emptyList(),
            raceStats = calculateMilestoneAggregateStats(listOf(singleRace)),
            epicStats = MilestoneAggregateStats()
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                RacesAndEpicsContent(
                    uiState = uiState,
                    isPlayServiceAvailable = false,
                    onWorkoutClick = {},
                    onAddManualRace = {},
                    onMenuClick = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        val initialHeaderBottom = composeTestRule.onNodeWithTag(MilestoneTestTags.COLLAPSING_HEADER)
            .fetchSemanticsNode().boundsInRoot.bottom
        val initialCardTop = composeTestRule.onNodeWithTag(MilestoneTestTags.workoutCard(801L))
            .fetchSemanticsNode().boundsInRoot.top

        // Drag up on short 1-item list: header collapses AND the single card moves up 1:1 (never stuck)
        composeTestRule.onNodeWithTag(MilestoneTestTags.RACES_LIST).performTouchInput {
            val start = Offset(centerX, centerY)
            down(start)
            moveBy(Offset(0f, -120f))
            up()
        }
        composeTestRule.waitForIdle()

        val collapsedHeaderBottom = composeTestRule.onNodeWithTag(MilestoneTestTags.COLLAPSING_HEADER)
            .fetchSemanticsNode().boundsInRoot.bottom
        val movedCardTop = composeTestRule.onNodeWithTag(MilestoneTestTags.workoutCard(801L))
            .fetchSemanticsNode().boundsInRoot.top

        val headerDelta = initialHeaderBottom - collapsedHeaderBottom
        val cardDelta = initialCardTop - movedCardTop
        assertTrue("Short list upward drag collapses header (delta=$headerDelta)", headerDelta > 50f)
        assertEquals("Short list card must move 1:1 with collapsing header", headerDelta, cardDelta, 3f)

        // Swipe horizontally to empty Epics tab: header must re-expand instead of staying stranded collapsed
        composeTestRule.onNodeWithTag(MilestoneTestTags.SCREEN).performTouchInput {
            swipeLeft(startX = right * 0.85f, endX = left + 40f, durationMillis = 250)
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(MilestoneTestTags.EMPTY_EPICS).assertIsDisplayed()
        val restoredHeaderBottom = composeTestRule.onNodeWithTag(MilestoneTestTags.COLLAPSING_HEADER)
            .fetchSemanticsNode().boundsInRoot.bottom
        assertEquals(
            "Swiping to empty Epics tab must re-expand the collapsing header",
            initialHeaderBottom,
            restoredHeaderBottom,
            3f
        )
    }

    @Test
    @Tst("TST-REV-026", "TST-REV-026.4")
    fun racesAndEpics_withStatusBarInsets_scrollsEntireHeaderIncludingStatusBarAwayWithoutPinnedScrim() {
        val statusBarDp = 48.dp
        val races = (1L..6L).map { idx ->
            buildWorkout(
                id = 900L + idx,
                name = "Status Bar Parity Race #$idx",
                race = true,
                description = "Verifies status-bar height inclusion and transparent scroll-away."
            )
        }
        val uiState = RacesAndEpicsUiState(
            raceWorkouts = races,
            raceStats = calculateMilestoneAggregateStats(races)
        )
        var primaryContainerColor = Color.Unspecified

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false, amoled = false, setWindowColors = false) {
                primaryContainerColor = MaterialTheme.colorScheme.primaryContainer
                CompositionLocalProvider(
                    LocalCollapsingHeaderStatusBarInsets provides WindowInsets(top = statusBarDp)
                ) {
                    RacesAndEpicsContent(
                        uiState = uiState,
                        isPlayServiceAvailable = false,
                        onWorkoutClick = {},
                        onAddManualRace = {},
                        onMenuClick = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        val expectedStatusBarPx = with(composeTestRule.density) { statusBarDp.roundToPx() }
        val headerExpanded = composeTestRule.onNodeWithTag(MilestoneTestTags.COLLAPSING_HEADER)
            .fetchSemanticsNode().boundsInRoot
        val titleExpanded = composeTestRule.onNodeWithTag(MilestoneTestTags.HEADER_TITLE_ROW)
            .fetchSemanticsNode().boundsInRoot

        assertEquals("Collapsing header starts at screen top (y=0)", 0f, headerExpanded.top, 2f)
        assertEquals(
            "Title row is inset cleanly below statusBarHeight inside the collapsing header",
            expectedStatusBarPx.toFloat(),
            titleExpanded.top,
            2f
        )
        assertTrue(
            "Collapsing header height includes statusBarHeight + compact header (${headerExpanded.bottom}px)",
            headerExpanded.bottom > expectedStatusBarPx + 120f
        )

        // Expanded Light mode: top status-bar area uses primaryContainer
        val expandedBmp = composeTestRule.onNodeWithTag(MilestoneTestTags.SCREEN).captureToImage().asAndroidBitmap()
        val statusBarSampleY = (expectedStatusBarPx / 2).coerceAtLeast(2)
        assertEquals(
            "Expanded status-bar strip renders in primaryContainer",
            primaryContainerColor.toArgb(),
            expandedBmp.getPixel(expandedBmp.width / 2, statusBarSampleY)
        )

        // Full upward swipe: entire header (including status bar) scrolls off-screen with zero pinned bar
        composeTestRule.onNodeWithTag(MilestoneTestTags.RACES_LIST).performTouchInput {
            swipeUp(startY = bottom * 0.85f, endY = top + 60f, durationMillis = 300)
        }
        composeTestRule.waitForIdle()

        val headerCollapsed = composeTestRule.onNodeWithTag(MilestoneTestTags.COLLAPSING_HEADER)
            .fetchSemanticsNode().boundsInRoot
        assertTrue(
            "Entire header including status bar must scroll off-screen (bottom=${headerCollapsed.bottom})",
            headerCollapsed.bottom <= 2f
        )

        val collapsedBmp = composeTestRule.onNodeWithTag(MilestoneTestTags.SCREEN).captureToImage().asAndroidBitmap()
        assertNotEquals(
            "Top status-bar area must NOT stay an opaque pinned primaryContainer bar after scrolling up",
            primaryContainerColor.toArgb(),
            collapsedBmp.getPixel(collapsedBmp.width / 2, statusBarSampleY)
        )
    }

    @Test
    @Tst("TST-REV-020.4", "TST-REV-027.3")
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h1150dp-xhdpi")
    fun linkedTriathlonAndRunCards_displayRaceResultSportTitleAndNaturalGermanGenderLabel() {
        val bikeSplitWorkout = buildWorkout(
            id = 801L,
            name = "City Triathlon Heilbronn, Bike Split",
            sportType = BSportType.BIKE,
            race = true,
            distanceM = 40_000.0,
            activeTimeSec = 4_200L
        ).copy(sportName = "Radeln")
        val linkedRunWorkout = buildWorkout(
            id = 802L,
            name = "28/10/2012 Frankfurt Marathon",
            sportType = BSportType.RUN,
            race = true,
            distanceM = 42_195.0,
            activeTimeSec = 12_900L
        ).copy(sportName = "Laufen")

        val triResult = RaceResult(
            id = 91L,
            workoutId = 801L,
            bSport = RaceSportType.TRIATHLON.storageKey,
            raceDate = "2013-06-23",
            eventName = "4. Sparkassen CityTriathlon Heilbronn",
            distanceCategory = RaceDistanceCategory.CAT_TRI_OLYMPIC,
            officialDistanceM = RaceDistanceCategory.DIST_TRI_OLYMPIC_TOTAL_M,
            officialTimeMs = 8_940_000L,
            placeOverall = 95,
            ageGroup = "M35",
            placeAgeGroup = 12,
            placeGender = 82,
            triathlonSplits = TriathlonSplits(
                swimTimeMs = 1_680_000L,
                bikeTimeMs = 4_200_000L,
                runTimeMs = 2_760_000L
            )
        )
        val runResult = RaceResult(
            id = 92L,
            workoutId = 802L,
            bSport = RaceSportType.RUN.storageKey,
            raceDate = "2012-10-28",
            eventName = "Frankfurt Marathon",
            distanceCategory = RaceDistanceCategory.CAT_MARATHON,
            officialDistanceM = 42_195.0,
            officialTimeMs = 12_900_000L,
            placeOverall = 950,
            placeGender = 856
        )

        val races = listOf(bikeSplitWorkout, linkedRunWorkout)
        val results = listOf(triResult, runResult)
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                RacesAndEpicsContent(
                    uiState = RacesAndEpicsUiState(
                        raceWorkouts = races,
                        raceResults = results,
                        raceStats = calculateMilestoneAggregateStats(races),
                        raceOfficialStats = calculateRaceHallOfFameOfficialStats(races, results)
                    ),
                    isPlayServiceAvailable = false,
                    onWorkoutClick = {}
                )
            }
        }

        // AC1: Linked Bike split -> Triathlon RaceResult shows Triathlon label & official event name
        composeTestRule.onNodeWithText("4. Sparkassen CityTriathlon Heilbronn").assertIsDisplayed()
        composeTestRule.onNodeWithText("City Triathlon Heilbronn, Bike Split").assertDoesNotExist()
        composeTestRule.onNodeWithText("Triathlon").assertIsDisplayed()
        composeTestRule.onNodeWithText("Radeln").assertDoesNotExist()

        // AC1: Linked Running workout with date-prefixed name prefers official eventName
        composeTestRule.onNodeWithText("Frankfurt Marathon").assertIsDisplayed()
        composeTestRule.onNodeWithText("28/10/2012 Frankfurt Marathon").assertDoesNotExist()

        // AC4: Natural German gender placement chip ("#856 M/W", no literal "Geschlecht")
        composeTestRule.onNodeWithTag(MilestoneTestTags.genderPlacementBadge(802L), useUnmergedTree = true)
            .assertIsDisplayed()
            .assert(hasAnyDescendant(hasText("#856 M/W")))
        composeTestRule.onNodeWithText("Geschlecht", substring = true).assertDoesNotExist()
    }

    @Test
    @Tst("TST-REV-020.2", "TST-REV-020.4", "TST-REV-026.4", "TST-REV-027.3")
    @Config(sdk = [34], qualifiers = "de-rDE-w412dp-h1200dp-xhdpi")
    fun redesignedTrophyCards_sportFilters_yearDividers_smartHallOfFame_andStoryForwardEpics() {
        val linkedRun = buildWorkout(
            id = 851L,
            name = "Stuttgart Halbmarathon",
            sportType = BSportType.RUN,
            race = true,
            distanceM = 21_097.5,
            ascentM = 120L,
            activeTimeSec = 5_520L,
            description = "Starkes Rennen bei warmen Temperaturen."
        ).copy(
            startTimeS = 1_403_424_000L,
            formattedDate = "22.06.2014",
            localDateTime = LocalDateTime.of(2014, 6, 22, 9, 0)
        )
        val epicWorkout = buildWorkout(
            id = 852L,
            name = "Alpenpass-Runde",
            sportType = BSportType.BIKE,
            race = false,
            epic = true,
            distanceM = 162_000.0,
            ascentM = 3_420L,
            activeTimeSec = 24_000L,
            description = "Sonnenaufgang über dem Pass und rasante Abfahrt ins Tal."
        )
        val epicPhotos = listOf(
            createTempPhotoEntry(852L, 85L, 0xFF1565C0.toInt(), 0xFF90CAF9.toInt(), "Pass"),
            createTempPhotoEntry(852L, 86L, 0xFF2E7D32.toInt(), 0xFFA5D6A7.toInt(), "Tal")
        )
        val standaloneTri = RaceResult(
            id = 861L,
            workoutId = null,
            bSport = RaceSportType.TRIATHLON.storageKey,
            raceDate = "2014-07-06",
            eventName = "Challenge Roth",
            distanceCategory = RaceDistanceCategory.CAT_TRI_FULL,
            officialDistanceM = 226_000.0,
            officialTimeMs = 37_215_000L,
            placeOverall = 412,
            totalFinishers = 3_400,
            ageGroup = "M35",
            placeAgeGroup = 18,
            notes = "Gänsehaut am Solarer Berg.",
            triathlonSplits = TriathlonSplits(
                swimTimeMs = 3_720_000L,
                t1TimeMs = 190_000L,
                bikeTimeMs = 19_800_000L,
                t2TimeMs = 165_000L,
                runTimeMs = 13_340_000L
            )
        )
        val standaloneOldRun1 = RaceResult(
            id = 862L,
            workoutId = null,
            bSport = RaceSportType.RUN.storageKey,
            raceDate = "2013-10-27",
            eventName = "Frankfurt Marathon",
            distanceCategory = RaceDistanceCategory.CAT_MARATHON,
            officialDistanceM = 42_195.0,
            officialTimeMs = 11_700_000L
        )
        val standaloneOldRun2 = RaceResult(
            id = 863L,
            workoutId = null,
            bSport = RaceSportType.RUN.storageKey,
            raceDate = "2013-04-14",
            eventName = "Freiburg Halbmarathon",
            distanceCategory = RaceDistanceCategory.CAT_HALF_MARATHON,
            officialDistanceM = 21_097.5,
            officialTimeMs = 5_700_000L
        )
        val linkedRunResult = RaceResult(
            id = 860L,
            workoutId = 851L,
            bSport = RaceSportType.RUN.storageKey,
            raceDate = "2014-06-22",
            eventName = "Stuttgart Halbmarathon",
            distanceCategory = RaceDistanceCategory.CAT_HALF_MARATHON,
            officialDistanceM = 21_097.5,
            officialTimeMs = 5_520_000L
        )
        val results = listOf(linkedRunResult, standaloneTri, standaloneOldRun1, standaloneOldRun2)
        val uiState = RacesAndEpicsUiState(
            raceWorkouts = listOf(linkedRun),
            epicWorkouts = listOf(epicWorkout),
            raceResults = results,
            raceStats = calculateRaceMilestoneAggregateStats(listOf(linkedRun), results),
            raceOfficialStats = calculateRaceHallOfFameOfficialStats(listOf(linkedRun), results),
            epicStats = calculateMilestoneAggregateStats(listOf(epicWorkout)),
            workoutPhotos = mapOf(852L to epicPhotos)
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(setWindowColors = false) {
                RacesAndEpicsContent(
                    uiState = uiState,
                    isPlayServiceAvailable = false,
                    onWorkoutClick = {},
                    onEditStandaloneRace = {},
                    onDeleteStandaloneRace = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        // Smart Hall-of-Fame omits misleading Hoch (only 1/4 has ascent) and shows discipline chips
        composeTestRule.onNodeWithTag(MilestoneTestTags.RACES_HALL_OF_FAME_ASCENT).assertDoesNotExist()
        composeTestRule.onNodeWithTag(MilestoneTestTags.RACES_HALL_OF_FAME_DISCIPLINE_CHIPS).assertIsDisplayed()

        // Populated sport filters (All, Run, Triathlon; Bike omitted) and chronological year headers
        composeTestRule.onNodeWithTag(MilestoneTestTags.RACES_LIST_SPORT_FILTER_ROW).assertIsDisplayed()
        composeTestRule.onNodeWithTag(MilestoneTestTags.RACES_LIST_SPORT_FILTER_ALL).assertIsDisplayed()
        composeTestRule.onNodeWithTag(MilestoneTestTags.listSportFilterChip(RaceSportType.RUN)).assertIsDisplayed()
        composeTestRule.onNodeWithTag(MilestoneTestTags.listSportFilterChip(RaceSportType.TRIATHLON)).assertIsDisplayed()
        composeTestRule.onNodeWithTag(MilestoneTestTags.listSportFilterChip(RaceSportType.BIKE)).assertDoesNotExist()
        composeTestRule.onNodeWithTag(MilestoneTestTags.yearHeader(2014)).assertIsDisplayed()

        // Redundant Wettkampf & Historischer Eintrag pills removed
        composeTestRule.onNodeWithTag(MilestoneTestTags.distinctionBadge(851L, isRace = true)).assertDoesNotExist()
        composeTestRule.onNodeWithText(context.getString(R.string.race_history_standalone_entry)).assertDoesNotExist()

        // Structured Triathlon splits strip displayed on Challenge Roth card
        composeTestRule.onNodeWithTag(
            com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.TriathlonSplitsTestTags.DISPLAY_STRIP,
            useUnmergedTree = true
        ).assertIsDisplayed()
        composeTestRule.onNodeWithTag(
            com.atrainingtracker.trainingtracker.ui.aftermath.editworkout.TriathlonSplitsTestTags.displayPill("swim"),
            useUnmergedTree = true
        ).assertIsDisplayed()

        // Tap Triathlon filter chip -> only Triathlon race & 2014 header remain, Run cards filtered out
        composeTestRule.onNodeWithTag(MilestoneTestTags.listSportFilterChip(RaceSportType.TRIATHLON)).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Challenge Roth").assertIsDisplayed()
        composeTestRule.onNodeWithText("Stuttgart Halbmarathon").assertDoesNotExist()
        composeTestRule.onNodeWithTag(MilestoneTestTags.yearHeader(2013)).assertDoesNotExist()

        // Switch to Epics tab -> redundant Episch badge removed; photo strip & story excerpt rendered
        composeTestRule.onNodeWithTag(MilestoneTestTags.TAB_EPICS).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(MilestoneTestTags.distinctionBadge(852L, isRace = false)).assertDoesNotExist()
        composeTestRule.onNodeWithTag(MilestoneTestTags.photoStrip(852L), useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag(MilestoneTestTags.WORKOUT_NOTES, useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    @Tst("TST-REV-020.5", "TST-REV-026.4", "TST-REV-027.4")
    @Config(sdk = [34], qualifiers = "en-rUS-w1140dp-h1150dp-xhdpi")
    fun captureVisualPreview_att10737_lightDarkAmoledTrophyCabinet() {
        val standaloneTri = RaceResult(
            id = 901L,
            workoutId = null,
            bSport = RaceSportType.TRIATHLON.storageKey,
            raceDate = "2014-07-06",
            eventName = "Challenge Roth",
            distanceCategory = RaceDistanceCategory.CAT_TRI_FULL,
            officialDistanceM = 226_000.0,
            officialTimeMs = 37_215_000L,
            placeOverall = 412,
            totalFinishers = 3_400,
            ageGroup = "M35",
            placeAgeGroup = 3,
            bibNumber = "841",
            notes = "Unforgettable crowd energy up Solarer Berg and steady marathon pacing.",
            triathlonSplits = TriathlonSplits(
                swimTimeMs = 3_720_000L,
                t1TimeMs = 190_000L,
                bikeTimeMs = 19_800_000L,
                t2TimeMs = 165_000L,
                runTimeMs = 13_340_000L
            )
        )
        val standaloneRun = RaceResult(
            id = 902L,
            workoutId = null,
            bSport = RaceSportType.RUN.storageKey,
            raceDate = "2013-10-27",
            eventName = "Frankfurt Marathon",
            distanceCategory = RaceDistanceCategory.CAT_MARATHON,
            officialDistanceM = 42_195.0,
            officialTimeMs = 11_340_000L,
            placeOverall = 210,
            totalFinishers = 11_500,
            ageGroup = "M35",
            placeAgeGroup = 18
        )
        val uiState = RacesAndEpicsUiState(
            raceWorkouts = emptyList(),
            raceResults = listOf(standaloneTri, standaloneRun)
        )

        composeTestRule.setContent {
            Row(
                modifier = Modifier
                    .testTag("att10737_themes_preview")
                    .padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(false to false, true to false, true to true).forEach { (dark, amoled) ->
                    ATrainingTrackerTheme(darkTheme = dark, amoled = amoled, setWindowColors = false) {
                        Surface(
                            modifier = Modifier
                                .width(360.dp)
                                .height(1080.dp)
                        ) {
                            RacesAndEpicsContent(
                                uiState = uiState,
                                isPlayServiceAvailable = false,
                                onWorkoutClick = {},
                                onAddManualRace = {},
                                onEditStandaloneRace = {},
                                onDeleteStandaloneRace = {},
                                onMenuClick = {}
                            )
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val bmp = composeTestRule.onNodeWithTag("att10737_themes_preview").captureToImage().asAndroidBitmap()
        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10737/screenshots/01_races_trophy_light_dark_amoled.png"
        )
        assertTrue(outFile.exists() && outFile.length() > 0)
    }

    @Test
    @Tst("TST-REV-020.5", "TST-REV-026.4", "TST-REV-027.4")
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h1400dp-xhdpi")
    fun captureVisualPreview_att10737_germanStress360dp130pct() {
        val standaloneTri = RaceResult(
            id = 911L,
            workoutId = null,
            bSport = RaceSportType.TRIATHLON.storageKey,
            raceDate = "2014-07-06",
            eventName = "4. Sparkassen CityTriathlon Heilbronn",
            distanceCategory = RaceDistanceCategory.CAT_TRI_MIDDLE_70_3,
            officialDistanceM = 113_000.0,
            officialTimeMs = 17_645_000L,
            placeOverall = 195,
            totalFinishers = 1_450,
            ageGroup = "M35",
            placeAgeGroup = 24,
            placeGender = 170,
            bibNumber = "1482",
            notes = "Konstantes Radfahren im Gegenwind und solider Halbmarathon zum Abschluss.",
            triathlonSplits = TriathlonSplits(
                swimTimeMs = 2_140_000L,
                t1TimeMs = 155_000L,
                bikeTimeMs = 9_620_000L,
                t2TimeMs = 130_000L,
                runTimeMs = 5_600_000L
            )
        )
        val standaloneRun = RaceResult(
            id = 912L,
            workoutId = null,
            bSport = RaceSportType.RUN.storageKey,
            raceDate = "2013-09-29",
            eventName = "36. Schönbuch-Halbmarathon",
            distanceCategory = RaceDistanceCategory.CAT_HALF_MARATHON,
            officialDistanceM = 21_097.5,
            officialTimeMs = 5_680_000L
        )
        val sampleEpic = buildWorkout(
            id = 913L,
            name = "Stilfser Joch & Gavia Alpenrunde",
            sportType = BSportType.BIKE,
            epic = true,
            distanceM = 148_500.0,
            ascentM = 3_840L,
            activeTimeSec = 23_400L,
            description = "48 Kehren bei Sonnenaufgang in dünner Höhenluft und unvergessliche Abfahrt nach Bormio."
        )
        val epicPhotos = listOf(
            createTempPhotoEntry(913L, 91L, 0xFF1565C0.toInt(), 0xFF90CAF9.toInt(), "Passhöhe"),
            createTempPhotoEntry(913L, 92L, 0xFF2E7D32.toInt(), 0xFFA5D6A7.toInt(), "Kehren")
        )
        val raceItems = interleaveRaceListItems(emptyList(), listOf(standaloneTri, standaloneRun))

        composeTestRule.setContent {
            val baseDensity = androidx.compose.ui.platform.LocalDensity.current
            CompositionLocalProvider(
                androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(
                    density = baseDensity.density,
                    fontScale = 1.3f
                )
            ) {
                ATrainingTrackerTheme(darkTheme = false, amoled = false, setWindowColors = false) {
                    Surface(
                        modifier = Modifier
                            .width(360.dp)
                            .testTag("att10737_de_stress_360")
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            RaceListSportFilterRow(
                                availableSports = extractAvailableRaceListSports(raceItems),
                                selectedSport = null,
                                onSelectSport = {}
                            )
                            MilestoneHallOfFameCard(
                                tab = MilestoneTab.RACES,
                                stats = calculateRaceListAggregateStats(raceItems),
                                disciplineBreakdown = calculateRaceDisciplineBreakdown(raceItems)
                            )
                            RaceYearDividerHeader(year = 2014, raceCount = 1)
                            StandaloneRaceCard(
                                item = raceItems.first() as RaceListItem.StandaloneRace,
                                onEdit = {},
                                onDelete = {}
                            )
                            MilestoneWorkoutCard(
                                workout = sampleEpic,
                                tab = MilestoneTab.EPICS,
                                isPlayServiceAvailable = false,
                                onClick = {},
                                photos = epicPhotos
                            )
                        }
                    }
                }
            }
        }
        waitForPhotoThumbnailsToDecode()

        val bmp = composeTestRule.onNodeWithTag("att10737_de_stress_360").captureToImage().asAndroidBitmap()
        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bmp,
            trackedRelativePath = "docs/engineering/test_evidence/tickets/ATT-10737/screenshots/02_races_epics_de_360_130_stress.png"
        )
        assertTrue(outFile.exists() && outFile.length() > 0)
    }
}
