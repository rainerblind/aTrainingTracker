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

package com.atrainingtracker.banalservice.devices.radar

import android.content.Context
import android.os.Build
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** Cached GATT light-control capability for a BLE radar peripheral (`REQ-CON-077.1`, `REQ-CON-077.4`). */
data class RadarHardwareCapability(
    val hasRearVueControl: Boolean,
    val isStvzo: Boolean
) {
    val supportsHardwareThreatFlash: Boolean
        get() = hasRearVueControl && !isStvzo
}

/**
 * MAC-keyed cache of discovered BLE radar GATT capabilities (`ATT-10606`).
 * Persists in `SharedPreferences` for offline `EditDeviceDialog` gating; safe in plain-JVM tests.
 */
object RadarHardwareCapabilityStore {
    private const val PREFS_NAME = "radar_hw_capabilities"
    private const val KEY_PREFIX_REARVUE = "rv_"
    private const val KEY_PREFIX_STVZO = "stvzo_"

    private val memoryCache = ConcurrentHashMap<String, RadarHardwareCapability>()

    @JvmStatic
    fun record(context: Context?, macAddress: String?, hasRearVueControl: Boolean, isStvzo: Boolean) {
        val key = normalizeMac(macAddress) ?: return
        memoryCache[key] = RadarHardwareCapability(hasRearVueControl, isStvzo)
        if (context == null || Build.VERSION.SDK_INT == 0) return
        runCatching {
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_PREFIX_REARVUE + key, hasRearVueControl)
                .putBoolean(KEY_PREFIX_STVZO + key, isStvzo)
                .apply()
        }
    }

    @JvmStatic
    fun lookup(context: Context?, macAddress: String?): RadarHardwareCapability? {
        val key = normalizeMac(macAddress) ?: return null
        return memoryCache[key] ?: readPersistedCapability(context, key)?.also { memoryCache[key] = it }
    }

    private fun readPersistedCapability(context: Context?, key: String): RadarHardwareCapability? =
        if (context == null || Build.VERSION.SDK_INT == 0) {
            null
        } else {
            runCatching {
                val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val rvKey = KEY_PREFIX_REARVUE + key
                if (prefs.contains(rvKey)) {
                    RadarHardwareCapability(
                        hasRearVueControl = prefs.getBoolean(rvKey, false),
                        isStvzo = prefs.getBoolean(KEY_PREFIX_STVZO + key, false)
                    )
                } else {
                    null
                }
            }.getOrNull()
        }

    /**
     * Offline heuristic for uncached BLE radar records (covers truncated BLE names like `"RearVue8"`
     * while excluding known StVZO identifiers, `REQ-CON-077.4`).
     */
    @JvmStatic
    fun isLikelyNonStvzoRearVueName(deviceName: String?): Boolean {
        val upper = deviceName?.trim()?.uppercase(Locale.US)
        return upper != null &&
            upper.contains("REARVUE") &&
            !upper.contains("STVZO") &&
            !upper.contains("010-03180-10") &&
            !upper.contains("RTL516") &&
            !upper.contains("RVR316")
    }

    @JvmStatic
    fun clearForTesting(context: Context? = null) {
        memoryCache.clear()
        if (context == null || Build.VERSION.SDK_INT == 0) return
        runCatching {
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().clear().apply()
        }
    }

    private fun normalizeMac(macAddress: String?): String? =
        macAddress?.trim()?.uppercase(Locale.US)?.takeIf { it.isNotEmpty() }
}
