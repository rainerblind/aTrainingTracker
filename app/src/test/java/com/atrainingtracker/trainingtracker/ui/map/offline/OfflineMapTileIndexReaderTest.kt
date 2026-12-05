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

import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.google.android.gms.maps.model.LatLng
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.mapsforge.core.util.MercatorProjection
import org.mapsforge.map.reader.MapFile
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File

/**
 * Pure-JVM verification suite for [OfflineMapTileIndexReader] (`REQ-MAP-074.1`, `TST-MAP-077.1`,
 * `ATT-9863`).
 *
 * Builds spec-compliant Mapsforge v3/v5 binary `.map` fixtures (cross-validated with Mapsforge's
 * own [MapFile] parser) covering zero-length empty blocks, Mapsforge v5 background-only sea/
 * boundary blocks, sparse rural/forest/lake/POI tiles, debug signatures, and cache invalidation.
 */
class OfflineMapTileIndexReaderTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Before
    fun setUp() {
        OfflineMapTileIndexReader.clearCache()
    }

    @After
    fun tearDown() {
        OfflineMapTileIndexReader.clearCache()
    }

    @Test
    fun bayernBboxWithEmptyNeTiles_detectsErz50UncoveredAndBavariaCovered() {
        val bayernBounds = OfflineMapBounds(47.16543, 8.875186, 50.66623, 13.94947)
        val munich = OfflineRouteGeoPoint(48.137154, 11.576124)
        val selb = OfflineRouteGeoPoint(50.1710, 12.1330)
        val badBrambach = OfflineRouteGeoPoint(50.2230, 12.3100)
        val hohendorf = OfflineRouteGeoPoint(50.2050, 12.3180)
        val fleissen = OfflineRouteGeoPoint(50.2150, 12.3450)

        val mapFile = SyntheticMapsforgeMapBuilder(
            bounds = bayernBounds,
            fileVersion = 5,
            wayTags = listOf("natural=sea", "area=yes", "highway=secondary", "landuse=forest")
        )
            .addSubFile(baseZoom = 10, zoomMin = 8, zoomMax = 11)
            .addSubFile(
                baseZoom = 14,
                zoomMin = 12,
                zoomMax = 21,
                populatedBlocks = mapOf(
                    munich to SyntheticBlockContent.ways(listOf(listOf(2))),
                    selb to SyntheticBlockContent.ways(listOf(listOf(3)))
                )
            )
            .writeTo(File(tempFolder.root, "bayern.map"))

        // Cross-verify the synthetic binary file opens cleanly in Mapsforge's own MapFile reader
        val realMapFile = MapFile(mapFile)
        try {
            assertEquals(5, realMapFile.mapFileInfo.fileVersion)
        } finally {
            realMapFile.close()
        }
        assertNotNull(OfflineMapHeaderParser.parse(mapFile))

        val header = OfflineMapTileIndexReader.parseHeader(mapFile)
        assertNotNull(header)
        assertEquals("Reader must select detail subfile z14 over z10", 14, header!!.coverageSubFile.baseZoomLevel)

        val verdicts = OfflineMapTileIndexReader.evaluatePointsCovered(
            mapFile,
            listOf(munich, selb, badBrambach, hohendorf, fleissen)
        )
        assertNotNull(verdicts)
        assertTrue("Munich inside Bavaria must be covered", verdicts!![0])
        assertTrue("Selb inside Bavaria must be covered", verdicts[1])
        assertFalse("Bad Brambach in empty NE tile must NOT be covered", verdicts[2])
        assertFalse("Hohendorf in empty NE tile must NOT be covered", verdicts[3])
        assertFalse("Fleißen in empty NE tile must NOT be covered", verdicts[4])
    }

    @Test
    fun officialMapsforgeV5BackgroundOnlySeaAndBoundaryTiles_areClassifiedUncovered() {
        val bwBounds = OfflineMapBounds(47.43, 7.41, 49.89, 10.61)
        val freiburg = OfflineRouteGeoPoint(47.9990, 7.8421)
        val strasbourg = OfflineRouteGeoPoint(48.5830, 7.7480)
        val basel = OfflineRouteGeoPoint(47.5590, 7.5890)

        val mapFile = SyntheticMapsforgeMapBuilder(
            bounds = bwBounds,
            fileVersion = 5,
            wayTags = listOf(
                "area=yes",
                "natural=sea",
                "natural=nosea",
                "boundary=administrative",
                "admin_level=2",
                "highway=residential"
            )
        )
            .addSubFile(
                baseZoom = 14,
                zoomMin = 12,
                zoomMax = 21,
                populatedBlocks = mapOf(
                    freiburg to SyntheticBlockContent.ways(listOf(listOf(0, 1), listOf(5))),
                    // Mirrors official download.mapsforge.org/maps/v5/ outside-.poly blocks:
                    // non-zero byte size containing exclusively natural=sea / natural=nosea / admin boundary
                    strasbourg to SyntheticBlockContent.ways(
                        wayTagIdGroups = listOf(listOf(0, 1), listOf(2)),
                        waterFlag = false
                    ),
                    basel to SyntheticBlockContent.ways(
                        wayTagIdGroups = listOf(listOf(0, 1), listOf(3, 4)),
                        waterFlag = true
                    )
                )
            )
            .writeTo(File(tempFolder.root, "baden-wuerttemberg.map"))

        val realBwMap = MapFile(mapFile)
        try {
            assertEquals(5, realBwMap.mapFileInfo.fileVersion)
        } finally {
            realBwMap.close()
        }

        assertEquals(true, OfflineMapTileIndexReader.hasTileData(mapFile, freiburg.lat, freiburg.lon))
        assertEquals(false, OfflineMapTileIndexReader.hasTileData(mapFile, strasbourg.lat, strasbourg.lon))
        assertEquals(false, OfflineMapTileIndexReader.hasTileData(mapFile, basel.lat, basel.lon))
    }

    @Test
    fun sparseRuralForestLakeAndPoiOnlyTiles_areNeverFalseNegatived() {
        val bounds = OfflineMapBounds(47.70, 11.20, 48.20, 12.60)
        val chiemseeLake = OfflineRouteGeoPoint(47.8800, 12.4500)
        val ruralForest = OfflineRouteGeoPoint(47.9500, 11.7000)
        val dirtTrack = OfflineRouteGeoPoint(48.0500, 11.9000)
        val poiOnlyPeak = OfflineRouteGeoPoint(47.7500, 11.5000)
        val outsidePolyEmpty = OfflineRouteGeoPoint(48.1800, 12.5500)

        val mapFile = SyntheticMapsforgeMapBuilder(
            bounds = bounds,
            fileVersion = 5,
            wayTags = listOf(
                "natural=sea",
                "natural=water",
                "natural=wood",
                "highway=track"
            )
        )
            .addSubFile(
                baseZoom = 14,
                zoomMin = 12,
                zoomMax = 21,
                populatedBlocks = mapOf(
                    chiemseeLake to SyntheticBlockContent.ways(listOf(listOf(1))),
                    ruralForest to SyntheticBlockContent.ways(listOf(listOf(2))),
                    dirtTrack to SyntheticBlockContent.ways(listOf(listOf(3))),
                    poiOnlyPeak to SyntheticBlockContent.poisOnly(poiCount = 1),
                    outsidePolyEmpty to SyntheticBlockContent.ways(listOf(listOf(0)))
                )
            )
            .writeTo(File(tempFolder.root, "alpine_sparse.map"))

        assertEquals(true, OfflineMapTileIndexReader.hasTileData(mapFile, chiemseeLake.lat, chiemseeLake.lon))
        assertEquals(true, OfflineMapTileIndexReader.hasTileData(mapFile, ruralForest.lat, ruralForest.lon))
        assertEquals(true, OfflineMapTileIndexReader.hasTileData(mapFile, dirtTrack.lat, dirtTrack.lon))
        assertEquals(true, OfflineMapTileIndexReader.hasTileData(mapFile, poiOnlyPeak.lat, poiOnlyPeak.lon))
        assertEquals(false, OfflineMapTileIndexReader.hasTileData(mapFile, outsidePolyEmpty.lat, outsidePolyEmpty.lon))
    }

    @Test
    fun mapsforgeV3AndDebugFlagFiles_parseAccurately() {
        val bounds = OfflineMapBounds(43.70, 7.38, 43.78, 7.46)
        val monacoCenter = OfflineRouteGeoPoint(43.7384, 7.4246)
        val emptySeaCorner = OfflineRouteGeoPoint(43.7050, 7.4550)

        val v3DebugFile = SyntheticMapsforgeMapBuilder(
            bounds = bounds,
            fileVersion = 3,
            debugFile = true,
            wayTags = listOf("natural=sea", "highway=primary")
        )
            .addSubFile(
                baseZoom = 14,
                zoomMin = 12,
                zoomMax = 20,
                populatedBlocks = mapOf(
                    monacoCenter to SyntheticBlockContent.ways(listOf(listOf(1)))
                )
            )
            .writeTo(File(tempFolder.root, "monaco_v3_debug.map"))

        assertEquals(true, OfflineMapTileIndexReader.hasTileData(v3DebugFile, monacoCenter.lat, monacoCenter.lon))
        assertEquals(false, OfflineMapTileIndexReader.hasTileData(v3DebugFile, emptySeaCorner.lat, emptySeaCorner.lon))
    }

    @Test
    fun missingOrHeaderOnlyFiles_returnNullForGracefulFallback() {
        val missing = File(tempFolder.root, "nonexistent.map")
        assertNull(OfflineMapTileIndexReader.hasTileData(missing, 48.13, 11.58))

        val headerOnlyStub = File(tempFolder.root, "header_only.map").apply {
            writeBytes(OfflineMapHeaderParserAndCatalogTest.buildSyntheticMapsforgeHeader())
        }
        assertNull(
            "Header-only synthetic test file lacking subfiles must yield null so callers fall back to bbox",
            OfflineMapTileIndexReader.hasTileData(headerOnlyStub, 48.13, 11.58)
        )
    }

    @Test
    fun backgroundWayTagClassifier_distinguishesSeaAndAdminBoundariesFromRealFeatures() {
        assertTrue(OfflineMapTileIndexReader.isBackgroundOnlyWayTag("natural=sea"))
        assertTrue(OfflineMapTileIndexReader.isBackgroundOnlyWayTag("natural=nosea"))
        assertTrue(OfflineMapTileIndexReader.isBackgroundOnlyWayTag("natural=coastline"))
        assertTrue(OfflineMapTileIndexReader.isBackgroundOnlyWayTag("area=yes"))
        assertTrue(OfflineMapTileIndexReader.isBackgroundOnlyWayTag("boundary=administrative"))
        assertTrue(OfflineMapTileIndexReader.isBackgroundOnlyWayTag("admin_level=2"))

        assertFalse(OfflineMapTileIndexReader.isBackgroundOnlyWayTag("natural=water"))
        assertFalse(OfflineMapTileIndexReader.isBackgroundOnlyWayTag("natural=wood"))
        assertFalse(OfflineMapTileIndexReader.isBackgroundOnlyWayTag("landuse=forest"))
        assertFalse(OfflineMapTileIndexReader.isBackgroundOnlyWayTag("highway=track"))
        assertFalse(OfflineMapTileIndexReader.isBackgroundOnlyWayTag("waterway=river"))
        assertFalse(OfflineMapTileIndexReader.isBackgroundOnlyWayTag("contour=elevation"))
    }

    @Test
    fun realMapsforgeMonacoFixture_whenPresentOnHost_distinguishesMonacoFromEmptyBboxCorners() {
        val realMonaco = File("/tmp/monaco.map")
        if (!realMonaco.isFile) {
            // Host-independent CI fallback: synthetic monaco.map with real monaco.map bbox & v5 sea tiles
            val monacoBounds = OfflineMapBounds(43.38382, 7.308583, 43.85293, 7.695671)
            val monacoCenter = OfflineRouteGeoPoint(43.7384, 7.4246)
            val ventimiglia = OfflineRouteGeoPoint(43.7949, 7.6794)
            val synthetic = SyntheticMapsforgeMapBuilder(
                bounds = monacoBounds,
                fileVersion = 5,
                wayTags = listOf("area=yes", "natural=sea", "highway=residential")
            )
                .addSubFile(
                    baseZoom = 14,
                    zoomMin = 12,
                    zoomMax = 21,
                    populatedBlocks = mapOf(
                        monacoCenter to SyntheticBlockContent.ways(listOf(listOf(2))),
                        ventimiglia to SyntheticBlockContent.ways(listOf(listOf(0, 1)))
                    )
                )
                .writeTo(File(tempFolder.root, "monaco_ci.map"))
            assertEquals(true, OfflineMapTileIndexReader.hasTileData(synthetic, monacoCenter.lat, monacoCenter.lon))
            assertEquals(false, OfflineMapTileIndexReader.hasTileData(synthetic, ventimiglia.lat, ventimiglia.lon))
            return
        }

        // Empirical verification against real official download.mapsforge.org/maps/v5/europe/monaco.map
        assertEquals(true, OfflineMapTileIndexReader.hasTileData(realMonaco, 43.7384, 7.4246)) // Monaco center
        assertEquals(false, OfflineMapTileIndexReader.hasTileData(realMonaco, 43.7949, 7.6794)) // Ventimiglia (IT)
        assertEquals(false, OfflineMapTileIndexReader.hasTileData(realMonaco, 43.7155, 7.3499)) // Cap d'Ail / France
        assertEquals(false, OfflineMapTileIndexReader.hasTileData(realMonaco, 43.5406, 7.5256)) // Mediterranean Sea
    }

    @Test
    fun malformedBinaryVarintBit31OverflowAndWayDataSizeOverflow_areRejectedSafely() {
        // 1. Malformed header with 5-byte VBE-U having bit 31 set (0x80 0x80 0x80 0x80 0x08 -> 2^31)
        val varintOverflowHeader = ByteArrayOutputStream()
        DataOutputStream(varintOverflowHeader).use { out ->
            out.writeInt(5) // version
            out.writeLong(120L) // file size
            out.writeLong(1_764_028_800_000L) // creation date
            out.writeInt(47_000_000)
            out.writeInt(8_000_000)
            out.writeInt(48_000_000)
            out.writeInt(9_000_000)
            out.writeShort(256)
            // Projection length encoded as 5-byte varint with bit 31 set (would become Int.MIN_VALUE)
            out.write(byteArrayOf(0x80.toByte(), 0x80.toByte(), 0x80.toByte(), 0x80.toByte(), 0x08))
            while (varintOverflowHeader.size() < 96) {
                out.writeByte(0)
            }
        }
        val varintHeaderBytes = varintOverflowHeader.toByteArray()
        val varintFile = File(tempFolder.root, "malformed_varint.map")
        ByteArrayOutputStream().use { full ->
            DataOutputStream(full).use { out ->
                out.write(OfflineMapHeaderParser.MAGIC_STRING.toByteArray(Charsets.US_ASCII))
                out.writeInt(varintHeaderBytes.size)
                out.write(varintHeaderBytes)
            }
            varintFile.writeBytes(full.toByteArray())
        }
        assertNull(
            "5-byte VBE-U with bit 31 set must be rejected safely",
            OfflineMapTileIndexReader.parseHeader(varintFile)
        )

        // 2. Malformed block where wayDataSize == Int.MAX_VALUE (position + wayDataSize would overflow Int)
        val bounds = OfflineMapBounds(48.00, 9.00, 48.02, 9.02)
        val probePt = OfflineRouteGeoPoint(48.01, 9.01)
        val badWayBlockFile = buildSingleTileCustomPayloadFile(
            target = File(tempFolder.root, "malformed_waysize.map"),
            bounds = bounds,
            wayTags = listOf("natural=sea"),
            blockPayload = byteArrayOf(
                0x00, 0x02, // zoom row 0: 0 POIs, 2 ways
                0x00, // firstWayOffset = 0
                // Way 0: wayDataSize = Int.MAX_VALUE (0x7FFFFFFF -> 0xFF 0xFF 0xFF 0xFF 0x07)
                0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0x07,
                0xFF.toByte(), 0xFF.toByte(), // sub-tile bitmap
                0x51, // layer 0, 1 tag
                0x00 // tagId 0 = natural=sea (background only -> seeks to wayEnd)
            )
        )
        assertEquals(
            "wayDataSize overflowing 32-bit Int position+size must terminate safely as uncovered",
            false,
            OfflineMapTileIndexReader.hasTileData(badWayBlockFile, probePt.lat, probePt.lon)
        )
    }

    @Test
    fun malformedSubFileStartPlusSizeLongOverflow_isRejectedSafely() {
        val body = ByteArrayOutputStream()
        DataOutputStream(body).use { out ->
            out.writeInt(5)
            out.writeLong(140L) // placeholder updated below
            out.writeLong(1_764_028_800_000L)
            out.writeInt(47_000_000)
            out.writeInt(8_000_000)
            out.writeInt(48_000_000)
            out.writeInt(9_000_000)
            out.writeShort(256)
            out.writeByte(8)
            out.write("Mercator".toByteArray(Charsets.UTF_8))
            out.writeByte(0x00) // optional flags
            out.writeShort(0) // poi tags
            out.writeShort(0) // way tags
            out.writeByte(1) // 1 subfile
            out.writeByte(14) // baseZoom
            out.writeByte(12) // zoomMin
            out.writeByte(21) // zoomMax
            // startAddr + subFileSize wraps negative in signed 64-bit Long arithmetic!
            out.writeLong(Long.MAX_VALUE - 10L)
            out.writeLong(100L)
            while (body.size() < 116) {
                out.writeByte(0)
            }
        }
        val bodyBytes = body.toByteArray()
        val totalLen = 24L + bodyBytes.size.toLong()
        // Patch exact fileSize into offset 4..11 of header body so only subFile overflow check triggers
        for (i in 0 until 8) {
            bodyBytes[4 + i] = ((totalLen ushr (56 - i * 8)) and 0xFFL).toByte()
        }
        val overflowFile = File(tempFolder.root, "subfile_long_overflow.map")
        ByteArrayOutputStream().use { full ->
            DataOutputStream(full).use { out ->
                out.write(OfflineMapHeaderParser.MAGIC_STRING.toByteArray(Charsets.US_ASCII))
                out.writeInt(bodyBytes.size)
                out.write(bodyBytes)
            }
            overflowFile.writeBytes(full.toByteArray())
        }
        assertNull(
            "SubFile startAddress + subFileSize Long overflow must be rejected cleanly",
            OfflineMapTileIndexReader.parseHeader(overflowFile)
        )
    }

    @Test
    fun mapsforgeV4ContourMapFile_parsesAndMarksContourTilesCoveredWhileEmptyTilesStayUncovered() {
        val bounds = OfflineMapBounds(42.42, 1.41, 42.66, 1.79)
        val populatedPt = OfflineRouteGeoPoint(42.51, 1.52)
        val emptyPt = OfflineRouteGeoPoint(42.63, 1.75)

        val v4ContourFile = SyntheticMapsforgeMapBuilder(
            bounds = bounds,
            fileVersion = 4,
            wayTags = listOf("natural=sea", "contour_ext=elevation_major", "contour_ext=elevation_minor")
        ).addSubFile(
            baseZoom = 14,
            zoomMin = 12,
            zoomMax = 21,
            populatedBlocks = mapOf(
                populatedPt to SyntheticBlockContent(poiCount = 0, wayTagIdGroups = listOf(listOf(1)))
            )
        ).writeTo(File(tempFolder.root, "freizeitkarte_and_v4.map"))

        val header = OfflineMapHeaderParser.parse(v4ContourFile)
        assertEquals(4, header?.fileVersion)
        assertEquals(true, OfflineMapTileIndexReader.hasTileData(v4ContourFile, populatedPt.lat, populatedPt.lon))
        assertEquals(false, OfflineMapTileIndexReader.hasTileData(v4ContourFile, emptyPt.lat, emptyPt.lon))
    }

    @Test
    fun runWithClosedHandles_clearsCoverageCachesEvenWhenProviderNotInitialized() {
        OfflineMapTileProviderManager.resetForTesting(customProvider = null)
        val bw = OfflineMapCatalog.findById("de_baden_wuerttemberg")!!
        val installedBw = InstalledOfflineMap(
            fileName = bw.fileName,
            absolutePath = "/maps/${bw.fileName}",
            displayName = bw.displayName,
            catalogRegionId = bw.id,
            fileSizeBytes = bw.approxSizeBytes,
            creationDateMs = 1_764_028_800_000L,
            boundingBox = bw.boundingBox
        )
        val path = listOf(PathPoint(0.0, LatLng(48.7758, 9.1829), 250.0))

        OfflineRouteCoverageChecker.evaluateRoutePathCached(
            routeId = 909L,
            path = path,
            installedMaps = listOf(installedBw)
        )
        assertNotNull(
            OfflineRouteCoverageChecker.getCachedRouteCoverage(
                routeId = 909L,
                path = path,
                installedMaps = listOf(installedBw)
            )
        )

        // With providerInstance == null (e.g. map deleted/imported while in Google Maps mode),
        // runWithClosedHandles MUST still clear both tile-index and route-coverage caches.
        val opRan = OfflineMapTileProviderManager.runWithClosedHandles(context = null) { true }
        assertTrue(opRan)
        assertNull(
            "Route coverage cache must be cleared unconditionally in runWithClosedHandles",
            OfflineRouteCoverageChecker.getCachedRouteCoverage(
                routeId = 909L,
                path = path,
                installedMaps = listOf(installedBw)
            )
        )
    }

    private fun buildSingleTileCustomPayloadFile(
        target: File,
        bounds: OfflineMapBounds,
        wayTags: List<String>,
        blockPayload: ByteArray
    ): File {
        val baseZoom = 14
        val zByte = baseZoom.toByte()
        val left = MercatorProjection.longitudeToTileX(bounds.minLon, zByte).toLong()
        val right = MercatorProjection.longitudeToTileX(bounds.maxLon, zByte).toLong()
        val top = MercatorProjection.latitudeToTileY(bounds.maxLat, zByte).toLong()
        val bottom = MercatorProjection.latitudeToTileY(bounds.minLat, zByte).toLong()
        val numBlocks = ((right - left + 1L) * (bottom - top + 1L)).toInt()
        val indexBytes = numBlocks * 5
        val sfOut = ByteArrayOutputStream(indexBytes + blockPayload.size * numBlocks)
        var offset = indexBytes.toLong()
        for (i in 0 until numBlocks) {
            sfOut.write(((offset ushr 32) and 0xFFL).toInt())
            sfOut.write(((offset ushr 24) and 0xFFL).toInt())
            sfOut.write(((offset ushr 16) and 0xFFL).toInt())
            sfOut.write(((offset ushr 8) and 0xFFL).toInt())
            sfOut.write((offset and 0xFFL).toInt())
            offset += blockPayload.size.toLong()
        }
        repeat(numBlocks) { sfOut.write(blockPayload) }
        val sfBytes = sfOut.toByteArray()

        fun buildHdr(totalSize: Long, startAddr: Long): ByteArray {
            val body = ByteArrayOutputStream()
            DataOutputStream(body).use { out ->
                out.writeInt(5)
                out.writeLong(totalSize)
                out.writeLong(1_764_028_800_000L)
                out.writeInt((bounds.minLat * 1_000_000.0).toInt())
                out.writeInt((bounds.minLon * 1_000_000.0).toInt())
                out.writeInt((bounds.maxLat * 1_000_000.0).toInt())
                out.writeInt((bounds.maxLon * 1_000_000.0).toInt())
                out.writeShort(256)
                out.writeByte(8)
                out.write("Mercator".toByteArray(Charsets.UTF_8))
                out.writeByte(0)
                out.writeShort(0)
                out.writeShort(wayTags.size)
                for (t in wayTags) {
                    val tb = t.toByteArray(Charsets.UTF_8)
                    out.writeByte(tb.size)
                    out.write(tb)
                }
                out.writeByte(1)
                out.writeByte(baseZoom)
                out.writeByte(12)
                out.writeByte(12) // 1 zoom row
                out.writeLong(startAddr)
                out.writeLong(sfBytes.size.toLong())
                while (body.size() < 70) out.writeByte(0)
            }
            val b = body.toByteArray()
            val full = ByteArrayOutputStream(24 + b.size)
            DataOutputStream(full).use { out ->
                out.write(OfflineMapHeaderParser.MAGIC_STRING.toByteArray(Charsets.US_ASCII))
                out.writeInt(b.size)
                out.write(b)
            }
            return full.toByteArray()
        }

        val dummy = buildHdr(1000L, 500L)
        val finalHdr = buildHdr(dummy.size.toLong() + sfBytes.size.toLong(), dummy.size.toLong())
        target.outputStream().use { out ->
            out.write(finalHdr)
            out.write(sfBytes)
        }
        return target
    }

    /** Specification of a synthetic tile block for [SyntheticMapsforgeMapBuilder]. */
    data class SyntheticBlockContent(
        val poiCount: Int = 0,
        val wayTagIdGroups: List<List<Int>> = emptyList(),
        val waterFlag: Boolean = false
    ) {
        companion object {
            fun ways(
                wayTagIdGroups: List<List<Int>>,
                waterFlag: Boolean = false
            ): SyntheticBlockContent = SyntheticBlockContent(
                poiCount = 0,
                wayTagIdGroups = wayTagIdGroups,
                waterFlag = waterFlag
            )

            fun poisOnly(poiCount: Int): SyntheticBlockContent = SyntheticBlockContent(
                poiCount = poiCount,
                wayTagIdGroups = emptyList(),
                waterFlag = false
            )
        }
    }

    /**
     * Reusable spec-compliant Mapsforge v3–v5 binary `.map` writer for deterministic pure-JVM
     * tile-index and route coverage regression tests (`ATT-9863`).
     */
    class SyntheticMapsforgeMapBuilder(
        private val bounds: OfflineMapBounds,
        private val fileVersion: Int = 5,
        private val debugFile: Boolean = false,
        private val creationDateMs: Long = 1_764_028_800_000L,
        private val poiTags: List<String> = listOf("natural=peak"),
        private val wayTags: List<String> = listOf("natural=sea", "highway=secondary")
    ) {
        private data class SubFileSpec(
            val baseZoom: Int,
            val zoomMin: Int,
            val zoomMax: Int,
            val populatedBlocks: Map<OfflineRouteGeoPoint, SyntheticBlockContent>
        )

        private val subFiles = ArrayList<SubFileSpec>()

        fun addSubFile(
            baseZoom: Int,
            zoomMin: Int,
            zoomMax: Int,
            populatedBlocks: Map<OfflineRouteGeoPoint, SyntheticBlockContent> = emptyMap()
        ): SyntheticMapsforgeMapBuilder = apply {
            subFiles.add(SubFileSpec(baseZoom, zoomMin, zoomMax, populatedBlocks))
        }

        fun writeTo(target: File): File {
            val builtSubFiles = subFiles.map { buildSubFileBytes(it) }
            // Two-pass header assembly so exact fileSize and subFile startAddresses match byte-for-byte
            val dummyHeader = buildHeaderBytes(
                totalFileSize = 1_000L,
                subFileStarts = LongArray(builtSubFiles.size) { 500L },
                subFileSizes = LongArray(builtSubFiles.size) { builtSubFiles[it].size.toLong() }
            )
            var cursor = dummyHeader.size.toLong()
            val starts = LongArray(builtSubFiles.size)
            val sizes = LongArray(builtSubFiles.size)
            for (i in builtSubFiles.indices) {
                starts[i] = cursor
                sizes[i] = builtSubFiles[i].size.toLong()
                cursor += sizes[i]
            }
            val finalHeader = buildHeaderBytes(
                totalFileSize = cursor,
                subFileStarts = starts,
                subFileSizes = sizes
            )
            require(finalHeader.size == dummyHeader.size) {
                "Header length mismatch: ${finalHeader.size} != ${dummyHeader.size}"
            }

            target.outputStream().use { out ->
                out.write(finalHeader)
                for (sfBytes in builtSubFiles) {
                    out.write(sfBytes)
                }
            }
            return target
        }

        private fun buildHeaderBytes(
            totalFileSize: Long,
            subFileStarts: LongArray,
            subFileSizes: LongArray
        ): ByteArray {
            val body = ByteArrayOutputStream()
            DataOutputStream(body).use { out ->
                out.writeInt(fileVersion)
                out.writeLong(totalFileSize)
                out.writeLong(creationDateMs)
                out.writeInt((bounds.minLat * 1_000_000.0).toInt())
                out.writeInt((bounds.minLon * 1_000_000.0).toInt())
                out.writeInt((bounds.maxLat * 1_000_000.0).toInt())
                out.writeInt((bounds.maxLon * 1_000_000.0).toInt())
                out.writeShort(256)
                writeUtf8String(out, "Mercator")
                out.writeByte(if (debugFile) 0x80 else 0x00)
                out.writeShort(poiTags.size)
                for (tag in poiTags) {
                    writeUtf8String(out, tag)
                }
                out.writeShort(wayTags.size)
                for (tag in wayTags) {
                    writeUtf8String(out, tag)
                }
                out.writeByte(subFiles.size)
                for (i in subFiles.indices) {
                    val sf = subFiles[i]
                    out.writeByte(sf.baseZoom)
                    out.writeByte(sf.zoomMin)
                    out.writeByte(sf.zoomMax)
                    out.writeLong(subFileStarts[i])
                    out.writeLong(subFileSizes[i])
                }
                // Pad header to >= 70 bytes if minimal tag tables were used
                while (body.size() < 70) {
                    out.writeByte(0)
                }
            }
            val bodyBytes = body.toByteArray()
            val full = ByteArrayOutputStream(24 + bodyBytes.size)
            DataOutputStream(full).use { out ->
                out.write(OfflineMapHeaderParser.MAGIC_STRING.toByteArray(Charsets.US_ASCII))
                out.writeInt(bodyBytes.size)
                out.write(bodyBytes)
            }
            return full.toByteArray()
        }

        private fun buildSubFileBytes(spec: SubFileSpec): ByteArray {
            val zByte = spec.baseZoom.toByte()
            val left = MercatorProjection.longitudeToTileX(bounds.minLon, zByte).toLong()
            val right = MercatorProjection.longitudeToTileX(bounds.maxLon, zByte).toLong()
            val top = MercatorProjection.latitudeToTileY(bounds.maxLat, zByte).toLong()
            val bottom = MercatorProjection.latitudeToTileY(bounds.minLat, zByte).toLong()
            val width = right - left + 1L
            val height = bottom - top + 1L
            val numBlocks = (width * height).toInt()

            val byBlock = HashMap<Int, SyntheticBlockContent>()
            for ((pt, content) in spec.populatedBlocks) {
                val tx = MercatorProjection.longitudeToTileX(pt.lon, zByte).toLong()
                val ty = MercatorProjection.latitudeToTileY(pt.lat, zByte).toLong()
                val blockIdx = ((ty - top) * width + (tx - left)).toInt()
                if (blockIdx in 0 until numBlocks) {
                    byBlock[blockIdx] = content
                }
            }

            val indexDebugBytes = if (debugFile) 16 else 0
            val indexTableBytes = numBlocks * 5
            val dataStartOffset = (indexDebugBytes + indexTableBytes).toLong()

            val payloads = ByteArrayOutputStream()
            val indexEntries = LongArray(numBlocks)
            val rows = spec.zoomMax - spec.zoomMin + 1

            for (blockIdx in 0 until numBlocks) {
                val content = byBlock[blockIdx]
                val currentOffset = dataStartOffset + payloads.size().toLong()
                val waterMask = if (content?.waterFlag == true) 0x8000000000L else 0L
                indexEntries[blockIdx] = waterMask or currentOffset
                if (content != null) {
                    payloads.write(encodeBlockPayload(content, rows))
                }
            }

            val sfOut = ByteArrayOutputStream(dataStartOffset.toInt() + payloads.size())
            if (debugFile) {
                sfOut.write("+++IndexStart+++".toByteArray(Charsets.US_ASCII))
            }
            for (entry in indexEntries) {
                sfOut.write(((entry ushr 32) and 0xFFL).toInt())
                sfOut.write(((entry ushr 24) and 0xFFL).toInt())
                sfOut.write(((entry ushr 16) and 0xFFL).toInt())
                sfOut.write(((entry ushr 8) and 0xFFL).toInt())
                sfOut.write((entry and 0xFFL).toInt())
            }
            sfOut.write(payloads.toByteArray())
            return sfOut.toByteArray()
        }

        private fun encodeBlockPayload(content: SyntheticBlockContent, zoomRows: Int): ByteArray {
            val out = ByteArrayOutputStream()
            if (debugFile) {
                out.write("###TileStart00000000000000000000".toByteArray(Charsets.US_ASCII))
            }
            // Zoom table: place all POIs and ways in the first zoom row
            for (row in 0 until zoomRows) {
                writeVbeUInt(out, if (row == 0) content.poiCount else 0)
                writeVbeUInt(out, if (row == 0) content.wayTagIdGroups.size else 0)
            }
            // Minimal dummy POI bytes (so firstWayOffset points cleanly past them)
            val poiBytes = ByteArray(content.poiCount * 4)
            writeVbeUInt(out, poiBytes.size)
            out.write(poiBytes)

            for (tagIds in content.wayTagIdGroups) {
                if (debugFile) {
                    out.write("---WayStart000000000000000000000".toByteArray(Charsets.US_ASCII))
                }
                val wayBody = ByteArrayOutputStream()
                wayBody.write(0xFF) // sub-tile bitmap hi
                wayBody.write(0xFF) // sub-tile bitmap lo
                wayBody.write((5 shl 4) or (tagIds.size and 0x0F)) // layer 0 + tag count
                for (tid in tagIds) {
                    writeVbeUInt(wayBody, tid)
                }
                wayBody.write(0x00) // feature flags (none)
                wayBody.write(0x01) // 1 way data block
                wayBody.write(0x02) // 2 nodes
                wayBody.write(0x00) // delta lat 0
                wayBody.write(0x00) // delta lon 0
                wayBody.write(0x01) // delta lat 1
                wayBody.write(0x01) // delta lon 1
                val wayBytes = wayBody.toByteArray()
                writeVbeUInt(out, wayBytes.size)
                out.write(wayBytes)
            }
            return out.toByteArray()
        }

        private fun writeUtf8String(out: DataOutputStream, text: String) {
            val bytes = text.toByteArray(Charsets.UTF_8)
            writeVbeUInt(out, bytes.size)
            out.write(bytes)
        }

        private fun writeVbeUInt(out: java.io.OutputStream, value: Int) {
            var remaining = value
            while (remaining > 0x7F) {
                out.write((remaining and 0x7F) or 0x80)
                remaining = remaining ushr 7
            }
            out.write(remaining and 0x7F)
        }
    }
}
