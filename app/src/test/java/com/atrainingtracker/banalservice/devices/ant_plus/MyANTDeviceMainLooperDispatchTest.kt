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

package com.atrainingtracker.banalservice.devices.ant_plus

import android.content.Context
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.sensor.MySensorManager
import com.atrainingtracker.trainingtracker.testing.Tst
import com.dsi.ant.plugins.antplus.pccbase.AntPluginPcc
import com.dsi.ant.plugins.antplus.pccbase.PccReleaseHandle
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * Verifies defense-in-depth Main-Looper re-dispatch in [MyANTDevice.startSearching] when invoked
 * from a non-Looper background thread (`REQ-CON-075.3`, `TST-CON-076.3`, `ATT-10474`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MyANTDeviceMainLooperDispatchTest {

    private lateinit var mockContext: Context
    private lateinit var mockSensorManager: MySensorManager

    private class RecordingANTDevice(
        context: Context,
        sensorManager: MySensorManager,
        deviceId: Long,
        antDeviceNumber: Int
    ) : MyANTDevice(context, sensorManager, DeviceType.RUN_SPEED, deviceId, antDeviceNumber) {

        val requestAccessCalls = AtomicInteger(0)
        val requestAccessLooper = AtomicReference<Looper?>(null)
        var nextHandle: PccReleaseHandle<*>? = null

        override fun addSensors() {}
        override fun setSpecificPcc(antPluginPcc: AntPluginPcc?) {}
        override fun subscribeSpecificEvents() {}
        override fun subscribeCommonEvents() {}

        override fun requestAccess(): PccReleaseHandle<*>? {
            requestAccessCalls.incrementAndGet()
            requestAccessLooper.set(Looper.myLooper())
            return nextHandle
        }
    }

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>(), any()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0

        mockkStatic(ContextCompat::class)
        every { ContextCompat.registerReceiver(any(), any(), any(), any()) } returns null

        mockkStatic(DevicesDatabaseManager::class)
        val mockDb = mockk<DevicesDatabaseManager>(relaxed = true)
        every { mockDb.getDeviceName(any()) } returns "ANT Run Pod"
        every { DevicesDatabaseManager.getInstance(any()) } returns mockDb

        mockContext = mockk(relaxed = true)
        every { mockContext.packageName } returns "com.atrainingtracker.trainingtracker"
        mockSensorManager = mockk(relaxed = true)
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    @Test
    @Tst("TST-CON-076.3")
    fun testMyAntDevice_offLooperStartSearchingDispatchesToMainLooperAndHonorsShutdown_tstCon076_3() {
        // 1. Off-Looper thread -> must NOT call requestAccess() on worker thread; must run on Main Looper when idled
        val device = RecordingANTDevice(mockContext, mockSensorManager, 501L, 12345)
        val priorHandle = mockk<PccReleaseHandle<*>>(relaxed = true)
        val newHandle = mockk<PccReleaseHandle<*>>(relaxed = true)
        device.setPccReleaseHandleForTesting(priorHandle)
        device.nextHandle = newHandle

        val workerDone = CountDownLatch(1)
        val workerError = AtomicReference<Throwable?>(null)
        val worker = Thread({
            try {
                assertNull("Worker thread must have no prepared Looper", Looper.myLooper())
                device.startSearching()
            } catch (t: Throwable) {
                workerError.set(t)
            } finally {
                workerDone.countDown()
            }
        }, "Test-NonLooper-Worker")
        worker.start()
        workerDone.await(5, TimeUnit.SECONDS)
        assertNull("Off-Looper startSearching() must not throw", workerError.get())

        assertEquals(
            "requestAccess() must NOT execute synchronously on non-Looper worker thread",
            0,
            device.requestAccessCalls.get()
        )
        verify(exactly = 0) { priorHandle.close() }

        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertEquals(1, device.requestAccessCalls.get())
        assertSame(
            "requestAccess() must execute on Main Looper",
            Looper.getMainLooper(),
            device.requestAccessLooper.get()
        )
        verify(exactly = 1) { priorHandle.close() }
        assertSame(newHandle, device.pccReleaseHandle)

        // 2. Intervening shutDown() before Main Looper drains -> skips requestAccess() cleanly with 0 leaked handles
        val device2 = RecordingANTDevice(mockContext, mockSensorManager, 502L, 54321)
        device2.nextHandle = mockk<PccReleaseHandle<*>>(relaxed = true)

        val worker2Done = CountDownLatch(1)
        Thread({
            try {
                device2.startSearching()
            } finally {
                worker2Done.countDown()
            }
        }, "Test-NonLooper-Worker-2").start()
        worker2Done.await(5, TimeUnit.SECONDS)

        assertEquals(0, device2.requestAccessCalls.get())
        device2.shutDown()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertEquals("shutDown() before Main Looper drain must suppress requestAccess()", 0, device2.requestAccessCalls.get())
        assertNull("Post-shutdown device must retain no PccReleaseHandle", device2.pccReleaseHandle)
    }
}
