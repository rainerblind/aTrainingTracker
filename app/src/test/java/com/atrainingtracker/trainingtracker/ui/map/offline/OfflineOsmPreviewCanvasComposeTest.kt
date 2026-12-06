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

import android.content.ComponentCallbacks2
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.routes.RouteWaypoint
import com.atrainingtracker.trainingtracker.routes.WaypointType
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutlist.WorkoutPathPreviewMap
import com.atrainingtracker.trainingtracker.ui.map.GoogleMapsAvailabilityGuard
import com.atrainingtracker.trainingtracker.ui.map.MapMemoryTrimHelper
import com.atrainingtracker.trainingtracker.ui.map.MapRoute
import com.atrainingtracker.trainingtracker.ui.map.MapTrack
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.ui.map.PathPreviewMap
import com.atrainingtracker.trainingtracker.ui.map.PreviewPolyline
import com.atrainingtracker.trainingtracker.ui.map.TrackType
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.util.StreamSummaryCalculator
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
import kotlinx.coroutines.Dispatchers
import java.time.LocalDateTime
import java.util.Collections
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Behavioral Robolectric Compose UI & memory-safety verification suite for
 * [OfflineOsmPreviewCanvas], [OfflineOsmPreviewTileCache], and [PathPreviewMap] integration
 * (`REQ-MAP-078`, `TST-MAP-078.2`..`TST-MAP-078.5`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xhdpi")
class OfflineOsmPreviewCanvasComposeTest {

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
    }

    @After
    fun tearDown() {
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
    @Tst("TST-MAP-078.2")
    fun decodedPreviewTileCache_decodesRgb565AndEvictsOnReloadAndMemoryTrim() {
        val fakeEngine = stubTileEngine(supported = true, dark = false)
        val provider = MapsforgeOfflineTileProvider(
            engineFactory = { files, _, _, _ -> if (files.isNotEmpty()) fakeEngine else null },
            resourceCacheClearer = {}
        )
        provider.reload(listOf(File("monaco.map")))
        OfflineMapTileProviderManager.resetForTesting(provider, listOf(MONACO_BOUNDS))

        val pngBytes = syntheticTilePng(isDark = false)
        val decoded = OfflineOsmPreviewTileCache.decodeAndPut(
            provider = provider,
            revision = provider.revision,
            isDark = false,
            x = 4265,
            y = 2991,
            zoom = 13,
            pngBytes = pngBytes
        )
        assertNotNull("Synthetic PNG must decode cleanly", decoded)
        assertTrue("Cache size bytes must be positive", OfflineOsmPreviewTileCache.sizeBytes() > 0)
        assertEquals(1, OfflineOsmPreviewTileCache.entryCount())

        // Populate preview marker cache too
        val markerBm = OfflineOsmPreviewMarkerCache.getOrCreateSensorPin(
            context, R.drawable.control_start, TTColor.StartPoint, Color.White
        )
        assertNotNull(markerBm)
        assertTrue(OfflineOsmPreviewMarkerCache.size() > 0)

        // Mild foreground trim ignores preview caches
        @Suppress("DEPRECATION")
        assertFalse(MapMemoryTrimHelper.trimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE))
        assertEquals(1, OfflineOsmPreviewTileCache.entryCount())

        // TRIM_MEMORY_RUNNING_LOW evicts both decoded tile cache and preview marker cache
        @Suppress("DEPRECATION")
        assertTrue(MapMemoryTrimHelper.trimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW))
        assertEquals(0, OfflineOsmPreviewTileCache.sizeBytes())
        assertEquals(0, OfflineOsmPreviewMarkerCache.size())

        // Re-populate and verify OfflineMapTileProviderManager.runWithClosedHandles evicts decoded cache
        assertNotNull(OfflineOsmPreviewTileCache.decodeAndPut(provider, provider.revision, false, 4265, 2991, 13, pngBytes))
        assertEquals(1, OfflineOsmPreviewTileCache.entryCount())
        OfflineMapTileProviderManager.runWithClosedHandles(context) { Unit }
        assertEquals(0, OfflineOsmPreviewTileCache.sizeBytes())
    }

    @Test
    @Tst("TST-MAP-078.3")
    fun pathPreviewMap_coveredOfflineOsmRendersCanvasEvenWhenPlayServicesUnavailableAndHandlesGestures() {
        OfflineMapPreferences.setBaseSource(context, MapBaseSource.OFFLINE_OSM)
        // Pin Play Services UNAVAILABLE to verify Play-Services-free offline preview path
        GoogleMapsAvailabilityGuard.setReadyForTesting(false)
        writeSyntheticMonacoMap(context)

        val renderCalls = AtomicInteger(0)
        val fakeEngine = stubTileEngine(supported = true, dark = false, renderCounter = renderCalls)
        val provider = MapsforgeOfflineTileProvider(
            engineFactory = { files, _, _, _ -> if (files.isNotEmpty()) fakeEngine else null },
            resourceCacheClearer = {}
        )
        OfflineMapTileProviderManager.resetForTesting(provider, listOf(MONACO_BOUNDS))
        OfflineMapTileProviderManager.reload(context)

        var clicked = false
        var longClicked = false
        val monacoRoute = sampleMonacoRoute()

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                PathPreviewMap(
                    path = monacoRoute,
                    modifier = Modifier
                        .width(360.dp)
                        .height(180.dp),
                    start = monacoRoute.latLngs.first(),
                    end = monacoRoute.latLngs.last(),
                    apex = monacoRoute.latLngs[1],
                    onMapClick = { clicked = true },
                    onMapLongClick = { longClicked = true }
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000L) { renderCalls.get() > 0 }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(OFFLINE_OSM_PREVIEW_CANVAS_TEST_TAG)
            .assertIsDisplayed()
            .performClick()
        assertTrue("onMapClick must dispatch on OfflineOsmPreviewCanvas", clicked)

        composeRule.onNodeWithTag(OFFLINE_OSM_PREVIEW_CANVAS_TEST_TAG)
            .performTouchInput { longClick() }
        assertTrue("onMapLongClick must dispatch on OfflineOsmPreviewCanvas", longClicked)

        composeRule.onNodeWithTag(OFFLINE_OSM_ATTRIBUTION_TEST_TAG)
            .assertIsDisplayed()
            .assertTextEquals("© OpenStreetMap contributors")
    }

    @Test
    @Tst("TST-MAP-078.3")
    fun pathPreviewMap_uncoveredBorderMissGoogleAndInspectionFallBackCleanly() {
        OfflineMapPreferences.setBaseSource(context, MapBaseSource.OFFLINE_OSM)
        GoogleMapsAvailabilityGuard.setReadyForTesting(false)
        writeSyntheticMonacoMap(context)

        val supportsAll = AtomicBoolean(true)
        val supportsProbes = AtomicInteger(0)
        val fakeEngine = object : OfflineVectorTileEngine {
            override val loadedMapCount: Int = 1
            override fun supportsTile(x: Int, y: Int, zoom: Int): Boolean {
                supportsProbes.incrementAndGet()
                return supportsAll.get()
            }
            override fun renderTilePng(x: Int, y: Int, zoom: Int): ByteArray = syntheticTilePng(false)
            override fun close() = Unit
        }
        val provider = MapsforgeOfflineTileProvider(
            engineFactory = { files, _, _, _ -> if (files.isNotEmpty()) fakeEngine else null },
            resourceCacheClearer = {}
        )
        OfflineMapTileProviderManager.resetForTesting(provider, listOf(MONACO_BOUNDS))
        OfflineMapTileProviderManager.reload(context)

        var useUncoveredTrack by mutableStateOf(true)
        var inspectMode by mutableStateOf(false)

        composeRule.setContent {
            CompositionLocalProvider(LocalInspectionMode provides inspectMode) {
                ATrainingTrackerTheme(darkTheme = false) {
                    PathPreviewMap(
                        path = if (useUncoveredTrack) sampleMunichTrack() else sampleMonacoTrack(),
                        modifier = Modifier
                            .width(360.dp)
                            .height(180.dp)
                            .testTag("preview_host")
                    )
                }
            }
        }

        // 1. Uncovered Munich track falls back cleanly (zero OfflineOsmPreviewCanvas or OSM badge)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(OFFLINE_OSM_PREVIEW_CANVAS_TEST_TAG).assertDoesNotExist()
        composeRule.onNodeWithTag(OFFLINE_OSM_ATTRIBUTION_TEST_TAG).assertDoesNotExist()

        // 2. Rectangular header overhang: Monaco track intersects header bounds, but all tiles report supportsTile == false
        supportsAll.set(false)
        supportsProbes.set(0)
        composeRule.runOnIdle { useUncoveredTrack = false }
        composeRule.waitForIdle()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            supportsProbes.get() > 0 &&
                composeRule.onAllNodes(androidx.compose.ui.test.hasTestTag(OFFLINE_OSM_PREVIEW_CANVAS_TEST_TAG))
                    .fetchSemanticsNodes().isEmpty()
        }
        composeRule.onNodeWithTag(OFFLINE_OSM_ATTRIBUTION_TEST_TAG).assertDoesNotExist()

        // 3. LocalInspectionMode always stays on inspection fallback even if tiles are supported
        supportsAll.set(true)
        composeRule.runOnIdle { inspectMode = true }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(OFFLINE_OSM_PREVIEW_CANVAS_TEST_TAG).assertDoesNotExist()

        // 4. GOOGLE base source never mounts OfflineOsmPreviewCanvas
        OfflineMapPreferences.setBaseSource(context, MapBaseSource.GOOGLE)
        composeRule.runOnIdle { inspectMode = false }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(OFFLINE_OSM_PREVIEW_CANVAS_TEST_TAG).assertDoesNotExist()
    }

    @Test
    @Tst("TST-MAP-078.3")
    fun offlineOsmPreviewCanvas_darkModeToggleIsolatesCacheAndInvokesOverlayContentForAtt9852() {
        val darkRenders = AtomicInteger(0)
        val lightRenders = AtomicInteger(0)
        val isDarkEngine = AtomicBoolean(false)
        val fakeEngine = object : OfflineVectorTileEngine {
            override val loadedMapCount: Int = 1
            override fun supportsTile(x: Int, y: Int, zoom: Int): Boolean = true
            override fun renderTilePng(x: Int, y: Int, zoom: Int): ByteArray {
                val dark = isDarkEngine.get()
                if (dark) darkRenders.incrementAndGet() else lightRenders.incrementAndGet()
                return syntheticTilePng(dark)
            }
            override fun close() = Unit
        }
        val provider = MapsforgeOfflineTileProvider(
            engineFactory = { files, _, _, _ -> if (files.isNotEmpty()) fakeEngine else null },
            resourceCacheClearer = {}
        )
        provider.reload(listOf(File("monaco.map")))

        val viewport = OfflineOsmPreviewProjection.computeViewportForBounds(
            bounds = LatLngBounds(LatLng(43.7320, 7.4160), LatLng(43.7440, 7.4320)),
            widthPx = 752,
            heightPx = 320,
            paddingPx = 24,
            density = 2f,
            topPaddingPx = 80
        )!!

        var isDark by mutableStateOf(false)
        var revision by mutableStateOf(provider.revision)
        val overlayInvoked = AtomicBoolean(false)

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = isDark) {
                OfflineOsmPreviewCanvas(
                    viewport = viewport,
                    provider = provider,
                    providerRevision = revision,
                    isDark = isDark,
                    modifier = Modifier.width(360.dp).height(180.dp),
                    tileDispatcher = Dispatchers.IO,
                    overlayContent = { vp ->
                        overlayInvoked.set(true)
                        val c = vp.project(LatLng(43.7384, 7.4246))
                        val r = vp.metersToCanvasRadiusPx(43.7384, 150.0)
                        drawCircle(TTColor.GeofenceFill, radius = r, center = c)
                        drawCircle(TTColor.GeofenceStroke, radius = r, center = c, style = Stroke(width = 3f))
                    }
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000L) { lightRenders.get() >= viewport.tiles.size }

        // Switch Light -> Dark + reload provider -> dark tiles must render without reusing Light cache entries
        isDarkEngine.set(true)
        provider.reload(listOf(File("monaco.map")))
        composeRule.runOnIdle {
            isDark = true
            revision = provider.revision
        }
        composeRule.waitForIdle()
        composeRule.waitUntil(timeoutMillis = 5_000L) { darkRenders.get() >= viewport.tiles.size }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(OFFLINE_OSM_PREVIEW_CANVAS_TEST_TAG).captureToImage()
        assertTrue("Dark theme switch must fetch fresh dark tiles", darkRenders.get() >= viewport.tiles.size)
        assertTrue("ATT-9852 overlayContent slot must execute during draw", overlayInvoked.get())
    }

    @Test
    @Tst("TST-MAP-078.3")
    fun pathPreviewMap_asyncLightToDarkHotSwapHoldsDarkCanvasWithZeroStaleLightTileFetches() {
        OfflineMapPreferences.setBaseSource(context, MapBaseSource.OFFLINE_OSM)
        GoogleMapsAvailabilityGuard.setReadyForTesting(false)
        writeSyntheticMonacoMap(context)

        val lightRenders = AtomicInteger(0)
        val darkRenders = AtomicInteger(0)
        val reloadCount = AtomicInteger(0)
        val darkReloadStarted = CountDownLatch(1)
        val releaseDarkReload = CountDownLatch(1)

        val provider = MapsforgeOfflineTileProvider(
            engineFactory = { files, _, _, _ ->
                if (files.isEmpty()) {
                    null
                } else {
                    val call = reloadCount.incrementAndGet()
                    if (call == 1) {
                        stubTileEngine(supported = true, dark = false, renderCounter = lightRenders)
                    } else {
                        darkReloadStarted.countDown()
                        releaseDarkReload.await(5, TimeUnit.SECONDS)
                        stubTileEngine(supported = true, dark = true, renderCounter = darkRenders)
                    }
                }
            },
            resourceCacheClearer = {}
        )
        OfflineMapTileProviderManager.resetForTesting(provider, listOf(MONACO_BOUNDS))
        OfflineMapTileProviderManager.reload(context)
        val lightRevision = provider.revision

        var isDark by mutableStateOf(false)
        val monacoTrack = sampleMonacoTrack()

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = isDark) {
                PathPreviewMap(
                    path = monacoTrack,
                    modifier = Modifier.width(360.dp).height(180.dp)
                )
            }
        }

        // Wait for Light tiles to populate both provider.tileCache and OfflineOsmPreviewTileCache
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            lightRenders.get() > 0 && OfflineOsmPreviewTileCache.entryCount() > 0
        }
        composeRule.waitForIdle()
        assertTrue("Provider tileCache should be warm with Light PNGs", provider.cacheEntryCount() > 0)

        // Flip Light -> Dark BEFORE provider.reload() finishes on Dispatchers.IO
        composeRule.runOnIdle { isDark = true }
        composeRule.waitUntil(timeoutMillis = 5_000L) { darkReloadStarted.count == 0L }
        Thread.sleep(100)
        composeRule.waitForIdle()

        // While Dark reload is still in flight, zero Light tiles may be fetched or drawn onto the Dark canvas
        assertEquals("Revision must still be at Light revision while reload is blocked", lightRevision, provider.revision)
        assertEquals(
            OfflineMapThemeManager.builtInThemeKeyFor(false),
            OfflineMapTileProviderManager.getActiveThemeKey()
        )
        val transitionBitmap = composeRule.onNodeWithTag(OFFLINE_OSM_PREVIEW_CANVAS_TEST_TAG)
            .captureToImage()
            .asAndroidBitmap()
        val expectedDarkBg = TTColor.DarkMapCanvas.toArgb()
        val lightTileBg = android.graphics.Color.rgb(238, 242, 232)
        val topLeftPixel = transitionBitmap.getPixel(4, 4)
        val topRightPixel = transitionBitmap.getPixel(transitionBitmap.width - 5, 4)
        assertEquals("Top-left background must stay DarkMapCanvas during async theme sync", expectedDarkBg, topLeftPixel)
        assertEquals("Top-right background must stay DarkMapCanvas during async theme sync", expectedDarkBg, topRightPixel)
        assertFalse("Stale bright Light tile pixel must never flash onto Dark canvas", topLeftPixel == lightTileBg)

        // Release async Dark reload -> provider swaps, revision bumps, isThemeReady flips true, Dark tiles render
        releaseDarkReload.countDown()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            provider.revision > lightRevision &&
                darkRenders.get() > 0 &&
                OfflineOsmPreviewTileCache.entryCount() > 0
        }
        composeRule.waitForIdle()
        assertEquals(
            OfflineMapThemeManager.builtInThemeKeyFor(true),
            OfflineMapTileProviderManager.getActiveThemeKey()
        )
        assertTrue("Fresh Dark tiles must render after theme sync completes", darkRenders.get() > 0)
    }

    @Test
    @Tst("TST-MAP-078.2")
    fun offlineMapTileProviderManager_reloadEvictsAndFencesPreviewCacheAfterProviderReloadCompletes() {
        writeSyntheticMonacoMap(context)
        val lightPng = syntheticTilePng(isDark = false)
        var onReloadInFlight: (() -> Unit)? = null

        val provider = MapsforgeOfflineTileProvider(
            engineFactory = { files, _, _, _ ->
                if (files.isEmpty()) {
                    null
                } else {
                    onReloadInFlight?.invoke()
                    stubTileEngine(supported = true, dark = false)
                }
            },
            resourceCacheClearer = {}
        )
        OfflineMapTileProviderManager.resetForTesting(provider, listOf(MONACO_BOUNDS))
        OfflineMapTileProviderManager.reload(context)
        val rev1 = provider.revision

        assertNotNull(OfflineOsmPreviewTileCache.decodeAndPut(provider, rev1, false, 4265, 2991, 13, lightPng))
        assertEquals(1, OfflineOsmPreviewTileCache.entryCount())

        // Simulate an in-flight pre-reload decode writing a stale rev1 tile WHILE provider.reload(...) executes
        var entryCountDuringReload = -1
        onReloadInFlight = {
            entryCountDuringReload = OfflineOsmPreviewTileCache.entryCount()
            OfflineOsmPreviewTileCache.decodeAndPut(provider, rev1, false, 4266, 2991, 13, lightPng)
        }

        OfflineMapTileProviderManager.reload(context)
        val rev2 = provider.revision
        assertTrue("Revision must advance after reload", rev2 > rev1)
        assertEquals("Cache must not be prematurely evicted before provider.reload completes", 1, entryCountDuringReload)
        assertEquals("Post-reload eviction must wipe stale tiles written during reload", 0, OfflineOsmPreviewTileCache.entryCount())
        assertEquals(0, OfflineOsmPreviewTileCache.sizeBytes())

        // Even a straggler pre-reload decode completing AFTER evictAll must be fenced out
        OfflineOsmPreviewTileCache.decodeAndPut(provider, rev1, false, 4267, 2991, 13, lightPng)
        assertEquals("Revision fence must block stale pre-reload cache repopulation", 0, OfflineOsmPreviewTileCache.entryCount())

        // Fresh post-reload tiles cache normally
        assertNotNull(OfflineOsmPreviewTileCache.decodeAndPut(provider, rev2, true, 4265, 2991, 13, syntheticTilePng(true)))
        assertEquals(1, OfflineOsmPreviewTileCache.entryCount())
    }

    @Test
    @Tst("TST-MAP-078.3")
    fun offlineOsmPreviewCanvas_dispatchesLongClickEvenWhenOnMapClickIsNull() {
        val provider = MapsforgeOfflineTileProvider(
            engineFactory = { files, _, _, _ -> if (files.isNotEmpty()) stubTileEngine(true, false) else null },
            resourceCacheClearer = {}
        ).apply { reload(listOf(File("monaco.map"))) }

        val viewport = OfflineOsmPreviewProjection.computeViewportForBounds(
            bounds = LatLngBounds(LatLng(43.7320, 7.4160), LatLng(43.7440, 7.4320)),
            widthPx = 720,
            heightPx = 360,
            paddingPx = 24,
            density = 2f
        )!!

        val longClicks = AtomicInteger(0)
        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                OfflineOsmPreviewCanvas(
                    viewport = viewport,
                    provider = provider,
                    providerRevision = provider.revision,
                    isDark = false,
                    modifier = Modifier.width(360.dp).height(180.dp),
                    onMapClick = null,
                    onMapLongClick = { longClicks.incrementAndGet() },
                    tileDispatcher = Dispatchers.IO
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(OFFLINE_OSM_PREVIEW_CANVAS_TEST_TAG)
            .assertIsDisplayed()
            .performTouchInput { longClick() }
        assertEquals("onMapLongClick must fire even when onMapClick is null", 1, longClicks.get())

        composeRule.onNodeWithTag(OFFLINE_OSM_PREVIEW_CANVAS_TEST_TAG).performClick()
        assertEquals("Single click with null onMapClick must no-op safely", 1, longClicks.get())
    }

    @Test
    @Tst("TST-MAP-078.4")
    fun offlineOsmPreviewCanvas_unmountMidFetchCancelsInFlightTileWorkCleanly() {
        val startedFirstTile = CountDownLatch(1)
        val releaseFirstTile = CountDownLatch(1)
        val fetchedCount = AtomicInteger(0)
        val slowEngine = object : OfflineVectorTileEngine {
            override val loadedMapCount: Int = 1
            override fun supportsTile(x: Int, y: Int, zoom: Int): Boolean = true
            override fun renderTilePng(x: Int, y: Int, zoom: Int): ByteArray {
                val n = fetchedCount.incrementAndGet()
                if (n == 1) {
                    startedFirstTile.countDown()
                    releaseFirstTile.await(3, TimeUnit.SECONDS)
                }
                return syntheticTilePng(false)
            }
            override fun close() = Unit
        }
        val provider = MapsforgeOfflineTileProvider(
            engineFactory = { files, _, _, _ -> if (files.isNotEmpty()) slowEngine else null },
            resourceCacheClearer = {}
        )
        provider.reload(listOf(File("monaco.map")))

        val viewport = OfflineOsmPreviewProjection.computeViewportForBounds(
            bounds = LatLngBounds(LatLng(43.7300, 7.4100), LatLng(43.7480, 7.4360)),
            widthPx = 720,
            heightPx = 360,
            paddingPx = 24,
            density = 2f
        )!!
        assertTrue("Need >= 2 tiles to assert mid-batch cancellation", viewport.tiles.size >= 2)

        var mounted by mutableStateOf(true)
        composeRule.setContent {
            ATrainingTrackerTheme {
                if (mounted) {
                    OfflineOsmPreviewCanvas(
                        viewport = viewport,
                        provider = provider,
                        providerRevision = provider.revision,
                        isDark = false,
                        modifier = Modifier.width(360.dp).height(180.dp),
                        tileDispatcher = Dispatchers.IO
                    )
                }
            }
        }

        assertTrue("Tile fetch should start off main thread", startedFirstTile.await(5, TimeUnit.SECONDS))
        // Simulate fast LazyColumn fling removing the card before remaining tiles execute
        composeRule.runOnIdle { mounted = false }
        composeRule.waitForIdle()
        releaseFirstTile.countDown()
        Thread.sleep(150)

        assertTrue(
            "Remaining tiles in batch must cancel cleanly after unmount (fetched=${fetchedCount.get()}, total=${viewport.tiles.size})",
            fetchedCount.get() < viewport.tiles.size
        )
    }

    @Test
    @Tst("TST-MAP-078.5")
    fun captureVisualGalleryPng_lightDarkAndUncoveredFallbackForRule85Inspection() {
        val lightEngine = stubTileEngine(supported = true, dark = false)
        val darkEngine = stubTileEngine(supported = true, dark = true)
        val lightProvider = MapsforgeOfflineTileProvider(
            engineFactory = { files, _, _, _ -> if (files.isNotEmpty()) lightEngine else null },
            resourceCacheClearer = {}
        ).apply { reload(listOf(File("monaco.map"))) }
        val darkProvider = MapsforgeOfflineTileProvider(
            engineFactory = { files, _, _, _ -> if (files.isNotEmpty()) darkEngine else null },
            resourceCacheClearer = {}
        ).apply { reload(listOf(File("monaco.map"))) }

        val track = sampleMonacoTrack()
        val viewport = OfflineOsmPreviewProjection.computeViewportForBounds(
            bounds = LatLngBounds(LatLng(43.7320, 7.4160), LatLng(43.7440, 7.4320)),
            widthPx = 752,
            heightPx = 320,
            paddingPx = 24,
            density = 2f,
            topPaddingPx = 80
        )!!
        val markers = listOf(
            OfflineOsmPreviewMarker.SensorPin(track.latLngs.first(), R.drawable.control_start, TTColor.StartPoint),
            OfflineOsmPreviewMarker.SensorPin(track.latLngs[1], R.drawable.ic_distance, TTColor.ApexPoint),
            OfflineOsmPreviewMarker.SensorPin(track.latLngs.last(), R.drawable.control_stop, TTColor.EndPoint)
        )

        composeRule.setContent {
            Column(
                modifier = Modifier
                    .width(400.dp)
                    .background(MaterialTheme.colorScheme.background)
                    .padding(12.dp)
                    .testTag("att_9851_visual_gallery"),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(color = MaterialTheme.colorScheme.surface) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Light: Stitched Offline OSM Preview", style = MaterialTheme.typography.labelMedium)
                            OfflineOsmPreviewCanvas(
                                viewport = viewport,
                                provider = lightProvider,
                                providerRevision = lightProvider.revision,
                                isDark = false,
                                modifier = Modifier.fillMaxWidth().height(160.dp),
                                polylines = listOf(PreviewPolyline(track.latLngs, TTColor.RouteSelected, 8f, true)),
                                markers = markers,
                                tileDispatcher = Dispatchers.IO
                            )
                        }
                    }
                }
                ATrainingTrackerTheme(darkTheme = true) {
                    Surface(color = MaterialTheme.colorScheme.surface) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Dark / AMOLED: Stitched Offline OSM Preview", style = MaterialTheme.typography.labelMedium)
                            OfflineOsmPreviewCanvas(
                                viewport = viewport,
                                provider = darkProvider,
                                providerRevision = darkProvider.revision,
                                isDark = true,
                                modifier = Modifier.fillMaxWidth().height(160.dp),
                                polylines = listOf(PreviewPolyline(track.latLngs, TTColor.DarkMapTrackCyan, 8f, true)),
                                markers = markers,
                                tileDispatcher = Dispatchers.IO
                            )
                        }
                    }
                }
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            OfflineOsmPreviewTileCache.entryCount() >= viewport.tiles.size * 2
        }
        composeRule.waitForIdle()

        val bitmap = composeRule.onNodeWithTag("att_9851_visual_gallery")
            .captureToImage()
            .asAndroidBitmap()
        val repoRoot = listOf(File(".."), File(".")).first { File(it, "docs/engineering/walkthroughs").exists() }
        val outFile = File(File(repoRoot, "docs/engineering/walkthroughs/img").apply { mkdirs() }, "ATT-9851_offline_preview_light_dark.png")
        FileOutputStream(outFile).use { fos -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos) }
        assertTrue("Gallery PNG must exist and be non-empty", outFile.exists() && outFile.length() > 1000L)
    }

    @Test
    @Tst("TST-WKO-041.7")
    fun workoutPathPreviewMap_offlineOsmReFramesInPlaceOnAsyncPostTrimShrinkAndCapturesBeforeAfterPng_TST_WKO_041_7() {
        OfflineMapPreferences.setBaseSource(context, MapBaseSource.OFFLINE_OSM)
        GoogleMapsAvailabilityGuard.setReadyForTesting(false)
        val regionalBounds = OfflineMapBounds(43.65, 7.35, 43.85, 7.55)
        writeSyntheticMapWithBounds(context, "monaco_region.map", regionalBounds)

        val requestedZooms = Collections.synchronizedList(mutableListOf<Int>())
        val fakeEngine = object : OfflineVectorTileEngine {
            override val loadedMapCount: Int = 1
            override fun supportsTile(x: Int, y: Int, zoom: Int): Boolean = true
            override fun renderTilePng(x: Int, y: Int, zoom: Int): ByteArray {
                requestedZooms.add(zoom)
                return syntheticTilePng(isDark = false)
            }
            override fun close() = Unit
        }
        val provider = MapsforgeOfflineTileProvider(
            engineFactory = { files, _, _, _ -> if (files.isNotEmpty()) fakeEngine else null },
            resourceCacheClearer = {}
        )
        OfflineMapTileProviderManager.resetForTesting(provider, listOf(regionalBounds))
        OfflineMapTileProviderManager.reload(context)

        val retainedWalk = listOf(
            LatLng(43.7320, 7.4160),
            LatLng(43.7365, 7.4195),
            LatLng(43.7395, 7.4220),
            LatLng(43.7360, 7.4205),
            LatLng(43.7330, 7.4180)
        )
        val carTail = listOf(
            LatLng(43.7550, 7.4500),
            LatLng(43.7800, 7.4850),
            LatLng(43.8050, 7.5150)
        )
        val uncutPoints = retainedWalk + carTail
        val uncutPoly = StreamSummaryCalculator.encodePolyline(uncutPoints)!!
        val trimmedPoly = StreamSummaryCalculator.encodePolyline(retainedWalk)!!
        val uncutGeo = StreamSummaryCalculator.computeBounds(uncutPoints)!!
        val trimmedGeo = StreamSummaryCalculator.computeBounds(retainedWalk)!!

        val uncutWorkout = WorkoutData(
            id = 10074L,
            finished = true,
            fileBaseName = "2026_12_06_walk_car",
            workoutName = "Walk + Car Tail (Uncut)",
            sportId = 1L,
            sportName = "Walk",
            bSportType = BSportType.RUN,
            startTimeS = 1_765_000_000L,
            formattedDate = "06.12.2026",
            formattedTime = "08:30",
            localDateTime = LocalDateTime.of(2026, 12, 6, 8, 30),
            equipmentName = null,
            equipmentId = -1L,
            commute = false,
            trainer = false,
            mapPolyline = uncutPoly,
            encodedAltitudes = "",
            encodedDistances = "",
            uploadToStrava = 0,
            totalDistance = 10_400.0,
            maxDisplacement = 10_100.0,
            activeTimeSec = 1_800L,
            totalTimeSec = 1_800L,
            avgSpeedMps = 5.7,
            ascentMeters = 45L,
            descentMeters = 40L,
            minAltitude = 10.0,
            maxAltitude = 55.0,
            startLatLng = uncutPoints.first(),
            endLatLng = uncutPoints.last(),
            maxDisplacementLatLng = uncutPoints.last(),
            description = null,
            goal = null,
            method = null,
            stravaSportName = null,
            minLat = uncutGeo.minLat,
            minLng = uncutGeo.minLng,
            maxLat = uncutGeo.maxLat,
            maxLng = uncutGeo.maxLng
        )
        val trimmedWorkout = uncutWorkout.copy(
            workoutName = "Morning Walk (Trimmed)",
            mapPolyline = trimmedPoly,
            totalDistance = 1_150.0,
            maxDisplacement = 960.0,
            activeTimeSec = 780L,
            totalTimeSec = 780L,
            avgSpeedMps = 1.47,
            startLatLng = retainedWalk.first(),
            endLatLng = retainedWalk.last(),
            maxDisplacementLatLng = retainedWalk[2],
            minLat = trimmedGeo.minLat,
            minLng = trimmedGeo.minLng,
            maxLat = trimmedGeo.maxLat,
            maxLng = trimmedGeo.maxLng
        )

        var workoutState by mutableStateOf(uncutWorkout)
        var labelState by mutableStateOf("Before: Uncut 10.4 km (Car Tail + Stale Apex)")

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .width(380.dp)
                        .padding(8.dp)
                        .testTag("att_10074_live_preview_card")
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(text = labelState, style = MaterialTheme.typography.labelLarge)
                        WorkoutPathPreviewMap(
                            workoutData = workoutState,
                            startTitle = "Start",
                            endTitle = "Stop",
                            modifier = Modifier.fillMaxWidth().height(180.dp),
                            onMapClick = {}
                        )
                    }
                }
            }
        }

        // Compute exact expected tile counts (width = (380 - 16)dp = 364dp = 728px @ xhdpi, height = 180dp = 360px)
        val density = context.resources.displayMetrics.density
        val widthPx = (364f * density).toInt()
        val heightPx = (180f * density).toInt()
        val topPadPx = maxOf(20, (40f * density).toInt().coerceAtMost(heightPx / 3))
        val expectedUncutTiles = OfflineOsmPreviewProjection.computeViewportForBounds(
            bounds = LatLngBounds(LatLng(uncutGeo.minLat, uncutGeo.minLng), LatLng(uncutGeo.maxLat, uncutGeo.maxLng)),
            widthPx = widthPx,
            heightPx = heightPx,
            paddingPx = 20,
            density = density,
            topPaddingPx = topPadPx
        )!!.tiles.size
        val expectedTrimmedTiles = OfflineOsmPreviewProjection.computeViewportForBounds(
            bounds = LatLngBounds(LatLng(trimmedGeo.minLat, trimmedGeo.minLng), LatLng(trimmedGeo.maxLat, trimmedGeo.maxLng)),
            widthPx = widthPx,
            heightPx = heightPx,
            paddingPx = 20,
            density = density,
            topPaddingPx = topPadPx
        )!!.tiles.size

        // 1. Wait until all Before (Uncut 10 km) tiles finish decoding into cache (zero captureToImage contention)
        composeRule.waitUntil(timeoutMillis = 10_000L) {
            requestedZooms.isNotEmpty() && OfflineOsmPreviewTileCache.entryCount() >= expectedUncutTiles
        }
        composeRule.waitForIdle()
        val uncutMaxZoom = synchronized(requestedZooms) { requestedZooms.max() }
        val beforeBitmap = composeRule.onNodeWithTag("att_10074_live_preview_card")
            .captureToImage()
            .asAndroidBitmap()

        // 2. Async Stop & Trim mutates WorkoutData IN-PLACE (no unmount, no scroll off-screen)
        requestedZooms.clear()
        OfflineOsmPreviewTileCache.evictAll()
        composeRule.runOnIdle {
            workoutState = trimmedWorkout
            labelState = "After: Trimmed 1.15 km Walk (In-Place Re-Fit)"
        }
        composeRule.waitForIdle()
        composeRule.waitUntil(timeoutMillis = 10_000L) {
            requestedZooms.isNotEmpty() && OfflineOsmPreviewTileCache.entryCount() >= expectedTrimmedTiles
        }
        composeRule.waitForIdle()
        val trimmedMaxZoom = synchronized(requestedZooms) { requestedZooms.max() }
        val afterBitmap = composeRule.onNodeWithTag("att_10074_live_preview_card")
            .captureToImage()
            .asAndroidBitmap()

        assertTrue(
            "Trimmed Offline OSM preview must zoom significantly closer in-place (uncut=$uncutMaxZoom, trimmed=$trimmedMaxZoom)",
            trimmedMaxZoom >= uncutMaxZoom + 2
        )

        // Verify pixels actually re-framed between Before and After
        var diffPixels = 0
        val w = minOf(beforeBitmap.width, afterBitmap.width)
        val h = minOf(beforeBitmap.height, afterBitmap.height)
        for (y in 0 until h step 4) {
            for (x in 0 until w step 4) {
                if (beforeBitmap.getPixel(x, y) != afterBitmap.getPixel(x, y)) diffPixels++
            }
        }
        assertTrue("Re-framed After preview must visually differ from uncut Before preview", diffPixels > 100)

        // Stitch Before (top) and After (bottom) into one Rule 8.5 evidence PNG
        val gap = 16
        val composite = Bitmap.createBitmap(w, beforeBitmap.height + afterBitmap.height + gap, Bitmap.Config.ARGB_8888)
        val c = Canvas(composite)
        c.drawColor(android.graphics.Color.rgb(225, 228, 232))
        c.drawBitmap(beforeBitmap, 0f, 0f, null)
        c.drawBitmap(afterBitmap, 0f, (beforeBitmap.height + gap).toFloat(), null)

        val repoRoot = listOf(File(".."), File(".")).first { File(it, "docs/engineering/walkthroughs").exists() }
        val outFile = File(
            File(repoRoot, "docs/engineering/walkthroughs/img").apply { mkdirs() },
            "ATT-10074_post_trim_preview_reframe.png"
        )
        FileOutputStream(outFile).use { fos -> composite.compress(Bitmap.CompressFormat.PNG, 100, fos) }
        assertTrue("Before/After PNG must exist and be non-empty", outFile.exists() && outFile.length() > 1000L)
    }

    private companion object {
        val MONACO_BOUNDS = OfflineMapBounds(43.72, 7.40, 43.76, 7.45)

        fun writeSyntheticMonacoMap(context: Context) {
            writeSyntheticMapWithBounds(context, "monaco.map", MONACO_BOUNDS)
        }

        fun writeSyntheticMapWithBounds(context: Context, fileName: String, bounds: OfflineMapBounds) {
            val mapsDir = OfflineMapStorage.getMapsDirectory(context, createIfMissing = true)!!
            val out = ByteArrayOutputStream(64)
            java.io.DataOutputStream(out).use { data ->
                data.write(OfflineMapHeaderParser.MAGIC_STRING.toByteArray(Charsets.US_ASCII))
                data.writeInt(40)
                data.writeInt(5)
                data.writeLong(60L)
                data.writeLong(1764028800000L)
                data.writeInt((bounds.minLat * 1_000_000.0).toInt())
                data.writeInt((bounds.minLon * 1_000_000.0).toInt())
                data.writeInt((bounds.maxLat * 1_000_000.0).toInt())
                data.writeInt((bounds.maxLon * 1_000_000.0).toInt())
            }
            File(mapsDir, fileName).writeBytes(out.toByteArray())
        }

        fun sampleMonacoTrack(): MapTrack = MapTrack(
            id = 101L,
            type = TrackType.BEST,
            bSportType = BSportType.BIKE,
            path = listOf(
                PathPoint(0.0, LatLng(43.7320, 7.4160)),
                PathPoint(1200.0, LatLng(43.7440, 7.4250)),
                PathPoint(2500.0, LatLng(43.7355, 7.4320))
            ),
            minLat = 43.7320, minLng = 7.4160, maxLat = 43.7440, maxLng = 7.4320
        )

        fun sampleMonacoRoute(): MapRoute = MapRoute(
            id = 202L,
            name = "Monaco Coastal Loop",
            isSelected = true,
            bSportType = BSportType.BIKE,
            path = sampleMonacoTrack().path,
            waypoints = listOf(
                RouteWaypoint(
                    id = 1L,
                    name = "Water",
                    description = "",
                    latLng = LatLng(43.7384, 7.4246),
                    altitude = 20.0,
                    type = WaypointType.POI_WATER
                )
            )
        )

        fun sampleMunichTrack(): MapTrack = MapTrack(
            id = 303L,
            type = TrackType.BEST,
            bSportType = BSportType.RUN,
            path = listOf(
                PathPoint(0.0, LatLng(48.1351, 11.5820)),
                PathPoint(1000.0, LatLng(48.1450, 11.5920))
            ),
            minLat = 48.1351, minLng = 11.5820, maxLat = 48.1450, maxLng = 11.5920
        )

        fun stubTileEngine(
            supported: Boolean,
            dark: Boolean,
            renderCounter: AtomicInteger? = null
        ): OfflineVectorTileEngine = object : OfflineVectorTileEngine {
            override val loadedMapCount: Int = 1
            override fun supportsTile(x: Int, y: Int, zoom: Int): Boolean = supported
            override fun renderTilePng(x: Int, y: Int, zoom: Int): ByteArray {
                renderCounter?.incrementAndGet()
                return syntheticTilePng(dark)
            }
            override fun close() = Unit
        }

        fun syntheticTilePng(isDark: Boolean): ByteArray {
            val bm = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bm)
            canvas.drawColor(if (isDark) TTColor.DarkMapCanvas.toArgb() else android.graphics.Color.rgb(238, 242, 232))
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
    }
}
