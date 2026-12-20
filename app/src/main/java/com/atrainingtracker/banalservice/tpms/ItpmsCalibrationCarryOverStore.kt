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

package com.atrainingtracker.banalservice.tpms

import android.content.Context
import android.content.SharedPreferences

/**
 * Lightweight `SharedPreferences` carry-over store for unfinished `250 m` iTPMS calibration blocks
 * across short rides (`REQ-SEN-041.2`, `ATT-10035`). Keyed strictly by `"carryover_<devId>_<eqId>"`
 * with locale-independent `Double.toString()` encoding, `14-day` TTL, and zero SQLite migrations.
 */
@Suppress("TooGenericExceptionCaught")
object ItpmsCalibrationCarryOverStore {
    const val PREFS_NAME = "itpms_calibration_carryover"
    const val TTL_MS: Long = 14L * 24L * 60L * 60L * 1000L

    private const val FORMAT_VERSION = "v1"
    private const val KEY_PREFIX = "carryover"
    private const val KEY_SEPARATOR = '_'
    private const val FIELD_SEPARATOR = '|'
    private const val BLOCK_SEPARATOR = ','
    private const val PAIR_SEPARATOR = ':'
    private const val EXPECTED_KEY_TOKENS = 3
    private const val EXPECTED_PAYLOAD_TOKENS = 3
    private const val EXPECTED_PAIR_TOKENS = 2
    private val ioLock = Any()

    internal data class CarryOverRecord(
        val blocks: List<IndirectTpmsEstimator.CalibrationBlock>,
        val updatedAtMs: Long
    )

    internal fun buildKey(deviceId: Long, equipmentId: Long): String? =
        if (deviceId > 0L && equipmentId > 0L) "$KEY_PREFIX$KEY_SEPARATOR$deviceId$KEY_SEPARATOR$equipmentId" else null

    internal fun parseKey(key: String): Pair<Long, Long>? {
        val parts = key.split(KEY_SEPARATOR)
        val devId = if (parts.size == EXPECTED_KEY_TOKENS && parts[0] == KEY_PREFIX) {
            parts[1].toLongOrNull()?.takeIf { it > 0L }
        } else null
        val eqId = if (devId != null) parts[2].toLongOrNull()?.takeIf { it > 0L } else null
        return if (devId != null && eqId != null) Pair(devId, eqId) else null
    }

    internal fun encodePayload(blocks: List<IndirectTpmsEstimator.CalibrationBlock>, updatedAtMs: Long): String? {
        val valid = if (updatedAtMs > 0L) {
            blocks.filter(::isValidBlock).takeLast(IndirectTpmsEstimator.MAX_CALIBRATION_BLOCKS)
        } else emptyList()
        return if (valid.isEmpty()) null else {
            val encoded = valid.joinToString(BLOCK_SEPARATOR.toString()) { b ->
                "${b.circumferenceMeters}$PAIR_SEPARATOR${b.weight}"
            }
            "$FORMAT_VERSION$FIELD_SEPARATOR$updatedAtMs$FIELD_SEPARATOR$encoded"
        }
    }

    internal fun decodePayload(raw: String?): CarryOverRecord? {
        val parts = raw?.takeIf { it.isNotBlank() }?.split(FIELD_SEPARATOR)
        val updatedAtMs = if (parts != null && parts.size == EXPECTED_PAYLOAD_TOKENS && parts[0] == FORMAT_VERSION) {
            parts[1].toLongOrNull()?.takeIf { it > 0L }
        } else null
        val blocks = if (updatedAtMs != null && parts != null) decodeBlocks(parts[2]) else null
        return if (updatedAtMs != null && blocks != null) CarryOverRecord(blocks, updatedAtMs) else null
    }

    private fun decodeBlocks(encoded: String): List<IndirectTpmsEstimator.CalibrationBlock>? {
        val tokens = encoded.split(BLOCK_SEPARATOR)
        var valid = tokens.isNotEmpty() && tokens.size <= IndirectTpmsEstimator.MAX_CALIBRATION_BLOCKS
        val result = ArrayList<IndirectTpmsEstimator.CalibrationBlock>(tokens.size)
        for (token in tokens) {
            if (!valid) break
            val pair = token.split(PAIR_SEPARATOR)
            val block = if (pair.size == EXPECTED_PAIR_TOKENS) {
                val c = pair[0].toDoubleOrNull(); val w = pair[1].toDoubleOrNull()
                if (c != null && w != null) IndirectTpmsEstimator.CalibrationBlock(c, w) else null
            } else null
            if (block != null && isValidBlock(block)) result.add(block) else valid = false
        }
        return if (valid && result.isNotEmpty()) result else null
    }

    /** Loads unexpired carry-over blocks for `(deviceId, equipmentId)`, deleting stale/malformed entries. */
    fun load(
        context: Context?,
        deviceId: Long,
        equipmentId: Long,
        nowMs: Long = System.currentTimeMillis()
    ): List<IndirectTpmsEstimator.CalibrationBlock> {
        val key = buildKey(deviceId, equipmentId) ?: return emptyList()
        return synchronized(ioLock) {
            val prefs = getPrefs(context)
            val raw = prefs?.let { p -> runCatching { p.getString(key, null) }.getOrNull() }
            if (prefs == null || raw == null) emptyList() else {
                val record = decodePayload(raw)
                if (record == null || record.updatedAtMs <= 0L || (nowMs - record.updatedAtMs) > TTL_MS) {
                    runCatching { prefs.edit().remove(key).apply() }
                    emptyList()
                } else record.blocks
            }
        }
    }

    /** Persists valid blocks for `(deviceId, equipmentId)`, or removes the key if filtered blocks are empty. */
    fun save(
        context: Context?,
        deviceId: Long,
        equipmentId: Long,
        blocks: List<IndirectTpmsEstimator.CalibrationBlock>,
        updatedAtMs: Long = System.currentTimeMillis()
    ) {
        val key = buildKey(deviceId, equipmentId) ?: return
        synchronized(ioLock) {
            val prefs = getPrefs(context) ?: return@synchronized
            val payload = encodePayload(blocks, updatedAtMs)
            runCatching {
                if (payload == null) prefs.edit().remove(key).apply()
                else prefs.edit().putString(key, payload).apply()
            }
        }
    }

    /** Clears persisted carry-over blocks for the exact `(deviceId, equipmentId)` pair. */
    fun clear(context: Context?, deviceId: Long, equipmentId: Long) {
        val key = buildKey(deviceId, equipmentId) ?: return
        synchronized(ioLock) { getPrefs(context)?.let { p -> runCatching { p.edit().remove(key).apply() } } }
    }

    /**
     * Atomically clears carry-over for `(deviceId, equipmentId)` when absent, malformed, or last
     * updated `<= maxUpdatedAtMs`, preserving newer blocks from a subsequent ride (`REQ-SEN-049.3`).
     */
    fun clearIfNotNewerThan(
        context: Context?, deviceId: Long, equipmentId: Long, maxUpdatedAtMs: Long
    ): Boolean {
        val key = buildKey(deviceId, equipmentId) ?: return false
        return synchronized(ioLock) {
            val prefs = getPrefs(context) ?: return@synchronized false
            val raw = runCatching { prefs.getString(key, null) }.getOrNull() ?: return@synchronized true
            val record = decodePayload(raw)
            if (record != null && record.updatedAtMs > maxUpdatedAtMs) false else {
                runCatching { prefs.edit().remove(key).apply() }; true
            }
        }
    }
    /** Atomically removes all carry-over entries matching exact [deviceId] across all bikes. */
    fun clearForDevice(context: Context?, deviceId: Long) {
        if (deviceId > 0L) clearMatchingKeys(context) { it.first == deviceId }
    }
    /** Atomically removes all carry-over entries matching exact [equipmentId] across all devices. */
    fun clearForEquipment(context: Context?, equipmentId: Long) {
        if (equipmentId > 0L) clearMatchingKeys(context) { it.second == equipmentId }
    }

    private fun clearMatchingKeys(context: Context?, predicate: (Pair<Long, Long>) -> Boolean) {
        synchronized(ioLock) {
            val prefs = getPrefs(context) ?: return@synchronized
            runCatching {
                val matched = prefs.all.keys.filter { k -> parseKey(k)?.let(predicate) == true }
                if (matched.isNotEmpty()) {
                    val editor = prefs.edit()
                    matched.forEach { editor.remove(it) }
                    editor.apply()
                }
            }
        }
    }

    private fun getPrefs(context: Context?): SharedPreferences? {
        val target = runCatching { context?.applicationContext ?: context }.getOrNull() ?: return null
        return runCatching { target.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }.getOrNull()
    }

    private fun isValidBlock(block: IndirectTpmsEstimator.CalibrationBlock): Boolean {
        val c = block.circumferenceMeters
        val inRange = c in IndirectTpmsEstimator.MIN_VALID_CIRCUMFERENCE_METERS..
            IndirectTpmsEstimator.MAX_VALID_CIRCUMFERENCE_METERS
        return c.isFinite() && inRange && block.weight.isFinite() && block.weight > 0.0
    }
}
