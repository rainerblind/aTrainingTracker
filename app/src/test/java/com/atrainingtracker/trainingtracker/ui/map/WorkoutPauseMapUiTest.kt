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

package com.atrainingtracker.trainingtracker.ui.map

import android.app.Application
import android.content.ComponentCallbacks2
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.domain.pauses.WorkoutPause
import com.atrainingtracker.trainingtracker.domain.pauses.WorkoutPauseSource
import com.atrainingtracker.trainingtracker.domain.pauses.WorkoutPauseType
import com.atrainingtracker.trainingtracker.repositories.WorkoutPauseRepository
import com.atrainingtracker.trainingtracker.repositories.WorkoutPauseStore
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.FullScreenWorkoutMapContent
import com.atrainingtracker.trainingtracker.ui.aftermath.FullScreenWorkoutMapTestTags
import com.atrainingtracker.trainingtracker.ui.aftermath.TrackLayersMenuButton
import com.atrainingtracker.trainingtracker.ui.aftermath.TrackOnMapScreen
import com.atrainingtracker.trainingtracker.ui.aftermath.TrackOnMapTestTags
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailSectionType
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailTabConfig
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutDetailTabPreset
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutMutationEvent
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.google.android.gms.maps.model.LatLng
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
 * Behavioral Compose UI & Rule 8.5 screenshot verification suite for Workout Detail pause pills,
 * tap callout card, inline/fullscreen layer toggles, and memory-trim cache eviction
 * (`TST-WKO-042.4`, `ATT-9895`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w1140dp-h520dp-xhdpi")
class WorkoutPauseMapUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val autoPause = WorkoutPause(
        id = 1L,
        workoutId = 42L,
        pauseType = WorkoutPauseType.AUTO,
        startTimeMs = 1_700_000_000_000L,
        endTimeMs = 1_700_000_045_000L,
        durationSec = 45L,
        latitude = 48.7758,
        longitude = 9.1829,
        distanceM = 4_250.0,
        source = WorkoutPauseSource.EXPLICIT
    )

    private val manualPause = WorkoutPause(
        id = 2L,
        workoutId = 42L,
        pauseType = WorkoutPauseType.MANUAL,
        startTimeMs = 1_700_001_200_000L,
        endTimeMs = 1_700_001_392_000L,
        durationSec = 192L,
        latitude = 48.7810,
        longitude = 9.1900,
        distanceM = 12_800.0,
        source = WorkoutPauseSource.EXPLICIT
    )

    private val unknownPause = WorkoutPause(
        id = -1L,
        workoutId = 42L,
        pauseType = WorkoutPauseType.UNKNOWN,
        startTimeMs = 1_700_002_000_000L,
        endTimeMs = 1_700_002_120_000L,
        durationSec = 120L,
        latitude = 48.7850,
        longitude = 9.1950,
        distanceM = null,
        source = WorkoutPauseSource.RETROACTIVE_SAMPLES
    )

    @Test
    fun testInlineLayersMenu_hidesTechnicalTracksWhenShowTechnicalTracksFalse_TST_WKO_042_4() {
        var showPauses by mutableStateOf(true)
        var toggleCount = 0

        composeRule.setContent {
            ATrainingTrackerTheme {
                CompositionLocalProvider(LocalInspectionMode provides true) {
                    TrackLayersMenuButton(
                        availableTrackTypes = setOf(TrackType.BEST, TrackType.GPS, TrackType.FUSED),
                        enabledTrackTypes = setOf(TrackType.BEST),
                        onToggleTrackType = {},
                        showTechnicalTracks = false,
                        hasMappablePauses = true,
                        showPauses = showPauses,
                        onTogglePauses = {
                            toggleCount++
                            showPauses = !showPauses
                        }
                    )
                }
            }
        }

        composeRule.onNodeWithTag(TrackOnMapTestTags.LAYERS_BUTTON).assertIsDisplayed().performClick()
        composeRule.onNodeWithTag(WorkoutPauseMapTestTags.INLINE_LAYER_ITEM).assertIsDisplayed().performClick()
        assertEquals(1, toggleCount)
        assertFalse(showPauses)
        // Debug technical tracks MUST NOT leak to normal users when showTechnicalTracks == false
        composeRule.onNodeWithTag(TrackOnMapTestTags.layerMenuItem(TrackType.GPS)).assertDoesNotExist()
        composeRule.onNodeWithTag(TrackOnMapTestTags.layerMenuItem(TrackType.FUSED)).assertDoesNotExist()
    }

    @Test
    fun testFullscreenWorkoutMap_showsLayersForPausesAndDismissesCalloutOnToggleOff_TST_WKO_042_4() {
        var showPauses by mutableStateOf(true)

        composeRule.setContent {
            ATrainingTrackerTheme {
                FullScreenWorkoutMapContent(
                    bSportType = BSportType.BIKE,
                    tracks = emptyList(),
                    availableTrackTypes = setOf(TrackType.BEST),
                    enabledTrackTypes = setOf(TrackType.BEST),
                    onToggleTrackType = {},
                    showTechnicalTracks = false,
                    segments = emptyList(),
                    routes = emptyList(),
                    markers = emptyList(),
                    lapSegment = emptyList(),
                    onClose = {},
                    pauses = listOf(autoPause, manualPause),
                    showPauses = showPauses,
                    onTogglePauses = { showPauses = !showPauses },
                    initialSelectedPause = autoPause,
                    mapSlot = { mod, _, _, _ -> Box(mod.fillMaxSize()) }
                )
            }
        }

        // Layers button appears even with 0 optional technical tracks because mappable pauses exist
        composeRule.onNodeWithTag(FullScreenWorkoutMapTestTags.LAYERS_BUTTON).assertIsDisplayed()
        composeRule.onNodeWithTag(WorkoutPauseMapTestTags.CALLOUT_CARD).assertIsDisplayed()
        composeRule.onNodeWithText("Auto-pause").assertIsDisplayed()
        composeRule.onNodeWithText("45s").assertIsDisplayed()

        // Open Layers sheet and toggle Pauses off -> callout immediately dismisses
        composeRule.onNodeWithTag(FullScreenWorkoutMapTestTags.LAYERS_BUTTON).performClick()
        composeRule.onNodeWithTag(WorkoutPauseMapTestTags.FULLSCREEN_LAYER_ROW).assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertFalse(showPauses)
        composeRule.onNodeWithTag(WorkoutPauseMapTestTags.CALLOUT_CARD).assertDoesNotExist()
    }

    @Test
    fun testPauseCalloutCard_rendersDistinctTypesAndInvokesCloseCallback_TST_WKO_042_4() {
        var dismissed = false
        composeRule.setContent {
            ATrainingTrackerTheme {
                WorkoutPauseCalloutCard(
                    pause = manualPause,
                    onDismiss = { dismissed = true }
                )
            }
        }

        composeRule.onNodeWithTag(WorkoutPauseMapTestTags.CALLOUT_CARD).assertIsDisplayed()
        composeRule.onNodeWithText("Manual pause").assertIsDisplayed()
        composeRule.onNodeWithText("3:12").assertIsDisplayed()
        composeRule.onNodeWithTag(WorkoutPauseMapTestTags.CALLOUT_CLOSE_BUTTON).performClick()
        assertTrue(dismissed)
    }

    @Test
    fun testPillBitmapRenderer_andMemoryTrimEviction_TST_WKO_042_4() {
        val autoBmp = WorkoutPausePillIconCache.renderPillBitmap(2f, WorkoutPauseType.AUTO, "45s", false, false)
        val manualBmp = WorkoutPausePillIconCache.renderPillBitmap(2f, WorkoutPauseType.MANUAL, "3:12", true, true)
        val unknownBmp = WorkoutPausePillIconCache.renderPillBitmap(2f, WorkoutPauseType.UNKNOWN, "2:00", false, false)

        assertTrue(autoBmp.width > 0 && autoBmp.height > 0)
        assertTrue(manualBmp.width > autoBmp.width)
        assertTrue(unknownBmp.width > 0 && unknownBmp.height > 0)

        assertTrue(MapMemoryTrimHelper.trimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN))
        assertEquals(0, WorkoutPausePillIconCache.size())
        MapMemoryTrimHelper.onLowMemory()
        assertEquals(0, WorkoutPausePillIconCache.size())
    }

    @Test
    @Tst("TST-WKO-042.4")
    fun testCapturePauseCalloutThemesScreenshot_lightDarkAmoled_TST_WKO_042_4() {
        composeRule.setContent {
            Row(
                modifier = Modifier
                    .testTag("pause_themes_gallery")
                    .padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                listOf(
                    Triple("Light", false, false),
                    Triple("Dark", true, false),
                    Triple("AMOLED", true, true)
                ).forEach { (label, dark, amoled) ->
                    ATrainingTrackerTheme(darkTheme = dark, amoled = amoled) {
                        Surface(
                            modifier = Modifier.width(340.dp),
                            color = MaterialTheme.colorScheme.background
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(text = label, style = MaterialTheme.typography.titleSmall)
                                WorkoutPauseCalloutCard(pause = autoPause, onDismiss = {})
                                WorkoutPauseCalloutCard(pause = manualPause, onDismiss = {})
                                WorkoutPauseCalloutCard(pause = unknownPause, onDismiss = {})
                            }
                        }
                    }
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("pause_themes_gallery").assertIsDisplayed()
        composeRule.onNodeWithText("Light").assertIsDisplayed()
        composeRule.onNodeWithText("Dark").assertIsDisplayed()
        composeRule.onNodeWithText("AMOLED").assertIsDisplayed()
        assertEquals(
            "All 3 theme columns must display the manual pause 3:12 callout card",
            3,
            composeRule.onAllNodesWithText("3:12").fetchSemanticsNodes().size
        )
        saveNodeScreenshot("pause_themes_gallery", "ATT-9895_pause_callout_themes.png")
    }

    @Test
    @Config(sdk = [34], qualifiers = "de-rDE-w360dp-h480dp-xhdpi")
    fun testCapturePauseCalloutGerman360dp_TST_WKO_042_4() {
        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = true) {
                Surface(
                    modifier = Modifier
                        .width(360.dp)
                        .testTag("pause_de_360dp"),
                    color = MaterialTheme.colorScheme.background
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        WorkoutPauseCalloutCard(pause = autoPause, onDismiss = {})
                        WorkoutPauseCalloutCard(pause = manualPause, onDismiss = {})
                        WorkoutPauseCalloutCard(pause = unknownPause, onDismiss = {})
                    }
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Manuelle Pause").assertIsDisplayed()
        saveNodeScreenshot("pause_de_360dp", "ATT-9895_pause_callout_de_360dp.png")
    }

    @Test
    @Config(sdk = [34], qualifiers = "pl-rPL-w360dp-h480dp-xhdpi")
    fun testCapturePauseCalloutPolish360dp_TST_WKO_042_4() {
        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface(
                    modifier = Modifier
                        .width(360.dp)
                        .testTag("pause_pl_360dp"),
                    color = MaterialTheme.colorScheme.background
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        WorkoutPauseCalloutCard(pause = autoPause, onDismiss = {})
                        WorkoutPauseCalloutCard(pause = manualPause, onDismiss = {})
                        WorkoutPauseCalloutCard(pause = unknownPause, onDismiss = {})
                    }
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Pauza ręczna").assertIsDisplayed()
        saveNodeScreenshot("pause_pl_360dp", "ATT-9895_pause_callout_pl_360dp.png")
    }

    @Test
    fun testRememberWorkoutDetailPauses_reloadsOnCropSignatureAndMutationEvent_TST_WKO_042_4() {
        var currentPauses = listOf(autoPause, manualPause)
        val mockStore = mockk<WorkoutPauseStore>()
        every { mockStore.getClosedPausesForWorkout(42L) } answers { currentPauses }
        val fakeRepo = WorkoutPauseRepository(mockStore, { emptyList() }, Dispatchers.Main.immediate)
        WorkoutPauseRepository.setInstanceForTesting(fakeRepo)

        val events = MutableSharedFlow<WorkoutMutationEvent>(extraBufferCapacity = 4)
        var cropSig by mutableStateOf("1000:1800:1500:10000.0")
        try {
            composeRule.setContent {
                val loaded = rememberWorkoutDetailPauses(42L, cropSig, overridePauses = null, mutationEvents = events)
                Text("pauses=${loaded.size}")
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithText("pauses=2").assertIsDisplayed()

            // In-place workout crop updates WorkoutData dimensions -> immediate reload
            currentPauses = listOf(manualPause)
            cropSig = "1000:1200:1000:7500.0"
            composeRule.waitForIdle()
            composeRule.onNodeWithText("pauses=1").assertIsDisplayed()

            // Mutation event for workoutId=42L also triggers reload
            currentPauses = emptyList()
            assertTrue(events.tryEmit(WorkoutMutationEvent.Finalized(42L)))
            composeRule.waitForIdle()
            composeRule.onNodeWithText("pauses=0").assertIsDisplayed()
        } finally {
            WorkoutPauseRepository.setInstanceForTesting(null)
        }
    }

    @Test
    fun testTrackOnMapScreen_hidesLayersButtonDuringAutoShareSnapshot_TST_WKO_042_4() {
        var autoShare by mutableStateOf(true)
        val mapOnlyTab = listOf(
            WorkoutDetailTabConfig(
                id = "map",
                preset = WorkoutDetailTabPreset.MAP_AND_GRAPHS,
                customTitle = "Map",
                sections = listOf(WorkoutDetailSectionType.MAP)
            )
        )
        val sampleTrack = listOf(
            MapTrack(
                id = 1L,
                type = TrackType.BEST,
                bSportType = BSportType.BIKE,
                path = listOf(
                    PathPoint(distance = 0.0, latLng = LatLng(48.7758, 9.1829), altitude = 250.0),
                    PathPoint(distance = 500.0, latLng = LatLng(48.7810, 9.1900), altitude = 260.0)
                )
            )
        )
        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                CompositionLocalProvider(LocalInspectionMode provides true) {
                    TrackOnMapScreen(
                        workoutData = sampleWorkoutForSnapshot(),
                        tracks = sampleTrack,
                        tabsConfig = mapOnlyTab,
                        pauses = listOf(autoPause),
                        initialAutoShareSnapshot = autoShare
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(TrackOnMapTestTags.LAYERS_BUTTON).assertDoesNotExist()
        composeRule.onNodeWithTag(TrackOnMapTestTags.EXPAND_FULLSCREEN_BUTTON).assertDoesNotExist()

        autoShare = false
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(TrackOnMapTestTags.LAYERS_BUTTON).assertIsDisplayed()
    }

    private fun sampleWorkoutForSnapshot(): WorkoutData = WorkoutData(
        id = 42L,
        finished = true,
        fileBaseName = "att9895_snapshot",
        workoutName = "Snapshot Ride",
        sportId = 1L,
        sportName = "Bike",
        bSportType = BSportType.BIKE,
        startTimeS = 1_700_000_000L,
        formattedDate = "2026-11-30",
        formattedTime = "06:30",
        localDateTime = LocalDateTime.of(2026, 11, 30, 6, 30),
        equipmentName = null,
        equipmentId = -1L,
        commute = false,
        trainer = false,
        mapPolyline = "",
        encodedAltitudes = "",
        encodedDistances = "",
        uploadToStrava = 0,
        totalDistance = 12_000.0,
        maxDisplacement = 4_000.0,
        activeTimeSec = 1_500L,
        totalTimeSec = 1_800L,
        avgSpeedMps = 8.0,
        ascentMeters = 100L,
        descentMeters = 100L,
        minAltitude = 250.0,
        maxAltitude = 350.0,
        description = null,
        goal = null,
        method = null,
        stravaSportName = "Ride"
    )

    private fun saveNodeScreenshot(tag: String, fileName: String) {
        val outDir = File("docs/engineering/walkthroughs/img").let {
            if (it.parentFile?.parentFile?.exists() == true) it else File("../docs/engineering/walkthroughs/img")
        }
        outDir.mkdirs()
        val outFile = File(outDir, fileName)
        val bitmap = composeRule.onNodeWithTag(tag).captureToImage().asAndroidBitmap()
        assertTrue("Screenshot bitmap width must be > 100px", bitmap.width > 100)
        assertTrue("Screenshot bitmap height must be > 100px", bitmap.height > 100)
        FileOutputStream(outFile).use { stream ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
        }
        assertTrue("Screenshot must exist and be non-empty: ${outFile.path}", outFile.exists() && outFile.length() > 0L)
    }
}
