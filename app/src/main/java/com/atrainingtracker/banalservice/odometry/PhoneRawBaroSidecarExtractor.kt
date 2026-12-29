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

package com.atrainingtracker.banalservice.odometry

import android.content.Context
import com.atrainingtracker.banalservice.devices.raw.PhoneRawChannel
import com.atrainingtracker.banalservice.devices.raw.PhoneRawTelemetryReader
import com.atrainingtracker.banalservice.devices.raw.PhoneRawTelemetryRow
import com.atrainingtracker.banalservice.devices.raw.RawSensorSidecarFiles
import java.io.File
import java.io.IOException
import kotlin.math.pow

/**
 * Pure-Kotlin streaming extractor deriving 1-Hz centered-median ISA barometric altitudes from
 * `.phone_raw.csv.gz` [PhoneRawChannel.BARO] rows (`REQ-FIL-093.2`, `ATT-10705`).
 */
object PhoneRawBaroSidecarExtractor {

    private const val HALF_BUCKET_MS = 500L
    private const val EARLY_STOP_MARGIN_MS = 2_000L
    private const val MIN_VALID_BUCKETS = 2
    private const val MIN_PRESSURE_HPA = 300.0
    private const val MAX_PRESSURE_HPA = 1200.0
    private const val ISA_SEA_LEVEL_HPA = 1013.25
    private const val ISA_SCALE_ALT_M = 44330.0
    private const val ISA_EXPONENT = 0.19029495718363465
    private const val INITIAL_BUCKET_CAPACITY = 16
    private const val HALF_AVERAGE_WEIGHT = 0.5
    private const val MIN_COVERAGE_DENOM = 2L

    /** Resolves ISA barometric altitude (m) from [row], preferring finite `v1` with `v0` hPa fallback. */
    @JvmStatic
    fun resolveBaroIsaAltitudeM(row: PhoneRawTelemetryRow): Double = when {
        row.v1.isFinite() -> row.v1
        row.v0.isFinite() && row.v0 in MIN_PRESSURE_HPA..MAX_PRESSURE_HPA ->
            (ISA_SCALE_ALT_M * (1.0 - (row.v0 / ISA_SEA_LEVEL_HPA).pow(ISA_EXPONENT)))
                .takeIf { it.isFinite() } ?: Double.NaN
        else -> Double.NaN
    }

    /** Resolves an intact finalized or crash-salvaged sidecar for [baseFileName] and extracts 1-Hz medians. */
    @JvmStatic
    fun extract1HzMedianBaroAltitude(context: Context?, baseFileName: String?, timestampsMs: LongArray): DoubleArray? =
        if (timestampsMs.size < MIN_VALID_BUCKETS) null
        else RawSensorSidecarFiles.resolvePhoneRawSidecar(context, baseFileName)?.let {
            extract1HzMedianBaroAltitude(it, timestampsMs)
        }

    /** Pure-JVM extractor streaming [sidecarFile] via [PhoneRawTelemetryReader.streamRowsWhile]. */
    @JvmStatic
    fun extract1HzMedianBaroAltitude(sidecarFile: File, timestampsMs: LongArray): DoubleArray? {
        if (timestampsMs.size < MIN_VALID_BUCKETS || !sidecarFile.exists() || sidecarFile.length() == 0L) return null
        return try {
            extract1HzMedianBaroAltitudeFromStream(timestampsMs) { onRow ->
                PhoneRawTelemetryReader.streamRowsWhile(sidecarFile, onRow = onRow)
            }
        } catch (_: IOException) { null }
    }

    /** Core streaming aggregator usable directly in pure-JVM tests (`PhoneRawTelemetryRow.fromCsvLine` untouched). */
    internal fun extract1HzMedianBaroAltitudeFromStream(
        timestampsMs: LongArray,
        stream: ((PhoneRawTelemetryRow) -> Boolean) -> Unit
    ): DoubleArray? {
        if (timestampsMs.size < MIN_VALID_BUCKETS) return null
        val aggregator = BucketAggregator(timestampsMs)
        stream { row ->
            if (shouldEarlyStop(row, aggregator.maxTs)) return@stream false
            if (row.channel == PhoneRawChannel.BARO) {
                resolveBaroIsaAltitudeM(row).takeIf { it.isFinite() }?.let { aggregator.add(row.epochMs, it) }
            }
            true
        }
        return aggregator.finalizeOrNull()
    }

    private fun shouldEarlyStop(row: PhoneRawTelemetryRow, maxTs: Long): Boolean {
        val highRate = row.channel == PhoneRawChannel.BARO ||
            row.channel == PhoneRawChannel.ACC || row.channel == PhoneRawChannel.GYRO
        return highRate && maxTs <= Long.MAX_VALUE - EARLY_STOP_MARGIN_MS && row.epochMs > maxTs + EARLY_STOP_MARGIN_MS
    }

    private class BucketAggregator(timestampsMs: LongArray) {
        private val order = if ((1 until timestampsMs.size).all { timestampsMs[it] >= timestampsMs[it - 1] }) {
            IntArray(timestampsMs.size) { it }
        } else timestampsMs.indices.sortedBy { timestampsMs[it] }.toIntArray()
        private val sortedTs = LongArray(timestampsMs.size) { timestampsMs[order[it]] }
        private val buckets = Array<MutableList<Double>?>(timestampsMs.size) { null }
        private var left = 0
        private var prevEpochMs = Long.MIN_VALUE
        val maxTs: Long = sortedTs[sortedTs.size - 1]

        fun add(epochMs: Long, alt: Double) {
            val n = sortedTs.size
            if (epochMs < prevEpochMs) left = findFirstNotBelow(epochMs)
            while (left < n && isPastUpper(epochMs, sortedTs[left])) left++
            prevEpochMs = epochMs
            var p = left
            while (p < n && isAtOrAboveLower(epochMs, sortedTs[p])) {
                val idx = order[p++]
                (buckets[idx] ?: ArrayList<Double>(INITIAL_BUCKET_CAPACITY).also { buckets[idx] = it }).add(alt)
            }
        }

        fun finalizeOrNull(): DoubleArray? {
            val result = DoubleArray(buckets.size) { Double.NaN }
            var valid = 0
            for (i in buckets.indices) {
                val vals = buckets[i]?.takeIf { it.isNotEmpty() } ?: continue
                vals.sort()
                val mid = vals.size ushr 1
                result[i] = if (vals.size and 1 == 1) vals[mid] else HALF_AVERAGE_WEIGHT * (vals[mid - 1] + vals[mid])
                valid++
            }
            return if (valid >= MIN_VALID_BUCKETS && valid.toLong() * MIN_COVERAGE_DENOM >= buckets.size.toLong()) {
                result
            } else null
        }

        private fun findFirstNotBelow(epochMs: Long): Int {
            var lo = 0; var hi = sortedTs.size
            while (lo < hi) {
                val mid = (lo + hi) ushr 1
                if (isPastUpper(epochMs, sortedTs[mid])) lo = mid + 1 else hi = mid
            }
            return lo
        }

        private fun isPastUpper(t: Long, center: Long): Boolean =
            center <= Long.MAX_VALUE - HALF_BUCKET_MS && t >= center + HALF_BUCKET_MS

        private fun isAtOrAboveLower(t: Long, center: Long): Boolean =
            center <= Long.MIN_VALUE + HALF_BUCKET_MS || t >= center - HALF_BUCKET_MS
    }
}
