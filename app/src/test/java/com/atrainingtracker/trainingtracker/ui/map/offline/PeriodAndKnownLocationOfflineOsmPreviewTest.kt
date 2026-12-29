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
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.MyUnits
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.WorkoutCluster
import com.atrainingtracker.trainingtracker.elevation.ElevationSource
import com.atrainingtracker.trainingtracker.repositories.KnownLocationItem
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.PeriodSummary
import com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.PeriodSummaryCard
import com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.PeriodType
import com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.SportStats
import com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.clearPeriodCardMapStateCache
import com.atrainingtracker.trainingtracker.ui.knownlocations.KnownLocationZoomMath
import com.atrainingtracker.trainingtracker.ui.knownlocations.KnownLocationsListContent
import com.atrainingtracker.trainingtracker.ui.knownlocations.KnownLocationsUiState
import com.atrainingtracker.trainingtracker.ui.knownlocations.SportStartsCount
import com.atrainingtracker.trainingtracker.ui.map.GoogleMapsAvailabilityGuard
import com.atrainingtracker.trainingtracker.ui.map.MapMemoryTrimHelper
import com.atrainingtracker.trainingtracker.ui.map.TrackType
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.PolyUtil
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
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow

/**
 * Unit & behavioral Robolectric Compose UI verification suite for Offline OpenStreetMap previews
 * in [PeriodSummaryCard] (`REQ-MAP-078.6`, `TST-MAP-078.6`) and [KnownLocationsListContent]
 * (`REQ-MAP-078.7`, `TST-MAP-078.7`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xhdpi")
class PeriodAndKnownLocationOfflineOsmPreviewTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(OfflineMapPreferences.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
        OfflineMapPreferences.resetForTesting()
        OfflineMapGraphicInitializer.resetForTesting()
        OfflineMapTileProviderManager.resetForTesting()
        OfflineOsmPreviewTileCache.resetForTesting()
        OfflineOsmPreviewMarkerCache.clear()
        GoogleMapsAvailabilityGuard.resetForTesting()
        clearPeriodCardMapStateCache()
        TrainingApplication.setUnitForTesting(MyUnits.METRIC)
    }

    @After
    fun tearDown() {
        clearPeriodCardMapStateCache()
        OfflineOsmPreviewTileCache.resetForTesting()
        OfflineOsmPreviewMarkerCache.clear()
        OfflineMapTileProviderManager.resetForTesting()
        OfflineMapGraphicInitializer.resetForTesting()
        OfflineMapPreferences.resetForTesting()
        GoogleMapsAvailabilityGuard.resetForTesting()
        OfflineMapStorage.getMapsDirectory(context, createIfMissing = false)
            ?.listFiles()
            ?.forEach { it.delete() }
    }

    @Test
    @Tst("TST-MAP-078.7")
    fun geofenceRadiusPixelProjection_scalesAccuratelyAcrossLatitudesZoomsAndRadii() {
        val density = 2f
        val widthPx = (175f * density).toInt()
        val heightPx = (120f * density).toInt()

        val latitudes = listOf(0.0, 43.7384, 48.137154, 59.9139)
        val fixedZoom = 11.5f
        val radiusMeters = 500.0

        val radiiAtFixedZoom = latitudes.map { lat ->
            val vp = OfflineOsmPreviewProjection.computeViewportForCenterZoom(
                center = LatLng(lat, 11.0),
                zoom = fixedZoom,
                widthPx = widthPx,
                heightPx = heightPx,
                density = density
            )!!
            val expectedMetersPerPx = (OfflineOsmPreviewProjection.EQUATOR_METERS_PER_BASE_PIXEL * cos(Math.toRadians(lat))) /
                (density.toDouble() * 2.0.pow(fixedZoom.toDouble()))
            val expectedPx = (radiusMeters / expectedMetersPerPx).toFloat()
            val actualPx = vp.metersToCanvasRadiusPx(lat, radiusMeters)
            assertEquals("Exact Mercator radius at lat=$lat", expectedPx, actualPx, 1e-3f)
            actualPx
        }
        for (i in 0 until radiiAtFixedZoom.lastIndex) {
            assertTrue(
                "Higher latitude must expand pixel radius (1/cos(lat)): ${radiiAtFixedZoom[i]} < ${radiiAtFixedZoom[i + 1]}",
                radiiAtFixedZoom[i] < radiiAtFixedZoom[i + 1]
            )
        }

        // +1 zoom doubles canvas pixel radius
        val z11 = OfflineOsmPreviewProjection.computeViewportForCenterZoom(
            LatLng(48.137, 11.576), 11f, widthPx, heightPx, density
        )!!
        val z12 = OfflineOsmPreviewProjection.computeViewportForCenterZoom(
            LatLng(48.137, 11.576), 12f, widthPx, heightPx, density
        )!!
        assertEquals(
            z11.metersToCanvasRadiusPx(48.137, 300.0) * 2f,
            z12.metersToCanvasRadiusPx(48.137, 300.0),
            1e-3f
        )

        // KnownLocationZoomMath target diameter ratio (0.35 * 120dp) matches inside unclamped range (1000m at Munich)
        val calibratedZoom = KnownLocationZoomMath.calculateThumbnailZoom(1000, 48.137154)
        val calibratedViewport = OfflineOsmPreviewProjection.computeViewportForCenterZoom(
            LatLng(48.137154, 11.576124), calibratedZoom, widthPx, heightPx, density
        )!!
        val diameterPx = calibratedViewport.metersToCanvasRadiusPx(48.137154, 1000.0) * 2f
        val expectedDiameterPx = KnownLocationZoomMath.TARGET_GEOFENCE_DIAMETER_RATIO * heightPx
        assertEquals(
            "1000m geofence diameter at calibrated zoom must match TARGET_GEOFENCE_DIAMETER_RATIO",
            expectedDiameterPx,
            diameterPx,
            0.5f
        )

        // Non-positive / non-finite radii return 0f cleanly
        assertEquals(0f, calibratedViewport.metersToCanvasRadiusPx(48.137, 0.0), 0f)
        assertEquals(0f, calibratedViewport.metersToCanvasRadiusPx(48.137, -50.0), 0f)
        assertEquals(0f, calibratedViewport.metersToCanvasRadiusPx(Double.NaN, 100.0), 0f)
        assertEquals(0f, calibratedViewport.metersToCanvasRadiusPx(48.137, Double.POSITIVE_INFINITY), 0f)
    }

    @Test
    @Tst("TST-MAP-078.6")
    fun periodSummaryCard_dayPolylineMode_rendersOfflineOsmWithoutPlayServicesAndDispatchesClick() {
        val tileCounter = AtomicInteger(0)
        val provider = installStubOfflineProvider(supported = true, dark = false, renderCounter = tileCounter)
        OfflineMapPreferences.setBaseSource(context, MapBaseSource.OFFLINE_OSM)

        val daySummary = sampleMonacoPeriodSummary(PeriodType.DAY, trackCount = 2)
        var clickedSummary: PeriodSummary? = null

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface {
                    PeriodSummaryCard(
                        summary = daySummary,
                        isPlayServiceAvailable = false,
                        onHeaderClick = {},
                        onMapClick = { s, _ -> clickedSummary = s },
                        onSportClick = { _, _ -> },
                        onLongestWorkoutClick = { _, _, _ -> }
                    )
                }
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            tileCounter.get() > 0 && OfflineOsmPreviewTileCache.entryCount() > 0
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(OFFLINE_OSM_PREVIEW_CANVAS_TEST_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(OFFLINE_OSM_ATTRIBUTION_TEST_TAG)
            .assertIsDisplayed()
            .assertTextEquals(context.getString(R.string.offline_map_osm_attribution))

        val bmp = composeRule.onNodeWithTag(OFFLINE_OSM_PREVIEW_CANVAS_TEST_TAG)
            .captureToImage()
            .asAndroidBitmap()
        val baseColor = LIGHT_TILE_BG_ARGB
        val trackColor = TrackType.BEST.color.toArgb()
        assertTrue(
            "DAY PeriodSummaryCard preview must contain stitched Mapsforge base tile pixels",
            bitmapContainsColorNear(bmp, baseColor, tolerance = 18)
        )
        assertTrue(
            "DAY PeriodSummaryCard preview must draw vector period polyline pixels",
            bitmapContainsColorNear(bmp, trackColor, tolerance = 35)
        )

        composeRule.onNodeWithTag(OFFLINE_OSM_PREVIEW_CANVAS_TEST_TAG).performClick()
        assertEquals(daySummary.sortKey, clickedSummary?.sortKey)
        assertEquals(1, provider.installedMapCount)
    }

    @Test
    @Tst("TST-MAP-078.6")
    fun periodSummaryCard_weekHeatmapMode_rendersMapsforgeBaseTilesBeneathHeatmapEvenOnBaseCacheHit() {
        val provider = installStubOfflineProvider(supported = true, dark = false)
        OfflineMapPreferences.setBaseSource(context, MapBaseSource.OFFLINE_OSM)

        // Pre-warm base tile cache at expected Monaco zoom levels to verify overlay tiles still render on cache hit
        val weekSummary = sampleMonacoPeriodSummary(PeriodType.WEEK, trackCount = 4)
        val monacoBounds = PolyUtil.decode(weekSummary.polylines.first()).let { pts ->
            com.google.android.gms.maps.model.LatLngBounds.Builder().apply {
                pts.forEach(::include)
            }.build()
        }
        val expectedViewport = OfflineOsmPreviewProjection.computeViewportForBounds(
            bounds = monacoBounds,
            widthPx = 792,
            heightPx = 500,
            paddingPx = 40,
            density = 2f
        )!!
        val lightPng = syntheticTilePng(isDark = false)
        val mutedProvider = OfflineMapTileProviderManager.getOrCreateProvider(
            context = context,
            sdkInt = 0,
            isDark = false,
            useMutedTheme = true
        )
        expectedViewport.tiles.forEach { t ->
            OfflineOsmPreviewTileCache.decodeAndPut(
                mutedProvider,
                mutedProvider.revision,
                false,
                t.x,
                t.y,
                t.zoom,
                lightPng
            )
        }

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface {
                    PeriodSummaryCard(
                        summary = weekSummary,
                        isPlayServiceAvailable = false,
                        onHeaderClick = {},
                        onMapClick = { _, _ -> },
                        onSportClick = { _, _ -> },
                        onLongestWorkoutClick = { _, _, _ -> }
                    )
                }
            }
        }

        // Wait until heatmap overlay pixels appear above the stitched base tiles
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            val node = runCatching {
                composeRule.onNodeWithTag(OFFLINE_OSM_PREVIEW_CANVAS_TEST_TAG).captureToImage().asAndroidBitmap()
            }.getOrNull() ?: return@waitUntil false
            bitmapContainsThermalHeatmapPixel(node)
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(OFFLINE_OSM_PREVIEW_CANVAS_TEST_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(OFFLINE_OSM_ATTRIBUTION_TEST_TAG).assertIsDisplayed()
        val bmp = composeRule.onNodeWithTag(OFFLINE_OSM_PREVIEW_CANVAS_TEST_TAG)
            .captureToImage()
            .asAndroidBitmap()
        assertTrue(
            "WEEK heatmap preview must preserve Mapsforge base tile pixels underneath heatmap",
            bitmapContainsColorNear(bmp, LIGHT_TILE_BG_ARGB, tolerance = 18)
        )
        assertTrue(
            "WEEK heatmap preview must composite thermal PolylineHeatmapTileProvider pixels on top",
            bitmapContainsThermalHeatmapPixel(bmp)
        )
    }

    @Test
    @Tst("TST-MAP-078.6")
    fun periodSummaryCard_uncoveredGoogleAndBorderMiss_fallBackWithoutOsmAttribution() {
        val supportsFlag = AtomicBoolean(true)
        val supportsProbes = AtomicInteger(0)
        installStubOfflineProvider(
            supported = supportsFlag,
            dark = AtomicBoolean(false),
            supportsProbeCounter = supportsProbes
        )
        OfflineMapPreferences.setBaseSource(context, MapBaseSource.OFFLINE_OSM)

        // 1. Uncovered Munich period when only Monaco is installed -> falls back
        var currentSummary by mutableStateOf(sampleMunichPeriodSummary(PeriodType.WEEK))
        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface {
                    PeriodSummaryCard(
                        summary = currentSummary,
                        isPlayServiceAvailable = true,
                        onHeaderClick = {},
                        onMapClick = { _, _ -> },
                        onSportClick = { _, _ -> },
                        onLongestWorkoutClick = { _, _, _ -> }
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(OFFLINE_OSM_PREVIEW_CANVAS_TEST_TAG).assertDoesNotExist()
        composeRule.onNodeWithTag(OFFLINE_OSM_ATTRIBUTION_TEST_TAG).assertDoesNotExist()

        // 2. Covered Monaco period but MapBaseSource.GOOGLE -> falls back
        OfflineMapPreferences.setBaseSource(context, MapBaseSource.GOOGLE)
        composeRule.runOnIdle { currentSummary = sampleMonacoPeriodSummary(PeriodType.DAY, trackCount = 1) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(OFFLINE_OSM_PREVIEW_CANVAS_TEST_TAG).assertDoesNotExist()
        composeRule.onNodeWithTag(OFFLINE_OSM_ATTRIBUTION_TEST_TAG).assertDoesNotExist()

        // 3. Covered header bounds, OFFLINE_OSM, but all tiles report supportsTile == false (border overhang) -> falls back
        supportsFlag.set(false)
        supportsProbes.set(0)
        OfflineMapPreferences.setBaseSource(context, MapBaseSource.OFFLINE_OSM)
        composeRule.runOnIdle { currentSummary = sampleMonacoPeriodSummary(PeriodType.DAY, trackCount = 2) }
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            supportsProbes.get() > 0 &&
                composeRule.onAllNodes(androidx.compose.ui.test.hasTestTag(OFFLINE_OSM_PREVIEW_CANVAS_TEST_TAG))
                    .fetchSemanticsNodes().isEmpty()
        }
        composeRule.onNodeWithTag(OFFLINE_OSM_ATTRIBUTION_TEST_TAG).assertDoesNotExist()
    }

    @Test
    @Tst("TST-MAP-078.7")
    fun knownLocationsScreen_coveredCard_rendersOfflineOsmGeofenceHeartCompactAttributionAndDarkSync() {
        val tileCounter = AtomicInteger(0)
        val darkFlag = AtomicBoolean(false)
        installStubOfflineProvider(supported = AtomicBoolean(true), dark = darkFlag, renderCounter = tileCounter)
        OfflineMapPreferences.setBaseSource(context, MapBaseSource.OFFLINE_OSM)

        val monacoItem = KnownLocationItem(
            id = 42L,
            name = "Port Hercule",
            altitude = 12.0,
            radius = 650,
            latLng = LatLng(43.7384, 7.4246),
            hitCount = 18,
            isLocked = true,
            source = ElevationSource.MANUAL_USER,
            isHome = true
        )
        val uiState = KnownLocationsUiState(
            locations = listOf(monacoItem),
            filteredLocations = listOf(monacoItem),
            startsByLocationId = mapOf(42L to 18),
            sportStartsByLocationId = mapOf(42L to SportStartsCount(bike = 12, run = 6, other = 0)),
            isMetric = true
        )
        var darkTheme by mutableStateOf(false)
        var showOnMapClicks = 0

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = darkTheme) {
                Surface {
                    Box(modifier = Modifier.width(360.dp)) {
                        KnownLocationsListContent(
                            uiState = uiState,
                            onEdit = {},
                            onShowOnMap = { showOnMapClicks++ },
                            onDelete = {}
                        )
                    }
                }
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            tileCounter.get() > 0 && OfflineOsmPreviewTileCache.entryCount() > 0
        }
        composeRule.waitForIdle()

        val previewNode = composeRule.onNodeWithTag("location_map_preview_42", useUnmergedTree = true)
        previewNode.assertIsDisplayed()
        val bounds = previewNode.getUnclippedBoundsInRoot()
        assertEquals("Thumbnail width must remain 175.dp", 175f, bounds.right.value - bounds.left.value, 0.5f)
        assertEquals("Thumbnail height must remain 120.dp", 120f, bounds.bottom.value - bounds.top.value, 0.5f)

        composeRule.onNodeWithTag(OFFLINE_OSM_PREVIEW_CANVAS_TEST_TAG, useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag(OFFLINE_OSM_ATTRIBUTION_TEST_TAG)
            .assertIsDisplayed()
            .assertTextEquals(context.getString(R.string.offline_map_osm_attribution_compact))

        val lightBmp = composeRule.onNodeWithTag(OFFLINE_OSM_PREVIEW_CANVAS_TEST_TAG, useUnmergedTree = true)
            .captureToImage()
            .asAndroidBitmap()
        assertTrue(
            "KnownLocation thumbnail must contain stitched Mapsforge base tile pixels",
            bitmapContainsColorNear(lightBmp, LIGHT_TILE_BG_ARGB, tolerance = 18)
        )
        assertTrue(
            "KnownLocation thumbnail must draw geofence stroke pixels around center",
            bitmapContainsColorNear(lightBmp, TTColor.GeofenceStroke.toArgb(), tolerance = 45)
        )
        assertTrue(
            "KnownLocation thumbnail must draw centered heart marker above geofence circle",
            bitmapCenterContainsColorNear(lightBmp, TTColor.GeofencePin.toArgb(), radiusPx = 18, tolerance = 50)
        )
        assertTrue(
            "CenteredHeart bitmap must be cached in OfflineOsmPreviewMarkerCache",
            OfflineOsmPreviewMarkerCache.size() > 0
        )

        // Click callback dispatches cleanly
        composeRule.onNodeWithTag(OFFLINE_OSM_PREVIEW_CANVAS_TEST_TAG, useUnmergedTree = true).performClick()
        assertEquals(1, showOnMapClicks)

        // Dark mode theme switch triggers live theme hot-swap and updates rendered canvas to dark tile palette cleanly
        darkFlag.set(true)
        composeRule.runOnIdle { darkTheme = true }
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            val bmp = runCatching {
                composeRule.onNodeWithTag(OFFLINE_OSM_PREVIEW_CANVAS_TEST_TAG, useUnmergedTree = true)
                    .captureToImage()
                    .asAndroidBitmap()
            }.getOrNull() ?: return@waitUntil false
            bitmapContainsColorNear(bmp, TTColor.DarkMapCanvas.toArgb(), tolerance = 15)
        }

        // Memory trim evicts cached CenteredHeart marker cleanly
        MapMemoryTrimHelper.onLowMemory()
        assertEquals(0, OfflineOsmPreviewMarkerCache.size())
    }

    @Test
    @Tst("TST-MAP-078.7")
    fun knownLocationsScreen_uncoveredGoogleAndBorderMiss_fallBackCleanlyWithoutOsmAttribution() {
        val supportsFlag = AtomicBoolean(true)
        val supportsProbes = AtomicInteger(0)
        installStubOfflineProvider(
            supported = supportsFlag,
            dark = AtomicBoolean(false),
            supportsProbeCounter = supportsProbes
        )
        OfflineMapPreferences.setBaseSource(context, MapBaseSource.OFFLINE_OSM)

        val munichItem = KnownLocationItem(
            id = 7L,
            name = "Olympiapark",
            altitude = 520.0,
            radius = 200,
            latLng = LatLng(48.137154, 11.576124),
            hitCount = 10,
            isLocked = true,
            source = ElevationSource.MANUAL_USER
        )
        val monacoItem = KnownLocationItem(
            id = 8L,
            name = "Monte Carlo",
            altitude = 35.0,
            radius = 200,
            latLng = LatLng(43.7384, 7.4246),
            hitCount = 5,
            isLocked = true,
            source = ElevationSource.MANUAL_USER
        )

        var activeItem by mutableStateOf(munichItem)
        var mapClicks = 0

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface {
                    Box(modifier = Modifier.width(360.dp)) {
                        KnownLocationsListContent(
                            uiState = KnownLocationsUiState(
                                locations = listOf(activeItem),
                                filteredLocations = listOf(activeItem),
                                isMetric = true
                            ),
                            onEdit = {},
                            onShowOnMap = { mapClicks++ },
                            onDelete = {}
                        )
                    }
                }
            }
        }

        // 1. Uncovered Munich location -> falls back cleanly (no OSM canvas/attribution, click still works)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("location_map_preview_7", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag(OFFLINE_OSM_PREVIEW_CANVAS_TEST_TAG, useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag(OFFLINE_OSM_ATTRIBUTION_TEST_TAG, useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("location_map_preview_7", useUnmergedTree = true).performClick()
        assertEquals(1, mapClicks)

        // 2. Covered Monaco location with MapBaseSource.GOOGLE -> falls back cleanly
        OfflineMapPreferences.setBaseSource(context, MapBaseSource.GOOGLE)
        composeRule.runOnIdle { activeItem = monacoItem }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("location_map_preview_8", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag(OFFLINE_OSM_PREVIEW_CANVAS_TEST_TAG, useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag(OFFLINE_OSM_ATTRIBUTION_TEST_TAG, useUnmergedTree = true).assertDoesNotExist()

        // 3. Covered header bounds, OFFLINE_OSM, but supportsTile == false (border overhang) -> falls back cleanly
        supportsFlag.set(false)
        supportsProbes.set(0)
        OfflineMapPreferences.setBaseSource(context, MapBaseSource.OFFLINE_OSM)
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            supportsProbes.get() > 0 &&
                composeRule.onAllNodes(androidx.compose.ui.test.hasTestTag(OFFLINE_OSM_PREVIEW_CANVAS_TEST_TAG))
                    .fetchSemanticsNodes().isEmpty()
        }
        composeRule.onNodeWithTag("location_map_preview_8", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag(OFFLINE_OSM_ATTRIBUTION_TEST_TAG, useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    @Config(sdk = [34], qualifiers = "de-rDE-w412dp-h915dp-xhdpi")
    @Tst("TST-MAP-083.1", "TST-MAP-083.5", "TST-MAP-078.7")
    fun knownLocationsScreen_offlineOsmThumbnail_appliesMutedTilesAcrossLightDarkAndAmoled() {
        val tileCounter = AtomicInteger(0)
        val darkFlag = AtomicBoolean(false)
        val provider = installStubVividOfflineProvider(dark = darkFlag, renderCounter = tileCounter)
        val beforeLightProvider = MapsforgeOfflineTileProvider(
            isMutedTheme = false,
            engineFactory = { files, _, _, _ ->
                if (files.isNotEmpty()) stubVividOsmEngine(isDark = false) else null
            },
            resourceCacheClearer = {}
        ).apply { reload(listOf(File("monaco.map"))) }
        val beforeDarkProvider = MapsforgeOfflineTileProvider(
            isMutedTheme = false,
            engineFactory = { files, _, _, _ ->
                if (files.isNotEmpty()) stubVividOsmEngine(isDark = true) else null
            },
            resourceCacheClearer = {}
        ).apply { reload(listOf(File("monaco.map"))) }
        OfflineMapPreferences.setBaseSource(context, MapBaseSource.OFFLINE_OSM)

        val monacoItem = KnownLocationItem(
            id = 42L,
            name = "Zuhause – Port Hercule",
            altitude = 12.0,
            radius = 350,
            latLng = LatLng(43.7384, 7.4246),
            hitCount = 18,
            isLocked = true,
            source = ElevationSource.MANUAL_USER,
            isHome = true
        )
        val linkedClusters = listOf(
            WorkoutCluster(
                id = 101L,
                name = "Küstenrunde",
                probableSportId = 1L,
                startLat = 43.7384,
                startLng = 7.4246,
                endLat = 43.7384,
                endLng = 7.4246,
                maxDispLat = 43.744,
                maxDispLng = 7.432,
                refDistance = 14_200.0,
                hitCount = 7
            ),
            WorkoutCluster(
                id = 102L,
                name = "Berglauf",
                probableSportId = 2L,
                startLat = 43.7384,
                startLng = 7.4246,
                endLat = 43.7384,
                endLng = 7.4246,
                maxDispLat = 43.742,
                maxDispLng = 7.429,
                refDistance = 8_500.0,
                hitCount = 4
            )
        )
        val uiState = KnownLocationsUiState(
            locations = listOf(monacoItem),
            filteredLocations = listOf(monacoItem),
            clustersByLocationId = mapOf(42L to linkedClusters),
            startsByLocationId = mapOf(42L to 18),
            sportStartsByLocationId = mapOf(42L to SportStartsCount(bike = 12, run = 6, other = 0)),
            isMetric = true
        )
        val density = context.resources.displayMetrics.density
        val targetZoom = KnownLocationZoomMath.calculateThumbnailZoom(monacoItem.radius, monacoItem.latLng.latitude)
        val refViewport = OfflineOsmPreviewProjection.computeViewportForCenterZoom(
            center = monacoItem.latLng,
            zoom = targetZoom,
            widthPx = (175f * density).toInt(),
            heightPx = (120f * density).toInt(),
            density = density
        )!!
        val refMarkers = listOf(
            OfflineOsmPreviewMarker.CenteredHeart(
                position = monacoItem.latLng,
                heartColor = TTColor.GeofencePin,
                outlineColor = Color.White,
                alpha = 0.85f
            )
        )

        var darkTheme by mutableStateOf(false)
        var amoledTheme by mutableStateOf(false)

        composeRule.setContent {
            val activeBeforeProvider = if (darkTheme) beforeDarkProvider else beforeLightProvider
            ATrainingTrackerTheme(darkTheme = darkTheme, amoled = amoledTheme) {
                Surface {
                    Column(
                        modifier = Modifier
                            .width(380.dp)
                            .padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(width = 175.dp, height = 120.dp)
                                .testTag("known_loc_before_unmuted")
                        ) {
                            OfflineOsmPreviewCanvas(
                                viewport = refViewport,
                                provider = activeBeforeProvider,
                                providerRevision = activeBeforeProvider.revision,
                                isDark = darkTheme,
                                modifier = Modifier.fillMaxSize(),
                                markers = refMarkers,
                                showAttribution = true,
                                compactAttribution = true,
                                muteBaseTiles = false,
                                underlayContent = { vp ->
                                    val r = vp.metersToCanvasRadiusPx(monacoItem.latLng.latitude, monacoItem.radius.toDouble())
                                    if (r > 0f) {
                                        val c = vp.project(monacoItem.latLng)
                                        drawCircle(color = TTColor.GeofenceFill, radius = r, center = c)
                                        drawCircle(
                                            color = TTColor.GeofenceStroke,
                                            radius = r,
                                            center = c,
                                            style = Stroke(width = 2.dp.toPx())
                                        )
                                    }
                                }
                            )
                        }
                        Box(
                            modifier = Modifier
                                .width(364.dp)
                                .height(180.dp)
                                .testTag("known_loc_card_container")
                        ) {
                            KnownLocationsListContent(
                                uiState = uiState,
                                onEdit = {},
                                onShowOnMap = {},
                                onDelete = {}
                            )
                        }
                    }
                }
            }
        }

        // --- 1. LIGHT MODE ---
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            val beforeReady = refViewport.tiles.all {
                OfflineOsmPreviewTileCache.get(beforeLightProvider, beforeLightProvider.revision, false, it.x, it.y, it.zoom) != null
            }
            val afterReady = tileCounter.get() > 0 && refViewport.tiles.all {
                OfflineOsmPreviewTileCache.get(provider, provider.revision, false, it.x, it.y, it.zoom) != null
            }
            beforeReady && afterReady
        }
        composeRule.waitForIdle()

        val lightBeforeBmp = composeRule.onNodeWithTag("known_loc_before_unmuted", useUnmergedTree = true)
            .captureToImage().asAndroidBitmap()
        val lightAfterThumbBmp = composeRule.onNodeWithTag("location_map_preview_42", useUnmergedTree = true)
            .captureToImage().asAndroidBitmap()
        val lightAfterCardBmp = composeRule.onNodeWithTag("known_loc_card_container", useUnmergedTree = true)
            .captureToImage().asAndroidBitmap()

        val lightBeforeChroma = meanOuterTileChroma(lightBeforeBmp)
        val lightAfterChroma = meanOuterTileChroma(lightAfterThumbBmp)
        assertTrue(
            "Light KnownLocations thumbnail must strongly desaturate vivid OSM tiles (before=$lightBeforeChroma, after=$lightAfterChroma)",
            lightBeforeChroma > lightAfterChroma * 2.0 && lightAfterChroma in 1.0..18.0
        )
        assertTrue(
            "Light muted KnownLocations thumbnail must retain visible roads/terrain (not blank white)",
            nonUniformBackgroundRatio(lightAfterThumbBmp, android.graphics.Color.WHITE) > 0.45
        )
        assertTrue(
            "Light muted KnownLocations thumbnail must preserve geofence stroke above scrim",
            bitmapContainsColorNear(lightAfterThumbBmp, TTColor.GeofenceStroke.toArgb(), tolerance = 45)
        )
        assertTrue(
            "Light muted KnownLocations thumbnail must preserve centered heart pin above scrim",
            bitmapCenterContainsColorNear(lightAfterThumbBmp, TTColor.GeofencePin.toArgb(), radiusPx = 18, tolerance = 50)
        )
        val attributionNodes = composeRule.onAllNodesWithTag(OFFLINE_OSM_ATTRIBUTION_TEST_TAG)
        assertEquals(2, attributionNodes.fetchSemanticsNodes().size)
        attributionNodes[1].assertTextEquals(context.getString(R.string.offline_map_osm_attribution_compact))

        // --- 2. DARK MODE ---
        darkFlag.set(true)
        composeRule.runOnIdle {
            darkTheme = true
            amoledTheme = false
        }
        composeRule.waitForIdle()
        val darkDeadline = System.currentTimeMillis() + 10_000L
        while (System.currentTimeMillis() < darkDeadline) {
            composeRule.waitForIdle()
            val beforeReady = refViewport.tiles.all {
                OfflineOsmPreviewTileCache.get(beforeDarkProvider, beforeDarkProvider.revision, true, it.x, it.y, it.zoom) != null
            }
            val activeKey = OfflineMapTileProviderManager.getActiveThemeKey(useMutedTheme = false)
            val afterReady = activeKey != null && activeKey.endsWith(":DARK") && refViewport.tiles.all {
                OfflineOsmPreviewTileCache.get(provider, provider.revision, true, it.x, it.y, it.zoom) != null
            }
            if (beforeReady && afterReady) break
            Thread.sleep(50L)
        }
        composeRule.waitForIdle()

        val darkBeforeBmp = composeRule.onNodeWithTag("known_loc_before_unmuted", useUnmergedTree = true)
            .captureToImage().asAndroidBitmap()
        val darkAfterThumbBmp = composeRule.onNodeWithTag("location_map_preview_42", useUnmergedTree = true)
            .captureToImage().asAndroidBitmap()
        val darkAfterCardBmp = composeRule.onNodeWithTag("known_loc_card_container", useUnmergedTree = true)
            .captureToImage().asAndroidBitmap()

        val darkBeforeChroma = meanOuterTileChroma(darkBeforeBmp)
        val darkAfterChroma = meanOuterTileChroma(darkAfterThumbBmp)
        val darkBeforeLuma = meanOuterTileLuma(darkBeforeBmp)
        val darkAfterLuma = meanOuterTileLuma(darkAfterThumbBmp)
        assertTrue(
            "Dark KnownLocations thumbnail must desaturate vivid OSM roads (before=$darkBeforeChroma, after=$darkAfterChroma)",
            darkBeforeChroma > darkAfterChroma * 1.4
        )
        assertTrue(
            "Dark KnownLocations thumbnail must dim tiles without gray washout (beforeLuma=$darkBeforeLuma, afterLuma=$darkAfterLuma)",
            darkAfterLuma < darkBeforeLuma
        )
        assertTrue(
            "Dark muted KnownLocations thumbnail must preserve geofence stroke above scrim",
            bitmapContainsColorNear(darkAfterThumbBmp, TTColor.GeofenceStroke.toArgb(), tolerance = 50)
        )
        assertTrue(
            "Dark muted KnownLocations thumbnail must preserve centered heart pin above scrim",
            bitmapCenterContainsColorNear(darkAfterThumbBmp, TTColor.GeofencePin.toArgb(), radiusPx = 18, tolerance = 50)
        )

        // --- 3. AMOLED MODE ---
        composeRule.runOnIdle { amoledTheme = true }
        composeRule.waitForIdle()

        val amoledBeforeBmp = composeRule.onNodeWithTag("known_loc_before_unmuted", useUnmergedTree = true)
            .captureToImage().asAndroidBitmap()
        val amoledAfterThumbBmp = composeRule.onNodeWithTag("location_map_preview_42", useUnmergedTree = true)
            .captureToImage().asAndroidBitmap()
        val amoledAfterCardBmp = composeRule.onNodeWithTag("known_loc_card_container", useUnmergedTree = true)
            .captureToImage().asAndroidBitmap()

        val amoledBeforeChroma = meanOuterTileChroma(amoledBeforeBmp)
        val amoledAfterChroma = meanOuterTileChroma(amoledAfterThumbBmp)
        val amoledBeforeLuma = meanOuterTileLuma(amoledBeforeBmp)
        val amoledAfterLuma = meanOuterTileLuma(amoledAfterThumbBmp)
        assertTrue(
            "AMOLED KnownLocations thumbnail must desaturate vivid OSM roads (before=$amoledBeforeChroma, after=$amoledAfterChroma)",
            amoledBeforeChroma > amoledAfterChroma * 1.4
        )
        assertTrue(
            "AMOLED KnownLocations thumbnail must dim tiles cleanly (beforeLuma=$amoledBeforeLuma, afterLuma=$amoledAfterLuma)",
            amoledAfterLuma < amoledBeforeLuma
        )
        assertTrue(
            "AMOLED muted KnownLocations thumbnail must preserve centered heart pin",
            bitmapCenterContainsColorNear(amoledAfterThumbBmp, TTColor.GeofencePin.toArgb(), radiusPx = 18, tolerance = 50)
        )

        // Compose labeled BEFORE vs AFTER visual comparison gallery PNG for Rule 8.5 inspection
        val gallery = composeBeforeAfterGalleryBitmap(
            sections = listOf(
                Triple("LIGHT (de) — BEFORE (Unmuted) vs AFTER (Muted) + KnownLocationCard", lightBeforeBmp to lightAfterThumbBmp, lightAfterCardBmp),
                Triple("DARK (de) — BEFORE (Unmuted) vs AFTER (Muted) + KnownLocationCard", darkBeforeBmp to darkAfterThumbBmp, darkAfterCardBmp),
                Triple("AMOLED (de) — BEFORE (Unmuted) vs AFTER (Muted) + KnownLocationCard", amoledBeforeBmp to amoledAfterThumbBmp, amoledAfterCardBmp)
            )
        )
        val outDir = File(System.getProperty("java.io.tmpdir"), "att10457_screenshots").apply { mkdirs() }
        val outFile = File(outDir, "att10457_known_locations_before_after_de_light_dark_amoled.png")
        FileOutputStream(outFile).use { fos -> gallery.compress(Bitmap.CompressFormat.PNG, 100, fos) }
        assertTrue("Before/After gallery PNG must exist and be non-empty", outFile.exists() && outFile.length() > 1000L)
    }

    private fun installStubVividOfflineProvider(
        dark: AtomicBoolean,
        renderCounter: AtomicInteger? = null
    ): MapsforgeOfflineTileProvider {
        writeSyntheticMonacoMap(context)
        val engine = stubVividOsmEngine(dark = dark, renderCounter = renderCounter)
        val provider = MapsforgeOfflineTileProvider(
            isMutedTheme = false,
            engineFactory = { files, _, _, _ -> if (files.isNotEmpty()) engine else null },
            resourceCacheClearer = {}
        )
        val mutedProvider = MapsforgeOfflineTileProvider(
            isMutedTheme = true,
            engineFactory = { files, _, _, _ -> if (files.isNotEmpty()) engine else null },
            resourceCacheClearer = {}
        )
        OfflineMapTileProviderManager.resetForTesting(
            customProvider = provider,
            customBounds = listOf(MONACO_BOUNDS),
            customMutedProvider = mutedProvider
        )
        OfflineMapTileProviderManager.reload(context)
        return provider
    }

    private fun stubVividOsmEngine(
        isDark: Boolean,
        renderCounter: AtomicInteger? = null
    ): OfflineVectorTileEngine = stubVividOsmEngine(AtomicBoolean(isDark), renderCounter)

    private fun stubVividOsmEngine(
        dark: AtomicBoolean,
        renderCounter: AtomicInteger? = null
    ): OfflineVectorTileEngine = object : OfflineVectorTileEngine {
        override val loadedMapCount: Int = 1
        override fun supportsTile(x: Int, y: Int, zoom: Int): Boolean = true
        override fun renderTilePng(x: Int, y: Int, zoom: Int): ByteArray {
            renderCounter?.incrementAndGet()
            return syntheticVividOsmTilePng(dark.get())
        }
        override fun close() = Unit
    }

    private fun installStubOfflineProvider(
        supported: Boolean,
        dark: Boolean,
        renderCounter: AtomicInteger? = null
    ): MapsforgeOfflineTileProvider = installStubOfflineProvider(
        supported = AtomicBoolean(supported),
        dark = AtomicBoolean(dark),
        renderCounter = renderCounter
    )

    private fun installStubOfflineProvider(
        supported: AtomicBoolean,
        dark: AtomicBoolean,
        renderCounter: AtomicInteger? = null,
        supportsProbeCounter: AtomicInteger? = null
    ): MapsforgeOfflineTileProvider {
        writeSyntheticMonacoMap(context)
        val engine = object : OfflineVectorTileEngine {
            override val loadedMapCount: Int = 1
            override fun supportsTile(x: Int, y: Int, zoom: Int): Boolean {
                supportsProbeCounter?.incrementAndGet()
                return supported.get()
            }
            override fun renderTilePng(x: Int, y: Int, zoom: Int): ByteArray {
                renderCounter?.incrementAndGet()
                return syntheticTilePng(dark.get())
            }
            override fun close() = Unit
        }
        val provider = MapsforgeOfflineTileProvider(
            isMutedTheme = false,
            engineFactory = { files, _, _, _ -> if (files.isNotEmpty()) engine else null },
            resourceCacheClearer = {}
        )
        val mutedProvider = MapsforgeOfflineTileProvider(
            isMutedTheme = true,
            engineFactory = { files, _, _, _ -> if (files.isNotEmpty()) engine else null },
            resourceCacheClearer = {}
        )
        OfflineMapTileProviderManager.resetForTesting(
            customProvider = provider,
            customBounds = listOf(MONACO_BOUNDS),
            customMutedProvider = mutedProvider
        )
        OfflineMapTileProviderManager.reload(context)
        return provider
    }

    private companion object {
        val MONACO_BOUNDS = OfflineMapBounds(43.72, 7.40, 43.76, 7.45)
        val LIGHT_TILE_BG_ARGB = android.graphics.Color.rgb(238, 242, 232)

        fun writeSyntheticMonacoMap(context: Context) {
            val mapsDir = OfflineMapStorage.getMapsDirectory(context, createIfMissing = true)!!
            val out = ByteArrayOutputStream(64)
            DataOutputStream(out).use { data ->
                data.write(OfflineMapHeaderParser.MAGIC_STRING.toByteArray(Charsets.US_ASCII))
                data.writeInt(40)
                data.writeInt(5)
                data.writeLong(60L)
                data.writeLong(1764028800000L)
                data.writeInt((MONACO_BOUNDS.minLat * 1_000_000.0).toInt())
                data.writeInt((MONACO_BOUNDS.minLon * 1_000_000.0).toInt())
                data.writeInt((MONACO_BOUNDS.maxLat * 1_000_000.0).toInt())
                data.writeInt((MONACO_BOUNDS.maxLon * 1_000_000.0).toInt())
            }
            File(mapsDir, "monaco.map").writeBytes(out.toByteArray())
        }

        fun syntheticTilePng(isDark: Boolean): ByteArray {
            val bm = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bm)
            canvas.drawColor(if (isDark) TTColor.DarkMapCanvas.toArgb() else LIGHT_TILE_BG_ARGB)
            val roadPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (isDark) android.graphics.Color.rgb(66, 78, 92) else android.graphics.Color.rgb(200, 185, 150)
                strokeWidth = 4f
                style = Paint.Style.STROKE
            }
            canvas.drawLine(0f, 64f, 256f, 192f, roadPaint)
            canvas.drawLine(64f, 0f, 192f, 256f, roadPaint)
            val out = ByteArrayOutputStream(4096)
            bm.compress(Bitmap.CompressFormat.PNG, 100, out)
            return out.toByteArray()
        }

        fun syntheticVividOsmTilePng(isDark: Boolean): ByteArray {
            val bm = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bm)
            canvas.drawColor(if (isDark) android.graphics.Color.rgb(30, 36, 44) else android.graphics.Color.rgb(222, 238, 206))
            val highwayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (isDark) android.graphics.Color.rgb(210, 120, 40) else android.graphics.Color.rgb(255, 130, 0)
                strokeWidth = 10f
                style = Paint.Style.STROKE
            }
            val primaryRoadPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (isDark) android.graphics.Color.rgb(180, 70, 50) else android.graphics.Color.rgb(235, 65, 45)
                strokeWidth = 7f
                style = Paint.Style.STROKE
            }
            val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (isDark) android.graphics.Color.rgb(215, 220, 228) else android.graphics.Color.rgb(25, 25, 25)
                textSize = 22f
                isFakeBoldText = true
            }
            canvas.drawLine(0f, 52f, 256f, 204f, highwayPaint)
            canvas.drawLine(48f, 0f, 208f, 256f, primaryRoadPaint)
            canvas.drawText("A8 Autobahn", 24f, 68f, labelPaint)
            canvas.drawText("Monte Carlo", 92f, 210f, labelPaint)
            val out = ByteArrayOutputStream(4096)
            bm.compress(Bitmap.CompressFormat.PNG, 100, out)
            return out.toByteArray()
        }

        fun meanOuterTileChroma(bmp: Bitmap): Double {
            val cx = bmp.width / 2
            val cy = bmp.height / 2
            val exclRadiusSq = (minOf(bmp.width, bmp.height) * 0.34).let { it * it }
            var total = 0.0
            var samples = 0
            for (y in 8 until bmp.height - 34 step 3) {
                for (x in 8 until bmp.width - 8 step 3) {
                    val dx = (x - cx).toDouble()
                    val dy = (y - cy).toDouble()
                    if (dx * dx + dy * dy <= exclRadiusSq) continue
                    val px = bmp.getPixel(x, y)
                    val r = android.graphics.Color.red(px)
                    val g = android.graphics.Color.green(px)
                    val b = android.graphics.Color.blue(px)
                    total += (maxOf(r, g, b) - minOf(r, g, b)).toDouble()
                    samples++
                }
            }
            return if (samples > 0) total / samples else 0.0
        }

        fun meanOuterTileLuma(bmp: Bitmap): Double {
            val cx = bmp.width / 2
            val cy = bmp.height / 2
            val exclRadiusSq = (minOf(bmp.width, bmp.height) * 0.34).let { it * it }
            var total = 0.0
            var samples = 0
            for (y in 8 until bmp.height - 34 step 3) {
                for (x in 8 until bmp.width - 8 step 3) {
                    val dx = (x - cx).toDouble()
                    val dy = (y - cy).toDouble()
                    if (dx * dx + dy * dy <= exclRadiusSq) continue
                    val px = bmp.getPixel(x, y)
                    val r = android.graphics.Color.red(px)
                    val g = android.graphics.Color.green(px)
                    val b = android.graphics.Color.blue(px)
                    total += 0.213 * r + 0.715 * g + 0.072 * b
                    samples++
                }
            }
            return if (samples > 0) total / samples else 0.0
        }

        fun nonUniformBackgroundRatio(bmp: Bitmap, bgArgb: Int): Double {
            var nonBg = 0
            var total = 0
            val bgR = android.graphics.Color.red(bgArgb)
            val bgG = android.graphics.Color.green(bgArgb)
            val bgB = android.graphics.Color.blue(bgArgb)
            for (y in 4 until bmp.height - 4 step 4) {
                for (x in 4 until bmp.width - 4 step 4) {
                    val px = bmp.getPixel(x, y)
                    val dr = abs(android.graphics.Color.red(px) - bgR)
                    val dg = abs(android.graphics.Color.green(px) - bgG)
                    val db = abs(android.graphics.Color.blue(px) - bgB)
                    if (dr + dg + db > 10) nonBg++
                    total++
                }
            }
            return if (total > 0) nonBg.toDouble() / total else 0.0
        }

        fun composeBeforeAfterGalleryBitmap(
            sections: List<Triple<String, Pair<Bitmap, Bitmap>, Bitmap>>
        ): Bitmap {
            val pad = 20
            val headerH = 38
            val labelH = 26
            val gap = 16
            val width = sections.maxOf { (_, pair, card) ->
                maxOf(pair.first.width + gap + pair.second.width, card.width)
            } + pad * 2
            val totalHeight = pad + sections.sumOf { (_, pair, card) ->
                headerH + labelH + maxOf(pair.first.height, pair.second.height) + gap + card.height + pad * 2
            }
            val out = Bitmap.createBitmap(width, totalHeight, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            canvas.drawColor(android.graphics.Color.rgb(244, 246, 248))
            val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.rgb(20, 28, 36)
                textSize = 22f
                isFakeBoldText = true
            }
            val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.rgb(65, 78, 92)
                textSize = 18f
            }
            var y = pad
            sections.forEach { (title, pair, card) ->
                canvas.drawText(title, pad.toFloat(), (y + 24).toFloat(), titlePaint)
                y += headerH
                canvas.drawText("BEFORE (Unmuted)", pad.toFloat(), (y + 18).toFloat(), subPaint)
                canvas.drawText("AFTER (Muted — ATT-10457)", (pad + pair.first.width + gap).toFloat(), (y + 18).toFloat(), subPaint)
                y += labelH
                canvas.drawBitmap(pair.first, pad.toFloat(), y.toFloat(), null)
                canvas.drawBitmap(pair.second, (pad + pair.first.width + gap).toFloat(), y.toFloat(), null)
                y += maxOf(pair.first.height, pair.second.height) + gap
                canvas.drawBitmap(card, pad.toFloat(), y.toFloat(), null)
                y += card.height + pad * 2
            }
            return out
        }

        fun sampleMonacoPeriodSummary(periodType: PeriodType, trackCount: Int): PeriodSummary {
            val tracks = (0 until trackCount).map { idx ->
                val offset = idx * 0.0004
                PolyUtil.encode(
                    listOf(
                        LatLng(43.7320 + offset, 7.4160),
                        LatLng(43.7384 + offset, 7.4246),
                        LatLng(43.7440 + offset, 7.4320)
                    )
                )
            }
            return PeriodSummary(
                periodLabel = if (periodType == PeriodType.DAY) "Dec 2, 2026" else "Week 49, 2026",
                periodDateRange = "Nov 30 - Dec 6",
                periodType = periodType,
                startTimestampS = 1796000000L,
                endTimestampS = 1796500000L,
                totalWorkouts = trackCount,
                totalDurationSec = 7200L,
                totalDistance = 42_000.0,
                polylines = tracks,
                sportStats = mapOf(
                    BSportType.BIKE to SportStats(
                        count = trackCount,
                        totalDurationSec = 7200L,
                        totalDistanceMeters = 42_000.0,
                        totalAscentMeters = 620L,
                        detailedSportStats = emptyMap(),
                        longestWorkout = null
                    )
                ),
                sortKey = "monaco_${periodType.name}_$trackCount"
            )
        }

        fun sampleMunichPeriodSummary(periodType: PeriodType): PeriodSummary {
            val track = PolyUtil.encode(
                listOf(
                    LatLng(48.1351, 11.5820),
                    LatLng(48.1450, 11.5920)
                )
            )
            return PeriodSummary(
                periodLabel = "Week 48, 2026",
                periodDateRange = "Nov 23 - Nov 29",
                periodType = periodType,
                startTimestampS = 1795400000L,
                endTimestampS = 1795900000L,
                totalWorkouts = 2,
                totalDurationSec = 3600L,
                totalDistance = 20_000.0,
                polylines = listOf(track, track),
                sportStats = mapOf(
                    BSportType.RUN to SportStats(
                        count = 2,
                        totalDurationSec = 3600L,
                        totalDistanceMeters = 20_000.0,
                        totalAscentMeters = 120L,
                        detailedSportStats = emptyMap(),
                        longestWorkout = null
                    )
                ),
                sortKey = "munich_${periodType.name}"
            )
        }

        fun bitmapContainsColorNear(bitmap: Bitmap, targetArgb: Int, tolerance: Int): Boolean {
            val tr = android.graphics.Color.red(targetArgb)
            val tg = android.graphics.Color.green(targetArgb)
            val tb = android.graphics.Color.blue(targetArgb)
            for (y in 0 until bitmap.height step 2) {
                for (x in 0 until bitmap.width step 2) {
                    val px = bitmap.getPixel(x, y)
                    if (abs(android.graphics.Color.red(px) - tr) <= tolerance &&
                        abs(android.graphics.Color.green(px) - tg) <= tolerance &&
                        abs(android.graphics.Color.blue(px) - tb) <= tolerance
                    ) {
                        return true
                    }
                }
            }
            return false
        }

        fun bitmapCenterContainsColorNear(
            bitmap: Bitmap,
            targetArgb: Int,
            radiusPx: Int,
            tolerance: Int
        ): Boolean {
            val cx = bitmap.width / 2
            val cy = bitmap.height / 2
            val minX = (cx - radiusPx).coerceAtLeast(0)
            val maxX = (cx + radiusPx).coerceAtMost(bitmap.width - 1)
            val minY = (cy - radiusPx).coerceAtLeast(0)
            val maxY = (cy + radiusPx).coerceAtMost(bitmap.height - 1)
            val tr = android.graphics.Color.red(targetArgb)
            val tg = android.graphics.Color.green(targetArgb)
            val tb = android.graphics.Color.blue(targetArgb)
            for (y in minY..maxY) {
                for (x in minX..maxX) {
                    val px = bitmap.getPixel(x, y)
                    if (abs(android.graphics.Color.red(px) - tr) <= tolerance &&
                        abs(android.graphics.Color.green(px) - tg) <= tolerance &&
                        abs(android.graphics.Color.blue(px) - tb) <= tolerance
                    ) {
                        return true
                    }
                }
            }
            return false
        }

        fun bitmapContainsThermalHeatmapPixel(bitmap: Bitmap): Boolean {
            // ThermalColorLut.HOT produces vivid blue/cyan/indigo/violet pixels where blue dominates red significantly
            // over the pale warm-gray/sage synthetic base tile (238, 242, 232).
            for (y in 8 until (bitmap.height - 28) step 2) {
                for (x in 8 until (bitmap.width - 8) step 2) {
                    val px = bitmap.getPixel(x, y)
                    val r = android.graphics.Color.red(px)
                    val g = android.graphics.Color.green(px)
                    val b = android.graphics.Color.blue(px)
                    val isVividCoolThermal = b - r >= 60 && b >= 140
                    val isVividWarmThermal = r - b >= 70 && (r >= 180 || g >= 120)
                    if (isVividCoolThermal || isVividWarmThermal) return true
                }
            }
            return false
        }
    }
}
