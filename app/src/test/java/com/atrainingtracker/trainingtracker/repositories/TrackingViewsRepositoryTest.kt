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
import android.content.Intent
import android.util.Log
import com.atrainingtracker.banalservice.ActivityType
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager
import com.atrainingtracker.banalservice.filters.FilterData
import com.atrainingtracker.banalservice.filters.FilterType
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.database.TrackingViewsDatabaseManager
import com.atrainingtracker.trainingtracker.database.TrackingViewsDatabaseManager.SensorFieldRecord
import com.atrainingtracker.trainingtracker.database.TrackingViewsDatabaseManager.TrackingViewRecord
import com.atrainingtracker.trainingtracker.database.ViewSize
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.tracking.ElevationProfileScope
import com.atrainingtracker.trainingtracker.ui.tracking.MmpSensorFilterHelper
import com.atrainingtracker.trainingtracker.ui.tracking.ScreenMode
import com.atrainingtracker.trainingtracker.ui.tracking.TrackingViewInfo
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Behavioral & contract unit tests for relocated [TrackingViewsRepository]
 * (`REQ-DAT-058`, `TST-DAT-058`, `REQ-DAT-047`, `TST-DAT-043`, `REQ-TRK-058.7`, `REQ-UI-253`).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TrackingViewsRepositoryTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var mockAppContext: Context
    private lateinit var mockActivityContext: Context
    private lateinit var mockViewsDbManager: TrackingViewsDatabaseManager
    private lateinit var mockDevicesDbManager: DevicesDatabaseManager

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        mockAppContext = mockk(relaxed = true)
        mockActivityContext = mockk(relaxed = true)
        every { mockAppContext.applicationContext } returns mockAppContext
        every { mockAppContext.packageName } returns "com.atrainingtracker"
        every { mockActivityContext.applicationContext } returns mockAppContext
        every { mockActivityContext.packageName } returns "com.atrainingtracker"

        mockViewsDbManager = mockk(relaxed = true)
        mockDevicesDbManager = mockk(relaxed = true)

        mockkStatic(TrackingViewsDatabaseManager::class)
        every { TrackingViewsDatabaseManager.getInstance(any()) } returns mockViewsDbManager

        mockkStatic(DevicesDatabaseManager::class)
        every { DevicesDatabaseManager.getInstance(any()) } returns mockDevicesDbManager

        mockkStatic(Log::class)
        every { Log.i(any(), any()) } returns 0
        every { Log.w(any(), any<String>()) } returns 0
        every { Log.e(any(), any<String>()) } returns 0

        TrackingViewsRepository.resetForTesting(null)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        TrackingViewsRepository.resetForTesting(null)
        unmockkAll()
    }

    private fun newRepo(
        context: Context = mockAppContext,
        ioDispatcher: kotlinx.coroutines.CoroutineDispatcher = testDispatcher,
        mainDispatcher: kotlinx.coroutines.CoroutineDispatcher = testDispatcher
    ): TrackingViewsRepository = TrackingViewsRepository(
        context = context,
        viewsDbManager = mockViewsDbManager,
        devicesDbManager = mockDevicesDbManager,
        ioDispatcher = ioDispatcher,
        mainDispatcher = mainDispatcher
    )

    private fun findRepoRootFile(relativePath: String): File {
        val candidates = listOf(File(relativePath), File("../$relativePath"), File("../../$relativePath"))
        return candidates.firstOrNull { it.exists() }
            ?: throw IllegalStateException("Could not locate $relativePath from ${File(".").absolutePath}")
    }

    @Test
    @Tst("TST-DAT-058.1")
    fun relocationContract_residesInRepositoriesWithZeroRawCursorOrDetektDebt() {
        assertEquals(
            "com.atrainingtracker.trainingtracker.repositories.TrackingViewsRepository",
            TrackingViewsRepository::class.java.name
        )
        assertEquals(
            "com.atrainingtracker.trainingtracker.ui.tracking.ScreenMode",
            ScreenMode::class.java.name
        )

        val oldFile = File(findRepoRootFile("app/src/main/java"), "com/atrainingtracker/trainingtracker/ui/tracking/TrackingViewsRepository.kt")
        assertFalse("Legacy ui/tracking/TrackingViewsRepository.kt must be deleted", oldFile.exists())

        val oldClassLoaded = runCatching {
            Class.forName("com.atrainingtracker.trainingtracker.ui.tracking.TrackingViewsRepository", false, javaClass.classLoader)
        }.getOrNull()
        assertNull("Legacy ui.tracking.TrackingViewsRepository class must not exist on classpath", oldClassLoaded)

        val forbiddenTypes = setOf(
            "android.database.Cursor",
            "android.database.sqlite.SQLiteDatabase"
        )
        val repoClass = TrackingViewsRepository::class.java
        assertTrue(
            "TrackingViewsRepository must not hold Cursor or SQLiteDatabase fields",
            repoClass.declaredFields.none { it.type.name in forbiddenTypes }
        )
        assertTrue(
            "TrackingViewsRepository must not expose Cursor or SQLiteDatabase in method signatures",
            repoClass.declaredMethods.none { m ->
                m.returnType.name in forbiddenTypes || m.parameterTypes.any { it.name in forbiddenTypes }
            }
        )

        val baseline = findRepoRootFile("app/detekt-baseline.xml").readText()
        assertFalse(
            "app/detekt-baseline.xml must contain 0 TrackingViewsRepository.kt entries",
            baseline.contains(":TrackingViewsRepository.kt$")
        )
    }

    @Test
    @Tst("TST-DAT-058.2")
    fun typedDbDelegation_allFiveQueryPathsDelegateWithoutTouchingRawDatabase() = runBlocking {
        val repo = newRepo()
        val viewRecord = TrackingViewRecord(
            42L, "Cockpit Tab", true, false, true, false, false, true,
            ElevationProfileScope.ROLLING_WINDOW.dbValue, 3000, true, true, true
        )
        val fieldRecord = SensorFieldRecord(
            100L, 1, 2, ViewSize.LARGE, SensorType.POWER, FilterType.AVERAGE, 3.0,
            12L, true, true, true, 600, 2.5f, "CRIMSON"
        )
        every { mockViewsDbManager.getTrackingView(42L) } returns viewRecord
        every { mockViewsDbManager.getTrackingViews(ActivityType.BIKE_POWER) } returns listOf(viewRecord)
        every { mockViewsDbManager.getSensorFieldRecordsForView(42L) } returns listOf(fieldRecord)
        every { mockViewsDbManager.getSensorFieldRecord(100L) } returns fieldRecord
        every { mockViewsDbManager.hasAnyViewWithMmpCurve() } returns true
        every { mockViewsDbManager.getAllFilterData(mockDevicesDbManager) } returns emptyList()
        every { mockDevicesDbManager.getAllDeviceNames() } returns mapOf(12L to "Stages Power")

        val singleView = repo.getTrackingViewInfoFlow(42L).first()
        val viewList = repo.getTrackingViewsFlow(ActivityType.BIKE_POWER).first()
        val fieldList = repo.getSensorFieldConfigsForView(42L).first()
        val singleField = repo.getSensorFieldConfig(100L).first()
        val filters = repo.getAllFilterData()

        assertNotNull(singleView)
        assertEquals(42L, singleView!!.tabViewId)
        assertEquals("Cockpit Tab", singleView.name)
        assertTrue(singleView.showMap)
        assertFalse(singleView.showLapButton)
        assertTrue(singleView.showLiveSegments)
        assertFalse(singleView.showElevationProfile)
        assertFalse(singleView.showLiveClimbs)
        assertTrue(singleView.showNavigationHints)
        assertEquals(ElevationProfileScope.ROLLING_WINDOW, singleView.elevationProfileScope)
        assertEquals(3000, singleView.elevationProfileLookahead)
        assertTrue(singleView.showBikeBell)
        assertTrue(singleView.showMmpCurve)
        assertTrue(singleView.showRadarLight)

        assertEquals(1, viewList.size)
        assertEquals(singleView, viewList[0])

        assertEquals(1, fieldList.size)
        assertEquals(singleField, fieldList[0])
        assertEquals("Stages Power", singleField?.sourceDeviceName)
        assertEquals(2.5f, singleField!!.colWeight, 0.001f)
        assertEquals("CRIMSON", singleField.graphColor)
        assertEquals(8, filters.size)

        verify(exactly = 0) { mockViewsDbManager.database }
        verify(exactly = 1) { mockViewsDbManager.getTrackingView(42L) }
        verify(exactly = 1) { mockViewsDbManager.getTrackingViews(ActivityType.BIKE_POWER) }
        verify(exactly = 1) { mockViewsDbManager.getSensorFieldRecordsForView(42L) }
        verify(exactly = 1) { mockViewsDbManager.getSensorFieldRecord(100L) }
        verify(exactly = 1) { mockViewsDbManager.hasAnyViewWithMmpCurve() }
    }

    @Test
    @Tst("TST-DAT-058.3")
    fun singleton_storesApplicationContextNotActivityAndEnforcesConcurrentDcl() {
        val threadCount = 16
        val startGate = CountDownLatch(1)
        val doneGate = CountDownLatch(threadCount)
        val executor = Executors.newFixedThreadPool(threadCount)
        val instances = Collections.synchronizedList(mutableListOf<TrackingViewsRepository>())
        try {
            repeat(threadCount) {
                executor.submit {
                    startGate.await(5, TimeUnit.SECONDS)
                    instances.add(TrackingViewsRepository.getInstance(mockActivityContext))
                    doneGate.countDown()
                }
            }
            startGate.countDown()
            assertTrue("All threads should finish getInstance", doneGate.await(5, TimeUnit.SECONDS))
        } finally {
            executor.shutdownNow()
        }

        assertEquals(threadCount, instances.size)
        val singleton = instances.first()
        instances.forEach { assertSame("DCL must return identical singleton", singleton, it) }

        val appContextField = TrackingViewsRepository::class.java.getDeclaredField("appContext")
        appContextField.isAccessible = true
        assertSame(
            "Repository must retain applicationContext, never raw Activity context",
            mockAppContext,
            appContextField.get(singleton)
        )
        assertTrue(
            "Repository must not declare a raw 'context' field",
            TrackingViewsRepository::class.java.declaredFields.none { it.name == "context" }
        )

        mockkConstructor(Intent::class)
        every { anyConstructed<Intent>().setPackage(any()) } answers { self as Intent }

        val intentSlot = slot<Intent>()
        singleton.requestNewLap()
        verify(exactly = 1) { mockAppContext.sendBroadcast(capture(intentSlot)) }
        verify(exactly = 0) { mockActivityContext.sendBroadcast(any()) }
        verify(exactly = 1) { TrackingViewsDatabaseManager.getInstance(mockAppContext) }
        verify(exactly = 1) { DevicesDatabaseManager.getInstance(mockAppContext) }
    }

    @Test
    @Tst("TST-DAT-058.3")
    fun injectedDispatchers_routeDbWorkAndTriggerNotificationsDeterministically() = runTest {
        val ioCalls = AtomicInteger(0)
        val mainCalls = AtomicInteger(0)
        val ioTestDispatcher = StandardTestDispatcher(testScheduler)
        val mainTestDispatcher = StandardTestDispatcher(testScheduler)
        val repo = newRepo(
            ioDispatcher = object : kotlinx.coroutines.CoroutineDispatcher() {
                override fun dispatch(context: kotlin.coroutines.CoroutineContext, block: Runnable) {
                    ioCalls.incrementAndGet()
                    ioTestDispatcher.dispatch(context, block)
                }
            },
            mainDispatcher = object : kotlinx.coroutines.CoroutineDispatcher() {
                override fun dispatch(context: kotlin.coroutines.CoroutineContext, block: Runnable) {
                    mainCalls.incrementAndGet()
                    mainTestDispatcher.dispatch(context, block)
                }
            }
        )
        every { mockViewsDbManager.getActivityTypeForTab(5L) } returns ActivityType.BIKE_POWER

        val activityType = repo.getActivityTypeForView(5L)
        repo.updateShowMap(5L, true)

        assertEquals(ActivityType.BIKE_POWER, activityType)
        assertTrue("DB operations must dispatch on injected ioDispatcher", ioCalls.get() >= 2)
        assertTrue("Trigger update must dispatch on injected mainDispatcher", mainCalls.get() >= 1)
        verify(exactly = 1) { mockViewsDbManager.updateShowMap(5L, true) }
    }

    @Test
    @Tst("TST-DAT-058.3")
    fun concurrentMutations_incrementConfigUpdateTriggerAtomicallyWithoutLostUpdates() = runBlocking {
        val workerPool = Executors.newFixedThreadPool(8)
        val poolDispatcher = workerPool.asCoroutineDispatcher()
        try {
            val repo = newRepo(ioDispatcher = poolDispatcher, mainDispatcher = poolDispatcher)
            val triggerField = TrackingViewsRepository::class.java.getDeclaredField("configUpdateTrigger")
            triggerField.isAccessible = true
            @Suppress("UNCHECKED_CAST")
            val triggerFlow = triggerField.get(repo) as MutableStateFlow<Int>
            val initial = triggerFlow.value
            val mutationCount = 64

            val jobs = (1..mutationCount).map { idx ->
                async(poolDispatcher) {
                    repo.updateShowMap(idx.toLong(), idx % 2 == 0)
                }
            }
            jobs.awaitAll()

            assertEquals(
                "CAS update must preserve all concurrent trigger increments",
                initial + mutationCount,
                triggerFlow.value
            )
        } finally {
            poolDispatcher.close()
            workerPool.shutdownNow()
        }
    }

    @Test
    @Tst("TST-DAT-058.4")
    fun batchDeviceNameLookup_fetchesAllNamesInSingleQueryAndSkipsQueryWhenAllBestSensor() = runBlocking {
        val repo = newRepo()
        val pinnedRecords = listOf(
            SensorFieldRecord(1L, 1, 1, ViewSize.NORMAL, SensorType.HR, FilterType.INSTANTANEOUS, 1.0, 10L, true, false, false, 300, 1f, "GLOBAL_DEFAULT"),
            SensorFieldRecord(2L, 1, 2, ViewSize.NORMAL, SensorType.POWER, FilterType.INSTANTANEOUS, 1.0, 20L, true, false, false, 300, 1f, "GLOBAL_DEFAULT"),
            SensorFieldRecord(3L, 2, 1, ViewSize.NORMAL, SensorType.CADENCE, FilterType.INSTANTANEOUS, 1.0, 30L, true, false, false, 300, 1f, "GLOBAL_DEFAULT"),
            SensorFieldRecord(4L, 2, 2, ViewSize.NORMAL, SensorType.SPEED_mps, FilterType.INSTANTANEOUS, 1.0, 0L, true, false, false, 300, 1f, "GLOBAL_DEFAULT")
        )
        every { mockViewsDbManager.getSensorFieldRecordsForView(1L) } returns pinnedRecords
        every { mockDevicesDbManager.getAllDeviceNames() } returns mapOf(
            10L to "Polar H10",
            20L to "Stages Power",
            30L to "Wahoo Cadence"
        )

        val configs = repo.getSensorFieldConfigsForView(1L).first()

        assertEquals(listOf("Polar H10", "Stages Power", "Wahoo Cadence", null), configs.map { it.sourceDeviceName })
        verify(exactly = 1) { mockDevicesDbManager.getAllDeviceNames() }
        verify(exactly = 0) { mockDevicesDbManager.getDeviceName(any()) }

        // When all tiles use Best Sensor (sourceDeviceId <= 0), 0 device DB queries are issued.
        val bestSensorOnly = listOf(
            SensorFieldRecord(5L, 1, 1, ViewSize.NORMAL, SensorType.TIME_ACTIVE, FilterType.INSTANTANEOUS, 1.0, 0L, true, false, false, 300, 1f, "GLOBAL_DEFAULT")
        )
        every { mockViewsDbManager.getSensorFieldRecordsForView(2L) } returns bestSensorOnly

        val bestConfigs = repo.getSensorFieldConfigsForView(2L).first()
        assertEquals(listOf<String?>(null), bestConfigs.map { it.sourceDeviceName })
        verify(exactly = 1) { mockDevicesDbManager.getAllDeviceNames() }
    }

    @Test
    @Tst("TST-DAT-058.4")
    fun newSourceDeviceName_resolvesPersistsAndRoundTripsForInsertAndUpdate() = runBlocking {
        val repo = newRepo()
        val persistedDeviceIds = mutableMapOf<Long, Long?>()
        every { mockDevicesDbManager.getAllDeviceNames() } returns mapOf(
            12L to "Garmin HRM-Pro",
            25L to "Stages Power L"
        )
        every {
            mockViewsDbManager.insertSensorFieldAt(
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()
            )
        } answers {
            persistedDeviceIds[101L] = arg<Long?>(5)
        }
        every {
            mockViewsDbManager.updateSensorView(
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()
            )
        } answers {
            persistedDeviceIds[arg<Long>(0)] = arg<Long?>(3)
        }
        every { mockViewsDbManager.getSensorFieldRecord(101L) } answers {
            val savedId = persistedDeviceIds[101L] ?: 0L
            SensorFieldRecord(
                101L, 1, 1, ViewSize.NORMAL, SensorType.HR, FilterType.INSTANTANEOUS, 1.0,
                savedId, true, false, false, 300, 1f, "GLOBAL_DEFAULT"
            )
        }

        // Insert passing only newSourceDeviceName (newSourceDeviceId = null) resolves 12L and round-trips
        repo.insertSensorFieldConfig(
            tabViewId = 1L,
            rowNr = 1,
            colNr = 1,
            newSensorType = SensorType.HR,
            newViewSize = ViewSize.NORMAL,
            newSourceDeviceId = null,
            newSourceDeviceName = "Garmin HRM-Pro",
            newFilterType = FilterType.INSTANTANEOUS,
            newFilterConstant = 1.0
        )
        val afterInsert = repo.getSensorFieldConfig(101L).first()
        assertEquals(12L, afterInsert?.sourceDeviceId)
        assertEquals("Garmin HRM-Pro", afterInsert?.sourceDeviceName)

        // Update passing only newSourceDeviceName (newSourceDeviceId = -1L sentinel) resolves 25L and round-trips
        repo.updateSensorFieldConfig(
            sensorFieldId = 101L,
            newSensorType = SensorType.POWER,
            newViewSize = ViewSize.LARGE,
            newSourceDeviceId = -1L,
            newSourceDeviceName = "stages power l",
            newFilterType = FilterType.AVERAGE,
            newFilterConstant = 3.0
        )
        val afterUpdate = repo.getSensorFieldConfig(101L).first()
        assertEquals(25L, afterUpdate?.sourceDeviceId)
        assertEquals("Stages Power L", afterUpdate?.sourceDeviceName)

        // Unknown device name falls back safely to null (Best Sensor)
        repo.updateSensorFieldConfig(
            sensorFieldId = 101L,
            newSensorType = SensorType.POWER,
            newViewSize = ViewSize.LARGE,
            newSourceDeviceId = null,
            newSourceDeviceName = "Unregistered Ghost Sensor",
            newFilterType = FilterType.INSTANTANEOUS,
            newFilterConstant = 1.0
        )
        val afterUnknown = repo.getSensorFieldConfig(101L).first()
        assertEquals(0L, afterUnknown?.sourceDeviceId)
        assertNull(afterUnknown?.sourceDeviceName)
    }

    @Test
    fun trackingViewInfo_defaultsShowLiveClimbsAndNavigationHintsToTrue() {
        val info = TrackingViewInfo(
            tabViewId = 1L,
            name = "Default",
            showMap = true,
            showLapButton = true,
            showLiveSegments = false,
            showElevationProfile = true
        )
        assertTrue(info.showLiveClimbs)
        assertTrue(info.showNavigationHints)
    }

    @Test
    fun updateShowLiveClimbsAndNavigationHintsAndBikeBell_delegateToViewsDbManager() = runBlocking {
        val repository = newRepo()

        repository.updateShowLiveClimbs(101L, false)
        repository.updateShowNavigationHints(101L, false)
        repository.updateShowBikeBell(77L, false)

        verify(exactly = 1) { mockViewsDbManager.updateShowLiveClimbs(101L, false) }
        verify(exactly = 1) { mockViewsDbManager.updateShowNavigationHints(101L, false) }
        verify(exactly = 1) { mockViewsDbManager.updateShowBikeBell(77L, false) }
    }

    @Test
    fun sectionDividers_flowAndMutationsDelegateToViewsDbManager() = runBlocking {
        val repository = newRepo()
        val mockData = listOf(
            TrackingViewsDatabaseManager.SectionDividerData(1L, 42L, 2, "HEART RATE"),
            TrackingViewsDatabaseManager.SectionDividerData(2L, 42L, 4, null)
        )
        every { mockViewsDbManager.getSectionDividers(42L) } returns mockData

        val dividers = repository.getSectionDividersFlow(42L).first()

        assertEquals(2, dividers.size)
        assertEquals("HEART RATE", dividers[0].title)
        assertNull(dividers[1].title)

        repository.setSectionDivider(42L, 3, "POWER")
        repository.deleteSectionDivider(42L, 3)

        verify(exactly = 1) { mockViewsDbManager.setSectionDivider(42L, 3, "POWER") }
        verify(exactly = 1) { mockViewsDbManager.deleteSectionDivider(42L, 3) }
    }

    @Test
    fun testInsertAndUpdateSensorFieldConfig_delegatesGraphColor() = runBlocking {
        // TST-TRK-081
        val repository = newRepo()

        repository.insertSensorFieldConfig(
            tabViewId = 1L,
            rowNr = 2,
            colNr = 0,
            newSensorType = SensorType.POWER,
            newViewSize = ViewSize.NORMAL,
            newSourceDeviceId = null,
            newSourceDeviceName = null,
            newFilterType = FilterType.INSTANTANEOUS,
            newFilterConstant = 1.0,
            showValue = true,
            showBar = false,
            colWeight = 1.0f,
            showGraph = true,
            graphHorizonSeconds = 300,
            graphColor = "VIOLET"
        )

        verify(exactly = 1) {
            mockViewsDbManager.insertSensorFieldAt(
                1L, 2, 0, SensorType.POWER, ViewSize.NORMAL, null,
                FilterType.INSTANTANEOUS, 1.0, true, false, 1.0f, true, 300, "VIOLET"
            )
        }

        repository.updateSensorFieldConfig(
            sensorFieldId = 42L,
            newSensorType = SensorType.HR,
            newViewSize = ViewSize.LARGE,
            newSourceDeviceId = 12L,
            newSourceDeviceName = "Garmin HRM",
            newFilterType = FilterType.AVERAGE,
            newFilterConstant = 5.0,
            showValue = true,
            showBar = true,
            colWeight = 2.0f,
            showGraph = true,
            graphHorizonSeconds = 600,
            graphColor = "CRIMSON"
        )

        verify(exactly = 1) {
            mockViewsDbManager.updateSensorView(
                42L, SensorType.HR, ViewSize.LARGE, 12L,
                FilterType.AVERAGE, 5.0, true, true, 2.0f, true, 600, "CRIMSON"
            )
        }
    }

    @Test
    fun mutateViewConfig_incrementsTriggerAndPreservesReturnValuesForMoveAndCopy() = runBlocking {
        // Verifies REQ-DAT-047 / TST-DAT-043
        val repository = newRepo()
        val triggerField = TrackingViewsRepository::class.java.getDeclaredField("configUpdateTrigger")
        triggerField.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val triggerFlow = triggerField.get(repository) as MutableStateFlow<Int>
        val initial = triggerFlow.value

        every { mockViewsDbManager.moveTabView(10L, true) } returns 2
        every {
            mockViewsDbManager.copyTabViewToActivityTypes(
                10L,
                listOf(ActivityType.RUN_SPEED_AND_CADENCE)
            )
        } returns listOf(101L, 102L)

        repository.updateTabName(10L, "Renamed")
        val newIndex = repository.moveTabView(10L, true)
        val copiedIds = repository.copyTabView(10L, listOf(ActivityType.RUN_SPEED_AND_CADENCE))

        assertEquals(2, newIndex)
        assertEquals(listOf(101L, 102L), copiedIds)
        assertEquals(initial + 3, triggerFlow.value)
        verify(exactly = 1) { mockViewsDbManager.updateNameOfTabView(10L, "Renamed") }
        verify(exactly = 1) { mockViewsDbManager.moveTabView(10L, true) }
        verify(exactly = 1) {
            mockViewsDbManager.copyTabViewToActivityTypes(10L, listOf(ActivityType.RUN_SPEED_AND_CADENCE))
        }
    }

    @Test
    fun getAllFilterData_appendsDeduplicatedMmpFiltersWhenAnyViewHasShowMmpCurve() {
        val repository = newRepo()
        val existingFilters = listOf(
            FilterData(null, SensorType.POWER, FilterType.MOVING_AVERAGE_TIME, 3.0),
            FilterData(null, SensorType.POWER_5S, FilterType.INSTANTANEOUS, 1.0)
        )
        every { mockViewsDbManager.getAllFilterData(mockDevicesDbManager) } returns existingFilters
        every { mockViewsDbManager.hasAnyViewWithMmpCurve() } returns true

        val result = repository.getAllFilterData()

        assertEquals(9, result.size)
        val mmpInstantaneous = result.filter {
            it.deviceName == null &&
                it.filterType == FilterType.INSTANTANEOUS &&
                it.sensorType in MmpSensorFilterHelper.MMP_SENSOR_TYPES
        }
        assertEquals(8, mmpInstantaneous.size)
        assertEquals(MmpSensorFilterHelper.MMP_SENSOR_TYPES.toSet(), mmpInstantaneous.map { it.sensorType }.toSet())
    }

    @Test
    fun getAllFilterData_omitsMmpFiltersWhenNoViewHasShowMmpCurve() {
        val repository = newRepo()
        val existingFilters = listOf(
            FilterData(null, SensorType.POWER, FilterType.INSTANTANEOUS, 1.0)
        )
        every { mockViewsDbManager.getAllFilterData(mockDevicesDbManager) } returns existingFilters
        every { mockViewsDbManager.hasAnyViewWithMmpCurve() } returns false

        val result = repository.getAllFilterData()
        assertEquals(1, result.size)
        assertEquals(SensorType.POWER, result[0].sensorType)
    }
}
