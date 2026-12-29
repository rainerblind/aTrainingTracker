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
 * along with this program.  If not, see <https://www.gnu.org/licenses/gpl-3.0/>.
 */

package com.atrainingtracker.trainingtracker.repositories

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.trainingtracker.database.EquipmentDbHelper
import com.atrainingtracker.trainingtracker.database.SportTypeEquipmentLinkManager
import com.atrainingtracker.trainingtracker.database.WheelPosition
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Unit test suite verifying EquipmentRepository wheel position assignment, conflict resolution,
 * and bike duplicate guardrails (REQ-SEN-029, TST-SEN-029.2).
 */
@RunWith(RobolectricTestRunner::class)
class EquipmentRepositoryWheelPositionTest {

    private lateinit var context: Context
    private lateinit var dbHelper: EquipmentDbHelper
    private lateinit var repository: EquipmentRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        dbHelper = EquipmentDbHelper(context)
        repository = EquipmentRepository(context, dbHelper)
    }

    @After
    fun tearDown() {
        EquipmentRepository.resetForTesting(null)
    }

    @Test
    fun testWheelSensorLinkAndConflictResolution() {
        val bikeId = dbHelper.addEquipment("Aero Road Bike", EquipmentDbHelper.ROAD, emptyList())

        val sensor1Id = 101L
        val sensor2Id = 102L
        val sensor3Id = 103L

        // 1. Assign sensor 1 to FRONT
        repository.setWheelSensorLink(bikeId, sensor1Id, WheelPosition.FRONT)
        var positions = repository.getDeviceWheelPositionsForEquipment(bikeId)
        assertEquals(WheelPosition.FRONT, positions[sensor1Id])

        // 2. Assign sensor 2 to FRONT -> Conflict! Sensor 1 was FRONT and REAR is open, so Sensor 1 swaps to REAR
        repository.setWheelSensorLink(bikeId, sensor2Id, WheelPosition.FRONT)
        positions = repository.getDeviceWheelPositionsForEquipment(bikeId)
        assertEquals(WheelPosition.FRONT, positions[sensor2Id])
        assertEquals(WheelPosition.REAR, positions[sensor1Id])

        // 3. Assign sensor 3 to REAR -> Conflict with sensor 1 (which was REAR). Sensor 2 is already FRONT, so Sensor 1 becomes UNSPECIFIED
        repository.setWheelSensorLink(bikeId, sensor3Id, WheelPosition.REAR)
        positions = repository.getDeviceWheelPositionsForEquipment(bikeId)
        assertEquals(WheelPosition.FRONT, positions[sensor2Id])
        assertEquals(WheelPosition.REAR, positions[sensor3Id])
        assertEquals(WheelPosition.UNSPECIFIED, positions[sensor1Id])

        // 4. Update sensor position directly
        repository.updateDeviceLinkWheelPosition(bikeId, sensor1Id, WheelPosition.UNSPECIFIED)
        assertEquals(WheelPosition.UNSPECIFIED, repository.getWheelPosition(bikeId, sensor1Id))

        // 5. Unlink sensor
        repository.setDeviceLink(bikeId, sensor1Id, false)
        assertNull(repository.getWheelPosition(bikeId, sensor1Id))
    }

    // REQ-SEN-035.3 / TST-SEN-035.3: addEquipment & updateEquipment with explicit wheelPositions persist swaps and preserve untouched sensors
    @Test
    fun testAddAndUpdateEquipmentWithWheelPositions_persistsSwapsAndPreservesUntouched_TST_SEN_035_3() {
        val frontSensorId = 101L
        val rearSensorId = 102L
        val hrmSensorId = 201L
        val powerSensorId = 202L

        // 1. Add bike with explicit FRONT / REAR positions + non-wheel HRM
        val bikeId = repository.addEquipment(
            name = "Gravel Bike",
            frameType = EquipmentDbHelper.CROSS,
            linkedDeviceIds = listOf(frontSensorId, rearSensorId, hrmSensorId),
            wheelPositions = mapOf(
                frontSensorId to WheelPosition.FRONT,
                rearSensorId to WheelPosition.REAR
            )
        )
        var positions = repository.getDeviceWheelPositionsForEquipment(bikeId)
        assertEquals(WheelPosition.FRONT, positions[frontSensorId])
        assertEquals(WheelPosition.REAR, positions[rearSensorId])
        assertEquals(WheelPosition.UNSPECIFIED, positions[hrmSensorId])

        // 2. Update bike swapping FRONT <-> REAR atomically
        repository.updateEquipment(
            id = bikeId,
            name = "Gravel Bike v2",
            frameType = EquipmentDbHelper.CROSS,
            linkedDeviceIds = listOf(frontSensorId, rearSensorId, hrmSensorId),
            isRetired = false,
            wheelPositions = mapOf(
                frontSensorId to WheelPosition.REAR,
                rearSensorId to WheelPosition.FRONT
            )
        )
        positions = repository.getDeviceWheelPositionsForEquipment(bikeId)
        assertEquals(WheelPosition.REAR, positions[frontSensorId])
        assertEquals(WheelPosition.FRONT, positions[rearSensorId])
        assertEquals(WheelPosition.UNSPECIFIED, positions[hrmSensorId])

        // 3. Partial map update adding power sensor preserves untouched wheel sensor positions
        repository.updateEquipment(
            id = bikeId,
            name = "Gravel Bike v3",
            frameType = EquipmentDbHelper.CROSS,
            linkedDeviceIds = listOf(frontSensorId, rearSensorId, hrmSensorId, powerSensorId),
            isRetired = false,
            wheelPositions = mapOf(powerSensorId to WheelPosition.UNSPECIFIED)
        )
        positions = repository.getDeviceWheelPositionsForEquipment(bikeId)
        assertEquals(WheelPosition.REAR, positions[frontSensorId])
        assertEquals(WheelPosition.FRONT, positions[rearSensorId])
        assertEquals(WheelPosition.UNSPECIFIED, positions[powerSensorId])

        // 4. Legacy 5-arg updateEquipment preserves existing wheel positions too
        repository.updateEquipment(
            id = bikeId,
            name = "Gravel Bike v4",
            frameType = EquipmentDbHelper.CROSS,
            linkedDeviceIds = listOf(frontSensorId, rearSensorId),
            isRetired = false
        )
        positions = repository.getDeviceWheelPositionsForEquipment(bikeId)
        assertEquals(WheelPosition.REAR, positions[frontSensorId])
        assertEquals(WheelPosition.FRONT, positions[rearSensorId])
        assertNull(positions[hrmSensorId])
    }

    @Test
    @Tst("TST-STB-043.4")
    fun setWheelSensorLinkAtomic_emitsDualNotificationsOnCommit_andRollsBackWithoutThrowingOnFailure() = runBlocking {
        val bikeId = dbHelper.addEquipment("Atomic Road Bike", EquipmentDbHelper.ROAD, emptyList())
        assertFalse(dbHelper.setWheelSensorLinkAtomic(-1L, 101L, WheelPosition.FRONT, true))
        assertTrue(dbHelper.setWheelSensorLinkAtomic(bikeId, 101L, WheelPosition.FRONT, true))

        val linkEvents = CopyOnWriteArrayList<Long?>()
        val collectJob = launch(start = CoroutineStart.UNDISPATCHED) {
            EquipmentRepository.equipmentLinksChanged.collect { linkEvents.add(it) }
        }
        try {
            assertTrue(dbHelper.setWheelSensorLinkAtomic(bikeId, 102L, WheelPosition.FRONT, true))
            yield()
            assertEquals(listOf<Long?>(101L, 102L), linkEvents)

            // Force SQLite ABORT on inserting sensor 103 AFTER conflicting sensor 102 swap update
            linkEvents.clear()
            dbHelper.writableDatabase.execSQL(
                "CREATE TRIGGER fail_link_insert BEFORE INSERT ON ${EquipmentDbHelper.LINKS} " +
                    "BEGIN SELECT RAISE(ABORT, 'simulated insert error'); END;"
            )
            assertFalse(
                "Failed atomic swap must return false without throwing",
                dbHelper.setWheelSensorLinkAtomic(bikeId, 103L, WheelPosition.FRONT, true)
            )
            yield()
            // Conflicting sensor 102 must still be FRONT (rolled back!) and zero notifications emitted
            val positions = repository.getDeviceWheelPositionsForEquipment(bikeId)
            assertEquals(WheelPosition.FRONT, positions[102L])
            assertEquals(WheelPosition.REAR, positions[101L])
            assertNull(positions[103L])
            assertTrue("Rolled-back tx must emit 0 notifications", linkEvents.isEmpty())
        } finally {
            collectJob.cancel()
        }
    }

    @Test
    @Tst("TST-STB-043.4")
    fun setWheelSensorLink_concurrentSwapsNeverCreateDuplicateSlots() {
        val bikeId = dbHelper.addEquipment("Concurrent Bike", EquipmentDbHelper.ROAD, emptyList())
        val pool = Executors.newFixedThreadPool(4)
        val startLatch = CountDownLatch(1)
        val doneLatch = CountDownLatch(4)
        val sensorIds = listOf(201L, 202L, 203L, 204L)
        try {
            sensorIds.forEachIndexed { idx, sensorId ->
                pool.execute {
                    startLatch.await()
                    val pos = if (idx % 2 == 0) WheelPosition.FRONT else WheelPosition.REAR
                    repeat(5) {
                        repository.setWheelSensorLink(bikeId, sensorId, pos, swapConflict = true)
                    }
                    doneLatch.countDown()
                }
            }
            startLatch.countDown()
            assertTrue(doneLatch.await(10, TimeUnit.SECONDS))
            val finalPositions = repository.getDeviceWheelPositionsForEquipment(bikeId)
            assertTrue("At most 1 FRONT slot allowed", finalPositions.values.count { it == WheelPosition.FRONT } <= 1)
            assertTrue("At most 1 REAR slot allowed", finalPositions.values.count { it == WheelPosition.REAR } <= 1)
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    @Tst("TST-STB-043.4")
    fun deleteEquipment_isolatesSecondaryFailureAndEmitsCircumferenceHistoryChanged() = runBlocking {
        val bikeId = dbHelper.addEquipment("Delete Isolation Bike", EquipmentDbHelper.ROAD, emptyList())
        val failingLinks = mockk<SportTypeEquipmentLinkManager>()
        every { failingLinks.updateLinksForEquipment(bikeId, emptyList()) } throws RuntimeException("links db down")
        val isolatedRepo = EquipmentRepository(context, dbHelper, failingLinks)

        val circEvents = CopyOnWriteArrayList<Long?>()
        val collectJob = launch(start = CoroutineStart.UNDISPATCHED) {
            EquipmentRepository.circumferenceHistoryChanged.collect { circEvents.add(it) }
        }
        try {
            isolatedRepo.deleteEquipment(bikeId)
            yield()
            assertEquals(listOf<Long?>(bikeId), circEvents)
            assertTrue(dbHelper.getEquipmentItems().none { it.id == bikeId })
        } finally {
            collectJob.cancel()
        }
    }
}
