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
import androidx.work.ListenableWorker
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.mockk.every
import io.mockk.mockk
import io.mockk.spyk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import okhttp3.Call
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowStatFs
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.max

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
        OfflineMapDownloadWorker.resetForTesting(context)
        try {
            WorkManager.getInstance(context).cancelAllWork().result.get()
            WorkManager.getInstance(context).pruneWork().result.get()
        } catch (_: Throwable) {
            // WorkManager may be unavailable in isolated contexts
        }
        cleanMapsDirs()
    }

    @After
    fun tearDown() {
        cleanMapsDirs()
        ShadowStatFs.reset()
        OfflineMapDownloadWorker.resetForTesting(context)
        try {
            WorkManager.getInstance(context).cancelAllWork().result.get()
            WorkManager.getInstance(context).pruneWork().result.get()
        } catch (_: Throwable) {
            // Ignore
        }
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

    @Test
    fun downloadQueue_enqueueMultipleRegionsSerializesOneAtATimeInFifoOrder() {
        val bayern = OfflineMapCatalog.findById("de_bayern")!!
        val bawu = OfflineMapCatalog.findById("de_baden_wuerttemberg")!!
        val monaco = OfflineMapCatalog.findById("eu_monaco")!!

        assertTrue(OfflineMapDownloadWorker.enqueueDownload(context, bayern, wifiOnly = true))
        assertTrue(OfflineMapDownloadWorker.enqueueDownload(context, bawu, wifiOnly = true))
        assertTrue(OfflineMapDownloadWorker.enqueueDownload(context, monaco, wifiOnly = true))
        // Duplicate enqueues must not duplicate queue entries
        assertTrue(OfflineMapDownloadWorker.enqueueDownload(context, bayern, wifiOnly = true))
        assertTrue(OfflineMapDownloadWorker.enqueueDownload(context, bawu, wifiOnly = true))

        val snapshot = OfflineMapDownloadQueue.getSnapshot(context)
        assertEquals("de_bayern", snapshot.active?.regionId)
        assertEquals(listOf("de_baden_wuerttemberg", "eu_monaco"), snapshot.pending.map { it.regionId })

        val workInfos = WorkManager.getInstance(context)
            .getWorkInfosByTag(OfflineMapDownloadWorker.TAG_OFFLINE_MAP_DOWNLOAD)
            .get()
        val activeWorkInfos = workInfos.filter { !it.state.isFinished }
        assertEquals("Only 1 active WorkManager job may be scheduled at a time", 1, activeWorkInfos.size)
        assertTrue(activeWorkInfos.first().tags.contains(OfflineMapDownloadWorker.regionTag("de_bayern")))

        val parsed = OfflineMapDownloadWorker.parseWorkInfos(workInfos, snapshot)
        assertEquals(OfflineMapDownloadStatus.ENQUEUED, parsed["de_bayern"]?.status)
        assertFalse(parsed["de_bayern"]!!.isQueuedBehindActive)
        assertEquals(OfflineMapDownloadStatus.ENQUEUED, parsed["de_baden_wuerttemberg"]?.status)
        assertTrue(parsed["de_baden_wuerttemberg"]!!.isQueuedBehindActive)
        assertEquals(OfflineMapDownloadStatus.ENQUEUED, parsed["eu_monaco"]?.status)
        assertTrue(parsed["eu_monaco"]!!.isQueuedBehindActive)
    }

    @Test
    fun downloadQueue_cancellingQueuedOrActivePreservesIsolationAndFifoPromotion() {
        val bayern = OfflineMapCatalog.findById("de_bayern")!!
        val bawu = OfflineMapCatalog.findById("de_baden_wuerttemberg")!!
        val monaco = OfflineMapCatalog.findById("eu_monaco")!!

        assertTrue(OfflineMapDownloadWorker.enqueueDownload(context, bayern, wifiOnly = true))
        assertTrue(OfflineMapDownloadWorker.enqueueDownload(context, bawu, wifiOnly = true))
        assertTrue(OfflineMapDownloadWorker.enqueueDownload(context, monaco, wifiOnly = true))

        // 1. Cancelling a queued region removes only that region without disturbing active download
        assertTrue(OfflineMapDownloadWorker.cancelDownload(context, "de_baden_wuerttemberg"))
        val afterQueuedCancel = OfflineMapDownloadQueue.getSnapshot(context)
        assertEquals("de_bayern", afterQueuedCancel.active?.regionId)
        assertEquals(listOf("eu_monaco"), afterQueuedCancel.pending.map { it.regionId })

        val wmAfterQueuedCancel = WorkManager.getInstance(context)
            .getWorkInfosForUniqueWork(OfflineMapDownloadWorker.uniqueWorkName("de_bayern"))
            .get()
        assertFalse("Active region must stay non-finished", wmAfterQueuedCancel.first().state.isFinished)

        // 2. Cancelling active region cancels it in WorkManager and immediately promotes next FIFO item
        assertTrue(OfflineMapDownloadWorker.cancelDownload(context, "de_bayern"))
        val afterActiveCancel = OfflineMapDownloadQueue.getSnapshot(context)
        assertEquals("eu_monaco", afterActiveCancel.active?.regionId)
        assertTrue(afterActiveCancel.pending.isEmpty())

        val bayernWork = WorkManager.getInstance(context)
            .getWorkInfosForUniqueWork(OfflineMapDownloadWorker.uniqueWorkName("de_bayern"))
            .get()
        assertEquals(WorkInfo.State.CANCELLED, bayernWork.first().state)

        val monacoWork = WorkManager.getInstance(context)
            .getWorkInfosForUniqueWork(OfflineMapDownloadWorker.uniqueWorkName("eu_monaco"))
            .get()
        assertEquals(1, monacoWork.size)
        assertFalse("Promoted FIFO region must be scheduled in WorkManager", monacoWork.first().state.isFinished)
    }

    @Test
    fun downloadWorker_concurrentDoWorkExecutesStrictlySequentiallyAndPromotesAfterFailure() = runBlocking {
        val mapsDir = OfflineMapStorage.getMapsDirectory(context, createIfMissing = true)!!
        ShadowStatFs.registerStats(mapsDir.absolutePath, 200_000, 200_000, 200_000)

        val bayern = OfflineMapCatalog.findById("de_bayern")!!
        val bawu = OfflineMapCatalog.findById("de_baden_wuerttemberg")!!
        val validPayload = OfflineMapHeaderParserAndCatalogTest.buildSyntheticMapsforgeHeader()

        assertTrue(OfflineMapDownloadWorker.enqueueDownload(context, bayern, wifiOnly = false))
        assertTrue(OfflineMapDownloadWorker.enqueueDownload(context, bawu, wifiOnly = false))
        val firstWorkId = UUID.fromString(OfflineMapDownloadQueue.getSnapshot(context).active!!.workId)

        val activeStreams = AtomicInteger(0)
        val maxConcurrentStreams = AtomicInteger(0)
        val streamOrder = CopyOnWriteArrayList<String>()
        val firstEnteredStream = CountDownLatch(1)

        OfflineMapDownloadWorker.streamOpenerOverrideForTesting = { url ->
            val current = activeStreams.incrementAndGet()
            maxConcurrentStreams.updateAndGet { prev -> max(prev, current) }
            streamOrder.add(url)
            if (url.contains("bayern.map")) {
                firstEnteredStream.countDown()
            }
            try {
                Thread.sleep(60L)
                if (url.contains("bayern.map")) {
                    throw IOException("Simulated timeout on first region")
                }
                OfflineMapDownloadStream(
                    inputStream = ByteArrayInputStream(validPayload),
                    contentLengthBytes = validPayload.size.toLong()
                )
            } finally {
                activeStreams.decrementAndGet()
            }
        }

        val bayernWorker = createTestWorker(bayern, firstWorkId)
        val secondFakeId = UUID.randomUUID()
        val bawuWorker = createTestWorker(bawu, secondFakeId)

        // Launch both workers concurrently; bawu awaits bayern entering streamOpener before
        // calling doWork() so mutex serialization is exercised deterministically while bayern is in-flight.
        val results = listOf(
            async(Dispatchers.IO) { bayernWorker.doWork() },
            async(Dispatchers.IO) {
                assertTrue(firstEnteredStream.await(5, TimeUnit.SECONDS))
                bawuWorker.doWork()
            }
        ).awaitAll()

        assertEquals("Never allow >1 concurrent HTTP stream", 1, maxConcurrentStreams.get())
        assertEquals(2, streamOrder.size)
        assertTrue(streamOrder[0].contains("bayern.map"))
        assertTrue(streamOrder[1].contains("baden-wuerttemberg.map"))
        assertTrue("First worker failed cleanly", results[0] is ListenableWorker.Result.Failure)
        assertEquals(
            OfflineMapDownloadWorker.ERR_IO_ERROR,
            (results[0] as ListenableWorker.Result.Failure).outputData.getString(OfflineMapDownloadWorker.KEY_ERROR_CODE)
        )
        assertTrue("Second worker succeeded independently", results[1] is ListenableWorker.Result.Success)

        // After bayern failed, FIFO queue promoted bawu to WorkManager
        val bawuWork = WorkManager.getInstance(context)
            .getWorkInfosForUniqueWork(OfflineMapDownloadWorker.uniqueWorkName("de_baden_wuerttemberg"))
            .get()
        assertFalse("Promoted second region must not be cancelled by first failure", bawuWork.isEmpty())
    }

    @Test
    fun downloadQueue_reconcileWithFinishedWorkInfoPromotesNextAndSurvivesRestart() {
        val bayern = OfflineMapCatalog.findById("de_bayern")!!
        val bawu = OfflineMapCatalog.findById("de_baden_wuerttemberg")!!

        assertTrue(OfflineMapDownloadWorker.enqueueDownload(context, bayern, wifiOnly = true))
        assertTrue(OfflineMapDownloadWorker.enqueueDownload(context, bawu, wifiOnly = true))

        val initialActive = OfflineMapDownloadQueue.getSnapshot(context).active
        assertNotNull(initialActive)
        assertEquals("de_bayern", initialActive!!.regionId)

        val finishedBayern = WorkInfo(
            id = UUID.fromString(initialActive.workId),
            state = WorkInfo.State.SUCCEEDED,
            tags = setOf(
                OfflineMapDownloadWorker.TAG_OFFLINE_MAP_DOWNLOAD,
                OfflineMapDownloadWorker.regionTag("de_bayern")
            )
        )

        assertTrue(OfflineMapDownloadWorker.reconcileQueueWithWorkInfos(context, listOf(finishedBayern)))
        val promoted = OfflineMapDownloadQueue.getSnapshot(context)
        assertEquals("de_baden_wuerttemberg", promoted.active?.regionId)
        assertTrue(promoted.pending.isEmpty())

        // Re-finishing promotes to empty idle queue
        val finishedBawu = WorkInfo(
            id = UUID.fromString(promoted.active!!.workId),
            state = WorkInfo.State.SUCCEEDED,
            tags = setOf(
                OfflineMapDownloadWorker.TAG_OFFLINE_MAP_DOWNLOAD,
                OfflineMapDownloadWorker.regionTag("de_baden_wuerttemberg")
            )
        )
        assertTrue(OfflineMapDownloadWorker.reconcileQueueWithWorkInfos(context, listOf(finishedBawu)))
        assertNull(OfflineMapDownloadQueue.getSnapshot(context).active)
    }

    @Test
    fun downloadWorker_activeCancelDuringStreamReturnsCancelledAndMapsFailedCancelled() = runBlocking {
        val mapsDir = OfflineMapStorage.getMapsDirectory(context, createIfMissing = true)!!
        ShadowStatFs.registerStats(mapsDir.absolutePath, 200_000, 200_000, 200_000)

        val bayern = OfflineMapCatalog.findById("de_bayern")!!
        val bawu = OfflineMapCatalog.findById("de_baden_wuerttemberg")!!

        assertTrue(OfflineMapDownloadWorker.enqueueDownload(context, bayern, wifiOnly = true))
        assertTrue(OfflineMapDownloadWorker.enqueueDownload(context, bawu, wifiOnly = true))
        val activeWorkId = UUID.fromString(OfflineMapDownloadQueue.getSnapshot(context).active!!.workId)

        OfflineMapDownloadWorker.streamOpenerOverrideForTesting = {
            // Simulate user tapping Cancel mid-stream while OkHttp socket throws IOException
            assertTrue(OfflineMapDownloadWorker.cancelDownload(context, "de_bayern"))
            throw IOException("stream was reset: CANCEL")
        }

        val worker = createTestWorker(bayern, activeWorkId)
        val result = worker.doWork()
        assertTrue("Active cancel must fail with ERR_CANCELLED, not ERR_IO_ERROR", result is ListenableWorker.Result.Failure)
        assertEquals(
            OfflineMapDownloadWorker.ERR_CANCELLED,
            (result as ListenableWorker.Result.Failure).outputData.getString(OfflineMapDownloadWorker.KEY_ERROR_CODE)
        )

        // Verify next queued region was promoted cleanly
        val after = OfflineMapDownloadQueue.getSnapshot(context)
        assertEquals("de_baden_wuerttemberg", after.active?.regionId)
        assertTrue(after.pending.isEmpty())

        // Verify parseWorkInfos maps FAILED + ERR_CANCELLED defensively to CANCELLED
        val failedCancelWorkInfo = WorkInfo(
            id = activeWorkId,
            state = WorkInfo.State.FAILED,
            tags = setOf(
                OfflineMapDownloadWorker.TAG_OFFLINE_MAP_DOWNLOAD,
                OfflineMapDownloadWorker.regionTag("de_bayern"),
                OfflineMapDownloadWorker.timestampTag(System.currentTimeMillis())
            ),
            outputData = Data.Builder()
                .putString(OfflineMapDownloadWorker.KEY_REGION_ID, "de_bayern")
                .putString(OfflineMapDownloadWorker.KEY_ERROR_CODE, OfflineMapDownloadWorker.ERR_CANCELLED)
                .build()
        )
        val parsed = OfflineMapDownloadWorker.parseWorkInfos(listOf(failedCancelWorkInfo))
        assertEquals(OfflineMapDownloadStatus.CANCELLED, parsed["de_bayern"]?.status)
        assertNull(parsed["de_bayern"]?.errorCode)
    }

    @Test
    fun downloadWorker_constraintLossStopPreservesActiveQueueSlotWithoutPromotingNext() = runBlocking {
        val bayern = OfflineMapCatalog.findById("de_bayern")!!
        val bawu = OfflineMapCatalog.findById("de_baden_wuerttemberg")!!

        assertTrue(OfflineMapDownloadWorker.enqueueDownload(context, bayern, wifiOnly = true))
        assertTrue(OfflineMapDownloadWorker.enqueueDownload(context, bawu, wifiOnly = true))
        val activeWorkId = UUID.fromString(OfflineMapDownloadQueue.getSnapshot(context).active!!.workId)

        // Simulate WorkManager stopping worker due to constraint loss (Wi-Fi lost) or OS preemption
        val stoppedWorker = spyk(createTestWorker(bayern, activeWorkId))
        every { stoppedWorker.isStopped } returns true

        val result = stoppedWorker.doWork()
        assertTrue(result is ListenableWorker.Result.Failure)

        // Active queue slot MUST remain on de_bayern and de_baden_wuerttemberg MUST stay pending
        val after = OfflineMapDownloadQueue.getSnapshot(context)
        assertEquals("de_bayern", after.active?.regionId)
        assertEquals(listOf("de_baden_wuerttemberg"), after.pending.map { it.regionId })

        val bawuWork = WorkManager.getInstance(context)
            .getWorkInfosForUniqueWork(OfflineMapDownloadWorker.uniqueWorkName("de_baden_wuerttemberg"))
            .get()
        assertTrue("Second region must NOT be scheduled in WorkManager while first is only stopped/preempted", bawuWork.isEmpty())
    }

    @Test
    fun downloadQueue_reconcileWithWorkInfosHealsMissingWorkIdPastGraceWindowAndPreservesFresh() {
        val bayern = OfflineMapCatalog.findById("de_bayern")!!
        val bawu = OfflineMapCatalog.findById("de_baden_wuerttemberg")!!

        assertTrue(OfflineMapDownloadWorker.enqueueDownload(context, bayern, wifiOnly = true))
        assertTrue(OfflineMapDownloadWorker.enqueueDownload(context, bawu, wifiOnly = true))

        val initial = OfflineMapDownloadQueue.getSnapshot(context).active!!
        val enqueuedAt = initial.enqueuedAtMs

        // Within grace window: missing WorkInfo must NOT drop a freshly enqueued job
        assertFalse(
            OfflineMapDownloadWorker.reconcileQueueWithWorkInfos(
                context = context,
                workInfos = emptyList(),
                nowMs = enqueuedAt + 2_000L
            )
        )
        assertEquals("de_bayern", OfflineMapDownloadQueue.getSnapshot(context).active?.regionId)

        // Past grace window: pruned/missing WorkInfo heals queue and promotes next FIFO item
        assertTrue(
            OfflineMapDownloadWorker.reconcileQueueWithWorkInfos(
                context = context,
                workInfos = emptyList(),
                nowMs = enqueuedAt + OfflineMapDownloadQueue.MISSING_ACTIVE_WORK_GRACE_MS
            )
        )
        val promoted = OfflineMapDownloadQueue.getSnapshot(context)
        assertEquals("de_baden_wuerttemberg", promoted.active?.regionId)
        assertTrue(promoted.pending.isEmpty())

        // Newer WorkInfo for same region also heals stale active.workId immediately
        val promotedActive = promoted.active!!
        assertTrue(
            "Promoted item must receive a refreshed activation timestamp",
            promotedActive.effectiveActivatedAtMs >= enqueuedAt + OfflineMapDownloadQueue.MISSING_ACTIVE_WORK_GRACE_MS
        )
        val newerWorkInfo = WorkInfo(
            id = UUID.randomUUID(),
            state = WorkInfo.State.SUCCEEDED,
            tags = setOf(
                OfflineMapDownloadWorker.TAG_OFFLINE_MAP_DOWNLOAD,
                OfflineMapDownloadWorker.regionTag("de_baden_wuerttemberg"),
                OfflineMapDownloadWorker.timestampTag(promotedActive.effectiveActivatedAtMs + 500L)
            )
        )
        assertTrue(
            OfflineMapDownloadWorker.reconcileQueueWithWorkInfos(
                context = context,
                workInfos = listOf(newerWorkInfo),
                nowMs = promotedActive.effectiveActivatedAtMs + 100L
            )
        )
        assertNull(OfflineMapDownloadQueue.getSnapshot(context).active)
    }

    @Test
    fun downloadQueue_promotedPendingItemPastOriginalGraceWindowIsNotEvictedOrCascadePromoted() {
        val bayern = OfflineMapCatalog.findById("de_bayern")!!
        val bawu = OfflineMapCatalog.findById("de_baden_wuerttemberg")!!
        val berlin = OfflineMapCatalog.findById("de_berlin")!!

        val t0 = 1_764_200_000_000L
        val fakeClock = AtomicLong(t0)
        OfflineMapDownloadQueue.clockMs = { fakeClock.get() }

        assertTrue(OfflineMapDownloadWorker.enqueueDownload(context, bayern, wifiOnly = true))
        fakeClock.addAndGet(200L)
        assertTrue(OfflineMapDownloadWorker.enqueueDownload(context, bawu, wifiOnly = true))
        fakeClock.addAndGet(200L)
        assertTrue(OfflineMapDownloadWorker.enqueueDownload(context, berlin, wifiOnly = true))

        val initial = OfflineMapDownloadQueue.getSnapshot(context)
        assertEquals("de_bayern", initial.active?.regionId)
        assertEquals(t0, initial.active?.activatedAtMs)
        assertEquals(listOf("de_baden_wuerttemberg", "de_berlin"), initial.pending.map { it.regionId })

        // Advance clock 15s (> MISSING_ACTIVE_WORK_GRACE_MS = 10s) while Bayern downloads
        val t1 = t0 + 15_000L
        fakeClock.set(t1)

        // Cancel Bayern -> promotes Baden-Württemberg at T1 with Berlin remaining pending
        assertTrue(OfflineMapDownloadWorker.cancelDownload(context, "de_bayern"))
        val afterCancel = OfflineMapDownloadQueue.getSnapshot(context)
        val promotedBawu = afterCancel.active
        assertNotNull(promotedBawu)
        assertEquals("de_baden_wuerttemberg", promotedBawu!!.regionId)
        assertEquals(t1, promotedBawu.activatedAtMs)
        assertEquals(t1, promotedBawu.effectiveActivatedAtMs)
        assertEquals(listOf("de_berlin"), afterCancel.pending.map { it.regionId })

        // Immediately reconcile with workInfos = emptyList() (before WorkManager Room emits new workId)
        assertFalse(
            "Freshly promoted item must NOT be evicted by reconcileWithWorkInfos before its own grace window expires",
            OfflineMapDownloadWorker.reconcileQueueWithWorkInfos(
                context = context,
                workInfos = emptyList(),
                nowMs = t1 + 100L
            )
        )

        // Queue MUST still hold active = de_baden_wuerttemberg and pending = [de_berlin]
        val preserved = OfflineMapDownloadQueue.getSnapshot(context)
        assertEquals("de_baden_wuerttemberg", preserved.active?.regionId)
        assertEquals(listOf("de_berlin"), preserved.pending.map { it.regionId })

        val berlinWork = WorkManager.getInstance(context)
            .getWorkInfosForUniqueWork(OfflineMapDownloadWorker.uniqueWorkName("de_berlin"))
            .get()
        assertTrue("Pending 3rd region must NOT be cascade-promoted into WorkManager", berlinWork.isEmpty())

        // Verify WorkManager tag on promoted item uses activation timestamp T1 (monotonic)
        val bawuWork = WorkManager.getInstance(context)
            .getWorkInfosForUniqueWork(OfflineMapDownloadWorker.uniqueWorkName("de_baden_wuerttemberg"))
            .get()
        assertEquals(1, bawuWork.size)
        assertTrue(
            "Promoted WorkRequest must carry activation timestamp tag",
            bawuWork.first().tags.contains(OfflineMapDownloadWorker.timestampTag(t1))
        )

        // Verify completeActiveAndPromoteNext also refreshes activatedAtMs for Berlin
        val t2 = t1 + 15_000L
        fakeClock.set(t2)
        val promotedBerlin = OfflineMapDownloadWorker.completeActiveAndPromoteNext(
            context,
            "de_baden_wuerttemberg",
            promotedBawu.workId
        )
        assertNotNull(promotedBerlin)
        assertEquals("de_berlin", promotedBerlin!!.regionId)
        assertEquals(t2, promotedBerlin.activatedAtMs)
        assertFalse(
            "Item promoted by completeActiveAndPromoteNext must also get full grace window",
            OfflineMapDownloadWorker.reconcileQueueWithWorkInfos(
                context = context,
                workInfos = emptyList(),
                nowMs = t2 + 100L
            )
        )
        assertEquals("de_berlin", OfflineMapDownloadQueue.getSnapshot(context).active?.regionId)
    }

    @Test
    fun downloadWorker_cancelDownloadAtomicallyCancelsPromotedActiveRegionWithoutToctouOrphan() = runBlocking {
        val bayern = OfflineMapCatalog.findById("de_bayern")!!
        val bawu = OfflineMapCatalog.findById("de_baden_wuerttemberg")!!
        val berlin = OfflineMapCatalog.findById("de_berlin")!!

        assertTrue(OfflineMapDownloadWorker.enqueueDownload(context, bayern, wifiOnly = true))
        assertTrue(OfflineMapDownloadWorker.enqueueDownload(context, bawu, wifiOnly = true))
        assertTrue(OfflineMapDownloadWorker.enqueueDownload(context, berlin, wifiOnly = true))

        val bayernWorkId = OfflineMapDownloadQueue.getSnapshot(context).active!!.workId

        // Simulate Baden-Württemberg racing from pending -> active right before cancelDownload()
        val promotedBawu = OfflineMapDownloadWorker.completeActiveAndPromoteNext(context, "de_bayern", bayernWorkId)
        assertNotNull(promotedBawu)
        assertEquals("de_baden_wuerttemberg", promotedBawu!!.regionId)
        assertTrue(promotedBawu.workId.isNotBlank())

        val activeHttpCall = mockk<Call>(relaxed = true)
        OfflineMapDownloadWorker.registerActiveCallForTesting(promotedBawu.workId, activeHttpCall)

        // Cancel Baden-Württemberg: must atomically cancel WorkManager work, abort OkHttp Call, and promote Berlin
        assertTrue(OfflineMapDownloadWorker.cancelDownload(context, "de_baden_wuerttemberg"))

        verify(exactly = 1) { activeHttpCall.cancel() }

        val bawuWork = WorkManager.getInstance(context)
            .getWorkInfosForUniqueWork(OfflineMapDownloadWorker.uniqueWorkName("de_baden_wuerttemberg"))
            .get()
        assertEquals(1, bawuWork.size)
        assertEquals(
            "Promoted active region must be cancelled in WorkManager (no orphaned worker)",
            WorkInfo.State.CANCELLED,
            bawuWork.first().state
        )

        val snapshotAfter = OfflineMapDownloadQueue.getSnapshot(context)
        assertEquals("de_berlin", snapshotAfter.active?.regionId)
        assertTrue(snapshotAfter.pending.isEmpty())

        // Even if the cancelled worker enters doWork() after cancelDownload(), it exits with ERR_CANCELLED
        // without opening a stream or disturbing de_berlin.
        val streamOpened = AtomicBoolean(false)
        OfflineMapDownloadWorker.streamOpenerOverrideForTesting = {
            streamOpened.set(true)
            error("Cancelled worker must never open HTTP stream")
        }
        val racedWorker = createTestWorker(bawu, UUID.fromString(promotedBawu.workId))
        val racedResult = racedWorker.doWork()
        assertFalse("Cancelled worker must not open network stream", streamOpened.get())
        assertTrue(racedResult is ListenableWorker.Result.Failure)
        assertEquals(
            OfflineMapDownloadWorker.ERR_CANCELLED,
            (racedResult as ListenableWorker.Result.Failure).outputData.getString(OfflineMapDownloadWorker.KEY_ERROR_CODE)
        )
        assertEquals("de_berlin", OfflineMapDownloadQueue.getSnapshot(context).active?.regionId)
    }

    private fun createTestWorker(region: OfflineMapRegion, workId: UUID): OfflineMapDownloadWorker {
        val input = Data.Builder()
            .putString(OfflineMapDownloadWorker.KEY_REGION_ID, region.id)
            .putString(OfflineMapDownloadWorker.KEY_DOWNLOAD_URL, region.downloadUrl)
            .putString(OfflineMapDownloadWorker.KEY_FILE_NAME, region.fileName)
            .putLong(OfflineMapDownloadWorker.KEY_EXPECTED_BYTES, 128L)
            .build()
        val params = mockk<WorkerParameters>(relaxed = true) {
            every { id } returns workId
            every { inputData } returns input
            every { runAttemptCount } returns 0
        }
        return OfflineMapDownloadWorker(context, params)
    }
}
