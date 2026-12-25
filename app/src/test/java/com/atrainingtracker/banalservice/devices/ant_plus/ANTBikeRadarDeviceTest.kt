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
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.devices.radar.LaneState
import com.atrainingtracker.banalservice.devices.radar.RadarAudioSnoozeMode
import com.atrainingtracker.banalservice.devices.radar.RadarAudioSnoozeState
import com.atrainingtracker.banalservice.devices.radar.RadarConnectionState
import com.atrainingtracker.banalservice.devices.radar.RadarLightMode
import com.atrainingtracker.banalservice.devices.radar.RadarSource
import com.atrainingtracker.banalservice.devices.radar.RadarState
import com.atrainingtracker.banalservice.devices.radar.RadarStateRepository
import com.atrainingtracker.banalservice.devices.radar.ThreatLevel
import com.atrainingtracker.banalservice.devices.raw.RadarRawMetadata
import com.atrainingtracker.banalservice.devices.raw.RadarRawProtocol
import com.atrainingtracker.banalservice.devices.raw.RadarRawTelemetryRecorder
import com.atrainingtracker.banalservice.devices.raw.RadarRawTelemetryRow
import com.atrainingtracker.banalservice.sensor.MySensor
import com.atrainingtracker.banalservice.sensor.MySensorManager
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.testing.Tst
import com.dsi.ant.AntService
import com.dsi.ant.channel.AntChannel
import com.dsi.ant.channel.AntChannelProvider
import com.dsi.ant.channel.AntCommandFailedException
import com.dsi.ant.channel.IAntChannelEventHandler
import com.dsi.ant.message.ChannelId
import com.dsi.ant.message.ChannelType
import com.dsi.ant.message.EventCode
import com.dsi.ant.message.fromant.ChannelEventMessage
import com.dsi.ant.message.fromant.MessageFromAntType
import com.dsi.ant.message.ipc.AntMessageParcel
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkAll
import io.mockk.verify
import java.lang.reflect.Modifier
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Unit test suite for ANTBikeRadarDevice (TST-CON-032, REQ-CON-032).
 *
 * Verifies ANT+ channel configuration, Page 0x30/0x31 bit unpacking,
 * and fail-safe 3.5s starvation watchdog.
 */
class ANTBikeRadarDeviceTest {

    private lateinit var mockContext: Context
    private lateinit var mockSensorManager: MySensorManager
    private lateinit var radarDevice: ANTBikeRadarDevice

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>(), any()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>(), any()) } returns 0

        mockkStatic(android.os.SystemClock::class)
        every { android.os.SystemClock.elapsedRealtime() } returns 2000L

        mockkStatic(ContextCompat::class)
        every { ContextCompat.checkSelfPermission(any(), any()) } returns PackageManager.PERMISSION_GRANTED
        every { ContextCompat.registerReceiver(any(), any(), any(), any()) } returns null

        mockkStatic(DevicesDatabaseManager::class)
        val mockDevicesDbManager = mockk<DevicesDatabaseManager>(relaxed = true)
        every { DevicesDatabaseManager.getInstance(any()) } returns mockDevicesDbManager

        mockkStatic(Looper::class)
        val mockLooper = mockk<Looper>(relaxed = true)
        every { Looper.getMainLooper() } returns mockLooper

        mockkConstructor(Handler::class)
        every { anyConstructed<Handler>().post(any()) } answers {
            firstArg<Runnable>().run()
            true
        }
        every { anyConstructed<Handler>().postDelayed(any(), any()) } answers {
            true
        }
        every { anyConstructed<Handler>().removeCallbacks(any<Runnable>()) } answers {}
        every { anyConstructed<Handler>().removeCallbacksAndMessages(any()) } answers {}

        mockkConstructor(android.content.Intent::class)
        every { anyConstructed<android.content.Intent>().setPackage(any()) } answers { self as android.content.Intent }
        every { anyConstructed<android.content.Intent>().putExtra(any<String>(), any<String>()) } answers { self as android.content.Intent }
        every { anyConstructed<android.content.Intent>().putExtra(any<String>(), any<Boolean>()) } answers { self as android.content.Intent }
        every { anyConstructed<android.content.Intent>().putExtra(any<String>(), any<Long>()) } answers { self as android.content.Intent }

        mockContext = mockk(relaxed = true)
        every { mockContext.mainLooper } returns mockLooper
        mockSensorManager = mockk(relaxed = true)

        RadarStateRepository.reset()

        radarDevice = ANTBikeRadarDevice(
            mockContext,
            mockSensorManager,
            deviceId = 42L,
            antDeviceNumber = 12345
        )
    }

    @After
    fun tearDown() {
        radarDevice.shutDown()
        RadarStateRepository.reset()
        unmockkAll()
    }

    @Test
    fun testConfigureChannel_setsCorrectAntParameters() {
        val mockChannel = mockk<AntChannel>(relaxed = true)
        val channelIdSlot = slot<ChannelId>()

        every { mockChannel.setChannelId(capture(channelIdSlot)) } returns Unit

        radarDevice.configureChannel(mockChannel)

        verify { mockChannel.assign(ChannelType.BIDIRECTIONAL_SLAVE) }
        verify { mockChannel.setPeriod(ANTBikeRadarDevice.BIKE_RADAR_CHANNEL_PERIOD) }
        verify { mockChannel.setRfFrequency(ANTBikeRadarDevice.BIKE_RADAR_RF_FREQUENCY) }
        verify { mockChannel.setAdapterWideLibConfig(match { it.enableChannelIdOutput && it.enableRssiOutput }) }
        verify { mockChannel.open() }

        assertTrue(channelIdSlot.isCaptured)
        val channelId = channelIdSlot.captured
        assertEquals(12345, channelId.deviceNumber)
        assertEquals(ANTBikeRadarDevice.BIKE_RADAR_DEVICE_TYPE, channelId.deviceType)
    }

    @Test
    fun testDecodeBroadcastData_page0x30_unpacksTargetsAccurately() {
        // Page 0x30 with 2 targets:
        // Target 0: Threat = 1 (APPROACHING), Side = 0 (BEHIND), Range = 20 (62.5m), Speed = 5 (15.2 m/s)
        // Target 1: Threat = 2 (FAST_APPROACHING), Side = 1 (RIGHT), Range = 40 (125.0m), Speed = 10 (30.4 m/s)
        // Threat byte: 0x01 | (0x02 << 2) = 0x09
        // Side byte: 0x00 | (0x01 << 2) = 0x04
        // Range 24-bit: 20 | (40 << 6) = 20 | 2560 = 2580 -> bytes [0x14, 0x0A, 0x00]
        // Speed 16-bit: 5 | (10 << 4) = 0xA5 -> bytes [0xA5, 0x00]

        val payload = byteArrayOf(
            0x30.toByte(), // Page 0x30
            0x09.toByte(), // Threats
            0x04.toByte(), // Sides
            0x14.toByte(), // Range LSB
            0x0A.toByte(), // Range Mid
            0x00.toByte(), // Range MSB
            0xA5.toByte(), // Speed LSB
            0x00.toByte()  // Speed MSB
        )

        radarDevice.decodeBroadcastData(payload)

        val state = RadarStateRepository.getState()
        assertEquals(RadarConnectionState.CONNECTED, state.connectionState)
        assertEquals(ThreatLevel.FAST_APPROACHING, state.overallThreatLevel)
        assertEquals(2, state.targets.size)

        val target0 = state.targets.find { it.rangeMeters == 62.5f }
        assertNotNull(target0)
        assertEquals(1, target0!!.targetId)
        assertEquals(62.5f, target0.rangeMeters, 0.01f)
        assertEquals(15.2f, target0.approachSpeedMps, 0.01f)
        assertEquals(ThreatLevel.APPROACHING, target0.threatLevel)
        assertEquals(LaneState.IN_RIDER_LANE, target0.laneState)
        assertEquals(0.0f, target0.lateralOffsetMeters!!, 0.01f)

        val target1 = state.targets.find { it.rangeMeters == 125.0f }
        assertNotNull(target1)
        assertEquals(2, target1!!.targetId)
        assertEquals(125.0f, target1.rangeMeters, 0.01f)
        assertEquals(30.4f, target1.approachSpeedMps, 0.01f)
        assertEquals(ThreatLevel.FAST_APPROACHING, target1.threatLevel)
        assertEquals(LaneState.PASSING_LANE, target1.laneState)
        assertEquals(1.5f, target1.lateralOffsetMeters!!, 0.01f)
    }

    @Test
    fun testDecodeBroadcastData_page0x31_unpacksTargets5to8() {
        // Target 4 (index 0 in Page 0x31):
        // Threat = 1 (APPROACHING), Side = 2 (LEFT), Range = 10 (31.25m), Speed = 3 (9.12 m/s)
        val payload = byteArrayOf(
            0x31.toByte(), // Page 0x31
            0x01.toByte(), // Threat 1 for target 0 in page
            0x02.toByte(), // Side 2 (LEFT) for target 0 in page
            0x0A.toByte(), // Range 10
            0x00.toByte(),
            0x00.toByte(),
            0x03.toByte(), // Speed 3
            0x00.toByte()
        )

        radarDevice.decodeBroadcastData(payload)

        val state = RadarStateRepository.getState()
        assertEquals(1, state.targets.size)
        val target4 = state.targets.first()
        assertEquals(1, target4.targetId)
        assertEquals(31.25f, target4.rangeMeters, 0.01f)
        assertEquals(9.12f, target4.approachSpeedMps, 0.01f)
        assertEquals(ThreatLevel.APPROACHING, target4.threatLevel)
        assertEquals(LaneState.PASSING_LANE, target4.laneState)
        assertEquals(-1.5f, target4.lateralOffsetMeters!!, 0.01f)
    }

    @Test
    fun testWatchdogTimeout_resetsStateToDisconnectedError() {
        val payload = byteArrayOf(
            0x30.toByte(), 0x01.toByte(), 0x00.toByte(),
            0x10.toByte(), 0x00.toByte(), 0x00.toByte(),
            0x05.toByte(), 0x00.toByte()
        )
        radarDevice.decodeBroadcastData(payload)
        assertEquals(RadarConnectionState.CONNECTED, RadarStateRepository.getState().connectionState)

        radarDevice.onWatchdogTimeout()

        val state = RadarStateRepository.getState()
        assertEquals(RadarConnectionState.DISCONNECTED_ERROR, state.connectionState)
        assertEquals(ThreatLevel.NONE, state.overallThreatLevel)
        assertTrue(state.targets.isEmpty())
        assertTrue(radarDevice.getActiveTargets().isEmpty())
    }

    @Test
    fun testDecodeBroadcastData_systemStatusError_triggersWatchdog() {
        val validPayload = byteArrayOf(
            0x30.toByte(), 0x01.toByte(), 0x00.toByte(),
            0x10.toByte(), 0x00.toByte(), 0x00.toByte(),
            0x05.toByte(), 0x00.toByte()
        )
        radarDevice.decodeBroadcastData(validPayload)
        assertEquals(RadarConnectionState.CONNECTED, RadarStateRepository.getState().connectionState)

        // Page 0x01 with state = 2 (Error)
        val statusErrorPayload = byteArrayOf(
            0x01.toByte(), 0x02.toByte(), 0, 0, 0, 0, 0, 0
        )
        radarDevice.decodeBroadcastData(statusErrorPayload)

        assertEquals(RadarConnectionState.DISCONNECTED_ERROR, RadarStateRepository.getState().connectionState)
    }

    @Test
    @Tst("TST-CON-032")
    fun testDecodeBroadcastData_commonPages_handledCleanly() {
        // Page 0x50: Manufacturer (ID = 1 -> Garmin)
        val page50 = byteArrayOf(0x50.toByte(), 0, 0, 1, 1, 0, 10, 0)
        radarDevice.decodeBroadcastData(page50)
        assertEquals(1, radarDevice.detectedManufacturerId)

        // Page 0x51: Product Info
        val page51 = byteArrayOf(0x51.toByte(), 0, 1, 0x39.toByte(), 0x30.toByte(), 0, 0, 0)
        radarDevice.decodeBroadcastData(page51)

        // Page 0x52: Battery Status (voltage coarse 3V, frac 0.5V, status 2=Good -> 80%)
        // descriptiveByte = (2 << 4) | 3 = 0x23
        val page52 = byteArrayOf(0x52.toByte(), 0, 0, 0, 0, 0, 128.toByte(), 0x23.toByte())
        radarDevice.decodeBroadcastData(page52)

        assertEquals(RadarConnectionState.CONNECTED, RadarStateRepository.getState().connectionState)
        assertEquals(80, radarDevice.batteryPercentage)
        assertTrue(radarDevice.getActiveTargets().isEmpty())
    }

    @Test
    fun testServiceConnection_usesAcquireAntPlusChannelAsync_andConfiguresChannel() {
        mockkConstructor(AntService::class)
        val mockProvider = mockk<AntChannelProvider>(relaxed = true)
        every { anyConstructed<AntService>().channelProvider } returns mockProvider
        every { mockProvider.numChannelsAvailable } returns 8

        val mockChannel = mockk<AntChannel>(relaxed = true)
        AntChannelHelper.setChannelAcquirerForTesting { _, _ -> mockChannel }

        radarDevice.serviceConnection.onServiceConnected(mockk(relaxed = true), mockk(relaxed = true))

        verify { mockChannel.assign(ChannelType.BIDIRECTIONAL_SLAVE) }
        verify { mockChannel.open() }
        assertEquals(mockChannel, radarDevice.antChannel)
    }

    @Test
    fun testPendingHandleCancellation_onShutDown_watchdog_and_disconnect() {
        val mockHandle = mockk<AntChannelHelper.AcquisitionCancellationHandle>(relaxed = true)
        radarDevice.channelAcquisitionHandle = mockHandle

        radarDevice.onWatchdogTimeout()
        verify(exactly = 1) { mockHandle.cancel() }
        assertNull(radarDevice.channelAcquisitionHandle)

        radarDevice.channelAcquisitionHandle = mockHandle
        radarDevice.serviceConnection.onServiceDisconnected(mockk(relaxed = true))
        verify(exactly = 2) { mockHandle.cancel() }
        assertNull(radarDevice.channelAcquisitionHandle)

        radarDevice.channelAcquisitionHandle = mockHandle
        radarDevice.shutDown()
        verify(exactly = 3) { mockHandle.cancel() }
        assertNull(radarDevice.channelAcquisitionHandle)
    }

    /**
     * TST-CON-038.2 / TST-CON-039.3: Tracking Channel Search Re-Open on Timeout Test.
     */
    @Test
    fun testRadarDevice_channelEvent_reOpensChannel_whenSearching() {
        val mockChannel = mockk<AntChannel>(relaxed = true)
        val handlerSlot = slot<IAntChannelEventHandler>()
        every { mockChannel.setChannelEventHandler(capture(handlerSlot)) } returns Unit

        radarDevice.antChannel = mockChannel
        radarDevice.startSearching()
        assertTrue(radarDevice.isSearching)

        radarDevice.configureChannel(mockChannel)
        assertTrue(handlerSlot.isCaptured)
        val handler = handlerSlot.captured

        mockkConstructor(ChannelEventMessage::class)
        every { anyConstructed<ChannelEventMessage>().eventCode } returns EventCode.RX_SEARCH_TIMEOUT

        val mockParcel = mockk<AntMessageParcel>(relaxed = true)
        every { mockParcel.messageId } returns 64
        every { mockParcel.messageContent } returns byteArrayOf(0, 1, 1)
        // Handler receives RX_SEARCH_TIMEOUT
        handler.onReceiveMessage(MessageFromAntType.CHANNEL_EVENT, mockParcel)

        // mockChannel.open() was called in startSearching(), configureChannel(), and now upon RX_SEARCH_TIMEOUT
        verify(atLeast = 3) { mockChannel.open() }

        // Handler receives CHANNEL_CLOSED
        every { anyConstructed<ChannelEventMessage>().eventCode } returns EventCode.CHANNEL_CLOSED
        handler.onReceiveMessage(MessageFromAntType.CHANNEL_EVENT, mockParcel)
        verify(atLeast = 4) { mockChannel.open() }

        // When data is received, isSearching becomes false
        val dummyPayload = byteArrayOf(0x30.toByte(), 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00)
        mockkConstructor(com.dsi.ant.message.fromant.BroadcastDataMessage::class)
        every { anyConstructed<com.dsi.ant.message.fromant.BroadcastDataMessage>().payload } returns dummyPayload
        every { mockParcel.messageId } returns 78
        every { mockParcel.messageContent } returns ByteArray(9)

        handler.onReceiveMessage(MessageFromAntType.BROADCAST_DATA, mockParcel)
        assertFalse(radarDevice.isSearching)

        // Under REQ-CON-039.3, channel re-opens even in tracking mode (isSearching == false)
        every { mockParcel.messageId } returns 64
        every { mockParcel.messageContent } returns byteArrayOf(0, 1, 1)
        handler.onReceiveMessage(MessageFromAntType.CHANNEL_EVENT, mockParcel)
        verify(exactly = 5) { mockChannel.open() }

        // Once shutDown() is called, subsequent channel events are dropped
        radarDevice.shutDown()
        handler.onReceiveMessage(MessageFromAntType.CHANNEL_EVENT, mockParcel)
        verify(exactly = 5) { mockChannel.open() }
    }

    /**
     * TST-CON-039.1: Shutdown State Cleanup & Repository Disconnect Test.
     */
    @Test
    fun testRadarDevice_shutDown_clearsTargets_andSetsDisconnectedState() {
        val payload = byteArrayOf(
            0x30.toByte(),
            0x01.toByte(), // Threat level 1 (APPROACHING)
            0x00.toByte(), // Side 0
            0x50.toByte(), 0x00.toByte(), 0x00.toByte(), // Range 80m
            0x10.toByte(), // Speed 16 m/s
            0x00.toByte()
        )
        radarDevice.decodeBroadcastData(payload)

        // Verify active target and CONNECTED state prior to shutdown
        assertEquals(1, radarDevice.getActiveTargets().size)
        assertEquals(RadarConnectionState.CONNECTED, RadarStateRepository.getState().connectionState)

        radarDevice.shutDown()

        assertTrue(radarDevice.isShutDown)
        assertTrue(radarDevice.getActiveTargets().isEmpty())
        val finalState = RadarStateRepository.getState()
        assertEquals(RadarConnectionState.DISCONNECTED, finalState.connectionState)
        assertEquals(ThreatLevel.NONE, finalState.overallThreatLevel)
        assertTrue(finalState.targets.isEmpty())
    }

    /**
     * TST-CON-039.2: Main Thread Ingestion & Concurrency Serialization Test.
     */
    @Test
    fun testRadarDevice_onReceiveMessage_postsToHandler_andSerializesState() {
        val mockChannel = mockk<AntChannel>(relaxed = true)
        val handlerSlot = slot<IAntChannelEventHandler>()
        every { mockChannel.setChannelEventHandler(capture(handlerSlot)) } returns Unit
        radarDevice.configureChannel(mockChannel)
        val handler = handlerSlot.captured

        val dummyPayload = byteArrayOf(0x30.toByte(), 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00)
        mockkConstructor(com.dsi.ant.message.fromant.BroadcastDataMessage::class)
        every { anyConstructed<com.dsi.ant.message.fromant.BroadcastDataMessage>().payload } returns dummyPayload

        val mockParcel = mockk<AntMessageParcel>(relaxed = true)
        every { mockParcel.messageId } returns 78
        every { mockParcel.messageContent } returns ByteArray(9)

        handler.onReceiveMessage(MessageFromAntType.BROADCAST_DATA, mockParcel)

        // Verifies handler.post was called to process the broadcast data
        verify(atLeast = 1) { anyConstructed<Handler>().post(any()) }

        // Test onChannelDeath posts to handler as well
        handler.onChannelDeath()
        verify(atLeast = 2) { anyConstructed<Handler>().post(any()) }
    }

    /**
     * TST-CON-039.3: Tracking Mode Channel-Close Reconnect Test.
     */
    @Test
    fun testRadarDevice_channelEvent_reOpensChannel_whenTracking() {
        val mockChannel = mockk<AntChannel>(relaxed = true)
        val handlerSlot = slot<IAntChannelEventHandler>()
        every { mockChannel.setChannelEventHandler(capture(handlerSlot)) } returns Unit

        radarDevice.antChannel = mockChannel
        radarDevice.configureChannel(mockChannel)
        val handler = handlerSlot.captured

        // Transition out of searching mode (isSearching = false)
        val dummyPayload = byteArrayOf(0x30.toByte(), 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00)
        mockkConstructor(com.dsi.ant.message.fromant.BroadcastDataMessage::class)
        every { anyConstructed<com.dsi.ant.message.fromant.BroadcastDataMessage>().payload } returns dummyPayload

        val dataParcel = mockk<AntMessageParcel>(relaxed = true)
        every { dataParcel.messageId } returns 78
        every { dataParcel.messageContent } returns ByteArray(9)
        handler.onReceiveMessage(MessageFromAntType.BROADCAST_DATA, dataParcel)
        assertFalse(radarDevice.isSearching)

        val openCallsBefore = 1 // from configureChannel()
        mockkConstructor(ChannelEventMessage::class)
        val eventParcel = mockk<AntMessageParcel>(relaxed = true)
        every { eventParcel.messageId } returns 64
        every { eventParcel.messageContent } returns byteArrayOf(0, 1, 1)

        // EventCode.RX_SEARCH_TIMEOUT while tracking
        every { anyConstructed<ChannelEventMessage>().eventCode } returns EventCode.RX_SEARCH_TIMEOUT
        handler.onReceiveMessage(MessageFromAntType.CHANNEL_EVENT, eventParcel)
        verify(exactly = openCallsBefore + 1) { mockChannel.open() }

        // EventCode.CHANNEL_CLOSED while tracking
        every { anyConstructed<ChannelEventMessage>().eventCode } returns EventCode.CHANNEL_CLOSED
        handler.onReceiveMessage(MessageFromAntType.CHANNEL_EVENT, eventParcel)
        verify(exactly = openCallsBefore + 2) { mockChannel.open() }
    }

    /**
     * TST-CON-039.4: Post-Shutdown Message Ingestion Suppression Test.
     */
    @Test
    fun testRadarDevice_postShutdown_dropsMessagesAndEvents() {
        val mockChannel = mockk<AntChannel>(relaxed = true)
        val handlerSlot = slot<IAntChannelEventHandler>()
        every { mockChannel.setChannelEventHandler(capture(handlerSlot)) } returns Unit

        radarDevice.antChannel = mockChannel
        radarDevice.configureChannel(mockChannel)
        val handler = handlerSlot.captured

        radarDevice.shutDown()
        assertTrue(radarDevice.isShutDown)
        assertEquals(RadarConnectionState.DISCONNECTED, RadarStateRepository.getState().connectionState)

        // Attempt BROADCAST_DATA post-shutdown
        val dummyPayload = byteArrayOf(0x30.toByte(), 0x01, 0x00, 0x50, 0x00, 0x00, 0x10, 0x00)
        mockkConstructor(com.dsi.ant.message.fromant.BroadcastDataMessage::class)
        every { anyConstructed<com.dsi.ant.message.fromant.BroadcastDataMessage>().payload } returns dummyPayload

        val dataParcel = mockk<AntMessageParcel>(relaxed = true)
        every { dataParcel.messageId } returns 78
        every { dataParcel.messageContent } returns ByteArray(9)

        handler.onReceiveMessage(MessageFromAntType.BROADCAST_DATA, dataParcel)
        assertTrue(radarDevice.getActiveTargets().isEmpty())
        assertEquals(RadarConnectionState.DISCONNECTED, RadarStateRepository.getState().connectionState)

        // Attempt CHANNEL_EVENT post-shutdown
        mockkConstructor(ChannelEventMessage::class)
        every { anyConstructed<ChannelEventMessage>().eventCode } returns EventCode.CHANNEL_CLOSED
        val eventParcel = mockk<AntMessageParcel>(relaxed = true)
        every { eventParcel.messageId } returns 64
        every { eventParcel.messageContent } returns byteArrayOf(0, 1, 1)

        handler.onReceiveMessage(MessageFromAntType.CHANNEL_EVENT, eventParcel)
        // No new open() calls occurred
        verify(exactly = 1) { mockChannel.open() }

        // Attempt onChannelDeath post-shutdown
        handler.onChannelDeath()
        assertEquals(RadarConnectionState.DISCONNECTED, RadarStateRepository.getState().connectionState)
    }

    /**
     * TST-CON-038.4: Safe LibConfig Exception Tolerance in configureChannel.
     */
    @Test
    fun testConfigureChannel_continuesWhenLibConfigThrowsAntCommandFailedException() {
        val mockChannel = mockk<AntChannel>(relaxed = true)
        val mockCmdException = mockk<AntCommandFailedException>(relaxed = true)
        every { mockCmdException.message } returns "LibConfig already set"
        every { mockChannel.setAdapterWideLibConfig(any()) } throws mockCmdException

        radarDevice.configureChannel(mockChannel)

        // Verifies channel configuration completed and open() was still invoked
        verify(exactly = 1) { mockChannel.open() }
    }

    /**
     * TST-CON-040.1: ANT+ Track Stability Across Slot Shifts Test.
     * Given two approaching vehicles where the closest passes and slot indices shift,
     * When ANTBikeRadarDevice decodes consecutive frames,
     * Then the remaining vehicle retains its track identity and only one pass is counted.
     */
    @Test
    fun testTrackContinuity_acrossSlotShifts_retainsIdentityAndSinglePass() {
        var nowMs = 1_000L
        every { android.os.SystemClock.elapsedRealtime() } answers { nowMs }

        fun makeTwoCarFrame(rA: Int, rB: Int): ByteArray {
            val rangeBits = (rA and 0x3F) or ((rB and 0x3F) shl 6)
            return byteArrayOf(
                0x30.toByte(), 0x05.toByte(), 0x00.toByte(),
                (rangeBits and 0xFF).toByte(), ((rangeBits ushr 8) and 0xFF).toByte(), ((rangeBits ushr 16) and 0xFF).toByte(),
                0x44.toByte(), 0x00.toByte()
            )
        }

        // 3 approaching frames: Car A closes 15.625 m (5) -> 9.375 m (3) -> 6.25 m (2); Car B closes 25.0 m (8) -> 18.75 m (6) -> 15.625 m (5)
        radarDevice.decodeBroadcastData(makeTwoCarFrame(5, 8))
        nowMs += 125L
        radarDevice.decodeBroadcastData(makeTwoCarFrame(3, 6))
        nowMs += 125L
        radarDevice.decodeBroadcastData(makeTwoCarFrame(2, 5))

        val state1 = RadarStateRepository.getState()
        assertEquals(2, state1.targets.size)
        val carA = state1.targets.find { it.rangeMeters == 6.25f }
        val carB = state1.targets.find { it.rangeMeters == 15.625f }
        assertNotNull(carA)
        assertNotNull(carB)
        val carATrackId = carA!!.targetId
        val carBTrackId = carB!!.targetId
        assertTrue(carATrackId != carBTrackId)

        // Frame 4: Car A has passed and disappeared. Car B shifts to slot 0 at 12.5 m (rawRange = 4)
        nowMs += 125L
        val frameAfterPass = byteArrayOf(
            0x30.toByte(), 0x01.toByte(), 0x00.toByte(),
            0x04.toByte(), 0x00.toByte(), 0x00.toByte(),
            0x04.toByte(), 0x00.toByte()
        )
        radarDevice.decodeBroadcastData(frameAfterPass)

        val state2 = RadarStateRepository.getState()
        assertEquals(1, state2.targets.size)
        val remainingCar = state2.targets.first()
        assertEquals("Car B must retain its persistent trackId across slot shift", carBTrackId, remainingCar.targetId)
        assertEquals(12.5f, remainingCar.rangeMeters, 0.01f)

        // Advance past 1,200 ms disappearance grace window while Car B continues closing at 12.5 m -> Car A counted strictly once
        nowMs += 1_250L
        radarDevice.getWindowAggregator().sampleAndResetWindow(nowMs)
        assertEquals(1, radarDevice.getWindowAggregator().getVehicleCount())
    }

    /**
     * TST-CON-040.2: 0-Bin Target Ingestion and Lateral Latch Test.
     * Given an ANT+ target closing into rawRange == 0 with threatLevelBits > 0,
     * When decoded by ANTBikeRadarDevice,
     * Then the vehicle is retained at 0.0m range and its lateral passing clearance is recorded.
     */
    @Test
    fun testZeroBinTargetIngestion_decodesAtZeroDistanceAndLatchesClearance() {
        var nowMs = 1_000L
        every { android.os.SystemClock.elapsedRealtime() } answers { nowMs }

        fun makeSingleTargetFrame(rawRange: Int): ByteArray = byteArrayOf(
            0x30.toByte(), 0x01.toByte(), 0x01.toByte(),
            rawRange.toByte(), 0x00.toByte(), 0x00.toByte(),
            0x03.toByte(), 0x00.toByte() // rawSpeed = 3 -> 9.12 m/s, side = 1 -> 1.5 m right
        )

        radarDevice.decodeBroadcastData(makeSingleTargetFrame(4)) // 12.5 m
        nowMs += 125L
        radarDevice.decodeBroadcastData(makeSingleTargetFrame(2)) // 6.25 m
        nowMs += 125L
        radarDevice.decodeBroadcastData(makeSingleTargetFrame(0)) // 0.0 m (0-bin)

        val state = RadarStateRepository.getState()
        assertEquals(1, state.targets.size)
        val target = state.targets.first()
        assertEquals(0.0f, target.rangeMeters, 0.001f)
        assertEquals(1.5f, target.lateralOffsetMeters!!, 0.01f)
        assertEquals(ThreatLevel.APPROACHING, target.threatLevel)

        // Road clears and disappearance grace window elapses
        nowMs += 125L
        val clearPayload = byteArrayOf(0x30.toByte(), 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00)
        radarDevice.decodeBroadcastData(clearPayload)
        nowMs += 1_250L
        val snapshot = radarDevice.getWindowAggregator().sampleAndResetWindow(nowMs)
        assertNotNull("Passing distance must be latched for 0-bin target", snapshot.passingDistanceMeters)
        assertEquals(1.5, snapshot.passingDistanceMeters!!, 0.001)
        assertEquals(1, radarDevice.getWindowAggregator().getVehicleCount())
    }

    /**
     * TST-CON-040.4: 1 Hz Driver Gating for Scalar Metric Sampling (ANTBikeRadarDevice).
     * Deliver 8 consecutive frames spaced 125 ms apart and verify sampleAndResetWindow/newValue execute at 1 Hz cadence.
     */
    @Test
    fun testANTBikeRadarDevice_oneHzDriverGating_limitsScalarSensorUpdates() {
        var currentTimeMs = 1000L
        every { android.os.SystemClock.elapsedRealtime() } answers { currentTimeMs }

        // Initial sensor state
        assertNull(radarDevice.getSensor(SensorType.RADAR_THREAT_COUNT).value)

        // Target packet: 1 approaching target at 21.875m
        val packet = byteArrayOf(
            0x30.toByte(),
            0x01.toByte(),
            0x00.toByte(),
            0x07.toByte(), 0x00.toByte(), 0x00.toByte(), // rawRange = 7 -> 21.875m
            0x04.toByte(), 0x00.toByte()
        )

        // Frame 1 at t = 1000ms: first frame triggers 1 Hz sample (lastWindowSampleMs = 0 -> nowMs = 1000)
        radarDevice.decodeBroadcastData(packet)
        assertEquals(1, radarDevice.getSensor(SensorType.RADAR_THREAT_COUNT).value)

        // Clear packet
        val clearPacket = byteArrayOf(0x30.toByte(), 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00)

        // Frames 2..7 spaced 125ms apart (t = 1125, 1250, 1375, 1500, 1625, 1750, 1875)
        for (i in 1..7) {
            currentTimeMs += 125L
            radarDevice.decodeBroadcastData(clearPacket)
            // Scalar sensors MUST NOT update because < 1000ms elapsed since last sample at 1000ms!
            // Threat count sensor remains 1 (retained from t = 1000ms)
            assertEquals(
                "Sensor must not update during sub-second cadence at t=$currentTimeMs",
                1,
                radarDevice.getSensor(SensorType.RADAR_THREAT_COUNT).value
            )
        }

        // Frame 8 at t = 2001ms (rolling 1,000 ms window expired and 1 Hz sample tick elapsed)
        currentTimeMs = 2001L
        radarDevice.decodeBroadcastData(clearPacket)
        // Now 1 Hz window samples again, reflecting the clear road (threat count -> 0)
        assertEquals(0, radarDevice.getSensor(SensorType.RADAR_THREAT_COUNT).value)
    }

    /**
     * TST-CON-041.2: ANTBikeRadarDevice isReceivingData Source Isolation Test.
     * Verifies isReceivingData() queries only RadarSource.ANT_PLUS state and is unaffected by BLE.
     */
    @Test
    fun testIsReceivingData_isolatedToAntPlusSource() {
        // BLE is CONNECTED in repository
        RadarStateRepository.updateState(
            RadarState(connectionState = RadarConnectionState.CONNECTED, source = RadarSource.BLE)
        )
        // ANT+ has not received data, so isolated query must return false despite global CONNECTED
        assertFalse("isReceivingData must be false when ANT+ has not connected", radarDevice.isReceivingData())

        // ANT+ receives packet and publishes CONNECTED
        val validPayload = byteArrayOf(
            0x30.toByte(), 0x01.toByte(), 0x00.toByte(),
            0x10.toByte(), 0x00.toByte(), 0x00.toByte(),
            0x05.toByte(), 0x00.toByte()
        )
        radarDevice.decodeBroadcastData(validPayload)
        assertTrue("isReceivingData must be true when ANT+ is connected", radarDevice.isReceivingData())

        // ANT+ watchdog times out and publishes DISCONNECTED_ERROR
        radarDevice.onWatchdogTimeout()
        assertFalse("isReceivingData must be false after ANT+ watchdog timeout", radarDevice.isReceivingData())
        // Global repository remains CONNECTED on BLE
        assertEquals(RadarConnectionState.CONNECTED, RadarStateRepository.getState().connectionState)
    }

    /**
     * TST-CON-044.3: ANTBikeRadarDevice Multi-Instance Isolation Test (ATT-8109).
     * Verifies that when multiple ANT+ radars are configured, only the instance actively
     * receiving broadcast packets within the watchdog window reports isReceivingData() == true;
     * a silent peer instance reports false even though RadarSource.ANT_PLUS is CONNECTED.
     */
    @Test
    fun testMultiInstanceAntRadar_silentDeviceReturnsFalse() {
        val antRadar2 = ANTBikeRadarDevice(
            context = mockContext,
            mySensorManager = mockSensorManager,
            deviceId = 2L,
            antDeviceNumber = 54321
        )

        val validPayload = byteArrayOf(
            0x30.toByte(), 0x01.toByte(), 0x00.toByte(),
            0x10.toByte(), 0x00.toByte(), 0x00.toByte(),
            0x05.toByte(), 0x00.toByte()
        )
        radarDevice.decodeBroadcastData(validPayload)

        assertEquals(
            RadarConnectionState.CONNECTED,
            RadarStateRepository.getState(RadarSource.ANT_PLUS).connectionState
        )

        assertTrue("Active ANT+ radar must return isReceivingData == true", radarDevice.isReceivingData())
        assertFalse("Silent peer ANT+ radar must return isReceivingData == false", antRadar2.isReceivingData())
    }

    /**
     * TST-CON-042.2: ANT+ Packet Ingestion Preserves Snooze & Light Mode.
     * Verifies parseTargetsPage() and publishTargets() retain active audioSnoozeState and lightMode.
     */
    @Test
    fun testDecodeBroadcastData_preservesAudioSnoozeAndLightMode() {
        // Pre-configure active audio snooze and light mode in repository
        val activeSnooze = RadarAudioSnoozeState(isSnoozed = true, mode = RadarAudioSnoozeMode.SNOOZE_30M)
        RadarStateRepository.updateState(
            RadarState(
                connectionState = RadarConnectionState.DISCONNECTED,
                lightMode = RadarLightMode.PELOTON,
                isLightControlSupported = true,
                audioSnoozeState = activeSnooze,
                source = RadarSource.ANT_PLUS
            )
        )

        // ANT+ receives packet and publishes CONNECTED
        val validPayload = byteArrayOf(
            0x30.toByte(), 0x01.toByte(), 0x00.toByte(),
            0x10.toByte(), 0x00.toByte(), 0x00.toByte(),
            0x05.toByte(), 0x00.toByte()
        )
        radarDevice.decodeBroadcastData(validPayload)

        // Verify repository retains active snooze and light mode
        val state = RadarStateRepository.getState()
        assertEquals(RadarConnectionState.CONNECTED, state.connectionState)
        assertEquals(RadarLightMode.PELOTON, state.lightMode)
        assertTrue(state.audioSnoozeState.isSnoozed)
        assertEquals(RadarAudioSnoozeMode.SNOOZE_30M, state.audioSnoozeState.mode)
        assertEquals(RadarSource.ANT_PLUS, state.source)
    }

    /**
     * TST-CON-046.3 / REQ-CON-046.1 (ATT-8455):
     * Verifies all 3 ANTBikeRadarDevice RadarState emission paths (publishTargets, onWatchdogTimeout,
     * and shutDown) preserve isAutoMode == false and restore cleanly on RadarLightController.setAutoMode().
     */
    @Test
    fun testAllThreeEmissionSites_preserveManualIsAutoModeAndRestoreOnSetAutoMode() {
        RadarStateRepository.updateControlState {
            it.copy(isLightControlSupported = true, lightMode = RadarLightMode.SOLID, isAutoMode = false)
        }
        assertFalse(RadarStateRepository.getState().isAutoMode)

        val validPayload = byteArrayOf(
            0x30.toByte(), 0x01.toByte(), 0x00.toByte(),
            0x10.toByte(), 0x00.toByte(), 0x00.toByte(),
            0x05.toByte(), 0x00.toByte()
        )

        // 1. publishTargets() via decodeBroadcastData()
        radarDevice.decodeBroadcastData(validPayload)
        assertEquals(RadarConnectionState.CONNECTED, RadarStateRepository.getState().connectionState)
        assertFalse("publishTargets must preserve isAutoMode=false", RadarStateRepository.getState().isAutoMode)

        // 2. onWatchdogTimeout()
        radarDevice.onWatchdogTimeout()
        assertEquals(RadarConnectionState.DISCONNECTED_ERROR, RadarStateRepository.getState().connectionState)
        assertFalse("onWatchdogTimeout must preserve isAutoMode=false", RadarStateRepository.getState().isAutoMode)

        // 3. shutDown()
        radarDevice.shutDown()
        assertEquals(RadarConnectionState.DISCONNECTED, RadarStateRepository.getState().connectionState)
        assertFalse("shutDown must preserve isAutoMode=false", RadarStateRepository.getState().isAutoMode)

        // Explicit restoration via RadarLightController.setAutoMode()
        com.atrainingtracker.banalservice.devices.radar.RadarLightController.setAutoMode()
        assertTrue(RadarStateRepository.getState().isAutoMode)
    }

    /**
     * TST-CON-065.3 / REQ-CON-065.3 (ATT-9814):
     * Verifies valid non-target ANT+ metadata pages (0x50 Manufacturer, 0x52 Battery, 0x01 non-fault)
     * immediately mark RadarSource.ANT_PLUS CONNECTED so isReceivingData() == true (inferring BSportType.BIKE),
     * while 0x01 fault state (state == 2) still transitions to DISCONNECTED_ERROR.
     */
    @Test
    fun testMetadataPages_markAntPlusConnectedForSportInference_andSystemFaultStillDisconnects_tstCon065_3() {
        assertFalse(radarDevice.isReceivingData())

        // Page 0x50 (Manufacturer ID = Garmin = 1) arrives before any 0x30 target page
        val manufacturerPage = byteArrayOf(
            0x50.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(),
            0x01.toByte(), 0x00.toByte(), 0x00.toByte(), 0x00.toByte()
        )
        radarDevice.decodeBroadcastData(manufacturerPage)

        assertEquals(
            RadarConnectionState.CONNECTED,
            RadarStateRepository.getThreatState(RadarSource.ANT_PLUS).connectionState
        )
        assertTrue("ANT+ radar receiving valid metadata page must report isReceivingData() == true", radarDevice.isReceivingData())

        // Page 0x01 with state == 2 (shutdown/error) must still trigger DISCONNECTED_ERROR
        val faultPage = byteArrayOf(0x01.toByte(), 0x02.toByte(), 0, 0, 0, 0, 0, 0)
        radarDevice.decodeBroadcastData(faultPage)
        assertEquals(
            RadarConnectionState.DISCONNECTED_ERROR,
            RadarStateRepository.getThreatState(RadarSource.ANT_PLUS).connectionState
        )
        assertFalse("Fault page state == 2 must make isReceivingData() == false", radarDevice.isReceivingData())
    }

    @Test
    @Tst("TST-STB-051.2")
    fun connectRegistersAndActivatesAllSixScalarSensors_watchdogUnregistersAndReconnectReRegisters_tstStb051_2() {
        var nowMs = 5000L
        every { android.os.SystemClock.elapsedRealtime() } answers { nowMs }

        val registeredCollections = mutableListOf<Collection<MySensor<*>>>()
        every { mockSensorManager.registerSensors(capture(registeredCollections)) } returns Unit

        // Before any ANT+ packet, zero sensors are registered
        verify(exactly = 0) { mockSensorManager.registerSensors(any()) }

        val targetPayload = byteArrayOf(
            0x30.toByte(), 0x01.toByte(), 0x00.toByte(),
            0x08.toByte(), 0x00.toByte(), 0x00.toByte(),
            0x04.toByte(), 0x00.toByte()
        )
        radarDevice.decodeBroadcastData(targetPayload)

        // First packet registers all 6 scalar radar sensors in MySensorManager and activates them
        assertEquals(1, registeredCollections.size)
        val registeredTypes = registeredCollections.first().map { it.sensorType }.toSet()
        assertEquals(
            setOf(
                SensorType.RADAR_THREAT_COUNT,
                SensorType.RADAR_CLOSEST_DISTANCE_m,
                SensorType.RADAR_APPROACH_SPEED_mps,
                SensorType.RADAR_VEHICLE_COUNT,
                SensorType.RADAR_PASSING_DISTANCE_m,
                SensorType.RADAR_LARGE_VEHICLE_COUNT
            ),
            registeredTypes
        )
        for (type in registeredTypes) {
            assertTrue("Sensor $type must be activated on connect", radarDevice.getSensor(type).isActivated)
        }
        assertEquals(1, radarDevice.getSensor(SensorType.RADAR_THREAT_COUNT).value)

        // Subsequent packet does not re-register or spam SENSORS_CHANGED
        nowMs += 125L
        radarDevice.decodeBroadcastData(targetPayload)
        assertEquals(1, registeredCollections.size)

        // Watchdog timeout unregisters and deactivates sensors cleanly
        radarDevice.onWatchdogTimeout()
        verify(exactly = 1) { mockSensorManager.unregisterSensors(any()) }
        for (type in registeredTypes) {
            assertFalse("Sensor $type must be deactivated after watchdog timeout", radarDevice.getSensor(type).isActivated)
        }

        // Reconnect packet re-registers and re-activates all 6 sensors before publishing scalar values
        nowMs += 2000L
        radarDevice.decodeBroadcastData(targetPayload)
        assertEquals(2, registeredCollections.size)
        for (type in registeredTypes) {
            assertTrue("Sensor $type must be re-activated on reconnect", radarDevice.getSensor(type).isActivated)
        }
        assertEquals(1, radarDevice.getSensor(SensorType.RADAR_THREAT_COUNT).value)
    }

    @Test
    @Tst("TST-STB-051.2")
    fun shutDown_releasesChannelWhenCloseThrows_andDropsLateOnChannelAcquiredWithoutLightLeak_tstStb051_2() {
        val isShutDownField = ANTBikeRadarDevice::class.java.getDeclaredField("isShutDown")
        assertTrue(
            "isShutDown must be @Volatile for cross-thread binder visibility",
            Modifier.isVolatile(isShutDownField.modifiers)
        )

        // 1. shutDown() must still call release() in finally when close() throws
        val throwingChannel = mockk<AntChannel>(relaxed = true)
        every { throwingChannel.close() } throws IllegalStateException("Simulated ANT close failure")
        radarDevice.antChannel = throwingChannel
        radarDevice.shutDown()
        verify(exactly = 1) { throwingChannel.close() }
        verify(exactly = 1) { throwingChannel.release() }
        assertNull(radarDevice.antChannel)

        // 2. Late onServiceConnected after shutDown() must abort without acquiring a channel
        mockkConstructor(AntService::class)
        val mockProvider = mockk<AntChannelProvider>(relaxed = true)
        every { anyConstructed<AntService>().channelProvider } returns mockProvider
        every { mockProvider.numChannelsAvailable } returns 8

        var acquirerCalls = 0
        try {
            AntChannelHelper.setChannelAcquirerForTesting { _, _ ->
                acquirerCalls++
                mockk(relaxed = true)
            }
            radarDevice.serviceConnection.onServiceConnected(mockk(relaxed = true), mockk(relaxed = true))
            assertEquals("Post-shutdown onServiceConnected must not acquire channel", 0, acquirerCalls)

            // 3. Late onChannelAcquired arriving after shutDown() must close & release without open() or light leak
            val device2 = ANTBikeRadarDevice(mockContext, mockSensorManager, deviceId = 43L, antDeviceNumber = 22222)
            val lateChannel = mockk<AntChannel>(relaxed = true)
            every { lateChannel.close() } throws IllegalStateException("Late close failure")
            AntChannelHelper.setChannelAcquirerForTesting { _, _ ->
                // Simulate shutDown() racing just before onChannelAcquired(lateChannel) delivers
                device2.shutDown()
                lateChannel
            }
            device2.serviceConnection.onServiceConnected(mockk(relaxed = true), mockk(relaxed = true))

            verify(exactly = 1) { lateChannel.close() }
            verify(exactly = 1) { lateChannel.release() }
            verify(exactly = 0) { lateChannel.open() }
            assertNull("Late channel must not be assigned after shutDown()", device2.antChannel)
            assertNull("Companion light device must not be spawned after shutDown()", device2.companionLightDevice)
        } finally {
            AntChannelHelper.setChannelAcquirerForTesting(null)
        }
    }

    @Test
    @Tst("TST-EXP-056.1", "TST-EXP-056.2", "TST-EXP-056.4")
    fun antPlusRadarRawTelemetryRecording_capturesPages0x30And0x31AndRespectsOptOut() {
        var tempDir: java.io.File? = null
        try {
            // 1. Opt-out / inactive guard: zero timestamp provider invocations
            RadarRawTelemetryRecorder.setActiveRecorderForTest(null)
            var nsCalls = 0
            RadarRawTelemetryRecorder.elapsedRealtimeNanosProvider = {
                nsCalls++
                100L
            }
            val page30WithTarget = byteArrayOf(0x30, 0x01, 0x02, 0x0A, 0x00, 0x00, 0x04, 0x00)
            radarDevice.decodeBroadcastData(page30WithTarget)
            assertEquals("Inactive recorder must not invoke timestamp provider on ANT+ decode", 0, nsCalls)

            // 2. Active recording captures 0x30 target, 0x31 clear page, and survives watchdog/reconnect
            tempDir = java.nio.file.Files.createTempDirectory("ant_radar_raw").toFile()
            val targetFile = java.io.File(tempDir, "2026-12-14_141000.radar_raw.csv.gz")
            val recorder = RadarRawTelemetryRecorder(
                targetFile = targetFile,
                metadata = RadarRawMetadata(appVersion = "5.0.0", sportId = 1L, sessionStartTimeMs = 1000L),
                fileBaseName = "2026-12-14_141000"
            )
            RadarRawTelemetryRecorder.elapsedRealtimeNanosProvider = { 80_000_000_000L }
            RadarRawTelemetryRecorder.wallClockMsProvider = { 1_760_000_080_000L }
            recorder.start()
            RadarRawTelemetryRecorder.setActiveRecorderForTest(recorder)

            // Explicit RX timestamp path (live onReceiveMessage path)
            radarDevice.decodeBroadcastData(page30WithTarget, rxElapsedNs = 77_000_000_000L, rxEpochMs = 1_760_000_077_000L)

            // Default 1-arg overload on clear page 0x31 (page-scoped: must emit targetCount=0 even though bank 0x30 has active target)
            val page31Clear = byteArrayOf(0x31, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00)
            radarDevice.decodeBroadcastData(page31Clear)

            // Simulate watchdog disconnect then recovery frame
            radarDevice.onWatchdogTimeout()
            val page31WithTarget = byteArrayOf(0x31, 0x02, 0x01, 0x08, 0x00, 0x00, 0x05, 0x00)
            radarDevice.decodeBroadcastData(page31WithTarget)

            RadarRawTelemetryRecorder.stopActiveSession()
            assertTrue(targetFile.exists())
            val rows = java.io.FileInputStream(targetFile).use { fis ->
                java.util.zip.GZIPInputStream(fis).bufferedReader(java.nio.charset.StandardCharsets.UTF_8).readLines()
            }.drop(2).mapNotNull { RadarRawTelemetryRow.fromCsvLine(it) }

            assertEquals(3, rows.size)
            assertEquals(RadarRawProtocol.ANT_PLUS, rows[0].protocol)
            assertEquals("ANT:${radarDevice.antDeviceNumber}", rows[0].sourceId)
            assertEquals(77_000_000_000L, rows[0].elapsedRealtimeNs)
            assertEquals(1_760_000_077_000L, rows[0].epochMs)
            assertEquals("3001020A00000400", rows[0].payloadHex)
            assertEquals(1, rows[0].targetCount)
            assertEquals(31.25f, rows[0].rangeMeters!!, 0.01f)
            assertEquals(-1.5f, rows[0].lateralOffsetMeters!!, 0.01f)
            assertEquals(LaneState.PASSING_LANE, rows[0].laneState)

            assertEquals("3100000000000000", rows[1].payloadHex)
            assertEquals(0, rows[1].targetCount)
            assertEquals(80_000_000_000L, rows[1].elapsedRealtimeNs)

            assertEquals("3102010800000500", rows[2].payloadHex)
            assertEquals(ThreatLevel.FAST_APPROACHING, rows[2].threatLevel)
            assertEquals(listOf(1L, 2L, 3L), rows.map { it.frameSeq })
        } finally {
            RadarRawTelemetryRecorder.stopActiveSession()
            RadarRawTelemetryRecorder.setActiveRecorderForTest(null)
            RadarRawTelemetryRecorder.resetClockProvidersForTest()
            tempDir?.deleteRecursively()
        }
    }

    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-CON-028.3")
    fun testPauseAndAutoPauseGating_suppressesCountsAndClearanceWhilePreservingLiveOverlay() {
        com.atrainingtracker.trainingtracker.TrainingApplication.setTrackingModeForTesting(
            com.atrainingtracker.trainingtracker.TrackingMode.READY
        )
        com.atrainingtracker.trainingtracker.TrainingApplication.setAutoPaused(false, null)
        try {
            var nowMs = 5_000L
            every { android.os.SystemClock.elapsedRealtime() } answers { nowMs }
            fun frame(rawRange: Int): ByteArray = byteArrayOf(
                0x30.toByte(), 0x01.toByte(), 0x01.toByte(),
                rawRange.toByte(), 0x00.toByte(), 0x00.toByte(),
                0x03.toByte(), 0x00.toByte()
            )
            val clearFrame = byteArrayOf(0x30.toByte(), 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00)

            // 1. Auto-paused: ANT+ target passes -> live overlay works, vehicleCount stays 0, passingDistance null
            com.atrainingtracker.trainingtracker.TrainingApplication.setTrackingModeForTesting(
                com.atrainingtracker.trainingtracker.TrackingMode.PAUSED
            )
            com.atrainingtracker.trainingtracker.TrainingApplication.setAutoPaused(true, null)
            radarDevice.onTrackingModeChanged(com.atrainingtracker.trainingtracker.TrackingMode.PAUSED, true)
            assertTrue(radarDevice.getWindowAggregator().isPaused())

            for (rawR in intArrayOf(6, 4, 2, 0)) {
                radarDevice.decodeBroadcastData(frame(rawR))
                nowMs += 125L
            }
            assertEquals("ANT+ live overlay must stay active while auto-paused", 1, RadarStateRepository.getState().targets.size)
            assertEquals(ThreatLevel.APPROACHING, RadarStateRepository.getState().overallThreatLevel)

            radarDevice.decodeBroadcastData(clearFrame)
            nowMs += 1_300L
            radarDevice.decodeBroadcastData(clearFrame)
            assertEquals("ANT+ auto-paused pass must NOT increment vehicleCount", 0, radarDevice.getWindowAggregator().getVehicleCount())
            assertNull("ANT+ auto-paused pass must NOT latch passingDistance", radarDevice.getSensor(SensorType.RADAR_PASSING_DISTANCE_m).value)

            // 2. Resume tracking -> next ANT+ overtake counts normally
            com.atrainingtracker.trainingtracker.TrainingApplication.setAutoPaused(false, null)
            com.atrainingtracker.trainingtracker.TrainingApplication.setTrackingModeForTesting(
                com.atrainingtracker.trainingtracker.TrackingMode.TRACKING
            )
            radarDevice.onTrackingModeChanged(com.atrainingtracker.trainingtracker.TrackingMode.TRACKING, false)
            assertFalse(radarDevice.getWindowAggregator().isPaused())

            for (rawR in intArrayOf(6, 4, 2, 0)) {
                radarDevice.decodeBroadcastData(frame(rawR))
                nowMs += 125L
            }
            radarDevice.decodeBroadcastData(clearFrame)
            nowMs += 1_300L
            radarDevice.decodeBroadcastData(clearFrame)
            assertEquals("ANT+ post-resume overtake must increment vehicleCount", 1, radarDevice.getWindowAggregator().getVehicleCount())
            assertEquals(1.5, radarDevice.getSensor(SensorType.RADAR_PASSING_DISTANCE_m).value as Double, 0.01)

            // 3. Entering pause immediately clears passingDistance sensor while preserving vehicleCount
            com.atrainingtracker.trainingtracker.TrainingApplication.setTrackingModeForTesting(
                com.atrainingtracker.trainingtracker.TrackingMode.PAUSED
            )
            radarDevice.onTrackingModeChanged(com.atrainingtracker.trainingtracker.TrackingMode.PAUSED, false)
            assertNull(radarDevice.getSensor(SensorType.RADAR_PASSING_DISTANCE_m).value)
            assertEquals(1, radarDevice.getWindowAggregator().getVehicleCount())
        } finally {
            com.atrainingtracker.trainingtracker.TrainingApplication.setAutoPaused(false, null)
            com.atrainingtracker.trainingtracker.TrainingApplication.setTrackingModeForTesting(
                com.atrainingtracker.trainingtracker.TrackingMode.READY
            )
        }
    }
}
