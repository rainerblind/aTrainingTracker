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

package com.atrainingtracker.banalservice.devices.bluetooth_le

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.le.ScanResult
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import androidx.annotation.VisibleForTesting
import com.atrainingtracker.banalservice.BANALService
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Lock-free learned BLE peripheral address-type store (`ADDRESS_TYPE_PUBLIC` vs
 * `ADDRESS_TYPE_RANDOM`) backed by lightweight [SharedPreferences] (`REQ-CON-070.2`, `ATT-10433`).
 *
 * Persists explicit string tokens (`"PUBLIC"` / `"RANDOM"`) via [SharedPreferences.Editor.apply]
 * (immune to relaxed-MockK `getInt() == 0` collisions), learns authoritative types from API 35+
 * [BluetoothDevice.getAddressType] or confirmed direct `getRemoteLeDevice()` connects, and
 * alternates `RANDOM <-> PUBLIC` on failed direct connects for unconfirmed MACs in `0xC0..0xFF`.
 */
@Suppress("TooGenericExceptionCaught")
object BleAddressTypeStore {

    const val ADDRESS_TYPE_UNKNOWN = -1
    internal const val PREFS_NAME = "ble_address_types_v1"
    private const val TOKEN_PUBLIC = "PUBLIC"
    private const val TOKEN_RANDOM = "RANDOM"

    private val confirmedTypes = ConcurrentHashMap<String, Int>()
    private val lastFailedDirectTypes = ConcurrentHashMap<String, Int>()

    /** Resolves BLE address type (`PUBLIC`/`RANDOM`) for `getRemoteLeDevice()` on API 33+. */
    @JvmStatic
    fun resolveAddressTypeForConnect(context: Context?, macAddress: String?): Int {
        val normMac = normalizeMac(macAddress)
        val persisted = if (normMac != null) getPersistedAddressType(context, normMac) else ADDRESS_TYPE_UNKNOWN
        return when {
            isValidAddressType(persisted) -> persisted
            normMac != null && lastFailedDirectTypes[normMac] != null ->
                oppositeAddressType(lastFailedDirectTypes[normMac]!!)
            MyBTLEDevice.isRandomStaticAddress(normMac ?: macAddress) -> BluetoothDevice.ADDRESS_TYPE_RANDOM
            else -> BluetoothDevice.ADDRESS_TYPE_PUBLIC
        }
    }

    /** Returns confirmed persisted address type (`PUBLIC`/`RANDOM`), or [ADDRESS_TYPE_UNKNOWN]. */
    @JvmStatic
    fun getPersistedAddressType(context: Context?, macAddress: String?): Int {
        val normMac = normalizeMac(macAddress) ?: return ADDRESS_TYPE_UNKNOWN
        val cached = confirmedTypes[normMac]
        return if (cached != null && isValidAddressType(cached)) {
            cached
        } else {
            val parsed = parseToken(readTokenSafely(context, normMac))
            if (isValidAddressType(parsed)) confirmedTypes[normMac] = parsed
            parsed
        }
    }

    /** Persists a confirmed `PUBLIC`/`RANDOM` address type and clears direct-failure alternation. */
    @JvmStatic
    fun recordConfirmedAddressType(context: Context?, macAddress: String?, addressType: Int) {
        val normMac = normalizeMac(macAddress) ?: return
        if (!isValidAddressType(addressType)) return
        confirmedTypes[normMac] = addressType
        lastFailedDirectTypes.remove(normMac)
        writeTokenSafely(context, normMac, toToken(addressType))
    }

    /** Records a failed direct connect attempt for an unconfirmed MAC so the next retry alternates. */
    @JvmStatic
    fun recordDirectConnectFailure(macAddress: String?, attemptedAddressType: Int) {
        val normMac = normalizeMac(macAddress) ?: return
        if (isValidAddressType(attemptedAddressType) && !confirmedTypes.containsKey(normMac)) {
            lastFailedDirectTypes[normMac] = attemptedAddressType
        }
    }

    /** Learns authoritative `PUBLIC`/`RANDOM` address type from API 35+ `BluetoothDevice.getAddressType()`. */
    @JvmStatic
    @JvmOverloads
    @SuppressLint("MissingPermission", "NewApi")
    fun recordFromBluetoothDevice(
        context: Context?,
        device: BluetoothDevice?,
        sdkInt: Int = Build.VERSION.SDK_INT
    ) {
        if (device == null || sdkInt < Build.VERSION_CODES.VANILLA_ICE_CREAM) return
        if (context != null && !BANALService.hasBluetoothConnectPermission(context, sdkInt)) return
        val address = try { device.address } catch (_: Throwable) { null }
        val addrType = try { device.addressType } catch (_: Throwable) { ADDRESS_TYPE_UNKNOWN }
        if (isValidAddressType(addrType)) recordConfirmedAddressType(context, address, addrType)
    }

    /** Convenience wrapper to learn API 35+ address type from a BLE [ScanResult]. */
    @JvmStatic
    @JvmOverloads
    fun recordFromScanResult(
        context: Context?,
        result: ScanResult?,
        sdkInt: Int = Build.VERSION.SDK_INT
    ) {
        recordFromBluetoothDevice(context, result?.device, sdkInt)
    }

    /** Clears in-memory and optional [SharedPreferences] state strictly for isolated unit tests. */
    @VisibleForTesting
    @JvmStatic
    @JvmOverloads
    fun clearForTesting(context: Context? = null) {
        confirmedTypes.clear()
        lastFailedDirectTypes.clear()
        if (context != null) {
            try { openPrefs(context)?.edit()?.clear()?.apply() } catch (_: Throwable) { }
        }
    }

    internal fun isValidAddressType(addressType: Int): Boolean =
        addressType == BluetoothDevice.ADDRESS_TYPE_PUBLIC ||
            addressType == BluetoothDevice.ADDRESS_TYPE_RANDOM

    private fun oppositeAddressType(addressType: Int): Int =
        if (addressType == BluetoothDevice.ADDRESS_TYPE_RANDOM) BluetoothDevice.ADDRESS_TYPE_PUBLIC
        else BluetoothDevice.ADDRESS_TYPE_RANDOM

    private fun normalizeMac(macAddress: String?): String? =
        macAddress?.trim()?.takeIf { it.isNotEmpty() }?.uppercase(Locale.ROOT)

    private fun toToken(addressType: Int): String =
        if (addressType == BluetoothDevice.ADDRESS_TYPE_RANDOM) TOKEN_RANDOM else TOKEN_PUBLIC

    private fun parseToken(token: String?): Int = when (token) {
        TOKEN_PUBLIC -> BluetoothDevice.ADDRESS_TYPE_PUBLIC
        TOKEN_RANDOM -> BluetoothDevice.ADDRESS_TYPE_RANDOM
        else -> ADDRESS_TYPE_UNKNOWN
    }

    private fun openPrefs(context: Context?): SharedPreferences? =
        if (context == null) null else try {
            (context.applicationContext ?: context).getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        } catch (_: Throwable) { null }

    private fun readTokenSafely(context: Context?, normMac: String): String? = try {
        val prefs = openPrefs(context)
        val raw = prefs?.getString(normMac, null)
        if (raw == TOKEN_PUBLIC || raw == TOKEN_RANDOM) raw else {
            val fromAll = prefs?.all?.get(normMac) as? String
            if (fromAll == TOKEN_PUBLIC || fromAll == TOKEN_RANDOM) fromAll else null
        }
    } catch (_: Throwable) { null }

    private fun writeTokenSafely(context: Context?, normMac: String, token: String) {
        try { openPrefs(context)?.edit()?.putString(normMac, token)?.apply() } catch (_: Throwable) { }
    }
}
