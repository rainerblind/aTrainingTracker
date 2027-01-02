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

package com.atrainingtracker.trainingtracker.ui.tracking.trackingtabs

import android.app.Application
import android.location.Location
import android.util.Log
import androidx.arch.core.executor.ArchTaskExecutor
import androidx.arch.core.executor.TaskExecutor
import androidx.lifecycle.MutableLiveData
import com.atrainingtracker.banalservice.ActivityType
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceDataRepository
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.database.ExtremaType
import com.atrainingtracker.trainingtracker.database.KnownLocationsDatabaseManager
import com.atrainingtracker.trainingtracker.elevation.ElevationSource
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository
import com.atrainingtracker.trainingtracker.repositories.KnownLocationItem
import com.atrainingtracker.trainingtracker.repositories.KnownLocationsRepository
import com.atrainingtracker.trainingtracker.repositories.TrackingViewsRepository
import com.google.android.gms.maps.model.LatLng
import io.mockk.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import kotlin.math.*

/**
 * Unit test suite for [TrackingTabsViewModel] verifying favorite location (Lieblingsort)
 * proximity detection, reference altitude feedback, toggle preference decoupling,
 * and nearest-candidate resolution (REQ-UI-183, TST-UI-136, ATT-1399).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TrackingTabsViewModelLocationTest {

    private val testDispatcher = StandardTestDispatcher()
    private val mockApplication = mockk<Application>(relaxed = true)
    private val mockTrackingViewsRepo = mockk<TrackingViewsRepository>(relaxed = true)
    private val mockBanalRepo = mockk<BANALServiceRepository>(relaxed = true)
    private val mockDevicesRepo = mockk<DeviceDataRepository>(relaxed = true)
    private val mockKnownLocationsRepo = mockk<KnownLocationsRepository>(relaxed = true)
    private val mockKnownLocationsDbManager = mockk<KnownLocationsDatabaseManager>(relaxed = true)

    private val trackingModeLiveData = MutableLiveData<TrackingMode>()
    private val activityTypeFlow = MutableStateFlow(ActivityType.getDefaultActivityType())
    private val currentLocationFlow = MutableStateFlow<LatLng?>(null)
    private val currentLocationAccuracyFlow = MutableStateFlow<Double?>(5.0)
    private val currentAltitudeFlow = MutableStateFlow<Double?>(null)
    private val currentDemAltitudeFlow = MutableStateFlow<Double?>(null)
    private val knownLocationsFlow = MutableStateFlow<List<KnownLocationItem>>(emptyList())
    private val isAltimeterCalibratedFlow = MutableStateFlow(true)
    private var fakeElapsedRealtimeMs = 1_000_000L

    private var registeredDisplaySettingsListener: TrainingApplication.OnDisplaySettingsChangeListener? = null
    private var isFeedbackEnabledPreference = true

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        ArchTaskExecutor.getInstance().setDelegate(object : TaskExecutor() {
            override fun executeOnDiskIO(runnable: Runnable) = runnable.run()
            override fun postToMainThread(runnable: Runnable) = runnable.run()
            override fun isMainThread(): Boolean = true
        })

        mockkStatic(Log::class)
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>(), any<Throwable>()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>(), any<Throwable>()) } returns 0

        isFeedbackEnabledPreference = true
        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.isLieblingsortCockpitFeedbackEnabled() } answers { isFeedbackEnabledPreference }
        every { TrainingApplication.addDisplaySettingsChangeListener(any()) } answers {
            registeredDisplaySettingsListener = firstArg()
        }
        every { TrainingApplication.removeDisplaySettingsChangeListener(any()) } answers {
            registeredDisplaySettingsListener = null
        }

        mockkStatic(KnownLocationsDatabaseManager::class)
        every { KnownLocationsDatabaseManager.getInstance(any()) } returns mockKnownLocationsDbManager

        mockkStatic(Location::class)
        every { Location.distanceBetween(any(), any(), any(), any(), any()) } answers {
            val lat1 = arg<Double>(0)
            val lon1 = arg<Double>(1)
            val lat2 = arg<Double>(2)
            val lon2 = arg<Double>(3)
            val results = arg<FloatArray>(4)
            results[0] = calculateHaversineDistance(lat1, lon1, lat2, lon2)
        }

        isAltimeterCalibratedFlow.value = true
        currentLocationAccuracyFlow.value = 5.0
        currentAltitudeFlow.value = null
        currentDemAltitudeFlow.value = null
        trackingModeLiveData.value = TrackingMode.READY
        fakeElapsedRealtimeMs = 1_000_000L
        every { mockBanalRepo.trackingMode } returns trackingModeLiveData
        every { mockBanalRepo.activityType } returns activityTypeFlow
        every { mockBanalRepo.wasAutoPaused } returns MutableStateFlow(false)
        every { mockBanalRepo.currentLocation } returns currentLocationFlow
        every { mockBanalRepo.currentLocationAccuracy } returns currentLocationAccuracyFlow
        every { mockBanalRepo.currentAltitude } returns currentAltitudeFlow
        every { mockBanalRepo.currentDemAltitude } returns currentDemAltitudeFlow
        every { mockBanalRepo.isAltimeterCalibrated } returns isAltimeterCalibratedFlow
        every { mockBanalRepo.calibrateAltimeter(any()) } returns true
        every { mockBanalRepo.bindToBANALService() } just Runs
        every { mockBanalRepo.unbindFromBANALService() } just Runs
        every { mockTrackingViewsRepo.getTrackingViewsFlow(any()) } returns flowOf(emptyList())
        every { mockDevicesRepo.allDevices } returns MutableStateFlow(emptyList())
        every { mockKnownLocationsRepo.locationsFlow } returns knownLocationsFlow
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        ArchTaskExecutor.getInstance().setDelegate(null)
        unmockkAll()
    }

    private fun createViewModel(): TrackingTabsViewModel {
        return TrackingTabsViewModel(
            application = mockApplication,
            trackingViewsRepository = mockTrackingViewsRepo,
            banalServiceRepository = mockBanalRepo,
            devicesRepository = mockDevicesRepo,
            knownLocationsRepository = mockKnownLocationsRepo,
            timeProvider = { fakeElapsedRealtimeMs }
        )
    }

    private fun calculateHaversineDistance(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Float {
        val r = 6371000.0 // Earth radius in meters
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).pow(2) + cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
        val c = 2 * atan2(sqrt(a), sqrt(1 - a))
        return (r * c).toFloat()
    }

    @Test
    fun testInsideGeofenceEmitsLocationCalibrationStatus() = runTest {
        val locationItem = KnownLocationItem(
            id = 1L,
            name = "Haus",
            altitude = 520.0,
            radius = 200,
            latLng = LatLng(48.137154, 11.576124),
            hitCount = 10,
            isLocked = true,
            source = ElevationSource.MANUAL_USER
        )
        knownLocationsFlow.value = listOf(locationItem)
        // Set user position ~8m from Munich Marienplatz center (within tight 30m calibration proximity)
        currentLocationFlow.value = LatLng(48.137200, 11.576200)

        val viewModel = createViewModel()
        val job = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.locationCalibrationStatus.collect {}
        }

        testScheduler.advanceUntilIdle()

        val status = viewModel.locationCalibrationStatus.value
        assertNotNull("Expected non-null calibration status when inside geofence", status)
        assertEquals(1L, status?.locationId)
        assertEquals("Haus", status?.locationName)
        assertEquals(520.0, status?.referenceAltitude ?: 0.0, 0.01)
        assertTrue(status?.isCalibrated == true)
        assertEquals(ElevationSource.MANUAL_USER, status?.source)

        job.cancel()
    }

    /**
     * TST-UI-153.3: Verifies that entering a known location geofence dispatches altimeter calibration,
     * reflects standby uncalibrated status while sensor warms up, and transitions to calibrated status.
     */
    @Test
    fun testInsideGeofenceDispatchesAltimeterCalibrationAndReflectsCalibratedState() = runTest {
        val locationItem = KnownLocationItem(
            id = 1L,
            name = "Haus",
            altitude = 520.0,
            radius = 200,
            latLng = LatLng(48.137154, 11.576124),
            hitCount = 10,
            isLocked = true,
            source = ElevationSource.MANUAL_USER
        )
        knownLocationsFlow.value = listOf(locationItem)
        isAltimeterCalibratedFlow.value = false
        currentLocationFlow.value = LatLng(48.137200, 11.576200)

        val viewModel = createViewModel()
        val job = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.locationCalibrationStatus.collect {}
        }

        testScheduler.advanceUntilIdle()

        val statusBefore = viewModel.locationCalibrationStatus.value
        assertNotNull(statusBefore)
        assertEquals("Haus", statusBefore?.locationName)
        assertEquals(520.0, statusBefore?.referenceAltitude ?: 0.0, 0.01)
        assertFalse("Initially altimeter is uncalibrated", statusBefore?.isCalibrated ?: true)
        verify { mockBanalRepo.calibrateAltimeter(520.0) }

        // When altimeter warms up / completes calibration
        isAltimeterCalibratedFlow.value = true
        testScheduler.advanceUntilIdle()

        val statusAfter = viewModel.locationCalibrationStatus.value
        assertTrue("Reflects calibrated state once altimeter confirms calibration", statusAfter?.isCalibrated == true)

        job.cancel()
    }

    @Test
    fun testOutsideGeofenceEmitsNull() = runTest {
        val locationItem = KnownLocationItem(
            id = 2L,
            name = "Büro",
            altitude = 480.0,
            radius = 150,
            latLng = LatLng(48.137154, 11.576124),
            hitCount = 5,
            isLocked = false,
            source = ElevationSource.AUTO_LEARNED
        )
        knownLocationsFlow.value = listOf(locationItem)
        // Set user position 1000m away
        currentLocationFlow.value = LatLng(48.145000, 11.576124)

        val viewModel = createViewModel()
        val job = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.locationCalibrationStatus.collect {}
        }

        testScheduler.advanceUntilIdle()

        val status = viewModel.locationCalibrationStatus.value
        assertNull("Expected null calibration status when outside geofence", status)

        job.cancel()
    }

    @Test
    fun testMovingFromInsideToOutsideGeofenceUpdatesStatus() = runTest {
        val locationItem = KnownLocationItem(
            id = 3L,
            name = "Trainingsstrecke",
            altitude = 310.0,
            radius = 200,
            latLng = LatLng(48.137154, 11.576124),
            hitCount = 20,
            isLocked = true,
            source = ElevationSource.MANUAL_USER
        )
        knownLocationsFlow.value = listOf(locationItem)
        currentLocationFlow.value = LatLng(48.137160, 11.576130)

        val viewModel = createViewModel()
        val job = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.locationCalibrationStatus.collect {}
        }

        testScheduler.advanceUntilIdle()
        assertNotNull(viewModel.locationCalibrationStatus.value)
        assertEquals("Trainingsstrecke", viewModel.locationCalibrationStatus.value?.locationName)

        // Move athlete far outside geofence (1000m away)
        currentLocationFlow.value = LatLng(48.146000, 11.576130)
        testScheduler.advanceUntilIdle()

        assertNull("Status must be null when moving outside geofence", viewModel.locationCalibrationStatus.value)

        // Move athlete back inside geofence
        currentLocationFlow.value = LatLng(48.137160, 11.576130)
        testScheduler.advanceUntilIdle()

        assertNotNull("Status must be restored when moving back inside geofence", viewModel.locationCalibrationStatus.value)

        job.cancel()
    }

    @Test
    fun testMultipleOverlappingLocationsSelectsClosest() = runTest {
        // Center position: (48.137154, 11.576124)
        val userPos = LatLng(48.137154, 11.576124)

        val closerItem = KnownLocationItem(
            id = 10L,
            name = "Closer Location",
            altitude = 500.0,
            radius = 300,
            latLng = LatLng(48.137250, 11.576124), // ~10m away
            hitCount = 2,
            isLocked = true,
            source = ElevationSource.MANUAL_USER
        )
        val fartherItem = KnownLocationItem(
            id = 20L,
            name = "Farther Location",
            altitude = 550.0,
            radius = 300,
            latLng = LatLng(48.138000, 11.576124), // ~94m away
            hitCount = 50,
            isLocked = false,
            source = ElevationSource.AUTO_LEARNED
        )

        knownLocationsFlow.value = listOf(fartherItem, closerItem)
        currentLocationFlow.value = userPos

        val viewModel = createViewModel()
        val job = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.locationCalibrationStatus.collect {}
        }

        testScheduler.advanceUntilIdle()

        val status = viewModel.locationCalibrationStatus.value
        assertNotNull(status)
        assertEquals(10L, status?.locationId)
        assertEquals("Closer Location", status?.locationName)
        assertEquals(500.0, status?.referenceAltitude ?: 0.0, 0.01)

        job.cancel()
    }

    @Test
    fun testNullCurrentLocationEmitsNull() = runTest {
        val locationItem = KnownLocationItem(
            id = 4L,
            name = "Halle",
            altitude = 400.0,
            radius = 200,
            latLng = LatLng(48.137154, 11.576124),
            hitCount = 1,
            isLocked = false,
            source = ElevationSource.AUTO_LEARNED
        )
        knownLocationsFlow.value = listOf(locationItem)
        currentLocationFlow.value = null

        val viewModel = createViewModel()
        val job = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.locationCalibrationStatus.collect {}
        }

        testScheduler.advanceUntilIdle()

        assertNull("Status must be null when current GPS position is null", viewModel.locationCalibrationStatus.value)

        job.cancel()
    }

    /**
     * TST-CON-008.4: Altimeter calibration dispatch is gated to geofence transitions.
     * Emitting repeated location updates inside the same geofence must not flood calibrateAltimeter.
     */
    @Test
    fun testCalibrationGating_dispatchesOnlyOnGeofenceTransition() = runTest {
        val homeLocation = KnownLocationItem(
            id = 100L,
            name = "Zu Hause",
            altitude = 507.0,
            radius = 100,
            latLng = LatLng(48.137154, 11.576124),
            hitCount = 10,
            isLocked = true,
            source = ElevationSource.INTERNET_DEM
        )
        knownLocationsFlow.value = listOf(homeLocation)
        isAltimeterCalibratedFlow.value = true
        currentLocationFlow.value = LatLng(48.137154, 11.576124) // Inside geofence

        val viewModel = createViewModel()
        val job = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.locationCalibrationStatus.collect {}
        }
        testScheduler.advanceUntilIdle()

        // Verify calibrateAltimeter called once on initial entry
        verify(exactly = 1) { mockBanalRepo.calibrateAltimeter(507.0) }

        // Emit 5 sequential GPS location updates while remaining inside the same geofence
        for (i in 1..5) {
            currentLocationFlow.value = LatLng(48.137154 + (i * 0.00001), 11.576124)
            testScheduler.advanceUntilIdle()
        }

        // calibrateAltimeter must STILL have been called exactly 1 time (not 6 times!)
        verify(exactly = 1) { mockBanalRepo.calibrateAltimeter(507.0) }

        // Move outside geofence
        currentLocationFlow.value = LatLng(48.150000, 11.576124)
        testScheduler.advanceUntilIdle()
        assertNull(viewModel.locationCalibrationStatus.value)

        // Move back inside geofence (geofence transition)
        currentLocationFlow.value = LatLng(48.137154, 11.576124)
        testScheduler.advanceUntilIdle()

        // calibrateAltimeter must now have been called a 2nd time (on re-entry transition)
        verify(exactly = 2) { mockBanalRepo.calibrateAltimeter(507.0) }

        job.cancel()
    }

    /**
     * TST-TRK-047.7: When inside a matched known location, calibrateAltitude updates the existing
     * database record with ElevationSource.MANUAL_USER and isLocked = true, reloads locations,
     * and dispatches altimeter calibration.
     */
    @Test
    fun testCalibrateAltitude_withMatchedLocation_updatesExistingRecordAndCalibrates() = runTest {
        val homeLocation = KnownLocationItem(
            id = 42L,
            name = "Gipfel",
            altitude = 1200.0,
            radius = 100,
            latLng = LatLng(47.5, 11.0),
            hitCount = 5,
            isLocked = false,
            source = ElevationSource.INTERNET_DEM
        )
        knownLocationsFlow.value = listOf(homeLocation)
        currentLocationFlow.value = LatLng(47.5, 11.0)

        val viewModel = createViewModel()
        val job = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.locationCalibrationStatus.collect {}
        }
        testScheduler.advanceUntilIdle()

        assertNotNull(viewModel.locationCalibrationStatus.value)
        assertEquals(42L, viewModel.locationCalibrationStatus.value?.locationId)

        // User calibrates to 1215.0 meters at the matched location
        viewModel.calibrateAltitude(referenceAltitudeMeters = 1215.0)
        testScheduler.advanceUntilIdle()

        // Verify repository update on existing ID
        coVerify(exactly = 1) {
            mockKnownLocationsRepo.updateLocation(
                42L,
                "Gipfel",
                1215.0,
                ElevationSource.MANUAL_USER,
                true
            )
        }
        verify { mockBanalRepo.calibrateAltimeter(1215.0) }

        job.cancel()
    }

    /**
     * TST-TRK-047.6: When no matched location exists and saveAsKnownLocation is false,
     * calibrateAltitude only calibrates the altimeter without touching the database.
     */
    @Test
    fun testCalibrateAltitude_withoutMatchedLocation_calibratesDirectly() = runTest {
        currentLocationFlow.value = null
        val viewModel = createViewModel()

        viewModel.calibrateAltitude(referenceAltitudeMeters = 650.0, saveAsKnownLocation = false)
        testScheduler.advanceUntilIdle()

        coVerify(exactly = 0) {
            mockKnownLocationsRepo.updateLocation(
                any<Long>(),
                any<String>(),
                any<Double>(),
                any<ElevationSource>(),
                any<Boolean>()
            )
        }
        coVerify(exactly = 0) {
            mockKnownLocationsRepo.upsertLocationByGeofence(
                any<LatLng>(),
                any<Double>(),
                any<String>(),
                any<ExtremaType>(),
                any<ElevationSource>(),
                any<Boolean>()
            )
        }
        verify { mockBanalRepo.calibrateAltimeter(650.0) }
    }

    // Linked test specs: TST-FIL-051, TST-FIL-051.2, TST-FIL-051.3
    private fun offsetNorth(origin: LatLng, metersNorth: Double): LatLng {
        val dLat = metersNorth / 111194.9266
        return LatLng(origin.latitude + dLat, origin.longitude)
    }

    /**
     * TST-FIL-051.2: Passing through the outer 200 m geofence rim (50 m / 198.5 m) must NOT
     * dispatch calibrateAltimeter and must report isCalibrated = false (standby detection),
     * even when the barometer was already calibrated at another location.
     */
    @Test
    fun testOuterGeofenceRimPass_suppressesCalibrationAndReportsStandby_tstFil051_2() = runTest {
        val hillsideLoc = KnownLocationItem(
            id = 501L,
            name = "Straße Ohne Straßennamen, Schönaich",
            altitude = 452.0,
            radius = 200,
            latLng = LatLng(48.660000, 9.070000),
            hitCount = 3,
            isLocked = false,
            source = ElevationSource.INTERNET_DEM
        )
        knownLocationsFlow.value = listOf(hillsideLoc)
        isAltimeterCalibratedFlow.value = true
        currentLocationAccuracyFlow.value = 5.0
        trackingModeLiveData.value = TrackingMode.TRACKING
        // 198.5 m north of hillside center (inside 200 m geofence, outside 30 m calibration proximity)
        currentLocationFlow.value = offsetNorth(hillsideLoc.latLng, 198.5)

        val viewModel = createViewModel()
        val job = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.locationCalibrationStatus.collect {}
        }
        testScheduler.advanceUntilIdle()

        val status = viewModel.locationCalibrationStatus.value
        assertNotNull("Geofence recognition must remain active inside 200m radius", status)
        assertEquals(501L, status?.locationId)
        assertFalse("Rim pass must report standby (isCalibrated=false), never claiming 452m calibrated", status?.isCalibrated ?: true)
        verify(exactly = 0) { mockBanalRepo.calibrateAltimeter(any()) }

        // Move to 50 m (still outside 30 m calibration cap)
        currentLocationFlow.value = offsetNorth(hillsideLoc.latLng, 50.0)
        testScheduler.advanceUntilIdle()
        assertFalse(viewModel.locationCalibrationStatus.value?.isCalibrated ?: true)
        verify(exactly = 0) { mockBanalRepo.calibrateAltimeter(any()) }

        job.cancel()
    }

    /**
     * TST-FIL-051.2: Stationary coarse-to-trusted GNSS accuracy tightening (25 m -> 6 m) at the same
     * coordinates reactively triggers calibration via active currentLocationAccuracy combine input.
     */
    @Test
    fun testStationaryCoarseToTrustedAccuracy_reactivelyTriggersCalibration_tstFil051_2() = runTest {
        val home = KnownLocationItem(
            id = 502L,
            name = "Zu Hause",
            altitude = 438.0,
            radius = 300,
            latLng = LatLng(48.655000, 9.060000),
            hitCount = 40,
            isLocked = true,
            source = ElevationSource.MANUAL_USER
        )
        knownLocationsFlow.value = listOf(home)
        isAltimeterCalibratedFlow.value = false
        currentLocationAccuracyFlow.value = 25.0
        currentLocationFlow.value = offsetNorth(home.latLng, 2.8)

        val viewModel = createViewModel()
        val job = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.locationCalibrationStatus.collect {}
        }
        testScheduler.advanceUntilIdle()

        assertNotNull(viewModel.locationCalibrationStatus.value)
        assertFalse(viewModel.locationCalibrationStatus.value?.isCalibrated ?: true)
        verify(exactly = 0) { mockBanalRepo.calibrateAltimeter(any()) }

        // Stationary accuracy tightens to 6.0 m without changing coordinates
        currentLocationAccuracyFlow.value = 6.0
        testScheduler.advanceUntilIdle()
        verify(exactly = 1) { mockBanalRepo.calibrateAltimeter(438.0) }

        isAltimeterCalibratedFlow.value = true
        testScheduler.advanceUntilIdle()
        assertTrue(viewModel.locationCalibrationStatus.value?.isCalibrated == true)

        job.cancel()
    }

    /**
     * TST-FIL-051.2: When calibrateAltimeter returns false while isCalibrated == true (e.g. binder
     * temporarily unbound), lastCalibratedLocationId is NOT latched and retries cleanly.
     */
    @Test
    fun testFailedBinderDispatchWhileCalibrated_doesNotLatchAndRetries_tstFil051_2() = runTest {
        val home = KnownLocationItem(
            id = 503L,
            name = "Zu Hause",
            altitude = 438.0,
            radius = 300,
            latLng = LatLng(48.655000, 9.060000),
            hitCount = 10,
            isLocked = true,
            source = ElevationSource.MANUAL_USER
        )
        knownLocationsFlow.value = listOf(home)
        isAltimeterCalibratedFlow.value = true
        currentLocationAccuracyFlow.value = 5.0
        every { mockBanalRepo.calibrateAltimeter(438.0) } returns false
        currentLocationFlow.value = offsetNorth(home.latLng, 2.8)

        val viewModel = createViewModel()
        val job = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.locationCalibrationStatus.collect {}
        }
        testScheduler.advanceUntilIdle()

        verify(exactly = 1) { mockBanalRepo.calibrateAltimeter(438.0) }
        assertFalse("Failed dispatch while calibrated must not latch calibrated badge", viewModel.locationCalibrationStatus.value?.isCalibrated ?: true)

        // Binder recovers and returns true on next fix
        every { mockBanalRepo.calibrateAltimeter(438.0) } returns true
        currentLocationFlow.value = offsetNorth(home.latLng, 3.5)
        testScheduler.advanceUntilIdle()

        verify(exactly = 2) { mockBanalRepo.calibrateAltimeter(438.0) }
        assertTrue(viewModel.locationCalibrationStatus.value?.isCalibrated == true)

        job.cancel()
    }

    /**
     * TST-FIL-051.2: Rising-edge isCalibrated seed (DEM-started workout) feeds mid-workout drift
     * envelope accurately, blocking implausible +35 m jumps while permitting genuine 2 m drift and
     * keeping manual calibrateAltitude unrestricted.
     */
    @Test
    fun testMidWorkoutDriftEnvelopeAndDemStartRisingEdgeSeed_tstFil051_2() = runTest {
        val corruptSpot = KnownLocationItem(
            id = 601L,
            name = "Corrupt Pin",
            altitude = 475.0,
            radius = 200,
            latLng = LatLng(48.665000, 9.060000),
            hitCount = 1,
            isLocked = true,
            source = ElevationSource.MANUAL_USER
        )
        val home = KnownLocationItem(
            id = 602L,
            name = "Zu Hause",
            altitude = 438.0,
            radius = 300,
            latLng = LatLng(48.655000, 9.060000),
            hitCount = 50,
            isLocked = true,
            source = ElevationSource.MANUAL_USER
        )
        knownLocationsFlow.value = listOf(corruptSpot, home)
        trackingModeLiveData.value = TrackingMode.TRACKING
        isAltimeterCalibratedFlow.value = false
        currentLocationAccuracyFlow.value = 5.0
        currentLocationFlow.value = LatLng(48.680000, 9.060000) // outside all geofences

        val viewModel = createViewModel()
        val job = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.locationCalibrationStatus.collect {}
        }
        testScheduler.advanceUntilIdle()

        // DEM calibrates the altimeter at t = 1_000_000 ms (rising edge seeds lastAutoCalibrationTimestampMs)
        isAltimeterCalibratedFlow.value = true
        currentAltitudeFlow.value = 440.0
        testScheduler.advanceUntilIdle()

        // 20 minutes later, approach corrupt pin at d = 10 m (+35 m jump > 15 m envelope -> blocked!)
        fakeElapsedRealtimeMs += 1_200_000L
        currentLocationFlow.value = offsetNorth(corruptSpot.latLng, 10.0)
        testScheduler.advanceUntilIdle()
        verify(exactly = 0) { mockBanalRepo.calibrateAltimeter(475.0) }
        assertFalse(viewModel.locationCalibrationStatus.value?.isCalibrated ?: true)

        // Manual calibration remains completely unrestricted even when auto was blocked
        viewModel.calibrateAltitude(referenceAltitudeMeters = 475.0)
        testScheduler.advanceUntilIdle()
        verify(exactly = 1) { mockBanalRepo.calibrateAltimeter(475.0) }

        // Return to Zu Hause 40 minutes later with 2 m weather drift -> allowed!
        fakeElapsedRealtimeMs += 2_400_000L
        currentAltitudeFlow.value = 440.0
        currentLocationFlow.value = offsetNorth(home.latLng, 5.0)
        testScheduler.advanceUntilIdle()
        verify(exactly = 1) { mockBanalRepo.calibrateAltimeter(438.0) }
        assertTrue(viewModel.locationCalibrationStatus.value?.isCalibrated == true)

        job.cancel()
    }

    /**
     * TST-FIL-051.3: Empirical replay of all 3 Pixel 10 sessions (2026-11-26_162202,
     * 2026-11-25_223826, 2026-11-26_060303) through TrackingTabsViewModel.
     */
    @Test
    fun testEmpiricalThreePixel10SessionsReplay_inTrackingTabsViewModel_tstFil051_3() = runTest {
        val zuHause = KnownLocationItem(1L, "Zu Hause", 438.0, 300, LatLng(48.655000, 9.060000), 60, true, ElevationSource.MANUAL_USER)
        val strasseOhne = KnownLocationItem(2L, "Straße Ohne Straßennamen, Schönaich", 452.0, 200, LatLng(48.665000, 9.070000), 2, false, ElevationSource.INTERNET_DEM)
        val silcherstr = KnownLocationItem(3L, "Silcherstraße, Schönaich", 441.0, 200, LatLng(48.650000, 9.055000), 3, false, ElevationSource.INTERNET_DEM)
        val boeblinger = KnownLocationItem(4L, "Böblinger Straße", 435.0, 200, LatLng(48.658000, 9.065000), 4, false, ElevationSource.INTERNET_DEM)
        val bahnhofstr = KnownLocationItem(5L, "Bahnhofstraße", 448.0, 200, LatLng(48.661000, 9.068000), 5, false, ElevationSource.INTERNET_DEM)

        knownLocationsFlow.value = listOf(zuHause, strasseOhne, silcherstr, boeblinger, bahnhofstr)
        trackingModeLiveData.value = TrackingMode.TRACKING
        isAltimeterCalibratedFlow.value = false
        currentLocationAccuracyFlow.value = 5.0

        val viewModel = createViewModel()
        val job = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.locationCalibrationStatus.collect {}
        }

        // Start at Zu Hause (d = 2.8 m) -> calibrates accurately to 438.0 m
        currentLocationFlow.value = offsetNorth(zuHause.latLng, 2.8)
        testScheduler.advanceUntilIdle()
        verify(exactly = 1) { mockBanalRepo.calibrateAltimeter(438.0) }
        isAltimeterCalibratedFlow.value = true
        currentAltitudeFlow.value = 438.0
        testScheduler.advanceUntilIdle()

        // Leave Zu Hause
        currentLocationFlow.value = LatLng(48.670000, 9.080000)
        testScheduler.advanceUntilIdle()
        assertNull(viewModel.locationCalibrationStatus.value)

        // Session 1 (2026-11-26_162202): t=765 s graze at d=198.5 m of Straße Ohne Straßennamen (452 m)
        fakeElapsedRealtimeMs += 765_000L
        currentAltitudeFlow.value = 421.0
        currentLocationFlow.value = offsetNorth(strasseOhne.latLng, 198.5)
        testScheduler.advanceUntilIdle()
        verify(exactly = 0) { mockBanalRepo.calibrateAltimeter(452.0) }
        assertFalse(viewModel.locationCalibrationStatus.value?.isCalibrated ?: true)

        // Session 2 (2026-11-25_223826): t=1308 s graze at d=199.7 m of Silcherstraße (441 m)
        fakeElapsedRealtimeMs += 543_000L
        currentAltitudeFlow.value = 444.0
        currentLocationFlow.value = offsetNorth(silcherstr.latLng, 199.7)
        testScheduler.advanceUntilIdle()
        verify(exactly = 0) { mockBanalRepo.calibrateAltimeter(441.0) }

        // Session 3 (2026-11-26_060303): t=54 s Böblinger Straße (d=197.4 m) & t=142 s Bahnhofstraße (d=199.6 m)
        currentAltitudeFlow.value = 438.0
        currentLocationFlow.value = offsetNorth(boeblinger.latLng, 197.4)
        testScheduler.advanceUntilIdle()
        verify(exactly = 0) { mockBanalRepo.calibrateAltimeter(435.0) }

        currentAltitudeFlow.value = 442.0
        currentLocationFlow.value = offsetNorth(bahnhofstr.latLng, 199.6)
        testScheduler.advanceUntilIdle()
        verify(exactly = 0) { mockBanalRepo.calibrateAltimeter(448.0) }

        // Return to Zu Hause outer rim (d = 295 m inside 300 m geofence) -> zero premature recalibration
        currentLocationFlow.value = offsetNorth(zuHause.latLng, 295.0)
        testScheduler.advanceUntilIdle()
        verify(exactly = 1) { mockBanalRepo.calibrateAltimeter(438.0) }
        assertFalse(viewModel.locationCalibrationStatus.value?.isCalibrated ?: true)

        // Arrive at Zu Hause center (d = 5 m) -> clean end-of-loop recalibration (2nd total call)
        currentAltitudeFlow.value = 439.5
        currentLocationFlow.value = offsetNorth(zuHause.latLng, 5.0)
        testScheduler.advanceUntilIdle()
        verify(exactly = 2) { mockBanalRepo.calibrateAltimeter(438.0) }
        assertTrue(viewModel.locationCalibrationStatus.value?.isCalibrated == true)

        job.cancel()
    }

    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-STB-040.3")
    fun locationCalibrationStatus_reactsToTrackingModeAndCurrentAltitudeAndEmitsFreshIsCalibrated() = runTest {
        val home = KnownLocationItem(
            id = 77L,
            name = "Home",
            altitude = 500.0,
            radius = 200,
            latLng = LatLng(48.137154, 11.576124),
            hitCount = 10,
            isLocked = true,
            source = ElevationSource.MANUAL_USER
        )
        knownLocationsFlow.value = listOf(home)
        isAltimeterCalibratedFlow.value = true
        trackingModeLiveData.value = TrackingMode.TRACKING
        // Initially calibrated at 500.0 m inside active workout -> no drift recalibration
        currentAltitudeFlow.value = 500.0
        currentLocationFlow.value = LatLng(48.137160, 11.576130)

        val viewModel = TrackingTabsViewModel(
            application = mockApplication,
            trackingViewsRepository = mockTrackingViewsRepo,
            banalServiceRepository = mockBanalRepo,
            devicesRepository = mockDevicesRepo,
            knownLocationsRepository = mockKnownLocationsRepo,
            timeProvider = { fakeElapsedRealtimeMs },
            ioDispatcher = testDispatcher
        )
        val job = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.locationCalibrationStatus.collect {}
        }
        testScheduler.advanceUntilIdle()

        // First entry calibrates & immediately emits fresh isCalibrated == true (post-calibration state)
        verify(exactly = 1) { mockBanalRepo.calibrateAltimeter(500.0) }
        assertTrue(
            "Expected fresh post-calibration isCalibrated == true on same emission",
            viewModel.locationCalibrationStatus.value?.isCalibrated == true
        )

        // Switching trackingMode from TRACKING -> READY without location change must trigger reactive re-evaluation
        trackingModeLiveData.value = TrackingMode.READY
        currentAltitudeFlow.value = 520.0
        testScheduler.advanceUntilIdle()
        assertEquals(77L, viewModel.locationCalibrationStatus.value?.locationId)

        job.cancel()
    }

    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-STB-040.3")
    fun calibrateAltitude_rejectsNonFiniteUsesInjectedIoDispatcherAndContainsRepoError() = runTest {
        mockkStatic(android.util.Log::class)
        every { android.util.Log.w(any(), any<String>(), any()) } returns 0
        every { android.util.Log.w(any(), any<String>()) } returns 0
        val ioTestDispatcher = StandardTestDispatcher(testScheduler)
        val home = KnownLocationItem(
            id = 88L,
            name = "Summit",
            altitude = 1200.0,
            radius = 200,
            latLng = LatLng(48.137154, 11.576124),
            hitCount = 5,
            isLocked = true,
            source = ElevationSource.MANUAL_USER
        )
        knownLocationsFlow.value = listOf(home)
        currentLocationFlow.value = LatLng(48.137160, 11.576130)
        coEvery {
            mockKnownLocationsRepo.updateLocation(any<Long>(), any<String>(), any<Double>(), any<ElevationSource>(), any<Boolean>())
        } throws IllegalStateException("DB busy")

        val viewModel = TrackingTabsViewModel(
            application = mockApplication,
            trackingViewsRepository = mockTrackingViewsRepo,
            banalServiceRepository = mockBanalRepo,
            devicesRepository = mockDevicesRepo,
            knownLocationsRepository = mockKnownLocationsRepo,
            timeProvider = { fakeElapsedRealtimeMs },
            ioDispatcher = ioTestDispatcher
        )
        val job = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.locationCalibrationStatus.collect {}
        }
        testScheduler.advanceUntilIdle()
        clearMocks(mockBanalRepo, answers = false, recordedCalls = true)

        // Non-finite values must no-op cleanly
        viewModel.calibrateAltitude(Double.NaN)
        viewModel.calibrateAltitude(Double.POSITIVE_INFINITY)
        viewModel.calibrateAltitude(Double.NEGATIVE_INFINITY)
        verify(exactly = 0) { mockBanalRepo.calibrateAltimeter(any()) }

        // Valid finite value dispatches altimeter calibration & contains repo exception on injected ioDispatcher
        viewModel.calibrateAltitude(1215.5)
        verify(exactly = 1) { mockBanalRepo.calibrateAltimeter(1215.5) }
        testScheduler.advanceUntilIdle()
        coVerify(exactly = 1) { mockKnownLocationsRepo.updateLocation(88L, "Summit", 1215.5, ElevationSource.MANUAL_USER, true) }

        job.cancel()
    }

    @Test
    @com.atrainingtracker.trainingtracker.testing.Tst("TST-FIL-104.2")
    fun testUnlockedMidWorkoutSuppressedAndLiveDemMismatchBlocksUncalibrated_tstFil104_2() = runTest {
        val zuHause = KnownLocationItem(1L, "Zu Hause", 435.0, 300, LatLng(48.655000, 9.060000), 60, true, ElevationSource.MANUAL_USER)
        val hannsKlemm = KnownLocationItem(206L, "Hanns-Klemm-Straße", 469.0, 200, LatLng(48.675000, 9.075000), 2, false, ElevationSource.INTERNET_DEM)
        knownLocationsFlow.value = listOf(zuHause, hannsKlemm)
        trackingModeLiveData.value = TrackingMode.TRACKING
        isAltimeterCalibratedFlow.value = false
        currentLocationAccuracyFlow.value = 6.0

        val viewModel = createViewModel()
        val job = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.locationCalibrationStatus.collect {}
        }

        // Part A (Criterion 3): Uncalibrated near unlocked Hanns-Klemm-Straße (469 m) while live DEM = 450 m (> 15 m mismatch) -> blocked!
        currentDemAltitudeFlow.value = 450.0
        currentLocationFlow.value = offsetNorth(hannsKlemm.latLng, 10.0)
        testScheduler.advanceUntilIdle()
        verify(exactly = 0) { mockBanalRepo.calibrateAltimeter(469.0) }
        assertNotNull("Geofence name recognition remains visible in standby", viewModel.locationCalibrationStatus.value)
        assertFalse(viewModel.locationCalibrationStatus.value?.isCalibrated ?: true)

        // When live DEM updates to agree within <= 15 m (462 m) while still uncalibrated -> calibration permitted!
        currentDemAltitudeFlow.value = 462.0
        testScheduler.advanceUntilIdle()
        verify(exactly = 1) { mockBanalRepo.calibrateAltimeter(469.0) }

        // Part B (Criterion 1): Leave, calibrate at authoritative Zu Hause (435 m), then pass within <= 30 m of unlocked Hanns-Klemm-Straße -> 0 mid-workout hard-snaps!
        clearMocks(mockBanalRepo, answers = false, recordedCalls = true)
        every { mockBanalRepo.calibrateAltimeter(any()) } returns true
        isAltimeterCalibratedFlow.value = false
        currentLocationFlow.value = offsetNorth(zuHause.latLng, 4.0)
        testScheduler.advanceUntilIdle()
        verify(exactly = 1) { mockBanalRepo.calibrateAltimeter(435.0) }
        isAltimeterCalibratedFlow.value = true
        currentAltitudeFlow.value = 435.0
        testScheduler.advanceUntilIdle()

        fakeElapsedRealtimeMs += 1_809_000L
        currentAltitudeFlow.value = 465.0
        currentDemAltitudeFlow.value = 462.0
        currentLocationFlow.value = offsetNorth(hannsKlemm.latLng, 28.9)
        testScheduler.advanceUntilIdle()
        verify(exactly = 0) { mockBanalRepo.calibrateAltimeter(469.0) }
        assertEquals(206L, viewModel.locationCalibrationStatus.value?.locationId)
        assertFalse("Unlocked mid-workout pass must stay standby (isCalibrated=false)", viewModel.locationCalibrationStatus.value?.isCalibrated ?: true)

        job.cancel()
    }
}
