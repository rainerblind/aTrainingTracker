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

package com.atrainingtracker.banalservice.sensor

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.devices.MyDevice
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Unit tests verifying [MySensorManager.RUNNING_DYNAMICS_PRIORITY] (`RUN_SPEED > HRM > ATT_FUSED`)
 * live [ProxySensor] arbitration and seamless failover on disconnect (`ATT-9970`, `REQ-FIL-067.4`,
 * `TST-FIL-067.4`).
 */
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34])
class MySensorManagerRunningDynamicsPriorityTest {

    private lateinit var sensorManager: MySensorManager

    @Before
    fun setUp() {
        val context: Context = ApplicationProvider.getApplicationContext()
        sensorManager = MySensorManager(context)
    }

    @After
    fun tearDown() {
        sensorManager.shutDown()
    }

    private fun stubDevice(type: DeviceType, name: String): MyDevice {
        val dev = mockk<MyDevice>(relaxed = true)
        every { dev.deviceType } returns type
        every { dev.name } returns name
        return dev
    }

    @Test
    @Tst("TST-FIL-067.4")
    fun externalHrmAndFootpod_strictlyOverrideAttFusedAndFailOverCleanlyOnDisconnect() {
        val runSpeedDev = stubDevice(DeviceType.RUN_SPEED, "Garmin RD Pod")
        val hrmDev = stubDevice(DeviceType.HRM, "Polar H10")
        val phoneDev = stubDevice(DeviceType.ATT_FUSED, "att_fused")

        // Verify priority rank metadata
        for (sensorType in listOf(SensorType.VERTICAL_OSCILLATION, SensorType.GROUND_CONTACT_TIME)) {
            val rankPod = MySensorManager.getPriorityRank(sensorType, DeviceType.RUN_SPEED)
            val rankHrm = MySensorManager.getPriorityRank(sensorType, DeviceType.HRM)
            val rankPhone = MySensorManager.getPriorityRank(sensorType, DeviceType.ATT_FUSED)
            assertTrue("RUN_SPEED ($rankPod) must outrank HRM ($rankHrm)", rankPod < rankHrm)
            assertTrue("HRM ($rankHrm) must outrank ATT_FUSED ($rankPhone)", rankHrm < rankPhone)
        }

        // 1. Smartphone hip-belt registers first -> becomes active source
        val phoneVo = MySensor<Double>(phoneDev, SensorType.VERTICAL_OSCILLATION).apply { newValue(7.8) }
        val phoneGct = MySensor<Double>(phoneDev, SensorType.GROUND_CONTACT_TIME).apply { newValue(248.0) }
        sensorManager.registerSensor(phoneVo)
        sensorManager.registerSensor(phoneGct)

        val voProxy = sensorManager.getSensor(SensorType.VERTICAL_OSCILLATION) as ProxySensor<*>
        val gctProxy = sensorManager.getSensor(SensorType.GROUND_CONTACT_TIME) as ProxySensor<*>
        assertSame(phoneVo, voProxy.sourceSensor)
        assertSame(phoneGct, gctProxy.sourceSensor)
        assertEquals(7.8, voProxy.value)
        assertEquals(248.0, gctProxy.value)

        // 2. Polar H10 (HRM) connects -> immediately takes precedence over smartphone hip-belt
        val h10Vo = MySensor<Double>(hrmDev, SensorType.VERTICAL_OSCILLATION).apply { newValue(8.2) }
        val h10Gct = MySensor<Double>(hrmDev, SensorType.GROUND_CONTACT_TIME).apply { newValue(253.0) }
        sensorManager.registerSensor(h10Vo)
        sensorManager.registerSensor(h10Gct)
        assertSame(h10Vo, voProxy.sourceSensor)
        assertSame(h10Gct, gctProxy.sourceSensor)
        assertEquals(8.2, voProxy.value)
        assertEquals(253.0, gctProxy.value)

        // 3. Dedicated footpod/RD pod (RUN_SPEED) connects -> outranks HRM
        val podVo = MySensor<Double>(runSpeedDev, SensorType.VERTICAL_OSCILLATION).apply { newValue(8.4) }
        val podGct = MySensor<Double>(runSpeedDev, SensorType.GROUND_CONTACT_TIME).apply { newValue(245.0) }
        sensorManager.registerSensor(podVo)
        sensorManager.registerSensor(podGct)
        assertSame(podVo, voProxy.sourceSensor)
        assertSame(podGct, gctProxy.sourceSensor)

        // 4. Dedicated pod disconnects -> falls back to Polar H10; Polar H10 disconnects -> falls back to ATT_FUSED
        sensorManager.unregisterSensor(podVo)
        sensorManager.unregisterSensor(podGct)
        assertSame(h10Vo, voProxy.sourceSensor)
        assertSame(h10Gct, gctProxy.sourceSensor)

        sensorManager.unregisterSensor(h10Vo)
        sensorManager.unregisterSensor(h10Gct)
        assertSame(phoneVo, voProxy.sourceSensor)
        assertSame(phoneGct, gctProxy.sourceSensor)
        assertEquals(7.8, voProxy.value)
        assertEquals(248.0, gctProxy.value)
    }

    @Test
    @Tst("TST-FIL-075.2")
    fun stepLengthVerticalRatioAndBalance_strictlyPrioritizeFootpodAndHrmOverAttFused_tstFil075_2() {
        val runSpeedDev = stubDevice(DeviceType.RUN_SPEED, "BLE Footpod")
        val hrmDev = stubDevice(DeviceType.HRM, "Garmin HRM-Pro")
        val phoneDev = stubDevice(DeviceType.ATT_FUSED, "att_fused")

        for (sensorType in listOf(
            SensorType.STEP_LENGTH, SensorType.VERTICAL_RATIO, SensorType.GROUND_CONTACT_BALANCE
        )) {
            val rankPod = MySensorManager.getPriorityRank(sensorType, DeviceType.RUN_SPEED)
            val rankHrm = MySensorManager.getPriorityRank(sensorType, DeviceType.HRM)
            val rankPhone = MySensorManager.getPriorityRank(sensorType, DeviceType.ATT_FUSED)
            assertTrue("$sensorType: RUN_SPEED ($rankPod) must outrank HRM ($rankHrm)", rankPod < rankHrm)
            assertTrue("$sensorType: HRM ($rankHrm) must outrank ATT_FUSED ($rankPhone)", rankHrm < rankPhone)
        }

        val phoneSl = MySensor<Double>(phoneDev, SensorType.STEP_LENGTH).apply { newValue(0.85) }
        val phoneVr = MySensor<Double>(phoneDev, SensorType.VERTICAL_RATIO).apply { newValue(9.8) }
        sensorManager.registerSensor(phoneSl)
        sensorManager.registerSensor(phoneVr)

        val slProxy = sensorManager.getSensor(SensorType.STEP_LENGTH) as ProxySensor<*>
        val vrProxy = sensorManager.getSensor(SensorType.VERTICAL_RATIO) as ProxySensor<*>
        assertSame(phoneSl, slProxy.sourceSensor)
        assertSame(phoneVr, vrProxy.sourceSensor)

        val hrmSl = MySensor<Double>(hrmDev, SensorType.STEP_LENGTH).apply { newValue(1.02) }
        val hrmVr = MySensor<Double>(hrmDev, SensorType.VERTICAL_RATIO).apply { newValue(8.2) }
        sensorManager.registerSensor(hrmSl)
        sensorManager.registerSensor(hrmVr)
        assertSame(hrmSl, slProxy.sourceSensor)
        assertSame(hrmVr, vrProxy.sourceSensor)

        val podSl = MySensor<Double>(runSpeedDev, SensorType.STEP_LENGTH).apply { newValue(1.08) }
        sensorManager.registerSensor(podSl)
        assertSame(podSl, slProxy.sourceSensor)

        sensorManager.unregisterSensor(podSl)
        assertSame(hrmSl, slProxy.sourceSensor)
        sensorManager.unregisterSensor(hrmSl)
        sensorManager.unregisterSensor(hrmVr)
        assertSame(phoneSl, slProxy.sourceSensor)
        assertSame(phoneVr, vrProxy.sourceSensor)
    }
}
