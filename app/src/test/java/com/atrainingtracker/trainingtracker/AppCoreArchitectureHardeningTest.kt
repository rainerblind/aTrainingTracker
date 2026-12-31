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

import android.content.Context
import androidx.preference.PreferenceFragmentCompat
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.devices.radar.RadarLightController
import com.atrainingtracker.banalservice.devices.radar.RadarLightMode
import com.atrainingtracker.banalservice.devices.radar.SmartBrakeLightDetector
import com.atrainingtracker.banalservice.ui.devices.devicedata.CriticalBatteryDevice
import com.atrainingtracker.trainingtracker.activities.MainActivityWithNavigation
import com.atrainingtracker.trainingtracker.activities.SensorBatteryMonitorDelegate
import com.atrainingtracker.trainingtracker.audio.AudioOutputDeviceTypes
import com.atrainingtracker.trainingtracker.audio.BikeBellAudioSynthesizer
import com.atrainingtracker.trainingtracker.audio.radar.RadarAudioSynthesizer
import com.atrainingtracker.trainingtracker.helpers.PhotoOverlayWorkoutInfo
import com.atrainingtracker.trainingtracker.monetization.LauncherIconVariant
import com.atrainingtracker.trainingtracker.monetization.SupporterTier
import com.atrainingtracker.trainingtracker.settings.FilterableWorkout
import com.atrainingtracker.trainingtracker.settings.InMemoryPreferencesDataStore
import com.atrainingtracker.trainingtracker.settings.RadarLightControlMode
import com.atrainingtracker.trainingtracker.settings.TuningConfig
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutData
import com.atrainingtracker.trainingtracker.util.LocaleNumberParser
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.time.LocalDateTime

/**
 * Pure behavioral & classpath-reflection verification for app-core Slice 1 hardening
 * (`REQ-ARC-012.1`–`.3`, `TST-ARC-012.1`–`.3`, `ATT-10221`).
 *
 * Uses zero source-text reading (`§5.4`).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AppCoreArchitectureHardeningTest {

    @Before
    fun setUp() {
        TuningPreferencesDataStore.clearConfigObserversForTesting()
        TuningPreferencesDataStore.setInstanceForTesting(null)
        SmartBrakeLightDetector.reset()
        RadarLightController.reset()
        SensorBatteryMonitorDelegate.inRideAlertedSensorIds.clear()
        SensorBatteryMonitorDelegate.inRideCriticalAlertedSensorIds.clear()
        SensorBatteryMonitorDelegate.hasPerformedColdLaunchBatteryCheck.set(false)
    }

    @After
    fun tearDown() {
        TuningPreferencesDataStore.clearConfigObserversForTesting()
        TuningPreferencesDataStore.setInstanceForTesting(null)
        SmartBrakeLightDetector.reset()
        RadarLightController.reset()
        unmockkAll()
    }

    @Test
    @Tst("TST-ARC-012.1")
    fun deadIslands_removedFromClasspathAndMainActivity() {
        val deletedClasses = listOf(
            "com.atrainingtracker.trainingtracker.views.SensorArrayAdapter",
            "com.atrainingtracker.trainingtracker.fragments.mapFragments.Roughness"
        )
        deletedClasses.forEach { fqcn ->
            try {
                Class.forName(fqcn)
                fail("Dead island class must not exist on classpath: $fqcn")
            } catch (_: ClassNotFoundException) {
                // Expected
            }
        }

        val activityClass = MainActivityWithNavigation::class.java
        assertFalse(
            "Dead PreferenceFragmentCompat.OnPreferenceStartScreenCallback must not be implemented",
            PreferenceFragmentCompat.OnPreferenceStartScreenCallback::class.java.isAssignableFrom(activityClass)
        )
        assertFalse(
            "Dead mTrainingApplication field must be removed",
            activityClass.declaredFields.any { it.name == "mTrainingApplication" }
        )
        assertFalse(
            "Unused APPLICATION_NAME private field must be removed from TrainingApplication",
            TrainingApplication::class.java.declaredFields.any { it.name == "APPLICATION_NAME" }
        )
    }

    @Test
    @Tst("TST-ARC-012.1")
    fun myHelperString2Double_delegatesCleanlyToLocaleNumberParser() {
        val cases = listOf(
            "42.5" to 42.5,
            "42,5" to 42.5,
            "  -12,75  " to -12.75,
            "0" to 0.0,
            "" to 0.0,
            "not-a-number" to 0.0,
            "NaN" to 0.0,
            "Infinity" to 0.0
        )
        cases.forEach { (input, expected) ->
            val fromHelper = MyHelper.string2Double(input)
            val fromParser = LocaleNumberParser.parseFiniteDoubleOrNull(input) ?: 0.0
            assertEquals("MyHelper.string2Double('$input') must match LocaleNumberParser", fromParser, fromHelper, 1e-9)
            assertEquals("Unexpected value for '$input'", expected, fromHelper, 1e-9)
        }
        assertEquals(0.0, MyHelper.string2Double("   "), 1e-9)
    }

    @Test
    @Tst("TST-ARC-012.1")
    fun externalAudioOutputDeviceTypes_sharedSingleSourceOfTruth() {
        assertTrue("Shared EXTERNAL_DEVICE_TYPES must not be empty", AudioOutputDeviceTypes.EXTERNAL_DEVICE_TYPES.isNotEmpty())
        assertEquals(
            "BikeBellAudioSynthesizer must share canonical EXTERNAL_DEVICE_TYPES",
            AudioOutputDeviceTypes.EXTERNAL_DEVICE_TYPES,
            BikeBellAudioSynthesizer.EXTERNAL_DEVICE_TYPES
        )
        assertEquals(
            "RadarAudioSynthesizer must share canonical EXTERNAL_DEVICE_TYPES",
            AudioOutputDeviceTypes.EXTERNAL_DEVICE_TYPES,
            RadarAudioSynthesizer.EXTERNAL_DEVICE_TYPES
        )
    }

    @Test
    @Tst("TST-ARC-012.2")
    fun tuningConfigObservers_registerDispatchUnregisterAndBootstrapRadarBridge() =
        runTest(UnconfinedTestDispatcher()) {
            val mockContext = mockk<Context>(relaxed = true)
            every { mockContext.applicationContext } returns mockContext
            val store = TuningPreferencesDataStore.createForTesting(
                context = mockContext,
                testScope = backgroundScope,
                dataStoreOverride = InMemoryPreferencesDataStore()
            )

            val receivedOnce = mutableListOf<TuningConfig>()
            val receivedIdempotent = mutableListOf<TuningConfig>()
            val observerOnce: (TuningConfig) -> Unit = { receivedOnce.add(it) }
            val observerIdempotent: (TuningConfig) -> Unit = { receivedIdempotent.add(it) }

            TuningPreferencesDataStore.registerConfigObserver(observerOnce)
            // Re-registering the same observer must be idempotent via atomic addIfAbsent
            TuningPreferencesDataStore.registerConfigObserver(observerIdempotent)
            TuningPreferencesDataStore.registerConfigObserver(observerIdempotent)

            // Exercise real TuningPreferencesDataStore editAndSync -> syncCachedConfig path
            store.updateRadarBrakeLightEnabled(false)
            assertTrue("Observer must be notified on real editAndSync", receivedOnce.isNotEmpty())
            assertEquals(
                "Duplicate registerConfigObserver must not double-notify (atomic addIfAbsent)",
                receivedOnce.size,
                receivedIdempotent.size
            )
            assertFalse(receivedIdempotent.last().radarBrakeLightEnabled)

            val countBeforeUnregister = receivedIdempotent.size
            val onceCountBeforeUnregister = receivedOnce.size
            TuningPreferencesDataStore.unregisterConfigObserver(observerIdempotent)
            store.updateRadarBrakeLightEnabled(true)
            assertTrue("Registered observer must continue receiving updates", receivedOnce.size > onceCountBeforeUnregister)
            assertTrue(receivedOnce.last().radarBrakeLightEnabled)
            assertEquals(
                "Unregistered observer must not receive further updates",
                countBeforeUnregister,
                receivedIdempotent.size
            )

            // Verify immediate replay on registerConfigObserver when INSTANCE != null
            TuningPreferencesDataStore.setInstanceForTesting(store)
            store.saveTuningConfig(
                TuningConfig(
                    radarBrakeLightEnabled = false,
                    radarLightControlMode = RadarLightControlMode.FIXED_WORKOUT_MODE,
                    radarLightDefaultMode = RadarLightMode.DAY_FLASH
                )
            )
            val replayed = mutableListOf<TuningConfig>()
            TuningPreferencesDataStore.registerConfigObserver { replayed.add(it) }
            assertEquals("Late observer must immediately receive current INSTANCE snapshot", 1, replayed.size)
            assertFalse(replayed.single().radarBrakeLightEnabled)
            assertEquals(RadarLightControlMode.FIXED_WORKOUT_MODE, replayed.single().radarLightControlMode)
            assertEquals(RadarLightMode.DAY_FLASH, replayed.single().radarLightDefaultMode)

            // Verify AppBootstrapCoordinator immediately replays current INSTANCE state AND tracks live edits
            SmartBrakeLightDetector.isEnabled = true
            AppBootstrapCoordinator.registerDomainObservers()

            assertFalse(
                "AppBootstrapCoordinator immediate replay must propagate radarBrakeLightEnabled to SmartBrakeLightDetector",
                SmartBrakeLightDetector.isEnabled
            )
            assertFalse(
                "AppBootstrapCoordinator immediate replay must propagate non-auto controlMode to RadarLightController",
                RadarLightController.isAutoMode.value
            )
            assertEquals(
                "AppBootstrapCoordinator immediate replay must propagate radarLightDefaultMode to RadarLightController",
                RadarLightMode.DAY_FLASH,
                RadarLightController.preferredMode.value
            )

            // Mutate via real TuningPreferencesDataStore APIs and assert live propagation
            store.updateRadarBrakeLightEnabled(true)
            store.updateRadarLightControlMode(RadarLightControlMode.SMART_AUTOMATION)
            store.updateRadarLightDefaultMode(RadarLightMode.PELOTON)

            assertTrue(
                "Real editAndSync must propagate enabled radarBrakeLightEnabled to SmartBrakeLightDetector",
                SmartBrakeLightDetector.isEnabled
            )
            assertTrue(
                "Real editAndSync must propagate SMART_AUTOMATION to RadarLightController",
                RadarLightController.isAutoMode.value
            )
            assertEquals(
                "Real editAndSync must propagate radarLightDefaultMode to RadarLightController",
                RadarLightMode.PELOTON,
                RadarLightController.preferredMode.value
            )
        }

    @Test
    @Tst("TST-ARC-012.2")
    fun photoOverlayWorkoutInfo_implementedByWorkoutDataAndPreservesProjection() {
        assertTrue(
            "WorkoutData must implement PhotoOverlayWorkoutInfo domain contract",
            PhotoOverlayWorkoutInfo::class.java.isAssignableFrom(WorkoutData::class.java)
        )
        assertTrue(
            "WorkoutData must implement FilterableWorkout domain contract",
            FilterableWorkout::class.java.isAssignableFrom(WorkoutData::class.java)
        )

        val workoutData = WorkoutData(
            id = 42L,
            finished = true,
            fileBaseName = "ride_42",
            workoutName = "Morning Climb",
            sportId = 1L,
            sportName = "Cycling",
            bSportType = BSportType.BIKE,
            startTimeS = 1_700_000_000L,
            formattedDate = "2026-12-31",
            formattedTime = "08:00",
            localDateTime = LocalDateTime.of(2026, 12, 31, 8, 0),
            equipmentName = "Road Bike",
            equipmentId = 7L,
            commute = false,
            trainer = false,
            mapPolyline = "_p~iF~ps|U_ulLnnqC",
            encodedAltitudes = "",
            encodedDistances = "",
            uploadToStrava = 0,
            totalDistance = 42_500.0,
            maxDisplacement = 15_000.0,
            activeTimeSec = 5_400L,
            totalTimeSec = 5_520L,
            avgSpeedMps = 7.87,
            ascentMeters = 910L,
            descentMeters = 905L,
            minAltitude = 210.0,
            maxAltitude = 980.0,
            description = "Threshold intervals",
            goal = "FTP",
            method = null,
            stravaSportName = "Ride",
            normalizedPowerWatts = 248.5
        )
        val overlayInfo: PhotoOverlayWorkoutInfo = workoutData
        assertEquals(42L, overlayInfo.id)
        assertEquals("Morning Climb", overlayInfo.workoutName)
        assertEquals("Cycling", overlayInfo.sportName)
        assertEquals("2026-12-31", overlayInfo.formattedDate)
        assertEquals("_p~iF~ps|U_ulLnnqC", overlayInfo.mapPolyline)
        assertEquals(42_500.0, overlayInfo.totalDistance, 1e-6)
        assertEquals(5_400L, overlayInfo.activeTimeSec)
        assertEquals(910L, overlayInfo.ascentMeters)
        assertEquals(7.87, overlayInfo.avgSpeedMps, 1e-6)
        assertEquals(248.5, overlayInfo.normalizedPowerWatts!!, 1e-6)
    }

    @Test
    @Tst("TST-ARC-012.2")
    fun launcherIconVariant_domainModelAndLegacyUiTypealiasParity() {
        val domainVariant = LauncherIconVariant.fromTier(SupporterTier.GOLD)
        val legacyAlias: com.atrainingtracker.trainingtracker.ui.branding.LauncherIconVariant = domainVariant
        assertEquals(LauncherIconVariant.GOLD, legacyAlias)
        assertEquals(SupporterTier.FREE, LauncherIconVariant.STANDARD.tier)
    }

    @Test
    @Tst("TST-ARC-012.3")
    fun trainingLegacyPrefsDelegate_rule75NullSafetyGuards() {
        assertFalse(TrainingLegacyPrefsDelegate.getBoolean(null, "k", false))
        assertTrue(TrainingLegacyPrefsDelegate.getBoolean(null, "k", true))
        assertEquals(0L, TrainingLegacyPrefsDelegate.getLong(null, "k", 0L))
        assertEquals(1.2f, TrainingLegacyPrefsDelegate.getClusterScoreThreshold(null, null), 1e-6f)
        assertEquals(200f, TrainingLegacyPrefsDelegate.getClusterTolEndpoints(null, null), 1e-6f)
        assertEquals(400f, TrainingLegacyPrefsDelegate.getClusterTolApex(null, null), 1e-6f)
        assertEquals(0.20f, TrainingLegacyPrefsDelegate.getClusterTolDistance(null, null), 1e-6f)
        assertTrue(TrainingLegacyPrefsDelegate.useSportTypeForClustering(null, null))
        assertTrue(TrainingLegacyPrefsDelegate.useAltitudePosForClustering(null, null))
        assertEquals(400f, TrainingLegacyPrefsDelegate.getClusterTolAltitudePos(null, null), 1e-6f)
        assertFalse(TrainingLegacyPrefsDelegate.askOnNewClusterDuringImport(null, null))
        assertNull(TrainingLegacyPrefsDelegate.getStravaAccessToken(null, null))
        assertNull(TrainingLegacyPrefsDelegate.getGoogleDriveAuthToken(null, null))
        assertNull(TrainingLegacyPrefsDelegate.readDropboxCredential(null, null))
        assertEquals("fit", TrainingLegacyPrefsDelegate.getNonNullString(null, TrainingApplication.SP_AUTO_IMPORT_FORMAT, "fit"))
    }

    @Test
    @Tst("TST-ARC-012.3")
    fun sensorBatteryMonitorDelegate_deduplicatesWarningAndEscalatesToCritical() {
        val delegate = SensorBatteryMonitorDelegate(
            context = io.mockk.mockk(relaxed = true),
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            dispatcherProvider = { Dispatchers.Unconfined },
            shouldSkipColdLaunch = { false }
        )

        val warning = CriticalBatteryDevice("HR Strap", 18, 101L)
        val critical = CriticalBatteryDevice("HR Strap", 8, 101L)

        // First warning alerts once
        assertEquals(listOf(warning), delegate.recordAlertedDevices(listOf(warning)))
        // Duplicate warning is suppressed
        assertTrue(delegate.recordAlertedDevices(listOf(warning)).isEmpty())
        // Escalation to critical alerts once more
        assertEquals(listOf(critical), delegate.recordAlertedDevices(listOf(critical)))
        // Duplicate critical is suppressed
        assertTrue(delegate.recordAlertedDevices(listOf(critical)).isEmpty())

        // Clearing resets deduplication
        delegate.clearBatteryAlertDeduplication()
        assertEquals(listOf(warning), delegate.recordAlertedDevices(listOf(warning)))
    }
}
