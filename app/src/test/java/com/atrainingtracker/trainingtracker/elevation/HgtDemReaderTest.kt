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

package com.atrainingtracker.trainingtracker.elevation

import com.atrainingtracker.trainingtracker.testing.Tst
import com.google.android.gms.maps.model.LatLng
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.RandomAccessFile

/**
 * Pure-JVM verification suite for [HgtDemReader] (`REQ-MAP-080.1`, `TST-MAP-080.1`, `ATT-10046`):
 * SRTM3/SRTM1 big-endian signed Int16 decoding, south/west floor tile naming (`-0.5 -> S01/W001`),
 * IEEE-754 edge clamping, exact bilinear interpolation, negative altitudes, void `-32768` handling,
 * corrupt-size rejection, and tile-grouped batch lookups.
 */
class HgtDemReaderTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun createSyntheticTile(
        file: File,
        resolution: HgtDemReader.HgtResolution,
        samples: Map<Pair<Int, Int>, Short>
    ): File {
        val dim = resolution.samplesPerSide
        RandomAccessFile(file, "rw").use { raf ->
            raf.setLength(resolution.fileSizeBytes)
            for ((pos, value) in samples) {
                val (row, col) = pos
                val offset = (row.toLong() * dim + col.toLong()) * 2L
                raf.seek(offset)
                raf.writeShort(value.toInt())
            }
        }
        return file
    }

    @Tst("TST-MAP-080.1")
    @Test
    fun tileNameFor_resolvesAllFourQuadrantsFloorSemanticsAndBoundaries() {
        assertEquals("N48E009.hgt", HgtDemReader.tileNameFor(48.7758, 9.1829))
        assertEquals("N00E000.hgt", HgtDemReader.tileNameFor(0.0, 0.0))
        // Negative fractional degrees MUST floor to -1 -> S01 / W001 (NOT S00 / W000!)
        assertEquals("S01W001.hgt", HgtDemReader.tileNameFor(-0.5, -0.5))
        assertEquals("S34W071.hgt", HgtDemReader.tileNameFor(-33.45, -70.66))
        assertEquals("N89E179.hgt", HgtDemReader.tileNameFor(90.0, 180.0))
        assertEquals("S90W180.hgt", HgtDemReader.tileNameFor(-90.0, -180.0))

        // Invalid / non-finite / out-of-range coordinates return null
        assertNull(HgtDemReader.tileNameFor(Double.NaN, 9.0))
        assertNull(HgtDemReader.tileNameFor(48.0, Double.POSITIVE_INFINITY))
        assertNull(HgtDemReader.tileNameFor(90.001, 9.0))
        assertNull(HgtDemReader.tileNameFor(-90.001, 9.0))
        assertNull(HgtDemReader.tileNameFor(48.0, 180.001))
        assertNull(HgtDemReader.tileNameFor(48.0, -180.001))
    }

    @Tst("TST-MAP-080.1")
    @Test
    fun readElevationFromFile_srtm3BilinearInterpolationMatchesExactAnalyticalMath() {
        // SRTM3: dim=1201, maxIdx=1200 -> 0.5° maps to row=600, col=600.
        // Place 4 distinct corners around (row 600..601, col 600..601):
        // z00=100, z01=200, z10=300, z11=400
        val file = createSyntheticTile(
            File(tempFolder.root, "N48E009.hgt"),
            HgtDemReader.HgtResolution.SRTM3,
            mapOf(
                (600 to 600) to 100.toShort(),
                (600 to 601) to 200.toShort(),
                (601 to 600) to 300.toShort(),
                (601 to 601) to 400.toShort(),
                (0 to 0) to 1234.toShort(),
                (1200 to 1200) to 567.toShort()
            )
        )

        // Exact grid node (row=600, col=600) -> lat = 48.5, lon = 9.5
        assertEquals(100.0, HgtDemReader.readElevationFromFile(file, 48.5, 9.5)!!, 1e-6)

        // Midpoint of cell (dr=0.5, dc=0.5): lat = 48 + (1 - 600.5/1200), lon = 9 + 600.5/1200
        val midLat = 48.0 + (1.0 - 600.5 / 1200.0)
        val midLon = 9.0 + 600.5 / 1200.0
        assertEquals(250.0, HgtDemReader.readElevationFromFile(file, midLat, midLon)!!, 1e-6)

        // Asymmetric point (dr=0.25, dc=0.75): 0.75*0.25*100 + 0.75*0.75*200 + 0.25*0.25*300 + 0.25*0.75*400 = 225.0
        val asymLat = 48.0 + (1.0 - 600.25 / 1200.0)
        val asymLon = 9.0 + 600.75 / 1200.0
        assertEquals(225.0, HgtDemReader.readElevationFromFile(file, asymLat, asymLon)!!, 1e-6)

        // North-west corner (row=0, col=0) & IEEE-754 near-edge clamp (48.0 - 1e-16 inside S/N boundary)
        assertEquals(1234.0, HgtDemReader.readElevationFromFile(file, 48.99999999999999, 9.0)!!, 1e-3)
        assertEquals(567.0, HgtDemReader.readElevationFromFile(file, 48.0, 9.99999999999999)!!, 1e-3)
    }

    @Tst("TST-MAP-080.1")
    @Test
    fun readElevationFromFile_srtm1AndNegativeElevationsAndSouthernHemisphere() {
        // SRTM1 (3601x3601, 25,934,402 B) in southern/western quadrant S01W001.hgt covering lat [-1, 0), lon [-1, 0)
        val file = createSyntheticTile(
            File(tempFolder.root, "S01W001.hgt"),
            HgtDemReader.HgtResolution.SRTM1,
            mapOf(
                (1800 to 1800) to (-430).toShort(), // Dead Sea style valid negative elevation
                (1800 to 1801) to (-1).toShort(),   // 0xFFFF valid -1 m elevation (NOT void!)
                (1801 to 1800) to (-430).toShort(),
                (1801 to 1801) to (-1).toShort()
            )
        )
        OfflineDemStorage.notifyDemStorageChanged()

        val exactNeg = HgtDemReader.readElevationFromDirectory(tempFolder.root, -0.5, -0.5)
        assertEquals(-430.0, exactNeg!!, 1e-6)

        val midLon = -1.0 + 1800.5 / 3600.0
        val interpNeg = HgtDemReader.readElevationFromDirectory(tempFolder.root, -0.5, midLon)
        assertEquals(-215.5, interpNeg!!, 1e-6)
    }

    @Tst("TST-MAP-080.1")
    @Test
    fun readElevationFromFile_handlesPartialVoidRenormalizationAndAllVoidNullAndCorruptSize() {
        val file = createSyntheticTile(
            File(tempFolder.root, "N47E011.hgt"),
            HgtDemReader.HgtResolution.SRTM3,
            mapOf(
                // Cell A (rows 100..101, cols 100..101): 1 void corner (z00=-32768), 3 valid corners
                (100 to 100) to HgtDemReader.VOID_VALUE,
                (100 to 101) to 1000.toShort(),
                (101 to 100) to 1200.toShort(),
                (101 to 101) to 1400.toShort(),
                // Cell B (rows 200..201, cols 200..201): all 4 corners void
                (200 to 200) to HgtDemReader.VOID_VALUE,
                (200 to 201) to HgtDemReader.VOID_VALUE,
                (201 to 200) to HgtDemReader.VOID_VALUE,
                (201 to 201) to HgtDemReader.VOID_VALUE
            )
        )

        // Midpoint of Cell A: equal weights on remaining 3 corners -> (1000 + 1200 + 1400) / 3 = 1200.0
        val latA = 47.0 + (1.0 - 100.5 / 1200.0)
        val lonA = 11.0 + 100.5 / 1200.0
        assertEquals(1200.0, HgtDemReader.readElevationFromFile(file, latA, lonA)!!, 1e-6)

        // Exact void corner (100, 100) falls back to arithmetic mean of valid neighbors -> 1200.0
        val exactVoidLat = 47.0 + (1.0 - 100.0 / 1200.0)
        val exactVoidLon = 11.0 + 100.0 / 1200.0
        assertEquals(1200.0, HgtDemReader.readElevationFromFile(file, exactVoidLat, exactVoidLon)!!, 1e-6)

        // All 4 corners void -> null for seamless fallback
        val latB = 47.0 + (1.0 - 200.5 / 1200.0)
        val lonB = 11.0 + 200.5 / 1200.0
        assertNull(HgtDemReader.readElevationFromFile(file, latB, lonB))

        // Corrupt file size -> null
        val corrupt = File(tempFolder.root, "N46E011.hgt").apply { writeBytes(ByteArray(1024)) }
        assertNull(HgtDemReader.readElevationFromFile(corrupt, 46.5, 11.5))
    }

    @Tst("TST-MAP-080.1")
    @Test
    fun readElevationsBatchFromDirectory_groupsAcrossTilesAndLeavesUncoveredNull() {
        createSyntheticTile(
            File(tempFolder.root, "N48E009.hgt"),
            HgtDemReader.HgtResolution.SRTM3,
            mapOf((600 to 600) to 450.toShort(), (600 to 601) to 450.toShort(), (601 to 600) to 450.toShort(), (601 to 601) to 450.toShort())
        )
        createSyntheticTile(
            File(tempFolder.root, "N47E011.hgt"),
            HgtDemReader.HgtResolution.SRTM3,
            mapOf((600 to 600) to 2150.toShort(), (600 to 601) to 2150.toShort(), (601 to 600) to 2150.toShort(), (601 to 601) to 2150.toShort())
        )
        OfflineDemStorage.notifyDemStorageChanged()

        val coords = listOf(
            LatLng(48.5, 9.5),
            LatLng(49.5, 8.5), // uncovered tile N49E008
            LatLng(47.5, 11.5),
            LatLng(48.5, 9.5)
        )
        val results = HgtDemReader.readElevationsBatchFromDirectory(tempFolder.root, coords)

        assertEquals(4, results.size)
        assertEquals(450.0, results[0]!!, 1e-6)
        assertNull(results[1])
        assertEquals(2150.0, results[2]!!, 1e-6)
        assertEquals(450.0, results[3]!!, 1e-6)
    }
}
