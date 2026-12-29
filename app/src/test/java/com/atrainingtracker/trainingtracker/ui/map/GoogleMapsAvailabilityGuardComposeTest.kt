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

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.ui.aftermath.LapData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.clusters.ManualClusterScreen
import com.atrainingtracker.trainingtracker.ui.clusters.WorkoutClustersViewModel
import com.atrainingtracker.trainingtracker.ui.components.workoutlaps.LapEditBottomSheet
import com.atrainingtracker.trainingtracker.ui.knownlocations.LocationMiniMap
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.maps.model.LatLng
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import java.util.Locale

/**
 * Behavioral Robolectric Compose UI verification for [GoogleMapsAvailabilityGuard] fallback and
 * reactive warmup paths across `ATrainingTrackerMap`, `ManualClusterScreen`, `LapEditBottomSheet`,
 * `PathPreviewMap`, `LocationMiniMap`, `GoogleMapsWarmingUpPlaceholder`, and
 * `GoogleMapsUnavailablePlaceholder` (`REQ-STB-029.3`, `REQ-STB-031.3`, `TST-STB-029.3`, `TST-STB-031.3`).
 */
// Linked test specs: TST-STB-029, TST-STB-029.3, TST-STB-031, TST-STB-031.3
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xhdpi")
class GoogleMapsAvailabilityGuardComposeTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        GoogleMapsAvailabilityGuard.resetForTesting()
        GoogleMapsAvailabilityGuard.setReadyForTesting(false)
        TrainingApplication.setUnitForTesting(MyUnits.METRIC)
    }

    @After
    fun tearDown() {
        GoogleMapsAvailabilityGuard.resetForTesting()
    }

    // Linked test specs: TST-STB-029.3
    @Test
    fun aTrainingTrackerMap_whenUnavailable_rendersPlaceholderAndFiresOnSnapshotError() {
        var snapshotErrorFired = false
        val locationFlow = MutableStateFlow<LatLng?>(LatLng(48.137154, 11.576124))

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                ATrainingTrackerMap(
                    currentLocationFlow = locationFlow,
                    modifier = Modifier.fillMaxWidth().height(200.dp),
                    shouldTakeSnapshot = true,
                    onSnapshotError = { snapshotErrorFired = true }
                ) {}
            }
        }

        composeTestRule.waitForIdle()
        val unavailableText = context.getString(R.string.google_maps_unavailable)
        composeTestRule.onNodeWithText(unavailableText).assertIsDisplayed()
        assertTrue(
            "ATrainingTrackerMap must invoke onSnapshotError when maps are unavailable",
            snapshotErrorFired
        )
    }

    // Linked test specs: TST-STB-029.3
    @Test
    fun manualClusterScreen_whenUnavailableWithNonNullLocation_rendersPlaceholderWithoutCameraCrash() {
        val mockViewModel = mockk<WorkoutClustersViewModel>(relaxed = true)
        every { mockViewModel.currentLocation } returns MutableStateFlow(LatLng(48.137154, 11.576124))

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                ManualClusterScreen(
                    viewModel = mockViewModel,
                    onBack = {}
                )
            }
        }

        composeTestRule.waitForIdle()
        val unavailableText = context.getString(R.string.google_maps_unavailable)
        composeTestRule.onNodeWithText(unavailableText).assertIsDisplayed()
    }

    // Linked test specs: TST-STB-029.3
    @Test
    fun lapEditBottomSheet_whenUnavailableWithGpsPolyline_rendersPlaceholderNotNoGpsCard() {
        val sampleLap = LapData(
            workoutId = 42L,
            lapNr = 1L,
            timeTotalS = 600,
            distanceTotalM = 3000.0,
            speedAverageMps = 5.0,
            name = "Lap 1",
            description = null
        )
        val mockWorkout = mockk<WorkoutData>(relaxed = true) {
            every { id } returns 42L
            every { bSportType } returns BSportType.BIKE
            every { mapPolyline } returns "_p~iF~ps|U_ulLnnqC_mqNvxq|@"
            every { encodedDistances } returns ""
            every { laps } returns listOf(sampleLap)
        }

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                LapEditBottomSheet(
                    workoutData = mockWorkout,
                    initialLapNr = 1L,
                    isPlayServiceAvailable = true,
                    onDismissRequest = {},
                    onSaveLap = { _, _, _ -> }
                )
            }
        }

        composeTestRule.waitForIdle()
        val unavailableText = context.getString(R.string.google_maps_unavailable)
        val noGpsText = context.getString(R.string.no_gps_track_available)
        composeTestRule.onNodeWithText(unavailableText).assertExists()
        composeTestRule.onNodeWithText(noGpsText).assertDoesNotExist()
    }

    // Linked test specs: TST-STB-029.3
    @Test
    fun pathPreviewMapAndLocationMiniMap_whenUnavailable_renderCanvasFallbacksSafely() {
        var previewClicked = false
        val sampleTrack = MapTrack(
            id = 7L,
            type = TrackType.BEST,
            bSportType = BSportType.BIKE,
            path = listOf(
                PathPoint(0.0, LatLng(48.1351, 11.5820)),
                PathPoint(1200.0, LatLng(48.1450, 11.5920))
            ),
            minLat = 48.1351,
            minLng = 11.5820,
            maxLat = 48.1450,
            maxLng = 11.5920
        )

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Column(modifier = Modifier.width(360.dp)) {
                    PathPreviewMap(
                        path = sampleTrack,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp)
                            .testTag("fallback_path_preview"),
                        onMapClick = { previewClicked = true }
                    )
                    LocationMiniMap(
                        latLng = LatLng(48.137154, 11.576124),
                        radius = 50.0,
                        modifier = Modifier.fillMaxWidth().height(140.dp)
                    )
                }
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("fallback_path_preview").assertIsDisplayed().performClick()
        assertTrue("PathPreviewMap Canvas fallback must remain clickable", previewClicked)
        composeTestRule.onNodeWithText("48.13715, 11.57612 (r=50m)").assertIsDisplayed()
    }

    // Linked test specs: TST-STB-029.3, TST-STB-029.4
    @Test
    fun captureFallbackPlaceholderScreenshot_lightDarkAndGermanDe() {
        val germanConfig = Configuration(context.resources.configuration).apply {
            setLocale(Locale.GERMAN)
        }
        val germanContext = context.createConfigurationContext(germanConfig)

        composeTestRule.setContent {
            Column(
                modifier = Modifier
                    .width(412.dp)
                    .background(MaterialTheme.colorScheme.background)
                    .padding(12.dp)
                    .testTag("att_9880_fallback_gallery"),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ATrainingTrackerTheme(darkTheme = false) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Light (EN)", style = MaterialTheme.typography.labelMedium)
                        GoogleMapsUnavailablePlaceholder(
                            modifier = Modifier.fillMaxWidth().height(160.dp)
                        )
                    }
                }
                HorizontalDivider()
                ATrainingTrackerTheme(darkTheme = true) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Dark (EN)", style = MaterialTheme.typography.labelMedium)
                        GoogleMapsUnavailablePlaceholder(
                            modifier = Modifier.fillMaxWidth().height(160.dp)
                        )
                    }
                }
                HorizontalDivider()
                CompositionLocalProvider(
                    LocalConfiguration provides germanConfig,
                    LocalContext provides germanContext
                ) {
                    ATrainingTrackerTheme(darkTheme = false) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Stress Locale (DE)", style = MaterialTheme.typography.labelMedium)
                            GoogleMapsUnavailablePlaceholder(
                                modifier = Modifier.fillMaxWidth().height(160.dp)
                            )
                        }
                    }
                }
            }
        }

        composeTestRule.waitForIdle()
        val bitmap = composeTestRule.onNodeWithTag("att_9880_fallback_gallery")
            .captureToImage()
            .asAndroidBitmap()

        val repoRoot = listOf(File(".."), File(".")).first { File(it, "docs/engineering/walkthroughs").exists() }
        val imgDir = File(repoRoot, "docs/engineering/walkthroughs/img").apply { mkdirs() }
        val outFile = File(imgDir, "ATT-9880_fallback_light_dark_de.png")
        FileOutputStream(outFile).use { fos ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)
        }
        assertTrue("Screenshot PNG must be written and non-empty", outFile.exists() && outFile.length() > 1000L)
    }

    // Linked test specs: TST-STB-031.3
    @Test
    fun aTrainingTrackerMap_whileWarmingUp_rendersStaticPlaceholderAndDefersSnapshotErrorUntilUnavailable() {
        GoogleMapsAvailabilityGuard.resetForTesting()
        GoogleMapsAvailabilityGuard.backgroundExecutor = { } // Pin WARMING_UP deterministically
        GoogleMapsAvailabilityGuard.nonFatalReporter = { _, _ -> }

        var snapshotErrorFired = false
        val locationFlow = MutableStateFlow<LatLng?>(LatLng(48.137154, 11.576124))

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                ATrainingTrackerMap(
                    currentLocationFlow = locationFlow,
                    modifier = Modifier.fillMaxWidth().height(200.dp),
                    shouldTakeSnapshot = true,
                    onSnapshotError = { snapshotErrorFired = true }
                ) {}
            }
        }

        composeTestRule.waitForIdle()
        val unavailableText = context.getString(R.string.google_maps_unavailable)
        composeTestRule.onNodeWithTag(GoogleMapsAvailabilityGuard.WARMING_UP_PLACEHOLDER_TAG).assertIsDisplayed()
        composeTestRule.onNodeWithText(unavailableText).assertDoesNotExist()
        assertFalse(
            "ATrainingTrackerMap must NOT fire onSnapshotError while Maps is still warming up",
            snapshotErrorFired
        )

        // Transition WARMING_UP -> UNAVAILABLE reactively switches UI and fires onSnapshotError
        GoogleMapsAvailabilityGuard.recordFailureAndMarkUnavailable("test", IllegalStateException("gms failed"))
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(unavailableText).assertIsDisplayed()
        assertTrue("onSnapshotError must fire once readiness transitions to UNAVAILABLE", snapshotErrorFired)
    }

    // Linked test specs: TST-STB-031.3
    @Test
    fun manualClusterPathPreviewAndMiniMap_whileWarmingUp_renderNonBlockingPlaceholdersAndCanvas() {
        GoogleMapsAvailabilityGuard.resetForTesting()
        GoogleMapsAvailabilityGuard.backgroundExecutor = { } // Pin WARMING_UP deterministically

        val mockViewModel = mockk<WorkoutClustersViewModel>(relaxed = true)
        every { mockViewModel.currentLocation } returns MutableStateFlow(LatLng(48.137154, 11.576124))
        val sampleTrack = MapTrack(
            id = 7L,
            type = TrackType.BEST,
            bSportType = BSportType.BIKE,
            path = listOf(
                PathPoint(0.0, LatLng(48.1351, 11.5820)),
                PathPoint(1200.0, LatLng(48.1450, 11.5920))
            ),
            minLat = 48.1351,
            minLng = 11.5820,
            maxLat = 48.1450,
            maxLng = 11.5920
        )
        var previewClicked = false

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                Column(modifier = Modifier.width(360.dp)) {
                    PathPreviewMap(
                        path = sampleTrack,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(120.dp)
                            .testTag("warming_path_preview"),
                        onMapClick = { previewClicked = true }
                    )
                    LocationMiniMap(
                        latLng = LatLng(48.137154, 11.576124),
                        radius = 50.0,
                        modifier = Modifier.fillMaxWidth().height(120.dp)
                    )
                    ManualClusterScreen(
                        viewModel = mockViewModel,
                        onBack = {}
                    )
                }
            }
        }

        composeTestRule.waitForIdle()
        val unavailableText = context.getString(R.string.google_maps_unavailable)
        composeTestRule.onNodeWithTag("warming_path_preview").assertIsDisplayed().performClick()
        assertTrue("PathPreviewMap Canvas fallback must stay clickable while warming up", previewClicked)
        composeTestRule.onNodeWithText("48.13715, 11.57612 (r=50m)").assertIsDisplayed()
        composeTestRule.onNodeWithTag(GoogleMapsAvailabilityGuard.WARMING_UP_PLACEHOLDER_TAG).assertIsDisplayed()
        composeTestRule.onNodeWithText(unavailableText).assertDoesNotExist()
    }

    // Linked test specs: TST-STB-031.3
    @Test
    fun lapEditBottomSheet_whileWarmingUp_rendersWarmingUpOrUnavailableByPlayPrecedenceNotNoGpsCard() {
        GoogleMapsAvailabilityGuard.resetForTesting()
        GoogleMapsAvailabilityGuard.backgroundExecutor = { } // Pin WARMING_UP deterministically
        val sampleLap = LapData(
            workoutId = 42L,
            lapNr = 1L,
            timeTotalS = 600,
            distanceTotalM = 3000.0,
            speedAverageMps = 5.0,
            name = "Lap 1",
            description = null
        )
        val mockWorkout = mockk<WorkoutData>(relaxed = true) {
            every { id } returns 42L
            every { bSportType } returns BSportType.BIKE
            every { mapPolyline } returns "_p~iF~ps|U_ulLnnqC_mqNvxq|@"
            every { encodedDistances } returns ""
            every { laps } returns listOf(sampleLap)
        }
        val playAvailableState = MutableStateFlow(true)

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                val playAvailable by playAvailableState.collectAsState()
                LapEditBottomSheet(
                    workoutData = mockWorkout,
                    initialLapNr = 1L,
                    isPlayServiceAvailable = playAvailable,
                    onDismissRequest = {},
                    onSaveLap = { _, _, _ -> }
                )
            }
        }
        composeTestRule.waitForIdle()
        val unavailableText = context.getString(R.string.google_maps_unavailable)
        val noGpsText = context.getString(R.string.no_gps_track_available)
        composeTestRule.onNodeWithTag(GoogleMapsAvailabilityGuard.WARMING_UP_PLACEHOLDER_TAG).assertExists()
        composeTestRule.onNodeWithText(unavailableText).assertDoesNotExist()
        composeTestRule.onNodeWithText(noGpsText).assertDoesNotExist()
    }

    // Linked test specs: TST-STB-031.3
    @Test
    fun lapEditBottomSheet_whenPlayServiceUnavailableWhileWarmingUp_showsUnavailablePlaceholder() {
        GoogleMapsAvailabilityGuard.resetForTesting()
        GoogleMapsAvailabilityGuard.backgroundExecutor = { } // Pin WARMING_UP deterministically
        val sampleLap = LapData(
            workoutId = 42L,
            lapNr = 1L,
            timeTotalS = 600,
            distanceTotalM = 3000.0,
            speedAverageMps = 5.0,
            name = "Lap 1",
            description = null
        )
        val mockWorkout = mockk<WorkoutData>(relaxed = true) {
            every { id } returns 42L
            every { bSportType } returns BSportType.BIKE
            every { mapPolyline } returns "_p~iF~ps|U_ulLnnqC_mqNvxq|@"
            every { encodedDistances } returns ""
            every { laps } returns listOf(sampleLap)
        }

        composeTestRule.setContent {
            ATrainingTrackerTheme {
                LapEditBottomSheet(
                    workoutData = mockWorkout,
                    initialLapNr = 1L,
                    isPlayServiceAvailable = false,
                    onDismissRequest = {},
                    onSaveLap = { _, _, _ -> }
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(context.getString(R.string.google_maps_unavailable)).assertExists()
        composeTestRule.onNodeWithTag(GoogleMapsAvailabilityGuard.WARMING_UP_PLACEHOLDER_TAG).assertDoesNotExist()
        composeTestRule.onNodeWithText(context.getString(R.string.no_gps_track_available)).assertDoesNotExist()
    }

    // Linked test specs: TST-STB-031.3
    @Test
    fun rememberGoogleMapsReadinessState_recoversDirectlyFromTransientUnavailableWithoutWarmingUpFlicker() {
        GoogleMapsAvailabilityGuard.resetForTesting()
        var playStatus = ConnectionResult.SERVICE_UPDATING
        GoogleMapsAvailabilityGuard.playServicesStatusProvider = { playStatus }
        GoogleMapsAvailabilityGuard.gmsResourcesProber = { }
        GoogleMapsAvailabilityGuard.mapsInitializerInvoker = { _, _ -> ConnectionResult.SUCCESS }

        // Initial startup probe observes transient SERVICE_UPDATING -> UNAVAILABLE
        GoogleMapsAvailabilityGuard.prewarmAndInitializeAsync(context)
        assertEquals(MapsReadinessState.UNAVAILABLE, GoogleMapsAvailabilityGuard.readinessState.value)

        // Play Services finishes updating; mounting Compose screen auto-recovers UNAVAILABLE -> READY
        playStatus = ConnectionResult.SUCCESS
        val observedStates = mutableListOf<MapsReadinessState>()
        composeTestRule.setContent {
            ATrainingTrackerTheme {
                val state = rememberGoogleMapsReadinessState()
                observedStates.add(state)
                Text(text = "state:${state.name}")
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("state:READY").assertIsDisplayed()
        assertFalse(
            "Transient recovery from UNAVAILABLE must not flicker WARMING_UP",
            observedStates.contains(MapsReadinessState.WARMING_UP)
        )
    }

    // Linked test specs: TST-STB-031.3
    @Test
    fun captureWarmingUpAndUnavailableGalleryScreenshot_lightAndDark() {
        composeTestRule.setContent {
            Column(
                modifier = Modifier
                    .width(412.dp)
                    .background(MaterialTheme.colorScheme.background)
                    .padding(12.dp)
                    .testTag("att_9903_placeholder_gallery"),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ATrainingTrackerTheme(darkTheme = false) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Warming Up (Light)", style = MaterialTheme.typography.labelMedium)
                        GoogleMapsWarmingUpPlaceholder(
                            modifier = Modifier.fillMaxWidth().height(120.dp)
                        )
                    }
                }
                HorizontalDivider()
                ATrainingTrackerTheme(darkTheme = true) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Warming Up (Dark)", style = MaterialTheme.typography.labelMedium)
                        GoogleMapsWarmingUpPlaceholder(
                            modifier = Modifier.fillMaxWidth().height(120.dp)
                        )
                    }
                }
                HorizontalDivider()
                ATrainingTrackerTheme(darkTheme = false) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Unavailable (Light)", style = MaterialTheme.typography.labelMedium)
                        GoogleMapsUnavailablePlaceholder(
                            modifier = Modifier.fillMaxWidth().height(120.dp)
                        )
                    }
                }
            }
        }

        composeTestRule.waitForIdle()
        val bitmap = composeTestRule.onNodeWithTag("att_9903_placeholder_gallery")
            .captureToImage()
            .asAndroidBitmap()

        val repoRoot = listOf(File(".."), File(".")).first { File(it, "docs/engineering/walkthroughs").exists() }
        val imgDir = File(repoRoot, "docs/engineering/walkthroughs/img").apply { mkdirs() }
        val outFile = File(imgDir, "ATT-9903_warming_up_and_unavailable_light_dark.png")
        FileOutputStream(outFile).use { fos ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)
        }
        assertTrue("Screenshot PNG must be written and non-empty", outFile.exists() && outFile.length() > 1000L)
    }
}
