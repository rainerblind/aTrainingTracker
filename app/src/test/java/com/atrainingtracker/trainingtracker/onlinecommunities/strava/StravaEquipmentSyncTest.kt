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

package com.atrainingtracker.trainingtracker.onlinecommunities.strava

import android.content.Context
import android.content.Intent
import android.util.Log
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.EquipmentDbHelper
import com.atrainingtracker.trainingtracker.repositories.EquipmentRepository
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.util.AppHttpClient
import io.mockk.*
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Verifies Strava OAuth scope compliance and equipment synchronization parsing (REQ-EXT-006, TST-EXT-003, ATT-588).
 */
class StravaEquipmentSyncTest {

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>(), any<Throwable>()) } returns 0
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0
        OkHttpClient()
        EquipmentRepository.resetSyncingForTesting()
    }

    @After
    fun tearDown() {
        EquipmentDbHelper.resetForTesting(null)
        EquipmentRepository.resetSyncingForTesting()
        unmockkAll()
    }

    @Test
    fun testAuthorizationUrl_ContainsProfileReadAllScope() {
        val authUrl = StravaHelper.getAuthorizationUrl()
        
        // Extract query parameters cleanly in JVM test
        val queryString = authUrl.substringAfter("?", "")
        val queryParams = queryString.split("&").associate {
            val parts = it.split("=", limit = 2)
            parts[0] to (if (parts.size > 1) parts[1] else "")
        }
        val scopeParam = queryParams[StravaHelper.SCOPE]

        // Must not be null
        assertTrue("Scope parameter must be present in authorization URL", !scopeParam.isNullOrEmpty())

        val scopes = scopeParam!!.split(",")

        // REQ-EXT-006: profile:read_all is mandatory for athlete gear access
        assertTrue("Scope must contain profile:read_all for gear synchronization", scopes.contains("profile:read_all"))
        assertTrue("Scope must contain read", scopes.contains("read"))
        assertTrue("Scope must contain read_all", scopes.contains("read_all"))
        assertTrue("Scope must contain activity:read_all", scopes.contains("activity:read_all"))
        assertTrue("Scope must contain activity:write", scopes.contains("activity:write"))
    }

    @Test
    fun testConstants_ProfileReadAllMatchesSpecification() {
        assertEquals("profile:read_all", StravaHelper.PROFILE_READ_ALL)
    }

    @Test
    fun testMissingGearDetection_WhenShoesAndBikesOmitted() {
        val mockContext = mockk<Context>(relaxed = true)
        val syncThread = StravaEquipmentSynchronizeThread(mockContext)

        val mockJson = mockk<JSONObject>()
        io.mockk.every { mockJson.has("shoes") } returns false
        io.mockk.every { mockJson.has("bikes") } returns false

        val result = syncThread.fillDbFromJsonObject(mockJson)
        assertEquals("No gear returned (missing profile:read_all permission)", result)
        assertEquals(StravaEquipmentSynchronizeThread.SyncOutcome.PERMANENT_FAILURE, syncThread.lastOutcome)
    }

    @Test
    @Tst("TST-EXP-055.4")
    fun defaultHttpClient_sharesAppHttpClientPoolWithBoundedTimeouts() {
        val mockContext = mockk<Context>(relaxed = true)
        val syncThread = StravaEquipmentSynchronizeThread(mockContext)
        val client = syncThread.httpClient
        assertSame(AppHttpClient.shared.connectionPool, client.connectionPool)
        assertSame(AppHttpClient.shared.dispatcher, client.dispatcher)
        assertEquals(15_000, client.connectTimeoutMillis)
        assertEquals(15_000, client.readTimeoutMillis)
        assertEquals(20_000, client.callTimeoutMillis)
    }

    @Test
    @Tst("TST-EXP-055.4")
    fun http401_429_503WithoutErrors_classifyAccuratelyWithoutFakeTimestampOrProfileMisreport() {
        val mockApp = mockk<Context>(relaxed = true)
        val mockContext = mockk<Context>(relaxed = true)
        every { mockContext.applicationContext } returns mockApp
        every { mockApp.packageName } returns "com.atrainingtracker"
        mockkConstructor(Intent::class)
        every { anyConstructed<Intent>().setPackage(any()) } answers { self as Intent }

        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.getDebug(any()) } returns false
        every { TrainingApplication.setLastUpdateTimeOfStravaEquipment(any()) } just Runs

        mockkStatic(StravaHelper::class)
        every { StravaHelper.getRefreshedAccessToken() } returns "valid_token"

        val cases = listOf(
            401 to StravaEquipmentSynchronizeThread.SyncOutcome.PERMANENT_FAILURE,
            429 to StravaEquipmentSynchronizeThread.SyncOutcome.RETRYABLE_FAILURE,
            503 to StravaEquipmentSynchronizeThread.SyncOutcome.RETRYABLE_FAILURE
        )
        for ((code, expectedOutcome) in cases) {
            val client = OkHttpClient.Builder()
                .addInterceptor { chain ->
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(code)
                        .message("HTTP $code")
                        .header("X-RateLimit-Limit", "100,1000")
                        .header("X-RateLimit-Usage", "100,500")
                        .body("""{"message":"Authorization Error"}""".toResponseBody("application/json".toMediaTypeOrNull()))
                        .build()
                }.build()

            val thread = StravaEquipmentSynchronizeThread(mockContext, client)
            thread.run()

            assertEquals("Outcome mismatch for HTTP $code", expectedOutcome, thread.lastOutcome)
        }
        verify(exactly = 0) { TrainingApplication.setLastUpdateTimeOfStravaEquipment(any()) }
    }

    @Test
    @Tst("TST-EXP-055.4")
    fun fillDbFromJsonObject_preservesRetiredGear_skipsCachedGearCalls_haltsOn429_andNeverReturnsFakeTimestampOnError() {
        val mockContext = mockk<Context>(relaxed = true)
        every { mockContext.applicationContext } returns mockContext

        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.setStravaSubscriber(any()) } just Runs
        mockkStatic(StravaHelper::class)
        every { StravaHelper.getRefreshedAccessToken() } returns "token_1"

        val mockDb = mockk<EquipmentDbHelper>(relaxed = true)
        every { mockDb.getEquipmentItems(BSportType.BIKE) } returns listOf(
            EquipmentDbHelper.EquipmentData(1L, "Cached Road", BSportType.BIKE, 3, "Cached Road", "b_cached", false)
        )
        EquipmentDbHelper.resetForTesting(mockDb)

        val gearUrls = mutableListOf<String>()
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val url = chain.request().url.toString()
                gearUrls.add(url)
                if (url.endsWith("/b_new_429")) {
                    Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(429).message("Rate Limit")
                        .body("""{"message":"Rate Limit"}""".toResponseBody("application/json".toMediaTypeOrNull())).build()
                } else {
                    Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                        .body("""{"id":"b_other","frame_type":1,"retired":true}""".toResponseBody("application/json".toMediaTypeOrNull())).build()
                }
            }.build()

        val payload = JSONObject(
            """
            {
              "shoes": [
                {"id": "g_shoe_retired", "name": "Old Pegasus", "retired": true},
                {"id": "g_shoe_active", "name": "New Vaporfly", "retired": false}
              ],
              "bikes": [
                {"id": "b_cached", "name": "Cached Road", "retired": true},
                {"id": "b_inline", "name": "Inline Gravel", "frame_type": 4, "retired": false},
                {"id": "b_new_429", "name": "New Bike 1", "retired": false},
                {"id": "b_after_429", "name": "New Bike 2", "retired": false}
              ]
            }
            """.trimIndent()
        )

        val thread = StravaEquipmentSynchronizeThread(mockContext, client)
        val result = thread.fillDbFromJsonObject(payload, "token_1")

        assertEquals(StravaEquipmentSynchronizeThread.SyncOutcome.SUCCESS, thread.lastOutcome)
        assertFalse("Success result must not be 'updating failed'", result.equals("updating failed", ignoreCase = true))

        verify(exactly = 1) { mockDb.addOrUpdateStravaGear("g_shoe_retired", "Old Pegasus", 0, "RUN", true) }
        verify(exactly = 1) { mockDb.addOrUpdateStravaGear("g_shoe_active", "New Vaporfly", 0, "RUN", false) }
        verify(exactly = 1) { mockDb.addOrUpdateStravaGear("b_cached", "Cached Road", 3, "BIKE", true) }
        verify(exactly = 1) { mockDb.addOrUpdateStravaGear("b_inline", "Inline Gravel", 4, "BIKE", false) }
        // Only b_new_429 should have triggered a /gear fetch; b_cached & b_inline skipped, b_after_429 halted after 429
        assertEquals(listOf("https://www.strava.com/api/v3/gear/b_new_429"), gearUrls)

        // 1-arg overload handles explicit JSONObject.NULL arrays gracefully
        val nullArraysPayload = JSONObject().apply {
            put("shoes", JSONObject.NULL)
            put("bikes", JSONObject.NULL)
        }
        val nullArraysResult = thread.fillDbFromJsonObject(nullArraysPayload)
        assertEquals(StravaEquipmentSynchronizeThread.SyncOutcome.SUCCESS, thread.lastOutcome)
        assertFalse(nullArraysResult.equals("updating failed", ignoreCase = true))

        // DB/Parse exception must return "updating failed" + RETRYABLE_FAILURE (NEVER fake timestamp)
        every { mockDb.addOrUpdateStravaGear(any(), any(), any(), any(), any()) } throws RuntimeException("SQLite disk full")
        val errResult = thread.fillDbFromJsonObject(payload, "token_1")
        assertEquals("updating failed", errResult)
        assertEquals(StravaEquipmentSynchronizeThread.SyncOutcome.RETRYABLE_FAILURE, thread.lastOutcome)
    }
}
