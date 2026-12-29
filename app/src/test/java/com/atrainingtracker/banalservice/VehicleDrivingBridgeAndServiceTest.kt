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

package com.atrainingtracker.banalservice

import android.content.Intent
import android.location.Location
import com.atrainingtracker.banalservice.devices.ClockDevice
import com.atrainingtracker.banalservice.devices.ClockTickSnapshot
import com.atrainingtracker.banalservice.devices.DeviceManager
import com.atrainingtracker.banalservice.odometry.AltitudeSource
import com.atrainingtracker.banalservice.odometry.MultisportTelemetryAnchor
import com.atrainingtracker.banalservice.odometry.VehicleDrivingBridge
import com.atrainingtracker.banalservice.odometry.VehicleDrivingEvent
import com.atrainingtracker.banalservice.odometry.VehicleDrivingTriggerReason
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.TrainingApplication
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Robolectric unit & integration tests for [VehicleDrivingBridge] intent codec, default
 * `GPS`/`GoogleFused` (no `ATT_FUSED`) `BANALService` `ClockTickListener` evaluation, synchronized
 * per-workout dismissal latch, and `RESET_ACCUMULATORS_INTENT`/`onDestroy()` cleanup
 * (`ATT-9834`, `REQ-FIL-059.4`, `TST-FIL-059.4`).
 */
// Linked test specs: TST-FIL-059
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@Suppress("MagicNumber")
class VehicleDrivingBridgeAndServiceTest {

    @After
    fun tearDown() {
        setTrackingMode(TrackingMode.READY)
        BANALService.setServiceInstanceForTesting(null)
        BANALService.setServiceContextForTesting(null)
        BANALService.setSensorManagerForTesting(null)
        setStaticDeviceManager(null)
        unmockkAll()
    }

    // TST-FIL-059.4: Intent codec round-trip + package-scoped setPackage enforcement
    @Test
    fun intentCodec_roundTripsAllFieldsAndSetsPackageScope_tstFil059_4() {
        val event = VehicleDrivingEvent(
            preDriveExitAnchor = MultisportTelemetryAnchor(1_760_000_019_000L, 19, 19, 64.0),
            confirmedAnchor = MultisportTelemetryAnchor(1_760_000_048_000L, 48, 48, 385.0),
            detectedSpeedMps = 11.15,
            triggerReason = VehicleDrivingTriggerReason.RUN_EXCEEDED_SPEED_CEILING,
            observedGradePercent = 0.45,
            hadPriorActiveBikeHardware = true
        )
        val intent = VehicleDrivingBridge.toIntent(event, "com.atrainingtracker.debug")
        assertEquals(BANALService.VEHICLE_DRIVING_DETECTED_INTENT, intent.action)
        assertEquals("com.atrainingtracker.debug", intent.`package`)

        val decoded = VehicleDrivingBridge.fromIntent(intent)
        assertEquals(event, decoded)
        assertNull(VehicleDrivingBridge.fromIntent(null))
        assertNull(VehicleDrivingBridge.fromIntent(Intent(BANALService.VEHICLE_DRIVING_DETECTED_INTENT)))
    }

    // TST-FIL-059.4: Default GPS/GoogleFused user (ATT_FUSED == null) triggers via BANALService ClockTickListener
    @Test
    fun defaultGpsOnlyUserWithoutAttFused_detectsDrivingViaClockTickListenerAndBroadcastsPackageScoped_tstFil059_4() {
        val controller = Robolectric.buildService(BANALService::class.java).create()
        val service = controller.get()
        val binder = service.onBind(Intent()) as BANALService.BANALServiceComm
        try {
            val dmMock = mockk<DeviceManager>(relaxed = true)
            every { dmMock.attFusedDevice } returns null
            every { dmMock.activeRemoteDevices } returns emptyList()
            every { dmMock.sportType } returns BSportType.UNKNOWN
            setStaticDeviceManager(dmMock)

            binder.setUserSelectedSportType(BSportType.RUN)
            setTrackingMode(TrackingMode.TRACKING)
            shadowOf(service).clearBroadcastIntents()

            val baseMonoMs = ClockDevice.getMonotonicTimeMs()
            val baseWallMs = 1_760_000_000_000L

            // 0..21 s: Raw GPS fixes (11.1 m/s = 40 km/h, acc = 10 m) forwarded without ATT_FUSED
            for (sec in 0..21) {
                val monoMs = baseMonoMs + sec * 1_000L
                val loc = Location("gps").apply {
                    speed = 11.1f
                    accuracy = 10.0f
                    altitude = 400.0
                    elapsedRealtimeNanos = monoMs * 1_000_000L
                    time = baseWallMs + sec * 1_000L
                }
                VehicleDrivingBridge.forwardLocationSample(service, loc)
                val snap = ClockTickSnapshot(
                    tickSequence = sec.toLong() + 1L,
                    timeTotalSeconds = sec,
                    timeActiveSeconds = sec,
                    timeLapSeconds = sec,
                    lapNr = 1,
                    activeAtTick = true,
                    timeOfDayFormatted = "12:00:00",
                    sampleUtcTimestamp = "2026-11-28 12:00:00",
                    tickWallTimeMs = baseWallMs + sec * 1_000L,
                    tickElapsedRealtimeMs = monoMs
                )
                VehicleDrivingBridge.evaluateOnClockTick(service, snap)
            }

            val broadcasts = shadowOf(service).broadcastIntents
                .filter { it.action == BANALService.VEHICLE_DRIVING_DETECTED_INTENT }
            assertEquals("Expected exactly 1 package-scoped vehicle broadcast", 1, broadcasts.size)
            assertEquals(service.packageName, broadcasts.first().`package`)
            val decoded = VehicleDrivingBridge.fromIntent(broadcasts.first())
            assertNotNull(decoded)
            assertEquals(VehicleDrivingTriggerReason.RUN_EXCEEDED_SPEED_CEILING, decoded!!.triggerReason)
            assertEquals(11.1, decoded.detectedSpeedMps, 0.05)
        } finally {
            setStaticDeviceManager(null)
            controller.destroy()
        }
    }

    // TST-FIL-059.4: AC-6 synchronized per-workout dismissal latch + RESET_ACCUMULATORS_INTENT & onDestroy reset
    @Test
    fun dismissVehicleDrivingAlert_suppressesBothServiceAndDetector_andResetsOnNewWorkoutAndDestroy_tstFil059_4() {
        val controller = Robolectric.buildService(BANALService::class.java).create()
        val service = controller.get()
        val binder = service.onBind(Intent()) as BANALService.BANALServiceComm
        try {
            val sampleEvent = VehicleDrivingEvent(
                preDriveExitAnchor = MultisportTelemetryAnchor(1_760_000_000_000L, 10, 10, 50.0),
                confirmedAnchor = MultisportTelemetryAnchor(1_760_000_020_000L, 30, 30, 350.0),
                detectedSpeedMps = 15.0,
                triggerReason = VehicleDrivingTriggerReason.BIKE_FLAT_OR_UPHILL_MOTORIZED_CRUISE
            )
            assertFalse(binder.isVehicleDrivingAlertDismissed)
            assertFalse(service.vehicleDrivingDetector.isDismissedForSession)

            // Dismiss via Binder -> synchronizes both BANALService flag and VehicleDrivingDetector
            binder.dismissVehicleDrivingAlertForCurrentWorkout()
            assertTrue(binder.isVehicleDrivingAlertDismissed)
            assertTrue(BANALService.isActiveVehicleDrivingAlertDismissed())
            assertTrue(service.vehicleDrivingDetector.isDismissedForSession)

            shadowOf(service).clearBroadcastIntents()
            service.onConfirmedVehicleDriving(sampleEvent)
            assertTrue(
                "Dismissed workout must suppress VEHICLE_DRIVING_DETECTED_INTENT",
                shadowOf(service).broadcastIntents.none { it.action == BANALService.VEHICLE_DRIVING_DETECTED_INTENT }
            )

            // Workout boundary RESET_ACCUMULATORS_INTENT clears both service flag and detector latch
            service.mResetAccumulatorsReceiver.onReceive(service, Intent(BANALService.RESET_ACCUMULATORS_INTENT))
            assertFalse(service.isVehicleDrivingAlertDismissed)
            assertFalse(service.vehicleDrivingDetector.isDismissedForSession)

            service.onConfirmedVehicleDriving(sampleEvent)
            assertEquals(
                1,
                shadowOf(service).broadcastIntents.count { it.action == BANALService.VEHICLE_DRIVING_DETECTED_INTENT }
            )

            // Forward active static helper reaches service detector cleanly
            BANALService.forwardActiveVehicleGnssSample(14.0, 9.0, 320.0, AltitudeSource.GNSS_MSL, 5_000L)
            // Confirm vehicle driving on service detector -> bridge reports active until dismissed
            var dist = 0.0
            for (sec in 0..25) {
                service.vehicleDrivingDetector.onTick(
                    com.atrainingtracker.banalservice.odometry.VehicleDrivingTelemetry(
                        carriageMode = com.atrainingtracker.banalservice.odometry.PhoneCarriageMode.STATIONARY,
                        sportContext = BSportType.RUN,
                        anchor = MultisportTelemetryAnchor(1_760_000_000_000L + sec * 1_000L, sec, sec, dist),
                        isTracking = true,
                        isPausedOrAutoPaused = false,
                        monotonicTimestampMs = 10_000L + sec * 1_000L,
                        gnssSpeedMps = 15.0,
                        gnssAccuracyMeters = 5.0
                    )
                )
                dist += 15.0
            }
            assertTrue(
                "VehicleDrivingBridge.isVehicleDrivingActive must be true while vehicle driving is active & undismissed",
                VehicleDrivingBridge.isVehicleDrivingActive(service)
            )
            assertTrue(BANALService.isActiveVehicleDrivingDetected())

            BANALService.dismissActiveVehicleDrivingAlertForCurrentWorkout()
            assertTrue(service.isVehicleDrivingAlertDismissed)
            assertFalse(
                "Dismissing alert must immediately clear VehicleDrivingBridge.isVehicleDrivingActive",
                VehicleDrivingBridge.isVehicleDrivingActive(service)
            )
            assertFalse(BANALService.isActiveVehicleDrivingDetected())

            controller.destroy()
            assertFalse(service.isVehicleDrivingAlertDismissed)
            assertFalse(service.vehicleDrivingDetector.isDismissedForSession)
        } catch (t: Throwable) {
            controller.destroy()
            throw t
        }
    }

    private fun setStaticDeviceManager(dm: DeviceManager?) {
        val field = BANALService::class.java.getDeclaredField("cDeviceManager")
        field.isAccessible = true
        field.set(null, dm)
    }

    private fun setTrackingMode(mode: TrackingMode) {
        val field = TrainingApplication::class.java.getDeclaredField("cTrackingMode")
        field.isAccessible = true
        field.set(null, mode)
    }
}
