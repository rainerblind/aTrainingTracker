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

package com.atrainingtracker.trainingtracker.segments

import android.content.ContentValues
import android.content.Context
import android.util.Log
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.onlinecommunities.strava.StravaHelper
import com.atrainingtracker.trainingtracker.onlinecommunities.strava.StravaStream
import com.atrainingtracker.trainingtracker.routes.GeoUtils
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.google.android.gms.maps.model.LatLng
import io.mockk.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * Targeted hardening tests for [SegmentsRepository] covering non-destructive Strava sync errors,
 * single-pass `BSportType.UNKNOWN` sync, zero caller-thread SQLite I/O, validated stream parsing
 * with nullable altitude, `CancellationException` propagation, purge non-resurrection fencing,
 * and `resetForTesting()` scope cancellation (REQ-EXP-057, TST-EXP-057, ATT-10247).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SegmentsRepositoryHardeningTest {

    private lateinit var mockContext: Context
    private lateinit var mockSegmentsDb: SegmentsDatabaseManager

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.v(any<String>(), any<String>()) } returns 0
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>(), any<Throwable>()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>(), any<Throwable>()) } returns 0

        mockContext = mockk(relaxed = true)
        every { mockContext.applicationContext } returns mockContext

        mockSegmentsDb = mockk(relaxed = true)
        every { mockSegmentsDb.pruneExpiredSegments(any()) } returns 0
        every { mockSegmentsDb.getAllSegmentSummaries() } returns emptyList()
        every { mockSegmentsDb.getSegmentPath(any()) } returns emptyList()

        mockkStatic(SegmentsDatabaseManager::class)
        every { SegmentsDatabaseManager.getInstance(any()) } returns mockSegmentsDb

        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.getStravaAccessToken() } returns null
        every { TrainingApplication.setLastUpdateTimeOfStravaSegments(any()) } just Runs

        mockkStatic(StravaHelper::class)
        every { StravaHelper.getRefreshedAccessToken() } returns "initial_token"
        every { StravaHelper.translateClimbCategory(any()) } returns ""

        SegmentsRepository.resetForTesting(null)
    }

    @After
    fun tearDown() {
        SegmentsRepository.resetForTesting(null)
        unmockkAll()
    }

    private fun sampleSummary(id: Long, sport: BSportType, name: String = "Seg $id") = SegmentSummary(
        stravaId = id,
        name = name,
        bSportType = sport,
        climbCategory_raw = 0,
        climbCategory = "",
        prTime_raw = 120,
        prTime = "2:00",
        city = "TestCity",
        distance = "1.0 km",
        distance_raw = 1000.0,
        averageGrade_raw = 5.0,
        averageGrade = "Ø 5.0%",
        maxGrade = "8.0% Max",
        elevationGain_raw = 50.0,
        elevationGain = "50 m",
        elevationMin = "100 m",
        elevationMax = "150 m",
        map_polyline = ""
    )

    private fun stravaSegmentJson(id: Long, activityType: String, name: String = "Seg $id"): String =
        """{"id":$id,"name":"$name","activity_type":"$activityType","distance":1000.0,"average_grade":5.0,"maximum_grade":8.0,"elevation_high":150.0,"elevation_low":100.0,"total_elevation_gain":50.0,"start_latlng":[48.1,11.5],"end_latlng":[48.2,11.6],"climb_category":0,"pr_time":120}"""

    private fun clientOf(handler: (Interceptor.Chain) -> Response): OkHttpClient =
        OkHttpClient.Builder().addInterceptor(handler).build()

    private fun jsonResponse(chain: Interceptor.Chain, code: Int, body: String): Response =
        Response.Builder()
            .request(chain.request())
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code in 200..299) "OK" else "ERR")
            .body(body.toResponseBody("application/json".toMediaType()))
            .build()

    private fun createRepo(
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
        httpClient: OkHttpClient = clientOf { jsonResponse(it, 200, "[]") },
        streamRowFactory: (PathPoint) -> ContentValues = { mockk(relaxed = true) }
    ): SegmentsRepository = SegmentsRepository(
        context = mockContext,
        segmentsDbProvider = { mockSegmentsDb },
        ioDispatcher = ioDispatcher,
        httpClient = httpClient,
        streamRowFactory = streamRowFactory
    )

    // ---------------------------------------------------------------------------------------------
    // TST-EXP-057.1: Non-destructive error handling & single-pass UNKNOWN sync
    // ---------------------------------------------------------------------------------------------

    @Test
    @Tst("TST-EXP-057.1")
    fun testSyncPreservesLocalSegmentsAndTimestampOnTransientAuthHttpIoAndJsonErrors() = runBlocking {
        val existing = listOf(
            sampleSummary(101L, BSportType.BIKE),
            sampleSummary(102L, BSportType.RUN),
            sampleSummary(103L, BSportType.UNKNOWN)
        )
        every { mockSegmentsDb.getAllSegmentSummaries() } returns existing

        val scenarios: List<Pair<String, () -> SegmentsRepository>> = listOf(
            "null_token" to {
                every { StravaHelper.getRefreshedAccessToken() } returns null
                createRepo()
            },
            "blank_token" to {
                every { StravaHelper.getRefreshedAccessToken() } returns "   "
                createRepo()
            },
            "http_401_no_new_token" to {
                every { StravaHelper.getRefreshedAccessToken() } returns "same_token"
                createRepo(httpClient = clientOf { jsonResponse(it, 401, """{"message":"Unauthorized"}""") })
            },
            "http_429" to {
                every { StravaHelper.getRefreshedAccessToken() } returns "valid_token"
                createRepo(httpClient = clientOf { jsonResponse(it, 429, """{"message":"Rate Limit"}""") })
            },
            "http_500" to {
                every { StravaHelper.getRefreshedAccessToken() } returns "valid_token"
                createRepo(httpClient = clientOf { jsonResponse(it, 500, """{"message":"Server Error"}""") })
            },
            "io_exception" to {
                every { StravaHelper.getRefreshedAccessToken() } returns "valid_token"
                createRepo(httpClient = clientOf { throw IOException("Socket reset") })
            },
            "malformed_json" to {
                every { StravaHelper.getRefreshedAccessToken() } returns "valid_token"
                createRepo(httpClient = clientOf { jsonResponse(it, 200, "{not-an-array") })
            }
        )

        for ((label, repoFactory) in scenarios) {
            clearMocks(mockSegmentsDb, answers = false, recordedCalls = true)
            clearStaticMockk(TrainingApplication::class, answers = false, recordedCalls = true)
            val repo = repoFactory()
            try {
                val ok = repo.syncStarredSegments(BSportType.UNKNOWN)
                assertFalse("Scenario '$label' must return false", ok)
                verify(exactly = 0) { mockSegmentsDb.deleteSegment(any()) }
                verify(exactly = 0) { TrainingApplication.setLastUpdateTimeOfStravaSegments(any()) }
            } finally {
                repo.cancelScope()
            }
        }
    }

    @Test
    @Tst("TST-EXP-057.1")
    fun testSyncPreservesLocalSegmentsOnPage2FailureAndSafetyCapHit() = runBlocking {
        val existing = listOf(sampleSummary(999L, BSportType.BIKE))
        every { mockSegmentsDb.getAllSegmentSummaries() } returns existing
        every { StravaHelper.getRefreshedAccessToken() } returns "valid_token"

        val fullPage = (1..30).joinToString(prefix = "[", postfix = "]") { idx ->
            stravaSegmentJson(idx.toLong(), "Ride")
        }

        // 1) Page 1 returns 30 items, Page 2 fails with HTTP 500 -> abort BEFORE any DB write or delete
        val page2FailRepo = createRepo(
            httpClient = clientOf { chain ->
                val url = chain.request().url.toString()
                if (url.contains("page=1")) jsonResponse(chain, 200, fullPage)
                else jsonResponse(chain, 500, "err")
            }
        )
        try {
            assertFalse(page2FailRepo.syncStarredSegments(BSportType.UNKNOWN))
            verify(exactly = 0) { mockSegmentsDb.addOrUpdateSegment(any()) }
            verify(exactly = 0) { mockSegmentsDb.deleteSegment(any()) }
            verify(exactly = 0) { TrainingApplication.setLastUpdateTimeOfStravaSegments(any()) }
        } finally {
            page2FailRepo.cancelScope()
        }

        // 2) Safety cap hit (50 full pages) -> returns false, skips pruning & timestamp update
        clearMocks(mockSegmentsDb, answers = false, recordedCalls = true)
        clearStaticMockk(TrainingApplication::class, answers = false, recordedCalls = true)
        val pageCounter = AtomicInteger(0)
        val capHitRepo = createRepo(
            httpClient = clientOf { chain ->
                val url = chain.request().url.toString()
                when {
                    url.contains("/segments/starred") -> {
                        val p = pageCounter.incrementAndGet()
                        val items = (1..30).joinToString(prefix = "[", postfix = "]") { idx ->
                            stravaSegmentJson((p * 100 + idx).toLong(), "Ride")
                        }
                        jsonResponse(chain, 200, items)
                    }
                    url.contains("/streams/") -> jsonResponse(chain, 200, "[]")
                    else -> jsonResponse(chain, 404, "{}")
                }
            }
        )
        try {
            assertFalse(capHitRepo.syncStarredSegments(BSportType.UNKNOWN))
            assertEquals(SegmentsRepository.MAX_STRAVA_SEGMENT_PAGES, pageCounter.get())
            verify(exactly = 0) { mockSegmentsDb.deleteSegment(any()) }
            verify(exactly = 0) { TrainingApplication.setLastUpdateTimeOfStravaSegments(any()) }
        } finally {
            capHitRepo.cancelScope()
        }
    }

    @Test
    @Tst("TST-EXP-057.1")
    fun testSyncSinglePassUnknownFetchesOncePrunesAllSportTypesAndRetriesOnceOn401() = runBlocking {
        val staleBike = sampleSummary(10L, BSportType.BIKE)
        val staleRun = sampleSummary(20L, BSportType.RUN)
        val staleUnknown = sampleSummary(30L, BSportType.UNKNOWN)
        every { mockSegmentsDb.getAllSegmentSummaries() } returns listOf(staleBike, staleRun, staleUnknown)

        val tokenCalls = AtomicInteger(0)
        every { StravaHelper.getRefreshedAccessToken() } answers {
            if (tokenCalls.incrementAndGet() == 1) "expired_token" else "fresh_token"
        }

        val starredPageCalls = AtomicInteger(0)
        val authHeadersSeen = CopyOnWriteArrayList<String?>()
        val observedRefreshingSports = CopyOnWriteArrayList<Set<BSportType>>()
        lateinit var repo: SegmentsRepository

        repo = createRepo(
            httpClient = clientOf { chain ->
                val req = chain.request()
                val url = req.url.toString()
                if (url.contains("/segments/starred")) {
                    observedRefreshingSports.add(repo.refreshingSports.value)
                    authHeadersSeen.add(req.header("Authorization"))
                    val attempt = starredPageCalls.incrementAndGet()
                    if (attempt == 1) {
                        jsonResponse(chain, 401, """{"message":"Expired"}""")
                    } else {
                        // Authentic 2xx response containing only segment 10 (Bike); 20 (Run) & 30 (Unknown) unstarred
                        jsonResponse(chain, 200, "[${stravaSegmentJson(10L, "Ride")}]")
                    }
                } else if (url.contains("/streams/")) {
                    jsonResponse(chain, 200, "[]")
                } else {
                    jsonResponse(chain, 200, stravaSegmentJson(10L, "Ride"))
                }
            }
        )
        try {
            val ok = repo.syncStarredSegments(BSportType.UNKNOWN)
            assertTrue("Expected 401 retry + single-pass UNKNOWN sync to succeed", ok)
            // Exactly 1 initial 401 + 1 single-pass retry (NOT 2x BIKE+RUN double-fetch)
            assertEquals(2, starredPageCalls.get())
            assertEquals(listOf("Bearer expired_token", "Bearer fresh_token"), authHeadersSeen)
            assertTrue(
                "BSportType.UNKNOWN sync must expose BIKE, RUN, UNKNOWN in refreshingSports during sync",
                observedRefreshingSports.any {
                    it.containsAll(setOf(BSportType.BIKE, BSportType.RUN, BSportType.UNKNOWN))
                }
            )
            assertTrue("refreshingSports must clear in finally", repo.refreshingSports.value.isEmpty())
            // Stale RUN (20) and stale UNKNOWN (30) both pruned; active BIKE (10) retained
            verify(exactly = 0) { mockSegmentsDb.deleteSegment(10L) }
            verify(exactly = 1) { mockSegmentsDb.deleteSegment(20L) }
            verify(exactly = 1) { mockSegmentsDb.deleteSegment(30L) }
            verify(exactly = 1) { TrainingApplication.setLastUpdateTimeOfStravaSegments(any()) }
        } finally {
            repo.cancelScope()
        }
    }

    // ---------------------------------------------------------------------------------------------
    // TST-EXP-057.2: Zero caller-thread SQLite I/O in init/getters & offloaded suspend DB ops
    // ---------------------------------------------------------------------------------------------

    @Test
    @Tst("TST-EXP-057.2")
    fun testInitAndAllSegmentSummariesPerformZeroSynchronousDbCallsOnCallerThread() {
        val pausedDispatcher = StandardTestDispatcher()
        val repo = createRepo(ioDispatcher = pausedDispatcher)
        try {
            // Immediately after construction and synchronous snapshot read -> 0 SQLite calls on caller thread
            val snapshot = repo.allSegmentSummaries
            assertTrue(snapshot.isEmpty())
            verify(exactly = 0) { mockSegmentsDb.pruneExpiredSegments(any()) }
            verify(exactly = 0) { mockSegmentsDb.getAllSegmentSummaries() }
            verify(exactly = 0) { mockSegmentsDb.getSegmentPath(any()) }

            // Advancing the injected IO dispatcher executes startup prune -> refresh sequentially
            pausedDispatcher.scheduler.advanceUntilIdle()
            verify(exactly = 1) { mockSegmentsDb.pruneExpiredSegments(any()) }
            verify(exactly = 1) { mockSegmentsDb.getAllSegmentSummaries() }
        } finally {
            repo.cancelScope()
        }
    }

    @Test
    @Tst("TST-EXP-057.2")
    fun testSuspendDbOperationsRunStrictlyOnInjectedIoDispatcher() = runBlocking {
        val ioExecutor = Executors.newSingleThreadExecutor { Thread(it, "segments-io-verify-thread") }
        val threadsUsed = CopyOnWriteArrayList<String>()
        every { mockSegmentsDb.allSegmentSummaries } answers {
            threadsUsed.add("summaries:${Thread.currentThread().name}")
            listOf(sampleSummary(1L, BSportType.BIKE))
        }
        every { mockSegmentsDb.pruneExpiredSegments(any()) } answers {
            threadsUsed.add("prune:${Thread.currentThread().name}")
            0
        }
        every { mockSegmentsDb.updateSegmentPrTime(any(), any()) } answers {
            threadsUsed.add("pr:${Thread.currentThread().name}")
            true
        }

        val repo = createRepo(ioDispatcher = ioExecutor.asCoroutineDispatcher())
        try {
            val summaries = repo.getAllSegmentSummaries()
            assertEquals(1, summaries.size)
            repo.pruneExpiredSegments()
            assertTrue(repo.updateSegmentPrTime(1L, 95))

            assertTrue(threadsUsed.any { it.startsWith("summaries:segments-io-verify-thread") })
            assertTrue(threadsUsed.any { it.startsWith("prune:segments-io-verify-thread") })
            assertTrue(threadsUsed.any { it.startsWith("pr:segments-io-verify-thread") })
        } finally {
            repo.cancelScope()
            ioExecutor.shutdownNow()
        }
    }

    // ---------------------------------------------------------------------------------------------
    // TST-EXP-057.3: Safe stream parsing, nullable altitude, no "time" col & CancellationException
    // ---------------------------------------------------------------------------------------------

    @Test
    @Tst("TST-EXP-057.3")
    fun testParseStravaSegmentStreamsGuardsMissingLatLngUnequalLengthsMalformedAndNullAltitude() {
        // 1) Missing latlng stream -> null (zero NPE)
        val noLatLng = listOf(
            StravaStream("distance", listOf(JsonPrimitive(0.0), JsonPrimitive(100.0))),
            StravaStream("altitude", listOf(JsonPrimitive(500.0), JsonPrimitive(510.0)))
        )
        assertNull(SegmentsRepository.parseStravaSegmentStreams(noLatLng))

        // 2) Unequal companion lengths + malformed/Null-Island/NaN latlng + missing altitude
        val mixedStreams = listOf(
            StravaStream(
                "latlng",
                listOf(
                    JsonNull,
                    JsonArray(listOf(JsonPrimitive(48.1))), // < 2 coords
                    JsonArray(listOf(JsonPrimitive(0.0), JsonPrimitive(0.0))), // Null-Island
                    JsonArray(listOf(JsonPrimitive(95.0), JsonPrimitive(11.5))), // out of range
                    JsonArray(listOf(JsonPrimitive(48.1351), JsonPrimitive(11.5820))), // valid #1
                    JsonArray(listOf(JsonPrimitive(48.1361), JsonPrimitive(11.5830)))  // valid #2 (beyond shorter alt/dist)
                )
            ),
            StravaStream("distance", listOf(JsonPrimitive(0.0))), // shorter than latlng!
            StravaStream("altitude", listOf(JsonNull)) // shorter & null!
        )

        val parsed = SegmentsRepository.parseStravaSegmentStreams(mixedStreams)
        assertNotNull(parsed)
        assertEquals(2, parsed!!.size)
        assertEquals(LatLng(48.1351, 11.5820), parsed[0].latLng)
        assertEquals(0.0, parsed[0].distance, 1e-6)
        assertNull("Missing altitude MUST remain null (never fabricated 0.0)", parsed[0].altitude)

        val expectedHaversine = GeoUtils.haversineDistanceMeters(48.1351, 11.5820, 48.1361, 11.5830)
        assertEquals(expectedHaversine, parsed[1].distance, 1e-3)
        assertNull("Out-of-bounds shorter altitude stream MUST yield null", parsed[1].altitude)
    }

    @Test
    @Tst("TST-EXP-057.3")
    fun testFetchAndInsertStreamChecksHttpStatusAndPassesHaveTimeFalse() = runBlocking {
        every { StravaHelper.getRefreshedAccessToken() } returns "valid_token"

        // 1) Non-2xx stream response -> never inserts streams
        val http500StreamRepo = createRepo(
            httpClient = clientOf { chain ->
                val url = chain.request().url.toString()
                when {
                    url.contains("/segments/starred") -> jsonResponse(chain, 200, "[${stravaSegmentJson(77L, "Ride")}]")
                    url.contains("/streams/") -> jsonResponse(chain, 500, """{"message":"Stream error"}""")
                    else -> jsonResponse(chain, 200, stravaSegmentJson(77L, "Ride"))
                }
            }
        )
        try {
            assertTrue(http500StreamRepo.syncStarredSegments(BSportType.BIKE))
            verify(exactly = 0) { mockSegmentsDb.insertSegmentStreams(any(), any(), any()) }
        } finally {
            http500StreamRepo.cancelScope()
        }

        // 2) Valid 200 stream without altitude -> preserves null altitude & passes haveTime = false
        val capturedPoints = mutableListOf<PathPoint>()
        val validStreamJson = """[{"type":"latlng","data":[[48.1351,11.5820],[48.1361,11.5830]]},{"type":"time","data":[0,10]}]"""
        val okStreamRepo = createRepo(
            httpClient = clientOf { chain ->
                val url = chain.request().url.toString()
                when {
                    url.contains("/segments/starred") -> jsonResponse(chain, 200, "[${stravaSegmentJson(88L, "Ride")}]")
                    url.contains("/streams/") -> jsonResponse(chain, 200, validStreamJson)
                    else -> jsonResponse(chain, 200, stravaSegmentJson(88L, "Ride"))
                }
            },
            streamRowFactory = { pt ->
                capturedPoints.add(pt)
                mockk(relaxed = true)
            }
        )
        try {
            assertTrue(okStreamRepo.syncStarredSegments(BSportType.BIKE))
            assertEquals(2, capturedPoints.size)
            assertTrue("All points without altitude stream must have null altitude", capturedPoints.all { it.altitude == null })
            verify(exactly = 1) { mockSegmentsDb.insertSegmentStreams(eq(88L), match { it.size == 2 }, eq(false)) }
        } finally {
            okStreamRepo.cancelScope()
        }
    }

    @Test
    @Tst("TST-EXP-057.3")
    fun testCancellationExceptionPropagatesDuringFetchAndSync() = runBlocking {
        every { StravaHelper.getRefreshedAccessToken() } returns "valid_token"
        val repo = createRepo(
            httpClient = clientOf { throw CancellationException("Cancelled mid-HTTP") }
        )
        try {
            repo.syncStarredSegments(BSportType.BIKE)
            fail("Expected CancellationException to propagate out of syncStarredSegments")
        } catch (ce: CancellationException) {
            assertEquals("Cancelled mid-HTTP", ce.message)
        } finally {
            repo.cancelScope()
        }
    }

    // ---------------------------------------------------------------------------------------------
    // TST-EXP-057.4: Serialized cache publication, purge non-resurrection & scope cancellation
    // ---------------------------------------------------------------------------------------------

    @Test
    @Tst("TST-EXP-057.4")
    fun testClearSegmentsCacheFencesInFlightRefreshAndSyncAgainstResurrection() = runBlocking {
        val dbEntered = CountDownLatch(1)
        val allowDbFinish = CountDownLatch(1)
        val initDone = CountDownLatch(1)
        val calls = AtomicInteger(0)

        every { mockSegmentsDb.getAllSegmentSummaries() } answers {
            val n = calls.incrementAndGet()
            if (n == 1) {
                initDone.countDown()
                emptyList()
            } else {
                dbEntered.countDown()
                allowDbFinish.await(5, TimeUnit.SECONDS)
                listOf(sampleSummary(501L, BSportType.BIKE, "Purged Segment"))
            }
        }

        val repo = createRepo()
        try {
            assertTrue(initDone.await(5, TimeUnit.SECONDS))
            repo.refreshSegments()
            assertTrue("refreshSegments must enter DB query", dbEntered.await(5, TimeUnit.SECONDS))

            // Purge while refreshSegments() is mid-DB-read
            repo.clearSegmentsCache()
            assertTrue(repo.allSegmentsWithPath.value.isEmpty())

            // Allow stale refreshSegments() read to finish
            allowDbFinish.countDown()
            // Barrier: another suspend op under syncMutex proves refreshSegments completed
            repo.pruneExpiredSegments()
            assertTrue(
                "Stale in-flight refreshSegments MUST NOT resurrect purged segments",
                repo.allSegmentsWithPath.value.isEmpty()
            )
        } finally {
            allowDbFinish.countDown()
            repo.cancelScope()
        }

        // Now test in-flight syncStarredSegments() fenced by clearSegmentsCache()
        val httpEntered = CountDownLatch(1)
        val allowHttpFinish = CountDownLatch(1)
        every { mockSegmentsDb.getAllSegmentSummaries() } returns emptyList()
        every { StravaHelper.getRefreshedAccessToken() } returns "valid_token"

        val syncRepo = createRepo(
            httpClient = clientOf { chain ->
                val url = chain.request().url.toString()
                if (url.contains("/segments/starred")) {
                    httpEntered.countDown()
                    allowHttpFinish.await(5, TimeUnit.SECONDS)
                    jsonResponse(chain, 200, "[${stravaSegmentJson(601L, "Ride", "ShouldNotResurrect")}]")
                } else {
                    jsonResponse(chain, 200, "[]")
                }
            }
        )
        try {
            val syncDeferred = async(Dispatchers.Default) { syncRepo.syncStarredSegments(BSportType.BIKE) }
            assertTrue(httpEntered.await(5, TimeUnit.SECONDS))

            syncRepo.clearSegmentsCache()
            allowHttpFinish.countDown()

            assertFalse("Purged in-flight sync must return false", syncDeferred.await())
            assertTrue(syncRepo.allSegmentsWithPath.value.isEmpty())
            verify(exactly = 0) { mockSegmentsDb.addOrUpdateSegment(any()) }
            verify(exactly = 0) { TrainingApplication.setLastUpdateTimeOfStravaSegments(any()) }
        } finally {
            allowHttpFinish.countDown()
            syncRepo.cancelScope()
        }
    }

    @Test
    @Tst("TST-EXP-057.4")
    fun testPostPurgeSyncIsNeverWipedByQueuedClearSegmentsCacheAndResetCancelsScope() = runBlocking {
        every { mockSegmentsDb.getAllSegmentSummaries() } returns emptyList()
        every { StravaHelper.getRefreshedAccessToken() } returns "valid_token"

        val repo = createRepo(
            httpClient = clientOf { chain ->
                val url = chain.request().url.toString()
                when {
                    url.contains("/segments/starred") -> jsonResponse(chain, 200, "[${stravaSegmentJson(701L, "Ride", "PostReconnect")}]")
                    url.contains("/streams/") -> jsonResponse(chain, 200, "[]")
                    else -> jsonResponse(chain, 200, stravaSegmentJson(701L, "Ride", "PostReconnect"))
                }
            }
        )
        SegmentsRepository.resetForTesting(repo)
        assertTrue("Active repository scope expected before reset", repo.isScopeActiveForTesting())

        // Clear cache then immediately trigger a new post-reconnect sync
        repo.clearSegmentsCache()
        val ok = repo.syncStarredSegments(BSportType.BIKE)
        assertTrue(ok)
        // Barrier to let any queued clear coroutine drain
        repo.pruneExpiredSegments()
        assertEquals(
            "Queued clearSegmentsCache must NOT wipe subsequent post-reconnect sync",
            listOf(701L),
            repo.allSegmentsWithPath.value.map { it.summary.stravaId }
        )

        // Resetting singleton MUST cancel the replaced instance's repositoryScope
        SegmentsRepository.resetForTesting(null)
        assertFalse("resetForTesting MUST cancel replaced repositoryScope", repo.isScopeActiveForTesting())
    }

    @Test
    @Tst("TST-EXP-057.4")
    fun testClearSegmentsCacheMidStreamFetchPreventsPostPurgeStreamDbWrite() = runBlocking {
        val streamHttpEntered = CountDownLatch(1)
        val allowStreamHttpFinish = CountDownLatch(1)
        every { mockSegmentsDb.getAllSegmentSummaries() } returns emptyList()
        every { StravaHelper.getRefreshedAccessToken() } returns "valid_token"

        val validStreamJson = """[{"type":"latlng","data":[[48.1351,11.5820],[48.1361,11.5830]]}]"""
        val repo = createRepo(
            httpClient = clientOf { chain ->
                val url = chain.request().url.toString()
                when {
                    url.contains("/segments/starred") -> jsonResponse(chain, 200, "[${stravaSegmentJson(801L, "Ride")}]")
                    url.contains("/streams/") -> {
                        streamHttpEntered.countDown()
                        allowStreamHttpFinish.await(5, TimeUnit.SECONDS)
                        jsonResponse(chain, 200, validStreamJson)
                    }
                    else -> jsonResponse(chain, 200, stravaSegmentJson(801L, "Ride"))
                }
            }
        )
        try {
            val syncDeferred = async(Dispatchers.Default) { repo.syncStarredSegments(BSportType.BIKE) }
            assertTrue("Expected stream fetch to start", streamHttpEntered.await(5, TimeUnit.SECONDS))

            // Strava purge occurs while /streams/ HTTP call is in-flight
            repo.clearSegmentsCache()
            allowStreamHttpFinish.countDown()

            assertFalse("Purged in-flight stream sync must return false", syncDeferred.await())
            verify(exactly = 0) { mockSegmentsDb.insertSegmentStreams(any(), any(), any()) }
            verify(exactly = 0) { TrainingApplication.setLastUpdateTimeOfStravaSegments(any()) }
            assertTrue(repo.allSegmentsWithPath.value.isEmpty())
        } finally {
            allowStreamHttpFinish.countDown()
            repo.cancelScope()
        }
    }
}
