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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.database.WorkoutCluster
import com.atrainingtracker.trainingtracker.database.WorkoutClusterStats
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.clusters.ClusterItem
import com.atrainingtracker.trainingtracker.ui.clusters.HEATMAP_POLYLINE_ALPHA
import com.atrainingtracker.trainingtracker.ui.clusters.WorkoutClustersViewModel
import com.atrainingtracker.trainingtracker.ui.clusters.buildClusterThumbnailPolylines
import com.atrainingtracker.trainingtracker.ui.map.GoogleMapsAvailabilityGuard
import com.atrainingtracker.trainingtracker.ui.map.MapTrack
import com.atrainingtracker.trainingtracker.ui.map.PREVIEW_CASING_EXTRA_WIDTH_DP
import com.atrainingtracker.trainingtracker.ui.map.PREVIEW_COMPACT_DOT_DIAMETER_DP
import com.atrainingtracker.trainingtracker.ui.map.PREVIEW_COMPACT_DOT_RING_WIDTH_DP
import com.atrainingtracker.trainingtracker.ui.map.PREVIEW_HEATMAP_ROUTE_WIDTH_DP
import com.atrainingtracker.trainingtracker.ui.map.PREVIEW_PRIMARY_ROUTE_WIDTH_DP
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.ui.map.PathPreviewMap
import com.atrainingtracker.trainingtracker.ui.map.PreviewPolyline
import com.atrainingtracker.trainingtracker.ui.map.TrackType
import com.atrainingtracker.trainingtracker.ui.map.createCompactDotMarkerBitmap
import com.atrainingtracker.trainingtracker.ui.map.resolvePreviewMarkerRingColor
import com.atrainingtracker.trainingtracker.ui.map.resolvePreviewPolylineCasingWidthPx
import com.atrainingtracker.trainingtracker.ui.map.resolvePreviewPolylineCoreWidthPx
import com.atrainingtracker.trainingtracker.ui.map.resolvePreviewRouteCasingColor
import com.atrainingtracker.trainingtracker.ui.map.resolvePreviewTrackColor
import com.atrainingtracker.trainingtracker.ui.map.shouldRenderPreviewApexMarker
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
import com.google.maps.android.PolyUtil
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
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
import java.util.concurrent.atomic.AtomicInteger

/**
 * Unit & behavioral Robolectric Compose UI verification suite for `ATT-10429` (`REQ-MAP-083`,
 * `TST-MAP-083.1`..`TST-MAP-083.5`): muted Offline OSM base tiles, dp-scaled cased route strokes,
 * compact ringed Start/End dots, default apex pin omission, and compact ODbL attribution.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xhdpi")
class PathPreviewRouteVisibilityTest {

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
    @Tst("TST-MAP-083.1")
    fun tileMuteStyle_differentiatesLightVsDarkAndDefaultCanvasPreservesUnmutedTiles() {
        val lightStyle = resolveOfflineOsmTileMuteStyle(isDark = false)
        assertEquals(0.30f, lightStyle.saturation, 0.01f)
        assertEquals(TTColor.PreviewTileWashLight, lightStyle.scrimColor)
        assertTrue("Light wash alpha must sit in 0.25..0.30", lightStyle.scrimAlpha in 0.25f..0.30f)

        val darkStyle = resolveOfflineOsmTileMuteStyle(isDark = true)
        assertEquals(0.45f, darkStyle.saturation, 0.01f)
        assertEquals(TTColor.PreviewTileDimDark, darkStyle.scrimColor)
        assertTrue("Dark dim alpha must sit in 0.15..0.20", darkStyle.scrimAlpha in 0.15f..0.20f)
        assertTrue("Dark mode desaturation must be gentler than Light mode", darkStyle.saturation > lightStyle.saturation)

        // Render vivid orange highway synthetic tile with muteBaseTiles = false (default) vs muteBaseTiles = true
        val vividProvider = MapsforgeOfflineTileProvider(
            engineFactory = { files, _, _, _ -> if (files.isNotEmpty()) stubVividOsmEngine(isDark = false) else null },
            resourceCacheClearer = {}
        ).apply { reload(listOf(File("monaco.map"))) }
        val viewport = OfflineOsmPreviewProjection.computeViewportForBounds(
            LatLngBounds(LatLng(43.7320, 7.4160), LatLng(43.7440, 7.4320)),
            widthPx = 360, heightPx = 180, paddingPx = 16, density = 2f
        )!!

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OfflineOsmPreviewCanvas(
                        viewport = viewport,
                        provider = vividProvider,
                        providerRevision = vividProvider.revision,
                        isDark = false,
                        modifier = Modifier.width(180.dp).height(90.dp).testTag("unmuted_canvas"),
                        showAttribution = false,
                        tileDispatcher = Dispatchers.IO
                    )
                    OfflineOsmPreviewCanvas(
                        viewport = viewport,
                        provider = vividProvider,
                        providerRevision = vividProvider.revision,
                        isDark = false,
                        modifier = Modifier.width(180.dp).height(90.dp).testTag("muted_canvas"),
                        showAttribution = false,
                        muteBaseTiles = true,
                        tileDispatcher = Dispatchers.IO
                    )
                }
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            OfflineOsmPreviewTileCache.entryCount() >= viewport.tiles.size
        }
        composeRule.waitForIdle()

        val unmutedBmp = composeRule.onNodeWithTag("unmuted_canvas").captureToImage().asAndroidBitmap()
        val mutedBmp = composeRule.onNodeWithTag("muted_canvas").captureToImage().asAndroidBitmap()

        val unmutedChroma = meanRgbChroma(unmutedBmp)
        val mutedChroma = meanRgbChroma(mutedBmp)
        val mutedNonWhiteRatio = nonUniformBackgroundRatio(mutedBmp, android.graphics.Color.WHITE)
        assertTrue(
            "Default unmuted canvas must preserve vivid tile saturation (unmuted=$unmutedChroma, muted=$mutedChroma)",
            unmutedChroma > mutedChroma * 2.0
        )
        assertTrue("Muted Light canvas must reduce vivid orange chroma strongly (got $mutedChroma)", mutedChroma in 1.0..18.0)
        assertTrue(
            "Muted Light canvas must still draw visible muted base tile roads/terrain (nonWhite=$mutedNonWhiteRatio)",
            mutedNonWhiteRatio > 0.50
        )
    }

    @Test
    @Tst("TST-MAP-083.2")
    fun casedPolylinesAndClusterHeatmap_scaleWithDensityAndAdaptToLightDarkThemes() {
        val density3x = 3f
        val primaryPoly = PreviewPolyline(
            points = MONACO_ROUTE_A,
            color = TTColor.RouteSelected,
            roundCaps = true,
            widthDp = PREVIEW_PRIMARY_ROUTE_WIDTH_DP,
            cased = true
        )
        val corePx = resolvePreviewPolylineCoreWidthPx(primaryPoly, density3x)
        val casingPx = resolvePreviewPolylineCasingWidthPx(corePx, density3x)
        assertEquals(PREVIEW_PRIMARY_ROUTE_WIDTH_DP * density3x, corePx, 0.01f)
        assertEquals((PREVIEW_PRIMARY_ROUTE_WIDTH_DP + PREVIEW_CASING_EXTRA_WIDTH_DP) * density3x, casingPx, 0.01f)
        assertTrue("Primary route core must sit in 3.5..4.0 dp", PREVIEW_PRIMARY_ROUTE_WIDTH_DP in 3.5f..4.0f)
        assertTrue("Casing extra width must sit in 2.5..3.0 dp", PREVIEW_CASING_EXTRA_WIDTH_DP in 2.5f..3.0f)

        // Backwards compatibility when widthDp is null (e.g., PeriodSummaryCard)
        val legacyPoly = PreviewPolyline(points = MONACO_ROUTE_A, color = Color.Blue, widthPx = 7f)
        assertEquals(7f, resolvePreviewPolylineCoreWidthPx(legacyPoly, density3x), 0.01f)

        // Light vs Dark casing and track color adaptation
        assertEquals(TTColor.PreviewRouteCasingLight, resolvePreviewRouteCasingColor(isDark = false))
        assertEquals(TTColor.PreviewRouteCasingDark, resolvePreviewRouteCasingColor(isDark = true))
        assertEquals(Color.Blue, resolvePreviewTrackColor(Color.Blue, isDark = false))
        assertEquals(TTColor.DarkMapTrackCyan, resolvePreviewTrackColor(Color.Blue, isDark = true))
        assertEquals(TTColor.DarkMapTrackCyan, resolvePreviewTrackColor(TTColor.RouteSelected, isDark = true))
        assertEquals(TTColor.StravaOrange, resolvePreviewTrackColor(TTColor.StravaOrange, isDark = true))

        // Cluster heatmap + authoritative route parameters
        val clusterPolys = buildClusterThumbnailPolylines(
            previewPolylines = listOf(PolyUtil.encode(MONACO_ROUTE_A), PolyUtil.encode(MONACO_ROUTE_B)),
            authoritativePolyline = PolyUtil.encode(MONACO_ROUTE_A),
            pathColor = Color.Blue,
            authoritativeColor = TTColor.DarkMapTrackCyan
        )
        assertEquals(3, clusterPolys.size)
        assertEquals(HEATMAP_POLYLINE_ALPHA, clusterPolys[0].color.alpha, 0.01f)
        assertTrue("Heatmap alpha must sit in 0.35..0.40", HEATMAP_POLYLINE_ALPHA in 0.35f..0.40f)
        assertEquals(PREVIEW_HEATMAP_ROUTE_WIDTH_DP, clusterPolys[0].widthDp!!, 0.01f)
        assertFalse("Heatmap secondary tracks stay uncased", clusterPolys[0].cased)
        assertEquals(TTColor.DarkMapTrackCyan, clusterPolys[2].color)
        assertEquals(PREVIEW_PRIMARY_ROUTE_WIDTH_DP, clusterPolys[2].widthDp!!, 0.01f)
        assertTrue("Authoritative cluster route must be cased", clusterPolys[2].cased)
        assertEquals(10f, clusterPolys[2].zIndex, 0.01f)
    }

    @Test
    @Tst("TST-MAP-083.3")
    fun compactEndpointDotsAndApexPinGating_omitDefaultApexButPreserveInteractiveLapHandles() {
        val samplePoint = LatLng(43.7384, 7.4246)
        assertFalse(
            "Default ic_distance mid-route apex must be omitted on PathPreviewMap previews",
            shouldRenderPreviewApexMarker(samplePoint, R.drawable.ic_distance)
        )
        assertFalse(
            "Null apex never renders",
            shouldRenderPreviewApexMarker(null, R.drawable.ic_lap_split_scissors)
        )
        assertTrue(
            "CreateLapOnMapSheet split handle must remain visible",
            shouldRenderPreviewApexMarker(samplePoint, R.drawable.ic_lap_split_scissors)
        )
        assertTrue(
            "MoveLapBoundaryOnMapSheet handle must remain visible",
            shouldRenderPreviewApexMarker(samplePoint, R.drawable.ic_lap_move_boundary)
        )

        assertTrue("Compact dot diameter must sit in 7.0..8.0 dp", PREVIEW_COMPACT_DOT_DIAMETER_DP in 7.0f..8.0f)
        assertTrue("Compact dot ring width must sit in 1.5..2.0 dp", PREVIEW_COMPACT_DOT_RING_WIDTH_DP in 1.5f..2.0f)
        assertEquals(TTColor.PreviewMarkerRingLight, resolvePreviewMarkerRingColor(isDark = false))
        assertEquals(TTColor.PreviewMarkerRingDark, resolvePreviewMarkerRingColor(isDark = true))

        // Verify createCompactDotMarkerBitmap draws centered green fill surrounded by contrasting ring
        val startBmp = createCompactDotMarkerBitmap(context, TTColor.StartPoint, TTColor.PreviewMarkerRingLight)
        assertTrue("Compact dot bitmap must be square and non-empty", startBmp.width > 0 && startBmp.width == startBmp.height)
        val center = startBmp.width / 2
        assertEquals(TTColor.StartPoint.toArgb(), startBmp.getPixel(center, center))
        val ringSampleOffset = ((PREVIEW_COMPACT_DOT_DIAMETER_DP / 2f + PREVIEW_COMPACT_DOT_RING_WIDTH_DP / 2f) *
            context.resources.displayMetrics.density).toInt()
        assertEquals(TTColor.PreviewMarkerRingLight.toArgb(), startBmp.getPixel(center + ringSampleOffset, center))
        assertNotEquals(
            "Compact dot must be drastically smaller than 36dp teardrop pin",
            (36 * context.resources.displayMetrics.density).toInt(),
            startBmp.width
        )
    }

    @Test
    @Tst("TST-MAP-083.4")
    fun attributionBadge_compactShowsShortOdblWithoutTruncationWhileFullShowsLocalizedContributors() {
        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OfflineOsmAttributionBadge(
                        modifier = Modifier.testTag("compact_badge"),
                        compact = true
                    )
                    OfflineOsmAttributionBadge(
                        modifier = Modifier.testTag("full_badge"),
                        compact = false
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("compact_badge")
            .assertIsDisplayed()
            .assertTextEquals("© OpenStreetMap")
        composeRule.onNodeWithTag("full_badge")
            .assertIsDisplayed()
            .assertTextEquals(context.getString(R.string.offline_map_osm_attribution))
    }

    @Test
    @Tst("TST-MAP-083.3")
    fun pathPreviewMap_offlineOsmRendersCompactAttributionMutedTilesAndOmitsDefaultApexPin() {
        OfflineMapPreferences.setBaseSource(context, MapBaseSource.OFFLINE_OSM)
        GoogleMapsAvailabilityGuard.setReadyForTesting(false)
        writeSyntheticMonacoMap(context)

        val renderCounter = AtomicInteger(0)
        val provider = MapsforgeOfflineTileProvider(
            engineFactory = { files, _, _, _ ->
                if (files.isNotEmpty()) stubVividOsmEngine(isDark = false, renderCounter = renderCounter) else null
            },
            resourceCacheClearer = {}
        )
        OfflineMapTileProviderManager.resetForTesting(provider, listOf(MONACO_BOUNDS))
        OfflineMapTileProviderManager.reload(context)

        val track = MapTrack(
            id = 501L,
            type = TrackType.BEST,
            bSportType = BSportType.BIKE,
            path = MONACO_ROUTE_A.mapIndexed { idx, pt -> PathPoint(idx * 500.0, pt) },
            minLat = 43.7320,
            minLng = 7.4160,
            maxLat = 43.7440,
            maxLng = 7.4320
        )

        var activeApexIcon by androidx.compose.runtime.mutableStateOf(R.drawable.ic_distance)

        composeRule.setContent {
            ATrainingTrackerTheme(darkTheme = false) {
                PathPreviewMap(
                    path = track,
                    modifier = Modifier.width(360.dp).height(180.dp),
                    start = MONACO_ROUTE_A.first(),
                    end = MONACO_ROUTE_A.last(),
                    apex = MONACO_ROUTE_A[2],
                    apexIconRes = activeApexIcon
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000L) { renderCounter.get() > 0 }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(OFFLINE_OSM_PREVIEW_CANVAS_TEST_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(OFFLINE_OSM_ATTRIBUTION_TEST_TAG)
            .assertIsDisplayed()
            .assertTextEquals("© OpenStreetMap")
        // Default Start/End use vector CompactDot and default ic_distance apex is omitted -> 0 SensorPin bitmaps cached!
        assertEquals(
            "PathPreviewMap preview with default apex must not rasterize any teardrop SensorPin bitmaps",
            0,
            OfflineOsmPreviewMarkerCache.size()
        )

        // Switching to an interactive lap-split handle must render the custom SensorPin handle
        composeRule.runOnIdle { activeApexIcon = R.drawable.ic_lap_split_scissors }
        composeRule.waitForIdle()
        assertEquals(
            "Interactive lap-split handle must still render as a SensorPin on PathPreviewMap",
            1,
            OfflineOsmPreviewMarkerCache.size()
        )
    }

    @Test
    @Tst("TST-MAP-083.5")
    fun captureVisualGallery_lightDarkAndAmoledClusterAndRoutePreviewsForRule85() {
        OfflineMapPreferences.setBaseSource(context, MapBaseSource.OFFLINE_OSM)
        GoogleMapsAvailabilityGuard.setReadyForTesting(false)
        writeSyntheticMonacoMap(context)

        val clusterRenders = AtomicInteger(0)
        val lightRenders = AtomicInteger(0)
        val darkRenders = AtomicInteger(0)
        val provider = MapsforgeOfflineTileProvider(
            engineFactory = { files, _, _, _ ->
                if (files.isNotEmpty()) stubVividOsmEngine(false, clusterRenders) else null
            },
            resourceCacheClearer = {}
        )
        OfflineMapTileProviderManager.resetForTesting(provider, listOf(MONACO_BOUNDS))
        OfflineMapTileProviderManager.reload(context)

        val lightProvider = MapsforgeOfflineTileProvider(
            engineFactory = { files, _, _, _ ->
                if (files.isNotEmpty()) stubVividOsmEngine(false, lightRenders) else null
            },
            resourceCacheClearer = {}
        ).apply { reload(listOf(File("monaco.map"))) }
        val darkProvider = MapsforgeOfflineTileProvider(
            engineFactory = { files, _, _, _ ->
                if (files.isNotEmpty()) stubVividOsmEngine(true, darkRenders) else null
            },
            resourceCacheClearer = {}
        ).apply { reload(listOf(File("monaco.map"))) }

        val bounds = LatLngBounds(LatLng(43.7310, 7.4150), LatLng(43.7450, 7.4330))
        val density = context.resources.displayMetrics.density
        val cardVp = OfflineOsmPreviewProjection.computeViewportForBounds(
            bounds, (175f * density).toInt(), (120f * density).toInt(), 18, density
        )!!
        val fullWidthVp = OfflineOsmPreviewProjection.computeViewportForBounds(
            bounds, (372f * density).toInt(), (120f * density).toInt(), 20, density
        )!!
        val mockVm = createMockClusterViewModel()
        val cluster = sampleMonacoCluster()

        val lightClusterPolys = buildClusterThumbnailPolylines(
            cluster.previewPaths, cluster.routePolyline, Color(0xFF1464F4), TTColor.RouteSelected
        )
        val darkClusterPolys = buildClusterThumbnailPolylines(
            cluster.previewPaths, cluster.routePolyline, Color(0xFFA6C8FF), TTColor.DarkMapTrackCyan
        )

        composeRule.setContent {
            Column(
                modifier = Modifier
                    .width(412.dp)
                    .background(Color(0xFF888888))
                    .padding(12.dp)
                    .testTag("att10429_visual_gallery"),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 1. Light Mode: Unmuted Before vs Muted After + Full ClusterItem Card
                ATrainingTrackerTheme(darkTheme = false) {
                    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("ATT-10429 Light — Unmuted vs Muted + Cased + Compact", style = MaterialTheme.typography.labelMedium)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OfflineOsmPreviewCanvas(
                                    viewport = cardVp,
                                    provider = lightProvider,
                                    providerRevision = lightProvider.revision,
                                    isDark = false,
                                    modifier = Modifier.width(175.dp).height(120.dp),
                                    polylines = listOf(PreviewPolyline(MONACO_ROUTE_A, TTColor.RouteSelected, 6f, true)),
                                    markers = listOf(
                                        OfflineOsmPreviewMarker.SensorPin(MONACO_ROUTE_A.first(), R.drawable.control_start, TTColor.StartPoint),
                                        OfflineOsmPreviewMarker.SensorPin(MONACO_ROUTE_A[2], R.drawable.ic_distance, TTColor.ApexPoint),
                                        OfflineOsmPreviewMarker.SensorPin(MONACO_ROUTE_A.last(), R.drawable.control_stop, TTColor.EndPoint)
                                    ),
                                    compactAttribution = false,
                                    muteBaseTiles = false,
                                    tileDispatcher = Dispatchers.IO
                                )
                                OfflineOsmPreviewCanvas(
                                    viewport = cardVp,
                                    provider = lightProvider,
                                    providerRevision = lightProvider.revision,
                                    isDark = false,
                                    modifier = Modifier.width(175.dp).height(120.dp).testTag("gallery_light_muted"),
                                    polylines = lightClusterPolys,
                                    markers = listOf(
                                        OfflineOsmPreviewMarker.CompactDot(MONACO_ROUTE_A.first(), TTColor.StartPoint, TTColor.PreviewMarkerRingLight),
                                        OfflineOsmPreviewMarker.CompactDot(MONACO_ROUTE_A.last(), TTColor.EndPoint, TTColor.PreviewMarkerRingLight)
                                    ),
                                    compactAttribution = true,
                                    muteBaseTiles = true,
                                    tileDispatcher = Dispatchers.IO
                                )
                            }
                            ClusterItem(
                                cluster = cluster,
                                viewModel = mockVm,
                                onClick = {},
                                onDeleteRequest = {},
                                onHitCountClick = {}
                            )
                        }
                    }
                }
                // 2. Dark Mode: Unmuted Before vs Muted After
                ATrainingTrackerTheme(darkTheme = true, amoled = false) {
                    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("ATT-10429 Dark — Gentler Dim + Dark Casing + Cyan Route", style = MaterialTheme.typography.labelMedium)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OfflineOsmPreviewCanvas(
                                    viewport = cardVp,
                                    provider = darkProvider,
                                    providerRevision = darkProvider.revision,
                                    isDark = true,
                                    modifier = Modifier.width(175.dp).height(120.dp),
                                    polylines = listOf(PreviewPolyline(MONACO_ROUTE_A, TTColor.RouteSelected, 6f, true)),
                                    markers = listOf(
                                        OfflineOsmPreviewMarker.SensorPin(MONACO_ROUTE_A.first(), R.drawable.control_start, TTColor.StartPoint),
                                        OfflineOsmPreviewMarker.SensorPin(MONACO_ROUTE_A[2], R.drawable.ic_distance, TTColor.ApexPoint),
                                        OfflineOsmPreviewMarker.SensorPin(MONACO_ROUTE_A.last(), R.drawable.control_stop, TTColor.EndPoint)
                                    ),
                                    compactAttribution = false,
                                    muteBaseTiles = false,
                                    tileDispatcher = Dispatchers.IO
                                )
                                OfflineOsmPreviewCanvas(
                                    viewport = cardVp,
                                    provider = darkProvider,
                                    providerRevision = darkProvider.revision,
                                    isDark = true,
                                    modifier = Modifier.width(175.dp).height(120.dp).testTag("gallery_dark_muted"),
                                    polylines = darkClusterPolys,
                                    markers = listOf(
                                        OfflineOsmPreviewMarker.CompactDot(MONACO_ROUTE_A.first(), TTColor.StartPoint, TTColor.PreviewMarkerRingDark),
                                        OfflineOsmPreviewMarker.CompactDot(MONACO_ROUTE_A.last(), TTColor.EndPoint, TTColor.PreviewMarkerRingDark)
                                    ),
                                    compactAttribution = true,
                                    muteBaseTiles = true,
                                    tileDispatcher = Dispatchers.IO
                                )
                            }
                        }
                    }
                }
                // 3. AMOLED Mode: Full-width Cased Cyan Route over Muted Dark OSM Tiles
                ATrainingTrackerTheme(darkTheme = true, amoled = true) {
                    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("ATT-10429 AMOLED — Crisp Black + Cased Cyan Route", style = MaterialTheme.typography.labelMedium)
                            OfflineOsmPreviewCanvas(
                                viewport = fullWidthVp,
                                provider = darkProvider,
                                providerRevision = darkProvider.revision,
                                isDark = true,
                                modifier = Modifier.width(372.dp).height(120.dp),
                                polylines = darkClusterPolys,
                                markers = listOf(
                                    OfflineOsmPreviewMarker.CompactDot(MONACO_ROUTE_A.first(), TTColor.StartPoint, TTColor.PreviewMarkerRingDark),
                                    OfflineOsmPreviewMarker.CompactDot(MONACO_ROUTE_A.last(), TTColor.EndPoint, TTColor.PreviewMarkerRingDark)
                                ),
                                compactAttribution = true,
                                muteBaseTiles = true,
                                tileDispatcher = Dispatchers.IO
                            )
                        }
                    }
                }
            }
        }

        // Wait until every tile of every preview canvas is decoded into OfflineOsmPreviewTileCache (zero captureToImage contention)
        composeRule.waitUntil(timeoutMillis = 10_000L) {
            val lightReady = cardVp.tiles.all {
                OfflineOsmPreviewTileCache.get(lightProvider, lightProvider.revision, false, it.x, it.y, it.zoom) != null
            }
            val darkCardReady = cardVp.tiles.all {
                OfflineOsmPreviewTileCache.get(darkProvider, darkProvider.revision, true, it.x, it.y, it.zoom) != null
            }
            val darkWideReady = fullWidthVp.tiles.all {
                OfflineOsmPreviewTileCache.get(darkProvider, darkProvider.revision, true, it.x, it.y, it.zoom) != null
            }
            lightReady && darkCardReady && darkWideReady && clusterRenders.get() >= cardVp.tiles.size
        }
        composeRule.waitForIdle()

        val lightMutedBmp = composeRule.onNodeWithTag("gallery_light_muted").captureToImage().asAndroidBitmap()
        val darkMutedBmp = composeRule.onNodeWithTag("gallery_dark_muted").captureToImage().asAndroidBitmap()
        assertTrue(
            "Light muted preview must display visible desaturated base tiles",
            nonUniformBackgroundRatio(lightMutedBmp, android.graphics.Color.WHITE) > 0.50
        )
        assertTrue(
            "Dark muted preview must display visible dark-dimmed base tiles",
            nonUniformBackgroundRatio(darkMutedBmp, TTColor.DarkMapCanvas.toArgb()) > 0.25
        )

        val bitmap = composeRule.onNodeWithTag("att10429_visual_gallery").captureToImage().asAndroidBitmap()
        val outDir = File(System.getProperty("java.io.tmpdir"), "att10429_screenshots").apply { mkdirs() }
        val outFile = File(outDir, "att10429_robolectric_light_dark_amoled.png")
        FileOutputStream(outFile).use { fos -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos) }
        assertTrue("Visual gallery PNG must exist and be non-empty", outFile.exists() && outFile.length() > 1000L)
    }

    private fun nonUniformBackgroundRatio(bmp: Bitmap, bgArgb: Int): Double {
        var nonBg = 0
        var total = 0
        val bgR = android.graphics.Color.red(bgArgb)
        val bgG = android.graphics.Color.green(bgArgb)
        val bgB = android.graphics.Color.blue(bgArgb)
        for (y in 4 until bmp.height - 4 step 4) {
            for (x in 4 until bmp.width - 4 step 4) {
                val px = bmp.getPixel(x, y)
                val dr = kotlin.math.abs(android.graphics.Color.red(px) - bgR)
                val dg = kotlin.math.abs(android.graphics.Color.green(px) - bgG)
                val db = kotlin.math.abs(android.graphics.Color.blue(px) - bgB)
                if (dr + dg + db > 10) nonBg++
                total++
            }
        }
        return if (total > 0) nonBg.toDouble() / total else 0.0
    }

    private fun createMockClusterViewModel(): WorkoutClustersViewModel {
        val statsFlow = MutableStateFlow(
            mapOf(
                1L to WorkoutClusterStats(
                    clusterId = 1L,
                    workoutCount = 8,
                    bestDurationSec = 2410L,
                    totalDistanceMeters = 12_500.0 * 8
                )
            )
        )
        return mockk(relaxed = true) {
            every { sportMetadataById } returns MutableStateFlow(
                mapOf(1L to com.atrainingtracker.trainingtracker.ui.clusters.ClusterSportMetadata("Road Bike", BSportType.BIKE, listOf("Canyon Aeroad")))
            )
            every { clusterLocationNames } returns MutableStateFlow(mapOf(1L to ("Monaco" to "Monaco")))
            every { getBSportType(any()) } returns BSportType.BIKE
            every { getSportName(any()) } returns "Road Bike"
            every { getLinkedEquipment(any()) } returns listOf("Canyon Aeroad")
            every { clusterStats } returns statsFlow
            every { getLocationName(any(), any()) } returns "Monaco"
        }
    }

    private fun sampleMonacoCluster() = WorkoutCluster(
        id = 1L,
        name = "Monaco Coastal Loop",
        probableSportId = 1L,
        startLat = MONACO_ROUTE_A.first().latitude,
        startLng = MONACO_ROUTE_A.first().longitude,
        endLat = MONACO_ROUTE_A.last().latitude,
        endLng = MONACO_ROUTE_A.last().longitude,
        maxDispLat = MONACO_ROUTE_A[2].latitude,
        maxDispLng = MONACO_ROUTE_A[2].longitude,
        refDistance = 12_500.0,
        hitCount = 8,
        bSportType = BSportType.BIKE,
        previewPaths = listOf(PolyUtil.encode(MONACO_ROUTE_A), PolyUtil.encode(MONACO_ROUTE_B)),
        routePolyline = PolyUtil.encode(MONACO_ROUTE_A)
    )

    private fun meanRgbChroma(bmp: Bitmap): Double {
        var total = 0.0
        var samples = 0
        for (y in 4 until bmp.height - 4 step 4) {
            for (x in 4 until bmp.width - 4 step 4) {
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

    private companion object {
        val MONACO_BOUNDS = OfflineMapBounds(43.72, 7.40, 43.76, 7.45)
        val MONACO_ROUTE_A = listOf(
            LatLng(43.7320, 7.4160),
            LatLng(43.7380, 7.4200),
            LatLng(43.7440, 7.4270),
            LatLng(43.7395, 7.4320),
            LatLng(43.7335, 7.4190)
        )
        val MONACO_ROUTE_B = listOf(
            LatLng(43.7320, 7.4160),
            LatLng(43.7365, 7.4225),
            LatLng(43.7430, 7.4290),
            LatLng(43.7340, 7.4200)
        )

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

        fun stubVividOsmEngine(
            isDark: Boolean,
            renderCounter: AtomicInteger? = null
        ): OfflineVectorTileEngine = object : OfflineVectorTileEngine {
            override val loadedMapCount: Int = 1
            override fun supportsTile(x: Int, y: Int, zoom: Int): Boolean = true
            override fun renderTilePng(x: Int, y: Int, zoom: Int): ByteArray {
                renderCounter?.incrementAndGet()
                return syntheticVividOsmTilePng(isDark)
            }
            override fun close() = Unit
        }

        fun syntheticVividOsmTilePng(isDark: Boolean): ByteArray {
            val bm = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bm)
            // Vivid green parks + orange/red Autobahn highways + dark labels simulating real OSM clutter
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
            canvas.drawText("A8 Autobahn", 36f, 118f, labelPaint)
            canvas.drawText("Monte Carlo", 92f, 176f, labelPaint)
            val out = ByteArrayOutputStream(4096)
            bm.compress(Bitmap.CompressFormat.PNG, 100, out)
            return out.toByteArray()
        }
    }
}
