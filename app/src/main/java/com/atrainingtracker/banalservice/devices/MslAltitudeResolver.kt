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
 * along with this program.  If not, see <https://www.gnu.org/licenses/gpl-3.0/>.
 */

package com.atrainingtracker.banalservice.devices

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.altitude.AltitudeConverter
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.annotation.VisibleForTesting
import androidx.core.location.LocationCompat
import com.atrainingtracker.banalservice.odometry.ExtendedRtsOdometrySmoother
import com.atrainingtracker.trainingtracker.routes.GeoUtils
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Shared 4-tier Mean Sea Level (MSL) altitude resolver (`REQ-FIL-076.3`, `ATT-10321`):
 * (1) Platform [LocationCompat.getMslAltitudeMeters] (checked before `hasAltitude()`),
 * (2) API 34+ shared [AltitudeConverter] via non-mutating `Location(loc)` copies & async warm-up,
 * (3a) Co-located `<= 50 km` cached regional geoid undulation,
 * (3b) Offline global bilinear [Egm96GeoidModel] (full API 26–33 & cold/offline API 34+ parity).
 */
@Suppress("TooGenericExceptionCaught", "MagicNumber", "ReturnCount")
object MslAltitudeResolver {

    internal const val MAX_GEOID_CACHE_DISTANCE_M = 50_000.0
    internal const val MIN_PLAUSIBLE_UNDULATION_M = -120.0
    internal const val MAX_PLAUSIBLE_UNDULATION_M = 100.0
    internal data class GeoidUndulationSample(val lat: Double, val lon: Double, val undulationMeters: Double)
    @Volatile private var cachedGeoid: GeoidUndulationSample? = null
    private val warmUpInFlight = AtomicBoolean(false)
    private val warmUpExecutor: ExecutorService by lazy {
        Executors.newSingleThreadExecutor { r -> Thread(r, "att-msl-geoid-warmup").apply { isDaemon = true } }
    }
    @VisibleForTesting internal var api35ConverterOverrideForTest: ((Location) -> Double?)? = null
    @VisibleForTesting internal fun resetCacheForTest() {
        cachedGeoid = null; warmUpInFlight.set(false); api35ConverterOverrideForTest = null
    }
    @VisibleForTesting internal fun cachedGeoidUndulationForTest(): Double? = cachedGeoid?.undulationMeters

    /** Resolves finite MSL altitude (m) without mutating [location] or doing main-thread I/O. */
    @JvmStatic @JvmOverloads @SuppressLint("NewApi")
    fun resolveMslAltitudeMeters(location: Location, context: Context? = null, sdkInt: Int = Build.VERSION.SDK_INT):
        Double? {
        extractPlatformMslAltitude(location)?.let { msl ->
            safeDouble { if (location.hasAltitude()) location.altitude else Double.NaN }?.let { wgs ->
                cacheObservedUndulation(location, wgs - msl)
            }
            return msl
        }
        return resolveFromEllipsoid(location, context, sdkInt)
    }

    @SuppressLint("NewApi")
    private fun resolveFromEllipsoid(location: Location, context: Context?, sdkInt: Int): Double? {
        val rawWgs = if (safeHasAltitude(location)) safeDouble { location.altitude } else null
        val lat = safeDouble { location.latitude }
        val lon = safeDouble { location.longitude }
        val hasInputs = rawWgs != null && lat != null && lon != null
        if (!hasInputs || !ExtendedRtsOdometrySmoother.hasValidGnssFix(lat!!, lon!!)) return null
        resolveApi35Msl(location, sdkInt)?.let { tier2 ->
            cacheUndulationValues(lat, lon, rawWgs!! - tier2); return tier2
        }
        return resolveCachedOrOfflineEgm96(location, context, sdkInt, lat, lon, rawWgs!!)
    }

    @SuppressLint("NewApi")
    private fun resolveApi35Msl(location: Location, sdkInt: Int): Double? =
        api35ConverterOverrideForTest?.invoke(location)?.takeIf { it.isFinite() } ?: if (
            sdkInt >= Build.VERSION_CODES.VANILLA_ICE_CREAM
        ) Api34AltitudeConverterHelper.tryConvertNonMutating(location) else null

    private fun resolveCachedOrOfflineEgm96(
        location: Location, context: Context?, sdkInt: Int, lat: Double, lon: Double, rawWgs: Double
    ): Double? {
        val cached = cachedGeoid
        val withinCache = cached != null &&
            GeoUtils.haversineDistanceMeters(lat, lon, cached.lat, cached.lon) <= MAX_GEOID_CACHE_DISTANCE_M
        if (sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && context != null && !withinCache) {
            scheduleApi34WarmUp(context, location, lat, lon, rawWgs)
        }
        val undulation = if (withinCache && cached != null) cached.undulationMeters
        else Egm96GeoidModel.undulationMeters(lat, lon)
        return if (undulation.isFinite()) rawWgs - undulation else null
    }

    private fun extractPlatformMslAltitude(location: Location): Double? = try {
        if (LocationCompat.hasMslAltitude(location)) {
            LocationCompat.getMslAltitudeMeters(location).takeIf { it.isFinite() }
        } else null
    } catch (_: Throwable) { null }
    private fun safeHasAltitude(location: Location): Boolean =
        try { location.hasAltitude() } catch (_: Throwable) { false }
    private fun cacheObservedUndulation(location: Location, undulationM: Double) {
        val lat = safeDouble { location.latitude } ?: return
        val lon = safeDouble { location.longitude } ?: return
        if (ExtendedRtsOdometrySmoother.hasValidGnssFix(lat, lon)) cacheUndulationValues(lat, lon, undulationM)
    }
    private fun cacheUndulationValues(lat: Double, lon: Double, undulationM: Double) {
        if (undulationM.isFinite() && undulationM in MIN_PLAUSIBLE_UNDULATION_M..MAX_PLAUSIBLE_UNDULATION_M) {
            cachedGeoid = GeoidUndulationSample(lat, lon, undulationM)
        }
    }

    @SuppressLint("NewApi")
    private fun scheduleApi34WarmUp(context: Context, loc: Location, lat: Double, lon: Double, rawWgs: Double) {
        val appCtx = try { context.applicationContext ?: context } catch (_: Throwable) { context }
        val copy = try { Location(loc) } catch (_: Throwable) { return }
        if (!warmUpInFlight.compareAndSet(false, true)) return
        try {
            warmUpExecutor.execute {
                try {
                    Api34AltitudeConverterHelper.warmUpAndConvert(appCtx, copy)
                        ?.let { cacheUndulationValues(lat, lon, rawWgs - it) }
                } catch (_: Throwable) { /* Tier 3b offline EGM96 remains active */ } finally {
                    warmUpInFlight.set(false)
                }
            }
        } catch (_: Throwable) { warmUpInFlight.set(false) }
    }

    private inline fun safeDouble(block: () -> Double): Double? =
        try { block().takeIf { it.isFinite() } } catch (_: Throwable) { null }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private object Api34AltitudeConverterHelper {
        private val sharedConverter: AltitudeConverter by lazy { AltitudeConverter() }
        @RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
        fun tryConvertNonMutating(location: Location): Double? = try {
            val copy = Location(location)
            if (sharedConverter.tryAddMslAltitudeToLocation(copy) && copy.hasMslAltitude()) {
                copy.mslAltitudeMeters.takeIf { it.isFinite() }
            } else null
        } catch (_: Throwable) { null }
        fun warmUpAndConvert(context: Context, copy: Location): Double? = try {
            sharedConverter.addMslAltitudeToLocation(context, copy)
            if (copy.hasMslAltitude()) copy.mslAltitudeMeters.takeIf { it.isFinite() } else null
        } catch (_: Throwable) { null }
    }
}
