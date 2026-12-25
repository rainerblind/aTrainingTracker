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

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.database.CardioPowerDynamicsRecord
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.crop.CropSamplePoint
import com.atrainingtracker.trainingtracker.ui.aftermath.crop.CropWorkoutScreen
import com.atrainingtracker.trainingtracker.ui.aftermath.crop.CropWorkoutViewModel
import com.atrainingtracker.trainingtracker.ui.aftermath.milestones.ManualRaceTestTags
import com.atrainingtracker.trainingtracker.ui.aftermath.milestones.RaceListItem
import com.atrainingtracker.trainingtracker.ui.aftermath.milestones.StandaloneRaceCard
import com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.PeriodsTabsScreen
import com.atrainingtracker.trainingtracker.ui.aftermath.photos.WorkoutPhotoStrip
import com.atrainingtracker.trainingtracker.ui.aftermath.splits.LapSplitChartData
import com.atrainingtracker.trainingtracker.ui.aftermath.splits.LapSplitItem
import com.atrainingtracker.trainingtracker.ui.aftermath.splits.LapSplitVisualizerCard
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail.HrvProtocolType
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail.HrvThresholdSummaryCard
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutdetail.SwimWorkoutAdjustCard
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutlist.WorkoutFilterBottomSheet
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutlist.WorkoutFilterCriteria
import com.atrainingtracker.trainingtracker.ui.map.FullScreenScrubReadout
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.google.android.gms.maps.model.LatLng
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
 * Behavioral Robolectric Compose UI verification suite and Rule 8.5 screenshot generator for
 * `ui/aftermath/` design guideline compliance (`REQ-UI-2809`, `TST-UI-2809`, `ATT-10156`):
 * - Localized Swim `+/-` content descriptions and HRV Power Zone confirmation dialog adjustments
 * - `>= 48.dp × 48.dp` measured touch targets across remediated `IconButton`/`FilledTonalIconButton`s
 * - Restrained M3 outlined destructive `CropWorkoutScreen` action button with single-line labels
 * - Light, Dark, AMOLED, and stress locale (`de` / `pl` at `130%` on `360.dp`) visual PNG evidence
 */
// Linked test specs: TST-UI-2809, TST-UI-2809.1, TST-UI-2809.2, TST-UI-2809.3
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h840dp-xhdpi")
class AftermathDesignGuidelineComplianceUiTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private fun assertMinimumTouchTarget(node: SemanticsNodeInteraction, label: String) {
        val bounds = node.assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue(
            "$label touch target width must be >= 48.dp, was ${bounds.width}",
            bounds.width >= 47.5.dp
        )
        assertTrue(
            "$label touch target height must be >= 48.dp, was ${bounds.height}",
            bounds.height >= 47.5.dp
        )
    }

    private fun assertScrollableMinimumTouchTarget(node: SemanticsNodeInteraction, label: String) {
        node.performScrollTo()
        assertMinimumTouchTarget(node, label)
    }

    private fun saveScreenshot(bitmap: Bitmap, fileName: String): File {
        val repoRoot = if (File("..", "app/build.gradle").exists()) File("..") else File(".")
        val outFile = File(repoRoot, "app/build/outputs/att10156_screenshots/$fileName")
        outFile.parentFile?.mkdirs()
        FileOutputStream(outFile).use { fos ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)
        }
        return outFile
    }

    private fun isRedDestructivePixel(pixel: Int): Boolean {
        val alpha = AndroidColor.alpha(pixel)
        val r = AndroidColor.red(pixel)
        val g = AndroidColor.green(pixel)
        val b = AndroidColor.blue(pixel)
        return alpha >= 200 && r >= 140 && (r - g) >= 40 && (r - b) >= 40
    }

    private fun sampleLapSplitData(): LapSplitChartData = LapSplitChartData(
        splits = listOf(
            LapSplitItem(
                lapNr = 1L,
                displayName = "Lap 1",
                durationSec = 240,
                distanceMeters = 1_000.0,
                speedMps = 4.16,
                formattedPaceOrSpeed = "4:00 /km",
                relativeRatio = 1.0f,
                isFastest = true,
                isSlowest = false,
                color = TTColor.Zone4
            ),
            LapSplitItem(
                lapNr = 2L,
                displayName = "Lap 2",
                durationSec = 265,
                distanceMeters = 1_000.0,
                speedMps = 3.77,
                formattedPaceOrSpeed = "4:25 /km",
                relativeRatio = 0.85f,
                isFastest = false,
                isSlowest = true,
                color = TTColor.Zone2
            )
        ),
        bSportType = BSportType.RUN,
        fastestLapNr = 1L,
        slowestLapNr = 2L
    )

    private fun sampleCardioPowerRecord(): CardioPowerDynamicsRecord = CardioPowerDynamicsRecord(
        workoutId = 101L,
        tauStart = 42.0,
        hr0Start = 95.0,
        kStart = 0.28,
        r2Start = 0.91,
        rmseStart = 2.4,
        tauEnd = 48.0,
        hr0End = 101.0,
        kEnd = 0.30,
        r2End = 0.89,
        rmseEnd = 2.9
    )

    private fun sampleStandaloneRace(): RaceListItem.StandaloneRace = RaceListItem.StandaloneRace(
        raceResult = RaceResult(
            id = 77L,
            workoutId = null,
            bSport = "RUN",
            raceDate = "2026-10-12",
            eventName = "City Autumn 10K",
            distanceCategory = RaceDistanceCategory.CAT_10K,
            officialDistanceM = 10_000.0,
            officialTimeMs = 2_410_000L,
            placeOverall = 14,
            totalFinishers = 620
        ),
        sortEpochSec = 1_791_763_200L,
        displayDate = "12.10.2026",
        sportType = RaceSportType.RUN
    )

    private fun sampleHrvRampPoints(): List<PathPoint> {
        // Dense guided ramp sequence producing high-confidence power HRVT1 & HRVT2 to unlock Power Zone dialog
        return (0..24).map { idx ->
            val fraction = idx / 24.0
            PathPoint(
                distance = idx * 250.0,
                latLng = LatLng(48.13 + idx * 0.001, 11.57 + idx * 0.001),
                altitude = 520.0 + idx * 2.0,
                timeSec = 60L + idx * 60L,
                hr = (120 + fraction * 64).toInt(),
                power = (140 + fraction * 200).toInt(),
                hrvDfaA1 = (1.12 - fraction * 0.80).coerceIn(0.28, 1.15),
                hrvArtifactRate = 1.0
            )
        }
    }

    @Tst("TST-UI-2809.1", "TST-UI-2809.2")
    @Test
    fun swimWorkoutAdjustCard_localizedDescriptionsAndMinimum48dpTargets() {
        var adjustedCount = 40
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                SwimWorkoutAdjustCard(
                    workoutId = 42L,
                    currentPoolLengthM = 25.0,
                    currentLengthCount = 40,
                    onAdjust = { _, count ->
                        adjustedCount = count
                        true
                    }
                )
            }
        }

        val decNode = composeTestRule.onNodeWithTag("swim_adjust_decrement_button")
        val incNode = composeTestRule.onNodeWithTag("swim_adjust_increment_button")

        assertMinimumTouchTarget(decNode, "SwimWorkoutAdjustCard decrement")
        assertMinimumTouchTarget(incNode, "SwimWorkoutAdjustCard increment")

        // Localized contentDescription replaces raw "-" / "+"
        composeTestRule.onNodeWithContentDescription(context.getString(R.string.swim_adjust_lengths_decrease_cd))
            .assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription(context.getString(R.string.swim_adjust_lengths_increase_cd))
            .assertIsDisplayed()

        incNode.performClick()
        composeTestRule.waitForIdle()
        assertTrue("Increment should update length count to 41, got $adjustedCount", adjustedCount == 41)
    }

    @Tst("TST-UI-2809.2")
    @Test
    fun remediatedAftermathControls_allMeet48dpTouchTargetMinimums() {
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    RpeFeelEditorControls(
                        rpe = 7,
                        feel = 4,
                        onRpeChange = {},
                        onFeelChange = {}
                    )
                    LapSplitVisualizerCard(
                        splitData = sampleLapSplitData(),
                        onSplitLapClick = {},
                        onMoveBoundaryClick = {}
                    )
                    CardioPowerDynamicsCard(
                        record = sampleCardioPowerRecord(),
                        onInfoClick = {}
                    )
                    FullScreenScrubReadoutPill(
                        readout = FullScreenScrubReadout(
                            distanceText = "12.4 km",
                            timeText = "42:10",
                            selectedMetricText = "248 W",
                            selectedZoneNumber = 4,
                            secondaryContextItems = listOf("162 bpm")
                        ),
                        onClear = {}
                    )
                    WorkoutPhotoStrip(
                        photos = emptyList(),
                        onPhotoClick = {},
                        onAddPhotos = {},
                        showAddButton = true
                    )
                    StandaloneRaceCard(
                        item = sampleStandaloneRace(),
                        onEdit = {},
                        onDelete = {}
                    )
                }
            }
        }

        assertScrollableMinimumTouchTarget(composeTestRule.onNodeWithTag(WorkoutRpeFeelTestTags.RPE_CLEAR), "RPE clear")
        assertScrollableMinimumTouchTarget(composeTestRule.onNodeWithTag(WorkoutRpeFeelTestTags.FEEL_CLEAR), "Feel clear")
        assertScrollableMinimumTouchTarget(
            composeTestRule.onNodeWithContentDescription(context.getString(R.string.move_lap_boundary_action)),
            "Lap move boundary"
        )
        assertScrollableMinimumTouchTarget(
            composeTestRule.onNodeWithContentDescription(context.getString(R.string.split_lap_action)),
            "Lap split"
        )
        assertScrollableMinimumTouchTarget(
            composeTestRule.onNodeWithContentDescription(context.getString(R.string.cardio_power_info_title)),
            "CardioPower info"
        )
        assertScrollableMinimumTouchTarget(
            composeTestRule.onNodeWithTag(FullScreenWorkoutScrubberTestTags.READOUT_CLEAR_BUTTON),
            "FullScreen scrub readout clear"
        )
        assertScrollableMinimumTouchTarget(
            composeTestRule.onNodeWithContentDescription(context.getString(R.string.workout_photos_add)),
            "WorkoutPhotoStrip add"
        )
        assertScrollableMinimumTouchTarget(
            composeTestRule.onNodeWithTag(ManualRaceTestTags.standaloneEditButton(77L)),
            "StandaloneRaceCard edit"
        )
        assertScrollableMinimumTouchTarget(
            composeTestRule.onNodeWithTag(ManualRaceTestTags.standaloneDeleteButton(77L)),
            "StandaloneRaceCard delete"
        )
    }

    @Tst("TST-UI-2809.2")
    @Test
    fun periodsTabsAndWorkoutFilterDateClearButtons_meet48dpTouchTargets() {
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                val tabs = listOf("Day", "Week", "Month", "Year")
                val pagerState = rememberPagerState(initialPage = 2) { tabs.size }
                val listStates = List(tabs.size) { rememberLazyListState() }
                PeriodsTabsScreen(
                    groupedPeriods = List(tabs.size) { emptyList() },
                    tabs = tabs,
                    pagerState = pagerState,
                    listStates = listStates,
                    isPlayServiceAvailable = false,
                    onHeaderClick = {},
                    onMapClick = { _, _ -> },
                    onSportClick = { _, _ -> },
                    onLongestWorkoutClick = { _, _, _ -> }
                )
            }
        }

        assertMinimumTouchTarget(
            composeTestRule.onNodeWithContentDescription(context.getString(BSportType.BIKE.stringResId)),
            "PeriodsTabsScreen Bike filter"
        )
        assertMinimumTouchTarget(
            composeTestRule.onNodeWithContentDescription(context.getString(BSportType.RUN.stringResId)),
            "PeriodsTabsScreen Run filter"
        )
        assertMinimumTouchTarget(
            composeTestRule.onNodeWithContentDescription(context.getString(BSportType.UNKNOWN.stringResId)),
            "PeriodsTabsScreen Other filter"
        )
    }

    @Tst("TST-UI-2809.2")
    @Test
    fun workoutFilterBottomSheet_dateClearIconButtonsMeet48dpTargets() {
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                WorkoutFilterBottomSheet(
                    criteria = WorkoutFilterCriteria(
                        startDateS = 1_767_225_600L, // 2026-01-01
                        endDateS = 1_796_515_200L    // 2026-12-06
                    ),
                    allWorkouts = emptyList(),
                    activeBSportType = null,
                    knownLocations = emptyList(),
                    onApplyCriteria = {},
                    onClearAll = {},
                    onDismissRequest = {}
                )
            }
        }

        assertMinimumTouchTarget(
            composeTestRule.onNodeWithTag("filter_date_from_clear"),
            "WorkoutFilterBottomSheet start date clear"
        )
        assertMinimumTouchTarget(
            composeTestRule.onNodeWithTag("filter_date_to_clear"),
            "WorkoutFilterBottomSheet end date clear"
        )
    }

    @Tst("TST-UI-2809.1", "TST-UI-2809.3")
    @Config(qualifiers = "de-rDE-w360dp-h840dp-xhdpi")
    @Test
    fun hrvThresholdSummaryCard_powerZoneDialogUsesLocalizedGermanAdjustmentAndCanonicalSurface() {
        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .testTag("hrv_root")
                ) {
                    HrvThresholdSummaryCard(
                        points = sampleHrvRampPoints(),
                        protocolType = HrvProtocolType.GUIDED_RAMP,
                        configuredFtp = 230,
                        configuredHrMax = 190,
                        onUpdatePowerThresholds = { _, _ -> }
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag("hrv_btn_update_power_zones").performScrollTo().assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()

        val expectedGermanAdjustment = context.getString(R.string.hrv_zone_comparison_adjustment_ramp)
        composeTestRule.onNodeWithText(expectedGermanAdjustment, substring = true).assertIsDisplayed()

        // Capture dialog screenshot for Rule 8.5 inspection
        val dialogBitmap = composeTestRule.onNode(isDialog()).captureToImage().asAndroidBitmap()
        saveScreenshot(dialogBitmap, "att10156_hrv_dialog_de_light.png")
    }

    @Tst("TST-UI-2809.3")
    @Test
    fun cropWorkoutScreen_usesRestrainedOutlinedDestructiveButtonNotSolidRedPill() {
        val mockRepo = mockk<WorkoutRepository>(relaxed = true)
        every { mockRepo.allWorkouts } returns MutableStateFlow(emptyList())
        every { mockRepo.getWorkoutDataDirect(99L) } returns null
        coEvery { mockRepo.getCropSamplePoints(99L) } returns listOf(
            CropSamplePoint(1, 0, "2026-12-06 08:00:00", 0, 0, 0.0, null, 500.0, 1),
            CropSamplePoint(2, 1, "2026-12-06 08:15:00", 900, 900, 5_000.0, null, 520.0, 1),
            CropSamplePoint(3, 2, "2026-12-06 08:30:00", 1800, 1800, 10_000.0, null, 540.0, 1)
        )
        val vm = CropWorkoutViewModel(
            application = context.applicationContext as Application,
            workoutId = 99L,
            repository = mockRepo
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                CropWorkoutScreen(
                    workoutId = 99L,
                    onDismiss = {},
                    viewModel = vm
                )
            }
        }

        composeTestRule.waitUntil(timeoutMillis = 15_000L) { !vm.uiState.value.isLoading }
        composeTestRule.waitForIdle()
        val cropBtn = composeTestRule.onNodeWithTag("crop_workout_action_button").assertIsDisplayed()
        val cropBitmap = cropBtn.captureToImage().asAndroidBitmap()
        val totalPixels = (cropBitmap.width * cropBitmap.height).coerceAtLeast(1)
        val redPixels = (0 until cropBitmap.height).sumOf { y ->
            (0 until cropBitmap.width).count { x -> isRedDestructivePixel(cropBitmap.getPixel(x, y)) }
        }
        val redRatio = redPixels.toDouble() / totalPixels.toDouble()
        assertTrue(
            "Crop OutlinedButton must render crisp red destructive label/border pixels, found $redPixels",
            redPixels >= 40
        )
        assertTrue(
            "Crop OutlinedButton must NOT be a solid red filled pill (redRatio=$redRatio must be < 0.35)",
            redRatio < 0.35
        )
        saveScreenshot(
            composeTestRule.onNode(isDialog()).captureToImage().asAndroidBitmap(),
            "att10156_crop_sheet_light.png"
        )
    }

    @Tst("TST-UI-2809.3")
    @Config(qualifiers = "w1140dp-h900dp-xhdpi")
    @Test
    fun captureRule85Evidence_lightDarkAmoledSwimAndTouchTargets() {
        composeTestRule.setContent {
            Row(
                modifier = Modifier
                    .width(1116.dp)
                    .padding(12.dp)
                    .testTag("light_dark_amoled_gallery"),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ThemePreviewColumn(label = "Light", darkTheme = false, amoledTheme = false, modifier = Modifier.weight(1f))
                ThemePreviewColumn(label = "Dark", darkTheme = true, amoledTheme = false, modifier = Modifier.weight(1f))
                ThemePreviewColumn(label = "AMOLED", darkTheme = true, amoledTheme = true, modifier = Modifier.weight(1f))
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("light_dark_amoled_gallery").assertIsDisplayed()
        composeTestRule.onNodeWithText("Light").assertIsDisplayed()
        composeTestRule.onNodeWithText("Dark").assertIsDisplayed()
        composeTestRule.onNodeWithText("AMOLED").assertIsDisplayed()

        val bitmap = composeTestRule.onNodeWithTag("light_dark_amoled_gallery").captureToImage().asAndroidBitmap()
        assertTrue("Gallery bitmap width must be > 100px", bitmap.width > 100)
        assertTrue("Gallery bitmap height must be > 100px", bitmap.height > 100)
        val outFile = saveScreenshot(bitmap, "att10156_swim_touch_targets_light_dark_amoled.png")
        assertTrue("Gallery screenshot must exist and be non-empty", outFile.exists() && outFile.length() > 1000L)
    }

    @Tst("TST-UI-2809.3")
    @Config(qualifiers = "de-rDE-w360dp-h840dp-xhdpi")
    @Test
    fun captureRule85Evidence_stressLocaleDe130Percent360dp() {
        composeTestRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(baseDensity.density, fontScale = 1.3f)) {
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(
                        color = MaterialTheme.colorScheme.background,
                        modifier = Modifier
                            .width(360.dp)
                            .testTag("stress_de_130")
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = "DE Stress (130% @ 360dp)",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold
                            )
                            SwimWorkoutAdjustCard(
                                workoutId = 1L,
                                currentPoolLengthM = 25.0,
                                currentLengthCount = 40,
                                onAdjust = { _, _ -> true }
                            )
                            LapSplitVisualizerCard(
                                splitData = sampleLapSplitData(),
                                onSplitLapClick = {},
                                onMoveBoundaryClick = {}
                            )
                            StandaloneRaceCard(
                                item = sampleStandaloneRace(),
                                onEdit = {},
                                onDelete = {}
                            )
                        }
                    }
                }
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("stress_de_130").assertIsDisplayed()
        composeTestRule.onNodeWithText("DE Stress (130% @ 360dp)").assertIsDisplayed()

        val bitmap = composeTestRule.onNodeWithTag("stress_de_130").captureToImage().asAndroidBitmap()
        assertTrue("Stress DE bitmap width must be > 100px", bitmap.width > 100)
        assertTrue("Stress DE bitmap height must be > 100px", bitmap.height > 100)
        val outFile = saveScreenshot(bitmap, "att10156_stress_de_130_360dp.png")
        assertTrue("Stress DE screenshot must exist and be non-empty", outFile.exists() && outFile.length() > 1000L)
    }

    @Composable
    private fun ThemePreviewColumn(
        label: String,
        darkTheme: Boolean,
        amoledTheme: Boolean,
        modifier: Modifier = Modifier
    ) {
        ATrainingTrackerTheme(darkTheme = darkTheme, amoled = amoledTheme) {
            Surface(
                color = MaterialTheme.colorScheme.background,
                modifier = modifier
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    SwimWorkoutAdjustCard(
                        workoutId = 1L,
                        currentPoolLengthM = 25.0,
                        currentLengthCount = 40,
                        onAdjust = { _, _ -> true }
                    )
                    LapSplitVisualizerCard(
                        splitData = sampleLapSplitData(),
                        onSplitLapClick = {},
                        onMoveBoundaryClick = {}
                    )
                    CardioPowerDynamicsCard(
                        record = sampleCardioPowerRecord(),
                        onInfoClick = {}
                    )
                }
            }
        }
    }
}
