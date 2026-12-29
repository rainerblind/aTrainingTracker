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

package com.atrainingtracker.trainingtracker.exporter.uploader

import android.content.Context
import android.util.Log
import com.atrainingtracker.trainingtracker.onlinecommunities.strava.StravaHelper
import io.mockk.*
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import com.atrainingtracker.trainingtracker.exporter.BaseExporter.ExportResult
import com.atrainingtracker.trainingtracker.exporter.ExportInfo
import com.atrainingtracker.trainingtracker.exporter.ExportType
import com.atrainingtracker.trainingtracker.exporter.FileFormat
import com.atrainingtracker.trainingtracker.exporter.db.StravaUploadDbHelper
import com.atrainingtracker.trainingtracker.repositories.SportTypesRepository
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutSummaryUpdateData
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.exporter.BaseExporter
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

/**
 * Unit tests verifying StravaUploader authorization header safety, null-safe token guards,
 * and elimination of "Authorization: Bearer null" (REQ-EXT-011.5, TST-EXT-008.6).
 */
class StravaUploaderTest {

    private lateinit var mockContext: Context
    private val capturedRequests = mutableListOf<Request>()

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
        every { Log.isLoggable(any<String>(), any<Int>()) } returns false

        // Warm up OkHttp classloading outside MockK recording blocks
        OkHttpClient()

        mockContext = mockk(relaxed = true)
        every { mockContext.filesDir } returns File(System.getProperty("java.io.tmpdir"), "strava_uploader_test")
        every { mockContext.applicationContext } returns mockContext
        mockkStatic(StravaHelper::class)
        capturedRequests.clear()
    }

    @After
    fun tearDown() {
        WorkoutRepository.resetForTesting(null)
        SportTypesRepository.resetForTesting(null)
        StravaUploadDbHelper.resetForTesting(null)
        Thread.interrupted()
        unmockkAll()
    }

    private class TestableStravaUploaderWithClient(
        context: Context,
        testClient: OkHttpClient
    ) : StravaUploader(context) {
        init {
            // Replace internal client
            client = testClient
        }
    }

    private fun createUploaderWithCapturingClient(): Pair<StravaUploader, AtomicInteger> {
        val requestCount = AtomicInteger(0)
        val testClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val request = chain.request()
                capturedRequests.add(request)
                requestCount.incrementAndGet()
                Response.Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("""{"id": 12345}""".toResponseBody("application/json".toMediaTypeOrNull()))
                    .build()
            }
            .build()
        return Pair(TestableStravaUploaderWithClient(mockContext, testClient), requestCount)
    }

    /**
     * TST-EXT-008.6: When StravaHelper returns null, updateStravaActivity, getStravaJson,
     * and getStravaJsonArray return null immediately and NEVER dispatch HTTP requests with "Bearer null".
     */
    @Test
    fun testUploaderMethodsAbortImmediatelyWhenTokenIsNull() {
        every { StravaHelper.getRefreshedAccessToken() } returns null

        val (uploader, requestCount) = createUploaderWithCapturingClient()

        val updateResult = uploader.updateStravaActivity("99999", FormBody.Builder().build())
        assertNull("updateStravaActivity must return null on null token", updateResult)

        val activityResult = uploader.getStravaActivity("99999")
        assertNull("getStravaActivity must return null on null token", activityResult)

        val gearResult = uploader.getStravaGear("g99999")
        assertNull("getStravaGear must return null on null token", gearResult)

        val jsonArrayResult = uploader.getStravaJsonArray("https://www.strava.com/api/v3/athlete/activities")
        assertNull("getStravaJsonArray must return null on null token", jsonArrayResult)

        assertEquals("Zero HTTP requests should be dispatched when token is null", 0, requestCount.get())
        assertTrue("No requests captured", capturedRequests.isEmpty())
    }

    /**
     * TST-EXT-008.6 (blank token): When StravaHelper returns blank string, methods abort immediately.
     */
    @Test
    fun testUploaderMethodsAbortImmediatelyWhenTokenIsBlank() {
        every { StravaHelper.getRefreshedAccessToken() } returns "   "

        val (uploader, requestCount) = createUploaderWithCapturingClient()

        val updateResult = uploader.updateStravaActivity("99999", FormBody.Builder().build())
        assertNull(updateResult)

        val activityResult = uploader.getStravaActivity("99999")
        assertNull(activityResult)

        val jsonArrayResult = uploader.getStravaJsonArray("https://www.strava.com/api/v3/athlete/activities")
        assertNull(jsonArrayResult)

        assertEquals("Zero HTTP requests dispatched on blank token", 0, requestCount.get())
    }

    /**
     * TST-EXT-008.6 (positive check): When StravaHelper returns valid token, Authorization header
     * contains "Bearer <valid_token>" and never "Bearer null".
     */
    @Test
    fun testUploaderSetsValidAuthorizationHeaderWhenTokenPresent() {
        every { StravaHelper.getRefreshedAccessToken() } returns "valid_oauth_token_xyz"

        val (uploader, requestCount) = createUploaderWithCapturingClient()

        val updateResult = uploader.updateStravaActivity("99999", FormBody.Builder().build())
        assertNotNull(updateResult)
        assertEquals(1, requestCount.get())

        val lastRequest = capturedRequests.last()
        val authHeader = lastRequest.header("Authorization")
        assertNotNull(authHeader)
        assertEquals("Bearer valid_oauth_token_xyz", authHeader)
        assertFalse("Authorization header must NEVER contain 'Bearer null'", authHeader!!.contains("null"))
    }

    /**
     * TST-EXP-018.1: HTTP 429 rate limit is classified as retryable, logs X-RateLimit-* headers.
     */
    @Test
    fun testUploadToStravaRateLimit429ReturnsRetryTrueAndLogsHeaders() {
        val testClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(429)
                    .message("Too Many Requests")
                    .header("X-RateLimit-Limit", "100,1000")
                    .header("X-RateLimit-Usage", "105,950")
                    .body("""{"message": "Rate Limit Exceeded"}""".toResponseBody("application/json".toMediaTypeOrNull()))
                    .build()
            }
            .build()

        val uploader = StravaUploader(mockContext, testClient).apply {
            sleepStrategy = {}
        }
        val tempFile = File.createTempFile("test_workout", ".tcx").apply {
            writeText("<tcx>data</tcx>")
            deleteOnExit()
        }
        val exportInfo = ExportInfo("test_workout", FileFormat.STRAVA, ExportType.COMMUNITY)

        val result = uploader.uploadToStrava(exportInfo, tempFile, "mock_token")
        assertFalse("Rate limit upload must not be marked success", result.success())
        assertTrue("HTTP 429 must be classified as retryable", result.shallRetry())
        assertTrue("Status message must mention 429", result.answer().contains("429"))
        assertTrue("Status message must include rate limit info", result.answer().contains("105,950"))
    }

    /**
     * TST-EXP-018.1: HTTP 503 service unavailable is classified as retryable server error.
     */
    @Test
    fun testUploadToStravaServerError503ReturnsRetryTrue() {
        val testClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(503)
                    .message("Service Unavailable")
                    .body("""{"message": "Strava is temporarily down"}""".toResponseBody("application/json".toMediaTypeOrNull()))
                    .build()
            }
            .build()

        val uploader = StravaUploader(mockContext, testClient).apply {
            sleepStrategy = {}
        }
        val tempFile = File.createTempFile("test_workout", ".tcx").apply {
            writeText("<tcx>data</tcx>")
            deleteOnExit()
        }
        val exportInfo = ExportInfo("test_workout", FileFormat.STRAVA, ExportType.COMMUNITY)

        val result = uploader.uploadToStrava(exportInfo, tempFile, "mock_token")
        assertFalse(result.success())
        assertTrue("HTTP 503 must be classified as retryable", result.shallRetry())
        assertTrue("Status message must mention 503", result.answer().contains("503"))
    }

    /**
     * TST-EXP-018.1: HTTP 400 client error is classified as non-retryable fatal error.
     */
    @Test
    fun testUploadToStravaClientError400ReturnsRetryFalse() {
        val testClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(400)
                    .message("Bad Request")
                    .body("""{"message": "Malformed payload"}""".toResponseBody("application/json".toMediaTypeOrNull()))
                    .build()
            }
            .build()

        val uploader = StravaUploader(mockContext, testClient).apply {
            sleepStrategy = {}
        }
        val tempFile = File.createTempFile("test_workout", ".tcx").apply {
            writeText("<tcx>data</tcx>")
            deleteOnExit()
        }
        val exportInfo = ExportInfo("test_workout", FileFormat.STRAVA, ExportType.COMMUNITY)

        val result = uploader.uploadToStrava(exportInfo, tempFile, "mock_token")
        assertFalse(result.success())
        assertFalse("HTTP 400 client error must NOT be retryable", result.shallRetry())
        assertTrue("Status message must mention 400", result.answer().contains("400"))
    }

    /**
     * TST-EXP-018.2: Polling loop recovers from transient null response on attempt 1
     * and successfully completes when attempt 2 returns status = ready.
     */
    @Test
    fun testPollingRecoversFromTransientNullGlitch() {
        val mockDbHelper = mockk<StravaUploadDbHelper>(relaxed = true)
        StravaUploadDbHelper.resetForTesting(mockDbHelper)

        var requestStep = 0
        val testClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                requestStep++
                when (requestStep) {
                    1 -> {
                        // POST upload response
                        Response.Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(201)
                            .message("Created")
                            .body("""{"id": "upl_12345", "status": "Your activity is still being processed."}""".toResponseBody("application/json".toMediaTypeOrNull()))
                            .build()
                    }
                    2 -> {
                        // GET upload status attempt 1: simulated server glitch (500), causing getStravaUploadStatus to return null
                        Response.Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(500)
                            .message("Internal Server Error")
                            .body("""{"message": "Transient error"}""".toResponseBody("application/json".toMediaTypeOrNull()))
                            .build()
                    }
                    3 -> {
                        // GET upload status attempt 2: successful ready response
                        Response.Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body("""{"id": "upl_12345", "status": "Your activity is ready.", "activity_id": 998877}""".toResponseBody("application/json".toMediaTypeOrNull()))
                            .build()
                    }
                    else -> {
                        Response.Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body("""{}""".toResponseBody("application/json".toMediaTypeOrNull()))
                            .build()
                    }
                }
            }
            .build()

        val uploader = object : StravaUploader(mockContext, testClient) {
            override fun doUpdate(exportInfo: ExportInfo, isDuplicate: Boolean): ExportResult {
                return ExportResult(true, false, "successfully updated")
            }
        }.apply {
            sleepStrategy = {}
        }

        every { StravaHelper.getRefreshedAccessToken() } returns "mock_token"

        val tempFile = File.createTempFile("test_workout", ".tcx").apply {
            writeText("<tcx>data</tcx>")
            deleteOnExit()
        }
        val exportInfo = ExportInfo("test_workout", FileFormat.STRAVA, ExportType.COMMUNITY)

        val result = uploader.uploadToStrava(exportInfo, tempFile, "mock_token")
        assertTrue("Upload must succeed despite attempt 1 glitch", result.success())
        assertFalse("Successful upload must not retry", result.shallRetry())
        assertEquals("successfully updated", result.answer())
        assertTrue("Polling must have reached attempt 2 (request 3)", requestStep >= 3)
    }

    /**
     * TST-EXP-018.2: Polling loop exhausting MAX_REQUESTS returns timeout with retry = true.
     */
    @Test
    fun testPollingExhaustsMaxRequestsReturnsTimeoutRetryTrue() {
        val mockDbHelper = mockk<StravaUploadDbHelper>(relaxed = true)
        StravaUploadDbHelper.resetForTesting(mockDbHelper)

        var requestStep = 0
        val testClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                requestStep++
                if (requestStep == 1) {
                    // Initial POST
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(201)
                        .message("Created")
                        .body("""{"id": "upl_timeout"}""".toResponseBody("application/json".toMediaTypeOrNull()))
                        .build()
                } else {
                    // Continuous processing status
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body("""{"id": "upl_timeout", "status": "Your activity is still being processed."}""".toResponseBody("application/json".toMediaTypeOrNull()))
                        .build()
                }
            }
            .build()

        val uploader = StravaUploader(mockContext, testClient).apply {
            sleepStrategy = {}
        }
        every { StravaHelper.getRefreshedAccessToken() } returns "mock_token"

        val tempFile = File.createTempFile("test_workout", ".tcx").apply {
            writeText("<tcx>data</tcx>")
            deleteOnExit()
        }
        val exportInfo = ExportInfo("test_workout", FileFormat.STRAVA, ExportType.COMMUNITY)

        val result = uploader.uploadToStrava(exportInfo, tempFile, "mock_token")
        assertFalse("Timeout must not be marked success", result.success())
        assertTrue("Timeout must be classified as retryable", result.shallRetry())
        assertTrue("Status must mention timeout", result.answer().contains("Timeout waiting for Strava processing"))
    }

    private fun readRequestBodyUtf8(request: Request): String {
        val buf = okio.Buffer()
        request.body?.writeTo(buf)
        return buf.readUtf8()
    }

    /**
     * TST-EXP-051.3: Uploading a .fit file sends multipart data_type="fit" and .fit filename.
     */
    @Test
    fun testUploadToStrava_sendsFitDataTypeForFitFile_TST_EXP_051_3() {
        val mockDbHelper = mockk<StravaUploadDbHelper>(relaxed = true)
        StravaUploadDbHelper.resetForTesting(mockDbHelper)

        var capturedMultipart = ""
        val testClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                if (req.method == "POST") {
                    capturedMultipart = readRequestBodyUtf8(req)
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(201)
                        .message("Created")
                        .body("""{"id": "upl_fit_1", "status": "Your activity is ready.", "activity_id": 123456}""".toResponseBody("application/json".toMediaTypeOrNull()))
                        .build()
                } else {
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body("""{"id": "upl_fit_1", "status": "Your activity is ready.", "activity_id": 123456}""".toResponseBody("application/json".toMediaTypeOrNull()))
                        .build()
                }
            }
            .build()

        val uploader = object : StravaUploader(mockContext, testClient) {
            override fun doUpdate(exportInfo: ExportInfo, isDuplicate: Boolean): ExportResult {
                return ExportResult(true, false, "successfully updated")
            }
        }.apply { sleepStrategy = {} }
        every { StravaHelper.getRefreshedAccessToken() } returns "mock_token"

        val tempFit = File.createTempFile("ride_20261125", ".fit").apply {
            writeBytes(byteArrayOf(0x0E, 0x20, 0x01, 0x02, '.'.code.toByte(), 'F'.code.toByte(), 'I'.code.toByte(), 'T'.code.toByte()))
            deleteOnExit()
        }
        val exportInfo = ExportInfo("ride_20261125", FileFormat.STRAVA, ExportType.COMMUNITY)

        val result = uploader.uploadToStrava(exportInfo, tempFit, "mock_token")
        assertTrue("FIT upload must succeed: ${result.answer()}", result.success())
        assertTrue("Multipart body must contain data_type=fit", capturedMultipart.contains("name=\"data_type\"") && capturedMultipart.contains("\r\n\r\nfit\r\n"))
        assertTrue("Multipart body must upload .fit filename", capturedMultipart.contains("filename=\"${tempFit.name}\""))
    }

    /**
     * TST-EXP-051.3: Uploading a legacy .tcx (or .TCX) file sends multipart data_type="tcx".
     */
    @Test
    fun testUploadToStrava_sendsTcxDataTypeForLegacyTcxFile_TST_EXP_051_3() {
        val mockDbHelper = mockk<StravaUploadDbHelper>(relaxed = true)
        StravaUploadDbHelper.resetForTesting(mockDbHelper)

        var capturedMultipart = ""
        val testClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                if (req.method == "POST") {
                    capturedMultipart = readRequestBodyUtf8(req)
                }
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(201)
                    .message("Created")
                    .body("""{"id": "upl_tcx_1", "status": "Your activity is ready.", "activity_id": 654321}""".toResponseBody("application/json".toMediaTypeOrNull()))
                    .build()
            }
            .build()

        val uploader = object : StravaUploader(mockContext, testClient) {
            override fun doUpdate(exportInfo: ExportInfo, isDuplicate: Boolean): ExportResult {
                return ExportResult(true, false, "successfully updated")
            }
        }.apply { sleepStrategy = {} }
        every { StravaHelper.getRefreshedAccessToken() } returns "mock_token"

        val tempTcx = File.createTempFile("legacy_ride", ".TCX").apply {
            writeText("<TrainingCenterDatabase/>")
            deleteOnExit()
        }
        val exportInfo = ExportInfo("legacy_ride", FileFormat.STRAVA, ExportType.COMMUNITY)

        val result = uploader.uploadToStrava(exportInfo, tempTcx, "mock_token")
        assertTrue("Legacy TCX upload must succeed: ${result.answer()}", result.success())
        assertTrue("Multipart body must contain data_type=tcx", capturedMultipart.contains("name=\"data_type\"") && capturedMultipart.contains("\r\n\r\ntcx\r\n"))
        assertEquals("tcx", uploader.resolveDataType(tempTcx))
        assertEquals("fit", uploader.resolveDataType(File("workout.fit")))
    }

    /**
     * TST-EXP-051.3 (Gate 3 Watchpoint 3): Verify resolveUploadFile primary .fit precedence,
     * pre-upgrade .tcx queue fallback, and 0-byte file guards on both .fit and .tcx.
     */
    @Test
    fun testResolveUploadFile_prefersPrimaryFitAndFallsBackToLegacyTcxWithZeroByteGuards_TST_EXP_051_3() {
        val tempBaseDir = java.nio.file.Files.createTempDirectory("strava_resolve_test").toFile()
        try {
            val stravaDir = File(tempBaseDir, FileFormat.STRAVA.dirName).apply { mkdirs() }
            val uploader = StravaUploader(mockContext)
            val baseName = "2026-11-25_08-00-00"
            val exportInfo = ExportInfo(baseName, FileFormat.STRAVA, ExportType.COMMUNITY)
            val primaryFit = File(stravaDir, "$baseName.fit")
            val legacyTcx = File(stravaDir, "$baseName.tcx")

            // Case 1: Both non-empty -> prefers primary .fit
            primaryFit.writeBytes(byteArrayOf(0x0E, 0x20))
            legacyTcx.writeText("<tcx/>")
            val resolvedBoth = uploader.resolveUploadFile(exportInfo, tempBaseDir)
            assertEquals(primaryFit.absolutePath, resolvedBoth.absolutePath)
            assertEquals("fit", uploader.resolveDataType(resolvedBoth))

            // Case 2: Primary .fit missing, non-empty legacy .tcx exists -> falls back to .tcx
            primaryFit.delete()
            val resolvedFallback = uploader.resolveUploadFile(exportInfo, tempBaseDir)
            assertEquals(legacyTcx.absolutePath, resolvedFallback.absolutePath)
            assertEquals("tcx", uploader.resolveDataType(resolvedFallback))

            // Case 3: 0-byte primary .fit exists + non-empty legacy .tcx exists -> falls back to .tcx
            primaryFit.writeBytes(ByteArray(0))
            val resolvedZeroFit = uploader.resolveUploadFile(exportInfo, tempBaseDir)
            assertEquals(legacyTcx.absolutePath, resolvedZeroFit.absolutePath)
            assertEquals("tcx", uploader.resolveDataType(resolvedZeroFit))

            // Case 4: Primary .fit missing + 0-byte legacy .tcx exists -> does NOT pick 0-byte .tcx; returns primary .fit
            primaryFit.delete()
            legacyTcx.writeBytes(ByteArray(0))
            val resolvedZeroTcx = uploader.resolveUploadFile(exportInfo, tempBaseDir)
            assertEquals(primaryFit.absolutePath, resolvedZeroTcx.absolutePath)
            val emptyResult = uploader.uploadToStrava(exportInfo, resolvedZeroTcx, "mock_token")
            assertFalse("Missing/0-byte file must fail", emptyResult.success())
            assertFalse("Missing/0-byte file must not retry", emptyResult.shallRetry())

            // Case 5: Both missing -> returns primary .fit
            legacyTcx.delete()
            val resolvedMissing = uploader.resolveUploadFile(exportInfo, tempBaseDir)
            assertEquals(primaryFit.absolutePath, resolvedMissing.absolutePath)
        } finally {
            tempBaseDir.deleteRecursively()
        }
    }

    private fun stubMinimalUpdateDependencies(fileBaseName: String = "workout_1") {
        val mockWorkoutRepo = mockk<WorkoutRepository>(relaxed = true)
        every { mockWorkoutRepo.getWorkoutSummaryUpdateData(fileBaseName) } returns WorkoutSummaryUpdateData(
            sportId = 1L,
            workoutName = "Morning Ride",
            description = "Notes",
            trainer = false,
            commute = false,
            race = false,
            bSportString = "BIKE",
            bSportType = BSportType.BIKE,
            equipmentId = null
        )
        WorkoutRepository.resetForTesting(mockWorkoutRepo)

        val mockSportRepo = mockk<SportTypesRepository>(relaxed = true)
        every { mockSportRepo.getStravaName(1L) } returns "Ride"
        SportTypesRepository.resetForTesting(mockSportRepo)

        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.uploadStravaRadarSummary() } returns false
    }

    @Test
    @Tst("TST-EXP-055.1")
    fun doExport_preservesLocalRecordOnTransient429_503_IOException_And401_andOnlyDeletesOnConfirmed404() {
        val fileBaseName = "workout_preserve"
        stubMinimalUpdateDependencies(fileBaseName)
        every { StravaHelper.getRefreshedAccessToken() } returns "valid_token"

        // Case 1: Blank token fails fast before touching DB or HTTP
        every { StravaHelper.getRefreshedAccessToken() } returns "   "
        val blankTokenRes = StravaUploader(mockContext).export(ExportInfo(fileBaseName, FileFormat.STRAVA, ExportType.COMMUNITY))
        assertFalse(blankTokenRes.success())
        assertFalse(blankTokenRes.shallRetry())
        assertTrue("Expected token refresh error, got: ${blankTokenRes.answer()}", blankTokenRes.answer().contains("Access Token"))

        // Case 2: 429, 503, IOException -> preserve local record, zero uploadToStrava, shallRetry = true
        // Case 3: 401, 400 -> preserve local record, zero uploadToStrava, shallRetry = false
        every { StravaHelper.getRefreshedAccessToken() } returns "valid_token"
        val scenarios = listOf(
            Triple(429, true, "rate limit 429"),
            Triple(503, true, "server error 503"),
            Triple(-1, true, "IOException"),
            Triple(401, false, "unauthorized 401"),
            Triple(400, false, "client error 400")
        )
        for ((code, expectedRetry, label) in scenarios) {
            val mockDb = mockk<StravaUploadDbHelper>(relaxed = true)
            every { mockDb.getActivityId(fileBaseName) } returns "act_777"
            StravaUploadDbHelper.resetForTesting(mockDb)

            var uploadCalled = false
            val testClient = OkHttpClient.Builder()
                .addInterceptor { chain ->
                    if (code == -1) throw IOException("Simulated network drop")
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(code)
                        .message(label)
                        .header("X-RateLimit-Limit", "100,1000")
                        .header("X-RateLimit-Usage", "99,500")
                        .body("""{"message":"$label"}""".toResponseBody("application/json".toMediaTypeOrNull()))
                        .build()
                }
                .build()

            val uploader = object : StravaUploader(mockContext, testClient) {
                override fun uploadToStrava(exportInfo: ExportInfo, file: File, accessToken: String): ExportResult {
                    uploadCalled = true
                    return ExportResult(true, false, "uploaded")
                }
            }

            val result = uploader.export(ExportInfo(fileBaseName, FileFormat.STRAVA, ExportType.COMMUNITY))
            assertFalse("$label must not succeed", result.success())
            assertEquals("$label retry mismatch (answer=${result.answer()})", expectedRetry, result.shallRetry())
            assertFalse("$label must NOT fall through to uploadToStrava", uploadCalled)
            verify(exactly = 0) { mockDb.deleteWorkout(any()) }
        }

        // Case 4: Confirmed HTTP 404 -> deletes stale record and falls through to uploadToStrava
        val mockDb404 = mockk<StravaUploadDbHelper>(relaxed = true)
        every { mockDb404.getActivityId(fileBaseName) } returns "stale_404_id"
        StravaUploadDbHelper.resetForTesting(mockDb404)
        var uploadCalledOn404 = false
        val client404 = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(404)
                    .message("Not Found")
                    .body("""{"message":"Record Not Found"}""".toResponseBody("application/json".toMediaTypeOrNull()))
                    .build()
            }
            .build()
        val uploader404 = object : StravaUploader(mockContext, client404) {
            override fun findExistingStravaActivityForWorkout(fileBaseName: String): org.json.JSONObject? = null
            override fun uploadToStrava(exportInfo: ExportInfo, file: File, accessToken: String): ExportResult {
                uploadCalledOn404 = true
                return ExportResult(true, false, "re-uploaded")
            }
        }
        val res404 = uploader404.export(ExportInfo(fileBaseName, FileFormat.STRAVA, ExportType.COMMUNITY))
        assertTrue("Confirmed 404 must recover via upload", res404.success())
        assertTrue("Confirmed 404 must fall through to uploadToStrava", uploadCalledOn404)
        verify(exactly = 1) { mockDb404.deleteWorkout(fileBaseName) }
    }

    @Test
    @Tst("TST-EXP-055.1")
    fun doUpdate_initialSportTypePutFailure_shortCircuitsWithoutPolling() {
        val fileBaseName = "workout_init_put"
        stubMinimalUpdateDependencies(fileBaseName)
        every { StravaHelper.getRefreshedAccessToken() } returns "valid_token"

        val mockDb = mockk<StravaUploadDbHelper>(relaxed = true)
        every { mockDb.getActivityId(fileBaseName) } returns "act_555"
        StravaUploadDbHelper.resetForTesting(mockDb)

        val cases = listOf(429 to true, 503 to true, 404 to false, 401 to false, 400 to false)
        for ((code, expectedRetry) in cases) {
            var httpCalls = 0
            var sleeps = 0
            val testClient = OkHttpClient.Builder()
                .addInterceptor { chain ->
                    httpCalls++
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(code)
                        .message("err")
                        .body("""{"message":"err"}""".toResponseBody("application/json".toMediaTypeOrNull()))
                        .build()
                }
                .build()
            val uploader = StravaUploader(mockContext, testClient).apply {
                sleepStrategy = { sleeps++ }
            }
            val outcome = uploader.doUpdateWithOutcome(ExportInfo(fileBaseName, FileFormat.STRAVA, ExportType.COMMUNITY), isDuplicate = false)
            assertFalse(outcome.exportResult.success())
            assertEquals("Retry mismatch for HTTP $code", expectedRetry, outcome.exportResult.shallRetry())
            assertEquals("isConfirmedNotFound mismatch for HTTP $code", code == 404, outcome.isConfirmedNotFound)
            assertEquals("Must stop after initial PUT on HTTP $code without GET/poll", 1, httpCalls)
            assertEquals("Must perform 0 backoff sleeps on initial PUT failure", 0, sleeps)
        }
    }

    @Test
    @Tst("TST-EXP-055.2")
    fun uploadToStrava_pollingAbortsOnCancellationInterruptionAndNonTransientErrors() {
        val mockDb = mockk<StravaUploadDbHelper>(relaxed = true)
        StravaUploadDbHelper.resetForTesting(mockDb)
        every { StravaHelper.getRefreshedAccessToken() } returns "valid_token"

        val tempFile = File.createTempFile("cancel_poll", ".fit").apply {
            writeBytes(byteArrayOf(0x0E, 0x20, 0x01, 0x02))
            deleteOnExit()
        }
        val exportInfo = ExportInfo("cancel_poll", FileFormat.STRAVA, ExportType.COMMUNITY)

        // 1. Cancellation signal triggers during sleepStrategy -> 0 polling HTTP calls
        var pollCallsOnCancel = 0
        var sleepCountOnCancel = 0
        val cancelClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                if (chain.request().method == "POST") {
                    Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(201).message("Created")
                        .body("""{"id":"upl_c"}""".toResponseBody("application/json".toMediaTypeOrNull())).build()
                } else {
                    pollCallsOnCancel++
                    Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                        .body("""{"id":"upl_c","status":"Your activity is still being processed."}""".toResponseBody("application/json".toMediaTypeOrNull())).build()
                }
            }.build()
        var cancelledFlag = false
        val cancelUploader = StravaUploader(mockContext, cancelClient).apply {
            setCancellationSignal(BaseExporter.CancellationSignal { cancelledFlag })
            sleepStrategy = {
                sleepCountOnCancel++
                cancelledFlag = true
            }
        }
        val cancelRes = cancelUploader.uploadToStrava(exportInfo, tempFile, "valid_token")
        assertFalse(cancelRes.success())
        assertFalse(cancelRes.shallRetry())
        assertEquals("Export cancelled", cancelRes.answer())
        assertEquals(1, sleepCountOnCancel)
        assertEquals("Must issue 0 poll HTTP requests after cancellation", 0, pollCallsOnCancel)

        // 2. Thread interruption during sleepStrategy -> immediate exit without zero-backoff burst
        var pollCallsOnInterrupt = 0
        var sleepCountOnInterrupt = 0
        val intClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                if (chain.request().method == "POST") {
                    Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(201).message("Created")
                        .body("""{"id":"upl_i"}""".toResponseBody("application/json".toMediaTypeOrNull())).build()
                } else {
                    pollCallsOnInterrupt++
                    Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                        .body("""{"id":"upl_i","status":"Your activity is still being processed."}""".toResponseBody("application/json".toMediaTypeOrNull())).build()
                }
            }.build()
        val intUploader = StravaUploader(mockContext, intClient).apply {
            sleepStrategy = {
                sleepCountOnInterrupt++
                Thread.currentThread().interrupt()
            }
        }
        val intRes = intUploader.uploadToStrava(exportInfo, tempFile, "valid_token")
        assertTrue("Interrupt flag must remain set", Thread.interrupted())
        assertFalse(intRes.success())
        assertFalse(intRes.shallRetry())
        assertEquals(1, sleepCountOnInterrupt)
        assertEquals("Must issue 0 zero-backoff poll calls after interrupt", 0, pollCallsOnInterrupt)

        // 3. Non-transient poll errors (401, 404, 400) abort immediately on attempt 1 with shallRetry = false
        for (errCode in listOf(401, 404, 400)) {
            var pollAttempts = 0
            val errClient = OkHttpClient.Builder()
                .addInterceptor { chain ->
                    if (chain.request().method == "POST") {
                        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(201).message("Created")
                            .body("""{"id":"upl_e"}""".toResponseBody("application/json".toMediaTypeOrNull())).build()
                    } else {
                        pollAttempts++
                        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(errCode).message("err")
                            .body("""{"message":"err"}""".toResponseBody("application/json".toMediaTypeOrNull())).build()
                    }
                }.build()
            val errUploader = StravaUploader(mockContext, errClient).apply { sleepStrategy = {} }
            val errRes = errUploader.uploadToStrava(exportInfo, tempFile, "valid_token")
            assertFalse(errRes.success())
            assertFalse("HTTP $errCode during status poll must not retry", errRes.shallRetry())
            assertEquals("HTTP $errCode must abort on attempt 1", 1, pollAttempts)
        }
    }

    @Test
    @Tst("TST-EXP-055.2")
    fun doUpdate_sportTypePolling_retainsValidJsonOnTransientErrorAndAbortsOnAuthErrorOrInterrupt() {
        val fileBaseName = "workout_sport_poll"
        stubMinimalUpdateDependencies(fileBaseName)
        every { StravaHelper.getRefreshedAccessToken() } returns "valid_token"

        // 1. Transient 503 during sport-type poll must retain initial valid JSON and NEVER overwrite DB with null
        val mockDb = mockk<StravaUploadDbHelper>(relaxed = true)
        every { mockDb.getActivityId(fileBaseName) } returns "act_888"
        val storedActivityData = mutableListOf<String?>()
        every { mockDb.updateStravaActivityData(fileBaseName, captureNullable(storedActivityData)) } returns Unit
        StravaUploadDbHelper.resetForTesting(mockDb)

        var getCount = 0
        val transientPollClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                if (req.method == "PUT") {
                    Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                        .body("""{"id":888,"type":"Ride","sport_type":"Ride"}""".toResponseBody("application/json".toMediaTypeOrNull())).build()
                } else {
                    getCount++
                    if (getCount == 1) {
                        // Initial GET still has legacy sport type "Workout" -> triggers sport-type polling
                        Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                            .body("""{"id":888,"type":"Workout","sport_type":"Workout"}""".toResponseBody("application/json".toMediaTypeOrNull())).build()
                    } else {
                        // Subsequent polls return transient 503
                        Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(503).message("Unavailable")
                            .body("""{"message":"down"}""".toResponseBody("application/json".toMediaTypeOrNull())).build()
                    }
                }
            }.build()
        val transientUploader = StravaUploader(mockContext, transientPollClient).apply { sleepStrategy = {} }
        val transientRes = transientUploader.doUpdate(ExportInfo(fileBaseName, FileFormat.STRAVA, ExportType.COMMUNITY), isDuplicate = false)
        assertTrue(transientRes.success())
        assertTrue("Must persist valid minimized JSON", storedActivityData.isNotEmpty())
        assertTrue("Must NEVER persist null Strava JSON", storedActivityData.none { it == null })
        assertTrue("Persisted JSON must keep activity id 888", storedActivityData.last()!!.contains("888"))

        // 2. Mid-poll 401 AuthError aborts immediately without wasting remaining polls
        var authGetCount = 0
        val authPollClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                if (req.method == "PUT") {
                    Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                        .body("""{"id":888,"type":"Ride"}""".toResponseBody("application/json".toMediaTypeOrNull())).build()
                } else {
                    authGetCount++
                    if (authGetCount == 1) {
                        Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                            .body("""{"id":888,"type":"Workout"}""".toResponseBody("application/json".toMediaTypeOrNull())).build()
                    } else {
                        Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(401).message("Unauthorized")
                            .body("""{"message":"Unauthorized"}""".toResponseBody("application/json".toMediaTypeOrNull())).build()
                    }
                }
            }.build()
        val authUploader = StravaUploader(mockContext, authPollClient).apply { sleepStrategy = {} }
        val authRes = authUploader.doUpdate(ExportInfo(fileBaseName, FileFormat.STRAVA, ExportType.COMMUNITY), isDuplicate = false)
        assertFalse(authRes.success())
        assertFalse(authRes.shallRetry())
        assertEquals("Mid-poll 401 must abort on first retry poll (2 GETs total)", 2, authGetCount)

        // 3. Thread interruption during sport-type poll exits immediately
        var intGetCount = 0
        val intPollClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                if (req.method == "PUT") {
                    Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                        .body("""{"id":888,"type":"Ride"}""".toResponseBody("application/json".toMediaTypeOrNull())).build()
                } else {
                    intGetCount++
                    Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                        .body("""{"id":888,"type":"Workout"}""".toResponseBody("application/json".toMediaTypeOrNull())).build()
                }
            }.build()
        val intUploader = StravaUploader(mockContext, intPollClient).apply {
            sleepStrategy = { Thread.currentThread().interrupt() }
        }
        val intRes = intUploader.doUpdate(ExportInfo(fileBaseName, FileFormat.STRAVA, ExportType.COMMUNITY), isDuplicate = false)
        assertTrue(Thread.interrupted())
        assertFalse(intRes.success())
        assertFalse(intRes.shallRetry())
        assertEquals("Must not issue additional GET after interrupt", 1, intGetCount)
    }
}
