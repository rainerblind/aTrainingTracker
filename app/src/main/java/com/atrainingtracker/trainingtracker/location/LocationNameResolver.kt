/*
 * aTrainingTracker
 * Copyright (C) 2013-2026 Rainer Blind <rainer.blind@gmail.com>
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
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.atrainingtracker.trainingtracker.location

import android.annotation.SuppressLint
import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.os.Build
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.annotation.WorkerThread
import com.atrainingtracker.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume

/**
 * ATT-919 / REQ-UI-165: Resolves human-readable location names for known workout start
 * coordinates via Android [Geocoder], providing clean address formatting with localized
 * coordinate fallbacks.
 */
object LocationNameResolver {
    private const val TAG = "LocationNameResolver"
    const val DEFAULT_GEOCODER_TIMEOUT_MS: Long = 5_000L
    private const val LOOKUP_POOL_THREADS: Int = 2
    private val lookupThreadCounter = AtomicInteger(1)

    @Volatile
    private var timeoutMsOverride: Long? = null

    @Volatile
    private var sdkIntOverride: Int? = null

    @Volatile
    private var geocoderFactoryOverride: ((Context, Locale) -> Geocoder)? = null

    private val blockingLookupExecutor: ExecutorService by lazy {
        Executors.newFixedThreadPool(LOOKUP_POOL_THREADS) { runnable ->
            Thread(runnable, "GeocoderLookup-${lookupThreadCounter.getAndIncrement()}").apply {
                isDaemon = true
            }
        }
    }

    @VisibleForTesting
    internal fun setTimeoutMsForTesting(timeoutMs: Long?) {
        timeoutMsOverride = timeoutMs
    }

    @VisibleForTesting
    internal fun setSdkIntForTesting(sdkInt: Int?) {
        sdkIntOverride = sdkInt
    }

    @VisibleForTesting
    internal fun setGeocoderFactoryForTesting(factory: ((Context, Locale) -> Geocoder)?) {
        geocoderFactoryOverride = factory
    }

    @VisibleForTesting
    internal fun resetForTesting() {
        timeoutMsOverride = null
        sdkIntOverride = null
        geocoderFactoryOverride = null
    }

    private fun effectiveTimeoutMs(): Long =
        timeoutMsOverride?.takeIf { it > 0L } ?: DEFAULT_GEOCODER_TIMEOUT_MS

    private fun effectiveSdkInt(): Int = sdkIntOverride ?: Build.VERSION.SDK_INT

    /**
     * Resolves a human-readable location name for given coordinates via [Geocoder] with a bounded
     * timeout (`5,000 ms` default, `REQ-STB-066.2`). Falls back to localized coordinate formatting
     * if offline, unavailable, timed out, or empty.
     */
    @Suppress("TooGenericExceptionCaught")
    suspend fun resolveLocationName(
        context: Context,
        latitude: Double,
        longitude: Double,
        locale: Locale = Locale.getDefault()
    ): String = withContext(Dispatchers.IO) {
        try {
            if (geocoderFactoryOverride == null && !Geocoder.isPresent()) {
                return@withContext formatFallbackSafe(context, latitude, longitude)
            }
            val geocoder = geocoderFactoryOverride?.invoke(context, locale) ?: Geocoder(context, locale)
            val addresses = getFromLocationBounded(geocoder, latitude, longitude, 1, effectiveTimeoutMs())
            if (!addresses.isNullOrEmpty()) {
                val name = formatAddressName(addresses[0])
                if (!name.isNullOrBlank()) {
                    return@withContext name
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            runCatching { Log.w(TAG, "Failed to reverse geocode ($latitude, $longitude): ${e.message}") }
        }
        formatFallbackSafe(context, latitude, longitude)
    }

    /**
     * Formats an [Address] into a concise, human-readable location name.
     */
    @VisibleForTesting
    fun formatAddressName(address: Address): String? {
        val locality = address.locality?.trim()
        val subLocality = address.subLocality?.trim()
        val thoroughfare = address.thoroughfare?.trim()
        val featureName = address.featureName?.trim()

        // 1. If featureName is meaningful (not purely street number / not identical to thoroughfare)
        if (!featureName.isNullOrEmpty() && featureName != thoroughfare && !featureName.matches(Regex("^\\d+[a-zA-Z]?$"))) {
            return if (!locality.isNullOrEmpty() && !featureName.contains(locality, ignoreCase = true)) {
                "$featureName, $locality"
            } else {
                featureName
            }
        }

        // 2. Thoroughfare + SubLocality or Locality
        if (!thoroughfare.isNullOrEmpty()) {
            val place = subLocality ?: locality
            return if (!place.isNullOrEmpty() && !thoroughfare.contains(place, ignoreCase = true)) {
                "$thoroughfare, $place"
            } else {
                thoroughfare
            }
        }

        // 3. SubLocality + Locality
        if (!subLocality.isNullOrEmpty() && !locality.isNullOrEmpty() && !subLocality.equals(locality, ignoreCase = true)) {
            return "$subLocality, $locality"
        }

        // 4. Locality or Administrative fallbacks
        if (!locality.isNullOrEmpty()) return locality
        if (!subLocality.isNullOrEmpty()) return subLocality
        if (!address.subAdminArea.isNullOrBlank()) return address.subAdminArea
        if (!address.adminArea.isNullOrBlank()) return address.adminArea

        return null
    }

    /**
     * Formats a fallback name using geodetic coordinates.
     */
    fun formatFallback(context: Context, latitude: Double, longitude: Double): String {
        return context.getString(R.string.known_location_unnamed_format, latitude, longitude)
    }

    /**
     * Null/blank/mock-safe coordinate placeholder formatter (`REQ-STB-066.2`).
     * Always returns a non-blank string recognized by [isPlaceholderName].
     */
    @JvmStatic
    @Suppress("TooGenericExceptionCaught")
    fun formatFallbackSafe(context: Context?, latitude: Double, longitude: Double): String {
        if (context != null) {
            try {
                val formatted = formatFallback(context, latitude, longitude)
                if (formatted.isNotBlank()) return formatted
            } catch (_: Exception) {
                // Fall back to deterministic coordinate string in mocked JVM tests
            }
        }
        return String.format(Locale.US, "%.4f, %.4f", latitude, longitude)
    }

    /**
     * Synchronous bounded-timeout resolution for background worker threads (never Main UI or
     * `TrackerService.mDbExecutor`, `REQ-SET-079`, `REQ-STB-066.2`).
     */
    @WorkerThread
    @JvmStatic
    @JvmOverloads
    fun resolveLocationNameBlocking(
        context: Context,
        latitude: Double,
        longitude: Double,
        locale: Locale = Locale.getDefault()
    ): String = kotlinx.coroutines.runBlocking(Dispatchers.IO) {
        resolveLocationName(context, latitude, longitude, locale)
    }

    /**
     * Checks if a location name is an uninformative placeholder that should be upgraded
     * to a resolved human-readable name during legacy healing.
     */
    @JvmStatic
    fun isPlaceholderName(name: String?): Boolean {
        if (name.isNullOrBlank()) return true
        val trimmed = name.trim()
        val lower = trimmed.lowercase(Locale.ROOT)
        return lower.startsWith("auto-learned") ||
                lower.startsWith("internet dem") ||
                lower.startsWith("startort") ||
                lower.startsWith("start location") ||
                lower.startsWith("lieblingsort") ||
                lower.startsWith("favorite location") ||
                lower.startsWith("lieu de départ") ||
                lower.startsWith("ubicación de inicio") ||
                lower.startsWith("posizione di partenza") ||
                lower.startsWith("startlocatie") ||
                lower.startsWith("miejsce startu") ||
                lower.startsWith("local de início") ||
                lower.startsWith("開始地点") ||
                lower == "start" ||
                lower == "starts" ||
                lower == "default" ||
                lower.matches(Regex("^[a-z_]+_start$")) ||
                trimmed.matches(Regex(".*\\(\\s*[-+]?\\d+([.,]\\d+)?\\s*,\\s*[-+]?\\d+([.,]\\d+)?\\s*\\).*")) ||
                trimmed.matches(Regex("^[-+]?\\d+([.,]\\d+)?\\s*,\\s*[-+]?\\d+([.,]\\d+)?$"))
    }

    @SuppressLint("NewApi")
    @Suppress("TooGenericExceptionCaught")
    private suspend fun getFromLocationBounded(
        geocoder: Geocoder,
        latitude: Double,
        longitude: Double,
        maxResults: Int,
        timeoutMs: Long
    ): List<Address>? {
        if (effectiveSdkInt() >= Build.VERSION_CODES.TIRAMISU) {
            return withTimeoutOrNull(timeoutMs) {
                suspendCancellableCoroutine<List<Address>?> { cont ->
                    try {
                        geocoder.getFromLocation(
                            latitude,
                            longitude,
                            maxResults,
                            object : Geocoder.GeocodeListener {
                                override fun onGeocode(addresses: MutableList<Address>) {
                                    if (cont.isActive) cont.resume(addresses)
                                }

                                override fun onError(errorMessage: String?) {
                                    runCatching { Log.w(TAG, "Geocoder async error: $errorMessage") }
                                    if (cont.isActive) cont.resume(null)
                                }
                            }
                        )
                    } catch (e: Exception) {
                        runCatching { Log.w(TAG, "Geocoder API 33+ invocation failed: ${e.message}") }
                        if (cont.isActive) cont.resume(null)
                    }
                }
            }
        }
        return getFromLocationDetachedBlocking(geocoder, latitude, longitude, maxResults, timeoutMs)
    }

    @Suppress("DEPRECATION", "TooGenericExceptionCaught")
    private fun getFromLocationDetachedBlocking(
        geocoder: Geocoder,
        latitude: Double,
        longitude: Double,
        maxResults: Int,
        timeoutMs: Long
    ): List<Address>? {
        val future = try {
            blockingLookupExecutor.submit<List<Address>?> {
                try {
                    geocoder.getFromLocation(latitude, longitude, maxResults)
                } catch (e: IOException) {
                    runCatching { Log.w(TAG, "Geocoder I/O exception: ${e.message}") }
                    null
                }
            }
        } catch (e: Exception) {
            runCatching { Log.w(TAG, "Geocoder lookup executor rejected task: ${e.message}") }
            return null
        }
        return try {
            future.get(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (_: TimeoutException) {
            future.cancel(true)
            runCatching { Log.w(TAG, "Geocoder lookup timed out after ${timeoutMs}ms") }
            null
        } catch (e: InterruptedException) {
            future.cancel(true)
            Thread.currentThread().interrupt()
            runCatching { Log.w(TAG, "Geocoder lookup interrupted: ${e.message}") }
            null
        } catch (e: Exception) {
            future.cancel(true)
            runCatching { Log.w(TAG, "Geocoder lookup failed: ${e.message}") }
            null
        }
    }
}
