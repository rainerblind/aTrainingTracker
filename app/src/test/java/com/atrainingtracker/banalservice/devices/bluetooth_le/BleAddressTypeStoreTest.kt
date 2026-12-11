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

import android.Manifest
import android.bluetooth.BluetoothDevice
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/**
 * Unit tests for [BleAddressTypeStore] (`REQ-CON-070.2`, `TST-CON-071.2`, `ATT-10433`).
 */
class BleAddressTypeStoreTest {

    private lateinit var mockContext: Context
    private lateinit var backingPrefs: MutableMap<String, String>
    private lateinit var mockPrefs: SharedPreferences
    private lateinit var mockEditor: SharedPreferences.Editor

    @Before
    fun setUp() {
        BleAddressTypeStore.clearForTesting()
        backingPrefs = HashMap()
        mockContext = mockk(relaxed = true)
        mockPrefs = mockk(relaxed = true)
        mockEditor = mockk(relaxed = true)

        every { mockContext.applicationContext } returns mockContext
        every { mockContext.getSharedPreferences(BleAddressTypeStore.PREFS_NAME, Context.MODE_PRIVATE) } returns mockPrefs
        every { mockPrefs.edit() } returns mockEditor
        every { mockPrefs.getString(any(), any()) } answers {
            backingPrefs[firstArg()] ?: secondArg()
        }
        every { mockPrefs.all } answers { backingPrefs.toMap() }
        every { mockEditor.putString(any(), any()) } answers {
            backingPrefs[firstArg()] = secondArg()
            mockEditor
        }
        every { mockEditor.clear() } answers {
            backingPrefs.clear()
            mockEditor
        }
        every { mockEditor.apply() } returns Unit

        mockkStatic(ContextCompat::class)
        every {
            ContextCompat.checkSelfPermission(any(), Manifest.permission.BLUETOOTH_CONNECT)
        } returns PackageManager.PERMISSION_GRANTED
    }

    @After
    fun tearDown() {
        BleAddressTypeStore.clearForTesting()
        unmockkAll()
    }

    @Tst("TST-CON-071.2")
    @Test
    fun stringTokenPersistenceApi35ValidationAndUnconfirmedAlternation_tstCon071_2() {
        val publicOuiInC0Range = "D0:C6:37:33:67:AA"

        // 1) Relaxed MockK context without stored token must NOT return ADDRESS_TYPE_PUBLIC (0) falsely
        val relaxedCtx = mockk<Context>(relaxed = true)
        assertEquals(
            BleAddressTypeStore.ADDRESS_TYPE_UNKNOWN,
            BleAddressTypeStore.getPersistedAddressType(relaxedCtx, publicOuiInC0Range)
        )
        assertEquals(
            "Unconfirmed 0xD0 MAC must start with REQ-CON-023.1 RANDOM heuristic",
            BluetoothDevice.ADDRESS_TYPE_RANDOM,
            BleAddressTypeStore.resolveAddressTypeForConnect(relaxedCtx, publicOuiInC0Range)
        )

        // 2) Direct-connect failure on unconfirmed MAC alternates RANDOM -> PUBLIC -> RANDOM
        BleAddressTypeStore.recordDirectConnectFailure(publicOuiInC0Range, BluetoothDevice.ADDRESS_TYPE_RANDOM)
        assertEquals(
            BluetoothDevice.ADDRESS_TYPE_PUBLIC,
            BleAddressTypeStore.resolveAddressTypeForConnect(mockContext, publicOuiInC0Range)
        )
        BleAddressTypeStore.recordDirectConnectFailure(publicOuiInC0Range, BluetoothDevice.ADDRESS_TYPE_PUBLIC)
        assertEquals(
            BluetoothDevice.ADDRESS_TYPE_RANDOM,
            BleAddressTypeStore.resolveAddressTypeForConnect(mockContext, publicOuiInC0Range)
        )

        // 3) Confirming PUBLIC persists string token via .apply() and survives in-memory cache clear
        BleAddressTypeStore.recordConfirmedAddressType(mockContext, publicOuiInC0Range, BluetoothDevice.ADDRESS_TYPE_PUBLIC)
        assertEquals("PUBLIC", backingPrefs[publicOuiInC0Range])
        verify(atLeast = 1) { mockEditor.apply() }
        verify(exactly = 0) { mockEditor.commit() }

        // Clear in-memory map ONLY (preserve backingPrefs) -> reads persisted token back!
        BleAddressTypeStore.clearForTesting(context = null)
        assertEquals(
            BluetoothDevice.ADDRESS_TYPE_PUBLIC,
            BleAddressTypeStore.resolveAddressTypeForConnect(mockContext, publicOuiInC0Range)
        )

        // Confirmed MAC ignores subsequent transient failure alternation
        BleAddressTypeStore.recordDirectConnectFailure(publicOuiInC0Range, BluetoothDevice.ADDRESS_TYPE_PUBLIC)
        assertEquals(
            BluetoothDevice.ADDRESS_TYPE_PUBLIC,
            BleAddressTypeStore.resolveAddressTypeForConnect(mockContext, publicOuiInC0Range)
        )

        // 4) API 35+ getAddressType() accepts strictly PUBLIC (0) / RANDOM (1) and rejects UNKNOWN/ANONYMOUS/API 34
        BleAddressTypeStore.clearForTesting(mockContext)
        val devApi34 = mockk<BluetoothDevice>(relaxed = true)
        every { devApi34.address } returns "D0:C6:37:33:67:AA"
        every { devApi34.addressType } returns BluetoothDevice.ADDRESS_TYPE_PUBLIC
        BleAddressTypeStore.recordFromBluetoothDevice(mockContext, devApi34, Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
        assertEquals(
            "API 34 must never invoke or persist getAddressType()",
            BleAddressTypeStore.ADDRESS_TYPE_UNKNOWN,
            BleAddressTypeStore.getPersistedAddressType(mockContext, "D0:C6:37:33:67:AA")
        )

        val devUnknown = mockk<BluetoothDevice>(relaxed = true)
        every { devUnknown.address } returns "D0:C6:37:33:67:AA"
        every { devUnknown.addressType } returns BluetoothDevice.ADDRESS_TYPE_UNKNOWN
        BleAddressTypeStore.recordFromBluetoothDevice(mockContext, devUnknown, Build.VERSION_CODES.VANILLA_ICE_CREAM)
        assertEquals(
            BleAddressTypeStore.ADDRESS_TYPE_UNKNOWN,
            BleAddressTypeStore.getPersistedAddressType(mockContext, "D0:C6:37:33:67:AA")
        )

        val devPublicApi35 = mockk<BluetoothDevice>(relaxed = true)
        every { devPublicApi35.address } returns "d0:c6:37:33:67:aa"
        every { devPublicApi35.addressType } returns BluetoothDevice.ADDRESS_TYPE_PUBLIC
        BleAddressTypeStore.recordFromBluetoothDevice(mockContext, devPublicApi35, Build.VERSION_CODES.VANILLA_ICE_CREAM)
        assertEquals(
            BluetoothDevice.ADDRESS_TYPE_PUBLIC,
            BleAddressTypeStore.getPersistedAddressType(mockContext, "D0:C6:37:33:67:AA")
        )
    }
}
