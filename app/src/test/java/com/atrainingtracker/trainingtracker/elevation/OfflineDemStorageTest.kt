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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Pure-JVM verification suite for [OfflineDemStorage] & [OfflineDemImporter] (`REQ-MAP-080.2`,
 * `TST-MAP-080.2`, `ATT-10046`): filename & range validation, Zip-Slip/zip-bomb hardening, atomic
 * `.hgt`/`.zip` import, SRTM3 -> SRTM1 atomic overwrite updating `@Volatile` index & `revisionFlow`,
 * free-space guard, and containment-checked single/all deletion.
 */
class OfflineDemStorageTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun buildUniformTileBytes(resolution: HgtDemReader.HgtResolution, meters: Short): ByteArray {
        val bytes = ByteArray(resolution.fileSizeBytes.toInt())
        val hi = ((meters.toInt() ushr 8) and 0xFF).toByte()
        val lo = (meters.toInt() and 0xFF).toByte()
        var i = 0
        while (i < bytes.size) {
            bytes[i] = hi
            bytes[i + 1] = lo
            i += 2
        }
        return bytes
    }

    private fun buildZipBytes(entries: List<Pair<String, ByteArray>>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            for ((name, payload) in entries) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(payload)
                zos.closeEntry()
            }
        }
        return out.toByteArray()
    }

    @Tst("TST-MAP-080.2")
    @Test
    fun canonicalizeHgtFileName_andZipEntry_validateRangesAndRejectTraversal() {
        assertEquals("N48E009.hgt", OfflineDemStorage.canonicalizeHgtFileName("n48e009.hgt"))
        assertEquals("S01W001.hgt", OfflineDemStorage.canonicalizeHgtFileName("S01W001.HGT"))
        assertEquals("N00E000.hgt", OfflineDemStorage.canonicalizeHgtFileName("N00E000.hgt"))
        assertEquals("S90W180.hgt", OfflineDemStorage.canonicalizeHgtFileName("S90W180.hgt"))
        assertEquals("N89E179.hgt", OfflineDemStorage.canonicalizeHgtFileName("N89E179.hgt"))

        // Invalid coordinate bounds & malformed names
        assertNull(OfflineDemStorage.canonicalizeHgtFileName("S00E010.hgt"))
        assertNull(OfflineDemStorage.canonicalizeHgtFileName("N90E010.hgt"))
        assertNull(OfflineDemStorage.canonicalizeHgtFileName("N48W000.hgt"))
        assertNull(OfflineDemStorage.canonicalizeHgtFileName("N48E180.hgt"))
        assertNull(OfflineDemStorage.canonicalizeHgtFileName("../N48E009.hgt"))
        assertNull(OfflineDemStorage.canonicalizeHgtFileName("N48E009.hgt\u0000"))

        // ZIP entry normalization & Zip-Slip rejection
        assertEquals("N48E009.hgt", OfflineDemStorage.canonicalizeZipEntryToHgtName("sonny_1s/n48e009.hgt"))
        assertEquals("N47E011.hgt", OfflineDemStorage.canonicalizeZipEntryToHgtName("tiles\\n47e011.HGT"))
        assertNull(OfflineDemStorage.canonicalizeZipEntryToHgtName("../N48E009.hgt"))
        assertNull(OfflineDemStorage.canonicalizeZipEntryToHgtName("sub/../../N48E009.hgt"))
        assertNull(OfflineDemStorage.canonicalizeZipEntryToHgtName("/N48E009.hgt"))
        assertNull(OfflineDemStorage.canonicalizeZipEntryToHgtName("\\N48E009.hgt"))
        assertNull(OfflineDemStorage.canonicalizeZipEntryToHgtName("__MACOSX/._N48E009.hgt"))
        assertNull(OfflineDemStorage.canonicalizeZipEntryToHgtName("readme.txt"))
    }

    @Tst("TST-MAP-080.2")
    @Test
    fun importZipStream_extractsValidTilesIgnoresMetadataAndBlocksZipSlipAndCorruptSizes() {
        val demDir = tempFolder.newFolder("dem")
        val validTile = buildUniformTileBytes(HgtDemReader.HgtResolution.SRTM3, 512)
        val zipBytes = buildZipBytes(
            listOf(
                "README.txt" to "Sonny LiDAR DEM".toByteArray(),
                "__MACOSX/._N48E009.hgt" to validTile,
                "../N49E009.hgt" to validTile,
                "/N50E009.hgt" to validTile,
                "tiles/n48e009.hgt" to validTile,
                "windows\\n47e011.hgt" to validTile,
                "tiles/N46E010.hgt" to ByteArray(512) // invalid size
            )
        )

        val revBefore = OfflineDemStorage.revisionFlow.value
        val result = OfflineDemStorage.importZipStream(demDir, ByteArrayInputStream(zipBytes)) { Long.MAX_VALUE }

        assertEquals(2, result.importedCount)
        assertEquals(3, result.skippedCount) // 2 Zip-Slip + 1 corrupt size (README & __MACOSX ignored)
        assertFalse(result.insufficientSpace)
        assertTrue(OfflineDemStorage.revisionFlow.value > revBefore)

        val installed = OfflineDemStorage.listInstalledTilesInDirectory(demDir)
        assertEquals(listOf("N47E011.hgt", "N48E009.hgt"), installed.map { it.fileName })
        assertFalse(File(demDir.parentFile, "N49E009.hgt").exists())
        // Zero leftover .tmp files
        assertTrue(demDir.listFiles()!!.none { it.name.endsWith(".tmp") })
        assertEquals(512.0, HgtDemReader.readElevationFromDirectory(demDir, 48.5, 9.5)!!, 1e-6)
    }

    @Tst("TST-MAP-080.2")
    @Test
    fun importHgtStream_abortsOversizedStreamAndEnforcesFreeSpaceMargin() {
        val demDir = tempFolder.newFolder("dem_caps")

        // Streaming zip-bomb / oversized input (> SRTM1_FILE_SIZE_BYTES) aborted without OOM
        val infiniteZeros = object : InputStream() {
            var delivered = 0L
            override fun read(): Int = 0
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                b.fill(0, off, off + len)
                delivered += len
                return len
            }
        }
        val oversizedResult = OfflineDemStorage.importHgtStream(demDir, "N48E009.hgt", infiniteZeros) { Long.MAX_VALUE }
        assertEquals(0, oversizedResult.importedCount)
        assertEquals(1, oversizedResult.skippedCount)
        assertTrue("Stream must abort near SRTM1 cap", infiniteZeros.delivered <= HgtDemReader.SRTM1_FILE_SIZE_BYTES + 128 * 1024)
        assertTrue(demDir.listFiles()!!.isEmpty())

        // Insufficient free space guard (below SRTM3 + 50 MiB margin)
        val validTile = buildUniformTileBytes(HgtDemReader.HgtResolution.SRTM3, 300)
        val lowSpace = OfflineDemStorage.importHgtStream(demDir, "N48E009.hgt", ByteArrayInputStream(validTile)) {
            OfflineDemStorage.MIN_FREE_STORAGE_MARGIN_BYTES
        }
        assertEquals(0, lowSpace.importedCount)
        assertTrue(lowSpace.insufficientSpace)
        assertTrue(demDir.listFiles()!!.isEmpty())
    }

    @Tst("TST-MAP-080.2")
    @Test
    fun atomicOverwrite_srtm3ToSrtm1UpgradeUpdatesVolatileIndexAndRevisionFlow() {
        val demDir = tempFolder.newFolder("dem_upgrade")
        val srtm3Bytes = buildUniformTileBytes(HgtDemReader.HgtResolution.SRTM3, 410)
        val r1 = OfflineDemStorage.importHgtStream(demDir, "N48E009.hgt", ByteArrayInputStream(srtm3Bytes)) { Long.MAX_VALUE }
        assertEquals(1, r1.importedCount)
        assertEquals(410.0, HgtDemReader.readElevationFromDirectory(demDir, 48.5, 9.5)!!, 1e-6)
        assertEquals(
            HgtDemReader.HgtResolution.SRTM3,
            OfflineDemStorage.listInstalledTilesInDirectory(demDir).single().resolution
        )

        // Upgrade same tile atomically to SRTM1 with new elevation 425 m
        val revBeforeUpgrade = OfflineDemStorage.revisionFlow.value
        val srtm1Bytes = buildUniformTileBytes(HgtDemReader.HgtResolution.SRTM1, 425)
        val r2 = OfflineDemStorage.importHgtStream(demDir, "n48e009.hgt", ByteArrayInputStream(srtm1Bytes)) { Long.MAX_VALUE }

        assertEquals(1, r2.importedCount)
        assertTrue(OfflineDemStorage.revisionFlow.value > revBeforeUpgrade)
        val upgraded = OfflineDemStorage.listInstalledTilesInDirectory(demDir).single()
        assertEquals(HgtDemReader.HgtResolution.SRTM1, upgraded.resolution)
        assertEquals(HgtDemReader.SRTM1_FILE_SIZE_BYTES, upgraded.fileSizeBytes)
        assertEquals(425.0, HgtDemReader.readElevationFromDirectory(demDir, 48.5, 9.5)!!, 1e-6)
    }

    @Tst("TST-MAP-080.2")
    @Test
    fun deleteTileAndDeleteAll_enforceContainmentAndInvalidateIndex() {
        val demDir = tempFolder.newFolder("dem_delete")
        val tileBytes = buildUniformTileBytes(HgtDemReader.HgtResolution.SRTM3, 600)
        OfflineDemStorage.importHgtStream(demDir, "N48E009.hgt", ByteArrayInputStream(tileBytes)) { Long.MAX_VALUE }
        OfflineDemStorage.importHgtStream(demDir, "N47E011.hgt", ByteArrayInputStream(tileBytes)) { Long.MAX_VALUE }
        assertNotNull(OfflineDemStorage.findTileFileInDirectory(demDir, "N48E009.hgt"))

        // Traversal delete rejected
        assertFalse(OfflineDemStorage.deleteTileFromDirectory(demDir, "../N48E009.hgt"))

        // Single delete removes file and updates index
        val revBeforeDel = OfflineDemStorage.revisionFlow.value
        assertTrue(OfflineDemStorage.deleteTileFromDirectory(demDir, "N48E009.hgt"))
        assertTrue(OfflineDemStorage.revisionFlow.value > revBeforeDel)
        assertNull(OfflineDemStorage.findTileFileInDirectory(demDir, "N48E009.hgt"))
        assertNotNull(OfflineDemStorage.findTileFileInDirectory(demDir, "N47E011.hgt"))

        // Delete all clears remaining tiles
        assertEquals(1, OfflineDemStorage.deleteAllTilesFromDirectory(demDir))
        assertTrue(OfflineDemStorage.listInstalledTilesInDirectory(demDir).isEmpty())
    }

    @Tst("TST-MAP-080.2")
    @Test
    fun importZipStream_abortsZipBombWithoutDrainingAndEnforcesScannedEntryCap() {
        val demDir = tempFolder.newFolder("dem_zipbomb")
        val bombBaos = ByteArrayOutputStream()
        ZipOutputStream(bombBaos).use { zos ->
            zos.putNextEntry(ZipEntry("N48E009.hgt"))
            val chunk = ByteArray(1024 * 1024)
            // 120 MiB deflated zeros (~120 KiB compressed) — > 4x SRTM1 cap
            repeat(120) { zos.write(chunk) }
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("N47E011.hgt"))
            zos.write(buildUniformTileBytes(HgtDemReader.HgtResolution.SRTM3, 500))
            zos.closeEntry()
        }
        val bombBytes = bombBaos.toByteArray()
        var compressedBytesRead = 0L
        val countingStream = object : InputStream() {
            private val delegate = ByteArrayInputStream(bombBytes)
            override fun read(): Int {
                val b = delegate.read()
                if (b >= 0) compressedBytesRead++
                return b
            }

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                val n = delegate.read(b, off, len)
                if (n > 0) compressedBytesRead += n
                return n
            }
        }

        val bombResult = OfflineDemStorage.importZipStream(demDir, countingStream) { Long.MAX_VALUE }
        assertEquals(0, bombResult.importedCount)
        assertEquals(1, bombResult.skippedCount)
        assertTrue(demDir.listFiles()!!.isEmpty())
        assertTrue(
            "Zip-bomb must abort immediately without draining the 120 MiB entry (read $compressedBytesRead / ${bombBytes.size})",
            compressedBytesRead < bombBytes.size / 2
        )

        // Archive with > MAX_ZIP_ENTRIES non-.hgt entries must trip scanned-entry cap before trailing tile
        val manyEntries = (1..(OfflineDemStorage.MAX_ZIP_ENTRIES + 20)).map { idx ->
            "junk_$idx.txt" to "x".toByteArray()
        } + ("N48E009.hgt" to buildUniformTileBytes(HgtDemReader.HgtResolution.SRTM3, 500))
        val capResult = OfflineDemStorage.importZipStream(
            demDir,
            ByteArrayInputStream(buildZipBytes(manyEntries))
        ) { Long.MAX_VALUE }
        assertEquals(0, capResult.importedCount)
        assertEquals(1, capResult.skippedCount)
        assertTrue(demDir.listFiles()!!.isEmpty())
    }

    @Tst("TST-MAP-080.2")
    @Test
    fun deleteTileAndDeleteAll_clearsLowercaseAndCaseVariantDuplicatesOnCaseSensitiveStorage() {
        val demDir = tempFolder.newFolder("dem_case")
        val tileBytes = buildUniformTileBytes(HgtDemReader.HgtResolution.SRTM3, 450)
        // Lowercase sideloaded tile on case-sensitive filesystem
        File(demDir, "n48e009.hgt").writeBytes(tileBytes)
        assertEquals(listOf("n48e009.hgt"), OfflineDemStorage.listInstalledTilesInDirectory(demDir).map { it.fileName })
        assertTrue(OfflineDemStorage.deleteTileFromDirectory(demDir, "n48e009.hgt"))
        assertTrue(demDir.listFiles()!!.isEmpty())

        // Both case variants present -> deleteAll clears both files completely
        File(demDir, "n47e011.hgt").writeBytes(tileBytes)
        File(demDir, "N47E011.hgt").writeBytes(tileBytes)
        val deleted = OfflineDemStorage.deleteAllTilesFromDirectory(demDir)
        assertTrue("All case variants must be removed (deleted=$deleted)", demDir.listFiles()!!.isEmpty())
        assertTrue(deleted >= 1)
    }

    @Tst("TST-MAP-080.2")
    @Test
    fun pruneUnneededTiles_retainsCoveredAndSharedTilesEvenBeyondBatchCapAndBumpsRevision() {
        val demDir = tempFolder.newFolder("dem_prune")
        val tileBytes = buildUniformTileBytes(HgtDemReader.HgtResolution.SRTM3, 520)
        // Region A covers [48.1, 8.1]..[48.9, 9.9] -> N48E008 (exclusive), N48E009 (shared)
        // Region B covers [48.1, 9.1]..[48.9, 10.9] -> N48E009 (shared), N48E010 (exclusive)
        File(demDir, "N48E008.hgt").writeBytes(tileBytes)
        File(demDir, "N48E009.hgt").writeBytes(tileBytes)
        File(demDir, "n48e010.hgt").writeBytes(tileBytes)
        // Non-HGT side file should stay untouched by tile pruning
        File(demDir, "readme.txt").writeText("keep")

        val remainingBounds = listOf(DemGeoBounds(48.1, 9.1, 48.9, 10.9))
        val revBefore = OfflineDemStorage.revisionFlow.value
        val pruned = OfflineDemStorage.pruneUnneededTilesFromDirectory(demDir) { tileId ->
            OfflineDemTilePlanner.isTileCoveredByAnyBounds(tileId, remainingBounds)
        }
        assertEquals(1, pruned)
        assertTrue("Revision flow must bump when orphan tiles are pruned", OfflineDemStorage.revisionFlow.value > revBefore)
        assertFalse("Exclusive tile N48E008 must be deleted", File(demDir, "N48E008.hgt").exists())
        assertTrue("Shared border tile N48E009 must be retained", File(demDir, "N48E009.hgt").exists())
        assertTrue("Remaining tile n48e010 must be retained", File(demDir, "n48e010.hgt").exists())
        assertTrue("Non-HGT file must remain untouched", File(demDir, "readme.txt").exists())

        // Oversized bounding box (> 64 cells) must still recognize far corner tiles without batch-cap truncation
        val hugeBounds = listOf(DemGeoBounds(40.1, 0.1, 55.9, 20.9)) // 16 x 21 = 336 tiles >> MAX_TILES_PER_BATCH (64)
        assertTrue(OfflineDemTilePlanner.isTileCoveredByAnyBounds("N40E000", hugeBounds))
        assertTrue(OfflineDemTilePlanner.isTileCoveredByAnyBounds("N55E020", hugeBounds))
        assertFalse(OfflineDemTilePlanner.isTileCoveredByAnyBounds("N56E020", hugeBounds))
        assertFalse(OfflineDemTilePlanner.isTileCoveredByAnyBounds("N39E000", hugeBounds))

        // Southern/Western quadrant parsing parity
        val swBounds = listOf(DemGeoBounds(-1.5, -79.4, -0.2, -78.1))
        assertTrue(OfflineDemTilePlanner.isTileCoveredByAnyBounds("S02W080.hgt", swBounds))
        assertTrue(OfflineDemTilePlanner.isTileCoveredByAnyBounds("S01W079", swBounds))
        assertFalse(OfflineDemTilePlanner.isTileCoveredByAnyBounds("N00W079", swBounds))
    }
}
