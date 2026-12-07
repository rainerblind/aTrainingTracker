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
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.test.core.app.ApplicationProvider
import androidx.work.Data
import androidx.work.ForegroundUpdater
import androidx.work.ListenableWorker
import androidx.work.ProgressUpdater
import androidx.work.WorkInfo
import androidx.work.WorkerParameters
import com.atrainingtracker.trainingtracker.elevation.DemGeoBounds
import com.atrainingtracker.trainingtracker.elevation.DemTileStreamInstallStatus
import com.atrainingtracker.trainingtracker.elevation.HgtDemReader
import com.atrainingtracker.trainingtracker.elevation.OfflineDemStorage
import com.atrainingtracker.trainingtracker.elevation.OfflineDemTilePlanner
import com.atrainingtracker.trainingtracker.testing.Tst
import com.google.common.util.concurrent.Futures
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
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
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowStatFs
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.UUID
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.GZIPOutputStream

/**
 * Comprehensive verification suite for AWS Open Data / Mapzen Skadi SRTM1 `.hgt.gz` tile planning,
 * streaming decompression & atomic installation, 404 ocean-tile tolerance, cancellation/headroom
 * guards, WorkManager execution, and immediate `OfflineMapTileProviderManager` cache invalidation
 * (`REQ-MAP-081.3`, `REQ-MAP-081.6`, `TST-MAP-081.3`, `TST-MAP-081.6`, `ATT-10047`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OfflineDemDownloaderTest {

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
        OfflineOsmPreviewTileCache.resetForTesting()
        OfflineDemDownloadWorker.resetForTesting()
        OfflineMapStorage.getMapsDirectory(context, createIfMissing = false)?.deleteRecursively()
        OfflineDemStorage.getDemDirectory(context, createIfMissing = false)?.deleteRecursively()
        OfflineDemStorage.notifyDemStorageChanged()
    }

    @After
    fun tearDown() {
        ShadowStatFs.reset()
        OfflineDemDownloadWorker.resetForTesting()
        OfflineMapPreferences.resetForTesting()
        OfflineMapTileProviderManager.resetForTesting()
        OfflineOsmPreviewTileCache.resetForTesting()
        OfflineMapStorage.getMapsDirectory(context, createIfMissing = false)?.deleteRecursively()
        OfflineDemStorage.getDemDirectory(context, createIfMissing = false)?.deleteRecursively()
        OfflineDemStorage.notifyDemStorageChanged()
    }

    @Tst("TST-MAP-081.6")
    @Test
    fun tilePlanner_derivesExact1x1TileGridsAcrossHemispheresBoundariesAndCap() {
        // 1. Baden-Wuerttemberg bounding box -> exact 3 x 4 = 12 tiles
        val bawu = DemGeoBounds(minLat = 47.27, minLon = 7.51, maxLat = 49.79, maxLon = 10.49)
        val bawuTiles = OfflineDemTilePlanner.tilesForBounds(bawu)
        assertEquals(12, bawuTiles.size)
        assertTrue("N47E007" in bawuTiles)
        assertTrue("N48E009" in bawuTiles)
        assertTrue("N49E010" in bawuTiles)
        assertFalse("N50E009" in bawuTiles)

        // 2. Exact integer degree boundary [48.0, 49.0] x [9.0, 10.0] -> strictly 1 tile N48E009
        val exactTile = OfflineDemTilePlanner.tilesForBounds(DemGeoBounds(48.0, 9.0, 49.0, 10.0))
        assertEquals(listOf("N48E009"), exactTile)

        // 3. Degenerate point box [48.0, 48.0] x [9.0, 9.0] -> strictly 1 tile N48E009
        assertEquals(listOf("N48E009"), OfflineDemTilePlanner.tilesForBounds(DemGeoBounds(48.0, 9.0, 48.0, 9.0)))

        // 4. Southern & Western hemisphere (Ecuador / Andes)
        val southWest = OfflineDemTilePlanner.tilesForBounds(DemGeoBounds(-1.5, -79.4, -0.2, -78.1))
        assertEquals(listOf("S01W079", "S01W080", "S02W079", "S02W080"), southWest)

        // 5. Equator & Prime Meridian straddle
        val origin = OfflineDemTilePlanner.tilesForBounds(DemGeoBounds(-0.5, -0.5, 0.5, 0.5))
        assertEquals(listOf("N00E000", "N00W001", "S01E000", "S01W001"), origin)

        // 6. Oversized continent bounding box is strictly capped at MAX_TILES_PER_BATCH (64)
        val hugeBox = DemGeoBounds(-60.0, -120.0, 60.0, 120.0)
        val cappedPlan = OfflineDemTilePlanner.planMissingTiles(listOf(hugeBox), emptySet())
        assertEquals(OfflineDemTilePlanner.MAX_TILES_PER_BATCH, cappedPlan.tileIds.size)
        assertTrue("Huge continent box must report capped = true", cappedPlan.capped)

        // 7. Installed and known-404 ocean tiles are excluded from planMissingTiles
        val filteredPlan = OfflineDemTilePlanner.planMissingTiles(
            boundsList = listOf(bawu),
            installedFileNames = setOf("n48e009.hgt", "N47E007.hgt"),
            unavailableTileIds = setOf("N49E010")
        )
        assertEquals(9, filteredPlan.tileIds.size)
        assertFalse(filteredPlan.capped)
        assertFalse("N48E009" in filteredPlan.tileIds)
        assertFalse("N47E007" in filteredPlan.tileIds)
        assertFalse("N49E010" in filteredPlan.tileIds)
    }

    @Tst("TST-MAP-081.6")
    @Test
    fun tilePlanner_constructsAndStrictlyValidatesTrustedSkadiHttpsUrls() {
        assertEquals(
            "https://elevation-tiles-prod.s3.amazonaws.com/skadi/N48/N48E009.hgt.gz",
            OfflineDemTilePlanner.skadiUrlForTile("n48e009.hgt")
        )
        assertEquals(
            "https://elevation-tiles-prod.s3.amazonaws.com/skadi/S01/S01W079.hgt.gz",
            OfflineDemTilePlanner.skadiUrlForTile("S01W079")
        )
        assertNull(OfflineDemTilePlanner.skadiUrlForTile("../N48E009"))
        assertNull(OfflineDemTilePlanner.skadiUrlForTile("N95E009"))

        assertTrue(
            OfflineDemTilePlanner.isTrustedSkadiUrl(
                "https://elevation-tiles-prod.s3.amazonaws.com/skadi/N48/N48E009.hgt.gz"
            )
        )
        assertFalse(
            "HTTP must be rejected",
            OfflineDemTilePlanner.isTrustedSkadiUrl(
                "http://elevation-tiles-prod.s3.amazonaws.com/skadi/N48/N48E009.hgt.gz"
            )
        )
        assertFalse(
            "Untrusted host must be rejected",
            OfflineDemTilePlanner.isTrustedSkadiUrl("https://evil.example.com/skadi/N48/N48E009.hgt.gz")
        )
        assertFalse(
            "Mismatched latitude band must be rejected",
            OfflineDemTilePlanner.isTrustedSkadiUrl(
                "https://elevation-tiles-prod.s3.amazonaws.com/skadi/N47/N48E009.hgt.gz"
            )
        )
        assertFalse(
            "Query parameters must be rejected",
            OfflineDemTilePlanner.isTrustedSkadiUrl(
                "https://elevation-tiles-prod.s3.amazonaws.com/skadi/N48/N48E009.hgt.gz?foo=bar"
            )
        )
    }

    @Tst("TST-MAP-081.6")
    @Test
    fun batchCore_decompressesGzipAtomicallySkipsInstalledToleratesOcean404AndEnforcesGuards() {
        val demDir = tempFolder.newFolder("dem_batch")
        // Pre-install N48E008.hgt so it must be skipped with 0 network calls
        File(demDir, "N48E008.hgt").writeBytes(buildConstantSrtm3Bytes(elevationMeters = 450))
        val gzipPayload = gzipBytes(buildConstantSrtm3Bytes(elevationMeters = 812))

        val requestedUrls = mutableListOf<String>()
        val progressEvents = mutableListOf<Triple<Int, Int, String>>()
        val storageChangedCalls = AtomicInteger(0)

        val outcome = OfflineDemDownloadWorker.executeBatchCore(
            tileIds = listOf("N48E008", "N48E009", "N43E006"),
            demDir = demDir,
            availableBytesProvider = { 500L * 1024L * 1024L },
            streamOpener = { url ->
                requestedUrls.add(url)
                when {
                    url.endsWith("/N48/N48E009.hgt.gz") -> DemTileStreamResponse.Ok(ByteArrayInputStream(gzipPayload))
                    url.endsWith("/N43/N43E006.hgt.gz") -> DemTileStreamResponse.NotFound
                    else -> error("Unexpected URL requested: $url")
                }
            },
            onProgress = { c, t, tile -> progressEvents.add(Triple(c, t, tile)) },
            onStorageChanged = { storageChangedCalls.incrementAndGet() }
        )

        assertEquals(DemBatchOutcomeStatus.SUCCESS, outcome.status)
        assertEquals(1, outcome.downloadedCount)
        assertEquals(1, outcome.alreadyInstalledCount)
        assertEquals(1, outcome.oceanSkippedCount)
        assertEquals(setOf("N43E006"), outcome.newlyDiscoveredOceanTileIds)
        assertEquals(1, storageChangedCalls.get())
        assertEquals(
            listOf(
                "https://elevation-tiles-prod.s3.amazonaws.com/skadi/N48/N48E009.hgt.gz",
                "https://elevation-tiles-prod.s3.amazonaws.com/skadi/N43/N43E006.hgt.gz"
            ),
            requestedUrls
        )
        assertTrue("Progress callback must emit during batch", progressEvents.isNotEmpty())

        // Verify decompressed tile is readable via HgtDemReader and zero .tmp residue remains
        val installed = File(demDir, "N48E009.hgt")
        assertTrue(installed.isFile)
        assertEquals(HgtDemReader.SRTM3_FILE_SIZE_BYTES, installed.length())
        assertEquals(812.0, HgtDemReader.readElevationFromFile(installed, 48.5, 9.5)!!, 0.01)
        assertTrue("No .tmp files may remain", demDir.listFiles().orEmpty().none { it.name.endsWith(".tmp") })

        // Verify corrupt/truncated GZIP payload is rejected without leaving partial files
        val corruptStatus = OfflineDemStorage.importGzipOrRawHgtStream(
            demDir = demDir,
            canonicalFileName = "N47E011.hgt",
            inputStream = ByteArrayInputStream(gzipBytes(ByteArray(1234))),
            availableBytesProvider = { 500L * 1024L * 1024L },
            notifyStorage = false
        )
        assertEquals(DemTileStreamInstallStatus.INVALID, corruptStatus)
        assertFalse(File(demDir, "N47E011.hgt").exists())
        assertTrue(demDir.listFiles().orEmpty().none { it.name.endsWith(".tmp") })

        // Verify low storage aborts cleanly with ERR_INSUFFICIENT_SPACE
        val lowSpaceOutcome = OfflineDemDownloadWorker.executeBatchCore(
            tileIds = listOf("N47E011"),
            demDir = demDir,
            availableBytesProvider = { 40L * 1024L * 1024L },
            streamOpener = { error("Must not open HTTP stream when storage is low") }
        )
        assertEquals(DemBatchOutcomeStatus.FAILURE, lowSpaceOutcome.status)
        assertEquals(OfflineDemDownloadWorker.ERR_INSUFFICIENT_SPACE, lowSpaceOutcome.errorCode)

        // Verify transient HTTP 503 & IOException yield retriable INTERRUPTED
        val http503 = OfflineDemDownloadWorker.executeBatchCore(
            tileIds = listOf("N47E011"),
            demDir = demDir,
            availableBytesProvider = { 500L * 1024L * 1024L },
            streamOpener = { DemTileStreamResponse.HttpError(503) }
        )
        assertEquals(DemBatchOutcomeStatus.INTERRUPTED, http503.status)
        assertTrue(http503.retriable)

        val ioErr = OfflineDemDownloadWorker.executeBatchCore(
            tileIds = listOf("N47E011"),
            demDir = demDir,
            availableBytesProvider = { 500L * 1024L * 1024L },
            streamOpener = { throw IOException("Socket timeout") }
        )
        assertEquals(DemBatchOutcomeStatus.INTERRUPTED, ioErr.status)
        assertTrue(ioErr.retriable)
    }

    @Tst("TST-MAP-081.6")
    @Test
    fun batchCore_midBatchCancellationPreservesDownloadedTilesCleansTmpAndTriggersCacheInvalidation() {
        val demDir = tempFolder.newFolder("dem_cancel")
        val gzipPayload = gzipBytes(buildConstantSrtm3Bytes(elevationMeters = 620))
        val cancelFlag = AtomicBoolean(false)
        val storageInvalidations = AtomicInteger(0)

        val outcome = OfflineDemDownloadWorker.executeBatchCore(
            tileIds = listOf("N48E009", "N48E010"),
            demDir = demDir,
            availableBytesProvider = { 500L * 1024L * 1024L },
            streamOpener = { url ->
                if (url.endsWith("/N48/N48E009.hgt.gz")) {
                    cancelFlag.set(true) // cancel right after first tile starts/finishes
                    DemTileStreamResponse.Ok(ByteArrayInputStream(gzipPayload))
                } else {
                    error("Second tile must not open after cancel")
                }
            },
            isCancelled = { cancelFlag.get() },
            onStorageChanged = { storageInvalidations.incrementAndGet() }
        )

        // Cancel set before stream finished -> first tile aborted cleanly, zero .tmp residue
        assertEquals(DemBatchOutcomeStatus.CANCELLED, outcome.status)
        assertEquals(0, outcome.downloadedCount)
        assertFalse(File(demDir, "N48E009.hgt").exists())
        assertTrue(demDir.listFiles().orEmpty().none { it.name.endsWith(".tmp") })

        // Now cancel AFTER first tile finishes, BEFORE second tile starts -> first tile kept & cache invalidated!
        cancelFlag.set(false)
        val outcomeAfterFirst = OfflineDemDownloadWorker.executeBatchCore(
            tileIds = listOf("N48E009", "N48E010"),
            demDir = demDir,
            availableBytesProvider = { 500L * 1024L * 1024L },
            streamOpener = { url ->
                if (url.endsWith("/N48/N48E009.hgt.gz")) {
                    DemTileStreamResponse.Ok(ByteArrayInputStream(gzipPayload))
                } else {
                    error("Second tile must not open")
                }
            },
            onProgress = { completed, _, _ -> if (completed >= 1) cancelFlag.set(true) },
            isCancelled = { cancelFlag.get() },
            onStorageChanged = { storageInvalidations.incrementAndGet() }
        )
        assertEquals(DemBatchOutcomeStatus.CANCELLED, outcomeAfterFirst.status)
        assertEquals(1, outcomeAfterFirst.downloadedCount)
        assertTrue(File(demDir, "N48E009.hgt").isFile)
        assertEquals(1, storageInvalidations.get())
    }

    @Tst("TST-MAP-081.3", "TST-MAP-081.6")
    @Test
    fun workerDoWork_installsTilesPersistsOcean404AndInvalidatesTileProviderAndPreviewCache() = runBlocking {
        // Install synthetic .map file + mount test provider with warmed PNG LRU & preview cache
        val mapsDir = OfflineMapStorage.getMapsDirectory(context, createIfMissing = true)!!
        File(mapsDir, "alps.map").writeBytes(OfflineMapHeaderParserAndCatalogTest.buildSyntheticMapsforgeHeader())

        val receivedHillsConfigs = mutableListOf<OfflineHillshadingConfig?>()
        val provider = MapsforgeOfflineTileProvider(
            isMutedTheme = false,
            engineFactory = { _, _, _, _ -> null },
            resourceCacheClearer = {},
            hillsEngineFactory = { files, _, _, _, hills ->
                if (files.isEmpty()) null else {
                    receivedHillsConfigs.add(hills)
                    object : OfflineVectorTileEngine {
                        override val loadedMapCount: Int = files.size
                        override fun supportsTile(x: Int, y: Int, zoom: Int): Boolean = true
                        override fun renderTilePng(x: Int, y: Int, zoom: Int): ByteArray = solidTilePng()
                        override fun close() = Unit
                    }
                }
            }
        )
        OfflineMapTileProviderManager.resetForTesting(customProvider = provider)
        assertTrue(OfflineMapTileProviderManager.syncRenderTheme(context, isDark = false, sdkInt = 0))
        assertNull("Before DEM download, hillsConfig must be null", receivedHillsConfigs.last())
        val tile = provider.getTile(10, 10, 12)
        assertNotNull(OfflineOsmPreviewTileCache.decodeAndPut(provider, provider.revision, false, 10, 10, 12, tile.data!!))
        assertEquals(1, provider.cacheEntryCount())
        assertEquals(1, OfflineOsmPreviewTileCache.entryCount())
        val revBefore = provider.revision
        val demRevBefore = OfflineDemStorage.revisionFlow.value

        // Execute real OfflineDemDownloadWorker.doWork() with 1 valid GZIP tile + 1 ocean 404 tile
        val demDir = OfflineDemStorage.getDemDirectory(context, createIfMissing = true)!!
        ShadowStatFs.registerStats(demDir.absolutePath, 1_000_000, 500_000, 500_000)
        val gzipPayload = gzipBytes(buildConstantSrtm3Bytes(elevationMeters = 1024))
        OfflineDemDownloadWorker.streamOpenerOverrideForTesting = { url ->
            when {
                url.endsWith("/N48/N48E009.hgt.gz") -> DemTileStreamResponse.Ok(ByteArrayInputStream(gzipPayload))
                url.endsWith("/N42/N42E005.hgt.gz") -> DemTileStreamResponse.NotFound
                else -> error("Unexpected URL: $url")
            }
        }
        val worker = createTestDemWorker(arrayOf("N48E009", "N42E005"))
        val result = worker.doWork()

        assertTrue("Expected Result.Success, got $result", result is ListenableWorker.Result.Success)
        val out = (result as ListenableWorker.Result.Success).outputData
        assertEquals(1, out.getInt(OfflineDemDownloadWorker.KEY_DOWNLOADED_TILES, -1))
        assertEquals(1, out.getInt(OfflineDemDownloadWorker.KEY_OCEAN_TILES, -1))

        // Verify tile installed, ocean 404 persisted, DEM revision bumped, AND provider/preview caches invalidated!
        assertNotNull(OfflineDemStorage.findTileFile(context, "N48E009.hgt"))
        assertTrue("Ocean 404 tile must persist in OfflineMapPreferences", "N42E005" in OfflineMapPreferences.getUnavailableDemTiles(context))
        assertTrue("DEM revisionFlow must increment", OfflineDemStorage.revisionFlow.value > demRevBefore)
        assertNotNull("TileProviderManager must activate hillshading immediately after DEM download", receivedHillsConfigs.last())
        assertTrue("Provider revision must bump for TileOverlay.clearTileCache()", provider.revision > revBefore)
        assertEquals("PNG LRU must be evicted immediately", 0, provider.cacheEntryCount())
        assertEquals("Preview tile cache must be evicted immediately", 0, OfflineOsmPreviewTileCache.entryCount())

        // Verify clearing unavailable ocean tiles works cleanly
        OfflineMapPreferences.clearUnavailableDemTiles(context)
        assertTrue(OfflineMapPreferences.getUnavailableDemTiles(context).isEmpty())
    }

    @Tst("TST-MAP-081.6")
    @Test
    fun demDownloadWorker_nonFgsProgressNotificationAndFinallyCancel_tstMap081_6() = runBlocking {
        val workerMethods = OfflineDemDownloadWorker::class.java.declaredMethods.map { it.name }.toSet()
        assertFalse("OfflineDemDownloadWorker must NOT override getForegroundInfo()", "getForegroundInfo" in workerMethods)
        assertFalse("OfflineDemDownloadWorker must NOT declare trySetForeground()", "trySetForeground" in workerMethods)
        val companionMethods = OfflineDemDownloadWorker.Companion::class.java.declaredMethods.map { it.name }.toSet()
        assertFalse("OfflineDemDownloadWorker must NOT declare createForegroundInfo()", "createForegroundInfo" in companionMethods)

        assertFalse(
            "sdkInt == 0 plain-JVM guard must skip NotificationManagerCompat",
            OfflineDemDownloadWorker.notifyProgressUpdate(context, 1, 2, sdkInt = 0)
        )
        assertTrue(
            "Pre-API-33 DEM progress notification must post cleanly without FGS",
            OfflineDemDownloadWorker.notifyProgressUpdate(context, 1, 2, sdkInt = 28)
        )
        val notifManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        assertNotNull(
            "Posted DEM notification 8051 must be active prior to doWork() cleanup",
            org.robolectric.Shadows.shadowOf(notifManager).getNotification(OfflineDemDownloadWorker.NOTIFICATION_ID_OFFLINE_DEM_DOWNLOAD)
        )

        val worker = createTestDemWorker(emptyArray())
        worker.doWork()
        assertNull(
            "OfflineDemDownloadWorker doWork() finally block MUST cancel notification 8051",
            org.robolectric.Shadows.shadowOf(notifManager).getNotification(OfflineDemDownloadWorker.NOTIFICATION_ID_OFFLINE_DEM_DOWNLOAD)
        )
    }

    @Tst("TST-MAP-081.6")
    @Test
    fun parseWorkInfos_mapsRunningProgressAndTerminalStatesAccurately() {
        val runningId = UUID.randomUUID()
        val runningInfo = WorkInfo(
            id = runningId,
            state = WorkInfo.State.RUNNING,
            tags = setOf(OfflineDemDownloadWorker.TAG_OFFLINE_DEM_DOWNLOAD),
            outputData = Data.EMPTY,
            progress = Data.Builder()
                .putInt(OfflineDemDownloadWorker.KEY_COMPLETED_TILES, 4)
                .putInt(OfflineDemDownloadWorker.KEY_TOTAL_TILES, 10)
                .putString(OfflineDemDownloadWorker.KEY_CURRENT_TILE, "N48E009")
                .build(),
            runAttemptCount = 0,
            generation = 0
        )
        val parsedRunning = OfflineDemDownloadWorker.parseWorkInfos(listOf(runningInfo))
        assertEquals(OfflineDemDownloadStatus.RUNNING, parsedRunning.status)
        assertTrue(parsedRunning.isActive)
        assertEquals(4, parsedRunning.completedTiles)
        assertEquals(10, parsedRunning.totalTiles)
        assertEquals(0.4f, parsedRunning.progressFraction, 1e-4f)
        assertEquals("N48E009", parsedRunning.currentTileId)

        val cancelledInfo = WorkInfo(
            id = UUID.randomUUID(),
            state = WorkInfo.State.FAILED,
            tags = setOf(OfflineDemDownloadWorker.TAG_OFFLINE_DEM_DOWNLOAD),
            outputData = Data.Builder()
                .putString(OfflineDemDownloadWorker.KEY_ERROR_CODE, OfflineDemDownloadWorker.ERR_CANCELLED)
                .build(),
            progress = Data.EMPTY,
            runAttemptCount = 0,
            generation = 0
        )
        val parsedCancelled = OfflineDemDownloadWorker.parseWorkInfos(listOf(cancelledInfo))
        assertEquals(OfflineDemDownloadStatus.CANCELLED, parsedCancelled.status)
        assertFalse(parsedCancelled.isActive)
        assertNull(parsedCancelled.errorCode)
    }

    @Tst("TST-MAP-081.6")
    @Test
    fun batchCore_midStreamIoExceptionReturnsRetriableInterruptedWhileCorruptGzipFailsAsInvalid() = runBlocking {
        val demDir = tempFolder.newFolder("dem_midstream_io")
        val validGzip = gzipBytes(buildConstantSrtm3Bytes(elevationMeters = 512))

        fun midStreamFailingStream(prefix: ByteArray): InputStream = object : InputStream() {
            private var offset = 0
            override fun read(): Int {
                if (offset < prefix.size) return prefix[offset++].toInt() and 0xFF
                throw IOException("Connection reset mid-stream")
            }

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (offset < prefix.size) {
                    val count = minOf(len, prefix.size - offset)
                    System.arraycopy(prefix, offset, b, off, count)
                    offset += count
                    return count
                }
                throw IOException("Connection reset mid-stream")
            }
        }

        // 1. Mid-stream network IOException inside GZIP stream -> retriable INTERRUPTED (not INVALID)
        val halfGzip = validGzip.copyOf(validGzip.size / 2)
        val midStreamOutcome = OfflineDemDownloadWorker.executeBatchCore(
            tileIds = listOf("N48E009"),
            demDir = demDir,
            availableBytesProvider = { 500L * 1024L * 1024L },
            streamOpener = { DemTileStreamResponse.Ok(midStreamFailingStream(halfGzip)) }
        )
        assertEquals(DemBatchOutcomeStatus.INTERRUPTED, midStreamOutcome.status)
        assertEquals(OfflineDemDownloadWorker.ERR_IO_ERROR, midStreamOutcome.errorCode)
        assertTrue("Mid-stream IOException must be retriable", midStreamOutcome.retriable)
        assertFalse(File(demDir, "N48E009.hgt").exists())
        assertTrue("No .tmp residue may remain", demDir.listFiles().orEmpty().none { it.name.endsWith(".tmp") })

        // 2. Worker doWork() converts mid-stream IOException into WorkManager Result.Retry
        val appDemDir = OfflineDemStorage.getDemDirectory(context, createIfMissing = true)!!
        ShadowStatFs.registerStats(appDemDir.absolutePath, 1_000_000, 500_000, 500_000)
        OfflineDemDownloadWorker.streamOpenerOverrideForTesting = {
            DemTileStreamResponse.Ok(midStreamFailingStream(halfGzip))
        }
        val retryResult = createTestDemWorker(arrayOf("N48E009")).doWork()
        assertTrue("Mid-stream IOException in doWork must yield Result.Retry, got $retryResult", retryResult is ListenableWorker.Result.Retry)

        // 3. Corrupt GZIP header/DEFLATE (ZipException) stays non-retriable FAILURE(ERR_INVALID_TILE)
        val corruptGzipBytes = byteArrayOf(0x1F, 0x8B.toByte(), 0x08, 0x00, 0x01, 0x02, 0x03, 0x04, 0x05, 0x06, 0x7F, 0x7F)
        val corruptOutcome = OfflineDemDownloadWorker.executeBatchCore(
            tileIds = listOf("N48E009"),
            demDir = demDir,
            availableBytesProvider = { 500L * 1024L * 1024L },
            streamOpener = { DemTileStreamResponse.Ok(ByteArrayInputStream(corruptGzipBytes)) }
        )
        assertEquals(DemBatchOutcomeStatus.FAILURE, corruptOutcome.status)
        assertEquals(OfflineDemDownloadWorker.ERR_INVALID_TILE, corruptOutcome.errorCode)
        assertFalse(corruptOutcome.retriable)
    }

    @Tst("TST-MAP-081.6")
    @Test
    fun parseWorkInfos_tieBreaksEqualPriorityStatesByLatestTimestampTag() {
        val olderId = UUID.randomUUID()
        val newerId = UUID.randomUUID()
        val olderWork = WorkInfo(
            id = olderId,
            state = WorkInfo.State.SUCCEEDED,
            tags = setOf(
                OfflineDemDownloadWorker.TAG_OFFLINE_DEM_DOWNLOAD,
                OfflineDemDownloadWorker.timestampTag(1_000L)
            ),
            outputData = Data.Builder()
                .putInt(OfflineDemDownloadWorker.KEY_DOWNLOADED_TILES, 2)
                .putInt(OfflineDemDownloadWorker.KEY_COMPLETED_TILES, 2)
                .putInt(OfflineDemDownloadWorker.KEY_TOTAL_TILES, 2)
                .build(),
            progress = Data.EMPTY,
            runAttemptCount = 0,
            generation = 0
        )
        val newerWork = WorkInfo(
            id = newerId,
            state = WorkInfo.State.SUCCEEDED,
            tags = setOf(
                OfflineDemDownloadWorker.TAG_OFFLINE_DEM_DOWNLOAD,
                OfflineDemDownloadWorker.timestampTag(2_000L)
            ),
            outputData = Data.Builder()
                .putInt(OfflineDemDownloadWorker.KEY_DOWNLOADED_TILES, 5)
                .putInt(OfflineDemDownloadWorker.KEY_COMPLETED_TILES, 5)
                .putInt(OfflineDemDownloadWorker.KEY_TOTAL_TILES, 5)
                .build(),
            progress = Data.EMPTY,
            runAttemptCount = 0,
            generation = 0
        )

        // Newer SUCCEEDED batch must win regardless of list order returned by WorkManager
        val forward = OfflineDemDownloadWorker.parseWorkInfos(listOf(olderWork, newerWork))
        val reversed = OfflineDemDownloadWorker.parseWorkInfos(listOf(newerWork, olderWork))
        assertEquals(newerId.toString(), forward.workId)
        assertEquals(5, forward.downloadedTiles)
        assertEquals(newerId.toString(), reversed.workId)
        assertEquals(5, reversed.downloadedTiles)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Tst("TST-MAP-081.6")
    @Test
    fun viewModel_suppressesPhantomHistoricalSnackbarOnInitialSnapshotAndEmitsOnLiveCompletion() {
        val app = context.applicationContext as Application
        val vm = OfflineMapsViewModel(
            application = app,
            ioDispatcher = UnconfinedTestDispatcher(),
            observeWorkManager = false,
            autoSyncRemoteCatalog = false
        )

        // 1. Opening screen with an already-terminal historical SUCCEEDED WorkInfo emits ZERO Snackbar
        val historical = OfflineDemDownloadState(
            status = OfflineDemDownloadStatus.SUCCEEDED,
            workId = "hist-work-1",
            downloadedTiles = 6,
            completedTiles = 6,
            totalTiles = 6
        )
        assertFalse(
            "Initial historical terminal snapshot must not trigger redundant refresh",
            vm.applyDemDownloadState(historical, isInitialSnapshot = true)
        )
        assertNull("Historical terminal snapshot must not emit phantom Snackbar", vm.uiState.value.feedback)

        // Re-emission of the same historical workId also produces zero Snackbar
        assertFalse(vm.applyDemDownloadState(historical, isInitialSnapshot = false))
        assertNull(vm.uiState.value.feedback)

        // 2. Live RUNNING -> SUCCEEDED transition during active session DOES emit Snackbar & trigger refresh
        val liveRunning = OfflineDemDownloadState(
            status = OfflineDemDownloadStatus.RUNNING,
            workId = "live-work-2",
            completedTiles = 2,
            totalTiles = 4
        )
        assertFalse(vm.applyDemDownloadState(liveRunning, isInitialSnapshot = false))
        assertNull(vm.uiState.value.feedback)

        val liveSucceeded = OfflineDemDownloadState(
            status = OfflineDemDownloadStatus.SUCCEEDED,
            workId = "live-work-2",
            downloadedTiles = 4,
            completedTiles = 4,
            totalTiles = 4
        )
        assertTrue(
            "Live terminal completion must trigger UI refresh",
            vm.applyDemDownloadState(liveSucceeded, isInitialSnapshot = false)
        )
        assertEquals(OfflineMapsFeedback.DemDownloadSucceeded(4), vm.uiState.value.feedback)
    }

    private fun createTestDemWorker(tileIds: Array<String?>): OfflineDemDownloadWorker {
        val params = mockk<WorkerParameters>(relaxed = true)
        every { params.id } returns UUID.randomUUID()
        every { params.inputData } returns Data.Builder()
            .putStringArray(OfflineDemDownloadWorker.KEY_TILE_IDS, tileIds)
            .build()
        every { params.runAttemptCount } returns 0
        every { params.backgroundExecutor } returns Executor { it.run() }
        every { params.progressUpdater } returns ProgressUpdater { _, _, _ -> Futures.immediateFuture(null) }
        every { params.foregroundUpdater } returns ForegroundUpdater { _, _, _ -> Futures.immediateFuture(null) }
        return OfflineDemDownloadWorker(context, params)
    }

    private companion object {
        fun buildConstantSrtm3Bytes(elevationMeters: Short): ByteArray {
            val bytes = ByteArray(HgtDemReader.SRTM3_FILE_SIZE_BYTES.toInt())
            val hi = ((elevationMeters.toInt() shr 8) and 0xFF).toByte()
            val lo = (elevationMeters.toInt() and 0xFF).toByte()
            var i = 0
            while (i < bytes.size) {
                bytes[i] = hi
                bytes[i + 1] = lo
                i += 2
            }
            return bytes
        }

        fun gzipBytes(raw: ByteArray): ByteArray {
            val out = ByteArrayOutputStream(16 * 1024)
            GZIPOutputStream(out).use { gz -> gz.write(raw) }
            return out.toByteArray()
        }

        fun solidTilePng(): ByteArray {
            val bm = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
            Canvas(bm).drawColor(android.graphics.Color.rgb(120, 160, 200))
            val out = ByteArrayOutputStream(512)
            bm.compress(Bitmap.CompressFormat.PNG, 100, out)
            return out.toByteArray()
        }
    }
}
