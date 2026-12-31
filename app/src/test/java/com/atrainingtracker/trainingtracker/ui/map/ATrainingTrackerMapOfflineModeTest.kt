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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.map.offline.MapBaseSource
import com.atrainingtracker.trainingtracker.ui.map.offline.MapsforgeOfflineTileProvider
import com.atrainingtracker.trainingtracker.ui.map.offline.OFFLINE_OSM_ATTRIBUTION_TEST_TAG
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineBaseMapState
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineMapBounds
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineMapHeaderParser
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineMapPreferences
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineMapStorage
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineMapTileProviderManager
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineOsmAttributionBadge
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineOsmAttributionOverlay
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineVectorTileEngine
import com.atrainingtracker.trainingtracker.ui.map.offline.rememberOfflineBaseMapState
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
import com.google.maps.android.compose.CameraPositionState
import com.google.maps.android.compose.MapType
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File

/**
 * Behavioral Compose UI & unit verification suite for `ATrainingTrackerMap` offline base-map mode,
 * z-order invariants, target-coverage Google Maps fallback (`ATT-11066`), pan-isolation stability,
 * and OSM attribution badge (`REQ-MAP-071.5`, `TST-MAP-074.3`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ATrainingTrackerMapOfflineModeTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        context.getSharedPreferences(OfflineMapPreferences.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        OfflineMapPreferences.resetForTesting()
        OfflineMapTileProviderManager.resetForTesting()
    }

    @After
    fun tearDown() {
        OfflineMapTileProviderManager.resetForTesting()
        OfflineMapPreferences.resetForTesting()
        OfflineMapStorage.getMapsDirectory(context, createIfMissing = false)
            ?.listFiles()
            ?.forEach { it.delete() }
    }

    @Test
    @Tst("TST-MAP-074.3")
    fun isOfflineOsmActive_requiresBothOfflineSourceAndAtLeastOneMapFile() {
        assertFalse(isOfflineOsmActive(MapBaseSource.GOOGLE, 0))
        assertFalse(isOfflineOsmActive(MapBaseSource.GOOGLE, 2))
        assertFalse(isOfflineOsmActive(MapBaseSource.OFFLINE_OSM, 0))
        assertTrue(isOfflineOsmActive(MapBaseSource.OFFLINE_OSM, 1))
        assertTrue(isOfflineOsmActive(MapBaseSource.OFFLINE_OSM, 3))
        assertFalse(isOfflineOsmActive(MapBaseSource.OFFLINE_OSM, 3, isTargetCovered = false))
    }

    @Test
    @Tst("TST-MAP-074.3")
    fun resolveOfflineAwareMapProperties_activatesMapTypeNoneAndFallsBackCleanly() {
        // Active OFFLINE_OSM + >= 1 installed map -> MapType.NONE regardless of dark mode or mapTypeOverride
        val offlineLight = resolveOfflineAwareMapProperties(
            baseSource = MapBaseSource.OFFLINE_OSM,
            installedMapCount = 1,
            isDark = false,
            context = context,
            mapTypeOverride = MapType.SATELLITE
        )
        assertEquals(MapType.NONE, offlineLight.mapType)
        assertNull(offlineLight.mapStyleOptions)

        val offlineDark = resolveOfflineAwareMapProperties(
            baseSource = MapBaseSource.OFFLINE_OSM,
            installedMapCount = 2,
            isDark = true,
            context = context
        )
        assertEquals(MapType.NONE, offlineDark.mapType)
        assertNull(offlineDark.mapStyleOptions)

        // Zero installed maps -> graceful fallback to configured Google base map
        val fallbackSatellite = resolveOfflineAwareMapProperties(
            baseSource = MapBaseSource.OFFLINE_OSM,
            installedMapCount = 0,
            isDark = false,
            context = context,
            mapTypeOverride = MapType.SATELLITE
        )
        assertEquals(MapType.SATELLITE, fallbackSatellite.mapType)

        val fallbackDark = resolveOfflineAwareMapProperties(
            baseSource = MapBaseSource.OFFLINE_OSM,
            installedMapCount = 0,
            isDark = true,
            context = context
        )
        assertEquals(MapType.NORMAL, fallbackDark.mapType)
        assertNotNull(fallbackDark.mapStyleOptions)

        // Switching back to GOOGLE restores explicit WorkoutBaseMapType / Light TERRAIN
        val restoredGoogleTerrain = resolveOfflineAwareMapProperties(
            baseSource = MapBaseSource.GOOGLE,
            installedMapCount = 2,
            isDark = false,
            context = context
        )
        assertEquals(MapType.TERRAIN, restoredGoogleTerrain.mapType)
        assertNull(restoredGoogleTerrain.mapStyleOptions)

        // Uncovered target with OFFLINE_OSM + installed maps -> falls back cleanly to Google Maps
        val uncoveredLight = resolveOfflineAwareMapProperties(
            baseSource = MapBaseSource.OFFLINE_OSM,
            installedMapCount = 4,
            isDark = false,
            context = context,
            isTargetCovered = false
        )
        assertEquals(MapType.TERRAIN, uncoveredLight.mapType)
        assertNull(uncoveredLight.mapStyleOptions)

        val uncoveredDark = resolveOfflineAwareMapProperties(
            baseSource = MapBaseSource.OFFLINE_OSM,
            installedMapCount = 4,
            isDark = true,
            context = context,
            isTargetCovered = false
        )
        assertEquals(MapType.NORMAL, uncoveredDark.mapType)
        assertNotNull(uncoveredDark.mapStyleOptions)
    }

    @Test
    @Tst("TST-MAP-074.3")
    fun offlineBaseTileZIndex_sitsStrictlyBeneathAllMapOverlays() {
        val defaultStyle = MapStyle()
        assertEquals(-100f, OFFLINE_BASE_TILE_Z_INDEX)
        assertTrue("Offline tiles must render below heatmaps (z=0f)", OFFLINE_BASE_TILE_Z_INDEX < 0f)
        assertTrue(
            "Offline tiles must render below segment X-Ray base (z=4f)",
            OFFLINE_BASE_TILE_Z_INDEX < defaultStyle.segmentBaseZIndex
        )
        assertTrue(
            "Segment X-Ray base (z=4f) must sit strictly above heatmaps (z=0f) and below climb X-Ray base (z=4.5f)",
            0f < defaultStyle.segmentBaseZIndex && defaultStyle.segmentBaseZIndex < defaultStyle.climbBaseZIndex
        )
        assertTrue(
            "Climb X-Ray base (z=4.5f) must sit strictly above segment base (z=4f) and below unselected routes (z=5f)",
            defaultStyle.segmentBaseZIndex < defaultStyle.climbBaseZIndex &&
                defaultStyle.climbBaseZIndex < defaultStyle.routeUnselectedZIndex
        )
        assertTrue("Offline tiles must render below live track (z=5f)", OFFLINE_BASE_TILE_Z_INDEX < 5f)
        assertTrue("Offline tiles must render below tracks", OFFLINE_BASE_TILE_Z_INDEX < defaultStyle.trackBaseZIndex)
        assertTrue("Offline tiles must render below routes", OFFLINE_BASE_TILE_Z_INDEX < defaultStyle.routeUnselectedZIndex)
        assertTrue("Offline tiles must render below climbs", OFFLINE_BASE_TILE_Z_INDEX < defaultStyle.climbZIndex)
        assertTrue("Offline tiles must render below segments", OFFLINE_BASE_TILE_Z_INDEX < defaultStyle.segmentZIndex)
        assertTrue("Offline tiles must render below user location", OFFLINE_BASE_TILE_Z_INDEX < defaultStyle.userLocationZIndex)
    }

    @Test
    @Tst("TST-MAP-074.3")
    fun offlineOsmAttributionBadge_rendersOdblCreditAndTogglesConditionallyInCompose() {
        var source by mutableStateOf(MapBaseSource.GOOGLE)
        var installedCount by mutableStateOf(1)

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Box(modifier = Modifier.size(360.dp, 240.dp)) {
                    if (isOfflineOsmActive(source, installedCount)) {
                        OfflineOsmAttributionBadge(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(PaddingValues(bottom = 16.dp))
                                .padding(end = 8.dp, bottom = 8.dp)
                        )
                    }
                }
            }
        }

        // Hidden under GOOGLE
        composeRule.onNodeWithTag(OFFLINE_OSM_ATTRIBUTION_TEST_TAG).assertDoesNotExist()

        // Visible under OFFLINE_OSM + >= 1 map
        composeRule.runOnIdle { source = MapBaseSource.OFFLINE_OSM }
        composeRule.onNodeWithTag(OFFLINE_OSM_ATTRIBUTION_TEST_TAG)
            .assertIsDisplayed()
            .assertTextEquals("© OpenStreetMap contributors")

        // Hidden when 0 installed maps trigger fallback to Google
        composeRule.runOnIdle { installedCount = 0 }
        composeRule.onNodeWithTag(OFFLINE_OSM_ATTRIBUTION_TEST_TAG).assertDoesNotExist()
    }

    @Test
    @Tst("TST-MAP-074.3")
    fun resolveMapCoverageTarget_isolatesExplicitBoundsEntityLayersAndCameraModes() {
        val scope = MapContentScopeImpl(
            zoomFocus = MapZoomFocus.FIT_PRIMARY,
            primaryColor = androidx.compose.ui.graphics.Color.Blue,
            context = context,
            directionIcons = Triple(null, null, null),
            bSportType = BSportType.BIKE
        )

        // Entity-focused FIT_PRIMARY collects segment, route, track, and marker points
        scope.collect {
            segments(
                listOf(
                    MapSegment(
                        stravaId = 101L,
                        name = "Alpe d'Huez",
                        bSportType = BSportType.BIKE,
                        path = listOf(
                            PathPoint(0.0, ALPE_DHUEZ_START, 740.0),
                            PathPoint(13800.0, ALPE_DHUEZ_SUMMIT, 1850.0)
                        )
                    )
                )
            )
            markers(
                listOf(
                    LocationMarker(position = ALPE_DHUEZ_SUMMIT, iconResId = R.drawable.bsport_bike)
                )
            )
        }
        val fitPrimaryTarget = resolveMapCoverageTarget(
            zoomFocus = MapZoomFocus.FIT_PRIMARY,
            initialBounds = null,
            scopePoints = scope.extractCoverageTargetPoints(),
            currentLocation = STUTTGART_CENTER,
            initialLocation = STUTTGART_CENTER,
            initialCameraTarget = STUTTGART_CENTER
        )
        assertNull(fitPrimaryTarget.targetBounds)
        assertEquals(3, fitPrimaryTarget.targetPoints.size)
        assertEquals(STUTTGART_CENTER, fitPrimaryTarget.initialUnfittedCameraTarget)

        // EXPLICIT_BOUNDS uses authoritative initialBounds alone so global background segments do not leak
        val explicitTarget = resolveMapCoverageTarget(
            zoomFocus = MapZoomFocus.EXPLICIT_BOUNDS,
            initialBounds = ALPE_DHUEZ_BOUNDS,
            scopePoints = listOf(STUTTGART_CENTER),
            currentLocation = STUTTGART_CENTER,
            initialLocation = STUTTGART_CENTER,
            initialCameraTarget = null
        )
        assertEquals(ALPE_DHUEZ_BOUNDS, explicitTarget.targetBounds)
        assertTrue(explicitTarget.targetPoints.isEmpty())

        // FOLLOW_ME / LOCAL_SEGMENTS ignore global DB segments and track active user/camera location
        val followMeTarget = resolveMapCoverageTarget(
            zoomFocus = MapZoomFocus.FOLLOW_ME,
            initialBounds = null,
            scopePoints = listOf(STUTTGART_CENTER),
            currentLocation = ALPE_DHUEZ_SUMMIT,
            initialLocation = STUTTGART_CENTER,
            initialCameraTarget = STUTTGART_CENTER
        )
        assertEquals(listOf(ALPE_DHUEZ_SUMMIT), followMeTarget.targetPoints)
        assertNull(followMeTarget.initialUnfittedCameraTarget)
    }

    @Test
    @Tst("TST-MAP-074.3")
    fun rememberOfflineBaseMapState_fallsBackToGoogleForUncoveredSegmentAndRendersOsmWhenCovered() {
        installSyntheticGermanyAustriaMaps()

        var targetBounds by mutableStateOf<LatLngBounds?>(ALPE_DHUEZ_BOUNDS)
        var targetPoints by mutableStateOf<List<LatLng>>(emptyList())
        var initialUnfittedSeed by mutableStateOf<LatLng?>(null)
        var isDark by mutableStateOf(false)
        val cameraPositionState = CameraPositionState(
            position = CameraPosition.fromLatLngZoom(LatLng(0.0, 0.0), 10f)
        )
        var capturedState: OfflineBaseMapState? = null

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = isDark) {
                val state = rememberOfflineBaseMapState(
                    isDark = isDark,
                    targetPoints = targetPoints,
                    targetBounds = targetBounds,
                    cameraPositionState = cameraPositionState,
                    checkTargetCoverage = true,
                    coveredWhenNoTargetGeometry = false,
                    initialUnfittedCameraTarget = initialUnfittedSeed,
                    preferCameraWhenPannedAway = true
                )
                capturedState = state
                Box(modifier = Modifier.size(320.dp, 200.dp)) {
                    OfflineOsmAttributionOverlay(state)
                }
            }
        }

        // 1. Alpe d'Huez (France) outside Germany/Austria .map bounds -> Google Maps fallback
        composeRule.waitForIdle()
        val alpeLight = requireNotNull(capturedState)
        assertFalse("Uncovered France segment must not activate Offline OSM", alpeLight.offlineOsmActive)
        assertFalse(alpeLight.isTargetCovered)
        assertEquals(MapType.TERRAIN, alpeLight.mapProperties.mapType)
        composeRule.onNodeWithTag(OFFLINE_OSM_ATTRIBUTION_TEST_TAG).assertDoesNotExist()

        // Dark mode while uncovered -> Google Maps MapType.NORMAL + dark style
        composeRule.runOnIdle { isDark = true }
        composeRule.waitForIdle()
        val alpeDark = requireNotNull(capturedState)
        assertFalse(alpeDark.offlineOsmActive)
        assertEquals(MapType.NORMAL, alpeDark.mapProperties.mapType)
        assertNotNull(alpeDark.mapProperties.mapStyleOptions)

        // 2. Switching to Stuttgart segment inside Baden-Württemberg .map -> Offline OSM active
        composeRule.runOnIdle {
            isDark = false
            targetBounds = STUTTGART_BOUNDS
            cameraPositionState.position = CameraPosition.fromLatLngZoom(STUTTGART_CENTER, 14f)
        }
        composeRule.waitForIdle()
        val stuttgartState = requireNotNull(capturedState)
        assertTrue("Covered Stuttgart segment must activate Offline OSM", stuttgartState.offlineOsmActive)
        assertTrue(stuttgartState.isTargetCovered)
        assertEquals(MapType.NONE, stuttgartState.mapProperties.mapType)
        composeRule.onNodeWithTag(OFFLINE_OSM_ATTRIBUTION_TEST_TAG).assertIsDisplayed()

        // 3. Dynamic pan out of covered Germany bounds into France -> falls back to Google Maps
        composeRule.runOnIdle {
            cameraPositionState.position = CameraPosition.fromLatLngZoom(ALPE_DHUEZ_SUMMIT, 13f)
        }
        composeRule.waitForIdle()
        val pannedToFrance = requireNotNull(capturedState)
        assertFalse("Panning camera to uncovered France must fall back to Google Maps", pannedToFrance.offlineOsmActive)
        assertEquals(MapType.TERRAIN, pannedToFrance.mapProperties.mapType)
        composeRule.onNodeWithTag(OFFLINE_OSM_ATTRIBUTION_TEST_TAG).assertDoesNotExist()

        // 4. FIT_PRIMARY workout in France with stale Germany seed camera -> stays Google Maps on frame 1
        composeRule.runOnIdle {
            targetBounds = null
            targetPoints = listOf(ALPE_DHUEZ_START, ALPE_DHUEZ_SUMMIT)
            initialUnfittedSeed = STUTTGART_CENTER
            cameraPositionState.position = CameraPosition.fromLatLngZoom(STUTTGART_CENTER, 12f)
        }
        composeRule.waitForIdle()
        val unfittedSeedState = requireNotNull(capturedState)
        assertFalse(
            "Un-fitted initial seed camera in Germany must not override uncovered France workout",
            unfittedSeedState.offlineOsmActive
        )
        assertEquals(MapType.TERRAIN, unfittedSeedState.mapProperties.mapType)

        // 5. Partial overlap cross-border route (starts in Germany, ends in France) -> Offline OSM active
        composeRule.runOnIdle {
            initialUnfittedSeed = null
            targetPoints = listOf(KEHL_DE, STRASBOURG_FR)
            cameraPositionState.position = CameraPosition.fromLatLngZoom(STRASBOURG_FR, 12f)
        }
        composeRule.waitForIdle()
        val partialOverlapState = requireNotNull(capturedState)
        assertTrue(
            "Partially overlapping DE-FR route must keep Offline OSM active while viewing the entity",
            partialOverlapState.offlineOsmActive
        )
        assertEquals(MapType.NONE, partialOverlapState.mapProperties.mapType)

        // 6. Empty geometry + Null-Island camera -> safe fallback to Google Maps; valid Germany camera -> OSM
        composeRule.runOnIdle {
            targetBounds = null
            targetPoints = emptyList()
            cameraPositionState.position = CameraPosition.fromLatLngZoom(LatLng(0.0, 0.0), 2f)
        }
        composeRule.waitForIdle()
        assertFalse(requireNotNull(capturedState).offlineOsmActive)
        assertEquals(MapType.TERRAIN, requireNotNull(capturedState).mapProperties.mapType)

        composeRule.runOnIdle {
            cameraPositionState.position = CameraPosition.fromLatLngZoom(STUTTGART_CENTER, 13f)
        }
        composeRule.waitForIdle()
        assertTrue(requireNotNull(capturedState).offlineOsmActive)
        assertEquals(MapType.NONE, requireNotNull(capturedState).mapProperties.mapType)
    }

    @Test
    @Tst("TST-MAP-074.3")
    fun rememberOfflineBaseMapState_triggersZeroRecompositionsAcross100PanFramesWithinSameCoverage() {
        installSyntheticGermanyAustriaMaps()

        val cameraPositionState = CameraPositionState(
            position = CameraPosition.fromLatLngZoom(STUTTGART_CENTER, 14f)
        )
        var recompositionCount = 0
        var lastOfflineActive = false

        composeRule.setContent {
            val state = rememberOfflineBaseMapState(
                isDark = false,
                targetPoints = listOf(STUTTGART_CENTER),
                cameraPositionState = cameraPositionState,
                checkTargetCoverage = true,
                coveredWhenNoTargetGeometry = false,
                preferCameraWhenPannedAway = true
            )
            recompositionCount++
            lastOfflineActive = state.offlineOsmActive
        }

        composeRule.waitForIdle()
        val baselineRecompositions = recompositionCount
        assertTrue(lastOfflineActive)

        // 100 pan/zoom frames remaining inside Baden-Württemberg -> 0 additional recompositions
        for (frame in 1..100) {
            composeRule.runOnIdle {
                cameraPositionState.position = CameraPosition.fromLatLngZoom(
                    LatLng(48.77 + frame * 0.001, 9.18 + frame * 0.001),
                    14f + (frame % 10) * 0.05f
                )
            }
        }
        composeRule.waitForIdle()
        assertEquals(
            "Panning inside installed .map bounds must trigger zero recompositions",
            baselineRecompositions,
            recompositionCount
        )
        assertTrue(lastOfflineActive)

        // Crossing out of installed bounds into Alpe d'Huez -> exactly 1 recomposition
        composeRule.runOnIdle {
            cameraPositionState.position = CameraPosition.fromLatLngZoom(ALPE_DHUEZ_SUMMIT, 13f)
        }
        composeRule.waitForIdle()
        assertEquals(baselineRecompositions + 1, recompositionCount)
        assertFalse(lastOfflineActive)

        // 50 further pan frames inside uncovered France -> 0 additional recompositions
        for (frame in 1..50) {
            composeRule.runOnIdle {
                cameraPositionState.position = CameraPosition.fromLatLngZoom(
                    LatLng(45.09 + frame * 0.002, 6.07 + frame * 0.002),
                    13f
                )
            }
        }
        composeRule.waitForIdle()
        assertEquals(
            "Panning inside uncovered region must trigger zero additional recompositions",
            baselineRecompositions + 1,
            recompositionCount
        )
        assertFalse(lastOfflineActive)
    }

    private fun installSyntheticGermanyAustriaMaps() {
        OfflineMapPreferences.setBaseSource(context, MapBaseSource.OFFLINE_OSM)
        val mapsDir = OfflineMapStorage.getMapsDirectory(context, createIfMissing = true)!!
        File(mapsDir, "baden-wuerttemberg.map").writeBytes(
            buildSyntheticMapsforgeHeader(
                minLat = BADEN_WUERTTEMBERG_BOUNDS.minLat,
                minLon = BADEN_WUERTTEMBERG_BOUNDS.minLon,
                maxLat = BADEN_WUERTTEMBERG_BOUNDS.maxLat,
                maxLon = BADEN_WUERTTEMBERG_BOUNDS.maxLon
            )
        )
        File(mapsDir, "austria.map").writeBytes(
            buildSyntheticMapsforgeHeader(
                minLat = AUSTRIA_BOUNDS.minLat,
                minLon = AUSTRIA_BOUNDS.minLon,
                maxLat = AUSTRIA_BOUNDS.maxLat,
                maxLon = AUSTRIA_BOUNDS.maxLon
            )
        )
        val fakeEngine = object : OfflineVectorTileEngine {
            override val loadedMapCount: Int = 2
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
            customBounds = listOf(BADEN_WUERTTEMBERG_BOUNDS, AUSTRIA_BOUNDS)
        )
        OfflineMapTileProviderManager.reload(context)
    }

    private companion object {
        val BADEN_WUERTTEMBERG_BOUNDS = OfflineMapBounds(
            minLat = 47.53,
            minLon = 7.51,
            maxLat = 49.79,
            maxLon = 10.50
        )
        val AUSTRIA_BOUNDS = OfflineMapBounds(
            minLat = 46.37,
            minLon = 9.53,
            maxLat = 49.02,
            maxLon = 17.16
        )
        val STUTTGART_CENTER = LatLng(48.7758, 9.1829)
        val STUTTGART_BOUNDS = LatLngBounds(LatLng(48.75, 9.14), LatLng(48.80, 9.22))
        val ALPE_DHUEZ_START = LatLng(45.0558, 6.0303)
        val ALPE_DHUEZ_SUMMIT = LatLng(45.0924, 6.0699)
        val ALPE_DHUEZ_BOUNDS = LatLngBounds(LatLng(45.05, 6.02), LatLng(45.10, 6.08))
        val KEHL_DE = LatLng(48.5712, 7.8124)
        val STRASBOURG_FR = LatLng(48.5734, 7.4500)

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
