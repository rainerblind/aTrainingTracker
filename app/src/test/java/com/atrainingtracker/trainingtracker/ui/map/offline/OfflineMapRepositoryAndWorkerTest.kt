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
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.trainingtracker.elevation.HgtDemReader
import com.atrainingtracker.trainingtracker.elevation.OfflineDemStorage
import com.atrainingtracker.trainingtracker.testing.Tst
import androidx.work.Data
import androidx.work.ForegroundUpdater
import androidx.work.ListenableWorker
import androidx.work.ProgressUpdater
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.google.common.util.concurrent.ListenableFuture
import java.util.concurrent.Executor
import io.mockk.every
import io.mockk.mockk
import io.mockk.spyk
import io.mockk.verify
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import okhttp3.Call
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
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
import java.io.InputStream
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
        OfflineMapDirectoryBrowser.resetForTesting()
    }

    private fun cleanMapsDirs() {
        OfflineMapStorage.getMapsDirectory(context, createIfMissing = false)?.deleteRecursively()
        OfflineMapStorage.getLegacyMapsDirectory(context)?.deleteRecursively()
        OfflineDemStorage.getDemDirectory(context, createIfMissing = false)?.deleteRecursively()
        OfflineDemStorage.notifyDemStorageChanged()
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
        val validMapBytes = OfflineMapHeaderParserAndCatalogTest.buildSyntheticMapsforgeHeader(version = 4)
        val validPayload = if (bawu.isZipArchive) {
            java.io.ByteArrayOutputStream().apply {
                java.util.zip.ZipOutputStream(this).use { zos ->
                    zos.putNextEntry(java.util.zip.ZipEntry("Freizeitkarte_BADEN-WUERTTEMBERG.map"))
                    zos.write(validMapBytes)
                    zos.closeEntry()
                }
            }.toByteArray()
        } else {
            validMapBytes
        }

        assertTrue(OfflineMapDownloadWorker.enqueueDownload(context, bayern, wifiOnly = false))
        assertTrue(OfflineMapDownloadWorker.enqueueDownload(context, bawu, wifiOnly = false))
        val firstWorkId = UUID.fromString(OfflineMapDownloadQueue.getSnapshot(context).active!!.workId)

        val activeStreams = AtomicInteger(0)
        val maxConcurrentStreams = AtomicInteger(0)
        val streamOrder = CopyOnWriteArrayList<String>()
        val firstEnteredStream = CountDownLatch(1)
        val bawuDispatched = CountDownLatch(1)

        OfflineMapDownloadWorker.streamOpenerOverrideForTesting = { url ->
            val current = activeStreams.incrementAndGet()
            maxConcurrentStreams.updateAndGet { prev -> max(prev, current) }
            streamOrder.add(url)
            if (url.contains("bayern.map")) {
                firstEnteredStream.countDown()
                bawuDispatched.await(5, TimeUnit.SECONDS)
            }
            try {
                if (url.contains("bayern.map")) {
                    throw OfflineMapDownloadWorker.HttpStatusException(404)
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
                bawuDispatched.countDown()
                bawuWorker.doWork()
            }
        ).awaitAll()

        assertEquals("Never allow >1 concurrent HTTP stream", 1, maxConcurrentStreams.get())
        assertEquals(2, streamOrder.size)
        assertTrue(streamOrder[0].contains("bayern.map"))
        assertTrue(streamOrder[1].contains("baden-wuerttemberg.map"))
        assertTrue("First worker failed cleanly on terminal HTTP 404", results[0] is ListenableWorker.Result.Failure)
        assertEquals(
            OfflineMapDownloadWorker.ERR_HTTP_ERROR,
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
        val mapsDir = OfflineMapStorage.getMapsDirectory(context, createIfMissing = true)!!
        val bayern = OfflineMapCatalog.findById("de_bayern")!!
        val bawu = OfflineMapCatalog.findById("de_baden_wuerttemberg")!!

        val partFile = OfflineMapPartialDownloadStore.partFileFor(mapsDir, bayern.fileName).apply {
            writeBytes(ByteArray(32) { 7 })
        }
        val metaFile = OfflineMapPartialDownloadStore.metaFileFor(mapsDir, bayern.fileName)
        OfflineMapPartialDownloadStore.writeMeta(
            metaFile,
            OfflineMapPartialMeta(bayern.downloadUrl, "\"etag-bayern\"", null, 128L)
        )

        assertTrue(OfflineMapDownloadWorker.enqueueDownload(context, bayern, wifiOnly = true))
        assertTrue(OfflineMapDownloadWorker.enqueueDownload(context, bawu, wifiOnly = true))
        val activeWorkId = UUID.fromString(OfflineMapDownloadQueue.getSnapshot(context).active!!.workId)

        // Simulate WorkManager stopping worker due to constraint loss (Wi-Fi lost) or OS preemption
        val stoppedWorker = spyk(createTestWorker(bayern, activeWorkId))
        every { stoppedWorker.isStopped } returns true

        val result = stoppedWorker.doWork()
        assertTrue("Constraint-loss stop must return Result.Retry (REQ-MAP-072.5)", result is ListenableWorker.Result.Retry)
        assertTrue("Constraint-loss stop must preserve .part file", partFile.exists() && partFile.length() == 32L)
        assertTrue("Constraint-loss stop must preserve .part.meta file", metaFile.exists())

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

    @Test
    fun downloadWorkerCore_transientIoAndStoppedPreservePartAndResumeVia206Append() {
        val mapsDir = tempFolder.newFolder("maps_range_206")
        val fullPayload = buildSyntheticPayloadWithExtraBytes(2048)
        val total = fullPayload.size.toLong()
        val splitAt = 600
        val url = "https://download.mapsforge.org/maps/v5/europe/monaco.map"
        val etag = "\"monaco-v5-etag\""
        val capturedRequests = mutableListOf<OfflineMapDownloadRequest>()
        val progressEvents = mutableListOf<Pair<Long, Long>>()

        // 1. First attempt drops mid-stream via IOException after splitAt bytes -> Interrupted, .part + .part.meta preserved
        val failingStream = object : InputStream() {
            var pos = 0
            override fun read(): Int = if (pos < splitAt) fullPayload[pos++].toInt() and 0xFF else throw IOException("Software caused connection abort")
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (pos >= splitAt) throw IOException("Software caused connection abort")
                val toCopy = minOf(len, splitAt - pos)
                System.arraycopy(fullPayload, pos, b, off, toCopy)
                pos += toCopy
                return toCopy
            }
        }
        val firstOutcome = OfflineMapDownloadWorker.executeDownloadCoreWithRange(
            url = url,
            rawFileName = "monaco.map",
            expectedBytes = total,
            mapsDir = mapsDir,
            availableBytesProvider = { 500L * 1024L * 1024L },
            streamOpener = { req ->
                capturedRequests.add(req)
                OfflineMapDownloadStream(
                    inputStream = failingStream,
                    contentLengthBytes = total,
                    statusCode = 200,
                    contentRangeStart = 0L,
                    contentRangeEnd = total - 1L,
                    totalLengthBytes = total,
                    etag = etag,
                    lastModified = "Thu, 10 Sep 2026 23:54:52 GMT"
                )
            }
        )
        assertTrue("Expected Interrupted on transient IOException, got $firstOutcome", firstOutcome is OfflineMapDownloadOutcome.Interrupted)
        val partFile = OfflineMapPartialDownloadStore.partFileFor(mapsDir, "monaco.map")
        val metaFile = OfflineMapPartialDownloadStore.metaFileFor(mapsDir, "monaco.map")
        assertTrue("Partial .part must be preserved", partFile.isFile && partFile.length() == splitAt.toLong())
        assertTrue("Partial .part.meta must be preserved", metaFile.isFile)
        assertEquals(0L, capturedRequests[0].rangeStartBytes)

        // 2. Second attempt stops transiently via isStopped after another 400 bytes -> still preserved
        val midStopFlag = AtomicBoolean(false)
        val secondChunkEnd = splitAt + 400
        val secondStream = object : InputStream() {
            var pos = splitAt
            override fun read(): Int = -1
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (pos >= secondChunkEnd) {
                    midStopFlag.set(true)
                    return 0
                }
                val toCopy = minOf(len, secondChunkEnd - pos)
                System.arraycopy(fullPayload, pos, b, off, toCopy)
                pos += toCopy
                return toCopy
            }
        }
        val stoppedOutcome = OfflineMapDownloadWorker.executeDownloadCoreWithRange(
            url = url,
            rawFileName = "monaco.map",
            expectedBytes = total,
            mapsDir = mapsDir,
            availableBytesProvider = { 500L * 1024L * 1024L },
            streamOpener = { req ->
                capturedRequests.add(req)
                val remaining = total - req.rangeStartBytes
                OfflineMapDownloadStream(
                    inputStream = secondStream,
                    contentLengthBytes = remaining,
                    statusCode = 206,
                    contentRangeStart = req.rangeStartBytes,
                    contentRangeEnd = total - 1L,
                    totalLengthBytes = total,
                    etag = etag
                )
            },
            isStopped = { midStopFlag.get() }
        )
        assertTrue("Expected Interrupted on transient isStopped, got $stoppedOutcome", stoppedOutcome is OfflineMapDownloadOutcome.Interrupted)
        assertEquals(splitAt.toLong(), capturedRequests[1].rangeStartBytes)
        assertEquals(etag, capturedRequests[1].ifRangeValidator)
        assertEquals(secondChunkEnd.toLong(), partFile.length())

        // 3. Final attempt resumes from secondChunkEnd via HTTP 206 and completes cleanly
        val finalOutcome = OfflineMapDownloadWorker.executeDownloadCoreWithRange(
            url = url,
            rawFileName = "monaco.map",
            expectedBytes = total,
            mapsDir = mapsDir,
            availableBytesProvider = { 500L * 1024L * 1024L },
            streamOpener = { req ->
                capturedRequests.add(req)
                val slice = fullPayload.copyOfRange(req.rangeStartBytes.toInt(), fullPayload.size)
                OfflineMapDownloadStream(
                    inputStream = ByteArrayInputStream(slice),
                    contentLengthBytes = slice.size.toLong(),
                    statusCode = 206,
                    contentRangeStart = req.rangeStartBytes,
                    contentRangeEnd = total - 1L,
                    totalLengthBytes = total,
                    etag = etag
                )
            },
            onProgress = { dl, tot -> progressEvents.add(dl to tot) }
        )
        assertTrue("Expected Success on 206 resume, got $finalOutcome", finalOutcome is OfflineMapDownloadOutcome.Success)
        assertEquals(secondChunkEnd.toLong(), capturedRequests[2].rangeStartBytes)
        assertEquals(etag, capturedRequests[2].ifRangeValidator)
        assertTrue("Progress must start continuously from resume offset", progressEvents.first().first == secondChunkEnd.toLong())
        assertEquals(total, progressEvents.last().first)
        val installedFile = File(mapsDir, "monaco.map")
        assertTrue(installedFile.isFile)
        assertArrayEquals("Resumed file bytes must match original payload bit-for-bit", fullPayload, installedFile.readBytes())
        assertFalse(".part must be consumed on atomic install", partFile.exists())
        assertFalse(".part.meta must be cleaned on atomic install", metaFile.exists())
    }

    @Test
    fun downloadWorkerCore_206MismatchWeakEtagDeltaStorageAnd200Or416Recovery() {
        val mapsDir = tempFolder.newFolder("maps_range_guards")
        val fullPayload = buildSyntheticPayloadWithExtraBytes(512)
        val total = fullPayload.size.toLong()
        val url = "https://download.mapsforge.org/maps/v5/europe/monaco.map"
        val partFile = OfflineMapPartialDownloadStore.partFileFor(mapsDir, "monaco.map")
        val metaFile = OfflineMapPartialDownloadStore.metaFileFor(mapsDir, "monaco.map")

        // 1. 206 with mismatched ETag must reject splice, delete .part/.part.meta, and restart cleanly once from byte 0
        partFile.writeBytes(fullPayload.copyOfRange(0, 200))
        OfflineMapPartialDownloadStore.writeMeta(metaFile, OfflineMapPartialMeta(url, "\"etag-v1\"", null, total))
        val mismatchReqs = mutableListOf<OfflineMapDownloadRequest>()
        val mismatchRecovered = OfflineMapDownloadWorker.executeDownloadCoreWithRange(
            url = url,
            rawFileName = "monaco.map",
            expectedBytes = total,
            mapsDir = mapsDir,
            availableBytesProvider = { 500L * 1024L * 1024L },
            streamOpener = { req ->
                mismatchReqs.add(req)
                if (req.rangeStartBytes > 0L) {
                    OfflineMapDownloadStream(
                        inputStream = ByteArrayInputStream(fullPayload.copyOfRange(200, fullPayload.size)),
                        contentLengthBytes = total - 200L,
                        statusCode = 206,
                        contentRangeStart = 200L,
                        contentRangeEnd = total - 1L,
                        totalLengthBytes = total,
                        etag = "\"etag-v2-MISMATCH\""
                    )
                } else {
                    OfflineMapDownloadStream(
                        inputStream = ByteArrayInputStream(fullPayload),
                        contentLengthBytes = total,
                        statusCode = 200,
                        totalLengthBytes = total,
                        etag = "\"etag-v2-MISMATCH\""
                    )
                }
            }
        )
        assertTrue("Mismatched 206 validator must recover via single clean restart", mismatchRecovered is OfflineMapDownloadOutcome.Success)
        assertEquals(listOf(200L, 0L), mismatchReqs.map { it.rangeStartBytes })
        File(mapsDir, "monaco.map").delete()

        // 2. Weak ETag without Last-Modified must NOT send Range (starts cleanly from 0)
        partFile.writeBytes(fullPayload.copyOfRange(0, 100))
        OfflineMapPartialDownloadStore.writeMeta(metaFile, OfflineMapPartialMeta(url, "W/\"weak\"", null, total))
        val weakReqs = mutableListOf<OfflineMapDownloadRequest>()
        val weakOutcome = OfflineMapDownloadWorker.executeDownloadCoreWithRange(
            url = url,
            rawFileName = "monaco.map",
            expectedBytes = total,
            mapsDir = mapsDir,
            availableBytesProvider = { 500L * 1024L * 1024L },
            streamOpener = { req ->
                weakReqs.add(req)
                OfflineMapDownloadStream(ByteArrayInputStream(fullPayload), total, statusCode = 200, totalLengthBytes = total, etag = "\"strong\"")
            }
        )
        assertTrue(weakOutcome is OfflineMapDownloadOutcome.Success)
        assertEquals(listOf(0L), weakReqs.map { it.rangeStartBytes })
        File(mapsDir, "monaco.map").delete()

        // 3. 200 OK upstream change truncates .part cleanly from byte 0
        partFile.writeBytes(ByteArray(250) { 0x55 })
        OfflineMapPartialDownloadStore.writeMeta(metaFile, OfflineMapPartialMeta(url, "\"etag-old\"", null, total))
        val ok200Outcome = OfflineMapDownloadWorker.executeDownloadCoreWithRange(
            url = url,
            rawFileName = "monaco.map",
            expectedBytes = total,
            mapsDir = mapsDir,
            availableBytesProvider = { 500L * 1024L * 1024L },
            streamOpener = {
                OfflineMapDownloadStream(ByteArrayInputStream(fullPayload), total, statusCode = 200, totalLengthBytes = total, etag = "\"etag-new\"")
            }
        )
        assertTrue(ok200Outcome is OfflineMapDownloadOutcome.Success)
        assertArrayEquals(fullPayload, File(mapsDir, "monaco.map").readBytes())
        File(mapsDir, "monaco.map").delete()

        // 4. 416 matching complete header-valid .part activates atomically without re-downloading
        partFile.writeBytes(fullPayload)
        OfflineMapPartialDownloadStore.writeMeta(metaFile, OfflineMapPartialMeta(url, "\"etag-complete\"", null, total + 10L))
        var callsFor416Complete = 0
        val complete416 = OfflineMapDownloadWorker.executeDownloadCoreWithRange(
            url = url,
            rawFileName = "monaco.map",
            expectedBytes = total,
            mapsDir = mapsDir,
            availableBytesProvider = { 500L * 1024L * 1024L },
            streamOpener = {
                callsFor416Complete++
                throw OfflineMapDownloadWorker.HttpRangeNotSatisfiableException(unsatisfiableTotalBytes = total)
            }
        )
        assertTrue("416 matching exact valid .part must activate directly", complete416 is OfflineMapDownloadOutcome.Success)
        assertEquals(1, callsFor416Complete)
        assertFalse(metaFile.exists())
        File(mapsDir, "monaco.map").delete()

        // 5. 416 with mismatched upstream size restarts cleanly once from byte 0
        partFile.writeBytes(fullPayload.copyOfRange(0, 300))
        OfflineMapPartialDownloadStore.writeMeta(metaFile, OfflineMapPartialMeta(url, "\"etag-416\"", null, total))
        val reqs416Mismatch = mutableListOf<OfflineMapDownloadRequest>()
        val restart416 = OfflineMapDownloadWorker.executeDownloadCoreWithRange(
            url = url,
            rawFileName = "monaco.map",
            expectedBytes = total,
            mapsDir = mapsDir,
            availableBytesProvider = { 500L * 1024L * 1024L },
            streamOpener = { req ->
                reqs416Mismatch.add(req)
                if (req.rangeStartBytes > 0L) {
                    throw OfflineMapDownloadWorker.HttpRangeNotSatisfiableException(unsatisfiableTotalBytes = total)
                }
                OfflineMapDownloadStream(ByteArrayInputStream(fullPayload), total, statusCode = 200, totalLengthBytes = total, etag = "\"etag-416\"")
            }
        )
        assertTrue("416 size mismatch must clean & restart cleanly from byte 0", restart416 is OfflineMapDownloadOutcome.Success)
        assertEquals(listOf(300L, 0L), reqs416Mismatch.map { it.rangeStartBytes })
        File(mapsDir, "monaco.map").delete()

        // 6. Delta storage check: 400 MB already on disk of 500 MB file, only 200 MB free (< 550 MB full, >= 150 MB delta+margin)
        val bigTotal = 500L * 1024L * 1024L
        partFile.writeBytes(fullPayload.copyOfRange(0, 200))
        OfflineMapPartialDownloadStore.writeMeta(
            metaFile,
            OfflineMapPartialMeta(url, "\"etag-delta\"", null, total)
        )
        // Simulate availableBytes = 100 MB (margin 50 MB + remaining < 100 MB -> passes!) vs expectedBytes = 500 MB
        val deltaSpaceOutcome = OfflineMapDownloadWorker.executeDownloadCoreWithRange(
            url = url,
            rawFileName = "monaco.map",
            expectedBytes = bigTotal,
            mapsDir = mapsDir,
            availableBytesProvider = { 100L * 1024L * 1024L },
            streamOpener = { req ->
                val slice = fullPayload.copyOfRange(req.rangeStartBytes.toInt(), fullPayload.size)
                OfflineMapDownloadStream(
                    inputStream = ByteArrayInputStream(slice),
                    contentLengthBytes = slice.size.toLong(),
                    statusCode = 206,
                    contentRangeStart = req.rangeStartBytes,
                    contentRangeEnd = total - 1L,
                    totalLengthBytes = total,
                    etag = "\"etag-delta\""
                )
            }
        )
        assertTrue("Delta storage check must allow resuming when remaining+margin fits", deltaSpaceOutcome is OfflineMapDownloadOutcome.Success)
        File(mapsDir, "monaco.map").delete()

        // 7. 206 delta truncation (server closes early without exception) fails with ERR_TRUNCATED_DOWNLOAD and cleans partials
        partFile.writeBytes(fullPayload.copyOfRange(0, 200))
        OfflineMapPartialDownloadStore.writeMeta(metaFile, OfflineMapPartialMeta(url, "\"etag-trunc\"", null, total))
        val trunc206 = OfflineMapDownloadWorker.executeDownloadCoreWithRange(
            url = url,
            rawFileName = "monaco.map",
            expectedBytes = total,
            mapsDir = mapsDir,
            availableBytesProvider = { 500L * 1024L * 1024L },
            streamOpener = { req ->
                val shortSlice = fullPayload.copyOfRange(200, 250)
                OfflineMapDownloadStream(
                    inputStream = ByteArrayInputStream(shortSlice),
                    contentLengthBytes = total - 200L,
                    statusCode = 206,
                    contentRangeStart = req.rangeStartBytes,
                    contentRangeEnd = total - 1L,
                    totalLengthBytes = total,
                    etag = "\"etag-trunc\""
                )
            }
        )
        assertTrue(trunc206 is OfflineMapDownloadOutcome.Failure)
        assertEquals(OfflineMapDownloadWorker.ERR_TRUNCATED_DOWNLOAD, (trunc206 as OfflineMapDownloadOutcome.Failure).errorCode)
        assertFalse(partFile.exists())
        assertFalse(metaFile.exists())
    }

    @Test
    fun downloadWorkerCore_200OkFallbackDeletesStalePartBeforePostOpenStorageCheck() {
        val mapsDir = tempFolder.newFolder("maps_200_reclaim")
        val fullPayload = buildSyntheticPayloadWithExtraBytes(512)
        val total = fullPayload.size.toLong()
        val url = "https://download.mapsforge.org/maps/v5/europe/monaco.map"
        val partFile = OfflineMapPartialDownloadStore.partFileFor(mapsDir, "monaco.map")
        val metaFile = OfflineMapPartialDownloadStore.metaFileFor(mapsDir, "monaco.map")

        // Seed stale .part + .part.meta simulating an interrupted prior attempt
        partFile.writeBytes(ByteArray(300) { 0x33 })
        OfflineMapPartialDownloadStore.writeMeta(
            metaFile,
            OfflineMapPartialMeta(url, "\"etag-stale\"", null, total)
        )

        val storageCheckCalls = AtomicInteger(0)
        val partExistedDuringPostCheck = AtomicBoolean(true)
        val metaExistedDuringPostCheck = AtomicBoolean(true)

        val outcome = OfflineMapDownloadWorker.executeDownloadCoreWithRange(
            url = url,
            rawFileName = "monaco.map",
            expectedBytes = total,
            mapsDir = mapsDir,
            availableBytesProvider = {
                val callNum = storageCheckCalls.incrementAndGet()
                if (callNum == 1) {
                    // Pre-open delta check passes while stale .part is still on disk
                    OfflineMapRepository.MIN_FREE_STORAGE_MARGIN_BYTES + total
                } else {
                    // Post-open check on HTTP 200 fallback MUST run after stale .part/.part.meta are deleted
                    partExistedDuringPostCheck.set(partFile.exists())
                    metaExistedDuringPostCheck.set(metaFile.exists())
                    if (!partFile.exists()) {
                        OfflineMapRepository.MIN_FREE_STORAGE_MARGIN_BYTES + total
                    } else {
                        0L
                    }
                }
            },
            streamOpener = { req ->
                assertEquals("Resume attempt must request Range before server falls back to 200", 300L, req.rangeStartBytes)
                OfflineMapDownloadStream(
                    inputStream = ByteArrayInputStream(fullPayload),
                    contentLengthBytes = total,
                    statusCode = 200,
                    totalLengthBytes = total,
                    etag = "\"etag-updated\""
                )
            }
        )

        assertTrue("HTTP 200 fallback must reclaim stale .part before storage check and succeed, got $outcome", outcome is OfflineMapDownloadOutcome.Success)
        assertEquals(2, storageCheckCalls.get())
        assertFalse("Stale .part must be deleted before post-open availableBytesProvider check", partExistedDuringPostCheck.get())
        assertFalse("Stale .part.meta must be deleted before post-open availableBytesProvider check", metaExistedDuringPostCheck.get())
        assertArrayEquals(fullPayload, File(mapsDir, "monaco.map").readBytes())
    }

    @Test
    fun downloadWorker_transientRetryPreservesSlotAndExhaustionCancelReconcileCleanPartials() = runBlocking {
        val mapsDir = OfflineMapStorage.getMapsDirectory(context, createIfMissing = true)!!
        ShadowStatFs.registerStats(mapsDir.absolutePath, 200_000, 200_000, 200_000)

        val bayern = OfflineMapCatalog.findById("de_bayern")!!
        val bawu = OfflineMapCatalog.findById("de_baden_wuerttemberg")!!
        assertTrue(OfflineMapDownloadWorker.enqueueDownload(context, bayern, wifiOnly = false))
        assertTrue(OfflineMapDownloadWorker.enqueueDownload(context, bawu, wifiOnly = false))
        val activeWorkId = UUID.fromString(OfflineMapDownloadQueue.getSnapshot(context).active!!.workId)

        val bayernPart = OfflineMapPartialDownloadStore.partFileFor(mapsDir, bayern.fileName).apply { writeBytes(ByteArray(64) { 1 }) }
        val bayernMeta = OfflineMapPartialDownloadStore.metaFileFor(mapsDir, bayern.fileName)
        OfflineMapPartialDownloadStore.writeMeta(bayernMeta, OfflineMapPartialMeta(bayern.downloadUrl, "\"e1\"", null, 256L))

        // 1. Transient IOException at attempt 0 -> Result.Retry, preserves .part/.part.meta AND keeps active FIFO slot
        OfflineMapDownloadWorker.rangeStreamOpenerOverrideForTesting = { throw IOException("Transient timeout") }
        val retryWorker = createTestWorker(bayern, activeWorkId, runAttemptCount = 0)
        val retryResult = retryWorker.doWork()
        assertTrue("Transient IOException under max attempts must return Result.Retry", retryResult is ListenableWorker.Result.Retry)
        assertTrue(bayernPart.exists() && bayernMeta.exists())
        assertEquals("de_bayern", OfflineMapDownloadQueue.getSnapshot(context).active?.regionId)
        assertEquals(listOf("de_baden_wuerttemberg"), OfflineMapDownloadQueue.getSnapshot(context).pending.map { it.regionId })

        // 2. Exhausted transient retries (runAttemptCount >= MAX_TRANSIENT_RETRY_ATTEMPTS) -> deletes .part/.part.meta, fails, promotes bawu
        val exhaustedWorker = createTestWorker(
            bayern,
            activeWorkId,
            runAttemptCount = OfflineMapDownloadWorker.MAX_TRANSIENT_RETRY_ATTEMPTS
        )
        val exhaustedResult = exhaustedWorker.doWork()
        assertTrue(exhaustedResult is ListenableWorker.Result.Failure)
        assertEquals(
            OfflineMapDownloadWorker.ERR_IO_ERROR,
            (exhaustedResult as ListenableWorker.Result.Failure).outputData.getString(OfflineMapDownloadWorker.KEY_ERROR_CODE)
        )
        assertFalse("Exhausted retry must delete .part", bayernPart.exists())
        assertFalse("Exhausted retry must delete .part.meta", bayernMeta.exists())
        assertEquals("de_baden_wuerttemberg", OfflineMapDownloadQueue.getSnapshot(context).active?.regionId)

        // 3. Reconciling dead/finished active item deletes orphaned .part/.part.meta (process-death safety)
        val bawuPart = OfflineMapPartialDownloadStore.partFileFor(mapsDir, bawu.fileName).apply { writeBytes(ByteArray(96) { 2 }) }
        val bawuMeta = OfflineMapPartialDownloadStore.metaFileFor(mapsDir, bawu.fileName)
        OfflineMapPartialDownloadStore.writeMeta(bawuMeta, OfflineMapPartialMeta(bawu.downloadUrl, "\"e2\"", null, 256L))
        val bawuWorkId = UUID.fromString(OfflineMapDownloadQueue.getSnapshot(context).active!!.workId)
        val finishedBawu = WorkInfo(
            id = bawuWorkId,
            state = WorkInfo.State.CANCELLED,
            tags = setOf(OfflineMapDownloadWorker.TAG_OFFLINE_MAP_DOWNLOAD, OfflineMapDownloadWorker.regionTag(bawu.id))
        )
        assertTrue(OfflineMapDownloadWorker.reconcileQueueWithWorkInfos(context, listOf(finishedBawu)))
        assertFalse("Reconciliation must clean orphaned .part", bawuPart.exists())
        assertFalse("Reconciliation must clean orphaned .part.meta", bawuMeta.exists())

        // 4. Explicit cancelDownload on dynamic ATT-9771 region (both queued and NotInQueue) cleans .part/.part.meta
        val dynamicRegion = OfflineMapRegion(
            id = "dyn_asia_china_anhui",
            displayName = "China — Anhui",
            continent = OfflineMapContinent.ASIA,
            country = "China",
            relativePath = "asia/china/anhui.map",
            fileName = "anhui.map",
            approxSizeMb = 120,
            boundingBox = OfflineMapBounds.UNKNOWN,
            countryIsoCode = "CN"
        )
        OfflineMapDirectoryBrowser.registerDynamicRegionsForTesting(listOf(dynamicRegion))
        val anhuiPart = OfflineMapPartialDownloadStore.partFileFor(mapsDir, dynamicRegion.fileName).apply { writeBytes(ByteArray(40) { 3 }) }
        val anhuiMeta = OfflineMapPartialDownloadStore.metaFileFor(mapsDir, dynamicRegion.fileName)
        OfflineMapPartialDownloadStore.writeMeta(anhuiMeta, OfflineMapPartialMeta(dynamicRegion.downloadUrl, "\"e3\"", null, 512L))
        assertTrue(OfflineMapDownloadWorker.cancelDownload(context, dynamicRegion.id))
        assertFalse("Dynamic ATT-9771 cancelDownload must delete .part", anhuiPart.exists())
        assertFalse("Dynamic ATT-9771 cancelDownload must delete .part.meta", anhuiMeta.exists())
    }

    @Tst("TST-MAP-075.5")
    @Test
    fun downloadWorker_nonFgsProgressNotificationAndFinallyCancelSafety_tstMap075_5() = runBlocking {
        val dynamicRegion = OfflineMapRegion(
            id = "dyn_europe_france_bretagne",
            displayName = "France — Bretagne",
            continent = OfflineMapContinent.EUROPE,
            country = "France",
            relativePath = "europe/france/bretagne.map",
            fileName = "bretagne.map",
            approxSizeMb = 150,
            boundingBox = OfflineMapBounds.UNKNOWN,
            countryIsoCode = "FR"
        )

        // 1. Enqueue persists displayName across Queue persistence
        assertTrue(OfflineMapDownloadWorker.enqueueDownload(context, dynamicRegion, wifiOnly = true))
        val persistedActive = OfflineMapDownloadQueue.getSnapshot(context).active
        assertEquals("France — Bretagne", persistedActive?.displayName)

        // 2. Worker omits FGS dataSync methods (REQ-MAP-072.5 / ATT-10168)
        val workerMethods = OfflineMapDownloadWorker::class.java.declaredMethods.map { it.name }.toSet()
        assertFalse("OfflineMapDownloadWorker must NOT override getForegroundInfo()", "getForegroundInfo" in workerMethods)
        assertFalse("OfflineMapDownloadWorker must NOT declare trySetForeground()", "trySetForeground" in workerMethods)
        val companionMethods = OfflineMapDownloadWorker.Companion::class.java.declaredMethods.map { it.name }.toSet()
        assertFalse("OfflineMapDownloadWorker must NOT declare createForegroundInfo()", "createForegroundInfo" in companionMethods)

        // 3. Direct NotificationManagerCompat progress updates honor sdkInt==0 guard & POST_NOTIFICATIONS, and cancel cleans up
        assertFalse(
            "sdkInt == 0 plain-JVM guard must skip NotificationManagerCompat",
            OfflineMapDownloadWorker.notifyProgressUpdate(context, "France — Bretagne", 44, sdkInt = 0)
        )
        assertTrue(
            "Pre-API-33 progress notification must post cleanly without FGS",
            OfflineMapDownloadWorker.notifyProgressUpdate(context, "France — Bretagne", 44, sdkInt = 28)
        )
        val notifManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        assertTrue(
            "Posted notification 8049 must be active prior to cancellation",
            org.robolectric.Shadows.shadowOf(notifManager).getNotification(OfflineMapDownloadWorker.NOTIFICATION_ID_OFFLINE_MAP_DOWNLOAD) != null
        )

        // 4. Running doWork() cancels notification 8049 unconditionally in finally (even on cancellation/failure)
        val worker = createTestWorker(dynamicRegion, UUID.randomUUID())
        OfflineMapDownloadWorker.streamOpenerOverrideForTesting = { throw java.io.IOException("simulated error") }
        worker.doWork()
        assertNull(
            "doWork() finally block MUST cancel progress notification 8049",
            org.robolectric.Shadows.shadowOf(notifManager).getNotification(OfflineMapDownloadWorker.NOTIFICATION_ID_OFFLINE_MAP_DOWNLOAD)
        )
    }

    @Tst("TST-MAP-080.2", "TST-MAP-081.6")
    @Test
    fun repository_deleteMapGarbageCollectsOrphanHgtTilesWhilePreservingSharedBorderAndClearingAllOnLastMap() {
        val mapsDir = OfflineMapStorage.getMapsDirectory(context, createIfMissing = true)!!
        val demDir = OfflineDemStorage.getDemDirectory(context, createIfMissing = true)!!
        val validTileBytes = ByteArray(HgtDemReader.SRTM3_FILE_SIZE_BYTES.toInt())

        // Map A covers [48.1, 8.1]..[48.9, 9.9] -> N48E008 (T_A) + N48E009 (T_shared)
        // Map B covers [48.1, 9.1]..[48.9, 10.9] -> N48E009 (T_shared) + N48E010 (T_B)
        File(mapsDir, "region_a.map").writeBytes(
            OfflineMapHeaderParserAndCatalogTest.buildSyntheticMapsforgeHeader(
                minLat = 48.1, minLon = 8.1, maxLat = 48.9, maxLon = 9.9
            )
        )
        File(mapsDir, "region_b.map").writeBytes(
            OfflineMapHeaderParserAndCatalogTest.buildSyntheticMapsforgeHeader(
                minLat = 48.1, minLon = 9.1, maxLat = 48.9, maxLon = 10.9
            )
        )
        File(demDir, "N48E008.hgt").writeBytes(validTileBytes)
        File(demDir, "N48E009.hgt").writeBytes(validTileBytes)
        File(demDir, "N48E010.hgt").writeBytes(validTileBytes)
        OfflineDemStorage.notifyDemStorageChanged()
        OfflineMapPreferences.addUnavailableDemTiles(context, setOf("N42E005"))

        // 1. Delete Map A -> T_A (N48E008) MUST be deleted; T_shared (N48E009) and T_B (N48E010) MUST remain!
        val revBeforeFirstDelete = OfflineDemStorage.revisionFlow.value
        assertTrue(
            OfflineMapRepository.deleteInstalledMap(
                context = context,
                fileName = "region_a.map",
                runWithClosedHandles = { op -> op() }
            )
        )
        assertFalse("Exclusive tile N48E008 for deleted region A must be GC'd", File(demDir, "N48E008.hgt").exists())
        assertTrue("Shared border tile N48E009 must be retained for remaining region B", File(demDir, "N48E009.hgt").exists())
        assertTrue("Exclusive tile N48E010 for remaining region B must be retained", File(demDir, "N48E010.hgt").exists())
        assertTrue("DEM revisionFlow must bump after GC", OfflineDemStorage.revisionFlow.value > revBeforeFirstDelete)

        // 2. Delete Map B (last map) -> T_shared and T_B MUST be deleted (0 B left) and unavailable ocean tiles cleared!
        val revBeforeSecondDelete = OfflineDemStorage.revisionFlow.value
        assertTrue(
            OfflineMapRepository.deleteInstalledMap(
                context = context,
                fileName = "region_b.map",
                runWithClosedHandles = { op -> op() }
            )
        )
        assertTrue("All .hgt tiles must be removed when the last .map is deleted", OfflineDemStorage.listInstalledTiles(context).isEmpty())
        assertEquals(0L, OfflineDemStorage.totalInstalledBytes(OfflineDemStorage.listInstalledTiles(context)))
        assertTrue("Unavailable ocean tile cache must clear when 0 maps remain", OfflineMapPreferences.getUnavailableDemTiles(context).isEmpty())
        assertTrue("DEM revisionFlow must bump when last tiles are cleared", OfflineDemStorage.revisionFlow.value > revBeforeSecondDelete)
    }

    private fun buildSyntheticPayloadWithExtraBytes(extraCount: Int): ByteArray {
        val baseSize = OfflineMapHeaderParserAndCatalogTest.buildSyntheticMapsforgeHeader().size
        val header = OfflineMapHeaderParserAndCatalogTest.buildSyntheticMapsforgeHeader(
            fileSizeBytes = (baseSize + extraCount).toLong()
        )
        return header + ByteArray(extraCount) { idx -> (idx % 251).toByte() }
    }

    private fun immediateVoidFuture(): ListenableFuture<Void> = object : ListenableFuture<Void> {
        override fun cancel(mayInterruptIfRunning: Boolean): Boolean = false
        override fun isCancelled(): Boolean = false
        override fun isDone(): Boolean = true
        override fun get(): Void? = null
        override fun get(timeout: Long, unit: TimeUnit): Void? = null
        override fun addListener(listener: Runnable, executor: Executor) {
            executor.execute(listener)
        }
    }

    @Tst("TST-MAP-087.2")
    @Test
    fun chunkedHttp200_omitsContentLength_succeedsDespiteCatalogEstimateMismatchAndRejectsEmpty_tstMap087_2() {
        val mapsDir = File(tempFolder.root, "maps_chunked_200").apply { mkdirs() }
        val payload = OfflineMapHeaderParserAndCatalogTest.buildSyntheticMapsforgeHeader(version = 5)
        val url = "https://download.mapsforge.org/maps/v5/europe/monaco.map"

        // 1. Chunked HTTP 200 (-1L Content-Length) succeeds even when payload.size != catalog expectedBytes
        val okOutcome = OfflineMapDownloadWorker.executeDownloadCoreWithRange(
            url = url,
            rawFileName = "monaco.map",
            expectedBytes = 250L * 1024L * 1024L,
            mapsDir = mapsDir,
            availableBytesProvider = { 1024L * 1024L * 1024L },
            streamOpener = {
                OfflineMapDownloadStream(
                    inputStream = ByteArrayInputStream(payload),
                    contentLengthBytes = -1L,
                    statusCode = 200,
                    totalLengthBytes = -1L,
                    etag = "\"chunked-v1\""
                )
            }
        )
        assertTrue("Chunked HTTP 200 without Content-Length MUST succeed, got $okOutcome", okOutcome is OfflineMapDownloadOutcome.Success)

        // 2. Interrupted chunked HTTP 200 persists authoritative totalBytes = -1L in .part.meta (NOT catalog estimate)
        val midStopDir = File(tempFolder.root, "maps_chunked_midstop").apply { mkdirs() }
        var chunks = 0
        val midStopOutcome = OfflineMapDownloadWorker.executeDownloadCoreWithRange(
            url = url,
            rawFileName = "monaco.map",
            expectedBytes = 250L * 1024L * 1024L,
            mapsDir = midStopDir,
            availableBytesProvider = { 1024L * 1024L * 1024L },
            streamOpener = {
                OfflineMapDownloadStream(
                    inputStream = ByteArrayInputStream(payload),
                    contentLengthBytes = -1L,
                    statusCode = 200,
                    totalLengthBytes = -1L,
                    etag = "\"chunked-v3\""
                )
            },
            onProgress = { _, _ -> chunks++ },
            isStopped = { chunks > 0 }
        )
        assertTrue(midStopOutcome is OfflineMapDownloadOutcome.Interrupted)
        val savedMeta = OfflineMapPartialDownloadStore.readMeta(
            OfflineMapPartialDownloadStore.metaFileFor(midStopDir, "monaco.map")
        )
        assertEquals("Chunked HTTP 200 .part.meta MUST persist -1L (not catalog estimate)", -1L, savedMeta?.totalBytes)

        // 3. Empty 0-byte chunked HTTP 200 payload is rejected as ERR_TRUNCATED_DOWNLOAD
        val emptyDir = File(tempFolder.root, "maps_chunked_empty").apply { mkdirs() }
        val emptyOutcome = OfflineMapDownloadWorker.executeDownloadCoreWithRange(
            url = url,
            rawFileName = "monaco.map",
            expectedBytes = 250L * 1024L * 1024L,
            mapsDir = emptyDir,
            availableBytesProvider = { 1024L * 1024L * 1024L },
            streamOpener = {
                OfflineMapDownloadStream(
                    inputStream = ByteArrayInputStream(ByteArray(0)),
                    contentLengthBytes = -1L,
                    statusCode = 200,
                    totalLengthBytes = -1L
                )
            }
        )
        assertTrue(emptyOutcome is OfflineMapDownloadOutcome.Failure)
        assertEquals(OfflineMapDownloadWorker.ERR_TRUNCATED_DOWNLOAD, (emptyOutcome as OfflineMapDownloadOutcome.Failure).errorCode)
    }

    @Tst("TST-MAP-087.3")
    @Test
    fun atomicReplaceFileInternal_preservesExistingTargetOnEnospcOrRenameFailure_tstMap087_3() {
        val dirA = File(tempFolder.root, "replace_src").apply { mkdirs() }
        val dirB = File(tempFolder.root, "replace_dst").apply { mkdirs() }
        val origBytes = byteArrayOf(1, 2, 3, 4, 5)
        val newBytes = byteArrayOf(9, 8, 7, 6)

        // 1. Cross-dir fallback copy throws IOException("ENOSPC") -> existing targetFile MUST stay untouched
        val crossSrc = File(dirA, "region.map.part").apply { writeBytes(newBytes) }
        val crossDst = File(dirB, "region.map").apply { writeBytes(origBytes) }
        val enospcOk = OfflineMapRepository.atomicReplaceFileInternal(
            sourcePartFile = crossSrc,
            targetFile = crossDst,
            renameOp = { _, _ -> false },
            copyOp = { _, staged ->
                staged.writeBytes(byteArrayOf(42))
                throw IOException("ENOSPC: No space left on device")
            }
        )
        assertFalse(enospcOk)
        assertArrayEquals("Existing valid targetFile MUST remain untouched on ENOSPC", origBytes, crossDst.readBytes())
        assertFalse("Temp .replacing file MUST be cleaned in finally", File(dirB, "region.map.replacing").exists())

        // 2. Same-dir .bak swap fails when moving candidate -> restores original targetFile cleanly
        val sameSrc = File(dirB, "same.map.part").apply { writeBytes(newBytes) }
        val sameDst = File(dirB, "same.map").apply { writeBytes(origBytes) }
        val swapFailOk = OfflineMapRepository.atomicReplaceFileInternal(
            sourcePartFile = sameSrc,
            targetFile = sameDst,
            renameOp = { src, dst ->
                if (src == sameSrc || src.name.endsWith(".replacing")) false else src.renameTo(dst)
            }
        )
        assertFalse(swapFailOk)
        assertArrayEquals("Original targetFile MUST be restored from .bak", origBytes, sameDst.readBytes())
        assertFalse(File(dirB, "same.map.bak").exists())
        assertFalse(File(dirB, "same.map.replacing").exists())

        // 3. Same-file guard returns true without deleting
        assertTrue(OfflineMapRepository.atomicReplaceFileInternal(sameDst, sameDst))
        assertArrayEquals(origBytes, sameDst.readBytes())
    }

    @Tst("TST-MAP-087.3")
    @Test
    fun downloadQueue_preservesPendingOnTransientNullStartAndInvokesCallbacksOutsideLock_tstMap087_3() {
        OfflineMapDownloadQueue.resetForTesting(context)
        val reqA = QueuedOfflineMapDownload("reg_a", "https://download.mapsforge.org/maps/v5/europe/a.map", "a.map", 10L, true, 100L)
        val reqB = QueuedOfflineMapDownload("reg_b", "https://download.mapsforge.org/maps/v5/europe/b.map", "b.map", 10L, true, 200L)
        val reqC = QueuedOfflineMapDownload("reg_c", "https://download.mapsforge.org/maps/v5/europe/c.map", "c.map", 10L, true, 300L)

        var lockHeldInStartNow = true
        val startA = OfflineMapDownloadQueue.enqueueOrQueue(context, reqA, nowMs = 100L) {
            lockHeldInStartNow = Thread.holdsLock(OfflineMapDownloadQueue)
            UUID.randomUUID().toString()
        }
        assertTrue(startA is OfflineMapDownloadQueue.EnqueueOutcome.Started)
        assertFalse("onStartNow MUST execute outside synchronized(OfflineMapDownloadQueue)", lockHeldInStartNow)
        assertTrue(OfflineMapDownloadQueue.enqueueOrQueue(context, reqB, nowMs = 200L) { "unused" } is OfflineMapDownloadQueue.EnqueueOutcome.Queued)
        assertTrue(OfflineMapDownloadQueue.enqueueOrQueue(context, reqC, nowMs = 300L) { "unused" } is OfflineMapDownloadQueue.EnqueueOutcome.Queued)

        // Complete A while onStartNext transiently returns null -> B and C MUST stay in pending (zero drops)
        var lockHeldInStartNext = true
        val activeWorkIdA = OfflineMapDownloadQueue.getSnapshot(context).active!!.workId
        val promotedNull = OfflineMapDownloadQueue.completeActiveAndPromoteNext(context, "reg_a", activeWorkIdA, nowMs = 400L) {
            lockHeldInStartNext = Thread.holdsLock(OfflineMapDownloadQueue)
            null
        }
        assertNull(promotedNull)
        assertFalse("onStartNext MUST execute outside synchronized(OfflineMapDownloadQueue)", lockHeldInStartNext)
        val afterNull = OfflineMapDownloadQueue.getSnapshot(context)
        assertNull(afterNull.active)
        assertEquals(listOf("reg_b", "reg_c"), afterNull.pending.map { it.regionId })

        // Reconcile recovers idle-with-pending queue and promotes reg_b while preserving reg_c
        val recoveredWorkIdB = UUID.randomUUID().toString()
        val reconciled = OfflineMapDownloadQueue.reconcileWithWorkInfos(context, emptyList(), nowMs = 500L) { next ->
            assertFalse(Thread.holdsLock(OfflineMapDownloadQueue))
            assertEquals("reg_b", next.regionId)
            recoveredWorkIdB
        }
        assertTrue(reconciled)
        val afterRecover = OfflineMapDownloadQueue.getSnapshot(context)
        assertEquals("reg_b", afterRecover.active?.regionId)
        assertEquals(recoveredWorkIdB, afterRecover.active?.workId)
        assertEquals(listOf("reg_c"), afterRecover.pending.map { it.regionId })

        // Concurrent cancel during unlocked start invokes onCancelOrphan outside lock
        OfflineMapDownloadQueue.resetForTesting(context)
        var orphanWorkId: String? = null
        var lockHeldInOrphan = true
        val cancelledDuringStart = OfflineMapDownloadQueue.enqueueOrQueue(
            context = context,
            request = reqA,
            nowMs = 600L,
            onCancelOrphan = { orphan ->
                lockHeldInOrphan = Thread.holdsLock(OfflineMapDownloadQueue)
                orphanWorkId = orphan.workId
            }
        ) {
            OfflineMapDownloadQueue.cancelRegion(context, "reg_a", nowMs = 601L) { null }
            "orphan-work-123"
        }
        assertTrue(cancelledDuringStart is OfflineMapDownloadQueue.EnqueueOutcome.Failed)
        assertEquals("orphan-work-123", orphanWorkId)
        assertFalse("onCancelOrphan MUST execute outside synchronized(OfflineMapDownloadQueue)", lockHeldInOrphan)
        assertNull(OfflineMapDownloadQueue.getSnapshot(context).active)
    }

    @Tst("TST-MAP-087.4", "TST-MAP-087.5")
    @Test
    fun downloadWorker_redirectAllowlistAndCancellationErrorPropagation_tstMap087_4_and_5() {
        assertTrue(OfflineMapDownloadWorker.sharedHttpClient.followRedirects)
        assertFalse(OfflineMapDownloadWorker.sharedHttpClient.followSslRedirects)
        assertTrue(OfflineMapDownloadWorker.sharedHttpClient.networkInterceptors.isNotEmpty())

        val evil416Hop = Response.Builder()
            .request(Request.Builder().url("https://evil.example/bayern.map").build())
            .protocol(Protocol.HTTP_1_1)
            .code(416)
            .message("Range Not Satisfiable")
            .priorResponse(
                Response.Builder()
                    .request(Request.Builder().url("https://download.mapsforge.org/maps/v5/europe/germany/bayern.map").build())
                    .protocol(Protocol.HTTP_1_1)
                    .code(302)
                    .message("Found")
                    .build()
            )
            .build()
        assertFalse(
            OfflineMapDirectoryBrowser.isAllRedirectHopsTrusted(evil416Hop) {
                OfflineMapCatalog.isTrustedMapRedirectUrl(it.scheme, it.host)
            }
        )

        // CancellationException propagates (cleaning partials when explicitly cancelled during stream)
        val mapsDir = File(tempFolder.root, "maps_cancel_prop").apply { mkdirs() }
        val url = "https://download.mapsforge.org/maps/v5/europe/monaco.map"
        val partFile = OfflineMapPartialDownloadStore.partFileFor(mapsDir, "monaco.map").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val metaFile = OfflineMapPartialDownloadStore.metaFileFor(mapsDir, "monaco.map")
        OfflineMapPartialDownloadStore.writeMeta(metaFile, OfflineMapPartialMeta(url, "\"e1\"", null, 100L))
        var explicitCancelActive = false
        var ceCaught = false
        try {
            OfflineMapDownloadWorker.executeDownloadCoreWithRange(
                url = url,
                rawFileName = "monaco.map",
                expectedBytes = 100L,
                mapsDir = mapsDir,
                availableBytesProvider = { 512L * 1024L * 1024L },
                streamOpener = {
                    explicitCancelActive = true
                    throw CancellationException("Coroutine cancelled")
                },
                isExplicitlyCancelled = { explicitCancelActive }
            )
        } catch (_: CancellationException) {
            ceCaught = true
        }
        assertTrue("CancellationException MUST be rethrown", ceCaught)
        assertFalse("Explicit cancel MUST clean partial artifacts before rethrowing", partFile.exists())

        // Non-explicit CancellationException propagates while preserving partial artifacts for retry
        partFile.writeBytes(byteArrayOf(4, 5, 6))
        OfflineMapPartialDownloadStore.writeMeta(metaFile, OfflineMapPartialMeta(url, "\"e2\"", null, 100L))
        var nonExplicitCeCaught = false
        try {
            OfflineMapDownloadWorker.executeDownloadCoreWithRange(
                url = url,
                rawFileName = "monaco.map",
                expectedBytes = 100L,
                mapsDir = mapsDir,
                availableBytesProvider = { 512L * 1024L * 1024L },
                streamOpener = { throw CancellationException("Preempted") },
                isExplicitlyCancelled = { false }
            )
        } catch (_: CancellationException) {
            nonExplicitCeCaught = true
        }
        assertTrue("Non-explicit CancellationException MUST also be rethrown", nonExplicitCeCaught)
        assertTrue("Non-explicit cancellation MUST preserve partial archive for retry", partFile.exists())

        // Fatal JVM Error propagates instead of being swallowed
        var errCaught = false
        try {
            OfflineMapDownloadWorker.executeDownloadCoreWithRange(
                url = url,
                rawFileName = "monaco.map",
                expectedBytes = 100L,
                mapsDir = mapsDir,
                availableBytesProvider = { 512L * 1024L * 1024L },
                streamOpener = { throw AssertionError("Simulated fatal JVM Error") }
            )
        } catch (_: AssertionError) {
            errCaught = true
        }
        assertTrue("JVM Error MUST NOT be swallowed", errCaught)
    }

    @Tst("TST-MAP-087.3")
    @Test
    fun downloadQueue_concurrentEnqueueAndPendingCancelDuringPromotionPreservesPromotedItemOnDisk_tstMap087_3() {
        OfflineMapDownloadQueue.resetForTesting(context)
        val itemA = QueuedOfflineMapDownload("reg_a", "https://download.mapsforge.org/maps/v5/a.map", "a.map", 10L, true, 100L)
        val itemB = QueuedOfflineMapDownload("reg_b", "https://download.mapsforge.org/maps/v5/b.map", "b.map", 20L, true, 200L)
        val itemC = QueuedOfflineMapDownload("reg_c", "https://download.mapsforge.org/maps/v5/c.map", "c.map", 30L, true, 300L)
        val itemD = QueuedOfflineMapDownload("reg_d", "https://download.mapsforge.org/maps/v5/d.map", "d.map", 40L, true, 400L)

        OfflineMapDownloadQueue.enqueueOrQueue(context, itemA, nowMs = 100L) { "wA" }
        OfflineMapDownloadQueue.enqueueOrQueue(context, itemB, nowMs = 200L) { "unused" }
        OfflineMapDownloadQueue.enqueueOrQueue(context, itemC, nowMs = 300L) { "unused" }

        // While reg_b promotion is in Phase 2 (unlocked onStartNext), concurrently enqueue reg_d and cancel reg_c
        var diskAfterEnqueue: String? = null
        var diskAfterPendingCancel: String? = null
        val prefs = context.getSharedPreferences(OfflineMapDownloadQueue.PREFS_NAME, Context.MODE_PRIVATE)
        val promoted = OfflineMapDownloadQueue.completeActiveAndPromoteNext(
            context = context,
            regionId = "reg_a",
            workId = "wA",
            nowMs = 500L
        ) { candidate ->
            assertEquals("reg_b", candidate.regionId)
            val enqOutcome = OfflineMapDownloadQueue.enqueueOrQueue(context, itemD, nowMs = 510L) { "unexpected" }
            assertTrue("Concurrent enqueue during Phase-2 promotion must queue reg_d", enqOutcome is OfflineMapDownloadQueue.EnqueueOutcome.Queued)
            diskAfterEnqueue = prefs.getString("queue_state_json", null)

            val cancelOutcome = OfflineMapDownloadQueue.cancelRegion(context, "reg_c", nowMs = 520L) { "unexpected" }
            assertTrue("Concurrent cancel of other pending item must remove reg_c", cancelOutcome is OfflineMapDownloadQueue.CancelOutcome.RemovedPending)
            diskAfterPendingCancel = prefs.getString("queue_state_json", null)
            // Simulate process death before Phase-2 commit by returning null here and restoring snapshot from disk below
            null
        }
        assertNull("Returning null from onStartNext must not commit active", promoted)
        assertNotNull("Disk JSON after concurrent enqueue must exist", diskAfterEnqueue)
        assertNotNull("Disk JSON after concurrent pending cancel must exist", diskAfterPendingCancel)

        // Verify disk JSON during the in-flight window NEVER stored blank-workId active and kept reg_b at head of pending
        val enqueueRoot = org.json.JSONObject(diskAfterEnqueue!!)
        assertNull("Disk must NOT persist uncommitted blank-workId active after concurrent enqueue", enqueueRoot.optJSONObject("active"))
        val enqueuePendingIds = (0 until enqueueRoot.getJSONArray("pending").length())
            .map { enqueueRoot.getJSONArray("pending").getJSONObject(it).getString("regionId") }
        assertEquals(listOf("reg_b", "reg_c", "reg_d"), enqueuePendingIds)

        val cancelRoot = org.json.JSONObject(diskAfterPendingCancel!!)
        assertNull("Disk must NOT persist uncommitted blank-workId active after concurrent pending cancel", cancelRoot.optJSONObject("active"))
        val cancelPendingIds = (0 until cancelRoot.getJSONArray("pending").length())
            .map { cancelRoot.getJSONArray("pending").getJSONObject(it).getString("regionId") }
        assertEquals(listOf("reg_b", "reg_d"), cancelPendingIds)

        // Simulate abrupt process death right at diskAfterPendingCancel (re-write exact in-flight disk JSON & reset memory only)
        prefs.edit().putString("queue_state_json", diskAfterPendingCancel).commit()
        OfflineMapDownloadQueue.resetForTesting(context = null)

        val rehydrated = OfflineMapDownloadQueue.getSnapshot(context)
        assertNull("Rehydrated snapshot after mid-IPC crash must have active == null", rehydrated.active)
        assertEquals(listOf("reg_b", "reg_d"), rehydrated.pending.map { it.regionId })

        val healedItems = mutableListOf<String>()
        val startedItems = mutableListOf<String>()
        assertTrue(
            "reconcileWithWorkInfos must promote surviving reg_b from head of pending",
            OfflineMapDownloadQueue.reconcileWithWorkInfos(
                context = context,
                workInfos = emptyList(),
                nowMs = 600L,
                onHealedActive = { healedItems += it.regionId },
                onStartNext = {
                    startedItems += it.regionId
                    "wB_recovered"
                }
            )
        )
        assertTrue("onHealedActive MUST NOT fire (must not drop reg_b or delete its .part)", healedItems.isEmpty())
        assertEquals(listOf("reg_b"), startedItems)
        assertEquals("reg_b", OfflineMapDownloadQueue.getSnapshot(context).active?.regionId)
        assertEquals("wB_recovered", OfflineMapDownloadQueue.getSnapshot(context).active?.workId)
        assertEquals(listOf("reg_d"), OfflineMapDownloadQueue.getSnapshot(context).pending.map { it.regionId })
    }

    private fun createTestWorker(
        region: OfflineMapRegion,
        workId: UUID,
        runAttemptCount: Int = 0
    ): OfflineMapDownloadWorker {
        val input = Data.Builder()
            .putString(OfflineMapDownloadWorker.KEY_REGION_ID, region.id)
            .putString(OfflineMapDownloadWorker.KEY_REGION_NAME, region.displayName)
            .putString(OfflineMapDownloadWorker.KEY_DOWNLOAD_URL, region.downloadUrl)
            .putString(OfflineMapDownloadWorker.KEY_FILE_NAME, region.fileName)
            .putLong(OfflineMapDownloadWorker.KEY_EXPECTED_BYTES, 128L)
            .build()
        val params = mockk<WorkerParameters>(relaxed = true) {
            every { id } returns workId
            every { inputData } returns input
            every { this@mockk.runAttemptCount } returns runAttemptCount
            every { foregroundUpdater } returns ForegroundUpdater { _, _, _ -> immediateVoidFuture() }
            every { progressUpdater } returns ProgressUpdater { _, _, _ -> immediateVoidFuture() }
        }
        return OfflineMapDownloadWorker(context, params)
    }
}
