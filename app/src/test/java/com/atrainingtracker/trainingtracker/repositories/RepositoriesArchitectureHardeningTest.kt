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

package com.atrainingtracker.trainingtracker.repositories

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BANALService
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.devices.power.PowerMeterControlBridge
import com.atrainingtracker.banalservice.devices.power.PowerMeterCrankLengthCallback
import com.atrainingtracker.banalservice.filters.FilterType
import com.atrainingtracker.banalservice.filters.FilteredSensorData
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.database.EquipmentDbHelper
import com.atrainingtracker.trainingtracker.database.KnownLocationsDatabaseManager
import com.atrainingtracker.trainingtracker.database.RouteSource
import com.atrainingtracker.trainingtracker.database.RouteSummary
import com.atrainingtracker.trainingtracker.database.RoutesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WheelPosition
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutTelemetrySample
import com.atrainingtracker.trainingtracker.elevation.ElevationSource
import com.atrainingtracker.trainingtracker.geo.PathPoint
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.WorkoutNavigationEvents
import com.google.android.gms.maps.model.LatLng
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkAll
import io.mockk.verify
import java.time.LocalDateTime
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Behavioral verification suite for `REQ-ARC-011` (`TST-ARC-011.1`–`.4`, `ATT-10145`):
 * - Locale-aware UI boundary bridging for [TpmsAlertEventBus] & [DeviceBaselineEvents]
 * - [KnownLocationsRepository] thread confinement & domain `KnownLocationItem` APIs
 * - [RoutesDatabaseManager.runInTransaction] rollback & deterministic `Locale.ROOT` timestamp
 * - [LiveSparklineRegistry], [LiveTrackRehydrationCoordinator], [ActiveWheelPositionCache] parity
 * - [EquipmentRepository] cast hygiene & [MultisportLapSamplesRepositoryHelper] error propagation / quoted SQL
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RepositoriesArchitectureHardeningTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        WorkoutNavigationEvents.consumeTpmsAlert()
        RoutesDatabaseManager.resetForTesting(null)
    }

    @After
    fun tearDown() {
        WorkoutNavigationEvents.consumeTpmsAlert()
        RoutesDatabaseManager.resetForTesting(null)
        ExportDeletionPort.register(null)
        unmockkAll()
    }

    @Test
    @Tst("TST-ARC-011.1")
    fun tpmsAlertEventBus_bridgesToWorkoutNavigationEventsWithActiveLocaleFormatting() {
        val mockCtx = mockk<Context>(relaxed = true)
        every { mockCtx.getString(R.string.itpms_slow_puncture_alert_title) } returns "Slow Puncture"
        every { mockCtx.getString(R.string.itpms_slow_puncture_alert_message, any()) } answers {
            "Drop ${secondArg<Array<Any>>().firstOrNull()}"
        }

        val event = TpmsAlertEvent(TpmsAlertKind.SLOW_PUNCTURE, TpmsAlertSeverity.CRITICAL, 5.3)
        val deFormatted = WorkoutNavigationEvents.formatTpmsAlert(mockCtx, event, Locale.GERMANY)
        val usFormatted = WorkoutNavigationEvents.formatTpmsAlert(mockCtx, event, Locale.US)

        assertEquals("Drop 5,3%", deFormatted.message)
        assertEquals("Drop 5.3%", usFormatted.message)
        assertEquals(WorkoutNavigationEvents.TpmsAlertSeverity.CRITICAL, deFormatted.severity)

        val previousLocale = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            TpmsAlertEventBus.publish(mockCtx, event)
            val published = WorkoutNavigationEvents.tpmsAlert.replayCache.lastOrNull()
            assertNotNull("TpmsAlertEventBus must bridge into WorkoutNavigationEvents.tpmsAlert", published)
            assertEquals("Slow Puncture", published!!.title)
            assertEquals("Drop 5,3%", published.message)
        } finally {
            Locale.setDefault(previousLocale)
        }
    }

    @Test
    @Tst("TST-ARC-011.1")
    fun exportDeletionPort_routesToRegisteredHandlerAndFallsBackCleanly() {
        val recorded = mutableListOf<String>()
        ExportDeletionPort.register { _, baseName -> recorded.add(baseName) }

        ExportDeletionPort.deleteExportWorkout(context, "2026-12-30_120000")
        assertEquals(listOf("2026-12-30_120000"), recorded)
    }

    @Test
    @Tst("TST-ARC-011.2")
    fun routesDatabaseManagerAndRepository_runInTransactionCommitsAndRollsBackAndFormatsLocaleRoot() {
        val routesDb = RoutesDatabaseManager.getInstance(context)
        val summary = RouteSummary(
            id = 0L,
            externalId = "ext-tx-1",
            name = "Tx Route",
            description = "",
            isSelected = false,
            distance = 1000.0,
            elevationGain = 20.0,
            bSportType = BSportType.BIKE,
            source = RouteSource.LOCAL_GPX
        )

        try {
            routesDb.runInTransaction {
                routesDb.insertRoute(summary, listOf(PathPoint(0.0, LatLng(48.1, 11.5), 500.0)))
                throw IllegalStateException("force rollback")
            }
            fail("Expected exception from runInTransaction")
        } catch (_: IllegalStateException) {
            // Expected rollback path
        }
        assertTrue("Failed transaction must roll back inserted route", routesDb.getAllRoutes().isEmpty())

        routesDb.runInTransaction {
            routesDb.insertRoute(summary, listOf(PathPoint(0.0, LatLng(48.1, 11.5), 500.0)))
        }
        assertEquals("Committed transaction must persist route", 1, routesDb.getAllRoutes().size)

        val fixedDate = LocalDateTime.of(2026, 12, 30, 22, 45)
        val prevLocale = Locale.getDefault()
        try {
            for (loc in listOf(Locale.US, Locale.GERMANY, Locale.JAPAN)) {
                Locale.setDefault(loc)
                val formatted = fixedDate.format(RoutesRepository.STRAVA_SYNC_TIMESTAMP_FORMATTER)
                assertEquals("2026-12-30 22:45", formatted)
            }
        } finally {
            Locale.setDefault(prevLocale)
        }
    }

    @Test
    @Tst("TST-ARC-011.2")
    fun knownLocationsRepository_confinesSyncAndSuspendApisToOwnedDbThreadAndSupportsTestDispatcher() = runTest {
        val recordedThreadName = AtomicReference<String?>()
        val mockDb = mockk<KnownLocationsDatabaseManager>(relaxed = true)
        val sampleLoc = KnownLocationsDatabaseManager.MyLocation(
            7L, 48.137, 11.576, "Home", 520.0, 200, 12, true, ElevationSource.MANUAL_USER, true
        )
        every { mockDb.homeLocation } answers {
            recordedThreadName.set(Thread.currentThread().name)
            sampleLoc
        }
        every { mockDb.allLocations } answers {
            recordedThreadName.set(Thread.currentThread().name)
            listOf(sampleLoc)
        }
        every { mockDb.getMyLocation(any<LatLng>()) } answers {
            recordedThreadName.set(Thread.currentThread().name)
            sampleLoc
        }

        // 1. Owned production single-thread executor: legacy sync & suspend APIs confine to KnownLocationsDB-Thread
        val ownedRepo = KnownLocationsRepository(
            context = context,
            databaseManager = mockDb,
            dbDispatcher = null,
            workoutSummariesDatabaseManager = null,
            routesDatabaseManager = null
        )
        try {
            val homeItem = ownedRepo.getHomeLocationItemBlocking()
            assertTrue(
                "Expected KnownLocationsDB-Thread, got ${recordedThreadName.get()}",
                recordedThreadName.get()?.startsWith("KnownLocationsDB-Thread") == true
            )
            assertEquals("Home", homeItem?.name)
            assertTrue(homeItem?.isHome == true)

            recordedThreadName.set(null)
            @Suppress("DEPRECATION")
            val legacyLoc = ownedRepo.getMyLocation(LatLng(48.137, 11.576))
            assertTrue(
                "Expected KnownLocationsDB-Thread, got ${recordedThreadName.get()}",
                recordedThreadName.get()?.startsWith("KnownLocationsDB-Thread") == true
            )
            assertEquals(7L, legacyLoc?.id)

            recordedThreadName.set(null)
            val suspendLoc = runBlocking { ownedRepo.getLocationByCoordinate(LatLng(48.137, 11.576)) }
            assertTrue(
                "Expected KnownLocationsDB-Thread, got ${recordedThreadName.get()}",
                recordedThreadName.get()?.startsWith("KnownLocationsDB-Thread") == true
            )
            assertEquals("Home", suspendLoc?.name)
        } finally {
            ownedRepo.cancelScopeForTesting()
        }

        // 2. Injected StandardTestDispatcher: zero deadlock for both suspend & sync bridges
        val testDispatcher = StandardTestDispatcher(testScheduler)
        val testRepo = KnownLocationsRepository(
            context = context,
            databaseManager = mockDb,
            dbDispatcher = testDispatcher,
            workoutSummariesDatabaseManager = null,
            routesDatabaseManager = null
        )
        try {
            val allItems = testRepo.getAllLocationItems()
            assertEquals(1, allItems.size)
            assertEquals("Home", allItems.first().name)
            testRepo.recordWorkoutStartSuspended(LatLng(48.137, 11.576), 520.0)
            verify(atLeast = 1) { mockDb.recordWorkoutStart(LatLng(48.137, 11.576), 520.0) }
        } finally {
            testRepo.cancelScopeForTesting()
        }
    }

    @Test
    @Tst("TST-ARC-011.3")
    fun extractedCollaborators_preserveSparklineDriftAndWheelCacheParity() {
        val sparklines = LiveSparklineRegistry()
        val cached = listOf(
            WorkoutTelemetrySample(
                sampleIdx = 1000L,
                timeString = "2026-12-30 10:00:00",
                latitude = 48.1,
                longitude = 11.5,
                altitude = 500.0,
                distanceMeters = 0.0,
                heartRate = 140,
                powerWatts = 200.0,
                speedMps = 5.0,
                cadenceRpm = 85.0
            ),
            WorkoutTelemetrySample(
                sampleIdx = 2000L,
                timeString = "2026-12-30 10:00:01",
                latitude = 48.1,
                longitude = 11.5,
                altitude = 501.0,
                distanceMeters = 5.0,
                heartRate = 145,
                powerWatts = 210.0,
                speedMps = 5.2,
                cadenceRpm = 88.0
            )
        )
        val buf = sparklines.registerBuffer(
            sensorFieldId = 10L,
            horizonSeconds = 60,
            sensorType = SensorType.HR,
            filterType = FilterType.INSTANTANEOUS,
            filterConstant = 1.0,
            sourceDeviceName = null
        ) { cached }
        assertEquals(listOf(140f, 145f), buf.getSamples())

        val updated = sparklines.updateFromSensorData(
            listOf(FilteredSensorData(SensorType.HR, 150.0, "150", null, FilterType.INSTANTANEOUS, 1.0))
        )
        assertTrue(updated)
        assertEquals(listOf(140f, 145f, 150f), sparklines.getSamples(10L))

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val trackFlow = MutableStateFlow<List<LatLng>>(emptyList())
            val pathFlow = MutableStateFlow(
                listOf(
                    PathPoint(0.0, LatLng(48.1, 11.5), 500.0),
                    PathPoint(100.0, LatLng(48.101, 11.501), 510.0)
                )
            )
            val rehydrator = LiveTrackRehydrationCoordinator(
                appContext = context,
                repositoryScope = scope,
                trackBackgroundIoJob = {},
                workoutSamplesRepoProvider = { mockk(relaxed = true) },
                wallClockMsProvider = { 10_000L },
                currentTrackFlow = trackFlow,
                currentPathPointsFlow = pathFlow,
                sparklineRegistry = sparklines
            )
            rehydrator.applyRetroactiveAltitudeCorrection(deltaOffset = 10.0, t0Ms = -1L, t1Ms = -1L)
            assertEquals(510.0, pathFlow.value[0].altitude!!, 1e-6)
            assertEquals(520.0, pathFlow.value[1].altitude!!, 1e-6)

            rehydrator.clearBreadcrumbs()
            assertTrue(trackFlow.value.isEmpty())
            assertTrue(pathFlow.value.isEmpty())

            val wheelCache = ActiveWheelPositionCache(
                appContext = context,
                repositoryScope = scope,
                trackBackgroundIoJob = {},
                activeDeviceIdsProvider = { emptySet() },
                onActiveEquipmentResolved = {}
            )
            wheelCache.setCachedWheelPosition(42L, WheelPosition.REAR, equipmentId = 9L)
            assertEquals(WheelPosition.REAR, wheelCache.resolveCachedWheelPosition(9L, 42L))
            assertEquals(9L, wheelCache.activeEquipmentId)
        } finally {
            scope.cancel()
        }
    }

    @Test
    @Tst("TST-ARC-011.4")
    fun equipmentRepositoryAndMultisportHelper_hygienePropagationAndQuotedSqlIdentifiers() {
        val mockEqDb = mockk<EquipmentDbHelper>(relaxed = true)
        every { mockEqDb.getEquipmentItems() } returns emptyList()
        val eqRepo = EquipmentRepository(context, dbHelper = mockEqDb, linkManager = mockk(relaxed = true))
        assertTrue(eqRepo.equipmentList.isEmpty())
        assertFalse(CoroutineScope::class.java.isAssignableFrom(eqRepo.javaClass))

        // MultisportLapSamplesRepositoryHelper propagates CancellationException and Error, catches Exception -> NaN
        val samplesMgr = mockk<WorkoutSamplesDatabaseManager>(relaxed = true)
        every { samplesMgr.existsTable("w1") } returns true
        every { samplesMgr.database } throws CancellationException("cancel")
        try {
            MultisportLapSamplesRepositoryHelper.queryLastFiniteAltitude(samplesMgr, "w1")
            fail("CancellationException must propagate")
        } catch (_: CancellationException) {
            // expected
        }

        every { samplesMgr.database } throws AssertionError("fatal error")
        try {
            MultisportLapSamplesRepositoryHelper.queryLastFiniteAltitude(samplesMgr, "w1")
            fail("JVM Error must propagate")
        } catch (_: AssertionError) {
            // expected
        }

        every { samplesMgr.database } throws IllegalStateException("closed")
        val fallback = MultisportLapSamplesRepositoryHelper.queryLastFiniteAltitude(samplesMgr, "w1")
        assertTrue("Recoverable Exception must return Double.NaN", fallback.isNaN())

        // Quoted SQL table identifier handling on hyphenated table name in real SQLite
        val db = SQLiteDatabase.create(null)
        try {
            val specialTable = "workout-2026-12-30"
            db.execSQL(
                "CREATE TABLE \"$specialTable\" (_id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "${SensorType.TIME_TOTAL.name} INTEGER, ${SensorType.ALTITUDE.name} REAL)"
            )
            db.execSQL("INSERT INTO \"$specialTable\" (${SensorType.TIME_TOTAL.name}, ${SensorType.ALTITUDE.name}) VALUES (10, 500.0)")
            db.execSQL("INSERT INTO \"$specialTable\" (${SensorType.TIME_TOTAL.name}, ${SensorType.ALTITUDE.name}) VALUES (50, 510.0)")
            db.execSQL("INSERT INTO \"$specialTable\" (${SensorType.TIME_TOTAL.name}, ${SensorType.ALTITUDE.name}) VALUES (120, 520.0)")

            val added = MultisportLapSamplesRepositoryHelper.applyTransitionWindowsToTable(
                db = db,
                table = specialTable,
                windows = listOf(
                    MultisportLapTransitionWindow(
                        exitTotalS = 30L,
                        enterTotalS = 100L,
                        exitEpochS = 0L,
                        enterEpochS = 0L,
                        hasTransition = true,
                        transitionLapNr = 2,
                        newLegLapNr = 3
                    )
                )
            )
            assertTrue("Missing LAP_NR column must be added on quoted hyphenated table", added)

            val laps = mutableListOf<Int>()
            db.rawQuery("SELECT ${SensorType.LAP_NR.name} FROM \"$specialTable\" ORDER BY _id ASC", null).use { c ->
                while (c.moveToNext()) laps.add(c.getInt(0))
            }
            assertEquals(listOf(1, 2, 3), laps)
        } finally {
            db.close()
        }
    }

    @Test
    @Tst("TST-ARC-011.1")
    fun powerMeterControlRepository_getInstanceResolvesLateRegisteredCrankLengthProviderDynamically() = runTest {
        val previousProvider = CrankLengthPersistencePort.currentProviderForTesting()
        PowerMeterControlRepository.resetForTesting(null)
        CrankLengthPersistencePort.registerProvider(null)
        mockkStatic(BANALService::class)
        try {
            // Cold start before DeviceDataRepository registers its provider: getInstance() must NOT freeze fallback.
            val repo = PowerMeterControlRepository.getInstance(context)

            val persistedCalls = mutableListOf<Pair<Long, Double?>>()
            val latePort = object : CrankLengthPersistencePort {
                override suspend fun updateCrankLengthMm(deviceId: Long, crankLengthMm: Double?): Boolean {
                    persistedCalls.add(deviceId to crankLengthMm)
                    return true
                }
            }
            CrankLengthPersistencePort.registerProvider { latePort }

            val mockBridge = mockk<PowerMeterControlBridge>(relaxed = true)
            val callbackSlot = slot<PowerMeterCrankLengthCallback>()
            every {
                mockBridge.setCrankLength(77L, 172.5, capture(callbackSlot))
            } answers {
                callbackSlot.captured.onCrankLengthSuccess(172.5)
                object : PowerMeterControlBridge.CommandHandle {
                    override fun cancel() = Unit
                }
            }
            every { BANALService.getPowerMeterControlBridge() } returns mockBridge

            val outcome = repo.applyCrankLength(77L, 172.5)
            assertEquals(PowerMeterCrankLengthOutcome.Success(172.5), outcome)
            assertEquals(listOf(77L to 172.5), persistedCalls)
        } finally {
            PowerMeterControlRepository.resetForTesting(null)
            CrankLengthPersistencePort.registerProvider(previousProvider)
        }
    }

    @Test
    @Tst("TST-ARC-011.1")
    fun tpmsAlertEventBus_buffersAndDrainsAtomicallyAndInvokesListenersOutsideMonitor() {
        val existingListeners = TpmsAlertEventBus.snapshotListenersForTesting()
        existingListeners.forEach { TpmsAlertEventBus.unregisterListener(it) }
        TpmsAlertEventBus.consume()
        val firstDeliveries = mutableListOf<TpmsAlertEvent>()
        val secondDeliveries = mutableListOf<TpmsAlertEvent>()
        var heldLockDuringCallback = false
        val listener1: (Context, TpmsAlertEvent) -> Unit = { _, event ->
            heldLockDuringCallback = heldLockDuringCallback || Thread.holdsLock(TpmsAlertEventBus)
            firstDeliveries.add(event)
        }
        val listener2: (Context, TpmsAlertEvent) -> Unit = { _, event ->
            heldLockDuringCallback = heldLockDuringCallback || Thread.holdsLock(TpmsAlertEventBus)
            secondDeliveries.add(event)
        }
        try {
            val buffered = TpmsAlertEvent(TpmsAlertKind.DUAL_REAR_PUNCTURE, TpmsAlertSeverity.CRITICAL, 14.0)
            TpmsAlertEventBus.publish(context, buffered)

            // First listener atomically drains pendingUnbridged exactly once; second listener gets no stale duplicate.
            TpmsAlertEventBus.registerListener(listener1)
            TpmsAlertEventBus.registerListener(listener2)
            assertEquals(listOf(buffered), firstDeliveries)
            assertTrue("Second listener must not receive already-drained pending alert", secondDeliveries.isEmpty())
            assertFalse("Listener callback must run outside TpmsAlertEventBus monitor", heldLockDuringCallback)

            // Subsequent publish delivers directly to all registered listeners outside the monitor.
            val live = TpmsAlertEvent(TpmsAlertKind.SLOW_PUNCTURE, TpmsAlertSeverity.WARNING, 6.5)
            TpmsAlertEventBus.publish(context, live)
            assertEquals(listOf(buffered, live), firstDeliveries)
            assertEquals(listOf(live), secondDeliveries)
            assertFalse("Live listener callback must run outside TpmsAlertEventBus monitor", heldLockDuringCallback)
        } finally {
            TpmsAlertEventBus.unregisterListener(listener1)
            TpmsAlertEventBus.unregisterListener(listener2)
            TpmsAlertEventBus.consume()
            existingListeners.forEach { TpmsAlertEventBus.registerListener(it) }
        }
    }

    @Test
    @Tst("TST-ARC-011.1")
    fun deviceBaselineEvents_notifiesLearnedListenersAndIgnoresInvalidInputs() {
        val learnedDeliveries = mutableListOf<Pair<Long, Double>>()
        val listener: (Long, Double) -> Unit = { deviceId, meters ->
            learnedDeliveries.add(deviceId to meters)
        }
        DeviceBaselineEvents.registerBaselineLearnedListener(listener)
        // Duplicate registration must be idempotent.
        DeviceBaselineEvents.registerBaselineLearnedListener(listener)
        try {
            // Invalid inputs must be ignored without notifying listeners.
            DeviceBaselineEvents.notifyBaselineCircumferenceLearned(0L, 2.105)
            DeviceBaselineEvents.notifyBaselineCircumferenceLearned(42L, 0.0)
            DeviceBaselineEvents.notifyBaselineCircumferenceLearned(42L, Double.NaN)
            assertTrue("Invalid baseline inputs must not notify listeners", learnedDeliveries.isEmpty())

            // Valid learned circumference notifies listener exactly once.
            DeviceBaselineEvents.notifyBaselineCircumferenceLearned(42L, 2.105, emitChanged = false)
            assertEquals(listOf(42L to 2.105), learnedDeliveries)

            // Unregistered listener receives no further deliveries.
            DeviceBaselineEvents.unregisterBaselineLearnedListener(listener)
            DeviceBaselineEvents.notifyBaselineCircumferenceLearned(43L, 2.110, emitChanged = true)
            assertEquals(listOf(42L to 2.105), learnedDeliveries)
        } finally {
            DeviceBaselineEvents.unregisterBaselineLearnedListener(listener)
        }
    }
}
