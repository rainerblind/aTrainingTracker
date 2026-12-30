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

package com.atrainingtracker.trainingtracker

import android.app.NotificationManager
import android.bluetooth.BluetoothGattCharacteristic
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.location.Location
import android.media.AudioAttributes
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.devices.AttFusedDevice
import com.atrainingtracker.banalservice.devices.ProtocolType
import com.atrainingtracker.banalservice.devices.RrBeatEvent
import com.atrainingtracker.banalservice.devices.SpeedAndLocationDevice_GPS
import com.atrainingtracker.banalservice.devices.ant_plus.ANTBikeLightDevice
import com.atrainingtracker.banalservice.devices.ant_plus.ANTBikeRadarDevice
import com.atrainingtracker.banalservice.devices.bluetooth_le.BTLEBikePowerDevice
import com.atrainingtracker.banalservice.devices.bluetooth_le.BTLEHeartRateDevice
import com.atrainingtracker.banalservice.devices.bluetooth_le.BTLERadarDevice
import com.atrainingtracker.banalservice.devices.radar.RadarConnectionState
import com.atrainingtracker.banalservice.devices.radar.RadarLightController
import com.atrainingtracker.banalservice.devices.radar.RadarLightMode
import com.atrainingtracker.banalservice.devices.radar.RadarSource
import com.atrainingtracker.banalservice.devices.radar.RadarStateRepository
import com.atrainingtracker.banalservice.devices.radar.ThreatLevel
import com.atrainingtracker.banalservice.sensor.MySensorManager
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.activities.MainActivityWithNavigation
import com.atrainingtracker.trainingtracker.audio.radar.RadarAudioSynthesizer
import com.atrainingtracker.trainingtracker.database.ElevationCacheDatabaseManager
import com.atrainingtracker.trainingtracker.database.ElevationCacheDbHelper
import com.atrainingtracker.trainingtracker.database.LapsDatabaseManager
import com.atrainingtracker.trainingtracker.repositories.WorkoutDeletionHelper
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import com.atrainingtracker.trainingtracker.elevation.ElevationResult
import com.atrainingtracker.trainingtracker.elevation.ElevationService
import com.atrainingtracker.trainingtracker.exporter.BaseExporter
import com.atrainingtracker.trainingtracker.exporter.ExportInfo
import com.atrainingtracker.trainingtracker.exporter.ExportType
import com.atrainingtracker.trainingtracker.exporter.FileFormat
import com.atrainingtracker.trainingtracker.exporter.uploader.StravaUploader
import com.atrainingtracker.trainingtracker.exporter.writer.CSVFileWriter
import com.atrainingtracker.trainingtracker.exporter.writer.FitFileWriter
import com.atrainingtracker.trainingtracker.exporter.writer.GPXFileWriter
import com.atrainingtracker.trainingtracker.exporter.writer.TCXFileWriter
import com.atrainingtracker.trainingtracker.migration.BackupManager
import com.atrainingtracker.trainingtracker.migration.SecureZipExtractor
import com.atrainingtracker.trainingtracker.routes.GeoUtils
import com.atrainingtracker.trainingtracker.security.AuthCredentialsStore
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.tracker.TrackerService
import com.atrainingtracker.trainingtracker.tracker.WorkoutPostProcessingCoordinator
import com.atrainingtracker.trainingtracker.ui.components.export.ExportStatusRepository
import com.garmin.fit.Decode
import com.garmin.fit.FileIdMesg
import com.garmin.fit.MesgBroadcaster
import com.garmin.fit.RecordMesg
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import javax.xml.parsers.DocumentBuilderFactory

/**
 * ASPICE SYS.4 Real APK System Interface Integration Verification Suite
 * (ATT-9520 / Finding C-06, REQ-PRO-140, TST-PRO-140.1).
 *
 * Executes one real integration verification measure per System Interface (SYS-IF-01..06)
 * directly inside the debug APK (com.atrainingtracker.debug) on emulator-5554:
 * - SYS-INT-001 -> SYS-IF-01 (BLE GATT telemetry, radar threat stream & watchdog)
 * - SYS-INT-002 -> SYS-IF-02 (ANT+ wireless IPC radar decoding & bike light control)
 * - SYS-INT-003 -> SYS-IF-03 (GNSS location provider acquisition & null-island rejection)
 * - SYS-INT-004 -> SYS-IF-04 (Foreground Service lifecycle, barometer & safety audio)
 * - SYS-INT-005 -> SYS-IF-05 (Mocked cloud REST endpoint: Strava upload/429 & Open-Meteo DEM)
 * - SYS-INT-006 -> SYS-IF-06 (SQLite VFS, FIT/TCX/GPX/CSV export, .attbackup & Zip Slip guard)
 */
@RunWith(AndroidJUnit4::class)
class SystemInterfaceIntegrationAndroidTest {

    @get:Rule
    val permissionRule: GrantPermissionRule = AndroidTestHarness.createDefaultPermissionRule()

    private fun appContext(): Context = InstrumentationRegistry.getInstrumentation().targetContext

    private class HarnessBleHrDevice(
        context: Context,
        sensorManager: MySensorManager,
        deviceId: Long,
        address: String
    ) : BTLEHeartRateDevice(context, sensorManager, deviceId, address) {
        override fun notifySensorsChanged() {}
        fun registerForTest() = super.registerSensors()
    }

    private class HarnessBlePowerDevice(
        context: Context,
        sensorManager: MySensorManager,
        deviceId: Long,
        address: String
    ) : BTLEBikePowerDevice(context, sensorManager, deviceId, address) {
        override fun addSensors() {
            addPowerSensor()
            addPowerBalanceSensor()
            addCadenceSensor()
            mIsPowerBalanceSupported = true
            mIsCrankRevolutionDataSupported = true
        }

        override fun notifySensorsChanged() {}
        fun registerForTest() = super.registerSensors()

        fun ingest(characteristic: BluetoothGattCharacteristic) {
            measurementCharacteristicUpdate(null, characteristic)
        }
    }

    private class HarnessBleRadarDevice(
        context: Context,
        sensorManager: MySensorManager,
        deviceId: Long,
        address: String
    ) : BTLERadarDevice(context, sensorManager, deviceId, address) {
        override fun notifySensorsChanged() {}
        fun markConnected() = setStateForTesting(State.CONNECTED_WITH_SERVICE)
    }

    private fun buildJsonResponse(request: Request, code: Int, json: String): Response {
        val mediaType = "application/json".toMediaType()
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code in 200..299) "OK" else "Error")
            .body(json.toResponseBody(mediaType))
            .build()
    }

    /**
     * SYS-INT-001 | SYS-IF-01 | SYSREQ-TRK-001, SYSREQ-TRK-002, SYSREQ-TRK-007,
     * SYSREQ-TRK-011, SYSREQ-TRK-012, SYSREQ-DEX-007 | TST-PRO-140.1
     */
    @Test
    @Tst("TST-PRO-140.1")
    fun sysInt001_bleGattTelemetryAndRadarWatchdog() {
        val context = appContext()
        val sensorManager = MySensorManager(context)
        RadarStateRepository.reset()
        RadarLightController.reset()

        val hrDevice = HarnessBleHrDevice(context, sensorManager, 95201L, "AA:BB:CC:95:20:01")
        val powerDevice = HarnessBlePowerDevice(context, sensorManager, 95202L, "AA:BB:CC:95:20:02")
        val radarDevice = HarnessBleRadarDevice(context, sensorManager, 95203L, "DC:2C:26:95:20:03")

        try {
            // 1. BLE HR (0x2A37) wire payload matching device_testing/ble_hr_simulator.py (140 bpm, RR=438)
            hrDevice.registerForTest()
            val beats = mutableListOf<RrBeatEvent>()
            hrDevice.addRrBeatListener { beats.add(it) }
            val hrPayload = byteArrayOf(0x10.toByte(), 140.toByte(), 0xB6.toByte(), 0x01.toByte())
            hrDevice.parseHeartRateMeasurement(hrPayload, 200_000L)

            assertEquals(140, sensorManager.getSensor(SensorType.HR)?.value)
            assertEquals(1, beats.size)
            assertEquals(ProtocolType.BLE, beats[0].protocol)
            assertEquals(427.73, beats[0].rrMs, 0.2)

            // 2. BLE Cycling Power (0x2A63) matching device_testing/ble_power_simulator.py
            powerDevice.registerForTest()
            val pwrUuid = UUID.fromString("00002a63-0000-1000-8000-00805f9b34fb")
            val pwrChar = BluetoothGattCharacteristic(
                pwrUuid,
                BluetoothGattCharacteristic.PROPERTY_NOTIFY,
                0
            )
            // Packet 1: 200 W, 54% balance (108), crank rev 100, time 1024
            @Suppress("DEPRECATION")
            pwrChar.setValue(
                byteArrayOf(
                    0x21.toByte(), 0x00.toByte(),
                    0xC8.toByte(), 0x00.toByte(),
                    108.toByte(),
                    100.toByte(), 0x00.toByte(),
                    0x00.toByte(), 0x04.toByte()
                )
            )
            powerDevice.ingest(pwrChar)
            assertEquals(200, sensorManager.getSensor(SensorType.POWER)?.value)

            // Packet 2: 275 W, 50% balance (100), crank rev 103 (+3), time 3072 (+2.0s) -> 90 rpm
            @Suppress("DEPRECATION")
            pwrChar.setValue(
                byteArrayOf(
                    0x21.toByte(), 0x00.toByte(),
                    0x13.toByte(), 0x01.toByte(),
                    100.toByte(),
                    103.toByte(), 0x00.toByte(),
                    0x00.toByte(), 0x0C.toByte()
                )
            )
            powerDevice.ingest(pwrChar)
            assertEquals(275, sensorManager.getSensor(SensorType.POWER)?.value)
            assertEquals(90.0, (sensorManager.getSensor(SensorType.CADENCE)?.value as Number).toDouble(), 0.1)

            // 3. BLE Garmin Varia Radar V2 (6a4e3204) matching device_testing/ble_radar_simulator.py
            val allClearTargets = BTLERadarDevice.parseV2ThreatPacket(byteArrayOf(0x02, 0x00))
            assertNotNull("V2 all-clear frame must parse cleanly", allClearTargets)
            assertTrue("V2 all-clear must decode 0 targets", allClearTargets!!.isEmpty())

            val packed = (Math.round(-1.2f * 10f) and 0x7FF) or ((Math.round(120.5f * 10f) and 0x1FFF) shl 11)
            val v2Threat = byteArrayOf(
                0x02, 0x38,
                0x01, 26.toByte(),
                (packed and 0xFF).toByte(),
                ((packed shr 8) and 0xFF).toByte(),
                ((packed shr 16) and 0xFF).toByte(),
                16.toByte(), 8.toByte(), (-Math.round(22.4f * 2f)).toByte(), 0x80.toByte()
            )
            val parsedTargets = BTLERadarDevice.parseV2ThreatPacket(v2Threat)
            assertNotNull("V2 threat packet must decode", parsedTargets)
            assertEquals(1, parsedTargets!!.size)

            radarDevice.markConnected()
            radarDevice.processTargetsForTesting(parsedTargets)
            assertEquals(1, RadarStateRepository.getState().targets.size)

            // Verify 3,500 ms watchdog transitions to DISCONNECTED_ERROR
            assertEquals(3_500L, BTLERadarDevice.WATCHDOG_TIMEOUT_MS)
            radarDevice.watchdogRunnableForTesting.run()
            assertEquals(RadarConnectionState.DISCONNECTED_ERROR, RadarStateRepository.getState().connectionState)
            assertEquals(RadarSource.BLE, RadarStateRepository.getState().source)
        } finally {
            radarDevice.shutDown()
            powerDevice.shutDown()
            hrDevice.shutDown()
            sensorManager.shutDown()
            RadarLightController.reset()
            RadarStateRepository.reset()
        }
    }

    /**
     * SYS-INT-002 | SYS-IF-02 | SYSREQ-TRK-001, SYSREQ-TRK-007 | TST-PRO-140.1
     */
    @Test
    @Tst("TST-PRO-140.1")
    fun sysInt002_antPlusRadarIpcAndLightControl() {
        val context = appContext()
        val sensorManager = MySensorManager(context)
        RadarStateRepository.reset()
        RadarLightController.reset()

        val antRadar = ANTBikeRadarDevice(context, sensorManager, 95204L, 45102)
        val antLight = ANTBikeLightDevice(context, 45102)

        try {
            assertEquals(40, ANTBikeRadarDevice.BIKE_RADAR_DEVICE_TYPE)
            assertEquals(35, ANTBikeLightDevice.BIKE_LIGHT_DEVICE_TYPE)
            assertEquals(3_500L, ANTBikeRadarDevice.WATCHDOG_TIMEOUT_MS)

            // Authentic 8-byte ANT+ Page 0x30 target frame
            val radarPage30 = byteArrayOf(
                0x30.toByte(), 0x01.toByte(), 0x00.toByte(),
                0x10.toByte(), 0x00.toByte(), 0x00.toByte(),
                0x05.toByte(), 0x00.toByte()
            )
            antRadar.decodeBroadcastData(radarPage30)

            val activeState = RadarStateRepository.getState()
            assertEquals(RadarConnectionState.CONNECTED, activeState.connectionState)
            assertEquals(RadarSource.ANT_PLUS, activeState.source)
            assertEquals(1, activeState.targets.size)

            antRadar.onWatchdogTimeout()
            val errorState = RadarStateRepository.getState()
            assertEquals(RadarConnectionState.DISCONNECTED_ERROR, errorState.connectionState)
            assertEquals(ThreatLevel.NONE, errorState.overallThreatLevel)
            assertTrue(errorState.targets.isEmpty())

            // Authentic 8-byte ANT+ Bike Light Page 0x01 (associated index=1, tail light, DAY_FLASH=7)
            val lightPage01 = byteArrayOf(
                0x01.toByte(), 0x01.toByte(), 0x02.toByte(), 0x07.toByte(),
                0x00.toByte(), 0x00.toByte(), 0x00.toByte(), 0x00.toByte()
            )
            antLight.decodeBroadcastData(lightPage01, 45102)

            assertTrue("ANT+ bike light must register association", antLight.isAssociated)
            assertEquals(RadarLightMode.DAY_FLASH, antLight.currentLightMode)
            assertTrue(
                "RadarStateRepository must report light control supported",
                RadarStateRepository.getState().isLightControlSupported
            )

            // Verify mode-control command byte mapping across all 5 ANT+ light modes
            assertEquals(ANTBikeLightDevice.ANT_LIGHT_MODE_OFF.toByte(), antLight.mapModeToAntByte(RadarLightMode.OFF))
            assertEquals(
                ANTBikeLightDevice.ANT_LIGHT_MODE_SOLID_HIGH.toByte(),
                antLight.mapModeToAntByte(RadarLightMode.SOLID)
            )
            assertEquals(
                ANTBikeLightDevice.ANT_LIGHT_MODE_SOLID_LOW.toByte(),
                antLight.mapModeToAntByte(RadarLightMode.PELOTON)
            )
            assertEquals(
                ANTBikeLightDevice.ANT_LIGHT_MODE_DAY_FLASH.toByte(),
                antLight.mapModeToAntByte(RadarLightMode.DAY_FLASH)
            )
            assertEquals(
                ANTBikeLightDevice.ANT_LIGHT_MODE_NIGHT_FLASH.toByte(),
                antLight.mapModeToAntByte(RadarLightMode.NIGHT_FLASH)
            )

            // Verify wildcard fallback sender-ID filtering rejects mismatched ANT+ sender
            antLight.triedWildcardFallback = true
            assertTrue("Expected matching ANT+ device ID 45102 to be accepted", antLight.isDeviceAcceptable(45102))
            assertFalse("Expected unrelated ANT+ device ID 99999 to be rejected", antLight.isDeviceAcceptable(99999))
            val rogueLightPage = byteArrayOf(
                0x01.toByte(), 0x01.toByte(), 0x02.toByte(), 0x00.toByte(),
                0x00.toByte(), 0x00.toByte(), 0x00.toByte(), 0x00.toByte()
            )
            antLight.decodeBroadcastData(rogueLightPage, 99999)
            assertEquals(
                "Mismatched ANT+ sender must not alter currentLightMode",
                RadarLightMode.DAY_FLASH,
                antLight.currentLightMode
            )
        } finally {
            antRadar.shutDown()
            antLight.stop()
            sensorManager.shutDown()
            RadarLightController.reset()
            RadarStateRepository.reset()
        }
    }

    /**
     * SYS-INT-003 | SYS-IF-03 | SYSREQ-TRK-003, SYSREQ-TRK-004,
     * SYSREQ-TRK-008, SYSREQ-TRK-009 | TST-PRO-140.1
     */
    @Test
    @Tst("TST-PRO-140.1")
    fun sysInt003_gnssLocationProviderAndNullIslandRejection() {
        val context = appContext()
        val sensorManager = MySensorManager(context)
        val prevMode = TrainingApplication.getTrackingMode()
        var gpsDevice: SpeedAndLocationDevice_GPS? = null

        try {
            TrainingApplication.setTrackingModeForTesting(TrackingMode.TRACKING)
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                gpsDevice = SpeedAndLocationDevice_GPS(context, sensorManager)
            }
            val device = gpsDevice!!
            assertTrue(
                "SpeedAndLocationDevice_GPS must bind Android GPS_PROVIDER on emulator",
                device.isLocationUpdatesRegistered
            )

            // Canonical null-island (0.0, 0.0) coordinate rejection (SYS-IF-03 / SYSREQ-TRK-004)
            assertFalse("Null-island (0.0, 0.0) must be rejected", GeoUtils.isValidGpsCoordinate(0.0, 0.0))
            assertTrue("Munich coordinates must be accepted", GeoUtils.isValidGpsCoordinate(48.1370, 11.5750))

            // Consecutive Munich route fixes (matching device_testing/fake_gps.py coordinates)
            val fix1 = Location("gps").apply {
                latitude = 48.1370
                longitude = 11.5750
                altitude = 519.0
                accuracy = 4.0f
                speed = 9.0f
                time = 1_001_000L
            }
            val fix2 = Location("gps").apply {
                latitude = 48.1374
                longitude = 11.5750
                altitude = 520.0
                accuracy = 4.0f
                speed = 9.5f
                time = 1_006_000L
            }
            val fix3 = Location("gps").apply {
                latitude = 48.1378
                longitude = 11.5750
                altitude = 521.0
                accuracy = 4.0f
                speed = 10.0f
                time = 1_011_000L
            }
            device.onLocationChanged(fix1)
            device.onLocationChanged(fix2)
            device.onLocationChanged(fix3)

            val lat = sensorManager.getSensor(SensorType.LATITUDE)?.value as? Double
            val lon = sensorManager.getSensor(SensorType.LONGITUDE)?.value as? Double
            val spd = (sensorManager.getSensor(SensorType.SPEED_mps)?.value as? Number)?.toDouble()
            val dist = (sensorManager.getSensor(SensorType.DISTANCE_m)?.value as? Number)?.toDouble()

            assertNotNull("LATITUDE must be populated", lat)
            assertNotNull("LONGITUDE must be populated", lon)
            assertNotNull("SPEED_mps must be populated", spd)
            assertNotNull("DISTANCE_m must be populated", dist)
            assertEquals(48.1378, lat!!, 0.0001)
            assertEquals(11.5750, lon!!, 0.0001)
            assertTrue("SPEED_mps must be > 0", spd!! > 0.0)
            assertTrue("DISTANCE_m must accumulate across fixes (> 50m), actual=$dist", dist!! > 50.0)
        } finally {
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                gpsDevice?.shutDown()
            }
            TrainingApplication.setTrackingModeForTesting(prevMode)
            sensorManager.shutDown()
        }
    }

    /**
     * SYS-INT-004 | SYS-IF-04 | SYSREQ-TRK-005, SYSREQ-TRK-006, SYSREQ-TRK-007,
     * SYSREQ-TRK-008, SYSREQ-TRK-009, SYSREQ-TRK-010, SYSREQ-TRK-012, SYSREQ-TRK-013 | TST-PRO-140.1
     */
    @Test
    @Tst("TST-PRO-140.1", "TST-PRO-183.3")
    fun sysInt004_platformFgsBarometerAndAudioLifecycle() {
        val context = appContext()
        val sensorManager = MySensorManager(context)
        var fusedDevice: AttFusedDevice? = null

        try {
            // 1. Onboard barometer driver registration on real Android SensorManager
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                fusedDevice = AttFusedDevice(context, sensorManager)
            }
            assertNotNull(
                "AttFusedDevice must expose ALTITUDE sensor",
                fusedDevice?.getSensor(SensorType.ALTITUDE)
            )

            // 2. Audible safety alert routing contract (USAGE_MEDIA / USAGE_ALARM, never sonification)
            val attrs = RadarAudioSynthesizer.createAudioAttributes()
            assertTrue(
                "Radar audio usage must be USAGE_MEDIA or USAGE_ALARM",
                attrs.usage == AudioAttributes.USAGE_MEDIA || attrs.usage == AudioAttributes.USAGE_ALARM
            )
            assertTrue("Approach PCM must be non-empty", RadarAudioSynthesizer.synthesizeApproachPcm().isNotEmpty())

            // 3. Real MainActivityWithNavigation + TrackerService Foreground Service lifecycle
            val scenario = ActivityScenario.launch(MainActivityWithNavigation::class.java)
            scenario.use {
                var syntheticWorkoutId = -1L
                try {
                    val maxExistingWorkoutId = AndroidTestHarness.queryMaxWorkoutId(context)
                    val startIntent = Intent(TrainingApplication.REQUEST_START_TRACKING)
                        .setPackage(context.packageName)
                    context.sendBroadcast(startIntent)

                    val started = AndroidTestHarness.waitUntil(timeoutMs = 6_000L) {
                        TrainingApplication.isTracking() &&
                            TrackerService.isRunning() &&
                            TrainingApplication.getActiveWorkoutID() > maxExistingWorkoutId
                    }
                    syntheticWorkoutId = TrainingApplication.getActiveWorkoutID()
                    assertTrue(
                        "TrackerService must enter active FGS tracking state with new workout ID",
                        started && syntheticWorkoutId > maxExistingWorkoutId
                    )

                    val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    AndroidTestHarness.waitUntil(timeoutMs = 3_000L) {
                        nm.activeNotifications.isNotEmpty()
                    }
                    assertTrue(
                        "TrackerService FGS must post an active OS notification",
                        nm.activeNotifications.isNotEmpty()
                    )

                    val stopIntent = Intent(TrainingApplication.REQUEST_STOP_TRACKING)
                        .setPackage(context.packageName)
                    context.sendBroadcast(stopIntent)

                    val stoppedAndDrained = AndroidTestHarness.waitUntil(timeoutMs = 8_000L) {
                        !TrainingApplication.isTracking() &&
                            !TrackerService.isRunning() &&
                            !WorkoutPostProcessingCoordinator.hasActiveWork()
                    }
                    assertTrue("App must return to non-tracking state after stop", stoppedAndDrained && !TrainingApplication.isTracking())
                } finally {
                    AndroidTestHarness.stopTrackingAndDeleteWorkout(context, syntheticWorkoutId)
                }
            }
        } finally {
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                fusedDevice?.shutDown()
            }
            sensorManager.shutDown()
        }
    }

    /**
     * SYS-INT-005 | SYS-IF-05 | SYSREQ-DEX-003, SYSREQ-DEX-004,
     * SYSREQ-DEX-006, SYSREQ-DEX-008 | TST-PRO-140.1
     */
    @Test
    @Tst("TST-PRO-140.1", "TST-PRO-183.3")
    fun sysInt005_cloudRestStravaAndDemMockEndpoint() {
        val context = appContext()
        val fileBaseName = "sys4_cloud_2026_11_27"
        val summariesDb = WorkoutSummariesDatabaseManager.getInstance(context).database
        val stravaInfo = ExportInfo(fileBaseName, FileFormat.STRAVA, ExportType.COMMUNITY)
        val fitFile = File(BaseExporter.getBaseDirFile(context), stravaInfo.shortPath)
        val prevToken = TrainingApplication.getStravaAccessToken()
        val prevExpiry = TrainingApplication.getStravaTokenExpiresAt()
        var seededId = -1L

        try {
            // Seed valid non-expired token so StravaHelper.getRefreshedAccessToken() stays offline
            TrainingApplication.setStravaAccessToken("sys4-mock-oauth-token")
            TrainingApplication.setStravaTokenExpiresAt(((System.currentTimeMillis() / 1000L) + 3600L).toInt())

            seededId = summariesDb.insertOrThrow(WorkoutSummaries.TABLE, null, ContentValues().apply {
                put(WorkoutSummaries.WORKOUT_NAME, "SYS4 Cloud Mock Ride")
                put(WorkoutSummaries.FILE_BASE_NAME, fileBaseName)
                put(WorkoutSummaries.SPORT_ID, 3L)
                put(WorkoutSummaries.B_SPORT, BSportType.BIKE.name)
                put(WorkoutSummaries.TIME_START, "2026-11-27 12:00:00")
                put(WorkoutSummaries.TIME_ACTIVE_s, 600)
                put(WorkoutSummaries.TIME_TOTAL_s, 600)
                put(WorkoutSummaries.DISTANCE_TOTAL_m, 5000.0)
                put(WorkoutSummaries.FINISHED, 1)
            })

            fitFile.parentFile?.mkdirs()
            fitFile.writeBytes(
                byteArrayOf(
                    0x0E, 0x20, 0x8D.toByte(), 0x08, 0x00, 0x00, 0x00, 0x00,
                    '.'.code.toByte(), 'F'.code.toByte(), 'I'.code.toByte(), 'T'.code.toByte(), 0x00, 0x00
                )
            )

            val visited = mutableListOf<String>()
            var polls = 0
            val mockStravaInterceptor = Interceptor { chain ->
                val req = chain.request()
                val path = req.url.encodedPath
                visited.add("${req.method} $path")
                when {
                    req.method == "POST" && path == "/api/v3/uploads" ->
                        buildJsonResponse(req, 201, """{"id": 95201, "status": "Processing."}""")
                    req.method == "GET" && path == "/api/v3/uploads/95201" -> {
                        polls++
                        if (polls == 1) {
                            buildJsonResponse(req, 200, """{"id": 95201, "status": "Processing."}""")
                        } else {
                            buildJsonResponse(
                                req,
                                200,
                                """{"id": 95201, "activity_id": "9520888", "status": "Your activity is ready."}"""
                            )
                        }
                    }
                    req.method == "GET" && path == "/api/v3/activities/9520888" ->
                        buildJsonResponse(req, 200, """{"id": 9520888, "name": "Afternoon Ride", "description": ""}""")
                    req.method == "PUT" && path == "/api/v3/activities/9520888" ->
                        buildJsonResponse(req, 200, """{"id": 9520888, "name": "SYS4 Cloud Mock Ride"}""")
                    else -> buildJsonResponse(req, 404, "{}")
                }
            }

            val uploader = StravaUploader(
                context,
                OkHttpClient.Builder().addInterceptor(mockStravaInterceptor).build()
            ).apply { sleepStrategy = {} }
            val result = uploader.uploadToStrava(stravaInfo, fitFile, "sys4-mock-oauth-token")

            assertTrue("Mocked Strava upload must succeed: ${result.answer()}", result.success())
            assertTrue("Must POST /api/v3/uploads", visited.contains("POST /api/v3/uploads"))
            assertTrue("Must poll GET /api/v3/uploads/95201", visited.contains("GET /api/v3/uploads/95201"))
            assertEquals("9520888", ExportStatusRepository.getInstance(context).getStravaActivityId(fileBaseName))

            // Verify HTTP 429 rate-limit and HTTP 503 server errors classify as retryable failures
            val rateLimitedUploader = StravaUploader(
                context,
                OkHttpClient.Builder().addInterceptor { chain ->
                    buildJsonResponse(chain.request(), 429, """{"message":"Rate Limit Exceeded"}""")
                }.build()
            ).apply { sleepStrategy = {} }
            val rateRes = rateLimitedUploader.uploadToStrava(stravaInfo, fitFile, "sys4-mock-oauth-token")
            assertFalse("HTTP 429 must fail upload", rateRes.success())
            assertTrue("HTTP 429 must request retry", rateRes.shallRetry())

            val serverErrorUploader = StravaUploader(
                context,
                OkHttpClient.Builder().addInterceptor { chain ->
                    buildJsonResponse(chain.request(), 503, """{"message":"Service Unavailable"}""")
                }.build()
            ).apply { sleepStrategy = {} }
            val retry503Res = serverErrorUploader.uploadToStrava(stravaInfo, fitFile, "sys4-mock-oauth-token")
            assertFalse("HTTP 503 must fail upload", retry503Res.success())
            assertTrue("HTTP 503 must request retry", retry503Res.shallRetry())

            // Verify Open-Meteo DEM mocked endpoint -> ElevationCacheDatabaseManager SQLite persistence
            val demClient = OkHttpClient.Builder().addInterceptor { chain ->
                buildJsonResponse(chain.request(), 200, """{"elevation": [519.4]}""")
            }.build()
            val demService = ElevationService(demClient)
            val demResult = demService.fetchElevation(48.1370, 11.5750)
            assertTrue("Open-Meteo DEM mocked fetch must succeed", demResult is ElevationResult.Success)
            val elev = (demResult as ElevationResult.Success).elevationMeters
            assertEquals(519.4, elev, 0.05)

            val cacheMgr = ElevationCacheDatabaseManager.getInstance(context)
            cacheMgr.putElevation(48.1370, 11.5750, elev, "OPEN_METEO_DEM")
            val cached = cacheMgr.getElevation(48.1370, 11.5750, 2)
            assertNotNull("Cached DEM elevation must be readable from SQLite", cached)
            assertEquals(519.4, cached!!, 0.1)
        } finally {
            ElevationCacheDatabaseManager.getInstance(context).database.delete(
                ElevationCacheDbHelper.TABLE_ELEVATION_CACHE,
                "${ElevationCacheDbHelper.COLUMN_LAT_E5} = ? AND ${ElevationCacheDbHelper.COLUMN_LON_E5} = ?",
                arrayOf(
                    ElevationCacheDatabaseManager.toE5(48.1370).toString(),
                    ElevationCacheDatabaseManager.toE5(11.5750).toString()
                )
            )
            TrainingApplication.setStravaAccessToken(prevToken)
            TrainingApplication.setStravaTokenExpiresAt(prevExpiry)
            if (fitFile.exists()) fitFile.delete()
            if (seededId > 0) {
                AndroidTestHarness.deleteWorkoutAfterPostProcessing(context, seededId)
            }
        }
    }

    /**
     * SYS-INT-006 | SYS-IF-06 | SYSREQ-TRK-003, SYSREQ-TRK-008, SYSREQ-TRK-010,
     * SYSREQ-TRK-011, SYSREQ-TRK-012, SYSREQ-TRK-013, SYSREQ-DEX-001, SYSREQ-DEX-002,
     * SYSREQ-DEX-005, SYSREQ-DEX-006, SYSREQ-DEX-007, SYSREQ-DEX-008 | TST-PRO-140.1
     */
    @Test
    @Tst("TST-PRO-140.1", "TST-PRO-183.3")
    fun sysInt006_sqlitePersistenceExportAndBackupSecurity() {
        val context = appContext()
        val fileBaseName = "sys4_storage_2026_11_27"
        val summariesDb = WorkoutSummariesDatabaseManager.getInstance(context).database
        val samplesMgr = WorkoutSamplesDatabaseManager.getInstance(context)
        var seededId = -1L
        val generatedFiles = mutableListOf<File>()
        val zipSlipZip = File(context.cacheDir, "sys4_zipslip_probe.zip")
        val zipSlipDest = File(context.cacheDir, "sys4_zipslip_dest")
        var backupFile: File? = null
        val credPrefsFile = File(
            context.applicationInfo.dataDir,
            "shared_prefs/${AuthCredentialsStore.PREFS_FILE_NAME}"
        )
        val hadCredPrefsFileBefore = credPrefsFile.exists()

        try {
            // 1. Seed real workout in Android SQLite on emulator VFS
            seededId = summariesDb.insertOrThrow(WorkoutSummaries.TABLE, null, ContentValues().apply {
                put(WorkoutSummaries.WORKOUT_NAME, "SYS4 Storage Export Ride")
                put(WorkoutSummaries.DESCRIPTION, "Real APK SQLite to FIT/TCX/GPX/CSV")
                put(WorkoutSummaries.FILE_BASE_NAME, fileBaseName)
                put(WorkoutSummaries.SPORT_ID, 3L)
                put(WorkoutSummaries.B_SPORT, BSportType.BIKE.name)
                put(WorkoutSummaries.TIME_START, "2026-11-27 12:15:00")
                put(WorkoutSummaries.TIME_ACTIVE_s, 120)
                put(WorkoutSummaries.TIME_TOTAL_s, 120)
                put(WorkoutSummaries.DISTANCE_TOTAL_m, 1000.0)
                put(WorkoutSummaries.SPEED_AVERAGE_mps, 8.33)
                put(WorkoutSummaries.GC_DATA, "-GDHAPCSN")
                put(WorkoutSummaries.FINISHED, 1)
            })

            val sensors = listOf(
                SensorType.TIME_TOTAL,
                SensorType.TIME_ACTIVE,
                SensorType.DISTANCE_m,
                SensorType.SPEED_mps,
                SensorType.ALTITUDE,
                SensorType.LATITUDE,
                SensorType.LONGITUDE,
                SensorType.HR,
                SensorType.POWER,
                SensorType.CADENCE,
                SensorType.LAP_NR
            )
            samplesMgr.createNewTable(fileBaseName, sensors)
            val samplesDb = samplesMgr.database
            val table = WorkoutSamplesDatabaseManager.getTableName(fileBaseName)
            for (i in 0 until 5) {
                samplesDb.insertOrThrow(table, null, ContentValues().apply {
                    put(SensorType.TIME_TOTAL.name, i * 30)
                    put(SensorType.TIME_ACTIVE.name, i * 30)
                    put(SensorType.DISTANCE_m.name, i * 250.0)
                    put(SensorType.SPEED_mps.name, 8.33)
                    put(SensorType.ALTITUDE.name, 510.0 + i * 2.0)
                    put(SensorType.LATITUDE.name, 48.1370 + i * 0.0004)
                    put(SensorType.LONGITUDE.name, 11.5760 + i * 0.0004)
                    put(SensorType.HR.name, 140 + i)
                    put(SensorType.POWER.name, 220 + i * 5)
                    put(SensorType.CADENCE.name, 88)
                    put(SensorType.LAP_NR.name, 1)
                })
            }
            LapsDatabaseManager.getInstance(context).saveLap(
                seededId, 1L, "2026-11-27 12:15:00", 120, 1000.0, 8.33, "Lap 1", "SYS4"
            )

            // 2. FIT export + Garmin FIT SDK binary CRC/Decode verification
            val fitInfo = ExportInfo(fileBaseName, FileFormat.FIT, ExportType.FILE)
            val fitRes = FitFileWriter(context).export(fitInfo)
            assertTrue("FitFileWriter must succeed: ${fitRes.answer()}", fitRes.success())
            val fitOut = File(BaseExporter.getBaseDirFile(context), fitInfo.shortPath)
            generatedFiles.add(fitOut)
            assertTrue("FIT output must exist", fitOut.exists() && fitOut.length() > 0L)

            val fileIds = mutableListOf<FileIdMesg>()
            val records = mutableListOf<RecordMesg>()
            FileInputStream(fitOut).use { fis ->
                val decode = Decode()
                val broadcaster = MesgBroadcaster(decode)
                broadcaster.addListener { m: FileIdMesg -> fileIds.add(m) }
                broadcaster.addListener { m: RecordMesg -> records.add(m) }
                assertTrue("Garmin FIT Decode must validate CRC and records", decode.read(fis, broadcaster))
            }
            assertTrue("FIT must contain FileIdMesg", fileIds.isNotEmpty())
            assertEquals("FIT must contain 5 RecordMesg entries", 5, records.size)

            // 3. GPX, TCX, CSV exports
            val gpxInfo = ExportInfo(fileBaseName, FileFormat.GPX, ExportType.FILE)
            assertTrue(GPXFileWriter(context).export(gpxInfo).success())
            val gpxOut = File(BaseExporter.getBaseDirFile(context), gpxInfo.shortPath)
            generatedFiles.add(gpxOut)
            val gpxDoc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(gpxOut)
            assertEquals(5, gpxDoc.getElementsByTagName("trkpt").length)

            val tcxInfo = ExportInfo(fileBaseName, FileFormat.TCX, ExportType.FILE)
            assertTrue(TCXFileWriter(context).export(tcxInfo).success())
            val tcxOut = File(BaseExporter.getBaseDirFile(context), tcxInfo.shortPath)
            generatedFiles.add(tcxOut)
            val tcxDoc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(tcxOut)
            assertEquals(5, tcxDoc.getElementsByTagName("Trackpoint").length)

            val csvInfo = ExportInfo(fileBaseName, FileFormat.CSV, ExportType.FILE)
            assertTrue(CSVFileWriter(context).export(csvInfo).success())
            val csvOut = File(BaseExporter.getBaseDirFile(context), csvInfo.shortPath)
            generatedFiles.add(csvOut)
            assertTrue("CSV must contain header + sample rows", csvOut.readLines().size >= 6)

            // 4. Non-vacuous BackupManager .attbackup credential exclusion (SYSREQ-DEX-005, SYSREQ-DEX-006)
            val credPrefs = context.getSharedPreferences(AuthCredentialsStore.PREFS_NAME, Context.MODE_PRIVATE)
            assertTrue(
                "Auth credentials probe write must commit",
                credPrefs.edit().putString("sys4_probe_secret", "do-not-export").commit()
            )
            assertTrue(
                "auth_credentials_prefs.xml must exist on disk before backup (non-vacuous check)",
                credPrefsFile.exists()
            )

            val createdBackup = BackupManager.createBackup(context)
            backupFile = createdBackup
            assertNotNull("BackupManager.createBackup must produce .attbackup archive", createdBackup)
            val validBackup = createdBackup!!
            assertTrue(validBackup.exists() && validBackup.length() > 0L)
            val entryNames = ZipFile(validBackup).use { zf ->
                zf.entries().asSequence().map { it.name }.toList()
            }
            assertTrue(
                "Backup must include WorkoutSummaries.db",
                entryNames.any { it.endsWith("WorkoutSummaries.db") }
            )
            assertFalse(
                "Backup must strictly exclude auth_credentials_prefs.xml (SYSREQ-DEX-006)",
                entryNames.any { it.contains("auth_credentials_prefs") }
            )

            // 5. SecureZipExtractor / Android 15 SafeZipPathValidator Zip Slip path traversal defense
            ZipOutputStream(FileOutputStream(zipSlipZip)).use { zos ->
                zos.putNextEntry(ZipEntry("../sys4_zipslip_escape.txt"))
                zos.write("malicious".toByteArray())
                zos.closeEntry()
            }
            val escapedFile = File(context.cacheDir, "sys4_zipslip_escape.txt")
            var zipSlipRejected = false
            try {
                SecureZipExtractor.extractBackupArchive(zipSlipZip, zipSlipDest)
            } catch (expected: SecurityException) {
                zipSlipRejected = true
            } catch (expected: ZipException) {
                zipSlipRejected = true
            }
            assertTrue("Zip Slip traversal must throw SecurityException or ZipException", zipSlipRejected)
            assertFalse("Zip Slip escape file must not exist on disk", escapedFile.exists())
        } finally {
            val credPrefs = context.getSharedPreferences(AuthCredentialsStore.PREFS_NAME, Context.MODE_PRIVATE)
            credPrefs.edit()
                .remove("sys4_probe_secret")
                .commit()
            if (!hadCredPrefsFileBefore && credPrefs.all.isEmpty()) {
                context.deleteSharedPreferences(AuthCredentialsStore.PREFS_NAME)
                if (credPrefsFile.exists()) credPrefsFile.delete()
            }
            generatedFiles.forEach { if (it.exists()) it.delete() }
            if (zipSlipZip.exists()) zipSlipZip.delete()
            if (zipSlipDest.exists()) zipSlipDest.deleteRecursively()
            backupFile?.let { if (it.exists()) it.delete() }
            if (seededId > 0) {
                AndroidTestHarness.deleteWorkoutAfterPostProcessing(context, seededId)
            }
        }
    }
}
