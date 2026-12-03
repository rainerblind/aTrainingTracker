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
import android.graphics.Canvas
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.climbs.Climb
import com.atrainingtracker.trainingtracker.database.WorkoutPhotoEntry
import com.atrainingtracker.trainingtracker.domain.pauses.WorkoutPause
import com.atrainingtracker.trainingtracker.repositories.KnownLocationItem
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.photos.WorkoutPhotoPreviewBottomSheet
import com.atrainingtracker.trainingtracker.ui.map.LocationMarker
import com.atrainingtracker.trainingtracker.ui.map.MapCluster
import com.atrainingtracker.trainingtracker.ui.map.MapContentScope
import com.atrainingtracker.trainingtracker.ui.map.MapRoute
import com.atrainingtracker.trainingtracker.ui.map.MapSegment
import com.atrainingtracker.trainingtracker.ui.map.MapTrack
import com.atrainingtracker.trainingtracker.ui.map.MapViewportBounds
import com.atrainingtracker.trainingtracker.ui.map.MappablePath
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.ui.map.ThermalColorLut
import com.atrainingtracker.trainingtracker.ui.map.TrackType
import com.atrainingtracker.trainingtracker.ui.map.WorkoutPhotoMapTestTags
import com.atrainingtracker.trainingtracker.ui.map.WorkoutPhotoMarkerGroup
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.google.android.gms.maps.model.LatLng
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
 * Behavioral Robolectric Compose UI tests for Full-Screen Workout map photo thumbnail markers,
 * `PHOTOS` layer toggle in `WorkoutMapLayersSheet`, legacy `isPhotoPin` filtering, multi-photo
 * stepping in `WorkoutPhotoPreviewBottomSheet`, and German stress-locale rendering
 * (`REQ-MAP-079`, `TST-MAP-079.4`, `TST-MAP-079.5`, `ATT-9905`).
 */
// Linked test specs: TST-MAP-079, TST-MAP-079.4, TST-MAP-079.5
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
class WorkoutPhotoMapUiTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class RecordingMapContentScope : MapContentScope {
        val capturedMarkers = mutableListOf<LocationMarker>()
        var capturedPhotoGroups: List<WorkoutPhotoMarkerGroup> = emptyList()
        var capturedPhotoClick: ((WorkoutPhotoMarkerGroup) -> Unit)? = null

        override fun path(path: MappablePath, alpha: Float, onPathClick: (Long) -> Unit) {}
        override fun tracks(tracks: List<MapTrack>) {}
        override fun segments(segments: List<MapSegment>, activeLiveSegmentIds: Set<Long>, onSegmentClick: (Long) -> Unit) {}
        override fun routes(routes: List<MapRoute>, onRouteClick: (Long) -> Unit) {}
        override fun clusters(clusters: List<MapCluster>, onClusterClick: (Long) -> Unit) {}
        override fun contextualPaths(paths: List<MappablePath>, sameSportAlpha: Float, otherSportAlpha: Float) {}
        override fun markers(markers: List<LocationMarker>) { capturedMarkers.addAll(markers) }
        override fun workoutPauses(pauses: List<WorkoutPause>, selectedPauseId: Long?, onPauseClick: (WorkoutPause) -> Unit) {}
        override fun workoutPhotos(photoGroups: List<WorkoutPhotoMarkerGroup>, onPhotoGroupClick: (WorkoutPhotoMarkerGroup) -> Unit) {
            capturedPhotoGroups = photoGroups
            capturedPhotoClick = onPhotoGroupClick
        }
        override fun liveTrack(path: List<LatLng>) {}
        override fun knownLocations(locations: List<KnownLocationItem>, onLocationClick: (Long) -> Unit) {}
        override fun lapHighlight(path: List<LatLng>, color: androidx.compose.ui.graphics.Color?) {}
        override fun climbs(climbs: List<Climb>, onClimbClick: ((Long) -> Unit)?) {}
        override fun heatmap(
            allPaths: List<List<LatLng>>,
            opacity: Double,
            radius: Int?,
            densifyInterval: Double?,
            maxPoints: Int?,
            maxCorridorPassCount: Int?,
            colorLut: ThermalColorLut,
            isMiniMap: Boolean,
            normalizeCorridors: Boolean,
            useClassicStepIntensity: Boolean
        ) {}
        @Composable
        override fun Render(currentZoom: Float, contentRevision: Long, visibleBounds: MapViewportBounds?) {}
    }

    private fun samplePoints(): List<PathPoint> = listOf(
        PathPoint(0.0, LatLng(48.1370, 11.5750), altitude = 520.0, timeSec = 0L),
        PathPoint(1_000.0, LatLng(48.1470, 11.5850), altitude = 620.0, timeSec = 600L)
    )

    private fun createTempPhoto(name: String, color: Int): File {
        val file = tempFolder.newFile(name)
        val bmp = Bitmap.createBitmap(160, 120, Bitmap.Config.ARGB_8888)
        Canvas(bmp).drawColor(color)
        FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        bmp.recycle()
        return file
    }

    // Linked test specs: TST-MAP-079.4
    @Tst("TST-MAP-079", "TST-MAP-079.4")
    @Test
    fun fullscreenMap_displaysGroupedPhotoMarkers_togglesPhotosLayer_andOpensPreviewSheetWithoutUnmounting() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val workoutStartS = 1_760_000_000L
        val workoutStartMs = workoutStartS * 1_000L
        val f1 = createTempPhoto("summit1.jpg", Color.BLUE)
        val f2 = createTempPhoto("summit2.jpg", Color.GREEN)
        val f3 = createTempPhoto("interp.jpg", Color.RED)

        val photos = listOf(
            WorkoutPhotoEntry(1L, 99L, f1.absolutePath, takenAtMs = workoutStartMs + 100_000L, latitude = 48.1370, longitude = 11.5750, caption = "Summit View"),
            WorkoutPhotoEntry(2L, 99L, f2.absolutePath, takenAtMs = workoutStartMs + 120_000L, latitude = 48.13705, longitude = 11.57505, caption = "Summit Selfie"),
            WorkoutPhotoEntry(3L, 99L, f3.absolutePath, takenAtMs = workoutStartMs + 300_000L, latitude = null, longitude = null, caption = "Mid Climb")
        )
        val startMarker = LocationMarker(LatLng(48.1370, 11.5750), R.drawable.control_start, "Start")
        val legacyPhotoPin = LocationMarker(LatLng(48.1370, 11.5750), R.drawable.ic_place, "Photo", isPhotoPin = true)

        var showPhotos by mutableStateOf(true)
        var lastScope: RecordingMapContentScope? = null

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                FullScreenWorkoutMapContent(
                    bSportType = BSportType.BIKE,
                    tracks = listOf(MapTrack(1L, TrackType.BEST, BSportType.BIKE, samplePoints())),
                    availableTrackTypes = setOf(TrackType.BEST),
                    enabledTrackTypes = setOf(TrackType.BEST),
                    onToggleTrackType = {},
                    showTechnicalTracks = false,
                    segments = emptyList(),
                    routes = emptyList(),
                    markers = listOf(startMarker, legacyPhotoPin),
                    lapSegment = emptyList(),
                    onClose = {},
                    photos = photos,
                    workoutStartTimeS = workoutStartS,
                    workoutDurationSec = 600L,
                    showPhotos = showPhotos,
                    onTogglePhotos = { showPhotos = !showPhotos },
                    mapSlot = { mod, _, _, mapContentBlock ->
                        val recorder = RecordingMapContentScope().apply(mapContentBlock)
                        lastScope = recorder
                        Box(mod)
                    }
                )
            }
        }
        composeTestRule.waitForIdle()

        // 1. Photo markers are grouped (2 co-located + 1 interpolated) and legacy isPhotoPin is filtered out
        val initialScope = requireNotNull(lastScope)
        assertEquals(2, initialScope.capturedPhotoGroups.size)
        assertEquals("2", initialScope.capturedPhotoGroups[0].badgeText)
        assertEquals(1, initialScope.capturedPhotoGroups[1].count)
        assertEquals("Legacy photo pin must be filtered from fullscreen markers", 1, initialScope.capturedMarkers.size)
        assertFalse(initialScope.capturedMarkers.any { it.isPhotoPin })

        // 2. Layers button is visible solely because mappable photos exist
        composeTestRule.onNodeWithTag(FullScreenWorkoutMapTestTags.LAYERS_BUTTON)
            .assertIsDisplayed()
            .performClick()
        composeTestRule.onNodeWithTag(FullScreenWorkoutMapTestTags.LAYERS_SHEET).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.workout_map_layer_photos)).assertIsDisplayed()
        composeTestRule.onNodeWithTag(WorkoutPhotoMapTestTags.FULLSCREEN_LAYER_ROW)
            .assertIsOn()
            .performClick()
        composeTestRule.waitForIdle()

        // 3. Toggling PHOTOS off hides all photo markers immediately
        assertFalse("PHOTOS toggle must flip state off", showPhotos)
        assertTrue("Photo markers must be hidden when PHOTOS layer is disabled", requireNotNull(lastScope).capturedPhotoGroups.isEmpty())
        composeTestRule.onNodeWithTag(WorkoutPhotoMapTestTags.FULLSCREEN_LAYER_ROW).assertIsOff()

        // 4. Toggle PHOTOS back on and tap grouped marker -> opens WorkoutPhotoPreviewBottomSheet
        composeTestRule.onNodeWithTag(WorkoutPhotoMapTestTags.FULLSCREEN_LAYER_ROW).performClick()
        composeTestRule.waitForIdle()
        assertTrue(showPhotos)
        val reenabledScope = requireNotNull(lastScope)
        assertEquals(2, reenabledScope.capturedPhotoGroups.size)

        // Dismiss layers sheet via system Back first
        composeTestRule.runOnUiThread { composeTestRule.activity.onBackPressedDispatcher.onBackPressed() }
        composeTestRule.waitForIdle()

        val clickHandler = requireNotNull(reenabledScope.capturedPhotoClick)
        composeTestRule.runOnUiThread { clickHandler(reenabledScope.capturedPhotoGroups[0]) }
        composeTestRule.waitForIdle()

        // Rule 47: Full-screen root remains mounted underneath preview bottom sheet
        composeTestRule.onNodeWithTag(FullScreenWorkoutMapTestTags.ROOT).assertIsDisplayed()
        composeTestRule.onNodeWithTag(WorkoutPhotoMapTestTags.PREVIEW_PAGER).assertIsDisplayed()
        composeTestRule.onNodeWithTag(WorkoutPhotoMapTestTags.PREVIEW_COUNTER).assertIsDisplayed()
        composeTestRule.onNodeWithText("1 / 2").assertIsDisplayed()
        composeTestRule.onNodeWithTag(WorkoutPhotoMapTestTags.PREVIEW_PREV_BUTTON).assertIsNotEnabled()
        composeTestRule.onNodeWithTag(WorkoutPhotoMapTestTags.PREVIEW_NEXT_BUTTON)
            .assertIsEnabled()
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("2 / 2").assertIsDisplayed()
        composeTestRule.onNodeWithTag(WorkoutPhotoMapTestTags.PREVIEW_NEXT_BUTTON).assertIsNotEnabled()
    }

    // Linked test specs: TST-MAP-079.4
    @Tst("TST-MAP-079.4")
    @Test
    fun photoPreviewBottomSheet_singlePhotoHidesStepperAndMultiPhotoDeletesActivePhoto() {
        val f1 = createTempPhoto("one.jpg", Color.MAGENTA)
        val f2 = createTempPhoto("two.jpg", Color.CYAN)
        val p1 = WorkoutPhotoEntry(11L, 99L, f1.absolutePath, takenAtMs = 1_760_000_000_000L, caption = "First Shot")
        val p2 = WorkoutPhotoEntry(12L, 99L, f2.absolutePath, takenAtMs = 1_760_000_060_000L, caption = "Second Shot")

        var photos by mutableStateOf(listOf(p1))
        var deletedPhoto: WorkoutPhotoEntry? = null

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                WorkoutPhotoPreviewBottomSheet(
                    photo = photos.first(),
                    photos = photos,
                    onDismissRequest = {},
                    onDeletePhoto = { deletedPhoto = it },
                    onShareOverlay = {}
                )
            }
        }
        composeTestRule.waitForIdle()

        // Single photo: no pager / stepper chrome
        composeTestRule.onNodeWithTag(WorkoutPhotoMapTestTags.PREVIEW_PAGER).assertDoesNotExist()
        composeTestRule.onNodeWithTag(WorkoutPhotoMapTestTags.PREVIEW_COUNTER).assertDoesNotExist()

        // Switch to 2 photos -> pager & stepper appear and step cleanly
        photos = listOf(p1, p2)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("1 / 2").assertIsDisplayed()
        composeTestRule.onNodeWithTag(WorkoutPhotoMapTestTags.PREVIEW_NEXT_BUTTON).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("2 / 2").assertIsDisplayed()

        // Delete active (second) photo
        val context: Context = ApplicationProvider.getApplicationContext()
        composeTestRule.onNodeWithText(context.getString(R.string.workout_photos_delete)).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(context.getString(R.string.delete)).performClick()
        composeTestRule.waitForIdle()

        assertNotNull(deletedPhoto)
        assertEquals(p2.id, deletedPhoto?.id)
    }

    // Linked test specs: TST-MAP-079.4
    @Tst("TST-MAP-079.4")
    @Test
    fun inlineWorkoutMap_excludesPhotoPinsAndKeepsNonPhotoMarkers() {
        val startMarker = LocationMarker(LatLng(48.1370, 11.5750), R.drawable.control_start, "Start")
        val endMarker = LocationMarker(LatLng(48.1470, 11.5850), R.drawable.control_stop, "End")
        val photoPin = LocationMarker(LatLng(48.1400, 11.5800), R.drawable.ic_place, "Photo", isPhotoPin = true)

        val inlineMarkers = filterInlineWorkoutMapMarkers(listOf(startMarker, photoPin, endMarker))

        assertEquals(2, inlineMarkers.size)
        assertFalse("Inline Workout Detail map must never include photo pins", inlineMarkers.any { it.isPhotoPin })
        assertEquals(listOf("Start", "End"), inlineMarkers.map { it.title })
    }

    // Linked test specs: TST-MAP-079.5
    @Tst("TST-MAP-079.5")
    @Test
    @Config(qualifiers = "de-rDE-w412dp-h915dp-xxhdpi")
    fun layersSheet_rendersGermanStressLocalePhotosRowCleanly() {
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                WorkoutMapLayersSheetBody(
                    optionalTrackTypes = listOf(TrackType.GPS, TrackType.ATT_FUSED),
                    enabledTrackTypes = setOf(TrackType.BEST),
                    onToggleTrackType = {},
                    hasMappablePauses = true,
                    showPauses = true,
                    onTogglePauses = {},
                    hasMappablePhotos = true,
                    showPhotos = true,
                    onTogglePhotos = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(WorkoutPhotoMapTestTags.FULLSCREEN_LAYER_ROW).assertIsDisplayed()
        composeTestRule.onNodeWithText("Fotos").assertIsDisplayed()
    }
}
