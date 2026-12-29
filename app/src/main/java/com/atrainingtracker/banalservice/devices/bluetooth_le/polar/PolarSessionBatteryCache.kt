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

@file:Suppress("PackageNaming")

package com.atrainingtracker.banalservice.devices.bluetooth_le.polar

import com.atrainingtracker.banalservice.devices.bluetooth_le.BleDisStringSanitizer
import com.polar.sdk.api.PolarBleApi
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

internal const val MIN_POLAR_BATTERY_LEVEL = 0
internal const val MAX_POLAR_BATTERY_LEVEL = 100

internal fun isValidPolarBatteryLevel(level: Int): Boolean = level in MIN_POLAR_BATTERY_LEVEL..MAX_POLAR_BATTERY_LEVEL

/** Lock-free alias-aware battery cache for shared [PolarBleApi] sessions (`ATT-10014`, `REQ-CON-066.1`). */
internal class PolarSessionBatteryCache {
    private data class Entry(val level: Int, val seq: Long)

    private val levels = ConcurrentHashMap<String, Entry>()
    private val sequence = AtomicLong(0L)

    private fun normalize(id: String): String = BleDisStringSanitizer.sanitize(id)?.uppercase(Locale.ROOT).orEmpty()

    fun record(aliases: Collection<String>, level: Int) {
        if (!isValidPolarBatteryLevel(level)) return
        val normalized = aliases.mapNotNull { id -> normalize(id).takeIf { it.isNotEmpty() } }
        if (normalized.isEmpty()) return
        val entry = Entry(level = level, seq = sequence.incrementAndGet())
        for (alias in normalized) levels[alias] = entry
    }

    fun getLatest(aliases: Collection<String>): Int? {
        var latest: Entry? = null
        for (raw in aliases) {
            val candidate = normalize(raw).takeIf { it.isNotEmpty() }?.let { levels[it] }
            if (candidate != null && (latest == null || candidate.seq > latest.seq)) latest = candidate
        }
        return latest?.level
    }

    fun clear(aliases: Collection<String>) {
        for (raw in aliases) normalize(raw).takeIf { it.isNotEmpty() }?.let { levels.remove(it) }
    }

    fun clearAll() = levels.clear()
}

/** Best-effort SDK fallback querying `PolarBleApi.getBatteryLevel(id)` (`ATT-10014`, `REQ-CON-066.2`). */
@Suppress("TooGenericExceptionCaught")
internal fun resolveBatteryLevelFromSdk(api: PolarBleApi?, candidates: Collection<String>): Int? {
    if (api == null) return null
    return candidates.asSequence()
        .filter { it.isNotBlank() }
        .map { id -> try { api.getBatteryLevel(id) } catch (_: Throwable) { -1 } }
        .firstOrNull(::isValidPolarBatteryLevel)
}
