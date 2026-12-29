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

package com.atrainingtracker.trainingtracker.repositories

import android.content.Context
import android.util.Log
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.ClimbsDatabaseManager
import com.atrainingtracker.trainingtracker.database.RouteSource
import com.atrainingtracker.trainingtracker.database.RouteSummary
import com.atrainingtracker.trainingtracker.database.RouteWithPath
import com.atrainingtracker.trainingtracker.database.RoutesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutClusterEngine
import com.atrainingtracker.trainingtracker.database.WorkoutClusterRepository
import com.atrainingtracker.trainingtracker.onlinecommunities.strava.StravaHelper
import com.atrainingtracker.trainingtracker.onlinecommunities.strava.StravaStream
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.google.android.gms.maps.model.LatLng
import io.mockk.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Unit tests verifying reactive Strava route sync progress, in-memory StateFlow lifecycle,
 * persistent storage decoupling (no "now" written to SharedPreferences), defensive cleanup,
 * and 9-language resource parity (REQ-EXP-015, TST-EXP-012, ATT-1230).
 */
class RoutesRepositorySyncTest {

    private lateinit var mockContext: Context
    private lateinit var mockRoutesDb: RoutesDatabaseManager

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.v(any<String>(), any<String>()) } returns 0
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>(), any<Throwable>()) } returns 0

        mockContext = mockk(relaxed = true)
        every { mockContext.applicationContext } returns mockContext

        mockRoutesDb = mockk(relaxed = true)
        every { mockRoutesDb.pruneExpiredStravaRoutes(any()) } returns 0
        every { mockRoutesDb.getAllRoutes() } returns emptyList()

        RoutesDatabaseManager.resetForTesting(mockRoutesDb)

        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.getStravaAccessToken() } returns null // Avoid auto-sync on init
        every { TrainingApplication.getLastUpdateTimeOfStravaRoutes() } returns "01.01.2026, 12:00"
        every { TrainingApplication.setLastUpdateTimeOfStravaRoutes(any()) } just Runs

        mockkStatic(StravaHelper::class)
        every { StravaHelper.getRefreshedAccessToken() } returns null

        RoutesRepository.resetForTesting(null)
        KnownLocationsRepository.resetForTesting(mockk(relaxed = true))
        val mockTuningStore = mockk<TuningPreferencesDataStore>(relaxed = true)
        TuningPreferencesDataStore.setInstanceForTesting(mockTuningStore)
    }

    @After
    fun tearDown() {
        KnownLocationsRepository.resetForTesting(null)
        RoutesRepository.resetForTesting(null)
        TuningPreferencesDataStore.setInstanceForTesting(null)
        RoutesDatabaseManager.resetForTesting(null)
        unmockkAll()
    }

    @Test
    fun testIsSyncingInitialStateIsFalse() {
        val repository = RoutesRepository.getInstance(mockContext)
        assertFalse("isSyncing must initially be false", repository.isSyncing.value)
    }

    @Test
    fun testIsSyncingTransitionsDuringSyncAndResetsOnCompletion() = runBlocking {
        val repository = RoutesRepository.getInstance(mockContext)
        assertFalse(repository.isSyncing.value)

        val syncJob = launch {
            repository.syncRoutesFromStrava()
        }
        syncJob.join()

        assertFalse("isSyncing must reset to false after completion", repository.isSyncing.value)
    }

    @Test
    fun testIsSyncingEmitsTrueWhileSyncingIsActive() = runBlocking {
        every { StravaHelper.getRefreshedAccessToken() } coAnswers {
            delay(100)
            null
        }

        val repository = RoutesRepository.getInstance(mockContext)
        assertFalse(repository.isSyncing.value)

        val syncJob = launch {
            repository.syncRoutesFromStrava()
        }

        // Allow coroutine to start and enter mutex
        delay(30)
        assertTrue("isSyncing must be true while sync is actively in progress", repository.isSyncing.value)

        syncJob.join()
        assertFalse("isSyncing must reset to false after completion", repository.isSyncing.value)
    }

    @Test
    fun testIsSyncingResetsToFalseOnExceptionInFinally() = runBlocking {
        val repository = RoutesRepository.getInstance(mockContext)
        assertFalse(repository.isSyncing.value)

        // Force an exception during getRefreshedAccessToken
        every { StravaHelper.getRefreshedAccessToken() } throws IOException("Simulated network/DB error")

        try {
            repository.syncRoutesFromStrava()
            fail("Expected IOException was not thrown")
        } catch (e: IOException) {
            assertEquals("Simulated network/DB error", e.message)
        }

        assertFalse("isSyncing MUST reset to false in finally block even after exception", repository.isSyncing.value)
    }

    @Test
    fun testSharedPreferencesNeverMutatedWithTransientNowString() = runBlocking {
        val capturedTimestamps = mutableListOf<String>()
        every { TrainingApplication.setLastUpdateTimeOfStravaRoutes(capture(capturedTimestamps)) } just Runs

        val repository = RoutesRepository.getInstance(mockContext)
        repository.syncRoutesFromStrava()

        for (ts in capturedTimestamps) {
            assertNotEquals("SharedPreferences must NEVER be populated with transient string 'now'", "now", ts.lowercase())
            assertNotEquals("SharedPreferences must NEVER be populated with transient string 'jetzt'", "jetzt", ts.lowercase())
            assertNotEquals("SharedPreferences must NEVER be populated with transient string 'ahora'", "ahora", ts.lowercase())
            assertNotEquals("SharedPreferences must NEVER be populated with transient string 'maintenant'", "maintenant", ts.lowercase())
            assertNotEquals("SharedPreferences must NEVER be populated with transient string 'adesso'", "adesso", ts.lowercase())
            assertNotEquals("SharedPreferences must NEVER be populated with transient string '今'", "今", ts)
            assertNotEquals("SharedPreferences must NEVER be populated with transient string 'nu'", "nu", ts.lowercase())
            assertNotEquals("SharedPreferences must NEVER be populated with transient string 'teraz'", "teraz", ts.lowercase())
            assertNotEquals("SharedPreferences must NEVER be populated with transient string 'agora'", "agora", ts.lowercase())
        }
    }

    @Test
    fun testNineLanguageParityForLastUpdateOfRoutesNow() {
        val resDir = findResDirectory()
        val expectedTranslations = mapOf(
            "" to "now",
            "de" to "jetzt",
            "es" to "ahora",
            "fr" to "maintenant",
            "it" to "adesso",
            "ja" to "今",
            "nl" to "nu",
            "pl" to "teraz",
            "pt" to "agora"
        )

        for ((locale, expectedText) in expectedTranslations) {
            val valuesDir = if (locale.isEmpty()) "values" else "values-$locale"
            val file = File(resDir, "$valuesDir/strings.xml")
            assertTrue("Resource file must exist: $file", file.exists())

            val strings = parseStringsFile(file)
            val actual = strings["lastUpdateOfRoutesNow"]
            assertNotNull("Key 'lastUpdateOfRoutesNow' must exist in $valuesDir/strings.xml", actual)
            assertEquals("Translation mismatch for locale '$locale' ($valuesDir)", expectedText, actual)
        }
    }

    private fun findResDirectory(): File {
        val candidates = listOf(
            File("src/main/res"),
            File("app/src/main/res"),
            File("../app/src/main/res")
        )
        return candidates.firstOrNull { it.exists() && it.isDirectory }
            ?: error("res directory not found in candidate paths: $candidates")
    }

    private fun parseStringsFile(file: File): Map<String, String> {
        val map = mutableMapOf<String, String>()
        if (!file.exists()) return map

        val factory = DocumentBuilderFactory.newInstance()
        val builder = factory.newDocumentBuilder()
        val doc = builder.parse(file)
        val stringNodes = doc.getElementsByTagName("string")

        for (i in 0 until stringNodes.length) {
            val element = stringNodes.item(i) as Element
            val name = element.getAttribute("name")
            val text = element.textContent
            map[name] = text
        }
        return map
    }

    /**
     * TST-PER-048.2 / TST-GEO-003: Cluster-to-Route rename sync updates only routes.name via
     * updateRouteNameByClusterId and patches _allRoutes in-place without calling
     * WorkoutClusterEngine.syncRouteNameChange or reloading route_points from SQLite
     * (REQ-PER-040.4, REQ-GEO-003, ATT-8133).
     */
    @Test
    fun testSyncClusterNameChange_updatesRouteWithoutCallingClusterEngine_TST_PER_048_2() = runBlocking {
        val mockEngine = mockk<WorkoutClusterEngine>(relaxed = true)
        val mockClimbsDb = mockk<ClimbsDatabaseManager>(relaxed = true)
        coEvery { mockClimbsDb.getClimbsForRoute(any()) } returns emptyList()
        WorkoutClusterEngine.resetForTesting(mockEngine)
        ClimbsDatabaseManager.resetForTesting(mockClimbsDb)

        val summary = RouteSummary(
            id = 7L,
            externalId = "ext-7",
            name = "Old Route",
            description = "",
            isSelected = false,
            distance = 12000.0,
            elevationGain = 150.0,
            bSportType = BSportType.BIKE,
            source = RouteSource.LOCAL_GPX,
            clusterId = 10L
        )
        val routePath = listOf(
            com.atrainingtracker.trainingtracker.ui.map.PathPoint(0.0, com.google.android.gms.maps.model.LatLng(48.0, 9.0), 300.0),
            com.atrainingtracker.trainingtracker.ui.map.PathPoint(12000.0, com.google.android.gms.maps.model.LatLng(48.1, 9.1), 450.0)
        )
        val routeWithPath = RouteWithPath(summary = summary, path = routePath)
        every { mockRoutesDb.getAllRoutes() } returns listOf(routeWithPath)
        every { mockRoutesDb.updateRouteNameByClusterId(10L, "New Cluster Name") } returns 1

        val repository = RoutesRepository.getInstance(mockContext)

        try {
            withTimeout(2000) {
                while (repository.allRoutes.value.firstOrNull()?.summary?.name != "Old Route") {
                    delay(10)
                }
            }
            clearMocks(mockRoutesDb, answers = false)
            every { mockRoutesDb.updateRouteNameByClusterId(10L, "New Cluster Name") } returns 1

            repository.syncClusterNameChange(10L, "New Cluster Name")

            assertEquals("New Cluster Name", repository.allRoutes.value.firstOrNull()?.summary?.name)
            assertEquals(routePath, repository.allRoutes.value.firstOrNull()?.path)
            verify(exactly = 1) { mockRoutesDb.updateRouteNameByClusterId(10L, "New Cluster Name") }
            verify(exactly = 0) { mockRoutesDb.getRouteByClusterId(any()) }
            verify(exactly = 0) { mockRoutesDb.getAllRoutes() }
            verify(exactly = 0) { mockRoutesDb.getRoutePath(any()) }
            verify(exactly = 0) { mockEngine.syncRouteNameChange(any(), any()) }
        } finally {
            repository.cancelScope()
            ClimbsDatabaseManager.resetForTesting(null)
            WorkoutClusterEngine.resetForTesting(null)
        }
    }

    /**
     * TST-PER-048.2 / TST-GEO-003: Route-to-Cluster rename patches _allRoutes in-place without
     * reloading route_points and notifies WorkoutClusterRepository.onRouteSyncedClusterRename
     * once without infinite recursion back into RoutesDatabaseManager.updateRouteSummary.
     */
    @Test
    fun testUpdateRouteSummary_propagatesToClusterRepositoryWithoutRecursion_TST_PER_048_2() = runBlocking {
        val mockEngine = mockk<WorkoutClusterEngine>(relaxed = true)
        val mockClusterRepo = mockk<WorkoutClusterRepository>(relaxed = true)
        val mockClimbsDb = mockk<ClimbsDatabaseManager>(relaxed = true)
        coEvery { mockClimbsDb.getClimbsForRoute(any()) } returns emptyList()
        WorkoutClusterEngine.resetForTesting(mockEngine)
        WorkoutClusterRepository.resetForTesting(mockClusterRepo)
        ClimbsDatabaseManager.resetForTesting(mockClimbsDb)

        val initialSummary = RouteSummary(
            id = 7L,
            externalId = "ext-7",
            name = "Old Route",
            description = "",
            isSelected = false,
            distance = 12000.0,
            elevationGain = 150.0,
            bSportType = BSportType.BIKE,
            source = RouteSource.LOCAL_GPX,
            clusterId = 10L
        )
        val routePath = listOf(
            com.atrainingtracker.trainingtracker.ui.map.PathPoint(0.0, com.google.android.gms.maps.model.LatLng(48.0, 9.0), 300.0)
        )
        every { mockRoutesDb.getAllRoutes() } returns listOf(RouteWithPath(summary = initialSummary, path = routePath))
        val repository = RoutesRepository.getInstance(mockContext)

        try {
            withTimeout(2000) {
                while (repository.allRoutes.value.isEmpty()) {
                    delay(10)
                }
            }
            clearMocks(mockRoutesDb, answers = false)

            val summary = initialSummary.copy(name = "Route Renamed")
            repository.updateRouteSummary(summary)
            delay(50)

            assertEquals("Route Renamed", repository.allRoutes.value.firstOrNull()?.summary?.name)
            assertEquals(routePath, repository.allRoutes.value.firstOrNull()?.path)
            verify(exactly = 1) { mockRoutesDb.updateRouteSummary(summary) }
            verify(exactly = 0) { mockRoutesDb.getAllRoutes() }
            verify(exactly = 0) { mockRoutesDb.getRoutePath(any()) }
            verify(exactly = 1) { mockEngine.syncRouteNameChange(10L, "Route Renamed") }
            coVerify(exactly = 1) { mockClusterRepo.onRouteSyncedClusterRename(10L) }
        } finally {
            repository.cancelScope()
            ClimbsDatabaseManager.resetForTesting(null)
            WorkoutClusterRepository.resetForTesting(null)
            WorkoutClusterEngine.resetForTesting(null)
        }
    }

    /**
     * TST-GEO-003 (ATT-8133): Verifies updateRouteSummary runs WorkoutClusterEngine.syncRouteNameChange
     * strictly on ioDispatcher (never Main UI thread) and reloads via refreshRoutes() when the updated
     * route ID is missing from a non-empty _allRoutes cache.
     */
    @Test
    fun testUpdateRouteSummary_runsClusterSyncOnIoDispatcherAndReloadsWhenMissing_TST_GEO_003() = runBlocking {
        val mockEngine = mockk<WorkoutClusterEngine>(relaxed = true)
        val mockClusterRepo = mockk<WorkoutClusterRepository>(relaxed = true)
        val mockClimbsDb = mockk<ClimbsDatabaseManager>(relaxed = true)
        coEvery { mockClimbsDb.getClimbsForRoute(any()) } returns emptyList()
        WorkoutClusterEngine.resetForTesting(mockEngine)
        WorkoutClusterRepository.resetForTesting(mockClusterRepo)
        ClimbsDatabaseManager.resetForTesting(mockClimbsDb)

        val ioThreadName = "att-8133-test-io"
        val ioExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, ioThreadName)
        }
        val testIoDispatcher = ioExecutor.asCoroutineDispatcher()

        val observedSyncThreads = mutableListOf<String>()
        every { mockEngine.syncRouteNameChange(any(), any()) } answers {
            observedSyncThreads.add(Thread.currentThread().name)
        }

        val existingSummary = RouteSummary(
            id = 1L, externalId = "ext-1", name = "Existing Route", description = "",
            isSelected = false, distance = 5000.0, elevationGain = 50.0,
            bSportType = BSportType.BIKE, source = RouteSource.LOCAL_GPX, clusterId = 1L
        )
        every { mockRoutesDb.getAllRoutes() } returns listOf(RouteWithPath(existingSummary, emptyList()))

        val repository = RoutesRepository(mockContext, mockRoutesDb, mockClimbsDb, testIoDispatcher)
        try {
            withTimeout(2000) {
                while (repository.allRoutes.value.isEmpty()) {
                    delay(10)
                }
            }
            clearMocks(mockRoutesDb, answers = false)
            every { mockRoutesDb.getAllRoutes() } returns listOf(RouteWithPath(existingSummary, emptyList()))

            // Update a route ID (99L) absent from non-empty _allRoutes -> must execute sync on ioDispatcher AND reload
            val missingSummary = existingSummary.copy(id = 99L, name = "Missing Route", clusterId = 99L)
            repository.updateRouteSummary(missingSummary)

            assertEquals(1, observedSyncThreads.size)
            assertTrue(
                "Expected cluster sync on $ioThreadName, got ${observedSyncThreads.first()}",
                observedSyncThreads.first().startsWith(ioThreadName)
            )
            verify(timeout = 1000, exactly = 1) { mockRoutesDb.getAllRoutes() }
        } finally {
            repository.cancelScope()
            ioExecutor.shutdownNow()
            ClimbsDatabaseManager.resetForTesting(null)
            WorkoutClusterRepository.resetForTesting(null)
            WorkoutClusterEngine.resetForTesting(null)
        }
    }

    private fun stravaRouteJson(id: Long, summaryPolyline: String = "_p~iF~ps|U_ulLnnqC_mqNvxq`@"): String =
        """{"id":$id,"id_str":"$id","name":"Route $id","description":"Desc $id","distance":10000.0,"elevation_gain":120.0,"type":1,"sub_type":1,"map":{"id":"r$id","polyline":null,"summary_polyline":"$summaryPolyline"}}"""

    private fun buildFakeHttpClient(handler: (okhttp3.Request) -> Response): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor { chain -> handler(chain.request()) }
            .build()

    private fun jsonResponse(request: okhttp3.Request, code: Int, body: String): Response =
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code == 200) "OK" else "ERR")
            .body(body.toResponseBody("application/json".toMediaType()))
            .build()

    @Test
    @Tst("TST-STB-044.2")
    fun testSyncRoutesFromStrava_paginates150Routes_reusesSingleToken_andPrunesAll150Safely() = runBlocking {
        val mockEngine = mockk<WorkoutClusterEngine>(relaxed = true)
        val mockClimbsDb = mockk<ClimbsDatabaseManager>(relaxed = true)
        WorkoutClusterEngine.resetForTesting(mockEngine)
        every { mockEngine.learnFromRoute(any()) } returns -1L
        every { TrainingApplication.getStravaAthleteId() } returns 777
        every { StravaHelper.getRefreshedAccessToken() } returns "tok_single"
        // Mark routes 1..149 as already cached so only route 150 triggers stream fetch (tests reuse across pages + stream)
        val existingSummaries = (1L..149L).map { id ->
            RouteSummary(
                id = id, externalId = "$id", name = "Route $id", description = "",
                isSelected = false, distance = 10000.0, elevationGain = 120.0,
                bSportType = BSportType.BIKE, source = RouteSource.STRAVA
            )
        }
        every { mockRoutesDb.getAllRouteSummaries() } returns existingSummaries
        every { mockRoutesDb.insertRoute(any(), any(), any()) } returns 150L
        val prunedActiveIdsSlot = slot<Set<String>>()
        every { mockRoutesDb.pruneOrphanStravaRoutes(capture(prunedActiveIdsSlot)) } returns 1

        val requestedUrls = CopyOnWriteArrayList<String>()
        val client = buildFakeHttpClient { req ->
            requestedUrls.add(req.url.toString())
            assertEquals("Bearer tok_single", req.header("Authorization"))
            val url = req.url.toString()
            when {
                url.contains("/athletes/777/routes?per_page=100&page=1") ->
                    jsonResponse(req, 200, (1L..100L).joinToString(",", "[", "]") { stravaRouteJson(it) })
                url.contains("/athletes/777/routes?per_page=100&page=2") ->
                    jsonResponse(req, 200, (101L..150L).joinToString(",", "[", "]") { stravaRouteJson(it) })
                url.contains("/routes/150/streams") ->
                    jsonResponse(
                        req,
                        200,
                        """[{"type":"latlng","data":[[48.1,11.5],[48.11,11.51]]},{"type":"distance","data":[0.0,1500.0]},{"type":"altitude","data":[500.0,520.0]}]"""
                    )
                else -> jsonResponse(req, 404, "[]")
            }
        }

        val mockKnownLocRepo = mockk<KnownLocationsRepository>(relaxed = true)
        val repo = RoutesRepository(mockContext, mockRoutesDb, mockClimbsDb, Dispatchers.Unconfined, client) {
            mockKnownLocRepo
        }
        try {
            assertTrue(repo.syncRoutesFromStrava())
            assertTrue(requestedUrls.any { it.contains("per_page=100&page=1") })
            assertTrue(requestedUrls.any { it.contains("per_page=100&page=2") })
            assertEquals(150, prunedActiveIdsSlot.captured.size)
            assertTrue(prunedActiveIdsSlot.captured.contains("101"))
            coVerify(exactly = 1) { mockKnownLocRepo.reconcileHitCounts() }
            assertTrue(prunedActiveIdsSlot.captured.contains("150"))
            verify(exactly = 1) { StravaHelper.getRefreshedAccessToken() }
        } finally {
            repo.cancelScope()
            WorkoutClusterEngine.resetForTesting(null)
        }
    }

    @Test
    @Tst("TST-STB-044.2")
    fun testSyncRoutesFromStrava_exact100Boundary_midPaginationError_safetyCap_and401Retry() = runBlocking {
        val mockEngine = mockk<WorkoutClusterEngine>(relaxed = true)
        val mockClimbsDb = mockk<ClimbsDatabaseManager>(relaxed = true)
        WorkoutClusterEngine.resetForTesting(mockEngine)
        every { mockEngine.learnFromRoute(any()) } returns -1L
        every { TrainingApplication.getStravaAthleteId() } returns 777
        every { TrainingApplication.setStravaAthleteId(any()) } just Runs
        every { mockRoutesDb.getAllRouteSummaries() } returns (1L..5000L).map { id ->
            RouteSummary(
                id = id, externalId = "$id", name = "R$id", description = "",
                isSelected = false, distance = 1000.0, elevationGain = 10.0,
                bSportType = BSportType.BIKE, source = RouteSource.STRAVA
            )
        }

        try {
            // 1. Exact 100 boundary: fetches page 2 ([]) and prunes with all 100 IDs
            every { StravaHelper.getRefreshedAccessToken() } returns "tok_100"
            val exact100Slot = slot<Set<String>>()
            every { mockRoutesDb.pruneOrphanStravaRoutes(capture(exact100Slot)) } returns 0
            val exact100Pages = CopyOnWriteArrayList<String>()
            val exact100Client = buildFakeHttpClient { req ->
                exact100Pages.add(req.url.toString())
                when (req.url.queryParameter("page")) {
                    "1" -> jsonResponse(req, 200, (1L..100L).joinToString(",", "[", "]") { stravaRouteJson(it) })
                    "2" -> jsonResponse(req, 200, "[]")
                    else -> jsonResponse(req, 404, "[]")
                }
            }
            val exact100Repo = RoutesRepository(mockContext, mockRoutesDb, mockClimbsDb, Dispatchers.Unconfined, exact100Client)
            try {
                assertTrue(exact100Repo.syncRoutesFromStrava())
                assertTrue(exact100Pages.any { it.contains("page=2") })
                assertEquals(100, exact100Slot.captured.size)
            } finally {
                exact100Repo.cancelScope()
            }

            // 2. Mid-pagination HTTP 500 -> returns false and NEVER prunes orphans
            clearMocks(mockRoutesDb, answers = false)
            val err500Client = buildFakeHttpClient { req ->
                if (req.url.queryParameter("page") == "1") {
                    jsonResponse(req, 200, (1L..100L).joinToString(",", "[", "]") { stravaRouteJson(it) })
                } else {
                    jsonResponse(req, 500, """{"message":"internal error"}""")
                }
            }
            val err500Repo = RoutesRepository(mockContext, mockRoutesDb, mockClimbsDb, Dispatchers.Unconfined, err500Client)
            try {
                assertFalse(err500Repo.syncRoutesFromStrava())
                verify(exactly = 0) { mockRoutesDb.pruneOrphanStravaRoutes(any()) }
            } finally {
                err500Repo.cancelScope()
            }

            // 3. Mid-pagination IOException -> returns false and NEVER prunes orphans
            clearMocks(mockRoutesDb, answers = false)
            val ioErrClient = buildFakeHttpClient { req ->
                if (req.url.queryParameter("page") == "1") {
                    jsonResponse(req, 200, (1L..100L).joinToString(",", "[", "]") { stravaRouteJson(it) })
                } else {
                    throw IOException("Network dropped on page 2")
                }
            }
            val ioErrRepo = RoutesRepository(mockContext, mockRoutesDb, mockClimbsDb, Dispatchers.Unconfined, ioErrClient)
            try {
                assertFalse(ioErrRepo.syncRoutesFromStrava())
                verify(exactly = 0) { mockRoutesDb.pruneOrphanStravaRoutes(any()) }
            } finally {
                ioErrRepo.cancelScope()
            }

            // 4. Safety cap (50 full pages) -> returns true and SKIPS pruneOrphanStravaRoutes
            clearMocks(mockRoutesDb, answers = false)
            val capClient = buildFakeHttpClient { req ->
                val pageNum = req.url.queryParameter("page")?.toInt() ?: 1
                val startId = ((pageNum - 1) * 100 + 1).toLong()
                val endId = startId + 99L
                jsonResponse(req, 200, (startId..endId).joinToString(",", "[", "]") { stravaRouteJson(it) })
            }
            val capRepo = RoutesRepository(mockContext, mockRoutesDb, mockClimbsDb, Dispatchers.Unconfined, capClient)
            try {
                assertTrue(capRepo.syncRoutesFromStrava())
                verify(exactly = 0) { mockRoutesDb.pruneOrphanStravaRoutes(any()) }
            } finally {
                capRepo.cancelScope()
            }

            // 5. HTTP 401 on athlete ID lookup -> single refresh retry with new token, reused on routes page
            clearMocks(mockRoutesDb, answers = false)
            every { TrainingApplication.getStravaAthleteId() } returns 0
            val tokenCalls = AtomicInteger(0)
            every { StravaHelper.getRefreshedAccessToken() } answers {
                if (tokenCalls.incrementAndGet() == 1) "expired_tok" else "fresh_tok"
            }
            val authHeaders = CopyOnWriteArrayList<String>()
            val retry401Client = buildFakeHttpClient { req ->
                val auth = req.header("Authorization") ?: ""
                authHeaders.add(auth)
                when {
                    req.url.toString().endsWith("/athlete") && auth == "Bearer expired_tok" ->
                        jsonResponse(req, 401, """{"message":"Authorization Error"}""")
                    req.url.toString().endsWith("/athlete") && auth == "Bearer fresh_tok" ->
                        jsonResponse(req, 200, """{"id":888}""")
                    req.url.toString().contains("/athletes/888/routes") ->
                        jsonResponse(req, 200, "[]")
                    else -> jsonResponse(req, 404, "[]")
                }
            }
            val retry401Repo = RoutesRepository(mockContext, mockRoutesDb, mockClimbsDb, Dispatchers.Unconfined, retry401Client)
            try {
                assertTrue(retry401Repo.syncRoutesFromStrava())
                assertEquals(2, tokenCalls.get())
                assertEquals(listOf("Bearer expired_tok", "Bearer fresh_tok", "Bearer fresh_tok"), authHeaders)
                verify(exactly = 1) { TrainingApplication.setStravaAthleteId(888) }
            } finally {
                retry401Repo.cancelScope()
            }
        } finally {
            WorkoutClusterEngine.resetForTesting(null)
        }
    }

    @Test
    @Tst("TST-STB-044.3")
    fun testInsertRouteAndStravaSync_minusOneGuard_injectedClimbsDb_safeStreamParsing_andNullPolylineAltitude() = runBlocking {
        val mockEngine = mockk<WorkoutClusterEngine>(relaxed = true)
        val mockClimbsDb = mockk<ClimbsDatabaseManager>(relaxed = true)
        WorkoutClusterEngine.resetForTesting(mockEngine)
        every { mockEngine.learnFromRoute(any()) } returns 55L
        coEvery { mockClimbsDb.getClimbsForRoute(any()) } returns emptyList()
        coEvery { mockClimbsDb.insertClimbsWithDeduplicationBatch(any()) } returns listOf(1L)

        val climbPath = listOf(
            PathPoint(0.0, LatLng(48.5, 9.5), 400.0),
            PathPoint(500.0, LatLng(48.504, 9.504), 440.0),
            PathPoint(1000.0, LatLng(48.508, 9.508), 480.0),
            PathPoint(1500.0, LatLng(48.512, 9.512), 520.0),
            PathPoint(2000.0, LatLng(48.516, 9.516), 550.0)
        )
        val summary = RouteSummary(
            id = 0L, externalId = "ext-fail", name = "Climb Route", description = "",
            isSelected = false, distance = 2000.0, elevationGain = 150.0,
            bSportType = BSportType.BIKE, source = RouteSource.LOCAL_GPX
        )

        val capturedPaths = mutableListOf<List<PathPoint>>()
        val polylineClient = buildFakeHttpClient { req ->
            when {
                req.url.toString().contains("/athletes/777/routes") ->
                    jsonResponse(req, 200, "[${stravaRouteJson(501L)}]")
                req.url.toString().contains("/routes/501/streams") ->
                    jsonResponse(req, 404, "[]")
                else -> jsonResponse(req, 404, "[]")
            }
        }
        val repo = RoutesRepository(mockContext, mockRoutesDb, mockClimbsDb, Dispatchers.Unconfined, polylineClient)
        try {
            // 1. insertRoute returning -1L skips cluster, update, and climb persistence
            every { mockRoutesDb.insertRoute(any(), any(), any()) } returns -1L
            assertEquals(-1L, repo.insertRoute(summary, climbPath))
            verify(exactly = 0) { mockEngine.learnFromRoute(any()) }
            verify(exactly = 0) { mockRoutesDb.updateRouteSummary(any()) }
            coVerify(exactly = 0) { mockClimbsDb.insertClimbsWithDeduplicationBatch(any()) }

            // 2. Successful insertRoute persists climbs strictly via injected climbsDb
            every { mockRoutesDb.insertRoute(any(), any(), any()) } returns 42L
            assertEquals(42L, repo.insertRoute(summary, climbPath))
            coVerify(exactly = 1) { mockClimbsDb.insertClimbsWithDeduplicationBatch(any()) }

            // 3. Strava sync returning -1L skips cluster/climbs; polyline fallback stores altitude = null (never 0.0)
            every { TrainingApplication.getStravaAthleteId() } returns 777
            every { StravaHelper.getRefreshedAccessToken() } returns "tok_poly"
            every { mockRoutesDb.getAllRouteSummaries() } returns emptyList()
            every { mockRoutesDb.insertRoute(any(), capture(capturedPaths), any()) } returns -1L
            clearMocks(mockEngine, mockClimbsDb, answers = false)

            assertTrue(repo.syncRoutesFromStrava())
            assertEquals(1, capturedPaths.size)
            assertTrue(capturedPaths[0].isNotEmpty())
            assertTrue("Polyline fallback must use null altitude, never 0.0", capturedPaths[0].all { it.altitude == null })
            verify(exactly = 0) { mockEngine.learnFromRoute(any()) }
            coVerify(exactly = 0) { mockClimbsDb.insertClimbsWithDeduplicationBatch(any()) }

            // 4. Malformed stream JSON: skips JsonNull, short array, non-array, non-numeric, NaN, Null-Island;
            //    preserves monotonic fallback distance and null altitude
            val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
            val malformedPayload = """
                [
                  {"type":"latlng","data":[null, 123, [48.1], ["bad", 11.5], [0.0, 0.0], [48.100, 11.500], [48.101, 11.501], [48.102, 11.502]]},
                  {"type":"distance","data":[null, null, null, null, null, 0.0, null, 300.0]},
                  {"type":"altitude","data":[null, null, null, null, null, 510.0, null, "bad"]}
                ]
            """.trimIndent()
            val parsed = RoutesRepository.parseStravaRouteStreams(json.decodeFromString<List<StravaStream>>(malformedPayload))
            assertNotNull(parsed)
            assertEquals(3, parsed!!.size)
            assertEquals(0.0, parsed[0].distance, 0.001)
            assertEquals(510.0, parsed[0].altitude!!, 0.001)
            assertTrue("Partial distance gap must fill monotonically via haversine", parsed[1].distance > 0.0)
            assertNull("Missing/null altitude must stay null", parsed[1].altitude)
            assertTrue("Subsequent distance sample must stay monotonic", parsed[2].distance >= parsed[1].distance)
            assertNull("Non-numeric altitude must stay null", parsed[2].altitude)

            val allInvalid = """[{"type":"latlng","data":[null, [0.0, 0.0], [99.0, 200.0]]}]"""
            assertNull(RoutesRepository.parseStravaRouteStreams(json.decodeFromString<List<StravaStream>>(allInvalid)))
        } finally {
            repo.cancelScope()
            WorkoutClusterEngine.resetForTesting(null)
        }
    }

    @Test
    @Tst("TST-STB-044.4")
    fun testOffMainThreadInitAndPrune_injectedIoDispatcher_serializedRefreshHoistedDataStore_andCancellation() = runBlocking {
        val mockClimbsDb = mockk<ClimbsDatabaseManager>(relaxed = true)
        coEvery { mockClimbsDb.getClimbsForRoute(any()) } returns emptyList()
        val mockTuningStore = mockk<TuningPreferencesDataStore>(relaxed = true)
        coEvery { mockTuningStore.getTuningConfig() } returns TuningConfig()
        TuningPreferencesDataStore.setInstanceForTesting(mockTuningStore)

        // 1. Zero synchronous SQLite calls during init; sequences pruneExpiredStravaRoutes BEFORE getAllRoutes
        val callOrder = CopyOnWriteArrayList<String>()
        every { mockRoutesDb.pruneExpiredStravaRoutes(any()) } answers { callOrder.add("prune"); 0 }
        every { mockRoutesDb.getAllRoutes() } answers { callOrder.add("getAllRoutes"); emptyList() }
        val pausedDispatcher = StandardTestDispatcher()
        val initRepo = RoutesRepository(mockContext, mockRoutesDb, mockClimbsDb, pausedDispatcher)
        try {
            assertTrue("init must execute ZERO synchronous SQLite calls on caller thread", callOrder.isEmpty())
            pausedDispatcher.scheduler.advanceUntilIdle()
            assertEquals(listOf("prune", "getAllRoutes"), callOrder)
        } finally {
            initRepo.cancelScope()
        }

        // 2. All suspend methods honor injected ioDispatcher (zero hardcoded Dispatchers.IO)
        val ioThreadName = "att-10142-io"
        val ioExec = Executors.newSingleThreadExecutor { r -> Thread(r, ioThreadName) }
        val namedIoDispatcher = ioExec.asCoroutineDispatcher()
        val observedThreads = CopyOnWriteArrayList<String>()
        fun recordThread() { observedThreads.add(Thread.currentThread().name) }
        every { mockRoutesDb.pruneExpiredStravaRoutes(any()) } answers { recordThread(); 0 }
        every { mockRoutesDb.getAllRoutes() } answers { recordThread(); emptyList() }
        every { mockRoutesDb.getRoutePath(any()) } answers { recordThread(); emptyList() }
        every { mockRoutesDb.getRouteById(any()) } answers { recordThread(); null }
        every { mockRoutesDb.getRouteByClusterId(any()) } answers { recordThread(); null }
        every { mockRoutesDb.duplicateRouteAsLocal(any()) } answers { recordThread(); -1L }
        every { mockRoutesDb.insertRoute(any(), any(), any()) } answers { recordThread(); -1L }
        every { mockRoutesDb.getWaypointsForRoute(any()) } answers { recordThread(); emptyList() }
        every { mockRoutesDb.setRouteSelected(any(), any()) } answers { recordThread(); 1 }
        every { mockRoutesDb.deleteRoute(any()) } answers { recordThread(); 1 }

        val ioRepo = RoutesRepository(mockContext, mockRoutesDb, mockClimbsDb, namedIoDispatcher)
        try {
            withContext(namedIoDispatcher) {}
            observedThreads.clear()
            ioRepo.pruneExpiredRoutes()
            ioRepo.getRoutePath(1L)
            ioRepo.getRouteById(1L)
            ioRepo.getRouteByClusterId(1L)
            ioRepo.duplicateRouteAsLocal(1L)
            ioRepo.insertRoute(
                RouteSummary(0L, "", "T", "", false, 0.0, 0.0, BSportType.BIKE, RouteSource.LOCAL_GPX),
                emptyList()
            )
            ioRepo.getWaypointsForRoute(1L)
            ioRepo.getClimbsForRoute(1L)
            ioRepo.toggleRouteSelection(1L, true)
            ioRepo.deleteRoute(1L)
            ioRepo.syncRoutesFromStrava()

            assertTrue(observedThreads.isNotEmpty())
            assertTrue(
                "All DB methods must run on $ioThreadName, got $observedThreads",
                observedThreads.all { it.startsWith(ioThreadName) }
            )

            // 3. Hoisted DataStore formula read (1 read across 5 routes) + serialized refreshRoutes via refreshMutex
            val fiveRoutes = (1L..5L).map { id ->
                RouteWithPath(
                    RouteSummary(id, "e$id", "R$id", "", false, 1000.0, 10.0, BSportType.BIKE, RouteSource.LOCAL_GPX),
                    emptyList()
                )
            }
            val firstStarted = CountDownLatch(1)
            val releaseFirst = CountDownLatch(1)
            val refreshCalls = AtomicInteger(0)
            every { mockRoutesDb.getAllRoutes() } answers {
                val n = refreshCalls.incrementAndGet()
                if (n == 1) {
                    firstStarted.countDown()
                    assertTrue(releaseFirst.await(5, TimeUnit.SECONDS))
                    fiveRoutes.take(1)
                } else {
                    fiveRoutes
                }
            }
            clearMocks(mockTuningStore, answers = false)
            coEvery { mockTuningStore.getTuningConfig() } returns TuningConfig()

            ioRepo.refreshRoutes()
            assertTrue(firstStarted.await(5, TimeUnit.SECONDS))
            ioRepo.refreshRoutes()
            releaseFirst.countDown()
            withTimeout(2000) {
                while (ioRepo.allRoutes.value.size != 5) {
                    delay(10)
                }
            }
            // 2 refreshes total -> strictly 2 DataStore reads (1 per refresh, NOT 1 + 5 = 6)
            coVerify(exactly = 2) { mockTuningStore.getTuningConfig() }

            // 4. CancellationException propagates unswallowed from deleteRoute climb cleanup
            coEvery { mockClimbsDb.deleteClimbsForRoute(77L) } throws CancellationException("cancelled")
            try {
                ioRepo.deleteRoute(77L)
                fail("Expected CancellationException to propagate")
            } catch (_: CancellationException) {
                // Expected
            }
        } finally {
            ioRepo.cancelScope()
            ioExec.shutdownNow()
        }
    }
}
