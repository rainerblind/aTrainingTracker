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

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.Data
import androidx.work.WorkInfo
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Robolectric verification suite for [OfflineMapRepository], [OfflineMapDownloadWorker] core state
 * machine, scoped `maps/` storage, and Wi-Fi-only preference persistence
 * (`REQ-MAP-072.1`, `REQ-MAP-072.2`, `REQ-MAP-072.3`, `TST-MAP-075.2`, `TST-MAP-075.3`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OfflineMapRepositoryAndWorkerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(OfflineMapPreferences.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        OfflineMapPreferences.resetForTesting()
        OfflineMapTileProviderManager.resetForTesting()
        cleanMapsDirs()
    }

    @After
    fun tearDown() {
        cleanMapsDirs()
        OfflineMapPreferences.resetForTesting()
        OfflineMapTileProviderManager.resetForTesting()
    }

    private fun cleanMapsDirs() {
        OfflineMapStorage.getMapsDirectory(context, createIfMissing = false)?.deleteRecursively()
        OfflineMapStorage.getLegacyMapsDirectory(context)?.deleteRecursively()
    }

    @Test
    fun storage_usesScopedMapsDirAndDeduplicatesLegacyOfflineMapsDir() {
        val primaryDir = OfflineMapStorage.getMapsDirectory(context, createIfMissing = true)!!
        val legacyDir = OfflineMapStorage.getLegacyMapsDirectory(context)!!.apply { mkdirs() }
        assertTrue("Primary write directory must be named 'maps'", primaryDir.name == OfflineMapStorage.MAPS_DIR_NAME)

        val validBytes = OfflineMapHeaderParserAndCatalogTest.buildSyntheticMapsforgeHeader()
        File(primaryDir, "monaco.map").writeBytes(validBytes)
        File(legacyDir, "monaco.map").writeBytes(validBytes) // duplicate in legacy
        File(legacyDir, "tyrol.map").writeBytes(validBytes) // legacy-only

        val files = OfflineMapStorage.listInstalledMapFiles(context)
        assertEquals(listOf("monaco.map", "tyrol.map"), files.map { it.name })
        assertEquals(primaryDir.canonicalPath, files.first { it.name == "monaco.map" }.parentFile?.canonicalPath)
    }

    @Test
    fun repository_importValidMapInstallsAtomicallyAndUpdatesList() {
        val validBytes = OfflineMapHeaderParserAndCatalogTest.buildSyntheticMapsforgeHeader(
            creationDateMs = 1764028800000L
        )
        val closedHandlesCalled = AtomicInteger(0)

        val result = OfflineMapRepository.importLocalMapFile(
            context = context,
            displayNameHint = "monaco.map",
            expectedSizeBytes = validBytes.size.toLong(),
            openInputStream = { ByteArrayInputStream(validBytes) },
            availableBytesProvider = { 500L * 1024L * 1024L },
            runWithClosedHandles = { op ->
                closedHandlesCalled.incrementAndGet()
                op()
            }
        )

        assertTrue("Expected ImportResult.Success, got $result", result is OfflineMapImportResult.Success)
        assertEquals(1, closedHandlesCalled.get())

        val mapsDir = OfflineMapStorage.getMapsDirectory(context)!!
        assertTrue(File(mapsDir, "monaco.map").isFile)
        assertTrue(
            "Zero .part leftovers permitted after import",
            mapsDir.listFiles().orEmpty().none { it.name.endsWith(OfflineMapStorage.PART_FILE_EXTENSION) }
        )

        val installed = OfflineMapRepository.listInstalledMaps(context)
        assertEquals(1, installed.size)
        assertEquals("Monaco", installed.first().displayName)
        assertEquals("eu_monaco", installed.first().catalogRegionId)
        assertEquals(1764028800000L, installed.first().creationDateMs)
    }

    @Test
    fun repository_importRejectsCorruptHeaderAndInsufficientSpaceWithoutLeftovers() {
        val corrupt = OfflineMapRepository.importLocalMapFile(
            context = context,
            displayNameHint = "broken.map",
            expectedSizeBytes = 128L,
            openInputStream = { ByteArrayInputStream("definitely not a mapsforge file".toByteArray()) },
            availableBytesProvider = { 500L * 1024L * 1024L }
        )
        assertEquals(OfflineMapImportResult.InvalidHeader, corrupt)
        val mapsDir = OfflineMapStorage.getMapsDirectory(context)!!
        assertTrue("Corrupt import must leave zero files behind", mapsDir.listFiles().orEmpty().isEmpty())

        val validBytes = OfflineMapHeaderParserAndCatalogTest.buildSyntheticMapsforgeHeader()
        val lowSpace = OfflineMapRepository.importLocalMapFile(
            context = context,
            displayNameHint = "bayern.map",
            expectedSizeBytes = 600L * 1024L * 1024L,
            openInputStream = { ByteArrayInputStream(validBytes) },
            availableBytesProvider = { 100L * 1024L * 1024L }
        )
        assertEquals(OfflineMapImportResult.InsufficientSpace, lowSpace)
    }

    @Test
    fun repository_deleteClosesHandlesBeforeUnlinkingAndBlocksPathTraversal() {
        val mapsDir = OfflineMapStorage.getMapsDirectory(context, createIfMissing = true)!!
        val mapFile = File(mapsDir, "monaco.map").apply {
            writeBytes(OfflineMapHeaderParserAndCatalogTest.buildSyntheticMapsforgeHeader())
        }
        val outsideFile = File(mapsDir.parentFile, "outside.map").apply {
            writeBytes(OfflineMapHeaderParserAndCatalogTest.buildSyntheticMapsforgeHeader())
        }

        // Path traversal must be rejected and leave outsideFile untouched
        assertFalse(OfflineMapRepository.deleteInstalledMap(context, "../outside.map"))
        assertTrue(outsideFile.exists())

        // Handle-close ordering verification: file must still exist when runWithClosedHandles begins
        val events = mutableListOf<String>()
        val deleted = OfflineMapRepository.deleteInstalledMap(
            context = context,
            fileName = "monaco.map",
            runWithClosedHandles = { op ->
                assertTrue("File must be deleted inside closed-handles block", mapFile.exists())
                events.add("handles_closed")
                val ok = op()
                events.add(if (!mapFile.exists()) "file_deleted" else "file_still_present")
                ok
            }
        )
        assertTrue(deleted)
        assertFalse(mapFile.exists())
        assertEquals(listOf("handles_closed", "file_deleted"), events)
        outsideFile.delete()
    }

    @Test
    fun downloadWorkerCore_succeedsAtomicallyAndReportsProgress() {
        val mapsDir = tempFolder.newFolder("maps_ok")
        val payload = OfflineMapHeaderParserAndCatalogTest.buildSyntheticMapsforgeHeader()
        val progressCalls = AtomicInteger(0)

        val outcome = OfflineMapDownloadWorker.executeDownloadCore(
            url = "https://download.mapsforge.org/maps/v5/europe/monaco.map",
            rawFileName = "monaco.map",
            expectedBytes = payload.size.toLong(),
            mapsDir = mapsDir,
            availableBytesProvider = { 500L * 1024L * 1024L },
            streamOpener = {
                OfflineMapDownloadStream(
                    inputStream = ByteArrayInputStream(payload),
                    contentLengthBytes = payload.size.toLong()
                )
            },
            onProgress = { _, _ -> progressCalls.incrementAndGet() }
        )

        assertTrue("Expected Success, got $outcome", outcome is OfflineMapDownloadOutcome.Success)
        assertTrue(File(mapsDir, "monaco.map").isFile)
        assertFalse(File(mapsDir, "monaco.map.part").exists())
        assertTrue("Progress callback must fire at least once", progressCalls.get() >= 1)
    }

    @Test
    fun downloadWorkerCore_rejectsUntrustedUrlLowStorageCorruptPayloadAndCleansCancellation() {
        val mapsDir = tempFolder.newFolder("maps_fail")
        val validPayload = OfflineMapHeaderParserAndCatalogTest.buildSyntheticMapsforgeHeader()

        // 1. Untrusted URL
        val untrusted = OfflineMapDownloadWorker.executeDownloadCore(
            url = "http://download.mapsforge.org/maps/v5/europe/monaco.map",
            rawFileName = "monaco.map",
            expectedBytes = 1024L,
            mapsDir = mapsDir,
            availableBytesProvider = { 500L * 1024L * 1024L },
            streamOpener = { error("Should not open stream for untrusted URL") }
        )
        assertTrue(untrusted is OfflineMapDownloadOutcome.Failure)
        assertEquals(OfflineMapDownloadWorker.ERR_UNTRUSTED_URL, (untrusted as OfflineMapDownloadOutcome.Failure).errorCode)

        // 2. Insufficient storage
        val lowSpace = OfflineMapDownloadWorker.executeDownloadCore(
            url = "https://download.mapsforge.org/maps/v5/europe/germany/bayern.map",
            rawFileName = "bayern.map",
            expectedBytes = 620L * 1024L * 1024L,
            mapsDir = mapsDir,
            availableBytesProvider = { 200L * 1024L * 1024L },
            streamOpener = { error("Should not open stream when storage is insufficient") }
        )
        assertTrue(lowSpace is OfflineMapDownloadOutcome.Failure)
        assertEquals(OfflineMapDownloadWorker.ERR_INSUFFICIENT_SPACE, (lowSpace as OfflineMapDownloadOutcome.Failure).errorCode)

        // 3. Corrupt payload
        val corrupt = OfflineMapDownloadWorker.executeDownloadCore(
            url = "https://download.mapsforge.org/maps/v5/europe/monaco.map",
            rawFileName = "monaco.map",
            expectedBytes = 100L,
            mapsDir = mapsDir,
            availableBytesProvider = { 500L * 1024L * 1024L },
            streamOpener = {
                OfflineMapDownloadStream(ByteArrayInputStream("corrupt bytes".toByteArray()), 13L)
            }
        )
        assertTrue(corrupt is OfflineMapDownloadOutcome.Failure)
        assertEquals(OfflineMapDownloadWorker.ERR_INVALID_MAP_HEADER, (corrupt as OfflineMapDownloadOutcome.Failure).errorCode)
        assertTrue("Corrupt download must clean .part", mapsDir.listFiles().orEmpty().isEmpty())

        // 4. Mid-stream cancellation cleans .part
        val cancelFlag = AtomicBoolean(false)
        val cancelled = OfflineMapDownloadWorker.executeDownloadCore(
            url = "https://download.mapsforge.org/maps/v5/europe/monaco.map",
            rawFileName = "monaco.map",
            expectedBytes = validPayload.size.toLong(),
            mapsDir = mapsDir,
            availableBytesProvider = { 500L * 1024L * 1024L },
            streamOpener = {
                OfflineMapDownloadStream(ByteArrayInputStream(validPayload), validPayload.size.toLong())
            },
            onProgress = { _, _ -> cancelFlag.set(true) },
            isCancelled = { cancelFlag.get() }
        )
        assertEquals(OfflineMapDownloadOutcome.Cancelled, cancelled)
        assertTrue("Cancelled download must remove .part", mapsDir.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun preferences_wifiOnlyDefaultsTrueAndPersistsAcrossRestart() {
        assertTrue(OfflineMapPreferences.isWifiOnlyDownloads(context))
        OfflineMapPreferences.setWifiOnlyDownloads(context, false)
        assertFalse(OfflineMapPreferences.isWifiOnlyDownloads(context))

        // Simulate process restart by resetting in-memory cache
        OfflineMapPreferences.resetForTesting()
        assertFalse(OfflineMapPreferences.isWifiOnlyDownloads(context))
    }

    @Test
    fun downloadWorker_disablesCrossSchemeSslRedirects() {
        assertTrue("Same-scheme HTTPS redirects stay enabled", OfflineMapDownloadWorker.sharedHttpClient.followRedirects)
        assertFalse(
            "Cross-scheme HTTPS->HTTP SSL redirects MUST be disabled to prevent downgrade leaks",
            OfflineMapDownloadWorker.sharedHttpClient.followSslRedirects
        )
    }

    @Test
    fun downloadWorkerCore_closesStreamOnAvailableBytesExceptionAndRejectsTruncatedContentLength() {
        val mapsDir = tempFolder.newFolder("maps_stream_trunc")
        val validPayload = OfflineMapHeaderParserAndCatalogTest.buildSyntheticMapsforgeHeader()

        // 1. Stream MUST be closed if availableBytesProvider throws after opening stream
        val streamClosed = AtomicBoolean(false)
        val trackedStream = object : ByteArrayInputStream(validPayload) {
            override fun close() {
                streamClosed.set(true)
                super.close()
            }
        }
        val availCalls = AtomicInteger(0)
        val failedOnPostCheck = OfflineMapDownloadWorker.executeDownloadCore(
            url = "https://download.mapsforge.org/maps/v5/europe/monaco.map",
            rawFileName = "monaco.map",
            expectedBytes = validPayload.size.toLong(),
            mapsDir = mapsDir,
            availableBytesProvider = {
                if (availCalls.incrementAndGet() == 1) {
                    500L * 1024L * 1024L
                } else {
                    throw IllegalStateException("Simulated StatFs error")
                }
            },
            streamOpener = {
                OfflineMapDownloadStream(trackedStream, validPayload.size.toLong())
            }
        )
        assertTrue(failedOnPostCheck is OfflineMapDownloadOutcome.Failure)
        assertTrue("Opened stream must always be closed even on post-open exception", streamClosed.get())

        // 2. Truncated stream (bytesDownloaded < contentLengthBytes) MUST fail and clean .part
        val truncatedOutcome = OfflineMapDownloadWorker.executeDownloadCore(
            url = "https://download.mapsforge.org/maps/v5/europe/monaco.map",
            rawFileName = "monaco.map",
            expectedBytes = validPayload.size.toLong() + 512L,
            mapsDir = mapsDir,
            availableBytesProvider = { 500L * 1024L * 1024L },
            streamOpener = {
                OfflineMapDownloadStream(
                    inputStream = ByteArrayInputStream(validPayload),
                    contentLengthBytes = validPayload.size.toLong() + 512L
                )
            }
        )
        assertTrue(truncatedOutcome is OfflineMapDownloadOutcome.Failure)
        assertEquals(
            OfflineMapDownloadWorker.ERR_TRUNCATED_DOWNLOAD,
            (truncatedOutcome as OfflineMapDownloadOutcome.Failure).errorCode
        )
        assertTrue("Truncated download must leave zero .part or .map files", mapsDir.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun repository_deleteRemovesLegacyDuplicateGhostAndAtomicReplaceOverwritesTarget() {
        val primaryDir = OfflineMapStorage.getMapsDirectory(context, createIfMissing = true)!!
        val legacyDir = OfflineMapStorage.getLegacyMapsDirectory(context)!!.apply { mkdirs() }
        val payloadA = OfflineMapHeaderParserAndCatalogTest.buildSyntheticMapsforgeHeader(creationDateMs = 1_700_000_000_000L)
        val payloadB = OfflineMapHeaderParserAndCatalogTest.buildSyntheticMapsforgeHeader(creationDateMs = 1_764_028_800_000L)

        val primaryFile = File(primaryDir, "monaco.map").apply { writeBytes(payloadA) }
        val legacyFile = File(legacyDir, "monaco.map").apply { writeBytes(payloadA) }
        assertTrue(primaryFile.exists() && legacyFile.exists())

        val deleted = OfflineMapRepository.deleteInstalledMap(
            context = context,
            fileName = "monaco.map",
            runWithClosedHandles = { op -> op() }
        )
        assertTrue(deleted)
        assertFalse("Primary copy must be deleted", primaryFile.exists())
        assertFalse("Legacy duplicate copy must also be deleted to prevent ghost reappearance", legacyFile.exists())
        assertTrue(OfflineMapRepository.listInstalledMaps(context).isEmpty())

        // Verify POSIX atomic overwrite replacement
        val target = File(primaryDir, "overwrite.map").apply { writeBytes(payloadA) }
        val part = File(primaryDir, "overwrite.map.part").apply { writeBytes(payloadB) }
        assertTrue(OfflineMapRepository.atomicReplaceFile(part, target))
        assertFalse(part.exists())
        assertArrayEquals(payloadB, target.readBytes())
    }

    @Test
    fun downloadWorkerAndViewModel_newerFailureNotMaskedByOlderSuccessAndUuidTriggersRefresh() {
        val olderSuccess = WorkInfo(
            id = UUID.randomUUID(),
            state = WorkInfo.State.SUCCEEDED,
            tags = setOf(
                OfflineMapDownloadWorker.TAG_OFFLINE_MAP_DOWNLOAD,
                OfflineMapDownloadWorker.regionTag("de_bayern"),
                OfflineMapDownloadWorker.timestampTag(1_000L)
            ),
            outputData = Data.Builder()
                .putString(OfflineMapDownloadWorker.KEY_REGION_ID, "de_bayern")
                .putLong(OfflineMapDownloadWorker.KEY_BYTES_DOWNLOADED, 100L)
                .putLong(OfflineMapDownloadWorker.KEY_TOTAL_BYTES, 100L)
                .build()
        )
        val newerFailure = WorkInfo(
            id = UUID.randomUUID(),
            state = WorkInfo.State.FAILED,
            tags = setOf(
                OfflineMapDownloadWorker.TAG_OFFLINE_MAP_DOWNLOAD,
                OfflineMapDownloadWorker.regionTag("de_bayern"),
                OfflineMapDownloadWorker.timestampTag(2_000L)
            ),
            outputData = Data.Builder()
                .putString(OfflineMapDownloadWorker.KEY_REGION_ID, "de_bayern")
                .putString(OfflineMapDownloadWorker.KEY_ERROR_CODE, OfflineMapDownloadWorker.ERR_HTTP_ERROR)
                .build()
        )

        val forward = OfflineMapDownloadWorker.parseWorkInfos(listOf(olderSuccess, newerFailure))
        assertEquals(OfflineMapDownloadStatus.FAILED, forward["de_bayern"]?.status)
        assertEquals(OfflineMapDownloadWorker.ERR_HTTP_ERROR, forward["de_bayern"]?.errorCode)

        val reversed = OfflineMapDownloadWorker.parseWorkInfos(listOf(newerFailure, olderSuccess))
        assertEquals(OfflineMapDownloadStatus.FAILED, reversed["de_bayern"]?.status)

        // ViewModel UUID tracking: two distinct SUCCEEDED UUIDs for same region both trigger refresh
        val vm = OfflineMapsViewModel(context.applicationContext as Application, observeWorkManager = false)
        val firstUuid = UUID.randomUUID().toString()
        val secondUuid = UUID.randomUUID().toString()
        val firstSnap = mapOf(
            "eu_monaco" to OfflineMapDownloadState(
                regionId = "eu_monaco",
                status = OfflineMapDownloadStatus.SUCCEEDED,
                workId = firstUuid
            )
        )
        assertTrue("First SUCCEEDED UUID must trigger refresh", vm.applyDownloadSnapshot(firstSnap))
        assertFalse("Duplicate emission of same UUID must not trigger redundant refresh", vm.applyDownloadSnapshot(firstSnap))

        val secondSnap = mapOf(
            "eu_monaco" to OfflineMapDownloadState(
                regionId = "eu_monaco",
                status = OfflineMapDownloadStatus.SUCCEEDED,
                workId = secondUuid
            )
        )
        assertTrue("Fresh re-download with new UUID must trigger refresh", vm.applyDownloadSnapshot(secondSnap))
    }
}
