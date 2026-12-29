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

import com.atrainingtracker.trainingtracker.testing.Tst
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM unit tests for [OfflineOsmPreviewProjection], [OfflineOsmPreviewViewport], and
 * [ByteBoundedDecodedTileLru] (`REQ-MAP-078.1`, `REQ-MAP-078.3`, `TST-MAP-078.1`, `TST-MAP-078.2`).
 */
class OfflineOsmPreviewProjectionAndCacheTest {

    @Test
    @Tst("TST-MAP-078.1")
    fun latLngToWorldPixel_clampsPolarLatitudesAndMapsKnownPointsAccurately() {
        val (eqX, eqY) = OfflineOsmPreviewProjection.latLngToWorldPixel(0.0, 0.0, zoom = 0.0, density = 1f)
        assertEquals(128.0, eqX, 1e-6)
        assertEquals(128.0, eqY, 1e-6)

        val (northX, northY) = OfflineOsmPreviewProjection.latLngToWorldPixel(89.9, 180.0, zoom = 2.0, density = 2f)
        assertTrue(northX.isFinite() && northY.isFinite())
        assertEquals(256.0 * 2.0 * 4.0, northX, 1e-4)
        assertEquals(0.0, northY, 1e-3)

        val (_, southY) = OfflineOsmPreviewProjection.latLngToWorldPixel(-89.9, 0.0, zoom = 2.0, density = 2f)
        assertEquals(256.0 * 2.0 * 4.0, southY, 1e-3)
    }

    @Test
    @Tst("TST-MAP-078.1")
    fun computeViewportForBounds_fitsTrackWithPaddingAndGaplessTiles() {
        val sw = LatLng(43.7280, 7.4120)
        val ne = LatLng(43.7480, 7.4360)
        val bounds = LatLngBounds(sw, ne)

        val viewport = OfflineOsmPreviewProjection.computeViewportForBounds(
            bounds = bounds,
            widthPx = 720,
            heightPx = 360,
            paddingPx = 24,
            density = 2f
        )
        assertNotNull(viewport)
        val vp = viewport!!
        assertTrue("Expected 2..16 tiles, got ${vp.tiles.size}", vp.tiles.size in 2..OfflineOsmPreviewProjection.MAX_PREVIEW_TILES)

        val swPx = vp.project(sw)
        val nePx = vp.project(ne)
        assertTrue("SW X must respect padding: ${swPx.x}", swPx.x >= 23f && swPx.x <= 720f - 23f)
        assertTrue("NE X must respect padding: ${nePx.x}", nePx.x >= 23f && nePx.x <= 720f - 23f)
        assertTrue("NE Y must respect padding: ${nePx.y}", nePx.y >= 23f && nePx.y <= 360f - 23f)
        assertTrue("SW Y must respect padding: ${swPx.y}", swPx.y >= 23f && swPx.y <= 360f - 23f)
        assertTrue("North must be above South on canvas", nePx.y < swPx.y)

        // Verify adjacent tiles in the same row stitch with 0px gap / 0px overlap.
        vp.tiles.groupBy { it.dstTopPx }.values.forEach { row ->
            val sorted = row.sortedBy { it.dstLeftPx }
            for (i in 0 until sorted.size - 1) {
                assertEquals(
                    "Adjacent tiles must stitch seamlessly without 1px gap",
                    sorted[i].dstLeftPx + sorted[i].dstWidthPx,
                    sorted[i + 1].dstLeftPx
                )
            }
        }
    }

    @Test
    @Tst("TST-MAP-078.1")
    fun computeViewportForBounds_handlesSinglePointZeroSizeAndAntimeridian() {
        assertNull(
            OfflineOsmPreviewProjection.computeViewportForBounds(
                LatLngBounds(LatLng(43.73, 7.42), LatLng(43.74, 7.43)),
                widthPx = 0,
                heightPx = 300
            )
        )
        assertNull(
            OfflineOsmPreviewProjection.computeViewportForBounds(
                LatLngBounds(LatLng(43.73, 7.42), LatLng(43.74, 7.43)),
                widthPx = 300,
                heightPx = -10
            )
        )

        val point = LatLng(43.7384, 7.4246)
        val singleVp = OfflineOsmPreviewProjection.computeViewportForBounds(
            bounds = LatLngBounds(point, point),
            widthPx = 600,
            heightPx = 400,
            density = 2f
        )!!
        assertEquals(OfflineOsmPreviewProjection.SINGLE_POINT_DEFAULT_ZOOM.toDouble(), singleVp.continuousZoom, 1e-4)
        val projectedCenter = singleVp.project(point)
        assertEquals(300f, projectedCenter.x, 0.5f)
        assertEquals(200f, projectedCenter.y, 0.5f)

        // Antimeridian crossing: swLng = 179.5 -> neLng = -179.5
        val antiVp = OfflineOsmPreviewProjection.computeViewportForBounds(
            bounds = LatLngBounds(LatLng(-18.0, 179.5), LatLng(-17.0, -179.5)),
            widthPx = 720,
            heightPx = 360,
            paddingPx = 20,
            density = 2f
        )!!
        val westPx = antiVp.project(LatLng(-17.5, 179.5))
        val eastPx = antiVp.project(LatLng(-17.5, -179.5))
        assertTrue("179.5°E must project left of -179.5°W across antimeridian", westPx.x < eastPx.x)
        val tileLimit = 1 shl antiVp.tileZoom
        assertTrue(antiVp.tiles.all { it.x in 0 until tileLimit && it.y in 0 until tileLimit })
        assertTrue("Expected wrapped x=0 and x=${tileLimit - 1} tiles", antiVp.tiles.any { it.x == 0 } && antiVp.tiles.any { it.x == tileLimit - 1 })
    }

    @Test
    @Tst("TST-MAP-078.1")
    fun computeViewport_capsTileCountAt16AndSupportsCenterZoomRadiusForAtt9852() {
        // Ultra-wide canvas forces tileZoom step-down while staying <= 16 and terminating cleanly at >= 0.
        val ultraWide = OfflineOsmPreviewProjection.computeViewportForBounds(
            bounds = LatLngBounds(LatLng(-50.0, -160.0), LatLng(60.0, 160.0)),
            widthPx = 3840,
            heightPx = 1200,
            paddingPx = 16,
            density = 1f
        )!!
        assertTrue("Tile count must be capped <= 16, was ${ultraWide.tiles.size}", ultraWide.tiles.size <= 16)
        assertTrue("tileZoom must stay >= 0", ultraWide.tileZoom >= 0)

        // ATT-9852 KnownLocationsScreen center+zoom & latitude-scaled geofence radius
        val eqVp = OfflineOsmPreviewProjection.computeViewportForCenterZoom(
            center = LatLng(0.0, 0.0),
            zoom = 15f,
            widthPx = 600,
            heightPx = 400,
            density = 2f
        )!!
        val eqRadiusPx = eqVp.metersToCanvasRadiusPx(latDeg = 0.0, radiusMeters = 100.0)
        val highLatRadiusPx = eqVp.metersToCanvasRadiusPx(latDeg = 60.0, radiusMeters = 100.0)
        assertTrue("Positive radius expected at equator", eqRadiusPx > 10f)
        // cos(60°) = 0.5 -> 100 m covers 2x as many Mercator pixels at 60°N as at equator.
        assertEquals(eqRadiusPx * 2f, highLatRadiusPx, 0.15f)
        assertEquals(0f, eqVp.metersToCanvasRadiusPx(0.0, 0.0), 1e-6f)
        assertEquals(0f, eqVp.metersToCanvasRadiusPx(Double.NaN, 100.0), 1e-6f)
    }

    @Test
    @Tst("TST-MAP-078.2")
    fun byteBoundedDecodedTileLru_enforcesBudgetIsDarkIsolationProviderIsolationAndRevisionFencing() {
        val lru = ByteBoundedDecodedTileLru<String>(initialMaxBytes = 1024)
        val k1Light = DecodedPreviewTileKey(providerId = 1, revision = 1L, isDark = false, tileKey = 100L)
        val k1Dark = DecodedPreviewTileKey(providerId = 1, revision = 1L, isDark = true, tileKey = 100L)
        val k2Light = DecodedPreviewTileKey(providerId = 2, revision = 1L, isDark = false, tileKey = 100L)

        assertTrue(lru.put(k1Light, "p1_light", 400))
        assertTrue(lru.put(k1Dark, "p1_dark", 400))
        assertEquals("p1_light", lru.get(k1Light))
        assertEquals("p1_dark", lru.get(k1Dark))
        assertNull("Different providerId must not collide", lru.get(k2Light))
        assertEquals(800, lru.sizeBytes())

        // Touch k1Light so k1Dark becomes eldest, then insert k2Light (400B -> total 1200 > 1024 -> evicts k1Dark).
        assertEquals("p1_light", lru.get(k1Light))
        assertTrue(lru.put(k2Light, "p2_light", 400))
        assertEquals("p1_light", lru.get(k1Light))
        assertNull("Eldest LRU entry must be evicted", lru.get(k1Dark))
        assertEquals("p2_light", lru.get(k2Light))
        assertEquals(800, lru.sizeBytes())

        // Revision bump for provider 1 evicts rev-1 entries of provider 1 and rejects stale rev-1 puts.
        val k1Rev2 = DecodedPreviewTileKey(providerId = 1, revision = 2L, isDark = true, tileKey = 100L)
        assertTrue(lru.put(k1Rev2, "p1_rev2", 400))
        assertNull("Older revision entry must be evicted", lru.get(k1Light))
        assertFalse("Stale pre-reload put must be rejected", lru.put(k1Light, "stale", 200))
        assertEquals("p2_light", lru.get(k2Light))

        // Shrinking maxBytes trims immediately; oversized entries are rejected.
        lru.updateMaxBytes(400)
        assertTrue(lru.sizeBytes() <= 400)
        assertFalse(lru.put(DecodedPreviewTileKey(1, 2L, false, 101L), "oversized", 500))

        lru.evictAll()
        assertEquals(0, lru.sizeBytes())
        assertEquals(0, lru.entryCount())

        // fenceRevision after evictAll blocks straggler pre-reload puts while permitting current revision puts
        lru.fenceRevision(providerId = 1, minValidRevision = 3L)
        assertFalse("Stale rev-2 put must be rejected after fenceRevision(3)", lru.put(k1Rev2, "stale_rev2", 200))
        val k1Rev3 = DecodedPreviewTileKey(providerId = 1, revision = 3L, isDark = true, tileKey = 100L)
        assertTrue("Current rev-3 put must succeed after fenceRevision(3)", lru.put(k1Rev3, "fresh_rev3", 200))
        assertEquals("fresh_rev3", lru.get(k1Rev3))
    }

    @Test
    @Tst("TST-MAP-078.2")
    fun previewTileCache_computesLowRamVsStandardBudgetsAndIsSafeAtSdkZero() {
        assertEquals(
            OfflineOsmPreviewTileCache.LOW_RAM_MAX_BYTES,
            OfflineOsmPreviewTileCache.computeMaxBytes(memoryClassMb = 128, isLowRamDevice = false)
        )
        assertEquals(
            OfflineOsmPreviewTileCache.LOW_RAM_MAX_BYTES,
            OfflineOsmPreviewTileCache.computeMaxBytes(memoryClassMb = 512, isLowRamDevice = true)
        )
        assertEquals(
            OfflineOsmPreviewTileCache.STANDARD_MAX_BYTES,
            OfflineOsmPreviewTileCache.computeMaxBytes(memoryClassMb = 256, isLowRamDevice = false)
        )
        // Plain-JVM sdkInt == 0 safety no-op
        OfflineOsmPreviewTileCache.ensureConfigured(context = null, sdkInt = 0)
    }

    @Test
    @Tst("TST-MAP-085.2")
    fun byteBoundedDecodedTileLru_isolatesDistinctRenderThemeOrdinalsAtIdenticalCoordinates() {
        val lru = ByteBoundedDecodedTileLru<String>(initialMaxBytes = 2048)
        val bikerKey = DecodedPreviewTileKey(
            providerId = 1,
            revision = 1L,
            isDark = false,
            tileKey = 100L,
            themeOrdinal = OfflineMapRenderTheme.MAPSFORGE_BIKER.ordinal
        )
        val hikingKey = DecodedPreviewTileKey(
            providerId = 1,
            revision = 1L,
            isDark = false,
            tileKey = 100L,
            themeOrdinal = OfflineMapRenderTheme.HIKING_TRAIL.ordinal
        )
        val gravelKey = DecodedPreviewTileKey(
            providerId = 1,
            revision = 1L,
            isDark = false,
            tileKey = 100L,
            themeOrdinal = OfflineMapRenderTheme.CYCLING_GRAVEL.ordinal
        )

        assertTrue(lru.put(bikerKey, "biker_tile", 400))
        assertTrue(lru.put(hikingKey, "hiking_tile", 400))
        assertTrue(lru.put(gravelKey, "gravel_tile", 400))

        assertEquals("biker_tile", lru.get(bikerKey))
        assertEquals("hiking_tile", lru.get(hikingKey))
        assertEquals("gravel_tile", lru.get(gravelKey))
        assertEquals(3, lru.entryCount())
    }
}
