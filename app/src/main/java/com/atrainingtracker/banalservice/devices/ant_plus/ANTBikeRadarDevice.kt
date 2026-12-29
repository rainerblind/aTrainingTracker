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

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.Protocol
import com.atrainingtracker.banalservice.devices.DeviceType
import com.atrainingtracker.banalservice.devices.Manufacturer
import com.atrainingtracker.banalservice.devices.MyRemoteDevice
import com.atrainingtracker.banalservice.devices.radar.LaneState
import com.atrainingtracker.banalservice.devices.radar.RadarConnectionState
import com.atrainingtracker.banalservice.devices.radar.RadarSource
import com.atrainingtracker.banalservice.devices.radar.RadarState
import com.atrainingtracker.banalservice.devices.radar.RadarStateRepository
import com.atrainingtracker.banalservice.devices.radar.RadarTarget
import com.atrainingtracker.banalservice.devices.radar.RadarThreatState
import com.atrainingtracker.banalservice.devices.radar.RadarWindowAggregator
import com.atrainingtracker.banalservice.devices.radar.ThreatLevel
import com.atrainingtracker.banalservice.devices.radar.VehicleSizeCategory
import com.atrainingtracker.banalservice.devices.raw.RadarRawTelemetryRecorder
import com.atrainingtracker.banalservice.sensor.MySensor
import com.atrainingtracker.banalservice.sensor.MySensorManager
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.dsi.ant.AntService
import com.dsi.ant.channel.AntChannel
import com.dsi.ant.channel.IAntChannelEventHandler
import com.dsi.ant.message.ChannelId
import com.dsi.ant.message.ChannelType
import com.dsi.ant.message.EventCode
import com.dsi.ant.message.LibConfig
import com.dsi.ant.message.LowPrioritySearchTimeout
import com.dsi.ant.message.fromant.BroadcastDataMessage
import com.dsi.ant.message.fromant.ChannelEventMessage
import com.dsi.ant.message.fromant.MessageFromAntType
import com.dsi.ant.message.ipc.AntMessageParcel
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

/**
 * ANT+ Bike Radar Device driver (REQ-CON-032, ATT-5084).
 *
 * Implements the ANT+ Cycling Rearview Radar profile (Device Type 40 / 0x28) using
 * android_antlib_4-16-0.aar over Predefined Network slot 1 (ANT_PLUS).
 */
class ANTBikeRadarDevice(
    context: Context,
    mySensorManager: MySensorManager,
    deviceId: Long,
    val antDeviceNumber: Int
) : MyRemoteDevice(context, mySensorManager, DeviceType.BIKE_RADAR, deviceId) {

    companion object {
        private const val TAG = "ANTBikeRadarDevice"
        private val DEBUG = BANALService.getDebug(true)

        const val BIKE_RADAR_DEVICE_TYPE = 40 // 0x28
        const val BIKE_RADAR_RF_FREQUENCY = 57 // 2457 MHz
        const val BIKE_RADAR_CHANNEL_PERIOD = 4084 // ~8.0235 Hz (counts)
        const val WATCHDOG_TIMEOUT_MS = 3500L

        const val PAGE_RADAR_TARGETS_1_4 = 0x30
        const val PAGE_RADAR_TARGETS_5_8 = 0x31
        const val PAGE_SYSTEM_STATUS = 0x01
        const val PAGE_MANUFACTURER_ID = 0x50
        const val PAGE_PRODUCT_INFO = 0x51
        const val PAGE_BATTERY_STATUS = 0x52

        private fun isTrackingPausedNow(): Boolean =
            TrainingApplication.getTrackingMode() == TrackingMode.PAUSED || TrainingApplication.isAutoPaused()
    }

    internal data class TrackRecord(
        val trackId: Int,
        var rangeMeters: Float,
        var baseId: Int
    )

    private lateinit var threatCountSensor: MySensor<Int>
    private lateinit var closestDistanceSensor: MySensor<Double>
    private lateinit var approachSpeedSensor: MySensor<Double>
    private lateinit var vehicleCountSensor: MySensor<Int>
    private lateinit var passingDistanceSensor: MySensor<Double>
    private lateinit var largeVehicleCountSensor: MySensor<Int>

    private val activeTargets = ConcurrentHashMap<Int, RadarTarget>()
    private val activeTracks = ConcurrentHashMap<Int, TrackRecord>()
    private var nextTrackId = 1
    private var lastWindowSampleMs = 0L
    private val windowAggregator = RadarWindowAggregator { SystemClock.elapsedRealtime() }
    internal var pauseStateProvider: () -> Boolean = { isTrackingPausedNow() }

    init {
        windowAggregator.setPaused(pauseStateProvider())
    }

    private var antService: AntService? = null
    var antChannel: AntChannel? = null
        internal set
    var companionLightDevice: ANTBikeLightDevice? = null
        internal set
    internal var channelAcquisitionHandle: AntChannelHelper.AcquisitionCancellationHandle? = null
    private var isServiceBound = false
    @Volatile
    internal var isShutDown = false
    internal var detectedManufacturerId: Int? = null

    @Volatile
    private var lastPacketReceivedRealtimeMs = 0L

    private val handler = Handler(Looper.getMainLooper())
    private val watchdogRunnable = Runnable {
        onWatchdogTimeout()
    }

    internal val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            if (isShutDown) return
            if (DEBUG) Log.d(TAG, "onServiceConnected to AntRadioService")
            try {
                val serviceInstance = AntService(service)
                antService = serviceInstance
                val provider = serviceInstance.channelProvider
                channelAcquisitionHandle?.cancel()
                channelAcquisitionHandle = AntChannelHelper.acquireAntPlusChannelAsync(
                    mContext,
                    provider,
                    object : AntChannelHelper.ChannelAcquisitionListener {
                        override fun onChannelAcquired(channel: AntChannel) {
                            channelAcquisitionHandle = null
                            if (isShutDown) {
                                closeAndReleaseChannel(channel, "late onChannelAcquired post-shutdown")
                                return
                            }
                            antChannel = channel
                            try {
                                configureChannel(channel)
                            } catch (e: Exception) {
                                Log.e(TAG, "Failed to configure acquired ANT+ radar channel", e)
                                notifyStopSearching(false)
                            }
                        }

                        override fun onAcquisitionFailed(exception: Exception) {
                            channelAcquisitionHandle = null
                            Log.e(TAG, "Failed to acquire ANT+ radar channel", exception)
                            notifyStopSearching(false)
                        }
                    },
                    handler
                )
            } catch (e: Exception) {
                Log.e(TAG, "Failed to initiate ANT+ radar channel acquisition", e)
                notifyStopSearching(false)
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            if (DEBUG) Log.d(TAG, "onServiceDisconnected from AntRadioService")
            channelAcquisitionHandle?.cancel()
            channelAcquisitionHandle = null
            antService = null
            antChannel = null
            onWatchdogTimeout()
        }
    }

    private val channelEventHandler = object : IAntChannelEventHandler {
        override fun onReceiveMessage(messageType: MessageFromAntType, messageParcel: AntMessageParcel) {
            if (isShutDown) return
            when (messageType) {
                MessageFromAntType.BROADCAST_DATA,
                MessageFromAntType.ACKNOWLEDGED_DATA -> {
                    val broadcastMsg = BroadcastDataMessage(messageParcel)
                    val payloadCopy = broadcastMsg.payload?.clone()
                    val recordingActive = RadarRawTelemetryRecorder.isRecordingActive()
                    val rxElapsedNs = if (recordingActive) {
                        RadarRawTelemetryRecorder.currentElapsedRealtimeNanos()
                    } else {
                        0L
                    }
                    val rxEpochMs = if (recordingActive) System.currentTimeMillis() else 0L
                    handler.post {
                        if (isShutDown) return@post
                        decodeBroadcastData(payloadCopy, rxElapsedNs, rxEpochMs)
                        if (isSearching) {
                            notifyStopSearching(true)
                        }
                    }
                }
                MessageFromAntType.CHANNEL_EVENT -> {
                    try {
                        val eventMsg = ChannelEventMessage(messageParcel)
                        val code = eventMsg.eventCode
                        if (code == EventCode.RX_SEARCH_TIMEOUT || code == EventCode.CHANNEL_CLOSED) {
                            handler.post {
                                if (!isShutDown) {
                                    try {
                                        antChannel?.open()
                                    } catch (e: Exception) {
                                        Log.w(TAG, "Error re-opening ANT radar channel on event $code", e)
                                    }
                                }
                            }
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "Error handling channel event during radar search", e)
                    }
                }
                else -> {
                    // Ignore other event types
                }
            }
        }

        override fun onChannelDeath() {
            if (DEBUG) Log.w(TAG, "ANT channel died")
            handler.post {
                if (!isShutDown) {
                    onWatchdogTimeout()
                }
            }
        }
    }

    override fun getProtocol(): Protocol = Protocol.ANT_PLUS

    override fun isReceivingData(): Boolean =
        (lastPacketReceivedRealtimeMs > 0L &&
            SystemClock.elapsedRealtime() - lastPacketReceivedRealtimeMs <= WATCHDOG_TIMEOUT_MS) &&
            RadarStateRepository.getThreatState(RadarSource.ANT_PLUS).connectionState == RadarConnectionState.CONNECTED

    override fun addSensors() {
        threatCountSensor = MySensor(this, SensorType.RADAR_THREAT_COUNT)
        addSensor(threatCountSensor)

        closestDistanceSensor = MySensor(this, SensorType.RADAR_CLOSEST_DISTANCE_m)
        addSensor(closestDistanceSensor)

        approachSpeedSensor = MySensor(this, SensorType.RADAR_APPROACH_SPEED_mps)
        addSensor(approachSpeedSensor)

        vehicleCountSensor = MySensor(this, SensorType.RADAR_VEHICLE_COUNT)
        addSensor(vehicleCountSensor)

        passingDistanceSensor = MySensor(this, SensorType.RADAR_PASSING_DISTANCE_m)
        addSensor(passingDistanceSensor)

        largeVehicleCountSensor = MySensor(this, SensorType.RADAR_LARGE_VEHICLE_COUNT)
        addSensor(largeVehicleCountSensor)
    }

    override fun startSearching() {
        isShutDown = false
        if (AntAdapterAvailabilityTracker.isAdapterAbsent()) {
            notifySearchResult(false)
            return
        }
        notifyStartSearching()
        if (antChannel != null) {
            try {
                antChannel?.open()
            } catch (e: Exception) {
                Log.e(TAG, "Failed to re-open channel", e)
            }
            return
        }
        try {
            isServiceBound = AntService.bindService(mContext, serviceConnection)
            if (!isServiceBound) {
                Log.w(TAG, "AntService.bindService returned false (ANT Radio Service not available)")
                notifyStopSearching(false)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Exception binding AntService", e)
            notifyStopSearching(false)
        }
    }

    fun configureChannel(channel: AntChannel) {
        channel.assign(ChannelType.BIDIRECTIONAL_SLAVE)
        channel.setChannelId(ChannelId(antDeviceNumber, BIKE_RADAR_DEVICE_TYPE, 0))
        channel.setPeriod(BIKE_RADAR_CHANNEL_PERIOD)
        channel.setRfFrequency(BIKE_RADAR_RF_FREQUENCY)
        AntChannelHelper.safeSetAdapterWideLibConfig(channel, LibConfig(true, true, false))
        channel.setSearchTimeout(LowPrioritySearchTimeout.TWENTY_FIVE_SECONDS)
        channel.setChannelEventHandler(channelEventHandler)
        channel.open()
        if (DEBUG) Log.i(TAG, "ANT+ Bike Radar channel opened for device $antDeviceNumber")

        if (companionLightDevice == null) {
            try {
                val lightDev = ANTBikeLightDevice(mContext, antDeviceNumber, expectedManufacturerId = detectedManufacturerId)
                companionLightDevice = lightDev
                val provider = antService?.channelProvider
                lightDev.start(provider)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to start companion ANT+ light device", e)
            }
        }
    }

    @JvmOverloads
    fun decodeBroadcastData(payload: ByteArray?, rxElapsedNs: Long = 0L, rxEpochMs: Long = 0L) {
        if (payload == null || payload.size < 8) return
        lastPacketReceivedRealtimeMs = SystemClock.elapsedRealtime()

        val pageNumber = payload[0].toInt() and 0xFF
        when (pageNumber) {
            PAGE_RADAR_TARGETS_1_4 -> {
                parseTargetsPage(payload, baseId = 0, rxElapsedNs = rxElapsedNs, rxEpochMs = rxEpochMs)
            }
            PAGE_RADAR_TARGETS_5_8 -> {
                parseTargetsPage(payload, baseId = 4, rxElapsedNs = rxElapsedNs, rxEpochMs = rxEpochMs)
            }
            PAGE_SYSTEM_STATUS -> {
                parseSystemStatus(payload)
            }
            PAGE_MANUFACTURER_ID -> {
                parseManufacturerPage(payload)
            }
            PAGE_PRODUCT_INFO -> {
                parseProductInfoPage()
            }
            PAGE_BATTERY_STATUS -> {
                parseBatteryStatusPage(payload)
            }
        }
    }

    private data class RawTarget(
        val rawRange: Int,
        val rawSpeed: Int,
        val threatLevel: ThreatLevel,
        val laneState: LaneState,
        val lateralOffsetMeters: Float?,
        val distanceMeters: Float,
        val approachSpeedMps: Float
    )

    private fun decodeRawTargetsFromPage(payload: ByteArray): MutableList<RawTarget> {
        val threatByte = payload[1].toInt() and 0xFF
        val sideByte = payload[2].toInt() and 0xFF
        val rangeBits = ((payload[3].toLong() and 0xFFL)) or
            ((payload[4].toLong() and 0xFFL) shl 8) or
            ((payload[5].toLong() and 0xFFL) shl 16)
        val speedBits = ((payload[6].toInt() and 0xFF)) or ((payload[7].toInt() and 0xFF) shl 8)
        val rawTargets = mutableListOf<RawTarget>()

        for (i in 0..3) {
            val threatLevelBits = (threatByte ushr (i * 2)) and 0x03
            val threatSideBits = (sideByte ushr (i * 2)) and 0x03
            val rawRange = ((rangeBits ushr (i * 6)) and 0x3F).toInt()
            val rawSpeed = (speedBits ushr (i * 4)) and 0x0F

            // REQ-CON-040.2: Accept 0-bin targets at 0.0m (rawRange == 0) when threatLevelBits > 0
            if (threatLevelBits > 0) {
                rawTargets.add(
                    RawTarget(
                        rawRange = rawRange,
                        rawSpeed = rawSpeed,
                        threatLevel = when (threatLevelBits) {
                            1 -> ThreatLevel.APPROACHING
                            2 -> ThreatLevel.FAST_APPROACHING
                            else -> ThreatLevel.NONE
                        },
                        laneState = when (threatSideBits) {
                            0 -> LaneState.IN_RIDER_LANE
                            1, 2 -> LaneState.PASSING_LANE
                            else -> LaneState.UNKNOWN
                        },
                        lateralOffsetMeters = when (threatSideBits) {
                            0 -> 0.0f
                            1 -> 1.5f // right
                            2 -> -1.5f // left
                            else -> null
                        },
                        distanceMeters = rawRange * 3.125f,
                        approachSpeedMps = rawSpeed * 3.04f
                    )
                )
            }
        }
        rawTargets.sortBy { it.distanceMeters }
        return rawTargets
    }

    private fun parseTargetsPage(
        payload: ByteArray,
        baseId: Int,
        rxElapsedNs: Long = 0L,
        rxEpochMs: Long = 0L
    ) {
        // Restart 3.5s watchdog
        handler.removeCallbacks(watchdogRunnable)
        handler.postDelayed(watchdogRunnable, WATCHDOG_TIMEOUT_MS)

        val rawTargets = decodeRawTargetsFromPage(payload)
        val assignedTrackIds = mutableSetOf<Int>()
        val pageTargets = if (RadarRawTelemetryRecorder.isRecordingActive()) {
            ArrayList<RadarTarget>(rawTargets.size)
        } else {
            null
        }

        for (raw in rawTargets) {
            val rNew = raw.distanceMeters
            // Candidate matching window: r_new in [r_old - 16.0m, r_old + 4.0m] (REQ-CON-040.1)
            val candidates = activeTracks.values.filter { track ->
                track.trackId !in assignedTrackIds &&
                        rNew >= (track.rangeMeters - 16.0f) &&
                        rNew <= (track.rangeMeters + 4.0f)
            }

            val bestMatch = candidates.minByOrNull { kotlin.math.abs(rNew - it.rangeMeters) }
            val trackId: Int
            if (bestMatch != null) {
                trackId = bestMatch.trackId
                bestMatch.rangeMeters = rNew
                bestMatch.baseId = baseId
            } else {
                trackId = nextTrackId++
                activeTracks[trackId] = TrackRecord(trackId, rNew, baseId)
            }
            assignedTrackIds.add(trackId)

            val target = RadarTarget(
                targetId = trackId,
                rangeMeters = raw.distanceMeters,
                approachSpeedMps = raw.approachSpeedMps,
                threatLevel = raw.threatLevel,
                lateralOffsetMeters = raw.lateralOffsetMeters,
                vehicleSizeCategory = VehicleSizeCategory.UNKNOWN_OR_LIGHT,
                laneState = raw.laneState
            )
            activeTargets[trackId] = target
            pageTargets?.add(target)
        }

        // Evict unassigned tracks from reporting page bank (REQ-CON-040.1)
        val evictedTrackIds = activeTracks.values
            .filter { it.baseId == baseId && it.trackId !in assignedTrackIds }
            .map { it.trackId }

        for (id in evictedTrackIds) {
            activeTracks.remove(id)
            activeTargets.remove(id)
        }

        if (pageTargets != null) {
            RadarRawTelemetryRecorder.recordAntPlusFrame(
                antDeviceNumber, payload, pageTargets, rxElapsedNs, rxEpochMs
            )
        }

        publishTargets()
    }

    private fun ensureSensorsRegistered() {
        if (isShutDown || sensorsRegistered()) return
        setLastActive()
        registerSensors()
    }

    private fun publishTargets() {
        val targetsList = activeTargets.values.sortedBy { it.rangeMeters }
        val overallThreat = computeOverallThreatLevel(targetsList)
        val nowMs = SystemClock.elapsedRealtime()

        ensureSensorsRegistered()

        RadarStateRepository.updateThreatState(
            RadarThreatState(
                connectionState = RadarConnectionState.CONNECTED,
                overallThreatLevel = overallThreat,
                targets = targetsList,
                lastUpdateRealtimeMs = nowMs,
                source = RadarSource.ANT_PLUS
            )
        )
        if (companionLightDevice?.isAssociated == true) {
            RadarStateRepository.updateLightState { current ->
                if (current.isLightControlSupported) current else current.copy(isLightControlSupported = true)
            }
        }

        windowAggregator.setPaused(pauseStateProvider())
        windowAggregator.onTargetsUpdated(targetsList, nowMs)

        // 1 Hz gating for scalar sensor updates (REQ-CON-040.4)
        if (lastWindowSampleMs == 0L || nowMs - lastWindowSampleMs >= 1000L) {
            lastWindowSampleMs = nowMs
            val snapshot = windowAggregator.sampleAndResetWindow(nowMs)

            if (::threatCountSensor.isInitialized) {
                threatCountSensor.newValue(snapshot.threatCount)
            }
            if (::closestDistanceSensor.isInitialized) {
                closestDistanceSensor.newValue(snapshot.closestDistanceMeters)
            }
            if (::approachSpeedSensor.isInitialized) {
                approachSpeedSensor.newValue(snapshot.approachSpeedMps)
            }
            if (::vehicleCountSensor.isInitialized) {
                vehicleCountSensor.newValue(snapshot.vehicleCount)
            }
            if (::passingDistanceSensor.isInitialized) {
                passingDistanceSensor.newValue(snapshot.passingDistanceMeters)
            }
            if (::largeVehicleCountSensor.isInitialized) {
                largeVehicleCountSensor.newValue(snapshot.largeVehicleCount)
            }
        }
    }

    private fun computeOverallThreatLevel(targets: List<RadarTarget>): ThreatLevel {
        if (targets.isEmpty()) return ThreatLevel.NONE
        var maxThreat = ThreatLevel.NONE
        for (target in targets) {
            if (target.threatLevel == ThreatLevel.FAST_APPROACHING) {
                return ThreatLevel.FAST_APPROACHING
            } else if (target.threatLevel == ThreatLevel.APPROACHING) {
                maxThreat = ThreatLevel.APPROACHING
            }
        }
        return maxThreat
    }

    fun onWatchdogTimeout() {
        lastPacketReceivedRealtimeMs = 0L
        channelAcquisitionHandle?.cancel()
        channelAcquisitionHandle = null
        activeTargets.clear()
        RadarStateRepository.updateThreatState(
            RadarThreatState(
                connectionState = RadarConnectionState.DISCONNECTED_ERROR,
                overallThreatLevel = ThreatLevel.NONE,
                targets = emptyList(),
                lastUpdateRealtimeMs = SystemClock.elapsedRealtime(),
                source = RadarSource.ANT_PLUS
            )
        )
        resetSensorsToClear()
        if (sensorsRegistered()) {
            unregisterSensors()
        }
    }

    fun resetSensorsToClear() {
        activeTracks.clear()
        nextTrackId = 1
        lastWindowSampleMs = 0L
        if (::threatCountSensor.isInitialized) {
            threatCountSensor.newValue(0)
        }
        if (::closestDistanceSensor.isInitialized) {
            closestDistanceSensor.newValue(null)
        }
        if (::approachSpeedSensor.isInitialized) {
            approachSpeedSensor.newValue(0.0)
        }
        if (::passingDistanceSensor.isInitialized) {
            passingDistanceSensor.newValue(null)
        }
    }

    override fun onTrackingModeChanged(mode: TrackingMode, isAutoPaused: Boolean) {
        val paused = mode == TrackingMode.PAUSED || isAutoPaused
        windowAggregator.setPaused(paused)
        if (paused && ::passingDistanceSensor.isInitialized) {
            passingDistanceSensor.newValue(null)
        }
    }

    public override fun onAccumulatorsReset() {
        super.onAccumulatorsReset()
        windowAggregator.resetSession()
        windowAggregator.setPaused(pauseStateProvider())
        lastWindowSampleMs = 0L
        if (::vehicleCountSensor.isInitialized) {
            vehicleCountSensor.newValue(0)
        }
        if (::largeVehicleCountSensor.isInitialized) {
            largeVehicleCountSensor.newValue(0)
        }
    }

    private fun ensureAntConnectedOnMetadataPage() {
        handler.removeCallbacks(watchdogRunnable)
        handler.postDelayed(watchdogRunnable, WATCHDOG_TIMEOUT_MS)
        ensureSensorsRegistered()
        if (RadarStateRepository.getThreatState(RadarSource.ANT_PLUS).connectionState != RadarConnectionState.CONNECTED) {
            val targetsList = activeTargets.values.sortedBy { it.rangeMeters }
            RadarStateRepository.updateThreatState(
                RadarThreatState(
                    connectionState = RadarConnectionState.CONNECTED,
                    overallThreatLevel = computeOverallThreatLevel(targetsList),
                    targets = targetsList,
                    lastUpdateRealtimeMs = SystemClock.elapsedRealtime(),
                    source = RadarSource.ANT_PLUS
                )
            )
        }
    }

    private fun parseSystemStatus(payload: ByteArray) {
        val state = payload[1].toInt() and 0xFF
        if (state == 2) {
            onWatchdogTimeout()
        } else {
            ensureAntConnectedOnMetadataPage()
        }
    }

    private fun parseManufacturerPage(payload: ByteArray) {
        ensureAntConnectedOnMetadataPage()
        val manufacturerId = (payload[4].toInt() and 0xFF) or ((payload[5].toInt() and 0xFF) shl 8)
        detectedManufacturerId = manufacturerId
        val manufacturerName = Manufacturer.getName(manufacturerId)
        if (manufacturerName != null) {
            mDevicesDatabaseManager.setManufacturerName(mDeviceId, manufacturerName)
        }
        companionLightDevice?.expectedManufacturerId = manufacturerId
    }

    private fun parseProductInfoPage() {
        ensureAntConnectedOnMetadataPage()
    }

    private fun parseBatteryStatusPage(payload: ByteArray) {
        ensureAntConnectedOnMetadataPage()
        val descriptiveByte = payload[7].toInt() and 0xFF
        val batteryStatusCode = (descriptiveByte ushr 4) and 0x07
        val percentage = when (batteryStatusCode) {
            1 -> 100
            2 -> 80
            3 -> 50
            4 -> 20
            5 -> 5
            else -> -1
        }
        if (percentage >= 0) {
            mBatteryPercentage = percentage
            mDevicesDatabaseManager.setBatteryPercentage(mDeviceId, percentage)
        }
    }

    fun getActiveTargets(): Map<Int, RadarTarget> = Collections.unmodifiableMap(activeTargets)
    internal fun getActiveTracks(): Map<Int, TrackRecord> = Collections.unmodifiableMap(activeTracks)
    internal fun getWindowAggregator(): RadarWindowAggregator = windowAggregator

    override fun shutDown() {
        isShutDown = true
        lastPacketReceivedRealtimeMs = 0L
        handler.removeCallbacksAndMessages(null)
        channelAcquisitionHandle?.cancel()
        channelAcquisitionHandle = null
        try {
            companionLightDevice?.stop()
        } catch (e: Exception) {
            Log.w(TAG, "Error stopping companion ANT+ light device", e)
        }
        companionLightDevice = null
        val channelToClose = antChannel
        antChannel = null
        closeAndReleaseChannel(channelToClose, "shutDown")
        if (isServiceBound) {
            try {
                mContext.unbindService(serviceConnection)
            } catch (e: Exception) {
                Log.w(TAG, "Error unbinding AntService", e)
            }
            isServiceBound = false
        }
        antService = null
        activeTargets.clear()
        RadarStateRepository.updateThreatState(
            RadarThreatState(
                connectionState = RadarConnectionState.DISCONNECTED,
                overallThreatLevel = ThreatLevel.NONE,
                targets = emptyList(),
                lastUpdateRealtimeMs = SystemClock.elapsedRealtime(),
                source = RadarSource.ANT_PLUS
            )
        )
        resetSensorsToClear()
        super.shutDown()
    }

    @Suppress("TooGenericExceptionCaught")
    private fun closeAndReleaseChannel(channel: AntChannel?, reason: String) {
        if (channel == null) return
        try {
            channel.close()
        } catch (e: Exception) {
            Log.w(TAG, "Error closing ANT channel ($reason)", e)
        } finally {
            try {
                channel.release()
            } catch (e: Exception) {
                Log.w(TAG, "Error releasing ANT channel ($reason)", e)
            }
        }
    }

    @Suppress("TooGenericExceptionCaught")
    override fun notifySensorsChanged() {
        try {
            super.notifySensorsChanged()
        } catch (_: Exception) {
            // Unit test / headless environment guard where Intent or package manager is not mocked
        }
    }

    @androidx.annotation.VisibleForTesting
    fun setLastPacketReceivedRealtimeMsForTesting(timeMs: Long) {
        lastPacketReceivedRealtimeMs = timeMs
    }
}
