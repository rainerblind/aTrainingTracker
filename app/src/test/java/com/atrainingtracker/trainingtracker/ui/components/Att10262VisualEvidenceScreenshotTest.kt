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

package com.atrainingtracker.trainingtracker.ui.components

import android.app.Application
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.testing.GoldenScreenshotOutput
import com.atrainingtracker.trainingtracker.physiology.MmpDensityGrid
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.common.filters.RemovableFilterChip
import com.atrainingtracker.trainingtracker.ui.components.stats.RichStatsSheetContent
import com.atrainingtracker.trainingtracker.ui.components.stats.StatsData
import com.atrainingtracker.trainingtracker.ui.components.workoutheader.WorkoutHeader
import com.atrainingtracker.trainingtracker.ui.components.workoutheader.WorkoutHeaderData
import com.atrainingtracker.trainingtracker.domain.laps.LapData
import com.atrainingtracker.trainingtracker.ui.components.workoutlaps.LapEditFormControls
import com.atrainingtracker.trainingtracker.ui.components.workoutlaps.LapPreviewCard
import com.atrainingtracker.trainingtracker.ui.dialogs.PowerHrDynamicsInfoContent
import com.atrainingtracker.trainingtracker.ui.navigation.AppNavigationDrawer
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Populated `en` + stress-locale `de` visual evidence screenshot suite for ATT-10262 (Rule 8.5,
 * `REQ-UI-2828`, `TST-UI-2828.4`). Writes to `app/build/outputs/test-screenshots/` by default,
 * and updates `docs/engineering/walkthroughs/img/ATT-10262_*.png` when `-DupdateGoldenScreenshots=true`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "en-rUS-w720dp-h1280dp-mdpi")
class Att10262VisualEvidenceScreenshotTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun sampleDensityGrid(): MmpDensityGrid = MmpDensityGrid(
        durationsSec = listOf(1, 5, 15, 30, 60, 180, 300, 600, 1200, 1800),
        powerBinEdgesW = listOf(0.0, 100.0, 200.0, 300.0, 400.0, 500.0, 600.0),
        normalizedIntensity = listOf(
            floatArrayOf(0.15f, 0.35f, 0.65f, 0.90f, 0.75f, 0.40f),
            floatArrayOf(0.15f, 0.40f, 0.75f, 0.95f, 0.60f, 0.25f),
            floatArrayOf(0.20f, 0.50f, 0.85f, 0.85f, 0.40f, 0.10f),
            floatArrayOf(0.25f, 0.60f, 0.90f, 0.70f, 0.25f, 0.05f),
            floatArrayOf(0.30f, 0.70f, 0.92f, 0.50f, 0.12f, 0.0f),
            floatArrayOf(0.35f, 0.82f, 0.80f, 0.30f, 0.05f, 0.0f),
            floatArrayOf(0.40f, 0.88f, 0.65f, 0.18f, 0.0f, 0.0f),
            floatArrayOf(0.45f, 0.90f, 0.50f, 0.08f, 0.0f, 0.0f),
            floatArrayOf(0.50f, 0.85f, 0.35f, 0.0f, 0.0f, 0.0f),
            floatArrayOf(0.55f, 0.78f, 0.25f, 0.0f, 0.0f, 0.0f)
        ),
        maxWatts = listOf(560.0, 510.0, 460.0, 415.0, 370.0, 330.0, 305.0, 285.0, 270.0, 260.0),
        medianWatts = listOf(380.0, 345.0, 310.0, 285.0, 260.0, 235.0, 222.0, 210.0, 200.0, 195.0),
        isAvailable = true
    )

    private fun sampleHeaderData(): WorkoutHeaderData = WorkoutHeaderData(
        workoutName = "Feldberg Tempo Climb & Interval Session",
        formattedDate = "Mon, Dec 28",
        formattedTime = "07:45",
        sportName = "Road Cycling",
        bSportType = BSportType.BIKE,
        finished = true,
        startTimeS = 1_766_904_300L,
        equipmentName = "Specialized Tarmac SL7",
        commute = false,
        trainer = false,
        uploadToStrava = 1,
        stravaSportName = "Ride",
        clusterId = 42L,
        clusterName = "Taunus Ridge Loop",
        race = true,
        epic = true,
        startLocationName = "Oberursel",
        endLocationName = "Grosser Feldberg"
    )

    private fun sampleLap(): LapData = LapData(
        id = 11L,
        workoutId = 7L,
        lapNr = 2L,
        timeTotalS = 745,
        distanceTotalM = 4850.0,
        speedAverageMps = 6.51,
        name = "Threshold Climb",
        description = "Steady Z4 seated cadence at 88 rpm"
    )

    @Test
    @Tst("TST-UI-2828.4")
    fun captureMmpDensityHeatmap_lightAndDarkWithCanonicalZones() {
        val grid = sampleDensityGrid()
        composeTestRule.setContent {
            Column(
                modifier = Modifier
                    .width(700.dp)
                    .background(Color(0xFFEAEAEA))
                    .padding(16.dp)
                    .testTag("att10262_mmp_heatmap"),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    MmpHeatmapPreviewCard(
                        title = "MMP Density Heatmap — Light",
                        grid = grid,
                        darkTheme = false,
                        modifier = Modifier.weight(1f)
                    )
                    MmpHeatmapPreviewCard(
                        title = "MMP Density Heatmap — Dark",
                        grid = grid,
                        darkTheme = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                CanonicalZonePaletteStrip()
            }
        }
        composeTestRule.waitForIdle()
        saveCapture("att10262_mmp_heatmap", "docs/engineering/walkthroughs/img/ATT-10262_mmp_heatmap_light_dark.png")
    }

    @Test
    @Tst("TST-UI-2828.4")
    @Config(qualifiers = "en-rUS-w720dp-h1280dp-mdpi")
    fun captureWorkoutHeaderAndLapControls_en() {
        renderWorkoutHeaderAndLapControls("EN — WorkoutHeader, LapEditFormControls & LapPreviewCard")
        saveCapture("att10262_header_laps", "docs/engineering/walkthroughs/img/ATT-10262_header_laps_en.png")
    }

    @Test
    @Tst("TST-UI-2828.4")
    @Config(qualifiers = "de-rDE-w720dp-h1280dp-mdpi")
    fun captureWorkoutHeaderAndLapControls_de() {
        renderWorkoutHeaderAndLapControls("DE — WorkoutHeader, LapEditFormControls & LapPreviewCard")
        saveCapture("att10262_header_laps", "docs/engineering/walkthroughs/img/ATT-10262_header_laps_de.png")
    }

    @Test
    @Tst("TST-UI-2828.4")
    @Config(qualifiers = "en-rUS-w720dp-h1280dp-mdpi")
    fun captureNavigationDrawer_en() {
        renderDrawerAndDialogs("EN — AppNavigationDrawer")
        saveCapture("att10262_drawer", "docs/engineering/walkthroughs/img/ATT-10262_drawer_en.png")
    }

    @Test
    @Tst("TST-UI-2828.4")
    @Config(qualifiers = "de-rDE-w720dp-h1280dp-mdpi")
    fun captureNavigationDrawerAndSheets_de() {
        renderDrawerAndDialogs("DE — AppNavigationDrawer, RichStatsSheet & PowerHrDynamicsInfo")
        saveCapture("att10262_drawer", "docs/engineering/walkthroughs/img/ATT-10262_drawer_sheets_de.png")
    }

    private fun renderWorkoutHeaderAndLapControls(banner: String) {
        val headerData = sampleHeaderData()
        val lap = sampleLap()
        composeTestRule.setContent {
            Column(
                modifier = Modifier
                    .width(700.dp)
                    .background(Color(0xFFEAEAEA))
                    .padding(14.dp)
                    .testTag("att10262_header_laps"),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(text = banner, fontWeight = FontWeight.Bold, color = Color.Black)
                ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                    Surface(shape = RoundedCornerShape(12.dp), tonalElevation = 2.dp) {
                        WorkoutHeader(
                            data = headerData,
                            onExport = {},
                            onSaveAsRoute = {},
                            onDeleteRequest = {},
                            onEditWorkout = {},
                            onShareWorkout = {},
                            onOpenTabsConfig = {},
                            onChangeCluster = {}
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                        Surface(
                            modifier = Modifier.weight(1.35f),
                            shape = RoundedCornerShape(12.dp),
                            tonalElevation = 2.dp
                        ) {
                            Box(modifier = Modifier.padding(12.dp)) {
                                LapEditFormControls(
                                    currentLap = lap,
                                    currentIndex = 1,
                                    totalLaps = 4,
                                    isRunningSport = false,
                                    nameText = lap.name.orEmpty(),
                                    descriptionText = lap.description.orEmpty(),
                                    onNameChange = {},
                                    onDescriptionChange = {},
                                    onCancel = {},
                                    onSave = {},
                                    onPreviousLap = {},
                                    onNextLap = {},
                                    onMoveBoundaryClick = {},
                                    onDeleteLapRequest = {}
                                )
                            }
                        }
                    }
                    ATrainingTrackerTheme(darkTheme = true, setWindowColors = false) {
                        Surface(
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            tonalElevation = 2.dp
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                LapPreviewCard(
                                    title = "Lap 2 (Bike)",
                                    lap = lap,
                                    bSportType = BSportType.BIKE,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                LapPreviewCard(
                                    title = "Lap 3 (Run)",
                                    lap = lap.copy(lapNr = 3L, speedAverageMps = 3.55),
                                    bSportType = BSportType.RUN,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                HorizontalDivider()
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    RemovableFilterChip(label = "Road Cycling", onRemove = {})
                                    RemovableFilterChip(label = "> 40 km", onRemove = {})
                                }
                            }
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
    }

    private fun renderDrawerAndDialogs(banner: String) {
        val stats = listOf(
            StatsData(
                primaryTitle = "Road Cycling",
                secondaryTitle = "2026",
                totalWorkouts = 84,
                totalDistanceWithUnits = "4.820 km",
                timeWithUnits = "168:45:00",
                totalAscentWithUnits = "58.400 m"
            )
        )
        composeTestRule.setContent {
            Column(
                modifier = Modifier
                    .width(700.dp)
                    .background(Color(0xFFEAEAEA))
                    .padding(14.dp)
                    .testTag("att10262_drawer"),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(text = banner, fontWeight = FontWeight.Bold, color = Color.Black)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .height(860.dp),
                            shape = RoundedCornerShape(12.dp),
                            tonalElevation = 2.dp
                        ) {
                            AppNavigationDrawer(
                                selectedItemId = R.id.drawer_workouts,
                                startTrackingTitleRes = R.string.tab_start,
                                onItemSelected = {}
                            )
                        }
                    }
                    ATrainingTrackerTheme(darkTheme = true, setWindowColors = false) {
                        Surface(
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            tonalElevation = 2.dp
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(modifier = Modifier.height(170.dp)) {
                                    RichStatsSheetContent(
                                        periodStats = stats,
                                        onStatsClick = {},
                                        onDismiss = {}
                                    )
                                }
                                HorizontalDivider()
                                PowerHrDynamicsInfoContent()
                            }
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
    }

    private fun saveCapture(tag: String, trackedRelativePath: String) {
        val bitmap = composeTestRule.onNodeWithTag(tag).captureToImage().asAndroidBitmap()
        val outFile = GoldenScreenshotOutput.saveBitmapPng(
            bitmap = bitmap,
            trackedRelativePath = trackedRelativePath
        )
        assertTrue("Screenshot must exist at ${outFile.absolutePath}", outFile.exists())
        assertTrue("Screenshot must be non-empty", outFile.length() > 0L)
    }
}

@Composable
private fun MmpHeatmapPreviewCard(
    title: String,
    grid: MmpDensityGrid,
    darkTheme: Boolean,
    modifier: Modifier = Modifier
) {
    ATrainingTrackerTheme(darkTheme = darkTheme, setWindowColors = false) {
        Surface(
            modifier = modifier,
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(8.dp))
                val heatmap = rememberMmpDensityHeatmapBitmap(
                    grid = grid,
                    minDurationSec = 1,
                    maxDurationSec = 1800,
                    yAxisMaxWatts = 600.0,
                    isDarkTheme = darkTheme,
                    dispatcher = Dispatchers.Unconfined
                )
                val drawCache = rememberMmpHeatmapDrawCache()
                val cursorColor = MaterialTheme.colorScheme.onSurface
                val surfaceColor = MaterialTheme.colorScheme.surface
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(170.dp)
                ) {
                    drawMmpDensityHeatmap(heatmap, 8f, 8f, size.width - 16f, size.height - 16f)
                    drawMmpMedianCurve(
                        grid = grid,
                        minDurationSec = 1,
                        maxDurationSec = 1800,
                        yAxisMaxWatts = 600.0,
                        plotLeft = 8f,
                        plotTop = 8f,
                        plotWidth = size.width - 16f,
                        plotHeight = size.height - 16f,
                        isDarkTheme = darkTheme,
                        drawCache = drawCache
                    )
                    drawMmpScrubOverlay(
                        scrubDurationSec = 300,
                        maxWatts = 305.0,
                        medianWatts = 222.0,
                        minDurationSec = 1,
                        maxDurationSec = 1800,
                        yAxisMaxWatts = 600.0,
                        plotLeft = 8f,
                        plotTop = 8f,
                        plotWidth = size.width - 16f,
                        plotHeight = size.height - 16f,
                        cursorColor = cursorColor,
                        maxDotColor = TTColor.Zone4,
                        medianDotColor = TTColor.Zone2,
                        surfaceColor = surfaceColor
                    )
                }
            }
        }
    }
}

@Composable
private fun CanonicalZonePaletteStrip() {
    val zones = listOf(
        "Z1" to TTColor.Zone1,
        "Z2" to TTColor.Zone2,
        "Z3" to TTColor.Zone3,
        "Z4" to TTColor.Zone4,
        "Z5" to TTColor.Zone5,
        "Z6" to TTColor.Zone6
    )
    ATrainingTrackerTheme(darkTheme = false, setWindowColors = false) {
        Surface(shape = RoundedCornerShape(10.dp), tonalElevation = 1.dp) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Canonical Zones:",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold
                )
                zones.forEach { (label, color) ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(14.dp)
                                .background(color, RoundedCornerShape(3.dp))
                        )
                        Text(text = label, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}
