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
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Pure-JVM verification suite for [OfflineMapZipExtractor] and ZIP-backed contour-map downloads
 * in [OfflineMapDownloadWorker.executeDownloadCoreWithRange] (`REQ-MAP-072.2`, `REQ-MAP-072.5`,
 * `TST-MAP-075.2`, `TST-MAP-075.5`, `ATT-10045`).
 */
class OfflineMapZipExtractorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Tst("TST-MAP-075.2")
    @Test
    fun downloadWorker_extractsFreizeitkarteZipAndInstallsAtomicallyWithZeroTempLeftovers() {
        val mapsDir = File(tempFolder.root, "maps").apply { mkdirs() }
        val mapBytes = OfflineMapHeaderParserAndCatalogTest.buildSyntheticMapsforgeHeader(
            version = 4,
            minLat = 42.42,
            minLon = 1.41,
            maxLat = 42.66,
            maxLon = 1.79
        )
        val zipBytes = buildZipBytes(mapOf("Freizeitkarte_AND.map" to mapBytes))
        val andorra = OfflineMapCatalog.findById("eu_andorra")!!
        assertTrue(andorra.hasContourLines)
        assertTrue(andorra.isZipArchive)

        val outcome = OfflineMapDownloadWorker.executeDownloadCoreWithRange(
            url = andorra.downloadUrl,
            rawFileName = andorra.fileName,
            expectedBytes = zipBytes.size.toLong(),
            mapsDir = mapsDir,
            availableBytesProvider = { 512L * 1024L * 1024L },
            streamOpener = {
                OfflineMapDownloadStream(
                    inputStream = ByteArrayInputStream(zipBytes),
                    contentLengthBytes = zipBytes.size.toLong(),
                    statusCode = 200,
                    totalLengthBytes = zipBytes.size.toLong(),
                    etag = "\"fzk-and-v1\""
                )
            }
        )

        assertTrue("Expected Success, got $outcome", outcome is OfflineMapDownloadOutcome.Success)
        val success = outcome as OfflineMapDownloadOutcome.Success
        assertEquals("andorra.map", success.file.name)
        assertEquals(4, success.header.fileVersion)
        assertArrayEquals(mapBytes, success.file.readBytes())
        assertEquals(
            "Zero .part, .part.meta, or .extract.tmp leftovers allowed",
            listOf("andorra.map"),
            mapsDir.listFiles()?.map { it.name }?.sorted()
        )
    }

    @Tst("TST-MAP-075.5")
    @Test
    fun downloadWorker_resumesInterruptedFreizeitkarteZipViaHttp206AndExtractsCleanly() {
        val mapsDir = File(tempFolder.root, "maps").apply { mkdirs() }
        val mapBytes = OfflineMapHeaderParserAndCatalogTest.buildSyntheticMapsforgeHeader(version = 4)
        val zipBytes = buildZipBytes(mapOf("Freizeitkarte_BAYERN.map" to mapBytes))
        val splitPoint = zipBytes.size / 2
        val bayern = OfflineMapCatalog.findById("de_bayern")!!

        // Pre-seed interrupted .part + .part.meta (simulating transient stop after first half of ZIP)
        val partFile = OfflineMapPartialDownloadStore.partFileFor(mapsDir, bayern.fileName)
        val metaFile = OfflineMapPartialDownloadStore.metaFileFor(mapsDir, bayern.fileName)
        partFile.writeBytes(zipBytes.copyOfRange(0, splitPoint))
        OfflineMapPartialDownloadStore.writeMeta(
            metaFile,
            OfflineMapPartialMeta(
                url = bayern.downloadUrl,
                etag = "\"fzk-bayern-2609\"",
                lastModified = "Wed, 23 Sep 2026 22:26:30 GMT",
                totalBytes = zipBytes.size.toLong()
            )
        )

        var observedRangeStart = -1L
        var observedIfRange: String? = null
        val tailBytes = zipBytes.copyOfRange(splitPoint, zipBytes.size)
        val outcome = OfflineMapDownloadWorker.executeDownloadCoreWithRange(
            url = bayern.downloadUrl,
            rawFileName = bayern.fileName,
            expectedBytes = zipBytes.size.toLong(),
            mapsDir = mapsDir,
            availableBytesProvider = { 512L * 1024L * 1024L },
            streamOpener = { req ->
                observedRangeStart = req.rangeStartBytes
                observedIfRange = req.ifRangeValidator
                OfflineMapDownloadStream(
                    inputStream = ByteArrayInputStream(tailBytes),
                    contentLengthBytes = tailBytes.size.toLong(),
                    statusCode = 206,
                    contentRangeStart = splitPoint.toLong(),
                    contentRangeEnd = zipBytes.size.toLong() - 1L,
                    totalLengthBytes = zipBytes.size.toLong(),
                    etag = "\"fzk-bayern-2609\""
                )
            }
        )

        assertEquals(splitPoint.toLong(), observedRangeStart)
        assertEquals("\"fzk-bayern-2609\"", observedIfRange)
        assertTrue("Expected resumed ZIP extraction Success, got $outcome", outcome is OfflineMapDownloadOutcome.Success)
        val target = File(mapsDir, "bayern.map")
        assertTrue(target.isFile)
        assertArrayEquals(mapBytes, target.readBytes())
        assertFalse(partFile.exists())
        assertFalse(metaFile.exists())
        assertFalse(OfflineMapZipExtractor.extractTmpFileFor(mapsDir, bayern.fileName).exists())
    }

    @Tst("TST-MAP-075.2")
    @Test
    fun zipExtractor_rejectsZipSlipTraversalEntriesAndLeavesZeroTempFiles() {
        val mapsDir = File(tempFolder.root, "maps").apply { mkdirs() }
        val mapBytes = OfflineMapHeaderParserAndCatalogTest.buildSyntheticMapsforgeHeader(version = 4)
        val evilNames = listOf("../escape.map", "/etc/passwd.map", "sub/../../evil.map", "C:\\windows\\evil.map")

        for ((idx, evilName) in evilNames.withIndex()) {
            val zipFile = File(tempFolder.root, "evil_$idx.zip").apply {
                writeBytes(buildZipBytes(mapOf(evilName to mapBytes)))
            }
            val result = OfflineMapZipExtractor.extractSingleMapToTemp(
                zipFile = zipFile,
                mapsDir = mapsDir,
                safeFileName = "bayern.map",
                availableBytesProvider = { 512L * 1024L * 1024L }
            )
            assertTrue("Zip-Slip entry $evilName must fail: $result", result is OfflineMapZipExtractionOutcome.InvalidArchive)
            assertFalse(File(tempFolder.root, "escape.map").exists())
            assertFalse(OfflineMapZipExtractor.extractTmpFileFor(mapsDir, "bayern.map").exists())
        }
    }

    @Tst("TST-MAP-075.2")
    @Test
    fun zipExtractor_enforcesZipBombSizeAndEntryCountCeilingsWithoutDraining() {
        val mapsDir = File(tempFolder.root, "maps").apply { mkdirs() }

        // 1. Oversized inflated entry exceeding maxExtractedBytesOverride
        val bombPayload = ByteArray(256 * 1024) // highly compressible zeros
        val sizeBombZip = File(tempFolder.root, "size_bomb.zip").apply {
            writeBytes(buildZipBytes(mapOf("Freizeitkarte_BOMB.map" to bombPayload)))
        }
        val sizeOutcome = OfflineMapZipExtractor.extractSingleMapToTemp(
            zipFile = sizeBombZip,
            mapsDir = mapsDir,
            safeFileName = "bomb.map",
            availableBytesProvider = { 512L * 1024L * 1024L },
            maxExtractedBytesOverride = 64 * 1024L
        )
        assertTrue("Oversized entry must be rejected as InvalidArchive", sizeOutcome is OfflineMapZipExtractionOutcome.InvalidArchive)
        assertFalse(OfflineMapZipExtractor.extractTmpFileFor(mapsDir, "bomb.map").exists())

        // 2. Entry count bomb (> MAX_ZIP_ENTRIES)
        val manyEntries = LinkedHashMap<String, ByteArray>()
        for (i in 1..(OfflineMapZipExtractor.MAX_ZIP_ENTRIES + 5)) {
            manyEntries["junk_$i.txt"] = byteArrayOf(1)
        }
        manyEntries["final.map"] = OfflineMapHeaderParserAndCatalogTest.buildSyntheticMapsforgeHeader(version = 4)
        val entryBombZip = File(tempFolder.root, "entry_bomb.zip").apply {
            writeBytes(buildZipBytes(manyEntries))
        }
        val entryOutcome = OfflineMapZipExtractor.extractSingleMapToTemp(
            zipFile = entryBombZip,
            mapsDir = mapsDir,
            safeFileName = "many.map",
            availableBytesProvider = { 512L * 1024L * 1024L }
        )
        assertTrue("Entry count bomb must fail cleanly", entryOutcome is OfflineMapZipExtractionOutcome.InvalidArchive)
        assertFalse(OfflineMapZipExtractor.extractTmpFileFor(mapsDir, "many.map").exists())
    }

    @Tst("TST-MAP-075.2")
    @Test
    fun downloadWorker_rejectsCorruptZipNoMapEntryInvalidHeaderAndInsufficientSpace() {
        val mapsDir = File(tempFolder.root, "maps").apply { mkdirs() }
        val andorra = OfflineMapCatalog.findById("eu_andorra")!!

        // 1. Archive with no .map entry -> ERR_INVALID_ARCHIVE
        val noMapZip = buildZipBytes(mapOf("README.txt" to "hello".toByteArray()))
        val noMapOutcome = OfflineMapDownloadWorker.executeDownloadCoreWithRange(
            url = andorra.downloadUrl,
            rawFileName = andorra.fileName,
            expectedBytes = noMapZip.size.toLong(),
            mapsDir = mapsDir,
            availableBytesProvider = { 512L * 1024L * 1024L },
            streamOpener = {
                OfflineMapDownloadStream(ByteArrayInputStream(noMapZip), noMapZip.size.toLong())
            }
        )
        assertTrue(noMapOutcome is OfflineMapDownloadOutcome.Failure)
        assertEquals(OfflineMapDownloadWorker.ERR_INVALID_ARCHIVE, (noMapOutcome as OfflineMapDownloadOutcome.Failure).errorCode)

        // 2. Archive containing non-Mapsforge .map bytes -> ERR_INVALID_MAP_HEADER
        val badHeaderZip = buildZipBytes(mapOf("Freizeitkarte_AND.map" to "not a mapsforge file".repeat(10).toByteArray()))
        val badHeaderOutcome = OfflineMapDownloadWorker.executeDownloadCoreWithRange(
            url = andorra.downloadUrl,
            rawFileName = andorra.fileName,
            expectedBytes = badHeaderZip.size.toLong(),
            mapsDir = mapsDir,
            availableBytesProvider = { 512L * 1024L * 1024L },
            streamOpener = {
                OfflineMapDownloadStream(ByteArrayInputStream(badHeaderZip), badHeaderZip.size.toLong())
            }
        )
        assertTrue(badHeaderOutcome is OfflineMapDownloadOutcome.Failure)
        assertEquals(OfflineMapDownloadWorker.ERR_INVALID_MAP_HEADER, (badHeaderOutcome as OfflineMapDownloadOutcome.Failure).errorCode)

        // 3. Insufficient space for ZIP + 1.5x extracted + 50 MiB margin -> ERR_INSUFFICIENT_SPACE
        val validZip = buildZipBytes(mapOf("Freizeitkarte_AND.map" to OfflineMapHeaderParserAndCatalogTest.buildSyntheticMapsforgeHeader(version = 4)))
        val lowSpaceOutcome = OfflineMapDownloadWorker.executeDownloadCoreWithRange(
            url = andorra.downloadUrl,
            rawFileName = andorra.fileName,
            expectedBytes = 4L * 1024L * 1024L,
            mapsDir = mapsDir,
            availableBytesProvider = { 55L * 1024L * 1024L }, // enough for 4 MB + 50 MiB, NOT enough for 4 MB + 6 MB extracted + 50 MiB
            streamOpener = {
                OfflineMapDownloadStream(ByteArrayInputStream(validZip), validZip.size.toLong())
            }
        )
        assertTrue(lowSpaceOutcome is OfflineMapDownloadOutcome.Failure)
        assertEquals(OfflineMapDownloadWorker.ERR_INSUFFICIENT_SPACE, (lowSpaceOutcome as OfflineMapDownloadOutcome.Failure).errorCode)
        assertTrue("mapsDir must remain clean after all failures", mapsDir.listFiles().orEmpty().isEmpty())
    }

    @Tst("TST-MAP-075.5")
    @Test
    fun zipExtractor_distinguishesCancelVsTransientStopAndPreservesInPlaceLegacyUpgrade() {
        val mapsDir = File(tempFolder.root, "maps").apply { mkdirs() }
        val oldMapBytes = OfflineMapHeaderParserAndCatalogTest.buildSyntheticMapsforgeHeader(version = 5)
        val newMapBytes = OfflineMapHeaderParserAndCatalogTest.buildSyntheticMapsforgeHeader(version = 4)
        val zipBytes = buildZipBytes(mapOf("Freizeitkarte_BAYERN.map" to newMapBytes))
        val bayern = OfflineMapCatalog.findById("de_bayern")!!

        // Pre-install legacy v5 bayern.map (from download.mapsforge.org)
        val targetFile = File(mapsDir, bayern.fileName).apply { writeBytes(oldMapBytes) }

        // Transient stop during extraction preserves .part/.part.meta for retry and leaves existing target intact
        val stopOnExtract = AtomicBoolean(false)
        val stoppedOutcome = OfflineMapDownloadWorker.executeDownloadCoreWithRange(
            url = bayern.downloadUrl,
            rawFileName = bayern.fileName,
            expectedBytes = zipBytes.size.toLong(),
            mapsDir = mapsDir,
            availableBytesProvider = { 512L * 1024L * 1024L },
            streamOpener = {
                OfflineMapDownloadStream(
                    inputStream = ByteArrayInputStream(zipBytes),
                    contentLengthBytes = zipBytes.size.toLong(),
                    etag = "\"etag-v4\""
                )
            },
            onProgress = { downloaded, total ->
                if (total > 0L && downloaded >= total) {
                    stopOnExtract.set(true)
                }
            },
            isStopped = { stopOnExtract.get() }
        )
        assertTrue("Expected Interrupted on stop during extraction, got $stoppedOutcome", stoppedOutcome is OfflineMapDownloadOutcome.Interrupted)
        assertTrue("Preserved .part file must exist for retry", OfflineMapPartialDownloadStore.partFileFor(mapsDir, bayern.fileName).isFile)
        assertArrayEquals("Legacy v5 bayern.map must stay untouched on interrupted upgrade", oldMapBytes, targetFile.readBytes())

        // Retry with complete .part on disk extracts & replaces legacy v5 bayern.map in place without re-downloading!
        val openerCalls = AtomicInteger(0)
        val retryOutcome = OfflineMapDownloadWorker.executeDownloadCoreWithRange(
            url = bayern.downloadUrl,
            rawFileName = bayern.fileName,
            expectedBytes = zipBytes.size.toLong(),
            mapsDir = mapsDir,
            availableBytesProvider = { 512L * 1024L * 1024L },
            streamOpener = {
                openerCalls.incrementAndGet()
                error("Should not re-open HTTP stream when complete .part already exists")
            }
        )
        assertEquals(0, openerCalls.get())
        assertTrue("Expected Success on offline retry extraction, got $retryOutcome", retryOutcome is OfflineMapDownloadOutcome.Success)
        assertEquals(4, (retryOutcome as OfflineMapDownloadOutcome.Success).header.fileVersion)
        assertArrayEquals("Legacy v5 bayern.map must be atomically upgraded to contour v4", newMapBytes, targetFile.readBytes())
        assertFalse(OfflineMapPartialDownloadStore.partFileFor(mapsDir, bayern.fileName).exists())
    }

    @Tst("TST-MAP-087.3")
    @Test
    fun finalizeDownloadedPart_preservesPartAndReturnsRetriableInterruptedOnTransientInstallFailure_tstMap087_3() {
        val mapsDir = File(tempFolder.root, "maps_install_retry").apply { mkdirs() }
        val bayern = OfflineMapCatalog.findById("de_bayern")!!
        val mapBytes = OfflineMapHeaderParserAndCatalogTest.buildSyntheticMapsforgeHeader(version = 4)
        val zipBytes = buildZipBytes(mapOf("Freizeitkarte_BAYERN.map" to mapBytes))
        val partFile = OfflineMapPartialDownloadStore.partFileFor(mapsDir, bayern.fileName).apply { writeBytes(zipBytes) }
        val metaFile = OfflineMapPartialDownloadStore.metaFileFor(mapsDir, bayern.fileName)
        val targetFile = File(mapsDir, bayern.fileName)
        assertTrue(
            OfflineMapPartialDownloadStore.writeMeta(
                metaFile,
                OfflineMapPartialMeta(bayern.downloadUrl, "\"etag-1\"", null, zipBytes.size.toLong())
            )
        )

        val outcome = OfflineMapZipExtractor.finalizeDownloadedPart(
            url = bayern.downloadUrl,
            files = OfflineMapPartFiles(mapsDir, bayern.fileName, partFile, metaFile, targetFile),
            callbacks = OfflineMapPartCallbacks(
                availableBytesProvider = { 512L * 1024L * 1024L },
                onProgress = { _, _ -> },
                isExplicitlyCancelled = { false },
                isStopped = { false },
                onAtomicInstall = { _, _ -> false }
            )
        )
        assertTrue("Expected retriable Interrupted, got $outcome", outcome is OfflineMapDownloadOutcome.Interrupted)
        assertTrue((outcome as OfflineMapDownloadOutcome.Interrupted).retriable)
        assertTrue("Completed .part archive MUST be preserved on transient install failure", partFile.exists())
        assertTrue(".part.meta sidecar MUST be preserved on transient install failure", metaFile.exists())
        assertFalse("Temp .extract.tmp MUST be cleaned up", OfflineMapZipExtractor.extractTmpFileFor(mapsDir, bayern.fileName).exists())
    }

    @Tst("TST-MAP-087.3")
    @Test
    fun zipExtractor_stopsAfterMapWithoutDrainingTrailingBombAndBoundsPreMapSkip_tstMap087_3() {
        val mapsDir = File(tempFolder.root, "maps_zip_bounds").apply { mkdirs() }
        val mapBytes = OfflineMapHeaderParserAndCatalogTest.buildSyntheticMapsforgeHeader(version = 4)

        // 1. Trailing oversized entry after .map must NOT be drained or fail extraction
        val trailingZip = File(tempFolder.root, "trailing_bomb.zip").apply {
            writeBytes(
                buildZipBytes(
                    linkedMapOf(
                        "Freizeitkarte_BAYERN.map" to mapBytes,
                        "../trailing_not_scanned.bin" to ByteArray(512 * 1024)
                    )
                )
            )
        }
        val trailingOutcome = OfflineMapZipExtractor.extractSingleMapToTemp(
            zipFile = trailingZip,
            mapsDir = mapsDir,
            safeFileName = "bayern_trailing.map",
            availableBytesProvider = { 512L * 1024L * 1024L }
        )
        assertTrue("Extraction must stop immediately after .map, got $trailingOutcome", trailingOutcome is OfflineMapZipExtractionOutcome.Success)
        assertArrayEquals(mapBytes, (trailingOutcome as OfflineMapZipExtractionOutcome.Success).extractedFile.readBytes())

        // 2. Pre-.map oversized junk entry exceeding skip budget must abort as InvalidArchive without draining
        val preBombZip = File(tempFolder.root, "pre_bomb.zip").apply {
            writeBytes(
                buildZipBytes(
                    linkedMapOf(
                        "readme_bomb.txt" to ByteArray(128 * 1024),
                        "Freizeitkarte_BAYERN.map" to mapBytes
                    )
                )
            )
        }
        val preOutcome = OfflineMapZipExtractor.extractSingleMapToTemp(
            zipFile = preBombZip,
            mapsDir = mapsDir,
            safeFileName = "bayern_pre.map",
            availableBytesProvider = { 512L * 1024L * 1024L },
            maxSkippedBytesOverride = 32L * 1024L
        )
        assertTrue("Oversized pre-.map skipped entry must abort as InvalidArchive, got $preOutcome", preOutcome is OfflineMapZipExtractionOutcome.InvalidArchive)
        assertFalse(OfflineMapZipExtractor.extractTmpFileFor(mapsDir, "bayern_pre.map").exists())
    }

    private fun buildZipBytes(entries: Map<String, ByteArray>): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            for ((name, data) in entries) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(data)
                zos.closeEntry()
            }
        }
        return baos.toByteArray()
    }
}
