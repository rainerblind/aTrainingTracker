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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.database.RouteSource
import com.atrainingtracker.trainingtracker.database.RouteSummary
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.ui.aftermath.workoutlist.WorkoutPathPreviewMap
import com.atrainingtracker.trainingtracker.ui.map.GoogleMapsAvailabilityGuard
import com.atrainingtracker.trainingtracker.ui.map.MapMemoryTrimHelper
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.ui.routes.RouteItem
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.util.StreamSummaryCalculator
import com.google.android.gms.maps.model.LatLng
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
import org.junit.runner.RunWith
import org.mapsforge.map.rendertheme.XmlRenderTheme
import org.mapsforge.map.rendertheme.internal.MapsforgeThemes
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.time.LocalDateTime
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs

/**
 * Unit and behavioral Robolectric Compose UI tests verifying sport-specific Offline OSM render
 * themes on map preview cards, `(theme, isDark, x, y, zoom)` cache key isolation, bounded
 * multi-theme LRU retention (`<= 3` standard / `<= 2` low-RAM), and `MapMemoryTrimHelper` release
 * (`REQ-MAP-085`, `TST-MAP-085.1`..`TST-MAP-085.4`, `ATT-10055`).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xhdpi")
class OfflineOsmPreviewSportThemeTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(OfflineMapPreferences.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
        OfflineMapPreferences.resetForTesting()
        OfflineMapThemeResolver.resetForTesting()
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
        OfflineMapThemeResolver.resetForTesting()
        OfflineMapPreferences.resetForTesting()
        GoogleMapsAvailabilityGuard.resetForTesting()
        OfflineMapStorage.getMapsDirectory(context, createIfMissing = false)
            ?.listFiles()
            ?.forEach { it.delete() }
    }

    @Test
    @Tst("TST-MAP-085.1")
    fun mixedSportWorkoutAndRoutePreviews_renderDistinctResolvedThemesWithoutTileBleedThroughOrReloadPingPong() {
        OfflineMapPreferences.setBaseSource(context, MapBaseSource.OFFLINE_OSM)
        OfflineMapPreferences.setRenderTheme(context, OfflineMapRenderTheme.STANDARD_STREET)
        GoogleMapsAvailabilityGuard.setReadyForTesting(false)
        writeSyntheticMonacoMap(context)

        val renderedThemeKeys = Collections.synchronizedSet(mutableSetOf<String>())
        val pooledEngine = ThemeColorTrackingEngine(
            primaryThemeKey = OfflineMapThemeManager.expectedThemeKey(OfflineMapRenderTheme.STANDARD_STREET, false),
            maxSecondaryThemes = BoundedRenderThemePool.STANDARD_MAX_PREVIEW_THEMES,
            onRenderThemeKey = { renderedThemeKeys.add(it) }
        )
        val reloadCalls = AtomicInteger(0)
        val provider = MapsforgeOfflineTileProvider(
            engineFactory = { files, _, _, _ ->
                if (files.isEmpty()) null else {
                    reloadCalls.incrementAndGet()
                    pooledEngine
                }
            },
            resourceCacheClearer = {}
        )
        OfflineMapTileProviderManager.resetForTesting(provider, listOf(MONACO_BOUNDS))
        OfflineMapTileProviderManager.reload(context)
        val baselineRevision = provider.revision
        val baselineReloads = reloadCalls.get()

        // Both Bike (sportId=3L -> MAPSFORGE_BIKER) and Run (sportId=2L -> HIKING_TRAIL) share
        // IDENTICAL Monaco coordinates & tile (x, y, zoom) to prove zero tile bleed-through!
        val bikeWorkout = sampleWorkout(id = 1001L, sportId = 3L, sportName = "Bike", bSportType = BSportType.BIKE)
        val runWorkout = sampleWorkout(id = 1002L, sportId = 2L, sportName = "Run", bSportType = BSportType.RUN)
        val bikeRouteSummary = RouteSummary(
            id = 2001L,
            externalId = "r_bike",
            name = "Gravel Coastal Route",
            description = "",
            isSelected = true,
            distance = 4500.0,
            elevationGain = 120.0,
            bSportType = BSportType.BIKE,
            source = RouteSource.LOCAL_GPX
        )
        val runRouteSummary = bikeRouteSummary.copy(
            id = 2002L,
            externalId = "r_run",
            name = "Trail Run Loop",
            bSportType = BSportType.RUN
        )

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Surface(color = MaterialTheme.colorScheme.background) {
                    Column(
                        modifier = Modifier.width(380.dp).padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("Bike (MAPSFORGE_BIKER)")
                        WorkoutPathPreviewMap(
                            workoutData = bikeWorkout,
                            startTitle = "Start",
                            endTitle = "Stop",
                            modifier = Modifier.fillMaxWidth().height(120.dp).testTag("bike_workout_preview"),
                            onMapClick = {}
                        )
                        Text("Run (HIKING_TRAIL)")
                        WorkoutPathPreviewMap(
                            workoutData = runWorkout,
                            startTitle = "Start",
                            endTitle = "Stop",
                            modifier = Modifier.fillMaxWidth().height(120.dp).testTag("run_workout_preview"),
                            onMapClick = {}
                        )
                        RouteItem(
                            summary = bikeRouteSummary,
                            pathPoints = MONACO_PATH_POINTS,
                            onMapClick = {},
                            onHeaderClick = {},
                            onToggleSelection = { _, _ -> },
                            onDeleteConfirmed = {},
                            modifier = Modifier.testTag("bike_route_card")
                        )
                        RouteItem(
                            summary = runRouteSummary,
                            pathPoints = MONACO_PATH_POINTS,
                            onMapClick = {},
                            onHeaderClick = {},
                            onToggleSelection = { _, _ -> },
                            onDeleteConfirmed = {},
                            modifier = Modifier.testTag("run_route_card")
                        )
                    }
                }
            }
        }

        val expectedBikeKey = OfflineMapThemeManager.expectedThemeKey(OfflineMapRenderTheme.MAPSFORGE_BIKER, false)
        val expectedRunKey = OfflineMapThemeManager.expectedThemeKey(OfflineMapRenderTheme.HIKING_TRAIL, false)
        val expectedBikeRouteKey = OfflineMapThemeManager.expectedThemeKey(OfflineMapRenderTheme.CYCLING_GRAVEL, false)

        composeRule.waitUntil(timeoutMillis = 8_000L) {
            expectedBikeKey in renderedThemeKeys &&
                expectedRunKey in renderedThemeKeys &&
                expectedBikeRouteKey in renderedThemeKeys
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("bike_workout_preview").assertIsDisplayed()
        composeRule.onNodeWithTag("run_workout_preview").assertIsDisplayed()

        // Capture rendered bitmaps for both overlapping cards and assert distinct theme pixel signatures
        val bikeBitmap = composeRule.onNodeWithTag("bike_workout_preview").captureToImage().asAndroidBitmap()
        val runBitmap = composeRule.onNodeWithTag("run_workout_preview").captureToImage().asAndroidBitmap()

        // Remember PathPreviewMap applies Light desaturation (0.30f) + white scrim (0.28f); sample interior tile pixel
        val bikeSample = bikeBitmap.getPixel(12, 12)
        val runSample = runBitmap.getPixel(12, 12)
        assertNotEquals(
            "Bike (MAPSFORGE_BIKER) and Run (HIKING_TRAIL) previews over identical coords must render distinct theme tiles without bleed-through",
            bikeSample,
            runSample
        )
        // Bike synthetic tile is blue-tinted (B > R), Run synthetic tile is amber/warm-tinted (R > B)
        assertTrue(
            "Bike preview tile pixel must retain blue-dominant BIKER signature (rgb=${android.graphics.Color.red(bikeSample)},${android.graphics.Color.green(bikeSample)},${android.graphics.Color.blue(bikeSample)})",
            android.graphics.Color.blue(bikeSample) > android.graphics.Color.red(bikeSample) + 5
        )
        assertTrue(
            "Run preview tile pixel must retain warm red-dominant HIKING_TRAIL signature (rgb=${android.graphics.Color.red(runSample)},${android.graphics.Color.green(runSample)},${android.graphics.Color.blue(runSample)})",
            android.graphics.Color.red(runSample) > android.graphics.Color.blue(runSample) + 5
        )

        // Verify zero provider.reload() ping-pong across mixed-sport cards!
        assertEquals("Mixed-sport list must not trigger reload ping-pong", baselineRevision, provider.revision)
        assertEquals("Reload count must stay stable across mixed-sport cards", baselineReloads, reloadCalls.get())
        assertTrue(
            "Retained secondary render themes must stay within standard LRU cap <= 3, was ${provider.retainedPreviewRenderThemeCount()}",
            provider.retainedPreviewRenderThemeCount() <= BoundedRenderThemePool.STANDARD_MAX_PREVIEW_THEMES
        )
    }

    @Test
    @Tst("TST-MAP-085.2")
    fun previewTileCache_isolatesAllSixRenderThemesAndLightDarkAtIdenticalCoordinates() {
        val provider = MapsforgeOfflineTileProvider(
            engineFactory = { _, _, _, _ -> null },
            resourceCacheClearer = {}
        )
        val revision = 5L
        val x = 4265
        val y = 2991
        val zoom = 13

        val expectedRgbByTheme = mapOf(
            OfflineMapRenderTheme.CYCLING_GRAVEL to android.graphics.Color.rgb(210, 240, 210),
            OfflineMapRenderTheme.HIKING_TRAIL to android.graphics.Color.rgb(245, 220, 175),
            OfflineMapRenderTheme.MINIMAL_COURSE to android.graphics.Color.rgb(235, 235, 235),
            OfflineMapRenderTheme.STANDARD_STREET to android.graphics.Color.rgb(240, 210, 235),
            OfflineMapRenderTheme.MAPSFORGE_BIKER to android.graphics.Color.rgb(185, 215, 250),
            OfflineMapRenderTheme.ROAD_TOURING to android.graphics.Color.rgb(250, 200, 195)
        )

        // Store all 6 presets in Light mode at identical (x, y, zoom)
        expectedRgbByTheme.forEach { (theme, color) ->
            val stored = OfflineOsmPreviewTileCache.decodeAndPut(
                provider = provider,
                revision = revision,
                isDark = false,
                x = x,
                y = y,
                zoom = zoom,
                pngBytes = solidTilePng(color),
                renderTheme = theme
            )
            assertNotNull("Theme $theme must decode cleanly", stored)
        }
        // Also store Dark variant for MAPSFORGE_BIKER at identical (x, y, zoom)
        val darkBikerColor = android.graphics.Color.rgb(24, 38, 62)
        assertNotNull(
            OfflineOsmPreviewTileCache.decodeAndPut(
                provider = provider,
                revision = revision,
                isDark = true,
                x = x,
                y = y,
                zoom = zoom,
                pngBytes = solidTilePng(darkBikerColor),
                renderTheme = OfflineMapRenderTheme.MAPSFORGE_BIKER
            )
        )

        assertEquals(7, OfflineOsmPreviewTileCache.entryCount())

        // Every theme retrieves its exact isolated bitmap without collision
        expectedRgbByTheme.forEach { (theme, expectedColor) ->
            val fetched = OfflineOsmPreviewTileCache.get(provider, revision, false, x, y, zoom, theme)
            assertNotNull("Cached tile for $theme must be present", fetched)
            val px = fetched!!.asAndroidBitmap().getPixel(8, 8)
            assertTrue(
                "Theme $theme pixel must match its own color without bleed-through",
                colorsClose(expectedColor, px, tolerance = 12)
            )
        }
        val darkFetched = OfflineOsmPreviewTileCache.get(
            provider, revision, true, x, y, zoom, OfflineMapRenderTheme.MAPSFORGE_BIKER
        )
        assertNotNull(darkFetched)
        assertTrue(colorsClose(darkBikerColor, darkFetched!!.asAndroidBitmap().getPixel(8, 8), tolerance = 12))
    }

    @Test
    @Tst("TST-MAP-085.3")
    fun boundedRenderThemePoolAndProvider_enforcesLruCapAcrossSixThemesAndProtectsBorrowedHandles() {
        // Verify device-class cap selection
        assertEquals(
            BoundedRenderThemePool.LOW_RAM_MAX_PREVIEW_THEMES,
            BoundedRenderThemePool.computeMaxPreviewRenderThemes(memoryClassMb = 128, isLowRamDevice = false)
        )
        assertEquals(
            BoundedRenderThemePool.LOW_RAM_MAX_PREVIEW_THEMES,
            BoundedRenderThemePool.computeMaxPreviewRenderThemes(memoryClassMb = 512, isLowRamDevice = true)
        )
        assertEquals(
            BoundedRenderThemePool.STANDARD_MAX_PREVIEW_THEMES,
            BoundedRenderThemePool.computeMaxPreviewRenderThemes(memoryClassMb = 256, isLowRamDevice = false)
        )

        class RefCountedThemeHandle(val id: String) {
            val refs = AtomicInteger(1)
            fun acquire() { refs.incrementAndGet() }
            fun release() { refs.decrementAndGet() }
        }

        val handles = LinkedHashMap<String, RefCountedThemeHandle>()
        val pool = BoundedRenderThemePool<RefCountedThemeHandle>(
            maxEntries = 2,
            onAcquireRef = { it.acquire() },
            onReleaseRef = { it.release() }
        )

        // Borrow t1 and HOLD it in-flight while scrolling past t2, t3, t4!
        val t1Borrowed = pool.borrowOrCreate("t1") { RefCountedThemeHandle("t1").also { handles["t1"] = it } }!!
        assertEquals(2, t1Borrowed.refs.get()) // 1 pool + 1 borrowed
        assertEquals(1, pool.size())

        val t2 = pool.borrowOrCreate("t2") { RefCountedThemeHandle("t2").also { handles["t2"] = it } }!!
        pool.releaseBorrowed(t2)
        assertEquals(2, pool.size())
        assertEquals(1, t2.refs.get())

        // Touch t2 so t1 is eldest, then insert t3 -> t1 evicted from pool, STILL alive (refs == 1) until released!
        val t2Again = pool.borrowOrCreate("t2") { error("Must hit LRU cache") }!!
        pool.releaseBorrowed(t2Again)
        val t3 = pool.borrowOrCreate("t3") { RefCountedThemeHandle("t3").also { handles["t3"] = it } }!!
        pool.releaseBorrowed(t3)

        assertEquals("Pool size must remain capped at 2", 2, pool.size())
        assertFalse("t1 must be evicted from pool", pool.containsKey("t1"))
        assertTrue("t2 must stay retained", pool.containsKey("t2"))
        assertTrue("t3 must stay retained", pool.containsKey("t3"))
        assertEquals("Borrowed t1 handle MUST remain alive while in-flight", 1, t1Borrowed.refs.get())

        // Releasing borrowed t1 drops its refCount cleanly to 0
        pool.releaseBorrowed(t1Borrowed)
        assertEquals(0, t1Borrowed.refs.get())

        // Insert t4 -> evicts t2 (refCount drops to 0)
        val t4 = pool.borrowOrCreate("t4") { RefCountedThemeHandle("t4").also { handles["t4"] = it } }!!
        pool.releaseBorrowed(t4)
        assertEquals(2, pool.size())
        assertEquals(0, t2.refs.get())

        // Close releases all remaining handles cleanly and rejects future borrows
        assertEquals(2, pool.close())
        assertEquals(0, pool.size())
        assertEquals(0, t3.refs.get())
        assertEquals(0, t4.refs.get())
        assertNull(pool.borrowOrCreate("t5") { RefCountedThemeHandle("t5") })

        // Provider-level scrolling across all 6 presets enforces <= 3 cap and primary theme reuse
        val primaryKey = OfflineMapThemeManager.expectedThemeKey(OfflineMapRenderTheme.CYCLING_GRAVEL, false)
        val engine = ThemeColorTrackingEngine(
            primaryThemeKey = primaryKey,
            maxSecondaryThemes = BoundedRenderThemePool.STANDARD_MAX_PREVIEW_THEMES
        )
        val provider = MapsforgeOfflineTileProvider(
            maxPreviewRenderThemes = BoundedRenderThemePool.STANDARD_MAX_PREVIEW_THEMES,
            engineFactory = { _, _, _, _ -> engine },
            resourceCacheClearer = {}
        )
        provider.reload(listOf(File("monaco.map")), themeKey = primaryKey)

        // Primary theme does NOT consume a secondary pool slot
        val primaryTile = provider.getTileForTheme(
            x = 4265,
            y = 2991,
            zoom = 13,
            renderTheme = OfflineMapRenderTheme.CYCLING_GRAVEL,
            isDark = false,
            themeKey = primaryKey
        ) { MapsforgeThemes.DEFAULT }
        assertTrue(primaryTile.data != null && primaryTile.data!!.isNotEmpty())
        assertEquals("Primary theme must reuse primary renderer without taking a secondary LRU slot", 0, provider.retainedPreviewRenderThemeCount())

        // Rapidly render remaining 5 secondary themes at identical coordinates
        val secondaryThemes = OfflineMapRenderTheme.BUILT_IN_PRESETS.filter { it != OfflineMapRenderTheme.CYCLING_GRAVEL }
        val distinctPayloads = mutableSetOf<Int>()
        secondaryThemes.forEach { preset ->
            val key = OfflineMapThemeManager.expectedThemeKey(preset, false)
            val tile = provider.getTileForTheme(4265, 2991, 13, preset, false, key) { MapsforgeThemes.DEFAULT }
            assertNotNull(tile.data)
            distinctPayloads.add(tile.data!!.contentHashCode())
            assertTrue(
                "Retained secondary theme count must never exceed 3 (was ${provider.retainedPreviewRenderThemeCount()})",
                provider.retainedPreviewRenderThemeCount() <= BoundedRenderThemePool.STANDARD_MAX_PREVIEW_THEMES
            )
        }
        assertEquals("All 5 secondary themes must produce distinct PNG payloads with zero collision", 5, distinctPayloads.size)
        assertEquals(3, provider.retainedPreviewRenderThemeCount())
    }

    @Test
    @Tst("TST-MAP-085.4")
    @Suppress("DEPRECATION")
    fun mapMemoryTrimHelper_evictsDecodedTilesProviderPngCacheAndSecondaryThemesWhilePreservingOpenMaps() {
        val primaryKey = OfflineMapThemeManager.expectedThemeKey(OfflineMapRenderTheme.CYCLING_GRAVEL, false)
        val engine = ThemeColorTrackingEngine(
            primaryThemeKey = primaryKey,
            maxSecondaryThemes = BoundedRenderThemePool.STANDARD_MAX_PREVIEW_THEMES
        )
        val provider = MapsforgeOfflineTileProvider(
            engineFactory = { _, _, _, _ -> engine },
            resourceCacheClearer = {}
        )
        provider.reload(listOf(File("monaco.map")), themeKey = primaryKey)
        OfflineMapTileProviderManager.resetForTesting(provider, listOf(MONACO_BOUNDS))

        listOf(
            OfflineMapRenderTheme.MAPSFORGE_BIKER,
            OfflineMapRenderTheme.HIKING_TRAIL,
            OfflineMapRenderTheme.ROAD_TOURING
        ).forEach { theme ->
            val key = OfflineMapThemeManager.expectedThemeKey(theme, false)
            val tile = provider.getTileForTheme(4265, 2991, 13, theme, false, key) { MapsforgeThemes.DEFAULT }
            OfflineOsmPreviewTileCache.decodeAndPut(
                provider, provider.revision, false, 4265, 2991, 13, tile.data!!, theme
            )
        }
        assertEquals(3, provider.retainedPreviewRenderThemeCount())
        assertEquals(3, provider.cacheEntryCount())
        assertEquals(3, OfflineOsmPreviewTileCache.entryCount())

        // Mild foreground pressure does NOT churn caches or secondary themes
        assertFalse(MapMemoryTrimHelper.trimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE))
        assertEquals(3, provider.retainedPreviewRenderThemeCount())
        assertEquals(3, provider.cacheEntryCount())
        assertEquals(3, OfflineOsmPreviewTileCache.entryCount())

        // Actionable pressure releases preview tile cache, PNG cache, and all secondary render themes
        assertTrue(MapMemoryTrimHelper.trimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW))
        assertEquals(0, OfflineOsmPreviewTileCache.entryCount())
        assertEquals(0, provider.cacheEntryCount())
        assertEquals(0, provider.retainedPreviewRenderThemeCount())
        assertEquals("Live .map handles must remain open across trimMemory", 1, provider.installedMapCount)

        // Repopulate and verify onLowMemory() also evicts cleanly
        val key = OfflineMapThemeManager.expectedThemeKey(OfflineMapRenderTheme.HIKING_TRAIL, false)
        val tile = provider.getTileForTheme(4265, 2991, 13, OfflineMapRenderTheme.HIKING_TRAIL, false, key) {
            MapsforgeThemes.DEFAULT
        }
        OfflineOsmPreviewTileCache.decodeAndPut(
            provider, provider.revision, false, 4265, 2991, 13, tile.data!!, OfflineMapRenderTheme.HIKING_TRAIL
        )
        assertEquals(1, provider.retainedPreviewRenderThemeCount())
        assertEquals(1, OfflineOsmPreviewTileCache.entryCount())

        MapMemoryTrimHelper.onLowMemory()
        assertEquals(0, OfflineOsmPreviewTileCache.entryCount())
        assertEquals(0, provider.cacheEntryCount())
        assertEquals(0, provider.retainedPreviewRenderThemeCount())
        assertEquals(1, provider.installedMapCount)
    }

    @Test
    @Tst("TST-MAP-085.1")
    fun pathPreviewMap_preservesActiveSportOverriddenPrimaryThemeWithoutStompingOrReloading() {
        OfflineMapPreferences.setBaseSource(context, MapBaseSource.OFFLINE_OSM)
        OfflineMapPreferences.setRenderTheme(context, OfflineMapRenderTheme.STANDARD_STREET)
        GoogleMapsAvailabilityGuard.setReadyForTesting(false)
        writeSyntheticMonacoMap(context)

        val renderedThemeKeys = Collections.synchronizedSet(mutableSetOf<String>())
        val reloadCalls = AtomicInteger(0)
        val hikingLightKey = OfflineMapThemeManager.expectedThemeKey(OfflineMapRenderTheme.HIKING_TRAIL, false)
        val hikingDarkKey = OfflineMapThemeManager.expectedThemeKey(OfflineMapRenderTheme.HIKING_TRAIL, true)
        val bikeLightKey = OfflineMapThemeManager.expectedThemeKey(OfflineMapRenderTheme.MAPSFORGE_BIKER, false)
        val bikeDarkKey = OfflineMapThemeManager.expectedThemeKey(OfflineMapRenderTheme.MAPSFORGE_BIKER, true)

        val provider = MapsforgeOfflineTileProvider(
            engineFactory = { files, _, _, _ ->
                if (files.isEmpty()) {
                    null
                } else {
                    reloadCalls.incrementAndGet()
                    ThemeColorTrackingEngine(
                        primaryThemeKey = hikingLightKey,
                        maxSecondaryThemes = BoundedRenderThemePool.STANDARD_MAX_PREVIEW_THEMES,
                        onRenderThemeKey = { renderedThemeKeys.add(it) }
                    )
                }
            },
            resourceCacheClearer = {}
        )
        OfflineMapTileProviderManager.resetForTesting(provider, listOf(MONACO_BOUNDS))
        // Simulate full-screen TrackOnMapScreen having synced a sport/session override (HIKING_TRAIL)
        // while the Global preference remains STANDARD_STREET.
        assertTrue(
            OfflineMapTileProviderManager.syncRenderTheme(
                context = context,
                isDark = false,
                renderTheme = OfflineMapRenderTheme.HIKING_TRAIL
            )
        )
        assertEquals(hikingLightKey, OfflineMapTileProviderManager.getActiveThemeKey())
        val baselineRevision = provider.revision
        val baselineReloads = reloadCalls.get()

        var isDark by mutableStateOf(false)
        val bikeWorkout = sampleWorkout(id = 3001L, sportId = 3L, sportName = "Bike", bSportType = BSportType.BIKE)

        // Mount PathPreviewMap (e.g., CreateLapOnMapSheet / MoveLapBoundaryOnMapSheet over TrackOnMapScreen)
        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = isDark) {
                WorkoutPathPreviewMap(
                    workoutData = bikeWorkout,
                    startTitle = "Start",
                    endTitle = "Stop",
                    modifier = Modifier.width(360.dp).height(140.dp).testTag("lap_sheet_preview"),
                    onMapClick = {}
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 8_000L) { bikeLightKey in renderedThemeKeys }
        composeRule.waitForIdle()

        // Finding 1 invariant: PathPreviewMap MUST NOT stomp TrackOnMapScreen's HIKING_TRAIL back to Global!
        assertEquals("PathPreviewMap must NOT trigger provider.reload() when primary theme is active", baselineReloads, reloadCalls.get())
        assertEquals("PathPreviewMap must NOT bump provider.revision (no TrackOnMapScreen cache flush)", baselineRevision, provider.revision)
        assertEquals(
            "Active primary theme key must remain HIKING_TRAIL (not stomped to STANDARD_STREET)",
            hikingLightKey,
            OfflineMapTileProviderManager.getActiveThemeKey()
        )

        // Flip Light -> Dark: PathPreviewMap still syncs isDark while preserving HIKING_TRAIL!
        composeRule.runOnIdle { isDark = true }
        composeRule.waitUntil(timeoutMillis = 8_000L) {
            OfflineMapTileProviderManager.getActiveThemeKey() == hikingDarkKey &&
                bikeDarkKey in renderedThemeKeys
        }
        composeRule.waitForIdle()
        assertEquals(hikingDarkKey, OfflineMapTileProviderManager.getActiveThemeKey())
        assertEquals("Light->Dark sync must trigger exactly 1 reload", baselineReloads + 1, reloadCalls.get())
    }

    @Test
    @Tst("TST-MAP-085.3")
    fun slowThemeCompilationInBorrowRenderTheme_doesNotBlockRenderLockOrReloadAndDeduplicatesPerKey() {
        val hikingKey = OfflineMapThemeManager.expectedThemeKey(OfflineMapRenderTheme.HIKING_TRAIL, false)
        val bikerKey = OfflineMapThemeManager.expectedThemeKey(OfflineMapRenderTheme.MAPSFORGE_BIKER, false)
        val gravelKey = OfflineMapThemeManager.expectedThemeKey(OfflineMapRenderTheme.CYCLING_GRAVEL, false)

        // 1. Verify BoundedRenderThemePool single-flight per-key deduplication & parallel distinct keys
        val factoryCalls = AtomicInteger(0)
        val enteredSlowFactory = CountDownLatch(1)
        val releaseSlowFactory = CountDownLatch(1)
        val enteredBorrow = CountDownLatch(1)
        val releaseBorrow = CountDownLatch(1)
        val pool = BoundedRenderThemePool<String>(maxEntries = 3)
        val executor = Executors.newFixedThreadPool(4)
        try {
            val f1 = executor.submit<String?> {
                pool.borrowOrCreate(hikingKey) {
                    factoryCalls.incrementAndGet()
                    enteredSlowFactory.countDown()
                    assertTrue(releaseSlowFactory.await(5, TimeUnit.SECONDS))
                    "compiled-$hikingKey"
                }
            }
            assertTrue("First caller must enter slow factory", enteredSlowFactory.await(5, TimeUnit.SECONDS))

            // Second caller for SAME key waits for single-flight (no duplicate compilation)
            val f2 = executor.submit<String?> {
                pool.borrowOrCreate(hikingKey) {
                    factoryCalls.incrementAndGet()
                    "duplicate-$hikingKey"
                }
            }
            // Third caller for DIFFERENT key compiles immediately in parallel without waiting!
            val f3 = executor.submit<String?> {
                pool.borrowOrCreate(bikerKey) { "compiled-$bikerKey" }
            }
            val bikerResult = f3.get(2, TimeUnit.SECONDS)
            assertEquals("compiled-$bikerKey", bikerResult)
            pool.releaseBorrowed(bikerResult!!)

            releaseSlowFactory.countDown()
            val r1 = f1.get(5, TimeUnit.SECONDS)
            val r2 = f2.get(5, TimeUnit.SECONDS)
            assertEquals("compiled-$hikingKey", r1)
            assertEquals("compiled-$hikingKey", r2)
            assertEquals("Concurrent misses on the same key must compile XML only once", 1, factoryCalls.get())
            pool.releaseBorrowed(r1!!)
            pool.releaseBorrowed(r2!!)

            // 2. Verify provider.getTileForTheme runs borrowRenderTheme OUTSIDE renderLock & stateLock.read
            val releasedCount = AtomicInteger(0)
            val blockingEngine = object : OfflineVectorTileEngine {
                override val loadedMapCount: Int = 1
                override fun supportsTile(x: Int, y: Int, zoom: Int): Boolean = true
                override fun renderTilePng(x: Int, y: Int, zoom: Int): ByteArray =
                    solidTilePng(colorForThemeKey(gravelKey))

                override fun borrowRenderTheme(
                    themeKey: String,
                    xmlRenderThemeProvider: () -> XmlRenderTheme
                ): BorrowedRenderThemeHandle {
                    if (themeKey == hikingKey) {
                        enteredBorrow.countDown()
                        assertTrue(releaseBorrow.await(5, TimeUnit.SECONDS))
                    }
                    return object : BorrowedRenderThemeHandle {
                        override fun close() {
                            releasedCount.incrementAndGet()
                        }
                    }
                }

                override fun renderTilePngWithBorrowedTheme(
                    x: Int,
                    y: Int,
                    zoom: Int,
                    themeKey: String,
                    themeHandle: BorrowedRenderThemeHandle
                ): ByteArray = solidTilePng(colorForThemeKey(themeKey))

                override fun close() = Unit
            }

            val provider = MapsforgeOfflineTileProvider(
                engineFactory = { files, _, _, _ -> if (files.isEmpty()) null else blockingEngine },
                resourceCacheClearer = {}
            )
            provider.reload(listOf(File("monaco.map")), themeKey = gravelKey)

            val slowThemedFuture = executor.submit<com.google.android.gms.maps.model.Tile> {
                provider.getTileForTheme(4265, 2991, 13, OfflineMapRenderTheme.HIKING_TRAIL, false, hikingKey) {
                    MapsforgeThemes.DEFAULT
                }
            }
            assertTrue("Slow themed worker must enter borrowRenderTheme", enteredBorrow.await(5, TimeUnit.SECONDS))

            // While Thread A is blocked in borrowRenderTheme, BOTH full-screen getTile() AND another
            // secondary theme getTileForTheme() MUST complete immediately without renderLock contention!
            val primaryTile = executor.submit<com.google.android.gms.maps.model.Tile> {
                provider.getTile(4265, 2991, 13)
            }.get(2, TimeUnit.SECONDS)
            assertTrue("Full-screen getTile must NOT be blocked by slow theme compilation", primaryTile.data?.isNotEmpty() == true)

            val bikerTile = executor.submit<com.google.android.gms.maps.model.Tile> {
                provider.getTileForTheme(4265, 2991, 13, OfflineMapRenderTheme.MAPSFORGE_BIKER, false, bikerKey) {
                    MapsforgeThemes.DEFAULT
                }
            }.get(2, TimeUnit.SECONDS)
            assertTrue("Other preview theme must NOT be blocked by slow theme compilation", bikerTile.data?.isNotEmpty() == true)

            // Even reload() (stateLock.write) MUST NOT block waiting on slow XML compilation!
            val reloadCount = executor.submit<Int> {
                provider.reload(listOf(File("monaco.map")), themeKey = gravelKey)
            }.get(2, TimeUnit.SECONDS)
            assertEquals("reload() must acquire stateLock.write without waiting for off-lock theme compile", 1, reloadCount)

            // Release slow borrow -> detects generation bump, returns NO_TILE, and closes its borrowed handle!
            releaseBorrow.countDown()
            val staleTile = slowThemedFuture.get(5, TimeUnit.SECONDS)
            assertEquals(com.google.android.gms.maps.model.TileProvider.NO_TILE, staleTile)
            assertEquals("Both biker handle and stale hiking handle must be released cleanly", 2, releasedCount.get())
        } finally {
            releaseSlowFactory.countDown()
            releaseBorrow.countDown()
            pool.close()
            executor.shutdownNow()
        }
    }

    private class ThemeColorTrackingEngine(
        private val primaryThemeKey: String,
        maxSecondaryThemes: Int,
        private val onRenderThemeKey: (String) -> Unit = {}
    ) : OfflineVectorTileEngine {
        private val pool = BoundedRenderThemePool<String>(maxEntries = maxSecondaryThemes)
        override val loadedMapCount: Int = 1

        private class StringBorrowedHandle(
            val value: String,
            private val onClose: () -> Unit
        ) : BorrowedRenderThemeHandle {
            override fun close() = onClose()
        }

        override fun supportsTile(x: Int, y: Int, zoom: Int): Boolean = true

        override fun renderTilePng(x: Int, y: Int, zoom: Int): ByteArray {
            onRenderThemeKey(primaryThemeKey)
            return solidTilePng(colorForThemeKey(primaryThemeKey))
        }

        override fun borrowRenderTheme(
            themeKey: String,
            xmlRenderThemeProvider: () -> XmlRenderTheme
        ): BorrowedRenderThemeHandle? {
            if (themeKey == primaryThemeKey) {
                return StringBorrowedHandle(themeKey) {}
            }
            val borrowed = pool.borrowOrCreate(themeKey) { themeKey } ?: return null
            return StringBorrowedHandle(borrowed) { pool.releaseBorrowed(borrowed) }
        }

        override fun renderTilePngWithBorrowedTheme(
            x: Int,
            y: Int,
            zoom: Int,
            themeKey: String,
            themeHandle: BorrowedRenderThemeHandle
        ): ByteArray? {
            val resolvedKey = (themeHandle as? StringBorrowedHandle)?.value ?: return null
            onRenderThemeKey(resolvedKey)
            return solidTilePng(colorForThemeKey(resolvedKey))
        }

        override fun evictSecondaryRenderThemes(): Int = pool.evictAll()

        override fun retainedSecondaryRenderThemeCount(): Int = pool.size()

        override fun close() {
            pool.close()
        }
    }

    private companion object {
        val MONACO_BOUNDS = OfflineMapBounds(43.72, 7.40, 43.76, 7.45)
        val MONACO_POINTS = listOf(
            LatLng(43.7320, 7.4160),
            LatLng(43.7400, 7.4240),
            LatLng(43.7355, 7.4320)
        )
        val MONACO_PATH_POINTS = listOf(
            PathPoint(0.0, MONACO_POINTS[0], 15.0),
            PathPoint(1200.0, MONACO_POINTS[1], 45.0),
            PathPoint(2500.0, MONACO_POINTS[2], 20.0)
        )

        fun colorForThemeKey(themeKey: String): Int = when {
            themeKey.contains("MAPSFORGE_BIKER") -> android.graphics.Color.rgb(90, 150, 245)
            themeKey.contains("HIKING_TRAIL") -> android.graphics.Color.rgb(245, 165, 75)
            themeKey.contains("CYCLING_GRAVEL") -> android.graphics.Color.rgb(115, 220, 130)
            themeKey.contains("ROAD_TOURING") -> android.graphics.Color.rgb(235, 110, 145)
            themeKey.contains("MINIMAL_COURSE") -> android.graphics.Color.rgb(225, 225, 225)
            else -> android.graphics.Color.rgb(200, 170, 235)
        }

        fun solidTilePng(argb: Int): ByteArray {
            val bm = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bm)
            canvas.drawColor(argb)
            val accent = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.rgb(
                    (android.graphics.Color.red(argb) * 0.85f).toInt(),
                    (android.graphics.Color.green(argb) * 0.85f).toInt(),
                    (android.graphics.Color.blue(argb) * 0.85f).toInt()
                )
                strokeWidth = 3f
                style = Paint.Style.STROKE
            }
            canvas.drawLine(0f, 128f, 256f, 128f, accent)
            val out = ByteArrayOutputStream(2048)
            bm.compress(Bitmap.CompressFormat.PNG, 100, out)
            return out.toByteArray()
        }

        fun colorsClose(expected: Int, actual: Int, tolerance: Int): Boolean =
            abs(android.graphics.Color.red(expected) - android.graphics.Color.red(actual)) <= tolerance &&
                abs(android.graphics.Color.green(expected) - android.graphics.Color.green(actual)) <= tolerance &&
                abs(android.graphics.Color.blue(expected) - android.graphics.Color.blue(actual)) <= tolerance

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

        fun sampleWorkout(
            id: Long,
            sportId: Long,
            sportName: String,
            bSportType: BSportType
        ): WorkoutData = WorkoutData(
            id = id,
            finished = true,
            fileBaseName = "w_$id",
            workoutName = "$sportName Monaco",
            sportId = sportId,
            sportName = sportName,
            bSportType = bSportType,
            startTimeS = 1_765_000_000L,
            formattedDate = "12.12.2026",
            formattedTime = "08:00",
            localDateTime = LocalDateTime.of(2026, 12, 12, 8, 0),
            equipmentName = null,
            equipmentId = -1L,
            commute = false,
            trainer = false,
            mapPolyline = StreamSummaryCalculator.encodePolyline(MONACO_POINTS)!!,
            encodedAltitudes = "",
            encodedDistances = "",
            uploadToStrava = 0,
            totalDistance = 2500.0,
            maxDisplacement = 1500.0,
            activeTimeSec = 600L,
            totalTimeSec = 600L,
            avgSpeedMps = 4.2,
            ascentMeters = 30L,
            descentMeters = 25L,
            minAltitude = 15.0,
            maxAltitude = 45.0,
            startLatLng = MONACO_POINTS.first(),
            endLatLng = MONACO_POINTS.last(),
            maxDisplacementLatLng = MONACO_POINTS[1],
            description = null,
            goal = null,
            method = null,
            stravaSportName = null,
            minLat = 43.7320,
            minLng = 7.4160,
            maxLat = 43.7400,
            maxLng = 7.4320
        )
    }
}
