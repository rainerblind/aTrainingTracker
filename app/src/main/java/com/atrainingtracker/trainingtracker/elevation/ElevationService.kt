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

import android.util.Log
import androidx.annotation.VisibleForTesting
import com.google.android.gms.maps.model.LatLng
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.atrainingtracker.trainingtracker.util.AppHttpClient
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.roundToLong

/**
 * Service client for querying Digital Elevation Models (DEM) from the Open-Meteo Elevation API.
 *
 * Traceability:
 * - REQ-DAT-014: Internet Digital Elevation Model (DEM) Reference Altitude Retrieval & Spatial Caching.
 * - TST-DAT-008: Internet DEM Reference Altitude Retrieval, Schema V5, Healing & Resilience Test.
 */
class ElevationService @VisibleForTesting constructor(
    private val client: OkHttpClient,
    private val baseUrl: String = DEFAULT_BASE_URL
) {

    companion object {
        private const val TAG = "ElevationService"
        const val DEFAULT_BASE_URL = "https://api.open-meteo.com/v1/elevation"
        private const val TIMEOUT_SECONDS = 5L
        private const val CIRCUIT_BREAKER_COOLDOWN_MS = 300_000L // 5 minutes
        private const val COORD_QUANTIZATION_SCALE = 100_000.0
        private const val HTTP_OK = 200
        private const val HTTP_TOO_MANY_REQUESTS = 429
        private const val HTTP_SERVER_ERROR_MIN = 500
        private const val HTTP_SERVER_ERROR_MAX = 599
        private const val DEFAULT_RETRY_AFTER_SECONDS = 60L
        private const val MILLIS_PER_SECOND = 1000L

        @Volatile
        private var instance: ElevationService? = null

        @JvmStatic
        fun getInstance(): ElevationService {
            return instance ?: synchronized(this) {
                instance ?: ElevationService(
                    AppHttpClient.newBuilder()
                        .connectTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
                        .readTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
                        .writeTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
                        .build()
                ).also { instance = it }
            }
        }

        /**
         * Quantizes a geographical coordinate to 5 decimal places (~1.11m precision).
         * Eliminates microscopic GPS jitter to prevent redundant API queries.
         */
        @JvmStatic
        fun quantizeCoordinate(coord: Double): Double {
            return (coord * COORD_QUANTIZATION_SCALE).roundToLong() / COORD_QUANTIZATION_SCALE
        }

        @JvmStatic
        fun formatQuantized(coord: Double): String {
            return String.format(Locale.US, "%.5f", quantizeCoordinate(coord))
        }
    }

    @Volatile
    private var circuitBreakerOpenUntilMs: Long = 0L

    @VisibleForTesting
    fun resetCircuitBreaker() {
        circuitBreakerOpenUntilMs = 0L
    }

    @VisibleForTesting
    fun isCircuitBreakerOpen(): Boolean {
        return System.currentTimeMillis() < circuitBreakerOpenUntilMs
    }

    /**
     * Synchronously fetches the topographic elevation for a single coordinate point.
     * Must be called from a background thread (e.g., [Dispatchers.IO]).
     */
    @Suppress("TooGenericExceptionCaught")
    fun fetchElevation(latitude: Double, longitude: Double): ElevationResult {
        if (System.currentTimeMillis() < circuitBreakerOpenUntilMs) {
            Log.w(TAG, "Circuit breaker is OPEN. Skipping outbound elevation query.")
            return ElevationResult.CircuitBreakerOpen
        }

        val qLat = formatQuantized(latitude)
        val qLng = formatQuantized(longitude)
        val request = buildElevationRequest("$baseUrl?latitude=$qLat&longitude=$qLng")

        return try {
            client.newCall(request).execute().use { response ->
                handleSingleResponse(
                    code = response.code,
                    retryHeader = response.header("Retry-After"),
                    body = response.body.string(),
                    latitude = latitude,
                    longitude = longitude
                )
            }
        } catch (e: SocketTimeoutException) {
            Log.w(TAG, "Socket timeout fetching elevation for ($qLat, $qLng): ${e.message}")
            ElevationResult.NetworkError("Connection timed out after ${TIMEOUT_SECONDS}s")
        } catch (e: IOException) {
            Log.w(TAG, "I/O error fetching elevation for ($qLat, $qLng): ${e.message}")
            ElevationResult.NetworkError(e.message ?: "I/O Network Exception")
        } catch (e: Exception) {
            Log.e(TAG, "Unexpected error fetching elevation: ${e.message}", e)
            ElevationResult.NetworkError(e.message ?: "Unexpected Exception")
        }
    }

    private fun buildElevationRequest(url: String): Request = Request.Builder()
        .url(url)
        .header("User-Agent", "aTrainingTracker/Android")
        .build()

    private fun handleSingleResponse(
        code: Int,
        retryHeader: String?,
        body: String?,
        latitude: Double,
        longitude: Double
    ): ElevationResult = when (code) {
        HTTP_OK -> parseSingleElevationBody(body, latitude, longitude)
        HTTP_TOO_MANY_REQUESTS -> recordRateLimit(retryHeader, logMessage = true)
        in HTTP_SERVER_ERROR_MIN..HTTP_SERVER_ERROR_MAX -> {
            circuitBreakerOpenUntilMs = System.currentTimeMillis() + CIRCUIT_BREAKER_COOLDOWN_MS
            Log.w(TAG, "Open-Meteo server error ($code). Circuit breaker tripped for 5 minutes.")
            ElevationResult.ServerError(code)
        }
        else -> ElevationResult.ServerError(code)
    }

    private fun parseSingleElevationBody(body: String?, latitude: Double, longitude: Double): ElevationResult {
        if (body.isNullOrBlank()) {
            return ElevationResult.NetworkError("Empty response body from elevation API")
        }
        val elevationArray = JSONObject(body).optJSONArray("elevation")
        val hasEntry = elevationArray != null && elevationArray.length() > 0 && !elevationArray.isNull(0)
        return if (hasEntry) {
            ElevationResult.Success(
                elevationMeters = elevationArray.getDouble(0),
                latitude = quantizeCoordinate(latitude),
                longitude = quantizeCoordinate(longitude)
            )
        } else {
            ElevationResult.NetworkError("Invalid or missing elevation array in JSON response: $body")
        }
    }

    private fun recordRateLimit(retryHeader: String?, logMessage: Boolean): ElevationResult {
        val backoffSeconds = retryHeader?.toLongOrNull() ?: DEFAULT_RETRY_AFTER_SECONDS
        circuitBreakerOpenUntilMs = System.currentTimeMillis() + (backoffSeconds * MILLIS_PER_SECOND)
        if (logMessage) {
            Log.w(TAG, "Open-Meteo rate limit (429) hit. Backoff for $backoffSeconds seconds.")
        }
        return ElevationResult.RateLimited(backoffSeconds)
    }

    /**
     * Asynchronously fetches the topographic elevation using Kotlin Coroutines on [Dispatchers.IO].
     */
    suspend fun getElevationAsync(latitude: Double, longitude: Double): ElevationResult =
        withContext(Dispatchers.IO) {
            fetchElevation(latitude, longitude)
        }

    /**
     * Fetches elevations for multiple coordinate points in a single HTTP request.
     * Useful for batch healing legacy locations.
     */
    @Suppress("TooGenericExceptionCaught")
    fun fetchBatchElevations(coordinates: List<LatLng>): ElevationResult = when {
        coordinates.isEmpty() -> ElevationResult.BatchSuccess(emptyList())
        System.currentTimeMillis() < circuitBreakerOpenUntilMs -> {
            Log.w(TAG, "Circuit breaker is OPEN. Skipping batch elevation query.")
            ElevationResult.CircuitBreakerOpen
        }
        else -> {
            val latString = coordinates.joinToString(",") { formatQuantized(it.latitude) }
            val lngString = coordinates.joinToString(",") { formatQuantized(it.longitude) }
            val request = buildElevationRequest("$baseUrl?latitude=$latString&longitude=$lngString")
            try {
                client.newCall(request).execute().use { response ->
                    handleBatchResponse(response.code, response.header("Retry-After"), response.body.string())
                }
            } catch (e: Exception) {
                Log.w(TAG, "Error fetching batch elevations: ${e.message}")
                ElevationResult.NetworkError(e.message ?: "Batch Elevation Exception")
            }
        }
    }

    private fun handleBatchResponse(code: Int, retryHeader: String?, body: String?): ElevationResult = when (code) {
        HTTP_OK -> parseBatchElevationBody(body)
        HTTP_TOO_MANY_REQUESTS -> recordRateLimit(retryHeader, logMessage = false)
        in HTTP_SERVER_ERROR_MIN..HTTP_SERVER_ERROR_MAX -> {
            circuitBreakerOpenUntilMs = System.currentTimeMillis() + CIRCUIT_BREAKER_COOLDOWN_MS
            ElevationResult.ServerError(code)
        }
        else -> ElevationResult.ServerError(code)
    }

    private fun parseBatchElevationBody(body: String?): ElevationResult = if (body.isNullOrBlank()) {
        ElevationResult.NetworkError("Empty response body from batch elevation API")
    } else {
        val elevationArray = JSONObject(body).optJSONArray("elevation")
        if (elevationArray == null) {
            ElevationResult.NetworkError("Invalid or missing elevation array in JSON response: $body")
        } else {
            val elevations = ArrayList<Double?>(elevationArray.length())
            for (i in 0 until elevationArray.length()) {
                elevations.add(if (elevationArray.isNull(i)) null else elevationArray.getDouble(i))
            }
            ElevationResult.BatchSuccess(elevations)
        }
    }

    /**
     * Asynchronously fetches batch elevations on [Dispatchers.IO].
     */
    suspend fun getBatchElevationsAsync(coordinates: List<LatLng>): ElevationResult =
        withContext(Dispatchers.IO) {
            fetchBatchElevations(coordinates)
        }
}
