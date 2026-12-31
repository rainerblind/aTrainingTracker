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

package com.atrainingtracker.trainingtracker.ui.map.offline

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.elevation.ElevationSource
import com.atrainingtracker.trainingtracker.repositories.KnownLocationItem
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.LapData
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.clusters.ManualClusterScreen
import com.atrainingtracker.trainingtracker.ui.clusters.WorkoutClustersViewModel
import com.atrainingtracker.trainingtracker.ui.components.workoutlaps.LapEditBottomSheet
import com.atrainingtracker.trainingtracker.ui.knownlocations.EditKnownLocationSheetContent
import com.atrainingtracker.trainingtracker.ui.knownlocations.LocationMiniMap
import com.atrainingtracker.trainingtracker.ui.map.GoogleMapsAvailabilityGuard
import com.atrainingtracker.trainingtracker.ui.map.OFFLINE_BASE_TILE_Z_INDEX
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
import com.google.maps.android.compose.MapType
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.mapsforge.map.rendertheme.XmlRenderTheme
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File

/**
 * Unit & behavioral Compose UI verification suite for [OfflineBaseMapHelper] and Offline OSM
 * integration across `EditKnownLocationDialog`, `ManualClusterScreen`, and `LapEditBottomSheet`
 * (`REQ-MAP-071.6`, `TST-MAP-074.5`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xhdpi")
class SecondaryInteractiveMapsOfflineOsmTest {

    @get:Rule
    val composeRule = createComposeRule()

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(OfflineMapPreferences.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        OfflineMapPreferences.resetForTesting()
        OfflineMapGraphicInitializer.resetForTesting()
        OfflineMapTileProviderManager.resetForTesting()
        GoogleMapsAvailabilityGuard.resetForTesting()
        TrainingApplication.setUnitForTesting(MyUnits.METRIC)
    }

    @After
    fun tearDown() {
        OfflineMapTileProviderManager.resetForTesting()
        OfflineMapGraphicInitializer.resetForTesting()
        OfflineMapPreferences.resetForTesting()
        GoogleMapsAvailabilityGuard.resetForTesting()
        OfflineMapStorage.getMapsDirectory(context, createIfMissing = false)
            ?.listFiles()
            ?.forEach { it.delete() }
    }

    @Test
    @Tst("TST-MAP-074.5")
    fun resolveOfflineBaseMapProperties_respectsCoverageAndPreservesMyLocation() {
        val coveredLight = resolveOfflineBaseMapProperties(
            baseSource = MapBaseSource.OFFLINE_OSM,
            installedMapCount = 1,
            isDark = false,
            context = context,
            isTargetCovered = true,
            isMyLocationEnabled = true
        )
        assertEquals(MapType.NONE, coveredLight.mapType)
        assertNull(coveredLight.mapStyleOptions)
        assertTrue(coveredLight.isMyLocationEnabled)

        val coveredDark = resolveOfflineBaseMapProperties(
            baseSource = MapBaseSource.OFFLINE_OSM,
            installedMapCount = 1,
            isDark = true,
            context = context,
            isTargetCovered = true,
            isMyLocationEnabled = false
        )
        assertEquals(MapType.NONE, coveredDark.mapType)
        assertNull(coveredDark.mapStyleOptions)
        assertFalse(coveredDark.isMyLocationEnabled)

        // Uncovered region -> falls back cleanly to Google Maps (TERRAIN Light / DarkMapStyle Dark)
        val uncoveredLight = resolveOfflineBaseMapProperties(
            baseSource = MapBaseSource.OFFLINE_OSM,
            installedMapCount = 1,
            isDark = false,
            context = context,
            isTargetCovered = false,
            isMyLocationEnabled = true
        )
        assertEquals(MapType.TERRAIN, uncoveredLight.mapType)
        assertNull(uncoveredLight.mapStyleOptions)
        assertTrue(uncoveredLight.isMyLocationEnabled)

        val uncoveredDark = resolveOfflineBaseMapProperties(
            baseSource = MapBaseSource.OFFLINE_OSM,
            installedMapCount = 1,
            isDark = true,
            context = context,
            isTargetCovered = false,
            isMyLocationEnabled = false
        )
        assertEquals(MapType.NORMAL, uncoveredDark.mapType)
        assertNotNull(uncoveredDark.mapStyleOptions)

        // GOOGLE mode -> Google Maps even when covered
        val googleDark = resolveOfflineBaseMapProperties(
            baseSource = MapBaseSource.GOOGLE,
            installedMapCount = 2,
            isDark = true,
            context = context,
            isTargetCovered = true
        )
        assertEquals(MapType.NORMAL, googleDark.mapType)
        assertNotNull(googleDark.mapStyleOptions)
    }

    @Test
    @Tst("TST-MAP-074.5")
    fun isOfflineBaseTargetCovered_evaluatesPointBoundsSamplingNullIslandAndSupportFallback() {
        val installed = listOf(MONACO_BOUNDS)

        // Single coordinate (LocationMiniMap / ManualClusterScreen)
        assertTrue(
            isOfflineBaseTargetCovered(
                installedBounds = installed,
                targetPoints = listOf(MONACO_CENTER),
                coveredWhenNoTargetGeometry = false
            )
        )
        assertFalse(
            isOfflineBaseTargetCovered(
                installedBounds = installed,
                targetPoints = listOf(MUNICH_CENTER),
                coveredWhenNoTargetGeometry = false
            )
        )

        // Workout bounds (LapEditBottomSheet)
        val intersectingBounds = LatLngBounds(LatLng(43.73, 7.41), LatLng(43.80, 7.50))
        val disjointBounds = LatLngBounds(LatLng(48.10, 11.50), LatLng(48.20, 11.65))
        assertTrue(
            isOfflineBaseTargetCovered(
                installedBounds = installed,
                targetBounds = intersectingBounds,
                coveredWhenNoTargetGeometry = false
            )
        )
        assertFalse(
            isOfflineBaseTargetCovered(
                installedBounds = installed,
                targetBounds = disjointBounds,
                coveredWhenNoTargetGeometry = false
            )
        )

        // Large track (> 32 pts) hitting Monaco via extrema sampling
        val largeTrack = List(50) { idx ->
            if (idx == 25) MONACO_CENTER else LatLng(48.13 + idx * 0.001, 11.57 + idx * 0.001)
        }
        assertTrue(
            isOfflineBaseTargetCovered(
                installedBounds = installed,
                targetPoints = largeTrack,
                coveredWhenNoTargetGeometry = false
            )
        )

        // Null-Island (0.0, 0.0) ignored cleanly
        assertFalse(
            isOfflineBaseTargetCovered(
                installedBounds = installed,
                targetPoints = listOf(LatLng(0.0, 0.0)),
                coveredWhenNoTargetGeometry = false
            )
        )
        assertTrue(
            isOfflineBaseTargetCovered(
                installedBounds = installed,
                targetPoints = listOf(LatLng(0.0, 0.0)),
                coveredWhenNoTargetGeometry = true
            )
        )

        // Fallback supportsCoordinates when header bounds list is empty
        assertTrue(
            isOfflineBaseTargetCovered(
                installedBounds = emptyList(),
                targetPoints = listOf(MONACO_CENTER),
                coveredWhenNoTargetGeometry = false,
                fallbackSupportCheck = { lat, lon ->
                    MONACO_BOUNDS.contains(lat, lon)
                }
            )
        )
        assertFalse(
            isOfflineBaseTargetCovered(
                installedBounds = emptyList(),
                targetPoints = listOf(MUNICH_CENTER),
                coveredWhenNoTargetGeometry = false,
                fallbackSupportCheck = { lat, lon ->
                    MONACO_BOUNDS.contains(lat, lon)
                }
            )
        )
    }

    @Test
    @Tst("TST-MAP-074.5")
    fun resolveDynamicOfflineCoverage_handlesLegacyOrModeAndPannedAwayPolicy() {
        val installed = listOf(MONACO_BOUNDS)
        val monacoPrecomputed = precomputeTargetCoverage(
            installedBounds = installed,
            targetPoints = listOf(MONACO_CENTER)
        )
        assertTrue(monacoPrecomputed.hasValidGeometry)
        assertTrue(monacoPrecomputed.isGeometryCovered)

        // Legacy OR policy (preferCameraWhenPannedAway = false, e.g. ManualClusterScreen)
        assertTrue(
            resolveDynamicOfflineCoverage(
                precomputed = monacoPrecomputed,
                cameraTarget = MUNICH_CENTER,
                installedBounds = installed,
                policy = OfflineCameraCoveragePolicy(preferCameraWhenPannedAway = false)
            )
        )

        // Primary map pan-away policy (preferCameraWhenPannedAway = true, e.g. ATrainingTrackerMap)
        assertFalse(
            resolveDynamicOfflineCoverage(
                precomputed = monacoPrecomputed,
                cameraTarget = MUNICH_CENTER,
                installedBounds = installed,
                policy = OfflineCameraCoveragePolicy(preferCameraWhenPannedAway = true)
            )
        )

        // Empty header bounds delegate cleanly to fallbackSupportCheck
        val emptyPrecomputed = precomputeTargetCoverage(installedBounds = emptyList())
        assertTrue(
            resolveDynamicOfflineCoverage(
                precomputed = emptyPrecomputed,
                cameraTarget = MONACO_CENTER,
                installedBounds = emptyList(),
                policy = OfflineCameraCoveragePolicy(coveredWhenNoTargetGeometry = false),
                fallbackSupportCheck = { lat, lon -> MONACO_BOUNDS.contains(lat, lon) }
            )
        )
        assertFalse(
            resolveDynamicOfflineCoverage(
                precomputed = emptyPrecomputed,
                cameraTarget = MUNICH_CENTER,
                installedBounds = emptyList(),
                policy = OfflineCameraCoveragePolicy(coveredWhenNoTargetGeometry = false),
                fallbackSupportCheck = { lat, lon -> MONACO_BOUNDS.contains(lat, lon) }
            )
        )
    }

    @Test
    @Tst("TST-MAP-074.5")
    fun mapsforgeProvider_supportsCoordinatesAndLifecycleCleanup() {
        val monacoTile = MapsforgeOfflineTileProvider.latLonToTileXY(
            MONACO_CENTER.latitude,
            MONACO_CENTER.longitude
        )
        assertNotNull(monacoTile)
        val (targetX, targetY) = monacoTile!!

        val fakeEngine = object : OfflineVectorTileEngine {
            override val loadedMapCount: Int = 1
            override fun supportsTile(x: Int, y: Int, zoom: Int): Boolean =
                zoom == MapsforgeOfflineTileProvider.DEFAULT_COORDINATE_CHECK_ZOOM &&
                    x == targetX &&
                    y == targetY

            override fun renderTilePng(x: Int, y: Int, zoom: Int): ByteArray? = null
            override fun close() = Unit
        }
        val provider = MapsforgeOfflineTileProvider(
            engineFactory = { files, _, _, _ -> if (files.isNotEmpty()) fakeEngine else null },
            resourceCacheClearer = {}
        )
        provider.reload(listOf(File(tempFolder.root, "monaco.map")))

        assertTrue(provider.supportsCoordinates(MONACO_CENTER.latitude, MONACO_CENTER.longitude))
        assertFalse(provider.supportsCoordinates(MUNICH_CENTER.latitude, MUNICH_CENTER.longitude))
        assertFalse(provider.supportsCoordinates(99.0, 0.0))

        provider.close()
        assertFalse(provider.supportsCoordinates(MONACO_CENTER.latitude, MONACO_CENTER.longitude))
    }

    @Test
    @Tst("TST-MAP-074.5")
    fun providerManager_tracksInstalledBoundsAndHotSwapsLightDarkThemes() {
        val mapsDir = OfflineMapStorage.getMapsDirectory(context, createIfMissing = true)!!
        val mapFile = File(mapsDir, "monaco.map").apply {
            writeBytes(
                buildSyntheticMapsforgeHeader(
                    minLat = MONACO_BOUNDS.minLat,
                    minLon = MONACO_BOUNDS.minLon,
                    maxLat = MONACO_BOUNDS.maxLat,
                    maxLon = MONACO_BOUNDS.maxLon
                )
            )
        }
        assertTrue(mapFile.isFile)

        val fakeEngine = object : OfflineVectorTileEngine {
            override val loadedMapCount: Int = 1
            override fun supportsTile(x: Int, y: Int, zoom: Int): Boolean = true
            override fun renderTilePng(x: Int, y: Int, zoom: Int): ByteArray? = null
            override fun close() = Unit
        }
        val observedThemes = mutableListOf<XmlRenderTheme>()
        val provider = MapsforgeOfflineTileProvider(
            engineFactory = { files, theme, _, _ ->
                if (files.isEmpty()) {
                    null
                } else {
                    observedThemes.add(theme)
                    fakeEngine
                }
            },
            resourceCacheClearer = {}
        )
        OfflineMapTileProviderManager.resetForTesting(
            customProvider = provider,
            customBounds = emptyList()
        )

        val loadedCount = OfflineMapTileProviderManager.reload(context)
        assertEquals(1, loadedCount)
        assertEquals(1, OfflineMapTileProviderManager.installedBoundsFlow.value.size)
        val parsedBounds = OfflineMapTileProviderManager.installedBoundsFlow.value.first()
        assertTrue(parsedBounds.contains(MONACO_CENTER.latitude, MONACO_CENTER.longitude))

        // reload(context) already resolved the initial Light theme; repeating syncRenderTheme(isDark=false) is O(1) no-op
        val lightThemeKey = OfflineMapTileProviderManager.getActiveThemeKey()
        assertNotNull(lightThemeKey)
        assertFalse(OfflineMapTileProviderManager.syncRenderTheme(context, isDark = false))

        assertTrue(OfflineMapTileProviderManager.syncRenderTheme(context, isDark = true))
        val darkThemeKey = OfflineMapTileProviderManager.getActiveThemeKey()
        assertNotEquals(lightThemeKey, darkThemeKey)
        assertTrue("Expected >= 2 render theme reloads on Light <-> Dark", observedThemes.size >= 2)

        // Removing .map clears installedBoundsFlow
        assertTrue(mapFile.delete())
        assertEquals(0, OfflineMapTileProviderManager.reload(context))
        assertTrue(OfflineMapTileProviderManager.installedBoundsFlow.value.isEmpty())
    }

    @Test
    @Tst("TST-MAP-074.5")
    fun rememberOfflineBaseMapState_reactsToSourceCoverageAndDarkHotSwapInCompose() {
        OfflineMapPreferences.setBaseSource(context, MapBaseSource.OFFLINE_OSM)
        val mapsDir = OfflineMapStorage.getMapsDirectory(context, createIfMissing = true)!!
        File(mapsDir, "monaco.map").writeBytes(
            buildSyntheticMapsforgeHeader(
                minLat = MONACO_BOUNDS.minLat,
                minLon = MONACO_BOUNDS.minLon,
                maxLat = MONACO_BOUNDS.maxLat,
                maxLon = MONACO_BOUNDS.maxLon
            )
        )
        val fakeEngine = object : OfflineVectorTileEngine {
            override val loadedMapCount: Int = 1
            override fun supportsTile(x: Int, y: Int, zoom: Int): Boolean = true
            override fun renderTilePng(x: Int, y: Int, zoom: Int): ByteArray? = null
            override fun close() = Unit
        }
        val provider = MapsforgeOfflineTileProvider(
            engineFactory = { files, _, _, _ -> if (files.isNotEmpty()) fakeEngine else null },
            resourceCacheClearer = {}
        )
        OfflineMapTileProviderManager.resetForTesting(
            customProvider = provider,
            customBounds = listOf(MONACO_BOUNDS)
        )
        OfflineMapTileProviderManager.reload(context)

        var targetPoint by mutableStateOf(MONACO_CENTER)
        var isDark by mutableStateOf(false)
        var capturedState: OfflineBaseMapState? = null

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = isDark) {
                val state = rememberOfflineBaseMapState(
                    isDark = isDark,
                    targetPoints = listOf(targetPoint),
                    checkTargetCoverage = true,
                    coveredWhenNoTargetGeometry = false,
                    isMyLocationEnabled = true
                )
                capturedState = state
                Box(modifier = Modifier.size(320.dp, 200.dp)) {
                    OfflineOsmAttributionOverlay(state)
                }
            }
        }

        composeRule.waitForIdle()
        val initialState = requireNotNull(capturedState)
        assertTrue(initialState.offlineOsmActive)
        assertEquals(MapType.NONE, initialState.mapProperties.mapType)
        assertTrue(initialState.mapProperties.isMyLocationEnabled)
        assertEquals(-100f, OFFLINE_BASE_TILE_Z_INDEX)
        composeRule.onNodeWithTag(OFFLINE_OSM_ATTRIBUTION_TEST_TAG)
            .assertIsDisplayed()
            .assertTextEquals("© OpenStreetMap contributors")

        // Moving target to uncovered Munich falls back cleanly to Google Maps
        composeRule.runOnIdle { targetPoint = MUNICH_CENTER }
        composeRule.waitForIdle()
        val uncoveredState = requireNotNull(capturedState)
        assertFalse(uncoveredState.offlineOsmActive)
        assertEquals(MapType.TERRAIN, uncoveredState.mapProperties.mapType)
        composeRule.onNodeWithTag(OFFLINE_OSM_ATTRIBUTION_TEST_TAG).assertDoesNotExist()

        // Returning to Monaco in Dark mode restores Offline OSM and keeps MapType.NONE
        composeRule.runOnIdle {
            targetPoint = MONACO_CENTER
            isDark = true
        }
        composeRule.waitForIdle()
        val darkCoveredState = requireNotNull(capturedState)
        assertTrue(darkCoveredState.offlineOsmActive)
        assertEquals(MapType.NONE, darkCoveredState.mapProperties.mapType)
        composeRule.onNodeWithTag(OFFLINE_OSM_ATTRIBUTION_TEST_TAG).assertIsDisplayed()
    }

    @Test
    @Tst("TST-MAP-074.5")
    fun allThreeSecondaryMapScreens_remainStableWhenOfflineOsmIsActive() {
        OfflineMapPreferences.setBaseSource(context, MapBaseSource.OFFLINE_OSM)
        GoogleMapsAvailabilityGuard.setReadyForTesting(false)

        val mockClusterVm = mockk<WorkoutClustersViewModel>(relaxed = true)
        every { mockClusterVm.currentLocation } returns MutableStateFlow(MONACO_CENTER)

        val sampleLocation = KnownLocationItem(
            id = 1L,
            name = "Port Hercule",
            altitude = 10.0,
            radius = 75,
            latLng = MONACO_CENTER,
            hitCount = 3,
            isLocked = true,
            source = ElevationSource.MANUAL_USER
        )
        val sampleLap = LapData(
            workoutId = 99L,
            lapNr = 1L,
            timeTotalS = 300,
            distanceTotalM = 1500.0,
            speedAverageMps = 5.0,
            name = "Lap 1",
            description = null
        )
        val mockWorkout = mockk<WorkoutData>(relaxed = true) {
            every { id } returns 99L
            every { bSportType } returns BSportType.BIKE
            every { mapPolyline } returns "_p~iF~ps|U_ulLnnqC_mqNvxq|@"
            every { encodedDistances } returns ""
            every { laps } returns listOf(sampleLap)
        }

        composeRule.setContent {
            ATrainingTrackerTheme {
                Column(modifier = Modifier.width(360.dp)) {
                    LocationMiniMap(
                        latLng = MONACO_CENTER,
                        radius = 75.0,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(120.dp)
                    )
                    EditKnownLocationSheetContent(
                        location = sampleLocation,
                        isMetric = true,
                        showMap = true,
                        onConfirm = { _, _, _, _, _, _ -> },
                        onDismiss = {}
                    )
                    ManualClusterScreen(
                        viewModel = mockClusterVm,
                        onBack = {}
                    )
                    LapEditBottomSheet(
                        workoutData = mockWorkout,
                        initialLapNr = 1L,
                        isPlayServiceAvailable = true,
                        onDismissRequest = {},
                        onSaveLap = { _, _, _ -> }
                    )
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("Port Hercule").assertExists()
        composeRule.onNodeWithText(context.getString(R.string.cluster_manual_title)).assertExists()
    }

    private companion object {
        val MONACO_BOUNDS = OfflineMapBounds(
            minLat = 43.72,
            minLon = 7.40,
            maxLat = 43.76,
            maxLon = 7.45
        )
        val MONACO_CENTER = LatLng(43.7384, 7.4246)
        val MUNICH_CENTER = LatLng(48.1372, 11.5761)

        fun buildSyntheticMapsforgeHeader(
            version: Int = 5,
            creationDateMs: Long = 1764028800000L,
            minLat: Double,
            minLon: Double,
            maxLat: Double,
            maxLon: Double
        ): ByteArray {
            val out = ByteArrayOutputStream(64)
            DataOutputStream(out).use { data ->
                data.write(OfflineMapHeaderParser.MAGIC_STRING.toByteArray(Charsets.US_ASCII))
                data.writeInt(40)
                data.writeInt(version)
                data.writeLong(60L)
                data.writeLong(creationDateMs)
                data.writeInt((minLat * 1_000_000.0).toInt())
                data.writeInt((minLon * 1_000_000.0).toInt())
                data.writeInt((maxLat * 1_000_000.0).toInt())
                data.writeInt((maxLon * 1_000_000.0).toInt())
            }
            return out.toByteArray()
        }
    }
}
